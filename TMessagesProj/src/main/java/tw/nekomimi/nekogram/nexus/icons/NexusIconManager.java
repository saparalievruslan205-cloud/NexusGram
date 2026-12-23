package tw.nekomimi.nekogram.nexus.icons;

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
