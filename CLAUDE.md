# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Product Purpose

CuePoint is a Wear OS app for **dance instructors** who rehearse choreography to specific segments of a song. The core workflow:

1. User sets a **"from" time** (start position) by pressing **MARK** while the song plays (nudge with crown/bezel or ± by 1 s)
2. User optionally sets a **"to" time** (end position) the same way; segments are remembered per track
3. **Reset button** seeks Spotify playback back to the "from" time instantly
4. When a "to" time is set and the song is playing, the app is **armed**: at "to" it pauses and seeks back to "from" (3-pulse haptic). Next Play replays the segment. Needs the app in the foreground with the screen on (see Key Constraints)
5. User can also **start/resume playback** directly from the watch

The watch is strapped to an instructor's wrist during a dance session — UI must be glanceable, one-tap operable, and work well on a round display.

## Build & Run

```bash
# Build debug APK
./gradlew assembleDebug

# Install to connected Wear OS device/emulator
./gradlew installDebug

# Build and run
./gradlew :app:installDebug

# Log in on an emulator (no paired phone): installs tokens via the debug-only DebugTokenReceiver (src/debug)
# powershell -ExecutionPolicy Bypass -File tools\Get-SpotifyToken.ps1   (see README "Log in on an emulator")

# Unit tests (JVM, virtual time, no device needed)
./gradlew testDebugUnitTest

# Lint
./gradlew lint
```

Unit tests live in `app/src/test`: `LoopController`, `MainViewModel` and the token refresh in `SpotifyApi`, and the dial maths, using the fakes in `Fakes.kt`. `SpotifyAuth` and the UI have none.

To test Spotify API calls without going through OAuth, paste a temporary token from `https://developer.spotify.com/console/put-seek/` into `TEST_TOKEN` in `SpotifyApi.kt`.

## Architecture

Single Activity, MVVM (one ViewModel exposing a `StateFlow<CuePointUiState>`), Compose for Wear OS:

