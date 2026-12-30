package com.cuepoint

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

// The pause is sent rttEstimate / 2 = 200 ms before "to" (the initial estimate is 400 ms).
@OptIn(ExperimentalCoroutinesApi::class)
class LoopControllerTest {

    private class Setup(scope: TestScope) : LoopController.Listener {
        val now = { scope.testScheduler.currentTime }
        val spotify = FakeSpotify(now)
        val events = mutableListOf<String>()
        val loop = LoopController(spotify, now, scope.backgroundScope, this)
        var onSync: (ApiResult<PlaybackState?>) -> Unit = {}

        fun arm(fromMs: Long, toMs: Long, positionMs: Long) {
            spotify.setPlayer(true, positionMs)
            loop.arm(fromMs, toMs, PlaybackState(true, positionMs, 200_000, "song", "song", "phone", now()))
        }

        override suspend fun onSynced(result: ApiResult<PlaybackState?>) = onSync(result)
        override fun onFired(fromMs: Long, atElapsedMs: Long) { events += "fired" }
        override fun onFireFailed(result: ApiResult<*>, message: String) { events += message }
    }

    @Test
    fun `resyncs on the way, then pauses at to and seeks back`() = runTest {
        val s = Setup(this)
        s.arm(1_000, 20_000, positionMs = 0)
        advanceTimeBy(30_000)
        assertEquals(
            listOf("get@5000", "get@10000", "get@15000", "get@17500", "pause@19800", "seek(1000)@19800"),
            s.spotify.calls
        )
        assertEquals(listOf("fired"), s.events)
        assertFalse(s.loop.isArmed)
    }

    @Test
    fun `a slow pre-target GET does not delay the pause`() = runTest {
        val s = Setup(this)
        s.spotify.getLatencyMs = 5_000
        s.arm(0, 6_000, positionMs = 0)
        advanceTimeBy(30_000)
        assertEquals(listOf("get@3500", "pause@5800", "seek(0)@5800"), s.spotify.calls)
        assertEquals(listOf("fired"), s.events)
    }

    @Test
    fun `a disarm during a resync stops the loop`() = runTest {
        val s = Setup(this)
        s.onSync = { s.loop.disarm() }
        s.arm(0, 6_000, positionMs = 0)
        advanceTimeBy(30_000)
        assertEquals(listOf("get@3500"), s.spotify.calls)
        assertEquals(emptyList<String>(), s.events)
    }

    @Test
    fun `a failed pause is reported and nothing is seeked`() = runTest {
        val s = Setup(this)
        s.spotify.pauseResult = ApiResult.Network
        s.arm(0, 2_000, positionMs = 0)
        advanceTimeBy(10_000)
        assertEquals(listOf("pause@1800"), s.spotify.calls)
        assertEquals(listOf("Could not pause"), s.events)
    }
}
