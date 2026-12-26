import crypto from "node:crypto";
import { verifyRequestAuth } from "./auth.js";
import { keyBinding } from "./telegram.js";

const SESSION_TTL_SEC = 7 * 24 * 60 * 60;
const MAX_CLOCK_SKEW_SEC = 60;

/** Returns null unless both settings are present: without them ownership can't be proven. */
export function readSessionConfig(env = process.env) {
  const botId = String(env.NEXUS_TELEGRAM_BOT_ID || "").trim();
  const secret = String(env.NEXUS_SESSION_SECRET || "").trim();
  if (!/^[1-9][0-9]{4,19}$/.test(botId) || secret.length < 32) {
    return null;
  }
  return { botId, secret };
}

function mac(payloadB64u, secret) {
  return crypto.createHmac("sha256", secret).update(`nexus-session-v1.${payloadB64u}`).digest();
}

/** Stateless proof that Telegram confirmed `uid` for this device key; costs no storage reads. */
export function issueSession(uid, pubKeyB64u, secret, nowMs = Date.now()) {
  const nowSec = Math.floor(nowMs / 1000);
  const expiresAt = nowSec + SESSION_TTL_SEC;
  const payload = Buffer.from(
    JSON.stringify({ uid, kid: keyBinding(pubKeyB64u), iat: nowSec, exp: expiresAt }),
    "utf8"
  ).toString("base64url");
  return { token: `${payload}.${mac(payload, secret).toString("base64url")}`, expiresAt };
}

export function isSessionValid(token, uid, pubKeyB64u, secret, nowMs = Date.now()) {
  const m = /^([A-Za-z0-9_-]{20,600})\.([A-Za-z0-9_-]{43})$/.exec(typeof token === "string" ? token.trim() : "");
  if (!m) return false;
  const actual = Buffer.from(m[2], "base64url");
  const expected = mac(m[1], secret);
  if (actual.length !== expected.length || !crypto.timingSafeEqual(actual, expected)) return false;
  let claims;
  try {
    claims = JSON.parse(Buffer.from(m[1], "base64url").toString("utf8"));
  } catch {
    return false;
  }
  const nowSec = Math.floor(nowMs / 1000);
  return (
    claims.uid === uid &&
    claims.kid === keyBinding(pubKeyB64u) &&
    Number.isFinite(claims.iat) &&
    claims.iat <= nowSec + MAX_CLOCK_SKEW_SEC &&
    Number.isFinite(claims.exp) &&
    claims.exp > nowSec
  );
}

export function hasSessionHeader(req) {
  return Boolean(String(req.headers?.["x-nexus-session"] || "").trim());
}

/**
 * The only way to get a trusted uid: a request signed by the device key plus a session that
 * proves Telegram confirmed this uid for that key. A bare X-Nexus-Uid is just a claim.
 */
export function authenticate(req, canonicalPath, bodyBuf, session, nowMs = Date.now()) {
  if (!session) {
    return { ok: false, status: 503, code: "verification_not_configured", error: "Ownership check not configured" };
  }
  const auth = verifyRequestAuth(req, canonicalPath, bodyBuf, nowMs);
  if (!auth.ok) return { ...auth, code: "bad_request_signature" };
  if (!isSessionValid(req.headers["x-nexus-session"], auth.uid, auth.pubKeyB64u, session.secret, nowMs)) {
    return { ok: false, status: 401, code: "session_required", error: "Telegram confirmation required" };
  }
  return auth;
}

export function sendAuthError(res, auth) {
  res.status(auth.status).json({ error: auth.error, code: auth.code });
}
