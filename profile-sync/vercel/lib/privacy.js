export function isRestrictedPrivacy(privacy) {
  if (!privacy) return false;
  if (privacy.mode === "NOBODY" || privacy.mode === "ONLY_ALLOWED") {
    return true;
  }
  return Array.isArray(privacy.blockIds) && privacy.blockIds.length > 0;
}

export function canViewerSeeProfile(record, viewerUid) {
  if (!record || !viewerUid) return false;
  if (record.uid === viewerUid) return true;

  const privacy = record.privacy || { mode: "NOBODY" };
  if (privacy.mode === "NOBODY") {
    return false;
  }
  if (privacy.mode === "ONLY_ALLOWED") {
    return Array.isArray(privacy.allowIds) && privacy.allowIds.includes(viewerUid);
  }
  // EVERYBODY (except blockIds)
  if (Array.isArray(privacy.blockIds) && privacy.blockIds.includes(viewerUid)) {
    return false;
  }
  return true;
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
  if (assetType === "backdrop") {
    if (!privacy.shareBackdrop || !record.profileStyle?.enabled) return null;
    const meta = record.assets?.backdrop;
    return meta && meta.hash === hash && meta.pathname ? meta : null;
  }
  if (assetType === "frame") {
    if (!privacy.shareAvatarFrame || !record.avatarFrame?.enabled) return null;
    const meta = record.assets?.frameImage;
    return meta && meta.hash === hash && meta.pathname ? meta : null;
  }
  if (assetType === "doodle") {
    if (!privacy.shareAvatarFrame || !record.avatarFrame?.enabled) return null;
    const meta = record.assets?.doodleImage;
    return meta && meta.hash === hash && meta.pathname ? meta : null;
  }
  return null;
}
