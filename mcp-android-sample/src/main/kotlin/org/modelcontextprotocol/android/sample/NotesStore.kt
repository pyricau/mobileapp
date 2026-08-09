package org.modelcontextprotocol.android.sample

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Note(val id: Long, val text: String)

/**
 * The app's actual data, such as it is.
 *
 * A real app would use Room and would be far more interesting; the point of the sample is that
 * whatever this app already stores becomes available to an agent by writing tools against it, not
 * by exporting a database or standing up a server.
 */
class NotesStore(context: Context) {

    private val prefs = context.getSharedPreferences("notes", Context.MODE_PRIVATE)

    fun list(): List<Note> {
        val raw = prefs.getString(KEY_NOTES, null) ?: return emptyList()
        return runCatching { Json.decodeFromString<List<Note>>(raw) }.getOrDefault(emptyList())
    }

    fun add(text: String): Note {
        val notes = list()
        val note = Note(id = (notes.maxOfOrNull { it.id } ?: 0L) + 1L, text = text)
        save(notes + note)
        return note
    }

    fun remove(id: Long): Boolean {
        val notes = list()
        val remaining = notes.filterNot { it.id == id }
        if (remaining.size == notes.size) return false
        save(remaining)
        return true
    }

    fun search(query: String): List<Note> =
        list().filter { it.text.contains(query, ignoreCase = true) }

    private fun save(notes: List<Note>) {
        prefs.edit().putString(KEY_NOTES, Json.encodeToString(notes)).apply()
    }

    private companion object {
        const val KEY_NOTES = "notes"
    }
}
