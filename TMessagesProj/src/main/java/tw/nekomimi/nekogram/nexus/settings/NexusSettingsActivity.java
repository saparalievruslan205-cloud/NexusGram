package tw.nekomimi.nekogram.nexus.settings;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.SettingsSearchCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.LauncherIconController;
import org.telegram.ui.ProfileActivity.SearchAdapter.SearchResult;
import org.telegram.ui.SettingsActivity;
import org.telegram.ui.ThemeActivity;

import java.util.ArrayList;
import java.util.Locale;

import tw.nekomimi.nekogram.ProLinks;
import tw.nekomimi.nekogram.helpers.remote.UpdateHelper;
import tw.nekomimi.nekogram.nexus.dictation.NexusDictationConfig;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.settings.LauncherIconDrawable;

/**
 * Compact categorized hub for Nexus settings with NexusGram branding, links, and instant search.
 * Fits on a single screen and opens focused {@link NexusCategorySettingsActivity} pages.
 */
public class NexusSettingsActivity extends BaseNekoSettingsActivity {

    private final int categoryRowBase = rowId;
    private final int channelRow;
    private final int sourceCodeRow;
    private final int checkUpdateRow;

    {
        rowId += NexusSettingsCategory.values().length;
        channelRow = rowId++;
        sourceCodeRow = rowId++;
        checkUpdateRow = rowId++;
    }

    private FrameLayout topView;
    private ImageView logoView;

    private final ArrayList<SearchResult> searchArray = new ArrayList<>();
    private final ArrayList<String> searchHaystacks = new ArrayList<>();
    private final ArrayList<CharSequence> resultNames = new ArrayList<>();
    private final ArrayList<SearchResult> searchResults = new ArrayList<>();
    private boolean searchWas;
    private Runnable searchRunnable;
    private String lastSearchString = "";

    @Override
    public View createView(Context context) {
        if (parentLayout != null && parentLayout.isRightLayout()) {
            simpleActionBar.setBackButtonImage(R.drawable.ic_ab_close);
        }
        topView = new FrameLayout(context);

        var logoContainer = new FrameLayout(context);
        logoView = new ImageView(context);
        updateHeroIcon(context);
        ScaleStateListAnimator.apply(logoContainer);
        logoContainer.setOnClickListener(v -> {
            presentFragment(new ThemeActivity(ThemeActivity.THEME_TYPE_BASIC));
            AndroidUtilities.scrollToFragmentRow(getParentLayout(), "appIconSelectorRow");
        });
        logoContainer.addView(logoView, LayoutHelper.createFrame(90, 90, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 15, 0, 0));
        topView.addView(logoContainer, LayoutHelper.createFrame(120, 120, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 23 - 12, 0, 0));

        var titleView = new TextView(context);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setGravity(Gravity.CENTER);
        titleView.setSingleLine();
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setText(LocaleController.getString(R.string.NexusGramName));
        ThemeBind.textColor(titleView, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        topView.addView(titleView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 138.333f - 12, 0, 0));

        var subtitleView = new TextView(context);
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        subtitleView.setGravity(Gravity.CENTER);
        subtitleView.setSingleLine();
        subtitleView.setEllipsize(TextUtils.TruncateAt.END);
        subtitleView.setText(String.format(Locale.US, "%s (%d)", BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE));
        ThemeBind.textColor(subtitleView, Theme.key_windowBackgroundWhiteGrayText, resourcesProvider);
        topView.addView(subtitleView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 168 - 12, 0, 0));

