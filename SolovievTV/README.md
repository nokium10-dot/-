# Соловьёв Live TV

A native Android player for the public VK Video Live channel.

## Platforms
- Android 8.0 through Android 17+ (min API 26, target API 37).
- Android TV and Xiaomi TV Box with D-pad / media-key remote support.
- Phone and tablet layouts adapt to portrait, landscape and resizable windows.

## Playback
- Starts the current public live stream for the `solovievlive` channel automatically.
- Default video ceiling: 360p to reduce data use; source audio is kept intact.
- HLS is played natively through AndroidX Media3 / ExoPlayer.
- If the live stream is not active, the app attempts the most recent public recording.
- Remote and touch controls provide pause/play, seek where VK exposes a DVR window, quality, archive and title visibility.

## Build
From repository root:

```bash
gradle -p SolovievTV :app:assembleDebug
```

Debug APK:
`SolovievTV/app/build/outputs/apk/debug/app-debug.apk`
