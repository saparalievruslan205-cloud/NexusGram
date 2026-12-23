package tw.nekomimi.nekogram.nexus.fonts;

import android.app.Application;
import android.graphics.Typeface;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.Utilities;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class NexusFontTest {

    private File tempFontsRoot;

    @Before
    public void setUp() {
        ApplicationLoader.applicationContext = RuntimeEnvironment.getApplication();
        NexusFontConfig.resetAllForTesting();
        NexusFontManager.resetCacheForTesting();
        tempFontsRoot = new File(RuntimeEnvironment.getApplication().getCacheDir(), "nexus_fonts_test");
        deleteRec(tempFontsRoot);
        assertTrue(tempFontsRoot.mkdirs());
    }

    @After
    public void tearDown() {
        NexusFontConfig.resetAllForTesting();
        NexusFontManager.resetCacheForTesting();
        deleteRec(tempFontsRoot);
    }

    @Test
    public void configSwitchesBuiltInAndCustomFontsAndDeletesCleanly() throws Exception {
        assertEquals(NexusFontConfig.BuiltInFont.SYSTEM.id, NexusFontConfig.getActiveFontId());
        assertFalse(NexusFontManager.isCustomFontActive());

        int v0 = NexusFontConfig.getFontVersion();
        NexusFontConfig.setActiveBuiltInFont(NexusFontConfig.BuiltInFont.SERIF_CLASSIC);
        assertEquals(NexusFontConfig.BuiltInFont.SERIF_CLASSIC, NexusFontConfig.getActiveBuiltInFont());
        assertTrue(NexusFontConfig.getFontVersion() > v0);
        assertTrue(NexusFontManager.isCustomFontActive());

        // Asset routing protects icon/digit fonts and respects applyToMonospace
        assertNull(NexusFontManager.getTypefaceForAsset("fonts/gram.ttf"));
        assertNull(NexusFontManager.getTypefaceForAsset("fonts/num.otf"));
        assertNull(NexusFontManager.getTypefaceForAsset("fonts/rmono.ttf"));
        NexusFontConfig.setApplyToMonospace(true);
        assertNotNull(NexusFontManager.getTypefaceForAsset("fonts/rmono.ttf"));

        // Custom entry add, rename, activate, delete falls back to SYSTEM
        File dummyFont = new File(tempFontsRoot, "dummy/regular.ttf");
        assertTrue(dummyFont.getParentFile().mkdirs());
        try (FileOutputStream fos = new FileOutputStream(dummyFont)) {
            fos.write(buildMinimalTtfWithFamilyName("Inter"));
        }
        NexusFontConfig.CustomFontEntry entry = new NexusFontConfig.CustomFontEntry(
                "custom:test1", "Inter", dummyFont.getAbsolutePath(), null, null, null, 1L);
        NexusFontConfig.addCustomFont(entry);
        assertTrue(NexusFontConfig.setActiveCustomFont("custom:test1"));
        assertTrue(NexusFontConfig.renameCustomFont("custom:test1", "Inter Pro"));
        assertEquals("Inter Pro", NexusFontConfig.getActiveCustomFont().displayName);

        boolean wasActive = NexusFontConfig.deleteCustomFont("custom:test1");
        assertTrue(wasActive);
        assertEquals(NexusFontConfig.BuiltInFont.SYSTEM.id, NexusFontConfig.getActiveFontId());
        assertTrue(NexusFontConfig.getCustomFonts().isEmpty());
    }

    @Test
    public void importerDetectsMagicBytesWeightsAndExtractsSfntName() throws Exception {
        assertTrue(NexusFontImporter.hasValidFontMagic(new byte[]{0x00, 0x01, 0x00, 0x00}));
        assertTrue(NexusFontImporter.hasValidFontMagic("OTTO".getBytes(StandardCharsets.US_ASCII)));
        assertTrue(NexusFontImporter.hasValidFontMagic("true".getBytes(StandardCharsets.US_ASCII)));
        assertTrue(NexusFontImporter.hasValidFontMagic("ttcf".getBytes(StandardCharsets.US_ASCII)));
        assertFalse(NexusFontImporter.hasValidFontMagic(new byte[]{0x25, 0x50, 0x44, 0x46})); // PDF

        assertTrue(NexusFontImporter.hasZipMagic(new byte[]{0x50, 0x4B, 0x03, 0x04}));
        assertFalse(NexusFontImporter.isSafeZipEntryName("../evil.ttf"));
        assertFalse(NexusFontImporter.isSafeZipEntryName("/etc/passwd"));
        assertTrue(NexusFontImporter.isSafeZipEntryName("static/Montserrat-Bold.ttf"));

        assertEquals(NexusFontImporter.WeightSlot.REGULAR, NexusFontImporter.classifyWeightSlot("Montserrat-Regular.ttf"));
        assertEquals(NexusFontImporter.WeightSlot.BOLD, NexusFontImporter.classifyWeightSlot("Montserrat-Bold.ttf"));
        assertEquals(NexusFontImporter.WeightSlot.ITALIC, NexusFontImporter.classifyWeightSlot("Montserrat-Italic.ttf"));
        assertEquals(NexusFontImporter.WeightSlot.BOLD_ITALIC, NexusFontImporter.classifyWeightSlot("Montserrat-BoldItalic.ttf"));

        byte[] ttfBytes = buildMinimalTtfWithFamilyName("Montserrat");
        File f = new File(tempFontsRoot, "test_sfnt.ttf");
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(ttfBytes);
        }
        assertEquals("Montserrat", NexusFontImporter.extractFontFamilyName(f, "fallback-file.ttf"));
    }

    @Test
    public void importerHandlesZipArchiveAndRejectsZipSlipAndJunk() throws Exception {
        ByteArrayOutputStream zipOutBytes = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(zipOutBytes)) {
            putZipEntry(zos, "static/Poppins-Regular.ttf", buildMinimalTtfWithFamilyName("Poppins"));
            putZipEntry(zos, "static/Poppins-Bold.ttf", buildMinimalTtfWithFamilyName("Poppins"));
            putZipEntry(zos, "static/Poppins-Italic.ttf", buildMinimalTtfWithFamilyName("Poppins"));
            putZipEntry(zos, "__MACOSX/._Poppins-Regular.ttf", buildMinimalTtfWithFamilyName("Junk"));
            putZipEntry(zos, "../evil.ttf", buildMinimalTtfWithFamilyName("Evil"));
            putZipEntry(zos, "OFL.txt", "License text".getBytes(StandardCharsets.UTF_8));
        }

        NexusFontImporter.ImportResult res = NexusFontImporter.importFromStream(
                new ByteArrayInputStream(zipOutBytes.toByteArray()),
                "Poppins.zip",
                tempFontsRoot,
                fontFile -> true
        );
        assertTrue(res.isSuccess());
        assertEquals(1, res.importedEntries.size());
        NexusFontConfig.CustomFontEntry imported = res.importedEntries.get(0);
        assertEquals("Poppins", imported.displayName);
        assertNotNull(imported.regularPath);
        assertNotNull(imported.boldPath);
        assertNotNull(imported.italicPath);
        assertNull(imported.boldItalicPath);
        assertEquals(3, imported.weightCount());
        assertTrue(new File(imported.regularPath).exists());
        assertTrue(new File(imported.boldPath).exists());
        assertTrue(new File(imported.italicPath).exists());

        // Unsupported file bytes fail cleanly
        NexusFontImporter.ImportResult bad = NexusFontImporter.importFromStream(
                new ByteArrayInputStream("NOT_A_FONT_AT_ALL".getBytes(StandardCharsets.UTF_8)),
                "fake.ttf",
                tempFontsRoot,
                fontFile -> true
        );
        assertFalse(bad.isSuccess());
    }

    @Test
    public void importerZipSelectsBoldOverBlackAndItalicOverExtraLightAndIgnoresJunkCount() throws Exception {
        byte[] regularBytes = padBytes(buildMinimalTtfWithFamilyName("WeightTest"), 11);
        byte[] blackBytes = padBytes(buildMinimalTtfWithFamilyName("WeightTest"), 22);
        byte[] boldBytes = padBytes(buildMinimalTtfWithFamilyName("WeightTest"), 33);
        byte[] extraLightItalicBytes = padBytes(buildMinimalTtfWithFamilyName("WeightTest"), 44);
        byte[] italicBytes = padBytes(buildMinimalTtfWithFamilyName("WeightTest"), 55);

        ByteArrayOutputStream zipOutBytes = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(zipOutBytes)) {
            for (int i = 0; i < 70; i++) {
                putZipEntry(zos, "__MACOSX/._junk_" + i + ".ttf", new byte[]{1, 2, 3, 4});
            }
            putZipEntry(zos, "static/WeightTest-Black.ttf", blackBytes);
            putZipEntry(zos, "static/WeightTest-Bold.ttf", boldBytes);
            putZipEntry(zos, "static/WeightTest-ExtraLightItalic.ttf", extraLightItalicBytes);
            putZipEntry(zos, "static/WeightTest-Italic.ttf", italicBytes);
            putZipEntry(zos, "static/WeightTest-Regular.ttf", regularBytes);
        }

        NexusFontImporter.ImportResult res = NexusFontImporter.importFromStream(
                new ByteArrayInputStream(zipOutBytes.toByteArray()),
                "WeightTest.zip",
                tempFontsRoot,
                fontFile -> true
        );
        assertTrue(res.isSuccess());
        assertEquals(1, res.importedEntries.size());
        NexusFontConfig.CustomFontEntry imported = res.importedEntries.get(0);
        assertEquals(regularBytes.length, new File(imported.regularPath).length());
        assertNotNull(imported.boldPath);
        assertEquals("Expected Bold over Black", boldBytes.length, new File(imported.boldPath).length());
        assertNotNull(imported.italicPath);
        assertEquals("Expected Italic over ExtraLightItalic", italicBytes.length, new File(imported.italicPath).length());
    }

    @Test
    public void protectedIconTypefaceIsNotOverwrittenByResolveOrViewTree() {
        Typeface protectedTf = Typeface.create("serif", Typeface.ITALIC);
        NexusFontManager.registerProtectedTypeface(protectedTf);
        NexusFontConfig.setActiveBuiltInFont(NexusFontConfig.BuiltInFont.MONOSPACE_CLASSIC);
        assertTrue(NexusFontManager.isCustomFontActive());
        assertSame(protectedTf, NexusFontManager.resolveTypeface(protectedTf));
    }

    @Test
    public void deleteCustomFontRefusesSiblingOrRootDirectory() throws Exception {
        File storageRoot = NexusFontConfig.getFontsStorageDir();
        if (!storageRoot.exists()) {
            assertTrue(storageRoot.mkdirs());
        }
        File siblingDir = new File(storageRoot.getParentFile(), NexusFontConfig.FONTS_DIR_NAME + "_evil");
        File siblingFile = new File(siblingDir, "keep.ttf");
        assertTrue(siblingDir.mkdirs() || siblingDir.exists());
        try (FileOutputStream fos = new FileOutputStream(siblingFile)) {
            fos.write(buildMinimalTtfWithFamilyName("Keep"));
        }

        NexusFontConfig.CustomFontEntry siblingEntry = new NexusFontConfig.CustomFontEntry(
                "custom:sibling", "Evil", siblingFile.getAbsolutePath(), null, null, null, 1L);
        NexusFontConfig.addCustomFont(siblingEntry);
        NexusFontConfig.deleteCustomFont("custom:sibling");

        File rootFile = new File(storageRoot, "root_marker.ttf");
        try (FileOutputStream fos = new FileOutputStream(rootFile)) {
            fos.write(buildMinimalTtfWithFamilyName("Root"));
        }
        NexusFontConfig.CustomFontEntry rootEntry = new NexusFontConfig.CustomFontEntry(
                "custom:root", "Root", rootFile.getAbsolutePath(), null, null, null, 2L);
        NexusFontConfig.addCustomFont(rootEntry);
        NexusFontConfig.deleteCustomFont("custom:root");

        if (Utilities.globalQueue != null) {
            CountDownLatch latch = new CountDownLatch(1);
            Utilities.globalQueue.postRunnable(latch::countDown);
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        }

        try {
            assertTrue("Sibling directory must not be deleted", siblingFile.exists());
            assertTrue("Fonts storage root must not be deleted", rootFile.exists());
        } finally {
            deleteRec(siblingDir);
            //noinspection ResultOfMethodCallIgnored
            rootFile.delete();
        }
    }

    private static byte[] padBytes(byte[] src, int extra) {
        byte[] out = new byte[src.length + extra];
        System.arraycopy(src, 0, out, 0, src.length);
        return out;
    }

    private static void putZipEntry(ZipOutputStream zos, String name, byte[] data) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(data);
        zos.closeEntry();
    }

    /**
     * Synthesizes a minimal valid SFNT/TTF container containing a single {@code name} table
     * with Platform 3 (Windows Unicode BMP) UTF-16BE {@code nameID=1} family name.
     */
    private static byte[] buildMinimalTtfWithFamilyName(String familyName) throws Exception {
        byte[] nameBytes = familyName.getBytes(StandardCharsets.UTF_16BE);
        ByteArrayOutputStream nameTable = new ByteArrayOutputStream();
        DataOutputStream nt = new DataOutputStream(nameTable);
        nt.writeShort(0); // format
        nt.writeShort(1); // count
        nt.writeShort(6 + 12); // stringOffset
        // NameRecord
        nt.writeShort(3); // platformID = Windows
        nt.writeShort(1); // encodingID = Unicode BMP
        nt.writeShort(0x0409); // en-US
        nt.writeShort(1); // nameID = Font Family name
        nt.writeShort(nameBytes.length);
        nt.writeShort(0); // offset in string storage
        nt.write(nameBytes);
        nt.flush();
        byte[] ntData = nameTable.toByteArray();

        ByteArrayOutputStream fileOut = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(fileOut);
        // Offset table (12 bytes)
        out.writeInt(0x00010000); // sfntVersion = TTF
        out.writeShort(1); // numTables
        out.writeShort(16); // searchRange
        out.writeShort(0); // entrySelector
        out.writeShort(0); // rangeShift
        // Table record for 'name' (16 bytes) -> offset 28
        out.writeBytes("name");
        out.writeInt(0); // checksum
        out.writeInt(28); // table offset
        out.writeInt(ntData.length);
        out.write(ntData);
        out.flush();
        return fileOut.toByteArray();
    }

    @Test
    public void allBundledAssetFontsExistWithValidTtfMagicAndUniqueIds() throws Exception {
        java.util.Set<String> seenIds = new java.util.HashSet<>();
        File assetsRoot = new File("src/main/assets");
        assertTrue("Expected src/main/assets directory", assetsRoot.isDirectory());

        int assetCount = 0;
        for (NexusFontConfig.BuiltInFont font : NexusFontConfig.BuiltInFont.values()) {
            assertTrue("Duplicate BuiltInFont id: " + font.id, seenIds.add(font.id));
            if (font.isAssetFont()) {
                assetCount++;
                File regFile = new File(assetsRoot, font.assetRegularPath);
                assertTrue("Missing font asset: " + regFile.getPath(), regFile.isFile() && regFile.length() > 1000);
                try (java.io.FileInputStream fis = new java.io.FileInputStream(regFile)) {
                    byte[] magic = new byte[4];
                    assertEquals(4, fis.read(magic));
                    assertTrue("Invalid TTF/OTF magic for " + font.assetRegularPath, NexusFontImporter.hasValidFontMagic(magic));
                }
                if (font.assetBoldPath != null) {
                    File boldFile = new File(assetsRoot, font.assetBoldPath);
                    assertTrue("Missing bold font asset: " + boldFile.getPath(), boldFile.isFile() && boldFile.length() > 1000);
                }
                if (font.assetItalicPath != null) {
                    File italicFile = new File(assetsRoot, font.assetItalicPath);
                    assertTrue("Missing italic font asset: " + italicFile.getPath(), italicFile.isFile() && italicFile.length() > 1000);
                }
            }
        }
        assertTrue("Expected at least 20 bundled asset fonts, found " + assetCount, assetCount >= 20);
    }

    private static void deleteRec(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRec(c);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
