const TIMEOUT_MS = 8000;

/** `message` is safe to log: it never repeats the command, which holds user ids and profiles. */
export class StorageError extends Error {
  constructor(message) {
    super(message);
    this.name = "StorageError";
  }
}

/** Vercel's Upstash integration uses the KV_* names, Upstash itself the UPSTASH_* ones. */
export function readStorageConfig(env = process.env) {
  for (const prefix of ["UPSTASH_REDIS_REST", "KV_REST_API"]) {
    const url = String(env[`${prefix}_URL`] || "").trim();
    const token = String(env[`${prefix}_TOKEN`] || "").trim();
    if (url.startsWith("https://") && token) return { url, token };
  }
  return null;
}

/** Sends one Redis command through the Upstash REST API: https://upstash.com/docs/redis/features/restapi */
export function createRedis({ url, token }, { fetch = globalThis.fetch } = {}) {
  return async function redis(...command) {
    let status;
    let body;
    try {
      const response = await fetch(url, {
        method: "POST",
        headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
        body: JSON.stringify(command),
        signal: AbortSignal.timeout(TIMEOUT_MS),
      });
      status = response.status;
      body = await response.json();
    } catch (err) {
      throw new StorageError(`${command[0]} failed: ${status ? `HTTP ${status}` : err?.name || "network error"}`);
    }
    if (status !== 200 || body?.error || !("result" in Object(body))) {
      // Only the start of the reply is kept, e.g. "ERR max requests limit exceeded".
      const reason = /^[A-Za-z ]{1,60}/.exec(String(body?.error || ""))?.[0].trim() || "unexpected reply";
      throw new StorageError(`${command[0]} failed: HTTP ${status}, ${reason}`);
    }
    return body.result;
  };
}
