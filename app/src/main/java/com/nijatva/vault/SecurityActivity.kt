package com.nijatva.vault

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.InputStream
import java.io.OutputStream

/** Security, disguise and backup — the prototype's settings sheet. */
class SecurityActivity : Activity() {

    private lateinit var store: VaultStore
    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private var pendingPassphrase: String? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        store = Profile.store(this)
        prefs = Prefs(this)
        if (!store.isUnlocked()) {
            finish()
            return
        }
        setContentView(build())
    }

    override fun onResume() {
        super.onResume()
        if (store.isUnlocked()) refresh()
    }

    private fun build(): View {
        val root = Ui.column(this)
        root.setBackgroundColor(Ui.BG)

        val header = Ui.row(this)
        Ui.pad(header, this, 18, 18, 18, 8)
        val back = Ui.text(this, "←", 17f, Ui.MUTED)
        back.setPadding(0, Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4))
        back.setOnClickListener { finish() }
        header.addView(back)
        header.addView(Ui.bold(this, "Security, Disguise & Backup", 14f, Ui.TEXT),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(header, Ui.matchWrap(this))

        val sv = ScrollView(this)
        content = Ui.column(this)
        Ui.pad(content, this, 18, 4, 18, 24)
        sv.addView(content)
        root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun refresh() {
        content.removeAllViews()

        // disguise
        val disguise = Ui.card(this)
        disguise.addView(Ui.bold(this, "App Icon & Name Disguise", 12f, Ui.TEXT))
        disguise.addView(Ui.text(this, "Active alias: ${prefs.alias}", 11f, Ui.GOLD).apply {
            setPadding(0, Ui.dp(this@SecurityActivity, 4), 0, Ui.dp(this@SecurityActivity, 10))
        })

        val aliases = Ui.row(this)
        for ((label, component) in ALIASES) {
            val on = label == prefs.alias
            val chip = Ui.text(this, shortName(label), 10f, if (on) Ui.GOLD else Ui.TEXT)
            chip.gravity = Gravity.CENTER
            chip.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8))
            chip.background = if (on)
                Ui.round(Ui.alpha(Ui.GOLD, 0.15f), Ui.dp(this, 11).toFloat(),
                    Ui.alpha(Ui.GOLD, 0.40f), Ui.dp(this, 1).toFloat())
            else Ui.round(Ui.CARD_HI, Ui.dp(this, 11).toFloat(), Ui.STROKE, Ui.dp(this, 1).toFloat())
            chip.setOnClickListener { applyAlias(label, component) }
            aliases.addView(chip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = Ui.dp(this@SecurityActivity, 6) })
        }
        disguise.addView(aliases)
        content.addView(disguise, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, 10, this))

        // panic flip
        val panic = Ui.card(this)
        val panicRow = Ui.row(this)
        val panicText = Ui.column(this)
        panicText.addView(Ui.bold(this, "Face-Down Panic Lock", 12f, Ui.TEXT))
        panicText.addView(Ui.text(this, "Locks the vault when the phone is placed face down", 10f, Ui.MUTED))
        panicRow.addView(panicText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val toggle = Ui.text(this, if (prefs.panicFlip) "ON" else "OFF", 11f,
            if (prefs.panicFlip) Ui.GOLD else Ui.MUTED)
        toggle.typeface = android.graphics.Typeface.DEFAULT_BOLD
        toggle.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 10), Ui.dp(this, 5))
        toggle.background = Ui.round(Ui.CARD_HI, Ui.dp(this, 8).toFloat(), Ui.STROKE, Ui.dp(this, 1).toFloat())
        toggle.setOnClickListener {
            prefs.panicFlip = !prefs.panicFlip
            refresh()
        }
        panicRow.addView(toggle)
        panic.addView(panicRow)
        content.addView(panic, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, 10, this))

        // flag secure
        val secure = Ui.card(this)
        val secureRow = Ui.row(this)
        val secureText = Ui.column(this)
        secureText.addView(Ui.bold(this, "Screenshot & Recents Block", 12f, Ui.TEXT))
        secureText.addView(Ui.text(this, "FLAG_SECURE enforced on every screen", 10f, Ui.MUTED))
        secureRow.addView(secureText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        secureRow.addView(Ui.pill(this, "ACTIVE", Ui.EMERALD, Ui.alpha(Ui.EMERALD, 0.15f),
            Ui.alpha(Ui.EMERALD, 0.30f)))
        secure.addView(secureRow)
        content.addView(secure, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, 10, this))

        // backup
        val backup = Ui.card(this)
        backup.addView(Ui.bold(this, "Encrypted Offline Backup (.nvault)", 12f, Ui.TEXT))
        backup.addView(Ui.text(this, "One sealed file, protected by a passphrase you choose. "
            + "A device key cannot travel, so the passphrase is the only way back in.",
            10f, Ui.MUTED).apply {
            setPadding(0, Ui.dp(this@SecurityActivity, 4), 0, Ui.dp(this@SecurityActivity, 10))
        })

        val export = Ui.button(this, "Export .nvault archive", true)
        export.setOnClickListener { startBackup() }
        backup.addView(export, Ui.matchWrap(this))

        val restore = Ui.text(this, "Restore from a backup", 11f, Ui.MUTED)
        restore.setPadding(0, Ui.dp(this, 12), 0, 0)
        restore.setOnClickListener { startRestore() }
        backup.addView(restore)
        content.addView(backup, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, 10, this))

        // locking
        val locking = Ui.card(this)
        locking.addView(Ui.bold(this, "Locking", 12f, Ui.TEXT))
        locking.addView(row("Auto-lock", autoLockLabel()) { chooseAutoLock() })
        locking.addView(Ui.divider(this))
        locking.addView(row("Fingerprint unlock", if (prefs.biometric) "On" else "Off") {
            prefs.biometric = !prefs.biometric
            refresh()
        })
        locking.addView(Ui.divider(this))
        locking.addView(row("Change PIN", null) { changePin("pin", "Change PIN") })
        locking.addView(Ui.divider(this))
        locking.addView(row("Decoy PIN", if (prefs.hasDecoyPin) "Set" else "Not set") {
            changePin("decoy", "Decoy PIN")
        })
        content.addView(locking, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, 10, this))

        // log
        val logCard = Ui.card(this)
        logCard.addView(Ui.bold(this, "Activity log", 12f, Ui.TEXT))
        val log = prefs.logEntries()
        if (log.length() == 0) {
            logCard.addView(Ui.text(this, "Nothing recorded yet.", 10f, Ui.MUTED).apply {
                setPadding(0, Ui.dp(this@SecurityActivity, 6), 0, 0)
            })
        } else {
            for (i in 0 until minOf(log.length(), 8)) {
                val o = runCatching { log.getJSONObject(i) }.getOrNull() ?: continue
                val r = Ui.row(this)
                r.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6))
                r.addView(Ui.text(this, o.optString("e"), 11f, Ui.TEXT),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                r.addView(Ui.text(this, Prefs.whenLabel(o.optLong("t")), 10f, Ui.MUTED))
                logCard.addView(r)
            }
            val clear = Ui.text(this, "Clear the log", 10f, Ui.MUTED)
            clear.setPadding(0, Ui.dp(this, 10), 0, 0)
            clear.setOnClickListener {
                prefs.clearLog()
                refresh()
            }
            logCard.addView(clear)
        }
        content.addView(logCard, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, 10, this))
    }

    private fun row(label: String, value: String?, action: () -> Unit): LinearLayout {
        val r = Ui.row(this)
        r.setPadding(Ui.dp(this, 2), Ui.dp(this, 12), Ui.dp(this, 2), Ui.dp(this, 12))
        r.addView(Ui.text(this, label, 13f, Ui.TEXT),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        value?.let {
            val v = Ui.text(this, it, 12f, Ui.MUTED)
            v.gravity = Gravity.END
            r.addView(v)
        }
        r.isClickable = true
        r.setOnClickListener { action() }
        return r
    }

    private fun shortName(alias: String) = when (alias) {
        "Nijatva Vault" -> "Vault"
        "Quick Notes" -> "Notes"
        else -> alias
    }

    // ---- disguise -------------------------------------------------------

    /**
     * Switches the launcher entry between the real name and a cover name by enabling
     * exactly one alias component. The app is never left with no launcher icon.
     */
    private fun applyAlias(label: String, component: String) {
        val pm = packageManager
        for ((_, target) in ALIASES) {
            val cn = ComponentName(this, target)
            val state = if (target == component) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            runCatching { pm.setComponentEnabledSetting(cn, state, PackageManager.DONT_KILL_APP) }
                .onFailure {
                    Toast.makeText(this, "Could not switch the icon: ${it.message}", Toast.LENGTH_LONG).show()
                    return
                }
        }
        prefs.alias = label
        prefs.log("Disguise set to $label")
        refresh()
        Toast.makeText(this, "Launcher icon is now “$label”", Toast.LENGTH_SHORT).show()
    }

    // ---- pin ------------------------------------------------------------

    private fun changePin(key: String, title: String) {
        val box = Ui.column(this)
        Ui.pad(box, this, 20, 6, 20, 0)
        val field = EditText(this).apply {
            hint = "4 digits"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setTextColor(Ui.TEXT)
            setHintTextColor(Ui.MUTED)
            isSingleLine = true
        }
        box.addView(field)
        if (key == "decoy") {
            box.addView(Ui.text(this, "This PIN opens a separate, empty vault. "
                + "Leave it blank to remove the decoy.", 10f, Ui.MUTED).apply {
                setPadding(0, Ui.dp(this@SecurityActivity, 8), 0, 0)
            })
        }

        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val pin = field.text.toString()
                if (pin.isEmpty() && key == "decoy") {
                    prefs.setDecoyPin(null)
                    prefs.log("Decoy vault removed")
                    refresh()
                    return@setPositiveButton
                }
                if (pin.length != Prefs.PIN_LENGTH) {
                    Toast.makeText(this, "The PIN must be 4 digits", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                if (key == "decoy") {
                    prefs.setDecoyPin(pin)
                    prefs.log("Decoy PIN set")
                } else {
                    prefs.setPin(pin)
                    prefs.log("PIN changed")
                }
                refresh()
                Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun autoLockLabel(): String {
        val s = prefs.autoLockSeconds
        return when {
            s <= 0 -> "As soon as you leave"
            s < 60 -> "$s seconds"
            else -> "${s / 60} ${if (s == 60) "minute" else "minutes"}"
        }
    }

    private fun chooseAutoLock() {
        val values = intArrayOf(0, 30, 60, 300)
        val labels = arrayOf("As soon as you leave", "After 30 seconds", "After 1 minute",
            "After 5 minutes")
        val checked = values.indexOf(prefs.autoLockSeconds).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Lock the vault")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                prefs.autoLockSeconds = values[which]
                dialog.dismiss()
                refresh()
            }
            .show()
    }

    // ---- backup ---------------------------------------------------------

    private fun startBackup() {
        val box = Ui.column(this)
        Ui.pad(box, this, 20, 6, 20, 0)
        val field = EditText(this).apply {
            hint = "Passphrase, 8+ characters"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(Ui.TEXT)
            setHintTextColor(Ui.MUTED)
        }
        box.addView(field)

        AlertDialog.Builder(this)
            .setTitle("Protect the backup")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue") { _, _ ->
                val value = field.text.toString()
                if (value.length < 8) {
                    Toast.makeText(this, "Use at least eight characters", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                pendingPassphrase = value
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/octet-stream"
                    putExtra(Intent.EXTRA_TITLE, "nijatva-vault.nvault")
                }
                runCatching { startActivityForResult(intent, REQ_BACKUP) }
                    .onFailure { Toast.makeText(this, "No place to save it", Toast.LENGTH_LONG).show() }
            }
            .show()
    }

    private fun startRestore() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        runCatching { startActivityForResult(intent, REQ_RESTORE) }
            .onFailure { Toast.makeText(this, "No file picker on this device", Toast.LENGTH_LONG).show() }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(req, res, data)
        if (res != RESULT_OK) return
        val uri: Uri = data?.data ?: return

        when (req) {
            REQ_BACKUP -> {
                val pass = pendingPassphrase ?: return
                pendingPassphrase = null
                Thread {
                    val problem = runCatching {
                        val out: OutputStream = contentResolver.openOutputStream(uri)
                            ?: throw java.io.IOException("No destination")
                        out.use { store.backup(it, pass) }
                        prefs.log("Backup written")
                    }.exceptionOrNull()?.message
                    runOnUiThread {
                        Toast.makeText(this, if (problem == null) "Backup saved"
                        else "Backup failed: $problem", Toast.LENGTH_LONG).show()
                        refresh()
                    }
                }.start()
            }
            REQ_RESTORE -> {
                val box = Ui.column(this)
                Ui.pad(box, this, 20, 6, 20, 0)
                val field = EditText(this).apply {
                    hint = "Backup passphrase"
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                    setTextColor(Ui.TEXT)
                    setHintTextColor(Ui.MUTED)
                }
                box.addView(field)
                AlertDialog.Builder(this)
                    .setTitle("Open the backup")
                    .setView(box)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Restore") { _, _ -> restore(uri, field.text.toString()) }
                    .show()
            }
        }
    }

    private fun restore(uri: Uri, passphrase: String) {
        Thread {
            var added = 0
            val problem = runCatching {
                val input: InputStream = contentResolver.openInputStream(uri)
                    ?: throw java.io.IOException("Could not open the backup")
                input.use { added = store.restore(it, passphrase) }
                prefs.log("Restored $added items")
            }.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }

            runOnUiThread {
                Toast.makeText(this, if (problem == null) "Restored $added items"
                else "Restore failed: $problem", Toast.LENGTH_LONG).show()
                refresh()
            }
        }.start()
    }

    companion object {
        private const val REQ_BACKUP = 501
        private const val REQ_RESTORE = 502

        private val ALIASES = listOf(
            "Nijatva Vault" to "com.nijatva.vault.UnlockActivity",
            "Calculator" to "com.nijatva.vault.AliasCalc",
            "Compass" to "com.nijatva.vault.AliasCompass",
            "Quick Notes" to "com.nijatva.vault.AliasNotes",
        )
    }
}
