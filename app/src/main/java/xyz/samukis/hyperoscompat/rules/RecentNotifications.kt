package xyz.samukis.hyperoscompat.rules

/**
 * The last notifications of every app, so the user can point at one and say "this one". Lives only
 * in memory: other apps' texts are never written to disk unless the user builds a rule from one.
 */
object RecentNotifications {
    private const val MAX = 80
    private val items = LinkedHashMap<String, Snapshot>()

    @Synchronized
    fun add(s: Snapshot) {
        if (s.title.isEmpty() && s.text.isEmpty()) return
        items.remove(s.key)
        items[s.key] = s
        if (items.size > MAX) items.remove(items.keys.first())
    }

    /** Newest first. */
    @Synchronized
    fun all(): List<Snapshot> = items.values.sortedByDescending { it.postedAt }

    @Synchronized
    fun byKey(key: String): Snapshot? = items[key]
}
