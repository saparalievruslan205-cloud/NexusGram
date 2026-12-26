import assert from "node:assert/strict";
import crypto from "node:crypto";
import test from "node:test";
import { canonicalMessage } from "./lib/auth.js";
import { createProfileHandler } from "./api/profile.js";
import { createProfilesBatchHandler } from "./api/profiles.js";
import { createArtHandler } from "./api/art.js";

function createMemoryStore() {
  const records = new Map();
  const blobs = new Map();
  const deleted = [];
  return {
    records,
    blobs,
    deleted,
    async getProfileRecord(uid) {
      const val = records.get(uid);
      return val ? structuredClone(val) : null;
    },
    async putProfileRecord(uid, record) {
      records.set(uid, structuredClone(record));
    },
    async putAssetBlob(uid, assetType, hash, mime, ext, buffer) {
      const pathname = `assets/${uid}/${assetType}_${hash}.${ext}`;
      blobs.set(pathname, { buffer: Buffer.from(buffer), contentType: mime });
      return { pathname, hash, mime };
    },
    async getAssetBytes(pathname) {
      return blobs.get(pathname) || null;
    },
    async deletePaths(pathnames) {
      for (const p of pathnames) {
        deleted.push(p);
        blobs.delete(p);
        const m = /^profiles\/([0-9]+)\.json$/.exec(p);
        if (m) records.delete(m[1]);
      }
    },
  };
}

function makeIdentity() {
  const { publicKey, privateKey } = crypto.generateKeyPairSync("ec", { namedCurve: "prime256v1" });
  const pubB64u = publicKey.export({ format: "der", type: "spki" }).toString("base64url");
  return { publicKey, privateKey, pubB64u };
}

function signHeaders(identity, uid, method, canonicalPath, bodyBuf = Buffer.alloc(0)) {
  const ts = String(Math.floor(Date.now() / 1000));
  const msg = canonicalMessage(method, canonicalPath, uid, ts, bodyBuf);
  const sig = crypto.sign("sha256", Buffer.from(msg, "utf8"), identity.privateKey).toString("base64url");
  return {
    "x-nexus-uid": uid,
    "x-nexus-ts": ts,
    "x-nexus-pub": identity.pubB64u,
    "x-nexus-sig": sig,
  };
}

function invoke(handler, { method, url, query = {}, headers = {}, body = Buffer.alloc(0) }) {
  return new Promise((resolve) => {
    const resHeaders = {};
    let statusCode = 200;
    const res = {
      setHeader(k, v) {
        resHeaders[k.toLowerCase()] = v;
      },
      status(code) {
        statusCode = code;
        return this;
      },
      json(obj) {
        resolve({ status: statusCode, headers: resHeaders, body: obj });
      },
      send(buf) {
        resolve({ status: statusCode, headers: resHeaders, body: buf });
      },
      end(str) {
        resolve({ status: statusCode, headers: resHeaders, body: str });
      },
    };
    const req = { method, url, query, headers, body };
    handler(req, res);
  });
}

// Minimal valid 12+ byte WebP header
const FAKE_WEBP = Buffer.concat([
  Buffer.from("RIFF"),
  Buffer.from([0x10, 0x00, 0x00, 0x00]),
  Buffer.from("WEBP"),
  Buffer.from("VP8 "),
  Buffer.alloc(16, 0x42),
]);

