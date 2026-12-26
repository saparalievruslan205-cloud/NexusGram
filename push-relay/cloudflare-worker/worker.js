/**
 * NexusGram Stateless Zero-Knowledge WebPush -> FCM Relay (Cloudflare Worker)
 *
 * Security & privacy guarantees:
 * - 100% stateless: no database, no KV storage, no analytics, no payload/token logging.
 * - End-to-End Encrypted: Telegram encrypts every WebPush body with the device's local
 *   P-256 public key (p256dh) and auth secret before calling this relay. This worker
 *   never sees the private key and cannot decrypt message text, senders, or chat IDs.
 * - Optional Wake-Only mode (?mode=wake): drops ciphertext completely and sends only
 *   {"nexus_wp":"1","mode":"wake"} via high-priority FCM.
 *
 * Required Cloudflare Worker Secrets:
 *   FIREBASE_PROJECT_ID   - Firebase project ID from google-services.json
 *   FIREBASE_CLIENT_EMAIL - Service account email (firebase-adminsdk-...@...iam.gserviceaccount.com)
 *   FIREBASE_PRIVATE_KEY  - Service account PEM private key (PKCS#8)
 */

const GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token";
const FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
const MAX_BODY_BYTES = 4096;
const MAX_FCM_B64_BODY_CHARS = 3200;
const MIN_FCM_TOKEN_LEN = 20;
const MAX_FCM_TOKEN_LEN = 512;

let cachedAccessToken = null;
let cachedTokenExpiresAtMs = 0;
let cachedCryptoKey = null;
let cachedPemFingerprint = "";

export function base64UrlEncodeBytes(bytes) {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

export function base64UrlEncodeString(str) {
  return base64UrlEncodeBytes(new TextEncoder().encode(str));
}

export function base64UrlDecodeToString(input) {
  const normalized = input.replace(/-/g, "+").replace(/_/g, "/");
  const padLen = (4 - (normalized.length % 4)) % 4;
  const padded = normalized + "=".repeat(padLen);
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return new TextDecoder().decode(bytes);
}

export function parseRouteToken(pathname) {
  const match = /^\/v1\/fcm\/([A-Za-z0-9_-]{24,700})$/.exec(pathname);
  if (!match) {
    return null;
  }
  let token;
  try {
    token = base64UrlDecodeToString(match[1]).trim();
  } catch {
    return null;
  }
  if (token.length < MIN_FCM_TOKEN_LEN || token.length > MAX_FCM_TOKEN_LEN) {
    return null;
  }
  if (!/^[A-Za-z0-9:_.-]+$/.test(token)) {
    return null;
  }
  return token;
}

export function buildFcmDataMap(headers, rawBodyBytes, wakeOnlyRequested) {
  const bodyB64 = rawBodyBytes.length > 0 ? base64UrlEncodeBytes(rawBodyBytes) : "";
  const forceWake = wakeOnlyRequested || bodyB64.length === 0 || bodyB64.length > MAX_FCM_B64_BODY_CHARS;
  if (forceWake) {
    return {
      nexus_wp: "1",
      mode: "wake",
    };
  }
  const data = {
    nexus_wp: "1",
    mode: "e2ee",
    body: bodyB64,
  };
  const ce = headers.get("content-encoding");
  const enc = headers.get("encryption");
  const ck = headers.get("crypto-key");
  if (ce) data.ce = ce.slice(0, 64);
  if (enc) data.enc = enc.slice(0, 512);
  if (ck) data.ck = ck.slice(0, 512);
  return data;
}

export function parseTtlSeconds(ttlHeader) {
  const parsed = Number.parseInt(ttlHeader || "", 10);
  if (!Number.isFinite(parsed) || parsed < 0) {
    return 86400;
  }
  return Math.min(parsed, 2419200);
}

async function importPrivateKey(pem) {
  const normalizedPem = pem.replace(/\\n/g, "\n").trim();
  if (cachedCryptoKey && cachedPemFingerprint === normalizedPem.slice(0, 64) + normalizedPem.length) {
    return cachedCryptoKey;
  }
  const b64 = normalizedPem
    .replace(/-----BEGIN PRIVATE KEY-----/g, "")
    .replace(/-----END PRIVATE KEY-----/g, "")
    .replace(/\s+/g, "");
  const binary = atob(b64);
  const der = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    der[i] = binary.charCodeAt(i);
  }
  const key = await crypto.subtle.importKey(
    "pkcs8",
    der.buffer,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"]
  );
  cachedCryptoKey = key;
  cachedPemFingerprint = normalizedPem.slice(0, 64) + normalizedPem.length;
  return key;
}

