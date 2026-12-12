# Contributing

Thanks for helping! This is my first open-source project, so issues, device reports and PRs are all very welcome.

## The easiest way to help: device reports

Tell us how Pods works with your AirPods model and phone. Use the **Device report** issue template. Even "works fine" is useful.

## Setup

- JDK 17+ and Android SDK platform 37 (Android Studio's bundled JDK works:
  `export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"` on macOS)
- `./gradlew test` runs the JVM tests. CI runs them on every PR.
- `./gradlew :app:installDebug`, then `adb logcat -s PODS`. Use `adb shell setprop log.tag.PODS DEBUG` for verbose logs.
- Design work without pods: `adb shell am start -n dev.greg.pods/.MainActivity --ez demo true` (debug builds only)

## Project layout

`core-proto` (pure Kotlin) · `transport-ble` · `transport-aap` · `data` · `service` · `ui` · `surfaces` · `app`

`PodsRepository` owns the single `StateFlow<PodsState>`. UI only reads that state and calls the repository.

## Rules

1. **`core-proto` has no Android dependencies.** Every parser or packet change ships with a unit test using hex fixtures.
2. **Every protocol constant cites its source:** an HCI capture you made, or a file in CAPod or LibrePods.
   Never guess a constant.
3. **Write your own code.** Projects like CAPod and LibrePods are great references for *facts* about the protocol,
   but don't paste code from other projects.
4. **One write queue per socket.** Never write to the L2CAP socket from more than one coroutine.
5. **Design:** Material 3 Expressive components. No Apple assets (images, SF Pro, SF Symbols). Draw your own vectors.
6. Controls a device can't support are **disabled with a one-line reason**, never silently hidden.

## Captures

Real captures in `core-proto/src/test/resources/` are gold. Before you commit one, make sure it contains
no Bluetooth addresses or other identifiers from your devices.

## Pull requests

Keep them small and focused, describe what you tested and on which device, and make sure `./gradlew test` passes.
By contributing you agree your work is licensed under GPL-3.0, like the rest of the project.
