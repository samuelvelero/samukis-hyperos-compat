package xyz.samukis.hyperoscompat.rules

import xyz.samukis.hyperoscompat.prefs.Settings

/**
 * The user's rules, kept as JSON in the app's settings. Saving one notifies the service through the
 * settings listener, so islands on screen change right away.
 */
class RuleStore(private val settings: Settings) {
    fun load(): RuleSet = RuleSet.fromJson(settings.rulesJson)
    fun save(rule: Rule) = write(load().with(rule))
    fun delete(id: String) = write(load().without(id))
    fun move(id: String, delta: Int) = write(load().moved(id, delta))

    /** Puts back a set read earlier (undo). */
    fun restore(rules: RuleSet) = write(rules)

    private fun write(rules: RuleSet) {
        settings.rulesJson = rules.toJson()
    }
}
