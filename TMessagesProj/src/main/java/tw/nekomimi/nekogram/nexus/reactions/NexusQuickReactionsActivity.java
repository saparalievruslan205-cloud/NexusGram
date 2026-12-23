package tw.nekomimi.nekogram.nexus.reactions;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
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
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DocumentObject;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SvgHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Settings screen for pinning and reordering quick-reaction emojis shown in the first row
 * of the message reaction bar, with a unified Telegram-style reaction & emoji-pack picker
 * and automatic read-only adaptation in restricted channels/groups.
 */
public class NexusQuickReactionsActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int MENU_RESET = 1;
    private static final int VIEW_TYPE_HEADER = 0;
    private static final int VIEW_TYPE_ITEM = 1;
    private static final int GRID_SPAN = 6;
    private static final int MAX_PREVIEW_COUNT = 7;

    private ScrollView scrollView;
    private TextCheckCell enableCheckCell;
    private LinearLayout previewPillRow;
    private ReorderablePinnedList pinnedListView;
    private TextView pinnedEmptyView;

    private RecyclerView packTabsList;
    private LinearLayoutManager packTabsLayoutManager;
    private PackTabsAdapter packTabsAdapter;
    private RecyclerView pickerGrid;
    private GridLayoutManager pickerLayoutManager;
    private PickerAdapter pickerAdapter;
    private TextView customHintView;

    private final List<PackTab> packTabs = new ArrayList<>();
    private final List<GridItem> gridItems = new ArrayList<>();
    private final Set<Long> requestedPackIds = new HashSet<>();
    private final Map<Long, String> docIdToPackTitle = new HashMap<>();

    private int activeCategoryIndex = 0;
    private boolean suppressScrollSync;
    private boolean observersRegistered;

    private static final class PackTab {
        final boolean isStandard;
        final long packId;
        @NonNull final String title;
        @Nullable final TLRPC.Document coverDoc;
        @Nullable final Object parentObject;
        final boolean premiumOnly;
        final int headerGridPosition;

        PackTab(boolean isStandard, long packId, @NonNull String title,
                @Nullable TLRPC.Document coverDoc, @Nullable Object parentObject,
                boolean premiumOnly, int headerGridPosition) {
            this.isStandard = isStandard;
            this.packId = packId;
            this.title = title;
            this.coverDoc = coverDoc;
            this.parentObject = parentObject;
            this.premiumOnly = premiumOnly;
            this.headerGridPosition = headerGridPosition;
        }
    }

    private static final class GridItem {
        final boolean isHeader;
        @Nullable final String headerTitle;
        final boolean headerPremium;
        final int categoryIndex;
        @Nullable final NexusQuickReactionsConfig.ReactionEntry entry;
        @Nullable final TLRPC.Document document;
        @Nullable final Object parentObject;
        final boolean premiumOnly;

        private GridItem(boolean isHeader, @Nullable String headerTitle, boolean headerPremium,
                         int categoryIndex, @Nullable NexusQuickReactionsConfig.ReactionEntry entry,
                         @Nullable TLRPC.Document document, @Nullable Object parentObject,
                         boolean premiumOnly) {
            this.isHeader = isHeader;
            this.headerTitle = headerTitle;
            this.headerPremium = headerPremium;
            this.categoryIndex = categoryIndex;
            this.entry = entry;
            this.document = document;
            this.parentObject = parentObject;
            this.premiumOnly = premiumOnly;
        }

        static GridItem header(@NonNull String title, boolean premium, int categoryIndex) {
            return new GridItem(true, title, premium, categoryIndex, null, null, null, premium);
        }

        static GridItem item(int categoryIndex, @NonNull NexusQuickReactionsConfig.ReactionEntry entry,
                             @Nullable TLRPC.Document document, @Nullable Object parentObject,
                             boolean premiumOnly) {
            return new GridItem(false, null, false, categoryIndex, entry, document, parentObject, premiumOnly);
        }
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle(LocaleController.getString(R.string.NexusQuickReactionsTitle));
        actionBar.setAllowOverlayTitle(true);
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

        scrollView = new ScrollView(context);
        scrollView.setFillViewport(true);
        scrollView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        fragmentView = scrollView;

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(10), dp(12), dp(24));
        scrollView.addView(content);

        // Card 1: Enable toggle
        LinearLayout enableCard = createCard(context, 4, 4, 4, 8);
        enableCheckCell = new TextCheckCell(context, 12, false, getResourceProvider());
        enableCheckCell.setTextAndCheck(
                LocaleController.getString(R.string.NexusQuickReactionsEnable),
                NexusQuickReactionsConfig.isEnabled(),
                false);
        enableCheckCell.setOnClickListener(v -> {
            boolean next = !NexusQuickReactionsConfig.isEnabled();
            NexusQuickReactionsConfig.setEnabled(next);
            refreshAllUi();
        });
        enableCard.addView(enableCheckCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        TextView enableDesc = createSubLabel(context, LocaleController.getString(R.string.NexusQuickReactionsEnableDesc));
        enableDesc.setPadding(dp(12), 0, dp(12), dp(4));
        enableCard.addView(enableDesc, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        content.addView(enableCard);

        // Card 2: Live First Row Preview
        LinearLayout previewCard = createCard(context, 14, 12, 14, 12);
        previewCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusQuickReactionsPreviewTitle)));

        FrameLayout pillHost = new FrameLayout(context);
        pillHost.setPadding(0, dp(4), 0, dp(8));
        previewPillRow = new LinearLayout(context);
        previewPillRow.setOrientation(LinearLayout.HORIZONTAL);
        previewPillRow.setGravity(Gravity.CENTER_VERTICAL);
        previewPillRow.setPadding(dp(10), dp(6), dp(10), dp(6));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(dp(22));
        pillBg.setColor(Theme.getColor(Theme.key_windowBackgroundGray));
        previewPillRow.setBackground(pillBg);
        pillHost.addView(previewPillRow, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 44, Gravity.CENTER));
        previewCard.addView(pillHost, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        previewCard.addView(createSubLabel(context, LocaleController.getString(R.string.NexusQuickReactionsAdaptHint)));
        content.addView(previewCard);

        // Card 3: Pinned Order (drag-to-reorder)
        LinearLayout pinnedCard = createCard(context, 14, 12, 14, 10);
        pinnedCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusQuickReactionsPinnedHeader)));

        pinnedListView = new ReorderablePinnedList(context, scrollView, currentAccount, docIdToPackTitle,
                new ReorderablePinnedList.Listener() {
                    @Override
                    public void onOrderChanged(@NonNull List<NexusQuickReactionsConfig.ReactionEntry> newOrder) {
                        NexusQuickReactionsConfig.setPinnedReactions(newOrder);
                        refreshPreviewAndPicker();
                    }

                    @Override
                    public void onRemove(@NonNull NexusQuickReactionsConfig.ReactionEntry entry) {
                        NexusQuickReactionsConfig.removeReaction(entry);
                        refreshAllUi();
                    }
                });
        pinnedCard.addView(pinnedListView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        pinnedEmptyView = createSubLabel(context, LocaleController.getString(R.string.NexusQuickReactionsPinnedEmpty));
        pinnedEmptyView.setGravity(Gravity.CENTER);
        pinnedEmptyView.setPadding(dp(8), dp(12), dp(8), dp(12));
        pinnedCard.addView(pinnedEmptyView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        content.addView(pinnedCard);

        // Card 4: Unified Telegram-style Picker (pack icon strip + single sectioned grid)
        LinearLayout pickerCard = createCard(context, 14, 12, 14, 12);
        pickerCard.addView(createSectionHeader(context, LocaleController.getString(R.string.NexusQuickReactionsPickerHeader)));

        FrameLayout stripContainer = new FrameLayout(context);
        GradientDrawable stripBg = new GradientDrawable();
        stripBg.setCornerRadius(dp(12));
        stripBg.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_windowBackgroundGray), 160));
        stripContainer.setBackground(stripBg);
        stripContainer.setPadding(dp(4), dp(4), dp(4), dp(4));

        packTabsAdapter = new PackTabsAdapter();
        packTabsLayoutManager = new LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false);
        packTabsList = new RecyclerView(context);
        packTabsList.setLayoutManager(packTabsLayoutManager);
        packTabsList.setAdapter(packTabsAdapter);
        packTabsList.setOverScrollMode(View.OVER_SCROLL_NEVER);
        packTabsList.setItemAnimator(null);
        packTabsList.setClipToPadding(false);
        packTabsList.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP
                    || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                v.getParent().requestDisallowInterceptTouchEvent(false);
            }
            return false;
        });
        stripContainer.addView(packTabsList, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 36));
        pickerCard.addView(stripContainer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 0, 2, 0, 8));

        pickerAdapter = new PickerAdapter();
        pickerLayoutManager = new GridLayoutManager(context, GRID_SPAN);
        pickerLayoutManager.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                if (position >= 0 && position < gridItems.size() && gridItems.get(position).isHeader) {
                    return GRID_SPAN;
                }
                return 1;
            }
        });
        pickerGrid = new RecyclerView(context);
        pickerGrid.setLayoutManager(pickerLayoutManager);
        pickerGrid.setAdapter(pickerAdapter);
        pickerGrid.setOverScrollMode(View.OVER_SCROLL_NEVER);
        pickerGrid.setItemAnimator(null);
        pickerGrid.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP
                    || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                v.getParent().requestDisallowInterceptTouchEvent(false);
            }
            return false;
        });
        pickerGrid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (suppressScrollSync || gridItems.isEmpty() || packTabs.isEmpty()) {
                    return;
                }
                int first = pickerLayoutManager.findFirstVisibleItemPosition();
                if (first == RecyclerView.NO_POSITION || first < 0 || first >= gridItems.size()) {
                    return;
                }
                int cat = gridItems.get(first).categoryIndex;
                if (cat != activeCategoryIndex && cat >= 0 && cat < packTabs.size()) {
                    activeCategoryIndex = cat;
                    packTabsAdapter.notifyDataSetChanged();
                    packTabsList.smoothScrollToPosition(activeCategoryIndex);
                }
            }
        });
        pickerCard.addView(pickerGrid, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 310));

        customHintView = createSubLabel(context, LocaleController.getString(R.string.NexusQuickReactionsCustomPremiumHint));
        customHintView.setPadding(0, dp(8), 0, 0);
        customHintView.setVisibility(View.GONE);
        pickerCard.addView(customHintView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        content.addView(pickerCard);

        NotificationCenter nc = NotificationCenter.getInstance(currentAccount);
        nc.addObserver(this, NotificationCenter.stickersDidLoad);
        nc.addObserver(this, NotificationCenter.featuredEmojiDidLoad);
        nc.addObserver(this, NotificationCenter.groupStickersDidLoad);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.emojiLoaded);
        observersRegistered = true;

        MediaDataController mdc = MediaDataController.getInstance(currentAccount);
        mdc.checkStickers(MediaDataController.TYPE_EMOJIPACKS);
        mdc.checkFeaturedEmoji();

        rebuildPickerData();
        refreshAllUi();
        return fragmentView;
    }

    @Override
    public void onFragmentDestroy() {
        if (observersRegistered) {
            NotificationCenter nc = NotificationCenter.getInstance(currentAccount);
            nc.removeObserver(this, NotificationCenter.stickersDidLoad);
            nc.removeObserver(this, NotificationCenter.featuredEmojiDidLoad);
            nc.removeObserver(this, NotificationCenter.groupStickersDidLoad);
            NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.emojiLoaded);
            observersRegistered = false;
        }
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.emojiLoaded) {
            invalidateEmojiViews();
            return;
        }
        if (id == NotificationCenter.stickersDidLoad
                || id == NotificationCenter.featuredEmojiDidLoad
                || id == NotificationCenter.groupStickersDidLoad) {
            rebuildPickerData();
            if (pinnedListView != null) {
                pinnedListView.refreshLabels();
            }
            if (previewPillRow != null) {
                Emoji.invalidateAll(previewPillRow);
            }
        }
    }

    private void invalidateEmojiViews() {
        if (previewPillRow != null) {
            Emoji.invalidateAll(previewPillRow);
        }
        if (pinnedListView != null) {
            Emoji.invalidateAll(pinnedListView);
        }
        if (pickerGrid != null) {
            Emoji.invalidateAll(pickerGrid);
        }
    }

    private void rebuildPickerData() {
        packTabs.clear();
        gridItems.clear();
        docIdToPackTitle.clear();

        MediaDataController mdc = MediaDataController.getInstance(currentAccount);

        // Category 0: Standard Reactions
        String standardTitle = LocaleController.getString(R.string.NexusQuickReactionsSectionStandard);
        packTabs.add(new PackTab(true, 0L, standardTitle, null, null, false, 0));
        gridItems.add(GridItem.header(standardTitle, false, 0));

        List<TLRPC.TL_availableReaction> enabled = mdc.getEnabledReactionsList();
        if (enabled != null) {
            for (int i = 0; i < enabled.size(); i++) {
                TLRPC.TL_availableReaction r = enabled.get(i);
                if (r != null && !TextUtils.isEmpty(r.reaction)) {
                    gridItems.add(GridItem.item(
                            0,
                            NexusQuickReactionsConfig.ReactionEntry.ofEmoji(r.reaction),
                            null, null, r.premium));
                }
            }
        }

        Set<Long> addedSetIds = new HashSet<>();

        // Categories 1..K: Installed custom emoji packs
        ArrayList<TLRPC.TL_messages_stickerSet> installed = mdc.getStickerSets(MediaDataController.TYPE_EMOJIPACKS);
        if (installed != null) {
            for (int i = 0; i < installed.size(); i++) {
                TLRPC.TL_messages_stickerSet set = installed.get(i);
                if (set == null || set.set == null || !set.set.emojis
                        || set.documents == null || set.documents.isEmpty()) {
                    continue;
                }
                if (!addedSetIds.add(set.set.id)) {
                    continue;
                }
                String title = !TextUtils.isEmpty(set.set.title)
                        ? set.set.title
                        : LocaleController.getString(R.string.NexusQuickReactionsCustomLabel);
                boolean prem = MessageObject.isPremiumEmojiPack(set);
                TLRPC.Document cover = findCoverDocument(set.documents, set.set.thumb_document_id);
                appendPackSection(set.set.id, title, cover, set, set.documents, prem);
            }
        }

        // Categories K+1..N: Featured / Premium emoji packs
        ArrayList<TLRPC.StickerSetCovered> featured = mdc.getFeaturedEmojiSets();
        if (featured != null) {
            for (int i = 0; i < featured.size(); i++) {
                TLRPC.StickerSetCovered covered = featured.get(i);
                if (covered == null || covered.set == null) {
                    continue;
                }
                if (!addedSetIds.add(covered.set.id)) {
                    continue;
                }

                List<TLRPC.Document> docs = null;
                boolean prem = true;
                Object parentObj = covered;

                if (covered instanceof TLRPC.TL_stickerSetFullCovered) {
                    docs = ((TLRPC.TL_stickerSetFullCovered) covered).documents;
                    prem = MessageObject.isPremiumEmojiPack(covered);
                } else if (covered instanceof TLRPC.TL_stickerSetNoCovered) {
                    TLRPC.TL_messages_stickerSet full = mdc.getStickerSet(
                            MediaDataController.getInputStickerSet(covered.set), covered.set.hash, true);
                    if (full != null && full.documents != null && !full.documents.isEmpty()) {
                        docs = full.documents;
                        prem = MessageObject.isPremiumEmojiPack(full);
                        parentObj = full;
                    } else {
                        requestedPackIds.add(covered.set.id);
                        continue;
                    }
                } else if (covered instanceof TLRPC.TL_stickerSetMultiCovered) {
                    docs = covered.covers;
                    prem = true;
                } else if (covered.cover != null) {
                    docs = Collections.singletonList(covered.cover);
                    prem = true;
                }

                if (docs == null || docs.isEmpty()) {
                    continue;
                }

                String title = !TextUtils.isEmpty(covered.set.title)
                        ? covered.set.title
                        : LocaleController.getString(R.string.NexusQuickReactionsCustomLabel);
                TLRPC.Document cover = findCoverDocument(docs, covered.set.thumb_document_id);
                appendPackSection(covered.set.id, title, cover, parentObj, docs, prem);
            }
        }

        if (activeCategoryIndex < 0 || activeCategoryIndex >= packTabs.size()) {
            activeCategoryIndex = Math.max(0, packTabs.size() - 1);
        }

        if (customHintView != null) {
            customHintView.setVisibility(packTabs.size() > 1 ? View.VISIBLE : View.GONE);
        }
        if (packTabsAdapter != null) {
            packTabsAdapter.notifyDataSetChanged();
        }
        if (pickerAdapter != null) {
            pickerAdapter.notifyDataSetChanged();
        }
    }

    private void appendPackSection(long setId, @NonNull String title, @Nullable TLRPC.Document cover,
                                   @Nullable Object parentObj, @NonNull List<TLRPC.Document> docs,
                                   boolean premiumOnly) {
        int categoryIndex = packTabs.size();
        int headerPos = gridItems.size();
        packTabs.add(new PackTab(false, setId, title, cover, parentObj, premiumOnly, headerPos));
        gridItems.add(GridItem.header(title, premiumOnly, categoryIndex));

        for (int i = 0; i < docs.size(); i++) {
            TLRPC.Document doc = docs.get(i);
            if (doc != null && doc.id != 0L) {
                if (!docIdToPackTitle.containsKey(doc.id)) {
                    docIdToPackTitle.put(doc.id, title);
                }
                gridItems.add(GridItem.item(
                        categoryIndex,
                        NexusQuickReactionsConfig.ReactionEntry.ofCustomEmoji(doc.id),
                        doc, parentObj, true));
            }
        }
    }

    @Nullable
    private static TLRPC.Document findCoverDocument(@NonNull List<TLRPC.Document> docs, long thumbDocId) {
        if (thumbDocId != 0L) {
            for (int i = 0; i < docs.size(); i++) {
                TLRPC.Document doc = docs.get(i);
                if (doc != null && doc.id == thumbDocId) {
                    return doc;
                }
            }
        }
        for (int i = 0; i < docs.size(); i++) {
            TLRPC.Document doc = docs.get(i);
            if (doc != null) {
                return doc;
            }
        }
        return null;
    }

    private void bindDocumentThumb(@NonNull BackupImageView imageView, @NonNull TLRPC.Document doc,
                                   @Nullable Object parentObject) {
        TLRPC.PhotoSize thumb = FileLoader.getClosestPhotoSizeWithSize(doc.thumbs, 90);
        SvgHelper.SvgDrawable svgThumb = DocumentObject.getSvgThumb(
                doc, Theme.key_windowBackgroundGray, 1.0f, 1f, getResourceProvider());
        if (MessageObject.isAnimatedStickerDocument(doc, true)
                || MessageObject.isVideoSticker(doc)) {
            imageView.setImage(
                    ImageLocation.getForDocument(doc), "66_66_firstframe",
                    ImageLocation.getForDocument(thumb, doc), null,
                    svgThumb, null, 0L, 1, parentObject);
        } else if (thumb != null) {
            imageView.setImage(
                    ImageLocation.getForDocument(thumb, doc), "66_66",
                    null, null, svgThumb, "webp", 0L, 1, parentObject);
        } else {
            imageView.setImage(
                    ImageLocation.getForDocument(doc), "66_66",
                    null, null, svgThumb, "webp", 0L, 1, parentObject);
        }
    }

    private void toggleReactionEntry(@NonNull NexusQuickReactionsConfig.ReactionEntry entry) {
        if (NexusQuickReactionsConfig.contains(entry)) {
            NexusQuickReactionsConfig.removeReaction(entry);
            refreshAllUi();
            return;
        }
        if (!NexusQuickReactionsConfig.addReaction(entry)) {
            showBulletin(R.raw.info, LocaleController.formatString(
                    R.string.NexusQuickReactionsMaxReached, NexusQuickReactionsConfig.MAX_PINNED_REACTIONS));
            return;
        }
        if (!NexusQuickReactionsConfig.isEnabled()) {
            NexusQuickReactionsConfig.setEnabled(true);
        }
        refreshAllUi();
    }

    private void refreshAllUi() {
        if (enableCheckCell != null) {
            enableCheckCell.setChecked(NexusQuickReactionsConfig.isEnabled());
        }
        List<NexusQuickReactionsConfig.ReactionEntry> pinned = NexusQuickReactionsConfig.getPinnedReactions();
        if (pinnedListView != null) {
            pinnedListView.setItems(pinned);
            ViewGroup.LayoutParams lp = pinnedListView.getLayoutParams();
            int targetHeight = pinned.isEmpty() ? 0 : dp(ReorderablePinnedList.ROW_HEIGHT_DP) * pinned.size();
            if (lp != null && lp.height != targetHeight) {
                lp.height = targetHeight;
                pinnedListView.setLayoutParams(lp);
            }
            pinnedListView.setVisibility(pinned.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (pinnedEmptyView != null) {
            pinnedEmptyView.setVisibility(pinned.isEmpty() ? View.VISIBLE : View.GONE);
        }
        refreshPreviewAndPicker();
    }

    private void refreshPreviewAndPicker() {
        Context ctx = getParentActivity();
        if (previewPillRow != null && ctx != null) {
            previewPillRow.removeAllViews();
            List<NexusQuickReactionsConfig.ReactionEntry> pinned = NexusQuickReactionsConfig.getPinnedReactions();
            int count = Math.min(MAX_PREVIEW_COUNT, pinned.size());
            if (count == 0) {
                TextView emptyTv = new TextView(ctx);
                emptyTv.setText("—");
                emptyTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
                emptyTv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
                previewPillRow.addView(emptyTv, LayoutHelper.createLinear(32, 32, Gravity.CENTER));
            } else {
                for (int i = 0; i < count; i++) {
                    NexusQuickReactionsConfig.ReactionEntry entry = pinned.get(i);
                    if (entry.isCustom()) {
                        BackupImageView img = new BackupImageView(ctx);
                        AnimatedEmojiDrawable drawable = AnimatedEmojiDrawable.make(
                                currentAccount, AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW, entry.documentId);
                        img.setImageDrawable(drawable);
                        previewPillRow.addView(img, LayoutHelper.createLinear(28, 28, Gravity.CENTER_VERTICAL, 3, 0, 3, 0));
                    } else {
                        TextView tv = new TextView(ctx);
                        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
                        tv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
                        tv.setGravity(Gravity.CENTER);
                        tv.setText(Emoji.replaceEmoji(entry.emoticon, tv.getPaint().getFontMetricsInt(), false));
                        previewPillRow.addView(tv, LayoutHelper.createLinear(34, 34, Gravity.CENTER_VERTICAL, 1, 0, 1, 0));
                    }
                }
            }
            Emoji.invalidateAll(previewPillRow);
        }
        if (pickerAdapter != null) {
            pickerAdapter.notifyDataSetChanged();
        }
    }

    private void confirmReset(@NonNull Context context) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.NexusQuickReactionsResetTitle));
        builder.setMessage(LocaleController.getString(R.string.NexusQuickReactionsResetMsg));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.Reset), (d, w) -> {
            NexusQuickReactionsConfig.resetToDefaults();
            refreshAllUi();
            showBulletin(R.raw.info, LocaleController.getString(R.string.NexusQuickReactionsResetDone));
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

    // ---- UI Builders ----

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

    // ---- Drag-and-drop Pinned Reactions list ----

    private static final class ReorderablePinnedList extends RecyclerView {
        interface Listener {
            void onOrderChanged(@NonNull List<NexusQuickReactionsConfig.ReactionEntry> newOrder);
            void onRemove(@NonNull NexusQuickReactionsConfig.ReactionEntry entry);
        }

        static final int ROW_HEIGHT_DP = 46;

        @Nullable private final ScrollView parentScroll;
        private final int currentAccount;
        private final Map<Long, String> docIdToPackTitle;
        private final Listener listener;
        private final List<NexusQuickReactionsConfig.ReactionEntry> items = new ArrayList<>();
        private final PinnedAdapter adapter;
        private final ItemTouchHelper touchHelper;

        ReorderablePinnedList(@NonNull Context context, @Nullable ScrollView parentScroll,
                              int currentAccount, @NonNull Map<Long, String> docIdToPackTitle,
                              @NonNull Listener listener) {
            super(context);
            this.parentScroll = parentScroll;
            this.currentAccount = currentAccount;
            this.docIdToPackTitle = docIdToPackTitle;
            this.listener = listener;
            setLayoutManager(new LinearLayoutManager(context));
            setNestedScrollingEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            setItemAnimator(null);
            adapter = new PinnedAdapter();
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

        void setItems(@NonNull List<NexusQuickReactionsConfig.ReactionEntry> newItems) {
            items.clear();
            items.addAll(newItems);
            adapter.notifyDataSetChanged();
        }

        void refreshLabels() {
            adapter.notifyDataSetChanged();
        }

        private final class PinnedAdapter extends RecyclerView.Adapter<PinnedHolder> {
            @NonNull
            @Override
            public PinnedHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                Context ctx = parent.getContext();
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP)));

                ImageView handle = new ImageView(ctx);
                handle.setImageResource(R.drawable.list_reorder);
                handle.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                handle.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.SRC_IN));
                row.addView(handle, LayoutHelper.createLinear(34, 34, Gravity.CENTER_VERTICAL, 0, 0, 6, 0));

                FrameLayout glyphHost = new FrameLayout(ctx);
                TextView emojiGlyph = new TextView(ctx);
                emojiGlyph.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
                emojiGlyph.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
                emojiGlyph.setGravity(Gravity.CENTER);
                glyphHost.addView(emojiGlyph, LayoutHelper.createFrame(30, 30, Gravity.CENTER));
                BackupImageView customGlyph = new BackupImageView(ctx);
                glyphHost.addView(customGlyph, LayoutHelper.createFrame(28, 28, Gravity.CENTER));
                row.addView(glyphHost, LayoutHelper.createLinear(34, 34, Gravity.CENTER_VERTICAL, 0, 0, 10, 0));

                TextView label = new TextView(ctx);
                label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                label.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
                label.setSingleLine(true);
                label.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(label, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL));

                TextView badge = new TextView(ctx);
                badge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
                badge.setTypeface(AndroidUtilities.bold());
                badge.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText));
                row.addView(badge, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 8, 0, 6, 0));

                ImageView removeBtn = new ImageView(ctx);
                removeBtn.setImageResource(R.drawable.msg_delete);
                removeBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                removeBtn.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.SRC_IN));
                removeBtn.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 1));
                row.addView(removeBtn, LayoutHelper.createLinear(34, 34, Gravity.CENTER_VERTICAL));

                return new PinnedHolder(row, handle, emojiGlyph, customGlyph, label, badge, removeBtn);
            }

            @Override
            public void onBindViewHolder(@NonNull PinnedHolder holder, int position) {
                NexusQuickReactionsConfig.ReactionEntry entry = items.get(position);
                if (entry.isCustom()) {
                    holder.emojiGlyph.setVisibility(View.GONE);
                    holder.customGlyph.setVisibility(View.VISIBLE);
                    holder.customGlyph.setImageDrawable(AnimatedEmojiDrawable.make(
                            currentAccount, AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW, entry.documentId));
                    String packTitle = docIdToPackTitle.get(entry.documentId);
                    holder.label.setText(!TextUtils.isEmpty(packTitle)
                            ? packTitle
                            : LocaleController.getString(R.string.NexusQuickReactionsCustomLabel));
                } else {
                    holder.customGlyph.setVisibility(View.GONE);
                    holder.customGlyph.clearImage();
                    holder.emojiGlyph.setVisibility(View.VISIBLE);
                    holder.emojiGlyph.setText(Emoji.replaceEmoji(
                            entry.emoticon, holder.emojiGlyph.getPaint().getFontMetricsInt(), false));
                    holder.label.setText(LocaleController.getString(R.string.NexusQuickReactionsStandardLabel));
                }
                holder.badge.setText("#" + (position + 1));
                holder.removeBtn.setOnClickListener(v -> listener.onRemove(entry));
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

    private static final class PinnedHolder extends RecyclerView.ViewHolder {
        final ImageView handle;
        final TextView emojiGlyph;
        final BackupImageView customGlyph;
        final TextView label;
        final TextView badge;
        final ImageView removeBtn;

        PinnedHolder(@NonNull View itemView, @NonNull ImageView handle, @NonNull TextView emojiGlyph,
                     @NonNull BackupImageView customGlyph, @NonNull TextView label,
                     @NonNull TextView badge, @NonNull ImageView removeBtn) {
            super(itemView);
            this.handle = handle;
            this.emojiGlyph = emojiGlyph;
            this.customGlyph = customGlyph;
            this.label = label;
            this.badge = badge;
            this.removeBtn = removeBtn;
        }
    }

    // ---- Top Horizontal Pack / Category Icon Strip ----

    private final class PackTabsAdapter extends RecyclerView.Adapter<PackTabHolder> {
        @NonNull
        @Override
        public PackTabHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            Context ctx = parent.getContext();
            FrameLayout cell = new FrameLayout(ctx);
            cell.setLayoutParams(new RecyclerView.LayoutParams(dp(40), dp(36)));

            FrameLayout pill = new FrameLayout(ctx);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(10));
            pill.setBackground(bg);

            ImageView standardIcon = new ImageView(ctx);
            standardIcon.setImageResource(R.drawable.emoji_love);
            standardIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            pill.addView(standardIcon, LayoutHelper.createFrame(22, 22, Gravity.CENTER));

            BackupImageView packImage = new BackupImageView(ctx);
            packImage.setAspectFit(true);
            packImage.getImageReceiver().setCurrentAccount(currentAccount);
            pill.addView(packImage, LayoutHelper.createFrame(26, 26, Gravity.CENTER));

            FrameLayout lockBadge = new FrameLayout(ctx);
            GradientDrawable lockBg = new GradientDrawable();
            lockBg.setShape(GradientDrawable.OVAL);
            lockBg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            lockBadge.setBackground(lockBg);
            ImageView lockIcon = new ImageView(ctx);
            lockIcon.setImageResource(R.drawable.msg_mini_lockedemoji);
            lockIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            lockIcon.setColorFilter(new PorterDuffColorFilter(
                    Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton), PorterDuff.Mode.SRC_IN));
            lockBadge.addView(lockIcon, LayoutHelper.createFrame(10, 10, Gravity.CENTER));
            pill.addView(lockBadge, LayoutHelper.createFrame(13, 13, Gravity.BOTTOM | Gravity.RIGHT, 0, 0, 1, 1));

            cell.addView(pill, LayoutHelper.createFrame(36, 36, Gravity.CENTER));
            return new PackTabHolder(cell, bg, standardIcon, packImage, lockBadge);
        }

        @Override
        public void onBindViewHolder(@NonNull PackTabHolder holder, int position) {
            PackTab tab = packTabs.get(position);
            boolean active = position == activeCategoryIndex;
            boolean isPremium = UserConfig.getInstance(currentAccount).isPremium();
            int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);

            holder.bg.setColor(active ? ColorUtils.setAlphaComponent(accent, 38) : 0x00000000);
            holder.bg.setStroke(active ? dp(1.25f) : 0, active ? accent : 0);
            holder.itemView.setContentDescription(tab.title);

            if (tab.isStandard) {
                holder.packImage.setVisibility(View.GONE);
                holder.packImage.clearImage();
                holder.lockBadge.setVisibility(View.GONE);
                holder.standardIcon.setVisibility(View.VISIBLE);
                int iconColor = active ? accent : Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon);
                holder.standardIcon.setColorFilter(new PorterDuffColorFilter(iconColor, PorterDuff.Mode.SRC_IN));
            } else {
                holder.standardIcon.setVisibility(View.GONE);
                holder.packImage.setVisibility(View.VISIBLE);
                if (tab.coverDoc != null) {
                    bindDocumentThumb(holder.packImage, tab.coverDoc, tab.parentObject);
                } else {
                    holder.packImage.clearImage();
                }
                boolean locked = tab.premiumOnly && !isPremium;
                holder.packImage.setAlpha(locked ? 0.65f : 1f);
                holder.lockBadge.setVisibility(locked ? View.VISIBLE : View.GONE);
            }

            holder.itemView.setOnClickListener(v -> {
                int pos = holder.getAdapterPosition();
                if (pos == RecyclerView.NO_POSITION || pos < 0 || pos >= packTabs.size()) {
                    return;
                }
                PackTab target = packTabs.get(pos);
                activeCategoryIndex = pos;
                suppressScrollSync = true;
                packTabsAdapter.notifyDataSetChanged();
                pickerLayoutManager.scrollToPositionWithOffset(target.headerGridPosition, 0);
                pickerGrid.post(() -> suppressScrollSync = false);
            });
        }

        @Override
        public int getItemCount() {
            return packTabs.size();
        }
    }

    private static final class PackTabHolder extends RecyclerView.ViewHolder {
        final GradientDrawable bg;
        final ImageView standardIcon;
        final BackupImageView packImage;
        final View lockBadge;

        PackTabHolder(@NonNull View itemView, @NonNull GradientDrawable bg, @NonNull ImageView standardIcon,
                      @NonNull BackupImageView packImage, @NonNull View lockBadge) {
            super(itemView);
            this.bg = bg;
            this.standardIcon = standardIcon;
            this.packImage = packImage;
            this.lockBadge = lockBadge;
        }
    }

    // ---- Unified Sectioned Emoji & Pack Picker Grid ----

    private final class PickerAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override
        public int getItemViewType(int position) {
            return gridItems.get(position).isHeader ? VIEW_TYPE_HEADER : VIEW_TYPE_ITEM;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            Context ctx = parent.getContext();
            if (viewType == VIEW_TYPE_HEADER) {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(4), dp(4), dp(4), dp(2));
                row.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)));

                TextView titleView = new TextView(ctx);
                titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
                titleView.setTypeface(AndroidUtilities.bold());
                titleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
                titleView.setSingleLine(true);
                titleView.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(titleView, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL));

                TextView premiumBadge = new TextView(ctx);
                premiumBadge.setText("Premium");
                premiumBadge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10.5f);
                premiumBadge.setTypeface(AndroidUtilities.bold());
                int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
                premiumBadge.setTextColor(accent);
                GradientDrawable badgeBg = new GradientDrawable();
                badgeBg.setCornerRadius(dp(8));
                badgeBg.setColor(ColorUtils.setAlphaComponent(accent, 28));
                premiumBadge.setBackground(badgeBg);
                premiumBadge.setPadding(dp(6), dp(1), dp(6), dp(1));
                row.addView(premiumBadge, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 6, 0, 0, 0));

                return new SectionHeaderHolder(row, titleView, premiumBadge);
            }

            FrameLayout cell = new FrameLayout(ctx);
            cell.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

            FrameLayout tile = new FrameLayout(ctx);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(12));
            tile.setBackground(bg);

            TextView emojiView = new TextView(ctx);
            emojiView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24);
            emojiView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            emojiView.setGravity(Gravity.CENTER);
            tile.addView(emojiView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER));

            BackupImageView imageView = new BackupImageView(ctx);
            imageView.setAspectFit(true);
            imageView.getImageReceiver().setCurrentAccount(currentAccount);
            tile.addView(imageView, LayoutHelper.createFrame(32, 32, Gravity.CENTER));

            TextView orderBadge = new TextView(ctx);
            orderBadge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 9.5f);
            orderBadge.setTypeface(AndroidUtilities.bold());
            orderBadge.setTextColor(0xFFFFFFFF);
            orderBadge.setGravity(Gravity.CENTER);
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setCornerRadius(dp(8));
            badgeBg.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton));
            orderBadge.setBackground(badgeBg);
            orderBadge.setPadding(dp(3), 0, dp(3), 0);
            tile.addView(orderBadge, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 14, Gravity.TOP | Gravity.RIGHT, 0, 2, 2, 0));

            cell.addView(tile, LayoutHelper.createFrame(46, 46, Gravity.CENTER));
            return new PickerHolder(cell, bg, emojiView, imageView, orderBadge);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder rawHolder, int position) {
            GridItem item = gridItems.get(position);
            boolean isPremium = UserConfig.getInstance(currentAccount).isPremium();

            if (item.isHeader) {
                SectionHeaderHolder holder = (SectionHeaderHolder) rawHolder;
                holder.titleView.setText(item.headerTitle != null ? item.headerTitle : "");
                holder.premiumBadge.setVisibility(item.headerPremium && !isPremium ? View.VISIBLE : View.GONE);
                return;
            }

            PickerHolder holder = (PickerHolder) rawHolder;
            NexusQuickReactionsConfig.ReactionEntry entry = item.entry;
            if (entry == null) {
                return;
            }

            int idx = NexusQuickReactionsConfig.indexOf(entry);
            boolean selected = idx >= 0;
            int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton);
            holder.bg.setColor(selected
                    ? ColorUtils.setAlphaComponent(accent, 34)
                    : ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_windowBackgroundGray), 180));
            holder.bg.setStroke(dp(selected ? 1.5f : 0), selected ? accent : 0);

            if (selected) {
                holder.orderBadge.setVisibility(View.VISIBLE);
                holder.orderBadge.setText(String.valueOf(idx + 1));
            } else {
                holder.orderBadge.setVisibility(View.GONE);
            }

            if (entry.isCustom() && item.document != null) {
                holder.emojiView.setVisibility(View.GONE);
                holder.imageView.setVisibility(View.VISIBLE);
                bindDocumentThumb(holder.imageView, item.document, item.parentObject);
                holder.imageView.setAlpha(item.premiumOnly && !isPremium ? 0.55f : 1f);
            } else {
                holder.imageView.setVisibility(View.GONE);
                holder.imageView.clearImage();
                holder.emojiView.setVisibility(View.VISIBLE);
                holder.emojiView.setText(Emoji.replaceEmoji(
                        entry.emoticon, holder.emojiView.getPaint().getFontMetricsInt(), false));
                holder.emojiView.setAlpha(item.premiumOnly && !isPremium ? 0.55f : 1f);
            }
            holder.itemView.setOnClickListener(v -> toggleReactionEntry(entry));
        }

        @Override
        public int getItemCount() {
            return gridItems.size();
        }
    }

    private static final class SectionHeaderHolder extends RecyclerView.ViewHolder {
        final TextView titleView;
        final TextView premiumBadge;

        SectionHeaderHolder(@NonNull View itemView, @NonNull TextView titleView, @NonNull TextView premiumBadge) {
            super(itemView);
            this.titleView = titleView;
            this.premiumBadge = premiumBadge;
        }
    }

    private static final class PickerHolder extends RecyclerView.ViewHolder {
        final GradientDrawable bg;
        final TextView emojiView;
        final BackupImageView imageView;
        final TextView orderBadge;

        PickerHolder(@NonNull View itemView, @NonNull GradientDrawable bg, @NonNull TextView emojiView,
                     @NonNull BackupImageView imageView, @NonNull TextView orderBadge) {
            super(itemView);
            this.bg = bg;
            this.emojiView = emojiView;
            this.imageView = imageView;
            this.orderBadge = orderBadge;
        }
    }
}
