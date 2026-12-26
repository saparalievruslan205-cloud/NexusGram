/**
 * NexusGram Stateless Zero-Knowledge WebPush -> FCM Relay (Vercel Serverless Function)
 *
 * Route: POST /v1/fcm/<base64url-fcm-token>[?mode=wake]
 * Environment variables (set in Vercel Project Settings -> Environment Variables):
 *   FIREBASE_PROJECT_ID
 *   FIREBASE_CLIENT_EMAIL
 *   FIREBASE_PRIVATE_KEY
 */

import crypto from "node:crypto";

const GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token";
const FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
const MAX_BODY_BYTES = 4096;
const MAX_FCM_B64_BODY_CHARS = 3200;

let cachedAccessToken = null;
let cachedTokenExpiresAtMs = 0;

export const config = {
  api: {
    bodyParser: false,
  },
};

function base64UrlEncode(buf) {
  return Buffer.from(buf).toString("base64url");
}

function extractRawTokenParam(req) {
  if (req.query && typeof req.query.token === "string" && req.query.token.length > 0) {
    return req.query.token;
  }
  const urlStr = typeof req.url === "string" ? req.url : "";
  const parsed = new URL(urlStr, "https://relay.local");
  const fromQuery = parsed.searchParams.get("token");
  if (fromQuery) {
    return fromQuery;
  }
  const match = /^\/(?:api\/)?v1\/fcm\/([A-Za-z0-9_-]{24,700})$/.exec(parsed.pathname);
  return match ? match[1] : null;
}

function decodeRouteToken(rawParam) {
  if (typeof rawParam !== "string" || !/^[A-Za-z0-9_-]{24,700}$/.test(rawParam)) {
    return null;
  }
  try {
    const token = Buffer.from(rawParam, "base64url").toString("utf8").trim();
    if (token.length < 20 || token.length > 512 || !/^[A-Za-z0-9:_.-]+$/.test(token)) {
      return null;
    }
    return token;
  } catch {
    return null;
  }
}

async function readRawBody(req, maxBytes) {
  const chunks = [];
  let total = 0;
  for await (const chunk of req) {
    total += chunk.length;
    if (total > maxBytes) {
      return null;
    }
    chunks.push(chunk);
  }
  return Buffer.concat(chunks);
}

async function getGoogleAccessToken() {
  const nowMs = Date.now();
  if (cachedAccessToken && nowMs < cachedTokenExpiresAtMs - 300_000) {
    return cachedAccessToken;
  }
  const nowSec = Math.floor(nowMs / 1000);
  const header = base64UrlEncode(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claim = base64UrlEncode(
    JSON.stringify({
      iss: process.env.FIREBASE_CLIENT_EMAIL,
      scope: FCM_SCOPE,
      aud: GOOGLE_TOKEN_URL,
      iat: nowSec,
      exp: nowSec + 3600,
    })
  );
  const unsignedJwt = `${header}.${claim}`;
  const privateKey = (process.env.FIREBASE_PRIVATE_KEY || "").replace(/\\n/g, "\n");
  const signer = crypto.createSign("RSA-SHA256");
  signer.update(unsignedJwt);
  signer.end();
  const signature = signer.sign(privateKey, "base64url");
  const assertion = `${unsignedJwt}.${signature}`;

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

export default async function handler(req, res) {
  if (req.method !== "POST") {
    res.status(405).end("Method Not Allowed");
    return;
  }

  if (
    !process.env.FIREBASE_PROJECT_ID ||
    !process.env.FIREBASE_CLIENT_EMAIL ||
    !process.env.FIREBASE_PRIVATE_KEY
  ) {
    res.status(503).end("Relay not configured");
    return;
  }

  const rawTokenParam = extractRawTokenParam(req);
  const fcmToken = decodeRouteToken(rawTokenParam);
  if (!fcmToken) {
    res.status(404).end("Invalid WebPush endpoint");
    return;
  }

  const rawBody = await readRawBody(req, MAX_BODY_BYTES);
  if (rawBody === null) {
    res.status(413).end("Payload Too Large");
    return;
  }

  const parsedUrl = new URL(typeof req.url === "string" ? req.url : "/", "https://relay.local");
  const wakeOnly = (req.query && req.query.mode === "wake") || parsedUrl.searchParams.get("mode") === "wake";
  const bodyB64 = rawBody.length > 0 ? rawBody.toString("base64url") : "";
  const forceWake = wakeOnly || bodyB64.length === 0 || bodyB64.length > MAX_FCM_B64_BODY_CHARS;

  const data = forceWake
    ? { nexus_wp: "1", mode: "wake" }
    : {
        nexus_wp: "1",
        mode: "e2ee",
        body: bodyB64,
        ...(req.headers["content-encoding"] ? { ce: String(req.headers["content-encoding"]).slice(0, 64) } : {}),
        ...(req.headers["encryption"] ? { enc: String(req.headers["encryption"]).slice(0, 512) } : {}),
        ...(req.headers["crypto-key"] ? { ck: String(req.headers["crypto-key"]).slice(0, 512) } : {}),
      };

  const parsedTtl = Number.parseInt(String(req.headers["ttl"] || ""), 10);
  const ttlSeconds = Number.isFinite(parsedTtl) && parsedTtl >= 0 ? Math.min(parsedTtl, 2419200) : 86400;

  let accessToken;
  try {
    accessToken = await getGoogleAccessToken();
  } catch {
    res.status(502).end("Upstream auth error");
    return;
  }

  const fcmUrl = `https://fcm.googleapis.com/v1/projects/${encodeURIComponent(process.env.FIREBASE_PROJECT_ID)}/messages:send`;
  const fcmResp = await fetch(fcmUrl, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${accessToken}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({
      message: {
        token: fcmToken,
        data,
        android: {
          priority: "HIGH",
          ttl: `${ttlSeconds}s`,
        },
      },
    }),
  });

  if (fcmResp.ok) {
    res.status(201).end();
    return;
  }

  const errText = await fcmResp.text();
  if (fcmResp.status === 404 || errText.includes("UNREGISTERED") || errText.includes("INVALID_ARGUMENT")) {
    res.status(410).end();
    return;
  }
  if (fcmResp.status === 429) {
    res.status(429).end("Too Many Requests");
    return;
  }
  res.status(502).end("FCM forwarding failed");
}
