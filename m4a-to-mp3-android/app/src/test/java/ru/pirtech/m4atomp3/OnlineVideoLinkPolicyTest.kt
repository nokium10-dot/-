package ru.pirtech.m4atomp3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OnlineVideoLinkPolicyTest {
    @Test
    fun acceptsYoutubeWatchAndShortLinks() {
        assertEquals(
            OnlineVideoPlatform.YOUTUBE,
            OnlineVideoLinkPolicy.normalize("https://www.youtube.com/watch?v=abc123").platform
        )
        assertEquals(
            "https://youtu.be/abc123",
            OnlineVideoLinkPolicy.normalize("http://youtu.be/abc123").url
        )
    }

    @Test
    fun acceptsRutubeLinksAndSubdomains() {
        assertEquals(
            OnlineVideoPlatform.RUTUBE,
            OnlineVideoLinkPolicy.normalize("https://rutube.ru/video/example/").platform
        )
        assertEquals(
            OnlineVideoPlatform.RUTUBE,
            OnlineVideoLinkPolicy.normalize("https://m.rutube.ru/video/example/").platform
        )
    }

    @Test
    fun keepsVkLiveNormalization() {
        val link = OnlineVideoLinkPolicy.normalize("https://vkvideo.ru/live-123_456")
        assertEquals(OnlineVideoPlatform.VK, link.platform)
        assertEquals("https://vkvideo.ru/video-123_456", link.url)
    }

    @Test
    fun rejectsUnknownHostsAndUnsafeSchemes() {
        assertThrows(IllegalArgumentException::class.java) {
            OnlineVideoLinkPolicy.normalize("https://example.com/video")
        }
        assertThrows(IllegalArgumentException::class.java) {
            OnlineVideoLinkPolicy.normalize("ftp://youtube.com/video")
        }
        assertThrows(IllegalArgumentException::class.java) {
            OnlineVideoLinkPolicy.normalize("https://user:pass@youtube.com/video")
        }
    }
}
