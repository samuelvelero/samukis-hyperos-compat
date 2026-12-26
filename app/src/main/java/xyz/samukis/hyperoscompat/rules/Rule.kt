package xyz.samukis.hyperoscompat.rules

import org.json.JSONArray
import org.json.JSONObject
import xyz.samukis.hyperoscompat.bridge.IslandKind
import xyz.samukis.hyperoscompat.bridge.Scene
import java.text.Normalizer

/** What a condition looks at. Flags are yes/no facts about the notification; the rest are texts. */
enum class Field(val isFlag: Boolean = false) {
    ANY_TEXT, TITLE, TEXT, BUTTON, CHANNEL,
    ONGOING(true), PROGRESS(true), TIMER(true), CALL(true), MESSAGE(true),
}

enum class Op(val forFlags: Boolean = false) {
    CONTAINS, NOT_CONTAINS, EQUALS, STARTS_WITH,
    IS(true), IS_NOT(true),
}

/**
 * One line of "which notification". Texts ignore case and accents, and [value] may hold several
 * alternatives separated by `|`.
 */
data class Condition(
    val field: Field,
    val op: Op,
    val value: String = "",
    /** Readable name of [value] when it is an internal id (notification channels). */
    val label: String = "",
) {
    fun matches(s: Snapshot): Boolean {
        val flag = when (field) {
            Field.ONGOING -> s.ongoing
            Field.PROGRESS -> s.hasProgress
            Field.TIMER -> s.chrono
            Field.CALL -> s.isCall
            Field.MESSAGE -> s.isMessage
            else -> null
        }
        if (flag != null) return if (op == Op.IS_NOT) !flag else flag

        val texts = when (field) {
            Field.TITLE -> listOf(s.title)
            Field.TEXT -> listOf(s.text, s.big)
            Field.BUTTON -> s.buttons.map { it.title }
            Field.CHANNEL -> listOf(s.channelId)
            else -> listOf(s.allText)
        }.map(::fold)
        val options = value.split('|').map(::fold).filter { it.isNotEmpty() }
        // An unfinished condition must not silently match (or hide) everything.
        if (options.isEmpty()) return false
        return when (op) {
            Op.EQUALS -> texts.any { it in options }
            Op.STARTS_WITH -> texts.any { t -> options.any { t.startsWith(it) } }
            Op.NOT_CONTAINS -> texts.none { t -> options.any { it in t } }
            else -> texts.any { t -> options.any { it in t } }
        }
    }

    companion object {
        private val MARKS = Regex("\\p{Mn}+")
        fun fold(s: String): String = Normalizer.normalize(s.trim().lowercase(), Normalizer.Form.NFD).replace(MARKS, "")
    }
}

enum class SlotMode { AUTO, TEXT, HIDDEN }

/** One text of the island: what the app decides, the user's own template, or nothing. */
data class Slot(val mode: SlotMode = SlotMode.AUTO, val text: String = "") {
    companion object {
        val AUTO = Slot()
        val HIDDEN = Slot(SlotMode.HIDDEN)
        fun of(text: String) = Slot(SlotMode.TEXT, text)
    }
}

enum class IconChoice { AUTO, APP, PICTURE }

/** How the island looks. Everything defaults to "automatic", so a rule only stores what was changed. */
data class Look(
    val kind: IslandKind? = null,
    val title: Slot = Slot.AUTO,
    val subtitle: Slot = Slot.AUTO,
    val detail: Slot = Slot.AUTO,
    val pill: Slot = Slot.AUTO,
    val trailing: Slot = Slot.AUTO,
    val highlight: Slot = Slot.AUTO,
    val color: String? = null,
    val icon: IconChoice = IconChoice.AUTO,
    /** Null = automatic; empty = none. Entries are made by [ButtonRef]. */
    val buttons: List<String>? = null,
    val expandFirst: Boolean? = null,
    val popOnUpdate: Boolean? = null,
    /** Null = automatic, 0 = while the notification exists. */
    val durationSec: Int? = null,
    val lockCard: Boolean = true,
)

