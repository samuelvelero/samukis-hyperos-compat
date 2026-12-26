package xyz.samukis.hyperoscompat.rules

import android.content.Context
import android.graphics.drawable.Icon
import xyz.samukis.hyperoscompat.R
import xyz.samukis.hyperoscompat.bridge.ActionRole
import xyz.samukis.hyperoscompat.bridge.ActionRole.ANSWER
import xyz.samukis.hyperoscompat.bridge.ActionRole.DECLINE
import xyz.samukis.hyperoscompat.bridge.ActionRole.HANGUP
import xyz.samukis.hyperoscompat.bridge.ActionRole.JOIN
import xyz.samukis.hyperoscompat.bridge.ActionRole.OTHER
import xyz.samukis.hyperoscompat.bridge.IslandAction
import xyz.samukis.hyperoscompat.bridge.IslandKind
import xyz.samukis.hyperoscompat.bridge.IslandSpec
import xyz.samukis.hyperoscompat.bridge.Notif
import xyz.samukis.hyperoscompat.bridge.Text
import xyz.samukis.hyperoscompat.bridge.Var

/** A button the user picked for an island, by what it does when we know it, by its text otherwise. */
object ButtonRef {
    fun of(role: ActionRole, title: String): String =
        if (role == OTHER) "text:${Condition.fold(title)}" else "role:${family(role)}"

    fun matches(ref: String, action: IslandAction): Boolean = ref == of(action.role, action.title.toString())

    /** A toggle keeps its place when it flips. */
    private fun family(role: ActionRole) = when (role) {
        ActionRole.UNMUTE -> ActionRole.MUTE
        ActionRole.RESUME -> ActionRole.PAUSE
        else -> role
    }
}

/** Turns a notification plus a [Look] into the island to post. */
object Looks {
    const val MAX_BUTTONS = 2
    private const val DEFAULT_ACCENT = "#0A84FF"
    /** A passing notification (a message, an offer) leaves the island after this long by default. */
    private const val DEFAULT_PASSING_MS = 2 * 60_000L

    /** Automatic island for a notification no translator knows about. */
    fun auto(context: Context, n: Notif, appName: String, firstSeen: Long): IslandSpec {
        val s = n.snap
        val ringing = s.isCall && !s.chrono && (n.has(ANSWER) || n.has(JOIN))
        val percent = percentOf(s)
        val kind = when {
            ringing -> IslandKind.INCOMING
            s.hasProgress -> IslandKind.PROGRESS
            countsUp(n) || (s.isCall && s.ongoing) -> IslandKind.TIMER
            else -> IslandKind.STATUS
        }
        return IslandSpec(
            kind = kind,
            title = s.title.ifEmpty { appName },
            subtitle = s.text.ifEmpty { s.sub }.ifEmpty { null },
            startTime = startOf(n, firstSeen),
            progress = percent.takeIf { s.hasProgress },
            trailing = when (kind) {
                IslandKind.INCOMING -> context.getString(R.string.call_incoming)
                else -> s.shortCritical.ifEmpty { null }
                    ?: percent?.let { "$it%" }
                    ?: Text.minutes(n.haystack)?.let { context.getString(R.string.minutes_short, it) }
                    ?: Text.clockTime(n.haystack)?.text
            },
            actions = if (ringing) n.pick(arrayOf(DECLINE, HANGUP), arrayOf(ANSWER, JOIN)) else n.usable().take(MAX_BUTTONS),
            avatar = n.n.getLargeIcon(),
            accentColor = DEFAULT_ACCENT,
            autoDismissMs = if (s.ongoing) 0L else DEFAULT_PASSING_MS,
            allowInDnd = s.isCall,
        )
    }

    /** Applies the user's choices in [rule] over what the app would have shown ([base]). */
    fun apply(rule: Rule, base: IslandSpec, n: Notif, appName: String, firstSeen: Long): IslandSpec {
        val look = rule.look
        val vars = varsOf(n, appName) + base.vars
        /** Null = automatic had nothing either; "" = the user does not want it. */
        fun slot(s: Slot, auto: String?): String? = when (s.mode) {
            SlotMode.AUTO -> auto
            SlotMode.HIDDEN -> ""
            SlotMode.TEXT -> Template.resolve(s.text, vars).orEmpty()
        }
        val kind = look.kind ?: base.kind
        val sameKind = kind == base.kind
        val actions = look.buttons?.let { refs ->
            val offered = base.actions + n.usable()
            refs.mapNotNull { ref -> offered.firstOrNull { ButtonRef.matches(ref, it) } }.distinct().take(MAX_BUTTONS)
        } ?: base.actions
        val avatar: Icon? = when (look.icon) {
            IconChoice.AUTO -> base.avatar
            IconChoice.APP -> null
            IconChoice.PICTURE -> n.n.getLargeIcon()
        }
        val autoDismiss = look.durationSec?.let { it * 1000L } ?: base.autoDismissMs
        val spec = IslandSpec(
            kind = kind,
            title = slot(look.title, base.title)?.ifEmpty { null } ?: base.title,
            subtitle = slot(look.subtitle, base.subtitle)?.ifEmpty { null },
            startTime = if (base.startTime > 0) base.startTime else startOf(n, firstSeen),
            progress = base.progress ?: if (kind == IslandKind.PROGRESS) percentOf(n.snap) else null,
            trailing = slot(look.trailing, base.trailing),
            highlight = slot(look.highlight, base.highlight)?.ifEmpty { null },
            pillText = slot(look.pill, base.pillText),
            detail = slot(look.detail, base.detail),
            progressGlyph = base.progressGlyph,
            progressEndGlyph = base.progressEndGlyph,
            actions = actions,
            avatar = avatar,
            sidePicture = base.sidePicture,
            sidePictureId = base.sidePictureId,
            accentColor = look.color ?: base.accentColor,
            expandFirst = look.expandFirst ?: base.expandFirst,
            popOnUpdate = look.popOnUpdate ?: base.popOnUpdate,
            autoDismissMs = autoDismiss,
            scene = base.scene,
            vars = vars,
            allowInDnd = base.allowInDnd,
            lockCard = look.lockCard,
            ruleId = rule.id,
        )
        // The safety net depends on the layout; a translator's own value only fits its own layout.
        return if (sameKind) spec.withSafetyTimeout(base.safetyTimeoutMin) else spec
    }

    /** Every value the user can use in a text for this notification. */
    fun varsOf(n: Notif, appName: String): Map<Var, String> = buildMap {
        val s = n.snap
        put(Var.TITLE, s.title)
        put(Var.TEXT, s.text.ifEmpty { s.big })
        put(Var.SUBTEXT, s.sub)
        put(Var.APP, appName)
        put(Var.MINUTES, Text.minutes(n.haystack)?.toString().orEmpty())
        put(Var.CLOCK, Text.clockTime(n.haystack)?.text.orEmpty())
        put(Var.PERCENT, percentOf(s)?.toString().orEmpty())
    }

    private fun percentOf(s: Snapshot): Int? =
        if (s.progressMax > 0) (s.progress * 100L / s.progressMax).toInt().coerceIn(0, 100)
        else Text.percent(s.allText.lowercase())

    /** A chronometer pointing at the future is a countdown; the island clock only counts up. */
    private fun countsUp(n: Notif) = n.chrono && n.whenMs in 1..System.currentTimeMillis()

    private fun startOf(n: Notif, firstSeen: Long) = if (countsUp(n)) n.whenMs else firstSeen
}
