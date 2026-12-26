import { parseHash, parseUid, readRawBody } from "../lib/auth.js";
import { withErrorBoundary } from "../lib/http.js";
import { buildVisibleProfileResponse, isTrustedRecord, sharesFrame } from "../lib/privacy.js";
import { authenticate, hasSessionHeader, readSessionConfig, sendAuthError } from "../lib/session.js";
import { createVercelBlobStore, isBlobConfigured, profilePathname } from "../lib/store.js";
import {
  MAX_BACKDROP_BYTES,
  MAX_FRAME_ASSET_BYTES,
  sanitizeAvatarFrame,
  sanitizePrivacy,
  sanitizeProfileStyle,
  validateImageAsset,
} from "../lib/validation.js";

const MAX_PUT_BODY_BYTES = 1024 * 1024; // 1 MB JSON envelope cap
const WRITE_WINDOW_MS = 60 * 60 * 1000;
const MAX_WRITES_PER_WINDOW = 60;

export const config = {
  api: {
    bodyParser: false,
  },
};

const ASSET_SLOTS = [
  { key: "backdrop", blobType: "backdrop", data: "backdropAsset", clear: "clearBackdropAsset", maxBytes: MAX_BACKDROP_BYTES },
  { key: "frameImage", blobType: "frame", data: "frameImageAsset", clear: "clearFrameImageAsset", maxBytes: MAX_FRAME_ASSET_BYTES },
  { key: "doodleImage", blobType: "doodle", data: "doodleImageAsset", clear: "clearDoodleImageAsset", maxBytes: MAX_FRAME_ASSET_BYTES },
];

function collectAssetPaths(record) {
  const paths = ASSET_SLOTS.map(({ key }) => record?.assets?.[key]?.pathname);
  if (Array.isArray(record?.pendingDeletes)) paths.push(...record.pendingDeletes);
  return paths.filter((p) => typeof p === "string" && p.length > 0);
}

function nextWriteWindow(existing, nowMs) {
  const w = existing?.writeWindow;
  if (w && Number.isFinite(w.start) && nowMs - w.start >= 0 && nowMs - w.start < WRITE_WINDOW_MS) {
    return { start: w.start, count: (Number(w.count) || 0) + 1 };
  }
  return { start: nowMs, count: 1 };
}

/** Decides what happens to every image before anything is written, so a bad request changes nothing. */
function planAssets(payload, active, current) {
  const plan = { keep: {}, upload: [], missing: [], error: null };
  for (const slot of ASSET_SLOTS) {
    const stored = current?.[slot.key] || null;
    plan.keep[slot.key] = null;
    if (!active[slot.key]) continue;
    if (payload[slot.data]) {
      const image = validateImageAsset(payload[slot.data], slot.maxBytes);
      if (!image.ok) {
        plan.error = image.error;
        return plan;
      }
      if (stored?.hash === image.hash) plan.keep[slot.key] = stored;
      else plan.upload.push({ slot, image });
    } else if (!payload[slot.clear]) {
      // The app skips images it believes are already here. Another phone may have replaced them.
      const expected = parseHash(payload.expectedHashes?.[slot.key]);
      if (expected && stored?.hash !== expected) plan.missing.push(slot.key);
      else plan.keep[slot.key] = stored;
    }
  }
  return plan;
}

