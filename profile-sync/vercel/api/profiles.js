import { parseUid, readRawBody } from "../lib/auth.js";
import { createFrameCache } from "../lib/frame-cache.js";
import { withErrorBoundary } from "../lib/http.js";
import { buildBatchFrameSummary } from "../lib/privacy.js";
import { authenticate, readSessionConfig, sendAuthError } from "../lib/session.js";
import { createVercelBlobStore, isBlobConfigured } from "../lib/store.js";

const MAX_BATCH_IDS = 32;
const MAX_BODY_BYTES = 4 * 1024;

export const config = {
  api: {
    bodyParser: false,
  },
};

export function createProfilesBatchHandler(store, session, cacheOptions) {
  const cache = store ? createFrameCache(store, cacheOptions) : null;

  return withErrorBoundary(async function handler(req, res) {
    res.setHeader("Cache-Control", "no-store");
    if (req.method === "GET") {
      // App versions without Telegram confirmation. An empty answer stops them from retrying.
      res.status(200).json({ frames: {} });
      return;
    }
    if (req.method !== "POST") {
      res.status(405).json({ error: "Method Not Allowed" });
      return;
    }
    if (!cache) {
      res.status(503).json({ error: "Storage not configured" });
      return;
    }

    // Ids travel in the signed body, so they can't be altered and don't end up in URL logs.
    const rawBody = await readRawBody(req, MAX_BODY_BYTES);
    if (rawBody === null) {
      res.status(413).json({ error: "Payload too large" });
      return;
    }
    const auth = authenticate(req, "/v1/profiles", rawBody, session);
    if (!auth.ok) {
      sendAuthError(res, auth);
      return;
    }
    let rawIds;
    try {
      rawIds = JSON.parse(rawBody.toString("utf8"))?.ids;
    } catch {
      rawIds = null;
    }
    if (!Array.isArray(rawIds)) {
      res.status(400).json({ error: "Invalid ids" });
      return;
    }
    const ids = [...new Set(rawIds.map(parseUid).filter(Boolean))].slice(0, MAX_BATCH_IDS);

    const frames = {};
    await Promise.all(
      ids.map(async (targetUid) => {
        const summary = buildBatchFrameSummary(await cache.getRecord(targetUid), auth.uid);
        if (summary) {
          frames[targetUid] = summary;
        }
      })
    );
    res.status(200).json({ frames });
  });
}

export default createProfilesBatchHandler(isBlobConfigured() ? createVercelBlobStore() : null, readSessionConfig());
