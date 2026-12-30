package ru.pirtech.m4atomp3

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageTargetsTest {
    @Test
    fun acceptsOnlyM4aFileNames() {
        assertTrue(M4aFilePolicy.isM4aFileName("voice.m4a"))
        assertTrue(M4aFilePolicy.isM4aFileName("VOICE.M4A"))
        assertFalse(M4aFilePolicy.isM4aFileName("voice.mp3"))
        assertFalse(M4aFilePolicy.isM4aFileName("voice.m4a.tmp"))
        assertFalse(M4aFilePolicy.isM4aFileName(null))
    }

    @Test
    fun acceptsOnlyM4aMimeTypesOrUnknownProviderType() {
        assertTrue(M4aFilePolicy.acceptsMimeType("audio/mp4"))
        assertTrue(M4aFilePolicy.acceptsMimeType("audio/x-m4a"))
        assertTrue(M4aFilePolicy.acceptsMimeType("application/x-m4a"))
        assertTrue(M4aFilePolicy.acceptsMimeType("audio/mp4; charset=binary"))
        assertTrue(M4aFilePolicy.acceptsMimeType(null))
        assertFalse(M4aFilePolicy.acceptsMimeType("audio/mpeg"))
        assertFalse(M4aFilePolicy.acceptsMimeType("video/mp4"))
    }

    @Test
    fun acceptsMp4InputOnlyForVideoMp4Files() {
        assertTrue(Mp4FilePolicy.isMp4FileName("clip.mp4"))
        assertTrue(Mp4FilePolicy.isMp4FileName("CLIP.MP4"))
        assertFalse(Mp4FilePolicy.isMp4FileName("clip.m4a"))
        assertFalse(Mp4FilePolicy.isMp4FileName("clip.mp4.tmp"))
        assertTrue(Mp4FilePolicy.acceptsMimeType("video/mp4"))
        assertTrue(Mp4FilePolicy.acceptsMimeType("video/mp4; charset=binary"))
        assertTrue(Mp4FilePolicy.acceptsMimeType(null))
        assertFalse(Mp4FilePolicy.acceptsMimeType("audio/mp4"))
    }

    @Test
    fun encodesAndDecodesFilesystemFolderTarget() {
        val path = File("/storage/emulated/0/Download").absolutePath
        val encoded = OutputTarget.encodeFileSystem(path)
        assertEquals(path, OutputTarget.fileSystemPath(encoded))
    }

    @Test
    fun doesNotTreatSafUriAsFilesystemPath() {
        assertNull(OutputTarget.fileSystemPath("content://com.android.externalstorage.documents/tree/primary%3ADocuments"))
    }
}
