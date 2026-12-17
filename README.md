# ECG and PPG Monitor for Android

This research app displays one ECG waveform and three PPG waveforms on a common timeline. Each device sends sample timestamps over Bluetooth Low Energy. The app uses periodic timing exchanges to relate each device clock to the phone’s recording clock.

I extended the lab’s Android prototype to coordinate multiple sensor connections, decode timestamped packets, align the live traces and export recording sessions.

## Source guide

- [App](app/src/main/java/com/jiim/mahmoodms/throughput) contains device selection, connection management and recording controls.
- [Timing and packet handling](app/src/main/java/com/jiim/mahmoodms/throughput/protocol) contains the clock exchange, decoder, session storage and CSV export.
- [Display](app/src/main/java/com/jiim/mahmoodms/throughput/v3ui) renders the live signals.
- [BLE library](actblelibrary/src/main/java/com/jiim/mahmoodms/actblelibrary) manages Bluetooth connections.
- [Sensor firmware](https://github.com/Moon035/bioies_lab/tree/main/wearable-sync) contains the corresponding ECG and PPG projects.

## Build and test

Open the repository root in Android Studio. The project uses JDK 11, Gradle 7.2, Android SDK 28, Build Tools 28.0.3, CMake and NDK 21.4.7075529. Use a physical BLE-capable phone for hardware testing.

```sh
bash gradlew testDebugUnitTest
bash gradlew assembleDebug
```

The packet decoder tests use synthetic fixtures in bioies-common/protocol/golden.tsv. No sensor recordings, signing keys or local SDK settings are included.

## Credits

Based on the JIIM Android prototype from Musa-Unnamed-Project/android-prototyping. Original package names and source notices are retained. This version excludes unused legacy SSVEP preprocessing code and sample recordings. The app is a research prototype for bench testing.
