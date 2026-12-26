package com.pir.editor

import android.content.Context
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.OverlaySettings
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.audio.GainProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.Size
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.GaussianBlur
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

data class VideoClip(
    val id: String = UUID.randomUUID().toString(),
    val uri: String,
    val name: String,
    val sourceDurationMs: Long,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = sourceDurationMs,
    val speed: Float = 1f,
    val volume: Float = 1f,
    val muted: Boolean = false,
    val preset: String = "Clean",
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val rotation: Float = 0f,
    val zoom: Float = 1f,
    val transitionAfter: String = "Crossfade",
    val transitionMs: Long = 420L
) {
    val safeStart: Long get() = trimStartMs.coerceIn(0L, (sourceDurationMs - 250L).coerceAtLeast(0L))
    val safeEnd: Long get() = trimEndMs.coerceIn((safeStart + 250L).coerceAtMost(sourceDurationMs), sourceDurationMs)
    val inputDurationMs: Long get() = (safeEnd - safeStart).coerceAtLeast(250L)
    val outputDurationMs: Long get() = ceil(inputDurationMs / speed.coerceIn(0.25f, 3f)).toLong().coerceAtLeast(1L)
}

data class AudioLane(
    val id: String = UUID.randomUUID().toString(),
    val uri: String,
    val name: String,
    val offsetMs: Long = 0L,
    val volume: Float = 0.8f,
    val muted: Boolean = false,
    val loop: Boolean = true,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L
)

data class ClipPlacement(
    val clip: VideoClip,
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val transitionInMs: Long,
    val transitionOutMs: Long
)

fun makeTimeline(clips: List<VideoClip>): List<ClipPlacement> {
    if (clips.isEmpty()) return emptyList()
    val placements = mutableListOf<ClipPlacement>()
    var cursor = 0L
    clips.forEachIndexed { index, clip ->
        val transitionIn = if (index == 0) 0L else {
            val previous = clips[index - 1]
            if (previous.transitionAfter == "Cut") 0L
            else min(
                previous.transitionMs.coerceIn(100L, 1600L),
                min(previous.outputDurationMs / 2L, clip.outputDurationMs / 2L)
            )
        }
        val start = if (index == 0) 0L else (cursor - transitionIn).coerceAtLeast(0L)
        val end = start + clip.outputDurationMs
        val transitionOut = if (index == clips.lastIndex || clip.transitionAfter == "Cut") 0L else {
            min(
                clip.transitionMs.coerceIn(100L, 1600L),
                min(clip.outputDurationMs / 2L, clips[index + 1].outputDurationMs / 2L)
            )
        }
        placements += ClipPlacement(clip, index, start, end, transitionIn, transitionOut)
        cursor = end
    }
    return placements
}

fun formatEditorTime(ms: Long): String {
    val value = ms.coerceAtLeast(0L)
    val minutes = value / 60000L
    val seconds = (value / 1000L) % 60L
    val tenths = (value % 1000L) / 100L
    return "%02d:%02d.%d".format(java.util.Locale.US, minutes, seconds, tenths)
}

