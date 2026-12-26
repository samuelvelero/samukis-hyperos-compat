package xyz.samukis.hyperoscompat.ui.rules

import android.content.res.ColorStateList
import android.text.InputType
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.GridLayout
import android.widget.ImageView
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.toColorInt
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import xyz.samukis.hyperoscompat.R
import xyz.samukis.hyperoscompat.bridge.Var
import xyz.samukis.hyperoscompat.databinding.DialogColorBinding
import xyz.samukis.hyperoscompat.databinding.DialogConditionBinding
import xyz.samukis.hyperoscompat.databinding.DialogSlotBinding
import xyz.samukis.hyperoscompat.rules.Condition
import xyz.samukis.hyperoscompat.rules.Field
import xyz.samukis.hyperoscompat.rules.Op
import xyz.samukis.hyperoscompat.rules.Slot
import xyz.samukis.hyperoscompat.rules.SlotMode
import xyz.samukis.hyperoscompat.rules.Template

/** The small dialogs of the rule editor. Each returns its result through a callback. */
class RuleDialogs(private val activity: AppCompatActivity) {
    private fun label(v: Var) = activity.getString(v.labelRes)

    /** A stored text with the names of its values in the user's language. */
    fun display(template: String) = Template.toDisplay(template, ::label)

    fun <T> choose(@StringRes title: Int, options: List<T>, current: T, name: (T) -> String, onPick: (T) -> Unit) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setSingleChoiceItems(options.map(name).toTypedArray(), options.indexOf(current)) { d, i -> d.dismiss(); onPick(options[i]) }
            .show()
    }

    // ---------------------------------------------------------------- texts

    /** @param values what each value holds in the previewed notification. */
    fun slot(
        @StringRes title: Int, slot: Slot, auto: String?, canHide: Boolean,
        extra: List<Var>, values: Map<Var, String>, onDone: (Slot) -> Unit,
    ) {
        val d = DialogSlotBinding.inflate(activity.layoutInflater)
        if (!auto.isNullOrEmpty()) d.modeAuto.text = activity.getString(R.string.value_auto_is, auto)
        d.modeHidden.isVisible = canHide
        d.input.setText(display(slot.text))
        d.mode.check(
            when (slot.mode) {
                SlotMode.AUTO -> R.id.modeAuto
                SlotMode.HIDDEN -> R.id.modeHidden
                SlotMode.TEXT -> R.id.modeText
            },
        )
        fun typed() = Template.fromDisplay(d.input.text.toString().trim(), ::label)
        fun refresh() {
            val text = typed()
            d.result.text = if (text.isEmpty()) "" else {
                Template.resolve(text, values)?.let { activity.getString(R.string.text_result, it) } ?: activity.getString(R.string.text_result_empty)
            }
        }
        d.modeText.setOnClickListener {
            d.input.requestFocus()
            activity.getSystemService(InputMethodManager::class.java).showSoftInput(d.input, 0)
        }
        // Typing or inserting a value is choosing "my own text".
        d.input.doAfterTextChanged { d.mode.check(R.id.modeText); refresh() }
        for (v in extra + Var.COMMON) {
            // Only offer what this notification carries, plus what the built-in rule is known to provide.
            if (values[v].isNullOrEmpty() && v !in extra) continue
            d.vars.addView(
                Chip(activity).apply {
                    text = label(v)
                    setOnClickListener {
                        val at = d.input.selectionStart.coerceAtLeast(0)
                        d.input.text?.insert(at, "{${label(v)}}")
                        d.input.requestFocus()
                    }
                },
            )
        }
        refresh()
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setView(d.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                val text = typed()
                onDone(
                    when (d.mode.checkedRadioButtonId) {
                        R.id.modeHidden -> Slot.HIDDEN
                        R.id.modeText -> if (text.isEmpty()) Slot.AUTO else Slot.of(text)
                        else -> Slot.AUTO
                    },
                )
            }
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.show()
    }

    // ---------------------------------------------------------------- conditions

    /** @param channels id -> name; the channel option only shows up when there is one to pick. */
    fun condition(current: Condition?, channels: Map<String, String>, onDone: (Condition) -> Unit) {
        val d = DialogConditionBinding.inflate(activity.layoutInflater)
        val known = channels + (current?.takeIf { it.field == Field.CHANNEL }?.let { mapOf(it.value to it.label.ifEmpty { it.value }) } ?: emptyMap())
        val ids = known.keys.toList()
        val fields = Field.entries.filter { it != Field.CHANNEL || known.isNotEmpty() }
        var field = current?.field ?: Field.TITLE
        var op = current?.op ?: Op.CONTAINS
        var channel = current?.value?.takeIf { field == Field.CHANNEL } ?: ids.firstOrNull()

        fun ops() = Op.entries.filter { it.forFlags == field.isFlag }
        fun MaterialAutoCompleteTextView.options(names: List<String>, selected: String?) {
            inputType = InputType.TYPE_NULL
            setSimpleItems(names.toTypedArray())
            setText(selected.orEmpty(), false)
        }
        fun refresh() {
            if (op !in ops()) op = ops().first()
            d.op.options(ops().map { activity.getString(it.labelRes) }, activity.getString(op.labelRes))
            d.opLayout.isVisible = field != Field.CHANNEL
            d.channelLayout.isVisible = field == Field.CHANNEL
            d.valueLayout.isVisible = !field.isFlag && field != Field.CHANNEL
        }
        d.field.options(fields.map { activity.getString(it.labelRes) }, activity.getString(field.labelRes))
        d.field.setOnItemClickListener { _, _, i, _ -> field = fields[i]; refresh() }
        d.op.setOnItemClickListener { _, _, i, _ -> op = ops()[i] }
        d.channel.options(ids.map { known.getValue(it) }, channel?.let { known[it] })
        d.channel.setOnItemClickListener { _, _, i, _ -> channel = ids[i] }
        if (field != Field.CHANNEL) d.value.setText(current?.value)
        refresh()

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.cond_op)
            .setView(d.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                val text = d.value.text.toString().trim()
                onDone(
                    when {
                        field.isFlag -> Condition(field, op)
                        field == Field.CHANNEL -> Condition(field, Op.EQUALS, channel.orEmpty(), known[channel].orEmpty())
                        else -> Condition(field, op, text)
                    },
                )
            }
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.show()
        // A text condition without text matches nothing.
        val ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        fun validate() { ok.isEnabled = !d.valueLayout.isVisible || d.value.text.toString().any { it != '|' && !it.isWhitespace() } }
        d.value.doAfterTextChanged { validate() }
        d.field.doAfterTextChanged { d.root.post(::validate) }
        validate()
    }

    // ---------------------------------------------------------------- colour

    fun color(current: String?, onDone: (String?) -> Unit) {
        val d = DialogColorBinding.inflate(activity.layoutInflater)
        d.hex.setText(current)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.look_color)
            .setView(d.root)
            .setNeutralButton(R.string.value_auto) { _, _ -> onDone(null) }
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ -> onDone(d.hex.text.toString().trim().uppercase().ifEmpty { null }) }
            .create()
        val density = activity.resources.displayMetrics.density
        for (hex in SWATCHES) {
            val color = hex.toColorInt()
            d.swatches.addView(
                ImageView(activity).apply {
                    setBackgroundResource(R.drawable.bg_circle)
                    backgroundTintList = ColorStateList.valueOf(color)
                    if (hex.equals(current, ignoreCase = true)) {
                        setImageResource(R.drawable.ic_check_circle)
                        scaleType = ImageView.ScaleType.CENTER
                        imageTintList = ColorStateList.valueOf(if (ColorUtils.calculateLuminance(color) > 0.5) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
                    }
                    contentDescription = hex
                    isClickable = true
                    setOnClickListener { dialog.dismiss(); onDone(hex) }
                },
                GridLayout.LayoutParams().apply {
                    width = (44 * density).toInt()
                    height = width
                    val m = (6 * density).toInt()
                    setMargins(m, m, m, m)
                },
            )
        }
        dialog.show()
        d.hex.doAfterTextChanged {
            val bad = !it.isNullOrBlank() && !HEX.matches(it.trim())
            d.hexLayout.error = if (bad) activity.getString(R.string.look_color_bad) else null
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = !bad
        }
    }

    // ---------------------------------------------------------------- buttons

    /** @param offered reference -> title of every button the notification has. */
    fun buttons(offered: Map<String, String>, current: List<String>?, max: Int, onDone: (List<String>?) -> Unit) {
        // A button this example lacks but the rule already uses stays listed, so it can be unticked.
        val all = offered + current.orEmpty().filter { it !in offered }.associateWith { it.substringAfter(':') }
        val refs = all.keys.toList()
        val chosen = LinkedHashSet(current.orEmpty())
        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.look_buttons)
            .setNeutralButton(R.string.value_auto) { _, _ -> onDone(null) }
            .setNegativeButton(R.string.action_cancel, null)
        if (refs.isEmpty()) {
            builder.setMessage(R.string.look_buttons_empty)
        } else {
            builder.setPositiveButton(R.string.action_ok) { _, _ -> onDone(chosen.toList()) }
            builder.setMultiChoiceItems(all.values.toTypedArray(), BooleanArray(refs.size) { refs[it] in chosen }) { d, i, on ->
                if (!on) chosen -= refs[i]
                else if (chosen.size < max) chosen += refs[i]
                else (d as AlertDialog).listView.setItemChecked(i, false)
            }
        }
        builder.show()
    }

    private companion object {
        val HEX = Regex("#[0-9a-fA-F]{6}")
        val SWATCHES = listOf(
            "#0A84FF", "#5E5CE6", "#AF52DE", "#FF2D55", "#FF3B30",
            "#FF9F0A", "#FFD60A", "#34C759", "#30B0C7", "#FFFFFF",
        )
    }
}
