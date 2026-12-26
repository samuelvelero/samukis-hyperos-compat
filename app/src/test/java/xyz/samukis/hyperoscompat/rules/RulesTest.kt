package xyz.samukis.hyperoscompat.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.samukis.hyperoscompat.bridge.IslandKind
import xyz.samukis.hyperoscompat.bridge.Scene
import xyz.samukis.hyperoscompat.bridge.Var
import xyz.samukis.hyperoscompat.rules.Snapshot.Button

class RulesTest {
    private val note = Snapshot(
        pkg = "com.bank", title = "Yapeo recibido", text = "Ana te envió S/ 20", channelId = "pagos", ongoing = false,
        buttons = listOf(Button("Ver"), Button("Responder", reply = true)),
    )

    private fun rule(vararg c: Condition, all: Boolean = true, id: String = "r") =
        Rule(id = id, pkg = "com.bank", matchAll = all, conditions = c.toList())

    // ---- matching

    @Test fun textIgnoresCaseAndAccents() {
        assertTrue(Condition(Field.TEXT, Op.CONTAINS, "ENVIO").matches(note))
        assertTrue(Condition(Field.TITLE, Op.STARTS_WITH, "yapéo").matches(note))
        assertFalse(Condition(Field.TITLE, Op.CONTAINS, "envió").matches(note))
        assertTrue(Condition(Field.ANY_TEXT, Op.CONTAINS, "envió").matches(note))
    }

    @Test fun alternatives() {
        assertTrue(Condition(Field.TITLE, Op.CONTAINS, "plin | yapeo").matches(note))
        assertFalse(Condition(Field.TITLE, Op.NOT_CONTAINS, "plin | yapeo").matches(note))
        assertTrue(Condition(Field.TITLE, Op.NOT_CONTAINS, "plin|oferta").matches(note))
    }

    @Test fun exactChannelAndButtons() {
        assertTrue(Condition(Field.CHANNEL, Op.EQUALS, "pagos").matches(note))
        assertFalse(Condition(Field.CHANNEL, Op.EQUALS, "pago").matches(note))
        assertTrue(Condition(Field.BUTTON, Op.EQUALS, "ver").matches(note))
        assertFalse(Condition(Field.BUTTON, Op.CONTAINS, "ver").matches(note.copy(buttons = emptyList())))
    }

    @Test fun flags() {
        assertFalse(Condition(Field.ONGOING, Op.IS).matches(note))
        assertTrue(Condition(Field.ONGOING, Op.IS_NOT).matches(note))
        assertTrue(Condition(Field.PROGRESS, Op.IS).matches(note.copy(progressMax = 10)))
    }

    @Test fun unfinishedConditionNeverMatches() {
        for (op in listOf(Op.CONTAINS, Op.NOT_CONTAINS, Op.EQUALS)) assertFalse(Condition(Field.TITLE, op, " | ").matches(note))
    }

    @Test fun allOrAny() {
        val yes = Condition(Field.TITLE, Op.CONTAINS, "yapeo")
        val no = Condition(Field.TITLE, Op.CONTAINS, "plin")
        assertFalse(rule(yes, no).matches(note))
        assertTrue(rule(yes, no, all = false).matches(note))
        assertTrue(rule().matches(note))
    }

    // ---- texts

    private val vars = mapOf(Var.PIN to "4821", Var.PLATE to "A0A475", Var.MINUTES to "", Var.TITLE to "Hola")

    @Test fun fillsValuesIn() {
        assertEquals("4821 · A0A475", Template.resolve("{pin} · {plate}", vars))
        assertEquals("Fijo", Template.resolve(" Fijo ", vars))
        assertEquals("{otra} Hola", Template.resolve("{otra} {title}", vars))
    }

    @Test fun missingValuesTakeTheirSeparatorAway() {
        assertEquals("A0A475", Template.resolve("{minutes} · {plate}", vars))
        assertEquals("4821", Template.resolve("{pin} · {minutes}", vars))
        assertEquals("4821 · A0A475", Template.resolve("{pin} · {minutes} · {plate}", vars))
        assertNull(Template.resolve("Faltan {minutes} min", vars))
    }

    @Test fun valueWithDollarOrDashIsKept() {
        assertEquals("\$1 -5", Template.resolve("{text}", mapOf(Var.TEXT to "\$1 -5")))
    }

    @Test fun valueNamesAreTranslatedBothWays() {
        val es = { v: Var -> when (v) { Var.MINUTES -> "minutos"; Var.TITLE -> "título"; else -> v.key } }
        assertEquals("{minutos} min, {título}", Template.toDisplay("{minutes} min, {title}", es))
        assertEquals("{minutes} min, {title}", Template.fromDisplay("{Minutos} min, {titulo}", es))
    }

    // ---- storage

    @Test fun jsonKeepsEverything() {
        val full = Rule(
            id = "x", pkg = "com.bank", name = "Yapeos", enabled = false, show = false, matchAll = false, grouped = false,
            conditions = listOf(Condition(Field.CHANNEL, Op.EQUALS, "pagos", "Pagos"), Condition(Field.ONGOING, Op.IS_NOT)),
            look = Look(
                kind = IslandKind.STATUS, title = Slot.of("{app}"), subtitle = Slot.HIDDEN, pill = Slot.of("a \"b\""), color = "#34C759",
                icon = IconChoice.PICTURE, buttons = listOf("text:ver"), expandFirst = true, popOnUpdate = false, durationSec = 0, lockCard = false,
            ),
            sample = note,
        )
        val edited = Rule.builtIn("com.ubercab", Scene.RIDE_TRIP).copy(look = Look(buttons = emptyList()))
        val back = RuleSet.fromJson(RuleSet(listOf(full, edited)).toJson())
        assertEquals(listOf(full, edited), back.stored)
    }

    @Test fun unreadableRulesAreSkipped() {
        val json = RuleSet(listOf(rule(id = "a"), rule(id = "b"))).toJson().replaceFirst("\"id\":\"a\"", "\"id\":\"a\",\"scene\":\"FROM_THE_FUTURE\"")
        assertEquals(listOf("b"), RuleSet.fromJson(json).stored.map { it.id })
        assertEquals(0, RuleSet.fromJson("not json").stored.size)
        assertEquals(0, RuleSet.fromJson(null).stored.size)
    }

    // ---- set

    @Test fun builtInRuleAtItsDefaultsIsNotStored() {
        val base = Rule.builtIn("com.ubercab", Scene.RIDE_TRIP)
        val off = RuleSet().with(base.copy(enabled = false))
        assertFalse(off.forScene("com.ubercab", Scene.RIDE_TRIP).enabled)
        assertEquals(0, off.with(base).stored.size)
        assertTrue(RuleSet().forScene("com.ubercab", Scene.RIDE_TRIP).enabled)
    }

    @Test fun orderOnlyMovesAmongTheSameApp() {
        val other = Rule(id = "o", pkg = "other")
        val set = RuleSet(listOf(rule(id = "a"), other, rule(id = "b")))
        assertEquals(listOf("b", "o", "a"), set.moved("b", -1).stored.map { it.id })
        assertEquals(listOf("a", "o", "b"), set.moved("a", -1).stored.map { it.id })
    }
}
