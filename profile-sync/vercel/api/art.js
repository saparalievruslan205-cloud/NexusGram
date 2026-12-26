import { parseHash, parseUid, verifyRequestAuth } from "../lib/auth.js";
import { canViewerAccessAsset, isRestrictedPrivacy } from "../lib/privacy.js";
import { createVercelBlobStore, isBlobConfigured } from "../lib/store.js";

const VALID_ASSET_TYPES = new Set(["backdrop", "frame", "doodle"]);

export function createArtHandler(store) {
  return async function handler(req, res) {
    if (req.method !== "GET") {
      res.status(405).json({ error: "Method Not Allowed" });
      return;
    }
    if (!store) {
      res.status(503).json({ error: "Storage not configured" });
      return;
    }

    const parsedUrl = new URL(typeof req.url === "string" ? req.url : "/", "https://profiles.local");
    let targetUid = parseUid(req.query?.targetUid || parsedUrl.searchParams.get("targetUid"));
    let assetType = String(req.query?.assetType || parsedUrl.searchParams.get("assetType") || "").trim();
    let hash = parseHash(req.query?.hash || parsedUrl.searchParams.get("hash"));

    if (!targetUid || !VALID_ASSET_TYPES.has(assetType) || !hash) {
      const m = /^\/(?:api\/)?v1\/art\/([1-9][0-9]{0,18})\/(backdrop|frame|doodle)\/([a-f0-9]{16,64})$/.exec(
        parsedUrl.pathname
      );
      if (!m) {
        res.status(400).json({ error: "Invalid asset path" });
        return;
      }
      targetUid = m[1];
      assetType = m[2];
      hash = m[3];
    }

    const canonicalPath = `/v1/art/${targetUid}/${assetType}/${hash}`;
    const auth = verifyRequestAuth(req, canonicalPath, Buffer.alloc(0));
    if (!auth.ok) {
      res.status(auth.status).json({ error: auth.error });
      return;
    }

    const targetRecord = await store.getProfileRecord(targetUid);
    if (targetRecord && auth.uid !== targetUid && isRestrictedPrivacy(targetRecord.privacy)) {
      const callerRecord = await store.getProfileRecord(auth.uid);
      if (callerRecord && callerRecord.ownerPubKey && callerRecord.ownerPubKey !== auth.pubKeyB64u) {
        res.status(403).json({ error: "Forbidden" });
        return;
      }
    }
    const meta = canViewerAccessAsset(targetRecord, auth.uid, assetType, hash);
    if (!meta) {
      res.status(403).json({ error: "Forbidden" });
      return;
    }

    const asset = await store.getAssetBytes(meta.pathname);
    if (!asset) {
      res.status(404).json({ error: "Asset not found" });
      return;
    }

    res.setHeader("Content-Type", meta.mime || asset.contentType || "application/octet-stream");
    res.setHeader("Cache-Control", "private, max-age=31536000, immutable");
    res.status(200).send(asset.buffer);
  };
}

export default createArtHandler(isBlobConfigured() ? createVercelBlobStore() : null);
