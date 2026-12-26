package xyz.samukis.hyperoscompat.ui.rules

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateUtils
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import xyz.samukis.hyperoscompat.R
import xyz.samukis.hyperoscompat.databinding.ActivityPickNotificationBinding
import xyz.samukis.hyperoscompat.prefs.Settings
import xyz.samukis.hyperoscompat.rules.RecentNotifications
import xyz.samukis.hyperoscompat.rules.Rule
import xyz.samukis.hyperoscompat.rules.RuleEngine
import xyz.samukis.hyperoscompat.rules.RuleSet
import xyz.samukis.hyperoscompat.rules.RuleStore
import xyz.samukis.hyperoscompat.rules.Snapshot
import xyz.samukis.hyperoscompat.service.IslandBridgeService

/** "This one": the user points at a real notification and the editor opens already filled in. */
class PickNotificationActivity : AppCompatActivity() {
    private lateinit var b: ActivityPickNotificationBinding
    private lateinit var rules: RuleSet
    private lateinit var engine: RuleEngine
    /** Null = every app. */
    private var pkg: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pkg = intent.getStringExtra(EXTRA_PKG)
        b = ActivityPickNotificationBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.padForSystemBars()
        b.toolbar.setTitle(R.string.pick_title)
        b.toolbar.setNavigationOnClickListener { finish() }
        b.btnBlank.isVisible = pkg != null
        b.btnBlank.setOnClickListener { pkg?.let { open(RuleEditorActivity.create(this, it, null)) } }
        b.btnOtherApp.isVisible = pkg == null
        b.btnOtherApp.setOnClickListener { chooseApp() }
    }

    override fun onResume() {
        super.onResume()
        rules = RuleStore(Settings(this)).load()
        engine = RuleEngine(this, rules)
        render()
    }

    private fun render() {
        val inUse = IslandBridgeService.instance?.rulesInUse().orEmpty()
        val seen = RecentNotifications.all().filter { pkg == null || engine.primaryOf(it.pkg) == pkg }
        b.hint.text = when {
            seen.isNotEmpty() -> getString(R.string.pick_hint)
            pkg != null -> getString(R.string.pick_empty_app, engine.nameOf(pkg!!))
            else -> getString(R.string.pick_empty)
        }
        Rows(b.items).run {
            for (s in seen) {
                val rule = inUse[s.key]?.let(::ruleById)
                val now = System.currentTimeMillis()
                val time = if (now - s.postedAt < DateUtils.MINUTE_IN_MILLIS) getString(R.string.pick_now)
                else DateUtils.getRelativeTimeSpanString(s.postedAt, now, DateUtils.MINUTE_IN_MILLIS)
                add(
                    title = s.title.ifEmpty { s.text },
                    value = listOf(s.text.takeIf { s.title.isNotEmpty() }.orEmpty(), "${engine.nameOf(s.pkg)} · $time")
                        .filter { it.isNotEmpty() }.joinToString("\n") { it.replace('\n', ' ') },
                    note = rule?.let { getString(R.string.pick_live, it.titleText(this@PickNotificationActivity)) },
                    icon = appIcon(s.pkg),
                ) { choose(s, rule) }.value.maxLines = 3
            }
            done()
        }
    }

    private fun choose(s: Snapshot, rule: Rule?) {
        val new = { open(RuleEditorActivity.create(this, engine.primaryOf(s.pkg), s)) }
        if (rule == null) return new()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pick_in_use_title)
            .setMessage(getString(R.string.pick_in_use_body, rule.titleText(this)))
            .setPositiveButton(R.string.pick_edit_that) { _, _ -> open(RuleEditorActivity.edit(this, rule, s)) }
            .setNeutralButton(R.string.rules_new) { _, _ -> new() }
            .show()
    }

    /** Built-in rules nobody has touched are not stored, so they are rebuilt from their id. */
    private fun ruleById(id: String): Rule? = rules.byId(id)
        ?: engine.bridges.firstNotNullOfOrNull { br -> br.scenes.map { Rule.builtIn(br.packageName, it) }.firstOrNull { it.id == id } }

    private fun chooseApp() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName }.distinct().filter { it != packageName }
            .map { it to engine.nameOf(it) }.sortedBy { it.second.lowercase() }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pick_other_app)
            .setItems(apps.map { it.second }.toTypedArray()) { _, i ->
                startActivity(AppRulesActivity.intent(this, engine.primaryOf(apps[i].first)))
                finish()
            }
            .show()
    }

    private fun open(intent: Intent) {
        startActivity(intent)
        finish()
    }

    companion object {
        private const val EXTRA_PKG = "pkg"
        /** @param pkg only this app's notifications; null for every app. */
        fun intent(context: Context, pkg: String? = null) =
            Intent(context, PickNotificationActivity::class.java).putExtra(EXTRA_PKG, pkg)
    }
}
