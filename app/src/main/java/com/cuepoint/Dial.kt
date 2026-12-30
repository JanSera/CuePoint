package com.cuepoint

// The maths behind the ring of ticks around the bezel. No Android types, so plain unit tests cover it.

/** 54 ticks, 6 degrees apart. The missing 36 degrees at 6 o'clock are the room for the page dots. */
const val TICK_COUNT = 54

enum class TickState { Idle, Segment, Played, Position }

/** Degrees clockwise from 12 o'clock. Tick 0 is just left of the bottom gap, the last one just right of it. */
fun tickAngle(index: Int): Float = 180f + 18f + 3f + index * 6f

/** The tick that stands for [ms]. Only valid for a known duration (> 0). */
fun tickIndex(ms: Long, durationMs: Long): Int =
    (ms * TICK_COUNT / durationMs).coerceIn(0L, TICK_COUNT - 1L).toInt()

/** The state of every tick. The whole ring is the song, so an unknown duration (0) lights nothing. */
fun dialTicks(fromMs: Long, toMs: Long?, positionMs: Long?, durationMs: Long): List<TickState> {
    if (durationMs <= 0) return List(TICK_COUNT) { TickState.Idle }

    val first = tickIndex(fromMs, durationMs)
    // "to" itself is not part of the segment: -1 keeps a "to" on a tick border from lighting the next tick.
    // Without a "to", or with a very short segment, the start tick alone is lit.
    val last = if (toMs == null) first else tickIndex(toMs - 1, durationMs).coerceAtLeast(first)
    val position = positionMs?.let { tickIndex(it, durationMs) }
    // Outside the segment nothing counts as played.
    val inSegment = positionMs != null && toMs != null && positionMs in fromMs..toMs

    return List(TICK_COUNT) { i ->
        when {
            i == position -> TickState.Position
            i !in first..last -> TickState.Idle
            inSegment && i < position!! -> TickState.Played
            else -> TickState.Segment
        }
    }
}
