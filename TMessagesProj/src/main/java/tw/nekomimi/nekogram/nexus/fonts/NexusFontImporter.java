package tw.nekomimi.nekogram.nexus.fonts;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.FileLog;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Universal font importer supporting single font files ({@code .ttf}, {@code .otf}, {@code .ttc})
 * and {@code .zip} archives (e.g., Google Fonts packs).
 * Validates magic bytes, guards against Zip-Slip and oversized payloads, parses SFNT {@code name}
 * tables in pure Java for accurate family names, and auto-detects Regular/Bold/Italic weights.
 */
public final class NexusFontImporter {

    public static final long MAX_SINGLE_FONT_BYTES = 16L * 1024L * 1024L;
    public static final long MAX_TOTAL_IMPORT_BYTES = 32L * 1024L * 1024L;
    public static final int MAX_ZIP_ENTRIES = 64;
    private static final int MAX_RAW_ZIP_ENTRIES = 512;
    public static final int MAX_FAMILIES_PER_ZIP = 8;

    public enum WeightSlot {
        REGULAR,
        BOLD,
        ITALIC,
        BOLD_ITALIC
    }

    public interface TypefaceValidator {
        boolean isValid(@NonNull File fontFile);
    }

    public static final TypefaceValidator DEFAULT_VALIDATOR = fontFile -> {
        try {
            Typeface tf = Typeface.createFromFile(fontFile);
            if (tf == null || tf.equals(Typeface.DEFAULT)) {
                return false;
            }
            Paint p = new Paint();
            p.setTextSize(24f);
            p.setTypeface(tf);
            return p.measureText("AaBb123") > 0f;
        } catch (Throwable ignored) {
            return false;
        }
    };

    public static final class ImportResult {
        @NonNull public final List<NexusFontConfig.CustomFontEntry> importedEntries;
        @Nullable public final String errorMessage;

        private ImportResult(@NonNull List<NexusFontConfig.CustomFontEntry> importedEntries, @Nullable String errorMessage) {
            this.importedEntries = importedEntries;
            this.errorMessage = errorMessage;
        }

        public boolean isSuccess() {
            return !importedEntries.isEmpty();
        }

        static ImportResult success(@NonNull List<NexusFontConfig.CustomFontEntry> entries) {
            return new ImportResult(entries, null);
        }

        static ImportResult failure(@NonNull String message) {
            return new ImportResult(new ArrayList<>(), message);
        }
    }

    private static final class ExtractedFontFile {
        final File tempFile;
        final String originalName;
        final String ext;
        final String familyName;
        final WeightSlot slot;
        final int slotPriority;

        ExtractedFontFile(File tempFile, String originalName, String ext, String familyName, WeightSlot slot, int slotPriority) {
            this.tempFile = tempFile;
            this.originalName = originalName;
            this.ext = ext;
            this.familyName = familyName;
            this.slot = slot;
            this.slotPriority = slotPriority;
        }
    }

    private NexusFontImporter() {
    }