fun effectsForClip(clip: VideoClip): List<Effect> {
    val effects = mutableListOf<Effect>()
    when (clip.preset) {
        "Cinematic" -> {
            effects += Contrast(0.18f)
            effects += Brightness(-0.025f)
            effects += HslAdjustment.Builder().adjustSaturation(-12f).build()
        }
        "B&W" -> effects += RgbFilter.createGrayscaleFilter()
        "Negative" -> effects += RgbFilter.createInvertedFilter()
        "Blur" -> effects += GaussianBlur(5f)
        "Soft Focus" -> effects += GaussianBlur(2.2f)
        "Warm" -> effects += RgbAdjustment.Builder()
            .setRedScale(1.12f).setGreenScale(1.02f).setBlueScale(0.88f).build()
        "Cool" -> effects += RgbAdjustment.Builder()
            .setRedScale(0.88f).setGreenScale(1.02f).setBlueScale(1.14f).build()
        "Vivid" -> effects += HslAdjustment.Builder().adjustSaturation(28f).build()
        "Vintage" -> {
            effects += Contrast(-0.08f)
            effects += Brightness(0.035f)
            effects += RgbAdjustment.Builder().setRedScale(1.08f).setGreenScale(1.0f).setBlueScale(0.9f).build()
            effects += HslAdjustment.Builder().adjustSaturation(-22f).build()
        }
        "Neon" -> {
            effects += Contrast(0.28f)
            effects += HslAdjustment.Builder().adjustSaturation(38f).adjustHue(7f).build()
        }
        "High Contrast" -> effects += Contrast(0.42f)
        "Bright" -> effects += Brightness(0.12f)
        "Sepia Tone" -> effects += RgbAdjustment.Builder()
            .setRedScale(1.12f).setGreenScale(0.93f).setBlueScale(0.72f).build()
        "Mirror" -> effects += ScaleAndRotateTransformation.Builder().setScale(-1f, 1f).build()
        "Rotate 90" -> effects += ScaleAndRotateTransformation.Builder().setRotationDegrees(90f).build()
        "Rotate 180" -> effects += ScaleAndRotateTransformation.Builder().setRotationDegrees(180f).build()
        "Zoom" -> effects += ScaleAndRotateTransformation.Builder().setScale(1.15f, 1.15f).build()
        "Film" -> {
            effects += Contrast(0.12f)
            effects += HslAdjustment.Builder().adjustSaturation(-8f).build()
        }
        "Dream" -> {
            effects += Brightness(0.06f)
            effects += GaussianBlur(1.4f)
            effects += HslAdjustment.Builder().adjustSaturation(12f).build()
        }
    }
    if (clip.brightness != 0f) effects += Brightness(clip.brightness.coerceIn(-1f, 1f))
    if (clip.contrast != 0f) effects += Contrast(clip.contrast.coerceIn(-1f, 1f))
    if (clip.saturation != 0f) effects += HslAdjustment.Builder()
        .adjustSaturation(clip.saturation.coerceIn(-100f, 100f)).build()
    if (clip.rotation % 360f != 0f || clip.zoom != 1f) {
        effects += ScaleAndRotateTransformation.Builder()
            .setRotationDegrees(clip.rotation % 360f)
            .setScale(clip.zoom.coerceIn(0.5f, 2.5f), clip.zoom.coerceIn(0.5f, 2.5f))
            .build()
    }
    return effects
}

private class ConstantSpeedProvider(private val speed: Float) : SpeedProvider {
    override fun getSpeed(timeUs: Long): Float = speed
    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
}

private class TrackGainProvider(
    private val baseGain: Float,
    private val fadeInMs: Long,
    private val fadeOutMs: Long,
    private val trackDurationMs: Long
) : GainProcessor.GainProvider {
    override fun getGainFactorAtSamplePosition(samplePosition: Long, sampleRate: Int): Float {
        if (sampleRate <= 0) return baseGain
        val timeMs = samplePosition * 1000L / sampleRate
        val fadeIn = if (fadeInMs > 0L) (timeMs.toFloat() / fadeInMs).coerceIn(0f, 1f) else 1f
        val remaining = trackDurationMs - timeMs
        val fadeOut = if (fadeOutMs > 0L && trackDurationMs > 0L) {
            (remaining.toFloat() / fadeOutMs).coerceIn(0f, 1f)
        } else 1f
        return (baseGain * min(fadeIn, fadeOut)).coerceIn(0f, 1f)
    }

    override fun isUnityUntil(samplePosition: Long, sampleRate: Int): Long {
        return if (baseGain == 1f && fadeInMs == 0L && fadeOutMs == 0L) C.TIME_END_OF_SOURCE else C.TIME_UNSET
    }
}

private fun gainProcessor(
    volume: Float,
    fadeInMs: Long = 0L,
    fadeOutMs: Long = 0L,
    durationMs: Long = 0L
): GainProcessor = GainProcessor(
    TrackGainProvider(volume.coerceIn(0f, 1f), fadeInMs, fadeOutMs, durationMs)
)

private fun clipMediaItem(clip: VideoClip): MediaItem {
    return MediaItem.Builder()
        .setUri(Uri.parse(clip.uri))
        .setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(clip.safeStart)
                .setEndPositionMs(clip.safeEnd)
                .build()
        )
        .build()
}

