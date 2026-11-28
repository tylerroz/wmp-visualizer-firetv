# wmp-visualizer-firetv

A music visualizer for Fire TV, inspired by the classic desktop media player visualizations. It reacts to **whatever is playing on the TV** (Spotify included) by tapping the global audio output mix with Android's `Visualizer` API on audio session 0. There's no Spotify API involved.

Tested on a Fire OS 7.0 (Android 9) TV with a Mali-G52 GPU.

## How it works

- `AudioAnalyzer`: captures FFT and waveform data from session 0 (~20 Hz), then maps it to a 64-bin log spectrum from 40 Hz to 16 kHz.
- `VizRenderer`: an OpenGL ES 3 feedback renderer that runs at 1280×720 and is upscaled by the TV. Each preset is a fragment shader that reads the previous frame plus audio uniforms (`uBass`, `uMid`, `uTreb`, `uLevel`, `uBeat`, the spectrum and waveform textures).
- `NowPlaying`: follows the active media session (Spotify, etc.) for title, artist, album and cover art. It shows a card on each track change. Reading other apps' sessions requires notification-listener access, which `./build.sh install` grants via `adb shell cmd notification allow_listener`.
- `assets/shaders/`: one `.frag` per preset. `common.glsl` is the shared header.

## Remote controls

| Button | Action |
|---|---|
| Left / Right | Previous / next preset |
| Select (OK) | Toggle auto-cycle (45 s) |
| Up / Menu | Show current preset |
| Down | Show now playing (title, artist, album art) |
| Play/Pause | Passed through to the playing app |

## Build

You need the Android command-line tools (`platforms;android-30`, `build-tools;36.0.0`) and a JDK. Gradle isn't used.

```sh
./build.sh            # build build/visualizer.apk
adb connect <tv-ip>:5555
./build.sh install    # build, install, grant permissions, launch
adb logcat -s Visualizer
```
