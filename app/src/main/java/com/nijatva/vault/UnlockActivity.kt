package com.nijatva.vault

import android.app.Activity
import android.content.DialogInterface
import android.content.Intent
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The lock: a gold shield, four dots, a keypad, and nothing else.
 *
 * Two PINs open two different vaults. The second is the decoy: same shape of hash,
 * separate directory, separate index — a coerced unlock shows a believable vault
 * instead of the real one.
 */
class UnlockActivity : Activity() {

    private lateinit var prefs: Prefs
    private val entered = StringBuilder()
    private lateinit var hint: TextView
    private lateinit var dots: LinearLayout

    private var firstPin: String? = null
    private var confirming = false
    private var busy = false
    private var failed = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        prefs = Prefs(this)
        setContentView(build())
        renderDots(false)
    }

    override fun onResume() {
        super.onResume()
        if (prefs.hasPin && Profile.store(this).isUnlocked()) goToVault()
    }

    // ---- UI -------------------------------------------------------------

    private fun build(): View {
        val root = Ui.column(this)
        root.setBackgroundColor(Ui.BG)
        root.gravity = Gravity.CENTER_HORIZONTAL
        Ui.pad(root, this, 22, 26, 22, 18)

        val badge = Ui.column(this)
        badge.gravity = Gravity.CENTER
        badge.background = Ui.round(Ui.CARD, Ui.dp(this, 18).toFloat(), Ui.STROKE, Ui.dp(this, 1).toFloat())
        badge.addView(Ui.Glyph(this), LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 34)))
        root.addView(badge, LinearLayout.LayoutParams(Ui.dp(this, 56), Ui.dp(this, 56)).apply {
            topMargin = Ui.dp(this@UnlockActivity, 10)
        })

        val titleRow = Ui.row(this)
        titleRow.gravity = Gravity.CENTER
        titleRow.addView(Ui.bold(this, "Nijatva ", 18f, Ui.TEXT))
        titleRow.addView(Ui.bold(this, "Vault", 18f, Ui.GOLD))
        root.addView(titleRow, Ui.matchWrap(this).apply { topMargin = Ui.dp(this@UnlockActivity, 12) })

        val sub = Ui.text(this, "Unified Hardware-Encrypted Hub", 11f, Ui.MUTED)
        sub.gravity = Gravity.CENTER
        root.addView(sub, Ui.matchWrap(this).apply { topMargin = Ui.dp(this@UnlockActivity, 4) })

        dots = Ui.row(this)
        dots.gravity = Gravity.CENTER
        root.addView(dots, Ui.matchWrap(this).apply { topMargin = Ui.dp(this@UnlockActivity, 26) })

        hint = Ui.text(this, if (prefs.hasPin) "" else "Choose a 4-digit PIN", 11f, Ui.MUTED)
        hint.gravity = Gravity.CENTER
        root.addView(hint, Ui.matchWrap(this).apply { topMargin = Ui.dp(this@UnlockActivity, 10) })

        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        val keypad = Ui.column(this)
        val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"),
            listOf("7", "8", "9"), listOf("bio", "0", "del"))
        for (keys in rows) {
            val row = Ui.row(this)
            row.gravity = Gravity.CENTER
            for (key in keys) {
                row.addView(
                    keyView(key),
                    LinearLayout.LayoutParams(0, Ui.dp(this, 54), 1f).apply {
                        leftMargin = Ui.dp(this@UnlockActivity, 4)
                        rightMargin = Ui.dp(this@UnlockActivity, 4)
                    },
                )
            }
            keypad.addView(row, Ui.matchWrap(this).apply { topMargin = Ui.dp(this@UnlockActivity, 8) })
        }
        root.addView(keypad, Ui.matchWrap(this))

        val foot = Ui.text(this, "AES-256-GCM  ·  Keystore key  ·  No internet", 10f, Ui.DIM)
        foot.gravity = Gravity.CENTER
        root.addView(foot, Ui.matchWrap(this).apply { topMargin = Ui.dp(this@UnlockActivity, 16) })

        return root
    }

    private fun keyView(key: String): View {
        if (key == "bio") {
            if (!(prefs.hasPin && prefs.biometric && Build.VERSION.SDK_INT >= 28)) return View(this)
            return Ui.text(this, "◎", 18f, Ui.GOLD).apply {
                gravity = Gravity.CENTER
                setOnClickListener { askBiometric() }
            }
        }
        val label = if (key == "del") "⌫" else key
        return Ui.text(this, label, if (key == "del") 17f else 21f, Ui.TEXT).apply {
            gravity = Gravity.CENTER
            background = Ui.round(Ui.CARD, Ui.dp(this@UnlockActivity, 16).toFloat(), Ui.STROKE,
                Ui.dp(this@UnlockActivity, 1).toFloat())
            isClickable = true
            setOnClickListener {
                if (busy) return@setOnClickListener
                if (key == "del") {
                    if (entered.isNotEmpty()) {
                        entered.deleteCharAt(entered.length - 1)
                        renderDots(false)
                    }
                } else {
                    onDigit(key[0])
                }
            }
        }
    }

    private fun renderDots(error: Boolean) {
        dots.removeAllViews()
        repeat(Prefs.PIN_LENGTH) { i ->
            val filled = i < entered.length
            val color = if (error) Ui.TERRA else Ui.GOLD
            val dot = View(this)
            dot.background = if (filled) Ui.round(color, Ui.dp(this, 7).toFloat())
            else Ui.round(0x00000000, Ui.dp(this, 7).toFloat(), Ui.DIM, Ui.dp(this, 1.4f).toFloat())
            dots.addView(dot, LinearLayout.LayoutParams(Ui.dp(this, 13), Ui.dp(this, 13)).apply {
                leftMargin = Ui.dp(this@UnlockActivity, 9)
                rightMargin = Ui.dp(this@UnlockActivity, 9)
            })
        }
    }

    // ---- flow -----------------------------------------------------------

    private fun onDigit(digit: Char) {
        if (entered.length >= Prefs.PIN_LENGTH) return
        entered.append(digit)
        renderDots(false)
        hint.setTextColor(Ui.MUTED)
        if (entered.length == Prefs.PIN_LENGTH) submit()
    }

    private fun submit() {
        val pin = entered.toString()

        if (!prefs.hasPin) {
            if (!confirming) {
                firstPin = pin
                confirming = true
                entered.setLength(0)
                renderDots(false)
                hint.text = "Enter the same PIN again"
                return
            }
            if (pin != firstPin) {
                confirming = false
                firstPin = null
                entered.setLength(0)
                renderDots(true)
                hint.setTextColor(Ui.TERRA)
                hint.text = "The two PINs did not match"
                return
            }
            createVault(pin)
            return
        }

        busy = true
        entered.setLength(0)
        renderDots(false)
        Thread {
            val master = prefs.checkPin(pin)
            val decoy = !master && prefs.hasDecoyPin && prefs.checkDecoyPin(pin)
            if (master || decoy) {
                Profile.set(decoy)
                val ok = runCatching { Profile.store(this).unlock() }.isSuccess
                runOnUiThread {
                    busy = false
                    if (ok) {
                        failed = 0
                        prefs.log(if (decoy) "Vault unlocked (secondary)" else "Vault unlocked")
                        goToVault()
                    } else {
                        hint.setTextColor(Ui.TERRA)
                        hint.text = "Could not open the vault"
                    }
                }
                return@Thread
            }
            runOnUiThread {
                busy = false
                failed++
                renderDots(true)
                hint.setTextColor(Ui.TERRA)
                if (failed >= 3) {
                    prefs.log("Break-in alert: 3 wrong PINs")
                    hint.text = "3 wrong attempts logged"
                    failed = 0
                } else {
                    hint.text = "Wrong PIN ($failed/3)"
                }
            }
        }.start()
    }

    private fun createVault(pin: String) {
        busy = true
        hint.text = "Creating your vault…"
        Thread {
            val problem = runCatching {
                prefs.setPin(pin)
                Profile.set(false)
                VaultStore.get(this@UnlockActivity).unlock()
                prefs.createdAt()
                prefs.log("Vault created")
            }.exceptionOrNull()
            runOnUiThread {
                busy = false
                if (problem == null) goToVault()
                else {
                    hint.setTextColor(Ui.TERRA)
                    hint.text = "Could not create the vault"
                }
            }
        }.start()
    }

    private fun askBiometric() {
        if (Build.VERSION.SDK_INT < 28) return
        try {
            val prompt = BiometricPrompt.Builder(this)
                .setTitle("Unlock Nijatva Vault")
                .setSubtitle("Fingerprint")
                .setNegativeButton("Use PIN", mainExecutor, DialogInterface.OnClickListener { _, _ -> })
                .build()
            prompt.authenticate(CancellationSignal(), mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        Profile.set(false)
                        Thread {
                            val ok = runCatching { VaultStore.get(this@UnlockActivity).unlock() }.isSuccess
                            runOnUiThread {
                                if (ok) {
                                    prefs.log("Vault unlocked with fingerprint")
                                    goToVault()
                                } else {
                                    hint.setTextColor(Ui.TERRA)
                                    hint.text = "Could not open the vault"
                                }
                            }
                        }.start()
                    }

                    override fun onAuthenticationError(code: Int, message: CharSequence?) {
                        message?.let {
                            hint.setTextColor(Ui.MUTED)
                            hint.text = it.toString()
                        }
                    }
                })
        } catch (e: Exception) {
            hint.setTextColor(Ui.TERRA)
            hint.text = "Biometric unlock is not available"
        }
    }

    private fun goToVault() {
        startActivity(Intent(this, VaultActivity::class.java))
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (confirming) {
            confirming = false
            firstPin = null
            entered.setLength(0)
            renderDots(false)
            hint.text = "Choose a 4-digit PIN"
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }
}
