# Соловьёв Live TV

Android TV / Android player for the public СоловьёвLive VK Video Live channel.

## Behavior
- Starts the channel's current public live stream automatically.
- Starts at a 360p video ceiling to reduce mobile/TV-box data use while leaving the source audio track intact.
- Uses ExoPlayer/Media3 for native HLS playback.
- Supports Android TV remote play/pause, DVR seek when the HLS live window exposes it, quality selection, and a browsable public recordings list.
- If the live API is unavailable, opens the supplied VK Video live page as a compatibility fallback.

## Build
Run from the repository root:

```bash
gradle -p SolovievTV :app:assembleDebug
```

Debug APK:
`SolovievTV/app/build/outputs/apk/debug/app-debug.apk`

Minimum Android version: 8.0 (API 26).
