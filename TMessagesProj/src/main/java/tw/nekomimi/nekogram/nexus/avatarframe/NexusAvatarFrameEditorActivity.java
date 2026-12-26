package tw.nekomimi.nekogram.nexus.avatarframe;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.SeekBarView;

import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import tw.nekomimi.nekogram.nexus.fonts.NexusFontManager;

/**
 * Redesigned studio for Nexus Avatar Frames:
 * - Pinned 3-size live avatar preview stage (86dp profile, 46dp chat list, 30dp mini) with dark/light toggle.
 * - 2 scroll-preserving tabs: Presets (2-column gallery + saved presets) and Editor (colors, ring, layers).
 * - In-place control updates (zero view destruction / scroll jumps) and native Telegram controls.
 */
public class NexusAvatarFrameEditorActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int MENU_RESET = 1;
    private static final int REQ_PICK_FRAME_IMAGE = 7101;

    private static final int TAB_PRESETS = 0;
    private static final int TAB_EDITOR = 1;

    private static final String[] BUILT_IN_PRESETS = new String[]{
            NexusAvatarFrameStyle.PRESET_NONE,
            NexusAvatarFrameStyle.PRESET_NEON_RING,
            NexusAvatarFrameStyle.PRESET_WINTER_FROST,
            NexusAvatarFrameStyle.PRESET_CAT_EARS,
            NexusAvatarFrameStyle.PRESET_CAPYBARA_CROWN,
            NexusAvatarFrameStyle.PRESET_SAKURA_WREATH,
            NexusAvatarFrameStyle.PRESET_CYBER_ORBIT,
            NexusAvatarFrameStyle.PRESET_LIQUID_GLASS,
            NexusAvatarFrameStyle.PRESET_DEVIL_HORNS,
            NexusAvatarFrameStyle.PRESET_ANGEL_HALO,
            NexusAvatarFrameStyle.PRESET_PIXEL_BLOCK,
            NexusAvatarFrameStyle.PRESET_FOX_EARS,
            NexusAvatarFrameStyle.PRESET_DRAGON_FLAME,
            NexusAvatarFrameStyle.PRESET_GALAXY_MOON,
            NexusAvatarFrameStyle.PRESET_THUNDER_AURA,
            NexusAvatarFrameStyle.PRESET_RIBBON_BOW,
            NexusAvatarFrameStyle.PRESET_ROYAL_DIAMOND,
            NexusAvatarFrameStyle.PRESET_PHOENIX_WINGS,
            NexusAvatarFrameStyle.PRESET_BUTTERFLIES,
            NexusAvatarFrameStyle.PRESET_AURORA_WAVES,
            NexusAvatarFrameStyle.PRESET_LAUREL_WREATH
    };

    private static final int[] COLOR_PALETTE = new int[]{
            0xFF00E5FF, 0xFF38BDF8, 0xFF5B6CFF, 0xFF9C27FF,
            0xFFFF4081, 0xFFFF80AB, 0xFFFFC857, 0xFFFF9E44,
            0xFF34D399, 0xFF00F5D4, 0xFFE2E8F0, 0xFFFFFFFF
    };

    private boolean frameEnabled;
    private NexusAvatarFrameStyle editingStyle;
    private boolean updatingControls;
    private int doodleLoadGeneration;
    private int asyncGeneration;
    private boolean darkPreviewBackdrop = true;

    // Preview stage
    private PreviewStageBackground previewStageBg;
    private TextView previewBackdropBtn;
    private AvatarFramePreviewView largePreview;
    private AvatarFramePreviewView mediumPreview;
    private AvatarFramePreviewView miniPreview;
    private TextView largeLabel;
    private TextView mediumLabel;
    private TextView miniLabel;

    // Tabs
    private final TextView[] tabButtons = new TextView[2];
    private final ScrollView[] tabScrolls = new ScrollView[2];

    // Presets tab
    private TextCheckCell enableCheckCell;
    private final Map<String, PresetCardRefs> presetCards = new HashMap<>();
    private LinearLayout savedPresetsContainer;
    private TextView savedPresetsEmpty;

    // Editor tab
    private ColorRowHolder primaryColorRow;
    private ColorRowHolder secondaryColorRow;
    private SliderRowHolder strokeSlider;
    private SliderRowHolder glowSlider;
    private SliderRowHolder angleSlider;
    private SliderRowHolder alphaSlider;
    private TextView removeImageBtn;
    private LinearLayout imageControlsContainer;
    private SliderRowHolder imageScaleSlider;
    private SliderRowHolder imageRotationSlider;
    private SliderRowHolder imageAlphaSlider;
    private SliderRowHolder imageOffsetXSlider;
    private SliderRowHolder imageOffsetYSlider;
    private TextView removeDoodleBtn;

    private static final class PresetCardRefs {
        final GradientDrawable bg;
        final PresetThumbnailView thumb;
        final TextView badge;
        final TextView title;

        PresetCardRefs(GradientDrawable bg, PresetThumbnailView thumb, TextView badge, TextView title) {
            this.bg = bg;
            this.thumb = thumb;
            this.badge = badge;
            this.title = title;
        }
    }

    private static final class ColorRowHolder {
        final View root;
        final GradientDrawable[] swatchDrawables;

        ColorRowHolder(View root, GradientDrawable[] swatchDrawables) {
            this.root = root;
            this.swatchDrawables = swatchDrawables;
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

    private interface IntSupplier {
        int get();
    }

    private interface SliderConsumer {
        void onChange(int value, boolean stop);
    }

    private interface ValueFormatter {
        String format(int value);
    }

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.updateInterfaces);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        asyncGeneration++;
        doodleLoadGeneration++;
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.updateInterfaces);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.updateInterfaces && args.length > 0 && args[0] instanceof Integer) {
            int mask = (Integer) args[0];
            if ((mask & MessagesController.UPDATE_MASK_AVATAR) != 0) {
                invalidatePreviews();
            }
        }
    }

    @Override
    public View createView(Context context) {
        frameEnabled = NexusAvatarFrameConfig.isEnabled();
        editingStyle = NexusAvatarFrameConfig.getActiveStyle();

        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(LocaleController.getString(R.string.NexusAvatarFrameTitle));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_RESET) {
                    confirmReset(context);
                }
            }
        });
        ActionBarMenu menu = actionBar.createMenu();
        menu.addItem(MENU_RESET, R.drawable.msg_reset);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));

        // 1. Pinned 3-Size Live Preview Stage
        root.addView(buildPreviewStage(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 218));

        // 2. Clean 2-Tab Bar
        root.addView(buildTabBar(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 46));

        // 3. Scroll-preserving Tab Content Container
        FrameLayout tabContainer = new FrameLayout(context);
        tabScrolls[TAB_PRESETS] = wrapInScroll(context, buildPresetsTab(context));
        tabScrolls[TAB_EDITOR] = wrapInScroll(context, buildEditorTab(context));
        for (int i = 0; i < 2; i++) {
            tabContainer.addView(tabScrolls[i], LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        }
        root.addView(tabContainer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));

        selectTab(TAB_PRESETS);
        rebuildSavedPresetsList(context);
        syncUiFromState();

        fragmentView = root;
        return fragmentView;
    }

    private boolean isUiAlive(int gen) {
        return gen == asyncGeneration && !isFinished && fragmentView != null && getParentActivity() != null;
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

    private void persistAndBroadcast() {
        NexusAvatarFrameConfig.setEnabled(frameEnabled);
        NexusAvatarFrameConfig.setActiveStyle(editingStyle);
        broadcastAvatarUpdate();
        invalidatePreviews();
    }

    private static void broadcastAvatarUpdate() {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            try {
                if (UserConfig.getInstance(a).isClientActivated()) {
                    NotificationCenter.getInstance(a).postNotificationName(
                            NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_AVATAR);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private void invalidatePreviews() {
        NexusAvatarFrameStyle shown = frameEnabled ? editingStyle : NexusAvatarFrameStyle.createDefault();
        if (largePreview != null) {
            largePreview.setStyle(shown);
        }
        if (mediumPreview != null) {
            mediumPreview.setStyle(shown);
        }
        if (miniPreview != null) {
            miniPreview.setStyle(shown);
        }
    }

    private void selectTab(int tab) {
        int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
        int idle = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
        for (int i = 0; i < 2; i++) {
            boolean active = i == tab;
            tabScrolls[i].setVisibility(active ? View.VISIBLE : View.GONE);
            tabButtons[i].setTextColor(active ? accent : idle);
            tabButtons[i].setTypeface(active ? AndroidUtilities.bold() : NexusFontManager.getRegularTypeface());
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(AndroidUtilities.dp(10));
            bg.setColor(active ? ColorUtils.setAlphaComponent(accent, 28) : Color.TRANSPARENT);
            tabButtons[i].setBackground(bg);
        }
    }

    // ---- Stage & Tabs ----

    private View buildPreviewStage(@NonNull Context context) {
        FrameLayout stage = new FrameLayout(context);
        stage.setClipChildren(false);
        stage.setClipToPadding(false);
        previewStageBg = new PreviewStageBackground(context);
        stage.addView(previewStageBg, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        TLRPC.User currentUser = getUserConfig().getCurrentUser();
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(22), AndroidUtilities.dp(12), AndroidUtilities.dp(14));

        // Large profile preview
        LinearLayout largeCol = new LinearLayout(context);
        largeCol.setOrientation(LinearLayout.VERTICAL);
        largeCol.setGravity(Gravity.CENTER_HORIZONTAL);
        largeCol.setClipChildren(false);
        largeCol.setClipToPadding(false);
        largePreview = new AvatarFramePreviewView(context, 86, currentUser);
        largeCol.addView(largePreview, LayoutHelper.createLinear(136, 136));
        largeLabel = createStageCaption(context, LocaleController.getString(R.string.NexusAvatarFramePreviewLarge));
        largeCol.addView(largeLabel, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));
        row.addView(largeCol, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.45f));

        // Medium chat list preview
        LinearLayout medCol = new LinearLayout(context);
        medCol.setOrientation(LinearLayout.VERTICAL);
        medCol.setGravity(Gravity.CENTER_HORIZONTAL);
        medCol.setClipChildren(false);
        medCol.setClipToPadding(false);
        mediumPreview = new AvatarFramePreviewView(context, 46, currentUser);
        medCol.addView(mediumPreview, LayoutHelper.createLinear(76, 76, 0, 60, 0, 0));
        mediumLabel = createStageCaption(context, LocaleController.getString(R.string.NexusAvatarFramePreviewSmall));
        medCol.addView(mediumLabel, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));
        row.addView(medCol, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

        // Mini preview
        LinearLayout miniCol = new LinearLayout(context);
        miniCol.setOrientation(LinearLayout.VERTICAL);
        miniCol.setGravity(Gravity.CENTER_HORIZONTAL);
        miniCol.setClipChildren(false);
        miniCol.setClipToPadding(false);
        miniPreview = new AvatarFramePreviewView(context, 30, currentUser);
        miniCol.addView(miniPreview, LayoutHelper.createLinear(52, 52, 0, 84, 0, 0));
        miniLabel = createStageCaption(context, LocaleController.getString(R.string.NexusAvatarFramePreviewMini));
        miniCol.addView(miniLabel, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));
        row.addView(miniCol, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 0.8f));

        stage.addView(row, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        previewBackdropBtn = new TextView(context);
        previewBackdropBtn.setGravity(Gravity.CENTER);
        previewBackdropBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        previewBackdropBtn.setTypeface(AndroidUtilities.bold());
        previewBackdropBtn.setTextColor(0xFFFFFFFF);
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(AndroidUtilities.dp(14));
        pillBg.setColor(0x88000000);
        pillBg.setStroke(AndroidUtilities.dp(1), 0x33FFFFFF);
        previewBackdropBtn.setBackground(pillBg);
        previewBackdropBtn.setOnClickListener(v -> {
            darkPreviewBackdrop = !darkPreviewBackdrop;
            updateBackdropTheme();
        });
        stage.addView(previewBackdropBtn, LayoutHelper.createFrame(34, 28, Gravity.TOP | Gravity.END, 0, 10, 12, 0));

        updateBackdropTheme();
        return stage;
    }

    private void updateBackdropTheme() {
        if (previewStageBg != null) {
            previewStageBg.setDark(darkPreviewBackdrop);
        }
        if (previewBackdropBtn != null) {
            previewBackdropBtn.setText(darkPreviewBackdrop ? "🌙" : "☀️");
        }
        int labelColor = darkPreviewBackdrop ? 0xCCFFFFFF : 0xCC1E293B;
        if (largeLabel != null) largeLabel.setTextColor(labelColor);
        if (mediumLabel != null) mediumLabel.setTextColor(labelColor);
        if (miniLabel != null) miniLabel.setTextColor(labelColor);
    }

    private TextView createStageCaption(@NonNull Context context, @NonNull String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        tv.setTypeface(AndroidUtilities.bold());
        tv.setGravity(Gravity.CENTER);
        return tv;
    }

    private View buildTabBar(@NonNull Context context) {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        bar.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(5), AndroidUtilities.dp(10), AndroidUtilities.dp(5));

        String[] titles = new String[]{
                LocaleController.getString(R.string.NexusAvatarFrameTabPresets),
                LocaleController.getString(R.string.NexusAvatarFrameTabEditor)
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

    // ---- Tab 1: Presets ----

    private View buildPresetsTab(@NonNull Context context) {
        LinearLayout container = createTabContent(context);

        LinearLayout toggleCard = createCard(context, 0, 4, 0, 4);
        enableCheckCell = new TextCheckCell(context);
        enableCheckCell.setBackground(Theme.getSelectorDrawable(false));
        enableCheckCell.setTextAndCheck(LocaleController.getString(R.string.NexusAvatarFrameEnable), frameEnabled, false);
        enableCheckCell.setOnClickListener(v -> {
            frameEnabled = !frameEnabled;
            if (frameEnabled && NexusAvatarFrameStyle.PRESET_NONE.equals(editingStyle.presetId)
                    && !editingStyle.hasVisibleContent()) {
                editingStyle = NexusAvatarFrameStyle.forPreset(NexusAvatarFrameStyle.PRESET_NEON_RING);
            }
            persistAndBroadcast();
            syncUiFromState();
        });
        toggleCard.addView(enableCheckCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        container.addView(toggleCard);

        // 2-column built-in gallery (updated in-place, never rebuilt on tap)
        LinearLayout galleryCard = createCard(context, 12, 10, 12, 12);
        galleryCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusAvatarFrameSectionPresets)));

        presetCards.clear();
        for (int i = 0; i < BUILT_IN_PRESETS.length; i += 2) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(createPresetCard(context, BUILT_IN_PRESETS[i]),
                    LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 0, 4, 4, 4));
            if (i + 1 < BUILT_IN_PRESETS.length) {
                row.addView(createPresetCard(context, BUILT_IN_PRESETS[i + 1]),
                        LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 4, 4, 0, 4));
            } else {
                row.addView(new View(context), LayoutHelper.createLinear(0, 1, 1f, 4, 4, 0, 4));
            }
            galleryCard.addView(row);
        }
        container.addView(galleryCard);

        // Saved presets card
        LinearLayout savedCard = createCard(context, 14, 12, 14, 12);
        LinearLayout savedHeader = new LinearLayout(context);
        savedHeader.setOrientation(LinearLayout.HORIZONTAL);
        savedHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView savedTitle = createSectionHeader(context, LocaleController.getString(R.string.NexusAvatarFrameSectionSaved));
        savedTitle.setPadding(0, 0, 0, 0);
        savedHeader.addView(savedTitle, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

        TextView saveBtn = createPillButton(context, LocaleController.getString(R.string.NexusAvatarFrameSavePreset), true);
        saveBtn.setOnClickListener(v -> showSavePresetDialog(context));
        savedHeader.addView(saveBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32));
        savedCard.addView(savedHeader, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

        savedPresetsEmpty = new TextView(context);
        savedPresetsEmpty.setText(LocaleController.getString(R.string.NexusAvatarFrameNoSaved));
        savedPresetsEmpty.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        savedPresetsEmpty.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        savedCard.addView(savedPresetsEmpty);

        savedPresetsContainer = new LinearLayout(context);
        savedPresetsContainer.setOrientation(LinearLayout.VERTICAL);
        savedCard.addView(savedPresetsContainer);
        container.addView(savedCard);

        return container;
    }

    private View createPresetCard(@NonNull Context context, @NonNull String presetId) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(8), AndroidUtilities.dp(10), AndroidUtilities.dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(14));
        card.setBackground(bg);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(context);
        title.setText(getPresetDisplayName(presetId));
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        title.setTypeface(AndroidUtilities.bold());
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        header.addView(title, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

        TextView badge = new TextView(context);
        badge.setText("✓");
        badge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        badge.setTypeface(AndroidUtilities.bold());
        badge.setGravity(Gravity.CENTER);
        badge.setTextColor(0xFFFFFFFF);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton));
        badge.setBackground(badgeBg);
        header.addView(badge, LayoutHelper.createLinear(18, 18, 4, 0, 0, 0));
        card.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 6));

        PresetThumbnailView thumb = new PresetThumbnailView(context, NexusAvatarFrameStyle.forPreset(presetId));
        card.addView(thumb, LayoutHelper.createLinear(58, 58));

        card.setOnClickListener(v -> {
            NexusAvatarFrameStyle preset = NexusAvatarFrameStyle.forPreset(presetId);
            editingStyle = preset.toBuilder()
                    .setCustomFrameImagePath(editingStyle.customFrameImagePath)
                    .setImageScale(editingStyle.imageScale)
                    .setImageRotation(editingStyle.imageRotation)
                    .setImageAlpha(editingStyle.imageAlpha)
                    .setCustomDoodlePath(editingStyle.customDoodlePath)
                    .build();
            if (NexusAvatarFrameStyle.PRESET_NONE.equals(presetId) && !editingStyle.hasVisibleContent()) {
                frameEnabled = false;
            } else {
                frameEnabled = true;
            }
            persistAndBroadcast();
            syncUiFromState();
        });

        presetCards.put(presetId, new PresetCardRefs(bg, thumb, badge, title));
        return card;
    }

    private void rebuildSavedPresetsList(@NonNull Context context) {
        if (savedPresetsContainer == null || savedPresetsEmpty == null) {
            return;
        }
        savedPresetsContainer.removeAllViews();
        List<NexusAvatarFrameStyle> saved = NexusAvatarFrameConfig.getSavedPresets();
        savedPresetsEmpty.setVisibility(saved.isEmpty() ? View.VISIBLE : View.GONE);

        int deleteColor = Theme.getColor(Theme.key_text_RedRegular);
        for (int i = 0; i < saved.size(); i++) {
            final NexusAvatarFrameStyle preset = saved.get(i);
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Theme.getSelectorDrawable(false));
            row.setPadding(AndroidUtilities.dp(2), AndroidUtilities.dp(6), AndroidUtilities.dp(2), AndroidUtilities.dp(6));

            PresetThumbnailView thumb = new PresetThumbnailView(context, preset);
            row.addView(thumb, LayoutHelper.createLinear(44, 44, 0, 0, 12, 0));

            LinearLayout labels = new LinearLayout(context);
            labels.setOrientation(LinearLayout.VERTICAL);
            TextView nameView = new TextView(context);
            nameView.setText(preset.name.isEmpty() ? getPresetDisplayName(preset.presetId) : preset.name);
            nameView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            nameView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            nameView.setSingleLine(true);
            nameView.setEllipsize(TextUtils.TruncateAt.END);
            labels.addView(nameView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            TextView sub = new TextView(context);
            sub.setText(getPresetDisplayName(preset.presetId));
            sub.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            sub.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            labels.addView(sub, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            row.addView(labels, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

            ImageView delBtn = new ImageView(context);
            delBtn.setImageResource(R.drawable.msg_delete);
            delBtn.setColorFilter(new PorterDuffColorFilter(deleteColor, PorterDuff.Mode.SRC_IN));
            delBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            delBtn.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 1));
            delBtn.setOnClickListener(v -> confirmDeletePreset(context, preset));
            row.addView(delBtn, LayoutHelper.createLinear(36, 36, 4, 0, 0, 0));

            row.setOnClickListener(v -> {
                editingStyle = preset;
                frameEnabled = true;
                persistAndBroadcast();
                syncUiFromState();
                showBulletin(R.raw.contact_check, LocaleController.getString(R.string.NexusAvatarFramePresetApplied));
            });
            savedPresetsContainer.addView(row);
        }
    }

    // ---- Tab 2: Editor ----

    private View buildEditorTab(@NonNull Context context) {
        LinearLayout container = createTabContent(context);

        // Colors & Ring card
        LinearLayout colorsCard = createCard(context, 14, 12, 14, 12);
        colorsCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusAvatarFrameSectionColors)));

        primaryColorRow = createColorRow(context, LocaleController.getString(R.string.NexusAvatarFramePrimaryColor),
                () -> editingStyle.primaryColor, color -> {
                    editingStyle = editingStyle.toBuilder().setPrimaryColor(color).build();
                    ensureVisibleIfEnabled();
                    persistAndBroadcast();
                    syncUiFromState();
                });
        colorsCard.addView(primaryColorRow.root);

        secondaryColorRow = createColorRow(context, LocaleController.getString(R.string.NexusAvatarFrameSecondaryColor),
                () -> editingStyle.secondaryColor, color -> {
                    editingStyle = editingStyle.toBuilder().setSecondaryColor(color).build();
                    ensureVisibleIfEnabled();
                    persistAndBroadcast();
                    syncUiFromState();
                });
        colorsCard.addView(secondaryColorRow.root);

        strokeSlider = createSliderRow(context, LocaleController.getString(R.string.NexusAvatarFrameStrokeWidth),
                10, 50, v -> String.format(Locale.US, "%.1f dp", v / 10f), (v, stop) -> {
                    if (updatingControls) return;
                    editingStyle = editingStyle.toBuilder().setStrokeWidthDp(v / 10f).build();
                    if (stop) {
                        persistAndBroadcast();
                    } else {
                        invalidatePreviews();
                    }
                });
        colorsCard.addView(strokeSlider.root);

        glowSlider = createSliderRow(context, LocaleController.getString(R.string.NexusAvatarFrameGlowIntensity),
                0, 100, v -> v + "%", (v, stop) -> {
                    if (updatingControls) return;
                    editingStyle = editingStyle.toBuilder().setGlowIntensity(v / 100f).build();
                    if (stop) {
                        persistAndBroadcast();
                    } else {
                        invalidatePreviews();
                    }
                });
        colorsCard.addView(glowSlider.root);

        angleSlider = createSliderRow(context, LocaleController.getString(R.string.NexusAvatarFrameGradientAngle),
                0, 360, v -> v + "°", (v, stop) -> {
                    if (updatingControls) return;
                    editingStyle = editingStyle.toBuilder().setGradientAngle(v).build();
                    if (stop) {
                        persistAndBroadcast();
                    } else {
                        invalidatePreviews();
                    }
                });
        colorsCard.addView(angleSlider.root);

        alphaSlider = createSliderRow(context, LocaleController.getString(R.string.NexusAvatarFrameOpacity),
                10, 100, v -> v + "%", (v, stop) -> {
                    if (updatingControls) return;
                    editingStyle = editingStyle.toBuilder().setAlpha(v / 100f).build();
                    if (stop) {
                        persistAndBroadcast();
                    } else {
                        invalidatePreviews();
                    }
                });
        colorsCard.addView(alphaSlider.root);
        container.addView(colorsCard);

        // Custom Layers card (PNG/WebP + Finger Doodle)
        LinearLayout layersCard = createCard(context, 14, 12, 14, 12);
        layersCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusAvatarFrameSectionLayers)));

        LinearLayout imgRow = new LinearLayout(context);
        imgRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView uploadBtn = createPillButton(context, LocaleController.getString(R.string.NexusAvatarFrameUploadImage), true);
        uploadBtn.setOnClickListener(v -> launchPickFrameImage());
        imgRow.addView(uploadBtn, LayoutHelper.createLinear(0, 38, 1f, 0, 0, 6, 0));

        removeImageBtn = createPillButton(context, LocaleController.getString(R.string.NexusAvatarFrameRemoveImage), false);
        removeImageBtn.setOnClickListener(v -> {
            editingStyle = editingStyle.toBuilder().setCustomFrameImagePath(null).build();
            persistAndBroadcast();
            syncUiFromState();
        });
        imgRow.addView(removeImageBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 38));
        layersCard.addView(imgRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 6));

        imageControlsContainer = new LinearLayout(context);
        imageControlsContainer.setOrientation(LinearLayout.VERTICAL);
        imageScaleSlider = createSliderRow(context, LocaleController.getString(R.string.NexusAvatarFrameImageScale),
                85, 200, v -> v + "%", (v, stop) -> {
                    if (updatingControls) return;
                    editingStyle = editingStyle.toBuilder().setImageScale(v / 100f).build();
                    if (stop) {
                        persistAndBroadcast();
                    } else {
                        invalidatePreviews();
                    }
                });
        imageControlsContainer.addView(imageScaleSlider.root);

        imageRotationSlider = createSliderRow(context, LocaleController.getString(R.string.NexusAvatarFrameImageRotation),
                -180, 180, v -> v + "°", (v, stop) -> {
                    if (updatingControls) return;
                    editingStyle = editingStyle.toBuilder().setImageRotation(v).build();
                    if (stop) {
                        persistAndBroadcast();
                    } else {
                        invalidatePreviews();
                    }
                });
        imageControlsContainer.addView(imageRotationSlider.root);

        imageAlphaSlider = createSliderRow(context, LocaleController.getString(R.string.NexusAvatarFrameImageAlpha),
                0, 100, v -> v + "%", (v, stop) -> {
                    if (updatingControls) return;
                    editingStyle = editingStyle.toBuilder().setImageAlpha(v / 100f).build();
                    if (stop) {
                        persistAndBroadcast();
                    } else {
                        invalidatePreviews();
                    }
                });
        imageControlsContainer.addView(imageAlphaSlider.root);

        imageOffsetXSlider = createSliderRow(context, LocaleController.getString(R.string.NexusAvatarFrameImageOffsetX),
                -50, 50, v -> v + "%", (v, stop) -> {
                    if (updatingControls) return;
                    editingStyle = editingStyle.toBuilder().setImageOffsetX(v / 100f).build();
                    if (stop) {
                        persistAndBroadcast();
                    } else {
                        invalidatePreviews();
                    }
                });
        imageControlsContainer.addView(imageOffsetXSlider.root);

        imageOffsetYSlider = createSliderRow(context, LocaleController.getString(R.string.NexusAvatarFrameImageOffsetY),
                -50, 50, v -> v + "%", (v, stop) -> {
                    if (updatingControls) return;
                    editingStyle = editingStyle.toBuilder().setImageOffsetY(v / 100f).build();
                    if (stop) {
                        persistAndBroadcast();
                    } else {
                        invalidatePreviews();
                    }
                });
        imageControlsContainer.addView(imageOffsetYSlider.root);
        layersCard.addView(imageControlsContainer);

        View divider = new View(context);
        divider.setBackgroundColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText), 0x28));
        layersCard.addView(divider, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1, 0, 10, 0, 10));

        LinearLayout doodleRow = new LinearLayout(context);
        doodleRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView drawBtn = createPillButton(context, LocaleController.getString(R.string.NexusAvatarFrameDrawDoodle), true);
        drawBtn.setOnClickListener(v -> showDoodleDialog(context));
        doodleRow.addView(drawBtn, LayoutHelper.createLinear(0, 38, 1f, 0, 0, 6, 0));

        removeDoodleBtn = createPillButton(context, LocaleController.getString(R.string.NexusAvatarFrameClearDoodle), false);
        removeDoodleBtn.setOnClickListener(v -> {
            editingStyle = editingStyle.toBuilder().setCustomDoodlePath(null).build();
            persistAndBroadcast();
            syncUiFromState();
        });
        doodleRow.addView(removeDoodleBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 38));
        layersCard.addView(doodleRow);
        container.addView(layersCard);

        return container;
    }

    private void ensureVisibleIfEnabled() {
        if (frameEnabled && NexusAvatarFrameStyle.PRESET_NONE.equals(editingStyle.presetId)
                && !editingStyle.hasVisibleContent()) {
            editingStyle = editingStyle.toBuilder().setPresetId(NexusAvatarFrameStyle.PRESET_NEON_RING).build();
        }
    }

    // ---- In-place State Sync (zero scroll jump, zero view churn) ----

    private void syncUiFromState() {
        updatingControls = true;
        try {
            if (enableCheckCell != null) {
                enableCheckCell.setChecked(frameEnabled);
            }
            int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
            int cardBg = Theme.getColor(Theme.key_windowBackgroundGray);
            for (Map.Entry<String, PresetCardRefs> entry : presetCards.entrySet()) {
                boolean selected = (!frameEnabled && NexusAvatarFrameStyle.PRESET_NONE.equals(entry.getKey()))
                        || (frameEnabled && entry.getKey().equals(editingStyle.presetId));
                PresetCardRefs refs = entry.getValue();
                refs.bg.setColor(selected ? ColorUtils.setAlphaComponent(accent, 28) : ColorUtils.setAlphaComponent(cardBg, 170));
                refs.bg.setStroke(AndroidUtilities.dp(selected ? 2 : 1), selected ? accent : 0x22888888);
                refs.badge.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
                refs.thumb.invalidate();
            }

            if (primaryColorRow != null) {
                updateColorRow(primaryColorRow, editingStyle.primaryColor);
                updateColorRow(secondaryColorRow, editingStyle.secondaryColor);
                strokeSlider.setValue(Math.round(editingStyle.strokeWidthDp * 10f));
                glowSlider.setValue(Math.round(editingStyle.glowIntensity * 100f));
                angleSlider.setValue(Math.round(editingStyle.gradientAngle));
                alphaSlider.setValue(Math.round(editingStyle.alpha * 100f));
            }

            if (removeImageBtn != null) {
                boolean hasImage = editingStyle.hasCustomImage();
                removeImageBtn.setVisibility(hasImage ? View.VISIBLE : View.GONE);
                imageControlsContainer.setVisibility(hasImage ? View.VISIBLE : View.GONE);
                imageScaleSlider.setValue(Math.round(editingStyle.imageScale * 100f));
                imageRotationSlider.setValue(Math.round(editingStyle.imageRotation));
                imageAlphaSlider.setValue(Math.round(editingStyle.imageAlpha * 100f));
                imageOffsetXSlider.setValue(Math.round(editingStyle.imageOffsetX * 100f));
                imageOffsetYSlider.setValue(Math.round(editingStyle.imageOffsetY * 100f));
            }

            if (removeDoodleBtn != null) {
                removeDoodleBtn.setVisibility(editingStyle.hasCustomDoodle() ? View.VISIBLE : View.GONE);
            }

            invalidatePreviews();
        } finally {
            updatingControls = false;
        }
    }

    // ---- Dialogs ----

    private void confirmReset(@NonNull Context context) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.NexusAvatarFrameResetTitle));
        builder.setMessage(LocaleController.getString(R.string.NexusAvatarFrameResetMsg));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.Reset), (d, w) -> {
            NexusAvatarFrameConfig.resetToDefaults();
            frameEnabled = false;
            editingStyle = NexusAvatarFrameStyle.createDefault();
            broadcastAvatarUpdate();
            syncUiFromState();
            showBulletin(R.raw.info, LocaleController.getString(R.string.NexusAvatarFrameResetDone));
        });
        showDialog(builder.create());
    }

    private void showSavePresetDialog(@NonNull Context context) {
        EditTextBoldCursor input = createDialogEditText(context);
        input.setHint(LocaleController.getString(R.string.NexusAvatarFrameSavePresetHint));
        input.setSingleLine(true);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(NexusAvatarFrameStyle.MAX_NAME_LENGTH)});
        String defaultName = getPresetDisplayName(editingStyle.presetId);
        input.setText(defaultName);
        input.setSelection(defaultName.length());

        FrameLayout wrap = new FrameLayout(context);
        wrap.setPadding(AndroidUtilities.dp(22), AndroidUtilities.dp(8), AndroidUtilities.dp(22), AndroidUtilities.dp(4));
        wrap.addView(input, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.NexusAvatarFrameSavePreset));
        builder.setView(wrap);
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.Save), (d, w) -> {
            String raw = input.getText() == null ? "" : input.getText().toString().trim();
            String finalName = raw.isEmpty() ? defaultName : raw;
            NexusAvatarFrameStyle toSave = editingStyle.toBuilder().setId("").setName(finalName).build();
            NexusAvatarFrameConfig.savePreset(toSave);
            rebuildSavedPresetsList(context);
            showBulletin(R.raw.contact_check, LocaleController.getString(R.string.NexusAvatarFramePresetSaved));
        });
        showDialog(builder.create());
    }

    private void confirmDeletePreset(@NonNull Context context, @NonNull NexusAvatarFrameStyle preset) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.NexusAvatarFrameDeletePresetTitle));
        builder.setMessage(String.format(LocaleController.getString(R.string.NexusAvatarFrameDeletePresetMsg), preset.name));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.Delete), (d, w) -> {
            NexusAvatarFrameConfig.deletePreset(preset.id);
            rebuildSavedPresetsList(context);
            showBulletin(R.raw.ic_delete, LocaleController.getString(R.string.NexusAvatarFramePresetDeleted));
        });
        showDialog(builder.create());
    }

    private void showCustomColorDialog(@NonNull Context context, int initialColor, @NonNull IntConsumer onApply) {
        final int[] rgb = new int[]{Color.red(initialColor), Color.green(initialColor), Color.blue(initialColor)};
        final boolean[] syncing = new boolean[]{false};

        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(10), AndroidUtilities.dp(20), AndroidUtilities.dp(4));

        View previewSwatch = new View(context);
        GradientDrawable swatchBg = new GradientDrawable();
        swatchBg.setCornerRadius(AndroidUtilities.dp(12));
        swatchBg.setStroke(AndroidUtilities.dp(1), 0x33888888);
        previewSwatch.setBackground(swatchBg);
        wrap.addView(previewSwatch, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 0, 0, 0, 12));

        EditTextBoldCursor hexInput = createDialogEditText(context);
        hexInput.setHint(LocaleController.getString(R.string.NexusAvatarFrameHexColorHint));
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
        builder.setTitle(LocaleController.getString(R.string.NexusAvatarFrameCustomColor));
        builder.setView(wrap);
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.OK), (d, w) ->
                onApply.accept(Color.rgb(rgb[0], rgb[1], rgb[2])));
        showDialog(builder.create());
    }

    private void showDoodleDialog(@NonNull Context context) {
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(8), AndroidUtilities.dp(16), AndroidUtilities.dp(8));

        TextView hint = new TextView(context);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        hint.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, getResourceProvider()));
        hint.setGravity(Gravity.CENTER_HORIZONTAL);
        hint.setText(LocaleController.getString(R.string.NexusAvatarFrameDoodleHint));
        container.addView(hint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        int stageDp = 248;
        FrameLayout stage = new FrameLayout(context);
        stage.setClipChildren(false);
        stage.setClipToPadding(false);
        GradientDrawable stageBg = new GradientDrawable();
        stageBg.setCornerRadius(AndroidUtilities.dp(18));
        stageBg.setColor(0xFF141C2B);
        stage.setBackground(stageBg);

        int avatarDp = Math.round(stageDp / NexusAvatarFrameRenderer.DOODLE_CANVAS_RATIO);
        AvatarFramePreviewView backdrop = new AvatarFramePreviewView(context, avatarDp, getUserConfig().getCurrentUser());
        backdrop.setStyle(editingStyle.toBuilder().setCustomDoodlePath(null).build());
        stage.addView(backdrop, LayoutHelper.createFrame(stageDp, stageDp, Gravity.CENTER));

        NexusAvatarDoodleView doodleView = new NexusAvatarDoodleView(context);
        doodleView.setBrushColor(editingStyle.primaryColor);
        stage.addView(doodleView, LayoutHelper.createFrame(stageDp, stageDp, Gravity.CENTER));
        container.addView(stage, LayoutHelper.createLinear(stageDp, stageDp, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 10));

        final boolean[] basePending = new boolean[]{editingStyle.hasCustomDoodle()};
        final int loadGen = ++doodleLoadGeneration;
        final View[] saveButton = new View[1];
        Runnable baseReady = () -> {
            basePending[0] = false;
            if (saveButton[0] != null) {
                saveButton[0].setEnabled(true);
                saveButton[0].setAlpha(1f);
            }
        };

        // Brush color row (in-place selection ring updates)
        HorizontalScrollView colorScroll = new HorizontalScrollView(context);
        colorScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout colorStrip = new LinearLayout(context);
        colorStrip.setOrientation(LinearLayout.HORIZONTAL);
        colorStrip.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable[] brushDrawables = new GradientDrawable[COLOR_PALETTE.length];
        Runnable syncBrushRings = () -> {
            int current = doodleView.getBrushColor();
            int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
            for (int i = 0; i < COLOR_PALETTE.length; i++) {
                boolean sel = !doodleView.isEraserMode() && (COLOR_PALETTE[i] & 0x00FFFFFF) == (current & 0x00FFFFFF);
                brushDrawables[i].setStroke(AndroidUtilities.dp(sel ? 2.5f : 1), sel ? accent : 0x55888888);
            }
        };
        for (int i = 0; i < COLOR_PALETTE.length; i++) {
            final int c = COLOR_PALETTE[i];
            View dot = new View(context);
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(c);
            dot.setBackground(gd);
            brushDrawables[i] = gd;
            dot.setOnClickListener(v -> {
                doodleView.setEraserMode(false);
                doodleView.setBrushColor(c);
                syncBrushRings.run();
            });
            colorStrip.addView(dot, LayoutHelper.createLinear(28, 28, 0, 0, 8, 0));
        }
        colorScroll.addView(colorStrip);
        container.addView(colorScroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 6));

        SliderRowHolder brushSize = createSliderRow(context, LocaleController.getString(R.string.NexusAvatarFrameDoodleSize),
                2, 18, v -> v + " dp", (v, stop) -> doodleView.setBrushSizeDp(v));
        brushSize.setValue(6);
        container.addView(brushSize.root);

        LinearLayout toolsRow = new LinearLayout(context);
        toolsRow.setOrientation(LinearLayout.HORIZONTAL);
        toolsRow.setGravity(Gravity.CENTER);
        TextView brushBtn = createPillButton(context, LocaleController.getString(R.string.NexusAvatarFrameDoodleBrush), true);
        TextView eraserBtn = createPillButton(context, LocaleController.getString(R.string.NexusAvatarFrameDoodleEraser), false);
        TextView undoBtn = createPillButton(context, LocaleController.getString(R.string.NexusAvatarFrameDoodleUndo), false);
        TextView clearBtn = createPillButton(context, LocaleController.getString(R.string.NexusAvatarFrameDoodleClear), false);

        brushBtn.setOnClickListener(v -> {
            doodleView.setEraserMode(false);
            stylePill(brushBtn, true);
            stylePill(eraserBtn, false);
            syncBrushRings.run();
        });
        eraserBtn.setOnClickListener(v -> {
            doodleView.setEraserMode(true);
            stylePill(brushBtn, false);
            stylePill(eraserBtn, true);
            syncBrushRings.run();
        });
        undoBtn.setOnClickListener(v -> doodleView.undo());
        clearBtn.setOnClickListener(v -> {
            doodleLoadGeneration++;
            doodleView.clear();
            baseReady.run();
        });
        syncBrushRings.run();

        toolsRow.addView(brushBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 34, 0, 0, 6, 0));
        toolsRow.addView(eraserBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 34, 0, 0, 6, 0));
        toolsRow.addView(undoBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 34, 0, 0, 6, 0));
        toolsRow.addView(clearBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 34));
        container.addView(toolsRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 0));

        final int gen = asyncGeneration;
        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.NexusAvatarFrameDoodleTitle));
        builder.setView(container);
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.NexusAvatarFrameDoodleSave), (dialog, which) -> {
            if (basePending[0]) return;
            Bitmap exported = doodleView.exportBitmap();
            if (exported == null) {
                editingStyle = editingStyle.toBuilder().setCustomDoodlePath(null).build();
                persistAndBroadcast();
                syncUiFromState();
                return;
            }
            Utilities.globalQueue.postRunnable(() -> {
                String path = NexusAvatarFrameConfig.saveBitmapToFramesDir(exported, "doodle");
                if (!exported.isRecycled()) {
                    exported.recycle();
                }
                AndroidUtilities.runOnUIThread(() -> {
                    if (!isUiAlive(gen)) return;
                    if (path != null) {
                        editingStyle = editingStyle.toBuilder()
                                .setCustomDoodlePath(path)
                                .setDoodleCanvasRatio(NexusAvatarFrameRenderer.DOODLE_CANVAS_RATIO)
                                .build();
                        frameEnabled = true;
                        persistAndBroadcast();
                        syncUiFromState();
                        showBulletin(R.raw.contact_check, LocaleController.getString(R.string.NexusAvatarFrameDoodleSaved));
                    } else {
                        showBulletin(R.raw.error, LocaleController.getString(R.string.NexusAvatarFrameImageLoadFailed));
                    }
                });
            });
        });

        AlertDialog doodleDialog = builder.create();
        if (showDialog(doodleDialog, d -> doodleLoadGeneration++) == null || !basePending[0]) {
            return;
        }
        saveButton[0] = doodleDialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (saveButton[0] != null) {
            saveButton[0].setEnabled(false);
            saveButton[0].setAlpha(0.5f);
        }
        NexusAvatarFrameRenderer.loadBitmapAsync(editingStyle.customDoodlePath, existing -> {
            if (loadGen != doodleLoadGeneration || !doodleDialog.isShowing() || !isUiAlive(gen)) {
                return;
            }
            if (existing != null && !existing.isRecycled()) {
                float savedRatio = editingStyle.doodleCanvasRatio;
                float targetRatio = NexusAvatarFrameRenderer.DOODLE_CANVAS_RATIO;
                if (Math.abs(savedRatio - targetRatio) > 0.01f) {
                    Bitmap rescaled = Bitmap.createBitmap(NexusAvatarDoodleView.EXPORT_SIZE_PX, NexusAvatarDoodleView.EXPORT_SIZE_PX, Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(rescaled);
                    float drawSize = NexusAvatarDoodleView.EXPORT_SIZE_PX * (savedRatio / targetRatio);
                    float offset = (NexusAvatarDoodleView.EXPORT_SIZE_PX - drawSize) * 0.5f;
                    android.graphics.RectF dst = new android.graphics.RectF(offset, offset, offset + drawSize, offset + drawSize);
                    c.drawBitmap(existing, null, dst, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
                    doodleView.setBaseBitmap(rescaled);
                } else {
                    doodleView.setBaseBitmap(existing);
                }
            }
            baseReady.run();
        });
    }

    // ---- Image Picker ----

    private void launchPickFrameImage() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            startActivityForResult(intent, REQ_PICK_FRAME_IMAGE);
        } catch (Throwable e) {
            FileLog.e("NexusAvatarFrameEditorActivity pick image failed", e);
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_PICK_FRAME_IMAGE || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        final Context appContext = activity.getApplicationContext();
        final Uri uri = data.getData();
        final int gen = asyncGeneration;
        Utilities.globalQueue.postRunnable(() -> {
            String savedPath = null;
            try (InputStream in = appContext.getContentResolver().openInputStream(uri)) {
                if (in != null) {
                    Bitmap bmp = NexusAvatarFrameConfig.decodeAndNormalizeImage(in);
                    if (bmp != null) {
                        try {
                            savedPath = NexusAvatarFrameConfig.saveBitmapToFramesDir(bmp, "img");
                        } finally {
                            if (!bmp.isRecycled()) {
                                bmp.recycle();
                            }
                        }
                    }
                }
            } catch (Throwable e) {
                FileLog.e("NexusAvatarFrameEditorActivity image decode failed", e);
            }
            final String finalPath = savedPath;
            AndroidUtilities.runOnUIThread(() -> {
                if (!isUiAlive(gen)) return;
                if (finalPath != null) {
                    editingStyle = editingStyle.toBuilder().setCustomFrameImagePath(finalPath).build();
                    frameEnabled = true;
                    persistAndBroadcast();
                    syncUiFromState();
                    showBulletin(R.raw.contact_check, LocaleController.getString(R.string.NexusAvatarFrameImageLoaded));
                } else {
                    showBulletin(R.raw.error, LocaleController.getString(R.string.NexusAvatarFrameImageLoadFailed));
                }
            });
        });
    }

    // ---- Helpers ----

    @NonNull
    public static String getPresetDisplayName(@Nullable String presetId) {
        if (presetId == null) {
            return LocaleController.getString(R.string.NexusAvatarFramePresetNone);
        }
        switch (presetId) {
            case NexusAvatarFrameStyle.PRESET_NEON_RING:
                return LocaleController.getString(R.string.NexusAvatarFramePresetNeon);
            case NexusAvatarFrameStyle.PRESET_WINTER_FROST:
                return LocaleController.getString(R.string.NexusAvatarFramePresetFrost);
            case NexusAvatarFrameStyle.PRESET_CAT_EARS:
                return LocaleController.getString(R.string.NexusAvatarFramePresetCat);
            case NexusAvatarFrameStyle.PRESET_CAPYBARA_CROWN:
                return LocaleController.getString(R.string.NexusAvatarFramePresetCapybara);
            case NexusAvatarFrameStyle.PRESET_SAKURA_WREATH:
                return LocaleController.getString(R.string.NexusAvatarFramePresetSakura);
            case NexusAvatarFrameStyle.PRESET_CYBER_ORBIT:
                return LocaleController.getString(R.string.NexusAvatarFramePresetCyber);
            case NexusAvatarFrameStyle.PRESET_LIQUID_GLASS:
                return LocaleController.getString(R.string.NexusAvatarFramePresetGlass);
            case NexusAvatarFrameStyle.PRESET_DEVIL_HORNS:
                return LocaleController.getString(R.string.NexusAvatarFramePresetDevil);
            case NexusAvatarFrameStyle.PRESET_ANGEL_HALO:
                return LocaleController.getString(R.string.NexusAvatarFramePresetHalo);
            case NexusAvatarFrameStyle.PRESET_PIXEL_BLOCK:
                return LocaleController.getString(R.string.NexusAvatarFramePresetPixel);
            case NexusAvatarFrameStyle.PRESET_FOX_EARS:
                return LocaleController.getString(R.string.NexusAvatarFramePresetFox);
            case NexusAvatarFrameStyle.PRESET_DRAGON_FLAME:
                return LocaleController.getString(R.string.NexusAvatarFramePresetFlame);
            case NexusAvatarFrameStyle.PRESET_GALAXY_MOON:
                return LocaleController.getString(R.string.NexusAvatarFramePresetMoon);
            case NexusAvatarFrameStyle.PRESET_THUNDER_AURA:
                return LocaleController.getString(R.string.NexusAvatarFramePresetThunder);
            case NexusAvatarFrameStyle.PRESET_RIBBON_BOW:
                return LocaleController.getString(R.string.NexusAvatarFramePresetRibbon);
            case NexusAvatarFrameStyle.PRESET_ROYAL_DIAMOND:
                return LocaleController.getString(R.string.NexusAvatarFramePresetDiamond);
            case NexusAvatarFrameStyle.PRESET_PHOENIX_WINGS:
                return LocaleController.getString(R.string.NexusAvatarFramePresetPhoenix);
            case NexusAvatarFrameStyle.PRESET_BUTTERFLIES:
                return LocaleController.getString(R.string.NexusAvatarFramePresetButterflies);
            case NexusAvatarFrameStyle.PRESET_AURORA_WAVES:
                return LocaleController.getString(R.string.NexusAvatarFramePresetAurora);
            case NexusAvatarFrameStyle.PRESET_LAUREL_WREATH:
                return LocaleController.getString(R.string.NexusAvatarFramePresetLaurel);
            case NexusAvatarFrameStyle.PRESET_CUSTOM:
                return LocaleController.getString(R.string.NexusAvatarFramePresetCustom);
            case NexusAvatarFrameStyle.PRESET_NONE:
            default:
                return LocaleController.getString(R.string.NexusAvatarFramePresetNone);
        }
    }

    private LinearLayout createTabContent(@NonNull Context context) {
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(10), AndroidUtilities.dp(12), AndroidUtilities.dp(24));
        return content;
    }

    private LinearLayout createCard(@NonNull Context context, int padL, int padT, int padR, int padB) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(AndroidUtilities.dp(padL), AndroidUtilities.dp(padT), AndroidUtilities.dp(padR), AndroidUtilities.dp(padB));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(14));
        bg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = AndroidUtilities.dp(10);
        card.setLayoutParams(lp);
        return card;
    }

    private TextView createSectionHeader(@NonNull Context context, @NonNull String text) {
        TextView tv = new TextView(context);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        tv.setTypeface(AndroidUtilities.bold());
        tv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
        tv.setText(text);
        tv.setPadding(0, 0, 0, AndroidUtilities.dp(6));
        return tv;
    }

    private EditTextBoldCursor createDialogEditText(@NonNull Context context) {
        EditTextBoldCursor editText = new EditTextBoldCursor(context);
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        editText.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        editText.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, getResourceProvider()));
        editText.setCursorColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        editText.setCursorSize(AndroidUtilities.dp(20));
        editText.setCursorWidth(1.5f);
        return editText;
    }

    private TextView createPillButton(@NonNull Context context, @NonNull String text, boolean accent) {
        TextView btn = new TextView(context);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        btn.setTypeface(AndroidUtilities.bold());
        btn.setGravity(Gravity.CENTER);
        btn.setSingleLine(true);
        btn.setEllipsize(TextUtils.TruncateAt.END);
        btn.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(6), AndroidUtilities.dp(12), AndroidUtilities.dp(6));
        btn.setText(text);
        stylePill(btn, accent);
        return btn;
    }

    private void stylePill(@NonNull TextView btn, boolean active) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(10));
        int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
        if (active) {
            bg.setColor(accent);
            btn.setTextColor(0xFFFFFFFF);
        } else {
            bg.setColor(ColorUtils.setAlphaComponent(accent, 26));
            btn.setTextColor(accent);
        }
        btn.setBackground(bg);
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
        wrap.setPadding(0, AndroidUtilities.dp(4), 0, AndroidUtilities.dp(2));

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        TextView label = new TextView(context);
        label.setText(title);
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        label.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        header.addView(label, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

        TextView valueText = new TextView(context);
        valueText.setText(formatter.format(min));
        valueText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        valueText.setTypeface(AndroidUtilities.bold());
        valueText.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText));
        header.addView(valueText, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
        wrap.addView(header);

        SeekBarView seekBar = new SeekBarView(context, getResourceProvider());
        seekBar.setReportChanges(true);
        seekBar.setDelegate((stop, progress) -> {
            int val = min + Math.round(progress * (max - min));
            valueText.setText(formatter.format(val));
            onChange.onChange(val, stop);
        });
        wrap.addView(seekBar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 38));

        return new SliderRowHolder(wrap, valueText, seekBar, min, max, formatter);
    }

    private ColorRowHolder createColorRow(
            @NonNull Context context,
            @NonNull String label,
            @NonNull IntSupplier currentSupplier,
            @NonNull IntConsumer onPick) {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, AndroidUtilities.dp(4), 0, AndroidUtilities.dp(6));

        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        tv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        tv.setPadding(0, 0, 0, AndroidUtilities.dp(6));
        wrap.addView(tv);

        HorizontalScrollView hsv = new HorizontalScrollView(context);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView customBtn = new TextView(context);
        customBtn.setText("+");
        customBtn.setGravity(Gravity.CENTER);
        customBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        customBtn.setTypeface(AndroidUtilities.bold());
        int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
        customBtn.setTextColor(accent);
        GradientDrawable customBg = new GradientDrawable();
        customBg.setShape(GradientDrawable.OVAL);
        customBg.setColor(ColorUtils.setAlphaComponent(accent, 26));
        customBg.setStroke(AndroidUtilities.dp(1), ColorUtils.setAlphaComponent(accent, 96));
        customBtn.setBackground(customBg);
        customBtn.setOnClickListener(v -> showCustomColorDialog(context, currentSupplier.get(), onPick));
        row.addView(customBtn, LayoutHelper.createLinear(30, 30, 0, 0, 8, 0));

        GradientDrawable[] drawables = new GradientDrawable[COLOR_PALETTE.length];
        for (int i = 0; i < COLOR_PALETTE.length; i++) {
            final int c = COLOR_PALETTE[i];
            View dot = new View(context);
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(c);
            dot.setBackground(gd);
            dot.setOnClickListener(v -> onPick.accept(c));
            row.addView(dot, LayoutHelper.createLinear(30, 30, 0, 0, 8, 0));
            drawables[i] = gd;
        }
        hsv.addView(row);
        wrap.addView(hsv);
        return new ColorRowHolder(wrap, drawables);
    }

    private void updateColorRow(@NonNull ColorRowHolder holder, int selectedColor) {
        int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
        for (int i = 0; i < COLOR_PALETTE.length; i++) {
            boolean isSel = (COLOR_PALETTE[i] & 0x00FFFFFF) == (selectedColor & 0x00FFFFFF);
            holder.swatchDrawables[i].setStroke(AndroidUtilities.dp(isSel ? 3 : 1), isSel ? accent : 0x55888888);
        }
    }

    // ---- Zero-allocation Preview Views ----

    private static final class PreviewStageBackground extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean dark = true;
        private int lastW;
        private int lastH;
        private boolean lastDark;

        PreviewStageBackground(@NonNull Context context) {
            super(context);
        }

        void setDark(boolean dark) {
            if (this.dark != dark) {
                this.dark = dark;
                invalidate();
            }
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            if (w != lastW || h != lastH || dark != lastDark) {
                lastW = w;
                lastH = h;
                lastDark = dark;
                int[] colors = dark
                        ? new int[]{0xFF0F172A, 0xFF1E293B, 0xFF111D35}
                        : new int[]{0xFFE8F0F9, 0xFFDCE7F3, 0xFFF1F5F9};
                paint.setShader(new LinearGradient(0f, 0f, w, h, colors, null, Shader.TileMode.CLAMP));
            }
            canvas.drawRect(0f, 0f, w, h, paint);
        }
    }

    private static final class AvatarFramePreviewView extends View {
        private final ImageReceiver imageReceiver;
        private final float avatarSizePx;
        private NexusAvatarFrameStyle style = NexusAvatarFrameStyle.createDefault();

        AvatarFramePreviewView(@NonNull Context context, int avatarSizeDp, @Nullable TLRPC.User user) {
            super(context);
            this.avatarSizePx = AndroidUtilities.dp(avatarSizeDp);
            this.imageReceiver = new ImageReceiver(this);
            this.imageReceiver.setSuppressAvatarFrame(true);
            this.imageReceiver.setRoundRadius(Math.round(avatarSizePx * 0.5f));
            AvatarDrawable avatarDrawable = new AvatarDrawable();
            if (user != null) {
                avatarDrawable.setInfo(user);
                imageReceiver.setForUserOrChat(user, avatarDrawable);
            } else {
                avatarDrawable.setInfo(0, "N", "P");
                imageReceiver.setImageBitmap(avatarDrawable);
            }
        }

        void setStyle(@NonNull NexusAvatarFrameStyle style) {
            this.style = style;
            invalidate();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            imageReceiver.onAttachedToWindow();
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            imageReceiver.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            super.onDraw(canvas);
            float size = Math.min(avatarSizePx, Math.min(getWidth(), getHeight()));
            float x = (getWidth() - size) * 0.5f;
            float y = (getHeight() - size) * 0.5f;
            imageReceiver.setImageCoords(x, y, size, size);
            imageReceiver.draw(canvas);
            NexusAvatarFrameRenderer.draw(canvas, x, y, size, size, 1f, style);
        }
    }

    private static final class PresetThumbnailView extends View {
        private final NexusAvatarFrameStyle style;
        private final Paint circlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        PresetThumbnailView(@NonNull Context context, @NonNull NexusAvatarFrameStyle style) {
            super(context);
            this.style = style;
            circlePaint.setColor(Theme.multAlpha(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText), 0.25f));
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            super.onDraw(canvas);
            float side = Math.min(getWidth(), getHeight());
            float avatarSize = side * 0.68f;
            float x = (getWidth() - avatarSize) * 0.5f;
            float y = (getHeight() - avatarSize) * 0.5f;
            canvas.drawCircle(getWidth() * 0.5f, getHeight() * 0.5f, avatarSize * 0.48f, circlePaint);
            NexusAvatarFrameRenderer.draw(canvas, x, y, avatarSize, avatarSize, 1f, style);
        }
    }
}
