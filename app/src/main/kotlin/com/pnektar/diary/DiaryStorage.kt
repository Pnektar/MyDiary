package com.pnektar.diary

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class DiaryEntry(
    val id: Long,
    val timestamp: String,
    val title: String,
    val body: String,
    val photoPath: String? = null
)

object DiaryStorage {
    private const val FILE_NAME = "diary_entries.json"

    private fun getDiaryFile(storageDir: File): File {
        return File(storageDir, FILE_NAME)
    }

    fun loadEntries(storageDir: File): List<DiaryEntry> {
        val file = getDiaryFile(storageDir)
        if (!file.exists()) return emptyList()
        return try {
            val jsonArray = JSONArray(file.readText())
            val list = mutableListOf<DiaryEntry>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val savedPath = obj.optString("photoPath", "").ifEmpty { null }
                list.add(
                    DiaryEntry(
                        id = obj.getLong("id"),
                        timestamp = obj.getString("timestamp"),
                        title = obj.getString("title"),
                        body = obj.getString("body"),
                        photoPath = savedPath
                    )
                )
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun saveEntries(storageDir: File, entries: List<DiaryEntry>) {
        val jsonArray = JSONArray()
        for (entry in entries) {
            val obj = JSONObject()
            obj.put("id", entry.id)
            obj.put("timestamp", entry.timestamp)
            obj.put("title", entry.title)
            obj.put("body", entry.body)
            if (entry.photoPath != null) {
                obj.put("photoPath", entry.photoPath)
            }
            jsonArray.put(obj)
        }
        getDiaryFile(storageDir).writeText(jsonArray.toString())
    }

    fun deletePhoto(path: String?) {
        if (path.isNullOrBlank()) return
        val file = File(path)
        if (file.exists()) {
            file.delete()
        }
    }
}