data class Rule(
    val id: String,
    /** Primary package of the app (see AppBridge.packageName). */
    val pkg: String,
    /** Set on built-in rules: the moment the app's translator recognises. Null on the user's own. */
    val scene: Scene? = null,
    val name: String = "",
    val enabled: Boolean = true,
    /** False: matching notifications never reach the island. */
    val show: Boolean = true,
    val matchAll: Boolean = true,
    val conditions: List<Condition> = emptyList(),
    val look: Look = Look(),
    /** One island for everything this rule matches (newest wins) instead of one per notification. */
    val grouped: Boolean = true,
    /** The notification the user built this rule from, for the preview. */
    val sample: Snapshot? = null,
) {
    fun matches(s: Snapshot): Boolean = when {
        conditions.isEmpty() -> true
        matchAll -> conditions.all { it.matches(s) }
        else -> conditions.any { it.matches(s) }
    }

    /** Built-in rules only: whether anything differs from how the app ships. */
    val isModified: Boolean get() = scene != null && this != builtIn(pkg, scene)

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("pkg", pkg)
        scene?.let { put("scene", it.name) }
        if (name.isNotEmpty()) put("name", name)
        put("enabled", enabled); put("show", show); put("all", matchAll); put("grouped", grouped)
        if (conditions.isNotEmpty()) put("conditions", JSONArray().also { a ->
            conditions.forEach {
                a.put(JSONObject().put("field", it.field.name).put("op", it.op.name).put("value", it.value).put("label", it.label))
            }
        })
        put("look", look.toJson())
        sample?.let { put("sample", it.toJson()) }
    }

    companion object {
        fun builtIn(pkg: String, scene: Scene) = Rule(id = "scene:$pkg:${scene.name}", pkg = pkg, scene = scene)

        fun fromJson(o: JSONObject): Rule {
            val conditions = o.optJSONArray("conditions")
            return Rule(
                id = o.getString("id"),
                pkg = o.getString("pkg"),
                scene = o.optString("scene").ifEmpty { null }?.let { Scene.valueOf(it) },
                name = o.optString("name"),
                enabled = o.optBoolean("enabled", true),
                show = o.optBoolean("show", true),
                matchAll = o.optBoolean("all", true),
                grouped = o.optBoolean("grouped", true),
                conditions = (0 until (conditions?.length() ?: 0)).map { i ->
                    val c = conditions!!.getJSONObject(i)
                    Condition(Field.valueOf(c.getString("field")), Op.valueOf(c.getString("op")), c.optString("value"), c.optString("label"))
                },
                look = o.optJSONObject("look")?.let(::lookFromJson) ?: Look(),
                sample = o.optJSONObject("sample")?.let { Snapshot.fromJson(it) },
            )
        }

        private fun Look.toJson() = JSONObject().apply {
            kind?.let { put("kind", it.name) }
            fun slot(name: String, s: Slot) {
                if (s.mode != SlotMode.AUTO) put(name, JSONObject().put("mode", s.mode.name).put("text", s.text))
            }
            slot("title", title); slot("subtitle", subtitle); slot("detail", detail)
            slot("pill", pill); slot("trailing", trailing); slot("highlight", highlight)
            color?.let { put("color", it) }
            if (icon != IconChoice.AUTO) put("icon", icon.name)
            buttons?.let { put("buttons", JSONArray(it)) }
            expandFirst?.let { put("expand", it) }
            popOnUpdate?.let { put("pop", it) }
            durationSec?.let { put("duration", it) }
            if (!lockCard) put("lockCard", false)
        }

        private fun lookFromJson(o: JSONObject): Look {
            fun slot(name: String) = o.optJSONObject(name)?.let { Slot(SlotMode.valueOf(it.getString("mode")), it.optString("text")) } ?: Slot.AUTO
            fun flag(name: String) = if (o.has(name)) o.getBoolean(name) else null
            return Look(
                kind = o.optString("kind").ifEmpty { null }?.let { IslandKind.valueOf(it) },
                title = slot("title"), subtitle = slot("subtitle"), detail = slot("detail"),
                pill = slot("pill"), trailing = slot("trailing"), highlight = slot("highlight"),
                color = o.optString("color").ifEmpty { null },
                icon = o.optString("icon").ifEmpty { null }?.let { IconChoice.valueOf(it) } ?: IconChoice.AUTO,
                buttons = o.optJSONArray("buttons")?.let { a -> (0 until a.length()).map { a.getString(it) } },
                expandFirst = flag("expand"),
                popOnUpdate = flag("pop"),
                durationSec = if (o.has("duration")) o.getInt("duration") else null,
                lockCard = o.optBoolean("lockCard", true),
            )
        }
    }
}

/** Every rule that differs from the app's defaults, in the order they are tried. */
class RuleSet(val stored: List<Rule> = emptyList()) {
    private val customByPkg = stored.filter { it.scene == null }.groupBy { it.pkg }
    private val byId = stored.associateBy { it.id }

    fun custom(pkg: String): List<Rule> = customByPkg[pkg].orEmpty()
    val customPackages: Set<String> get() = customByPkg.keys
    fun byId(id: String): Rule? = byId[id]
    fun forScene(pkg: String, scene: Scene): Rule = Rule.builtIn(pkg, scene).let { byId[it.id] ?: it }

    /** Adds or replaces [rule]. A built-in rule back at its defaults is simply forgotten. */
    fun with(rule: Rule): RuleSet {
        if (rule.scene != null && !rule.isModified) return without(rule.id)
        return if (rule.id in byId) RuleSet(stored.map { if (it.id == rule.id) rule else it }) else RuleSet(stored + rule)
    }

    fun without(id: String) = RuleSet(stored.filter { it.id != id })

    /** Moves one of the user's rules [delta] places among the ones of its app. */
    fun moved(id: String, delta: Int): RuleSet {
        val rule = byId[id] ?: return this
        val siblings = custom(rule.pkg)
        val other = siblings.getOrNull(siblings.indexOf(rule) + delta) ?: return this
        return RuleSet(stored.map { if (it.id == id) other else if (it.id == other.id) rule else it })
    }

    fun toJson(): String = JSONObject().put("v", 1).put("rules", JSONArray().also { a -> stored.forEach { a.put(it.toJson()) } }).toString()

    companion object {
        /** One unreadable rule (written by a newer version, say) is skipped; the others survive. */
        fun fromJson(json: String?): RuleSet {
            if (json.isNullOrEmpty()) return RuleSet()
            return try {
                val a = JSONObject(json).getJSONArray("rules")
                RuleSet((0 until a.length()).mapNotNull { i -> try { Rule.fromJson(a.getJSONObject(i)) } catch (_: Exception) { null } })
            } catch (_: Exception) {
                RuleSet()
            }
        }
    }
}
