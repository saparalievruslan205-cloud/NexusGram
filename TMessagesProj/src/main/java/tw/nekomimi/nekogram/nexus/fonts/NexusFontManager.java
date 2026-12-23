package tw.nekomimi.nekogram.nexus.fonts;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Build;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.SimpleTextView;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedTextView;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import tw.nekomimi.nekogram.helpers.TypefaceHelper;

/**
 * Runtime manager and view-tree applier for Nexus Font Studio.
 * Caches active Regular/Medium/Bold/Italic/BoldItalic {@link Typeface} instances keyed by
 * {@link NexusFontConfig#getFontVersion()} with zero allocations on steady-state draw paths.
 */
public final class NexusFontManager {

    private static final int STYLE_MONOSPACE = -1;
    private static final Object LOCK = new Object();
    private static int cachedVersion = -1;
    @Nullable
    private static FontBundle cachedBundle;
    private static volatile boolean fontChangedInSession;
    private static final Set<Typeface> PROTECTED_TYPEFACES =
            Collections.newSetFromMap(new ConcurrentHashMap<>());

    private static final Map<String, Typeface> PREVIEW_CACHE = new HashMap<>();

    private static final class FontBundle {
        final boolean active;
        final boolean applyToMonospace;
        @NonNull final Typeface regular;
        @NonNull final Typeface medium;
        @NonNull final Typeface bold;
        @NonNull final Typeface italic;
        @NonNull final Typeface boldItalic;

        FontBundle(
                boolean active,
                boolean applyToMonospace,
                @NonNull Typeface regular,
                @NonNull Typeface medium,
                @NonNull Typeface bold,
                @NonNull Typeface italic,
                @NonNull Typeface boldItalic) {
            this.active = active;
            this.applyToMonospace = applyToMonospace;
            this.regular = regular;
            this.medium = medium;
            this.bold = bold;
            this.italic = italic;
            this.boldItalic = boldItalic;
        }
    }

    private NexusFontManager() {
    }

    public static int getFontVersion() {
        return NexusFontConfig.getFontVersion();
    }

    public static boolean isCustomFontActive() {
        if (ApplicationLoader.applicationContext == null) {
            return false;
        }
        return getBundle().active;
    }

    public static boolean shouldApplyToViewTree() {
        return isCustomFontActive() || fontChangedInSession;
    }

    public static boolean isProtectedAssetPath(@Nullable String assetPath) {
        if (TextUtils.isEmpty(assetPath)) {
            return false;
        }
        return assetPath.contains("gram.ttf")
                || assetPath.contains("num.otf")
                || assetPath.toLowerCase(Locale.US).contains("emoji");
    }

    public static void registerProtectedTypeface(@Nullable Typeface tf) {
        if (tf != null && PROTECTED_TYPEFACES.size() < 64) {
            PROTECTED_TYPEFACES.add(tf);
        }
    }

    public static boolean isProtectedTypeface(@Nullable Typeface tf) {
        return tf != null && PROTECTED_TYPEFACES.contains(tf);
    }

    @NonNull
    public static Typeface getRegularTypeface() {
        FontBundle b = getBundle();
        return b.active ? b.regular : Typeface.DEFAULT;
    }

    @NonNull
    public static Typeface getMediumTypeface() {
        FontBundle b = getBundle();
        return b.active ? b.medium : Typeface.DEFAULT_BOLD;
    }

    @NonNull
    public static Typeface getBoldTypeface() {
        FontBundle b = getBundle();
        return b.active ? b.bold : Typeface.DEFAULT_BOLD;
    }

    @NonNull
    public static Typeface getItalicTypeface() {
        FontBundle b = getBundle();
        return b.active ? b.italic : Typeface.create(Typeface.DEFAULT, Typeface.ITALIC);
    }

