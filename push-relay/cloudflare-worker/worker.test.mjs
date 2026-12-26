import test from "node:test";
import assert from "node:assert/strict";
import worker, {
  base64UrlEncodeString,
  parseRouteToken,
  buildFcmDataMap,
  parseTtlSeconds,
} from "./worker.js";

test("parseRouteToken decodes valid FCM tokens including colons and dots", () => {
  const fcmToken = "fcm_prefix-123:APA91bExample.Token_9876543210";
  const path = `/v1/fcm/${base64UrlEncodeString(fcmToken)}`;
  assert.equal(parseRouteToken(path), fcmToken);
  assert.equal(parseRouteToken("/v1/fcm/short"), null);
  assert.equal(parseRouteToken("/wrong/path"), null);
});

test("buildFcmDataMap forwards E2EE ciphertext with headers or drops body in wake mode", () => {
  const headers = new Headers({
    "Content-Encoding": "aesgcm",
    Encryption: "salt=abc123",
    "Crypto-Key": "dh=xyz789",
  });
  const body = new Uint8Array([1, 2, 3, 4, 5, 6]);

  const e2ee = buildFcmDataMap(headers, body, false);
  assert.equal(e2ee.nexus_wp, "1");
  assert.equal(e2ee.mode, "e2ee");
  assert.equal(e2ee.ce, "aesgcm");
  assert.equal(e2ee.enc, "salt=abc123");
  assert.equal(e2ee.ck, "dh=xyz789");
  assert.ok(e2ee.body.length > 0);

  const wake = buildFcmDataMap(headers, body, true);
  assert.deepEqual(wake, { nexus_wp: "1", mode: "wake" });

  // Oversize body (>3200 b64 chars) safely degrades to wake-only
  const largeBody = new Uint8Array(3000);
  const largeResult = buildFcmDataMap(headers, largeBody, false);
  assert.deepEqual(largeResult, { nexus_wp: "1", mode: "wake" });
});

test("parseTtlSeconds clamps and defaults cleanly", () => {
  assert.equal(parseTtlSeconds("300"), 300);
  assert.equal(parseTtlSeconds(""), 86400);
  assert.equal(parseTtlSeconds("-5"), 86400);
  assert.equal(parseTtlSeconds("99999999"), 2419200);
});

test("worker HTTP endpoints validate health, method, route, and payload size", async () => {
  const healthResp = await worker.fetch(new Request("https://relay.test/health"), {});
  assert.equal(healthResp.status, 200);
  assert.deepEqual(await healthResp.json(), { ok: true, stateless: true, e2ee: true });

  const getResp = await worker.fetch(new Request("https://relay.test/v1/fcm/abc"), {});
  assert.equal(getResp.status, 405);

  const env = {
    FIREBASE_PROJECT_ID: "test-proj",
    FIREBASE_CLIENT_EMAIL: "svc@test.iam.gserviceaccount.com",
    FIREBASE_PRIVATE_KEY: "dummy",
  };
  const badRoute = await worker.fetch(
    new Request("https://relay.test/v1/fcm/invalid", { method: "POST" }),
    env
  );
  assert.equal(badRoute.status, 404);

  const validToken = "fcm_prefix-123:APA91bExampleToken9876543210";
  const bigResp = await worker.fetch(
    new Request(`https://relay.test/v1/fcm/${base64UrlEncodeString(validToken)}`, {
      method: "POST",
      body: new Uint8Array(5000),
    }),
    env
  );
  assert.equal(bigResp.status, 413);
});
