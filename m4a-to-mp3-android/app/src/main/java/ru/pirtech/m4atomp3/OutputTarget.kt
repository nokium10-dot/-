package ru.pirtech.m4atomp3

import java.io.File
import java.util.Locale

internal object OutputTarget {
    private const val FILESYSTEM_PREFIX = "filesystem:"

    fun encodeFileSystem(path: String): String {
        require(path.isNotBlank()) { "Output folder path must not be blank" }
        return FILESYSTEM_PREFIX + File(path).absolutePath
    }

    fun fileSystemPath(target: String?): String? {
        if (target == null || !target.startsWith(FILESYSTEM_PREFIX)) return null
        return target.removePrefix(FILESYSTEM_PREFIX).takeIf { it.isNotBlank() }
    }
}

internal object M4aFilePolicy {
    private val supportedMimeTypes = setOf(
        "audio/mp4",
        "audio/x-m4a",
        "application/x-m4a"
    )

    fun isM4aFileName(fileName: String?): Boolean =
        !fileName.isNullOrBlank() && fileName.trim().endsWith(".m4a", ignoreCase = true)

    fun acceptsMimeType(mimeType: String?): Boolean {
        if (mimeType.isNullOrBlank()) return true
        val normalized = mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
        return normalized in supportedMimeTypes
    }
}


internal object Mp4FilePolicy {
    fun isMp4FileName(fileName: String?): Boolean =
        !fileName.isNullOrBlank() && fileName.trim().endsWith(".mp4", ignoreCase = true)

    fun acceptsMimeType(mimeType: String?): Boolean {
        if (mimeType.isNullOrBlank()) return true
        val normalized = mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
        return normalized == "video/mp4" || normalized == "application/mp4"
    }
}
