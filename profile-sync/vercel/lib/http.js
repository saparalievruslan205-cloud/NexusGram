import { StorageError } from "./redis.js";

/** Turns unexpected storage failures into a JSON 500 the app can back off from. */
export function withErrorBoundary(handler) {
  return async function guarded(req, res) {
    try {
      await handler(req, res);
    } catch (err) {
      // Other errors may quote what they failed on, so only their type is logged.
      console.error("Profile sync error:", err instanceof StorageError ? err.message : err?.name || "Error");
      res.status(500).json({ error: "Storage error", code: "storage_error" });
    }
  };
}