private fun textOverlay(text: String, bottom: Boolean, opacity: Float): TextOverlay {
    val styled = SpannableString(text)
    styled.setSpan(ForegroundColorSpan(AndroidColor.WHITE), 0, styled.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    styled.setSpan(
        BackgroundColorSpan(AndroidColor.argb(105, 0, 0, 0)),
        0,
        styled.length,
        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
    )
    val y = if (bottom) -0.82f else 0.78f
    val settings = StaticOverlaySettings.Builder()
        .setBackgroundFrameAnchor(0f, y)
        .setOverlayFrameAnchor(0f, 0f)
        .setAlphaScale(opacity.coerceIn(0f, 1f))
        .setScale(0.85f, 0.85f)
        .build()
    return TextOverlay.createStaticTextOverlay(styled, settings)
}

private class EditorTransitionSettings(
    private val placements: List<ClipPlacement>,
    private val width: Int,
    private val height: Int
) : VideoCompositorSettings {
    override fun getOutputSize(inputSizes: List<Size>): Size {
        val outWidth = max(width, inputSizes.maxOfOrNull { it.width } ?: width)
        val outHeight = max(height, inputSizes.maxOfOrNull { it.height } ?: height)
        return Size(outWidth, outHeight)
    }

    override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
        val placement = placements.getOrNull(inputId) ?: return StaticOverlaySettings.Builder().setAlphaScale(0f).build()
        val timeMs = presentationTimeUs / 1000L
        if (timeMs < placement.startMs || timeMs > placement.endMs) {
            return StaticOverlaySettings.Builder().setAlphaScale(0f).build()
        }

        val incomingProgress = if (placement.transitionInMs > 0L) {
            ((timeMs - placement.startMs).toFloat() / placement.transitionInMs).coerceIn(0f, 1f)
        } else 1f
        val outgoingProgress = if (placement.transitionOutMs > 0L) {
            ((placement.endMs - timeMs).toFloat() / placement.transitionOutMs).coerceIn(0f, 1f)
        } else 1f
        val alpha = min(incomingProgress, outgoingProgress).coerceIn(0f, 1f)

        val transitionName = when {
            placement.transitionOutMs > 0L -> placement.clip.transitionAfter
            placement.index > 0 -> placements[placement.index - 1].clip.transitionAfter
            else -> "Cut"
        }
        val progress = if (placement.transitionInMs > 0L && incomingProgress < 1f) incomingProgress else 1f - outgoingProgress
        val builder = StaticOverlaySettings.Builder().setAlphaScale(alpha)

        when (transitionName) {
            "Zoom" -> {
                val scale = if (incomingProgress < 1f) 1.18f - (0.18f * incomingProgress)
                else 1f + (0.12f * (1f - outgoingProgress))
                builder.setScale(scale, scale)
            }
            "Slide" -> {
                val x = if (incomingProgress < 1f) 0.9f * (1f - incomingProgress)
                else -0.9f * (1f - outgoingProgress)
                builder.setBackgroundFrameAnchor(x, 0f)
            }
            "Spin" -> {
                val degrees = if (incomingProgress < 1f) 90f * (1f - incomingProgress)
                else -90f * (1f - outgoingProgress)
                builder.setRotationDegrees(degrees)
            }
            "Push" -> {
                val scale = 1f + 0.08f * (1f - alpha)
                val x = if (incomingProgress < 1f) 0.28f * (1f - incomingProgress)
                else -0.28f * (1f - outgoingProgress)
                builder.setScale(scale, scale).setBackgroundFrameAnchor(x, 0f)
            }
            "Rotate" -> builder.setRotationDegrees(18f * (1f - alpha))
        }
        return builder.build()
    }
}

