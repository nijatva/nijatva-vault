package com.nijatva.vault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import org.json.JSONArray
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The vault itself: an encrypted index plus one sealed file per item.
 *
 *     files/vault/index.nij       the item list (names, types, sizes, notes)
 *     files/vault/data/<id>.nij   one sealed file per item
 *     cache/vault-tmp/            decrypted scratch, wiped on lock
 *
 * While locked the master key is not held in memory and [list] returns nothing.
 */
class VaultStore private constructor(context: Context, suffix: String) {

    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "vault$suffix")
    private val dataDir = File(root, "data")
    private val indexFile = File(root, "index.nij")
    val cacheDir = File(appContext.cacheDir, "vault-tmp$suffix")

    private val entries = ArrayList<Entry>()
    private val thumbs: LruCache<String, Bitmap>

    private var key: SecretKey? = null
    private var loaded = false

    init {
        dataDir.mkdirs()
        cacheDir.mkdirs()
        val cacheKb = minOf(Runtime.getRuntime().maxMemory() / 1024 / 8, 32 * 1024L).toInt()
        thumbs = object : LruCache<String, Bitmap>(cacheKb) {
            override fun sizeOf(k: String, b: Bitmap): Int = b.byteCount / 1024
        }
    }

    // ---- lifecycle ------------------------------------------------------

    @Synchronized
    fun unlock() {
        if (loaded && key != null) return
        val master = VaultCrypto.masterKey()
        entries.clear()
        if (indexFile.exists()) {
            val plain = VaultCrypto.unsealBytes(indexFile.readBytes(), master)
            val arr = JSONArray(String(plain, Charsets.UTF_8))
            for (i in 0 until arr.length()) entries.add(Entry.fromJson(arr.getJSONObject(i)))
        }
        sort()
        key = master
        loaded = true
    }

    @Synchronized
    fun lock() {
        key = null
        loaded = false
        entries.clear()
        thumbs.evictAll()
        cacheDir.deleteRecursively()
        cacheDir.mkdirs()
    }

    @Synchronized
    fun isUnlocked(): Boolean = key != null && loaded

    // ---- reading --------------------------------------------------------

    @Synchronized
    fun list(category: String?): List<Entry> {
        if (!isUnlocked()) return emptyList()
        if (category.isNullOrEmpty()) return ArrayList(entries)
        return entries.filter { it.category == category }
    }

    @Synchronized
    fun count(): Int = entries.size

    @Synchronized
    fun totalBytes(): Long = entries.sumOf { it.size }

    @Synchronized
    fun find(id: String): Entry? = entries.firstOrNull { it.id == id }

    /** Decrypted stream of an item. The caller closes it. */
    fun open(entry: Entry): InputStream {
        val f = File(dataDir, entry.id + ".nij")
        if (!f.exists()) throw IOException("Missing vault file for " + entry.id)
        return VaultCrypto.unseal(FileInputStream(f), key ?: throw IOException("locked"))
    }

    /** Writes a decrypted copy into the app's private cache. */
    fun materialize(entry: Entry, target: File) {
        open(entry).use { input -> FileOutputStream(target).use { input.copyTo(it) } }
    }

    fun thumbnail(entry: Entry): Bitmap? {
        if (entry.category != Entry.PHOTO) return null
        thumbs.get(entry.id)?.let { return it }

        val tmp = File(cacheDir, "t-" + entry.id + ".jpg")
        return try {
            materialize(entry, tmp)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tmp.path, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 256) sample *= 2
            val bitmap = BitmapFactory.decodeFile(tmp.path, BitmapFactory.Options().apply {
                inSampleSize = sample
            })
            bitmap?.let { thumbs.put(entry.id, it) }
            bitmap
        } catch (e: Exception) {
            null
        } finally {
            tmp.delete()
        }
    }

    // ---- writing --------------------------------------------------------

    fun addUri(uri: Uri, name: String?, mime: String?) {
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("Could not open $uri")
        input.use { addStream(it, name, mime) }
    }

    @Synchronized
    fun addStream(input: InputStream, name: String?, mime: String?) {
        addStreamWithId(newId(), input, name, mime, System.currentTimeMillis() / 1000L)
    }

    @Synchronized
    fun addStreamWithId(id: String, input: InputStream, name: String?, mime: String?, added: Long) {
        val master = key ?: throw IllegalStateException("Vault is locked")
        val target = File(dataDir, "$id.nij")
        val part = File(dataDir, "$id.part")
        val size = try {
            val out = FileOutputStream(part)
            val written = out.use { VaultCrypto.seal(input, it, master) }
            if (!part.renameTo(target)) throw IOException("Could not finish writing $name")
            written
        } catch (e: Exception) {
            part.delete()
            throw e
        }

        val entry = Entry().apply {
            this.id = id
            this.name = name?.takeIf { it.isNotBlank() } ?: "Untitled"
            this.mime = mime?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
            this.category = Entry.categoryFor(this.mime)
            this.size = size
            this.added = added
        }
        entries.add(entry)
        sort()
        saveIndex()
    }

    @Synchronized
    fun addNote(title: String?, body: String?): Entry {
        val entry = Entry().apply {
            id = newId()
            name = title?.trim()?.takeIf { it.isNotEmpty() } ?: "Untitled note"
            mime = "text/plain"
            category = Entry.NOTE
            text = body ?: ""
            size = (body ?: "").toByteArray(Charsets.UTF_8).size.toLong()
            added = System.currentTimeMillis() / 1000L
        }
        entries.add(entry)
        sort()
        saveIndex()
        return entry
    }

    @Synchronized
    fun updateNote(entry: Entry, title: String?, body: String?) {
        entry.name = title?.trim()?.takeIf { it.isNotEmpty() } ?: "Untitled note"
        entry.text = body ?: ""
        entry.size = (body ?: "").toByteArray(Charsets.UTF_8).size.toLong()
        saveIndex()
    }

    @Synchronized
    fun delete(entry: Entry) {
        File(dataDir, entry.id + ".nij").delete()
        entries.remove(entry)
        thumbs.remove(entry.id)
        runCatching { saveIndex() }
    }

    fun exportTo(entry: Entry, out: OutputStream) {
        open(entry).use { it.copyTo(out) }
    }

    /**
     * Re-encodes an image without its metadata and replaces the stored copy.
     *
     * GPS, camera model and timestamps live in EXIF, which survives most "delete".
     * Decoding to a bitmap and encoding again drops the whole metadata block.
     */
    @Synchronized
    fun stripMetadata(entry: Entry): Boolean {
        val master = key ?: return false
        if (entry.category != Entry.PHOTO) return false

        val tmp = File(cacheDir, "strip-" + entry.id + ".jpg")
        return try {
            materialize(entry, tmp)
            val bitmap = BitmapFactory.decodeFile(tmp.path) ?: return false
            val clean = File(cacheDir, "clean-" + entry.id + ".jpg")
            FileOutputStream(clean).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }

            FileInputStream(clean).use { input ->
                val part = File(dataDir, entry.id + ".part")
                val size = FileOutputStream(part).use { VaultCrypto.seal(input, it, master) }
                val target = File(dataDir, entry.id + ".nij")
                if (!part.renameTo(target)) throw IOException("Could not replace " + entry.name)
                entry.size = size
            }
            saveIndex()
            thumbs.remove(entry.id)
            clean.delete()
            true
        } catch (e: Exception) {
            false
        } finally {
            tmp.delete()
        }
    }

    // ---- backup ---------------------------------------------------------

    /**
     * Writes one sealed archive: the index and every item, re-encrypted under a key
     * derived from [passphrase]. A Keystore key cannot move devices, so the backup
     * carries its own key material.
     */
    fun backup(out: OutputStream, passphrase: String) {
        if (!isUnlocked()) throw IllegalStateException("Vault is locked")

        val salt = VaultCrypto.randomBytes(16)
        val backupKey = VaultCrypto.passphraseKey(passphrase, salt, VaultCrypto.PBKDF2_ROUNDS)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, backupKey)

        out.write(BACKUP_MAGIC)
        out.write(salt)
        writeInt(out, VaultCrypto.PBKDF2_ROUNDS)
        out.write(cipher.iv)

        val zip = ZipOutputStream(BufferedOutputStream(CipherOutputStream(out, cipher)))
        zip.putNextEntry(ZipEntry("index.json"))
        zip.write(indexJson().toString().toByteArray(Charsets.UTF_8))
        zip.closeEntry()

        for (entry in list(null)) {
            if (entry.isNote) continue
            zip.putNextEntry(ZipEntry("data/" + entry.id))
            open(entry).use { it.copyTo(zip) }
            zip.closeEntry()
        }
        zip.finish()
        zip.close() // writes the GCM tag
    }

    /** Merges a backup into the vault. Returns how many items were added. */
    @Synchronized
    fun restore(input: InputStream, passphrase: String): Int {
        if (!isUnlocked()) throw IllegalStateException("Vault is locked")

        val magic = ByteArray(4)
        readFully(input, magic)
        if (!magic.contentEquals(BACKUP_MAGIC)) throw IOException("Not a Nijatva Vault backup")

        val salt = ByteArray(16)
        readFully(input, salt)
        val rounds = readInt(input)
        val iv = ByteArray(12)
        readFully(input, iv)

        val backupKey = VaultCrypto.passphraseKey(passphrase, salt, rounds)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, backupKey, GCMParameterSpec(128, iv))

        val zip = ZipInputStream(CipherInputStream(input, cipher))
        var index: JSONArray? = null
        val staged = LinkedHashMap<String, File>()

        while (true) {
            val entry = zip.nextEntry ?: break
            if (entry.name == "index.json") {
                val buf = ByteArrayOutputStream()
                zip.copyTo(buf)
                index = JSONArray(String(buf.toByteArray(), Charsets.UTF_8))
            } else if (entry.name.startsWith("data/")) {
                val id = entry.name.removePrefix("data/")
                val tmp = File(cacheDir, "r-$id")
                FileOutputStream(tmp).use { zip.copyTo(it) }
                staged[id] = tmp
            }
            zip.closeEntry()
        }
        zip.close()

        val arr = index ?: throw IOException("Backup has no index")
        var added = 0
        for (i in 0 until arr.length()) {
            val src = Entry.fromJson(arr.getJSONObject(i))
            if (find(src.id) != null) continue
            if (src.isNote) {
                addNote(src.name, src.text ?: "")
                added++
            } else {
                val tmp = staged[src.id] ?: continue
                FileInputStream(tmp).use { addStreamWithId(src.id, it, src.name, src.mime, src.added) }
                added++
            }
        }
        saveIndex()
        staged.values.forEach { it.delete() }
        return added
    }

    // ---- internals ------------------------------------------------------

    private fun indexJson(): JSONArray = JSONArray().apply {
        entries.forEach { put(it.toJson()) }
    }

    private fun saveIndex() {
        val master = key ?: return
        val sealed = VaultCrypto.sealBytes(indexJson().toString().toByteArray(Charsets.UTF_8), master)
        val tmp = File(root, "index.part")
        FileOutputStream(tmp).use { it.write(sealed) }
        if (!tmp.renameTo(indexFile)) throw IOException("Could not save the vault index")
    }

    private fun sort() = entries.sortByDescending { it.added }

    private fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(20)

    companion object {
        private val BACKUP_MAGIC = byteArrayOf('N'.code.toByte(), 'J'.code.toByte(),
            'B'.code.toByte(), '1'.code.toByte())

        @Volatile private var instance: VaultStore? = null
        @Volatile private var decoyInstance: VaultStore? = null

        fun get(context: Context): VaultStore = instance ?: synchronized(this) {
            instance ?: VaultStore(context, "").also { instance = it }
        }

        fun decoy(context: Context): VaultStore = decoyInstance ?: synchronized(this) {
            decoyInstance ?: VaultStore(context, "-decoy").also { decoyInstance = it }
        }

        fun forProfile(context: Context, decoy: Boolean): VaultStore =
            if (decoy) decoy(context) else get(context)

        private fun writeInt(out: OutputStream, v: Int) {
            out.write(v ushr 24 and 0xff)
            out.write(v ushr 16 and 0xff)
            out.write(v ushr 8 and 0xff)
            out.write(v and 0xff)
        }

        private fun readInt(input: InputStream): Int {
            val b = ByteArray(4)
            readFully(input, b)
            return (b[0].toInt() and 0xff shl 24) or (b[1].toInt() and 0xff shl 16) or
                (b[2].toInt() and 0xff shl 8) or (b[3].toInt() and 0xff)
        }

        private fun readFully(input: InputStream, buf: ByteArray) {
            var off = 0
            while (off < buf.size) {
                val n = input.read(buf, off, buf.size - off)
                if (n < 0) throw IOException("Truncated backup")
                off += n
            }
        }
    }
}
