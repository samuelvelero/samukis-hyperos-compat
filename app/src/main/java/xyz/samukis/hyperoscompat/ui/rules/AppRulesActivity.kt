package xyz.samukis.hyperoscompat.ui.rules

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.PopupMenu
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.google.android.material.snackbar.Snackbar
import xyz.samukis.hyperoscompat.R
import xyz.samukis.hyperoscompat.databinding.ActivityAppRulesBinding
import xyz.samukis.hyperoscompat.prefs.Settings
import xyz.samukis.hyperoscompat.rules.Rule
import xyz.samukis.hyperoscompat.rules.RuleEngine
import xyz.samukis.hyperoscompat.rules.RuleStore
import java.util.UUID

/** Every rule of one app: the user's own first, because they are tried first, then the included ones. */
class AppRulesActivity : AppCompatActivity() {
    private lateinit var b: ActivityAppRulesBinding
    private lateinit var settings: Settings
    private lateinit var store: RuleStore
    private lateinit var pkg: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pkg = intent.getStringExtra(EXTRA_PKG) ?: return finish()
        settings = Settings(this)
        store = RuleStore(settings)
        b = ActivityAppRulesBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.padForSystemBars()
        b.toolbar.setNavigationOnClickListener { finish() }
        b.toolbar.title = RuleEngine(this, store.load()).nameOf(pkg)
        b.btnNew.setOnClickListener { startActivity(PickNotificationActivity.intent(this, pkg)) }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val rules = store.load()
        Rows(b.appSwitch).run {
            toggle(getString(R.string.rules_app_switch), settings.isAppEnabled(pkg)) { settings.setAppEnabled(pkg, it) }
            done()
        }

        val mine = rules.custom(pkg)
        b.mineHint.isVisible = mine.size > 1
        Rows(b.mine).run {
            mine.forEachIndexed { i, rule ->
                val row = add(
                    rule.titleText(this@AppRulesActivity), rule.summary(this@AppRulesActivity),
                    note = if (rule.show) null else getString(R.string.rules_hides),
                ) { startActivity(RuleEditorActivity.edit(this@AppRulesActivity, rule)) }
                withSwitch(row, rule.enabled) { on -> store.load().byId(rule.id)?.let { store.save(it.copy(enabled = on)) } }
                withAction(row, R.drawable.ic_more, getString(R.string.rule_options, row.title.text)) { menu(it, rule, i, mine.size) }
            }
            done()
        }

        val scenes = RuleEngine(this, rules).bridgeFor(pkg)?.scenes.orEmpty()
        b.builtInTitle.isVisible = scenes.isNotEmpty()
        b.builtInHint.isVisible = scenes.isNotEmpty()
        Rows(b.builtIn).run {
            for (scene in scenes) {
                val rule = rules.forScene(pkg, scene)
                val changed = rule.copy(enabled = true).isModified
                val row = add(
                    getString(scene.titleRes), getString(scene.whenRes),
                    note = if (changed) getString(R.string.rules_modified) else null,
                ) { startActivity(RuleEditorActivity.edit(this@AppRulesActivity, rule)) }
                withSwitch(row, rule.enabled) { on -> store.save(store.load().forScene(pkg, scene).copy(enabled = on)) }
            }
            done()
        }
    }

    private fun menu(anchor: View, rule: Rule, index: Int, count: Int) = PopupMenu(this, anchor).run {
        fun item(label: Int, action: () -> Unit) = menu.add(label).setOnMenuItemClickListener { action(); render(); true }
        if (index > 0) item(R.string.rule_move_up) { store.move(rule.id, -1) }
        if (index < count - 1) item(R.string.rule_move_down) { store.move(rule.id, 1) }
        item(R.string.rule_duplicate) { store.save(rule.copy(id = UUID.randomUUID().toString())) }
        item(R.string.rule_delete) { delete(rule) }
        show()
    }

    private fun delete(rule: Rule) {
        val before = store.load()
        store.delete(rule.id)
        Snackbar.make(b.root, R.string.rule_deleted, Snackbar.LENGTH_LONG)
            .setAction(R.string.action_undo) { store.restore(before); render() }
            .show()
    }

    companion object {
        private const val EXTRA_PKG = "pkg"
        fun intent(context: Context, pkg: String) = Intent(context, AppRulesActivity::class.java).putExtra(EXTRA_PKG, pkg)
    }
}