export function createProfileHandler(store, session) {
  async function handleGet(req, res) {
    const parsedUrl = new URL(typeof req.url === "string" ? req.url : "/", "https://profiles.local");
    const targetUid =
      parseUid(req.query?.targetUid || parsedUrl.searchParams.get("targetUid")) ||
      parseUid(/^\/(?:api\/)?v1\/profile\/([0-9]+)$/.exec(parsedUrl.pathname)?.[1]);
    if (!targetUid) {
      res.status(400).json({ error: "Invalid target user id" });
      return;
    }
    if (!hasSessionHeader(req)) {
      // App versions without Telegram confirmation: nothing to show, and no storage read spent.
      res.status(200).json({ found: false });
      return;
    }
    const auth = authenticate(req, `/v1/profile/${targetUid}`, Buffer.alloc(0), session);
    if (!auth.ok) {
      sendAuthError(res, auth);
      return;
    }
    res.status(200).json(buildVisibleProfileResponse(await store.getProfileRecord(targetUid), auth.uid));
  }

  async function handlePut(req, res) {
    const rawBody = await readRawBody(req, MAX_PUT_BODY_BYTES);
    if (rawBody === null) {
      res.status(413).json({ error: "Payload too large" });
      return;
    }
    const auth = authenticate(req, "/v1/profile", rawBody, session);
    if (!auth.ok) {
      sendAuthError(res, auth);
      return;
    }

    let payload;
    try {
      payload = JSON.parse(rawBody.toString("utf8"));
    } catch {
      res.status(400).json({ error: "Invalid JSON" });
      return;
    }
    if (!payload || typeof payload !== "object") {
      res.status(400).json({ error: "Invalid payload" });
      return;
    }

    const stored = await store.getProfileRecord(auth.uid);
    // Images left by whoever occupied this uid before confirmation existed are dropped, not inherited.
    const existing = isTrustedRecord(stored) ? stored : null;

    const nowMs = Date.now();
    const writeWindow = nextWriteWindow(existing, nowMs);
    if (writeWindow.count > MAX_WRITES_PER_WINDOW) {
      res.setHeader("Retry-After", String(Math.ceil((writeWindow.start + WRITE_WINDOW_MS - nowMs) / 1000)));
      res.status(429).json({ error: "Too many updates", code: "rate_limited" });
      return;
    }

    const privacy = sanitizePrivacy(payload.privacy);
    const profileStyle = sanitizeProfileStyle(payload.profileStyle);
    const avatarFrame = sanitizeAvatarFrame(payload.avatarFrame);
    const visible = privacy.mode !== "NOBODY";
    const backdropActive = Boolean(
      visible && privacy.shareBackdrop && profileStyle?.enabled && profileStyle.mode === "CUSTOM_IMAGE"
    );
    const frameActive = Boolean(visible && privacy.shareAvatarFrame && avatarFrame.enabled);

    const plan = planAssets(
      payload,
      { backdrop: backdropActive, frameImage: frameActive, doodleImage: frameActive },
      existing?.assets
    );
    if (plan.error) {
      res.status(400).json({ error: plan.error });
      return;
    }
    if (plan.missing.length > 0) {
      res.status(409).json({ error: "Images must be uploaded again", code: "assets_required", missing: plan.missing });
      return;
    }

    const assets = { ...plan.keep };
    for (const { slot, image } of plan.upload) {
      assets[slot.key] = await store.putAssetBlob(auth.uid, slot.blobType, image.hash, image.mime, image.ext, image.buffer);
    }

    const record = {
      uid: auth.uid,
      ownerVerified: true,
      updatedAt: nowMs,
      writeWindow,
      privacy,
      profileStyle,
      avatarFrame,
      assets,
    };
    const inUse = new Set(collectAssetPaths(record));
    const obsolete = collectAssetPaths(stored).filter((p) => !inUse.has(p));

    // The record goes first: once it is saved, old images are unreachable even before they are erased.
    await store.putProfileRecord(auth.uid, record);
    await store.setFrameOwner(auth.uid, sharesFrame(record));

    let cleanupPending = false;
    if (obsolete.length > 0) {
      try {
        await store.deletePaths(obsolete);
      } catch {
        cleanupPending = true;
        await store.putProfileRecord(auth.uid, { ...record, pendingDeletes: obsolete });
      }
    }

    res.status(200).json({
      ok: true,
      updatedAt: record.updatedAt,
      cleanupPending,
      backdropHash: assets.backdrop?.hash || null,
      frameImageHash: assets.frameImage?.hash || null,
      doodleImageHash: assets.doodleImage?.hash || null,
    });
  }

  async function handleDelete(req, res) {
    const auth = authenticate(req, "/v1/profile", Buffer.alloc(0), session);
    if (!auth.ok) {
      sendAuthError(res, auth);
      return;
    }
    const stored = await store.getProfileRecord(auth.uid);
    if (stored) {
      await store.deletePaths([profilePathname(auth.uid), ...collectAssetPaths(stored)]);
    }
    await store.setFrameOwner(auth.uid, false);
    res.status(200).json({ ok: true, deleted: Boolean(stored) });
  }

  return withErrorBoundary(async function handler(req, res) {
    res.setHeader("Cache-Control", "no-store");
    if (!store) {
      res.status(503).json({ error: "Storage not configured" });
    } else if (req.method === "GET") {
      await handleGet(req, res);
    } else if (req.method === "PUT") {
      await handlePut(req, res);
    } else if (req.method === "DELETE") {
      await handleDelete(req, res);
    } else {
      res.status(405).json({ error: "Method Not Allowed" });
    }
  });
}

export default createProfileHandler(isBlobConfigured() ? createVercelBlobStore() : null, readSessionConfig());
