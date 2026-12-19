package com.sarge.localflix.core.service

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Thread-safe watch progress persistence in JSON format with timestamp conflict resolution
 * so older playback heartbeats cannot overwrite newer progress from another screen.
 */
class ProgressStore(dataDir: File) {
    private val file = File(dataDir, "progress.json")
    private val lock = Any()
    private val entries = HashMap<String, JSONObject>()

    init {
        synchronized(lock) {
            if (file.isFile) {
                runCatching {
                    val arr = JSONArray(file.readText(Charsets.UTF_8))
                    for (i in 0 until arr.length()) {
                        val row = arr.getJSONObject(i)
                        val id = row.optString("id")
                        if (id.isNotEmpty()) entries[id] = row
                    }
                }
            }
        }
    }

    fun allJson(): JSONArray = synchronized(lock) {
        JSONArray().also { arr -> entries.values.forEach { arr.put(it) } }
    }

    fun save(key: String, seconds: Double, duration: Double, watched: Boolean, updatedAtMs: Long) {
        synchronized(lock) {
            val existingTs = entries[key]?.optLong("ts", 0L) ?: 0L
            if (updatedAtMs < existingTs) return
            val row = JSONObject()
                .put("id", key)
                .put("t", seconds)
                .put("d", duration)
                .put("w", watched)
                .put("ts", updatedAtMs)
            entries[key] = row
            val out = JSONArray()
            entries.values.forEach { out.put(it) }
            runCatching { file.writeText(out.toString(), Charsets.UTF_8) }
        }
    }
}

