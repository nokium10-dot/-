package ru.pirtech.m4atomp3

/**
 * Chooses a practical MP3 preset from the source audio stream's bitrate.
 * Lossless sources use the maximum MP3 preset; unknown metadata falls back
 * to a balanced setting rather than unnecessarily inflating the result.
 */
internal object AutoBitrateResolver {
    const val AUTO = 0

    fun choose(codecName: String?, sourceBitrateBps: Long?): Int {
        val codec = codecName?.lowercase()?.trim().orEmpty()
        val isLossless = codec == "alac" ||
            codec == "flac" ||
            codec == "ape" ||
            codec == "wavpack" ||
            codec == "tta" ||
            codec == "truehd" ||
            codec.startsWith("pcm_")

        if (isLossless) return 320

        val bitrateKbps = sourceBitrateBps
            ?.takeIf { it > 0L }
            ?.div(1000L)
            ?.toInt()
            ?: return 192

        return when {
            bitrateKbps <= 128 -> 128
            bitrateKbps <= 192 -> 192
            bitrateKbps <= 256 -> 256
            else -> 320
        }
    }
}
