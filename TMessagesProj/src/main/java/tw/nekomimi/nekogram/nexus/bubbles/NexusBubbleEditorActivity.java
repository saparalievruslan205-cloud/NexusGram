package tw.nekomimi.nekogram.nexus.bubbles;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.SeekBarView;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import tw.nekomimi.nekogram.nexus.fonts.NexusFontManager;

/**
 * Polished visual studio for Nexus message bubbles:
 * - Pinned live 4-bubble consecutive chat &amp; photo-exclusion preview with light/dark backdrop toggle.
 * - 2 scroll-preserving tabs: Presets (2-column gallery) and Editor (focused TikTok-style controls).
 */
public class NexusBubbleEditorActivity extends BaseFragment {

    private static final int MENU_RESET_CURRENT = 1;
    private static final int MENU_RESET_ALL = 2;

    private static final int TAB_PRESETS = 0;
    private static final int TAB_EDITOR = 1;

    private static final int PRESET_TARGET_PAIR = 0;
    private static final int PRESET_TARGET_OUT = 1;
    private static final int PRESET_TARGET_IN = 2;

    private static final int[] COLOR_PALETTE = new int[]{
            0xFF269BFF, 0xFF1D6FF2, 0xFF6366F1, 0xFF8B5CF6,
            0xFFEC4899, 0xFFFE2C55, 0xFFFF5E7E, 0xFFF97316,
            0xFF0D9488, 0xFF059669, 0xFF00C9D4, 0xFF1E293B,
            0xFF0F172A, 0xFFE9C396, 0xFFEEF2F7, 0xFFFFFFFF
    };

    private static final int[] ORNAMENT_VALUES = new int[]{
            NexusBubbleStyle.ORNAMENT_NONE,
            NexusBubbleStyle.ORNAMENT_GLOSS,
            NexusBubbleStyle.ORNAMENT_DOUBLE_FRAME,
            NexusBubbleStyle.ORNAMENT_FROST,
            NexusBubbleStyle.ORNAMENT_SPARKLES,
            NexusBubbleStyle.ORNAMENT_BOKEH,
            NexusBubbleStyle.ORNAMENT_CYBER_HUD,
            NexusBubbleStyle.ORNAMENT_MINECRAFT,
            NexusBubbleStyle.ORNAMENT_NEON_SCAN,
            NexusBubbleStyle.ORNAMENT_STARRY_SKY,
            NexusBubbleStyle.ORNAMENT_WAVES,
            NexusBubbleStyle.ORNAMENT_IRIDESCENT,
            NexusBubbleStyle.ORNAMENT_EMBERS
    };

    private int currentTab = TAB_PRESETS;
    private int presetTargetMode = PRESET_TARGET_PAIR;
    private boolean editingOutgoing = true;
    private boolean updatingControls;

    private NexusBubbleStyle outPreviewStyle;
    private NexusBubbleStyle inPreviewStyle;
    private NexusBubbleStyle editingStyle;

    // Preview
    private BubblePreviewView previewView;
    private TextView previewModeBtn;
    private TextView previewBackdropBtn;

    // Tabs
    private final TextView[] tabButtons = new TextView[2];
    private final ScrollView[] tabScrolls = new ScrollView[2];

    // Presets tab views
    private TextCheckCell enableCell;
    private LinearLayout presetTargetRow;
    private final TextView[] presetTargetButtons = new TextView[3];
    private final Map<String, PresetCardRefs> presetCards = new HashMap<>();

    // Editor tab views
    private TextCheckCell sameForBothCell;
    private LinearLayout editorTargetRow;
    private TextView editorOutTabBtn;
    private TextView editorInTabBtn;
    private ChipGroupHolder presetColorModeGroup;
    private ChipGroupHolder editorColorModeGroup;
    /** Color mode picked by hand, kept when another preset is chosen; -1 leaves every preset its own. */
    private int chosenColorMode = -1;
    private ChipGroupHolder tailModeGroup;
    private SliderRowHolder cornerRadiusSlider;
    private ChipGroupHolder fillTypeGroup;
    private ColorRowHolder primaryColorRow;
    private ColorRowHolder secondaryColorRow;
    private SliderRowHolder gradientAngleSlider;
    private SliderRowHolder opacitySlider;
    private ChipGroupHolder textColorModeGroup;
    private SliderRowHolder strokeWidthSlider;
    private ColorRowHolder strokeColorRow;
    private TextCheckCell glowCell;
    private ColorRowHolder glowColorRow;
    private TextCheckCell shadowCell;
    private ChipGroupHolder ornamentGroup;
    private TextCheckCell accentAutoCell;
    private ColorRowHolder accentColorRow;
    private LinearLayout customAssetsCard;
    private TextView clearStickerBtn;
    private TextView clearFrameBtn;
    private TextView clearDoodleBtn;

    private static final class PresetCardRefs {
        final LinearLayout card;
        final GradientDrawable bg;
        final MiniBubblePreviewView miniOut;
        final MiniBubblePreviewView miniIn;
        final TextView badge;
        final TextView title;

        PresetCardRefs(LinearLayout card, GradientDrawable bg, MiniBubblePreviewView miniOut, MiniBubblePreviewView miniIn, TextView badge, TextView title) {
            this.card = card;
            this.bg = bg;
            this.miniOut = miniOut;
            this.miniIn = miniIn;
            this.badge = badge;
            this.title = title;
        }
    }

    private static final class ChipGroupHolder {
        final View root;
        final TextView[] chips;

        ChipGroupHolder(View root, TextView[] chips) {
            this.root = root;
            this.chips = chips;
        }
    }

    private static final class ColorRowHolder {
        final View root;
        final View[] swatches;
        final GradientDrawable[] swatchDrawables;

