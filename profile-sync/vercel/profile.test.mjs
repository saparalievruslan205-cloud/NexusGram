import assert from "node:assert/strict";
import test from "node:test";
import { issueSession, readSessionConfig } from "./lib/session.js";
import { keyBinding } from "./lib/telegram.js";
import {
  BOT_ID,
  FAKE_WEBP,
  SESSION,
  confirmedDevice,
  createApp,
  createMemoryStore,
  makeDevice,
  makeInitData,
  samplePayload,
} from "./test-helpers.mjs";

const OWNER = "1001";
const FRIEND = "2002";
const BLOCKED = "3003";

async function setup(options) {
  const store = createMemoryStore();
  const app = createApp(store, options);
  return { store, app, owner: await confirmedDevice(app, OWNER) };
}

test("only an account confirmed by Telegram gets a session", async (t) => {
  const app = createApp(createMemoryStore());
  const device = makeDevice(OWNER);
  const refused = {
    "signed by someone else": { forged: true },
    "another person's confirmation": { uid: FRIEND },
    "issued for another bot": { botId: "7000000002" },
    "issued for another device key": { device: makeDevice(OWNER) },
    "opened without a device key": { startParam: "" },
    "too old": { ageSec: 3600 },
    "from the future": { ageSec: -3600 },
    "not init data at all": { initData: "user=1" },
    missing: { initData: "" },
  };
  for (const [name, overrides] of Object.entries(refused)) {
    await t.test(name, async () => {
      const res = await app.confirm(device, overrides);
      assert.equal(res.status, 403);
      assert.equal(device.token, null);
    });
  }
  await t.test("edited after signing", async () => {
    const initData = makeInitData({ uid: FRIEND, device }).replace(FRIEND, OWNER);
    assert.equal((await app.confirm(device, { initData })).status, 403);
  });
  await t.test("repeated fields", async () => {
    const initData = `${makeInitData({ uid: OWNER, device })}&user=1`;
    assert.equal((await app.confirm(device, { initData })).status, 403);
  });
  await t.test("genuine", async () => {
    assert.equal((await app.confirm(device)).status, 200);
    assert.ok(device.token);
  });
});

test("claiming someone's uid opens nothing", async () => {
  const { store, app, owner } = await setup();
  const hash = (await app.put(owner, samplePayload({ mode: "NOBODY" }))).body.backdropHash;
  assert.equal(hash, null, "hidden profiles keep no image on the server");
  const friend = await confirmedDevice(app, FRIEND);
  const shown = await app.put(owner, samplePayload({ mode: "ONLY_ALLOWED", allowIds: [FRIEND] }));
  const image = shown.body.backdropHash;
  assert.equal((await app.view(friend, OWNER)).body.found, true);

  const stranger = await confirmedDevice(app, "6006");
  const before = structuredClone(store.records.get(OWNER));
  for (const claimed of [OWNER, FRIEND]) {
    // Own valid session, no session, and a session signed with a guessed secret.
    for (const token of [stranger.token, null, issueSession(claimed, stranger.pub, "guess".padEnd(40, "x")).token]) {
      const as = { uid: claimed, token };
      assert.notEqual((await app.view(stranger, OWNER, as)).body.found, true);
      assert.equal((await app.art(stranger, OWNER, "backdrop", image, as)).status, 401);
      assert.deepEqual((await app.frames(stranger, [OWNER], as)).body.frames ?? {}, {});
      assert.equal((await app.put(stranger, samplePayload(), as)).status, 401);
      assert.equal((await app.remove(stranger, as)).status, 401);
    }
  }
  assert.deepEqual(store.records.get(OWNER), before);

  const stolen = { ...stranger, token: friend.token, uid: FRIEND };
  assert.notEqual((await app.view(stolen, OWNER)).body.found, true, "a session is useless without its device key");
});

test("a blocked person stays blocked and can't look anonymously", async () => {
  const { app, owner } = await setup();
  const image = (await app.put(owner, samplePayload({ blockIds: [BLOCKED] }))).body.backdropHash;
  const friend = await confirmedDevice(app, FRIEND);
  const blocked = await confirmedDevice(app, BLOCKED);

  const seen = (await app.view(friend, OWNER)).body;
  assert.equal(seen.profileStyle.actionStyle, "ICON_AND_TEXT");
  assert.equal((await app.frames(friend, [OWNER])).body.frames[OWNER].avatarFrame.style.presetId, "NEON_RING");
  const art = await app.art(friend, OWNER, "backdrop", image);
  assert.equal(art.headers["content-type"], "image/webp");
  assert.deepEqual(art.body, FAKE_WEBP);

  for (const as of [{}, { token: null }, { uid: "4444" }, { uid: "4444", token: null }]) {
    assert.notEqual((await app.view(blocked, OWNER, as)).body.found, true);
    assert.notEqual((await app.art(blocked, OWNER, "backdrop", image, as)).status, 200);
    assert.equal((await app.frames(blocked, [OWNER], as)).body.frames?.[OWNER], undefined);
  }
});

