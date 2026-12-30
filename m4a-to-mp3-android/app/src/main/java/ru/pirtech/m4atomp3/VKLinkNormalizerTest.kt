package ru.pirtech.m4atomp3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VKLinkNormalizerTest {
    @Test
    fun rewritesVkLiveUrlToRegularVideoPage() {
        assertEquals(
            "https://vkvideo.ru/video-227725428_456239246",
            VKLinkNormalizer.normalize("https://vkvideo.ru/live-227725428_456239246")
        )
    }

    @Test
    fun acceptsLiveUrlWithoutScheme() {
        assertEquals(
            "https://vkvideo.ru/video-227725428_456239246",
            VKLinkNormalizer.normalize("vkvideo.ru/live-227725428_456239246")
        )
    }

    @Test
    fun preservesRegularVkVideoUrl() {
        assertEquals(
            "https://vk.com/video-227725428_456239246",
            VKLinkNormalizer.normalize("https://vk.com/video-227725428_456239246")
        )
    }

    @Test
    fun rejectsNonVkDomains() {
        assertThrows(IllegalArgumentException::class.java) {
            VKLinkNormalizer.normalize("https://example.com/video-1_2")
        }
    }
}
