package org.telegram.ui;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.R;

import tw.nekomimi.nekogram.settings.LauncherIconDrawable;

public class LauncherIconController {
    public static void tryFixLauncherIconIfNeeded() {
        for (LauncherIcon icon : LauncherIcon.values()) {
            if (isEnabled(icon)) {
                return;
            }
        }

        setIcon(LauncherIcon.NEXUS_SKY);
    }

    @NonNull
    public static LauncherIcon getActiveIcon() {
        try {
            if (ApplicationLoader.applicationContext != null) {
                for (LauncherIcon icon : LauncherIcon.values()) {
                    if (isEnabled(icon)) {
                        return icon;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return LauncherIcon.NEXUS_SKY;
    }

    @Nullable
    public static Bitmap renderIconBitmap(@Nullable Context context, @NonNull LauncherIcon icon, int sizePx) {
        if (context == null || sizePx <= 0) {
            return null;
        }
        try {
            Bitmap bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            LauncherIconDrawable drawable = new LauncherIconDrawable(context, icon);
            drawable.setBounds(0, 0, sizePx, sizePx);
            drawable.draw(canvas);
            return bitmap;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean isEnabled(LauncherIcon icon) {
        Context ctx = ApplicationLoader.applicationContext;
        int i = ctx.getPackageManager().getComponentEnabledSetting(icon.getComponentName(ctx));
        return i == PackageManager.COMPONENT_ENABLED_STATE_ENABLED || i == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && icon == LauncherIcon.NEXUS_SKY;
    }

    public static void setIcon(LauncherIcon icon) {
        Context ctx = ApplicationLoader.applicationContext;
        PackageManager pm = ctx.getPackageManager();
        for (LauncherIcon i : LauncherIcon.values()) {
            pm.setComponentEnabledSetting(i.getComponentName(ctx), i == icon ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED :
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        }
    }

    public enum LauncherIcon {
        NEXUS_SKY("NexusSkyIcon", R.drawable.ic_nexus_sky_bg, R.drawable.ic_nexus_sky_fg, R.string.AppIconNexusSky, R.mipmap.ic_launcher_nexus_sky),
        NEXUS_MIDNIGHT("NexusMidnightIcon", R.drawable.ic_nexus_midnight_bg, R.drawable.ic_nexus_midnight_fg, R.string.AppIconNexusMidnight, R.mipmap.ic_launcher_nexus_midnight),
        NEXUS_LIGHT("NexusLightIcon", R.drawable.ic_nexus_light_bg, R.drawable.ic_nexus_light_fg, R.string.AppIconNexusLight, R.mipmap.ic_launcher_nexus_light),
        NEXUS_NEWYEAR("NexusNewYearIcon", R.drawable.ic_nexus_newyear_bg, R.drawable.ic_nexus_newyear_fg, R.string.AppIconNexusNewYear, R.mipmap.ic_launcher_nexus_newyear),
        DEFAULT("DefaultIcon", R.color.ic_launcher_background, R.drawable.ic_launcher_foreground, R.string.AppIconLegacyClassic, R.mipmap.ic_launcher_neko),
        //VINTAGE("VintageIcon", R.drawable.icon_6_background_sa, R.drawable.ic_launcher_foreground, R.string.AppIconVintage, R.mipmap.ic_launcher_neko),
        AQUA("AquaIcon", R.drawable.icon_4_background_sa, R.drawable.ic_launcher_foreground, R.string.AppIconAqua, R.mipmap.icon_4_launcher),
        PREMIUM("PremiumIcon", R.drawable.icon_3_background_sa, R.drawable.ic_launcher_foreground, R.string.AppIconPremium, R.mipmap.icon_3_launcher),
        TURBO("TurboIcon", R.drawable.icon_5_background_sa, R.drawable.ic_launcher_foreground, R.string.AppIconTurbo, R.mipmap.icon_5_launcher),
        NOX("NoxIcon", R.drawable.icon_2_background_sa, R.drawable.ic_launcher_foreground, R.string.AppIconNox, R.mipmap.icon_2_launcher);

        public final String key;
        public final int background;
        public final int foreground;
        public final int title;
        public final int mipmapRes;
        public final boolean premium;

        private ComponentName componentName;

        public ComponentName getComponentName(Context ctx) {
            if (componentName == null) {
                componentName = new ComponentName(ctx.getPackageName(), "org.telegram.messenger." + key);
            }
            return componentName;
        }

        LauncherIcon(String key, int background, int foreground, int title, int mipmapRes) {
            this(key, background, foreground, title, mipmapRes, false);
        }

        LauncherIcon(String key, int background, int foreground, int title, int mipmapRes, boolean premium) {
            this.key = key;
            this.background = background;
            this.foreground = foreground;
            this.title = title;
            this.mipmapRes = mipmapRes;
            this.premium = premium;
        }
    }
}
