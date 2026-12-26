import crypto from "node:crypto";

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

export function createVercelBlobStore() {
  return {
    async getProfileRecord(uid) {
      const { get } = await getBlobSdk();
      try {
        const result = await get(profilePathname(uid), {
          access: "private",
          useCache: false,
        });
        if (!result || result.statusCode !== 200 || !result.stream) {
          return null;
        }
        const text = await new Response(result.stream).text();
        if (!text) return null;
        return JSON.parse(text);
      } catch (err) {
        if (err?.name === "BlobNotFoundError" || err?.status === 404 || String(err?.message || "").includes("404")) {
          return null;
        }
        throw err;
      }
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
        if (err?.name === "BlobNotFoundError" || err?.status === 404 || String(err?.message || "").includes("404")) {
          return null;
        }
        throw err;
      }
    },

    async deletePaths(pathnames) {
      const valid = (pathnames || []).filter((p) => typeof p === "string" && p.length > 0);
      if (valid.length === 0) return;
      const { del } = await getBlobSdk();
      try {
        await del(valid);
      } catch {
        // Best-effort cleanup; ignore already-missing blobs
      }
    },
  };
}
