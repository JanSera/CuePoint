package com.cuepoint

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable

/**
 * Shows one real screen with sample data and a frozen clock, for screenshots without a Spotify login:
 * `adb shell am start -S -n com.cuepoint/.UiPreviewActivity --es screen ready`
 * (-S restarts the app; without it Android may just bring the previous screen to the front)
 *
 * Lives in src/debug so release builds don't contain it. The buttons do nothing.
 */
class UiPreviewActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val screen = intent.getStringExtra("screen") ?: "playing"

        val playing = CuePointUiState(
            fromMs = 42_000,
            toMs = 78_000,
            isPlaying = true,
            playback = PlaybackState(true, 67_000, 192_000, "sample", "Sample song", "Phone", 0L),
            authState = AuthState.LoggedIn,
            loopArmed = true
        )
        fun pausedAt(ms: Long) = playing.copy(
            isPlaying = false, loopArmed = false, playback = playing.playback?.copy(isPlaying = false, progressMs = ms)
        )

        setContent {
            LensTheme {
                when (screen) {
                    "playing" -> Control(playing)
                    "playing_unarmed" -> Control(playing.copy(toMs = null, loopArmed = false))
                    "paused_mid" -> Control(pausedAt(67_000))
                    "ready" -> Control(pausedAt(42_000))
                    "no_playback" -> Control(CuePointUiState())
                    "loading" -> Control(playing.copy(isLoading = true))
                    "error" -> Control(playing.copy(errorMessage = "Open Spotify on a device"))
                    "new_song" -> Control(playing, songName = "Sample song")
                    "set_start" -> Segment(playing)
                    "set_end_unset" -> Segment(
                        playing.copy(toMs = null, loopArmed = false, selectedField = SegmentField.To)
                    )
                    "set_error" -> Segment(
                        playing.copy(selectedField = SegmentField.To, errorMessage = "End must be after start")
                    )
                    "account" -> Account(playing, confirming = false)
                    "account_confirm" -> Account(playing, confirming = true)
                    "login" -> LoginScreen(onLogin = {}, errorMessage = null)
                    "login_error" -> LoginScreen(onLogin = {}, errorMessage = "No paired phone found")
                    else -> error("Unknown screen: $screen")
                }
            }
        }
    }
}

// Same layers as MainPager (dial below, page on top), without the pager. The position is the
// snapshot's own, so no clock runs.

@Composable
private fun Control(state: CuePointUiState, songName: String? = null) {
    val position = { state.playback?.progressMs }
    Dial(state, position, page = 0)
    ControlScreen(state, songName, position, onPlayPause = {}, onReset = {})
}

@Composable
private fun Segment(state: CuePointUiState) {
    Dial(state, { state.playback?.progressMs }, page = 1)
    SegmentScreen(state, isCurrent = true, onSelect = {}, onNudge = {}, onMark = {}, onClearEnd = {})
}

@Composable
private fun Account(state: CuePointUiState, confirming: Boolean) {
    Dial(state, { state.playback?.progressMs }, page = 2)
    AccountScreen(confirming, onConfirmingChange = {}, onLogout = {})
}
