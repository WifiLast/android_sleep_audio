# Sleep Audio Control

<img src="docs/screenshots/icon.png" alt="Sleep Audio Control icon" width="96" align="right">

Even the lowest volume step on most Android phones is too loud for music, audiobooks or podcasts at night. **Sleep Audio Control** lowers all of your phone's audio below the quietest system step, in fine 0.5 dB steps, and adds tools for quiet listening at night.

**[Download the latest APK](https://github.com/WifiLast/android_sleep_audio/releases/latest)** · Android 9 or newer

<p>
  <img src="docs/screenshots/screenshot_1.png" alt="Fine volume below the lowest system step" width="19%">
  <img src="docs/screenshots/screenshot_2.png" alt="Sleep hours, night mode and sleep timer" width="19%">
  <img src="docs/screenshots/screenshot_3.png" alt="Equalizer with clarity and age adjustment" width="19%">
  <img src="docs/screenshots/screenshot_4.png" alt="Generated sounds" width="19%">
  <img src="docs/screenshots/screenshot_5.png" alt="Studies overview" width="19%">
</p>

## Features

- **Extra quiet:** fine volume from 0 to −60 dB on top of the system volume, for all apps and Bluetooth headphones. Keeps running with the screen off; control it from the notification or a Quick Settings tile.
- **Equalizer:** 10 bands with Sleep, Soft bass, Voice and Dark presets, plus **Clarity** (keeps speech and melody clear at low volume) and an optional **age adjustment** for high-frequency hearing loss (typical ISO 7029 values).
- **Never louder:** volume, equalizer and all automatic features can only lower the level.
- **Sleep hours:** from 21:00 to 07:00 (adjustable) the Sleep equalizer and night mode switch on automatically. Night mode softens sudden loud passages.
- **Sleep timer from your last phone use:** starts when the screen goes off, resets when you use the phone, and fades the audio softly down to the quietest level. Pausing playback afterwards is optional.
- **Sounds:** pink noise, white noise and a delta binaural beat, played quietly with a fade-in and automatic stop.
- **Studies:** short summaries of sound-and-sleep research and their limits.

## Privacy

No ads, no account, no internet access, no data collection. Settings stay on your device. See [PRIVACY.md](PRIVACY.md).

## Install

1. Download `SleepAudioControl-<version>.apk` from [Releases](https://github.com/WifiLast/android_sleep_audio/releases).
2. Open it on your phone and allow installing from this source when Android asks.

The APK is signed differently from the Google Play version, so you can't update one with the other. Uninstall first to switch.

## Build

Requires Android Studio (it includes the JDK) and the Android SDK.

```
gradlew assembleDebug        # debug APK
gradlew testDebugUnitTest    # unit tests
gradlew bundleRelease        # Play Store bundle (needs keystore.properties)
```

Release signing reads `keystore.properties` (not in git). Without it, release builds are signed with the debug key.

## Note

Sleep Audio Control is not a medical device and does not replace medical advice.
