package com.nijatva.vault

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The disguise: a working calculator that happens to be the front door.
 *
 * Type the PIN and press `=` — the vault opens. Anything else is arithmetic, and the app
 * looks like a calculator to anyone glancing at the screen.
 */
class CalcActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var display: TextView
    private lateinit var history: TextView
    private var expression = ""

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        prefs = Prefs(this)
        setContentView(build())
        render("0")
    }

    private fun build(): View {
        val root = Ui.column(this)
        root.setBackgroundColor(Ui.BG)
        Ui.pad(root, this, 18, 22, 18, 16)

        val top = Ui.row(this)
        top.addView(Ui.bold(this, "Calculator", 13f, Ui.MUTED),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val back = Ui.text(this, "✕", 14f, Ui.MUTED)
        back.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), 0, Ui.dp(this, 4))
        back.setOnClickListener { finish() }
        top.addView(back)
        root.addView(top, Ui.matchWrap(this))

        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        val panel = Ui.column(this)
        panel.gravity = Gravity.END
        history = Ui.text(this, "", 11f, Ui.DIM)
        history.gravity = Gravity.END
        panel.addView(history, Ui.matchWrap(this))

        display = Ui.text(this, "0", 40f, Ui.TEXT)
        display.gravity = Gravity.END
        display.maxLines = 1
        panel.addView(display, Ui.matchWrap(this).apply { topMargin = Ui.dp(this@CalcActivity, 4) })

        root.addView(panel, Ui.matchWrap(this))
        root.addView(Ui.divider(this), Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
            Ui.dp(this, 1), 14, this))

        val rows = listOf(
            listOf("C", "⌫", "%", "÷"),
            listOf("7", "8", "9", "×"),
            listOf("4", "5", "6", "−"),
            listOf("1", "2", "3", "+"),
            listOf("±", "0", ".", "="),
        )
        for (keys in rows) {
            val row = Ui.row(this)
            for (key in keys) {
                row.addView(keyView(key), LinearLayout.LayoutParams(0, Ui.dp(this, 58), 1f))
            }
            root.addView(row, Ui.matchWrap(this).apply { topMargin = Ui.dp(this@CalcActivity, 8) })
        }
        return root
    }

    private fun keyView(key: String): View {
        val isOp = key in listOf("+", "−", "×", "÷", "%", "=")
        val color = when {
            key == "=" -> 0xFF1A1206.toInt()
            isOp -> Ui.GOLD
            else -> Ui.TEXT
        }
        return Ui.text(this, key, if (key == "=") 20f else 18f, color).apply {
            gravity = Gravity.CENTER
            background = if (key == "=") Ui.round(Ui.GOLD, Ui.dp(this@CalcActivity, 14).toFloat())
            else Ui.round(Ui.CARD, Ui.dp(this@CalcActivity, 14).toFloat(), Ui.STROKE,
                Ui.dp(this@CalcActivity, 1).toFloat())
            isClickable = true
            setOnClickListener { onKey(key) }
        }
    }

    private fun onKey(key: String) {
        when (key) {
            "C" -> {
                expression = ""
                history.text = ""
                render("0")
            }
            "⌫" -> {
                if (expression.isNotEmpty()) expression = expression.dropLast(1)
                render(expression.ifEmpty { "0" })
            }
            "=" -> evaluate()
            "±" -> {
                expression = if (expression.startsWith("-")) expression.drop(1)
                else if (expression.isNotEmpty()) "-$expression" else expression
                render(expression)
            }
            else -> {
                expression += key
                render(expression)
            }
        }
    }

    private fun render(value: String) {
        display.text = value.ifEmpty { "0" }
    }

    private fun evaluate() {
        val digits = expression.filter { it.isDigit() }
        if (digits.length == Prefs.PIN_LENGTH && tryUnlock(digits)) return

        val result = compute(expression)
        history.text = "$expression ="
        expression = result ?: ""
        render(result ?: "0")
    }

    /** Silent unlock: no toast, no flash — the vault simply appears. */
    private fun tryUnlock(pin: String): Boolean {
        val master = prefs.hasPin && prefs.checkPin(pin)
        val decoy = !master && prefs.hasDecoyPin && prefs.checkDecoyPin(pin)
        if (!master && !decoy) return false

        Profile.set(decoy)
        Thread {
            if (runCatching { Profile.store(this).unlock() }.isSuccess) {
                runOnUiThread {
                    prefs.log("Vault unlocked from the calculator")
                    startActivity(Intent(this, VaultActivity::class.java))
                    finish()
                }
            }
        }.start()
        return true
    }

    /** Left to right, with × ÷ % before + −. Enough for a disguise. */
    private fun compute(expr: String): String? {
        if (expr.isEmpty()) return null

        val numbers = ArrayList<Double>()
        val ops = ArrayList<Char>()
        val current = StringBuilder()

        var i = 0
        while (i < expr.length) {
            val ch = expr[i]
            val prevIsOp = i > 0 && isOperator(expr[i - 1])
            if (ch.isDigit() || ch == '.') {
                current.append(ch)
            } else if (ch == '-' && (i == 0 || prevIsOp)) {
                current.append(ch)
            } else {
                if (current.isEmpty()) return null
                numbers.add(current.toString().toDouble())
                current.setLength(0)
                ops.add(ch)
            }
            i++
        }
        if (current.isEmpty()) return null
        numbers.add(current.toString().toDouble())
        if (numbers.size != ops.size + 1) return null

        var index = 0
        while (index < ops.size) {
            val op = ops[index]
            if (op == '×' || op == '÷' || op == '%') {
                val a = numbers[index]
                val b = numbers[index + 1]
                if (op == '÷' && b == 0.0) return null
                val r = if (op == '×') a * b else if (op == '÷') a / b else a % b
                numbers[index] = r
                numbers.removeAt(index + 1)
                ops.removeAt(index)
            } else {
                index++
            }
        }

        var result = numbers[0]
        for (j in 0 until ops.size) {
            result = if (ops[j] == '+') result + numbers[j + 1] else result - numbers[j + 1]
        }
        return if (result == Math.rint(result) && Math.abs(result) < 1e15) {
            result.toLong().toString()
        } else {
            (Math.round(result * 1e6) / 1e6).toString()
        }
    }

    private fun isOperator(ch: Char): Boolean =
        ch == '+' || ch == '-' || ch == '×' || ch == '÷' || ch == '%'
}
