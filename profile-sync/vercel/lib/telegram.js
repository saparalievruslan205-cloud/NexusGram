import crypto from "node:crypto";
import { parseUid } from "./auth.js";

// Telegram's production Ed25519 key for third-party initData validation:
// https://core.telegram.org/bots/webapps#validating-data-for-third-party-use
const TELEGRAM_PUBLIC_KEY_HEX = "e7bf03a2fa4602af4580703d88dda5bb59f32ed8b02a56c187fe7d34caed242d";
const ED25519_SPKI_PREFIX = Buffer.from("302a300506032b6570032100", "hex");
const MAX_INIT_DATA_LENGTH = 8192;
const MAX_INIT_DATA_AGE_SEC = 600;
const MAX_CLOCK_SKEW_SEC = 60;

export const KEY_BINDING_PREFIX = "nx1_";

/**
 * Value the app passes to Telegram as start_param. Telegram signs it together with the user id,
 * so a signed payload is only useful to the device key it was requested for.
 */
export function keyBinding(pubKeyB64u) {
  const der = Buffer.from(pubKeyB64u, "base64url");
  return KEY_BINDING_PREFIX + crypto.createHash("sha256").update(der).digest("base64url");
}

export function telegramPublicKey(hex = TELEGRAM_PUBLIC_KEY_HEX) {
  return crypto.createPublicKey({
    key: Buffer.concat([ED25519_SPKI_PREFIX, Buffer.from(hex, "hex")]),
    format: "der",
    type: "spki",
  });
}

const DEFAULT_PUBLIC_KEY = telegramPublicKey();

/** Verifies that Telegram itself signed this Mini App payload for our bot. */
export function verifyInitData(initData, { botId, nowMs = Date.now(), publicKey = DEFAULT_PUBLIC_KEY }) {
  const fail = (error) => ({ ok: false, error });
  if (typeof initData !== "string" || initData.length === 0 || initData.length > MAX_INIT_DATA_LENGTH) {
    return fail("Invalid initData");
  }

  const fields = new Map();
  for (const [key, value] of new URLSearchParams(initData)) {
    if (fields.has(key)) return fail("Duplicate initData field");
    fields.set(key, value);
  }

  const signature = fields.get("signature");
  if (!signature || !/^[A-Za-z0-9_-]{80,96}={0,2}$/.test(signature)) {
    return fail("Missing Telegram signature");
  }

  const dataCheckString =
    `${botId}:WebAppData\n` +
    [...fields.entries()]
      .filter(([key]) => key !== "hash" && key !== "signature")
      .sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0))
      .map(([key, value]) => `${key}=${value}`)
      .join("\n");

  let valid = false;
  try {
    valid = crypto.verify(null, Buffer.from(dataCheckString, "utf8"), publicKey, Buffer.from(signature, "base64url"));
  } catch {
    valid = false;
  }
  if (!valid) return fail("Telegram signature verification failed");

  const authDateRaw = fields.get("auth_date") || "";
  const authDate = /^[0-9]{9,12}$/.test(authDateRaw) ? Number(authDateRaw) : NaN;
  const nowSec = Math.floor(nowMs / 1000);
  if (!Number.isFinite(authDate) || nowSec - authDate > MAX_INIT_DATA_AGE_SEC || authDate - nowSec > MAX_CLOCK_SKEW_SEC) {
    return fail("initData expired");
  }

  let uid = null;
  try {
    uid = parseUid(JSON.parse(fields.get("user") || "null")?.id);
  } catch {
    uid = null;
  }
  if (!uid) return fail("initData has no user");

  return { ok: true, uid, startParam: fields.get("start_param") || "" };
}
