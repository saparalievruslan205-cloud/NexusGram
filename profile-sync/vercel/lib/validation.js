import { parseUid, sha256Hex } from "./auth.js";

export const MAX_BACKDROP_BYTES = 280 * 1024;
export const MAX_FRAME_ASSET_BYTES = 180 * 1024;
export const MAX_PRIVACY_LIST = 200;

const VISIBILITY_MODES = new Set(["EVERYBODY", "ONLY_ALLOWED", "NOBODY"]);

const BACKDROP_MODES = new Set([
  "NONE",
  "CUSTOM_IMAGE",
  "PRESET_AURORA",
  "PRESET_MIDNIGHT_GLASS",
  "PRESET_SUNSET_SILK",
  "PRESET_WINTER_FROST",
  "PRESET_CYBER_NEON",
  "PRESET_EMERALD_MIST",
  "PRESET_ROSE_QUARTZ",
  "PRESET_OBSIDIAN_GOLD",
]);

const COVERAGES = new Set(["HEADER_ONLY", "FULL_PROFILE", "HEADER_PLUS_BLUR_BODY"]);
const CARD_TONES = new Set(["AUTO", "LIGHT", "DARK", "ART_TINT"]);
const AVATAR_SHAPES = new Set(["CIRCLE", "SQUIRCLE", "ROUNDED_SQUARE"]);
// Remote profiles never hide or replace viewer action buttons (only visual style)
const REMOTE_ACTION_STYLES = new Set(["ICON_AND_TEXT", "ICONS_ONLY"]);

const FRAME_PRESETS = new Set([
  "NONE",
  "NEON_RING",
  "WINTER_FROST",
  "CAT_EARS",
  "CAPYBARA_CROWN",
  "SAKURA_WREATH",
  "CYBER_ORBIT",
  "LIQUID_GLASS",
  "DEVIL_HORNS",
  "ANGEL_HALO",
  "PIXEL_BLOCK",
  "FOX_EARS",
  "DRAGON_FLAME",
  "GALAXY_MOON",
  "THUNDER_AURA",
  "RIBBON_BOW",
  "ROYAL_DIAMOND",
  "PHOENIX_WINGS",
  "BUTTERFLIES",
  "AURORA_WAVES",
  "LAUREL_WREATH",
  "CUSTOM",
]);

function clampInt(val, min, max, fallback) {
  const n = Number(val);
  if (!Number.isFinite(n)) return fallback;
  return Math.max(min, Math.min(max, Math.round(n)));
}

function clampFloat(val, min, max, fallback) {
  const n = Number(val);
  if (!Number.isFinite(n)) return fallback;
  return Math.max(min, Math.min(max, n));
}

function toInt32(val, fallback) {
  const n = Number(val);
  if (!Number.isFinite(n)) return fallback;
  return n | 0;
}

function sanitizeUidList(arr) {
  if (!Array.isArray(arr)) return [];
  const out = [];
  const seen = new Set();
  for (const item of arr) {
    if (out.length >= MAX_PRIVACY_LIST) break;
    const uid = parseUid(item);
    if (uid && !seen.has(uid)) {
      seen.add(uid);
      out.push(uid);
    }
  }
  return out;
}

export function sanitizePrivacy(raw) {
  const p = raw && typeof raw === "object" ? raw : {};
  const mode = VISIBILITY_MODES.has(p.mode) ? p.mode : "NOBODY";
  return {
    mode,
    // Keep only the list the chosen mode actually uses.
    allowIds: mode === "ONLY_ALLOWED" ? sanitizeUidList(p.allowIds) : [],
    blockIds: mode === "EVERYBODY" ? sanitizeUidList(p.blockIds) : [],
    shareBackdrop: Boolean(p.shareBackdrop),
    shareAvatarFrame: Boolean(p.shareAvatarFrame),
  };
}

