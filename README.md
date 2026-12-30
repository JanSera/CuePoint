# CuePoint

[![CI](https://github.com/JanSera/CuePoint/actions/workflows/ci.yml/badge.svg)](https://github.com/JanSera/CuePoint/actions/workflows/ci.yml)

Rehearse one part of a song again and again, straight from your wrist. CuePoint is a Wear OS app for dance instructors that controls Spotify.

Mark where the part starts and ends. The app stops the music at the end and jumps back to the start, ready for the next run.

| Playing | Ready | Set |
|---|---|---|
| <img src="docs/images/playing.png" alt="Lens with the time 1:07 and a pause icon, a Reset button and a ring of ticks" width="220"> | <img src="docs/images/ready.png" alt="One large Play button with the start time 0:42" width="220"> | <img src="docs/images/set.png" alt="Start and End buttons, the time 0:42 with minus and plus, and a Mark button" width="220"> |

<sub>Screenshots of the app on the Wear OS emulator, with sample data.</sub>

## Features

- **Mark the start and end** while the song plays. Adjust them by one second with the crown, the bezel or the + and - buttons.
- **Auto-stop.** At the end mark the app pauses, jumps back to the start and vibrates three times. Press Play to go again.
- **Reset** jumps back to the start at any time.
- **Remembers one segment per song** and loads it when the song comes back.
- **Song dial.** The ticks around the screen are the whole song. The long green ones are your part, and they light up as it plays.
- **Lime means auto-stop is on.** The lens is grey when the song will just play on.

## Requirements

- A round watch with Wear OS 3 (Android 11) or newer.
- A Spotify Premium account. Spotify allows playback control only with Premium.
- Spotify open on any device, for example a phone or a speaker.
- Your own Spotify developer app, see [Build](#build).

## Good to know

- Auto-stop works only while CuePoint is open with the screen on. If you leave the app, it stops and the watch vibrates.
- Commands travel over the internet, so expect the stop to be off by about 0.3 to 1 second.
- To remove the end mark, hold **End** on the second page.
- Ads, podcasts and local files have no Spotify track ID, so segments are not saved for them.
- Log out is on the third page. Swipe to change pages.

## Privacy

- The app talks only to Spotify. It sends no analytics or crash reports.
- It asks Spotify for two permissions: to read the playback state and to control playback.
- Login tokens and segments stay in the app's private storage on the watch. They are not encrypted, and backup is turned off.

## Build

You need JDK 21 and the Android SDK.

1. Create an app in the [Spotify developer dashboard](https://developer.spotify.com/dashboard) and select **Web API**.
2. Add the redirect URI `cuepoint://callback`.
3. Under **User Management**, add the Spotify accounts that will use the app. In development mode the owner needs Premium, and at most 5 users are allowed.
4. Put the client ID in `local.properties`, which git ignores:

```
spotify.clientId=<your client id>
```

5. Build, test and check:

```
./gradlew assembleDebug testDebugUnitTest lintDebug
```

6. Install on a connected watch or emulator:

```
./gradlew installDebug
```

Without a client ID the app builds, but it closes with an error when it starts. Release builds are not signed.

### Log in on an emulator

An emulator has no paired phone, so the login in the app cannot run. Log in on a Windows PC instead:

1. In the Spotify dashboard, add the redirect URI `http://127.0.0.1:8888/callback`.
2. Install the debug build.
3. Run the script:

```
powershell -ExecutionPolicy Bypass -File tools\Get-SpotifyToken.ps1
```

It opens the Spotify login, sends the tokens to the debug build over adb and restarts the app. Options: `-Serial <id>` picks a device, `-NoAdb` prints the adb command instead, and `-ShowTokens` prints the tokens. Release builds do not contain the receiver for these tokens.

## How it works

```
MainActivity (Compose) <--> MainViewModel --+--> SpotifyApi  --> Spotify Web API
                                            +--> LoopController (auto-stop timer)
                                            +--> SegmentStore (one segment per song)
                                            +--> SpotifyAuth (login)
```

- **Position:** the app reads it from Spotify now and then, and counts on locally in between.
- **Auto-stop:** a timer sends the pause slightly early, by half the measured network round trip.
- **Login** uses OAuth 2.0 with PKCE, so the app holds no client secret.
- The timer, the loop rules and the token refresh are covered by JVM unit tests.

## License

[GNU General Public License v3.0](LICENSE).

CuePoint is a hobby project. It is not made or endorsed by Spotify.
