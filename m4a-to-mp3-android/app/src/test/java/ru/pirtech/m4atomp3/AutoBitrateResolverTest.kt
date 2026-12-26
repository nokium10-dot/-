package ru.pirtech.m4atomp3

import org.junit.Assert.assertEquals
import org.junit.Test

class AutoBitrateResolverTest {
    @Test
    fun mapsAacSourceBitrateToMp3Presets() {
        assertEquals(128, AutoBitrateResolver.choose("aac", 96_000L))
        assertEquals(128, AutoBitrateResolver.choose("aac", 128_000L))
        assertEquals(192, AutoBitrateResolver.choose("aac", 160_000L))
        assertEquals(192, AutoBitrateResolver.choose("aac", 192_000L))
        assertEquals(256, AutoBitrateResolver.choose("aac", 256_000L))
        assertEquals(320, AutoBitrateResolver.choose("aac", 320_000L))
    }

    @Test
    fun losslessSourcesUseMaximumMp3Preset() {
        assertEquals(320, AutoBitrateResolver.choose("alac", 900_000L))
        assertEquals(320, AutoBitrateResolver.choose("flac", null))
        assertEquals(320, AutoBitrateResolver.choose("pcm_s16le", 1_411_200L))
    }

    @Test
    fun missingOrInvalidBitrateUsesBalancedPreset() {
        assertEquals(192, AutoBitrateResolver.choose("aac", null))
        assertEquals(192, AutoBitrateResolver.choose("aac", 0L))
        assertEquals(192, AutoBitrateResolver.choose(null, null))
    }

    @Test
    fun codecMatchingIsCaseInsensitive() {
        assertEquals(320, AutoBitrateResolver.choose("ALAC", 700_000L))
        assertEquals(320, AutoBitrateResolver.choose("PCM_S24LE", 2_304_000L))
    }
}
