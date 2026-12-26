import crypto from "node:crypto";

const MAX_CLOCK_SKEW_SEC = 300;
const UID_RE = /^[1-9][0-9]{0,18}$/;
const HASH_RE = /^[a-f0-9]{16,64}$/;

export function parseUid(raw) {
  if (raw === null || raw === undefined) return null;
  const s = String(raw).trim();
  return UID_RE.test(s) ? s : null;
}

export function parseHash(raw) {
  if (typeof raw !== "string") return null;
  const s = raw.trim().toLowerCase();
  return HASH_RE.test(s) ? s : null;
}

export function sha256Hex(buf) {
  return crypto.createHash("sha256").update(buf || Buffer.alloc(0)).digest("hex");
}

export function canonicalMessage(method, canonicalPath, uid, tsStr, bodyBuf) {
  const hashHex = sha256Hex(bodyBuf);
  return `${String(method).toUpperCase()}\n${canonicalPath}\n${uid}\n${tsStr}\n${hashHex}`;
}

export function verifyRequestAuth(req, canonicalPath, bodyBuf, nowMs = Date.now()) {
  const headers = req.headers || {};
  const uid = parseUid(headers["x-nexus-uid"]);
  if (!uid) {
    return { ok: false, status: 401, error: "Invalid X-Nexus-Uid" };
  }

  const tsRaw = String(headers["x-nexus-ts"] || "").trim();
  if (!/^[0-9]{9,12}$/.test(tsRaw)) {
    return { ok: false, status: 401, error: "Invalid X-Nexus-Ts" };
  }
  const tsSec = Number.parseInt(tsRaw, 10);
  const nowSec = Math.floor(nowMs / 1000);
  if (!Number.isFinite(tsSec) || Math.abs(nowSec - tsSec) > MAX_CLOCK_SKEW_SEC) {
    return { ok: false, status: 401, error: "Timestamp expired" };
  }

  const pubB64u = String(headers["x-nexus-pub"] || "").trim();
  const sigB64u = String(headers["x-nexus-sig"] || "").trim();
  if (!/^[A-Za-z0-9_-]{60,220}$/.test(pubB64u) || !/^[A-Za-z0-9_-]{60,200}$/.test(sigB64u)) {
    return { ok: false, status: 401, error: "Invalid signature headers" };
  }

  let pubKey;
  let canonicalPubB64u;
  try {
    const pubDer = Buffer.from(pubB64u, "base64url");
    if (pubDer.length < 64 || pubDer.length > 160) {
      return { ok: false, status: 401, error: "Invalid public key length" };
    }
    pubKey = crypto.createPublicKey({ key: pubDer, format: "der", type: "spki" });
    if (pubKey.asymmetricKeyType !== "ec" || pubKey.asymmetricKeyDetails?.namedCurve !== "prime256v1") {
      return { ok: false, status: 401, error: "Unsupported key curve" };
    }
    canonicalPubB64u = pubKey.export({ format: "der", type: "spki" }).toString("base64url");
  } catch {
    return { ok: false, status: 401, error: "Malformed public key" };
  }

  let sigBuf;
  try {
    sigBuf = Buffer.from(sigB64u, "base64url");
  } catch {
    return { ok: false, status: 401, error: "Malformed signature" };
  }

  const message = canonicalMessage(req.method || "GET", canonicalPath, uid, tsRaw, bodyBuf);
  let valid = false;
  try {
    valid = crypto.verify("sha256", Buffer.from(message, "utf8"), pubKey, sigBuf);
  } catch {
    valid = false;
  }
  if (!valid) {
    return { ok: false, status: 401, error: "Signature verification failed" };
  }

  return { ok: true, uid, pubKeyB64u: canonicalPubB64u };
}

export async function readRawBody(req, maxBytes) {
  if (Buffer.isBuffer(req.body)) {
    return req.body.length <= maxBytes ? req.body : null;
  }
  if (typeof req.body === "string") {
    const buf = Buffer.from(req.body, "utf8");
    return buf.length <= maxBytes ? buf : null;
  }
  const chunks = [];
  let total = 0;
  for await (const chunk of req) {
    const buf = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
    total += buf.length;
    if (total > maxBytes) {
      return null;
    }
    chunks.push(buf);
  }
  return Buffer.concat(chunks);
}
