package tw.nekomimi.nekogram.nexus.icons;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.ColorFilter;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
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
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DocumentObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SvgHelper;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import tw.nekomimi.nekogram.nexus.fonts.NexusFontManager;

/**
 * Lightweight BottomSheet picker for replacing a single {@link NexusIconSlot} with:
 * <ul>
 *     <li>Regular / Recent Stickers</li>
 *     <li>Custom Emoji (no Premium gate — copied locally)</li>
 *     <li>Local Gallery Image (PNG / WebP)</li>
 * </ul>
 * Deliberately avoids {@code HwEmojis} / {@code SelectAnimatedEmojiDialog} so it never stalls
 * global sticker decoding queues.
 */
public class NexusIconPickerSheet extends BottomSheet implements NotificationCenter.NotificationCenterDelegate {

    private static final int TAB_STICKERS = 0;
    private static final int TAB_EMOJI = 1;
    private static final int TAB_GALLERY = 2;
    private static final int GRID_SPAN = 5;
    private static final int MAX_RECENT_STICKERS = 25;

    private static final int VIEW_TYPE_HEADER = 0;
    private static final int VIEW_TYPE_DOCUMENT = 1;

    private static final class PickerItem {
        final boolean isHeader;
        @Nullable final String title;
        @Nullable final TLRPC.Document document;
        @Nullable final Object parentObject;
        @NonNull final NexusIconEntry.Kind kind;

        static PickerItem header(@NonNull String title) {
            return new PickerItem(true, title, null, null, NexusIconEntry.Kind.STICKER);
        }

        static PickerItem document(@NonNull TLRPC.Document doc, @Nullable Object parentObject, @NonNull NexusIconEntry.Kind kind) {
            return new PickerItem(false, null, doc, parentObject, kind);
        }

        private PickerItem(boolean isHeader, @Nullable String title, @Nullable TLRPC.Document document,
                           @Nullable Object parentObject, @NonNull NexusIconEntry.Kind kind) {
            this.isHeader = isHeader;
            this.title = title;
            this.document = document;
            this.parentObject = parentObject;
            this.kind = kind;
        }
    }

    private final BaseFragment parentFragment;
    private final int currentAccount;
    private final NexusIconSlot slot;
    private final int fallbackDrawableRes;
    private final Runnable onPickGallery;
    private final Runnable onChanged;

    private final List<PickerItem> pickerItems = new ArrayList<>();
    private final PickerAdapter pickerAdapter;

    private final ImageView preview24;
    private final ImageView preview28;
    private final TextView resetButton;
    private final TextView scaleValueText;
    private final TextView[] tabViews = new TextView[3];
    private final RecyclerView recyclerView;
    private final TextView emptyView;
    private final View gridContainer;
    private final View galleryContainer;

    private boolean tintWithTheme;
    private float scale;
    private boolean animate;
    private int activeTab = TAB_STICKERS;

    private boolean observersRegistered;
    private boolean observersRemoved;
    private boolean dismissed;

    @Nullable private String pendingFileName;
    @Nullable private TLRPC.Document pendingDoc;
    @Nullable private String pendingExt;
    @Nullable private NexusIconEntry.Kind pendingKind;
    private long pendingSetId;
    private long pendingSetHash;

    public NexusIconPickerSheet(
            @NonNull Context context,
            @NonNull BaseFragment parentFragment,
            int currentAccount,
            @NonNull NexusIconSlot slot,
            int fallbackDrawableRes,
            @NonNull Runnable onPickGallery,
            @NonNull Runnable onChanged) {
        super(context, false, parentFragment.getResourceProvider());
        this.parentFragment = parentFragment;
        this.currentAccount = currentAccount;
        this.slot = slot;
        this.fallbackDrawableRes = fallbackDrawableRes;
        this.onPickGallery = onPickGallery;
        this.onChanged = onChanged;

        NexusIconEntry existing = NexusIconConfig.getEntry(slot);
        if (existing != null) {
            this.tintWithTheme = existing.tintWithTheme;
            this.scale = existing.scale;
            this.animate = existing.animate;
        } else {
            this.tintWithTheme = false;
            this.scale = NexusIconEntry.DEFAULT_SCALE;
            this.animate = true;
        }

        setApplyBottomPadding(false);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(16));