test("a uid occupied before confirmation existed goes back to its owner", async () => {
  const store = createMemoryStore();
  const app = createApp(store);
  store.blobs.set("assets/1001/old.webp", { buffer: FAKE_WEBP, contentType: "image/webp" });
  store.records.set(OWNER, {
    uid: OWNER,
    ownerPubKey: "squatter",
    privacy: samplePayload().privacy,
    profileStyle: samplePayload().profileStyle,
    avatarFrame: samplePayload().avatarFrame,
    assets: { backdrop: { pathname: "assets/1001/old.webp", hash: "a".repeat(24), mime: "image/webp" } },
  });
  store.owners.add(OWNER);

  const friend = await confirmedDevice(app, FRIEND);
  assert.equal((await app.view(friend, OWNER)).body.found, false);
  assert.deepEqual((await app.frames(friend, [OWNER])).body.frames, {});
  assert.equal((await app.art(friend, OWNER, "backdrop", "a".repeat(24))).status, 403);

  const owner = await confirmedDevice(app, OWNER);
  const res = await app.put(owner, samplePayload({ image: null }));
  assert.equal(res.status, 200);
  assert.equal(res.body.backdropHash, null, "the squatter's image is not inherited");
  assert.equal(store.blobs.size, 0);
  assert.equal(store.records.get(OWNER).ownerPubKey, undefined);
});

test("reinstalled app and second phone keep control of the profile", async () => {
  const { store, app, owner } = await setup();
  const first = (await app.put(owner, samplePayload())).body.backdropHash;
  const secondPhone = await confirmedDevice(app, OWNER);
  const otherImage = Buffer.concat([FAKE_WEBP, Buffer.from([1])]);
  const second = await app.put(secondPhone, samplePayload({ image: otherImage }));
  assert.equal(second.status, 200);
  assert.equal(store.blobs.size, 1, "the replaced image is erased");

  // The first phone believes its image is still stored: it must be told to send it again.
  const stale = await app.put(owner, samplePayload({ image: null, expectedHashes: { backdrop: first } }));
  assert.equal(stale.status, 409);
  assert.deepEqual(stale.body.missing, ["backdrop"]);
  assert.equal(store.records.get(OWNER).assets.backdrop.hash, second.body.backdropHash, "nothing changed yet");

  assert.equal((await app.remove(secondPhone)).body.deleted, true);
  assert.equal(store.records.size + store.blobs.size + store.owners.size, 0);
});

test("turning sharing off erases the images, and failures are never reported as success", async () => {
  const { store, app, owner } = await setup();
  await app.put(owner, samplePayload());
  store.failDeletes = true;
  const hidden = samplePayload({ mode: "NOBODY", image: null });
  const res = await app.put(owner, hidden);
  assert.equal(res.body.cleanupPending, true);
  const friend = await confirmedDevice(app, FRIEND);
  assert.equal((await app.view(friend, OWNER)).body.found, false, "hidden at once even if erasing failed");
  assert.equal((await app.remove(owner)).status, 500);

  store.failDeletes = false;
  assert.equal((await app.put(owner, hidden)).body.cleanupPending, false);
  assert.equal(store.blobs.size, 0, "the next sync finishes the clean-up");
  assert.equal(store.owners.size, 0);
});

test("only the list used by the chosen mode is stored", async () => {
  const { store, app, owner } = await setup();
  const lists = { allowIds: [FRIEND], blockIds: [BLOCKED] };
  const stored = async (mode) => {
    await app.put(owner, samplePayload({ mode, ...lists }));
    const { allowIds, blockIds } = store.records.get(OWNER).privacy;
    return [allowIds, blockIds];
  };
  assert.deepEqual(await stored("EVERYBODY"), [[], [BLOCKED]]);
  assert.deepEqual(await stored("ONLY_ALLOWED"), [[FRIEND], []]);
  assert.deepEqual(await stored("NOBODY"), [[], []]);
  await stored("SOMETHING_NEW");
  assert.equal(store.records.get(OWNER).privacy.mode, "NOBODY", "an unknown mode hides instead of exposing");
});