fun buildEditorComposition(
    context: Context,
    clips: List<VideoClip>,
    audioLanes: List<AudioLane>,
    overlayCaption: String,
    watermark: String,
    aspect: String,
    outputHeight: Int
): Composition {
    require(clips.isNotEmpty()) { "Добавь хотя бы один видеоклип" }
    val placements = makeTimeline(clips)
    val totalDurationMs = placements.last().endMs
    val sequences = mutableListOf<EditedMediaItemSequence>()

    // Each clip is an independent video sequence. The compositor aligns them
    // using real gaps and alpha/geometry changes to render the selected transitions.
    placements.forEach { placement ->
        val clip = placement.clip
        val edited = EditedMediaItem.Builder(clipMediaItem(clip))
            .setRemoveAudio(true)
            .setSpeed(ConstantSpeedProvider(clip.speed.coerceIn(0.25f, 3f)))
            .setEffects(Effects(emptyList(), effectsForClip(clip)))
            .build()
        val sequence = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_VIDEO))
        if (placement.startMs > 0L) sequence.addGap(placement.startMs * 1000L)
        sequence.addItem(edited)
        val tail = totalDurationMs - placement.endMs
        if (tail > 0L) sequence.addGap(tail * 1000L)
        sequences += sequence.build()
    }

    // Keep source clip audio as independent, gain-controlled tracks.
    placements.forEach { placement ->
        val clip = placement.clip
        if (!clip.muted && clip.volume > 0f) {
            val audioItem = EditedMediaItem.Builder(clipMediaItem(clip))
                .setRemoveVideo(true)
                .setSpeed(ConstantSpeedProvider(clip.speed.coerceIn(0.25f, 3f)))
                .setEffects(Effects(listOf(gainProcessor(clip.volume)), emptyList()))
                .build()
            val audioSequence = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
            if (placement.startMs > 0L) audioSequence.addGap(placement.startMs * 1000L)
            audioSequence.addItem(audioItem)
            sequences += audioSequence.build()
        }
    }

    // Background music and additional audio tracks are mixed into the final export.
    audioLanes.filter { !it.muted && it.volume > 0f }.forEach { lane ->
        val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(lane.uri)))
            .setRemoveVideo(true)
            .setEffects(
                Effects(
                    listOf(gainProcessor(lane.volume, lane.fadeInMs, lane.fadeOutMs, totalDurationMs - lane.offsetMs)),
                    emptyList()
                )
            )
            .build()
        val sequence = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
        if (lane.offsetMs > 0L) sequence.addGap(lane.offsetMs * 1000L)
        sequence.addItem(item)
        if (lane.loop) sequence.setIsLooping(true)
        sequences += sequence.build()
    }

    val globalEffects = mutableListOf<Effect>()
    val ratio = when (aspect) {
        "9:16" -> 9f / 16f
        "1:1" -> 1f
        else -> 16f / 9f
    }
    val width = (outputHeight * ratio).toInt().coerceAtLeast(240)
    globalEffects += Presentation.createForWidthAndHeight(
        width,
        outputHeight,
        Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
    )
    val overlays = mutableListOf<androidx.media3.effect.TextureOverlay>()
    if (overlayCaption.isNotBlank()) overlays += textOverlay(overlayCaption, bottom = false, opacity = 1f)
    if (watermark.isNotBlank()) overlays += textOverlay(watermark, bottom = true, opacity = 0.72f)
    if (overlays.isNotEmpty()) globalEffects += OverlayEffect(overlays)

    val composition = Composition.Builder(sequences)
        .setEffects(Effects(emptyList(), globalEffects))
    if (placements.size > 1) {
        composition.setVideoCompositorSettings(
            EditorTransitionSettings(
                placements,
                width,
                outputHeight
            )
        )
    }
    return composition.build()
}