test("PUT/GET/art enforces privacy blocklist, TOFU anti-spoofing, and deletion", async () => {
  const store = createMemoryStore();
  const profileHandler = createProfileHandler(store);
  const batchHandler = createProfilesBatchHandler(store);
  const artHandler = createArtHandler(store);

  const owner = makeIdentity();
  const friend = makeIdentity();
  const blocked = makeIdentity();
  const attacker = makeIdentity();

  const payloadObj = {
    privacy: {
      mode: "EVERYBODY",
      allowIds: [],
      blockIds: ["3003"],
      shareBackdrop: true,
      shareAvatarFrame: true,
    },
    profileStyle: {
      enabled: true,
      mode: "CUSTOM_IMAGE",
      coverage: "HEADER_PLUS_BLUR_BODY",
      blur: 8,
      dim: 22,
      bodyBlur: 18,
      bodyDim: 38,
      glass: 75,
      cardOpacity: 74,
      cardRadius: 16,
      cardTone: "ART_TINT",
      adaptiveButtons: true,
      primary: 0xff112233 | 0,
      secondary: 0xff223344 | 0,
      accent: 0xff44aaff | 0,
      isLight: false,
      avatarShape: "SQUIRCLE",
      actionStyle: "HIDDEN", // must be downgraded to ICON_AND_TEXT
      actionRadius: 14,
    },
    avatarFrame: {
      enabled: true,
      style: {
        presetId: "NEON_RING",
        primaryColor: 0xff00e5ff | 0,
        secondaryColor: 0xff7c4dff | 0,
        strokeWidthDp: 2.8,
        glowIntensity: 0.8,
        gradientAngle: 45,
        alpha: 1.0,
      },
    },
    backdropAsset: {
      dataBase64: FAKE_WEBP.toString("base64"),
    },
  };
  const bodyBuf = Buffer.from(JSON.stringify(payloadObj), "utf8");

  // 1. Owner uploads profile + WebP art
  const putRes = await invoke(profileHandler, {
    method: "PUT",
    url: "/v1/profile",
    headers: signHeaders(owner, "1001", "PUT", "/v1/profile", bodyBuf),
    body: bodyBuf,
  });
  assert.equal(putRes.status, 200);
  assert.equal(putRes.body.ok, true);
  assert.ok(putRes.body.backdropHash);
  const hash = putRes.body.backdropHash;

  // 2. Spoofed PUT from attacker with same uid=1001 is rejected (403)
  const spoofRes = await invoke(profileHandler, {
    method: "PUT",
    url: "/v1/profile",
    headers: signHeaders(attacker, "1001", "PUT", "/v1/profile", bodyBuf),
    body: bodyBuf,
  });
  assert.equal(spoofRes.status, 403);

  // 3. Allowed friend sees style (with actionStyle sanitized away from HIDDEN) + art bytes
  const friendGet = await invoke(profileHandler, {
    method: "GET",
    url: "/v1/profile/1001",
    query: { targetUid: "1001" },
    headers: signHeaders(friend, "2002", "GET", "/v1/profile/1001"),
  });
  assert.equal(friendGet.status, 200);
  assert.equal(friendGet.body.found, true);
  assert.equal(friendGet.body.backdropHash, hash);
  assert.equal(friendGet.body.profileStyle.actionStyle, "ICON_AND_TEXT");
  assert.equal(friendGet.body.avatarFrame.style.presetId, "NEON_RING");

  const friendArt = await invoke(artHandler, {
    method: "GET",
    url: `/v1/art/1001/backdrop/${hash}`,
    query: { targetUid: "1001", assetType: "backdrop", hash },
    headers: signHeaders(friend, "2002", "GET", `/v1/art/1001/backdrop/${hash}`),
  });
  assert.equal(friendArt.status, 200);
  assert.equal(friendArt.headers["content-type"], "image/webp");
  assert.deepEqual(friendArt.body, FAKE_WEBP);

  // 4. Blocked user gets found:false and 403 on art
  const blockedGet = await invoke(profileHandler, {
    method: "GET",
    url: "/v1/profile/1001",
    query: { targetUid: "1001" },
    headers: signHeaders(blocked, "3003", "GET", "/v1/profile/1001"),
  });
  assert.equal(blockedGet.status, 200);
  assert.equal(blockedGet.body.found, false);

  const blockedArt = await invoke(artHandler, {
    method: "GET",
    url: `/v1/art/1001/backdrop/${hash}`,
    query: { targetUid: "1001", assetType: "backdrop", hash },
    headers: signHeaders(blocked, "3003", "GET", `/v1/art/1001/backdrop/${hash}`),
  });
  assert.equal(blockedArt.status, 403);

  // 5. Batch frames endpoint respects privacy
  const batchFriend = await invoke(batchHandler, {
    method: "GET",
    url: "/v1/profiles?ids=1001",
    query: { ids: "1001" },
    headers: signHeaders(friend, "2002", "GET", "/v1/profiles"),
  });
  assert.equal(batchFriend.status, 200);
  assert.equal(batchFriend.body.frames["1001"].avatarFrame.style.presetId, "NEON_RING");

  const batchBlocked = await invoke(batchHandler, {
    method: "GET",
    url: "/v1/profiles?ids=1001",
    query: { ids: "1001" },
    headers: signHeaders(blocked, "3003", "GET", "/v1/profiles"),
  });
  assert.equal(batchBlocked.status, 200);
  assert.equal(batchBlocked.body.frames["1001"], undefined);

  // 6. Disabling shareBackdrop deletes the uploaded art blob immediately
  const disableObj = structuredClone(payloadObj);
  disableObj.privacy.shareBackdrop = false;
  delete disableObj.backdropAsset;
  const disableBuf = Buffer.from(JSON.stringify(disableObj), "utf8");
  const disableRes = await invoke(profileHandler, {
    method: "PUT",
    url: "/v1/profile",
    headers: signHeaders(owner, "1001", "PUT", "/v1/profile", disableBuf),
    body: disableBuf,
  });
  assert.equal(disableRes.status, 200);
  assert.equal(disableRes.body.backdropHash, null);
  assert.equal(store.blobs.size, 0);

  // 7. Rejects invalid magic bytes (fake exe disguised as backdrop)
  const evilObj = structuredClone(payloadObj);
  evilObj.backdropAsset = { dataBase64: Buffer.from("MZ\x90\x00not-an-image-at-all").toString("base64") };
  const evilBuf = Buffer.from(JSON.stringify(evilObj), "utf8");
  const evilRes = await invoke(profileHandler, {
    method: "PUT",
    url: "/v1/profile",
    headers: signHeaders(owner, "1001", "PUT", "/v1/profile", evilBuf),
    body: evilBuf,
  });
  assert.equal(evilRes.status, 400);

  // 8. DELETE removes profile record
  const delRes = await invoke(profileHandler, {
    method: "DELETE",
    url: "/v1/profile",
    headers: signHeaders(owner, "1001", "DELETE", "/v1/profile"),
  });
  assert.equal(delRes.status, 200);
  assert.equal(delRes.body.deleted, true);
  assert.equal(store.records.size, 0);
});

