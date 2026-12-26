const TTL_MS = 60 * 1000;
const MAX_RECORDS = 500;

/**
 * Per-instance cache for batch frame lookups. Most avatars on screen belong to people without
 * NexusGram; the owner index answers for them without a storage read each.
 */
export function createFrameCache(store, { now = Date.now } = {}) {
  let owners = null;
  const records = new Map();

  function cached(entry, load) {
    if (entry && entry.expiresAt > now()) return entry;
    const fresh = { expiresAt: now() + TTL_MS, value: load() };
    // A failed read must not be remembered as an answer.
    fresh.value.catch(() => {
      fresh.expiresAt = 0;
    });
    return fresh;
  }

  return {
    async getRecord(uid) {
      owners = cached(owners, () => store.getFrameOwners());
      if (!(await owners.value).has(uid)) return null;
      const entry = cached(records.get(uid), () => store.getProfileRecord(uid));
      records.delete(uid);
      records.set(uid, entry);
      if (records.size > MAX_RECORDS) records.delete(records.keys().next().value);
      return entry.value;
    },
  };
}
