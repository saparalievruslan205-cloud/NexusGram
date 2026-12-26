import { readSessionConfig } from "../lib/session.js";
import { createStoreFromEnv } from "../lib/store.js";

const CHECK_TTL_MS = 60 * 1000;

export function createHealthHandler(store, session, { now = Date.now } = {}) {
  let last = null;

  // The page is public, so the storage is asked once a minute at most.
  async function storageState() {
    if (!store) return "not_configured";
    if (!last || last.expiresAt <= now()) {
      const expiresAt = now() + CHECK_TTL_MS;
      const state = store.check().then(
        () => "ok",
        (err) => {
          console.error("Storage check:", err?.message);
          return "unavailable";
        }
      );
      last = { expiresAt, state };
    }
    return last.state;
  }

  return async function handler(req, res) {
    const storage = await storageState();
    const ownershipCheck = Boolean(session);
    res.setHeader("Cache-Control", "no-store");
    res.status(200).json({
      ok: storage === "ok" && ownershipCheck,
      service: "nexusgram-profiles",
      storage,
      ownershipCheck,
    });
  };
}

export default createHealthHandler(createStoreFromEnv(), readSessionConfig());
