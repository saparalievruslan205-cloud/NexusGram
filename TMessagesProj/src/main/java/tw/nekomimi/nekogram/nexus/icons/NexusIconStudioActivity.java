package tw.nekomimi.nekogram.nexus.icons;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ColorFilter;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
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
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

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

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import tw.nekomimi.nekogram.nexus.fonts.NexusFontManager;
import tw.nekomimi.nekogram.nexus.profile.NexusProfileEditorActivity;

/**
 * Full 5-tab Studio UI for replacing UI button/tab icons with stickers, custom emoji, or gallery
 * images, reordering bottom navigation tabs, and importing/exporting icon packs as JSON.
 */
public class NexusIconStudioActivity extends BaseFragment {

    private static final int MENU_RESET = 1;
    private static final int REQ_PICK_ICON_IMAGE = 8412;
    private static final int GALLERY_DECODE_MAX_DIM = 384;

    private static final int TAB_BOTTOM_BAR = 0;
    private static final int TAB_TOP_BAR = 1;
    private static final int TAB_PROFILE = 2;
    private static final int TAB_CHATS = 3;
    private static final int TAB_SETTINGS = 4;
    private static final int TAB_COUNT = 5;

    private final TextView[] tabButtons = new TextView[TAB_COUNT];
    private final LinearLayout[] tabContents = new LinearLayout[TAB_COUNT];
    private final Map<NexusIconSlot, SlotRowRefs> slotRows = new EnumMap<>(NexusIconSlot.class);

    private ScrollView scrollView;
    @Nullable private ReorderableBottomTabList bottomTabList;
    @Nullable private TextCheckCell globalAnimCheckCell;
    @Nullable private NexusIconSlot pendingGallerySlot;
    @Nullable private NexusIconPickerSheet activePickerSheet;

    private int activeTab = TAB_BOTTOM_BAR;
    private int asyncGeneration;

    private static final class SlotRowRefs {
        final NexusIconSlot slot;
        final ImageView iconView;
        final TextView statusView;
        final ImageView clearButton;

