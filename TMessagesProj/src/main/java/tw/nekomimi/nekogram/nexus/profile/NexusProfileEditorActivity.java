package tw.nekomimi.nekogram.nexus.profile;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.app.Activity;
import android.app.Dialog;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.BasePermissionsActivity;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ChatAttachAlert;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ProfileBackdrop;
import org.telegram.ui.Components.SeekBarView;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Redesigned studio for Nexus Profile Backdrops &amp; Liquid Glass:
 * - Pinned live profile header preview (avatar with frame, name, 4 Liquid Glass action buttons, Bio card).
 * - 2 scroll-preserving tabs: Backdrop (custom photo card + 8-preset gallery) and Effects (blur/dim/glass + palette).
 * - Zero per-frame allocations on draw, cached preset thumbnails, safe async bitmap lifecycle.
 */
public class NexusProfileEditorActivity extends BaseFragment {

    private static final int REQUEST_PICK_BACKDROP = 4471;
    private static final int MENU_RESET_ID = 1;

    private static final int TAB_BACKDROP = 0;
    private static final int TAB_EFFECTS = 1;
    private static final long PREVIEW_THROTTLE_MS = 40L;

    @Nullable
    private Bitmap cachedCustomBitmap;
    @Nullable
    private ChatAttachAlert galleryAttachAlert;
    private boolean customBitmapLoading;
    private boolean destroyed;
    private int asyncGeneration;
    private boolean updatingControls;
    private boolean previewUpdateScheduled;

    private final Runnable throttledPreviewRunnable = () -> {
        previewUpdateScheduled = false;
        if (!destroyed) {
            updateAccentButtonAndSwatches();
            updatePreviewOnly();
        }
    };

    // Preview & tabs
    private ProfilePreviewCard previewCard;
    private final TextView[] tabButtons = new TextView[2];
    private final ScrollView[] tabScrolls = new ScrollView[2];

    // Backdrop tab
    private TextCheckCell enabledCell;
    private ImageView photoThumbView;
    private TextView photoStatusView;
    private TextView pickImageBtn;
    private LinearLayout photoSecondaryRow;
    private TextView usePhotoBtn;
    private TextView cropPhotoBtn;
    private TextView removePhotoBtn;
    private final Map<NexusProfileConfig.BackdropMode, PresetCardRefs> presetCards = new HashMap<>();

    // Effects tab
    private SliderRowHolder blurSlider;
    private SliderRowHolder dimSlider;
    private SliderRowHolder glassSlider;
    private TextCheckCell adaptiveCell;
    private final View[] paletteDots = new View[3];
    private final TextView[] paletteHexViews = new TextView[3];
    private final GradientDrawable[] paletteDrawables = new GradientDrawable[3];

    private static final class PresetCardRefs {
        final PresetCardView card;
        final TextView badge;

        PresetCardRefs(PresetCardView card, TextView badge) {
            this.card = card;
            this.badge = badge;
        }
    }

    private static final class SliderRowHolder {
        final View root;
        final TextView valueText;
        final SeekBarView seekBar;
        final int min;
        final int max;
        final ValueFormatter formatter;

        SliderRowHolder(View root, TextView valueText, SeekBarView seekBar, int min, int max, ValueFormatter formatter) {
            this.root = root;
            this.valueText = valueText;
            this.seekBar = seekBar;
            this.min = min;
            this.max = max;
            this.formatter = formatter;
        }

        void setValue(int value) {
            int clamped = Math.max(min, Math.min(max, value));
            float progress = max > min ? (clamped - min) / (float) (max - min) : 0f;
            seekBar.setProgress(progress, false);
            valueText.setText(formatter.format(clamped));
        }
    }

    private interface IntConsumer {
        void accept(int value);
    }

    private interface SliderConsumer {
        void onChange(int value, boolean stop);
    }

