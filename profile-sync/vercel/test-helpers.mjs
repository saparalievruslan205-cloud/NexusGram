import crypto from "node:crypto";
import { createArtHandler } from "./api/art.js";
import { createProfileHandler } from "./api/profile.js";
import { createProfilesBatchHandler } from "./api/profiles.js";
import { createSessionHandler } from "./api/session.js";
import { canonicalMessage } from "./lib/auth.js";
import { createRedis } from "./lib/redis.js";
import { SAVE_SCRIPT, createStore } from "./lib/store.js";
import { keyBinding } from "./lib/telegram.js";

export const BOT_ID = "7000000001";
export const STORAGE = { url: "https://fake.upstash.io", token: "test-only-token" };
export const SESSION = { botId: BOT_ID, secret: "test-only-secret-".padEnd(40, "x") };

// Stands in for Telegram's own signing key; the real one is never available to tests.
const telegram = crypto.generateKeyPairSync("ed25519");
const strangerSigner = crypto.generateKeyPairSync("ed25519");

export const FAKE_WEBP = Buffer.concat([
  Buffer.from("RIFF"),
  Buffer.from([0x10, 0x00, 0x00, 0x00]),
  Buffer.from("WEBP"),
  Buffer.from("VP8 "),
  Buffer.alloc(16, 0x42),
]);

/**
 * Stands in for Upstash behind its REST API, so the real storage code runs in tests. `commands`
 * lists what a real database would have been billed for.
 */
export function createFakeRedis() {
  const strings = new Map();
  const hashes = new Map();
  const run = {
    GET: (key) => strings.get(key) ?? null,
    MGET: (...keys) => keys.map((key) => strings.get(key) ?? null),
    HGET: (key, field) => hashes.get(key)?.get(field) ?? null,
    DEL: (...keys) => keys.filter((key) => [strings.delete(key), hashes.delete(key)].includes(true)).length,
    EVAL(script, keyCount, profile, images, previous, next, ...pairs) {
      if (script !== SAVE_SCRIPT || keyCount !== "2") throw new Error("ERR unknown script");
      if ((strings.get(profile) ?? "") !== previous) return 0;
      strings.set(profile, next);
      const fields = hashes.get(images) ?? new Map();
      for (let i = 0; i < pairs.length; i += 2) {
        if (pairs[i + 1] === "") fields.delete(pairs[i]);
        else fields.set(pairs[i], pairs[i + 1]);
      }
      // Redis keeps no empty hashes.
      if (fields.size > 0) hashes.set(images, fields);
      else hashes.delete(images);
      return 1;
    },
  };
  const db = {
    commands: [],
    /** An error text that makes every command fail. */
    failWith: null,
    /** Runs before each command, to let something happen in between. */
    before: null,
    async fetch(url, { method, headers, body }) {
      const reply = (status, value) => new Response(JSON.stringify(value), { status });
      if (url !== STORAGE.url || method !== "POST" || headers.Authorization !== `Bearer ${STORAGE.token}`) {
        return reply(401, { error: "WRONGPASS invalid or missing auth token" });
      }
      const command = JSON.parse(body);
      if (!command.every((part) => typeof part === "string")) return reply(400, { error: "ERR not a string" });
      if (db.failWith) return reply(400, { error: db.failWith });
      await db.before?.(command);
      db.commands.push(command[0]);
      return reply(200, { result: run[command[0]](...command.slice(1)) });
    },
    get size() {
      return strings.size + hashes.size;
    },
    record: (uid) => (strings.has(`profile:${uid}`) ? JSON.parse(strings.get(`profile:${uid}`)) : undefined),
    setRecord: (uid, record) => strings.set(`profile:${uid}`, JSON.stringify(record)),
    images: (uid) => Object.fromEntries([...(hashes.get(`images:${uid}`) ?? [])].map(([k, v]) => [k, JSON.parse(v)])),
  };
  db.store = createStore(createRedis(STORAGE, { fetch: db.fetch }));
  return db;
}

export function makeDevice(uid) {
  const { publicKey, privateKey } = crypto.generateKeyPairSync("ec", { namedCurve: "prime256v1" });
  return { uid, privateKey, pub: publicKey.export({ format: "der", type: "spki" }).toString("base64url"), token: null };
}

