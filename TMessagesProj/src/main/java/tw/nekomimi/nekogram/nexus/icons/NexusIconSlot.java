package tw.nekomimi.nekogram.nexus.icons;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Registry of customizable UI button/tab icon slots in Nexus Icon Studio.
 */
public enum NexusIconSlot {
    // Bottom bar tabs
    TAB_CHATS("tab_chats", TabGroup.BOTTOM_BAR),
    TAB_CONTACTS("tab_contacts", TabGroup.BOTTOM_BAR),
    TAB_CALLS("tab_calls", TabGroup.BOTTOM_BAR),
    TAB_SETTINGS("tab_settings", TabGroup.BOTTOM_BAR),
    TAB_NEWS("tab_news", TabGroup.BOTTOM_BAR),
    TAB_PROFILE("tab_profile", TabGroup.BOTTOM_BAR),

    // Global top-bar buttons
    GLOBAL_OVERFLOW_3DOTS("global_overflow", TabGroup.TOP_BAR),
    GLOBAL_SEARCH("global_search", TabGroup.TOP_BAR),
    GLOBAL_BACK("global_back", TabGroup.TOP_BAR),
    GLOBAL_QR("global_qr", TabGroup.TOP_BAR),

    // Profile action buttons
    PROFILE_ACTION_SET_PHOTO("profile_set_photo", TabGroup.PROFILE),
    PROFILE_ACTION_EDIT("profile_edit", TabGroup.PROFILE),
    PROFILE_ACTION_SETTINGS("profile_settings", TabGroup.PROFILE),
    PROFILE_ACTION_SHARE("profile_share", TabGroup.PROFILE),
    PROFILE_ACTION_MESSAGE("profile_message", TabGroup.PROFILE),
    PROFILE_ACTION_CALL("profile_call", TabGroup.PROFILE),
    PROFILE_ACTION_VIDEO("profile_video", TabGroup.PROFILE),
    PROFILE_ACTION_MUTE("profile_mute", TabGroup.PROFILE),
    PROFILE_ACTION_STORY("profile_story", TabGroup.PROFILE),
    PROFILE_ACTION_STUDIO("profile_studio", TabGroup.PROFILE),

    // Chats list FABs & input bar buttons
    FAB_COMPOSE("fab_compose", TabGroup.CHATS),
    FAB_STORIES("fab_stories", TabGroup.CHATS),
    DIALOGS_PASSCODE("dialogs_passcode", TabGroup.CHATS),
    CHAT_ATTACH("chat_attach", TabGroup.CHATS),
    CHAT_EMOJI("chat_emoji", TabGroup.CHATS),
    CHAT_VOICE_VIDEO("chat_voice_video", TabGroup.CHATS),
    CHAT_SEND("chat_send", TabGroup.CHATS);

    public enum TabGroup {
        BOTTOM_BAR,
        TOP_BAR,
        PROFILE,
        CHATS
    }

    @NonNull
    public final String key;
    @NonNull
    public final TabGroup group;

    NexusIconSlot(@NonNull String key, @NonNull TabGroup group) {
        this.key = key;
        this.group = group;
    }

    @Nullable
    public static NexusIconSlot fromKey(@Nullable String key) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        for (NexusIconSlot slot : values()) {
            if (slot.key.equals(key)) {
                return slot;
            }
        }
        return null;
    }

    @NonNull
    public static List<NexusIconSlot> byGroup(@NonNull TabGroup group) {
        List<NexusIconSlot> result = new ArrayList<>();
        for (NexusIconSlot slot : values()) {
            if (slot.group == group) {
                result.add(slot);
            }
        }
        return result;
    }

    @Nullable
    public static NexusIconSlot resolveGlobalForResId(int resId) {
        if (resId == R.drawable.ic_ab_other) {
            return GLOBAL_OVERFLOW_3DOTS;
        } else if (resId == R.drawable.outline_header_search) {
            return GLOBAL_SEARCH;
        } else if (resId == R.drawable.ic_ab_back) {
            return GLOBAL_BACK;
        } else if (resId == R.drawable.outline_header_qr_24) {
            return GLOBAL_QR;
        }
        return null;
    }
}
