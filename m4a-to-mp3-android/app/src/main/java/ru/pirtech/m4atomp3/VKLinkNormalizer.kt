package ru.pirtech.m4atomp3

import java.net.URI
import java.util.Locale

internal object VKLinkNormalizer {
        private val livePath = Regex("""^/live(-?\\d+_\\d+)(?:/.*)?$""", RegexOption.IGNORE_CASE)

    fun normalize(input: String): String {
        val raw = input.trim()
        require(raw.isNotBlank()) { "Вставь ссылку VK." }
        val withScheme = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) {
            raw
        } else {
            "https://" + raw
        }
        val uri = runCatching { URI(withScheme) }.getOrElse {
            throw IllegalArgumentException("Некорректная ссылка.")
        }
        val host = uri.host?.lowercase(Locale.ROOT)
            ?: throw IllegalArgumentException("В ссылке не найден домен.")
        val supportedHost = host == "vkvideo.ru" || host.endsWith(".vkvideo.ru") ||
            host == "vk.com" || host.endsWith(".vk.com") ||
            host == "vk.ru" || host.endsWith(".vk.ru")
        require(supportedHost) { "Поддерживаются ссылки только с доменов VK." }

        val match = livePath.matchEntire(uri.path.orEmpty())
        if (match != null) {
            // VK Live uses the same owner/video ID as its regular video page.
            return "https://vkvideo.ru/video" + match.groupValues[1]
        }
        require(uri.path.orEmpty().isNotBlank()) { "В ссылке не найден адрес видео." }
        return URI(
            "https",
            uri.userInfo,
            host,
            uri.port.takeIf { it != 443 } ?: -1,
            uri.path,
            uri.query,
            uri.fragment
        ).toASCIIString()
    }
}
