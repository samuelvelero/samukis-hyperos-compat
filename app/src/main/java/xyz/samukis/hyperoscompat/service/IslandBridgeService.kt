package xyz.samukis.hyperoscompat.service

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import xyz.samukis.hyperoscompat.bridge.ActionRole
import xyz.samukis.hyperoscompat.bridge.IslandSpec
import xyz.samukis.hyperoscompat.inspector.NotificationLog
import xyz.samukis.hyperoscompat.island.IslandPoster
import xyz.samukis.hyperoscompat.prefs.Settings
import xyz.samukis.hyperoscompat.rules.RecentNotifications
import xyz.samukis.hyperoscompat.rules.RuleEngine
import xyz.samukis.hyperoscompat.rules.RuleStore
import xyz.samukis.hyperoscompat.rules.Snapshot

/**
 * The whole runtime. Android binds this once and calls us only when a notification is posted,
 * updated or removed, so idle cost is zero: no foreground service, no polling, no wake locks.
 * Notifications no rule is interested in cost one in-memory snapshot (for the rule editor's list).
 *
 * What gets an island, and how it looks, is decided by [RuleEngine]. Islands are indexed by the
 * *island key* it returns: one per app session for built-in rules, so several notifications feed one
 * island, and one per rule (or per notification) for the user's own.
 * The notification that produced the island's current content is its *owner* (used for buttons).
 */
