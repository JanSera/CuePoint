package com.cuepoint

import android.net.Uri
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A Spotify player running on virtual time. [calls] records "name@sentAt". */
class FakeSpotify(private val now: () -> Long) : SpotifyClient {
    val calls = mutableListOf<String>()

    var trackId: String? = "song"
    var durationMs = 200_000L
    var isPlaying = false
        private set
    private var baseMs = 0L
    private var baseAtMs = 0L
    val positionMs: Long get() = if (isPlaying) baseMs + now() - baseAtMs else baseMs

    var getLatencyMs = 0L
    var playResult: ApiResult<Unit> = ApiResult.Ok(Unit)
    var pauseResult: ApiResult<Unit> = ApiResult.Ok(Unit)
    var seekResult: ApiResult<Unit> = ApiResult.Ok(Unit)

    /** Until then GETs still say "paused", as Spotify often does for a moment after a play. */
    var reportsPausedUntilMs = 0L

    fun setPlayer(playing: Boolean, positionMs: Long) {
        isPlaying = playing
        baseMs = positionMs
        baseAtMs = now()
    }

    override suspend fun play(): ApiResult<Unit> {
        calls += "play@${now()}"
        if (playResult is ApiResult.Ok) setPlayer(true, positionMs)
        return playResult
    }

    override suspend fun pause(): ApiResult<Unit> {
        calls += "pause@${now()}"
        if (pauseResult is ApiResult.Ok) setPlayer(false, positionMs)
        return pauseResult
    }

    override suspend fun seek(positionMs: Long): ApiResult<Unit> {
        calls += "seek($positionMs)@${now()}"
        if (seekResult is ApiResult.Ok) setPlayer(isPlaying, positionMs)
        return seekResult
    }

    override suspend fun getPlaybackState(): ApiResult<PlaybackState?> {
        calls += "get@${now()}"
        // Like the real client: the blocking HTTP call ignores cancellation until it has finished.
        val state = withContext(NonCancellable) {
            delay(getLatencyMs / 2)
            val playing = isPlaying && now() >= reportsPausedUntilMs
            val sample = PlaybackState(playing, positionMs, durationMs, trackId, trackId, "phone", now())
            delay(getLatencyMs / 2)
            sample
        }
        currentCoroutineContext().ensureActive()
        return ApiResult.Ok(state)
    }

    override suspend fun isLoggedIn() = true
    override suspend fun clearTokens() = Unit
    override suspend fun saveToken(token: String) = Unit
    override suspend fun saveRefreshToken(token: String) = Unit
}

class FakeSegmentStore(vararg segments: Segment) : SegmentStore {
    val saved = segments.associateBy { it.trackId }.toMutableMap()
    override suspend fun load(trackId: String) = saved[trackId]
    override suspend fun save(segment: Segment) { saved[segment.trackId] = segment }
}

class FakeHaptics : Haptics {
    val buzzes = mutableListOf<Long>()
    var fired = 0
    override fun buzz(durationMs: Long) { buzzes += durationMs }
    override fun threePulses() { fired++ }
}

object NoAuth : AuthClient {
    override suspend fun openAuthInBrowser() = false
    override suspend fun handleCallback(callbackUri: Uri) = SpotifyAuth.AuthResult.Failed
}
