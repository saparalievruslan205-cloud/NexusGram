/** Records written before Telegram confirmation existed may belong to an impostor. */
export function isTrustedRecord(record) {
  return Boolean(record && record.ownerVerified === true);
}

/** `viewerUid` must come from `authenticate()`, never straight from a request header. */
export function canViewerSeeProfile(record, viewerUid) {
  if (!isTrustedRecord(record) || !viewerUid) return false;
  if (record.uid === viewerUid) return true;

  const privacy = record.privacy || { mode: "NOBODY" };
  if (privacy.mode === "EVERYBODY") {
    return !(Array.isArray(privacy.blockIds) && privacy.blockIds.includes(viewerUid));
  }
  if (privacy.mode === "ONLY_ALLOWED") {
    return Array.isArray(privacy.allowIds) && privacy.allowIds.includes(viewerUid);
  }
  return false;
}

export function sharesFrame(record) {
  const privacy = record?.privacy;
  return Boolean(
    isTrustedRecord(record) &&
      privacy &&
      privacy.mode !== "NOBODY" &&
      privacy.shareAvatarFrame &&
      record.avatarFrame?.enabled
  );
}

export function buildVisibleProfileResponse(record, viewerUid) {
  if (!canViewerSeeProfile(record, viewerUid)) {
    return { found: false };
  }

  const privacy = record.privacy || {};
  const showBackdrop = Boolean(privacy.shareBackdrop && record.profileStyle && record.profileStyle.enabled);
  const showFrame = Boolean(privacy.shareAvatarFrame && record.avatarFrame && record.avatarFrame.enabled);

  if (!showBackdrop && !showFrame) {
    return { found: false };
  }

  return {
    found: true,
    uid: record.uid,
    updatedAt: record.updatedAt || 0,
    profileStyle: showBackdrop ? record.profileStyle : null,
    backdropHash: showBackdrop && record.assets?.backdrop?.hash ? record.assets.backdrop.hash : null,
    avatarFrame: showFrame ? record.avatarFrame : null,
    frameImageHash: showFrame && record.assets?.frameImage?.hash ? record.assets.frameImage.hash : null,
    doodleImageHash: showFrame && record.assets?.doodleImage?.hash ? record.assets.doodleImage.hash : null,
  };
}

export function buildBatchFrameSummary(record, viewerUid) {
  if (!canViewerSeeProfile(record, viewerUid)) {
    return null;
  }
  const privacy = record.privacy || {};
  if (!privacy.shareAvatarFrame || !record.avatarFrame || !record.avatarFrame.enabled) {
    return null;
  }
  return {
    updatedAt: record.updatedAt || 0,
    avatarFrame: record.avatarFrame,
    frameImageHash: record.assets?.frameImage?.hash || null,
    doodleImageHash: record.assets?.doodleImage?.hash || null,
  };
}

export function canViewerAccessAsset(record, viewerUid, assetType, hash) {
  if (!canViewerSeeProfile(record, viewerUid)) {
    return null;
  }
  const privacy = record.privacy || {};
  let meta = null;
  if (assetType === "backdrop" && privacy.shareBackdrop && record.profileStyle?.enabled) {
    meta = record.assets?.backdrop;
  } else if (assetType === "frame" && privacy.shareAvatarFrame && record.avatarFrame?.enabled) {
    meta = record.assets?.frameImage;
  } else if (assetType === "doodle" && privacy.shareAvatarFrame && record.avatarFrame?.enabled) {
    meta = record.assets?.doodleImage;
  }
  return meta && meta.hash === hash && meta.pathname ? meta : null;
}
