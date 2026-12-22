# Aether

**Aether** is a modern, WhatsApp-inspired Android messenger built with native Kotlin and Material Design.

## Features

| Feature | Details |
| --- | --- |
| 💬 **Text messages** | WhatsApp-style chat bubbles, delivery ticks (✓ → ✓✓), timestamps, live auto-replies from your contacts, copy/delete message actions |
| 🎤 **Voice messages** | Record with the mic button, animated waveform playback, real duration, cancel or send |
| 📞 **Calls** | Full call screen with ringing states, call timer, mute / speaker / video toggles, plus a recent-calls log with incoming / outgoing / missed history |
| 📎 **Documents** | Attach any file from your device via the system file picker, stored safely and opened with any app through FileProvider |
| 🔍 **Search** | Instantly filter chats by name or number |
| 🎨 **Design** | Signature Aether green, chat wallpaper background, unread badges, circular avatars, dark call screen |

All conversations are persisted locally (JSON store), so your messages survive restarts. The app ships with realistic seeded chats so every feature is instantly demonstrable.

## Install

Grab the latest APK from the
[**GitHub Releases**](../../releases)
page, sideload it on an Android 8.0+ device and you're in.

> Releases are produced automatically by CI (`.github/workflows/release.yml`) —
> every tag pushed to the repository builds, signs and publishes a fresh APK.

## Build it yourself

Requirements: JDK 17 + Android SDK (platform 34).

```bash
./gradlew assembleRelease
# output: app/build/outputs/apk/release/app-release-unsigned.apk
```

For a quick debug build:

```bash
./gradlew assembleDebug
```

## Create a release

```bash
git tag v1.0.0
git push origin v1.0.0
```

GitHub Actions then compiles the app, signs it, attaches
`aether-v1.0.0.apk` to a GitHub Release and uploads a build artifact for
every branch push as well.

## Project layout

```
app/src/main/java/com/aether/chat/
├── data/        # models + JSON-backed message store with seeded chats
├── util/        # time / file-size formatting
└── ui/          # MainActivity, ChatActivity, CallActivity, adapters, views
```

## Tech stack

- **Language:** Kotlin
- **UI:** Android Views + Material Components (Jetpack not required)
- **Min SDK:** 26 (Android 8.0) — target SDK 34
- **Build:** Gradle 8.7, AGP 8.5.2, CI on GitHub Actions

## License

MIT — see [LICENSE](LICENSE).
