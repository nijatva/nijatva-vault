package com.nijatva.vault

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * Hands a decrypted temporary copy of one item to a viewer app, and nothing else.
 *
 * The provider is not exported: the only way in is a per-URI read grant on an
 * `ACTION_VIEW` intent, and the grant dies with that intent. Copies land in the app's
 * private cache and are wiped when the vault locks.
 */
class VaultViewProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val id = uri.lastPathSegment ?: throw FileNotFoundException("No id in $uri")
        val store = VaultStore.get(requireNotNull(context))
        if (!store.isUnlocked()) throw FileNotFoundException("Nijatva Vault is locked")

        val entry = store.find(id) ?: throw FileNotFoundException("No vault item $id")
        return try {
            val target = File(store.cacheDir, "view-$id" + extension(entry.name))
            store.open(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
            ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (e: Exception) {
            throw FileNotFoundException("Could not decrypt $id: ${e.message}")
        }
    }

    override fun getType(uri: Uri): String =
        VaultStore.get(requireNotNull(context)).find(uri.lastPathSegment ?: "")?.mime
            ?: "application/octet-stream"

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        const val AUTHORITY = "com.nijatva.vault.view"

        fun uriFor(id: String): Uri = Uri.parse("content://$AUTHORITY/item/$id")

        /** Viewers sniff the type from the suffix, so keep the user's original one. */
        private fun extension(name: String): String {
            val dot = name.lastIndexOf('.')
            if (dot < 0 || dot < name.length - 8) return ""
            val ext = name.substring(dot)
            return if (ext.drop(1).all { it.isLetterOrDigit() }) ext else ""
        }
    }
}
