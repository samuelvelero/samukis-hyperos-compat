package xyz.samukis.hyperoscompat.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** Tiny SharedPreferences wrapper. Read once by the service, refreshed on change. */
class Settings(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun isAppEnabled(pkg: String): Boolean = sp.getBoolean(appKey(pkg), true)
    fun setAppEnabled(pkg: String, enabled: Boolean) = sp.edit { putBoolean(appKey(pkg), enabled) }

    /** On by default while the translators are being tuned against real payloads. */
    var inspectorEnabled: Boolean
        get() = sp.getBoolean(KEY_INSPECTOR, true)
        set(value) = sp.edit { putBoolean(KEY_INSPECTOR, value) }

    /**
     * HyperOS 4: give islands their Liquid Glass card in the pinned section of the lock screen.
     * The card shows in the shade too while it exists; [showInShade] decides whether it stays
     * there after unlocking.
     */
    var lockscreenCards: Boolean
        get() = sp.getBoolean(KEY_LOCK_CARDS, true)
        set(value) = sp.edit { putBoolean(KEY_LOCK_CARDS, value) }

    /** Per app: lock screen card on or off. Only read when [lockscreenCards] is on. */
    fun isLockscreenCardEnabled(pkg: String): Boolean = sp.getBoolean(lockKey(pkg), true)
    fun setLockscreenCardEnabled(pkg: String, enabled: Boolean) = sp.edit { putBoolean(lockKey(pkg), enabled) }

    /**
     * Keep the island's card in the notification shade after unlocking. Off: once unlocked only the
     * island remains (the source app's own notification is already in the shade). The key is the
     * old "show islands in the shade" one, so the user's choice carries over.
     */
    var showInShade: Boolean
        get() = sp.getBoolean(KEY_SHADE, true)
        set(value) = sp.edit { putBoolean(KEY_SHADE, value) }

    /** The user's island rules, as written by RuleStore. */
    var rulesJson: String?
        get() = sp.getString(KEY_RULES, null)
        set(value) = sp.edit { putString(KEY_RULES, value) }

    /** Master switch, also driven by the Quick Settings tile. */
    var paused: Boolean
        get() = sp.getBoolean(KEY_PAUSED, false)
        set(value) = sp.edit { putBoolean(KEY_PAUSED, value) }

    /** While Do Not Disturb is on, only calls get an island. */
    var respectDnd: Boolean
        get() = sp.getBoolean(KEY_DND, false)
        set(value) = sp.edit { putBoolean(KEY_DND, value) }

    /** Swipe down on the home screen opens QuickSearch instead of HyperOS search (needs Shizuku). */
    var swipeSearchEnabled: Boolean
        get() = sp.getBoolean(KEY_SWIPE_SEARCH, false)
        set(value) = sp.edit { putBoolean(KEY_SWIPE_SEARCH, value) }

    /** System settings as they were before swipe-to-search changed them; restored when switched off. */
    fun backup(name: String): String? = sp.getString(KEY_BACKUP + name, null)
    fun setBackup(name: String, value: String?) =
        sp.edit { if (value == null) remove(KEY_BACKUP + name) else putString(KEY_BACKUP + name, value) }

    fun registerListener(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        sp.registerOnSharedPreferenceChangeListener(l)

    fun unregisterListener(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        sp.unregisterOnSharedPreferenceChangeListener(l)

    companion object {
        const val KEY_INSPECTOR = "inspector"
        const val KEY_SHADE = "show_in_shade"
        const val KEY_LOCK_CARDS = "lockscreen_cards"
        const val KEY_RULES = "rules"
        const val KEY_PAUSED = "paused"
        const val KEY_DND = "respect_dnd"
        const val KEY_SWIPE_SEARCH = "swipe_search"
        const val KEY_BACKUP = "backup_"
        fun appKey(pkg: String) = "app_$pkg"
        fun lockKey(pkg: String) = "lock_$pkg"
    }
}
