import { parseUid, readRawBody, verifyRequestAuth } from "../lib/auth.js";
import { buildVisibleProfileResponse, isRestrictedPrivacy } from "../lib/privacy.js";
import { createVercelBlobStore, isBlobConfigured } from "../lib/store.js";
import {
  MAX_BACKDROP_BYTES,
  MAX_FRAME_ASSET_BYTES,
  sanitizeAvatarFrame,
  sanitizePrivacy,
  sanitizeProfileStyle,
  validateImageAsset,
} from "../lib/validation.js";

const MAX_PUT_BODY_BYTES = 1024 * 1024; // 1 MB JSON envelope cap

export const config = {
  api: {
    bodyParser: false,
  },
};

function collectAssetPaths(record) {
  if (!record || !record.assets) return [];
  const paths = [];
  for (const key of ["backdrop", "frameImage", "doodleImage"]) {
    const p = record.assets[key]?.pathname;
    if (typeof p === "string" && p.length > 0) {
      paths.push(p);
    }
  }
  return paths;
}

export function createProfileHandler(store) {
  return async function handler(req, res) {
    res.setHeader("Cache-Control", "no-store");

    if (!store) {
      res.status(503).json({ error: "Storage not configured" });
      return;
    }

    const parsedUrl = new URL(typeof req.url === "string" ? req.url : "/", "https://profiles.local");

    if (req.method === "GET") {
      const targetUid = parseUid(req.query?.targetUid || parsedUrl.searchParams.get("targetUid"));
      if (!targetUid) {
        // Fallback: parse from pathname /v1/profile/<uid>
        const m = /^\/(?:api\/)?v1\/profile\/([1-9][0-9]{0,18})$/.exec(parsedUrl.pathname);
        if (!m) {
          res.status(400).json({ error: "Invalid target user id" });
          return;
        }
        req.query = { ...(req.query || {}), targetUid: m[1] };
      }
      const finalTargetUid = parseUid(req.query.targetUid);
      const canonicalPath = `/v1/profile/${finalTargetUid}`;
      const auth = verifyRequestAuth(req, canonicalPath, Buffer.alloc(0));
      if (!auth.ok) {
        res.status(auth.status).json({ error: auth.error });
        return;
      }

      const targetRecord = await store.getProfileRecord(finalTargetUid);
      if (!targetRecord) {
        res.status(200).json({ found: false });
        return;
      }
      if (auth.uid !== finalTargetUid && isRestrictedPrivacy(targetRecord.privacy)) {
        const callerRecord = await store.getProfileRecord(auth.uid);
        if (callerRecord && callerRecord.ownerPubKey && callerRecord.ownerPubKey !== auth.pubKeyB64u) {
          res.status(200).json({ found: false });
          return;
        }
      }
      const visible = buildVisibleProfileResponse(targetRecord, auth.uid);
      res.status(200).json(visible);
      return;
    }

    if (req.method === "PUT") {
      const rawBody = await readRawBody(req, MAX_PUT_BODY_BYTES);
      if (rawBody === null) {
        res.status(413).json({ error: "Payload too large" });
        return;
      }
      const auth = verifyRequestAuth(req, "/v1/profile", rawBody);
      if (!auth.ok) {
        res.status(auth.status).json({ error: auth.error });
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

      const existing = await store.getProfileRecord(auth.uid);
      if (existing && existing.ownerPubKey && existing.ownerPubKey !== auth.pubKeyB64u) {
        res.status(403).json({ error: "Owner key mismatch" });
        return;
      }

      const privacy = sanitizePrivacy(payload.privacy);
      const profileStyle = sanitizeProfileStyle(payload.profileStyle);
      const avatarFrame = sanitizeAvatarFrame(payload.avatarFrame);

      const assets = {
        backdrop: existing?.assets?.backdrop || null,
        frameImage: existing?.assets?.frameImage || null,
        doodleImage: existing?.assets?.doodleImage || null,
      };
      const pathsToDelete = [];

      const shareBackdropActive =
        privacy.mode !== "NOBODY" &&
        privacy.shareBackdrop &&
        profileStyle &&
        profileStyle.enabled &&
        profileStyle.mode === "CUSTOM_IMAGE";

      if (!shareBackdropActive) {
        if (assets.backdrop?.pathname) pathsToDelete.push(assets.backdrop.pathname);
        assets.backdrop = null;
      } else if (payload.backdropAsset) {
        const validated = validateImageAsset(payload.backdropAsset, MAX_BACKDROP_BYTES);
        if (!validated.ok) {
          res.status(400).json({ error: validated.error });
          return;
        }
        if (assets.backdrop?.hash !== validated.hash) {
          if (assets.backdrop?.pathname) pathsToDelete.push(assets.backdrop.pathname);
          assets.backdrop = await store.putAssetBlob(
            auth.uid,
            "backdrop",
            validated.hash,
            validated.mime,
            validated.ext,
            validated.buffer
          );
        }
      } else if (payload.clearBackdropAsset) {
        if (assets.backdrop?.pathname) pathsToDelete.push(assets.backdrop.pathname);
        assets.backdrop = null;
      }

      const shareFrameActive =
        privacy.mode !== "NOBODY" &&
        privacy.shareAvatarFrame &&
        avatarFrame &&
        avatarFrame.enabled;

      if (!shareFrameActive) {
        if (assets.frameImage?.pathname) pathsToDelete.push(assets.frameImage.pathname);
        if (assets.doodleImage?.pathname) pathsToDelete.push(assets.doodleImage.pathname);
        assets.frameImage = null;
        assets.doodleImage = null;
      } else {
        if (payload.frameImageAsset) {
          const validated = validateImageAsset(payload.frameImageAsset, MAX_FRAME_ASSET_BYTES);
          if (!validated.ok) {
            res.status(400).json({ error: validated.error });
            return;
          }
          if (assets.frameImage?.hash !== validated.hash) {
            if (assets.frameImage?.pathname) pathsToDelete.push(assets.frameImage.pathname);
            assets.frameImage = await store.putAssetBlob(
              auth.uid,
              "frame",
              validated.hash,
              validated.mime,
              validated.ext,
              validated.buffer
            );
          }
        } else if (payload.clearFrameImageAsset) {
          if (assets.frameImage?.pathname) pathsToDelete.push(assets.frameImage.pathname);
          assets.frameImage = null;
        }

        if (payload.doodleImageAsset) {
          const validated = validateImageAsset(payload.doodleImageAsset, MAX_FRAME_ASSET_BYTES);
          if (!validated.ok) {
            res.status(400).json({ error: validated.error });
            return;
          }
          if (assets.doodleImage?.hash !== validated.hash) {
            if (assets.doodleImage?.pathname) pathsToDelete.push(assets.doodleImage.pathname);
            assets.doodleImage = await store.putAssetBlob(
              auth.uid,
              "doodle",
              validated.hash,
              validated.mime,
              validated.ext,
              validated.buffer
            );
          }
        } else if (payload.clearDoodleImageAsset) {
          if (assets.doodleImage?.pathname) pathsToDelete.push(assets.doodleImage.pathname);
          assets.doodleImage = null;
        }
      }

      const record = {
        uid: auth.uid,
        ownerPubKey: existing?.ownerPubKey || auth.pubKeyB64u,
        updatedAt: Date.now(),
        privacy,
        profileStyle,
        avatarFrame,
        assets,
      };

      await store.putProfileRecord(auth.uid, record);
      if (pathsToDelete.length > 0) {
        await store.deletePaths(pathsToDelete);
      }

      res.status(200).json({
        ok: true,
        updatedAt: record.updatedAt,
        backdropHash: assets.backdrop?.hash || null,
        frameImageHash: assets.frameImage?.hash || null,
        doodleImageHash: assets.doodleImage?.hash || null,
      });
      return;
    }

    if (req.method === "DELETE") {
      const auth = verifyRequestAuth(req, "/v1/profile", Buffer.alloc(0));
      if (!auth.ok) {
        res.status(auth.status).json({ error: auth.error });
        return;
      }
      const existing = await store.getProfileRecord(auth.uid);
      if (!existing) {
        res.status(200).json({ ok: true, deleted: false });
        return;
      }
      if (existing.ownerPubKey && existing.ownerPubKey !== auth.pubKeyB64u) {
        res.status(403).json({ error: "Owner key mismatch" });
        return;
      }
      const toDelete = collectAssetPaths(existing);
      toDelete.push(`profiles/${auth.uid}.json`);
      await store.deletePaths(toDelete);
      res.status(200).json({ ok: true, deleted: true });
      return;
    }

    res.status(405).json({ error: "Method Not Allowed" });
  };
}

const defaultHandler = createProfileHandler(isBlobConfigured() ? createVercelBlobStore() : null);
export default defaultHandler;
