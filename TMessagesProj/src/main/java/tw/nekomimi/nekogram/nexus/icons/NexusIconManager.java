package tw.nekomimi.nekogram.nexus.icons;

import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;

/**
 * Factory and helper for resolving and applying {@link NexusIconDrawable} overrides to UI views.
 */
public final class NexusIconManager {

    private NexusIconManager() {
    }

    /**
     * Returns {@code true} when {@code view} currently displays a full-color (non-tinted)
     * {@link NexusIconDrawable}. Callers that apply monochrome view-level color filters or
     * hardware-layer {@code SRC_IN} tint paints must skip them for such views.
     */
    public static boolean hasUntintedCustomIcon(@Nullable View view) {
        if (!(view instanceof ImageView)) {
            return false;
        }
        Drawable d = ((ImageView) view).getDrawable();
        return d instanceof NexusIconDrawable && !((NexusIconDrawable) d).isTintWithTheme();
    }

    @Nullable
    public static NexusIconDrawable createDrawable(@NonNull NexusIconSlot slot, int sizeDp) {
        NexusIconEntry entry = NexusIconConfig.getEntry(slot);
        if (entry == null) {
            return null;
        }
        File localFile = NexusIconConfig.resolveLocalFile(entry);
        if (localFile == null) {
            return null;
        }
        return new NexusIconDrawable(entry, sizeDp);
    }

    @Nullable
    public static NexusIconDrawable createGlobalDrawableForResId(int resId, int sizeDp) {
        NexusIconSlot slot = NexusIconSlot.resolveGlobalForResId(resId);
        if (slot == null) {
            return null;
        }
        return createDrawable(slot, sizeDp);
    }

    public static boolean applyToImageView(@Nullable ImageView view, @NonNull NexusIconSlot slot, int sizeDp) {
        if (view == null) {
            return false;
        }
        NexusIconDrawable drawable = createDrawable(slot, sizeDp);
        if (drawable == null) {
            return false;
        }
        drawable.attachToView(view);
        if (!drawable.isTintWithTheme()) {
            view.clearColorFilter();
        }
        view.setImageDrawable(drawable);
        return true;
    }

    public static void clearCache() {
        NexusIconDrawable.clearCache();
    }
}
