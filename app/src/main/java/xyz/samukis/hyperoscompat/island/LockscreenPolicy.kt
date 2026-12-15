package xyz.samukis.hyperoscompat.island

import android.app.Notification

/**
 * Which islands may get a Liquid Glass card on the HyperOS 4 lock screen. The one place to look.
 *
 * Music players already get their own glass card from SystemUI (MediaStyle), so an island card
 * would duplicate it: they are excluded by package and, in case a future or generic bridge picks
 * one up, by the source notification being media.
 */
object LockscreenPolicy {
    val NO_LOCKSCREEN_CARD: Set<String> = setOf("com.spotify.music")

    fun allowsCard(pkg: String, source: Notification?): Boolean = pkg !in NO_LOCKSCREEN_CARD && !isMedia(source)

    fun isMedia(source: Notification?): Boolean {
        source ?: return false
        if (source.category == Notification.CATEGORY_TRANSPORT) return true
        val template = source.extras?.getString(Notification.EXTRA_TEMPLATE) ?: return false
        return template.endsWith("MediaStyle")
    }
}
