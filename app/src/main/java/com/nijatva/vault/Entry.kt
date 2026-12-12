package com.nijatva.vault

import org.json.JSONObject
import java.util.Locale

/**
 * One thing in the vault: a photo, a video, a document, a note.
 *
 * The name, type and timestamp live in the encrypted index, never in a file name, so a
 * directory listing of the vault says nothing about its contents.
 */
class Entry {

    var id: String = ""
    var name: String = ""
    var mime: String = ""
    var category: String = FILE
    var size: Long = 0
    var added: Long = 0

    /** Body of a note. Stored in the encrypted index, not in a data file. */
    var text: String? = null

    val isNote: Boolean get() = category == NOTE

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("mime", mime)
        put("category", category)
        put("size", size)
        put("added", added)
        text?.let { put("text", it) }
    }

    companion object {
        const val PHOTO = "photo"
        const val VIDEO = "video"
        const val AUDIO = "audio"
        const val FILE = "file"
        const val NOTE = "note"

        fun fromJson(o: JSONObject): Entry = Entry().apply {
            id = o.optString("id")
            name = o.optString("name")
            mime = o.optString("mime")
            category = o.optString("category", FILE)
            size = o.optLong("size")
            added = o.optLong("added")
            text = if (o.has("text")) o.optString("text") else null
        }

        /** Which shelf a file belongs on, from its MIME type. */
        fun categoryFor(mime: String?): String = when {
            mime == null -> FILE
            mime.startsWith("image/") -> PHOTO
            mime.startsWith("video/") -> VIDEO
            mime.startsWith("audio/") -> AUDIO
            else -> FILE
        }

        fun categoryLabel(category: String): String = when (category) {
            PHOTO -> "Photos"
            VIDEO -> "Videos"
            AUDIO -> "Music & Audio"
            NOTE -> "Secure Notes"
            else -> "Files & Docs"
        }

        fun sizeLabel(bytes: Long): String = when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
            bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
            else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024))
        }
    }
}