test("a screen of 30 avatars costs one storage read, then none for a minute", async () => {
  let now = 1_000_000;
  const { store, app, owner } = await setup({ now: () => now });
  await app.put(owner, samplePayload());
  const friend = await confirmedDevice(app, FRIEND);
  const strangers = Array.from({ length: 30 }, (_, i) => String(5000 + i));
  store.reads.records = 0;

  await app.frames(friend, strangers);
  assert.deepEqual(store.reads, { records: 0, index: 1 });
  await app.frames(friend, [OWNER, ...strangers]);
  await app.frames(friend, [OWNER, ...strangers]);
  assert.deepEqual(store.reads, { records: 1, index: 1 });

  await app.put(owner, samplePayload({ mode: "NOBODY" }));
  now += 61_000;
  assert.deepEqual((await app.frames(friend, [OWNER])).body.frames, {}, "hiding a frame takes effect within a minute");
});

test("app versions without confirmation get empty answers and cost no reads", async () => {
  const { store, app, owner } = await setup();
  await app.put(owner, samplePayload());
  const old = makeDevice(FRIEND);
  store.reads.records = 0;
  assert.deepEqual((await app.call("batch", old, "GET", "/v1/profiles")).body, { frames: {} });
  assert.deepEqual((await app.view(old, OWNER)).body, { found: false });
  assert.deepEqual(store.reads, { records: 0, index: 0 });
});

test("without bot settings nothing is trusted", async () => {
  const store = createMemoryStore();
  const app = createApp(store, { session: null });
  const device = makeDevice(OWNER);
  assert.equal((await app.confirm(device)).status, 503);
  const token = issueSession(OWNER, device.pub, SESSION.secret).token;
  assert.equal((await app.put(device, samplePayload(), { token })).status, 503);
  assert.equal(store.records.size, 0);
  assert.equal(readSessionConfig({}), null);
  assert.equal(readSessionConfig({ NEXUS_TELEGRAM_BOT_ID: BOT_ID, NEXUS_SESSION_SECRET: "short" }), null);
  assert.ok(readSessionConfig({ NEXUS_TELEGRAM_BOT_ID: BOT_ID, NEXUS_SESSION_SECRET: SESSION.secret }));
});

test("expired sessions, stale requests, altered bodies and bad images are refused", async () => {
  const { store, app, owner } = await setup();
  const nowMs = Date.now();
  const expired = issueSession(OWNER, owner.pub, SESSION.secret, nowMs - 8 * 24 * 3600 * 1000).token;
  assert.equal((await app.put(owner, samplePayload(), { token: expired })).body.code, "session_required");
  assert.equal((await app.view(owner, OWNER, { tsSec: Math.floor(nowMs / 1000) - 600 })).status, 401);
  const tampered = Buffer.from(JSON.stringify({ ids: [FRIEND] }));
  assert.equal((await app.frames(owner, [OWNER], { tamper: tampered })).status, 401);
  assert.equal((await app.put(owner, samplePayload({ image: Buffer.from("MZ not an image at all") }))).status, 400);
  assert.equal(store.records.size, 0);
});

test("one account can't flood the storage with writes", async () => {
  const { app, owner } = await setup();
  let last;
  for (let i = 0; i < 61; i++) last = await app.put(owner, samplePayload());
  assert.equal(last.status, 429);
  assert.ok(Number(last.headers["retry-after"]) > 0);
});

test("the key fingerprint matches the one computed by the app", () => {
  // Same key and result as in NexusSocialSyncTest.java
  const key =
    "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEaxfR8uEsQkf4vOblY6RA8ncDfYEt6zOg9KE5RdiYwpZP40Li_hp_m47n60p8D54WK84zV2sxXs7LtkBoN79R9Q";
  assert.equal(keyBinding(key), "nx1_XNJS-wzokyQ2-vjM0QQJgbie5K1rn-niorfnGqyyfNM");
});

test("the server accepts every frame design the app offers", async () => {
  const { readFile } = await import("node:fs/promises");
  const java = "../../TMessagesProj/src/main/java/tw/nekomimi/nekogram/nexus/avatarframe/NexusAvatarFrameStyle.java";
  const source = await readFile(new URL(java, import.meta.url), "utf8");
  const appPresets = [...source.matchAll(/String PRESET_\w+ = "(\w+)"/g)].map((match) => match[1]);
  const validation = await readFile(new URL("./lib/validation.js", import.meta.url), "utf8");
  const list = /FRAME_PRESETS = new Set\(\[([^\]]*)\]/.exec(validation)[1];
  const serverPresets = [...list.matchAll(/"(\w+)"/g)].map((match) => match[1]);
  assert.ok(appPresets.length > 20);
  assert.deepEqual(serverPresets.sort(), appPresets.sort());
});
