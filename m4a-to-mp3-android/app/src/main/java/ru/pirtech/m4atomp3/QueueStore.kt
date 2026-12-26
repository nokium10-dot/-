package ru.pirtech.m4atomp3

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class AudioItem(
    val id: String = UUID.randomUUID().toString(),
    val uri: String,
    val name: String,
    val size: Long = 0L,
    val status: String = QueueStatus.QUEUED,
    val error: String = "",
    val outputUri: String = "",
    val originTreeUri: String? = null,
    val relativeFolder: String = "",
    val output: String = outputUri
)

object QueueStatus {
    const val QUEUED = "В очереди"
    const val PROCESSING = "Конвертируется"
    const val DONE = "Готово"
    const val FAILED = "Ошибка"
}

object QueueStore {
    private const val PREFS = "m4a_mp3_state"
    private const val QUEUE_KEY = "queue_json"
    private const val OUTPUT_TREE_KEY = "output_tree_uri"
    private const val BITRATE_KEY = "bitrate"
    private const val SAME_FOLDER_KEY = "same_folder"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): List<AudioItem> {
        val raw = prefs(context).getString(QUEUE_KEY, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val output = obj.optString("output", obj.optString("outputUri", ""))
                    add(
                        AudioItem(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            uri = obj.optString("uri"),
                            name = obj.optString("name", "audio.m4a"),
                            size = obj.optLong("size", 0L),
                            status = obj.optString("status", QueueStatus.QUEUED),
                            error = obj.optString("error", ""),
                            outputUri = output,
                            originTreeUri = obj.optString("originTreeUri").takeIf { it.isNotBlank() },
                            relativeFolder = obj.optString("relativeFolder", ""),
                            output = output
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun save(context: Context, items: List<AudioItem>) {
        val array = JSONArray()
        items.forEach { item ->
            val savedOutput = item.output.ifBlank { item.outputUri }
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("uri", item.uri)
                    put("name", item.name)
                    put("size", item.size)
                    put("status", item.status)
                    put("error", item.error)
                    put("output", savedOutput)
                    put("outputUri", savedOutput)
                    put("originTreeUri", item.originTreeUri ?: "")
                    put("relativeFolder", item.relativeFolder)
                }
            )
        }
        prefs(context).edit().putString(QUEUE_KEY, array.toString()).apply()
    }

    fun update(context: Context, id: String, transform: (AudioItem) -> AudioItem) {
        val current = load(context).toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index >= 0) {
            current[index] = transform(current[index])
            save(context, current)
        }
    }

    // Compatibility aliases used by the UI and background worker.
    fun read(context: Context): List<AudioItem> = load(context)
    fun write(context: Context, items: List<AudioItem>) = save(context, items)

    fun outputTree(context: Context): String? =
        prefs(context).getString(OUTPUT_TREE_KEY, null)

    fun setOutputTree(context: Context, uri: String?) {
        prefs(context).edit().putString(OUTPUT_TREE_KEY, uri).apply()
    }

    fun outputUri(context: Context): String? = outputTree(context)
    fun setOutputUri(context: Context, uri: String?) = setOutputTree(context, uri)

    fun bitrate(context: Context): Int =
        prefs(context).getInt(BITRATE_KEY, 320).let {
            if (it in listOf(128, 192, 256, 320)) it else 320
        }

    fun setBitrate(context: Context, value: Int) {
        prefs(context).edit().putInt(BITRATE_KEY, value).apply()
    }

    fun saveNextToOriginals(context: Context): Boolean =
        prefs(context).getBoolean(SAME_FOLDER_KEY, true)

    fun setSaveNextToOriginals(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(SAME_FOLDER_KEY, value).apply()
    }
}