export function sanitizeProfileStyle(raw) {
  if (!raw || typeof raw !== "object") {
    return null;
  }
  const enabled = Boolean(raw.enabled);
  const mode = BACKDROP_MODES.has(raw.mode) ? raw.mode : "NONE";
  if (!enabled || mode === "NONE") {
    return { enabled: false, mode: "NONE" };
  }
  return {
    enabled: true,
    mode,
    coverage: COVERAGES.has(raw.coverage) ? raw.coverage : "HEADER_ONLY",
    blur: clampInt(raw.blur, 0, 25, 8),
    dim: clampInt(raw.dim, 0, 70, 22),
    bodyBlur: clampInt(raw.bodyBlur, 0, 25, 18),
    bodyDim: clampInt(raw.bodyDim, 0, 85, 38),
    glass: clampInt(raw.glass, 0, 100, 75),
    cardOpacity: clampInt(raw.cardOpacity, 50, 95, 74),
    cardRadius: clampInt(raw.cardRadius, 8, 24, 16),
    cardTone: CARD_TONES.has(raw.cardTone) ? raw.cardTone : "AUTO",
    adaptiveButtons: raw.adaptiveButtons !== undefined ? Boolean(raw.adaptiveButtons) : true,
    primary: toInt32(raw.primary, 0xff1c2942 | 0),
    secondary: toInt32(raw.secondary, 0xff2d436b | 0),
    accent: toInt32(raw.accent, 0xff66b7ff | 0),
    isLight: Boolean(raw.isLight),
    avatarShape: AVATAR_SHAPES.has(raw.avatarShape) ? raw.avatarShape : "CIRCLE",
    actionStyle: REMOTE_ACTION_STYLES.has(raw.actionStyle) ? raw.actionStyle : "ICON_AND_TEXT",
    actionRadius: clampInt(raw.actionRadius, 8, 22, 16),
  };
}

export function sanitizeAvatarFrame(raw) {
  if (!raw || typeof raw !== "object" || !raw.enabled || !raw.style || typeof raw.style !== "object") {
    return { enabled: false, style: null };
  }
  const s = raw.style;
  const presetId = FRAME_PRESETS.has(s.presetId) ? s.presetId : "NONE";
  let angle = Number(s.gradientAngle);
  if (!Number.isFinite(angle)) angle = 45;
  angle = ((angle % 360) + 360) % 360;

  return {
    enabled: true,
    style: {
      presetId,
      primaryColor: toInt32(s.primaryColor, 0xff00e5ff | 0),
      secondaryColor: toInt32(s.secondaryColor, 0xff7c4dff | 0),
      strokeWidthDp: clampFloat(s.strokeWidthDp, 1.0, 5.0, 2.6),
      glowIntensity: clampFloat(s.glowIntensity, 0.0, 1.0, 0.65),
      gradientAngle: angle,
      alpha: clampFloat(s.alpha, 0.1, 1.0, 1.0),
      imageScale: clampFloat(s.imageScale, 0.85, 2.0, 1.0),
      imageRotation: clampFloat(s.imageRotation, -180.0, 180.0, 0.0),
      imageAlpha: clampFloat(s.imageAlpha, 0.0, 1.0, 1.0),
      imageOffsetX: clampFloat(s.imageOffsetX, -0.5, 0.5, 0.0),
      imageOffsetY: clampFloat(s.imageOffsetY, -0.5, 0.5, 0.0),
      doodleCanvasRatio: clampFloat(s.doodleCanvasRatio, 1.0, 1.8, 1.45),
    },
  };
}

export function detectImageFormat(buf) {
  if (!Buffer.isBuffer(buf) || buf.length < 12) {
    return null;
  }
  // WebP: RIFF....WEBP
  if (
    buf[0] === 0x52 && buf[1] === 0x49 && buf[2] === 0x46 && buf[3] === 0x46 &&
    buf[8] === 0x57 && buf[9] === 0x45 && buf[10] === 0x42 && buf[11] === 0x50
  ) {
    return { mime: "image/webp", ext: "webp" };
  }
  // PNG: 89 50 4E 47 0D 0A 1A 0A
  if (
    buf[0] === 0x89 && buf[1] === 0x50 && buf[2] === 0x4e && buf[3] === 0x47 &&
    buf[4] === 0x0d && buf[5] === 0x0a && buf[6] === 0x1a && buf[7] === 0x0a
  ) {
    return { mime: "image/png", ext: "png" };
  }
  // JPEG: FF D8 FF
  if (buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff) {
    return { mime: "image/jpeg", ext: "jpg" };
  }
  return null;
}

export function validateImageAsset(assetObj, maxBytes) {
  if (!assetObj || typeof assetObj !== "object") {
    return { ok: false, error: "Missing asset payload" };
  }
  if (typeof assetObj.dataBase64 !== "string" || assetObj.dataBase64.length === 0) {
    return { ok: false, error: "Empty image data" };
  }
  // Rough base64 upper bound check before decoding
  if (assetObj.dataBase64.length > Math.ceil((maxBytes * 4) / 3) + 64) {
    return { ok: false, error: "Image exceeds size limit" };
  }
  const buf = Buffer.from(assetObj.dataBase64, "base64");
  if (buf.length === 0 || buf.length > maxBytes) {
    return { ok: false, error: "Image bytes out of range" };
  }
  const detected = detectImageFormat(buf);
  if (!detected) {
    return { ok: false, error: "Unsupported image format (only WebP, PNG, JPEG allowed)" };
  }
  const hash = sha256Hex(buf).slice(0, 24);
  return { ok: true, buffer: buf, mime: detected.mime, ext: detected.ext, hash };
}
