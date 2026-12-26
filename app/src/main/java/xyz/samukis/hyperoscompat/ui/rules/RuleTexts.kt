package xyz.samukis.hyperoscompat.ui.rules

import android.content.Context
import androidx.annotation.StringRes
import xyz.samukis.hyperoscompat.R
import xyz.samukis.hyperoscompat.bridge.IslandKind
import xyz.samukis.hyperoscompat.rules.Condition
import xyz.samukis.hyperoscompat.rules.Field
import xyz.samukis.hyperoscompat.rules.Op
import xyz.samukis.hyperoscompat.rules.Rule

@get:StringRes
val Field.labelRes: Int
    get() = when (this) {
        Field.ANY_TEXT -> R.string.field_any_text
        Field.TITLE -> R.string.field_title
        Field.TEXT -> R.string.field_text
        Field.BUTTON -> R.string.field_button
        Field.CHANNEL -> R.string.field_channel
        Field.ONGOING -> R.string.field_ongoing
        Field.PROGRESS -> R.string.field_progress
        Field.TIMER -> R.string.field_timer
        Field.CALL -> R.string.field_call
        Field.MESSAGE -> R.string.field_message
    }

@get:StringRes
val Op.labelRes: Int
    get() = when (this) {
        Op.CONTAINS -> R.string.op_contains
        Op.NOT_CONTAINS -> R.string.op_not_contains
        Op.EQUALS -> R.string.op_equals
        Op.STARTS_WITH -> R.string.op_starts_with
        Op.IS -> R.string.op_is
        Op.IS_NOT -> R.string.op_is_not
    }

@get:StringRes
val IslandKind.labelRes: Int
    get() = when (this) {
        IslandKind.INCOMING -> R.string.kind_incoming
        IslandKind.TIMER -> R.string.kind_timer
        IslandKind.PROGRESS -> R.string.kind_progress
        IslandKind.STATUS -> R.string.kind_status
    }

@get:StringRes
val IslandKind.descriptionRes: Int
    get() = when (this) {
        IslandKind.INCOMING -> R.string.kind_incoming_desc
        IslandKind.TIMER -> R.string.kind_timer_desc
        IslandKind.PROGRESS -> R.string.kind_progress_desc
        IslandKind.STATUS -> R.string.kind_status_desc
    }

/** One condition as a sentence: `Title contains "arrived"`. */
fun Condition.describe(c: Context): String {
    val name = c.getString(field.labelRes)
    return when {
        field.isFlag -> if (op == Op.IS_NOT) c.getString(R.string.cond_flag_not, name) else name
        else -> c.getString(R.string.cond_text, name, c.getString(op.labelRes), label.ifEmpty { value })
    }
}

fun Rule.titleText(c: Context): String =
    scene?.let { c.getString(it.titleRes) } ?: name.ifEmpty { c.getString(R.string.rules_untitled) }

/** What the rule catches, in one line. */
fun Rule.summary(c: Context): String {
    val what = when {
        conditions.isNotEmpty() -> conditions.joinToString(" · ") { it.describe(c) }
        scene != null -> c.getString(scene.whenRes)
        else -> c.getString(R.string.rules_any)
    }
    return what
}