        SlotRowRefs(NexusIconSlot slot, ImageView iconView, TextView statusView, ImageView clearButton) {
            this.slot = slot;
            this.iconView = iconView;
            this.statusView = statusView;
            this.clearButton = clearButton;
        }
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle(LocaleController.getString(R.string.NexusIconStudioTitle));
        actionBar.setAllowOverlayTitle(true);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_RESET) {
                    confirmResetAll(context);
                }
            }
        });
        ActionBarMenu menu = actionBar.createMenu();
        menu.addItem(MENU_RESET, R.drawable.msg_reset);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        fragmentView = root;

        // 5-tab horizontal scrollable bar
        HorizontalScrollView tabScroll = new HorizontalScrollView(context);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        LinearLayout tabRow = new LinearLayout(context);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(dp(12), dp(8), dp(16), dp(8));

        String[] tabTitles = {
                LocaleController.getString(R.string.NexusIconTabBottomBar),
                LocaleController.getString(R.string.NexusIconTabTopBar),
                LocaleController.getString(R.string.NexusIconTabProfile),
                LocaleController.getString(R.string.NexusIconTabChats),
                LocaleController.getString(R.string.NexusIconTabSettings)
        };
        for (int i = 0; i < TAB_COUNT; i++) {
            final int idx = i;
            TextView tv = createPillButton(context, tabTitles[i], i == activeTab);
            tv.setSingleLine(true);
            tv.setPadding(dp(12), 0, dp(12), 0);
            tv.setOnClickListener(v -> selectTab(idx));
            tabButtons[i] = tv;
            tabRow.addView(tv, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 34, i == 0 ? 0 : 6, 0, 0, 0));
        }
        tabScroll.addView(tabRow);
        root.addView(tabScroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        View divider = new View(context);
        divider.setBackgroundColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText), 0x22));
        root.addView(divider, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1));

        // Scrollable body
        scrollView = new ScrollView(context);
        scrollView.setFillViewport(true);
        FrameLayout contentHost = new FrameLayout(context);
        slotRows.clear();

        tabContents[TAB_BOTTOM_BAR] = buildBottomBarTab(context);
        tabContents[TAB_TOP_BAR] = buildTopBarTab(context);
        tabContents[TAB_PROFILE] = buildProfileTab(context);
        tabContents[TAB_CHATS] = buildChatsTab(context);
        tabContents[TAB_SETTINGS] = buildSettingsTab(context);

        for (int i = 0; i < TAB_COUNT; i++) {
            contentHost.addView(tabContents[i], LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
        scrollView.addView(contentHost);
        root.addView(scrollView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));

        selectTab(activeTab);
        refreshAllUi();
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (fragmentView != null) {
            refreshAllUi();
        }
    }

    @Override
    public void onFragmentDestroy() {
        asyncGeneration++;
        if (activePickerSheet != null) {
            try {
                activePickerSheet.dismiss();
            } catch (Throwable ignored) {
            }
            activePickerSheet = null;
        }
        super.onFragmentDestroy();
    }

    private void selectTab(int tab) {
        activeTab = tab;
        for (int i = 0; i < TAB_COUNT; i++) {
            boolean selected = i == tab;
            if (tabButtons[i] != null) {
                stylePill(tabButtons[i], selected);
                tabButtons[i].setTypeface(selected ? AndroidUtilities.bold() : NexusFontManager.getRegularTypeface());
            }
            if (tabContents[i] != null) {
                tabContents[i].setVisibility(selected ? View.VISIBLE : View.GONE);
            }
        }
        if (scrollView != null) {
            scrollView.scrollTo(0, 0);
        }
    }

    private LinearLayout buildBottomBarTab(@NonNull Context context) {
        LinearLayout content = createTabContent(context);

        // Card 1: Reorder bottom tabs
        LinearLayout orderCard = createCard(context, 14, 12, 14, 12);
        orderCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusIconBottomOrderTitle)));
        TextView hint = createSubLabel(context, LocaleController.getString(R.string.NexusIconBottomOrderHint));
        orderCard.addView(hint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

        bottomTabList = new ReorderableBottomTabList(context, scrollView, newOrder -> NexusIconConfig.setBottomTabOrder(newOrder));
        bottomTabList.setItems(NexusIconConfig.getBottomTabOrder());
        orderCard.addView(bottomTabList, LayoutHelper.createLinear(
                LayoutHelper.MATCH_PARENT,
                ReorderableBottomTabList.ROW_HEIGHT_DP * NexusIconConfig.DEFAULT_BOTTOM_TAB_ORDER.size(),
                0, 0, 0, 8));

        TextView resetOrderBtn = createPillButton(context, LocaleController.getString(R.string.NexusIconBottomOrderReset), false);
        resetOrderBtn.setOnClickListener(v -> {
            NexusIconConfig.resetBottomTabOrder();
            if (bottomTabList != null) {
                bottomTabList.setItems(NexusIconConfig.getBottomTabOrder());
            }
            showBulletin(R.raw.info, LocaleController.getString(R.string.NexusIconBottomOrderResetDone));
        });
        orderCard.addView(resetOrderBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 34, Gravity.LEFT));
        content.addView(orderCard);

        // Card 2: Bottom Bar icon slots
        content.addView(buildSlotsCard(context, LocaleController.getString(R.string.NexusIconSectionSlots),
                NexusIconSlot.byGroup(NexusIconSlot.TabGroup.BOTTOM_BAR)));
        return content;
    }

    private LinearLayout buildTopBarTab(@NonNull Context context) {
        LinearLayout content = createTabContent(context);
        LinearLayout hintCard = createCard(context, 14, 10, 14, 10);
        hintCard.addView(createSubLabel(context, LocaleController.getString(R.string.NexusIconTopBarNote)));
        content.addView(hintCard);

        content.addView(buildSlotsCard(context, LocaleController.getString(R.string.NexusIconSectionSlots),
                NexusIconSlot.byGroup(NexusIconSlot.TabGroup.TOP_BAR)));
        return content;
    }

    private LinearLayout buildProfileTab(@NonNull Context context) {
        LinearLayout content = createTabContent(context);
        content.addView(buildSlotsCard(context, LocaleController.getString(R.string.NexusIconSectionSlots),
                NexusIconSlot.byGroup(NexusIconSlot.TabGroup.PROFILE)));

        LinearLayout linkCard = createCard(context, 14, 12, 14, 12);
        TextView openProfileBtn = createPillButton(context, LocaleController.getString(R.string.NexusIconOpenProfileLayout), true);
        openProfileBtn.setOnClickListener(v -> presentFragment(new NexusProfileEditorActivity()));
        linkCard.addView(openProfileBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40));
        content.addView(linkCard);
        return content;
    }

    private LinearLayout buildChatsTab(@NonNull Context context) {
        LinearLayout content = createTabContent(context);
        content.addView(buildSlotsCard(context, LocaleController.getString(R.string.NexusIconSectionSlots),
                NexusIconSlot.byGroup(NexusIconSlot.TabGroup.CHATS)));
        return content;
    }

    private LinearLayout buildSettingsTab(@NonNull Context context) {
        LinearLayout content = createTabContent(context);

        // Card 1: Global animations toggle
        LinearLayout animCard = createCard(context, 4, 4, 4, 8);
        globalAnimCheckCell = new TextCheckCell(context, 12, false, getResourceProvider());
        globalAnimCheckCell.setTextAndCheck(
                LocaleController.getString(R.string.NexusIconSettingsAnimations),
                NexusIconConfig.isAnimationsEnabled(),
                false);
        globalAnimCheckCell.setOnClickListener(v -> {
            boolean enabled = !NexusIconConfig.isAnimationsEnabled();
            NexusIconConfig.setAnimationsEnabled(enabled);
            globalAnimCheckCell.setChecked(enabled);
            refreshAllSlotRows();
            if (actionBar != null) {
                actionBar.setBackButtonImage(R.drawable.ic_ab_back);
            }
        });
        animCard.addView(globalAnimCheckCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView animDesc = createSubLabel(context, LocaleController.getString(R.string.NexusIconSettingsAnimationsDesc));
        animDesc.setPadding(dp(12), 0, dp(12), dp(4));
        animCard.addView(animDesc, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        content.addView(animCard);

        // Card 2: Export / Import Pack JSON
        LinearLayout packCard = createCard(context, 14, 12, 14, 12);
        packCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusIconPackTitle)));

        TextView exportBtn = createPillButton(context, LocaleController.getString(R.string.NexusIconPackExport), true);
        exportBtn.setOnClickListener(v -> exportPackJsonAsync());
        packCard.addView(exportBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40, 0, 2, 0, 8));

        TextView importBtn = createPillButton(context, LocaleController.getString(R.string.NexusIconPackImport), false);
        importBtn.setOnClickListener(v -> showImportPackDialog(context));
        packCard.addView(importBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40));
        content.addView(packCard);

        // Card 3: Danger reset all
        LinearLayout dangerCard = createCard(context, 14, 12, 14, 12);
        TextView resetAllBtn = new TextView(context);
        resetAllBtn.setText(LocaleController.getString(R.string.NexusIconResetAllButton));
        resetAllBtn.setGravity(Gravity.CENTER);
        resetAllBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        resetAllBtn.setTypeface(AndroidUtilities.bold());
        int red = Theme.getColor(Theme.key_text_RedBold);
        resetAllBtn.setTextColor(red);
        GradientDrawable redBg = new GradientDrawable();
        redBg.setCornerRadius(dp(10));
        redBg.setColor(ColorUtils.setAlphaComponent(red, 26));
        resetAllBtn.setBackground(redBg);
        resetAllBtn.setOnClickListener(v -> confirmResetAll(context));
        dangerCard.addView(resetAllBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40));
        content.addView(dangerCard);

        return content;
    }

    private LinearLayout buildSlotsCard(@NonNull Context context, @NonNull String title, @NonNull List<NexusIconSlot> slots) {
        LinearLayout card = createCard(context, 14, 12, 14, 6);
        card.addView(createSectionHeader(context, title));
        for (int i = 0; i < slots.size(); i++) {
            NexusIconSlot slot = slots.get(i);
            card.addView(createSlotRow(context, slot, i < slots.size() - 1));
        }
        return card;
    }

    private View createSlotRow(@NonNull Context context, @NonNull NexusIconSlot slot, boolean showDivider) {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), dp(8), dp(2), dp(8));
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setBackground(Theme.getSelectorDrawable(false));

        FrameLayout iconBox = new FrameLayout(context);
        iconBox.setClipChildren(false);
        iconBox.setClipToPadding(false);
        GradientDrawable boxBg = new GradientDrawable();
        boxBg.setCornerRadius(dp(10));
        boxBg.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_windowBackgroundGray), 200));
        iconBox.setBackground(boxBg);

        ImageView iconView = new ImageView(context);
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iconBox.addView(iconView, LayoutHelper.createFrame(28, 28, Gravity.CENTER));
        row.addView(iconBox, LayoutHelper.createLinear(40, 40, Gravity.CENTER_VERTICAL, 0, 0, 12, 0));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = new TextView(context);
        titleView.setText(getSlotDisplayName(slot));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14.5f);
        titleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView statusView = new TextView(context);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        statusView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        statusView.setSingleLine(true);
        statusView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(statusView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 1, 0, 0));
        row.addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL));

        ImageView clearBtn = new ImageView(context);
        clearBtn.setImageResource(R.drawable.msg_delete);
        clearBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        clearBtn.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.SRC_IN));
        clearBtn.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 1));
        clearBtn.setOnClickListener(v -> {
            NexusIconConfig.clearEntry(slot);
            refreshAllUi();
            showBulletin(R.raw.info, LocaleController.getString(R.string.NexusIconPickerCleared));
        });
        row.addView(clearBtn, LayoutHelper.createLinear(36, 36, Gravity.CENTER_VERTICAL, 6, 0, 0, 0));

        row.setOnClickListener(v -> openPickerSheet(context, slot));
        wrap.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        if (showDivider) {
            View div = new View(context);
            div.setBackgroundColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText), 0x1E));
            wrap.addView(div, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1, 52, 0, 0, 0));
        }

        slotRows.put(slot, new SlotRowRefs(slot, iconView, statusView, clearBtn));
        return wrap;
    }

    private void openPickerSheet(@NonNull Context context, @NonNull NexusIconSlot slot) {
        if (activePickerSheet != null) {
            try {
                activePickerSheet.dismiss();
            } catch (Throwable ignored) {
            }
            activePickerSheet = null;
        }
        NexusIconPickerSheet sheet = new NexusIconPickerSheet(
                context,
                this,
                currentAccount,
                slot,
                getSlotFallbackDrawableRes(slot),
                () -> launchGalleryPicker(slot),
                this::refreshAllUi
        );
        sheet.setOnDismissListener(d -> {
            if (activePickerSheet == sheet) {
                activePickerSheet = null;
            }
        });
        activePickerSheet = sheet;
        showDialog(sheet);
    }

    private void launchGalleryPicker(@NonNull NexusIconSlot slot) {
        pendingGallerySlot = slot;
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            startActivityForResult(intent, REQ_PICK_ICON_IMAGE);
        } catch (Throwable e) {
            pendingGallerySlot = null;
            FileLog.e("NexusIconStudioActivity launchGalleryPicker failed", e);
            showBulletin(R.raw.error, LocaleController.getString(R.string.NexusIconPickerLoadFailed));
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_PICK_ICON_IMAGE) {
            return;
        }
        final NexusIconSlot targetSlot = pendingGallerySlot;
        pendingGallerySlot = null;
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null || targetSlot == null) {
            return;
        }
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        final Context appContext = activity.getApplicationContext();
        final Uri uri = data.getData();
        final NexusIconEntry existing = NexusIconConfig.getEntry(targetSlot);
        final boolean tint = existing != null && existing.tintWithTheme;
        final float scale = existing != null ? existing.scale : NexusIconEntry.DEFAULT_SCALE;
        final int gen = asyncGeneration;

        Utilities.globalQueue.postRunnable(() -> {
            NexusIconEntry imported = null;
            Bitmap decoded = null;
            try {
                decoded = decodeSampledBitmapFromUri(appContext, uri, GALLERY_DECODE_MAX_DIM);
                if (decoded != null) {
                    imported = NexusIconConfig.importFromBitmap(targetSlot, decoded, tint, scale);
                }
            } catch (Throwable e) {
                FileLog.e("NexusIconStudioActivity gallery import failed", e);
            } finally {
                if (decoded != null && !decoded.isRecycled()) {
                    decoded.recycle();
                }
            }
            final boolean success = imported != null;
            AndroidUtilities.runOnUIThread(() -> {
                if (!isUiAlive(gen)) {
                    return;
                }
                if (success) {
                    refreshAllUi();
                    showBulletin(R.raw.contact_check, LocaleController.getString(R.string.NexusIconPickerApplied));
                } else {
                    showBulletin(R.raw.error, LocaleController.getString(R.string.NexusIconPickerLoadFailed));
                }
            });
        });
    }

    @Nullable
    private static Bitmap decodeSampledBitmapFromUri(@NonNull Context context, @NonNull Uri uri, int maxDim) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                return null;
            }
            BitmapFactory.decodeStream(in, null, bounds);
        } catch (Throwable e) {
            FileLog.e("NexusIconStudioActivity bounds decode failed", e);
            return null;
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        int sample = 1;
        int longest = Math.max(bounds.outWidth, bounds.outHeight);
        while (longest / (sample * 2) >= maxDim) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                return null;
            }
            return BitmapFactory.decodeStream(in, null, opts);
        } catch (Throwable e) {
            FileLog.e("NexusIconStudioActivity bitmap decode failed", e);
            return null;
        }
    }

    private void exportPackJsonAsync() {
        final int gen = asyncGeneration;
        Utilities.globalQueue.postRunnable(() -> {
            String json = NexusIconConfig.exportPackJson();
            AndroidUtilities.runOnUIThread(() -> {
                if (!isUiAlive(gen)) {
                    return;
                }
                AndroidUtilities.addToClipboard(json);
                showBulletin(R.raw.contact_check, LocaleController.getString(R.string.NexusIconPackExported));
            });
        });
    }

    private void showImportPackDialog(@NonNull Context context) {
        EditTextBoldCursor input = new EditTextBoldCursor(context);
        input.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        input.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        input.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, getResourceProvider()));
        input.setCursorColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        input.setCursorSize(dp(18));
        input.setCursorWidth(1.5f);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(4);
        input.setMaxLines(8);
        input.setGravity(Gravity.TOP | Gravity.LEFT);
        input.setHint(LocaleController.getString(R.string.NexusIconPackImportHint));
        input.setBackground(Theme.createEditTextDrawable(context, true));

        try {
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()) {
                ClipData clip = cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) {
                    CharSequence text = clip.getItemAt(0).coerceToText(context);
                    if (text != null) {
                        String trimmed = text.toString().trim();
                        if (trimmed.startsWith("{")) {
                            input.setText(trimmed);
                            input.setSelection(trimmed.length());
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(20), dp(6), dp(20), dp(6));
        wrap.addView(input, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.NexusIconPackImportTitle));
        builder.setView(wrap);
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.OK), (d, w) -> {
            String raw = input.getText() != null ? input.getText().toString() : "";
            final int gen = asyncGeneration;
            Utilities.globalQueue.postRunnable(() -> {
                int imported = NexusIconConfig.importPackJson(raw);
                AndroidUtilities.runOnUIThread(() -> {
                    if (!isUiAlive(gen)) {
                        return;
                    }
                    refreshAllUi();
                    if (imported > 0) {
                        showBulletin(R.raw.contact_check, LocaleController.formatString(R.string.NexusIconPackImported, imported));
                    } else {
                        showBulletin(R.raw.error, LocaleController.getString(R.string.NexusIconPackImportFailed));
                    }
                });
            });
        });
        showDialog(builder.create());
    }

    private void confirmResetAll(@NonNull Context context) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.NexusIconResetAllTitle));
        builder.setMessage(LocaleController.getString(R.string.NexusIconResetAllMsg));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.Reset), (d, w) -> {
            NexusIconConfig.resetAll();
            refreshAllUi();
            showBulletin(R.raw.info, LocaleController.getString(R.string.NexusIconResetAllDone));
        });
        showDialog(builder.create());
    }

    private void refreshAllUi() {
        refreshAllSlotRows();
        if (bottomTabList != null) {
            bottomTabList.setItems(NexusIconConfig.getBottomTabOrder());
        }
        if (globalAnimCheckCell != null) {
            globalAnimCheckCell.setChecked(NexusIconConfig.isAnimationsEnabled());
        }
        if (actionBar != null) {
            actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        }
    }

    private void refreshAllSlotRows() {
        Context ctx = getParentActivity();
        if (ctx == null) {
            return;
        }
        int iconTint = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
        for (SlotRowRefs refs : slotRows.values()) {
            NexusIconEntry entry = NexusIconConfig.getEntry(refs.slot);
            if (entry != null) {
                NexusIconDrawable custom = NexusIconManager.createDrawable(refs.slot, 28);
                if (custom != null) {
                    custom.attachToView(refs.iconView);
                    if (custom.isTintWithTheme()) {
                        ColorFilter cf = new PorterDuffColorFilter(iconTint, PorterDuff.Mode.SRC_IN);
                        refs.iconView.setColorFilter(cf);
                        custom.setColorFilter(cf);
                    } else {
                        refs.iconView.clearColorFilter();
                    }
                    refs.iconView.setImageDrawable(custom);
                } else {
                    applyFallbackIcon(ctx, refs, iconTint);
                }
                refs.statusView.setText(formatEntryStatus(entry));
                refs.clearButton.setVisibility(View.VISIBLE);
            } else {
                applyFallbackIcon(ctx, refs, iconTint);
                refs.statusView.setText(LocaleController.getString(R.string.NexusIconStatusDefault));
                refs.clearButton.setVisibility(View.GONE);
            }
        }
    }

    private static void applyFallbackIcon(@NonNull Context ctx, @NonNull SlotRowRefs refs, int iconTint) {
        int resId = getSlotFallbackDrawableRes(refs.slot);
        Drawable d = resId != 0 ? ContextCompat.getDrawable(ctx, resId) : null;
        if (d != null) {
            refs.iconView.setImageDrawable(d.mutate());
            refs.iconView.setColorFilter(new PorterDuffColorFilter(iconTint, PorterDuff.Mode.SRC_IN));
        } else {
            refs.iconView.setImageDrawable(null);
            refs.iconView.clearColorFilter();
        }
    }

    @NonNull
    private static String formatEntryStatus(@NonNull NexusIconEntry entry) {
        String base;
        if (entry.kind == NexusIconEntry.Kind.CUSTOM_EMOJI) {
            base = LocaleController.getString(R.string.NexusIconStatusCustomEmoji);
        } else if (entry.kind == NexusIconEntry.Kind.LOCAL_IMAGE) {
            base = LocaleController.getString(R.string.NexusIconStatusCustomImage);
        } else {
            base = LocaleController.getString(R.string.NexusIconStatusCustomSticker);
        }
        int pct = Math.round(entry.scale * 100f);
        if (pct != 100) {
            return base + " · " + pct + "%";
        }
        return base;
    }

    private boolean isUiAlive(int gen) {
        return gen == asyncGeneration && getParentActivity() != null && fragmentView != null;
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

    // ---- Static Display Helpers (reused by PickerSheet & tests) ----

    @NonNull
    public static String getSlotDisplayName(@NonNull NexusIconSlot slot) {
        switch (slot) {
            case TAB_CHATS:
                return LocaleController.getString(R.string.NexusIconSlotTabChats);
            case TAB_CONTACTS:
                return LocaleController.getString(R.string.NexusIconSlotTabContacts);
            case TAB_CALLS:
                return LocaleController.getString(R.string.NexusIconSlotTabCalls);
            case TAB_SETTINGS:
                return LocaleController.getString(R.string.NexusIconSlotTabSettings);
            case TAB_NEWS:
                return LocaleController.getString(R.string.NexusIconSlotTabNews);
            case TAB_PROFILE:
                return LocaleController.getString(R.string.NexusIconSlotTabProfile);
            case GLOBAL_OVERFLOW_3DOTS:
                return LocaleController.getString(R.string.NexusIconSlotGlobalOverflow);
            case GLOBAL_SEARCH:
                return LocaleController.getString(R.string.NexusIconSlotGlobalSearch);
            case GLOBAL_BACK:
                return LocaleController.getString(R.string.NexusIconSlotGlobalBack);
            case GLOBAL_QR:
                return LocaleController.getString(R.string.NexusIconSlotGlobalQr);
            case PROFILE_ACTION_SET_PHOTO:
                return LocaleController.getString(R.string.NexusIconSlotProfileSetPhoto);
            case PROFILE_ACTION_EDIT:
                return LocaleController.getString(R.string.NexusIconSlotProfileEdit);
            case PROFILE_ACTION_SETTINGS:
                return LocaleController.getString(R.string.NexusIconSlotProfileSettings);
            case PROFILE_ACTION_SHARE:
                return LocaleController.getString(R.string.NexusIconSlotProfileShare);
            case PROFILE_ACTION_MESSAGE:
                return LocaleController.getString(R.string.NexusIconSlotProfileMessage);
            case PROFILE_ACTION_CALL:
                return LocaleController.getString(R.string.NexusIconSlotProfileCall);
            case PROFILE_ACTION_VIDEO:
                return LocaleController.getString(R.string.NexusIconSlotProfileVideo);
            case PROFILE_ACTION_MUTE:
                return LocaleController.getString(R.string.NexusIconSlotProfileMute);
            case PROFILE_ACTION_STORY:
                return LocaleController.getString(R.string.NexusIconSlotProfileStory);
            case PROFILE_ACTION_STUDIO:
                return LocaleController.getString(R.string.NexusIconSlotProfileStudio);
            case FAB_COMPOSE:
                return LocaleController.getString(R.string.NexusIconSlotFabCompose);
            case FAB_STORIES:
                return LocaleController.getString(R.string.NexusIconSlotFabStories);
            case DIALOGS_PASSCODE:
                return LocaleController.getString(R.string.NexusIconSlotDialogsPasscode);
            case CHAT_ATTACH:
                return LocaleController.getString(R.string.NexusIconSlotChatAttach);
            case CHAT_EMOJI:
                return LocaleController.getString(R.string.NexusIconSlotChatEmoji);
            case CHAT_VOICE_VIDEO:
                return LocaleController.getString(R.string.NexusIconSlotChatVoiceVideo);
            case CHAT_SEND:
                return LocaleController.getString(R.string.NexusIconSlotChatSend);
            default:
                return slot.key;
        }
    }

    public static int getSlotFallbackDrawableRes(@NonNull NexusIconSlot slot) {
        switch (slot) {
            case TAB_CHATS:
                return R.drawable.msg_discussion;
            case TAB_CONTACTS:
                return R.drawable.msg_contacts;
            case TAB_CALLS:
                return R.drawable.msg_calls;
            case TAB_SETTINGS:
                return R.drawable.msg_settings;
            case TAB_NEWS:
                return R.drawable.msg_channel;
            case TAB_PROFILE:
                return R.drawable.msg_openprofile;
            case GLOBAL_OVERFLOW_3DOTS:
                return R.drawable.ic_ab_other;
            case GLOBAL_SEARCH:
                return R.drawable.outline_header_search;
            case GLOBAL_BACK:
                return R.drawable.ic_ab_back;
            case GLOBAL_QR:
                return R.drawable.outline_header_qr_24;
            case PROFILE_ACTION_SET_PHOTO:
                return R.drawable.filled_profile_photo;
            case PROFILE_ACTION_EDIT:
                return R.drawable.filled_profile_edit_24;
            case PROFILE_ACTION_SETTINGS:
                return R.drawable.filled_profile_settings;
            case PROFILE_ACTION_SHARE:
                return R.drawable.msg_share;
            case PROFILE_ACTION_MESSAGE:
                return R.drawable.filled_profile_message_24;
            case PROFILE_ACTION_CALL:
                return R.drawable.filled_profile_call_24;
            case PROFILE_ACTION_VIDEO:
                return R.drawable.filled_profile_video_24;
            case PROFILE_ACTION_MUTE:
                return R.drawable.filled_profile_mute_24;
            case PROFILE_ACTION_STORY:
                return R.drawable.filled_profile_story;
            case PROFILE_ACTION_STUDIO:
                return R.drawable.msg_palette;
            case FAB_COMPOSE:
                return R.drawable.msg_edit;
            case FAB_STORIES:
                return R.drawable.msg_stories_add;
            case DIALOGS_PASSCODE:
                return R.drawable.outline_header_lock_24;
            case CHAT_ATTACH:
                return R.drawable.msg_input_attach2;
            case CHAT_EMOJI:
                return R.drawable.input_smile;
            case CHAT_VOICE_VIDEO:
                return R.drawable.input_mic;
            case CHAT_SEND:
                return R.drawable.send_plane_24;
            default:
                return R.drawable.msg_palette;
        }
    }

    @NonNull
    public static String getBottomTabSlotTitle(@NonNull String tabSlotKey) {
        switch (tabSlotKey) {
            case NexusIconConfig.TAB_SLOT_CHATS:
                return LocaleController.getString(R.string.NexusIconTabSlotChats);
            case NexusIconConfig.TAB_SLOT_NEWS_CONTACTS:
                return LocaleController.getString(R.string.NexusIconTabSlotNewsContacts);
            case NexusIconConfig.TAB_SLOT_SETTINGS_CALLS:
                return LocaleController.getString(R.string.NexusIconTabSlotSettingsCalls);
            case NexusIconConfig.TAB_SLOT_PROFILE:
                return LocaleController.getString(R.string.NexusIconTabSlotProfile);
            default:
                return tabSlotKey;
        }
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
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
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

    private TextView createPillButton(@NonNull Context context, @NonNull String text, boolean active) {
        TextView btn = new TextView(context);
        btn.setText(text);
        btn.setGravity(Gravity.CENTER);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        btn.setPadding(dp(14), 0, dp(14), 0);
        stylePill(btn, active);
        return btn;
    }

    private void stylePill(@NonNull TextView btn, boolean active) {
        int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        if (active) {
            bg.setColor(accent);
            btn.setTextColor(0xFFFFFFFF);
            btn.setTypeface(AndroidUtilities.bold());
        } else {
            bg.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_windowBackgroundGray), 210));
            btn.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            btn.setTypeface(NexusFontManager.getRegularTypeface());
        }
        btn.setBackground(bg);
    }

    // ---- Drag-and-drop Bottom Tab Order list ----

    private static final class ReorderableBottomTabList extends RecyclerView {
        interface OrderListener {
            void onOrderChanged(@NonNull List<String> newOrder);
        }

        static final int ROW_HEIGHT_DP = 44;

        @Nullable private final ScrollView parentScroll;
        private final OrderListener listener;
        private final List<String> items = new ArrayList<>();
        private final TabOrderAdapter adapter;
        private final ItemTouchHelper touchHelper;

        ReorderableBottomTabList(@NonNull Context context, @Nullable ScrollView parentScroll, @NonNull OrderListener listener) {
            super(context);
            this.parentScroll = parentScroll;
            this.listener = listener;
            setLayoutManager(new LinearLayoutManager(context));
            setNestedScrollingEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            setItemAnimator(null);
            adapter = new TabOrderAdapter();
            setAdapter(adapter);

            touchHelper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                    ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
                @Override
                public boolean isLongPressDragEnabled() {
                    return false;
                }

                @Override
                public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull ViewHolder viewHolder, @NonNull ViewHolder target) {
                    int from = viewHolder.getAdapterPosition();
                    int to = target.getAdapterPosition();
                    if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION || from == to) {
                        return false;
                    }
                    Collections.swap(items, from, to);
                    adapter.notifyItemMoved(from, to);
                    return true;
                }

                @Override
                public void onSwiped(@NonNull ViewHolder viewHolder, int direction) {
                }

                @Override
                public void clearView(@NonNull RecyclerView recyclerView, @NonNull ViewHolder viewHolder) {
                    super.clearView(recyclerView, viewHolder);
                    if (parentScroll != null) {
                        parentScroll.requestDisallowInterceptTouchEvent(false);
                    }
                    adapter.notifyDataSetChanged();
                    listener.onOrderChanged(new ArrayList<>(items));
                }
            });
            touchHelper.attachToRecyclerView(this);
        }

        void setItems(@NonNull List<String> newItems) {
            items.clear();
            items.addAll(newItems);
            adapter.notifyDataSetChanged();
        }

        private final class TabOrderAdapter extends RecyclerView.Adapter<TabOrderHolder> {
            @NonNull
            @Override
            public TabOrderHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                Context ctx = parent.getContext();
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP)));
                row.setPadding(dp(4), 0, dp(8), 0);

                ImageView handle = new ImageView(ctx);
                handle.setImageResource(R.drawable.list_reorder);
                handle.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                handle.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.SRC_IN));
                row.addView(handle, LayoutHelper.createLinear(36, 36, Gravity.CENTER_VERTICAL, 0, 0, 8, 0));

                TextView title = new TextView(ctx);
                title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14.5f);
                title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
                title.setSingleLine(true);
                title.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(title, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL));

                TextView indexBadge = new TextView(ctx);
                indexBadge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
                indexBadge.setTypeface(AndroidUtilities.bold());
                indexBadge.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText));
                row.addView(indexBadge, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 8, 0, 0, 0));

                return new TabOrderHolder(row, handle, title, indexBadge);
            }

            @Override
            public void onBindViewHolder(@NonNull TabOrderHolder holder, int position) {
                String slotKey = items.get(position);
                holder.title.setText(getBottomTabSlotTitle(slotKey));
                holder.indexBadge.setText("#" + (position + 1));
                holder.handle.setOnTouchListener((v, event) -> {
                    int action = event.getActionMasked();
                    if (action == MotionEvent.ACTION_DOWN) {
                        if (parentScroll != null) {
                            parentScroll.requestDisallowInterceptTouchEvent(true);
                        }
                        touchHelper.startDrag(holder);
                    } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        if (parentScroll != null) {
                            parentScroll.requestDisallowInterceptTouchEvent(false);
                        }
                    }
                    return false;
                });
            }

            @Override
            public int getItemCount() {
                return items.size();
            }
        }
    }

    private static final class TabOrderHolder extends RecyclerView.ViewHolder {
        final ImageView handle;
        final TextView title;
        final TextView indexBadge;

        TabOrderHolder(@NonNull View itemView, @NonNull ImageView handle, @NonNull TextView title, @NonNull TextView indexBadge) {
            super(itemView);
            this.handle = handle;
            this.title = title;
            this.indexBadge = indexBadge;
        }
    }
}
