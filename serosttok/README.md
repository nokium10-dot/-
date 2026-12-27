# SerostTok — TikTok client mod workspace

Personal visual customization workspace for the official Android TikTok client.

## Branding
- Display name: SerostTok
- Author credit: pir
- Telegram: https://t.me/finance156
- Theme: British grey / Serost mascot
- UI target: Material 3 Expressive only
- Upstream package: com.zhiliaoapp.musically

## Source and verification
- Official Google Play listing: https://play.google.com/store/apps/details?id=com.zhiliaoapp.musically
- TikTok's Android download guidance is on its own support/site domain. Do not use third-party APK mirrors.
- Google Play listing confirms TikTok Pte. Ltd. and was updated 2026-12-23.
- A third-party listing reports version 48.4.2, but this is not accepted as a verified upstream binary/version until the official package can be obtained and its signer checked.
- The official download page could not be retrieved from the current build environment, so no upstream APK has been acquired.

## Required safeguards
- Cosmetic changes only. Do not remove or bypass account security, age protections, privacy controls, or integrity checks.
- Verify package name and original signing certificate before patching.
- Use one dedicated persistent signing key for all SerostTok builds.
- OTA may only fetch this project's own release assets, verify SHA-256 and signing identity, and hand off to Android's package installer with user confirmation.
- Never ask for TikTok passwords, passkeys, or verification codes.

## Engineering constraint
TikTok is closed-source and uses its own UI stack. Material 3 Expressive cannot be applied by merely changing a theme resource. A true in-client restyle requires targeted bytecode/resource patching against a verified APK and real-device validation. No such APK or installable mod has been produced yet.

## Current status
Workspace and branding metadata only. Not a functioning mod APK.
