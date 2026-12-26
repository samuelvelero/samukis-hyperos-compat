package xyz.samukis.hyperoscompat.ui.rules

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.toColorInt
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.R as MR
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONObject
import xyz.samukis.hyperoscompat.R
import xyz.samukis.hyperoscompat.bridge.IslandKind
import xyz.samukis.hyperoscompat.bridge.IslandSpec
import xyz.samukis.hyperoscompat.databinding.ActivityRuleEditorBinding
import xyz.samukis.hyperoscompat.island.IslandPoster
import xyz.samukis.hyperoscompat.prefs.Settings
import xyz.samukis.hyperoscompat.rules.Condition
import xyz.samukis.hyperoscompat.rules.Field
import xyz.samukis.hyperoscompat.rules.IconChoice
import xyz.samukis.hyperoscompat.rules.Look
import xyz.samukis.hyperoscompat.rules.Looks
import xyz.samukis.hyperoscompat.rules.Op
import xyz.samukis.hyperoscompat.rules.Preview
import xyz.samukis.hyperoscompat.rules.RecentNotifications
import xyz.samukis.hyperoscompat.rules.Rule
import xyz.samukis.hyperoscompat.rules.RuleStore
import xyz.samukis.hyperoscompat.rules.Slot
import xyz.samukis.hyperoscompat.rules.SlotMode
import xyz.samukis.hyperoscompat.rules.Snapshot
import xyz.samukis.hyperoscompat.service.IslandBridgeService
import java.util.UUID

/**
 * Edits one rule: which notifications it catches and how their island looks. The preview on top is
 * produced by the same engine the service uses, so there is nothing to imagine.
 */
class RuleEditorActivity : AppCompatActivity() {
    private lateinit var b: ActivityRuleEditorBinding
    private lateinit var settings: Settings
    private lateinit var store: RuleStore
    private lateinit var preview: IslandPreview
    private lateinit var dialogs: RuleDialogs

    private lateinit var rule: Rule
    private lateinit var original: Rule
    /** The real notification behind the preview; null = the built-in example. */
    private var real: Snapshot? = null
    private var isNew = false

    /** The island as edited, and as it would be with every text on automatic. */
    private var shown: IslandSpec? = null
    private var automatic: IslandSpec? = null

    private val discardGuard = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            MaterialAlertDialogBuilder(this@RuleEditorActivity)
                .setTitle(R.string.edit_discard_title)
                .setPositiveButton(R.string.edit_keep, null)
                .setNegativeButton(R.string.edit_discard) { _, _ -> finish() }
                .show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        store = RuleStore(settings)
        val source = savedInstanceState ?: intent.extras ?: return finish()
        rule = Rule.fromJson(JSONObject(source.getString(KEY_RULE) ?: return finish()))
        original = source.getString(KEY_ORIGINAL)?.let { Rule.fromJson(JSONObject(it)) } ?: rule
        real = source.getString(KEY_REAL)?.let { Snapshot.fromJson(JSONObject(it)) } ?: rule.sample
        isNew = source.getBoolean(KEY_NEW)

        b = ActivityRuleEditorBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.padForSystemBars()
        preview = IslandPreview(b.preview)
        dialogs = RuleDialogs(this)
        onBackPressedDispatcher.addCallback(this, discardGuard)

        // On a short screen a pinned preview would leave no room for the options.
        if (resources.configuration.screenHeightDp < 520) {
            (b.previewBlock.parent as ViewGroup).removeView(b.previewBlock)
            b.content.addView(b.previewBlock, 0)
        }

        b.toolbar.title = if (isNew) getString(R.string.edit_new) else rule.titleText(this)
        b.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        if (rule.scene != null) {
            b.toolbar.menu.add(R.string.edit_reset).setOnMenuItemClickListener {
                update(Rule.builtIn(rule.pkg, rule.scene!!).copy(enabled = rule.enabled)); true
            }
        }

        b.nameLayout.isVisible = rule.scene == null
        b.name.setText(rule.name)
        b.name.doAfterTextChanged { update(rule.copy(name = it.toString().trim())) }

        // A built-in rule is switched off from the list; "do not show" is for the user's own.
        b.effect.isVisible = rule.scene == null
        b.effect.check(if (rule.show) R.id.effectShow else R.id.effectHide)
        b.effect.addOnButtonCheckedListener { _, id, checked -> if (checked) update(rule.copy(show = id == R.id.effectShow)) }

