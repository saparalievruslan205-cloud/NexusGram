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
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;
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
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import tw.nekomimi.nekogram.nexus.social.NexusSocialProfileManager;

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
import org.telegram.ui.Components.SharedMediaLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import tw.nekomimi.nekogram.nexus.fonts.NexusFontManager;

/**
 * Nexus Profile Studio:
 * - Pinned live full-profile preview reflecting two-zone backdrop, glass cards, alignment, avatar shape, and actions.
 * - 3 scroll-preserving tabs: Backdrop, Cards &amp; Glass, Layout &amp; Order.
 * - Drag-and-drop reorderers for actions, blocks, and info rows, plus per-account saved profile presets.
 */
public class NexusProfileEditorActivity extends BaseFragment {

    private static final int REQUEST_PICK_BACKDROP = 4471;
    private static final int MENU_RESET_ID = 1;

    private static final int TAB_BACKDROP = 0;
    private static final int TAB_CARDS_GLASS = 1;
    private static final int TAB_LAYOUT_ORDER = 2;
    private static final int TAB_COUNT = 3;
    private static final long PREVIEW_THROTTLE_MS = 40L;

    @Nullable
    private Bitmap cachedCustomBitmap;
    @Nullable
    private ChatAttachAlert galleryAttachAlert;
    private boolean customBitmapLoading;
    private boolean loadingCropSource;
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
    private final TextView[] tabButtons = new TextView[TAB_COUNT];
    private final ScrollView[] tabScrolls = new ScrollView[TAB_COUNT];

    // Backdrop tab
    private TextCheckCell enabledCell;
    private SegmentedChipGroup<NexusProfileConfig.BackdropCoverage> coverageChips;
    private ImageView photoThumbView;
    private TextView photoStatusView;
    private TextView pickImageBtn;
    private LinearLayout photoSecondaryRow;
    private TextView usePhotoBtn;
    private TextView cropPhotoBtn;
    private TextView removePhotoBtn;
    private final Map<NexusProfileConfig.BackdropMode, PresetCardRefs> presetCards = new HashMap<>();
    private LinearLayout savedPresetsListContainer;

    // Cards & Glass tab
    private SliderRowHolder blurSlider;
    private SliderRowHolder dimSlider;
    private LinearLayout bodyZoneCard;
    private SliderRowHolder bodyBlurSlider;
    private SliderRowHolder bodyDimSlider;
    private SliderRowHolder glassSlider;
    private SliderRowHolder cardOpacitySlider;
    private SliderRowHolder cardRadiusSlider;
    private SegmentedChipGroup<NexusProfileConfig.CardGlassTone> cardToneChips;
    private TextCheckCell adaptiveCell;
    private final View[] paletteDots = new View[3];
    private final TextView[] paletteHexViews = new TextView[3];
    private final GradientDrawable[] paletteDrawables = new GradientDrawable[3];

