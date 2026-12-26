# PIR Editor

Android video editor built with Kotlin, Jetpack Compose and AndroidX Media3.

## Current features
- Import a local video and preview it.
- Import a separate music track and synchronize it with preview playback.
- Set music offset and separate video/music volume.
- Change preview playback speed from 0.25x to 3x.
- Adjust preview zoom.
- Trim the video with start/end controls.
- Add beat markers manually, calculate BPM using Tap Tempo, or generate a BPM grid.
- Export the selected video segment to MP4.

## Current limitations
- The export currently trims the source clip and preserves its original audio.
- The separate music track is mixed only during preview and is not yet merged into the exported MP4.
- Preview speed and visual preset selections are not yet baked into the export.
- The preset shelf is a starter library; advanced GPU effects, keyframes, multi-clip transitions, text/stickers, and multi-layer timeline editing are not implemented yet.

## Build
The root GitHub Actions workflow builds the app as part of the Android APK build. The release artifact is published as `PIR-Editor.apk`.