    /**
     * Imports a single font or ZIP archive from a user-selected content {@link Uri}.
     * Must be called on a background thread.
     */
    @NonNull
    public static ImportResult importFromUri(@NonNull Context context, @NonNull Uri uri) {
        String displayName = queryDisplayName(context, uri);
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                return ImportResult.failure("Unable to open selected file");
            }
            return importFromStream(in, displayName, NexusFontConfig.getFontsStorageDir(), DEFAULT_VALIDATOR);
        } catch (Throwable e) {
            FileLog.e("NexusFontImporter importFromUri failed", e);
            return ImportResult.failure("Read failed");
        }
    }

    /**
     * Stream-based importer usable directly in unit tests with an injectable {@link TypefaceValidator}.
     */
    @NonNull
    public static ImportResult importFromStream(
            @NonNull InputStream in,
            @Nullable String displayNameHint,
            @NonNull File storageRoot,
            @NonNull TypefaceValidator validator) {
        if (!storageRoot.exists() && !storageRoot.mkdirs()) {
            return ImportResult.failure("Cannot create fonts directory");
        }
        File tempDir = new File(storageRoot, ".tmp_" + UUID.randomUUID().toString().replace("-", ""));
        if (!tempDir.mkdirs()) {
            return ImportResult.failure("Cannot create temp directory");
        }
        try {
            File rawTemp = new File(tempDir, "upload.bin");
            long totalRead = copyStreamLimited(in, rawTemp, MAX_TOTAL_IMPORT_BYTES);
            if (totalRead < 12) {
                return ImportResult.failure("File is too small or exceeds limit");
            }
            byte[] header = readHeader(rawTemp, 4);
            if (hasValidFontMagic(header)) {
                return importSingleFontFile(rawTemp, displayNameHint, storageRoot, validator);
            }
            if (hasZipMagic(header)) {
                return importZipFontPack(rawTemp, tempDir, storageRoot, validator);
            }
            return ImportResult.failure("Unsupported file format (expected .ttf, .otf, .ttc, or .zip)");
        } catch (Throwable e) {
            FileLog.e("NexusFontImporter importFromStream failed", e);
            return ImportResult.failure("Import failed");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    @NonNull
    private static ImportResult importSingleFontFile(
            @NonNull File rawTemp,
            @Nullable String displayNameHint,
            @NonNull File storageRoot,
            @NonNull TypefaceValidator validator) {
        if (rawTemp.length() > MAX_SINGLE_FONT_BYTES) {
            return ImportResult.failure("Font file exceeds 16 MB limit");
        }
        if (!validator.isValid(rawTemp)) {
            return ImportResult.failure("Invalid font file");
        }
        byte[] header = readHeader(rawTemp, 4);
        String ext = detectFontExtension(header, displayNameHint);
        String family = extractFontFamilyName(rawTemp, displayNameHint);
        String shortId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String id = NexusFontConfig.CUSTOM_PREFIX + shortId;
        File targetDir = new File(storageRoot, shortId);
        if (!targetDir.mkdirs()) {
            return ImportResult.failure("Failed to allocate font directory");
        }
        File targetRegular = new File(targetDir, "regular" + ext);
        if (!moveOrCopyFile(rawTemp, targetRegular)) {
            deleteRecursively(targetDir);
            return ImportResult.failure("Failed to save font file");
        }
        NexusFontConfig.CustomFontEntry entry = new NexusFontConfig.CustomFontEntry(
                id, family, targetRegular.getAbsolutePath(), null, null, null, System.currentTimeMillis());
        NexusFontConfig.addCustomFont(entry);
        List<NexusFontConfig.CustomFontEntry> list = new ArrayList<>(1);
        list.add(entry);
        return ImportResult.success(list);
    }

    @NonNull
    private static ImportResult importZipFontPack(
            @NonNull File zipTemp,
            @NonNull File tempDir,
            @NonNull File storageRoot,
            @NonNull TypefaceValidator validator) {
        List<ExtractedFontFile> extracted = new ArrayList<>();
        long totalUnzipped = 0L;
        int rawEntryCount = 0;
        int fontEntryCount = 0;

        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipTemp))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (++rawEntryCount > MAX_RAW_ZIP_ENTRIES) {
                    break;
                }
                if (entry.isDirectory()) {
                    zis.closeEntry();
                    continue;
                }
                String rawName = entry.getName();
                if (!isSafeZipEntryName(rawName)) {
                    zis.closeEntry();
                    continue;
                }
                String baseName = rawName.substring(Math.max(rawName.lastIndexOf('/'), rawName.lastIndexOf('\\')) + 1);
                if (baseName.isEmpty() || baseName.startsWith(".") || rawName.contains("__MACOSX/")) {
                    zis.closeEntry();
                    continue;
                }
                String lower = baseName.toLowerCase(Locale.US);
                if (!(lower.endsWith(".ttf") || lower.endsWith(".otf") || lower.endsWith(".ttc"))) {
                    zis.closeEntry();
                    continue;
                }
                if (++fontEntryCount > MAX_ZIP_ENTRIES) {
                    zis.closeEntry();
                    break;
                }
                long remaining = MAX_TOTAL_IMPORT_BYTES - totalUnzipped;
                if (remaining < 12) {
                    zis.closeEntry();
                    break;
                }
                File outTemp = new File(tempDir, "entry_" + rawEntryCount + ".font");
                long written = copyStreamLimited(zis, outTemp, Math.min(MAX_SINGLE_FONT_BYTES, remaining));
                zis.closeEntry();
                if (written < 12) {
                    continue;
                }
                totalUnzipped += written;
                byte[] header = readHeader(outTemp, 4);
                if (!hasValidFontMagic(header) || !validator.isValid(outTemp)) {
                    continue;
                }
                String ext = detectFontExtension(header, baseName);
                String family = extractFontFamilyName(outTemp, baseName);
                WeightSlot slot = classifyWeightSlot(baseName);
                int slotPriority = computeSlotPriority(slot, baseName);
                extracted.add(new ExtractedFontFile(outTemp, baseName, ext, family, slot, slotPriority));
            }
        } catch (Throwable e) {
            FileLog.e("NexusFontImporter zip extraction failed", e);
            return ImportResult.failure("Corrupted ZIP archive");
        }

        if (extracted.isEmpty()) {
            return ImportResult.failure("No valid font files found in ZIP");
        }

        Map<String, EnumMap<WeightSlot, ExtractedFontFile>> grouped = new LinkedHashMap<>();
        for (ExtractedFontFile f : extracted) {
            String key = f.familyName.toLowerCase(Locale.US);
            EnumMap<WeightSlot, ExtractedFontFile> slots = grouped.get(key);
            if (slots == null) {
                if (grouped.size() >= MAX_FAMILIES_PER_ZIP) {
                    continue;
                }
                slots = new EnumMap<>(WeightSlot.class);
                grouped.put(key, slots);
            }
            ExtractedFontFile existing = slots.get(f.slot);
            if (existing == null || f.slotPriority > existing.slotPriority) {
                slots.put(f.slot, f);
            }
        }

        List<NexusFontConfig.CustomFontEntry> savedEntries = new ArrayList<>();
        for (EnumMap<WeightSlot, ExtractedFontFile> slots : grouped.values()) {
            ExtractedFontFile reg = slots.get(WeightSlot.REGULAR);
            if (reg == null) {
                reg = slots.get(WeightSlot.BOLD);
            }
            if (reg == null) {
                reg = slots.get(WeightSlot.ITALIC);
            }
            if (reg == null) {
                reg = slots.get(WeightSlot.BOLD_ITALIC);
            }
            if (reg == null) {
                continue;
            }
            String shortId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            String id = NexusFontConfig.CUSTOM_PREFIX + shortId;
            File targetDir = new File(storageRoot, shortId);
            if (!targetDir.mkdirs()) {
                continue;
            }
            File targetReg = new File(targetDir, "regular" + reg.ext);
            if (!moveOrCopyFile(reg.tempFile, targetReg)) {
                deleteRecursively(targetDir);
                continue;
            }
            String boldPath = saveOptionalWeight(slots.get(WeightSlot.BOLD), reg, targetDir, "bold");
            String italicPath = saveOptionalWeight(slots.get(WeightSlot.ITALIC), reg, targetDir, "italic");
            String boldItalicPath = saveOptionalWeight(slots.get(WeightSlot.BOLD_ITALIC), reg, targetDir, "bolditalic");

            NexusFontConfig.CustomFontEntry entry = new NexusFontConfig.CustomFontEntry(
                    id,
                    reg.familyName,
                    targetReg.getAbsolutePath(),
                    boldPath,
                    italicPath,
                    boldItalicPath,
                    System.currentTimeMillis()
            );
            NexusFontConfig.addCustomFont(entry);
            savedEntries.add(entry);
        }

        return savedEntries.isEmpty()
                ? ImportResult.failure("No font could be saved from archive")
                : ImportResult.success(savedEntries);
    }

    @Nullable
    private static String saveOptionalWeight(
            @Nullable ExtractedFontFile candidate,
            @NonNull ExtractedFontFile regularRef,
            @NonNull File targetDir,
            @NonNull String baseFileName) {
        if (candidate == null || candidate == regularRef) {
            return null;
        }
        File dst = new File(targetDir, baseFileName + candidate.ext);
        return moveOrCopyFile(candidate.tempFile, dst) ? dst.getAbsolutePath() : null;
    }

    /**
     * Checks whether a 4-byte file header matches TrueType ({@code 00 01 00 00}),
     * OpenType CFF ({@code OTTO}), Apple TrueType ({@code true}), or TrueType Collection ({@code ttcf}).
     */
    public static boolean hasValidFontMagic(@Nullable byte[] header) {
        if (header == null || header.length < 4) {
            return false;
        }
        int b0 = header[0] & 0xFF;
        int b1 = header[1] & 0xFF;
        int b2 = header[2] & 0xFF;
        int b3 = header[3] & 0xFF;
        // 00 01 00 00 (TTF)
        if (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) {
            return true;
        }
        // OTTO (CFF OTF)
        if (b0 == 'O' && b1 == 'T' && b2 == 'T' && b3 == 'O') {
            return true;
        }
        // true (Apple TTF)
        if (b0 == 't' && b1 == 'r' && b2 == 'u' && b3 == 'e') {
            return true;
        }
        // ttcf (TTC collection)
        return b0 == 't' && b1 == 't' && b2 == 'c' && b3 == 'f';
    }

    /** Checks whether a 4-byte header matches a standard ZIP archive ({@code PK\x03\x04}). */
    public static boolean hasZipMagic(@Nullable byte[] header) {
        return header != null
                && header.length >= 4
                && (header[0] & 0xFF) == 0x50
                && (header[1] & 0xFF) == 0x4B
                && (header[2] & 0xFF) == 0x03
                && (header[3] & 0xFF) == 0x04;
    }

    public static boolean isSafeZipEntryName(@Nullable String name) {
        if (TextUtils.isEmpty(name)) {
            return false;
        }
        if (name.startsWith("/") || name.startsWith("\\") || name.contains("..") || name.indexOf('\0') >= 0) {
            return false;
        }
        return true;
    }

    @NonNull
    public static WeightSlot classifyWeightSlot(@Nullable String fileName) {
        if (TextUtils.isEmpty(fileName)) {
            return WeightSlot.REGULAR;
        }
        String lower = fileName.toLowerCase(Locale.US);
        boolean hasItalic = lower.contains("italic") || lower.contains("oblique") || lower.matches(".*[-_ ]it\\.(ttf|otf|ttc)$");
        boolean hasBold = lower.contains("bold")
                || lower.contains("semibold")
                || lower.contains("demibold")
                || lower.contains("extrabold")
                || lower.contains("black")
                || lower.contains("heavy")
                || lower.contains("medium")
                || lower.contains("demi");
        if (hasBold && hasItalic) {
            return WeightSlot.BOLD_ITALIC;
        }
        if (hasItalic) {
            return WeightSlot.ITALIC;
        }
        if (hasBold) {
            return WeightSlot.BOLD;
        }
        return WeightSlot.REGULAR;
    }

    static int computeSlotPriority(@NonNull WeightSlot slot, @NonNull String fileName) {
        String lower = fileName.toLowerCase(Locale.US);
        switch (slot) {
            case REGULAR:
                if (lower.contains("regular")) return 100;
                if (lower.contains("[wght]") || lower.contains("variable")) return 90;
                if (lower.contains("normal") || lower.contains("book")) return 80;
                if (lower.contains("extralight") || lower.contains("ultralight")) return 15;
                if (lower.contains("thin") || lower.contains("hairline")) return 10;
                if (lower.contains("light")) return 25;
                return 50;
            case BOLD:
            case BOLD_ITALIC:
                if (lower.contains("extrabold") || lower.contains("ultrabold")) return 50;
                if (lower.contains("semibold") || lower.contains("demibold") || lower.contains("demi")) return 85;
                if (lower.contains("black")) return 25;
                if (lower.contains("heavy")) return 35;
                if (lower.contains("medium")) return 70;
                if (lower.contains("bold")) return 100;
                return 40;
            case ITALIC:
                if (lower.contains("extralight") || lower.contains("ultralight")) return 30;
                if (lower.contains("thin") || lower.contains("hairline")) return 20;
                if (lower.contains("light")) return 50;
                return 100;
            default:
                return 0;
        }
    }

    /**
     * Bounds-checked pure-Java SFNT {@code name} table parser returning typographic family name
     * (nameID 16) or family name (nameID 1), falling back to a prettified filename.
     */
    @NonNull
    public static String extractFontFamilyName(@NonNull File file, @Nullable String fallbackFileName) {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long fileLen = raf.length();
            if (fileLen < 12) {
                return prettifyFileName(fallbackFileName);
            }
            byte[] sfnt = new byte[4];
            raf.readFully(sfnt);
            long sfntOffset = 0L;
            if (sfnt[0] == 't' && sfnt[1] == 't' && sfnt[2] == 'c' && sfnt[3] == 'f') {
                if (fileLen < 16) {
                    return prettifyFileName(fallbackFileName);
                }
                raf.seek(12);
                sfntOffset = raf.readInt() & 0xFFFFFFFFL;
                if (sfntOffset + 12 > fileLen) {
                    return prettifyFileName(fallbackFileName);
                }
            }
            raf.seek(sfntOffset + 4);
            int numTables = raf.readUnsignedShort();
            if (numTables <= 0 || numTables > 256) {
                return prettifyFileName(fallbackFileName);
            }
            long dirStart = sfntOffset + 12;
            long nameOffset = -1L;
            int nameLength = 0;
            for (int i = 0; i < numTables; i++) {
                long recPos = dirStart + i * 16L;
                if (recPos + 16 > fileLen) {
                    break;
                }
                raf.seek(recPos);
                int t0 = raf.readUnsignedByte();
                int t1 = raf.readUnsignedByte();
                int t2 = raf.readUnsignedByte();
                int t3 = raf.readUnsignedByte();
                if (t0 == 'n' && t1 == 'a' && t2 == 'm' && t3 == 'e') {
                    raf.readInt(); // checksum
                    nameOffset = raf.readInt() & 0xFFFFFFFFL;
                    nameLength = raf.readInt();
                    break;
                }
            }
            if (nameOffset < 0 || nameLength < 6 || nameLength > 512 * 1024 || nameOffset + nameLength > fileLen) {
                return prettifyFileName(fallbackFileName);
            }
            raf.seek(nameOffset);
            byte[] table = new byte[nameLength];
            raf.readFully(table);

            int count = readU16(table, 2);
            int stringStorageOffset = readU16(table, 4);
            if (stringStorageOffset >= table.length) {
                return prettifyFileName(fallbackFileName);
            }
            String bestPreferred = null;
            String bestFamily = null;
            for (int i = 0; i < count; i++) {
                int r = 6 + i * 12;
                if (r + 12 > table.length) {
                    break;
                }
                int platformId = readU16(table, r);
                int nameId = readU16(table, r + 6);
                if (nameId != 1 && nameId != 16) {
                    continue;
                }
                int len = readU16(table, r + 8);
                int off = readU16(table, r + 10);
                int abs = stringStorageOffset + off;
                if (len <= 0 || abs < stringStorageOffset || abs + len > table.length) {
                    continue;
                }
                String decoded = null;
                if (platformId == 3 || platformId == 0) {
                    decoded = new String(table, abs, len, StandardCharsets.UTF_16BE).trim();
                } else if (platformId == 1) {
                    decoded = new String(table, abs, len, StandardCharsets.ISO_8859_1).trim();
                }
                if (TextUtils.isEmpty(decoded)) {
                    continue;
                }
                if (nameId == 16 && (bestPreferred == null || platformId == 3)) {
                    bestPreferred = decoded;
                } else if (nameId == 1 && (bestFamily == null || platformId == 3)) {
                    bestFamily = decoded;
                }
            }
            String chosen = !TextUtils.isEmpty(bestPreferred) ? bestPreferred : bestFamily;
            if (!TextUtils.isEmpty(chosen)) {
                return sanitizeFamilyName(chosen);
            }
        } catch (Throwable ignored) {
        }
        return prettifyFileName(fallbackFileName);
    }

    @NonNull
    public static String prettifyFileName(@Nullable String fileName) {
        if (TextUtils.isEmpty(fileName)) {
            return "Custom Font";
        }
        String base = fileName.substring(Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\')) + 1);
        int dot = base.lastIndexOf('.');
        if (dot > 0) {
            base = base.substring(0, dot);
        }
        base = base.replaceAll("(?i)[-_ ]?(regular|bolditalic|bold_italic|bold|italic|oblique|medium|semibold|demibold|extrabold|light|thin|black|heavy|variable|\\[wght\\])$", "");
        base = base.replace('_', ' ').replace('-', ' ').replaceAll("\\s+", " ").trim();
        return base.isEmpty() ? "Custom Font" : sanitizeFamilyName(base);
    }

    @NonNull
    private static String sanitizeFamilyName(@NonNull String raw) {
        String cleaned = raw.replaceAll("[\\p{Cntrl}]", "").trim();
        if (cleaned.length() > 40) {
            cleaned = cleaned.substring(0, 40).trim();
        }
        return cleaned.isEmpty() ? "Custom Font" : cleaned;
    }

    private static int readU16(@NonNull byte[] buf, int offset) {
        return ((buf[offset] & 0xFF) << 8) | (buf[offset + 1] & 0xFF);
    }

    @NonNull
    private static String detectFontExtension(@NonNull byte[] header, @Nullable String nameHint) {
        if (header.length >= 4 && header[0] == 'O' && header[1] == 'T' && header[2] == 'T' && header[3] == 'O') {
            return ".otf";
        }
        if (header.length >= 4 && header[0] == 't' && header[1] == 't' && header[2] == 'c' && header[3] == 'f') {
            return ".ttc";
        }
        if (nameHint != null && nameHint.toLowerCase(Locale.US).endsWith(".otf")) {
            return ".otf";
        }
        return ".ttf";
    }

    @NonNull
    private static byte[] readHeader(@NonNull File file, int count) {
        byte[] buf = new byte[count];
        try (FileInputStream fis = new FileInputStream(file)) {
            int off = 0;
            while (off < count) {
                int r = fis.read(buf, off, count - off);
                if (r <= 0) break;
                off += r;
            }
            if (off < count) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                out.write(buf, 0, off);
                return out.toByteArray();
            }
        } catch (Throwable ignored) {
        }
        return buf;
    }

    private static long copyStreamLimited(@NonNull InputStream in, @NonNull File dst, long maxBytes) throws Exception {
        byte[] buf = new byte[8192];
        long total = 0L;
        try (FileOutputStream out = new FileOutputStream(dst)) {
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > maxBytes) {
                    return -1L;
                }
                out.write(buf, 0, n);
            }
            out.flush();
        }
        return total;
    }

    private static boolean moveOrCopyFile(@NonNull File src, @NonNull File dst) {
        if (dst.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dst.delete();
        }
        if (src.renameTo(dst)) {
            return true;
        }
        try (FileInputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            out.flush();
            return true;
        } catch (Throwable e) {
            FileLog.e("NexusFontImporter copy failed", e);
            return false;
        }
    }

    @Nullable
    private static String queryDisplayName(@NonNull Context context, @NonNull Uri uri) {
        try (Cursor c = context.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                return c.getString(0);
            }
        } catch (Throwable ignored) {
        }
        String last = uri.getLastPathSegment();
        return TextUtils.isEmpty(last) ? null : last;
    }

    private static void deleteRecursively(@Nullable File f) {
        if (f == null || !f.exists()) {
            return;
        }
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) {
                    deleteRecursively(c);
                }
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
