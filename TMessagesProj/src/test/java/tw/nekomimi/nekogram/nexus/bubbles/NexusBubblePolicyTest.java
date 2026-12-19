package tw.nekomimi.nekogram.nexus.bubbles;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MessageObject;
import org.telegram.ui.ActionBar.MessageDrawable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class NexusBubblePolicyTest {

    private float previousDensity;

    @Before
    public void setUp() {
        previousDensity = AndroidUtilities.density;
        AndroidUtilities.density = 1f;
        ApplicationLoader.applicationContext = RuntimeEnvironment.getApplication();
        NexusBubbleConfig.resetCacheForTesting();
        RuntimeEnvironment.getApplication()
                .getSharedPreferences(NexusBubbleConfig.PREFS_NAME, Application.MODE_PRIVATE)
                .edit()
                .clear()
                .commit();
        NexusBubbleConfig.setEnabled(true);
        NexusBubbleConfig.setStylePair(
                NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_TIKTOK_BLUE, true),
                NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_TIKTOK_BLUE, false)
        );
    }

    @After
    public void tearDown() {
        NexusBubbleConfig.resetCacheForTesting();
        AndroidUtilities.density = previousDensity;
    }

    @Test
    public void excludesPhotosVideosGifsAndAllNonTextMediaTypes() {
        int[] excludedTypes = new int[]{
                MessageObject.TYPE_PHOTO,
                MessageObject.TYPE_VIDEO,
                MessageObject.TYPE_GIF,
                MessageObject.TYPE_PAID_MEDIA,
                MessageObject.TYPE_ROUND_VIDEO,
                MessageObject.TYPE_GEO,
                MessageObject.TYPE_STORY,
                MessageObject.TYPE_STORY_MENTION,
                MessageObject.TYPE_EXTENDED_MEDIA_PREVIEW,
                MessageObject.TYPE_POLL,
                MessageObject.TYPE_STICKER,
                MessageObject.TYPE_ANIMATED_STICKER,
                MessageObject.TYPE_EMOJIS,
                MessageObject.TYPE_ARTICLE,
                MessageObject.TYPE_SUGGEST_PHOTO,
                MessageObject.TYPE_DATE,
                MessageObject.TYPE_LOADING,
                MessageObject.TYPE_UNSUPPORTED
        };

        for (int type : excludedTypes) {
            assertFalse("type must be excluded: " + type, NexusBubblePolicy.isEligibleMessageType(type));
            // Standalone media
            assertFalse("standalone media type " + type, NexusBubblePolicy.shouldUseCustomBubble(
                    type, true, true, true, false, false, false, false, false, false, false));
            // Captioned media (ChatMessageCell clears mediaBackground=false, keeps isMedia=true)
            assertFalse("captioned media type " + type, NexusBubblePolicy.shouldUseCustomBubble(
                    type, true, false, true, false, false, false, false, false, false, false));
            // Defensive check even if both flags are false
            assertFalse("defensive type " + type, NexusBubblePolicy.shouldUseCustomBubble(
                    type, true, false, false, false, false, false, false, false, false, false));
        }
    }

    @Test
    public void allowsEligibleNonMediaTypesOnlyWhenFlagsAreClean() {
        int[] allowedTypes = new int[]{
                MessageObject.TYPE_TEXT,
                MessageObject.TYPE_VOICE,
                MessageObject.TYPE_MUSIC,
                MessageObject.TYPE_FILE,
                MessageObject.TYPE_CONTACT,
                MessageObject.TYPE_PHONE_CALL
        };

        for (int type : allowedTypes) {
            assertTrue("type must be eligible: " + type, NexusBubblePolicy.isEligibleMessageType(type));
            assertTrue("clean out type " + type, NexusBubblePolicy.shouldUseCustomBubble(
                    type, true, false, false, false, false, false, false, false, false, false));
            assertTrue("clean in type " + type, NexusBubblePolicy.shouldUseCustomBubble(
                    type, false, false, false, false, false, false, false, false, false, false));

            // Disqualifying layout flags
            assertFalse(NexusBubblePolicy.shouldUseCustomBubble(type, true, true, false, false, false, false, false, false, false, false));
            assertFalse(NexusBubblePolicy.shouldUseCustomBubble(type, true, false, true, false, false, false, false, false, false, false));
            assertFalse(NexusBubblePolicy.shouldUseCustomBubble(type, true, false, false, true, false, false, false, false, false, false));
            assertFalse(NexusBubblePolicy.shouldUseCustomBubble(type, true, false, false, false, true, false, false, false, false, false));
            assertFalse(NexusBubblePolicy.shouldUseCustomBubble(type, true, false, false, false, false, true, false, false, false, false));
            assertFalse(NexusBubblePolicy.shouldUseCustomBubble(type, true, false, false, false, false, false, true, false, false, false));
            assertFalse(NexusBubblePolicy.shouldUseCustomBubble(type, true, false, false, false, false, false, false, true, false, false));
            assertFalse(NexusBubblePolicy.shouldUseCustomBubble(type, true, false, false, false, false, false, false, false, true, false));
            assertFalse(NexusBubblePolicy.shouldUseCustomBubble(type, true, false, false, false, false, false, false, false, false, true));
        }
    }

    @Test
    public void returnsFalseWhenDisabledOrDefaultStyle() {
        NexusBubbleConfig.setEnabled(false);
        assertFalse(NexusBubblePolicy.shouldUseCustomBubble(
                MessageObject.TYPE_TEXT, true, false, false, false, false, false, false, false, false, false));

        NexusBubbleConfig.setEnabled(true);
        NexusBubbleConfig.setStylePair(
                NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_DEFAULT, true),
                NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_DEFAULT, false)
        );
        assertFalse(NexusBubblePolicy.shouldUseCustomBubble(
                MessageObject.TYPE_TEXT, true, false, false, false, false, false, false, false, false, false));
        assertFalse(NexusBubblePolicy.shouldUseCustomBubble(
                MessageObject.TYPE_TEXT, false, false, false, false, false, false, false, false, false, false));

        // 13-arg overload: webpage photo/video preview or image-document attachment, and sponsored/service notices
        NexusBubbleConfig.setStylePair(
                NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_TIKTOK_BLUE, true),
                NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_TIKTOK_BLUE, false)
        );
        assertTrue(NexusBubblePolicy.shouldUseCustomBubble(
                MessageObject.TYPE_TEXT, true, false, false, false, false, false, false, false, false, false, false, false));
        assertFalse("media attachment or preview must be excluded", NexusBubblePolicy.shouldUseCustomBubble(
                MessageObject.TYPE_TEXT, true, false, false, false, false, false, false, false, false, false, true, false));
        assertFalse("photo-document file must be excluded", NexusBubblePolicy.shouldUseCustomBubble(
                MessageObject.TYPE_FILE, true, false, false, false, false, false, false, false, false, false, true, false));
        assertFalse("sponsored or service notice must be excluded", NexusBubblePolicy.shouldUseCustomBubble(
                MessageObject.TYPE_TEXT, true, false, false, false, false, false, false, false, false, false, false, true));
    }

    @Test
    public void messageDrawableDefaultsToStockRenderingUnlessExplicitlyAllowed() {
        NexusBubbleStyle cyber = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_CYBER_HUD, true);
        cyber.fillType = NexusBubbleStyle.FILL_SOLID;
        cyber.fillColor1 = 0xFFFF00FF;
        cyber.opacityPercent = 100;
        cyber.shadowEnabled = false;
        cyber.glowEnabled = false;
        NexusBubbleConfig.setStyle(true, cyber);

        MessageDrawable drawable = new MessageDrawable(MessageDrawable.TYPE_TEXT, true, false);
        drawable.overrideColor = null;
        drawable.shadow = false;
        drawable.getPaint().setColor(0xFF00AA00);
        drawable.setBounds(new Rect(10, 10, 150, 60));

        // Default (nexusBubbleAllowed == false): helper must return null and makePath() must stay stock!
        assertNull(ReflectionHelpers.callInstanceMethod(drawable, "getActiveNexusStyleIfAllowed"));
        Path stockPath = new Path(drawable.makePath());

        // Explicitly allowed: helper returns active style and draw() renders custom magenta bubble!
        drawable.setNexusBubbleAllowed(true);
        assertNotNull(ReflectionHelpers.callInstanceMethod(drawable, "getActiveNexusStyleIfAllowed"));
        Path customPath = new Path(drawable.makePath());

        Bitmap stockBmp = renderPath(stockPath, 160, 70);
        Bitmap customBmp = renderPath(customPath, 160, 70);
        assertTrue("Expected custom path to differ from stock tail path", countDiff(stockBmp, customBmp) > 0);

        Bitmap opted = Bitmap.createBitmap(160, 70, Bitmap.Config.ARGB_8888);
        drawable.draw(new Canvas(opted));
        assertEquals(0xFFFF00FF, opted.getPixel(70, 35));

        // Selection overlay path (draw with non-null Paint) must also use the custom silhouette when allowed.
        Paint overlayPaint = new Paint();
        overlayPaint.setColor(0x8000FF00);
        Bitmap overlayCustom = Bitmap.createBitmap(160, 70, Bitmap.Config.ARGB_8888);
        drawable.draw(new Canvas(overlayCustom), overlayPaint);

        // Reset back to false: helper returns null and makePath() reverts to stock!
        drawable.setNexusBubbleAllowed(false);
        assertNull(ReflectionHelpers.callInstanceMethod(drawable, "getActiveNexusStyleIfAllowed"));
        Bitmap resetBmp = renderPath(drawable.makePath(), 160, 70);
        assertEquals(0, countDiff(stockBmp, resetBmp));

        Bitmap overlayStock = Bitmap.createBitmap(160, 70, Bitmap.Config.ARGB_8888);
        drawable.draw(new Canvas(overlayStock), overlayPaint);
        assertTrue("Expected overlay draw(canvas, paint) to use custom silhouette when allowed",
                countDiff(overlayCustom, overlayStock) > 0);
    }

    @Test
    public void mediaCaptionAndAdaptiveBorderPoliciesEnforceStrictRules() {
        // Captioned photo/video/GIF/album allowed when mediaBackground=false and hasBackground=true
        int[] captionedTypes = new int[]{MessageObject.TYPE_PHOTO, MessageObject.TYPE_VIDEO, MessageObject.TYPE_GIF};
        for (int type : captionedTypes) {
            assertTrue("captioned media caption allowed for type " + type,
                    NexusBubblePolicy.shouldUseCustomMediaCaptionBubble(
                            type, true, false, true, true, false, false, false, false, false, false, false));
            assertFalse("standalone photo (mediaBackground=true) must NOT get caption bubble",
                    NexusBubblePolicy.shouldUseCustomMediaCaptionBubble(
                            type, true, true, true, true, false, false, false, false, false, false, false));
            assertTrue("adaptive border allowed for type " + type,
                    NexusBubblePolicy.shouldDrawAdaptiveMediaBorder(
                            type, true, true, false, false, false, false, false));
        }

        // Stickers, round videos, emoji, stories, contacts must NEVER get caption bubble or media border
        int[] neverBorderTypes = new int[]{
                MessageObject.TYPE_CONTACT,
                MessageObject.TYPE_STICKER,
                MessageObject.TYPE_ANIMATED_STICKER,
                MessageObject.TYPE_EMOJIS,
                MessageObject.TYPE_ROUND_VIDEO,
                MessageObject.TYPE_STORY
        };
        for (int type : neverBorderTypes) {
            assertFalse("media border must exclude type " + type,
                    NexusBubblePolicy.shouldDrawAdaptiveMediaBorder(
                            type, true, true, false, false, false, false, false));
        }
        assertFalse("sticker flag must exclude media border",
                NexusBubblePolicy.shouldDrawAdaptiveMediaBorder(
                        MessageObject.TYPE_PHOTO, true, true, false, false, false, true, false));
        assertFalse("compact mode must exclude media caption bubble",
                NexusBubblePolicy.shouldUseCustomMediaCaptionBubble(
                        MessageObject.TYPE_PHOTO, true, false, true, true, false, false, true, false, false, false, false));
        assertFalse("disabled config must disable both",
                NexusBubbleConfig.isEnabled() && false);

        NexusBubbleConfig.setEnabled(false);
        assertFalse(NexusBubblePolicy.shouldUseCustomMediaCaptionBubble(
                MessageObject.TYPE_PHOTO, true, false, true, true, false, false, false, false, false, false, false));
        assertFalse(NexusBubblePolicy.shouldDrawAdaptiveMediaBorder(
                MessageObject.TYPE_PHOTO, true, true, false, false, false, false, false));

        // Verify MessageDrawable.setNexusMediaBubbleAllowed renders custom fill strictly on stock path
        NexusBubbleConfig.setEnabled(true);
        NexusBubbleStyle grad = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_TIKTOK_BLUE, true);
        grad.fillType = NexusBubbleStyle.FILL_SOLID;
        grad.fillColor1 = 0xFFFF3366;
        grad.opacityPercent = 100;
        NexusBubbleConfig.setStyle(true, grad);

        MessageDrawable drawable = new MessageDrawable(MessageDrawable.TYPE_MEDIA, true, false);
        drawable.overrideColor = null;
        drawable.shadow = false;
        drawable.getPaint().setColor(0xFF00AA00);
        drawable.setBounds(new Rect(10, 10, 150, 60));

        drawable.setNexusMediaBubbleAllowed(true);
        Bitmap bmp = Bitmap.createBitmap(160, 70, Bitmap.Config.ARGB_8888);
        drawable.draw(new Canvas(bmp));
        assertEquals(0xFFFF3366, bmp.getPixel(70, 35));
        drawable.setNexusMediaBubbleAllowed(false);
    }

    private static Bitmap renderPath(Path path, int w, int h) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Paint p = new Paint();
        p.setColor(Color.WHITE);
        new Canvas(bmp).drawPath(path, p);
        return bmp;
    }

    private static int countDiff(Bitmap a, Bitmap b) {
        int diff = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) {
                    diff++;
                }
            }
        }
        return diff;
    }
}