        b.btnTry.setOnClickListener { tryIt() }
        b.btnSave.setOnClickListener { save() }
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_RULE, rule.toJson().toString())
        outState.putString(KEY_ORIGINAL, original.toJson().toString())
        outState.putString(KEY_REAL, real?.toJson()?.toString())
        outState.putBoolean(KEY_NEW, isNew)
    }

    private fun update(new: Rule) {
        if (new == rule) return
        rule = new
        render()
    }

    private fun look(change: Look.() -> Look) = update(rule.copy(look = rule.look.change()))

    // ---------------------------------------------------------------- rendering

    private fun render() {
        discardGuard.isEnabled = isNew || rule != original
        shown = Preview.of(this, rule, real)
        automatic = Preview.of(this, rule.copy(look = Look(kind = rule.look.kind)), real)
        shown?.let { preview.show(it, real?.pkg ?: rule.pkg) }
        b.preview.root.alpha = if (rule.show) 1f else 0.35f
        val fits = real?.let { rule.matches(it) } ?: true
        b.previewNote.setText(
            when {
                !fits -> R.string.edit_no_match
                !rule.show -> R.string.edit_hidden_preview
                real != null -> R.string.edit_example_real
                else -> R.string.edit_example
            },
        )
        b.previewNote.setTextColor(themeColor(if (fits) MR.attr.colorOnSurfaceVariant else androidx.appcompat.R.attr.colorError))
        renderConditions()
        b.lookTitle.isVisible = rule.show
        b.behaviourTitle.isVisible = rule.show
        b.btnTry.isVisible = rule.show
        if (rule.show) {
            renderLook()
            renderBehaviour()
        } else {
            b.look.isVisible = false
            b.behaviour.isVisible = false
        }
    }

    private fun renderConditions() {
        val scene = rule.scene
        val conditions = rule.conditions
        b.whenHint.text = when {
            scene != null && conditions.isEmpty() -> getString(scene.whenRes)
            scene != null -> getString(scene.whenRes) + " " + getString(R.string.edit_when_extra) + ":"
            else -> getString(R.string.edit_no_conditions)
        }
        b.whenHint.isVisible = scene != null || conditions.isEmpty()
        Rows(b.conditions).run {
            if (conditions.size > 1) {
                add(getString(if (rule.matchAll) R.string.edit_match_all else R.string.edit_match_any)) {
                    dialogs.choose(
                        R.string.edit_when, listOf(true, false), rule.matchAll,
                        { getString(if (it) R.string.edit_match_all else R.string.edit_match_any) },
                    ) { update(rule.copy(matchAll = it)) }
                }
            }
            conditions.forEachIndexed { i, c ->
                val row = add(c.describe(this@RuleEditorActivity)) {
                    dialogs.condition(c, channels()) { new -> update(rule.copy(conditions = conditions.toMutableList().also { it[i] = new })) }
                }
                withAction(row, R.drawable.ic_close, getString(R.string.edit_remove_condition)) {
                    update(rule.copy(conditions = conditions.filterIndexed { j, _ -> j != i }))
                }
            }
            add(getString(R.string.edit_add_condition), icon = tinted(R.drawable.ic_add)) {
                dialogs.condition(null, channels()) { addCondition(it) }
            }
            done()
        }
        b.suggestions.removeAllViews()
        for (c in suggestions()) {
            b.suggestions.addView(
                Chip(this).apply {
                    text = c.describe(this@RuleEditorActivity)
                    setChipIconResource(R.drawable.ic_add)
                    chipIconTint = android.content.res.ColorStateList.valueOf(themeColor(androidx.appcompat.R.attr.colorPrimary))
                    setOnClickListener { addCondition(c) }
                },
            )
        }
        b.suggestions.isVisible = b.suggestions.childCount > 0
    }

    private fun addCondition(c: Condition) = update(rule.copy(conditions = rule.conditions + c))

    /** Facts of the chosen notification that would make sensible conditions and are not in use yet. */
    private fun suggestions(): List<Condition> {
        val s = real?.takeIf { rule.scene == null } ?: return emptyList()
        return buildList {
            if (s.channelId.isNotEmpty()) add(channelCondition(s))
            if (s.title.isNotEmpty()) add(Condition(Field.TITLE, Op.CONTAINS, s.title.replace('|', ' ').take(40)))
            s.buttons.firstOrNull { it.title.isNotEmpty() }?.let { add(Condition(Field.BUTTON, Op.CONTAINS, it.title)) }
            if (s.ongoing) add(Condition(Field.ONGOING, Op.IS))
            if (s.hasProgress) add(Condition(Field.PROGRESS, Op.IS))
            if (s.chrono) add(Condition(Field.TIMER, Op.IS))
            if (s.isMessage) add(Condition(Field.MESSAGE, Op.IS))
        }.filter { c -> rule.conditions.none { it.field == c.field } }
    }

    /** Channel id -> name, for the channels this app has used lately. */
    private fun channels(): Map<String, String> =
        (RecentNotifications.all().filter { it.pkg == rule.pkg || it.pkg == real?.pkg } + listOfNotNull(real))
            .filter { it.channelId.isNotEmpty() }
            .associate { it.channelId to it.channelName.ifEmpty { it.channelId } }

    private fun renderLook() {
        val look = rule.look
        val now = shown ?: return
        val auto = automatic ?: return
        Rows(b.look).run {
            add(getString(R.string.look_kind), look.kind?.let { getString(it.labelRes) } ?: autoText(getString(auto.kind.labelRes))) {
                dialogs.choose(
                    R.string.look_kind, listOf(null) + IslandKind.entries, look.kind,
                    { k -> k?.let { "${getString(it.labelRes)}\n${getString(it.descriptionRes)}" } ?: getString(R.string.value_auto) },
                ) { look { copy(kind = it) } }
            }
            fun text(@StringRes label: Int, slot: Slot, autoValue: String?, canHide: Boolean = true, set: Look.(Slot) -> Look) {
                val value = when (slot.mode) {
                    SlotMode.AUTO -> autoText(autoValue)
                    SlotMode.HIDDEN -> getString(R.string.value_hidden)
                    SlotMode.TEXT -> dialogs.display(slot.text)
                }
                add(getString(label), value) {
                    dialogs.slot(label, slot, autoValue, canHide, rule.scene?.vars.orEmpty(), now.vars) { new -> look { set(new) } }
                }
            }
            text(R.string.look_title, look.title, auto.title, canHide = false) { copy(title = it) }
            text(R.string.look_subtitle, look.subtitle, auto.subtitle) { copy(subtitle = it) }
            when (now.kind) {
                IslandKind.INCOMING -> {
                    text(R.string.look_pill, look.pill, auto.pillText ?: auto.title) { copy(pill = it) }
                    text(R.string.look_trailing, look.trailing, auto.trailing) { copy(trailing = it) }
                }
                // Its pill is the picture and the clock; HyperOS leaves no room for a text.
                IslandKind.TIMER -> Unit
                IslandKind.PROGRESS -> {
                    text(R.string.look_trailing_card, look.trailing, auto.trailing) { copy(trailing = it) }
                    text(R.string.look_pill, look.pill, auto.pillText) { copy(pill = it) }
                }
                IslandKind.STATUS -> {
                    text(R.string.look_detail, look.detail, auto.detail ?: auto.trailing) { copy(detail = it) }
                    text(R.string.look_highlight, look.highlight, auto.highlight) { copy(highlight = it) }
                    text(R.string.look_pill, look.pill, auto.pillText ?: auto.title) { copy(pill = it) }
                    text(R.string.look_trailing, look.trailing, auto.trailing) { copy(trailing = it) }
                }
            }
            add(getString(R.string.look_color), look.color ?: getString(R.string.value_auto)) {
                dialogs.color(look.color) { look { copy(color = it) } }
            }.swatch.run {
                isVisible = true
                backgroundTintList = android.content.res.ColorStateList.valueOf(try { now.accentColor.toColorInt() } catch (_: Exception) { 0 })
            }
            add(getString(R.string.look_icon), iconText(look.icon)) {
                dialogs.choose(R.string.look_icon, IconChoice.entries, look.icon, ::iconText) { look { copy(icon = it) } }
            }
            val buttons = Preview.buttons(this@RuleEditorActivity, rule, real)
            val chosen = look.buttons
            add(
                getString(R.string.look_buttons),
                when {
                    chosen == null -> autoText(auto.actions.joinToString { it.title }.ifEmpty { null })
                    chosen.isEmpty() -> getString(R.string.value_none)
                    else -> chosen.joinToString { ref -> buttons[ref] ?: ref.substringAfter(':') }
                },
            ) { dialogs.buttons(buttons, chosen, Looks.MAX_BUTTONS) { look { copy(buttons = it) } } }
            done()
        }
    }

    private fun renderBehaviour() {
        val look = rule.look
        val auto = automatic ?: return
        Rows(b.behaviour).run {
            fun yesNo(@StringRes label: Int, value: Boolean?, autoValue: Boolean, set: Look.(Boolean?) -> Look) {
                fun name(v: Boolean) = getString(if (v) R.string.value_yes else R.string.value_no)
                add(getString(label), value?.let(::name) ?: autoText(name(autoValue))) {
                    dialogs.choose(label, listOf(null, true, false), value, { v -> v?.let(::name) ?: getString(R.string.value_auto) }) {
                        look { set(it) }
                    }
                }
            }
            yesNo(R.string.look_expand, look.expandFirst, auto.expandFirst) { copy(expandFirst = it) }
            yesNo(R.string.look_pop, look.popOnUpdate, auto.popOnUpdate) { copy(popOnUpdate = it) }
            val autoDuration = durationText((auto.autoDismissMs / 1000L).toInt())
            add(getString(R.string.look_duration), look.durationSec?.let(::durationText) ?: autoText(autoDuration)) {
                dialogs.choose(
                    R.string.look_duration, listOf(null) + DURATIONS, look.durationSec,
                    { it?.let(::durationText) ?: getString(R.string.value_auto) },
                ) { look { copy(durationSec = it) } }
            }
            toggle(getString(R.string.look_lock), look.lockCard) { look { copy(lockCard = it) } }
            if (rule.scene == null) toggle(getString(R.string.look_grouped), rule.grouped) { update(rule.copy(grouped = it)) }
            done()
        }
    }

    private fun autoText(value: String?): String =
        if (value.isNullOrEmpty()) getString(R.string.value_auto) else getString(R.string.value_auto_is, value)

    private fun iconText(i: IconChoice) = getString(
        when (i) {
            IconChoice.AUTO -> R.string.value_auto
            IconChoice.APP -> R.string.icon_app
            IconChoice.PICTURE -> R.string.icon_picture
        },
    )

    private fun durationText(sec: Int): String = when {
        sec == 0 -> getString(R.string.duration_live)
        sec < 60 -> getString(R.string.duration_seconds, sec)
        sec == 60 -> getString(R.string.duration_minute)
        else -> getString(R.string.duration_minutes, sec / 60)
    }

    private fun tinted(res: Int) = getDrawable(res)?.mutate()?.apply { setTint(themeColor(androidx.appcompat.R.attr.colorPrimary)) }

    // ---------------------------------------------------------------- actions

    private fun tryIt() {
        val spec = shown ?: return
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return toast(R.string.edit_try_unavailable)
        val pkg = real?.pkg ?: rule.pkg
        IslandBridgeService.instance?.postTrial(pkg, spec) ?: IslandPoster(this, settings).postTrial(pkg, spec)
        toast(R.string.edit_try_posted)
    }

    private fun save() {
        if (!rule.show && rule.conditions.isEmpty()) return toast(R.string.edit_need_condition)
        store.save(rule)
        toast(R.string.edit_saved)
        finish()
    }

    private fun toast(@StringRes text: Int) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    companion object {
        private const val KEY_RULE = "rule"
        private const val KEY_ORIGINAL = "original"
        private const val KEY_REAL = "real"
        private const val KEY_NEW = "new"
        private val DURATIONS = listOf(0, 10, 30, 60, 120, 300, 900, 1800, 3600)

        /** @param real preview with this notification instead of the rule's own example. */
        fun edit(context: Context, rule: Rule, real: Snapshot? = null): Intent = Intent(context, RuleEditorActivity::class.java)
            .putExtra(KEY_RULE, rule.toJson().toString())
            .putExtra(KEY_REAL, real?.toJson()?.toString())

        /** A new rule for [pkg], filled in from [s] when the user picked a notification. */
        fun create(context: Context, pkg: String, s: Snapshot?): Intent {
            val rule = Rule(
                id = UUID.randomUUID().toString(),
                pkg = pkg,
                name = s?.let { it.channelName.ifEmpty { it.title } }.orEmpty().take(40),
                conditions = when {
                    s == null -> emptyList()
                    s.channelId.isNotEmpty() -> listOf(channelCondition(s))
                    else -> listOf(Condition(Field.TITLE, Op.CONTAINS, s.title.replace('|', ' ')))
                },
                sample = s,
            )
            return edit(context, rule).putExtra(KEY_NEW, true)
        }

        private fun channelCondition(s: Snapshot) =
            Condition(Field.CHANNEL, Op.EQUALS, s.channelId, label = s.channelName.ifEmpty { s.channelId })
    }
}
