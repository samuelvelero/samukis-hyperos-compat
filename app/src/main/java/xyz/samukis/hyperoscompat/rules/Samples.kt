package xyz.samukis.hyperoscompat.rules

import android.app.Notification
import android.content.Context
import xyz.samukis.hyperoscompat.bridge.IslandSpec
import xyz.samukis.hyperoscompat.bridge.Keywords
import xyz.samukis.hyperoscompat.bridge.Scene
import xyz.samukis.hyperoscompat.bridge.discord.DiscordBridge
import xyz.samukis.hyperoscompat.rules.Snapshot.Button

/**
 * Example notifications for each built-in rule, worded like the real ones seen on the phone. The
 * preview runs them through the real translators, so it shows what the island will actually say.
 */
object Samples {
    /** What to feed the translator, in order; the last one is the notification on the island. */
    fun of(context: Context, pkg: String, scene: Scene): List<Snapshot> {
        val es = context.resources.configuration.locales[0].language == "es"
        fun t(spanish: String, english: String) = if (es) spanish else english
        val now = System.currentTimeMillis()
        fun live(title: String, text: String, vararg buttons: String) =
            Snapshot(pkg, title, text, ongoing = true, whenMs = now, buttons = buttons.map { Button(it) }, key = "live")

        val share = t("Compartir", "Share")
        val pin = Snapshot(pkg, t("Tu conductor está en camino", "Your driver is on the way"), t("Usa el código 4821", "Use PIN 4821"), key = "push")
        val pickup = live(t("Inicio de viaje en 3 min", "Pickup in 3 min"), t("A0A475 • Chevrolet Aveo\nAmarillo", "A0A475 • Chevrolet Aveo\nYellow"), share)

        return when (scene) {
            Scene.CALL_INCOMING -> listOf(
                live("Ana", t("Llamada entrante", "Incoming call"), t("Rechazar", "Decline"), t("Contestar", "Answer"))
                    .copy(category = Notification.CATEGORY_CALL),
            )
            Scene.CALL_ONGOING -> listOf(
                if (pkg == DiscordBridge.PACKAGE) {
                    live(
                        t("Voz conectada — Toca para volver a la llamada", "Voice connected — Tap to return to the call"), "General",
                        t("Desconectar", "Disconnect"), t("Silenciar", "Mute"), t("Ensordecer", "Deafen"),
                    )
                } else {
                    live("Ana", t("En llamada", "In call"), t("Silenciar", "Mute"), t("Colgar", "Hang up"))
                }.copy(chrono = true, whenMs = now - 75_000L),
            )
            Scene.VOICE_NOTE -> listOf(live("WhatsApp", t("Grabando nota de voz", "Recording voice note"), t("Cancelar", "Cancel")))
            Scene.MEETING_SOON -> listOf(
                live(t("Reunión de equipo", "Team meeting"), t("Empieza en 5 min", "Starts in 5 min"), t("Unirse", "Join")).copy(ongoing = false),
            )
            Scene.RIDE_SEARCHING -> listOf(live(t("Buscando conductor", "Finding your driver"), t("Un momento", "One moment")))
            Scene.RIDE_PICKUP -> listOf(pin, pickup)
            Scene.RIDE_ARRIVED -> listOf(pin, pickup, pickup.copy(title = t("Tu conductor ha llegado", "Your driver has arrived")))
            Scene.RIDE_TRIP -> listOf(
                pickup,
                live(t("Destino 7:37 PM", "Destination 7:37 PM"), t("En camino a Av. Larco 345", "Heading to 345 Main St"), share),
            )
            Scene.ORDER -> listOf(live(t("Tu pedido va en camino", "Your order is on the way"), t("Llega en 18 min", "Arriving in 18 min")))
            Scene.ORDER_DONE -> listOf(live(t("Pedido entregado", "Order delivered"), t("Buen provecho", "Enjoy your meal")).copy(ongoing = false))
            Scene.TRANSFER -> listOf(transfer(live("Video 1.mp4", t("Subiendo", "Uploading"), t("Cancelar", "Cancel")), 42))
            Scene.TRANSFERS -> listOf(
                transfer(live("Video 1.mp4", t("Subiendo", "Uploading")), 42).copy(key = "first"),
                transfer(live("Video 2.mp4", t("Subiendo", "Uploading")), 68),
            )
        }
    }

    /** What a rule of the user's own previews with when it was not built from a real notification. */
    fun blank(pkg: String, appName: String) = Snapshot(pkg, title = appName, key = "live")

    private fun transfer(s: Snapshot, percent: Int) = s.copy(progress = percent, progressMax = 100)
}

object Preview {
    /**
     * The island [rule] gives to its example. Conditions are ignored: while they are being edited the
     * user still needs to see the design ([Rule.matches] tells whether they hold).
     * @param real notification to use instead of the built-in example.
     */
    fun of(context: Context, rule: Rule, real: Snapshot?): IslandSpec? {
        val shown = rule.copy(enabled = true, show = true, conditions = emptyList())
        val engine = RuleEngine(context, RuleSet(listOf(shown)))
        val now = System.currentTimeMillis()
        var spec: IslandSpec? = null
        for (s in feed(context, rule, real)) spec = engine.resolve(s.toSbn(context)) { now }?.spec
        // A built-in rule opened with a notification its translator no longer reads that way.
        return spec ?: if (real != null && rule.scene != null) of(context, rule, null) else null
    }

    /** Every button the rule could show: [ButtonRef] -> title. */
    fun buttons(context: Context, rule: Rule, real: Snapshot?): Map<String, String> {
        val kw = Keywords.get(context)
        val out = LinkedHashMap<String, String>()
        for (s in feed(context, rule, real).asReversed()) {
            s.buttons.filter { !it.reply }.forEach { out.putIfAbsent(ButtonRef.of(kw.roleOf(it.title), it.title), it.title) }
        }
        return out
    }

    private fun feed(context: Context, rule: Rule, real: Snapshot?): List<Snapshot> = when {
        real != null -> listOf(real)
        rule.scene != null -> Samples.of(context, rule.pkg, rule.scene)
        else -> listOf(rule.sample ?: Samples.blank(rule.pkg, RuleEngine(context, RuleSet()).nameOf(rule.pkg)))
    }
}