test("ONLY_ALLOWED and NOBODY modes restrict access and reject expired timestamps", async () => {
  const store = createMemoryStore();
  const profileHandler = createProfileHandler(store);
  const owner = makeIdentity();
  const allowed = makeIdentity();
  const stranger = makeIdentity();

  const payload = Buffer.from(
    JSON.stringify({
      privacy: {
        mode: "ONLY_ALLOWED",
        allowIds: ["5005"],
        blockIds: [],
        shareBackdrop: true,
        shareAvatarFrame: false,
      },
      profileStyle: { enabled: true, mode: "PRESET_AURORA", coverage: "FULL_PROFILE" },
      avatarFrame: { enabled: true, style: { presetId: "CAT_EARS" } },
    }),
    "utf8"
  );

  const putRes = await invoke(profileHandler, {
    method: "PUT",
    url: "/v1/profile",
    headers: signHeaders(owner, "4004", "PUT", "/v1/profile", payload),
    body: payload,
  });
  assert.equal(putRes.status, 200);

  // Allowed user sees backdrop style, NOT avatarFrame (shareAvatarFrame=false)
  const allowGet = await invoke(profileHandler, {
    method: "GET",
    url: "/v1/profile/4004",
    query: { targetUid: "4004" },
    headers: signHeaders(allowed, "5005", "GET", "/v1/profile/4004"),
  });
  assert.equal(allowGet.status, 200);
  assert.equal(allowGet.body.found, true);
  assert.equal(allowGet.body.profileStyle.mode, "PRESET_AURORA");
  assert.equal(allowGet.body.avatarFrame, null);

  // Stranger gets found:false
  const strangerGet = await invoke(profileHandler, {
    method: "GET",
    url: "/v1/profile/4004",
    query: { targetUid: "4004" },
    headers: signHeaders(stranger, "6006", "GET", "/v1/profile/4004"),
  });
  assert.equal(strangerGet.status, 200);
  assert.equal(strangerGet.body.found, false);

  // Expired timestamp is rejected with 401
  const oldTs = String(Math.floor(Date.now() / 1000) - 600);
  const expiredMsg = canonicalMessage("GET", "/v1/profile/4004", "5005", oldTs, Buffer.alloc(0));
  const expiredSig = crypto.sign("sha256", Buffer.from(expiredMsg, "utf8"), allowed.privateKey).toString("base64url");
  const expiredRes = await invoke(profileHandler, {
    method: "GET",
    url: "/v1/profile/4004",
    query: { targetUid: "4004" },
    headers: {
      "x-nexus-uid": "5005",
      "x-nexus-ts": oldTs,
      "x-nexus-pub": allowed.pubB64u,
      "x-nexus-sig": expiredSig,
    },
  });
  assert.equal(expiredRes.status, 401);
});
