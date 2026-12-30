package com.cuepoint

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import kotlin.math.abs

// The screens. They only get state and callbacks, never the ViewModel, so the debug preview can show
// them with sample data. Sizes are for a 192 dp circle (see LensTheme).

// Paused this close to "from" counts as standing at the start.
private const val READY_TOLERANCE_MS = 500L

/**
 * Page 0. [position] is the live position; it is read only in [LiveTime], so the 250 ms clock does not
 * recompose this screen. [songName] is set for a few seconds after a song change.
 */
@Composable
fun ControlScreen(
    uiState: CuePointUiState,
    songName: String?,
    position: () -> Long?,
    onPlayPause: () -> Unit,
    onReset: () -> Unit
) {
    val playback = uiState.playback
    // Paused at the start: Reset has nothing to do, so the lens grows into one Play button.
    val ready = playback != null && !uiState.isPlaying &&
        abs(playback.progressMs - uiState.fromMs) <= READY_TOLERANCE_MS
    // Lime = the song will stop at "to" (or will after Play).
    val toMs = uiState.toMs
    // The paused case mirrors the arming rule in MainViewModel.evaluateLoop.
    val autoStop = uiState.loopArmed || (!uiState.isPlaying && toMs != null && playback?.trackId != null &&
        playback.progressMs >= uiState.fromMs - PRE_ROLL_MS && playback.progressMs < toMs)

    val lensSize by animateDpAsState(if (ready) 128.dp else 107.dp, tween(250), label = "lensSize")
    val lensTop by animateDpAsState(if (ready) 32.dp else 21.dp, tween(250), label = "lensTop")

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        SurfaceButton(
            onClick = guardTaps(ready, onPlayPause),
            look = Modifier.lens(if (autoStop) Lime else NeutralGlow),
            modifier = Modifier.padding(top = lensTop).size(lensSize),
            enabled = !uiState.isLoading
        ) {
            val icon: @Composable (Dp) -> Unit = { size ->
                Icon(
                    imageVector = if (uiState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (uiState.isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(size),
                    tint = if (autoStop) Lime else Color.White
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (ready) icon(48.dp)
                val error = uiState.errorMessage
                when {
                    error != null -> MessageText(error, WarmError, width = 80.dp)
                    songName != null -> MessageText(songName, Color.White, width = 80.dp)
                    else -> LiveTime(position, if (ready) 23.dp else 38.dp)
                }
                if (!ready) icon(24.dp)
            }
            if (uiState.isLoading) LoadingRing(Modifier.matchParentSize())
        }

        if (!ready) {
            SurfaceButton(
                onClick = guardTaps(ready, onReset),
                look = Modifier.padding(vertical = 3.dp).glass(),
                modifier = Modifier.padding(top = 128.dp).size(85.dp, 48.dp),
                enabled = !uiState.isLoading
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // TalkBack reads the icon and the time together: "Reset to 0:42".
                    Icon(Icons.Rounded.Replay, "Reset to", Modifier.size(18.dp), tint = Color.White)
                    Spacer(Modifier.width(4.dp))
                    TimeDigits(formatMs(uiState.fromMs), 15.dp)
                }
            }
        }
    }
}

// Its own composable, and derivedStateOf: only this text recomposes, and only when the second changes.
@Composable
private fun LiveTime(position: () -> Long?, size: Dp) {
    val text by remember(position) { derivedStateOf { position()?.let(::formatMs) ?: "-:--" } }
    TimeDigits(text, size)
}

@Composable
fun LoadingRing(modifier: Modifier) =
    CircularProgressIndicator(modifier, indicatorColor = Color.White, trackColor = Color.Transparent, strokeWidth = 2.dp)

// Rotary pixels that count as one detent. Wear reports scroll in pixels, and a detent's size varies
// by watch, so this is a tuning constant: raise it if one click skips seconds, lower it if clicks are lost.
private const val ROTARY_PX_PER_STEP = 40f

/** Page 1. Start/End picks the field that the crown/bezel, minus/plus and Mark act on. */
@Composable
fun SegmentScreen(
    uiState: CuePointUiState,
    isCurrent: Boolean,
    onSelect: (SegmentField) -> Unit,
    onNudge: (Long) -> Unit,
    onMark: () -> Unit,
    onClearEnd: () -> Unit
) {
    val view = LocalView.current
    val focusRequester = remember { FocusRequester() }

    // Rotary events only reach the focused node, and the pager does not hand focus to the page that
    // scrolls in. So ask for it whenever this page becomes current (and after a selection change,
    // in case a tap on a pill moved focus away). runCatching: the node may not be attached yet.
    LaunchedEffect(isCurrent, uiState.selectedField) {
        if (isCurrent) runCatching { focusRequester.requestFocus() }
    }

    var rotaryAcc by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onRotaryScrollEvent { event ->
                // Clockwise = positive pixels = later in the song. One detent = +-1 s on the selected field.
                rotaryAcc += event.verticalScrollPixels
                while (abs(rotaryAcc) >= ROTARY_PX_PER_STEP) {
                    val dir = if (rotaryAcc > 0) 1 else -1
                    rotaryAcc -= dir * ROTARY_PX_PER_STEP
                    onNudge(dir * 1_000L)
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                true
            }
            .focusRequester(focusRequester)
            .focusable(),
        contentAlignment = Alignment.TopCenter
    ) {
        val startSelected = uiState.selectedField == SegmentField.From
        val start = formatMs(uiState.fromMs)
        val end = uiState.toMs?.let(::formatMs)

        Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FieldPill("Start", start, startSelected, onSelect = { onSelect(SegmentField.From) }, onClear = null)
            FieldPill("End", end ?: "not set", !startSelected, onSelect = { onSelect(SegmentField.To) }, onClear = onClearEnd)
        }

        Box(Modifier.padding(top = 70.dp).size(158.dp, 48.dp), contentAlignment = Alignment.Center) {
            val error = uiState.errorMessage
            // Wider than the gap between the touch areas, but not wider than the gap between the visible circles.
            if (error != null) MessageText(error, WarmError, width = 68.dp)
            else TimeDigits(if (startSelected) start else end ?: "—", 28.dp)

            val round = Modifier.padding(4.5.dp).glass()
            SurfaceButton({ onNudge(-1_000L) }, round, Modifier.align(Alignment.CenterStart).size(48.dp)) {
                Icon(Icons.Rounded.Remove, "Back 1 second", Modifier.size(22.dp), tint = Color.White)
            }
            SurfaceButton({ onNudge(1_000L) }, round, Modifier.align(Alignment.CenterEnd).size(48.dp)) {
                Icon(Icons.Rounded.Add, "Forward 1 second", Modifier.size(22.dp), tint = Color.White)
            }
        }

        SurfaceButton(
            onClick = onMark,
            look = Modifier.padding(vertical = 1.5.dp).lens(Lime),
            modifier = Modifier.padding(top = 122.dp).size(91.dp, 48.dp)
        ) { Text("Mark", fontSize = 16.sp) }
    }
}

