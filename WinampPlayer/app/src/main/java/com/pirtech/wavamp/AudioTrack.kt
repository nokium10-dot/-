package com.pirtech.wavamp

data class AudioTrack(
    val uri: String,
    val title: String,
    val artist: String = "Неизвестный исполнитель",
    val album: String = "Без альбома",
    val durationMs: Long = 0L,
    val isStream: Boolean = false
)

data class PlayerState(
    val track: AudioTrack? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeatMode: Int = 0,
    val speed: Float = 1f,
    val volume: Int = 100
)
