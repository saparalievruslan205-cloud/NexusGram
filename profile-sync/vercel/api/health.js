import { readSessionConfig } from "../lib/session.js";
import { isBlobConfigured } from "../lib/store.js";

export default function handler(req, res) {
  res.setHeader("Cache-Control", "no-store");
  res.status(200).json({
    ok: true,
    service: "nexusgram-profiles",
    privateBlob: true,
    configured: isBlobConfigured(),
    ownershipCheck: Boolean(readSessionConfig()),
  });
}
