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
./build.sh
```

This produces **`build/visualizer.apk`**, the signed APK that gets installed on the TV. The other `.apk` files in `build/` (`base`, `unsigned`, `aligned`) are intermediate build steps.

## Deploy to a Fire TV

Enable ADB debugging on the TV (Settings → My Fire TV → Developer options), then connect from your computer:

```sh
adb connect <tv-ip>:5555        # accept the prompt on the TV the first time
```

**One step:** build, install, grant permissions and launch:

```sh
./build.sh install
```

**Or manually**, with the same commands `build.sh install` runs:

```sh
# Install (or update)
adb install -r build/visualizer.apk

# Allow audio capture of the TV's output mix
adb shell pm grant com.tylerroz.visualizer android.permission.RECORD_AUDIO

# Allow reading the now-playing track (title, artist, album art)
adb shell cmd notification allow_listener com.tylerroz.visualizer/com.tylerroz.visualizer.NowPlayingService

# Launch
adb shell am start -n com.tylerroz.visualizer/.MainActivity
```

On the TV, the app is under **Apps** (Your Apps & Channels) as "Visualizer". The Fire TV launcher never uses the rectangular banner for sideloaded apps; Appstore installs get their tile art from Amazon. On this TV the sideloaded tile currently shows a generic Android icon.

Useful extras:

```sh
adb logcat -s Visualizer                    # app logs
adb uninstall com.tylerroz.visualizer       # remove from the TV
```