fun makeProjectJson(
    clips: List<VideoClip>,
    audioLanes: List<AudioLane>,
    beatMarkers: List<Long>,
    bpm: String,
    caption: String,
    watermark: String,
    aspect: String,
    outputHeight: Int
): String {
    val root = org.json.JSONObject()
    val clipArray = org.json.JSONArray()
    clips.forEach { c ->
        clipArray.put(org.json.JSONObject().apply {
            put("id", c.id); put("uri", c.uri); put("name", c.name)
            put("duration", c.sourceDurationMs); put("start", c.trimStartMs); put("end", c.trimEndMs)
            put("speed", c.speed.toDouble()); put("volume", c.volume.toDouble()); put("muted", c.muted)
            put("preset", c.preset); put("brightness", c.brightness.toDouble()); put("contrast", c.contrast.toDouble())
            put("saturation", c.saturation.toDouble()); put("rotation", c.rotation.toDouble()); put("zoom", c.zoom.toDouble())
            put("transition", c.transitionAfter); put("transitionMs", c.transitionMs)
        })
    }
    val audioArray = org.json.JSONArray()
    audioLanes.forEach { a ->
        audioArray.put(org.json.JSONObject().apply {
            put("id", a.id); put("uri", a.uri); put("name", a.name); put("offset", a.offsetMs)
            put("volume", a.volume.toDouble()); put("muted", a.muted); put("loop", a.loop)
            put("fadeIn", a.fadeInMs); put("fadeOut", a.fadeOutMs)
        })
    }
    val beats = org.json.JSONArray()
    beatMarkers.forEach { beats.put(it) }
    root.put("version", 2)
    root.put("clips", clipArray)
    root.put("audio", audioArray)
    root.put("beats", beats)
    root.put("bpm", bpm)
    root.put("caption", caption)
    root.put("watermark", watermark)
    root.put("aspect", aspect)
    root.put("outputHeight", outputHeight)
    return root.toString(2)
}

data class LoadedProject(
    val clips: List<VideoClip>,
    val audioLanes: List<AudioLane>,
    val beatMarkers: List<Long>,
    val bpm: String,
    val caption: String,
    val watermark: String,
    val aspect: String,
    val outputHeight: Int
)

fun parseProjectJson(json: String): LoadedProject {
    val root = org.json.JSONObject(json)
    val clips = mutableListOf<VideoClip>()
    val clipArray = root.optJSONArray("clips") ?: org.json.JSONArray()
    for (i in 0 until clipArray.length()) {
        val o = clipArray.getJSONObject(i)
        clips += VideoClip(
            id = o.optString("id", UUID.randomUUID().toString()),
            uri = o.getString("uri"),
            name = o.optString("name", "clip_${i + 1}"),
            sourceDurationMs = o.optLong("duration", 0L),
            trimStartMs = o.optLong("start", 0L),
            trimEndMs = o.optLong("end", o.optLong("duration", 0L)),
            speed = o.optDouble("speed", 1.0).toFloat(),
            volume = o.optDouble("volume", 1.0).toFloat(),
            muted = o.optBoolean("muted", false),
            preset = o.optString("preset", "Clean"),
            brightness = o.optDouble("brightness", 0.0).toFloat(),
            contrast = o.optDouble("contrast", 0.0).toFloat(),
            saturation = o.optDouble("saturation", 0.0).toFloat(),
            rotation = o.optDouble("rotation", 0.0).toFloat(),
            zoom = o.optDouble("zoom", 1.0).toFloat(),
            transitionAfter = o.optString("transition", "Crossfade"),
            transitionMs = o.optLong("transitionMs", 420L)
        )
    }
    val audio = mutableListOf<AudioLane>()
    val audioArray = root.optJSONArray("audio") ?: org.json.JSONArray()
    for (i in 0 until audioArray.length()) {
        val o = audioArray.getJSONObject(i)
        audio += AudioLane(
            id = o.optString("id", UUID.randomUUID().toString()),
            uri = o.getString("uri"),
            name = o.optString("name", "audio_${i + 1}"),
            offsetMs = o.optLong("offset", 0L),
            volume = o.optDouble("volume", 0.8).toFloat(),
            muted = o.optBoolean("muted", false),
            loop = o.optBoolean("loop", true),
            fadeInMs = o.optLong("fadeIn", 0L),
            fadeOutMs = o.optLong("fadeOut", 0L)
        )
    }
    val beatsJson = root.optJSONArray("beats") ?: org.json.JSONArray()
    val beats = (0 until beatsJson.length()).map { beatsJson.optLong(it) }
    return LoadedProject(
        clips = clips,
        audioLanes = audio,
        beatMarkers = beats,
        bpm = root.optString("bpm", "120"),
        caption = root.optString("caption", ""),
        watermark = root.optString("watermark", ""),
        aspect = root.optString("aspect", "9:16"),
        outputHeight = root.optInt("outputHeight", 1920)
    )
}