    @NonNull
    public static Typeface getBoldItalicTypeface() {
        FontBundle b = getBundle();
        return b.active ? b.boldItalic : Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC);
    }

    @NonNull
    public static Typeface getMonospaceTypeface() {
        FontBundle b = getBundle();
        return (b.active && b.applyToMonospace) ? b.regular : Typeface.MONOSPACE;
    }

    /**
     * Routes Telegram asset font requests ({@code AndroidUtilities.getTypeface}) through the active
     * custom font while protecting icon/digit/emoji fonts ({@code gram.ttf}, {@code num.otf}).
     */
    @Nullable
    public static Typeface getTypefaceForAsset(@Nullable String assetPath) {
        if (TextUtils.isEmpty(assetPath) || ApplicationLoader.applicationContext == null) {
            return null;
        }
        FontBundle b = getBundle();
        if (!b.active) {
            return null;
        }
        if (isProtectedAssetPath(assetPath)) {
            return null;
        }
        if (assetPath.contains("rmono")) {
            return b.applyToMonospace ? b.regular : null;
        }
        boolean italic = assetPath.contains("italic");
        if (assetPath.contains("extrabold") || assetPath.contains("rbold")) {
            return italic ? b.boldItalic : b.bold;
        }
        if (assetPath.contains("medium") || assetPath.contains("condensedbold")) {
            return italic ? b.boldItalic : b.medium;
        }
        if (italic) {
            return b.italic;
        }
        return b.regular;
    }

    /**
     * Routes {@code TypefaceHelper.createTypeface(weight, italic)} requests through the active font.
     */
    @Nullable
    public static Typeface getTypefaceForWeight(int weight, boolean italic) {
        if (ApplicationLoader.applicationContext == null) {
            return null;
        }
        FontBundle b = getBundle();
        if (!b.active) {
            return null;
        }
        if (weight >= 650) {
            return italic ? b.boldItalic : b.bold;
        }
        if (weight >= 500) {
            return italic ? b.boldItalic : b.medium;
        }
        return italic ? b.italic : b.regular;
    }

    @Nullable
    public static Typeface resolveTypefaceForView(@Nullable View view, @Nullable Typeface requested) {
        if (view != null && view.getTag(R.id.nexus_font_ignore_tag) != null) {
            return requested;
        }
        return resolveTypeface(requested);
    }

    /**
     * Maps any requested {@link Typeface} to its matching weight/slant in the active font bundle.
     */
    @Nullable
    public static Typeface resolveTypeface(@Nullable Typeface requested) {
        if (ApplicationLoader.applicationContext == null) {
            return requested;
        }
        FontBundle b = getBundle();
        if (!b.active) {
            return requested;
        }
        if (requested == null) {
            return b.regular;
        }
        if (isProtectedTypeface(requested)) {
            return requested;
        }
        if (requested == Typeface.MONOSPACE && !b.applyToMonospace) {
            return requested;
        }
        if (requested == b.regular || requested == b.medium || requested == b.bold
                || requested == b.italic || requested == b.boldItalic) {
            return requested;
        }
        int style = requested.getStyle();
        boolean isBold = (style & Typeface.BOLD) != 0;
        boolean isItalic = (style & Typeface.ITALIC) != 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && !isBold) {
            isBold = requested.getWeight() >= 550;
        }
        if (isBold && isItalic) {
            return b.boldItalic;
        }
        if (isBold) {
            return b.bold;
        }
        if (isItalic) {
            return b.italic;
        }
        return b.regular;
    }

    @NonNull
    public static Typeface getPreviewTypefaceForBuiltIn(@NonNull NexusFontConfig.BuiltInFont font) {
        synchronized (PREVIEW_CACHE) {
            Typeface cached = PREVIEW_CACHE.get(font.id);
            if (cached != null) {
                return cached;
            }
            Typeface loaded = createBuiltInRegularTypeface(font);
            PREVIEW_CACHE.put(font.id, loaded);
            return loaded;
        }
    }

    @NonNull
    public static Typeface getPreviewTypefaceForCustom(@NonNull NexusFontConfig.CustomFontEntry entry) {
        synchronized (PREVIEW_CACHE) {
            Typeface cached = PREVIEW_CACHE.get(entry.id);
            if (cached != null) {
                return cached;
            }
            Typeface loaded = loadFileTypeface(entry.regularPath, Typeface.DEFAULT);
            PREVIEW_CACHE.put(entry.id, loaded);
            return loaded;
        }
    }

    public static void evictPreviewCache(@Nullable String id) {
        synchronized (PREVIEW_CACHE) {
            if (id == null) {
                PREVIEW_CACHE.clear();
            } else {
                PREVIEW_CACHE.remove(id);
            }
        }
    }

    /**
     * Recursively applies the active Nexus font to standard {@link TextView}, {@link SimpleTextView},
     * and {@link AnimatedTextView} nodes inside {@code root}, skipping any subtree tagged with
     * {@code R.id.nexus_font_ignore_tag} and guarding redundant work with {@code R.id.nexus_font_tag}.
     */
    public static void applyToViewTree(@Nullable View root) {
        if (root == null || ApplicationLoader.applicationContext == null) {
            return;
        }
        if (root.getTag(R.id.nexus_font_ignore_tag) != null) {
            return;
        }
        int version = NexusFontConfig.getFontVersion();
        FontBundle bundle = getBundle();
        if (root instanceof TextView) {
            Object tag = root.getTag(R.id.nexus_font_tag);
            if (!(tag instanceof Integer) || (Integer) tag != version) {
                TextView tv = (TextView) root;
                Typeface cur = tv.getTypeface();
                if (!isProtectedTypeface(cur) && (bundle.active || tag != null)) {
                    int originalStyle;
                    Object styleTag = tv.getTag(R.id.nexus_font_style_tag);
                    if (styleTag instanceof Integer) {
                        originalStyle = (Integer) styleTag;
                    } else {
                        originalStyle = extractStyle(cur);
                        tv.setTag(R.id.nexus_font_style_tag, originalStyle);
                    }
                    tv.setTypeface(resolveStyleTypeface(bundle, originalStyle));
                    tv.setTag(R.id.nexus_font_tag, version);
                }
            }
        } else if (root instanceof SimpleTextView) {
            Object tag = root.getTag(R.id.nexus_font_tag);
            if (!(tag instanceof Integer) || (Integer) tag != version) {
                SimpleTextView stv = (SimpleTextView) root;
                Typeface cur = stv.getTextPaint() != null ? stv.getTextPaint().getTypeface() : null;
                if (!isProtectedTypeface(cur) && (bundle.active || tag != null)) {
                    int originalStyle;
                    Object styleTag = stv.getTag(R.id.nexus_font_style_tag);
                    if (styleTag instanceof Integer) {
                        originalStyle = (Integer) styleTag;
                    } else {
                        originalStyle = extractStyle(cur);
                        stv.setTag(R.id.nexus_font_style_tag, originalStyle);
                    }
                    stv.setTypeface(resolveStyleTypeface(bundle, originalStyle));
                    stv.setTag(R.id.nexus_font_tag, version);
                    stv.requestLayout();
                    stv.invalidate();
                }
            }
        } else if (root instanceof AnimatedTextView) {
            Object tag = root.getTag(R.id.nexus_font_tag);
            if (!(tag instanceof Integer) || (Integer) tag != version) {
                AnimatedTextView atv = (AnimatedTextView) root;
                Typeface cur = atv.getPaint() != null ? atv.getPaint().getTypeface() : null;
                if (!isProtectedTypeface(cur) && (bundle.active || tag != null)) {
                    int originalStyle;
                    Object styleTag = atv.getTag(R.id.nexus_font_style_tag);
                    if (styleTag instanceof Integer) {
                        originalStyle = (Integer) styleTag;
                    } else {
                        originalStyle = extractStyle(cur);
                        atv.setTag(R.id.nexus_font_style_tag, originalStyle);
                    }
                    atv.setTypeface(resolveStyleTypeface(bundle, originalStyle));
                    atv.setTag(R.id.nexus_font_tag, version);
                    atv.requestLayout();
                    atv.invalidate();
                }
            }
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            int count = vg.getChildCount();
            for (int i = 0; i < count; i++) {
                applyToViewTree(vg.getChildAt(i));
            }
        }
    }

    /**
     * Clears Telegram's cached typefaces, updates {@link Theme} text paints, refreshes the live
     * activity view tree, and posts {@link NotificationCenter#reloadInterface} so every screen
     * picks up the newly selected font cleanly.
     */
    public static void applyFontChangeGlobally(@Nullable Activity activity) {
        fontChangedInSession = true;
        synchronized (LOCK) {
            cachedVersion = -1;
            cachedBundle = null;
        }
        AndroidUtilities.clearTypefaceCache();
        TypefaceHelper.resetCachedSupport();
        try {
            Theme.applyNexusFonts();
        } catch (Throwable e) {
            FileLog.e("NexusFontManager applyNexusFonts failed", e);
        }
        if (activity != null && activity.getWindow() != null) {
            try {
                applyToViewTree(activity.getWindow().getDecorView());
            } catch (Throwable e) {
                FileLog.e("NexusFontManager applyToViewTree failed", e);
            }
        }
        try {
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.reloadInterface);
        } catch (Throwable ignored) {
        }
    }

    public static void resetCacheForTesting() {
        synchronized (LOCK) {
            cachedVersion = -1;
            cachedBundle = null;
            fontChangedInSession = false;
            PROTECTED_TYPEFACES.clear();
            PREVIEW_CACHE.clear();
        }
    }

    @NonNull
    private static FontBundle getBundle() {
        int currentVersion = NexusFontConfig.getFontVersion();
        FontBundle local = cachedBundle;
        if (local != null && cachedVersion == currentVersion) {
            return local;
        }
        synchronized (LOCK) {
            currentVersion = NexusFontConfig.getFontVersion();
            if (cachedBundle != null && cachedVersion == currentVersion) {
                return cachedBundle;
            }
            cachedBundle = buildActiveBundle();
            cachedVersion = currentVersion;
            return cachedBundle;
        }
    }

    @NonNull
    private static FontBundle buildActiveBundle() {
        boolean applyMono = NexusFontConfig.isApplyToMonospace();
        NexusFontConfig.BuiltInFont builtIn = NexusFontConfig.getActiveBuiltInFont();
        if (builtIn != null) {
            if (builtIn == NexusFontConfig.BuiltInFont.SYSTEM) {
                return new FontBundle(false, false,
                        Typeface.DEFAULT, Typeface.DEFAULT_BOLD, Typeface.DEFAULT_BOLD,
                        Typeface.create(Typeface.DEFAULT, Typeface.ITALIC),
                        Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC));
            }
            Typeface regular = createBuiltInRegularTypeface(builtIn);
            int mediumWeight = builtIn.isAssetFont() ? 650 : 500;
            Typeface bold = builtIn.assetBoldPath != null
                    ? loadAssetTypeface(builtIn.assetBoldPath, createSyntheticWeight(regular, 700, false, Typeface.BOLD))
                    : createSyntheticWeight(regular, 700, false, Typeface.BOLD);
            Typeface medium = builtIn.assetBoldPath != null
                    ? bold
                    : createSyntheticWeight(regular, mediumWeight, false, Typeface.BOLD);
            Typeface italic = builtIn.assetItalicPath != null
                    ? loadAssetTypeface(builtIn.assetItalicPath, createSyntheticWeight(regular, 400, true, Typeface.ITALIC))
                    : createSyntheticWeight(regular, 400, true, Typeface.ITALIC);
            Typeface boldItalic = builtIn.assetItalicPath != null
                    ? loadAssetTypeface(builtIn.assetItalicPath, createSyntheticWeight(bold, 700, true, Typeface.BOLD_ITALIC))
                    : createSyntheticWeight(bold, 700, true, Typeface.BOLD_ITALIC);
            fontChangedInSession = true;
            return new FontBundle(true, applyMono, regular, medium, bold, italic, boldItalic);
        }

        NexusFontConfig.CustomFontEntry custom = NexusFontConfig.getActiveCustomFont();
        if (custom != null) {
            Typeface regular = loadFileTypeface(custom.regularPath, Typeface.DEFAULT);
            if (regular != Typeface.DEFAULT) {
                Typeface bold = !TextUtils.isEmpty(custom.boldPath)
                        ? loadFileTypeface(custom.boldPath, createSyntheticWeight(regular, 700, false, Typeface.BOLD))
                        : createSyntheticWeight(regular, 700, false, Typeface.BOLD);
                Typeface medium = !TextUtils.isEmpty(custom.boldPath)
                        ? bold
                        : createSyntheticWeight(regular, 650, false, Typeface.BOLD);
                Typeface italic = !TextUtils.isEmpty(custom.italicPath)
                        ? loadFileTypeface(custom.italicPath, createSyntheticWeight(regular, 400, true, Typeface.ITALIC))
                        : createSyntheticWeight(regular, 400, true, Typeface.ITALIC);
                Typeface boldItalic;
                if (!TextUtils.isEmpty(custom.boldItalicPath)) {
                    boldItalic = loadFileTypeface(custom.boldItalicPath, createSyntheticWeight(bold, 700, true, Typeface.BOLD_ITALIC));
                } else if (!TextUtils.isEmpty(custom.boldPath)) {
                    boldItalic = createSyntheticWeight(bold, 700, true, Typeface.BOLD_ITALIC);
                } else {
                    boldItalic = createSyntheticWeight(regular, 700, true, Typeface.BOLD_ITALIC);
                }
                fontChangedInSession = true;
                return new FontBundle(true, applyMono, regular, medium, bold, italic, boldItalic);
            }
        }
        return new FontBundle(false, false,
                Typeface.DEFAULT, Typeface.DEFAULT_BOLD, Typeface.DEFAULT_BOLD,
                Typeface.create(Typeface.DEFAULT, Typeface.ITALIC),
                Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC));
    }

    @NonNull
    private static Typeface createBuiltInRegularTypeface(@NonNull NexusFontConfig.BuiltInFont font) {
        if (font == NexusFontConfig.BuiltInFont.SYSTEM) {
            return Typeface.DEFAULT;
        }
        if (font.assetRegularPath != null) {
            return loadAssetTypeface(font.assetRegularPath, Typeface.DEFAULT);
        }
        if (font.systemFamily != null) {
            try {
                Typeface tf = Typeface.create(font.systemFamily, Typeface.NORMAL);
                return tf != null ? tf : Typeface.DEFAULT;
            } catch (Throwable ignored) {
            }
        }
        return Typeface.DEFAULT;
    }

    @NonNull
    private static Typeface loadAssetTypeface(@NonNull String assetPath, @NonNull Typeface fallback) {
        Context ctx = ApplicationLoader.applicationContext;
        if (ctx == null) {
            return fallback;
        }
        try {
            Typeface tf = Typeface.createFromAsset(ctx.getAssets(), assetPath);
            return tf != null ? tf : fallback;
        } catch (Throwable e) {
            FileLog.e("NexusFontManager loadAssetTypeface failed: " + assetPath, e);
            return fallback;
        }
    }

    @NonNull
    private static Typeface loadFileTypeface(@NonNull String path, @NonNull Typeface fallback) {
        try {
            File f = new File(path);
            if (!f.exists() || f.length() <= 0) {
                return fallback;
            }
            Typeface tf = Typeface.createFromFile(f);
            return tf != null ? tf : fallback;
        } catch (Throwable e) {
            FileLog.e("NexusFontManager loadFileTypeface failed: " + path, e);
            return fallback;
        }
    }

    @NonNull
    private static Typeface createSyntheticWeight(@NonNull Typeface base, int weight, boolean italic, int legacyStyle) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Typeface tf = Typeface.create(base, weight, italic);
                if (tf != null) {
                    return tf;
                }
            }
            Typeface tf = Typeface.create(base, legacyStyle);
            return tf != null ? tf : base;
        } catch (Throwable ignored) {
            return base;
        }
    }

    private static int extractStyle(@Nullable Typeface tf) {
        if (tf == Typeface.MONOSPACE) {
            return STYLE_MONOSPACE;
        }
        if (tf == null) {
            return Typeface.NORMAL;
        }
        int style = tf.getStyle();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && (style & Typeface.BOLD) == 0 && tf.getWeight() >= 550) {
            style |= Typeface.BOLD;
        }
        return style;
    }

    @NonNull
    private static Typeface resolveStyleTypeface(@NonNull FontBundle bundle, int originalStyle) {
        if (originalStyle == STYLE_MONOSPACE) {
            return (bundle.active && bundle.applyToMonospace) ? bundle.regular : Typeface.MONOSPACE;
        }
        if (bundle.active) {
            return selectByStyle(bundle, originalStyle);
        }
        if (originalStyle == Typeface.BOLD) {
            return AndroidUtilities.bold();
        }
        return Typeface.create(Typeface.DEFAULT, originalStyle);
    }

    @NonNull
    private static Typeface selectByStyle(@NonNull FontBundle bundle, int style) {
        boolean bold = (style & Typeface.BOLD) != 0;
        boolean italic = (style & Typeface.ITALIC) != 0;
        if (bold && italic) return bundle.boldItalic;
        if (bold) return bundle.bold;
        if (italic) return bundle.italic;
        return bundle.regular;
    }
}
