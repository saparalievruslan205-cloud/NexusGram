import crypto from "node:crypto";

const FRAME_INDEX_PATH = "index/frame-owners.json";
const FRAME_INDEX_ATTEMPTS = 5;

let blobSdkPromise = null;
async function getBlobSdk() {
  if (!blobSdkPromise) {
    blobSdkPromise = import("@vercel/blob");
  }
  return blobSdkPromise;
}

export function isBlobConfigured() {
  return Boolean(process.env.BLOB_READ_WRITE_TOKEN || process.env.BLOB_STORE_ID);
}

export function profilePathname(uid) {
  return `profiles/${uid}.json`;
}

// The SDK never sets err.name, so its errors have to be recognised by class.
async function isNotFound(err) {
  const { BlobNotFoundError } = await getBlobSdk();
  return err instanceof BlobNotFoundError;
}

async function isWriteConflict(err) {
  const { BlobPreconditionFailedError } = await getBlobSdk();
  return err instanceof BlobPreconditionFailedError;
}

async function readJson(pathname) {
  const { get } = await getBlobSdk();
  try {
    const result = await get(pathname, { access: "private", useCache: false });
    if (!result || result.statusCode !== 200 || !result.stream) {
      return null;
    }
    const text = await new Response(result.stream).text();
    return text ? { value: JSON.parse(text), etag: result.blob?.etag } : null;
  } catch (err) {
    if (await isNotFound(err)) return null;
    throw err;
  }
}

export function createVercelBlobStore() {
  return {
    async getProfileRecord(uid) {
      return (await readJson(profilePathname(uid)))?.value ?? null;
    },

    async putProfileRecord(uid, record) {
      const { put } = await getBlobSdk();
      await put(profilePathname(uid), JSON.stringify(record), {
        access: "private",
        contentType: "application/json",
        addRandomSuffix: false,
        allowOverwrite: true,
        cacheControlMaxAge: 0,
      });
    },

    /** Uids that currently share an avatar frame, so a batch never reads records of non-users. */
    async getFrameOwners() {
      const uids = (await readJson(FRAME_INDEX_PATH))?.value?.uids;
      return new Set(Array.isArray(uids) ? uids : []);
    },

    /** Conditional writes keep two people publishing at once from erasing each other. */
    async setFrameOwner(uid, sharesFrame) {
      const { put } = await getBlobSdk();
      for (let attempt = 1; ; attempt++) {
        const current = await readJson(FRAME_INDEX_PATH);
        const uids = new Set(Array.isArray(current?.value?.uids) ? current.value.uids : []);
        if (uids.has(uid) === sharesFrame) return;
        if (sharesFrame) uids.add(uid);
        else uids.delete(uid);
        try {
          await put(FRAME_INDEX_PATH, JSON.stringify({ uids: [...uids] }), {
            access: "private",
            contentType: "application/json",
            addRandomSuffix: false,
            cacheControlMaxAge: 0,
            ...(current?.etag ? { allowOverwrite: true, ifMatch: current.etag } : { allowOverwrite: Boolean(current) }),
          });
          return;
        } catch (err) {
          // Losing the race to create the very first index has no error class of its own.
          const conflict = !current || (await isWriteConflict(err));
          if (!conflict || attempt >= FRAME_INDEX_ATTEMPTS) throw err;
          await new Promise((resolve) => setTimeout(resolve, 40 * attempt + Math.random() * 60));
        }
      }
    },

    async putAssetBlob(uid, assetType, hash, mime, ext, buffer) {
      const { put } = await getBlobSdk();
      const rand = crypto.randomBytes(6).toString("hex");
      const pathname = `assets/${uid}/${assetType}_${hash}_${rand}.${ext}`;
      await put(pathname, buffer, {
        access: "private",
        contentType: mime,
        addRandomSuffix: false,
        allowOverwrite: true,
        cacheControlMaxAge: 31536000,
      });
      return { pathname, hash, mime };
    },

    async getAssetBytes(pathname) {
      const { get } = await getBlobSdk();
      try {
        const result = await get(pathname, { access: "private" });
        if (!result || result.statusCode !== 200 || !result.stream) {
          return null;
        }
        const buf = Buffer.from(await new Response(result.stream).arrayBuffer());
        return {
          buffer: buf,
          contentType: result.blob?.contentType || "application/octet-stream",
        };
      } catch (err) {
        if (await isNotFound(err)) return null;
        throw err;
      }
    },

    /** Throws on failure: callers must never report data as deleted when it isn't. */
    async deletePaths(pathnames) {
      const valid = (pathnames || []).filter((p) => typeof p === "string" && p.length > 0);
      if (valid.length === 0) return;
      const { del } = await getBlobSdk();
      await del(valid);
    },
  };
}
