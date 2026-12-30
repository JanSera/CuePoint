package com.cuepoint

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    // Application context everywhere: the ViewModel outlives the Activity (rotation), so it
    // must never hold a reference to it. The factory only runs when no VM exists yet.
    // C# analogue: resolving a scoped service from the container.
    private val viewModel: MainViewModel by viewModels {
        MainViewModel.factory(
            SpotifyApi(applicationContext.dataStore),
            SpotifyAuth(applicationContext),
            DataStoreSegmentStore(applicationContext),
            VibratorHaptics(applicationContext)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Cold start: if the process was killed during login, Android relaunches us with the
        // callback Uri in the launch intent and onNewIntent is never called. Only on a fresh
        // launch: after a rotation/restore the same intent is still attached and the callback
        // was already handled.
        if (savedInstanceState == null) handleAuthIntent(intent)

        setContent {
            CuePointApp(viewModel)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleAuthIntent(intent)
    }

    // The Activity only forwards the Uri; the ViewModel does the work.
    private fun handleAuthIntent(intent: Intent) {
        val uri = intent.data ?: return
        // Recents relaunch re-delivers the old callback Uri; it was already handled.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (uri.scheme == "cuepoint" && uri.host == "callback") {
            viewModel.handleAuthCallback(uri)
        }
    }
}

@Composable
fun CuePointApp(vm: MainViewModel) {
    val uiState by vm.uiState.collectAsState()

    // Re-read the real player state whenever the app comes back to the foreground. Lives here
    // (not in MainPager) so it is registered before login finishes; the VM ignores it unless logged in.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }
    // No foreground service in v1, so the loop cannot be trusted once the app is hidden: disarm loudly.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.onStop() }

    // Foreground resync every ~10 s while RESUMED and logged in, so a song change on the phone is
    // noticed (it loads that song's segment) before MARK/Reset act on a stale track.
    // Paused while the auto-stop loop is armed: the loop makes its own GETs (every ~5 s, see
    // LoopController), and two pollers would overlap. Restarts (with a fresh 10 s wait) on disarm.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(uiState.authState, uiState.loopArmed, lifecycleOwner) {
        if (uiState.authState == AuthState.LoggedIn && !uiState.loopArmed) {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(10_000)   // ON_RESUME already synced once, so wait first
                    vm.syncPlayback(silent = true)
                }
            }
        }
    }

    LensTheme {
        when (uiState.authState) {
            // Blank spinner instead of the login screen until the stored-token check finishes.
            AuthState.Unknown -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingRing(Modifier.size(32.dp))
            }
            AuthState.LoggedOut -> LoginScreen(onLogin = vm::login, errorMessage = uiState.loginError)
            AuthState.LoggedIn -> MainPager(vm, uiState)
        }
    }
}

@Composable
fun MainPager(vm: MainViewModel, uiState: CuePointUiState) {
    val pagerState = rememberPagerState(pageCount = { PAGE_COUNT })
    val coroutineScope = rememberCoroutineScope()

    // Page 0 = Control (default, used almost all the time), page 1 = Segment, page 2 = Account.
    // Back on the others returns to Control; on Control the handler is disabled, so Back exits.
    BackHandler(enabled = pagerState.currentPage != 0) {
        coroutineScope.launch { pagerState.animateScrollToPage(0) }
    }

    // Screen stays on while the loop is armed (a dimmed screen could suspend the app and stop it) or
    // while playing (Reset+Play without a "to" must not drop to the watch face mid-rehearsal), on any page.
    // Otherwise the normal timeout applies.
    val window = LocalActivity.current?.window
    DisposableEffect(uiState.loopArmed || uiState.isPlaying) {
        if (uiState.loopArmed || uiState.isPlaying)
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val position = rememberPosition(uiState.playback)

    // A new song shows its name for 3 s. Kept here, not in ControlScreen: the pager drops that page
    // while another one is open, and coming back would show the name again.
    val trackId = uiState.playback?.trackId
    var songName by remember { mutableStateOf<String?>(null) }
    val errorMessage by rememberUpdatedState(uiState.errorMessage)
    LaunchedEffect(trackId) {
        songName = uiState.playback?.trackName.takeIf { trackId != null }
        snapshotFlow { errorMessage }.first { it == null }   // an error covers the name: count the 3 s from when it is gone
        delay(3_000)
        songName = null
    }

    // Leaving the Account page takes back an unanswered "Log out?".
    var confirmingLogout by remember { mutableStateOf(false) }
    LaunchedEffect(pagerState.currentPage) { confirmingLogout = false }

    // One dial behind all pages: it stays still while the pages slide over it.
    Dial(uiState, position, page = pagerState.currentPage)

    // rotaryScrollableBehavior = null: by default Wear's pager grabs the crown/bezel to flip pages,
    // which would fight the Segment page's own rotary handling (and steal focus). Pages are
    // changed by swiping only.
    HorizontalPager(state = pagerState, rotaryScrollableBehavior = null) { page ->
        when (page) {
            0 -> ControlScreen(
                uiState = uiState,
                songName = songName,
                position = position,
                onPlayPause = vm::togglePlayPause,
                onReset = vm::resetToTime
            )
            1 -> SegmentScreen(
                uiState = uiState,
                // Only once the scroll has stopped: taking focus while Back scrolls past this page would stop it here.
                isCurrent = pagerState.currentPage == 1 && !pagerState.isScrollInProgress,
                onSelect = vm::selectField,
                onNudge = vm::nudge,
                onMark = { vm.mark(uiState.selectedField) },
                onClearEnd = vm::clearTo
            )
            2 -> AccountScreen(
                confirming = confirmingLogout,
                onConfirmingChange = { confirmingLogout = it },
                onLogout = vm::logout
            )
        }
    }
}

// Live position: tick a local clock while playing and extrapolate from the last snapshot.
// No network calls. The effect restarts whenever the snapshot changes (sync, play/pause, reset),
// and the loop ends by itself when paused.
// Returns a function, not a value: only the code that calls it depends on the clock, so a tick does
// not recompose the pager.
@Composable
private fun rememberPosition(playback: PlaybackState?): () -> Long? {
    val nowMs = remember(playback) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    // repeatOnLifecycle(RESUMED): no ticking (and no recomposition) while the activity is stopped.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(playback, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            nowMs.longValue = SystemClock.elapsedRealtime()
            while (playback?.isPlaying == true) {
                delay(250)
                nowMs.longValue = SystemClock.elapsedRealtime()
            }
        }
    }
    return remember(playback) { { playback?.positionAt(nowMs.longValue) } }
}
