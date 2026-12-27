# SerostTok — TikTok client mod workspace

This branch is reserved for a personal visual customization of the official Android TikTok client.

## Branding
- Display name: SerostTok
- Author credit: pir
- Telegram: https://t.me/finance156
- Theme direction: British grey / Serost mascot
- UI target: Material 3 Expressive (latest stable release at build time)
- Target upstream package: com.zhiliaoapp.musically
- Target base observed on 2026-12-27: TikTok 48.4.2 / versionCode 2024804020

## Non-negotiable safety and build requirements
- Never bundle or redistribute the unmodified TikTok APK in this repository.
- Accept only an APK obtained from an official TikTok distribution channel.
- Verify the original package name and signing certificate before patching.
- The modified build must use a dedicated, persistent signing key. Never generate a new key for every release.
- OTA must download only release assets published by this project, verify the expected signing identity/hash, and hand installation to Android's package installer. It must not silently install or bypass Android confirmation.
- Do not disable TikTok account security, age protections, privacy controls, or integrity checks.
- Never ask users to enter TikTok credentials into a mod screen.

## Important implementation constraint
TikTok is a closed-source application. Material 3 Expressive cannot simply be switched on for its existing custom UI. A true in-client redesign requires carefully targeted binary changes and real-device validation against the exact upstream APK. Until the base APK and patch points are available, this branch is a workspace, not a finished mod or installable APK.

## Build status
No APK has been produced by this branch yet. Do not present a debug or placeholder package as a working TikTok mod.
