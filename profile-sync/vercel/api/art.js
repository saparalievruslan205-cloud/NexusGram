import { parseHash, parseUid } from "../lib/auth.js";
import { withErrorBoundary } from "../lib/http.js";
import { canViewerAccessAsset } from "../lib/privacy.js";
import { authenticate, readSessionConfig, sendAuthError } from "../lib/session.js";
import { IMAGE_TYPES, createStoreFromEnv } from "../lib/store.js";

export function createArtHandler(store, session) {
  return withErrorBoundary(async function handler(req, res) {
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

    if (!targetUid || !IMAGE_TYPES.includes(assetType) || !hash) {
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
    const auth = authenticate(req, canonicalPath, Buffer.alloc(0), session);
    if (!auth.ok) {
      sendAuthError(res, auth);
      return;
    }

    const { record } = await store.getProfile(targetUid);
    if (!canViewerAccessAsset(record, auth.uid, assetType, hash)) {
      res.status(403).json({ error: "Forbidden" });
      return;
    }

    // The owner may have replaced the image since the check above: access was given to this one only.
    const image = await store.getImage(targetUid, assetType);
    if (image?.hash !== hash) {
      res.status(404).json({ error: "Asset not found" });
      return;
    }

    res.setHeader("Content-Type", image.mime);
    res.setHeader("Cache-Control", "private, max-age=31536000, immutable");
    res.status(200).send(image.buffer);
  });
}

export default createArtHandler(createStoreFromEnv(), readSessionConfig());
