package com.digirevlabs.qrvault

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class QrOrigin { SCANNED, CREATED }

data class QrHistoryEntry(
    val id: String = UUID.randomUUID().toString(),
    val rawContent: String,
    val origin: QrOrigin,
    val isPinned: Boolean = false,
    val timestampMillis: Long = System.currentTimeMillis()
)

class QrHistoryRepository(private val context: Context) {
    private val file: File
        get() = File(context.filesDir, "qrvault_history.json")

    fun load(): List<QrHistoryEntry> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            List(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                QrHistoryEntry(
                    id = obj.getString("id"),
                    rawContent = obj.getString("rawContent"),
                    origin = runCatching { QrOrigin.valueOf(obj.optString("origin", "SCANNED")) }.getOrDefault(QrOrigin.SCANNED),
                    isPinned = obj.optBoolean("isPinned", false),
                    timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis())
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun save(entries: List<QrHistoryEntry>) {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("rawContent", e.rawContent)
                    .put("origin", e.origin.name)
                    .put("isPinned", e.isPinned)
                    .put("timestampMillis", e.timestampMillis)
            )
        }
        val tmp = File(context.filesDir, "qrvault_history.tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(file)) {
            file.writeText(arr.toString())
            tmp.delete()
        }
    }
}

class QrVaultViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = QrHistoryRepository(application)
    private val _history = MutableStateFlow(repo.load())
    val history: StateFlow<List<QrHistoryEntry>> = _history.asStateFlow()

    private fun commit(next: List<QrHistoryEntry>) {
        val sorted = next.sortedWith(compareByDescending<QrHistoryEntry> { it.isPinned }.thenByDescending { it.timestampMillis })
        _history.value = sorted
        repo.save(sorted)
    }

    fun record(raw: String, origin: QrOrigin) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val existing = _history.value.firstOrNull { it.rawContent == trimmed }
        val updated = if (existing != null) {
            listOf(existing.copy(timestampMillis = System.currentTimeMillis())) +
                _history.value.filterNot { it.id == existing.id }
        } else {
            (listOf(QrHistoryEntry(rawContent = trimmed, origin = origin)) + _history.value).take(200)
        }
        commit(updated)
    }

    fun togglePin(id: String) {
        commit(_history.value.map { if (it.id == id) it.copy(isPinned = !it.isPinned) else it })
    }

    fun delete(id: String) {
        commit(_history.value.filterNot { it.id == id })
    }

    fun clearUnpinned() {
        commit(_history.value.filter { it.isPinned })
    }
}
