package tw.nekomimi.nekogram.nexus.fonts;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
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
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Nexus Font Studio: global app-wide font switcher with 11 classic fonts,
 * universal {@code .ttf} / {@code .otf} / {@code .ttc} / {@code .zip} importer,
 * weight badge detection, rename/delete management, and a live chat + UI preview stage.
 */
public class NexusFontEditorActivity extends BaseFragment {

    private static final int MENU_RESET_ID = 1;
    private static final int REQUEST_IMPORT_FONT = 4581;
    private static final int TAB_CLASSIC = 0;
    private static final int TAB_IMPORTED = 1;

    private boolean destroyed;
    private int asyncGen;

    private final TextView[] tabButtons = new TextView[2];
    private final ScrollView[] tabScrolls = new ScrollView[2];

    // Live preview refs
    private TextView previewSenderView;
    private TextView previewMsg1View;
    private TextView previewTime1View;
    private TextView previewMsg2View;
    private TextView previewTime2View;
    private TextView previewUiRowView;

    // Classic tab cards
    private final Map<NexusFontConfig.BuiltInFont, FontCardRefs> classicCards = new HashMap<>();

    // Imported tab refs
    private LinearLayout importedListContainer;
    private TextView emptyImportedView;
    private TextCheckCell monoCheckCell;

    private static final class FontCardRefs {
        final LinearLayout card;
        final TextView badge;
        final GradientDrawable bg;

        FontCardRefs(LinearLayout card, TextView badge, GradientDrawable bg) {
            this.card = card;
            this.badge = badge;
            this.bg = bg;
        }
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(LocaleController.getString(R.string.NexusFontStudioTitle));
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

        // 1. Pinned live chat + UI preview card
        root.addView(buildPreviewStage(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        // 2. Clean 2-tab bar (Classic / Imported)
        root.addView(buildTabBar(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 46));

        // 3. Scroll-preserving tab bodies
        FrameLayout tabContainer = new FrameLayout(context);
        tabScrolls[TAB_CLASSIC] = wrapInScroll(context, buildClassicTab(context));
        tabScrolls[TAB_IMPORTED] = wrapInScroll(context, buildImportedTab(context));
        for (int i = 0; i < 2; i++) {
            tabContainer.addView(tabScrolls[i], LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        }
        root.addView(tabContainer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));

        selectTab(NexusFontConfig.getActiveCustomFont() != null ? TAB_IMPORTED : TAB_CLASSIC);
        refreshAll(context);

        fragmentView = root;
        return fragmentView;
    }

    @Override
    public void onFragmentDestroy() {
        destroyed = true;
        asyncGen++;
        super.onFragmentDestroy();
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
            bg.setCornerRadius(dp(10));
            bg.setColor(active ? ColorUtils.setAlphaComponent(accent, 28) : Color.TRANSPARENT);
            tabButtons[i].setBackground(bg);
        }
    }

    private View buildPreviewStage(@NonNull Context context) {
        FrameLayout wrap = new FrameLayout(context);
        wrap.setPadding(dp(12), dp(10), dp(12), dp(10));
        wrap.setTag(R.id.nexus_font_ignore_tag, Boolean.TRUE);

        LinearLayout stage = new LinearLayout(context);
        stage.setOrientation(LinearLayout.VERTICAL);
        stage.setPadding(dp(12), dp(12), dp(12), dp(10));
        GradientDrawable stageBg = new GradientDrawable();
        stageBg.setCornerRadius(dp(16));
        boolean dark = Theme.isCurrentThemeDark();
        stageBg.setColor(dark ? 0xFF152030 : 0xFFDFE8F3);
        stage.setBackground(stageBg);

        // Incoming bubble preview
        LinearLayout inBubble = new LinearLayout(context);
        inBubble.setOrientation(LinearLayout.VERTICAL);
        inBubble.setPadding(dp(12), dp(7), dp(12), dp(7));
        GradientDrawable inBg = new GradientDrawable();
        inBg.setCornerRadius(dp(14));
        inBg.setColor(Theme.getColor(Theme.key_chat_inBubble));
        inBubble.setBackground(inBg);

        previewSenderView = new TextView(context);
        previewSenderView.setText(LocaleController.getString(R.string.NexusFontPreviewSender));
        previewSenderView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        previewSenderView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText));
        inBubble.addView(previewSenderView);