        ColorRowHolder(View root, View[] swatches, GradientDrawable[] swatchDrawables) {
            this.root = root;
            this.swatches = swatches;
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

    private interface BooleanConsumer {
        void accept(boolean value);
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
        loadStylesFromConfig();

        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(LocaleController.getString(R.string.NexusBubbleStudioTitle));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_RESET_CURRENT) {
                    NexusBubbleStyle def = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_DEFAULT, editingOutgoing);
                    editingStyle = def.copy();
                    if (editingOutgoing || NexusBubbleConfig.isSameForBoth()) {
                        outPreviewStyle = def.copy();
                    } else {
                        inPreviewStyle = def.copy();
                    }
                    NexusBubbleConfig.setStyle(editingOutgoing, def);
                    notifyThemeUpdated();
                    syncUiFromState();
                    showBulletin(R.raw.info, LocaleController.getString(R.string.NexusBubbleResetDone));
                } else if (id == MENU_RESET_ALL) {
                    NexusBubbleStyle defOut = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_DEFAULT, true);
                    NexusBubbleStyle defIn = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_DEFAULT, false);
                    outPreviewStyle = defOut.copy();
                    inPreviewStyle = defIn.copy();
                    NexusBubbleConfig.setStylePair(defOut, defIn);
                    NexusBubbleConfig.setEnabled(false);
                    editingStyle = editingOutgoing ? outPreviewStyle.copy() : inPreviewStyle.copy();
                    notifyThemeUpdated();
                    syncUiFromState();
                    showBulletin(R.raw.info, LocaleController.getString(R.string.NexusBubbleResetDone));
                }
            }
        });
        ActionBarMenu menu = actionBar.createMenu();
        var moreItem = menu.addItem(0, R.drawable.ic_ab_other);
        moreItem.addSubItem(MENU_RESET_CURRENT, R.drawable.msg_reset, LocaleController.getString(R.string.NexusBubbleResetStyle));
        moreItem.addSubItem(MENU_RESET_ALL, R.drawable.msg_delete, LocaleController.getString(R.string.NexusBubbleResetAll));

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));

        // 1. Pinned Live Preview Stage
        root.addView(buildPreviewStage(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 224));

        // 2. Clean 2-tab Bar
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
        syncUiFromState();

        fragmentView = root;
        return fragmentView;
    }

    private void loadStylesFromConfig() {
        outPreviewStyle = NexusBubbleConfig.getStyleCopy(true);
        inPreviewStyle = NexusBubbleConfig.getStyleCopy(false);
        if (NexusBubbleConfig.isSameForBoth()) {
            editingOutgoing = true;
        }
        editingStyle = editingOutgoing ? outPreviewStyle.copy() : inPreviewStyle.copy();
        if (chosenColorMode < 0 && outPreviewStyle.colorMode == NexusBubbleStyle.COLORS_THEME
                && inPreviewStyle.colorMode == NexusBubbleStyle.COLORS_THEME) {
            chosenColorMode = NexusBubbleStyle.COLORS_THEME;
        }
    }

    private void notifyThemeUpdated() {
        try {
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.didSetNewTheme, false);
        } catch (Throwable ignored) {
        }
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

    private void persistEditingStyle(boolean broadcast) {
        NexusBubbleStyle sanitized = editingStyle.copy().clamp();
        editingStyle = sanitized;
        if (NexusBubbleConfig.isSameForBoth() || editingOutgoing) {
            outPreviewStyle = sanitized.copy();
        } else {
            inPreviewStyle = sanitized.copy();
        }
        if (broadcast) {
            boolean wasEnabled = NexusBubbleConfig.isEnabled();
            if (!wasEnabled && sanitized.isCustomized()) {
                NexusBubbleConfig.setEnabled(true);
                if (enableCell != null) {
                    enableCell.setChecked(true);
                }
            }
            NexusBubbleConfig.setStyle(editingOutgoing, sanitized);
            notifyThemeUpdated();
        }
        if (previewView != null) {
            previewView.invalidate();
        }
    }

    private void selectTab(int tab) {
        currentTab = tab;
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
        previewView = new BubblePreviewView(context);
        stage.addView(previewView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        LinearLayout pills = new LinearLayout(context);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        pills.setGravity(Gravity.CENTER_VERTICAL);

        previewModeBtn = createOverlayPill(context, LocaleController.getString(R.string.NexusBubblePreviewModeChat));
        previewModeBtn.setOnClickListener(v -> {
            previewView.togglePhotoMode();
            updatePreviewPills();
        });
        pills.addView(previewModeBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 28, 0, 0, 6, 0));

        previewBackdropBtn = createOverlayPill(context, "🌙");
        previewBackdropBtn.setOnClickListener(v -> {
            previewView.toggleBackdrop();
            updatePreviewPills();
        });
        pills.addView(previewBackdropBtn, LayoutHelper.createLinear(34, 28));

        stage.addView(pills, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP | Gravity.END, 0, 8, 10, 0));
        updatePreviewPills();
        return stage;
    }

    private void updatePreviewPills() {
        if (previewView == null) {
            return;
        }
        previewModeBtn.setText(LocaleController.getString(
                previewView.showPhotoMode ? R.string.NexusBubblePreviewModePhoto : R.string.NexusBubblePreviewModeChat
        ));
        previewBackdropBtn.setText(previewView.darkBackdrop ? "🌙" : "☀️");
    }

    private TextView createOverlayPill(@NonNull Context context, @NonNull String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        tv.setTypeface(AndroidUtilities.bold());
        tv.setTextColor(0xFFFFFFFF);
        tv.setPadding(AndroidUtilities.dp(10), 0, AndroidUtilities.dp(10), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(14));
        bg.setColor(0x88000000);
        bg.setStroke(AndroidUtilities.dp(1), 0x33FFFFFF);
        tv.setBackground(bg);
        return tv;
    }

    private View buildTabBar(@NonNull Context context) {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        bar.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(5), AndroidUtilities.dp(10), AndroidUtilities.dp(5));

        String[] titles = new String[]{
                LocaleController.getString(R.string.NexusBubbleTabPresets),
                LocaleController.getString(R.string.NexusBubbleTabEditor)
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

        LinearLayout topCard = createCard(context, 0, 4, 0, 6);
        enableCell = new TextCheckCell(context);
        enableCell.setBackground(Theme.getSelectorDrawable(false));
        enableCell.setTextAndCheck(LocaleController.getString(R.string.NexusBubbleEnable), NexusBubbleConfig.isEnabled(), false);
        enableCell.setOnClickListener(v -> {
            boolean next = !NexusBubbleConfig.isEnabled();
            if (next && !outPreviewStyle.isCustomized() && !inPreviewStyle.isCustomized()) {
                NexusBubbleStyle out = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_TIKTOK_BLUE, true);
                NexusBubbleStyle in = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_TIKTOK_BLUE, false);
                outPreviewStyle = out.copy();
                inPreviewStyle = in.copy();
                editingStyle = editingOutgoing ? out.copy() : in.copy();
                NexusBubbleConfig.setStylePair(out, in);
            }
            NexusBubbleConfig.setEnabled(next);
            notifyThemeUpdated();
            syncUiFromState();
        });
        topCard.addView(enableCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        presetTargetRow = new LinearLayout(context);
        presetTargetRow.setOrientation(LinearLayout.HORIZONTAL);
        presetTargetRow.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(2), AndroidUtilities.dp(12), AndroidUtilities.dp(6));
        String[] targetTitles = new String[]{
                LocaleController.getString(R.string.NexusBubbleTargetPair),
                LocaleController.getString(R.string.NexusBubbleTabOutgoing),
                LocaleController.getString(R.string.NexusBubbleTabIncoming)
        };
        for (int i = 0; i < 3; i++) {
            final int mode = i;
            TextView btn = new TextView(context);
            btn.setText(targetTitles[i]);
            btn.setGravity(Gravity.CENTER);
            btn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
            btn.setSingleLine(true);
            btn.setEllipsize(TextUtils.TruncateAt.END);
            btn.setPadding(AndroidUtilities.dp(6), AndroidUtilities.dp(6), AndroidUtilities.dp(6), AndroidUtilities.dp(6));
            btn.setOnClickListener(v -> {
                presetTargetMode = mode;
                if (mode == PRESET_TARGET_OUT) {
                    editingOutgoing = true;
                    editingStyle = NexusBubbleConfig.getStyleCopy(true);
                } else if (mode == PRESET_TARGET_IN) {
                    editingOutgoing = false;
                    editingStyle = NexusBubbleConfig.getStyleCopy(false);
                }
                syncUiFromState();
            });
            presetTargetButtons[i] = btn;
            presetTargetRow.addView(btn, LayoutHelper.createLinear(0, 34, 1f, i == 0 ? 0 : 4, 0, i == 2 ? 0 : 4, 0));
        }
        topCard.addView(presetTargetRow);

        presetColorModeGroup = createChipGroup(context, LocaleController.getString(R.string.NexusBubbleColors),
                new String[]{
                        LocaleController.getString(R.string.NexusBubbleColorsFixed),
                        LocaleController.getString(R.string.NexusBubbleColorsDayNight),
                        LocaleController.getString(R.string.NexusBubbleColorsTheme)
                }, this::applyColorMode);
        presetColorModeGroup.root.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(4), AndroidUtilities.dp(14), AndroidUtilities.dp(8));
        topCard.addView(presetColorModeGroup.root);
        container.addView(topCard);

        // 2-column preset gallery
        LinearLayout galleryHeaderCard = createCard(context, 12, 10, 12, 12);
        galleryHeaderCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusBubbleSectionPresets)));

        presetCards.clear();
        String[] presets = NexusBubbleStyle.BUILT_IN_PRESETS;
        for (int i = 0; i < presets.length; i += 2) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(createPresetGridCard(context, presets[i]), LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 0, 4, 4, 4));
            if (i + 1 < presets.length) {
                row.addView(createPresetGridCard(context, presets[i + 1]), LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 4, 4, 0, 4));
            } else {
                View spacer = new View(context);
                row.addView(spacer, LayoutHelper.createLinear(0, 1, 1f, 4, 4, 0, 4));
            }
            galleryHeaderCard.addView(row);
        }
        container.addView(galleryHeaderCard);
        return container;
    }

    private View createPresetGridCard(@NonNull Context context, @NonNull String presetId) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(8), AndroidUtilities.dp(10), AndroidUtilities.dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(14));
        card.setBackground(bg);

        // Header row with title + selected badge
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(context);
        title.setText(getPresetTitle(presetId));
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        title.setTypeface(AndroidUtilities.bold());
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        header.addView(title, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

        TextView badge = new TextView(context);
        badge.setText("✓");
        badge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        badge.setTypeface(AndroidUtilities.bold());
        badge.setGravity(Gravity.CENTER);
        badge.setTextColor(0xFFFFFFFF);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton));
        badge.setBackground(badgeBg);
        header.addView(badge, LayoutHelper.createLinear(18, 18, 4, 0, 0, 0));
        card.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 6));

        // Paired sample bubbles (incoming top, outgoing bottom)
        MiniBubblePreviewView miniIn = new MiniBubblePreviewView(context, presetId, false);
        MiniBubblePreviewView miniOut = new MiniBubblePreviewView(context, presetId, true);
        card.addView(miniIn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 34, 0, 0, 0, 3));
        card.addView(miniOut, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 34));

        card.setOnClickListener(v -> applyBuiltInPreset(presetId));
        presetCards.put(presetId, new PresetCardRefs(card, bg, miniOut, miniIn, badge, title));
        return card;
    }

    private void applyBuiltInPreset(@NonNull String presetId) {
        boolean isDefault = NexusBubbleStyle.PRESET_DEFAULT.equals(presetId);
        if (!isDefault && !NexusBubbleConfig.isEnabled()) {
            NexusBubbleConfig.setEnabled(true);
        }
        if (presetTargetMode == PRESET_TARGET_PAIR && !NexusBubbleConfig.isSameForBoth()) {
            NexusBubbleStyle out = createPresetInChosenColors(presetId, true);
            NexusBubbleStyle in = createPresetInChosenColors(presetId, false);
            outPreviewStyle = out.copy();
            inPreviewStyle = in.copy();
            editingStyle = editingOutgoing ? out.copy() : in.copy();
            NexusBubbleConfig.setStylePair(out, in);
        } else {
            boolean targetOut = NexusBubbleConfig.isSameForBoth() || (presetTargetMode == PRESET_TARGET_OUT) || (presetTargetMode == PRESET_TARGET_PAIR);
            editingOutgoing = targetOut;
            NexusBubbleStyle chosen = createPresetInChosenColors(presetId, targetOut);
            editingStyle = chosen.copy();
            if (targetOut || NexusBubbleConfig.isSameForBoth()) {
                outPreviewStyle = chosen.copy();
            } else {
                inPreviewStyle = chosen.copy();
            }
            NexusBubbleConfig.setStyle(targetOut, chosen);
        }
        notifyThemeUpdated();
        syncUiFromState();
    }

    @NonNull
    private NexusBubbleStyle createPresetInChosenColors(@NonNull String presetId, boolean isOut) {
        NexusBubbleStyle style = NexusBubbleStyle.createPreset(presetId, isOut);
        if (chosenColorMode >= 0) {
            style.colorMode = chosenColorMode;
        }
        return style;
    }

    private void applyColorMode(int mode) {
        if (updatingControls) {
            return;
        }
        chosenColorMode = mode;
        if (presetTargetMode == PRESET_TARGET_PAIR && !NexusBubbleConfig.isSameForBoth()) {
            outPreviewStyle.colorMode = mode;
            inPreviewStyle.colorMode = mode;
            editingStyle = (editingOutgoing ? outPreviewStyle : inPreviewStyle).copy();
            NexusBubbleConfig.setStylePair(outPreviewStyle, inPreviewStyle);
            notifyThemeUpdated();
        } else {
            editingStyle.colorMode = mode;
            persistEditingStyle(true);
        }
        syncUiFromState();
    }

    // ---- Tab 2: Editor ----

    private View buildEditorTab(@NonNull Context context) {
        LinearLayout container = createTabContent(context);

        LinearLayout targetCard = createCard(context, 0, 4, 0, 6);
        sameForBothCell = new TextCheckCell(context);
        sameForBothCell.setBackground(Theme.getSelectorDrawable(false));
        sameForBothCell.setTextAndCheck(LocaleController.getString(R.string.NexusBubbleSameForBoth), NexusBubbleConfig.isSameForBoth(), true);
        sameForBothCell.setOnClickListener(v -> {
            boolean next = !NexusBubbleConfig.isSameForBoth();
            NexusBubbleConfig.setSameForBoth(next);
            if (next) {
                editingOutgoing = true;
                presetTargetMode = PRESET_TARGET_OUT;
            }
            loadStylesFromConfig();
            notifyThemeUpdated();
            syncUiFromState();
        });
        targetCard.addView(sameForBothCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        editorTargetRow = new LinearLayout(context);
        editorTargetRow.setOrientation(LinearLayout.HORIZONTAL);
        editorTargetRow.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(6), AndroidUtilities.dp(12), AndroidUtilities.dp(6));
        editorOutTabBtn = new TextView(context);
        editorOutTabBtn.setText(LocaleController.getString(R.string.NexusBubbleTabOutgoing));
        editorOutTabBtn.setGravity(Gravity.CENTER);
        editorOutTabBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        editorOutTabBtn.setOnClickListener(v -> switchEditingSide(true));
        editorInTabBtn = new TextView(context);
        editorInTabBtn.setText(LocaleController.getString(R.string.NexusBubbleTabIncoming));
        editorInTabBtn.setGravity(Gravity.CENTER);
        editorInTabBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        editorInTabBtn.setOnClickListener(v -> switchEditingSide(false));
        editorTargetRow.addView(editorOutTabBtn, LayoutHelper.createLinear(0, 36, 1f, 0, 0, 4, 0));
        editorTargetRow.addView(editorInTabBtn, LayoutHelper.createLinear(0, 36, 1f, 4, 0, 0, 0));
        targetCard.addView(editorTargetRow);
        container.addView(targetCard);

        // Shape card
        LinearLayout shapeCard = createCard(context, 14, 12, 14, 12);
        shapeCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusBubbleSectionShape)));
        tailModeGroup = createChipGroup(context, LocaleController.getString(R.string.NexusBubbleTailMode),
                new String[]{
                        LocaleController.getString(R.string.NexusBubbleTailClassic),
                        LocaleController.getString(R.string.NexusBubbleTailNone),
                        LocaleController.getString(R.string.NexusBubbleTailCapsule),
                        LocaleController.getString(R.string.NexusBubbleTailCutCorners),
                        LocaleController.getString(R.string.NexusBubbleShapeCatEars),
                        LocaleController.getString(R.string.NexusBubbleShapeBearEars),
                        LocaleController.getString(R.string.NexusBubbleShapeCloud),
                        LocaleController.getString(R.string.NexusBubbleShapePixel),
                        LocaleController.getString(R.string.NexusBubbleShapeTicket),
                        LocaleController.getString(R.string.NexusBubbleShapeDiamond),
                        LocaleController.getString(R.string.NexusBubbleShapeWave),
                        LocaleController.getString(R.string.NexusBubbleShapeDrips),
                        LocaleController.getString(R.string.NexusBubbleShapeCrystal),
                        LocaleController.getString(R.string.NexusBubbleShapeStarlit)
                }, idx -> {
                    if (updatingControls) return;
                    editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
                    editingStyle.tailMode = idx;
                    persistEditingStyle(true);
                    syncUiFromState();
                });
        shapeCard.addView(tailModeGroup.root);
        cornerRadiusSlider = createSliderRow(context, LocaleController.getString(R.string.NexusBubbleCornerRadius),
                NexusBubbleStyle.MIN_CORNER_RADIUS_DP, NexusBubbleStyle.MAX_CORNER_RADIUS_DP,
                val -> val + " dp", (val, stop) -> {
                    if (updatingControls) return;
                    editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
                    editingStyle.cornerRadiusDp = val;
                    persistEditingStyle(stop);
                    if (stop) syncUiFromState();
                });
        shapeCard.addView(cornerRadiusSlider.root);
        container.addView(shapeCard);

        // Fill & Text card
        LinearLayout fillCard = createCard(context, 14, 12, 14, 12);
        fillCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusBubbleSectionFill)));
        fillTypeGroup = createChipGroup(context, LocaleController.getString(R.string.NexusBubbleFillType),
                new String[]{
                        LocaleController.getString(R.string.NexusBubbleFillTheme),
                        LocaleController.getString(R.string.NexusBubbleFillSolid),
                        LocaleController.getString(R.string.NexusBubbleFillGradient),
                        LocaleController.getString(R.string.NexusBubbleFillGlass)
                }, idx -> {
                    if (updatingControls) return;
                    editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
                    editingStyle.fillType = idx;
                    persistEditingStyle(true);
                    syncUiFromState();
                });
        fillCard.addView(fillTypeGroup.root);

        primaryColorRow = createColorRow(context, LocaleController.getString(R.string.NexusBubbleColorPrimary),
                () -> editingStyle.fillColor1, false, c -> {
                    editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
                    editingStyle.fillColor1 = c;
                    persistEditingStyle(true);
                    syncUiFromState();
                });
        fillCard.addView(primaryColorRow.root);

        secondaryColorRow = createColorRow(context, LocaleController.getString(R.string.NexusBubbleColorSecondary),
                () -> editingStyle.fillColor2, false, c -> {
                    editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
                    editingStyle.fillColor2 = c;
                    persistEditingStyle(true);
                    syncUiFromState();
                });
        fillCard.addView(secondaryColorRow.root);

        gradientAngleSlider = createSliderRow(context, LocaleController.getString(R.string.NexusBubbleGradientAngle),
                0, 360, val -> val + "°", (val, stop) -> {
                    if (updatingControls) return;
                    editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
                    editingStyle.gradientAngle = val;
                    persistEditingStyle(stop);
                });
        fillCard.addView(gradientAngleSlider.root);

        opacitySlider = createSliderRow(context, LocaleController.getString(R.string.NexusBubbleOpacity),
                NexusBubbleStyle.MIN_OPACITY_PERCENT, NexusBubbleStyle.MAX_OPACITY_PERCENT,
                val -> val + "%", (val, stop) -> {
                    if (updatingControls) return;
                    editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
                    editingStyle.opacityPercent = val;
                    persistEditingStyle(stop);
                });
        fillCard.addView(opacitySlider.root);

        textColorModeGroup = createChipGroup(context, LocaleController.getString(R.string.NexusBubbleTextColorMode),
                new String[]{
                        LocaleController.getString(R.string.NexusBubbleTextAuto),
                        LocaleController.getString(R.string.NexusBubbleTextTheme),
                        LocaleController.getString(R.string.NexusBubbleTextLight),
                        LocaleController.getString(R.string.NexusBubbleTextDark)
                }, idx -> {
                    if (updatingControls) return;
                    editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
                    editingStyle.textColorMode = idx;
                    persistEditingStyle(true);
                    syncUiFromState();
                });
        fillCard.addView(textColorModeGroup.root);

        editorColorModeGroup = createChipGroup(context, LocaleController.getString(R.string.NexusBubbleColors),
                new String[]{
                        LocaleController.getString(R.string.NexusBubbleColorsFixed),
                        LocaleController.getString(R.string.NexusBubbleColorsDayNight),
                        LocaleController.getString(R.string.NexusBubbleColorsTheme)
                }, this::applyColorMode);
        fillCard.addView(editorColorModeGroup.root);
        container.addView(fillCard);

        // Border & Decor card
        LinearLayout effectsCard = createCard(context, 14, 12, 14, 12);
        effectsCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusBubbleSectionEffects)));

        strokeWidthSlider = createSliderRow(context, LocaleController.getString(R.string.NexusBubbleStrokeWidth),
                0, Math.round(NexusBubbleStyle.MAX_STROKE_WIDTH_DP * 10f),
                val -> String.format(Locale.US, "%.1f dp", val / 10f), (val, stop) -> {
                    if (updatingControls) return;
                    editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
                    editingStyle.strokeWidthDp = val / 10f;
                    persistEditingStyle(stop);
                    if (stop) syncUiFromState();
                });
        effectsCard.addView(strokeWidthSlider.root);

        strokeColorRow = createColorRow(context, LocaleController.getString(R.string.NexusBubbleStrokeColor),
                () -> editingStyle.strokeColor, true, c -> {
                    editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
                    editingStyle.strokeColor = c;
                    persistEditingStyle(true);
                    syncUiFromState();
                });
        effectsCard.addView(strokeColorRow.root);

        glowCell = new TextCheckCell(context);
        glowCell.setBackground(Theme.getSelectorDrawable(false));
        glowCell.setTextAndCheck(LocaleController.getString(R.string.NexusBubbleGlow), editingStyle.glowEnabled, true);
        glowCell.setOnClickListener(v -> {
            editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
            editingStyle.glowEnabled = !editingStyle.glowEnabled;
            persistEditingStyle(true);
            syncUiFromState();
        });
        effectsCard.addView(glowCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, -14, 4, -14, 0));

        glowColorRow = createColorRow(context, LocaleController.getString(R.string.NexusBubbleGlowColor),
                () -> editingStyle.glowColor, true, c -> {
                    editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
                    editingStyle.glowColor = c;
                    persistEditingStyle(true);
                    syncUiFromState();
                });
        effectsCard.addView(glowColorRow.root);

        shadowCell = new TextCheckCell(context);
        shadowCell.setBackground(Theme.getSelectorDrawable(false));
        shadowCell.setTextAndCheck(LocaleController.getString(R.string.NexusBubbleShadow), editingStyle.shadowEnabled, false);
        shadowCell.setOnClickListener(v -> {
            editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
            editingStyle.shadowEnabled = !editingStyle.shadowEnabled;
            persistEditingStyle(true);
            syncUiFromState();
        });
        effectsCard.addView(shadowCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, -14, 0, -14, 4));

        ornamentGroup = createChipGroup(context, LocaleController.getString(R.string.NexusBubbleSectionFinish),
                new String[]{
                        LocaleController.getString(R.string.NexusBubbleOrnamentNone),
                        LocaleController.getString(R.string.NexusBubbleFinishGloss),
                        LocaleController.getString(R.string.NexusBubbleFinishDoubleFrame),
                        LocaleController.getString(R.string.NexusBubbleFinishFrost),
                        LocaleController.getString(R.string.NexusBubbleFinishSparkles),
                        LocaleController.getString(R.string.NexusBubbleFinishBokeh),
                        LocaleController.getString(R.string.NexusBubbleFinishCyber),
                        LocaleController.getString(R.string.NexusBubbleFinishMinecraft),
                        LocaleController.getString(R.string.NexusBubbleFinishNeonScan),
                        LocaleController.getString(R.string.NexusBubbleFinishStarrySky),
                        LocaleController.getString(R.string.NexusBubbleFinishWaves),
                        LocaleController.getString(R.string.NexusBubbleFinishIridescent),
                        LocaleController.getString(R.string.NexusBubbleFinishEmbers)
                }, idx -> {
                    if (updatingControls) return;
                    editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
                    editingStyle.ornamentType = ORNAMENT_VALUES[idx];
                    persistEditingStyle(true);
                    syncUiFromState();
                });
        effectsCard.addView(ornamentGroup.root);

        accentAutoCell = new TextCheckCell(context);
        accentAutoCell.setBackground(Theme.getSelectorDrawable(false));
        accentAutoCell.setTextAndCheck(LocaleController.getString(R.string.NexusBubbleAccentAuto), editingStyle.accentColorAuto, false);
        accentAutoCell.setOnClickListener(v -> {
            editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
            boolean nextAuto = !editingStyle.accentColorAuto;
            if (!nextAuto) {
                int currentAuto = editingStyle.resolveAccentColor(0xFF3B82F6);
                if (editingStyle.accentColor == 0xFFFFFFFF || (editingStyle.accentColor >>> 24) < 0x40) {
                    editingStyle.accentColor = currentAuto;
                }
            }
            editingStyle.accentColorAuto = nextAuto;
            persistEditingStyle(true);
            syncUiFromState();
        });
        effectsCard.addView(accentAutoCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, -14, 2, -14, 0));

        accentColorRow = createColorRow(context, LocaleController.getString(R.string.NexusBubbleAccentColor),
                () -> editingStyle.accentColor, false, c -> {
                    editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
                    editingStyle.accentColorAuto = false;
                    editingStyle.accentColor = c;
                    persistEditingStyle(true);
                    syncUiFromState();
                });
        effectsCard.addView(accentColorRow.root);
        container.addView(effectsCard);

        customAssetsCard = createCard(context, 14, 12, 14, 12);
        customAssetsCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusBubbleSectionCustomMedia)));
        clearStickerBtn = createDangerPillButton(context, LocaleController.getString(R.string.NexusBubbleClearSticker));
        clearStickerBtn.setOnClickListener(v -> {
            editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
            editingStyle.customStickerPath = null;
            persistEditingStyle(true);
            syncUiFromState();
        });
        customAssetsCard.addView(clearStickerBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, 0, 2, 0, 6));

        clearFrameBtn = createDangerPillButton(context, LocaleController.getString(R.string.NexusBubbleClearFrame));
        clearFrameBtn.setOnClickListener(v -> {
            editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
            editingStyle.customFramePath = null;
            persistEditingStyle(true);
            syncUiFromState();
        });
        customAssetsCard.addView(clearFrameBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, 0, 0, 0, 6));

        clearDoodleBtn = createDangerPillButton(context, LocaleController.getString(R.string.NexusBubbleClearDoodle));
        clearDoodleBtn.setOnClickListener(v -> {
            editingStyle.presetId = NexusBubbleStyle.PRESET_CUSTOM;
            editingStyle.customDoodlePath = null;
            persistEditingStyle(true);
            syncUiFromState();
        });
        customAssetsCard.addView(clearDoodleBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, 0, 0, 0, 2));
        container.addView(customAssetsCard);

        return container;
    }

    private void switchEditingSide(boolean out) {
        if (editingOutgoing == out) {
            return;
        }
        editingOutgoing = out;
        editingStyle = NexusBubbleConfig.getStyleCopy(out);
        syncUiFromState();
    }

    // ---- In-place State Sync (zero scroll jump) ----

    private void syncUiFromState() {
        updatingControls = true;
        try {
            boolean enabled = NexusBubbleConfig.isEnabled();
            boolean sameForBoth = NexusBubbleConfig.isSameForBoth();
            if (enableCell != null) {
                enableCell.setChecked(enabled);
            }
            if (sameForBothCell != null) {
                sameForBothCell.setChecked(sameForBoth);
            }
            if (presetTargetRow != null) {
                presetTargetRow.setVisibility(sameForBoth ? View.GONE : View.VISIBLE);
                for (int i = 0; i < 3; i++) {
                    styleButton(presetTargetButtons[i], i == presetTargetMode);
                }
            }
            if (editorTargetRow != null) {
                editorTargetRow.setVisibility(sameForBoth ? View.GONE : View.VISIBLE);
                styleButton(editorOutTabBtn, editingOutgoing);
                styleButton(editorInTabBtn, !editingOutgoing);
            }

            // Preset gallery selection highlight
            int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
            int cardBgColor = Theme.getColor(Theme.key_windowBackgroundGray);
            String activeId;
            if (presetTargetMode == PRESET_TARGET_PAIR && !sameForBoth) {
                activeId = outPreviewStyle.presetId.equals(inPreviewStyle.presetId) ? outPreviewStyle.presetId : "";
            } else {
                activeId = editingStyle.presetId;
            }
            for (Map.Entry<String, PresetCardRefs> entry : presetCards.entrySet()) {
                boolean selected = enabled && entry.getKey().equals(activeId)
                        || (!enabled && NexusBubbleStyle.PRESET_DEFAULT.equals(entry.getKey()));
                PresetCardRefs refs = entry.getValue();
                refs.bg.setColor(selected ? ColorUtils.setAlphaComponent(accent, 28) : ColorUtils.setAlphaComponent(cardBgColor, 170));
                refs.bg.setStroke(AndroidUtilities.dp(selected ? 2 : 1), selected ? accent : 0x22888888);
                refs.badge.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
                refs.miniOut.invalidate();
                refs.miniIn.invalidate();
            }

            boolean pair = presetTargetMode == PRESET_TARGET_PAIR && !sameForBoth;
            if (presetColorModeGroup != null) {
                updateChipGroup(presetColorModeGroup, pair && outPreviewStyle.colorMode != inPreviewStyle.colorMode
                        ? -1 : (pair ? outPreviewStyle : editingStyle).colorMode);
            }

            // Editor controls
            if (tailModeGroup != null) {
                // Colors taken from the theme can't be picked by hand.
                boolean ownColors = editingStyle.colorMode != NexusBubbleStyle.COLORS_THEME;
                updateChipGroup(editorColorModeGroup, editingStyle.colorMode);
                textColorModeGroup.root.setVisibility(editingStyle.colorMode == NexusBubbleStyle.COLORS_FIXED ? View.VISIBLE : View.GONE);
                updateChipGroup(tailModeGroup, editingStyle.tailMode);
                boolean showCornerRadius = editingStyle.tailMode == NexusBubbleStyle.TAIL_CLASSIC
                        || editingStyle.tailMode == NexusBubbleStyle.TAIL_NONE
                        || editingStyle.tailMode == NexusBubbleStyle.TAIL_CUT_CORNERS
                        || editingStyle.tailMode == NexusBubbleStyle.TAIL_CAT_EARS
                        || editingStyle.tailMode == NexusBubbleStyle.TAIL_BEAR_EARS;
                cornerRadiusSlider.root.setVisibility(showCornerRadius ? View.VISIBLE : View.GONE);
                cornerRadiusSlider.setValue(editingStyle.cornerRadiusDp);
                updateChipGroup(fillTypeGroup, editingStyle.fillType);

                boolean showColor1 = ownColors && editingStyle.fillType != NexusBubbleStyle.FILL_THEME_DEFAULT;
                boolean showColor2 = ownColors && (editingStyle.fillType == NexusBubbleStyle.FILL_GRADIENT
                        || editingStyle.fillType == NexusBubbleStyle.FILL_TRANSPARENT_GLASS);
                boolean showAngle = editingStyle.fillType == NexusBubbleStyle.FILL_GRADIENT;
                primaryColorRow.root.setVisibility(showColor1 ? View.VISIBLE : View.GONE);
                secondaryColorRow.root.setVisibility(showColor2 ? View.VISIBLE : View.GONE);
                gradientAngleSlider.root.setVisibility(showAngle ? View.VISIBLE : View.GONE);

                updateColorRow(primaryColorRow, editingStyle.fillColor1);
                updateColorRow(secondaryColorRow, editingStyle.fillColor2);
                gradientAngleSlider.setValue(editingStyle.gradientAngle);
                opacitySlider.setValue(editingStyle.opacityPercent);
                updateChipGroup(textColorModeGroup, editingStyle.textColorMode);

                strokeWidthSlider.setValue(Math.round(editingStyle.strokeWidthDp * 10f));
                strokeColorRow.root.setVisibility(ownColors && editingStyle.strokeWidthDp > 0.01f ? View.VISIBLE : View.GONE);
                updateColorRow(strokeColorRow, editingStyle.strokeColor);

                glowCell.setChecked(editingStyle.glowEnabled);
                glowColorRow.root.setVisibility(ownColors && editingStyle.glowEnabled ? View.VISIBLE : View.GONE);
                updateColorRow(glowColorRow, editingStyle.glowColor);

                shadowCell.setChecked(editingStyle.shadowEnabled);
                int ornamentIdx = 0;
                for (int i = 0; i < ORNAMENT_VALUES.length; i++) {
                    if (ORNAMENT_VALUES[i] == editingStyle.ornamentType) {
                        ornamentIdx = i;
                        break;
                    }
                }
                updateChipGroup(ornamentGroup, ornamentIdx);

                accentAutoCell.setChecked(editingStyle.accentColorAuto);
                accentAutoCell.setVisibility(ownColors ? View.VISIBLE : View.GONE);
                accentColorRow.root.setVisibility(ownColors && !editingStyle.accentColorAuto ? View.VISIBLE : View.GONE);
                updateColorRow(accentColorRow, editingStyle.accentColor);
            }

            if (customAssetsCard != null) {
                boolean hasSticker = editingStyle.customStickerPath != null;
                boolean hasFrame = editingStyle.customFramePath != null;
                boolean hasDoodle = editingStyle.customDoodlePath != null;
                clearStickerBtn.setVisibility(hasSticker ? View.VISIBLE : View.GONE);
                clearFrameBtn.setVisibility(hasFrame ? View.VISIBLE : View.GONE);
                clearDoodleBtn.setVisibility(hasDoodle ? View.VISIBLE : View.GONE);
                customAssetsCard.setVisibility(hasSticker || hasFrame || hasDoodle ? View.VISIBLE : View.GONE);
            }

            if (previewView != null) {
                previewView.invalidate();
            }
        } finally {
            updatingControls = false;
        }
    }

    // ---- Custom Color Picker Dialog ----

    private void showCustomColorDialog(@NonNull Context context, int initialColor, boolean preserveAlpha, @NonNull IntConsumer onApply) {
        final int alpha = preserveAlpha
                ? (Color.alpha(initialColor) < 0x40 ? 0xCC : Color.alpha(initialColor))
                : 0xFF;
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
        wrap.addView(previewSwatch, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 46, 0, 0, 0, 12));

        EditTextBoldCursor hexInput = createDialogEditText(context);
        hexInput.setHint(LocaleController.getString(R.string.NexusBubbleHexHint));
        hexInput.setSingleLine(true);
        hexInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        hexInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});
        wrap.addView(hexInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

        final SliderRowHolder[] sliders = new SliderRowHolder[3];
        Runnable applyVisuals = () -> {
            int color = Color.argb(alpha, rgb[0], rgb[1], rgb[2]);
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
                swatchBg.setColor(Color.argb(alpha, rgb[0], rgb[1], rgb[2]));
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
                            swatchBg.setColor(Color.argb(alpha, rgb[0], rgb[1], rgb[2]));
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
        builder.setTitle(LocaleController.getString(R.string.NexusBubbleCustomColor));
        builder.setView(wrap);
        builder.setPositiveButton(LocaleController.getString(R.string.OK), (d, w) ->
                onApply.accept(Color.argb(alpha, rgb[0], rgb[1], rgb[2])));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    // ---- UI Builders ----

    private LinearLayout createTabContent(@NonNull Context context) {
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(10), AndroidUtilities.dp(12), AndroidUtilities.dp(24));
        return content;
    }

    private TextView createDangerPillButton(@NonNull Context context, @NonNull String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        tv.setTypeface(AndroidUtilities.bold());
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        int red = Theme.getColor(Theme.key_text_RedRegular);
        tv.setTextColor(red);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(10));
        bg.setColor(ColorUtils.setAlphaComponent(red, 24));
        tv.setBackground(bg);
        return tv;
    }

    private LinearLayout createCard(@NonNull Context context, int padL, int padT, int padR, int padB) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(AndroidUtilities.dp(padL), AndroidUtilities.dp(padT), AndroidUtilities.dp(padR), AndroidUtilities.dp(padB));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        bg.setCornerRadius(AndroidUtilities.dp(14));
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = AndroidUtilities.dp(10);
        card.setLayoutParams(lp);
        return card;
    }

    private TextView createSectionHeader(@NonNull Context context, @NonNull String title) {
        TextView tv = new TextView(context);
        tv.setText(title);
        tv.setTypeface(AndroidUtilities.bold());
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        tv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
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

    private void styleButton(@NonNull TextView tv, boolean active) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(10));
        int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
        if (active) {
            bg.setColor(accent);
            tv.setTextColor(0xFFFFFFFF);
        } else {
            bg.setColor(ColorUtils.setAlphaComponent(accent, 26));
            tv.setTextColor(accent);
        }
        tv.setBackground(bg);
    }

    private SliderRowHolder createSliderRow(
            @NonNull Context context,
            @NonNull String title,
            int min,
            int max,
            @NonNull ValueFormatter formatter,
            @NonNull SliderConsumer onChange
    ) {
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

    private ChipGroupHolder createChipGroup(
            @NonNull Context context,
            @Nullable String label,
            @NonNull String[] items,
            @NonNull IntConsumer onSelect
    ) {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, AndroidUtilities.dp(4), 0, AndroidUtilities.dp(6));

        if (label != null) {
            TextView tv = new TextView(context);
            tv.setText(label);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            tv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            tv.setPadding(0, 0, 0, AndroidUtilities.dp(5));
            wrap.addView(tv);
        }

        HorizontalScrollView hsv = new HorizontalScrollView(context);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView[] chips = new TextView[items.length];
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            TextView chip = new TextView(context);
            chip.setText(items[i]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            chip.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(7), AndroidUtilities.dp(12), AndroidUtilities.dp(7));
            chip.setOnClickListener(v -> onSelect.accept(idx));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = AndroidUtilities.dp(6);
            row.addView(chip, lp);
            chips[i] = chip;
        }
        hsv.addView(row);
        wrap.addView(hsv);
        return new ChipGroupHolder(wrap, chips);
    }

    private void updateChipGroup(@NonNull ChipGroupHolder holder, int selectedIdx) {
        for (int i = 0; i < holder.chips.length; i++) {
            styleButton(holder.chips[i], i == selectedIdx);
        }
    }

    private ColorRowHolder createColorRow(
            @NonNull Context context,
            @NonNull String label,
            @NonNull IntSupplier currentColorSupplier,
            boolean preserveAlpha,
            @NonNull IntConsumer onPick
    ) {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, AndroidUtilities.dp(4), 0, AndroidUtilities.dp(6));

        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        tv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        tv.setPadding(0, 0, 0, AndroidUtilities.dp(5));
        wrap.addView(tv);

        HorizontalScrollView hsv = new HorizontalScrollView(context);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        // "+" Custom color button
        TextView customBtn = new TextView(context);
        customBtn.setText("+");
        customBtn.setGravity(Gravity.CENTER);
        customBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        customBtn.setTypeface(AndroidUtilities.bold());
        customBtn.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton));
        GradientDrawable customBg = new GradientDrawable();
        customBg.setShape(GradientDrawable.OVAL);
        customBg.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton), 26));
        customBg.setStroke(AndroidUtilities.dp(1), ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton), 96));
        customBtn.setBackground(customBg);
        customBtn.setOnClickListener(v -> showCustomColorDialog(context, currentColorSupplier.get(), preserveAlpha, onPick));
        LinearLayout.LayoutParams plusLp = new LinearLayout.LayoutParams(AndroidUtilities.dp(30), AndroidUtilities.dp(30));
        plusLp.rightMargin = AndroidUtilities.dp(8);
        row.addView(customBtn, plusLp);

        View[] swatches = new View[COLOR_PALETTE.length];
        GradientDrawable[] drawables = new GradientDrawable[COLOR_PALETTE.length];
        for (int i = 0; i < COLOR_PALETTE.length; i++) {
            final int c = COLOR_PALETTE[i];
            View v = new View(context);
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(c);
            v.setBackground(gd);
            v.setOnClickListener(view -> {
                int picked = c;
                if (preserveAlpha) {
                    int curAlpha = Color.alpha(currentColorSupplier.get());
                    if (curAlpha > 0) {
                        picked = ColorUtils.setAlphaComponent(c, curAlpha);
                    }
                }
                onPick.accept(picked);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(AndroidUtilities.dp(30), AndroidUtilities.dp(30));
            lp.rightMargin = AndroidUtilities.dp(8);
            row.addView(v, lp);
            swatches[i] = v;
            drawables[i] = gd;
        }
        hsv.addView(row);
        wrap.addView(hsv);
        return new ColorRowHolder(wrap, swatches, drawables);
    }

    private void updateColorRow(@NonNull ColorRowHolder holder, int selectedColor) {
        int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
        for (int i = 0; i < COLOR_PALETTE.length; i++) {
            boolean isSel = (COLOR_PALETTE[i] & 0x00FFFFFF) == (selectedColor & 0x00FFFFFF);
            holder.swatchDrawables[i].setStroke(AndroidUtilities.dp(isSel ? 3 : 1), isSel ? accent : 0x55888888);
        }
    }

    private interface IntSupplier {
        int get();
    }

    @NonNull
    public static String getPresetTitle(@NonNull String presetId) {
        switch (presetId) {
            case NexusBubbleStyle.PRESET_TIKTOK_BLUE:
                return LocaleController.getString(R.string.NexusBubblePresetTikTokBlue);
            case NexusBubbleStyle.PRESET_TIKTOK_PULSE:
                return LocaleController.getString(R.string.NexusBubblePresetTikTokPulse);
            case NexusBubbleStyle.PRESET_SUNSET:
                return LocaleController.getString(R.string.NexusBubblePresetSunset);
            case NexusBubbleStyle.PRESET_MINT:
                return LocaleController.getString(R.string.NexusBubblePresetMint);
            case NexusBubbleStyle.PRESET_CAPYBARA:
                return LocaleController.getString(R.string.NexusBubblePresetCapybara);
            case NexusBubbleStyle.PRESET_CAT_EARS:
                return LocaleController.getString(R.string.NexusBubblePresetCatEars);
            case NexusBubbleStyle.PRESET_WINTER:
                return LocaleController.getString(R.string.NexusBubblePresetWinter);
            case NexusBubbleStyle.PRESET_SAKURA:
                return LocaleController.getString(R.string.NexusBubblePresetSakura);
            case NexusBubbleStyle.PRESET_PIXEL_RPG:
                return LocaleController.getString(R.string.NexusBubblePresetPixelRpg);
            case NexusBubbleStyle.PRESET_CYBER_HUD:
                return LocaleController.getString(R.string.NexusBubblePresetCyberHud);
            case NexusBubbleStyle.PRESET_GLASS:
                return LocaleController.getString(R.string.NexusBubblePresetGlass);
            case NexusBubbleStyle.PRESET_MINECRAFT:
                return LocaleController.getString(R.string.NexusBubblePresetMinecraft);
            case NexusBubbleStyle.PRESET_AURORA:
                return LocaleController.getString(R.string.NexusBubblePresetAurora);
            case NexusBubbleStyle.PRESET_ROYAL_GOLD:
                return LocaleController.getString(R.string.NexusBubblePresetRoyalGold);
            case NexusBubbleStyle.PRESET_CRIMSON_DEMON:
                return LocaleController.getString(R.string.NexusBubblePresetCrimson);
            case NexusBubbleStyle.PRESET_VAPORWAVE:
                return LocaleController.getString(R.string.NexusBubblePresetVaporwave);
            case NexusBubbleStyle.PRESET_MATCHA:
                return LocaleController.getString(R.string.NexusBubblePresetMatcha);
            case NexusBubbleStyle.PRESET_LAVENDER_CLOUD:
                return LocaleController.getString(R.string.NexusBubblePresetLavender);
            case NexusBubbleStyle.PRESET_MATRIX:
                return LocaleController.getString(R.string.NexusBubblePresetMatrix);
            case NexusBubbleStyle.PRESET_TICKET_VIP:
                return LocaleController.getString(R.string.NexusBubblePresetTicketVip);
            case NexusBubbleStyle.PRESET_STARRY_NIGHT:
                return LocaleController.getString(R.string.NexusBubblePresetStarryNight);
            case NexusBubbleStyle.PRESET_OCEAN:
                return LocaleController.getString(R.string.NexusBubblePresetOcean);
            case NexusBubbleStyle.PRESET_HOLOGRAM:
                return LocaleController.getString(R.string.NexusBubblePresetHologram);
            case NexusBubbleStyle.PRESET_LAVA:
                return LocaleController.getString(R.string.NexusBubblePresetLava);
            case NexusBubbleStyle.PRESET_CUSTOM:
                return LocaleController.getString(R.string.NexusBubblePresetCustom);
            case NexusBubbleStyle.PRESET_DEFAULT:
            default:
                return LocaleController.getString(R.string.NexusBubblePresetDefault);
        }
    }

    // ---- Zero-allocation Live Preview Views ----

    private final class BubblePreviewView extends View {
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint photoPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint photoAccentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint timeBadgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint timePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint badgeTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Rect bubbleRect = new Rect();
        private final RectF photoRectF = new RectF();
        private final RectF badgeRectF = new RectF();
        private final Path photoPath = new Path();
        private final NexusBubbleStyle defaultIn = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_DEFAULT, false);
        private final NexusBubbleStyle defaultOut = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_DEFAULT, true);

        boolean darkBackdrop = Theme.isCurrentThemeDark();
        boolean showPhotoMode = false;

        private int lastW;
        private int lastH;
        private boolean lastDark;

        BubblePreviewView(@NonNull Context context) {
            super(context);
            textPaint.setTextSize(AndroidUtilities.dp(13));
            timePaint.setTextSize(AndroidUtilities.dp(10));
            badgeTextPaint.setTextSize(AndroidUtilities.dp(10));
            badgeTextPaint.setTypeface(AndroidUtilities.bold());
            photoAccentPaint.setColor(0x66FFFFFF);
            timeBadgePaint.setColor(0x77000000);
        }

        void toggleBackdrop() {
            darkBackdrop = !darkBackdrop;
            invalidate();
        }

        void togglePhotoMode() {
            showPhotoMode = !showPhotoMode;
            invalidate();
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            if (w != lastW || h != lastH || lastDark != darkBackdrop) {
                lastW = w;
                lastH = h;
                lastDark = darkBackdrop;
                int[] colors = darkBackdrop
                        ? new int[]{0xFF121B2B, 0xFF1E2D45, 0xFF162235}
                        : new int[]{0xFFE6EEF6, 0xFFD9E6F2, 0xFFEDF3F8};
                bgPaint.setShader(new LinearGradient(0f, 0f, w, h, colors, null, Shader.TileMode.CLAMP));
                photoPaint.setShader(new LinearGradient(0f, 0f, AndroidUtilities.dp(148), AndroidUtilities.dp(86),
                        new int[]{0xFF38BDF8, 0xFF818CF8, 0xFFF472B6}, null, Shader.TileMode.CLAMP));
            }
            canvas.drawRect(0, 0, w, h, bgPaint);

            boolean enabled = NexusBubbleConfig.isEnabled();
            boolean sameForBoth = NexusBubbleConfig.isSameForBoth();
            NexusBubbleStyle activeOut = enabled ? outPreviewStyle : defaultOut;
            NexusBubbleStyle activeIn = enabled ? (sameForBoth ? outPreviewStyle : inPreviewStyle) : defaultIn;

            // The colors of the current theme, or typical ones for the opposite time of day
            boolean ownTheme = darkBackdrop == Theme.isCurrentThemeDark();
            int inFallback = ownTheme ? Theme.getColor(Theme.key_chat_inBubble) : darkBackdrop ? 0xFF222D3D : 0xFFFFFFFF;
            int outFallback = ownTheme ? Theme.getColor(Theme.key_chat_outBubble) : darkBackdrop ? 0xFF2B5278 : 0xFFEEFFDE;
            int outFallbackEnd = ownTheme ? Theme.getColor(Theme.key_chat_outBubbleGradient1) : 0;
            int accent = Theme.getColor(Theme.key_chat_messagePanelSend);
            activeOut = activeOut.resolveForTheme(true, darkBackdrop, outFallback, outFallbackEnd, accent);
            activeIn = activeIn.resolveForTheme(false, darkBackdrop, inFallback, 0, accent);

            int padX = AndroidUtilities.dp(14);
            int bubbleW = Math.min(w - padX * 4, AndroidUtilities.dp(248));
            int gap = AndroidUtilities.dp(4);

            if (showPhotoMode) {
                // 1. Incoming custom text bubble
                int y = AndroidUtilities.dp(36);
                int bh = AndroidUtilities.dp(40);
                bubbleRect.set(padX, y, padX + bubbleW, y + bh);
                NexusBubbleRenderer.drawBubble(canvas, bubbleRect, false, false, false, false, false, false, 255, inFallback, null, null, null, 0, activeIn);
                drawSampleText(canvas, bubbleRect, false, activeIn, inFallback,
                        LocaleController.getString(R.string.NexusBubblePreviewIncoming), "12:40");

                // 2. Outgoing stock rounded photo placeholder (ZERO custom bubble applied!)
                y += bh + AndroidUtilities.dp(8);
                int photoW = AndroidUtilities.dp(148);
                int photoH = AndroidUtilities.dp(74);
                float photoLeft = w - padX - photoW;
                photoRectF.set(0, 0, photoW, photoH);
                photoPath.rewind();
                float pr = AndroidUtilities.dp(16);
                photoPath.addRoundRect(photoRectF, pr, pr, Path.Direction.CW);
                canvas.save();
                canvas.translate(photoLeft, y);
                canvas.save();
                canvas.translate(0f, AndroidUtilities.dp(1));
                timeBadgePaint.setColor(0x28000000);
                canvas.drawPath(photoPath, timeBadgePaint);
                canvas.restore();
                canvas.drawPath(photoPath, photoPaint);

                canvas.save();
                canvas.clipPath(photoPath);
                canvas.drawCircle(AndroidUtilities.dp(34), AndroidUtilities.dp(24), AndroidUtilities.dp(12), photoAccentPaint);
                canvas.restore();

                String photoLabel = LocaleController.getString(R.string.NexusBubblePreviewPhotoLabel);
                float labelW = badgeTextPaint.measureText(photoLabel);
                badgeRectF.set(
                        AndroidUtilities.dp(8),
                        photoH - AndroidUtilities.dp(24),
                        AndroidUtilities.dp(20) + labelW,
                        photoH - AndroidUtilities.dp(6)
                );
                timeBadgePaint.setColor(0x78000000);
                canvas.drawRoundRect(badgeRectF, AndroidUtilities.dp(9), AndroidUtilities.dp(9), timeBadgePaint);
                badgeTextPaint.setColor(0xFFFFFFFF);
                canvas.drawText(photoLabel, badgeRectF.left + AndroidUtilities.dp(6), badgeRectF.bottom - AndroidUtilities.dp(5), badgeTextPaint);
                canvas.restore();

                // 3. Outgoing custom text bubble right below photo
                y += photoH + AndroidUtilities.dp(8);
                bubbleRect.set(w - padX - bubbleW, y, w - padX, y + bh);
                NexusBubbleRenderer.drawBubble(canvas, bubbleRect, true, false, false, false, false, false, 255, outFallback, null, null, null, 0, activeOut);
                drawSampleText(canvas, bubbleRect, true, activeOut, outFallback,
                        LocaleController.getString(R.string.NexusBubblePreviewOutgoing2), "12:41 ✓✓");
            } else {
                int bh = AndroidUtilities.dp(39);
                int y = AndroidUtilities.dp(38);

                // Incoming #1 (first in sequence -> consistent unified silhouette)
                bubbleRect.set(padX, y, padX + Math.round(bubbleW * 0.88f), y + bh);
                NexusBubbleRenderer.drawBubble(canvas, bubbleRect, false, false, false, true, false, false, 255, inFallback, null, null, null, 0, activeIn);
                drawSampleText(canvas, bubbleRect, false, activeIn, inFallback,
                        LocaleController.getString(R.string.NexusBubblePreviewIncoming), "12:40");

                // Incoming #2 (continuation -> identical silhouette, cleanly separated)
                y += bh + gap;
                bubbleRect.set(padX, y, padX + bubbleW, y + bh);
                NexusBubbleRenderer.drawBubble(canvas, bubbleRect, false, false, true, false, false, false, 255, inFallback, null, null, null, 0, activeIn);
                drawSampleText(canvas, bubbleRect, false, activeIn, inFallback,
                        LocaleController.getString(R.string.NexusBubblePreviewIncoming2), "12:40");

                // Outgoing #1 (first in sequence -> consistent unified silhouette)
                y += bh + AndroidUtilities.dp(10);
                bubbleRect.set(w - padX - bubbleW, y, w - padX, y + bh);
                NexusBubbleRenderer.drawBubble(canvas, bubbleRect, true, false, false, true, false, false, 255, outFallback, null, null, null, 0, activeOut);
                drawSampleText(canvas, bubbleRect, true, activeOut, outFallback,
                        LocaleController.getString(R.string.NexusBubblePreviewOutgoing), "12:41 ✓✓");

                // Outgoing #2 (continuation -> identical silhouette, cleanly separated)
                y += bh + gap;
                bubbleRect.set(w - padX - Math.round(bubbleW * 0.86f), y, w - padX, y + bh);
                NexusBubbleRenderer.drawBubble(canvas, bubbleRect, true, false, true, false, false, false, 255, outFallback, null, null, null, 0, activeOut);
                drawSampleText(canvas, bubbleRect, true, activeOut, outFallback,
                        LocaleController.getString(R.string.NexusBubblePreviewOutgoing2), "12:41 ✓✓");
            }
        }

        private void drawSampleText(
                @NonNull Canvas canvas,
                @NonNull Rect bounds,
                boolean isOut,
                @NonNull NexusBubbleStyle style,
                int fallbackBg,
                @NonNull String message,
                @NonNull String time
        ) {
            NexusBubbleStyle.TextColors resolved = style.resolveTextColors(fallbackBg, darkBackdrop);
            int textColor;
            int timeColor;
            if (resolved != null) {
                textColor = resolved.textColor;
                timeColor = resolved.timeColor;
            } else {
                boolean dark = ColorUtils.calculateLuminance(fallbackBg) < 0.45;
                textColor = dark ? 0xFFF8FAFC : 0xFF18181B;
                timeColor = ColorUtils.setAlphaComponent(textColor, 165);
            }
            textPaint.setColor(textColor);
            timePaint.setColor(timeColor);

            float startX = bounds.left + AndroidUtilities.dp(isOut ? 13 : 19);
            float timeW = timePaint.measureText(time);
            float endX = bounds.right - AndroidUtilities.dp(isOut ? 18 : 12);
            float maxTextW = Math.max(AndroidUtilities.dp(24), endX - startX - timeW - AndroidUtilities.dp(8));
            CharSequence clipped = TextUtils.ellipsize(message, textPaint, maxTextW, TextUtils.TruncateAt.END);
            float textY = bounds.centerY() + AndroidUtilities.dp(4.5f);
            canvas.drawText(clipped, 0, clipped.length(), startX, textY, textPaint);
            canvas.drawText(time, endX - timeW, textY + AndroidUtilities.dp(1.5f), timePaint);
        }
    }

    private final class MiniBubblePreviewView extends View {
        private final String presetId;
        private final boolean isOut;
        private final Rect rect = new Rect();
        private final RectF barRect = new RectF();
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        MiniBubblePreviewView(@NonNull Context context, @NonNull String presetId, boolean isOut) {
            super(context);
            this.presetId = presetId;
            this.isOut = isOut;
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            int insetL = AndroidUtilities.dp(isOut ? 10 : 2);
            int insetR = AndroidUtilities.dp(isOut ? 2 : 10);
            int insetY = AndroidUtilities.dp(2);
            rect.set(insetL, insetY, Math.max(insetL + 16, w - insetR), Math.max(insetY + 12, h - insetY));
            boolean dark = Theme.isCurrentThemeDark();
            int fallback = Theme.getColor(isOut ? Theme.key_chat_outBubble : Theme.key_chat_inBubble);
            NexusBubbleStyle style = createPresetInChosenColors(presetId, isOut).resolveForTheme(isOut, dark, fallback,
                    isOut ? Theme.getColor(Theme.key_chat_outBubbleGradient1) : 0, Theme.getColor(Theme.key_chat_messagePanelSend));
            NexusBubbleRenderer.drawBubble(canvas, rect, isOut, false, false, false, false, false, 255, fallback, null, null, null, 0, style);

            NexusBubbleStyle.TextColors tc = style.resolveTextColors(fallback, dark);
            int barColor = tc != null ? tc.textColor : (ColorUtils.calculateLuminance(fallback) < 0.45 ? 0xFFFFFFFF : 0xFF18181B);
            barPaint.setColor(ColorUtils.setAlphaComponent(barColor, 140));
            float barLeft = rect.left + AndroidUtilities.dp(isOut ? 11 : 17);
            float barRight = rect.right - AndroidUtilities.dp(isOut ? 17 : 11);
            if (barRight > barLeft + AndroidUtilities.dp(10)) {
                float cy = rect.centerY();
                barRect.set(barLeft, cy - AndroidUtilities.dp(2), barRight, cy + AndroidUtilities.dp(2));
                canvas.drawRoundRect(barRect, AndroidUtilities.dp(2), AndroidUtilities.dp(2), barPaint);
            }
        }
    }
}
