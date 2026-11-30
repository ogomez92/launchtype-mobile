package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.model.AlarmDef
import com.oriolgomez.launchtype.model.TimerDef
import com.oriolgomez.launchtype.storage.TimerEngine
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Port of the desktop `timers.rs` engine tests. */
class TimerLogicTest {
    private val t0 = 1_780_000_000_000L
    private fun Long.seconds() = this * 1_000L

    private fun oneShot(minutes: Long) = TimerDef(id = "one", title = "tea", minutes = minutes)
    private fun repeating(minutes: Long) = TimerDef(id = "rep", title = "stretch", minutes = minutes, repeating = true)

    @Test
    fun oneShotFiresOnceAfterDeadline() {
        val engine = TimerEngine(listOf(oneShot(5)), t0)
        assertFalse(engine.isActive("one"))
        assertEquals(true, engine.toggle("one", t0))
        assertTrue(engine.due(t0 + 299L.seconds()).isEmpty())
        assertEquals(1, engine.due(t0 + 300L.seconds()).size)
        assertTrue(engine.due(t0 + 301L.seconds()).isEmpty())
        assertFalse(engine.isActive("one"))
    }

    @Test
    fun oneShotRetoggleResetsCountdown() {
        val engine = TimerEngine(listOf(oneShot(5)), t0)
        assertEquals(true, engine.toggle("one", t0))
        // Re-toggling a running one-shot restarts it rather than stopping it.
        assertEquals(true, engine.toggle("one", t0 + 200L.seconds()))
        assertTrue(engine.due(t0 + 300L.seconds()).isEmpty())
        assertEquals(1, engine.due(t0 + 500L.seconds()).size)
    }

    @Test
    fun repeatingDefaultsOnAndReschedules() {
        val engine = TimerEngine(listOf(repeating(10)), t0)
        assertTrue(engine.isActive("rep"))
        assertEquals(1, engine.due(t0 + 600L.seconds()).size)
        // Rescheduled from fire time.
        assertTrue(engine.due(t0 + 700L.seconds()).isEmpty())
        assertEquals(1, engine.due(t0 + 1200L.seconds()).size)
    }

    @Test
    fun repeatingTogglesOnOff() {
        val engine = TimerEngine(listOf(repeating(10)), t0)
        assertEquals(false, engine.toggle("rep", t0))
        assertFalse(engine.isActive("rep"))
        assertTrue(engine.due(t0 + 6000L.seconds()).isEmpty())
        assertEquals(true, engine.toggle("rep", t0))
    }

    @Test
    fun unknownIdIsNull() {
        val engine = TimerEngine(emptyList(), t0)
        assertNull(engine.toggle("ghost", t0))
    }

    @Test
    fun addActivatesRepeatingTimersOnly() {
        val engine = TimerEngine(emptyList(), t0)
        engine.add(oneShot(5), t0)
        engine.add(repeating(10), t0)
        assertFalse(engine.isActive("one"))
        assertTrue(engine.isActive("rep"))
        assertEquals(listOf("rep"), engine.due(t0 + 600L.seconds()).map { it.id })
    }

    @Test
    fun updateReplacesDefinitionAndRestartsCountdown() {
        val engine = TimerEngine(listOf(oneShot(5)), t0)
        engine.toggle("one", t0)
        engine.update(oneShot(2).copy(title = "coffee"), t0)
        // A running timer restarts against its new length (the desktop's
        // current rule); a stopped one stays stopped.
        assertTrue(engine.isActive("one"))
        assertEquals(120, engine.remainingSeconds("one", t0))
        assertEquals("coffee", engine.timers.first().title)
        val stopped = TimerEngine(listOf(oneShot(5)), t0)
        stopped.update(oneShot(2), t0)
        assertFalse(stopped.isActive("one"))

        val repeatingEngine = TimerEngine(listOf(repeating(10)), t0)
        repeatingEngine.update(repeating(1), t0)
        assertTrue(repeatingEngine.isActive("rep"))
        assertEquals(1, repeatingEngine.due(t0 + 60L.seconds()).size)
    }

    @Test
    fun removeDropsDefinitionAndDeadline() {
        val engine = TimerEngine(listOf(repeating(10)), t0)
        engine.remove("rep")
        assertTrue(engine.timers.isEmpty())
        assertFalse(engine.anyActive)
        assertTrue(engine.due(t0 + 6000L.seconds()).isEmpty())
    }

    @Test
    fun formatRemainingMatchesPython() {
        assertEquals("0:59", TimerEngine.formatRemaining(59))
        assertEquals("1:00", TimerEngine.formatRemaining(60))
        assertEquals("5:00", TimerEngine.formatRemaining(300))
        assertEquals("1:00:00", TimerEngine.formatRemaining(3600))
        assertEquals("1:01:01", TimerEngine.formatRemaining(3661))
        assertEquals("0:00", TimerEngine.formatRemaining(0))
    }

    @Test
    fun labelsMatchTheDesktopShapes() {
        val engine = TimerEngine(listOf(oneShot(5), repeating(10)), t0)
        assertEquals("tea - 5 min (stopped)", engine.itemLabel(oneShot(5), t0))
        engine.toggle("one", t0)
        assertEquals("tea - 5 min (running, 5:00 left)", engine.itemLabel(oneShot(5), t0))
        assertEquals(
            "stretch - every 10 min, repeating (running, 10:00 until repeat)",
            engine.itemLabel(repeating(10), t0),
        )
    }

    @Test
    fun alarmLabelMatchesTheDesktopShape() {
        val alarm = AlarmDef(id = "a", title = "wake", hour = 7, minute = 5, enabled = true)
        assertEquals("wake - 07:05 (on)", alarm.label)
        assertEquals("wake - 07:05 (off)", alarm.copy(enabled = false).label)
    }
}
