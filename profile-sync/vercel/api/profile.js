import { parseHash, parseUid, readRawBody } from "../lib/auth.js";
import { withErrorBoundary } from "../lib/http.js";
import { buildVisibleProfileResponse, isTrustedRecord } from "../lib/privacy.js";
import { authenticate, hasSessionHeader, readSessionConfig, sendAuthError } from "../lib/session.js";
import { createStoreFromEnv } from "../lib/store.js";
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
const SAVE_ATTEMPTS = 3;

export const config = {
  api: {
    bodyParser: false,
  },
};

const ASSET_SLOTS = [
  { key: "backdrop", type: "backdrop", data: "backdropAsset", clear: "clearBackdropAsset", maxBytes: MAX_BACKDROP_BYTES },
  { key: "frameImage", type: "frame", data: "frameImageAsset", clear: "clearFrameImageAsset", maxBytes: MAX_FRAME_ASSET_BYTES },
  { key: "doodleImage", type: "doodle", data: "doodleImageAsset", clear: "clearDoodleImageAsset", maxBytes: MAX_FRAME_ASSET_BYTES },
];

function nextWriteWindow(existing, nowMs) {
  const w = existing?.writeWindow;
  if (w && Number.isFinite(w.start) && nowMs - w.start >= 0 && nowMs - w.start < WRITE_WINDOW_MS) {
    return { start: w.start, count: (Number(w.count) || 0) + 1 };
  }
  return { start: nowMs, count: 1 };
}

/** Decides what happens to every image before anything is written, so a bad request changes nothing. */
function planAssets(payload, active, current) {
  const plan = { assets: {}, images: {}, missing: [], error: null };
  for (const slot of ASSET_SLOTS) {
    const stored = current?.[slot.key] || null;
    plan.assets[slot.key] = null;
    if (active[slot.key] && payload[slot.data]) {
      const image = validateImageAsset(payload[slot.data], slot.maxBytes);
      if (!image.ok) {
        plan.error = image.error;
        return plan;
      }
      plan.assets[slot.key] = { hash: image.hash };
      if (stored?.hash !== image.hash) plan.images[slot.type] = image;
      continue;
    }
    if (active[slot.key] && !payload[slot.clear]) {
      // The app skips images it believes are already here. Another phone may have replaced them.
      const expected = parseHash(payload.expectedHashes?.[slot.key]);
      if (expected && stored?.hash !== expected) plan.missing.push(slot.key);
      plan.assets[slot.key] = stored;
    }
    if (!plan.assets[slot.key]) plan.images[slot.type] = null;
  }
  return plan;
}

/** Works out what to save, or why not to. Changes nothing itself, so it can be repeated. */
function planUpdate(uid, payload, stored, nowMs) {
  const existing = isTrustedRecord(stored) ? stored : null;
  const writeWindow = nextWriteWindow(existing, nowMs);
  if (writeWindow.count > MAX_WRITES_PER_WINDOW) {
    const retryAfter = Math.ceil((writeWindow.start + WRITE_WINDOW_MS - nowMs) / 1000);
    return { refusal: { status: 429, retryAfter, body: { error: "Too many updates", code: "rate_limited" } } };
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
    return { refusal: { status: 400, body: { error: plan.error } } };
  }
  if (plan.missing.length > 0) {
    const body = { error: "Images must be uploaded again", code: "assets_required", missing: plan.missing };
    return { refusal: { status: 409, body } };
  }

  const record = {
    uid,
    ownerVerified: true,
    updatedAt: nowMs,
    writeWindow,
    privacy,
    profileStyle,
    avatarFrame,
    assets: plan.assets,
  };
  return { record, images: plan.images };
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
    res.status(200).json(buildVisibleProfileResponse((await store.getProfile(targetUid)).record, auth.uid));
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

    for (let attempt = 1; attempt <= SAVE_ATTEMPTS; attempt++) {
      const { record: stored, version } = await store.getProfile(auth.uid);
      const { refusal, record, images } = planUpdate(auth.uid, payload, stored, Date.now());
      if (refusal) {
        if (refusal.retryAfter) res.setHeader("Retry-After", String(refusal.retryAfter));
        res.status(refusal.status).json(refusal.body);
        return;
      }
      if (await store.saveProfile(auth.uid, version, record, images)) {
        res.status(200).json({
          ok: true,
          updatedAt: record.updatedAt,
          backdropHash: record.assets.backdrop?.hash || null,
          frameImageHash: record.assets.frameImage?.hash || null,
          doodleImageHash: record.assets.doodleImage?.hash || null,
        });
        return;
      }
    }
    // Another phone of the same person kept winning; the app will simply try again later.
    res.status(503).json({ error: "Profile is being changed elsewhere", code: "busy" });
  }

  async function handleDelete(req, res) {
    const auth = authenticate(req, "/v1/profile", Buffer.alloc(0), session);
    if (!auth.ok) {
      sendAuthError(res, auth);
      return;
    }
    res.status(200).json({ ok: true, deleted: await store.deleteProfile(auth.uid) });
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

export default createProfileHandler(createStoreFromEnv(), readSessionConfig());