    // Layout & Order tab
    private SegmentedChipGroup<NexusProfileConfig.HeaderHeightStyle> headerHeightChips;
    private SegmentedChipGroup<NexusProfileConfig.HeaderAlignment> headerAlignmentChips;
    private SegmentedChipGroup<NexusProfileConfig.AvatarShape> avatarShapeChips;
    private SegmentedChipGroup<NexusProfileConfig.ActionButtonStyle> actionStyleChips;
    private SegmentedChipGroup<NexusProfileConfig.ActionButtonHeight> actionHeightChips;
    private SliderRowHolder actionRadiusSlider;
    private ReorderableSlotList actionOrderList;
    private ReorderableSlotList blockOrderList;
    private ReorderableSlotList infoOrderList;
    private TextCheckCell separateInfoCardsCell;
    private TextCheckCell hideGiftsOrbitCell;
    private TextCheckCell hideEmojiPatternCell;
    private TextCheckCell hideRatingBadgeCell;
    private TextCheckCell hideMusicPillCell;
    private SegmentedChipGroup<Integer> mainMediaTabChips;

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
        root.addView(previewWrap, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 276));

        // 2. Clean 3-Tab Bar
        root.addView(buildTabBar(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 46));

        // 3. Scroll-preserving Tab Content Container
        FrameLayout tabContainer = new FrameLayout(context);
        tabScrolls[TAB_BACKDROP] = wrapInScroll(context, buildBackdropTab(context));
        tabScrolls[TAB_CARDS_GLASS] = wrapInScroll(context, buildCardsAndGlassTab(context));
        tabScrolls[TAB_LAYOUT_ORDER] = wrapInScroll(context, buildLayoutAndOrderTab(context));
        for (int i = 0; i < TAB_COUNT; i++) {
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
        if (photoThumbView != null) {
            photoThumbView.setImageDrawable(null);
        }
        ProfileBackdrop.recycleSafelyAfterQueue(cachedCustomBitmap);
        cachedCustomBitmap = null;
        NexusSocialProfileManager.onOwnCustomizationChanged();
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
        for (int i = 0; i < TAB_COUNT; i++) {
            boolean active = i == tab;
            tabScrolls[i].setVisibility(active ? View.VISIBLE : View.GONE);
            tabButtons[i].setTextColor(active ? accent : idle);
            tabButtons[i].setTypeface(active ? AndroidUtilities.bold() : NexusFontManager.getRegularTypeface());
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
        bar.setPadding(dp(8), dp(5), dp(8), dp(5));

        String[] titles = new String[]{
                LocaleController.getString(R.string.NexusProfileTabBackdrop),
                LocaleController.getString(R.string.NexusProfileTabCardsGlass),
                LocaleController.getString(R.string.NexusProfileTabLayoutOrder)
        };
        for (int i = 0; i < TAB_COUNT; i++) {
            final int tabIdx = i;
            TextView tv = new TextView(context);
            tv.setText(titles[i]);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setPadding(dp(4), 0, dp(4), 0);
            tv.setOnClickListener(v -> selectTab(tabIdx));
            tabButtons[i] = tv;
            bar.addView(tv, LayoutHelper.createLinear(0, 34, 1f, i == 0 ? 0 : 3, 0, i == TAB_COUNT - 1 ? 0 : 3, 0));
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

        // Backdrop Coverage card
        LinearLayout coverageCard = createCard(context, 14, 12, 14, 12);
        coverageCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusProfileCoverageTitle)));
        coverageChips = new SegmentedChipGroup<>(context);
        coverageChips.addOption(NexusProfileConfig.BackdropCoverage.HEADER_ONLY,
                LocaleController.getString(R.string.NexusProfileCoverageHeaderOnly));
        coverageChips.addOption(NexusProfileConfig.BackdropCoverage.FULL_PROFILE,
                LocaleController.getString(R.string.NexusProfileCoverageFullProfile));
        coverageChips.addOption(NexusProfileConfig.BackdropCoverage.HEADER_PLUS_BLUR_BODY,
                LocaleController.getString(R.string.NexusProfileCoverageHeaderPlusBlur));
        coverageChips.setOnSelectListener(coverage -> {
            if (updatingControls) return;
            NexusProfileConfig.setBackdropCoverage(coverage);
            syncControlsAndPreview();
        });
        coverageCard.addView(coverageChips, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        container.addView(coverageCard);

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
        photoActionsCol.addView(pickImageBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36));

        photoRow.addView(photoActionsCol, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        photoCard.addView(photoRow);

        usePhotoBtn = createPillButton(context, LocaleController.getString(R.string.NexusProfileUsePhoto), false);
        usePhotoBtn.setOnClickListener(v -> {
            NexusProfileConfig.setBackdropMode(NexusProfileConfig.BackdropMode.CUSTOM_IMAGE);
            syncControlsAndPreview();
        });
        photoCard.addView(usePhotoBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 34, 0, 8, 0, 0));

        photoSecondaryRow = new LinearLayout(context);
        photoSecondaryRow.setOrientation(LinearLayout.HORIZONTAL);
        photoSecondaryRow.setGravity(Gravity.CENTER_VERTICAL);

        cropPhotoBtn = createPillButton(context, LocaleController.getString(R.string.NexusProfileAdjustCrop), false);
        cropPhotoBtn.setOnClickListener(v -> openCropForSavedPhoto());
        photoSecondaryRow.addView(cropPhotoBtn, LayoutHelper.createLinear(0, 34, 1f, 0, 0, 6, 0));

        removePhotoBtn = createPillButton(context, LocaleController.getString(R.string.NexusProfileRemovePhoto), false);
        removePhotoBtn.setTextColor(Theme.getColor(Theme.key_text_RedRegular));
        GradientDrawable removeBg = new GradientDrawable();
        removeBg.setCornerRadius(dp(10));
        removeBg.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_text_RedRegular), 24));
        removePhotoBtn.setBackground(removeBg);
        removePhotoBtn.setOnClickListener(v -> {
            NexusProfileConfig.removeCustomBackdropImage();
            if (photoThumbView != null) {
                photoThumbView.setImageDrawable(null);
            }
            ProfileBackdrop.recycleSafelyAfterQueue(cachedCustomBitmap);
            cachedCustomBitmap = null;
            syncControlsAndPreview();
            showBulletin(R.raw.ic_delete, LocaleController.getString(R.string.NexusProfilePhotoRemoved));
        });
        photoSecondaryRow.addView(removePhotoBtn, LayoutHelper.createLinear(0, 34, 1f));

        photoCard.addView(photoSecondaryRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 0));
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

        // Saved Profile Presets card (per account)
        LinearLayout savedCard = createCard(context, 14, 12, 14, 12);
        LinearLayout savedHeader = new LinearLayout(context);
        savedHeader.setOrientation(LinearLayout.HORIZONTAL);
        savedHeader.setGravity(Gravity.CENTER_VERTICAL);
        savedHeader.setPadding(0, 0, 0, dp(8));

        TextView savedTitle = new TextView(context);
        savedTitle.setText(LocaleController.getString(R.string.NexusProfileSavedPresets));
        savedTitle.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
        savedTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        savedTitle.setTypeface(AndroidUtilities.bold());
        savedHeader.addView(savedTitle, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

        TextView savePresetBtn = createPillButton(context, LocaleController.getString(R.string.NexusProfileSavePreset), true);
        savePresetBtn.setOnClickListener(v -> showSavePresetDialog(context));
        savedHeader.addView(savePresetBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 30));
        savedCard.addView(savedHeader);

        savedPresetsListContainer = new LinearLayout(context);
        savedPresetsListContainer.setOrientation(LinearLayout.VERTICAL);
        savedCard.addView(savedPresetsListContainer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        container.addView(savedCard);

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

    // ---- Tab 2: Cards & Glass ----

    private View buildCardsAndGlassTab(@NonNull Context context) {
        LinearLayout container = createTabContent(context);

        LinearLayout headerSlidersCard = createCard(context, 14, 12, 14, 12);
        headerSlidersCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusProfileHeaderZone)));

        blurSlider = createSliderRow(context, LocaleController.getString(R.string.NexusProfileBlurRadius),
                NexusProfileConfig.MIN_BLUR_RADIUS, NexusProfileConfig.MAX_BLUR_RADIUS,
                String::valueOf, (val, stop) -> {
                    if (updatingControls) return;
                    NexusProfileConfig.setBlurRadius(val);
                    schedulePreviewRefresh(stop);
                });
        headerSlidersCard.addView(blurSlider.root);

        dimSlider = createSliderRow(context, LocaleController.getString(R.string.NexusProfileDimAlpha),
                NexusProfileConfig.MIN_DIM_ALPHA, NexusProfileConfig.MAX_DIM_ALPHA,
                val -> val + "%", (val, stop) -> {
                    if (updatingControls) return;
                    NexusProfileConfig.setDimAlpha(val);
                    schedulePreviewRefresh(stop);
                });
        headerSlidersCard.addView(dimSlider.root);
        container.addView(headerSlidersCard);

        // Two-zone body backdrop sliders (shown when coverage != HEADER_ONLY)
        bodyZoneCard = createCard(context, 14, 12, 14, 12);
        bodyZoneCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusProfileBodyZone)));

        bodyBlurSlider = createSliderRow(context, LocaleController.getString(R.string.NexusProfileBodyBlurRadius),
                NexusProfileConfig.MIN_BLUR_RADIUS, NexusProfileConfig.MAX_BLUR_RADIUS,
                String::valueOf, (val, stop) -> {
                    if (updatingControls) return;
                    NexusProfileConfig.setBodyBlurRadius(val);
                    schedulePreviewRefresh(stop);
                });
        bodyZoneCard.addView(bodyBlurSlider.root);

        bodyDimSlider = createSliderRow(context, LocaleController.getString(R.string.NexusProfileBodyDimAlpha),
                NexusProfileConfig.MIN_BODY_DIM_ALPHA, NexusProfileConfig.MAX_BODY_DIM_ALPHA,
                val -> val + "%", (val, stop) -> {
                    if (updatingControls) return;
                    NexusProfileConfig.setBodyDimAlpha(val);
                    schedulePreviewRefresh(stop);
                });
        bodyZoneCard.addView(bodyDimSlider.root);
        container.addView(bodyZoneCard);

        // Glass & Cards card
        LinearLayout glassCard = createCard(context, 14, 12, 14, 12);
        glassCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusProfileCardsSection)));

        glassSlider = createSliderRow(context, LocaleController.getString(R.string.NexusProfileLiquidGlass),
                NexusProfileConfig.MIN_LIQUID_GLASS_STRENGTH, NexusProfileConfig.MAX_LIQUID_GLASS_STRENGTH,
                val -> val + "%", (val, stop) -> {
                    if (updatingControls) return;
                    NexusProfileConfig.setLiquidGlassStrength(val);
                    schedulePreviewRefresh(stop);
                });
        glassCard.addView(glassSlider.root);

        cardOpacitySlider = createSliderRow(context, LocaleController.getString(R.string.NexusProfileCardOpacity),
                NexusProfileConfig.MIN_CARD_OPACITY, NexusProfileConfig.MAX_CARD_OPACITY,
                val -> val + "%", (val, stop) -> {
                    if (updatingControls) return;
                    NexusProfileConfig.setCardOpacityPercent(val);
                    schedulePreviewRefresh(stop);
                });
        glassCard.addView(cardOpacitySlider.root);

        cardRadiusSlider = createSliderRow(context, LocaleController.getString(R.string.NexusProfileCardCornerRadius),
                NexusProfileConfig.MIN_CARD_CORNER_RADIUS_DP, NexusProfileConfig.MAX_CARD_CORNER_RADIUS_DP,
                val -> val + "dp", (val, stop) -> {
                    if (updatingControls) return;
                    NexusProfileConfig.setCardCornerRadiusDp(val);
                    schedulePreviewRefresh(stop);
                });
        glassCard.addView(cardRadiusSlider.root);

        TextView toneLabel = createSubLabel(context, LocaleController.getString(R.string.NexusProfileCardGlassTone));
        glassCard.addView(toneLabel, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 6));

        cardToneChips = new SegmentedChipGroup<>(context);
        cardToneChips.addOption(NexusProfileConfig.CardGlassTone.AUTO,
                LocaleController.getString(R.string.NexusProfileToneAuto));
        cardToneChips.addOption(NexusProfileConfig.CardGlassTone.LIGHT,
                LocaleController.getString(R.string.NexusProfileToneLight));
        cardToneChips.addOption(NexusProfileConfig.CardGlassTone.DARK,
                LocaleController.getString(R.string.NexusProfileToneDark));
        cardToneChips.addOption(NexusProfileConfig.CardGlassTone.ART_TINT,
                LocaleController.getString(R.string.NexusProfileToneArtTint));
        cardToneChips.setOnSelectListener(tone -> {
            if (updatingControls) return;
            NexusProfileConfig.setCardGlassTone(tone);
            syncControlsAndPreview();
        });
        glassCard.addView(cardToneChips, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        container.addView(glassCard);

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

    // ---- Tab 3: Layout & Order ----

    private View buildLayoutAndOrderTab(@NonNull Context context) {
        LinearLayout container = createTabContent(context);

        // 1. Header Layout card
        LinearLayout headerCard = createCard(context, 14, 12, 14, 12);
        headerCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusProfileHeaderLayoutSection)));

        headerCard.addView(createSubLabel(context, LocaleController.getString(R.string.NexusProfileHeaderHeight)),
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 6));
        headerHeightChips = new SegmentedChipGroup<>(context);
        headerHeightChips.addOption(NexusProfileConfig.HeaderHeightStyle.COMPACT,
                LocaleController.getString(R.string.NexusProfileHeightCompact));
        headerHeightChips.addOption(NexusProfileConfig.HeaderHeightStyle.STANDARD,
                LocaleController.getString(R.string.NexusProfileHeightStandard));
        headerHeightChips.addOption(NexusProfileConfig.HeaderHeightStyle.HERO,
                LocaleController.getString(R.string.NexusProfileHeightHero));
        headerHeightChips.setOnSelectListener(style -> {
            if (updatingControls) return;
            NexusProfileConfig.setHeaderHeightStyle(style);
            syncControlsAndPreview();
        });
        headerCard.addView(headerHeightChips, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        headerCard.addView(createSubLabel(context, LocaleController.getString(R.string.NexusProfileHeaderAlignment)),
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 6));
        headerAlignmentChips = new SegmentedChipGroup<>(context);
        headerAlignmentChips.addOption(NexusProfileConfig.HeaderAlignment.LEFT,
                LocaleController.getString(R.string.NexusProfileAlignLeft));
        headerAlignmentChips.addOption(NexusProfileConfig.HeaderAlignment.CENTER,
                LocaleController.getString(R.string.NexusProfileAlignCenter));
        headerAlignmentChips.addOption(NexusProfileConfig.HeaderAlignment.RIGHT,
                LocaleController.getString(R.string.NexusProfileAlignRight));
        headerAlignmentChips.setOnSelectListener(alignment -> {
            if (updatingControls) return;
            NexusProfileConfig.setHeaderAlignment(alignment);
            syncControlsAndPreview();
        });
        headerCard.addView(headerAlignmentChips, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        headerCard.addView(createSubLabel(context, LocaleController.getString(R.string.NexusProfileAvatarShape)),
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 6));
        avatarShapeChips = new SegmentedChipGroup<>(context);
        avatarShapeChips.addOption(NexusProfileConfig.AvatarShape.CIRCLE,
                LocaleController.getString(R.string.NexusProfileShapeCircle));
        avatarShapeChips.addOption(NexusProfileConfig.AvatarShape.SQUIRCLE,
                LocaleController.getString(R.string.NexusProfileShapeSquircle));
        avatarShapeChips.addOption(NexusProfileConfig.AvatarShape.ROUNDED_SQUARE,
                LocaleController.getString(R.string.NexusProfileShapeRoundedSquare));
        avatarShapeChips.setOnSelectListener(shape -> {
            if (updatingControls) return;
            NexusProfileConfig.setAvatarShape(shape);
            syncControlsAndPreview();
        });
        headerCard.addView(avatarShapeChips, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        container.addView(headerCard);

        // 2. Action Buttons card
        LinearLayout actionsCard = createCard(context, 14, 12, 14, 10);
        actionsCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusProfileActionsSection)));

        actionsCard.addView(createSubLabel(context, LocaleController.getString(R.string.NexusProfileActionStyle)),
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 6));
        actionStyleChips = new SegmentedChipGroup<>(context);
        actionStyleChips.addOption(NexusProfileConfig.ActionButtonStyle.ICON_AND_TEXT,
                LocaleController.getString(R.string.NexusProfileActionStyleIconText));
        actionStyleChips.addOption(NexusProfileConfig.ActionButtonStyle.ICONS_ONLY,
                LocaleController.getString(R.string.NexusProfileActionStyleIconsOnly));
        actionStyleChips.addOption(NexusProfileConfig.ActionButtonStyle.HIDDEN,
                LocaleController.getString(R.string.NexusProfileActionStyleHidden));
        actionStyleChips.setOnSelectListener(style -> {
            if (updatingControls) return;
            NexusProfileConfig.setActionButtonStyle(style);
            syncControlsAndPreview();
        });
        actionsCard.addView(actionStyleChips, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        actionsCard.addView(createSubLabel(context, LocaleController.getString(R.string.NexusProfileActionHeight)),
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 6));
        actionHeightChips = new SegmentedChipGroup<>(context);
        actionHeightChips.addOption(NexusProfileConfig.ActionButtonHeight.COMPACT,
                LocaleController.getString(R.string.NexusProfileActionHeightCompact));
        actionHeightChips.addOption(NexusProfileConfig.ActionButtonHeight.NORMAL,
                LocaleController.getString(R.string.NexusProfileActionHeightNormal));
        actionHeightChips.addOption(NexusProfileConfig.ActionButtonHeight.TALL,
                LocaleController.getString(R.string.NexusProfileActionHeightTall));
        actionHeightChips.setOnSelectListener(height -> {
            if (updatingControls) return;
            NexusProfileConfig.setActionButtonHeight(height);
            syncControlsAndPreview();
        });
        actionsCard.addView(actionHeightChips, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 6));

        actionRadiusSlider = createSliderRow(context, LocaleController.getString(R.string.NexusProfileActionRadius),
                NexusProfileConfig.MIN_ACTION_RADIUS_DP, NexusProfileConfig.MAX_ACTION_RADIUS_DP,
                val -> val + "dp", (val, stop) -> {
                    if (updatingControls) return;
                    NexusProfileConfig.setActionButtonRadiusDp(val);
                    schedulePreviewRefresh(stop);
                });
        actionsCard.addView(actionRadiusSlider.root);

        TextView actionHint = new TextView(context);
        actionHint.setText(LocaleController.getString(R.string.NexusProfileActionOrderHint));
        actionHint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f);
        actionHint.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
        actionHint.setPadding(0, dp(4), 0, dp(6));
        actionsCard.addView(actionHint);

        actionOrderList = new ReorderableSlotList(context, true, new ReorderableSlotList.Listener() {
            @Override
            public void onOrderChanged(@NonNull List<String> newOrder) {
                if (updatingControls) return;
                NexusProfileConfig.setActionOrder(newOrder);
                updatePreviewOnly();
            }

            @Override
            public void onToggleChanged(@NonNull String key, boolean checked) {
                if (updatingControls) return;
                NexusProfileConfig.setActionEnabled(key, checked);
                updatePreviewOnly();
            }
        });
        actionsCard.addView(actionOrderList, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        container.addView(actionsCard);

        // 3. Profile Blocks & Info Rows card
        LinearLayout blocksCard = createCard(context, 14, 12, 14, 6);
        blocksCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusProfileBlocksSection)));

        blocksCard.addView(createSubLabel(context, LocaleController.getString(R.string.NexusProfileBlockOrderTitle)),
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 4));
        blockOrderList = new ReorderableSlotList(context, false, new ReorderableSlotList.Listener() {
            @Override
            public void onOrderChanged(@NonNull List<String> newOrder) {
                if (updatingControls) return;
                NexusProfileConfig.setBlockOrder(newOrder);
            }

            @Override
            public void onToggleChanged(@NonNull String key, boolean checked) {
            }
        });
        blocksCard.addView(blockOrderList, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

        blocksCard.addView(createSubLabel(context, LocaleController.getString(R.string.NexusProfileInfoRowsTitle)),
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 4));
        infoOrderList = new ReorderableSlotList(context, true, new ReorderableSlotList.Listener() {
            @Override
            public void onOrderChanged(@NonNull List<String> newOrder) {
                if (updatingControls) return;
                NexusProfileConfig.setInfoRowOrder(newOrder);
            }

            @Override
            public void onToggleChanged(@NonNull String key, boolean checked) {
                if (updatingControls) return;
                NexusProfileConfig.setInfoRowHidden(key, !checked);
            }
        });
        blocksCard.addView(infoOrderList, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        separateInfoCardsCell = new TextCheckCell(context);
        separateInfoCardsCell.setBackground(Theme.getSelectorDrawable(false));
        separateInfoCardsCell.setTextAndCheck(
                LocaleController.getString(R.string.NexusProfileSeparateInfoCards),
                NexusProfileConfig.isSeparateInfoCards(), false);
        separateInfoCardsCell.setOnClickListener(v -> {
            NexusProfileConfig.setSeparateInfoCards(!NexusProfileConfig.isSeparateInfoCards());
            syncControlsAndPreview();
        });
        blocksCard.addView(separateInfoCardsCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, -14, 4, -14, 0));
        container.addView(blocksCard);

        // 4. Header Elements visibility card
        LinearLayout elementsCard = createCard(context, 0, 8, 0, 4);
        TextView elementsHeader = createSectionHeader(context, LocaleController.getString(R.string.NexusProfileElementsSection));
        elementsHeader.setPadding(dp(20), dp(4), dp(20), dp(2));
        elementsCard.addView(elementsHeader);

        hideGiftsOrbitCell = createToggleRow(context, LocaleController.getString(R.string.NexusProfileHideGiftsOrbit), true, () -> {
            NexusProfileConfig.setHideGiftsOrbit(!NexusProfileConfig.isHideGiftsOrbit());
            syncControlsAndPreview();
        });
        elementsCard.addView(hideGiftsOrbitCell);

        hideEmojiPatternCell = createToggleRow(context, LocaleController.getString(R.string.NexusProfileHideEmojiPattern), true, () -> {
            NexusProfileConfig.setHideEmojiPattern(!NexusProfileConfig.isHideEmojiPattern());
            syncControlsAndPreview();
        });
        elementsCard.addView(hideEmojiPatternCell);

        hideRatingBadgeCell = createToggleRow(context, LocaleController.getString(R.string.NexusProfileHideRatingBadge), true, () -> {
            NexusProfileConfig.setHideRatingBadge(!NexusProfileConfig.isHideRatingBadge());
            syncControlsAndPreview();
        });
        elementsCard.addView(hideRatingBadgeCell);

        hideMusicPillCell = createToggleRow(context, LocaleController.getString(R.string.NexusProfileHideMusicPill), false, () -> {
            NexusProfileConfig.setHideMusicPill(!NexusProfileConfig.isHideMusicPill());
            syncControlsAndPreview();
        });
        elementsCard.addView(hideMusicPillCell);
        container.addView(elementsCard);

        // 5. Media Tabs quick selector
        LinearLayout mediaTabsCard = createCard(context, 14, 12, 14, 12);
        mediaTabsCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusProfileMediaTabsSection)));
        mediaTabsCard.addView(createSubLabel(context, LocaleController.getString(R.string.NexusProfileMainMediaTab)),
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 6));

        mainMediaTabChips = new SegmentedChipGroup<>(context);
        mainMediaTabChips.addOption(SharedMediaLayout.TAB_STORIES,
                LocaleController.getString(R.string.NexusProfileMediaTabStories));
        mainMediaTabChips.addOption(SharedMediaLayout.TAB_GIFTS,
                LocaleController.getString(R.string.NexusProfileMediaTabGifts));
        mainMediaTabChips.setOnSelectListener(tabId -> {
            if (updatingControls) return;
            applyMainProfileMediaTab(tabId);
        });
        mediaTabsCard.addView(mainMediaTabChips, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView mediaHint = new TextView(context);
        mediaHint.setText(LocaleController.getString(R.string.NexusProfileMediaTabsHint));
        mediaHint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f);
        mediaHint.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
        mediaHint.setPadding(0, dp(8), 0, 0);
        mediaTabsCard.addView(mediaHint);
        container.addView(mediaTabsCard);

        return container;
    }

    private TextCheckCell createToggleRow(@NonNull Context context, @NonNull String title, boolean divider, @NonNull Runnable onClick) {
        TextCheckCell cell = new TextCheckCell(context);
        cell.setBackground(Theme.getSelectorDrawable(false));
        cell.setTextAndCheck(title, false, divider);
        cell.setOnClickListener(v -> onClick.run());
        return cell;
    }

    private void applyMainProfileMediaTab(int tabId) {
        TLRPC.ProfileTab tab = SharedMediaLayout.getTab(tabId, true);
        if (tab == null) {
            return;
        }
        TLRPC.TL_account_setMainProfileTab req = new TLRPC.TL_account_setMainProfileTab();
        req.tab = tab;
        TLRPC.UserFull userFull = getMessagesController().getUserFull(getUserConfig().getClientUserId());
        if (userFull != null) {
            userFull.flags2 |= TLObject.FLAG_20;
            userFull.main_tab = tab;
            getMessagesStorage().updateUserInfo(userFull, true);
        }
        getConnectionsManager().sendRequest(req, null);
        showBulletin(R.raw.contact_check, LocaleController.getString(R.string.NexusProfileMainMediaTabUpdated));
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
            NexusProfileConfig.BackdropCoverage coverage = NexusProfileConfig.getBackdropCoverage();

            if (enabledCell != null) {
                enabledCell.setChecked(enabled);
            }
            if (coverageChips != null) {
                coverageChips.setSelectedValue(coverage);
            }
            if (adaptiveCell != null) {
                adaptiveCell.setChecked(adaptive);
            }
            if (blurSlider != null) {
                blurSlider.setValue(NexusProfileConfig.getBlurRadius());
                dimSlider.setValue(NexusProfileConfig.getDimAlpha());
            }
            if (bodyZoneCard != null) {
                bodyZoneCard.setVisibility(coverage != NexusProfileConfig.BackdropCoverage.HEADER_ONLY ? View.VISIBLE : View.GONE);
            }
            if (bodyBlurSlider != null) {
                bodyBlurSlider.setValue(NexusProfileConfig.getBodyBlurRadius());
                bodyDimSlider.setValue(NexusProfileConfig.getBodyDimAlpha());
            }
            if (glassSlider != null) {
                glassSlider.setValue(NexusProfileConfig.getLiquidGlassStrength());
                cardOpacitySlider.setValue(NexusProfileConfig.getCardOpacityPercent());
                cardRadiusSlider.setValue(NexusProfileConfig.getCardCornerRadiusDp());
            }
            if (cardToneChips != null) {
                cardToneChips.setSelectedValue(NexusProfileConfig.getCardGlassTone());
            }
            if (headerHeightChips != null) {
                headerHeightChips.setSelectedValue(NexusProfileConfig.getHeaderHeightStyle());
            }
            if (headerAlignmentChips != null) {
                headerAlignmentChips.setSelectedValue(NexusProfileConfig.getHeaderAlignment());
            }
            if (avatarShapeChips != null) {
                avatarShapeChips.setSelectedValue(NexusProfileConfig.getAvatarShape());
            }
            if (actionStyleChips != null) {
                actionStyleChips.setSelectedValue(NexusProfileConfig.getActionButtonStyle());
            }
            if (actionHeightChips != null) {
                actionHeightChips.setSelectedValue(NexusProfileConfig.getActionButtonHeight());
            }
            if (actionRadiusSlider != null) {
                actionRadiusSlider.setValue(NexusProfileConfig.getActionButtonRadiusDp());
            }
            if (actionOrderList != null) {
                Set<String> enabledActions = NexusProfileConfig.getEnabledActions();
                List<SlotItem> items = new ArrayList<>();
                for (String key : NexusProfileConfig.getActionOrder()) {
                    items.add(new SlotItem(key, getActionSlotTitle(key), enabledActions.contains(key)));
                }
                actionOrderList.setItems(items);
            }
            if (blockOrderList != null) {
                List<SlotItem> items = new ArrayList<>();
                for (String key : NexusProfileConfig.getBlockOrder()) {
                    items.add(new SlotItem(key, getBlockSlotTitle(key), true));
                }
                blockOrderList.setItems(items);
            }
            if (infoOrderList != null) {
                Set<String> hiddenRows = NexusProfileConfig.getHiddenInfoRows();
                List<SlotItem> items = new ArrayList<>();
                for (String key : NexusProfileConfig.getInfoRowOrder()) {
                    items.add(new SlotItem(key, getInfoRowTitle(key), !hiddenRows.contains(key)));
                }
                infoOrderList.setItems(items);
            }
            if (separateInfoCardsCell != null) {
                separateInfoCardsCell.setChecked(NexusProfileConfig.isSeparateInfoCards());
            }
            if (hideGiftsOrbitCell != null) {
                hideGiftsOrbitCell.setChecked(NexusProfileConfig.isHideGiftsOrbit());
            }
            if (hideEmojiPatternCell != null) {
                hideEmojiPatternCell.setChecked(NexusProfileConfig.isHideEmojiPattern());
            }
            if (hideRatingBadgeCell != null) {
                hideRatingBadgeCell.setChecked(NexusProfileConfig.isHideRatingBadge());
            }
            if (hideMusicPillCell != null) {
                hideMusicPillCell.setChecked(NexusProfileConfig.isHideMusicPill());
            }
            if (mainMediaTabChips != null) {
                TLRPC.UserFull userFull = getMessagesController().getUserFull(getUserConfig().getClientUserId());
                int mainTab = (userFull != null && userFull.main_tab instanceof TLRPC.TL_profileTabGifts)
                        ? SharedMediaLayout.TAB_GIFTS
                        : SharedMediaLayout.TAB_STORIES;
                mainMediaTabChips.setSelectedValue(mainTab);
            }
            for (Map.Entry<NexusProfileConfig.BackdropMode, PresetCardRefs> entry : presetCards.entrySet()) {
                boolean selected = enabled && entry.getKey() == mode;
                PresetCardRefs refs = entry.getValue();
                refs.card.setSelectedPreset(selected);
                refs.badge.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
            }

            rebuildSavedPresetsList();
            updatePhotoCard();
            updateAccentButtonAndSwatches();
            updatePreviewOnly();
        } finally {
            updatingControls = false;
        }
    }

    private void rebuildSavedPresetsList() {
        if (savedPresetsListContainer == null) {
            return;
        }
        Context context = savedPresetsListContainer.getContext();
        savedPresetsListContainer.removeAllViews();
        List<NexusProfileConfig.SavedProfilePreset> presets = NexusProfileConfig.getSavedPresets();
        if (presets.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText(LocaleController.getString(R.string.NexusProfileSavedPresetsEmpty));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
            empty.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
            empty.setPadding(0, dp(2), 0, dp(2));
            savedPresetsListContainer.addView(empty);
            return;
        }
        for (int i = 0; i < presets.size(); i++) {
            final NexusProfileConfig.SavedProfilePreset preset = presets.get(i);
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(8), dp(6), dp(8));
            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setCornerRadius(dp(10));
            rowBg.setColor(Theme.getColor(Theme.key_windowBackgroundGray));
            row.setBackground(rowBg);
            row.setOnClickListener(v -> {
                if (NexusProfileConfig.applySavedPreset(preset.id)) {
                    syncControlsAndPreview();
                    showBulletin(R.raw.contact_check, LocaleController.getString(R.string.NexusProfilePresetApplied));
                }
            });

            View dot = new View(context);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(preset.accentColor);
            dotBg.setStroke(dp(1), 0x33000000);
            dot.setBackground(dotBg);
            row.addView(dot, LayoutHelper.createLinear(18, 18, 0, 0, 10, 0));

            LinearLayout col = new LinearLayout(context);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView nameView = new TextView(context);
            nameView.setText(preset.name);
            nameView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
            nameView.setTypeface(AndroidUtilities.bold());
            nameView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            nameView.setSingleLine(true);
            nameView.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(nameView);

            TextView subView = new TextView(context);
            subView.setText(getModeDisplayName(preset.backdropMode) + " · " + getCoverageLabel(preset.coverage));
            subView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11.5f);
            subView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
            subView.setSingleLine(true);
            subView.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(subView);
            row.addView(col, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

            ImageView deleteBtn = new ImageView(context);
            deleteBtn.setImageResource(R.drawable.msg_delete);
            deleteBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            deleteBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
            deleteBtn.setColorFilter(new PorterDuffColorFilter(
                    Theme.getColor(Theme.key_text_RedRegular), PorterDuff.Mode.SRC_IN));
            deleteBtn.setOnClickListener(v -> {
                if (NexusProfileConfig.deleteSavedPreset(preset.id)) {
                    rebuildSavedPresetsList();
                    showBulletin(R.raw.ic_delete, LocaleController.getString(R.string.NexusProfilePresetDeleted));
                }
            });
            row.addView(deleteBtn, LayoutHelper.createLinear(34, 34));

            savedPresetsListContainer.addView(row, LayoutHelper.createLinear(
                    LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, i == 0 ? 0 : 6, 0, 0));
        }
    }

    private void showSavePresetDialog(@NonNull Context context) {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(22), dp(8), dp(22), dp(4));

        EditTextBoldCursor input = new EditTextBoldCursor(context);
        input.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        input.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        input.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, getResourceProvider()));
        input.setCursorColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        input.setCursorSize(dp(20));
        input.setCursorWidth(1.5f);
        input.setHint(LocaleController.getString(R.string.NexusProfileSavePresetHint));
        input.setSingleLine(true);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(40)});
        input.setText(getModeDisplayName(NexusProfileConfig.getBackdropMode()));
        input.setSelection(input.length());
        wrap.addView(input, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.NexusProfileSavePreset));
        builder.setView(wrap);
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.Save), (d, w) -> {
            String raw = input.getText() == null ? "" : input.getText().toString();
            NexusProfileConfig.saveCurrentAsPreset(raw);
            rebuildSavedPresetsList();
            showBulletin(R.raw.contact_check, LocaleController.getString(R.string.NexusProfilePresetSaved));
        });
        showDialog(builder.create());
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
            usePhotoBtn.setVisibility(View.GONE);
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
        if (loadingCropSource) {
            return;
        }
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        loadingCropSource = true;
        final Context appContext = activity.getApplicationContext();
        final int gen = asyncGeneration;
        Utilities.globalQueue.postRunnable(() -> {
            Bitmap source = NexusProfileConfig.decodeSourceBitmap(appContext, path, uri);
            AndroidUtilities.runOnUIThread(() -> {
                loadingCropSource = false;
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
        if (loadingCropSource) {
            return;
        }
        loadingCropSource = true;
        final int gen = asyncGeneration;
        Utilities.globalQueue.postRunnable(() -> {
            Bitmap source = NexusProfileConfig.loadCustomBackdropSourceBitmap();
            AndroidUtilities.runOnUIThread(() -> {
                loadingCropSource = false;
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
            if (photoThumbView != null) {
                photoThumbView.setImageDrawable(null);
            }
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
                int color = Color.rgb(rgb[0], rgb[1], rgb[2]);
                swatchBg.setColor(color);
                sliders[ch].valueText.setText(String.valueOf(val));
                syncing[0] = true;
                try {
                    hexInput.setText(String.format(Locale.US, "#%02X%02X%02X", rgb[0], rgb[1], rgb[2]));
                    hexInput.setSelection(hexInput.length());
                } finally {
                    syncing[0] = false;
                }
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

    private TextView createSubLabel(@NonNull Context context, @NonNull String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        return tv;
    }

    @NonNull
    private static String getCoverageLabel(@NonNull NexusProfileConfig.BackdropCoverage coverage) {
        switch (coverage) {
            case FULL_PROFILE:
                return LocaleController.getString(R.string.NexusProfileCoverageFullProfile);
            case HEADER_PLUS_BLUR_BODY:
                return LocaleController.getString(R.string.NexusProfileCoverageHeaderPlusBlur);
            case HEADER_ONLY:
            default:
                return LocaleController.getString(R.string.NexusProfileCoverageHeaderOnly);
        }
    }

    @NonNull
    private static String getActionSlotTitle(@NonNull String key) {
        switch (key) {
            case NexusProfileConfig.ACTION_SET_PHOTO:
                return LocaleController.getString(R.string.NexusProfilePreviewActionPhoto);
            case NexusProfileConfig.ACTION_EDIT_INFO:
                return LocaleController.getString(R.string.NexusProfileActionEditInfo);
            case NexusProfileConfig.ACTION_SETTINGS:
                return LocaleController.getString(R.string.NexusProfilePreviewActionSettings);
            case NexusProfileConfig.ACTION_EDIT_USERNAME:
                return LocaleController.getString(R.string.NexusProfileActionEditUsername);
            case NexusProfileConfig.ACTION_STORY:
                return LocaleController.getString(R.string.NexusProfileActionStory);
            case NexusProfileConfig.ACTION_SHARE:
                return LocaleController.getString(R.string.NexusProfileActionShare);
            case NexusProfileConfig.ACTION_NEXUS_STUDIO:
                return LocaleController.getString(R.string.NexusProfileActionStudio);
            default:
                return key;
        }
    }

    @NonNull
    private static String getBlockSlotTitle(@NonNull String key) {
        switch (key) {
            case NexusProfileConfig.BLOCK_CHANNEL:
                return LocaleController.getString(R.string.NexusProfileBlockChannel);
            case NexusProfileConfig.BLOCK_INFO:
                return LocaleController.getString(R.string.NexusProfileBlockInfo);
            case NexusProfileConfig.BLOCK_LINKED_COMMUNITY:
                return LocaleController.getString(R.string.NexusProfileBlockLinkedCommunity);
            default:
                return key;
        }
    }

    @NonNull
    private static String getInfoRowTitle(@NonNull String key) {
        switch (key) {
            case NexusProfileConfig.INFO_PHONE:
                return LocaleController.getString(R.string.NexusProfileInfoPhone);
            case NexusProfileConfig.INFO_BIO:
                return LocaleController.getString(R.string.NexusProfileInfoBio);
            case NexusProfileConfig.INFO_USERNAME:
                return LocaleController.getString(R.string.NexusProfileInfoUsername);
            case NexusProfileConfig.INFO_BIRTHDAY:
                return LocaleController.getString(R.string.NexusProfileInfoBirthday);
            case NexusProfileConfig.INFO_BUSINESS:
                return LocaleController.getString(R.string.NexusProfileInfoBusiness);
            default:
                return key;
        }
    }

    private static final class SlotItem {
        final String key;
        final String label;
        boolean checked;

        SlotItem(String key, String label, boolean checked) {
            this.key = key;
            this.label = label;
            this.checked = checked;
        }
    }

    /**
     * Compact horizontal row of equal-width selectable pill chips.
     */
    private static final class SegmentedChipGroup<T> extends LinearLayout {
        interface OnSelectListener<T> {
            void onSelect(@NonNull T value);
        }

        private final List<T> values = new ArrayList<>();
        private final List<TextView> chips = new ArrayList<>();
        @Nullable
        private T selectedValue;
        @Nullable
        private OnSelectListener<T> listener;

        SegmentedChipGroup(@NonNull Context context) {
            super(context);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
        }

        void setOnSelectListener(@Nullable OnSelectListener<T> listener) {
            this.listener = listener;
        }

        void addOption(@NonNull T value, @NonNull String label) {
            final int idx = values.size();
            values.add(value);
            TextView tv = new TextView(getContext());
            tv.setText(label);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setPadding(dp(6), dp(6), dp(6), dp(6));
            tv.setOnClickListener(v -> {
                setSelectedValue(value);
                if (listener != null) {
                    listener.onSelect(value);
                }
            });
            chips.add(tv);
            addView(tv, LayoutHelper.createLinear(0, 32, 1f, idx == 0 ? 0 : 4, 0, 0, 0));
            refreshStyles();
        }

        void setSelectedValue(@Nullable T value) {
            this.selectedValue = value;
            refreshStyles();
        }

        private void refreshStyles() {
            int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
            int idleBg = Theme.getColor(Theme.key_windowBackgroundGray);
            int idleText = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
            for (int i = 0; i < chips.size(); i++) {
                boolean active = values.get(i).equals(selectedValue);
                TextView tv = chips.get(i);
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(dp(9));
                bg.setColor(active ? ColorUtils.setAlphaComponent(accent, 34) : idleBg);
                if (active) {
                    bg.setStroke(dp(1.2f), accent);
                }
                tv.setBackground(bg);
                tv.setTextColor(active ? accent : idleText);
                tv.setTypeface(active ? AndroidUtilities.bold() : NexusFontManager.getRegularTypeface());
            }
        }
    }

    /**
     * Non-scrolling RecyclerView paired with ItemTouchHelper for smooth vertical drag reordering inside ScrollView.
     */
    private static final class ReorderableSlotList extends RecyclerView {
        interface Listener {
            void onOrderChanged(@NonNull List<String> newOrder);
            void onToggleChanged(@NonNull String key, boolean checked);
        }

        private static final int ROW_HEIGHT_DP = 44;

        private final boolean showToggle;
        private final Listener listener;
        private final List<SlotItem> items = new ArrayList<>();
        private final SlotAdapter adapter;
        private final ItemTouchHelper touchHelper;

        ReorderableSlotList(@NonNull Context context, boolean showToggle, @NonNull Listener listener) {
            super(context);
            this.showToggle = showToggle;
            this.listener = listener;
            setLayoutManager(new LinearLayoutManager(context));
            setNestedScrollingEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            setItemAnimator(null);
            adapter = new SlotAdapter();
            setAdapter(adapter);

            touchHelper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                    ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
                private boolean moved;

                @Override
                public boolean isLongPressDragEnabled() {
                    return false;
                }

                @Override
                public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull ViewHolder source, @NonNull ViewHolder target) {
                    int from = source.getAdapterPosition();
                    int to = target.getAdapterPosition();
                    if (from == NO_POSITION || to == NO_POSITION || from == to) {
                        return false;
                    }
                    Collections.swap(items, from, to);
                    adapter.notifyItemMoved(from, to);
                    moved = true;
                    return true;
                }

                @Override
                public void onSwiped(@NonNull ViewHolder viewHolder, int direction) {
                }

                @Override
                public void onSelectedChanged(@Nullable ViewHolder viewHolder, int actionState) {
                    super.onSelectedChanged(viewHolder, actionState);
                    if (viewHolder != null && actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                        moved = false;
                        viewHolder.itemView.setAlpha(0.86f);
                        viewHolder.itemView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
                    }
                }

                @Override
                public void clearView(@NonNull RecyclerView recyclerView, @NonNull ViewHolder viewHolder) {
                    super.clearView(recyclerView, viewHolder);
                    viewHolder.itemView.setAlpha(1f);
                    viewHolder.itemView.setBackgroundColor(Color.TRANSPARENT);
                    if (moved) {
                        moved = false;
                        List<String> newOrder = new ArrayList<>(items.size());
                        for (SlotItem item : items) {
                            newOrder.add(item.key);
                        }
                        listener.onOrderChanged(newOrder);
                    }
                }
            });
            touchHelper.attachToRecyclerView(this);
        }

        void setItems(@NonNull List<SlotItem> newItems) {
            items.clear();
            items.addAll(newItems);
            ViewGroup.LayoutParams lp = getLayoutParams();
            int targetH = dp(ROW_HEIGHT_DP) * items.size();
            if (lp != null && lp.height != targetH) {
                lp.height = targetH;
                setLayoutParams(lp);
            }
            adapter.notifyDataSetChanged();
        }

        private final class SlotAdapter extends Adapter<SlotVH> {
            @NonNull
            @Override
            public SlotVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                Context ctx = parent.getContext();
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setLayoutParams(new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP)));

                SlotToggleView toggle = new SlotToggleView(ctx);
                toggle.setVisibility(showToggle ? View.VISIBLE : View.GONE);
                row.addView(toggle, LayoutHelper.createLinear(24, 24, 0, 0, 10, 0));

                TextView label = new TextView(ctx);
                label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
                label.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
                label.setSingleLine(true);
                label.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(label, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

                DragHandleView handle = new DragHandleView(ctx);
                row.addView(handle, LayoutHelper.createLinear(36, ROW_HEIGHT_DP));

                return new SlotVH(row, toggle, label, handle);
            }

            @Override
            public void onBindViewHolder(@NonNull SlotVH holder, int position) {
                final SlotItem item = items.get(position);
                holder.label.setText(item.label);
                holder.toggle.setChecked(item.checked);
                if (showToggle) {
                    holder.itemView.setOnClickListener(v -> {
                        item.checked = !item.checked;
                        holder.toggle.setChecked(item.checked);
                        listener.onToggleChanged(item.key, item.checked);
                    });
                } else {
                    holder.itemView.setOnClickListener(null);
                }
                holder.handle.setOnTouchListener((v, event) -> {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        ViewParent p = v.getParent();
                        while (p != null) {
                            p.requestDisallowInterceptTouchEvent(true);
                            p = p.getParent();
                        }
                        touchHelper.startDrag(holder);
                    }
                    return false;
                });
            }

            @Override
            public int getItemCount() {
                return items.size();
            }
        }

        private static final class SlotVH extends ViewHolder {
            final SlotToggleView toggle;
            final TextView label;
            final DragHandleView handle;

            SlotVH(@NonNull View itemView, @NonNull SlotToggleView toggle, @NonNull TextView label, @NonNull DragHandleView handle) {
                super(itemView);
                this.toggle = toggle;
                this.label = label;
                this.handle = handle;
            }
        }

        private static final class SlotToggleView extends View {
            private boolean checked;
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint checkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

            SlotToggleView(@NonNull Context context) {
                super(context);
                checkPaint.setColor(Color.WHITE);
                checkPaint.setStyle(Paint.Style.STROKE);
                checkPaint.setStrokeWidth(dpf2(2f));
                checkPaint.setStrokeCap(Paint.Cap.ROUND);
                checkPaint.setStrokeJoin(Paint.Join.ROUND);
            }

            void setChecked(boolean checked) {
                if (this.checked != checked) {
                    this.checked = checked;
                    invalidate();
                }
            }

            @Override
            protected void onDraw(@NonNull Canvas canvas) {
                float cx = getWidth() * 0.5f;
                float cy = getHeight() * 0.5f;
                float r = dp(10);
                if (checked) {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton));
                    canvas.drawCircle(cx, cy, r, paint);
                    canvas.drawLine(cx - dp(4), cy + dp(0.5f), cx - dp(1), cy + dp(3.5f), checkPaint);
                    canvas.drawLine(cx - dp(1), cy + dp(3.5f), cx + dp(4.5f), cy - dp(3), checkPaint);
                } else {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(dpf2(1.5f));
                    paint.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon));
                    canvas.drawCircle(cx, cy, r - dpf2(0.75f), paint);
                }
            }
        }

        private static final class DragHandleView extends View {
            private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

            DragHandleView(@NonNull Context context) {
                super(context);
                barPaint.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon));
                barPaint.setStrokeWidth(dpf2(1.8f));
                barPaint.setStrokeCap(Paint.Cap.ROUND);
            }

            @Override
            protected void onDraw(@NonNull Canvas canvas) {
                float cx = getWidth() * 0.5f;
                float cy = getHeight() * 0.5f;
                float hw = dp(7.5f);
                float gap = dp(4.5f);
                canvas.drawLine(cx - hw, cy - gap, cx + hw, cy - gap, barPaint);
                canvas.drawLine(cx - hw, cy, cx + hw, cy, barPaint);
                canvas.drawLine(cx - hw, cy + gap, cx + hw, cy + gap, barPaint);
            }
        }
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
     * Live Profile Preview card reflecting two-zone backdrop, frosted glass cards, header height/alignment,
     * avatar shape, and ordered action buttons with zero per-frame allocations.
     */
    private final class ProfilePreviewCard extends FrameLayout {

        private static final int MAX_PREVIEW_ACTIONS = 4;

        private final ProfileBackdrop previewBackdrop = new ProfileBackdrop();
        private final BackupImageView avatarView;
        private final TextView nameView;
        private final TextView statusView;

        private final RectF[] buttonRects = new RectF[]{new RectF(), new RectF(), new RectF(), new RectF()};
        private final RectF bioRect = new RectF();
        private final List<String> previewSlots = new ArrayList<>();
        private final Map<String, Drawable> actionIconMap = new HashMap<>();
        private final String[] ellipsizedActionLabels = new String[]{"", "", "", ""};
        private float cachedBtnLabelWidth = -1f;
        private int cachedActionCount = -1;

        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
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
        private boolean fullScreenActive;

        ProfilePreviewCard(@NonNull Context context) {
            super(context);
            setWillNotDraw(false);
            setClipChildren(false);
            setClipToPadding(false);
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
            addView(avatarView, LayoutHelper.createFrame(52, 52, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, 18, 0, 0));

            nameView = new TextView(context);
            nameView.setText(user != null ? UserObject.getUserName(user) : LocaleController.getString(R.string.NexusProfilePreviewDefaultName));
            nameView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15.5f);
            nameView.setTypeface(AndroidUtilities.bold());
            nameView.setSingleLine(true);
            nameView.setEllipsize(TextUtils.TruncateAt.END);
            nameView.setGravity(Gravity.CENTER_HORIZONTAL);
            addView(nameView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 16, 74, 16, 0));

            statusView = new TextView(context);
            String username = user != null ? UserObject.getPublicUsername(user) : null;
            statusView.setText(!TextUtils.isEmpty(username) ? "@" + username : LocaleController.getString(R.string.NexusProfilePreviewOnline));
            statusView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            statusView.setSingleLine(true);
            statusView.setGravity(Gravity.CENTER_HORIZONTAL);
            addView(statusView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 16, 94, 16, 0));

            putActionIcon(context, NexusProfileConfig.ACTION_SET_PHOTO, R.drawable.msg_addphoto);
            putActionIcon(context, NexusProfileConfig.ACTION_EDIT_INFO, R.drawable.msg_edit);
            putActionIcon(context, NexusProfileConfig.ACTION_SETTINGS, R.drawable.msg_settings);
            putActionIcon(context, NexusProfileConfig.ACTION_EDIT_USERNAME, R.drawable.msg_edit);
            putActionIcon(context, NexusProfileConfig.ACTION_STORY, R.drawable.filled_profile_story);
            putActionIcon(context, NexusProfileConfig.ACTION_SHARE, R.drawable.msg_share);
            putActionIcon(context, NexusProfileConfig.ACTION_NEXUS_STUDIO, R.drawable.msg_palette);

            textPaint.setTextSize(dp(11f));
            textPaint.setTypeface(AndroidUtilities.bold());
            textPaint.setTextAlign(Paint.Align.CENTER);

            bioTextPaint.setTextSize(dp(12f));
        }

        private void putActionIcon(@NonNull Context context, @NonNull String key, int resId) {
            Drawable d = ContextCompat.getDrawable(context, resId);
            if (d != null) {
                actionIconMap.put(key, d.mutate());
            }
        }

        private int getPreviewHeaderHeightPx() {
            NexusProfileConfig.HeaderHeightStyle style = NexusProfileConfig.getHeaderHeightStyle();
            if (style == NexusProfileConfig.HeaderHeightStyle.COMPACT) {
                return dp(158);
            } else if (style == NexusProfileConfig.HeaderHeightStyle.HERO) {
                return dp(194);
            }
            return dp(176);
        }

        private int getAvatarRadiusDp() {
            NexusProfileConfig.AvatarShape shape = NexusProfileConfig.getAvatarShape();
            if (shape == NexusProfileConfig.AvatarShape.SQUIRCLE) {
                return 17;
            } else if (shape == NexusProfileConfig.AvatarShape.ROUNDED_SQUARE) {
                return 10;
            }
            return 26;
        }

        private void applyHeaderLayoutParams() {
            NexusProfileConfig.HeaderHeightStyle heightStyle = NexusProfileConfig.getHeaderHeightStyle();
            NexusProfileConfig.HeaderAlignment alignment = NexusProfileConfig.getHeaderAlignment();
            int avatarTopDp = heightStyle == NexusProfileConfig.HeaderHeightStyle.COMPACT ? 8
                    : (heightStyle == NexusProfileConfig.HeaderHeightStyle.HERO ? 20 : 12);
            int nameTopDp = avatarTopDp + (heightStyle == NexusProfileConfig.HeaderHeightStyle.COMPACT ? 53 : 56);
            int statusTopDp = nameTopDp + 19;

            int avatarGravity = Gravity.TOP | (alignment == NexusProfileConfig.HeaderAlignment.LEFT
                    ? Gravity.LEFT
                    : (alignment == NexusProfileConfig.HeaderAlignment.RIGHT ? Gravity.RIGHT : Gravity.CENTER_HORIZONTAL));
            FrameLayout.LayoutParams avLp = (FrameLayout.LayoutParams) avatarView.getLayoutParams();
            avLp.gravity = avatarGravity;
            avLp.leftMargin = alignment == NexusProfileConfig.HeaderAlignment.LEFT ? dp(16) : 0;
            avLp.rightMargin = alignment == NexusProfileConfig.HeaderAlignment.RIGHT ? dp(16) : 0;
            avLp.topMargin = dp(avatarTopDp);
            avatarView.setLayoutParams(avLp);
            avatarView.setRoundRadius(dp(getAvatarRadiusDp()));
            avatarView.invalidate();

            int textGravity = alignment == NexusProfileConfig.HeaderAlignment.LEFT
                    ? Gravity.LEFT
                    : (alignment == NexusProfileConfig.HeaderAlignment.RIGHT ? Gravity.RIGHT : Gravity.CENTER_HORIZONTAL);
            nameView.setGravity(textGravity);
            statusView.setGravity(textGravity);

            FrameLayout.LayoutParams nameLp = (FrameLayout.LayoutParams) nameView.getLayoutParams();
            nameLp.topMargin = dp(nameTopDp);
            nameView.setLayoutParams(nameLp);

            FrameLayout.LayoutParams statusLp = (FrameLayout.LayoutParams) statusView.getLayoutParams();
            statusLp.topMargin = dp(statusTopDp);
            statusView.setLayoutParams(statusLp);
        }

        void release() {
            previewBackdrop.release();
        }

        void refreshFromConfig(@Nullable Bitmap customSource) {
            this.lastCustomSource = customSource;
            this.customEnabled = NexusProfileConfig.isCustomBackdropEnabled();
            this.fullScreenActive = NexusProfileConfig.isFullScreenBackdropActive();
            this.palette = NexusProfileConfig.getCachedPalette();

            previewSlots.clear();
            List<String> enabled = NexusProfileConfig.getEnabledActionSlots();
            int limit = Math.min(MAX_PREVIEW_ACTIONS, enabled.size());
            for (int i = 0; i < limit; i++) {
                previewSlots.add(enabled.get(i));
            }
            cachedBtnLabelWidth = -1f;
            cachedActionCount = -1;

            applyHeaderLayoutParams();
            applyHeaderTextColors();
            updateBackdropBitmap();
            invalidate();
        }

        private void applyHeaderTextColors() {
            NexusPaletteExtractor.ZoneLightness zones = previewBackdrop.getZoneLightness();
            boolean headerLight = zones != null ? zones.headerTextLight : NexusProfileConfig.isEffectiveLightBackdrop();
            int titleColor = customEnabled
                    ? (headerLight ? NexusPaletteExtractor.TEXT_DARK : NexusPaletteExtractor.TEXT_LIGHT)
                    : Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
            int subColor = customEnabled
                    ? (headerLight ? NexusPaletteExtractor.TEXT_DARK_SUB : NexusPaletteExtractor.TEXT_LIGHT_SUB)
                    : Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2);
            nameView.setTextColor(titleColor);
            statusView.setTextColor(subColor);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            cachedBioWidth = -1f;
            cachedBtnLabelWidth = -1f;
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
            int headerHeight = Math.min(h, getPreviewHeaderHeightPx());
            NexusProfileConfig.BackdropCoverage coverage = NexusProfileConfig.getBackdropCoverage();
            int renderHeight = coverage != NexusProfileConfig.BackdropCoverage.HEADER_ONLY ? h : headerHeight;
            NexusProfileConfig.BackdropMode mode = NexusProfileConfig.getBackdropMode();
            int blur = NexusProfileConfig.getBlurRadius();
            int dim = NexusProfileConfig.getDimAlpha();
            int bodyBlur = NexusProfileConfig.getBodyBlurRadius();
            int bodyDim = NexusProfileConfig.getBodyDimAlpha();
            int glass = NexusProfileConfig.getLiquidGlassStrength();
            int cardOpacity = NexusProfileConfig.getCardOpacityPercent();
            NexusProfileConfig.CardGlassTone cardTone = NexusProfileConfig.getCardGlassTone();
            @ColorInt int primary = NexusProfileConfig.getPrimaryColor();
            @ColorInt int secondary = NexusProfileConfig.getSecondaryColor();
            @ColorInt int accent = NexusProfileConfig.getAccentColor();
            boolean adaptive = NexusProfileConfig.isAdaptiveButtonsEnabled();
            boolean effectiveLight = NexusProfileConfig.isEffectiveLightBackdrop();
            long version = NexusProfileConfig.getConfigVersion();
            Runnable onReady = () -> {
                applyHeaderTextColors();
                invalidate();
            };

            if (mode == NexusProfileConfig.BackdropMode.CUSTOM_IMAGE) {
                if (lastCustomSource != null && !lastCustomSource.isRecycled()) {
                    previewBackdrop.setCustomImageV2(
                            lastCustomSource, w, renderHeight, headerHeight, coverage,
                            blur, dim, bodyBlur, bodyDim,
                            glass, cardOpacity, cardTone,
                            primary, secondary, accent, adaptive, effectiveLight, version, onReady);
                }
                return;
            }
            NexusProfileConfig.BackdropMode effectiveMode = mode.isPreset()
                    ? mode
                    : NexusProfileConfig.BackdropMode.PRESET_AURORA;
            previewBackdrop.setNexusPresetV2(
                    effectiveMode, w, renderHeight, headerHeight, coverage,
                    blur, dim, bodyBlur, bodyDim,
                    glass, cardOpacity, cardTone,
                    primary, secondary, accent, adaptive, effectiveLight, version, onReady);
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
            float headerHeight = Math.min(h, getPreviewHeaderHeightPx());
            boolean hasReadyBackdrop = customEnabled && previewBackdrop.isReady();
            NexusPaletteExtractor.ZoneLightness zones = hasReadyBackdrop ? previewBackdrop.getZoneLightness() : null;

            // 1. Background (full-screen two-zone backdrop or Telegram gray)
            fallbackBgPaint.setColor(themeGray);
            canvas.drawRect(0, 0, w, h, fallbackBgPaint);

            if (hasReadyBackdrop && fullScreenActive) {
                previewBackdrop.draw(canvas, 1f);
            } else if (hasReadyBackdrop) {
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

            // 2. Action buttons inside header
            float sidePad = dp(12);
            float gap = dp(8);
            NexusProfileConfig.ActionButtonStyle actStyle = NexusProfileConfig.getActionButtonStyle();
            int count = actStyle == NexusProfileConfig.ActionButtonStyle.HIDDEN ? 0 : previewSlots.size();
            if (count > 0) {
                boolean iconsOnly = actStyle == NexusProfileConfig.ActionButtonStyle.ICONS_ONLY;
                NexusProfileConfig.ActionButtonHeight actHeight = NexusProfileConfig.getActionButtonHeight();
                float btnHeight = actHeight == NexusProfileConfig.ActionButtonHeight.COMPACT ? dp(36)
                        : (actHeight == NexusProfileConfig.ActionButtonHeight.TALL ? dp(50) : dp(44));
                float btnTop = headerHeight - btnHeight - dp(10);
                float btnWidth = (w - sidePad * 2f - gap * (count - 1)) / count;
                float btnRadius = dp(NexusProfileConfig.getActionButtonRadiusDp());

                float availLabelW = Math.max(dp(14), btnWidth - dp(8));
                if (!iconsOnly && (Math.abs(availLabelW - cachedBtnLabelWidth) > 0.5f || cachedActionCount != count)) {
                    cachedBtnLabelWidth = availLabelW;
                    cachedActionCount = count;
                    for (int i = 0; i < count; i++) {
                        ellipsizedActionLabels[i] = TextUtils.ellipsize(
                                getActionSlotTitle(previewSlots.get(i)), textPaint, availLabelW, TextUtils.TruncateAt.END).toString();
                    }
                }

                boolean actionsLight = zones != null ? zones.actionsLight : NexusProfileConfig.isEffectiveLightBackdrop();
                int iconAndTextColor = customEnabled
                        ? (actionsLight ? NexusPaletteExtractor.TEXT_DARK : NexusPaletteExtractor.TEXT_LIGHT)
                        : Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
                textPaint.setColor(iconAndTextColor);
                if (cachedIconFilter == null || cachedIconColor != iconAndTextColor) {
                    cachedIconColor = iconAndTextColor;
                    cachedIconFilter = new PorterDuffColorFilter(iconAndTextColor, PorterDuff.Mode.SRC_IN);
                }

                for (int i = 0; i < count; i++) {
                    float left = sidePad + i * (btnWidth + gap);
                    buttonRects[i].set(left, btnTop, left + btnWidth, btnTop + btnHeight);
                    if (hasReadyBackdrop) {
                        previewBackdrop.drawButtonSection(canvas, buttonRects[i], btnRadius, btnRadius, 1f, 0f, 0f);
                    } else {
                        fallbackCardPaint.setColor(themeGray);
                        canvas.drawRoundRect(buttonRects[i], btnRadius, btnRadius, fallbackCardPaint);
                    }

                    canvas.save();
                    canvas.clipRect(buttonRects[i]);
                    Drawable icon = actionIconMap.get(previewSlots.get(i));
                    if (icon != null) {
                        int iconSize = dp(18);
                        int cx = Math.round(buttonRects[i].centerX());
                        int top = iconsOnly
                                ? Math.round(buttonRects[i].centerY() - iconSize * 0.5f)
                                : Math.round(buttonRects[i].top + Math.max(dp(4), (btnHeight - iconSize - dp(15)) * 0.5f));
                        icon.setColorFilter(cachedIconFilter);
                        icon.setBounds(cx - iconSize / 2, top, cx + iconSize / 2, top + iconSize);
                        icon.draw(canvas);
                    }
                    if (!iconsOnly) {
                        canvas.drawText(ellipsizedActionLabels[i], buttonRects[i].centerX(), buttonRects[i].bottom - dp(6), textPaint);
                    }
                    canvas.restore();
                }
            }

            // 3. Mini "Bio / About" card: frosted glass card in full-screen mode, active theme card otherwise
            float bioTop = headerHeight + dp(8);
            bioRect.set(sidePad, bioTop, w - sidePad, Math.max(bioTop + dp(44), h - dp(8)));
            float bioRadius = dp(fullScreenActive ? NexusProfileConfig.getCardCornerRadiusDp() : 14);
            if (hasReadyBackdrop && fullScreenActive) {
                previewBackdrop.drawSection(canvas, bioRect, bioRadius, bioRadius, 1f, 0f, 0f);
            } else {
                fallbackCardPaint.setColor(themeCard);
                canvas.drawRoundRect(bioRect, bioRadius, bioRadius, fallbackCardPaint);
            }

            int bioTitleColor;
            int bioBodyColor;
            if (hasReadyBackdrop && fullScreenActive) {
                boolean cardLight = zones != null ? zones.cardSurfaceLight : NexusProfileConfig.isEffectiveLightBackdrop();
                bioTitleColor = NexusPaletteExtractor.adaptAccentForSurface(NexusProfileConfig.getAccentColor(), cardLight);
                bioBodyColor = cardLight ? NexusPaletteExtractor.TEXT_DARK : NexusPaletteExtractor.TEXT_LIGHT;
            } else {
                bioTitleColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader);
                bioBodyColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
            }

            bioTextPaint.setTextAlign(Paint.Align.LEFT);
            bioTextPaint.setTypeface(AndroidUtilities.bold());
            bioTextPaint.setTextSize(dp(11.5f));
            bioTextPaint.setColor(bioTitleColor);
            canvas.drawText(LocaleController.getString(R.string.NexusProfilePreviewAboutTitle),
                    bioRect.left + dp(12), bioRect.top + dp(19), bioTextPaint);

            bioTextPaint.setTypeface(null);
            bioTextPaint.setTextSize(dp(12f));
            bioTextPaint.setColor(bioBodyColor);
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