class IslandBridgeService : NotificationListenerService(),
    SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var settings: Settings
    private lateinit var poster: IslandPoster
    private lateinit var engine: RuleEngine
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Source packages with rules and switched on. */
    @Volatile private var enabled: Set<String> = emptySet()
    @Volatile private var inspector = false
    @Volatile private var paused = false
    @Volatile private var respectDnd = false

    /** @param custom made by one of the user's own rules, so it lives apart from the app's session island. */
    private class Active(
        val id: Int, val hash: Int, val pkg: String, val spec: IslandSpec, val sourceKey: String, val custom: Boolean,
    )

    /** Island key -> our island. Guarded by itself. */
    private val active = HashMap<String, Active>()
    /** Island key -> when it first appeared (fallback start time for timers). */
    private val firstSeen = HashMap<String, Long>()

    /** Ids we cancelled ourselves, so their removal callback is not mistaken for a user dismissal. */
    private val ourCancels = HashSet<Int>()

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        // Called while [active] is held (every poster call goes through it), so no lock-order issue.
        poster = IslandPoster(this, settings) { id -> synchronized(active) { ourCancels.add(id) } }
        engine = RuleEngine(this, RuleStore(settings).load())
        reloadPrefs()
        settings.registerListener(this)
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        settings.unregisterListener(this)
        unregisterScreenReceiver()
        super.onDestroy()
    }

    override fun onListenerConnected() {
        connected = true
        // Anything we posted before a restart is stale: drop it all and rebuild from what is live now.
        synchronized(active) {
            active.clear()
            firstSeen.clear()
            ourCancels.clear()
            poster.forgetAll()
        }
        getSystemService(NotificationManager::class.java).cancelAll()
        registerScreenReceiver()
        resync()
    }

    override fun onListenerDisconnected() {
        connected = false
        unregisterScreenReceiver()
    }

    // ---------------------------------------------------------------- lock screen cards

    /**
     * HyperOS 4 shows an island's Liquid Glass card on the lock screen *and* in the shade. When the
     * user wants the card only while locked, it is added as the screen goes off (a plain update
     * works) and removed on unlock (needs cancel + re-post, see IslandPoster.refreshCards).
     * These broadcasts cannot be declared in the manifest. Events run in order on the main
     * thread, so after a quick lock/unlock the last one wins.
     */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                // The keyguard may lock a few seconds later; the card must already be there.
                Intent.ACTION_SCREEN_OFF -> refreshCards(locked = true)
                Intent.ACTION_USER_PRESENT -> refreshCards(locked = false)
                // Screen back on before the lock delay ran out: no USER_PRESENT will come.
                Intent.ACTION_SCREEN_ON -> if (!keyguardLocked()) refreshCards(locked = false)
            }
        }
    }
    private var screenReceiverRegistered = false

    private fun registerScreenReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        try {
            registerReceiver(screenReceiver, filter, RECEIVER_NOT_EXPORTED)
            screenReceiverRegistered = true
        } catch (_: Exception) { }
    }

    private fun unregisterScreenReceiver() {
        if (!screenReceiverRegistered) return
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) { }
        screenReceiverRegistered = false
    }

    /** The 20 s test island, posted by this poster so it also gains and loses its card. */
    fun postDemo() = synchronized(active) { poster.postDemo() }

    /** Shows what a rule being edited would look like, for 20 s. */
    fun postTrial(pkg: String, spec: IslandSpec) = synchronized(active) { poster.postTrial(pkg, spec) }

    /** Source notification key -> rule behind the island it is on right now. */
    fun rulesInUse(): Map<String, String> = synchronized(active) {
        active.values.mapNotNull { a -> a.spec.ruleId?.let { a.sourceKey to it } }.toMap()
    }

    private fun refreshCards(locked: Boolean) {
        synchronized(active) { poster.refreshCards(locked) }
        if (inspector) NotificationLog.event(this, "lock screen cards: ${if (locked) "locking" else "unlocked"}")
    }

    private fun keyguardLocked(): Boolean = try {
        getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
    } catch (_: Exception) { false }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        handlePosted(sbn ?: return)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?, reason: Int) {
        sbn ?: return
        if (sbn.packageName == packageName) {
            synchronized(active) {
                if (ourCancels.remove(sbn.id)) return
                // HyperOS, a timeout or the user dismissed our island: forget it so the next source
                // update can re-post it.
                active.entries.removeIf { it.value.id == sbn.id }
                poster.forget(sbn.id)
            }
            return
        }
        if (!engine.handles(sbn.packageName)) return
        val bridge = engine.bridgeFor(sbn.packageName)
        bridge?.onRemoved(sbn)
        if (inspector) NotificationLog.event(this, "REMOVED ${sbn.key} reason=$reason")
        val owned = synchronized(active) { active.filterValues { it.sourceKey == sbn.key }.keys.toList() }
        if (owned.isNotEmpty()) {
            // Apps often swap one notification for another (ringing -> in call). Wait a moment so
            // the replacement can take the island over in place instead of the island blinking.
            mainHandler.postDelayed({
                synchronized(active) {
                    for (ikey in owned) if (active[ikey]?.sourceKey == sbn.key) releaseOwner(ikey, sbn.key, sbn.packageName)
                }
            }, HANDOVER_MS)
        } else if (bridge?.takeRefreshRequest() == true) {
            // A non-owner went away but changed the session (e.g. one of several transfers ended).
            refreshPackage(sbn.packageName, sbn.key)
        }
    }

    /**
     * @param fromRefresh true when re-run because the bridge learned something from another
     *        notification; such runs are not logged again and never trigger another refresh.
     */
    private fun handlePosted(sbn: StatusBarNotification, fromRefresh: Boolean = false) {
        val pkg = sbn.packageName
        if (pkg == packageName) return
        if (!fromRefresh) remember(sbn)
        if (pkg !in enabled || paused) return
        if (inspector && !fromRefresh) NotificationLog.record(this, sbn)

        synchronized(active) { applyLocked(sbn, pkg) }
        // e.g. Uber: a push carried the PIN, so the live ride island is rebuilt with it.
        if (engine.bridgeFor(pkg)?.takeRefreshRequest() == true && !fromRefresh) refreshPackage(pkg, sbn.key)
    }

    /** Keeps the notification at hand for "choose a notification" in the rule editor. */
    private fun remember(sbn: StatusBarNotification) {
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ranking = Ranking()
        val channel = try {
            if (currentRanking?.getRanking(sbn.key, ranking) == true) ranking.channel?.name?.toString() else null
        } catch (_: Exception) { null }
        RecentNotifications.add(Snapshot.of(sbn, channel.orEmpty()))
    }

    /** Re-translates the owners of this package's islands, except [exceptKey]. */
    private fun refreshPackage(pkg: String, exceptKey: String) {
        val owners = synchronized(active) {
            active.values.filter { it.pkg == pkg && it.sourceKey != exceptKey }.map { it.sourceKey }.toSet()
        }
        if (owners.isEmpty()) return
        val live = liveNotifications() ?: return
        live.filter { it.key in owners }.forEach { handlePosted(it, fromRefresh = true) }
    }

    /** Finds the rule for one source notification and posts, updates or drops its island. Caller holds [active]. */
    private fun applyLocked(sbn: StatusBarNotification, pkg: String) {
        val key = sbn.key
        val now = System.currentTimeMillis()
        val found = engine.resolve(sbn) { firstSeen[it] ?: now }
        val spec = found?.spec?.takeUnless { s ->
            // Do Not Disturb: only calls are worth an island while it is on.
            (respectDnd && !s.allowInDnd && dndActive()) ||
                // Its time on the island is over; do not bring it back when everything is re-read.
                (s.autoDismissMs > 0 && now - sbn.postTime >= s.autoDismissMs)
        }
        // Islands this notification was feeding and no longer does: it stopped qualifying, or another
        // rule claims it now. A push that is "not an island" leaves the islands of others alone.
        val left = active.filter { it.value.sourceKey == key && (spec == null || it.key != found?.islandKey) }.keys.toList()
        if (found != null && spec != null) show(found.islandKey, spec, found.custom, sbn, pkg, now)
        for (ikey in left) if (active[ikey]?.sourceKey == key) releaseOwner(ikey, key, pkg)
    }

    private fun show(ikey: String, spec: IslandSpec, custom: Boolean, sbn: StatusBarNotification, pkg: String, now: Long) {
        val key = sbn.key
        val current = active[ikey]
        firstSeen.getOrPut(ikey) { now }
        val hash = spec.contentHash()
        if (current != null && current.hash == hash && current.sourceKey == key) return

        // Timed status islands (order updates) come as separate notifications, and some apps must
        // only ever show one island: keep only this one. Islands of the user's own rules stay.
        if (!custom && (spec.autoDismissMs > 0 || engine.bridgeFor(pkg)?.singleIsland == true)) {
            val stale = active.entries.filter { it.value.pkg == pkg && it.key != ikey && !it.value.custom }
            stale.forEach { cancelOurs(it.value.id); firstSeen.remove(it.key) }
            active.keys.removeAll(stale.map { it.key }.toSet())
        }

        val id = current?.id ?: idFor(ikey)
        try {
            poster.post(id, pkg, spec, sbn.notification, sourceKey = key)
            active[ikey] = Active(id, hash, pkg, spec, key, custom)
            if (inspector) NotificationLog.event(
                this,
                "island ${if (current == null) "posted" else "updated"} [$ikey] by ${spec.ruleId}: ${spec.kind} \"${spec.title}\" " +
                    "pill=${spec.pillText} trailing=${spec.trailing} pin=${spec.highlight} progress=${spec.progress} " +
                    "actions=${spec.actions.joinToString { "${it.role}:${it.title}" }}",
            )
        } catch (e: Exception) {
            // A malformed payload must never take the listener down.
            if (inspector) NotificationLog.event(this, "post failed: ${e.javaClass.simpleName} ${e.message}")
        }
    }

    /**
     * The owner of island [ikey] went away or stopped qualifying. Another live notification of the
     * same app and island key may take over (same id, so HyperOS updates in place); otherwise the
     * island is cancelled. Caller holds [active].
     */
    private fun releaseOwner(ikey: String, ownerKey: String, pkg: String) {
        val old = active.remove(ikey) ?: return
        val candidates = liveNotifications().orEmpty()
            .filter { it.packageName == pkg && it.key != ownerKey && ikey in engine.possibleKeys(it) }
            .sortedByDescending { it.postTime }
        for (c in candidates) {
            applyLocked(c, pkg)
            if (active[ikey] != null) {
                if (inspector) NotificationLog.event(this, "island handed over [$ikey]: ${ownerKey} -> ${c.key}")
                return
            }
        }
        cancelOurs(old.id)
        firstSeen.remove(ikey)
        if (inspector) NotificationLog.event(this, "island dropped [$ikey]: owner $ownerKey gone")
    }

    /**
     * Re-derives every island from the notifications that are live right now and cancels the ones
     * whose owner has gone. Cheap, so it is also run when the main screen comes to the foreground.
     */
    fun resync() {
        val live = liveNotifications() ?: return
        val liveKeys = live.filter { it.packageName != packageName }.mapTo(HashSet()) { it.key }
        synchronized(active) {
            val orphans = active.entries.filter { it.value.sourceKey !in liveKeys }.map { it.key to it.value }
            for ((ikey, island) in orphans) {
                releaseOwner(ikey, island.sourceKey, island.pkg)
            }
        }
        live.forEach { if (it.packageName != packageName) handlePosted(it) }
    }

    /**
     * Forwards an island button press to the source notification's real action. Looks the action up
     * in the live notification first (freshest PendingIntent), then in our last snapshot.
     */
    fun fireSourceAction(sourceKey: String, sourceIndex: Int) {
        val liveAction = try {
            activeNotifications?.firstOrNull { it.key == sourceKey }
                ?.notification?.actions?.getOrNull(sourceIndex)
        } catch (_: Exception) { null }
        val snapshot = synchronized(active) { active.values.firstOrNull { it.sourceKey == sourceKey } }
        val snapshotAction = snapshot?.spec?.actions?.firstOrNull { it.sourceIndex == sourceIndex }

        val intent: PendingIntent? = liveAction?.actionIntent ?: snapshotAction?.intent
        val label = liveAction?.title ?: snapshotAction?.title
        if (intent == null) {
            NotificationLog.event(this, "action click: nothing to fire for $sourceKey[$sourceIndex]")
            return
        }
        try {
            intent.send()
            NotificationLog.event(this, "action click: sent \"$label\" to ${sourceKey.substringAfter('|').substringBefore('|')}")
        } catch (e: Exception) {
            NotificationLog.event(this, "action click: send failed for \"$label\": ${e.javaClass.simpleName}")
            return
        }
        // HyperOS collapses the island after a button press. For toggles the activity goes on,
        // so bring the island back; the source app's next update will refresh its content.
        val role = snapshotAction?.role
        val terminal = role == ActionRole.HANGUP || role == ActionRole.DECLINE || role == ActionRole.CANCEL
        if (snapshot != null && !terminal) {
            mainHandler.postDelayed({ repost(sourceKey) }, 700)
        }
    }

    private fun repost(sourceKey: String) {
        val sbn = try { activeNotifications?.firstOrNull { it.key == sourceKey } } catch (_: Exception) { null } ?: return
        synchronized(active) { active.entries.removeIf { it.value.sourceKey == sourceKey } }
        handlePosted(sbn)
    }

    private fun liveNotifications(): Array<StatusBarNotification>? = try { activeNotifications } catch (_: Exception) { null }

    private fun cancelOurs(id: Int) {
        ourCancels.add(id)
        poster.cancel(id)
    }

    private fun dndActive(): Boolean = try {
        val filter = currentInterruptionFilter
        filter != INTERRUPTION_FILTER_ALL && filter != INTERRUPTION_FILTER_UNKNOWN
    } catch (_: Exception) {
        false
    }

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
        reloadPrefs()
        if (key == Settings.KEY_LOCK_CARDS || key == Settings.KEY_SHADE || key?.startsWith("lock_") == true) {
            refreshCards(locked = keyguardLocked())
        }
        // Drop islands of apps that were just disabled, or everything when paused.
        synchronized(active) {
            val it = active.entries.iterator()
            while (it.hasNext()) {
                val (ikey, island) = it.next()
                if (paused || island.pkg !in enabled) {
                    cancelOurs(island.id)
                    it.remove()
                    firstSeen.remove(ikey)
                }
            }
        }
        if (key == Settings.KEY_RULES) rulesChanged()
    }

    /** A rule was saved or deleted: re-decide every live notification, so the change shows at once. */
    private fun rulesChanged() {
        synchronized(active) {
            for ((ikey, a) in active.entries.toList()) active[ikey] = Active(a.id, 0, a.pkg, a.spec, a.sourceKey, a.custom)
        }
        resync()
    }

    private fun reloadPrefs() {
        engine.rules = RuleStore(settings).load()
        enabled = engine.packages(settings::isAppEnabled)
        inspector = settings.inspectorEnabled
        paused = settings.paused
        respectDnd = settings.respectDnd
    }

    private fun idFor(key: String): Int = ID_BASE + (key.hashCode() and 0x0FFFFFFF)

    companion object {
        private const val ID_BASE = 1000
        private const val HANDOVER_MS = 400L

        @Volatile var connected: Boolean = false
            private set

        /** Same process as the UI and receivers, so a direct reference is enough. */
        @Volatile var instance: IslandBridgeService? = null
            private set

        fun requestRebind(context: Context) {
            requestRebind(ComponentName(context, IslandBridgeService::class.java))
        }
    }
}
