/** Turns unexpected storage failures into a JSON 500 the app can back off from. */
export function withErrorBoundary(handler) {
  return async function guarded(req, res) {
    try {
      await handler(req, res);
    } catch (err) {
      console.error("Unhandled profile-sync error:", err?.name || "Error");
      res.status(500).json({ error: "Storage error", code: "storage_error" });
    }
  };
}