export function makeInitData({ uid, device, botId = BOT_ID, ageSec = 0, forged = false, startParam }) {
  const fields = {
    auth_date: String(Math.floor(Date.now() / 1000) - ageSec),
    query_id: "AAE",
    start_param: startParam ?? keyBinding(device.pub),
    user: JSON.stringify({ id: Number(uid), first_name: "Тест & Co", username: "someone" }),
  };
  const checkString =
    `${botId}:WebAppData\n` +
    Object.keys(fields)
      .sort()
      .map((k) => `${k}=${fields[k]}`)
      .join("\n");
  const key = forged ? strangerSigner.privateKey : telegram.privateKey;
  const signature = crypto.sign(null, Buffer.from(checkString), key).toString("base64url");
  return new URLSearchParams({ ...fields, signature, hash: "unused" }).toString();
}

export function createApp(store, { session = SESSION, now } = {}) {
  const handlers = {
    session: createSessionHandler(session, { telegramKey: telegram.publicKey }),
    profile: createProfileHandler(store, session),
    batch: createProfilesBatchHandler(store, session, now ? { now } : undefined),
    art: createArtHandler(store, session),
  };

  function call(handler, device, method, path, { body = Buffer.alloc(0), token = device.token, uid = device.uid, tsSec, tamper } = {}) {
    const ts = String(tsSec ?? Math.floor(Date.now() / 1000));
    const message = canonicalMessage(method, path, uid, ts, body);
    const headers = {
      "x-nexus-uid": uid,
      "x-nexus-ts": ts,
      "x-nexus-pub": device.pub,
      "x-nexus-sig": crypto.sign("sha256", Buffer.from(message), device.privateKey).toString("base64url"),
      ...(token ? { "x-nexus-session": token } : {}),
    };
    return new Promise((resolve) => {
      let status = 200;
      const resHeaders = {};
      const done = (value) => resolve({ status, headers: resHeaders, body: value });
      const res = {
        setHeader: (k, v) => (resHeaders[k.toLowerCase()] = v),
        status(code) {
          status = code;
          return this;
        },
        json: done,
        send: done,
      };
      handlers[handler]({ method, url: path, query: {}, headers, body: tamper ?? body }, res);
    });
  }

  const json = (value) => Buffer.from(JSON.stringify(value), "utf8");
  return {
    call,
    confirm: async (device, overrides = {}) => {
      const initData = overrides.initData ?? makeInitData({ uid: device.uid, device, ...overrides });
      const res = await call("session", device, "POST", "/v1/session", { body: json({ initData }), token: null });
      if (res.status === 200) device.token = res.body.token;
      return res;
    },
    put: (device, payload, options) => call("profile", device, "PUT", "/v1/profile", { body: json(payload), ...options }),
    remove: (device, options) => call("profile", device, "DELETE", "/v1/profile", options),
    view: (device, uid, options) => call("profile", device, "GET", `/v1/profile/${uid}`, options),
    art: (device, uid, type, hash, options) => call("art", device, "GET", `/v1/art/${uid}/${type}/${hash}`, options),
    frames: (device, ids, options) => call("batch", device, "POST", "/v1/profiles", { body: json({ ids }), ...options }),
  };
}

export async function confirmedDevice(app, uid) {
  const device = makeDevice(uid);
  const res = await app.confirm(device);
  if (res.status !== 200) throw new Error(`confirmation failed: ${res.status}`);
  return device;
}

export function samplePayload({ mode = "EVERYBODY", allowIds = [], blockIds = [], image = FAKE_WEBP, ...rest } = {}) {
  return {
    privacy: { mode, allowIds, blockIds, shareBackdrop: true, shareAvatarFrame: true },
    profileStyle: { enabled: true, mode: "CUSTOM_IMAGE", coverage: "FULL_PROFILE", actionStyle: "HIDDEN" },
    avatarFrame: { enabled: true, style: { presetId: "NEON_RING" } },
    ...(image ? { backdropAsset: { dataBase64: image.toString("base64") } } : {}),
    ...rest,
  };
}
