# Aether

**Aether** is a modern, WhatsApp-inspired Android messenger built with native Kotlin and Material Design.

## Features

| Feature | Details |
| --- | --- |
| ☁️ **Cross-device** | Connect a free Supabase project and your account + friends live on the server, so you and a friend on **different phones** can find each other — see [CLOUD_SETUP.md](CLOUD_SETUP.md). Works offline too (on-device accounts) if no server is set up |
| 🔐 **Accounts** | Username/password sign-up and login (bcrypt on the server, PBKDF2 on-device when offline), persistent sessions, log out / switch accounts |
| 👥 **Friends** | Add friends by username (a leading `@` or their display name works too), accept/decline requests, see requests you sent, friends list with one-tap chat and call |
| 💬 **Text messages** | WhatsApp-style chat bubbles, delivery ticks (✓ → ✓✓), timestamps, copy/delete message actions — conversations are scoped per account, so two accounts on one device text each other for real |
| 🎤 **Voice messages** | Record with the mic button, animated waveform playback, real duration, cancel or send |
| 📞 **Calls** | **Real peer-to-peer voice calls** between devices over WebRTC (offer/answer + trickle ICE signalled through Supabase), full-screen call UI with a timer and mute/speaker, plus a recent-calls log. Falls back to the simulated call screen when no server is connected |
| 📎 **Documents** | Attach any file from your device via the system file picker, stored safely and opened with any app through FileProvider |
| 🔍 **Search** | Instantly filter chats by name or number |
| 🎨 **Design** | Signature Aether green, chat wallpaper background, unread badges, circular avatars, dark call screen |

Every new account gets a welcome conversation from the official **Aether**
account with quick tips. Conversations are cached locally (JSON store) so the
app is instant and works offline; when a Supabase project is connected they
sync through it, which is what makes friends, messages and calls work between
two different phones (see [CLOUD_SETUP.md](CLOUD_SETUP.md) — 10 minutes, free).

> **Call note:** audio is peer-to-peer using public STUN servers. Calls work on
> the same Wi-Fi and on most home/mobile networks; a strict (symmetric) NAT
> needs a TURN relay, which can be added to `Rtc.kt` later.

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
