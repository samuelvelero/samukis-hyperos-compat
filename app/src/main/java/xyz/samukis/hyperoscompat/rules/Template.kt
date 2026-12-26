package xyz.samukis.hyperoscompat.rules

import xyz.samukis.hyperoscompat.bridge.Var

/** User texts with values in braces: "PIN {pin} · {minutes} min". */
object Template {
    private val TOKEN = Regex("""\{([^{}]+)\}""")
    private const val SEPARATORS = """[·•|,;:/–—-]"""
    private val DOUBLE_SEPARATOR = Regex("""\s$SEPARATORS(?:\s+$SEPARATORS)+\s""")
    private val EDGE = Regex("""^(?:\s*$SEPARATORS\s+)+|(?:\s+$SEPARATORS\s*)+$""")
    private val SPACES = Regex("""\s+""")

    /**
     * Fills [template] in. Values the notification does not carry disappear along with the separator
     * they leave dangling. Null when nothing meaningful is left ("PIN {pin}" without a PIN).
     */
    fun resolve(template: String, vars: Map<Var, String>): String? {
        var tokens = 0
        var filled = 0
        var out = TOKEN.replace(template) { m ->
            val v = Var.entries.firstOrNull { it.key == m.groupValues[1] } ?: return@replace m.value
            tokens++
            vars[v]?.takeIf { it.isNotEmpty() }?.also { filled++ }.orEmpty()
        }
        if (tokens > 0 && filled == 0) return null
        if (filled < tokens) {
            out = DOUBLE_SEPARATOR.replace(out) { " " + it.value.trim().first() + " " }
            out = EDGE.replace(out, "")
        }
        return SPACES.replace(out, " ").trim().ifEmpty { null }
    }

    /** `{minutes}` -> `{minutos}`: what the user sees and types. */
    fun toDisplay(template: String, label: (Var) -> String): String = TOKEN.replace(template) { m ->
        Var.entries.firstOrNull { it.key == m.groupValues[1] }?.let { "{${label(it)}}" } ?: m.value
    }

    /** `{minutos}` -> `{minutes}`: what is stored, so rules survive a change of language. */
    fun fromDisplay(text: String, label: (Var) -> String): String = TOKEN.replace(text) { m ->
        val name = Condition.fold(m.groupValues[1])
        Var.entries.firstOrNull { Condition.fold(label(it)) == name || it.key == name }?.let { "{${it.key}}" } ?: m.value
    }
}
