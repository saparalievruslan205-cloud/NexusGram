import { createRedis, readStorageConfig } from "./redis.js";

export const IMAGE_TYPES = ["backdrop", "frame", "doodle"];

const profileKey = (uid) => `profile:${uid}`;
const imagesKey = (uid) => `images:${uid}`;

/**
 * Saves a profile and its images in one step, but only if the profile is still the one the
 * decision was based on. Otherwise two phones saving at once could mix up each other's images.
 * ARGV: previous record, new record, then pairs of image type and value ("" erases the image).
 */
export const SAVE_SCRIPT = `
if (redis.call('GET', KEYS[1]) or '') ~= ARGV[1] then return 0 end
redis.call('SET', KEYS[1], ARGV[2])
for i = 3, #ARGV, 2 do
  if ARGV[i + 1] == '' then
    redis.call('HDEL', KEYS[2], ARGV[i])
  else
    redis.call('HSET', KEYS[2], ARGV[i], ARGV[i + 1])
  end
end
return 1`;

export function createStore(redis) {
  return {
    /** `version` goes back to `saveProfile` to prove that nothing changed in between. */
    async getProfile(uid) {
      const version = (await redis("GET", profileKey(uid))) ?? "";
      return { record: version ? JSON.parse(version) : null, version };
    },

    /** One command however many people are asked about; null for those without a profile. */
    async getProfiles(uids) {
      const values = await redis("MGET", ...uids.map(profileKey));
      return values.map((value) => (value ? JSON.parse(value) : null));
    },

    /**
     * `images` maps an image type to `{ hash, mime, buffer }`, or to null to erase it. Types left
     * out stay as they are. Returns false if somebody else saved this profile first.
     */
    async saveProfile(uid, version, record, images) {
      const args = Object.entries(images).flatMap(([type, image]) => [
        type,
        image ? JSON.stringify({ hash: image.hash, mime: image.mime, data: image.buffer.toString("base64") }) : "",
      ]);
      const saved = await redis(
        "EVAL", SAVE_SCRIPT, "2", profileKey(uid), imagesKey(uid), version, JSON.stringify(record), ...args
      );
      return saved === 1;
    },

    async getImage(uid, type) {
      const value = await redis("HGET", imagesKey(uid), type);
      if (!value) return null;
      const { hash, mime, data } = JSON.parse(value);
      return { hash, mime, buffer: Buffer.from(data, "base64") };
    },

    /** Everything about a person lives under these two keys, so nothing can be left behind. */
    async deleteProfile(uid) {
      return (await redis("DEL", profileKey(uid), imagesKey(uid))) > 0;
    },

    /** A real read: unlike PING it also fails when the plan's limit is used up. */
    async check() {
      await redis("GET", "health");
    },
  };
}

export function createStoreFromEnv(env = process.env) {
  const config = readStorageConfig(env);
  return config ? createStore(createRedis(config)) : null;
}