// Tap selects; long-press clears when [onClear] is given. The value is on screen only for the
// selected field, so TalkBack gets it as the state of each pill.
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FieldPill(label: String, value: String, selected: Boolean, onSelect: () -> Unit, onClear: (() -> Unit)?) {
    Box(
        modifier = Modifier
            .size(52.dp, 48.dp)
            .clip(CircleShape)
            .semantics {
                this.selected = selected
                stateDescription = value
            }
            .combinedClickable(
                role = Role.Tab,
                onClickLabel = "Select",
                onLongClickLabel = if (onClear != null) "Clear end" else null,
                onClick = onSelect,
                onLongClick = onClear
            )
            .padding(vertical = 5.dp)
            .then(if (selected) Modifier.background(Lime, CircleShape) else Modifier.glass()),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 13.sp, color = if (selected) OnLime else Color.White)
    }
}

/** Page 2. Log out asks first; the caller holds [confirming] so it can reset it when the page is left. */
@Composable
fun AccountScreen(confirming: Boolean, onConfirmingChange: (Boolean) -> Unit, onLogout: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
    ) {
        if (confirming) {
            Text("Log out?", fontSize = 18.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassPill("Yes", 60.dp, guardTaps(confirming, onLogout))
                GlassPill("No", 60.dp) { onConfirmingChange(false) }
            }
        } else {
            GlassPill("Log out", 104.dp) { onConfirmingChange(true) }
        }
    }
}

@Composable
private fun GlassPill(label: String, width: Dp, onClick: () -> Unit) =
    SurfaceButton(onClick, Modifier.glass(), Modifier.size(width, 48.dp)) { Text(label, fontSize = 15.sp) }

@Composable
fun LoginScreen(onLogin: () -> Unit, errorMessage: String?) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
    ) {
        Text("CuePoint", fontSize = 17.sp)
        SurfaceButton(onLogin, Modifier.lens(Lime), Modifier.size(96.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Log in", fontSize = 20.sp)
                Text("with Spotify", fontSize = 11.sp, color = Color(0xFFC9CED8))
            }
        }
        // Fixed height, so an error does not push the button up.
        Box(Modifier.height(32.dp), contentAlignment = Alignment.TopCenter) {
            errorMessage?.let { MessageText(it, WarmError, width = 110.dp, maxLines = 2) }
        }
    }
}
