const TTL_MS = 60 * 1000;
const MAX_RECORDS = 5000;

/**
 * Per-instance cache for batch frame lookups. Most avatars on screen belong to people without
 * NexusGram, so "no profile" is remembered as well.
 */
export function createFrameCache(store, { now = Date.now } = {}) {
  const records = new Map();

  return {
    async getRecords(uids) {
      const startedAt = now();
      const found = new Map();
      const missing = [];
      for (const uid of uids) {
        const entry = records.get(uid);
        if (entry && entry.expiresAt > startedAt) found.set(uid, entry.record);
        else missing.push(uid);
      }
      if (missing.length > 0) {
        const loaded = await store.getProfiles(missing);
        missing.forEach((uid, i) => {
          records.delete(uid);
          records.set(uid, { expiresAt: startedAt + TTL_MS, record: loaded[i] });
          found.set(uid, loaded[i]);
        });
        while (records.size > MAX_RECORDS) records.delete(records.keys().next().value);
      }
      return found;
    },
  };
}
