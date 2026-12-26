# PIR Editor 2.2

Android video editor built with Kotlin, Jetpack Compose, Material 3 Expressive and AndroidX Media3 Transformer.

## Editing features

- Import several video clips and arrange them in a multi-clip timeline.
- Trim each clip independently, set playback speed and adjust scale/rotation.
- Add transitions between clips: Cut, Crossfade, Zoom, Slide, Spin, Push and Rotate.
- Apply video filters and image adjustments per clip.
- Import multiple audio tracks, set offset and volume, mute or loop tracks, and configure fade-in/fade-out.
- Mix external music and source clip audio in the final composition export.
- Add a title and a watermark overlay.
- Choose 9:16, 16:9 or square output and 720p, 1080p, 1440p or 2160p output size.
- Mark beats manually, calculate BPM with Tap Tempo, and generate a BPM grid.
- Save and reopen project files in JSON format.
- Render MP4 using Media3 Transformer.

## Material 3 Expressive interface

- MaterialExpressiveTheme and expressive motion scheme.
- Expressive toggle-button navigation, floating toolbars, wavy progress indicator, rounded editor panels and adaptive editing sections.

## Build and install

The dedicated GitHub Actions workflow builds the release APK and publishes it as `editor-release.apk` on the `pir-editor-latest` GitHub release.

## Current limitations

This is an actively evolving editor, not a feature-for-feature clone of CapCut or Alight Motion. The preview currently focuses on clip playback and audio synchronization; some final-render effects and transitions are only visible after export. Full keyframe automation, advanced masking/rotoscoping, chroma key, motion tracking, curve-based speed ramps, and third-party template import are not yet implemented.
