package xyz.samukis.hyperoscompat.rules

import android.content.Context
import android.service.notification.StatusBarNotification
import xyz.samukis.hyperoscompat.bridge.AppBridge
import xyz.samukis.hyperoscompat.bridge.BridgeRegistry
import xyz.samukis.hyperoscompat.bridge.IslandSpec
import xyz.samukis.hyperoscompat.bridge.Keywords
import xyz.samukis.hyperoscompat.bridge.Notif

/**
 * Decides which rule a notification falls under and what island it gets:
 * 1. the user's own rules for the app, in their order, first match wins (it may say "don't show");
 * 2. otherwise the app's translator names the moment ([xyz.samukis.hyperoscompat.bridge.Scene]) and
 *    the built-in rule for that moment, as edited by the user, applies.
 *
 * Holds the translators' session state, so the service keeps one and the editor uses throwaway ones.
 */
class RuleEngine(context: Context, var rules: RuleSet) {
    private val context = context.applicationContext
    private val kw = Keywords.get(context)
    val bridges: List<AppBridge> = BridgeRegistry.all(context)
    private val bridgeByPackage = bridges.flatMap { b -> b.packages.map { it to b } }.toMap()
    private val names = HashMap<String, String>()

    /** @param custom the island belongs to one of the user's rules, not to the app's session. */
    class Resolved(val islandKey: String, val spec: IslandSpec?, val custom: Boolean)

    fun bridgeFor(pkg: String): AppBridge? = bridgeByPackage[pkg]
    fun primaryOf(pkg: String): String = bridgeByPackage[pkg]?.packageName ?: pkg
    fun handles(pkg: String): Boolean = pkg in bridgeByPackage || pkg in rules.customPackages

    /** Source packages with something to do and not switched off by the user. */
    fun packages(isEnabled: (String) -> Boolean): Set<String> {
        val out = HashSet<String>()
        bridges.filter { isEnabled(it.packageName) }.forEach { out += it.packages }
        rules.customPackages.filter { it !in bridgeByPackage && isEnabled(it) }.forEach { out += it }
        return out
    }

    /**
     * @param seenAt when the given island first appeared, or now.
     * @return null when no rule wants this notification on the island.
     */
    fun resolve(sbn: StatusBarNotification, seenAt: (String) -> Long): Resolved? {
        val bridge = bridgeByPackage[sbn.packageName]
        val pkg = bridge?.packageName ?: sbn.packageName
        val own = rules.custom(pkg)
        if (bridge == null && own.isEmpty()) return null
        val n = Notif(sbn, kw)
        if (n.summary) return null

        val hit = own.firstOrNull { it.enabled && it.matches(n.snap) }
        if (hit != null && !hit.show) {
            // As if it had never arrived: the translator lets go of it too.
            bridge?.onRemoved(sbn)
            return null
        }
        val sessionKey = bridge?.islandKeyFor(sbn)
        val base = sessionKey?.let { bridge.translate(sbn, seenAt(it)) }
        val app = nameOf(pkg)
        if (hit != null) {
            val key = if (base != null) sessionKey else customKey(hit, sbn)
            val seen = seenAt(key)
            val spec = Looks.apply(hit, base ?: Looks.auto(context, n, app, seen), n, app, seen)
            return Resolved(key, spec, custom = base == null)
        }
        val scene = base?.scene ?: return base?.let { Resolved(sessionKey, it, custom = false) }
        val rule = rules.forScene(pkg, scene)
        if (!rule.enabled || !rule.show || !rule.matches(n.snap)) return null
        return Resolved(sessionKey, Looks.apply(rule, base, n, app, seenAt(sessionKey)), custom = false)
    }

    /** Islands [sbn] could feed, without disturbing the translator. Used to look for a successor. */
    fun possibleKeys(sbn: StatusBarNotification): Set<String> {
        val bridge = bridgeByPackage[sbn.packageName]
        val own = rules.custom(bridge?.packageName ?: sbn.packageName)
        val hit = if (own.isEmpty()) null else Snapshot.of(sbn).let { s -> own.firstOrNull { it.enabled && it.matches(s) } }
        if (hit != null && !hit.show) return emptySet()
        return setOfNotNull(bridge?.islandKeyFor(sbn), hit?.let { customKey(it, sbn) })
    }

    private fun customKey(rule: Rule, sbn: StatusBarNotification) =
        "${rule.pkg}#rule:${rule.id}" + if (rule.grouped) "" else "#${sbn.key}"

    fun nameOf(pkg: String): String = names.getOrPut(pkg) {
        bridgeByPackage[pkg]?.let { return@getOrPut context.getString(it.nameRes) }
        try {
            val pm = context.packageManager
            pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
        } catch (_: Exception) {
            pkg
        }
    }
}