| File | Role |
|------|------|
| `MainActivity.kt` | Activity (forwards the OAuth callback Uri to the ViewModel, in `onCreate` on cold start and in `onNewIntent`), `CuePointApp` (spinner while auth is `Unknown`, then login or `MainPager`; syncs on `ON_RESUME`, disarms on `ON_STOP`; the 10 s silent resync runs only while the loop is not armed) and `MainPager`: Wear `HorizontalPager` with Control (0), Segment (1) and Account (2), rotary handling switched off so the Segment page owns the crown/bezel, Back returns to Control, `FLAG_KEEP_SCREEN_ON` while armed or playing, the 250 ms position clock and the 3 s song name after a song change |
| `LensScreens.kt` | The stateless screens (state + callbacks, never the ViewModel). `ControlScreen`: a lens that is the Play/Pause button, with a Reset pill below; paused at "from" it grows into one Play button. Lime = auto-stop will work, grey = it will not. Errors and the song name replace the time. `SegmentScreen`: Start/End pills select the field, long-press End clears it, crown/bezel and minus/plus change it by 1 s, Mark. `AccountScreen`: Log out with a confirm step. `LoginScreen` |
| `LensTheme.kt` | The look: colours, `lens()` and `glass()` (gradients only, real blur needs API 31), `Dial`, text helpers, `guardTaps` (a double tap must not hit the button that replaced the first one). `LensTheme` scales the density, so all sizes are written for a 192 dp circle |
| `Dial.kt` | Pure maths of the dial: 54 ticks for the whole song, with a gap at 6 o'clock for the page dots |
| `MainViewModel.kt` | UI state incl. `AuthState` (`Unknown`/`LoggedIn`/`LoggedOut`), the current segment (`fromMs`, `toMs?`, `selectedField`), login/logout and OAuth callback handling, `syncPlayback()` (resume, cold start, after login; loads the track's segment when the track id changes), play/pause/reset actions (re-anchor the local playback snapshot after success; Play also resyncs in the background about 0.6 s later, and a "paused" answer sampled within 1.5 s of our own Play is ignored), `mark()`/`nudge()`/`clearTo()` with auto-save, mapping each non-Ok `ApiResult` to one error line, error display, haptics, and the arming rules (`evaluateLoop()`: logged in, "to" set, loaded song playing, position in [from - 2 s, to); loud disarm with haptic + status for other song / external pause / position jump / app stopped, quiet for user pause, reset, edits) plus the fire handling (re-anchor paused at "from", 3-pulse haptic) |
| `SegmentStore.kt` | `Segment(trackId, fromMs, toMs?)`, the `SegmentStore` interface (fakeable) and `DataStoreSegmentStore` (one entry per track in the shared DataStore: `segment_<trackId>` = `"fromMs,toMs"`), plus the validation rules: `to >= from + 2 s`, both clamped to `[0, duration]`; moving "from" so "to" no longer fits clears "to", a too-close "to" is rejected |
| `LoopController.kt` | The auto-stop timer, plain Kotlin (client, clock `() -> Long`, scope and a listener are constructor parameters, so it runs on virtual time in tests). While armed: remaining > 7 s → delay 5 s + GET; > 3 s → delay until 2.5 s before "to" + GET; else delay `remaining - rttEstimate/2`, `pause()`, `seek(from)`, report fired. A GET that is not back by then is dropped and the loop fires on the anchor it has. `rttEstimate` is a moving average of PUT round trips (starts at 400 ms). The ViewModel decides arming; the controller only decides when to fire; resync GETs go back through the ViewModel's normal sync path |
| `Haptics.kt` | The `Haptics` interface (fakeable) and `VibratorHaptics` |
| `SpotifyApi.kt` | `ApiResult<T>` (Ok/Unauthorized/NoActiveDevice/PremiumRequired/Network/Other), `PlaybackState`, the `SpotifyClient` interface (what the ViewModel depends on; fakeable) and its implementation `SpotifyApi`: seek, play, pause, `getPlaybackState()` (GET /v1/me/player; 204 gives `Ok(null)`; an ad or podcast with no track gives a state with null track fields), `PlaybackState.positionAt(now)` (local position extrapolation, used by the live position and MARK); token + refresh-token storage via DataStore; transparent refresh-and-retry on 401 |
| `SpotifyAuth.kt` | OAuth 2.0 PKCE flow; opens browser on paired phone via `Intent.ACTION_VIEW`; persists the verifier and OAuth `state` in DataStore until the callback |
| `DebugTokenReceiver.kt` (`src/debug`) | Debug-only broadcast receiver that saves tokens injected by `tools/Get-SpotifyToken.ps1` |
| `UiPreviewActivity.kt` (`src/debug`) | Debug-only: shows any screen with sample data, for screenshots: `adb shell am start -S -n com.cuepoint/.UiPreviewActivity --es screen ready` (names in the file) |

The Spotify client ID is injected at build time from `local.properties` (`spotify.clientId=...`) into `BuildConfig.SPOTIFY_CLIENT_ID`.

**Auth flow:** `MainViewModel.login()` → `SpotifyAuth.openAuthInBrowser()` (saves PKCE verifier + random `state` to DataStore, opens the browser on the phone) → user logs in → Spotify redirects to `cuepoint://callback` → `MainActivity` (`onCreate` on cold start, or `onNewIntent`) → `MainViewModel.handleAuthCallback(uri)` → `SpotifyAuth.handleCallback()` (checks `error` and `state`, clears the pending values, exchanges the code) → tokens saved → `AuthState.LoggedIn`. Failures show "Login cancelled" (`error=access_denied`) or "Login failed" on the login screen until the next tap. Log out (Account page) clears the tokens.

**Token resolution** (`SpotifyApi.getToken()`): DataStore token → fallback to hardcoded `TEST_TOKEN` (debug builds only; so logging out with one set logs you straight back in) → null (shows login screen).

**Roadmap:** the remaining work is planned in `.wip/ROADMAP.md` (gitignored, local only).

## Key Constraints

- **Wear OS only** — `minSdk 30` (Wear OS 3+), round display assumed
- **Spotify Premium required** — seek and playback control APIs require a Premium account; only a `403` whose body says `PREMIUM_REQUIRED` means non-Premium (`403 "Restriction violated"` on play/pause means already in that state and is treated as success; elsewhere it is a generic failure)
- **Active device required** — Spotify must be playing (or paused) on some device; `404` means no active player
- **Loop needs the app in the foreground, screen on** — there is no foreground service in v1. The screen is kept on while armed or playing; if the app is stopped (Home, screen off, wrist down past the timeout) the loop disarms with a haptic and "Loop stopped — app closed". Timing: pause is sent `rttEstimate/2` before "to"; expect roughly 0.3-1 s of accuracy over Bluetooth
- **Token expiry** — access tokens last ~1 hour; on `401` the app refreshes the token (mutex-guarded, so concurrent callers share one refresh) and retries once; tokens are cleared and the login screen shown only when the refresh is rejected (400/401 or no refresh token) or the retry is also `401`. Network errors, 5xx on the token endpoint, 404 and other 403s never log out
- **Application context only** — `SpotifyApi` (via its `dataStore`), `SpotifyAuth`, `DataStoreSegmentStore` and `VibratorHaptics` are held by the ViewModel, so they get `applicationContext`, never the Activity. The PKCE verifier and `state` live in DataStore (not memory), so the login survives process death; `Context.dataStore` in `SpotifyApi.kt` is shared, do not declare a second DataStore with the same name (`SegmentStore` uses it too)
- **Segments are per track** — keyed by Spotify track id. With no track id (ad, podcast, local file) the values stay in memory and are not saved, and the song coming back reloads its stored segment; a track without a stored segment starts at from = 0:00, to unset. MARK uses the locally extrapolated position minus `REACTION_OFFSET_MS` (300 ms), so it needs a synced playback state ("Open Spotify on a device" otherwise)
- **Development mode** — a Spotify app in development mode requires the app owner to have Premium and allows at most 5 allowlisted users

## Spotify API Scopes

`user-modify-playback-state` — seek, play, pause  
`user-read-playback-state` — read current position (needed for auto-stop on "to" time)