    private interface ValueFormatter {
        String format(int value);
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(LocaleController.getString(R.string.NexusProfileStudio));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_RESET_ID) {
                    confirmReset(context);
                }
            }
        });
        ActionBarMenu menu = actionBar.createMenu();
        menu.addItem(MENU_RESET_ID, R.drawable.msg_reset);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));

        // 1. Pinned Live Profile Preview Stage
        FrameLayout previewWrap = new FrameLayout(context);
        previewWrap.setPadding(dp(12), dp(10), dp(12), dp(10));
        previewWrap.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        previewCard = new ProfilePreviewCard(context);
        previewWrap.addView(previewCard, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        root.addView(previewWrap, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 256));

        // 2. Clean 2-Tab Bar
        root.addView(buildTabBar(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 46));

        // 3. Scroll-preserving Tab Content Container
        FrameLayout tabContainer = new FrameLayout(context);
        tabScrolls[TAB_BACKDROP] = wrapInScroll(context, buildBackdropTab(context));
        tabScrolls[TAB_EFFECTS] = wrapInScroll(context, buildEffectsTab(context));
        for (int i = 0; i < 2; i++) {
            tabContainer.addView(tabScrolls[i], LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        }
        root.addView(tabContainer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));

        selectTab(TAB_BACKDROP);
        loadCustomBitmapIfNeeded();
        syncControlsAndPreview();

        fragmentView = root;
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (galleryAttachAlert != null) {
            galleryAttachAlert.onResume();
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        if (galleryAttachAlert != null) {
            galleryAttachAlert.onPause();
        }
    }

    @Override
    protected void onDialogDismiss(Dialog dialog) {
        super.onDialogDismiss(dialog);
        if (dialog == galleryAttachAlert) {
            cleanupGalleryAttachAlert();
        }
    }

    @Override
    public void onRequestPermissionsResultFragment(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResultFragment(requestCode, permissions, grantResults);
        if (galleryAttachAlert != null
                && galleryAttachAlert.getPhotoLayout() != null
                && (requestCode == BasePermissionsActivity.REQUEST_CODE_EXTERNAL_STORAGE || requestCode == 17)) {
            galleryAttachAlert.getPhotoLayout().checkStorage();
        }
    }

    @Override
    public void onFragmentDestroy() {
        destroyed = true;
        asyncGeneration++;
        AndroidUtilities.cancelRunOnUIThread(throttledPreviewRunnable);
        previewUpdateScheduled = false;
        cleanupGalleryAttachAlert();
        if (previewCard != null) {
            previewCard.release();
        }
        ProfileBackdrop.recycleSafelyAfterQueue(cachedCustomBitmap);
        cachedCustomBitmap = null;
        super.onFragmentDestroy();
    }

    private void cleanupGalleryAttachAlert() {
        if (galleryAttachAlert == null) {
            return;
        }
        ChatAttachAlert ref = galleryAttachAlert;
        galleryAttachAlert = null;
        try {
            ref.dismissInternal();
        } catch (Throwable ignored) {
        }
        try {
            ref.onDestroy();
        } catch (Throwable ignored) {
        }
    }

    private boolean isUiAlive(int gen) {
        return !destroyed && gen == asyncGeneration && !isFinished && fragmentView != null && getParentActivity() != null;
    }

    private void showBulletin(int rawRes, @NonNull String text) {
        try {
            BulletinFactory.of(this).createSimpleBulletin(rawRes, text).show();
        } catch (Throwable ignored) {
            Context ctx = getParentActivity();
            if (ctx != null) {
                Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void selectTab(int tab) {
        int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
        int idle = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
        for (int i = 0; i < 2; i++) {
            boolean active = i == tab;
            tabScrolls[i].setVisibility(active ? View.VISIBLE : View.GONE);
            tabButtons[i].setTextColor(active ? accent : idle);
            tabButtons[i].setTypeface(active ? AndroidUtilities.bold() : Typeface.DEFAULT);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(10));
            bg.setColor(active ? ColorUtils.setAlphaComponent(accent, 28) : Color.TRANSPARENT);
            tabButtons[i].setBackground(bg);
        }
    }

    private View buildTabBar(@NonNull Context context) {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        bar.setPadding(dp(10), dp(5), dp(10), dp(5));

        String[] titles = new String[]{
                LocaleController.getString(R.string.NexusProfileTabBackdrop),
                LocaleController.getString(R.string.NexusProfileTabEffects)
        };
        for (int i = 0; i < 2; i++) {
            final int tabIdx = i;
            TextView tv = new TextView(context);
            tv.setText(titles[i]);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setOnClickListener(v -> selectTab(tabIdx));
            tabButtons[i] = tv;
            bar.addView(tv, LayoutHelper.createLinear(0, 34, 1f, i == 0 ? 0 : 4, 0, i == 1 ? 0 : 4, 0));
        }
        return bar;
    }

    private ScrollView wrapInScroll(@NonNull Context context, @NonNull View content) {
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.addView(content, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        return scroll;
    }

    // ---- Tab 1: Backdrop ----

    private View buildBackdropTab(@NonNull Context context) {
        LinearLayout container = createTabContent(context);

        // Master toggle card
        LinearLayout toggleCard = createCard(context, 0, 4, 0, 6);
        enabledCell = new TextCheckCell(context);
        enabledCell.setBackground(Theme.getSelectorDrawable(false));
        enabledCell.setTextAndCheck(LocaleController.getString(R.string.NexusProfileCustomBackdrop),
                NexusProfileConfig.isCustomBackdropToggleOn(), false);
        enabledCell.setOnClickListener(v -> {
            NexusProfileConfig.setCustomBackdropEnabled(!NexusProfileConfig.isCustomBackdropToggleOn());
            syncControlsAndPreview();
        });
        toggleCard.addView(enabledCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView toggleInfo = new TextView(context);
        toggleInfo.setText(LocaleController.getString(R.string.NexusProfileCustomBackdropInfo));
        toggleInfo.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        toggleInfo.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
        toggleInfo.setPadding(dp(20), 0, dp(20), dp(10));
        toggleCard.addView(toggleInfo);
        container.addView(toggleCard);

        // Custom Photo card
        LinearLayout photoCard = createCard(context, 14, 12, 14, 12);
        photoCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusProfileSectionPhoto)));

        LinearLayout photoRow = new LinearLayout(context);
        photoRow.setOrientation(LinearLayout.HORIZONTAL);
        photoRow.setGravity(Gravity.CENTER_VERTICAL);

        photoThumbView = new ImageView(context);
        photoThumbView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photoThumbView.setClipToOutline(true);
        photoThumbView.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(12));
            }
        });
        GradientDrawable placeholderBg = new GradientDrawable();
        placeholderBg.setCornerRadius(dp(12));
        placeholderBg.setColor(Theme.getColor(Theme.key_windowBackgroundGray));
        photoThumbView.setBackground(placeholderBg);
        photoRow.addView(photoThumbView, LayoutHelper.createLinear(56, 56, 0, 0, 12, 0));

        LinearLayout photoActionsCol = new LinearLayout(context);
        photoActionsCol.setOrientation(LinearLayout.VERTICAL);

        photoStatusView = new TextView(context);
        photoStatusView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        photoStatusView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        photoStatusView.setSingleLine(true);
        photoStatusView.setEllipsize(TextUtils.TruncateAt.END);
        photoActionsCol.addView(photoStatusView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

        pickImageBtn = createPillButton(context, LocaleController.getString(R.string.NexusProfilePickImage), true);
        pickImageBtn.setOnClickListener(v -> launchGalleryPicker());
        photoActionsCol.addView(pickImageBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, 0, 0, 0, 6));

        photoSecondaryRow = new LinearLayout(context);
        photoSecondaryRow.setOrientation(LinearLayout.HORIZONTAL);
        photoSecondaryRow.setGravity(Gravity.CENTER_VERTICAL);

        usePhotoBtn = createPillButton(context, LocaleController.getString(R.string.NexusProfileUsePhoto), false);
        usePhotoBtn.setOnClickListener(v -> {
            NexusProfileConfig.setBackdropMode(NexusProfileConfig.BackdropMode.CUSTOM_IMAGE);
            syncControlsAndPreview();
        });
        photoSecondaryRow.addView(usePhotoBtn, LayoutHelper.createLinear(0, 32, 1f, 0, 0, 6, 0));

        cropPhotoBtn = createPillButton(context, LocaleController.getString(R.string.NexusProfileAdjustCrop), false);
        cropPhotoBtn.setOnClickListener(v -> openCropForSavedPhoto());
        photoSecondaryRow.addView(cropPhotoBtn, LayoutHelper.createLinear(0, 32, 1f, 0, 0, 6, 0));

        removePhotoBtn = createPillButton(context, LocaleController.getString(R.string.NexusProfileRemovePhoto), false);
        removePhotoBtn.setTextColor(Theme.getColor(Theme.key_text_RedRegular));
        GradientDrawable removeBg = new GradientDrawable();
        removeBg.setCornerRadius(dp(10));
        removeBg.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_text_RedRegular), 24));
        removePhotoBtn.setBackground(removeBg);
        removePhotoBtn.setOnClickListener(v -> {
            NexusProfileConfig.removeCustomBackdropImage();
            ProfileBackdrop.recycleSafelyAfterQueue(cachedCustomBitmap);
            cachedCustomBitmap = null;
            syncControlsAndPreview();
            showBulletin(R.raw.ic_delete, LocaleController.getString(R.string.NexusProfilePhotoRemoved));
        });
        photoSecondaryRow.addView(removePhotoBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32));

        photoActionsCol.addView(photoSecondaryRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        photoRow.addView(photoActionsCol, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        photoCard.addView(photoRow);
        container.addView(photoCard);

        // 2-column Glass Presets gallery (8 curated presets)
        LinearLayout presetsCard = createCard(context, 12, 10, 12, 12);
        presetsCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusProfilePresets)));

        presetCards.clear();
        NexusProfileConfig.BackdropMode[] presets = NexusProfileConfig.BackdropMode.presets();
        for (int i = 0; i < presets.length; i += 2) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(createPresetGridCell(context, presets[i]),
                    LayoutHelper.createLinear(0, 106, 1f, 0, 4, 4, 4));
            if (i + 1 < presets.length) {
                row.addView(createPresetGridCell(context, presets[i + 1]),
                        LayoutHelper.createLinear(0, 106, 1f, 4, 4, 0, 4));
            } else {
                row.addView(new View(context), LayoutHelper.createLinear(0, 1, 1f, 4, 4, 0, 4));
            }
            presetsCard.addView(row);
        }
        container.addView(presetsCard);

        return container;
    }

    private View createPresetGridCell(@NonNull Context context, @NonNull NexusProfileConfig.BackdropMode preset) {
        FrameLayout wrap = new FrameLayout(context);
        PresetCardView card = new PresetCardView(context, preset, getModeDisplayName(preset));
        card.setOnClickListener(v -> {
            NexusProfileConfig.setBackdropMode(preset);
            syncControlsAndPreview();
        });
        wrap.addView(card, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        TextView badge = new TextView(context);
        badge.setText("✓");
        badge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        badge.setTypeface(AndroidUtilities.bold());
        badge.setGravity(Gravity.CENTER);
        badge.setTextColor(NexusPaletteExtractor.chooseReadableTextColor(preset.defaultAccent, false));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(preset.defaultAccent);
        badge.setBackground(badgeBg);
        wrap.addView(badge, LayoutHelper.createFrame(20, 20, Gravity.TOP | Gravity.END, 0, 8, 8, 0));

        presetCards.put(preset, new PresetCardRefs(card, badge));
        return wrap;
    }

    // ---- Tab 2: Effects & Colors ----

    private View buildEffectsTab(@NonNull Context context) {
        LinearLayout container = createTabContent(context);

        LinearLayout slidersCard = createCard(context, 14, 12, 14, 12);
        slidersCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusProfileTabEffects)));

        blurSlider = createSliderRow(context, LocaleController.getString(R.string.NexusProfileBlurRadius),
                NexusProfileConfig.MIN_BLUR_RADIUS, NexusProfileConfig.MAX_BLUR_RADIUS,
                String::valueOf, (val, stop) -> {
                    if (updatingControls) return;
                    NexusProfileConfig.setBlurRadius(val);
                    schedulePreviewRefresh(stop);
                });
        slidersCard.addView(blurSlider.root);

        dimSlider = createSliderRow(context, LocaleController.getString(R.string.NexusProfileDimAlpha),
                NexusProfileConfig.MIN_DIM_ALPHA, NexusProfileConfig.MAX_DIM_ALPHA,
                val -> val + "%", (val, stop) -> {
                    if (updatingControls) return;
                    NexusProfileConfig.setDimAlpha(val);
                    schedulePreviewRefresh(stop);
                });
        slidersCard.addView(dimSlider.root);

        glassSlider = createSliderRow(context, LocaleController.getString(R.string.NexusProfileLiquidGlass),
                NexusProfileConfig.MIN_LIQUID_GLASS_STRENGTH, NexusProfileConfig.MAX_LIQUID_GLASS_STRENGTH,
                val -> val + "%", (val, stop) -> {
                    if (updatingControls) return;
                    NexusProfileConfig.setLiquidGlassStrength(val);
                    schedulePreviewRefresh(stop);
                });
        slidersCard.addView(glassSlider.root);
        container.addView(slidersCard);

        // Adaptive Colors & Palette Card
        LinearLayout paletteCard = createCard(context, 0, 4, 0, 12);
        adaptiveCell = new TextCheckCell(context);
        adaptiveCell.setBackground(Theme.getSelectorDrawable(false));
        adaptiveCell.setTextAndCheck(LocaleController.getString(R.string.NexusProfileAdaptiveButtons),
                NexusProfileConfig.isAdaptiveButtonsEnabled(), false);
        adaptiveCell.setOnClickListener(v -> {
            NexusProfileConfig.setAdaptiveButtonsEnabled(!NexusProfileConfig.isAdaptiveButtonsEnabled());
            syncControlsAndPreview();
        });
        paletteCard.addView(adaptiveCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView adaptiveSub = new TextView(context);
        adaptiveSub.setText(LocaleController.getString(R.string.NexusProfileAdaptiveButtonsInfo));
        adaptiveSub.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        adaptiveSub.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
        adaptiveSub.setPadding(dp(20), 0, dp(20), dp(10));
        paletteCard.addView(adaptiveSub);

        LinearLayout paletteHeader = new LinearLayout(context);
        paletteHeader.setOrientation(LinearLayout.HORIZONTAL);
        paletteHeader.setGravity(Gravity.CENTER_VERTICAL);
        paletteHeader.setPadding(dp(16), dp(2), dp(16), dp(8));
        TextView paletteTitle = new TextView(context);
        paletteTitle.setText(LocaleController.getString(R.string.NexusProfileExtractedPalette));
        paletteTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        paletteTitle.setTypeface(AndroidUtilities.bold());
        paletteTitle.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        paletteHeader.addView(paletteTitle, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

        TextView autoBtn = createPillButton(context, LocaleController.getString(R.string.NexusProfileAutoAccent), false);
        autoBtn.setOnClickListener(v -> {
            NexusProfileConfig.restoreAutoPalette();
            syncControlsAndPreview();
        });
        paletteHeader.addView(autoBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 30));
        paletteCard.addView(paletteHeader);

        LinearLayout swatchBar = new LinearLayout(context);
        swatchBar.setOrientation(LinearLayout.HORIZONTAL);
        swatchBar.setPadding(dp(14), 0, dp(14), 0);
        String[] roleLabels = new String[]{"1", "2", "★"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout pill = new LinearLayout(context);
            pill.setOrientation(LinearLayout.HORIZONTAL);
            pill.setGravity(Gravity.CENTER_VERTICAL);
            pill.setPadding(dp(10), dp(8), dp(10), dp(8));
            GradientDrawable pillBg = new GradientDrawable();
            pillBg.setCornerRadius(dp(12));
            pillBg.setColor(Theme.getColor(Theme.key_windowBackgroundGray));
            pill.setBackground(pillBg);

            View dot = new View(context);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dot.setBackground(dotBg);
            paletteDots[i] = dot;
            paletteDrawables[i] = dotBg;
            pill.addView(dot, LayoutHelper.createLinear(20, 20, 0, 0, 8, 0));

            TextView hex = new TextView(context);
            hex.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            hex.setTypeface(AndroidUtilities.bold());
            hex.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            hex.setSingleLine(true);
            hex.setTag(roleLabels[i]);
            paletteHexViews[i] = hex;
            pill.addView(hex, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

            if (idx == 2) {
                pill.setOnClickListener(v -> showCustomAccentDialog(context));
            }
            swatchBar.addView(pill, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, i == 0 ? 0 : 4, 0, i == 2 ? 0 : 4, 0));
        }
        paletteCard.addView(swatchBar);

        TextView customAccentBtn = createPillButton(context, LocaleController.getString(R.string.NexusProfileCustomAccent), false);
        customAccentBtn.setOnClickListener(v -> showCustomAccentDialog(context));
        paletteCard.addView(customAccentBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, 14, 10, 14, 2));

        container.addView(paletteCard);
        return container;
    }

    // ---- Sync & Async ----

    private void schedulePreviewRefresh(boolean immediate) {
        if (immediate) {
            AndroidUtilities.cancelRunOnUIThread(throttledPreviewRunnable);
            previewUpdateScheduled = false;
            updateAccentButtonAndSwatches();
            updatePreviewOnly();
        } else if (!previewUpdateScheduled) {
            previewUpdateScheduled = true;
            AndroidUtilities.runOnUIThread(throttledPreviewRunnable, PREVIEW_THROTTLE_MS);
        }
    }

    private void loadCustomBitmapIfNeeded() {
        if (customBitmapLoading || !NexusProfileConfig.hasCustomBackdropFile()) {
            return;
        }
        customBitmapLoading = true;
        final int gen = asyncGeneration;
        Utilities.globalQueue.postRunnable(() -> {
            Bitmap loaded = NexusProfileConfig.loadCustomBackdropBitmap();
            AndroidUtilities.runOnUIThread(() -> {
                customBitmapLoading = false;
                if (!isUiAlive(gen)) {
                    ProfileBackdrop.recycleSafelyAfterQueue(loaded);
                    return;
                }
                if (cachedCustomBitmap != null && cachedCustomBitmap != loaded) {
                    ProfileBackdrop.recycleSafelyAfterQueue(cachedCustomBitmap);
                }
                cachedCustomBitmap = loaded;
                updatePhotoCard();
                updatePreviewOnly();
            });
        });
    }

    private void syncControlsAndPreview() {
        updatingControls = true;
        try {
            boolean enabled = NexusProfileConfig.isCustomBackdropToggleOn();
            boolean adaptive = NexusProfileConfig.isAdaptiveButtonsEnabled();
            NexusProfileConfig.BackdropMode mode = NexusProfileConfig.getBackdropMode();

            if (enabledCell != null) {
                enabledCell.setChecked(enabled);
            }
            if (adaptiveCell != null) {
                adaptiveCell.setChecked(adaptive);
            }
            if (blurSlider != null) {
                blurSlider.setValue(NexusProfileConfig.getBlurRadius());
                dimSlider.setValue(NexusProfileConfig.getDimAlpha());
                glassSlider.setValue(NexusProfileConfig.getLiquidGlassStrength());
            }
            for (Map.Entry<NexusProfileConfig.BackdropMode, PresetCardRefs> entry : presetCards.entrySet()) {
                boolean selected = enabled && entry.getKey() == mode;
                PresetCardRefs refs = entry.getValue();
                refs.card.setSelectedPreset(selected);
                refs.badge.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
            }

            updatePhotoCard();
            updateAccentButtonAndSwatches();
            updatePreviewOnly();
        } finally {
            updatingControls = false;
        }
    }

    private void updatePhotoCard() {
        if (photoThumbView == null || photoStatusView == null) {
            return;
        }
        boolean hasFile = NexusProfileConfig.hasCustomBackdropFile();
        boolean isActive = NexusProfileConfig.isCustomBackdropToggleOn()
                && NexusProfileConfig.getBackdropMode() == NexusProfileConfig.BackdropMode.CUSTOM_IMAGE;

        if (cachedCustomBitmap != null && !cachedCustomBitmap.isRecycled()) {
            photoThumbView.setImageBitmap(cachedCustomBitmap);
            photoThumbView.clearColorFilter();
        } else {
            photoThumbView.setImageResource(R.drawable.msg_photos);
            photoThumbView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            photoThumbView.setColorFilter(new PorterDuffColorFilter(
                    Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.SRC_IN));
        }
        if (cachedCustomBitmap != null && !cachedCustomBitmap.isRecycled()) {
            photoThumbView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        }

        if (isActive && hasFile) {
            photoStatusView.setText(LocaleController.getString(R.string.NexusProfilePhotoActive));
            photoSecondaryRow.setVisibility(View.VISIBLE);
            usePhotoBtn.setVisibility(View.GONE);
            cropPhotoBtn.setVisibility(View.VISIBLE);
            removePhotoBtn.setVisibility(View.VISIBLE);
        } else if (hasFile) {
            photoStatusView.setText(LocaleController.getString(R.string.NexusProfilePhotoSaved));
            photoSecondaryRow.setVisibility(View.VISIBLE);
            usePhotoBtn.setVisibility(View.VISIBLE);
            cropPhotoBtn.setVisibility(View.VISIBLE);
            removePhotoBtn.setVisibility(View.VISIBLE);
        } else {
            photoStatusView.setText(LocaleController.getString(R.string.NexusProfilePhotoNone));
            photoSecondaryRow.setVisibility(View.GONE);
        }
    }

    private void updateAccentButtonAndSwatches() {
        int primary = NexusProfileConfig.getPrimaryColor();
        int secondary = NexusProfileConfig.getSecondaryColor();
        int accent = NexusProfileConfig.getAccentColor();
        int[] swatches = new int[]{primary, secondary, accent};

        int strokeColor = ColorUtils.setAlphaComponent(
                Theme.getColor(Theme.key_windowBackgroundWhiteBlackText), 0x33);
        for (int i = 0; i < 3; i++) {
            if (paletteDrawables[i] != null) {
                paletteDrawables[i].setColor(swatches[i]);
                paletteDrawables[i].setStroke(dp(1.2f), strokeColor);
            }
            if (paletteHexViews[i] != null) {
                paletteHexViews[i].setText(String.format(Locale.US, "#%06X", swatches[i] & 0x00FFFFFF));
            }
        }

        if (pickImageBtn != null) {
            int btnFill = NexusProfileConfig.isAdaptiveButtonsEnabled() && NexusProfileConfig.isCustomBackdropEnabled()
                    ? accent
                    : Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
            int btnText = NexusPaletteExtractor.chooseReadableTextColor(btnFill, false);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(10));
            bg.setColor(btnFill);
            pickImageBtn.setBackground(bg);
            pickImageBtn.setTextColor(btnText);
        }
    }

    private void updatePreviewOnly() {
        if (previewCard != null) {
            previewCard.refreshFromConfig(cachedCustomBitmap);
        }
    }

    // ---- Dialogs & Gallery Picker ----

    private void launchGalleryPicker() {
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        cleanupGalleryAttachAlert();
        try {
            ChatAttachAlert alert = new ChatAttachAlert(activity, this, false, false, false, getResourceProvider());
            alert.setupPhotoPicker(LocaleController.getString(R.string.NexusProfilePickImage));
            alert.setMaxSelectedPhotos(1, false);
            alert.setDelegate(new ChatAttachAlert.ChatAttachViewDelegate() {
                @Override
                public boolean selectItemOnClicking() {
                    return true;
                }

                @Override
                public void didPressedButton(int button, boolean arg, boolean notify, int scheduleDate, int scheduleRepeatPeriod, long effectId, boolean invertMedia, boolean forceDocument, long payStars) {
                    ChatAttachAlert activeAlert = galleryAttachAlert;
                    if (activeAlert == null || activeAlert.getPhotoLayout() == null) {
                        return;
                    }
                    HashMap<Object, Object> photos = activeAlert.getPhotoLayout().getSelectedPhotos();
                    MediaController.PhotoEntry selected = null;
                    for (Object value : photos.values()) {
                        if (value instanceof MediaController.PhotoEntry) {
                            selected = (MediaController.PhotoEntry) value;
                            break;
                        }
                    }
                    activeAlert.dismiss();
                    if (selected == null) {
                        return;
                    }
                    String path = !TextUtils.isEmpty(selected.imagePath) ? selected.imagePath : selected.path;
                    Uri uri = selected.mediaStoreUri;
                    if (uri == null && selected.imageId > 0) {
                        uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, selected.imageId);
                    }
                    importSelectedBackdropAsync(path, uri);
                }
            });
            alert.init();
            alert.getPhotoLayout().loadGalleryPhotos();
            galleryAttachAlert = alert;
            showDialog(alert);
        } catch (Throwable e) {
            FileLog.e("NexusProfileEditorActivity in-app gallery failed", e);
            cleanupGalleryAttachAlert();
            launchSystemDocumentPickerFallback();
        }
    }

    private void launchSystemDocumentPickerFallback() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            startActivityForResult(intent, REQUEST_PICK_BACKDROP);
        } catch (Throwable e) {
            FileLog.e("NexusProfileEditorActivity gallery picker failed", e);
            showBulletin(R.raw.error, LocaleController.getString(R.string.NexusProfileImageLoadError));
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_PICK_BACKDROP || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        importSelectedBackdropAsync(null, data.getData());
    }

    private void importSelectedBackdropAsync(@Nullable String path, @Nullable Uri uri) {
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        final Context appContext = activity.getApplicationContext();
        final int gen = asyncGeneration;
        Utilities.globalQueue.postRunnable(() -> {
            Bitmap source = NexusProfileConfig.decodeSourceBitmap(appContext, path, uri);
            AndroidUtilities.runOnUIThread(() -> {
                if (!isUiAlive(gen)) {
                    ProfileBackdrop.recycleSafelyAfterQueue(source);
                    return;
                }
                if (source == null) {
                    showBulletin(R.raw.error, LocaleController.getString(R.string.NexusProfileImageLoadError));
                    return;
                }
                presentFragment(new NexusProfileCropActivity(source, true, cropped -> {
                    if (destroyed) {
                        ProfileBackdrop.recycleSafelyAfterQueue(cropped);
                        return;
                    }
                    if (cachedCustomBitmap != null && cachedCustomBitmap != cropped) {
                        ProfileBackdrop.recycleSafelyAfterQueue(cachedCustomBitmap);
                    }
                    cachedCustomBitmap = cropped;
                    syncControlsAndPreview();
                    showBulletin(R.raw.contact_check, LocaleController.getString(R.string.NexusProfilePhotoActive));
                }));
            });
        });
    }

    private void openCropForSavedPhoto() {
        final int gen = asyncGeneration;
        Utilities.globalQueue.postRunnable(() -> {
            Bitmap source = NexusProfileConfig.loadCustomBackdropSourceBitmap();
            AndroidUtilities.runOnUIThread(() -> {
                if (!isUiAlive(gen)) {
                    ProfileBackdrop.recycleSafelyAfterQueue(source);
                    return;
                }
                if (source == null) {
                    showBulletin(R.raw.error, LocaleController.getString(R.string.NexusProfileImageLoadError));
                    return;
                }
                presentFragment(new NexusProfileCropActivity(source, false, cropped -> {
                    if (destroyed) {
                        ProfileBackdrop.recycleSafelyAfterQueue(cropped);
                        return;
                    }
                    if (cachedCustomBitmap != null && cachedCustomBitmap != cropped) {
                        ProfileBackdrop.recycleSafelyAfterQueue(cachedCustomBitmap);
                    }
                    cachedCustomBitmap = cropped;
                    syncControlsAndPreview();
                    showBulletin(R.raw.contact_check, LocaleController.getString(R.string.NexusProfilePhotoActive));
                }));
            });
        });
    }

    private void confirmReset(@NonNull Context context) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.NexusProfileResetConfirmTitle));
        builder.setMessage(LocaleController.getString(R.string.NexusProfileResetConfirmMsg));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.Reset), (d, w) -> {
            NexusProfileConfig.resetToDefaults();
            ProfileBackdrop.recycleSafelyAfterQueue(cachedCustomBitmap);
            cachedCustomBitmap = null;
            syncControlsAndPreview();
            showBulletin(R.raw.ic_delete, LocaleController.getString(R.string.NexusProfileResetDone));
        });
        showDialog(builder.create());
    }

    private void showCustomAccentDialog(@NonNull Context context) {
        int initial = NexusProfileConfig.getAccentColor();
        final int[] rgb = new int[]{Color.red(initial), Color.green(initial), Color.blue(initial)};
        final boolean[] syncing = new boolean[]{false};

        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(20), dp(10), dp(20), dp(4));

        View swatch = new View(context);
        GradientDrawable swatchBg = new GradientDrawable();
        swatchBg.setCornerRadius(dp(12));
        swatchBg.setStroke(dp(1), 0x33888888);
        swatch.setBackground(swatchBg);
        wrap.addView(swatch, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 0, 0, 0, 12));

        EditTextBoldCursor hexInput = new EditTextBoldCursor(context);
        hexInput.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        hexInput.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        hexInput.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, getResourceProvider()));
        hexInput.setCursorColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        hexInput.setCursorSize(dp(20));
        hexInput.setCursorWidth(1.5f);
        hexInput.setHint("#RRGGBB");
        hexInput.setSingleLine(true);
        hexInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        hexInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});
        wrap.addView(hexInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

        final SliderRowHolder[] sliders = new SliderRowHolder[3];
        Runnable applyVisuals = () -> {
            int color = Color.rgb(rgb[0], rgb[1], rgb[2]);
            swatchBg.setColor(color);
            syncing[0] = true;
            try {
                hexInput.setText(String.format(Locale.US, "#%02X%02X%02X", rgb[0], rgb[1], rgb[2]));
                hexInput.setSelection(hexInput.length());
                for (int i = 0; i < 3; i++) {
                    sliders[i].setValue(rgb[i]);
                }
            } finally {
                syncing[0] = false;
            }
        };

        String[] channels = new String[]{"R", "G", "B"};
        for (int i = 0; i < 3; i++) {
            final int ch = i;
            sliders[i] = createSliderRow(context, channels[i], 0, 255, String::valueOf, (val, stop) -> {
                if (syncing[0]) return;
                rgb[ch] = val;
                applyVisuals.run();
            });
            wrap.addView(sliders[i].root);
        }

        hexInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (syncing[0] || s == null) return;
                String text = s.toString().trim();
                if (text.startsWith("#")) {
                    text = text.substring(1);
                }
                if (text.length() == 6) {
                    try {
                        int parsed = Integer.parseInt(text, 16);
                        rgb[0] = (parsed >> 16) & 0xFF;
                        rgb[1] = (parsed >> 8) & 0xFF;
                        rgb[2] = parsed & 0xFF;
                        syncing[0] = true;
                        try {
                            swatchBg.setColor(Color.rgb(rgb[0], rgb[1], rgb[2]));
                            for (int i = 0; i < 3; i++) {
                                sliders[i].setValue(rgb[i]);
                            }
                        } finally {
                            syncing[0] = false;
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        });

        applyVisuals.run();

        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.NexusProfileCustomAccent));
        builder.setView(wrap);
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.OK), (d, w) -> {
            NexusProfileConfig.setCustomAccentColor(Color.rgb(rgb[0], rgb[1], rgb[2]));
            syncControlsAndPreview();
        });
        showDialog(builder.create());
    }

    // ---- UI Builders ----

    private LinearLayout createTabContent(@NonNull Context context) {
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(10), dp(12), dp(24));
        return content;
    }

    private LinearLayout createCard(@NonNull Context context, int padL, int padT, int padR, int padB) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(padL), dp(padT), dp(padR), dp(padB));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        card.setLayoutParams(lp);
        return card;
    }

    private TextView createSectionHeader(@NonNull Context context, @NonNull String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        tv.setTypeface(AndroidUtilities.bold());
        tv.setPadding(0, 0, 0, dp(6));
        return tv;
    }

    private TextView createPillButton(@NonNull Context context, @NonNull String text, boolean active) {
        TextView btn = new TextView(context);
        btn.setText(text);
        btn.setGravity(Gravity.CENTER);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        btn.setTypeface(AndroidUtilities.bold());
        btn.setSingleLine(true);
        btn.setEllipsize(TextUtils.TruncateAt.END);
        btn.setPadding(dp(12), dp(6), dp(12), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
        if (active) {
            bg.setColor(accent);
            btn.setTextColor(0xFFFFFFFF);
        } else {
            bg.setColor(ColorUtils.setAlphaComponent(accent, 26));
            btn.setTextColor(accent);
        }
        btn.setBackground(bg);
        return btn;
    }

    private SliderRowHolder createSliderRow(
            @NonNull Context context,
            @NonNull String title,
            int min,
            int max,
            @NonNull ValueFormatter formatter,
            @NonNull SliderConsumer onChange) {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(4), 0, dp(2));

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        TextView label = new TextView(context);
        label.setText(title);
        label.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        header.addView(label, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

        TextView valueView = new TextView(context);
        valueView.setText(formatter.format(min));
        valueView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText));
        valueView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        valueView.setTypeface(AndroidUtilities.bold());
        header.addView(valueView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
        wrap.addView(header);

        SeekBarView seekBar = new SeekBarView(context, getResourceProvider());
        seekBar.setReportChanges(true);
        seekBar.setDelegate((stop, progress) -> {
            int val = min + Math.round(progress * (max - min));
            valueView.setText(formatter.format(val));
            onChange.onChange(val, stop);
        });
        wrap.addView(seekBar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 38));

        return new SliderRowHolder(wrap, valueView, seekBar, min, max, formatter);
    }

    @NonNull
    public static String getModeDisplayName(@NonNull NexusProfileConfig.BackdropMode mode) {
        switch (mode) {
            case PRESET_AURORA:
                return LocaleController.getString(R.string.NexusProfilePresetAurora);
            case PRESET_MIDNIGHT_GLASS:
                return LocaleController.getString(R.string.NexusProfilePresetMidnightGlass);
            case PRESET_SUNSET_SILK:
                return LocaleController.getString(R.string.NexusProfilePresetSunsetSilk);
            case PRESET_WINTER_FROST:
                return LocaleController.getString(R.string.NexusProfilePresetWinterFrost);
            case PRESET_CYBER_NEON:
                return LocaleController.getString(R.string.NexusProfilePresetCyberNeon);
            case PRESET_EMERALD_MIST:
                return LocaleController.getString(R.string.NexusProfilePresetEmeraldMist);
            case PRESET_ROSE_QUARTZ:
                return LocaleController.getString(R.string.NexusProfilePresetRoseQuartz);
            case PRESET_OBSIDIAN_GOLD:
                return LocaleController.getString(R.string.NexusProfilePresetObsidianGold);
            case CUSTOM_IMAGE:
                return LocaleController.getString(R.string.NexusProfileSectionPhoto);
            case NONE:
            default:
                return LocaleController.getString(R.string.NexusProfileStudioSubtitle);
        }
    }

    /**
     * Preset grid card with one-time cached mesh bitmap (zero per-frame shader allocations).
     */
    private static final class PresetCardView extends View {
        final NexusProfileConfig.BackdropMode preset;
        private final String label;
        private boolean selected;

        @Nullable
        private Bitmap cachedMesh;
        private String ellipsizedLabel = "";
        private int lastW;
        private int lastH;

        private final RectF bounds = new RectF();
        private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint scrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        PresetCardView(@NonNull Context context, @NonNull NexusProfileConfig.BackdropMode preset, @NonNull String label) {
            super(context);
            this.preset = preset;
            this.label = label;
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(dpf2(2.5f));
            textPaint.setTextSize(dp(12f));
            textPaint.setTypeface(AndroidUtilities.bold());
            textPaint.setTextAlign(Paint.Align.CENTER);
            scrimPaint.setColor(preset.defaultLight ? 0x70FFFFFF : 0x6E000000);
            textPaint.setColor(preset.defaultLight ? NexusPaletteExtractor.TEXT_DARK : NexusPaletteExtractor.TEXT_LIGHT);

            setClipToOutline(true);
            setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(14));
                }
            });
        }

        void setSelectedPreset(boolean selected) {
            if (this.selected != selected) {
                this.selected = selected;
                invalidate();
            }
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w > 0 && h > 0 && (w != lastW || h != lastH)) {
                lastW = w;
                lastH = h;
                if (cachedMesh != null && !cachedMesh.isRecycled()) {
                    cachedMesh.recycle();
                }
                cachedMesh = NexusProfileBackdropRenderer.renderPresetThumbnail(
                        preset, Math.min(w, 220), Math.min(h, 160));
                ellipsizedLabel = TextUtils.ellipsize(label, textPaint, Math.max(dp(20), w - dp(14)),
                        TextUtils.TruncateAt.END).toString();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            // Keep cachedMesh while switching tabs; GC reclaims on destroy
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            if (cachedMesh != null && !cachedMesh.isRecycled()) {
                bounds.set(0f, 0f, w, h);
                canvas.drawBitmap(cachedMesh, null, bounds, bitmapPaint);
            } else {
                canvas.drawColor(preset.defaultPrimary);
            }

            bounds.set(dp(4), dp(4), w - dp(4), h - dp(4));
            NexusProfileBackdropRenderer.drawLiquidGlassSheen(
                    canvas, bounds, dp(11), dp(11), 0.72f,
                    75, preset.defaultAccent, true, preset.defaultLight);

            canvas.drawRect(0, h - dp(30), w, h, scrimPaint);
            canvas.drawText(ellipsizedLabel, w * 0.5f, h - dp(11), textPaint);

            if (selected) {
                borderPaint.setColor(preset.defaultAccent);
                float half = borderPaint.getStrokeWidth() * 0.5f;
                bounds.set(half, half, w - half, h - half);
                canvas.drawRoundRect(bounds, dp(14), dp(14), borderPaint);
            }
        }
    }

    /**
     * Live Profile Preview card with zero per-frame allocations (cached TextPaint, ColorFilter, ellipsized text).
     */
    private final class ProfilePreviewCard extends FrameLayout {

        private final ProfileBackdrop previewBackdrop = new ProfileBackdrop();
        private final BackupImageView avatarView;
        private final TextView nameView;
        private final TextView statusView;

        private final RectF[] buttonRects = new RectF[]{new RectF(), new RectF(), new RectF(), new RectF()};
        private final RectF bioRect = new RectF();
        private final Drawable[] actionIcons = new Drawable[4];
        private final String[] actionLabels = new String[4];

        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint bioTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fallbackBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fallbackCardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint headerFadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix headerFadeMatrix = new Matrix();
        @Nullable
        private LinearGradient headerFadeGradient;
        private int cachedFadeColor;
        private int cachedFadeHeight;

        @Nullable
        private PorterDuffColorFilter cachedIconFilter;
        private int cachedIconColor;
        private String cachedBioText = "";
        private float cachedBioWidth = -1f;

        @Nullable
        private Bitmap lastCustomSource;
        private NexusPaletteExtractor.PaletteResult palette = NexusPaletteExtractor.defaultResult();
        private boolean customEnabled;

        ProfilePreviewCard(@NonNull Context context) {
            super(context);
            setWillNotDraw(false);
            setClipToOutline(true);
            setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(20));
                }
            });

            avatarView = new BackupImageView(context);
            avatarView.setRoundRadius(dp(26));
            TLRPC.User user = getUserConfig().getCurrentUser();
            AvatarDrawable avatarDrawable = new AvatarDrawable();
            if (user != null) {
                avatarDrawable.setInfo(user);
                avatarView.setForUserOrChat(user, avatarDrawable);
            } else {
                avatarDrawable.setInfo(0, "N", "P");
                avatarView.setImageDrawable(avatarDrawable);
            }
            addView(avatarView, LayoutHelper.createFrame(52, 52, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, 12, 0, 0));

            nameView = new TextView(context);
            nameView.setText(user != null ? UserObject.getUserName(user) : LocaleController.getString(R.string.NexusProfilePreviewDefaultName));
            nameView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15.5f);
            nameView.setTypeface(AndroidUtilities.bold());
            nameView.setSingleLine(true);
            nameView.setEllipsize(TextUtils.TruncateAt.END);
            nameView.setGravity(Gravity.CENTER_HORIZONTAL);
            addView(nameView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 18, 68, 18, 0));

            statusView = new TextView(context);
            String username = user != null ? UserObject.getPublicUsername(user) : null;
            statusView.setText(!TextUtils.isEmpty(username) ? "@" + username : LocaleController.getString(R.string.NexusProfilePreviewOnline));
            statusView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            statusView.setSingleLine(true);
            statusView.setGravity(Gravity.CENTER_HORIZONTAL);
            addView(statusView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 18, 88, 18, 0));

            int[] iconRes = new int[]{
                    R.drawable.msg_addphoto,
                    R.drawable.msg_edit,
                    R.drawable.msg_share,
                    R.drawable.msg_settings
            };
            actionLabels[0] = LocaleController.getString(R.string.NexusProfilePreviewActionPhoto);
            actionLabels[1] = LocaleController.getString(R.string.NexusProfilePreviewActionBio);
            actionLabels[2] = LocaleController.getString(R.string.NexusProfilePreviewActionShare);
            actionLabels[3] = LocaleController.getString(R.string.NexusProfilePreviewActionSettings);
            for (int i = 0; i < 4; i++) {
                Drawable d = ContextCompat.getDrawable(context, iconRes[i]);
                actionIcons[i] = d != null ? d.mutate() : null;
            }

            textPaint.setTextSize(dp(11f));
            textPaint.setTypeface(AndroidUtilities.bold());
            textPaint.setTextAlign(Paint.Align.CENTER);

            bioTextPaint.setTextSize(dp(12f));
        }

        void release() {
            previewBackdrop.release();
        }

        void refreshFromConfig(@Nullable Bitmap customSource) {
            this.lastCustomSource = customSource;
            this.customEnabled = NexusProfileConfig.isCustomBackdropEnabled();
            this.palette = NexusProfileConfig.getCachedPalette();

            int titleColor = customEnabled ? palette.onGlassTextColor : Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
            int subColor = customEnabled ? palette.onGlassSubtextColor : Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2);
            nameView.setTextColor(titleColor);
            statusView.setTextColor(subColor);

            updateBackdropBitmap();
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            cachedBioWidth = -1f;
            updateBackdropBitmap();
        }

        private void updateBackdropBitmap() {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            if (!customEnabled) {
                previewBackdrop.clearNexusCustom();
                return;
            }
            int headerHeight = dp(168);
            NexusProfileConfig.BackdropMode mode = NexusProfileConfig.getBackdropMode();
            int blur = NexusProfileConfig.getBlurRadius();
            int dim = NexusProfileConfig.getDimAlpha();
            int glass = NexusProfileConfig.getLiquidGlassStrength();
            @ColorInt int accent = NexusProfileConfig.getAccentColor();
            boolean adaptive = NexusProfileConfig.isAdaptiveButtonsEnabled();
            boolean effectiveLight = NexusProfileConfig.isEffectiveLightBackdrop();
            long version = NexusProfileConfig.getConfigVersion();

            if (mode == NexusProfileConfig.BackdropMode.CUSTOM_IMAGE && lastCustomSource != null && !lastCustomSource.isRecycled()) {
                previewBackdrop.setCustomImage(
                        lastCustomSource, w, headerHeight, blur, dim, glass, accent, adaptive, effectiveLight, version, this::invalidate);
            } else {
                NexusProfileConfig.BackdropMode effectiveMode = mode.isPreset()
                        ? mode
                        : NexusProfileConfig.BackdropMode.PRESET_AURORA;
                previewBackdrop.setNexusPreset(
                        effectiveMode, w, headerHeight, blur, dim, glass, accent, adaptive, effectiveLight, version, this::invalidate);
            }
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }

            int themeGray = Theme.getColor(Theme.key_windowBackgroundGray);
            int themeCard = Theme.getColor(Theme.key_windowBackgroundWhite);
            float headerHeight = Math.min(h, dp(168));

            // 1. Body background matches active Telegram theme
            fallbackBgPaint.setColor(themeGray);
            canvas.drawRect(0, 0, w, h, fallbackBgPaint);

            // 2. Header banner: custom Nexus backdrop with soft bottom fade, or active theme header
            if (customEnabled && previewBackdrop.isReady()) {
                canvas.save();
                canvas.clipRect(0, 0, w, headerHeight);
                previewBackdrop.draw(canvas, 1f);
                int fadeH = dp(20);
                if (headerFadeGradient == null || cachedFadeColor != themeGray || cachedFadeHeight != fadeH) {
                    cachedFadeColor = themeGray;
                    cachedFadeHeight = fadeH;
                    headerFadeGradient = new LinearGradient(
                            0f, 0f, 0f, fadeH,
                            new int[]{
                                    Theme.multAlpha(themeGray, 0f),
                                    Theme.multAlpha(themeGray, 0.45f),
                                    themeGray
                            },
                            new float[]{0f, 0.6f, 1f},
                            Shader.TileMode.CLAMP);
                    headerFadePaint.setShader(headerFadeGradient);
                }
                headerFadeMatrix.setTranslate(0f, headerHeight - fadeH);
                headerFadeGradient.setLocalMatrix(headerFadeMatrix);
                canvas.drawRect(0f, headerHeight - fadeH, w, headerHeight, headerFadePaint);
                canvas.restore();
            } else {
                fallbackCardPaint.setColor(themeCard);
                canvas.drawRect(0, 0, w, headerHeight, fallbackCardPaint);
            }

            // 3. 4 Liquid Glass action buttons inside the header
            float sidePad = dp(12);
            float gap = dp(7);
            float btnTop = dp(110);
            float btnHeight = dp(46);
            float btnWidth = (w - sidePad * 2f - gap * 3f) / 4f;
            float btnRadius = dp(12);

            int iconAndTextColor = customEnabled
                    ? palette.onGlassTextColor
                    : Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
            textPaint.setColor(iconAndTextColor);
            if (cachedIconFilter == null || cachedIconColor != iconAndTextColor) {
                cachedIconColor = iconAndTextColor;
                cachedIconFilter = new PorterDuffColorFilter(iconAndTextColor, PorterDuff.Mode.SRC_IN);
            }

            for (int i = 0; i < 4; i++) {
                float left = sidePad + i * (btnWidth + gap);
                buttonRects[i].set(left, btnTop, left + btnWidth, btnTop + btnHeight);
                if (customEnabled && previewBackdrop.isReady()) {
                    previewBackdrop.drawSection(canvas, buttonRects[i], btnRadius, btnRadius, 1f, 0f, 0f);
                } else {
                    fallbackCardPaint.setColor(themeGray);
                    canvas.drawRoundRect(buttonRects[i], btnRadius, btnRadius, fallbackCardPaint);
                }

                Drawable icon = actionIcons[i];
                if (icon != null) {
                    int iconSize = dp(18);
                    int cx = Math.round(buttonRects[i].centerX());
                    int top = Math.round(buttonRects[i].top + dp(7));
                    icon.setColorFilter(cachedIconFilter);
                    icon.setBounds(cx - iconSize / 2, top, cx + iconSize / 2, top + iconSize);
                    icon.draw(canvas);
                }
                canvas.drawText(actionLabels[i], buttonRects[i].centerX(), buttonRects[i].bottom - dp(6), textPaint);
            }

            // 4. Mini "Bio / About" card ALWAYS uses active Telegram theme colors
            float bioTop = headerHeight + dp(8);
            bioRect.set(sidePad, bioTop, w - sidePad, Math.max(bioTop + dp(40), h - dp(8)));
            float bioRadius = dp(14);
            fallbackCardPaint.setColor(themeCard);
            canvas.drawRoundRect(bioRect, bioRadius, bioRadius, fallbackCardPaint);

            bioTextPaint.setTextAlign(Paint.Align.LEFT);
            bioTextPaint.setTypeface(AndroidUtilities.bold());
            bioTextPaint.setTextSize(dp(11.5f));
            bioTextPaint.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
            canvas.drawText(LocaleController.getString(R.string.NexusProfilePreviewAboutTitle),
                    bioRect.left + dp(12), bioRect.top + dp(19), bioTextPaint);

            bioTextPaint.setTypeface(null);
            bioTextPaint.setTextSize(dp(12f));
            bioTextPaint.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            float availBioW = Math.max(dp(24), bioRect.width() - dp(24));
            if (Math.abs(availBioW - cachedBioWidth) > 0.5f) {
                cachedBioWidth = availBioW;
                cachedBioText = TextUtils.ellipsize(
                        LocaleController.getString(R.string.NexusProfilePreviewAboutText),
                        bioTextPaint,
                        availBioW,
                        TextUtils.TruncateAt.END).toString();
            }
            canvas.drawText(cachedBioText, bioRect.left + dp(12), bioRect.top + dp(37), bioTextPaint);
        }
    }
}
