# Xurify

Xurify began with a simple idea from my brother — a personal space to enjoy his favourite music, without unnecessary distractions. Inspired by his love for Assamese and Hindi songs, Xurify was built to bring his music closer to him without any ads. Conceived by him similar to spotify.

**Your music. Your cloud. Your vibe.**

![Xurify waveform](branding/logo.svg)

> Development status: M2 integrates Google Drive account selection, authorization, folder browsing and manual metadata sync. The app can list and search indexed tracks locally; playback is an M3 feature. Live Google authorization and library sync still require acceptance on both intended devices.

Xurify is a native Android player for two intended users. It reads the selected user's own private Google Drive music folder and optionally plays local audio. No shared Xurify catalogue, backend, subscription, analytics or advertising.

## Start here

- [memory.md](memory.md) — authoritative project context and decisions.
- [AGENTS.md](AGENTS.md) — instructions for AI agents and contributors.
- [Product requirements](docs/PRODUCT_REQUIREMENTS.md)
- [Approved UI design](docs/UI_DESIGN.md) and [screen reference](branding/ui-reference.svg)
- [Architecture](docs/ARCHITECTURE.md)
- [Google Cloud A–Z setup](docs/GOOGLE_CLOUD_SETUP.md)
- [Signing and GitHub configuration](docs/RELEASE_GUIDE.md)
- [Development plan](docs/DEVELOPMENT_PLAN.md)
- [Testing and acceptance](docs/TESTING.md)
- [Privacy policy draft](docs/PRIVACY_POLICY.md)
- [Troubleshooting](docs/TROUBLESHOOTING.md)

The repo is currently public; the intended installation and OAuth audience are personal. Do not commit personal music, account identities, signing keys, access tokens or secrets. Retain the existing LICENSE. Do not imply that Xurify is affiliated with Spotify or Google.

## Build the debug app

Use Android Studio or JDK 17 with Android SDK Platform 36 and Build Tools 35.0.0. Set `ANDROID_HOME` or let Android Studio generate the ignored `local.properties`. The app targets API 36 and supports API 26 and up. Compilation and local unit tests need no Google account, OAuth credentials, or release key. Live Drive authorization requires the Android OAuth client to match the exact certificate used to sign the installed APK.

```sh
./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
# With a supported Android emulator or device connected:
./gradlew :app:connectedDebugAndroidTest
```

On Windows, use `gradlew.bat` in place of `./gradlew`. Open `XurifyPreviews.kt` with the debug build variant to compare the 360dp and 393dp screens against the [approved reference](branding/ui-reference.svg).