        previewMsg1View = new TextView(context);
        previewMsg1View.setText(LocaleController.getString(R.string.NexusFontPreviewMsg1));
        previewMsg1View.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14.5f);
        previewMsg1View.setTextColor(Theme.getColor(Theme.key_chat_messageTextIn));
        inBubble.addView(previewMsg1View);

        previewTime1View = new TextView(context);
        previewTime1View.setText("12:44");
        previewTime1View.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10.5f);
        previewTime1View.setTextColor(Theme.getColor(Theme.key_chat_inTimeText));
        previewTime1View.setGravity(Gravity.END);
        inBubble.addView(previewTime1View);
        stage.addView(inBubble, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.START, 0, 0, 42, 6));

        // Outgoing bubble preview (mixed italic + bold + digits)
        LinearLayout outBubble = new LinearLayout(context);
        outBubble.setOrientation(LinearLayout.VERTICAL);
        outBubble.setPadding(dp(12), dp(7), dp(12), dp(7));
        GradientDrawable outBg = new GradientDrawable();
        outBg.setCornerRadius(dp(14));
        outBg.setColor(Theme.getColor(Theme.key_chat_outBubble));
        outBubble.setBackground(outBg);

        previewMsg2View = new TextView(context);
        String msg2 = LocaleController.getString(R.string.NexusFontPreviewMsg2);
        SpannableStringBuilder ssb = new SpannableStringBuilder(msg2);
        int commaIdx = msg2.indexOf(',');
        if (commaIdx > 0) {
            ssb.setSpan(new StyleSpan(Typeface.ITALIC), 0, commaIdx, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int nextSpace = msg2.indexOf(' ', commaIdx + 2);
            if (nextSpace > commaIdx + 2) {
                ssb.setSpan(new StyleSpan(Typeface.BOLD), commaIdx + 2, nextSpace, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        previewMsg2View.setText(ssb);
        previewMsg2View.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14.5f);
        previewMsg2View.setTextColor(Theme.getColor(Theme.key_chat_messageTextOut));
        outBubble.addView(previewMsg2View);

        previewTime2View = new TextView(context);
        previewTime2View.setText("12:45 ✓✓");
        previewTime2View.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10.5f);
        previewTime2View.setTextColor(Theme.getColor(Theme.key_chat_outTimeText));
        previewTime2View.setGravity(Gravity.END);
        outBubble.addView(previewTime2View);
        stage.addView(outBubble, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.END, 42, 0, 0, 8));

        // Mini UI row preview
        previewUiRowView = new TextView(context);
        previewUiRowView.setText(LocaleController.getString(R.string.NexusFontPreviewUiRow));
        previewUiRowView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f);
        previewUiRowView.setTextColor(dark ? 0xCCFFFFFF : 0xB8182230);
        previewUiRowView.setGravity(Gravity.CENTER);
        previewUiRowView.setSingleLine(true);
        previewUiRowView.setEllipsize(TextUtils.TruncateAt.END);
        previewUiRowView.setPadding(dp(10), dp(6), dp(10), dp(6));
        GradientDrawable uiBg = new GradientDrawable();
        uiBg.setCornerRadius(dp(10));
        uiBg.setColor(dark ? 0x44000000 : 0x66FFFFFF);
        previewUiRowView.setBackground(uiBg);
        stage.addView(previewUiRowView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        wrap.addView(stage, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        return wrap;
    }

    private View buildTabBar(@NonNull Context context) {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        bar.setPadding(dp(10), dp(5), dp(10), dp(5));

        String[] titles = new String[]{
                LocaleController.getString(R.string.NexusFontTabClassic),
                LocaleController.getString(R.string.NexusFontTabImported)
        };
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            TextView tv = new TextView(context);
            tv.setText(titles[i]);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setOnClickListener(v -> selectTab(idx));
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

    private View buildClassicTab(@NonNull Context context) {
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(12), dp(10), dp(12), dp(24));

        classicCards.clear();
        // Pin System Default right at the top for quick reset
        addBuiltInCard(context, container, NexusFontConfig.BuiltInFont.SYSTEM);

        NexusFontConfig.FontCategory[] orderedCategories = new NexusFontConfig.FontCategory[]{
                NexusFontConfig.FontCategory.GAMING_PIXEL,
                NexusFontConfig.FontCategory.CYBER_SCIFI,
                NexusFontConfig.FontCategory.FANTASY_RPG,
                NexusFontConfig.FontCategory.STYLIZED,
                NexusFontConfig.FontCategory.CLASSIC
        };
        for (NexusFontConfig.FontCategory category : orderedCategories) {
            boolean headerAdded = false;
            for (NexusFontConfig.BuiltInFont font : NexusFontConfig.BuiltInFont.values()) {
                if (font == NexusFontConfig.BuiltInFont.SYSTEM || font.category != category) {
                    continue;
                }
                if (!headerAdded) {
                    TextView sectionHeader = new TextView(context);
                    sectionHeader.setText(getCategoryDisplayName(category));
                    sectionHeader.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
                    sectionHeader.setTypeface(AndroidUtilities.bold());
                    sectionHeader.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
                    sectionHeader.setPadding(dp(4), dp(8), dp(4), dp(6));
                    container.addView(sectionHeader, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
                    headerAdded = true;
                }
                addBuiltInCard(context, container, font);
            }
        }
        return container;
    }

    private void addBuiltInCard(@NonNull Context context, @NonNull LinearLayout container, @NonNull NexusFontConfig.BuiltInFont font) {
        FontCardRefs refs = createFontSpecimenCard(
                context,
                getBuiltInFontDisplayName(font),
                NexusFontManager.getPreviewTypefaceForBuiltIn(font),
                null,
                v -> {
                    NexusFontConfig.setActiveBuiltInFont(font);
                    applyAndNotify(getBuiltInFontDisplayName(font), context);
                },
                null,
                null
        );
        classicCards.put(font, refs);
        container.addView(refs.card);
    }

    @NonNull
    private static String getCategoryDisplayName(@NonNull NexusFontConfig.FontCategory category) {
        switch (category) {
            case GAMING_PIXEL:
                return LocaleController.getString(R.string.NexusFontCatGaming);
            case CYBER_SCIFI:
                return LocaleController.getString(R.string.NexusFontCatCyber);
            case FANTASY_RPG:
                return LocaleController.getString(R.string.NexusFontCatFantasy);
            case STYLIZED:
                return LocaleController.getString(R.string.NexusFontCatStylized);
            case CLASSIC:
            default:
                return LocaleController.getString(R.string.NexusFontCatClassic);
        }
    }

    private View buildImportedTab(@NonNull Context context) {
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(12), dp(10), dp(12), dp(24));

        // Import card
        LinearLayout importCard = new LinearLayout(context);
        importCard.setOrientation(LinearLayout.VERTICAL);
        importCard.setPadding(dp(14), dp(14), dp(14), dp(12));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setCornerRadius(dp(14));
        cardBg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        importCard.setBackground(cardBg);

        TextView importBtn = new TextView(context);
        importBtn.setText(LocaleController.getString(R.string.NexusFontImportButton));
        importBtn.setGravity(Gravity.CENTER);
        importBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f);
        importBtn.setTypeface(AndroidUtilities.bold());
        importBtn.setTextColor(Color.WHITE);
        importBtn.setSingleLine(true);
        importBtn.setEllipsize(TextUtils.TruncateAt.END);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setCornerRadius(dp(12));
        btnBg.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton));
        importBtn.setBackground(btnBg);
        importBtn.setOnClickListener(v -> launchFontFilePicker());
        importCard.addView(importBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 0, 0, 0, 10));

        TextView hintView = new TextView(context);
        hintView.setText(LocaleController.getString(R.string.NexusFontImportHint));
        hintView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        hintView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
        importCard.addView(hintView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        container.addView(importCard, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        // Monospace toggle card
        LinearLayout monoCard = new LinearLayout(context);
        monoCard.setOrientation(LinearLayout.VERTICAL);
        monoCard.setPadding(0, dp(2), 0, dp(8));
        GradientDrawable monoBg = new GradientDrawable();
        monoBg.setCornerRadius(dp(14));
        monoBg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        monoCard.setBackground(monoBg);

        monoCheckCell = new TextCheckCell(context);
        monoCheckCell.setBackground(Theme.getSelectorDrawable(false));
        monoCheckCell.setTextAndCheck(
                LocaleController.getString(R.string.NexusFontApplyMonospace),
                NexusFontConfig.isApplyToMonospace(),
                false
        );
        monoCheckCell.setOnClickListener(v -> {
            boolean next = !NexusFontConfig.isApplyToMonospace();
            NexusFontConfig.setApplyToMonospace(next);
            monoCheckCell.setChecked(next);
            NexusFontManager.applyFontChangeGlobally(getParentActivity());
            refreshAll(context);
        });
        monoCard.addView(monoCheckCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView monoInfo = new TextView(context);
        monoInfo.setText(LocaleController.getString(R.string.NexusFontApplyMonospaceInfo));
        monoInfo.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f);
        monoInfo.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
        monoInfo.setPadding(dp(20), 0, dp(20), dp(4));
        monoCard.addView(monoInfo);
        container.addView(monoCard, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        // Imported list
        emptyImportedView = new TextView(context);
        emptyImportedView.setText(LocaleController.getString(R.string.NexusFontNoImportedTitle)
                + "\n" + LocaleController.getString(R.string.NexusFontNoImportedDesc));
        emptyImportedView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f);
        emptyImportedView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
        emptyImportedView.setGravity(Gravity.CENTER);
        emptyImportedView.setPadding(dp(20), dp(28), dp(20), dp(28));
        container.addView(emptyImportedView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        importedListContainer = new LinearLayout(context);
        importedListContainer.setOrientation(LinearLayout.VERTICAL);
        container.addView(importedListContainer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        return container;
    }

    private FontCardRefs createFontSpecimenCard(
            @NonNull Context context,
            @NonNull String title,
            @NonNull Typeface specimenTypeface,
            @Nullable String subtitleMeta,
            @NonNull View.OnClickListener onClick,
            @Nullable View.OnClickListener onRename,
            @Nullable View.OnClickListener onDelete) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(11), dp(14), dp(11));
        card.setTag(R.id.nexus_font_ignore_tag, Boolean.TRUE);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        card.setLayoutParams(lp);
        card.setOnClickListener(onClick);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView nameView = new TextView(context);
        nameView.setText(title);
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14.5f);
        nameView.setTypeface(specimenTypeface, Typeface.BOLD);
        nameView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        nameView.setSingleLine(true);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        nameView.setTag(R.id.nexus_font_ignore_tag, Boolean.TRUE);
        header.addView(nameView, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

        TextView badge = new TextView(context);
        badge.setText(LocaleController.getString(R.string.NexusFontActiveBadge));
        badge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f);
        badge.setTypeface(AndroidUtilities.bold());
        int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
        badge.setTextColor(accent);
        badge.setPadding(dp(8), dp(2), dp(8), dp(2));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(dp(8));
        badgeBg.setColor(ColorUtils.setAlphaComponent(accent, 26));
        badge.setBackground(badgeBg);
        header.addView(badge, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 6, 0, 0, 0));

        if (onRename != null) {
            ImageView editIcon = new ImageView(context);
            editIcon.setImageResource(R.drawable.msg_edit);
            editIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            editIcon.setColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon));
            editIcon.setContentDescription(LocaleController.getString(R.string.NexusFontRename));
            editIcon.setOnClickListener(onRename);
            header.addView(editIcon, LayoutHelper.createLinear(32, 32, 6, 0, 0, 0));
        }

        if (onDelete != null) {
            ImageView delIcon = new ImageView(context);
            delIcon.setImageResource(R.drawable.msg_delete);
            delIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            delIcon.setColorFilter(Theme.getColor(Theme.key_text_RedRegular));
            delIcon.setContentDescription(LocaleController.getString(R.string.NexusFontDelete));
            delIcon.setOnClickListener(onDelete);
            header.addView(delIcon, LayoutHelper.createLinear(32, 32, 4, 0, 0, 0));
        }

        card.addView(header);

        TextView sampleView = new TextView(context);
        sampleView.setText(LocaleController.getString(R.string.NexusFontSampleText));
        sampleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        sampleView.setTypeface(specimenTypeface);
        sampleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        sampleView.setSingleLine(true);
        sampleView.setEllipsize(TextUtils.TruncateAt.END);
        sampleView.setTag(R.id.nexus_font_ignore_tag, Boolean.TRUE);
        card.addView(sampleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));

        if (!TextUtils.isEmpty(subtitleMeta)) {
            TextView metaView = new TextView(context);
            metaView.setText(subtitleMeta);
            metaView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11.5f);
            metaView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
            metaView.setSingleLine(true);
            metaView.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(metaView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 3, 0, 0));
        }

        return new FontCardRefs(card, badge, bg);
    }

    private void refreshAll(@NonNull Context context) {
        String activeId = NexusFontConfig.getActiveFontId();
        int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
        int cardBg = Theme.getColor(Theme.key_windowBackgroundWhite);

        // Update preview stage in the active font
        Typeface regular = NexusFontManager.getRegularTypeface();
        Typeface medium = NexusFontManager.getMediumTypeface();
        if (previewSenderView != null) {
            previewSenderView.setTypeface(medium);
            previewMsg1View.setTypeface(regular);
            previewTime1View.setTypeface(regular);
            previewMsg2View.setTypeface(regular);
            previewTime2View.setTypeface(regular);
            previewUiRowView.setTypeface(medium);
        }

        // Update classic cards
        for (Map.Entry<NexusFontConfig.BuiltInFont, FontCardRefs> entry : classicCards.entrySet()) {
            boolean selected = entry.getKey().id.equals(activeId);
            FontCardRefs refs = entry.getValue();
            refs.badge.setVisibility(selected ? View.VISIBLE : View.GONE);
            refs.bg.setColor(cardBg);
            refs.bg.setStroke(selected ? dp(1.8f) : 0, selected ? accent : Color.TRANSPARENT);
        }

        if (monoCheckCell != null) {
            monoCheckCell.setChecked(NexusFontConfig.isApplyToMonospace());
        }

        // Rebuild imported font cards
        if (importedListContainer != null) {
            importedListContainer.removeAllViews();
            List<NexusFontConfig.CustomFontEntry> customFonts = NexusFontConfig.getCustomFonts();
            emptyImportedView.setVisibility(customFonts.isEmpty() ? View.VISIBLE : View.GONE);
            for (NexusFontConfig.CustomFontEntry entry : customFonts) {
                boolean selected = entry.id.equals(activeId);
                String meta = buildWeightBadges(entry);
                FontCardRefs refs = createFontSpecimenCard(
                        context,
                        entry.displayName,
                        NexusFontManager.getPreviewTypefaceForCustom(entry),
                        meta,
                        v -> {
                            NexusFontConfig.setActiveCustomFont(entry.id);
                            applyAndNotify(entry.displayName, context);
                        },
                        v -> showRenameDialog(context, entry),
                        v -> confirmDeleteFont(context, entry)
                );
                refs.badge.setVisibility(selected ? View.VISIBLE : View.GONE);
                refs.bg.setColor(cardBg);
                refs.bg.setStroke(selected ? dp(1.8f) : 0, selected ? accent : Color.TRANSPARENT);
                importedListContainer.addView(refs.card);
            }
        }
    }

    @NonNull
    private static String buildWeightBadges(@NonNull NexusFontConfig.CustomFontEntry entry) {
        StringBuilder sb = new StringBuilder();
        sb.append(LocaleController.getString(R.string.NexusFontWeightRegular));
        if (!TextUtils.isEmpty(entry.boldPath)) {
            sb.append(" · ").append(LocaleController.getString(R.string.NexusFontWeightBold));
        }
        if (!TextUtils.isEmpty(entry.italicPath)) {
            sb.append(" · ").append(LocaleController.getString(R.string.NexusFontWeightItalic));
        }
        if (!TextUtils.isEmpty(entry.boldItalicPath)) {
            sb.append(" · ").append(LocaleController.getString(R.string.NexusFontWeightBoldItalic));
        }
        return sb.toString();
    }

    private void applyAndNotify(@NonNull String displayName, @NonNull Context context) {
        NexusFontManager.applyFontChangeGlobally(getParentActivity());
        refreshAll(context);
        showBulletin(R.raw.contact_check,
                LocaleController.formatString(R.string.NexusFontAppliedToast, displayName));
    }

    private void launchFontFilePicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, REQUEST_IMPORT_FONT);
        } catch (Throwable e) {
            FileLog.e("NexusFontEditorActivity file picker failed", e);
            showBulletin(R.raw.error, LocaleController.getString(R.string.NexusFontImportError));
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_IMPORT_FONT || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        final Context appContext = activity.getApplicationContext();
        final Uri uri = data.getData();
        final int gen = asyncGen;
        Utilities.globalQueue.postRunnable(() -> {
            NexusFontImporter.ImportResult res = NexusFontImporter.importFromUri(appContext, uri);
            AndroidUtilities.runOnUIThread(() -> {
                if (destroyed || gen != asyncGen || getParentActivity() == null) {
                    return;
                }
                if (!res.isSuccess()) {
                    showBulletin(R.raw.error, LocaleController.getString(R.string.NexusFontImportError));
                    return;
                }
                NexusFontConfig.CustomFontEntry first = res.importedEntries.get(0);
                NexusFontConfig.setActiveCustomFont(first.id);
                NexusFontManager.evictPreviewCache(null);
                NexusFontManager.applyFontChangeGlobally(getParentActivity());
                selectTab(TAB_IMPORTED);
                refreshAll(getParentActivity());
                if (res.importedEntries.size() == 1) {
                    showBulletin(R.raw.contact_check,
                            LocaleController.formatString(R.string.NexusFontImportedToast, first.displayName));
                } else {
                    showBulletin(R.raw.contact_check,
                            LocaleController.formatString(R.string.NexusFontImportedMultipleToast, res.importedEntries.size()));
                }
            });
        });
    }

    private void showRenameDialog(@NonNull Context context, @NonNull NexusFontConfig.CustomFontEntry entry) {
        EditTextBoldCursor input = new EditTextBoldCursor(context);
        input.setText(entry.displayName);
        input.setSelection(entry.displayName.length());
        input.setHint(LocaleController.getString(R.string.NexusFontRenameHint));
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        input.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        input.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, getResourceProvider()));
        input.setCursorColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        input.setCursorSize(dp(20));
        input.setCursorWidth(1.5f);

        FrameLayout wrap = new FrameLayout(context);
        wrap.setPadding(dp(22), dp(8), dp(22), dp(4));
        wrap.addView(input, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.NexusFontRename));
        builder.setView(wrap);
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.OK), (d, w) -> {
            String newName = input.getText() != null ? input.getText().toString().trim() : "";
            if (!newName.isEmpty() && NexusFontConfig.renameCustomFont(entry.id, newName)) {
                refreshAll(context);
            }
        });
        showDialog(builder.create());
    }

    private void confirmDeleteFont(@NonNull Context context, @NonNull NexusFontConfig.CustomFontEntry entry) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.NexusFontDeleteConfirmTitle));
        builder.setMessage(LocaleController.formatString(R.string.NexusFontDeleteConfirmMsg, entry.displayName));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.Delete), (d, w) -> {
            boolean wasActive = NexusFontConfig.deleteCustomFont(entry.id);
            NexusFontManager.evictPreviewCache(entry.id);
            if (wasActive) {
                NexusFontManager.applyFontChangeGlobally(getParentActivity());
            }
            refreshAll(context);
        });
        showDialog(builder.create());
    }

    private void confirmReset(@NonNull Context context) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.NexusFontResetConfirmTitle));
        builder.setMessage(LocaleController.getString(R.string.NexusFontResetConfirmMsg));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.Reset), (d, w) -> {
            NexusFontConfig.resetToDefaults();
            NexusFontManager.applyFontChangeGlobally(getParentActivity());
            refreshAll(context);
            showBulletin(R.raw.ic_delete, LocaleController.getString(R.string.NexusFontResetDone));
        });
        showDialog(builder.create());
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

    @NonNull
    public static String getActiveFontDisplayName() {
        NexusFontConfig.CustomFontEntry custom = NexusFontConfig.getActiveCustomFont();
        if (custom != null) {
            return custom.displayName;
        }
        NexusFontConfig.BuiltInFont builtIn = NexusFontConfig.getActiveBuiltInFont();
        return getBuiltInFontDisplayName(builtIn != null ? builtIn : NexusFontConfig.BuiltInFont.SYSTEM);
    }

    @NonNull
    public static String getBuiltInFontDisplayName(@NonNull NexusFontConfig.BuiltInFont font) {
        switch (font) {
            case ROBOTO_CLASSIC:
                return LocaleController.getString(R.string.NexusFontRobotoName);
            case ROBOTO_LIGHT:
                return LocaleController.getString(R.string.NexusFontRobotoLightName);
            case ROBOTO_CONDENSED:
                return LocaleController.getString(R.string.NexusFontRobotoCondensedName);
            case SERIF_CLASSIC:
                return LocaleController.getString(R.string.NexusFontSerifName);
            case MERRIWEATHER:
                return LocaleController.getString(R.string.NexusFontMerriweatherName);
            case MONOSPACE_CLASSIC:
                return LocaleController.getString(R.string.NexusFontMonospaceName);
            case ROBOTO_MONO:
                return LocaleController.getString(R.string.NexusFontRobotoMonoName);
            case CASUAL:
                return LocaleController.getString(R.string.NexusFontCasualName);
            case CURSIVE:
                return LocaleController.getString(R.string.NexusFontCursiveName);
            case SMALLCAPS:
                return LocaleController.getString(R.string.NexusFontSmallCapsName);
            case MONOCRAFT:
                return LocaleController.getString(R.string.NexusFontMonocraftName);
            case PRESS_START_2P:
                return LocaleController.getString(R.string.NexusFontPressStartName);
            case HANDJET:
                return LocaleController.getString(R.string.NexusFontHandjetName);
            case TEKTUR:
                return LocaleController.getString(R.string.NexusFontTekturName);
            case RUSSO_ONE:
                return LocaleController.getString(R.string.NexusFontRussoOneName);
            case KELLY_SLAB:
                return LocaleController.getString(R.string.NexusFontKellySlabName);
            case PLAY:
                return LocaleController.getString(R.string.NexusFontPlayName);
            case JURA:
                return LocaleController.getString(R.string.NexusFontJuraName);
            case EXO_2:
                return LocaleController.getString(R.string.NexusFontExo2Name);
            case PHILOSOPHER:
                return LocaleController.getString(R.string.NexusFontPhilosopherName);
            case UNDERDOG:
                return LocaleController.getString(R.string.NexusFontUnderdogName);
            case KURALE:
                return LocaleController.getString(R.string.NexusFontKuraleName);
            case FORUM:
                return LocaleController.getString(R.string.NexusFontForumName);
            case COMFORTAA:
                return LocaleController.getString(R.string.NexusFontComfortaaName);
            case RUBIK_GLITCH:
                return LocaleController.getString(R.string.NexusFontRubikGlitchName);
            case RUBIK_BUBBLES:
                return LocaleController.getString(R.string.NexusFontRubikBubblesName);
            case CAVEAT:
                return LocaleController.getString(R.string.NexusFontCaveatName);
            case NEUCHA:
                return LocaleController.getString(R.string.NexusFontNeuchaName);
            case JETBRAINS_MONO:
                return LocaleController.getString(R.string.NexusFontJetBrainsMonoName);
            case PACIFICO:
                return LocaleController.getString(R.string.NexusFontPacificoName);
            case SYSTEM:
            default:
                return LocaleController.getString(R.string.NexusFontSystemName);
        }
    }
}
