package com.cuepoint

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val now = { dispatcher.scheduler.currentTime }
    private val spotify = FakeSpotify(now)
    private val haptics = FakeHaptics()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    /** Logged in, in the foreground and synced once. */
    private fun TestScope.startedVm(store: SegmentStore): MainViewModel {
        val vm = MainViewModel(spotify, NoAuth, store, haptics, now)
        vm.onResume()
        runCurrent()
        return vm
    }

    private fun TestScope.sync(vm: MainViewModel) {
        vm.syncPlayback()
        runCurrent()
    }

    // --- MARK while something without a track id plays ---

    @Test
    fun `MARK during an ad does not touch the previous song's segment`() = runTest(dispatcher) {
        val stored = Segment("song", 10_000, 20_000)
        val store = FakeSegmentStore(stored)
        spotify.setPlayer(true, 30_000)
        val vm = startedVm(store)

        spotify.trackId = null
        spotify.setPlayer(true, 5_000)
        advanceTimeBy(1_000)
        sync(vm)
        vm.mark(SegmentField.From)
        runCurrent()
        assertEquals(stored, store.saved["song"])

        // The song comes back: its own segment shows again, not the one marked in the ad.
        spotify.trackId = "song"
        advanceTimeBy(1_000)
        sync(vm)
        assertEquals(10_000L, vm.uiState.value.fromMs)
        assertEquals(20_000L, vm.uiState.value.toMs)
    }

    // --- Play ---

    @Test
    fun `a 2 s segment loops although Spotify still reports paused after Play`() = runTest(dispatcher) {
        spotify.setPlayer(false, 10_000)
        val vm = startedVm(FakeSegmentStore(Segment("song", 10_000, 12_000)))

        spotify.reportsPausedUntilMs = 1_000
        vm.togglePlayPause()
        runCurrent()
        assertTrue(vm.uiState.value.loopArmed)
        assertFalse(vm.uiState.value.isLoading)   // the buttons work again at once

        advanceTimeBy(5_000)
        assertEquals(1, haptics.fired)
        assertFalse(spotify.isPlaying)
        assertEquals(10_000L, spotify.positionMs)
    }

    @Test
    fun `a slow GET that still says paused after Play does not stop the loop`() = runTest(dispatcher) {
        spotify.setPlayer(false, 10_000)
        val vm = startedVm(FakeSegmentStore(Segment("song", 10_000, 40_000)))

        spotify.getLatencyMs = 1_200
        spotify.reportsPausedUntilMs = 1_400
        vm.togglePlayPause()
        advanceTimeBy(4_000)
        assertTrue(vm.uiState.value.isPlaying)
        assertTrue(vm.uiState.value.loopArmed)
        assertFalse(150L in haptics.buzzes)
    }

    @Test
    fun `a pause on the phone right after Play is still noticed`() = runTest(dispatcher) {
        spotify.setPlayer(false, 10_000)
        val vm = startedVm(FakeSegmentStore(Segment("song", 10_000, 40_000)))

        vm.togglePlayPause()
        advanceTimeBy(300)
        spotify.setPlayer(false, 10_300)
        advanceTimeBy(3_000)
        assertFalse(vm.uiState.value.isPlaying)
        assertFalse(vm.uiState.value.loopArmed)
        assertTrue(150L in haptics.buzzes)
    }

    @Test
    fun `Pause right after Play cancels the resync`() = runTest(dispatcher) {
        spotify.setPlayer(false, 10_000)
        val vm = startedVm(FakeSegmentStore(Segment("song", 10_000, 40_000)))
        val getsBefore = spotify.calls.count { it.startsWith("get") }

        vm.togglePlayPause()
        advanceTimeBy(300)
        vm.togglePlayPause()
        advanceTimeBy(3_000)
        assertFalse(vm.uiState.value.isPlaying)
        assertFalse(vm.uiState.value.loopArmed)
        assertEquals(getsBefore, spotify.calls.count { it.startsWith("get") })
    }

    // --- Failures ---

    @Test
    fun `a failed auto-stop buzzes`() = runTest(dispatcher) {
        spotify.setPlayer(true, 10_000)
        val vm = startedVm(FakeSegmentStore(Segment("song", 10_000, 12_000)))
        assertTrue(vm.uiState.value.loopArmed)

        spotify.pauseResult = ApiResult.Network
        spotify.getLatencyMs = 400
        advanceTimeBy(1_900)
        assertEquals("No connection", vm.uiState.value.errorMessage)
        assertTrue(150L in haptics.buzzes)
    }

    @Test
    fun `Reset shows paused when the pause worked but the seek failed`() = runTest(dispatcher) {
        spotify.setPlayer(true, 15_000)
        val vm = startedVm(FakeSegmentStore(Segment("song", 10_000, 40_000)))

        spotify.seekResult = ApiResult.Other(500)
        vm.resetToTime()
        runCurrent()
        assertFalse(spotify.isPlaying)
        assertFalse(vm.uiState.value.isPlaying)
        assertFalse(vm.uiState.value.loopArmed)
        assertEquals("Seek failed", vm.uiState.value.errorMessage)
    }
}
