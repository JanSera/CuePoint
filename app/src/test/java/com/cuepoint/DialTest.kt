package com.cuepoint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DialTest {

    // One tick = 1 s, so tick numbers read as seconds.
    private val duration = TICK_COUNT * 1_000L

    private fun List<TickState>.indicesOf(state: TickState) = indices.filter { this[it] == state }

    @Test
    fun `ticks leave a 36 degree gap centred at 6 o'clock`() {
        // Each tick owns 3 degrees on both sides.
        assertEquals(198f, tickAngle(0) - 3f)
        assertEquals(360f + 162f, tickAngle(TICK_COUNT - 1) + 3f)
    }

    @Test
    fun `start and end of the song are the first and last tick`() {
        assertEquals(0, tickIndex(0, duration))
        assertEquals(TICK_COUNT - 1, tickIndex(duration, duration))
    }

    @Test
    fun `an unknown duration lights nothing`() {
        assertTrue(dialTicks(10_000, 20_000, 15_000, 0).all { it == TickState.Idle })
    }

    @Test
    fun `position inside the segment splits it into played and remaining`() {
        val ticks = dialTicks(10_000, 15_000, 12_500, duration)
        assertEquals(listOf(10, 11), ticks.indicesOf(TickState.Played))
        assertEquals(listOf(12), ticks.indicesOf(TickState.Position))
        assertEquals(listOf(13, 14), ticks.indicesOf(TickState.Segment))
    }

    @Test
    fun `position outside the segment shows, and nothing counts as played`() {
        for (positionMs in listOf(5_000L, 30_000L)) {
            val ticks = dialTicks(10_000, 15_000, positionMs, duration)
            assertEquals(listOf((positionMs / 1_000).toInt()), ticks.indicesOf(TickState.Position))
            assertEquals((10..14).toList(), ticks.indicesOf(TickState.Segment))
            assertTrue(ticks.indicesOf(TickState.Played).isEmpty())
        }
    }

    @Test
    fun `without an end only the start tick is lit`() {
        val ticks = dialTicks(10_000, null, 30_000, duration)
        assertEquals(listOf(10), ticks.indicesOf(TickState.Segment))
        assertTrue(ticks.indicesOf(TickState.Played).isEmpty())
    }

    @Test
    fun `a segment shorter than one tick still lights one`() {
        // An hour long: one tick is over a minute.
        val ticks = dialTicks(600_000, 602_000, null, 3_600_000)
        assertEquals(1, ticks.indicesOf(TickState.Segment).size)
    }
}
