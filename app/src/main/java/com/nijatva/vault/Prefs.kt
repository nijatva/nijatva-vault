package com.nijatva.vault

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Settings, the two PINs, and the activity log.
 *
 * Two PINs, two vaults: the master PIN opens the real vault, the decoy PIN opens a
 * separate isolated store with its own index. Nothing here reveals which is which —
 * both are salted PBKDF2 hashes of the same shape.
 */
class Prefs(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("vault", Context.MODE_PRIVATE)

    // ---- PINs -----------------------------------------------------------

    val hasPin: Boolean get() = sp.contains("pin")

    fun setPin(pin: String) {
        put("pin", pin)
        sp.edit().putLong("pin_set_at", now()).apply()
    }

    fun checkPin(pin: String): Boolean = matches("pin", pin)

    val hasDecoyPin: Boolean get() = sp.contains("decoy")

    fun setDecoyPin(pin: String?) {
        if (pin.isNullOrEmpty()) {
            sp.edit().remove("decoy").apply()
            return
        }
        put("decoy", pin)
    }

    fun checkDecoyPin(pin: String): Boolean = matches("decoy", pin)

    private fun put(key: String, pin: String) {
        val salt = VaultCrypto.randomBytes(16)
        val hash = VaultCrypto.digest(pin, salt, PIN_ROUNDS)
        val stored = Base64.encodeToString(salt, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(hash, Base64.NO_WRAP)
        sp.edit().putString(key, stored).apply()
    }

    private fun matches(key: String, pin: String): Boolean {
        val stored = sp.getString(key, null) ?: return false
        return try {
            val parts = stored.split(":")
            val salt = Base64.decode(parts[0], Base64.NO_WRAP)
            val expected = Base64.decode(parts[1], Base64.NO_WRAP)
            MessageDigest.isEqual(expected, VaultCrypto.digest(pin, salt, PIN_ROUNDS))
        } catch (e: Exception) {
            false
        }
    }

    // ---- settings -------------------------------------------------------

    var autoLockSeconds: Int
        get() = sp.getInt("auto_lock", 60)
        set(value) = sp.edit().putInt("auto_lock", value).apply()

    var biometric: Boolean
        get() = sp.getBoolean("biometric", false)
        set(value) = sp.edit().putBoolean("biometric", value).apply()

    /** "Nijatva Vault", "Calculator", "Compass" or "Quick Notes". */
    var alias: String
        get() = sp.getString("alias", "Nijatva Vault") ?: "Nijatva Vault"
        set(value) = sp.edit().putString("alias", value).apply()

    /** Lock when the phone is placed face down. */
    var panicFlip: Boolean
        get() = sp.getBoolean("panic_flip", true)
        set(value) = sp.edit().putBoolean("panic_flip", value).apply()

    fun createdAt(): Long {
        var v = sp.getLong("created_at", 0)
        if (v == 0L) {
            v = now()
            sp.edit().putLong("created_at", v).apply()
        }
        return v
    }

    // ---- activity log ---------------------------------------------------

    fun log(event: String) {
        try {
            val log = JSONArray(sp.getString("log", "[]"))
            val row = JSONObject().put("t", now()).put("e", event)
            val next = JSONArray().put(row)
            for (i in 0 until minOf(log.length(), LOG_LIMIT - 1)) next.put(log.get(i))
            sp.edit().putString("log", next.toString()).apply()
        } catch (e: Exception) {
            // A log entry is never worth crashing the vault over.
        }
    }

    /** Newest first. Each row: {"t": epoch seconds, "e": event}. */
    fun logEntries(): JSONArray = try {
        JSONArray(sp.getString("log", "[]"))
    } catch (e: Exception) {
        JSONArray()
    }

    fun clearLog() = sp.edit().putString("log", "[]").apply()

    companion object {
        const val PIN_LENGTH = 4
        private const val PIN_ROUNDS = 120_000
        private const val LOG_LIMIT = 200

        fun whenLabel(epochSeconds: Long): String =
            SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(epochSeconds * 1000L))

        private fun now(): Long = System.currentTimeMillis() / 1000L
    }
}
