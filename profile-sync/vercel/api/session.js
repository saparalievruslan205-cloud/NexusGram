import { readRawBody, verifyRequestAuth } from "../lib/auth.js";
import { withErrorBoundary } from "../lib/http.js";
import { issueSession, readSessionConfig, sendAuthError } from "../lib/session.js";
import { keyBinding, verifyInitData } from "../lib/telegram.js";

const MAX_BODY_BYTES = 16 * 1024;

export const config = {
  api: {
    bodyParser: false,
  },
};

export function createSessionHandler(session, { telegramKey } = {}) {
  return withErrorBoundary(async function handler(req, res) {
    res.setHeader("Cache-Control", "no-store");
    if (req.method !== "POST") {
      res.status(405).json({ error: "Method Not Allowed" });
      return;
    }
    if (!session) {
      res.status(503).json({ error: "Ownership check not configured", code: "verification_not_configured" });
      return;
    }
    const rawBody = await readRawBody(req, MAX_BODY_BYTES);
    if (rawBody === null) {
      res.status(413).json({ error: "Payload too large" });
      return;
    }
    const auth = verifyRequestAuth(req, "/v1/session", rawBody);
    if (!auth.ok) {
      sendAuthError(res, { ...auth, code: "bad_request_signature" });
      return;
    }

    let initData;
    try {
      initData = JSON.parse(rawBody.toString("utf8"))?.initData;
    } catch {
      res.status(400).json({ error: "Invalid JSON" });
      return;
    }

    // Name, username and photo inside initData are neither stored nor logged; only the id is used.
    const proof = verifyInitData(initData, {
      botId: session.botId,
      ...(telegramKey ? { publicKey: telegramKey } : {}),
    });
    if (!proof.ok || proof.uid !== auth.uid || proof.startParam !== keyBinding(auth.pubKeyB64u)) {
      res.status(403).json({ error: "Telegram did not confirm this account", code: "ownership_not_proven" });
      return;
    }

    res.status(200).json(issueSession(auth.uid, auth.pubKeyB64u, session.secret));
  });
}

export default createSessionHandler(readSessionConfig());
