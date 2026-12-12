# CLAUDE.md — AirPods Pro 3 companion (Android)

## Project
Personal Android companion app for AirPods Pro 3.
Kotlin, Jetpack Compose, Material 3 Expressive, Coroutines/Flow, Hilt, DataStore. minSdk 31, targetSdk 37.
Goal set by the owner: it must look great and work reliably; turning pod/case features on and off must be obvious and easy.

## Owner priorities (2026-12-06)
1. Speed. The benchmark is time from "Connect" to audio on the phone (logged as `Connect took N ms`, shown in the UI).
   The recurring pain: an incoming call, and the pods are on the Mac/iPad instead of the phone.
2. State changes (pod out of case, in ear) must show instantly. BLE cannot: the pods advertise only about every 5 s
   while in use (measured). The AAP control channel pushes changes, so it is the fix.
3. Easy on/off control of pod features.

## Modules
:core-proto (pure JVM) · :transport-ble · :transport-aap · :data · :service · :ui · :surfaces · :app

- `core-proto`: `ProximityPairingParser`, `NearestPodsSelector`, `PodsState` + `reduce()`.
- `service`: `PodsRepository` owns the one `StateFlow<PodsState>`; `PodsService` (foreground) runs the scan.
  System surfaces implement `PodsSurface` and are bound into a Hilt set (`surfaces/SurfacesModule.kt`).


## Rules
- core-proto has zero Android dependencies. Every parser/packet change ships with a unit test using hex fixtures.
- Clean-room protocol layer: CAPod and LibrePods are GPLv3 and are used as documentation only. Copy facts, never code.
- Never invent protocol constants. Each one cites its source (file in CAPod/LibrePods, or an HCI capture).
- UI only reads `PodsState` and calls the repository. No Bluetooth calls in UI code.
- One write queue per socket; never write to the L2CAP socket from multiple coroutines (P1).
- Use M3 Expressive components (ButtonGroup, MaterialShapes, wavy progress, LoadingIndicator, expressive MotionScheme).
- No Apple assets (images, SF Pro, SF Symbols). Draw our own vectors.
- Controls the device can't support are disabled with a one-line reason, never hidden silently.

## Commands
No JDK is on PATH. Use Android Studio's:
`export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`

    ./gradlew test                  # JVM tests
    ./gradlew :app:installDebug
    adb logcat -s PODS
    adb shell am start -n dev.greg.pods/.MainActivity --ez demo true   # debug only: sample data, for emulator design work

adb lives in `~/Library/Android/sdk/platform-tools`. Emulator AVD: `Medium_Phone_API_37.0` (no Bluetooth).

## Build constraints
- Only SDK platform 37.0 is installed. Compose BOM 2026.12.00 needs compileSdk 37.1, so the BOM is pinned to
  2026.09.00 with material3 pinned to 1.5.0-rc01 (needed for the Expressive APIs). Install 37.1+ before raising either.

## Verified on device (Pixel 8a, Android 17, 2026-12-06)
- BLE battery and case state decode correctly from real AirPods Pro 3; model ID 0x2720 is confirmed.

## Verified on AirPods Pro 3 (2026-12-06)
- AAP control channel works on Android 17: battery, ear detection, listening mode, settings 0x28/0x1B/0x25.
- Off mode needs setting 0x34 on first. Battery status 0x05 = charging in the case (inferred).
- Connect takes about 1.2 s once only the known address is tried (was 16.7 s with a stale pairing first).
- ClickHoldMode 0x16 is ignored. Raw gestures 0x39 = 0x08 makes both stems report long presses (opcode 0x19).
- The assistant opens by starting `ACTION_ASSIST` on the default assistant's package (read from the `assistant`
  secure setting). With Claude that only opens an empty chat: Claude shows its voice overlay only for the system
  gesture (power button), not for ACTION_ASSIST, VOICE_ASSIST or `Activity.showAssist()` from an app. So the
  opt-in accessibility service `VoiceModeTapService` then presses Claude's "Voice Mode" button (seen working
  2026-12-12, voice active 0.3 s after the stem press). The button label is English and may change.
- Locked or sleeping phone: `UnlockForAssistantActivity` wakes the screen and asks for unlock first, because
  Claude's chat cannot show over the lock screen. The request must wait about 0.5 s after waking, or the lock
  screen cancels it. On Claude's "Chat not found" screen the service presses "New chat", then "Voice Mode".
  Both seen working 2026-12-12 in one press: unlock, New chat, Voice Mode.
- A fake HEADSETHOOK long press is only the fallback: Android routes it to Google voice search, and Google
  rejects ACTION_VOICE_COMMAND from third-party apps.
- Head tracking: only the ALT start packet yields motion samples (80 bytes, 25/s). Decoded (fields read from
  the end); nod/shake detector is tested on two real recordings in `core-proto/src/test/resources/aap/`.
- A closed case goes silent rather than advertising a closed lid.

## Known gaps
- Hands-free connect needs MODIFY_PHONE_STATE and is left to the stack. Takeover from a Mac/iPad is unmeasured.
- Head gestures for calls (opt-in) are built but not yet tried on a real incoming call.
- After a reboot or a Claude update, Android blocks Claude's own overlay launch (BAL_BLOCK) until Claude has been
  opened once; seen 2026-12-12 with the power button too, so not caused by this app.
- BLE parser tests use synthetic frames.
- The in-app overlay permission flow left the permission denied once; granted over adb
  (`adb shell appops set dev.greg.pods SYSTEM_ALERT_WINDOW allow`). Cause unknown.
- Verbose logs need `adb shell setprop log.tag.PODS DEBUG` (resets on reboot).

## Current phase
P0 done and working on device. P1 (AAP control: listening mode, Conversational Awareness, instant ear/battery) in test.
