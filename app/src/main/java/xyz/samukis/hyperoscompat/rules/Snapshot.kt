package xyz.samukis.hyperoscompat.rules

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Process
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject
import xyz.samukis.hyperoscompat.R
import xyz.samukis.hyperoscompat.receiver.DismissReceiver

/**
 * The parts of a notification that rules look at, without its pictures or intents. Rules are matched
 * against this both for live notifications and in the editor, so what the preview says is what happens.
 */
data class Snapshot(
    val pkg: String,
    val title: String = "",
    val text: String = "",
    val sub: String = "",
    val big: String = "",
    val channelId: String = "",
    /** As shown in the app's notification settings; only for display. */
    val channelName: String = "",
    val category: String = "",
    val template: String = "",
    val ongoing: Boolean = false,
    val chrono: Boolean = false,
    val whenMs: Long = 0L,
    val progress: Int = 0,
    val progressMax: Int = 0,
    val indeterminate: Boolean = false,
    val shortCritical: String = "",
    val buttons: List<Button> = emptyList(),
    val key: String = "",
    val postedAt: Long = 0L,
) {
    /** @param reply it opens a text field, so it cannot live on an island. */
    data class Button(val title: String, val reply: Boolean = false)

    val hasProgress get() = progressMax > 0 || indeterminate
    val isCall get() = category == Notification.CATEGORY_CALL || template.endsWith("CallStyle")
    val isMessage get() = !isCall && (
        category == Notification.CATEGORY_MESSAGE || category == Notification.CATEGORY_EMAIL ||
            category == Notification.CATEGORY_SOCIAL || template.contains("MessagingStyle") || template.contains("InboxStyle")
        )
    val allText get() = listOf(title, text, sub, big).filter { it.isNotEmpty() }.joinToString(" ")

    /** Rebuilds a harmless notification, so the editor can run the real translators on it. */
    fun toSbn(context: Context): StatusBarNotification {
        val noop = PendingIntent.getBroadcast(
            context, 0, Intent(context, DismissReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val b = Notification.Builder(context, channelId.ifEmpty { "preview" })
            .setSmallIcon(R.drawable.ic_stat_island)
            .setOngoing(ongoing)
            .setUsesChronometer(chrono)
            .setWhen(whenMs)
        if (title.isNotEmpty()) b.setContentTitle(title)
        if (text.isNotEmpty()) b.setContentText(text)
        if (sub.isNotEmpty()) b.setSubText(sub)
        if (category.isNotEmpty()) b.setCategory(category)
        if (hasProgress) b.setProgress(progressMax, progress, indeterminate)
        for (button in buttons) {
            val action = Notification.Action.Builder(null, button.title, noop)
            if (button.reply) action.addRemoteInput(RemoteInput.Builder("reply").build())
            b.addAction(action.build())
        }
        val n = b.build()
        if (big.isNotEmpty()) n.extras.putCharSequence(Notification.EXTRA_BIG_TEXT, big)
        if (template.isNotEmpty()) n.extras.putString(Notification.EXTRA_TEMPLATE, template)
        if (shortCritical.isNotEmpty()) n.extras.putCharSequence(EXTRA_SHORT_CRITICAL, shortCritical)
        @Suppress("DEPRECATION")
        return StatusBarNotification(
            pkg, pkg, 1, key.ifEmpty { null }, Process.myUid(), 0, 0, n, Process.myUserHandle(), System.currentTimeMillis(),
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("pkg", pkg)
        fun text(name: String, value: String) { if (value.isNotEmpty()) put(name, value) }
        text("title", title); text("text", text); text("sub", sub); text("big", big)
        text("channel", channelId); text("channelName", channelName)
        text("category", category); text("template", template); text("short", shortCritical)
        if (ongoing) put("ongoing", true)
        if (chrono) put("chrono", true)
        if (whenMs != 0L) put("when", whenMs)
        if (progressMax != 0) put("max", progressMax)
        if (progress != 0) put("progress", progress)
        if (indeterminate) put("indeterminate", true)
        if (buttons.isNotEmpty()) put("buttons", JSONArray().also { a ->
            buttons.forEach { a.put(JSONObject().put("t", it.title).put("reply", it.reply)) }
        })
    }

    companion object {
        const val EXTRA_SHORT_CRITICAL = "android.shortCriticalText"

        fun of(sbn: StatusBarNotification, channelName: String = ""): Snapshot {
            val n = sbn.notification
            val e = n.extras
            fun text(name: String) = e.getCharSequence(name)?.toString()?.trim().orEmpty()
            return Snapshot(
                pkg = sbn.packageName,
                title = text(Notification.EXTRA_TITLE),
                text = text(Notification.EXTRA_TEXT),
                sub = text(Notification.EXTRA_SUB_TEXT),
                big = text(Notification.EXTRA_BIG_TEXT),
                channelId = n.channelId.orEmpty(),
                channelName = channelName,
                category = n.category.orEmpty(),
                template = e.getString(Notification.EXTRA_TEMPLATE).orEmpty(),
                ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0,
                chrono = e.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER),
                whenMs = n.`when`,
                progress = e.getInt(Notification.EXTRA_PROGRESS, 0),
                progressMax = e.getInt(Notification.EXTRA_PROGRESS_MAX, 0),
                indeterminate = e.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE),
                shortCritical = text(EXTRA_SHORT_CRITICAL),
                buttons = n.actions?.filter { it.actionIntent != null }
                    ?.map { Button(it.title?.toString().orEmpty(), it.remoteInputs?.isNotEmpty() == true) }.orEmpty(),
                key = sbn.key,
                postedAt = sbn.postTime,
            )
        }

        fun fromJson(o: JSONObject): Snapshot {
            val buttons = o.optJSONArray("buttons")
            return Snapshot(
                pkg = o.getString("pkg"),
                title = o.optString("title"), text = o.optString("text"), sub = o.optString("sub"), big = o.optString("big"),
                channelId = o.optString("channel"), channelName = o.optString("channelName"),
                category = o.optString("category"), template = o.optString("template"),
                ongoing = o.optBoolean("ongoing"), chrono = o.optBoolean("chrono"), whenMs = o.optLong("when"),
                progress = o.optInt("progress"), progressMax = o.optInt("max"), indeterminate = o.optBoolean("indeterminate"),
                shortCritical = o.optString("short"),
                buttons = (0 until (buttons?.length() ?: 0)).map { i ->
                    val b = buttons!!.getJSONObject(i)
                    Button(b.optString("t"), b.optBoolean("reply"))
                },
            )
        }
    }
}
