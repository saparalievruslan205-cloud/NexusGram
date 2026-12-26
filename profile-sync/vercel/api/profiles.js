import { parseUid, verifyRequestAuth } from "../lib/auth.js";
import { buildBatchFrameSummary, isRestrictedPrivacy } from "../lib/privacy.js";
import { createVercelBlobStore, isBlobConfigured } from "../lib/store.js";

const MAX_BATCH_IDS = 32;

export function createProfilesBatchHandler(store) {
  return async function handler(req, res) {
    res.setHeader("Cache-Control", "no-store");
    if (req.method !== "GET") {
      res.status(405).json({ error: "Method Not Allowed" });
      return;
    }
    if (!store) {
      res.status(503).json({ error: "Storage not configured" });
      return;
    }

    const auth = verifyRequestAuth(req, "/v1/profiles", Buffer.alloc(0));
    if (!auth.ok) {
      res.status(auth.status).json({ error: auth.error });
      return;
    }

    const callerRecord = await store.getProfileRecord(auth.uid);
    const callerKeyMismatch = Boolean(
      callerRecord && callerRecord.ownerPubKey && callerRecord.ownerPubKey !== auth.pubKeyB64u
    );

    const parsedUrl = new URL(typeof req.url === "string" ? req.url : "/", "https://profiles.local");
    const rawIds = String(req.query?.ids || parsedUrl.searchParams.get("ids") || "");
    const ids = [];
    const seen = new Set();
    for (const part of rawIds.split(",")) {
      if (ids.length >= MAX_BATCH_IDS) break;
      const uid = parseUid(part);
      if (uid && !seen.has(uid)) {
        seen.add(uid);
        ids.push(uid);
      }
    }

    const frames = {};
    await Promise.all(
      ids.map(async (targetUid) => {
        const record = targetUid === auth.uid ? callerRecord : await store.getProfileRecord(targetUid);
        if (!record) return;
        if (targetUid !== auth.uid && callerKeyMismatch && isRestrictedPrivacy(record.privacy)) {
          return;
        }
        const summary = buildBatchFrameSummary(record, auth.uid);
        if (summary) {
          frames[targetUid] = summary;
        }
      })
    );

    res.status(200).json({ frames });
  };
}

export default createProfilesBatchHandler(isBlobConfigured() ? createVercelBlobStore() : null);
