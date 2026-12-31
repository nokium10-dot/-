package ru.pirtech.m4atomp3

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.widget.Toast
import java.io.File

internal fun openOutputFolder(context: Context, output: String) {
    if (output.isBlank()) {
        Toast.makeText(context, "Путь к готовому файлу не сохранён.", Toast.LENGTH_SHORT).show()
        return
    }

    val outputUri = Uri.parse(output)
    val initialTree = runCatching {
        when {
            outputUri.scheme == "content" && outputUri.authority?.contains("documents", true) == true -> {
                val authority = outputUri.authority ?: return@runCatching null
                val treeId = runCatching { DocumentsContract.getTreeDocumentId(outputUri) }.getOrNull()
                val documentId = runCatching { DocumentsContract.getDocumentId(outputUri) }.getOrNull()
                val folderId = treeId ?: documentId?.substringBeforeLast('/', missingDelimiterValue = "")
                    ?.takeIf { it.isNotBlank() }
                folderId?.let { DocumentsContract.buildTreeDocumentUri(authority, it) }
            }
            outputUri.scheme == "content" -> {
                val relativePath = context.contentResolver.query(
                    outputUri, arrayOf(MediaStore.MediaColumns.RELATIVE_PATH), null, null, null
                )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                relativePath?.trim('/')?.takeIf { it.isNotBlank() }?.let {
                    DocumentsContract.buildTreeDocumentUri("com.android.externalstorage.documents", "primary:$it")
                }
            }
            else -> {
                val path = when {
                    outputUri.scheme == "file" -> outputUri.path
                    output.startsWith("/") -> output
                    else -> null
                }
                val parent = path?.let { File(it).parentFile?.canonicalFile }
                val storageRoot = Environment.getExternalStorageDirectory().canonicalFile
                if (parent != null && parent.path.startsWith(storageRoot.path)) {
                    val relative = parent.path.removePrefix(storageRoot.path).trimStart('/')
                    DocumentsContract.buildTreeDocumentUri(
                        "com.android.externalstorage.documents",
                        if (relative.isBlank()) "primary:" else "primary:$relative"
                    )
                } else null
            }
        }
    }.getOrNull()

    try {
        val intent = if (initialTree != null) {
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialTree)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(outputUri, "audio/mpeg")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        context.startActivity(intent)
    } catch (error: Exception) {
        Toast.makeText(context, "Не удалось открыть папку: ${error.message ?: "проводник недоступен"}", Toast.LENGTH_LONG).show()
    }
}
