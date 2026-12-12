# Pods

**A fast, clean companion app for AirPods on Android.**
Open the case, put them in, and they're connected. Usually in about a second.

<p>
  <img src="docs/second-iteration.png" width="260" alt="Pods main screen: battery rings for left pod, case and right pod, listening mode picker and settings">
  <img src="docs/accents.png" width="260" alt="Pods with status accents: left pod charging, case low, right pod in ear">
  <img src="docs/first-iteration.png" width="260" alt="Pods with the case open and the case-open popup setting">
</p>

[![Download](https://img.shields.io/github/v/release/partyparrotgreg/pods-manager?label=Download%20APK)](https://github.com/partyparrotgreg/pods-manager/releases/latest)
[![CI](https://github.com/partyparrotgreg/pods-manager/actions/workflows/ci.yml/badge.svg)](https://github.com/partyparrotgreg/pods-manager/actions/workflows/ci.yml)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20me%20a%20coffee-support-yellow?logo=buymeacoffee)](https://buymeacoffee.com/partyparrotgreg)

> **Beta.** Built for and tested on AirPods Pro 3 with a Pixel 8a (Android 17). Other models may work. Please [report how yours does](../../issues/new/choose).

## Why another AirPods app?

- **Speed.** Connects in about 1.2 s from tapping Connect (the time is shown in the app). It can also pull the pods over when the case opens, even if they were last used on a Mac or iPad.
- **Instant state.** Battery and in-ear changes come over the AirPods control channel as they happen, not every few seconds from Bluetooth adverts.
- **Clean design.** Material 3 Expressive, no clutter, no ads. Only the controls you need.
- **Private.** The app has no internet permission. Nothing leaves your phone.

## Features

- Battery for each pod and the case, with charging, low-battery and in-ear indicators
- Case-open popup over other apps
- Listening modes: Off, Transparency, Adaptive, Noise Cancellation
- Conversational Awareness, noise cancellation with one pod, volume swipe
- Connect when the case opens
- Press and hold a stem for your voice assistant (opt-in)
- With Claude as your assistant, the stem can start Claude's Voice Mode directly (opt-in, see [below](#stem-assistant-and-claude-voice-mode))
- Nod to answer, shake to decline calls (opt-in, experimental)

Controls that your device can't support are shown disabled with a reason, never hidden.

## Install

1. Download the latest APK from [Releases](../../releases/latest).
2. Open it and allow installing from this source.
3. Optional: add this repo to [Obtainium](https://github.com/ImranR98/Obtainium) to get updates automatically.

Requires **Android 12 or newer**.

### Permissions, and why

| Permission | Used for |
|---|---|
| Nearby devices (Bluetooth scan/connect) | Finding your pods and talking to them |
| Notifications + foreground service | Keeping the connection alive in the background |
| Display over other apps | The case-open popup |
| Phone (read state, answer calls) | Only for the opt-in nod/shake call gestures |
| Accessibility service (off by default) | Only for the opt-in Claude Voice Mode shortcut, see below |

### Stem assistant and Claude voice mode

Turn on **Assistant on left/right stem** and a press and hold opens your phone's default digital assistant.

AirPods don't tell Android "start the assistant" the way Android earbuds do, so Pods has to ask for it, and an app is not allowed to trigger the system assistant gesture. With Claude as the default assistant, that means the stem opens a new Claude chat, not the voice overlay you get from the power button.

To get you talking straight away, Pods has an optional accessibility service, **Pods: start Claude voice mode**. When it is on, Pods opens Claude and presses its Voice Mode button for you. On a locked phone it first wakes the screen and asks you to unlock; nothing opens if you cancel.

What the service does and doesn't do:

- It is off until you turn it on in Android's accessibility settings (the app has a row that takes you there).
- It only receives events from the Claude app, and only acts for a few seconds after a stem press.
- It looks for two buttons by their labels, "Voice Mode" and "New chat", and presses them. It reads nothing else and stores nothing.
- It relies on Claude's English button labels, so it can break if Claude renames them or runs in another language. Then the stem still opens Claude; you tap Voice Mode yourself.

## Build from source

```sh
git clone https://github.com/partyparrotgreg/pods-manager
cd pods-manager
./gradlew test               # JVM unit tests
./gradlew :app:installDebug  # install on a connected phone
```

Needs JDK 17+ and Android SDK platform 37. See [CONTRIBUTING.md](CONTRIBUTING.md) for details.

## How it works

Two channels: Bluetooth LE adverts for battery and case state when the pods aren't connected, and Apple's AirPods control protocol (AAP) over L2CAP once they are. The protocol layer (`core-proto`) is pure Kotlin with unit tests built from real captures. Each protocol constant cites where it came from.

## Credits

The protocol work stands on the shoulders of [CAPod](https://github.com/d4rken-org/capod) and [LibrePods](https://github.com/librepods-org/librepods). They're both excellent, so check them out too.

## Support

Pods is free and always will be. If it saves you some frustration, you can [buy me a coffee](https://buymeacoffee.com/partyparrotgreg) ☕. Bug reports, device reports and pull requests are just as welcome.

## License

[GPL-3.0](LICENSE). You can use, study, change and share it. Shared changes must stay open under the same license.

---

*AirPods is a trademark of Apple Inc. This project is not affiliated with, endorsed or sponsored by Apple.*