        View view = super.createView(context);
        var menu = simpleActionBar.createMenu();
        createSearchItem(menu, new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
            @Override
            public void onSearchExpand() {
                updateActionBarVisible();
                rebuildSearchArray();
                search("");
                if (listView != null && listView.adapter != null) {
                    listView.adapter.update(true);
                }
            }

            @Override
            public void onSearchCollapse() {
                updateActionBarVisible();
                searchWas = false;
                lastSearchString = "";
                if (searchRunnable != null) {
                    Utilities.searchQueue.cancelRunnable(searchRunnable);
                    searchRunnable = null;
                }
                searchResults.clear();
                resultNames.clear();
                if (listView != null && listView.adapter != null) {
                    listView.adapter.update(true);
                }
            }

            @Override
            public void onTextChanged(EditText editText) {
                search(editText.getText().toString());
            }
        });
        return view;
    }

    private void updateHeroIcon(Context context) {
        if (logoView == null || context == null) {
            return;
        }
        LauncherIconController.LauncherIcon activeIcon = LauncherIconController.LauncherIcon.NEXUS_SKY;
        for (var icon : LauncherIconController.LauncherIcon.values()) {
            if (LauncherIconController.isEnabled(icon)) {
                activeIcon = icon;
                break;
            }
        }
        logoView.setImageDrawable(new LauncherIconDrawable(context, activeIcon));
    }

    @Override
    protected boolean needActionBarPadding() {
        return false;
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (isSearchFieldVisible()) {
            if (invoked) {
                if (simpleActionBar != null) {
                    simpleActionBar.onBackPressed();
                } else if (actionBar != null) {
                    actionBar.closeSearchField();
                }
            }
            return false;
        }
        return super.onBackPressed(invoked);
    }

    @Override
    public void onFragmentDestroy() {
        if (searchRunnable != null) {
            Utilities.searchQueue.cancelRunnable(searchRunnable);
            searchRunnable = null;
        }
        super.onFragmentDestroy();
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (isSearchFieldVisible()) {
            items.add(UItem.asSpace(ActionBar.getCurrentActionBarHeight()));
            if (searchWas) {
                fillSearchItems(items);
            } else {
                addCategoryItems(items);
                items.add(UItem.asShadow(null));
            }
            return;
        }

        items.add(UItem.asCustomShadow(topView, 200 - 12));

        addCategoryItems(items);
        items.add(UItem.asShadow(null));

        items.add(UItem.asButton(channelRow, R.drawable.msg_channel, LocaleController.getString(R.string.OfficialChannel), "@" + ProLinks.CHANNEL_USERNAME).slug("channel"));
        items.add(UItem.asButton(sourceCodeRow, R.drawable.msg_link, LocaleController.getString(R.string.ViewSourceCode), "GitHub").slug("sourceCode"));
        if (getParentActivity() instanceof LaunchActivity) {
            items.add(UItem.asButtonSubtext(checkUpdateRow, R.drawable.msg_download, LocaleController.getString(R.string.CheckUpdate), UpdateHelper.formatDateUpdate(SharedConfig.lastUpdateCheckTime)).slug("checkUpdate"));
        }
        items.add(UItem.asShadow(null));
    }

    private void addCategoryItems(ArrayList<UItem> items) {
        for (NexusSettingsCategory cat : NexusSettingsCategory.values()) {
            items.add(SettingsActivity.SettingCell.Factory.of(
                    categoryRowId(cat),
                    cat.colorTop,
                    cat.colorBottom,
                    cat.iconRes,
                    LocaleController.getString(cat.titleRes),
                    LocaleController.getString(cat.summaryRes),
                    null
            ).slug("cat_" + cat.key));
        }
    }

    private void fillSearchItems(ArrayList<UItem> items) {
        if (searchResults.isEmpty()) {
            items.add(UItem.asShadow(LocaleController.getString(R.string.NexusSearchNoResults)));
            return;
        }
        for (int i = 0; i < searchResults.size(); i++) {
            items.add(SettingsSearchCell.Factory.of(resultNames.get(i), searchResults.get(i)));
        }
        items.add(UItem.asShadow(null));
    }

    @Override
    protected void onItemClick(UItem item, View view, int position, float x, float y) {
        if (item.instanceOf(SettingsSearchCell.Factory.class)) {
            if (item.object instanceof SearchResult r) {
                r.open(null);
            }
            return;
        }
        final int id = item.id;
        for (NexusSettingsCategory cat : NexusSettingsCategory.values()) {
            if (id == categoryRowId(cat)) {
                presentFragment(new NexusCategorySettingsActivity(cat));
                return;
            }
        }
        if (id == channelRow) {
            getMessagesController().openByUserName(ProLinks.CHANNEL_USERNAME, this, 1);
        } else if (id == sourceCodeRow) {
            Browser.openUrl(getParentActivity(), ProLinks.SOURCE_CODE_URL);
        } else if (id == checkUpdateRow) {
            if (getParentActivity() instanceof LaunchActivity launchActivity) {
                launchActivity.checkAppUpdate(true, new Browser.Progress() {
                    @Override
                    public void end() {
                        item.subtext = UpdateHelper.formatDateUpdate(SharedConfig.lastUpdateCheckTime);
                        if (listView != null && listView.adapter != null && !searchWas) {
                            listView.adapter.update(true);
                        }
                    }
                });
                item.subtext = LocaleController.getString(R.string.CheckingUpdate);
                if (listView != null && listView.adapter != null && !searchWas) {
                    listView.adapter.update(true);
                }
            }
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        Context ctx = getParentActivity();
        if (logoView != null && ctx != null) {
            updateHeroIcon(ctx);
        }
        if (listView != null && listView.adapter != null && !isSearchFieldVisible()) {
            listView.adapter.update(true);
        }
    }

    private int categoryRowId(NexusSettingsCategory cat) {
        return categoryRowBase + cat.ordinal();
    }

    private void rebuildSearchArray() {
        searchArray.clear();
        searchHaystacks.clear();
        int guid = 1;
        for (NexusSettingsCategory cat : NexusSettingsCategory.values()) {
            String catTitle = LocaleController.getString(cat.titleRes);
            String catSummary = LocaleController.getString(cat.summaryRes);
            searchArray.add(new SearchResult(
                    guid++,
                    catTitle,
                    null,
                    LocaleController.getString(R.string.NexusSettings),
                    null,
                    cat.searchIconRes,
                    () -> presentFragment(new NexusCategorySettingsActivity(cat))
            ));
            searchHaystacks.add((catTitle + " " + catSummary).toLowerCase(Locale.getDefault()));

            NexusCategorySettingsActivity probe = new NexusCategorySettingsActivity(cat);
            ArrayList<UItem> catItems = new ArrayList<>();
            probe.fillAllSearchableItems(catItems);
            String subgroupHeader = null;
            for (UItem item : catItems) {
                if (item.viewType == UniversalAdapter.VIEW_TYPE_HEADER) {
                    subgroupHeader = item.text != null ? item.text.toString() : null;
                    continue;
                }
                if (item.viewType == UniversalAdapter.VIEW_TYPE_SHADOW) {
                    subgroupHeader = null;
                    continue;
                }
                if (TextUtils.isEmpty(item.slug) || item.text == null || TextUtils.isEmpty(item.text)) {
                    continue;
                }
                final String title = item.text.toString();
                final String subtext = item.subtext != null ? item.subtext.toString() : "";
                final String targetSlug = item.slug;
                searchArray.add(new SearchResult(
                        guid++,
                        title,
                        targetSlug,
                        catTitle,
                        catTitle.equals(subgroupHeader) ? null : subgroupHeader,
                        cat.searchIconRes,
                        () -> {
                            NexusCategorySettingsActivity target = new NexusCategorySettingsActivity(cat);
                            presentFragment(target);
                            target.scrollToRow(targetSlug, null);
                        }
                ));
                searchHaystacks.add((title + " " + subtext + " " + catTitle).toLowerCase(Locale.getDefault()));
            }
        }

        String channelTitle = LocaleController.getString(R.string.OfficialChannel);
        String channelHandle = "@" + ProLinks.CHANNEL_USERNAME;
        searchArray.add(new SearchResult(
                guid++,
                channelTitle,
                channelHandle,
                R.drawable.msg_channel,
                () -> getMessagesController().openByUserName(ProLinks.CHANNEL_USERNAME, this, 1)
        ));
        searchHaystacks.add((channelTitle + " " + channelHandle + " nexusgram").toLowerCase(Locale.getDefault()));

        String sourceTitle = LocaleController.getString(R.string.ViewSourceCode);
        searchArray.add(new SearchResult(
                guid++,
                sourceTitle,
                "GitHub",
                R.drawable.msg_link,
                () -> Browser.openUrl(getParentActivity(), ProLinks.SOURCE_CODE_URL)
        ));
        searchHaystacks.add((sourceTitle + " github nexusgram").toLowerCase(Locale.getDefault()));
    }

    private void search(String text) {
        final String query = text == null ? "" : text.trim();
        lastSearchString = query;
        if (searchRunnable != null) {
            Utilities.searchQueue.cancelRunnable(searchRunnable);
            searchRunnable = null;
        }
        if (query.isEmpty()) {
            searchWas = false;
            searchResults.clear();
            resultNames.clear();
            if (listView != null && listView.adapter != null) {
                listView.adapter.update(true);
            }
            return;
        }
        final ArrayList<SearchResult> snapshotResults = new ArrayList<>(searchArray);
        final ArrayList<String> snapshotHaystacks = new ArrayList<>(searchHaystacks);
        final int highlightColor = getThemedColor(Theme.key_windowBackgroundWhiteBlueText4);
        Utilities.searchQueue.postRunnable(searchRunnable = () -> {
            ArrayList<SearchResult> results = new ArrayList<>();
            ArrayList<CharSequence> names = new ArrayList<>();
            String lowerQuery = query.toLowerCase(Locale.getDefault());
            for (int i = 0; i < snapshotResults.size(); i++) {
                SearchResult result = snapshotResults.get(i);
                String haystack = snapshotHaystacks.get(i);
                if (!haystack.contains(lowerQuery)) {
                    continue;
                }
                SpannableStringBuilder ssb = new SpannableStringBuilder(result.searchTitle);
                int[] range = computeHighlightRange(result.searchTitle, query, Locale.getDefault());
                if (range != null) {
                    ssb.setSpan(
                            new ForegroundColorSpan(highlightColor),
                            range[0],
                            range[1],
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    );
                }
                results.add(result);
                names.add(ssb);
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (!query.equals(lastSearchString) || listView == null || listView.adapter == null) {
                    return;
                }
                searchWas = true;
                searchResults.clear();
                resultNames.clear();
                searchResults.addAll(results);
                resultNames.addAll(names);
                listView.adapter.update(true);
            });
        }, 200);
    }

    @Nullable
    static int[] computeHighlightRange(@Nullable String title, @Nullable String query, @NonNull Locale locale) {
        if (TextUtils.isEmpty(title) || TextUtils.isEmpty(query)) {
            return null;
        }
        String lowerTitle = title.toLowerCase(locale);
        String lowerQuery = query.toLowerCase(locale);
        if (lowerTitle.length() == title.length()) {
            int idx = lowerTitle.indexOf(lowerQuery);
            if (idx >= 0 && idx < title.length()) {
                int end = Math.min(idx + lowerQuery.length(), title.length());
                if (end > idx) {
                    return new int[]{idx, end};
                }
            }
            return null;
        }
        int qLen = query.length();
        for (int i = 0; i + qLen <= title.length(); i++) {
            if (title.regionMatches(true, i, query, 0, qLen)) {
                return new int[]{i, i + qLen};
            }
        }
        int fallback = lowerTitle.indexOf(lowerQuery);
        if (fallback >= 0 && fallback < title.length()) {
            int end = Math.min(fallback + Math.max(1, qLen), title.length());
            if (end > fallback) {
                return new int[]{fallback, end};
            }
        }
        return null;
    }

    @Override
    protected String getActionBarTitle() {
        return LocaleController.getString(R.string.NexusSettings);
    }

    @Override
    protected String getKey() {
        return "nexus";
    }
}