        // Header row
        LinearLayout headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleView = new TextView(context);
        titleView.setText(NexusIconStudioActivity.getSlotDisplayName(slot));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setTextColor(getThemedColor(Theme.key_dialogTextBlack));
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        headerRow.addView(titleView, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 0, 0, 8, 0));

        resetButton = createPillButton(context, LocaleController.getString(R.string.NexusIconPickerResetSlot), false);
        resetButton.setOnClickListener(v -> {
            clearPendingDownload();
            NexusIconConfig.clearEntry(slot);
            refreshPreviews();
            onChanged.run();
            showNotice(R.raw.info, LocaleController.getString(R.string.NexusIconPickerCleared));
        });
        headerRow.addView(resetButton, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32, Gravity.CENTER_VERTICAL));
        root.addView(headerRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        // Live real-size preview card (24dp & 28dp)
        LinearLayout previewCard = new LinearLayout(context);
        previewCard.setOrientation(LinearLayout.HORIZONTAL);
        previewCard.setGravity(Gravity.CENTER);
        previewCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        previewCard.setClipChildren(false);
        previewCard.setClipToPadding(false);
        GradientDrawable previewBg = new GradientDrawable();
        previewBg.setCornerRadius(dp(14));
        previewBg.setColor(ColorUtils.setAlphaComponent(getThemedColor(Theme.key_windowBackgroundGray), 210));
        previewCard.setBackground(previewBg);

        preview24 = new ImageView(context);
        preview24.setScaleType(ImageView.ScaleType.FIT_CENTER);
        previewCard.addView(createPreviewPill(context, preview24, 24, LocaleController.getString(R.string.NexusIconPickerPreview24)),
                LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 0, 0, 6, 0));

        preview28 = new ImageView(context);
        preview28.setScaleType(ImageView.ScaleType.FIT_CENTER);
        previewCard.addView(createPreviewPill(context, preview28, 28, LocaleController.getString(R.string.NexusIconPickerPreview28)),
                LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 6, 0, 0, 0));

        root.addView(previewCard, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        // Options card (scale slider + tint + animate)
        LinearLayout optionsCard = new LinearLayout(context);
        optionsCard.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable optionsBg = new GradientDrawable();
        optionsBg.setCornerRadius(dp(14));
        optionsBg.setColor(ColorUtils.setAlphaComponent(getThemedColor(Theme.key_windowBackgroundGray), 140));
        optionsCard.setBackground(optionsBg);
        optionsCard.setPadding(dp(12), dp(8), dp(12), dp(4));

        LinearLayout scaleHeader = new LinearLayout(context);
        scaleHeader.setOrientation(LinearLayout.HORIZONTAL);
        scaleHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView scaleLabel = new TextView(context);
        scaleLabel.setText(LocaleController.getString(R.string.NexusIconPickerOptionScale));
        scaleLabel.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        scaleLabel.setTextColor(getThemedColor(Theme.key_dialogTextBlack));
        scaleHeader.addView(scaleLabel, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

        scaleValueText = new TextView(context);
        scaleValueText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f);
        scaleValueText.setTypeface(AndroidUtilities.bold());
        scaleValueText.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlueButton));
        scaleValueText.setText(Math.round(scale * 100f) + "%");
        scaleHeader.addView(scaleValueText, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
        optionsCard.addView(scaleHeader, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        SeekBar scaleBar = new SeekBar(context);
        int minPercent = Math.round(NexusIconEntry.MIN_SCALE * 100f);
        int maxPercent = Math.round(NexusIconEntry.MAX_SCALE * 100f);
        scaleBar.setMax(maxPercent - minPercent);
        scaleBar.setProgress(Math.max(0, Math.min(maxPercent - minPercent, Math.round(scale * 100f) - minPercent)));
        scaleBar.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP
                    || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                v.getParent().requestDisallowInterceptTouchEvent(false);
            }
            return false;
        });
        scaleBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                int pct = minPercent + progress;
                scale = pct / 100f;
                scaleValueText.setText(pct + "%");
                applyOptionsIfEntryExists();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                applyOptionsIfEntryExists();
            }
        });
        optionsCard.addView(scaleBar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 32, 0, 0, 0, 2));

        TextCheckCell tintCell = new TextCheckCell(context, 4, true, resourcesProvider);
        tintCell.setTextAndCheck(LocaleController.getString(R.string.NexusIconPickerOptionTint), tintWithTheme, false);
        tintCell.setOnClickListener(v -> {
            tintWithTheme = !tintWithTheme;
            tintCell.setChecked(tintWithTheme);
            applyOptionsIfEntryExists();
        });
        optionsCard.addView(tintCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView tintHint = new TextView(context);
        tintHint.setText(LocaleController.getString(R.string.NexusIconPickerOptionTintHint));
        tintHint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11.5f);
        tintHint.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        tintHint.setPadding(dp(16), dp(0), dp(16), dp(6));
        optionsCard.addView(tintHint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        View tintDivider = new View(context);
        tintDivider.setBackgroundColor(ColorUtils.setAlphaComponent(getThemedColor(Theme.key_windowBackgroundWhiteGrayText), 0x1E));
        optionsCard.addView(tintDivider, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1, 16, 0, 16, 0));

        TextCheckCell animateCell = new TextCheckCell(context, 4, true, resourcesProvider);
        animateCell.setTextAndCheck(LocaleController.getString(R.string.NexusIconPickerOptionAnimate), animate, false);
        animateCell.setOnClickListener(v -> {
            animate = !animate;
            animateCell.setChecked(animate);
            applyOptionsIfEntryExists();
        });
        optionsCard.addView(animateCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        root.addView(optionsCard, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        // 3-tab selector (Stickers | Custom Emoji | Gallery)
        LinearLayout tabBar = new LinearLayout(context);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        String[] tabTitles = {
                LocaleController.getString(R.string.NexusIconPickerTabStickers),
                LocaleController.getString(R.string.NexusIconPickerTabEmoji),
                LocaleController.getString(R.string.NexusIconPickerTabGallery)
        };
        for (int i = 0; i < 3; i++) {
            final int tabIdx = i;
            TextView tv = createPillButton(context, tabTitles[i], i == activeTab);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setOnClickListener(v -> selectTab(tabIdx));
            tabViews[i] = tv;
            tabBar.addView(tv, LayoutHelper.createLinear(0, 34, 1f, i == 0 ? 0 : 4, 0, i == 2 ? 0 : 4, 0));
        }
        root.addView(tabBar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

        // Grid container for Stickers & Custom Emoji tabs
        FrameLayout gridFrame = new FrameLayout(context);
        gridContainer = gridFrame;

        pickerAdapter = new PickerAdapter();
        recyclerView = new RecyclerView(context);
        GridLayoutManager layoutManager = new GridLayoutManager(context, GRID_SPAN);
        layoutManager.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                if (position >= 0 && position < pickerItems.size() && pickerItems.get(position).isHeader) {
                    return GRID_SPAN;
                }
                return 1;
            }
        });
        recyclerView.setLayoutManager(layoutManager);
        recyclerView.setAdapter(pickerAdapter);
        recyclerView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        recyclerView.setItemAnimator(null);
        gridFrame.addView(recyclerView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        emptyView = new TextView(context);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(dp(24), dp(24), dp(24), dp(24));
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        emptyView.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        emptyView.setVisibility(View.GONE);
        gridFrame.addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        root.addView(gridFrame, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 280));

        // Gallery tab container
        LinearLayout galleryCard = new LinearLayout(context);
        galleryCard.setOrientation(LinearLayout.VERTICAL);
        galleryCard.setGravity(Gravity.CENTER);
        galleryCard.setPadding(dp(20), dp(24), dp(20), dp(24));
        GradientDrawable galleryBg = new GradientDrawable();
        galleryBg.setCornerRadius(dp(14));
        galleryBg.setColor(ColorUtils.setAlphaComponent(getThemedColor(Theme.key_windowBackgroundGray), 160));
        galleryCard.setBackground(galleryBg);

        ImageView galleryIcon = new ImageView(context);
        galleryIcon.setImageResource(R.drawable.msg_gallery);
        galleryIcon.setColorFilter(new PorterDuffColorFilter(getThemedColor(Theme.key_windowBackgroundWhiteBlueButton), PorterDuff.Mode.SRC_IN));
        galleryCard.addView(galleryIcon, LayoutHelper.createLinear(42, 42, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 12));

        TextView galleryDesc = new TextView(context);
        galleryDesc.setText(LocaleController.getString(R.string.NexusIconPickerGalleryDesc));
        galleryDesc.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        galleryDesc.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        galleryDesc.setGravity(Gravity.CENTER);
        galleryCard.addView(galleryDesc, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 16));

        TextView pickGalleryBtn = createPillButton(context, LocaleController.getString(R.string.NexusIconPickerChooseGallery), true);
        pickGalleryBtn.setPadding(dp(18), 0, dp(18), 0);
        pickGalleryBtn.setOnClickListener(v -> {
            dismiss();
            onPickGallery.run();
        });
        galleryCard.addView(pickGalleryBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 40, Gravity.CENTER_HORIZONTAL));

        galleryCard.setVisibility(View.GONE);
        galleryContainer = galleryCard;
        root.addView(galleryCard, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 280));

        setCustomView(root);
        registerObservers();
        MediaDataController mdc = MediaDataController.getInstance(currentAccount);
        mdc.checkStickers(MediaDataController.TYPE_IMAGE);
        mdc.checkStickers(MediaDataController.TYPE_EMOJIPACKS);
        mdc.checkFeaturedEmoji();
        refreshPreviews();
        selectTab(TAB_STICKERS);
    }

    private void registerObservers() {
        if (observersRegistered || observersRemoved) {
            return;
        }
        NotificationCenter nc = NotificationCenter.getInstance(currentAccount);
        nc.addObserver(this, NotificationCenter.stickersDidLoad);
        nc.addObserver(this, NotificationCenter.recentDocumentsDidLoad);
        nc.addObserver(this, NotificationCenter.featuredEmojiDidLoad);
        nc.addObserver(this, NotificationCenter.groupStickersDidLoad);
        nc.addObserver(this, NotificationCenter.fileLoaded);
        nc.addObserver(this, NotificationCenter.fileLoadFailed);
        observersRegistered = true;
    }

    private void unregisterObservers() {
        if (!observersRegistered || observersRemoved) {
            return;
        }
        NotificationCenter nc = NotificationCenter.getInstance(currentAccount);
        nc.removeObserver(this, NotificationCenter.stickersDidLoad);
        nc.removeObserver(this, NotificationCenter.recentDocumentsDidLoad);
        nc.removeObserver(this, NotificationCenter.featuredEmojiDidLoad);
        nc.removeObserver(this, NotificationCenter.groupStickersDidLoad);
        nc.removeObserver(this, NotificationCenter.fileLoaded);
        nc.removeObserver(this, NotificationCenter.fileLoadFailed);
        observersRemoved = true;
    }

    @Override
    public void dismiss() {
        dismissed = true;
        clearPendingDownload();
        unregisterObservers();
        super.dismiss();
    }

    private void clearPendingDownload() {
        pendingFileName = null;
        pendingDoc = null;
        pendingExt = null;
        pendingKind = null;
        pendingSetId = 0L;
        pendingSetHash = 0L;
    }

    private LinearLayout createPreviewPill(@NonNull Context context, @NonNull ImageView targetView, int sizeDp, @NonNull String label) {
        LinearLayout pill = new LinearLayout(context);
        pill.setOrientation(LinearLayout.VERTICAL);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(8), dp(8), dp(8), dp(8));
        pill.setClipChildren(false);
        pill.setClipToPadding(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(getThemedColor(Theme.key_dialogBackground));
        pill.setBackground(bg);

        FrameLayout box = new FrameLayout(context);
        box.setClipChildren(false);
        box.setClipToPadding(false);
        box.addView(targetView, LayoutHelper.createFrame(sizeDp, sizeDp, Gravity.CENTER));
        pill.addView(box, LayoutHelper.createLinear(42, 42, Gravity.CENTER_HORIZONTAL));

        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11.5f);
        tv.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        pill.addView(tv, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 2, 0, 0));
        return pill;
    }

    private void applyOptionsIfEntryExists() {
        if (!NexusIconConfig.hasEntry(slot)) {
            return;
        }
        NexusIconConfig.updateEntryOptions(slot, tintWithTheme, scale, animate);
        refreshPreviews();
        onChanged.run();
    }

    private void refreshPreviews() {
        NexusIconEntry entry = NexusIconConfig.getEntry(slot);
        resetButton.setVisibility(entry != null ? View.VISIBLE : View.GONE);
        applyPreviewIcon(preview24, entry, 24);
        applyPreviewIcon(preview28, entry, 28);
    }

    private void applyPreviewIcon(@NonNull ImageView view, @Nullable NexusIconEntry entry, int sizeDp) {
        if (entry != null) {
            NexusIconDrawable custom = NexusIconManager.createDrawable(slot, sizeDp);
            if (custom != null) {
                custom.attachToView(view);
                if (custom.isTintWithTheme()) {
                    ColorFilter cf = new PorterDuffColorFilter(getThemedColor(Theme.key_windowBackgroundWhiteBlackText), PorterDuff.Mode.SRC_IN);
                    view.setColorFilter(cf);
                    custom.setColorFilter(cf);
                } else {
                    view.clearColorFilter();
                }
                view.setImageDrawable(custom);
                return;
            }
        }
        Drawable fallback = fallbackDrawableRes != 0 ? ContextCompat.getDrawable(getContext(), fallbackDrawableRes) : null;
        if (fallback != null) {
            view.setImageDrawable(fallback.mutate());
            view.setColorFilter(new PorterDuffColorFilter(getThemedColor(Theme.key_windowBackgroundWhiteBlackText), PorterDuff.Mode.SRC_IN));
        } else {
            view.setImageDrawable(null);
            view.clearColorFilter();
        }
    }

    private void selectTab(int tab) {
        activeTab = tab;
        for (int i = 0; i < tabViews.length; i++) {
            boolean selected = i == tab;
            stylePill(tabViews[i], selected);
            tabViews[i].setTypeface(selected ? AndroidUtilities.bold() : NexusFontManager.getRegularTypeface());
        }
        if (tab == TAB_GALLERY) {
            gridContainer.setVisibility(View.GONE);
            galleryContainer.setVisibility(View.VISIBLE);
        } else {
            galleryContainer.setVisibility(View.GONE);
            gridContainer.setVisibility(View.VISIBLE);
            rebuildPickerItems();
        }
    }

    private void rebuildPickerItems() {
        pickerItems.clear();
        MediaDataController mdc = MediaDataController.getInstance(currentAccount);

        if (activeTab == TAB_STICKERS) {
            ArrayList<TLRPC.Document> recents = mdc.getRecentStickers(MediaDataController.TYPE_IMAGE);
            if (recents != null && !recents.isEmpty()) {
                pickerItems.add(PickerItem.header(LocaleController.getString(R.string.NexusIconPickerRecentHeader)));
                int limit = Math.min(MAX_RECENT_STICKERS, recents.size());
                for (int i = 0; i < limit; i++) {
                    TLRPC.Document doc = recents.get(i);
                    if (doc != null) {
                        pickerItems.add(PickerItem.document(doc, resolveStickerParentObject(doc, "recent"), NexusIconEntry.Kind.STICKER));
                    }
                }
            }
            ArrayList<TLRPC.TL_messages_stickerSet> sets = mdc.getStickerSets(MediaDataController.TYPE_IMAGE);
            if (sets != null) {
                for (TLRPC.TL_messages_stickerSet set : sets) {
                    if (set == null || set.documents == null || set.documents.isEmpty()) {
                        continue;
                    }
                    String title = set.set != null && !TextUtils.isEmpty(set.set.title) ? set.set.title : "";
                    if (!title.isEmpty()) {
                        pickerItems.add(PickerItem.header(title));
                    }
                    for (TLRPC.Document doc : set.documents) {
                        if (doc != null) {
                            pickerItems.add(PickerItem.document(doc, set, NexusIconEntry.Kind.STICKER));
                        }
                    }
                }
            }
            if (pickerItems.isEmpty()) {
                mdc.checkStickers(MediaDataController.TYPE_IMAGE);
                mdc.loadRecents(MediaDataController.TYPE_IMAGE, false, true, false);
                emptyView.setText(LocaleController.getString(R.string.NexusIconPickerEmptyStickers));
                emptyView.setVisibility(View.VISIBLE);
                recyclerView.setVisibility(View.GONE);
            } else {
                emptyView.setVisibility(View.GONE);
                recyclerView.setVisibility(View.VISIBLE);
            }
        } else if (activeTab == TAB_EMOJI) {
            Set<Long> addedSetIds = new HashSet<>();
            ArrayList<TLRPC.TL_messages_stickerSet> sets = mdc.getStickerSets(MediaDataController.TYPE_EMOJIPACKS);
            if (sets != null) {
                for (TLRPC.TL_messages_stickerSet set : sets) {
                    if (set == null || set.set == null || set.documents == null || set.documents.isEmpty()) {
                        continue;
                    }
                    if (!addedSetIds.add(set.set.id)) {
                        continue;
                    }
                    String title = !TextUtils.isEmpty(set.set.title) ? set.set.title : "";
                    if (!title.isEmpty()) {
                        pickerItems.add(PickerItem.header(title));
                    }
                    for (TLRPC.Document doc : set.documents) {
                        if (doc != null) {
                            pickerItems.add(PickerItem.document(doc, set, NexusIconEntry.Kind.CUSTOM_EMOJI));
                        }
                    }
                }
            }
            ArrayList<TLRPC.StickerSetCovered> featured = mdc.getFeaturedEmojiSets();
            if (featured != null) {
                for (int i = 0; i < featured.size(); i++) {
                    TLRPC.StickerSetCovered covered = featured.get(i);
                    if (covered == null || covered.set == null || !addedSetIds.add(covered.set.id)) {
                        continue;
                    }
                    List<TLRPC.Document> docs = null;
                    Object parentObj = covered;
                    if (covered instanceof TLRPC.TL_stickerSetFullCovered) {
                        docs = ((TLRPC.TL_stickerSetFullCovered) covered).documents;
                    } else if (covered instanceof TLRPC.TL_stickerSetNoCovered) {
                        TLRPC.TL_messages_stickerSet full = mdc.getStickerSet(
                                MediaDataController.getInputStickerSet(covered.set), covered.set.hash, true);
                        if (full != null && full.documents != null && !full.documents.isEmpty()) {
                            docs = full.documents;
                            parentObj = full;
                        } else {
                            continue;
                        }
                    } else if (covered instanceof TLRPC.TL_stickerSetMultiCovered) {
                        docs = covered.covers;
                    } else if (covered.cover != null) {
                        docs = Collections.singletonList(covered.cover);
                    }
                    if (docs == null || docs.isEmpty()) {
                        continue;
                    }
                    String title = !TextUtils.isEmpty(covered.set.title) ? covered.set.title : "";
                    if (!title.isEmpty()) {
                        pickerItems.add(PickerItem.header(title));
                    }
                    for (TLRPC.Document doc : docs) {
                        if (doc != null) {
                            pickerItems.add(PickerItem.document(doc, parentObj, NexusIconEntry.Kind.CUSTOM_EMOJI));
                        }
                    }
                }
            }
            if (pickerItems.isEmpty()) {
                mdc.checkStickers(MediaDataController.TYPE_EMOJIPACKS);
                mdc.checkFeaturedEmoji();
                emptyView.setText(LocaleController.getString(R.string.NexusIconPickerEmptyEmoji));
                emptyView.setVisibility(View.VISIBLE);
                recyclerView.setVisibility(View.GONE);
            } else {
                emptyView.setVisibility(View.GONE);
                recyclerView.setVisibility(View.VISIBLE);
            }
        }
        pickerAdapter.notifyDataSetChanged();
    }

    @Nullable
    private static Object resolveStickerParentObject(@NonNull TLRPC.Document doc, @Nullable Object fallback) {
        if (doc.attributes != null) {
            for (int i = 0; i < doc.attributes.size(); i++) {
                TLRPC.DocumentAttribute attr = doc.attributes.get(i);
                if (attr instanceof TLRPC.TL_documentAttributeSticker
                        && attr.stickerset instanceof TLRPC.TL_inputStickerSetID) {
                    return attr.stickerset;
                }
            }
        }
        return fallback;
    }

    private void importDocument(@NonNull TLRPC.Document doc, @Nullable Object parentObject, @NonNull NexusIconEntry.Kind kind) {
        final String ext;
        if (MessageObject.isAnimatedStickerDocument(doc, true)) {
            ext = "tgs";
        } else if (MessageObject.isVideoSticker(doc)) {
            ext = "webm";
        } else {
            ext = "webp";
        }

        long setId = 0L;
        long setHash = 0L;
        if (doc.attributes != null) {
            for (TLRPC.DocumentAttribute attr : doc.attributes) {
                if (attr instanceof TLRPC.TL_documentAttributeSticker || attr instanceof TLRPC.TL_documentAttributeCustomEmoji) {
                    if (attr.stickerset instanceof TLRPC.TL_inputStickerSetID) {
                        setId = attr.stickerset.id;
                        setHash = attr.stickerset.access_hash;
                        break;
                    }
                }
            }
        }

        FileLoader loader = FileLoader.getInstance(currentAccount);
        File existing = loader.getPathToAttach(doc, true);
        if (existing == null || !existing.exists() || existing.length() <= 0) {
            existing = loader.getPathToAttach(doc, false);
        }
        if (existing != null && existing.exists() && existing.length() > 0) {
            importLocalFileAsync(existing, ext, kind, doc.id, setId, setHash);
            return;
        }

        pendingFileName = FileLoader.getAttachFileName(doc);
        pendingDoc = doc;
        pendingExt = ext;
        pendingKind = kind;
        pendingSetId = setId;
        pendingSetHash = setHash;
        loader.loadFile(doc, parentObject, FileLoader.PRIORITY_HIGH, 1);
        showNotice(R.raw.info, LocaleController.getString(R.string.NexusIconPickerDownloading));
    }

    private void importLocalFileAsync(
            @NonNull File source,
            @NonNull String ext,
            @NonNull NexusIconEntry.Kind kind,
            long docId,
            long setId,
            long setHash) {
        final boolean optTint = tintWithTheme;
        final float optScale = scale;
        final boolean optAnimate = animate;
        Utilities.globalQueue.postRunnable(() -> {
            NexusIconEntry imported = null;
            try {
                imported = NexusIconConfig.importFromFile(
                        slot, source, ext, kind, docId, setId, setHash,
                        optTint, optScale, optAnimate);
            } catch (Throwable e) {
                FileLog.e("NexusIconPickerSheet importLocalFileAsync failed", e);
            }
            final boolean success = imported != null;
            AndroidUtilities.runOnUIThread(() -> {
                if (dismissed) {
                    if (success) {
                        onChanged.run();
                    }
                    return;
                }
                if (success) {
                    refreshPreviews();
                    onChanged.run();
                    showNotice(R.raw.contact_check, LocaleController.getString(R.string.NexusIconPickerApplied));
                } else {
                    showNotice(R.raw.error, LocaleController.getString(R.string.NexusIconPickerLoadFailed));
                }
            });
        });
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (dismissed) {
            return;
        }
        if (id == NotificationCenter.stickersDidLoad || id == NotificationCenter.recentDocumentsDidLoad) {
            if (activeTab == TAB_STICKERS || activeTab == TAB_EMOJI) {
                rebuildPickerItems();
            }
        } else if (id == NotificationCenter.featuredEmojiDidLoad || id == NotificationCenter.groupStickersDidLoad) {
            if (activeTab == TAB_EMOJI) {
                rebuildPickerItems();
            }
        } else if (id == NotificationCenter.fileLoaded) {
            if (pendingFileName == null || args == null || args.length == 0) {
                return;
            }
            String fileName = args[0] instanceof String ? (String) args[0] : null;
            if (!pendingFileName.equals(fileName)) {
                return;
            }
            File loadedFile = args.length > 1 && args[1] instanceof File ? (File) args[1] : null;
            if ((loadedFile == null || !loadedFile.exists() || loadedFile.length() <= 0) && pendingDoc != null) {
                FileLoader loader = FileLoader.getInstance(currentAccount);
                loadedFile = loader.getPathToAttach(pendingDoc, true);
                if (loadedFile == null || !loadedFile.exists() || loadedFile.length() <= 0) {
                    loadedFile = loader.getPathToAttach(pendingDoc, false);
                }
            }
            TLRPC.Document doc = pendingDoc;
            String ext = pendingExt;
            NexusIconEntry.Kind kind = pendingKind;
            long setId = pendingSetId;
            long setHash = pendingSetHash;
            clearPendingDownload();

            if (loadedFile != null && loadedFile.exists() && loadedFile.length() > 0
                    && doc != null && ext != null && kind != null) {
                importLocalFileAsync(loadedFile, ext, kind, doc.id, setId, setHash);
            } else {
                showNotice(R.raw.error, LocaleController.getString(R.string.NexusIconPickerLoadFailed));
            }
        } else if (id == NotificationCenter.fileLoadFailed) {
            if (pendingFileName == null || args == null || args.length == 0) {
                return;
            }
            String fileName = args[0] instanceof String ? (String) args[0] : null;
            if (!pendingFileName.equals(fileName)) {
                return;
            }
            clearPendingDownload();
            showNotice(R.raw.error, LocaleController.getString(R.string.NexusIconPickerLoadFailed));
        }
    }

    private void showNotice(int rawRes, @NonNull String text) {
        try {
            if (parentFragment != null && parentFragment.getParentActivity() != null && !dismissed) {
                BulletinFactory.of(parentFragment).createSimpleBulletin(rawRes, text).show();
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            Toast.makeText(getContext(), text, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }

    private TextView createPillButton(@NonNull Context context, @NonNull String text, boolean active) {
        TextView btn = new TextView(context);
        btn.setText(text);
        btn.setGravity(Gravity.CENTER);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        btn.setPadding(dp(12), 0, dp(12), 0);
        stylePill(btn, active);
        return btn;
    }

    private void stylePill(@NonNull TextView btn, boolean active) {
        int accent = getThemedColor(Theme.key_windowBackgroundWhiteBlueButton);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        if (active) {
            bg.setColor(accent);
            btn.setTextColor(0xFFFFFFFF);
            btn.setTypeface(AndroidUtilities.bold());
        } else {
            bg.setColor(ColorUtils.setAlphaComponent(getThemedColor(Theme.key_windowBackgroundGray), 220));
            btn.setTextColor(getThemedColor(Theme.key_dialogTextBlack));
            btn.setTypeface(NexusFontManager.getRegularTypeface());
        }
        btn.setBackground(bg);
    }

    private final class PickerAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        @Override
        public int getItemViewType(int position) {
            return pickerItems.get(position).isHeader ? VIEW_TYPE_HEADER : VIEW_TYPE_DOCUMENT;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            Context ctx = parent.getContext();
            if (viewType == VIEW_TYPE_HEADER) {
                TextView tv = new TextView(ctx);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
                tv.setTypeface(AndroidUtilities.bold());
                tv.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlueHeader));
                tv.setPadding(dp(6), dp(10), dp(6), dp(4));
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                return new RecyclerView.ViewHolder(tv) {
                };
            }
            FrameLayout cell = new FrameLayout(ctx);
            cell.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
            cell.setPadding(dp(4), dp(4), dp(4), dp(4));
            BackupImageView imageView = new BackupImageView(ctx);
            imageView.setAspectFit(true);
            imageView.getImageReceiver().setCurrentAccount(currentAccount);
            cell.addView(imageView, LayoutHelper.createFrame(48, 48, Gravity.CENTER));
            cell.setBackground(Theme.getSelectorDrawable(false));
            return new DocHolder(cell, imageView);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            PickerItem item = pickerItems.get(position);
            if (item.isHeader) {
                ((TextView) holder.itemView).setText(item.title != null ? item.title : "");
                return;
            }
            DocHolder dh = (DocHolder) holder;
            TLRPC.Document doc = item.document;
            if (doc == null) {
                dh.imageView.clearImage();
                dh.itemView.setOnClickListener(null);
                return;
            }
            TLRPC.PhotoSize thumb = FileLoader.getClosestPhotoSizeWithSize(doc.thumbs, 90);
            SvgHelper.SvgDrawable svgThumb = DocumentObject.getSvgThumb(
                    doc, Theme.key_emptyListPlaceholder, 0.22f, 1f, resourcesProvider);
            boolean hasRasterThumb = thumb != null
                    && !(thumb instanceof TLRPC.TL_photoStrippedSize)
                    && !(thumb instanceof TLRPC.TL_photoPathSize);
            if (MessageObject.isAnimatedStickerDocument(doc, true) || MessageObject.isVideoSticker(doc)) {
                dh.imageView.setImage(
                        ImageLocation.getForDocument(doc), "66_66_firstframe",
                        hasRasterThumb ? ImageLocation.getForDocument(thumb, doc) : null, null,
                        svgThumb, null, 0L, 1, item.parentObject);
            } else if (hasRasterThumb) {
                dh.imageView.setImage(
                        ImageLocation.getForDocument(thumb, doc), "66_66",
                        null, null,
                        svgThumb, "webp", 0L, 1, item.parentObject);
            } else {
                dh.imageView.setImage(
                        ImageLocation.getForDocument(doc), "66_66",
                        null, null,
                        svgThumb, "webp", 0L, 1, item.parentObject);
            }
            dh.itemView.setOnClickListener(v -> importDocument(doc, item.parentObject, item.kind));
        }

        @Override
        public int getItemCount() {
            return pickerItems.size();
        }
    }

    private static final class DocHolder extends RecyclerView.ViewHolder {
        final BackupImageView imageView;

        DocHolder(@NonNull View itemView, @NonNull BackupImageView imageView) {
            super(itemView);
            this.imageView = imageView;
        }
    }
}
