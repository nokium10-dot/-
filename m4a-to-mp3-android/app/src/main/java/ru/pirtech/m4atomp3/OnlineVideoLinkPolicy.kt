package ru.pirtech.m4atomp3

import java.net.URI
import java.util.Locale

internal enum class OnlineVideoPlatform(val displayName: String) {
    YOUTUBE("YouTube"),
    RUTUBE("Rutube"),
    VK("VK")
}

internal data class NormalizedVideoLink(
    val platform: OnlineVideoPlatform,
    val url: String
)

/**
 * Accepts public video links only from supported providers. We deliberately do not accept
 * arbitrary URLs, local addresses, embedded credentials, non-HTTP schemes or custom ports.
 */
internal object OnlineVideoLinkPolicy {
    fun normalize(input: String): NormalizedVideoLink {
        val raw = input.trim()
        require(raw.isNotBlank()) { "Вставь ссылку на YouTube, Rutube или VK." }

        val withScheme = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) {
            raw
        } else {
            "https://$raw"
        }

        val uri = runCatching { URI(withScheme) }
            .getOrElse { throw IllegalArgumentException("Некорректная ссылка на видео.") }

        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        require(scheme == "http" || scheme == "https") {
            "Разрешены только обычные HTTP(S)-ссылки."
        }
        require(uri.rawUserInfo == null) { "Ссылка с логином или паролем не поддерживается." }
        require(uri.port == -1 || uri.port == 80 || uri.port == 443) {
            "В ссылке указан неподдерживаемый порт."
        }

        val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.')
            ?: throw IllegalArgumentException("В ссылке не найден домен.")

        val platform = when {
            isDomain(host, "youtube.com") ||
                isDomain(host, "youtu.be") ||
                isDomain(host, "youtube-nocookie.com") -> OnlineVideoPlatform.YOUTUBE

            isDomain(host, "rutube.ru") -> OnlineVideoPlatform.RUTUBE

            isDomain(host, "vkvideo.ru") ||
                isDomain(host, "vk.com") ||
                isDomain(host, "vk.ru") -> OnlineVideoPlatform.VK

            else -> throw IllegalArgumentException(
                "Пока поддерживаются только публичные ссылки YouTube, Rutube и VK."
            )
        }

        val normalized = if (platform == OnlineVideoPlatform.VK) {
            VKLinkNormalizer.normalize(withScheme)
        } else {
            val path = uri.rawPath.orEmpty().ifBlank { "/" }
            val query = uri.rawQuery?.let { "?$it" }.orEmpty()
            val fragment = uri.rawFragment?.let { "#$it" }.orEmpty()
            "https://$host$path$query$fragment"
        }

        return NormalizedVideoLink(platform, normalized)
    }

    private fun isDomain(host: String, root: String): Boolean =
        host == root || host.endsWith(".$root")
}
