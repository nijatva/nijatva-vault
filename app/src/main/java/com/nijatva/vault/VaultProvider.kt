package com.nijatva.vault

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.FileNotFoundException
import java.util.UUID

/**
 * The Vault SDK endpoint. Another Nijatva app reaches the vault through this provider
 * and never touches the master key.
 *
 *     content://com.nijatva.vault.provider/items        list
 *     content://com.nijatva.vault.provider/item/<id>    one item: read or write
 *
 * Reading opens a decrypted stream in a pipe. Writing works the other way round:
 * `insert()` reserves an id, then `openOutputStream()` on the returned URI streams
 * plaintext in and the provider seals it as it arrives.
 */
class VaultProvider : ContentProvider() {

    /** id -> (name, mime) for an insert that has not been written yet. */
    private val pending = HashMap<String, Pair<String, String>>()

    private fun store(): VaultStore = VaultStore.get(requireNotNull(context))

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val cursor = MatrixCursor(COLUMNS)
        val vault = store()
        if (!vault.isUnlocked()) return cursor // locked: the SDK sees an empty vault

        if (MATCHER.match(uri) == ITEM_CODE) {
            vault.find(uri.lastPathSegment ?: "")?.let { cursor.addRow(row(it)) }
            return cursor
        }
        vault.list(null).forEach { cursor.addRow(row(it)) }
        return cursor
    }

    private fun row(entry: Entry): Array<Any?> =
        arrayOf(entry.id, entry.name, entry.mime, entry.category, entry.size, entry.added)

    override fun insert(uri: Uri, values: ContentValues?): Uri {
        var name = values?.getAsString("name")
        var mime = values?.getAsString("mime")
        if (name.isNullOrBlank()) name = "Untitled"
        if (mime.isNullOrBlank()) mime = "application/octet-stream"

        if (!store().isUnlocked()) throw IllegalStateException("Nijatva Vault is locked")

        val id = UUID.randomUUID().toString().replace("-", "").take(20)
        synchronized(pending) { pending[id] = name to mime }
        return Uri.withAppendedPath(Uri.parse("content://$AUTHORITY/item"), id)
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        if (MATCHER.match(uri) != ITEM_CODE) return 0
        val entry = store().find(uri.lastPathSegment ?: "") ?: return 0
        store().delete(entry)
        return 1
    }

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    override fun getType(uri: Uri): String {
        if (MATCHER.match(uri) == ITEM_CODE) {
            store().find(uri.lastPathSegment ?: "")?.let { return it.mime }
        }
        return "vnd.android.cursor.dir/vnd.nijatva.vault.item"
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (MATCHER.match(uri) != ITEM_CODE) throw FileNotFoundException("Unknown vault URI $uri")
        val id = uri.lastPathSegment ?: throw FileNotFoundException("No id in $uri")
        val vault = store()
        if (!vault.isUnlocked()) throw FileNotFoundException("Nijatva Vault is locked")

        val pipe = ParcelFileDescriptor.createReliablePipe()

        if (mode.contains("w")) {
            val meta = synchronized(pending) { pending.remove(id) }
            if (meta == null) {
                pipe[0].close()
                pipe[1].close()
                throw FileNotFoundException("No pending insert for $id")
            }
            Thread({
                try {
                    ParcelFileDescriptor.AutoCloseInputStream(pipe[0]).use { input ->
                        vault.addStreamWithId(id, input, meta.first, meta.second,
                            System.currentTimeMillis() / 1000L)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Vault write failed for $id", e)
                }
            }, "vault-write").start()
            return pipe[1]
        }

        val entry = vault.find(id)
        if (entry == null) {
            pipe[0].close()
            pipe[1].close()
            throw FileNotFoundException("No vault item $id")
        }
        Thread({
            try {
                vault.open(entry).use { input ->
                    ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { input.copyTo(it) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Vault read failed for $id", e)
            }
        }, "vault-read").start()
        return pipe[0]
    }

    /**
     * `ping` answers whether the vault is installed, unlocked, and how much it holds.
     * This is how another app shows "Nijatva Vault Connected".
     */
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val out = Bundle()
        if (method == "ping") {
            val vault = store()
            out.putInt("sdk_version", SDK_VERSION)
            out.putBoolean("installed", true)
            out.putBoolean("unlocked", vault.isUnlocked())
            out.putInt("items", if (vault.isUnlocked()) vault.count() else 0)
            out.putLong("bytes", if (vault.isUnlocked()) vault.totalBytes() else 0L)
        }
        return out
    }

    companion object {
        const val AUTHORITY = "com.nijatva.vault.provider"
        const val PERMISSION = "com.nijatva.vault.permission.ACCESS_VAULT"
        const val SDK_VERSION = 1

        val ITEMS: Uri = Uri.parse("content://$AUTHORITY/items")
        val COLUMNS = arrayOf("_id", "name", "mime", "category", "size", "added")

        private const val TAG = "VaultProvider"
        private const val ITEMS_CODE = 1
        private const val ITEM_CODE = 2

        private val MATCHER = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(AUTHORITY, "items", ITEMS_CODE)
            addURI(AUTHORITY, "item/*", ITEM_CODE)
        }
    }
}