async function getGoogleAccessToken(env) {
  const nowMs = Date.now();
  if (cachedAccessToken && nowMs < cachedTokenExpiresAtMs - 300_000) {
    return cachedAccessToken;
  }
  const nowSec = Math.floor(nowMs / 1000);
  const header = base64UrlEncodeString(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claim = base64UrlEncodeString(
    JSON.stringify({
      iss: env.FIREBASE_CLIENT_EMAIL,
      scope: FCM_SCOPE,
      aud: GOOGLE_TOKEN_URL,
      iat: nowSec,
      exp: nowSec + 3600,
    })
  );
  const unsignedJwt = `${header}.${claim}`;
  const key = await importPrivateKey(env.FIREBASE_PRIVATE_KEY);
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    key,
    new TextEncoder().encode(unsignedJwt)
  );
  const assertion = `${unsignedJwt}.${base64UrlEncodeBytes(new Uint8Array(signature))}`;

  const tokenResp = await fetch(GOOGLE_TOKEN_URL, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  if (!tokenResp.ok) {
    throw new Error(`OAuth token exchange failed: HTTP ${tokenResp.status}`);
  }
  const json = await tokenResp.json();
  cachedAccessToken = json.access_token;
  cachedTokenExpiresAtMs = nowMs + (Number(json.expires_in) || 3600) * 1000;
  return cachedAccessToken;
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "GET" && url.pathname === "/health") {
      return new Response(
        JSON.stringify({ ok: true, stateless: true, e2ee: true }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    }

    if (request.method !== "POST") {
      return new Response("Method Not Allowed", { status: 405 });
    }

    if (!env.FIREBASE_PROJECT_ID || !env.FIREBASE_CLIENT_EMAIL || !env.FIREBASE_PRIVATE_KEY) {
      return new Response("Relay not configured", { status: 503 });
    }

    const fcmToken = parseRouteToken(url.pathname);
    if (!fcmToken) {
      return new Response("Invalid WebPush endpoint", { status: 404 });
    }

    const contentLengthHeader = request.headers.get("content-length");
    if (contentLengthHeader && Number.parseInt(contentLengthHeader, 10) > MAX_BODY_BYTES) {
      return new Response("Payload Too Large", { status: 413 });
    }

    const rawBody = new Uint8Array(await request.arrayBuffer());
    if (rawBody.length > MAX_BODY_BYTES) {
      return new Response("Payload Too Large", { status: 413 });
    }

    const wakeOnly = url.searchParams.get("mode") === "wake";
    const fcmData = buildFcmDataMap(request.headers, rawBody, wakeOnly);
    const ttlSeconds = parseTtlSeconds(request.headers.get("ttl"));

    let accessToken;
    try {
      accessToken = await getGoogleAccessToken(env);
    } catch {
      return new Response("Upstream auth error", { status: 502 });
    }

    const fcmUrl = `https://fcm.googleapis.com/v1/projects/${encodeURIComponent(env.FIREBASE_PROJECT_ID)}/messages:send`;
    const fcmPayload = {
      message: {
        token: fcmToken,
        data: fcmData,
        android: {
          priority: "HIGH",
          ttl: `${ttlSeconds}s`,
        },
      },
    };

    const fcmResp = await fetch(fcmUrl, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${accessToken}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify(fcmPayload),
    });

    if (fcmResp.ok) {
      // RFC 8030 standard WebPush accepted response
      return new Response(null, { status: 201 });
    }

    const errText = await fcmResp.text();
    if (
      fcmResp.status === 404 ||
      errText.includes("UNREGISTERED") ||
      errText.includes("INVALID_ARGUMENT")
    ) {
      // RFC 8030: 410 Gone instructs Telegram to remove stale/uninstalled subscription
      return new Response(null, { status: 410 });
    }
    if (fcmResp.status === 429) {
      return new Response("Too Many Requests", { status: 429 });
    }
    return new Response("FCM forwarding failed", { status: 502 });
  },
};
