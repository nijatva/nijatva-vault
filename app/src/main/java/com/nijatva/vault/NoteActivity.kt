package com.nijatva.vault

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** A private note. The text lives in the encrypted index, never in a file. */
class NoteActivity : Activity() {

    private lateinit var store: VaultStore
    private lateinit var prefs: Prefs
    private var entry: Entry? = null
    private lateinit var title: EditText
    private lateinit var body: EditText

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        store = Profile.store(this)
        prefs = Prefs(this)
        if (!store.isUnlocked()) {
            finish()
            return
        }
        intent.getStringExtra(EXTRA_ID)?.let { entry = store.find(it) }
        setContentView(build())
        entry?.let {
            title.setText(it.name)
            body.setText(it.text ?: "")
        }
    }

    private fun build(): View {
        val root = Ui.column(this)
        root.setBackgroundColor(Ui.BG)
        Ui.pad(root, this, 20, 22, 20, 22)

        val header = Ui.row(this)
        val back = Ui.text(this, "‹  Back", 13f, Ui.MUTED)
        back.setPadding(0, Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6))
        back.setOnClickListener { finish() }
        header.addView(back, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val save = Ui.text(this, "Save", 13f, Ui.GOLD).apply {
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(Ui.dp(this@NoteActivity, 12), Ui.dp(this@NoteActivity, 6), 0,
                Ui.dp(this@NoteActivity, 6))
            setOnClickListener { save() }
        }
        header.addView(save)
        root.addView(header, Ui.matchWrap(this))

        title = EditText(this).apply {
            hint = "Title"
            setHintTextColor(Ui.alpha(Ui.MUTED, 0.7f))
            setTextColor(Ui.TEXT)
            textSize = 20f
            background = null
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        root.addView(title, Ui.matchWrap(this).apply { topMargin = Ui.dp(this@NoteActivity, 12) })

        root.addView(Ui.divider(this), Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 1), 10, this))

        body = EditText(this).apply {
            hint = "Write freely. Only you can read this."
            setHintTextColor(Ui.alpha(Ui.MUTED, 0.7f))
            setTextColor(Ui.TEXT)
            textSize = 15f
            background = null
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setLineSpacing(Ui.dp(this@NoteActivity, 5).toFloat(), 1f)
        }
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val foot = Ui.text(this, entry?.let { "Edited " + Prefs.whenLabel(it.added) }
        ?: "New note · stored encrypted in the vault index", 10f, Ui.alpha(Ui.MUTED, 0.75f))
        foot.gravity = Gravity.CENTER
        root.addView(foot, Ui.matchWrap(this).apply { topMargin = Ui.dp(this@NoteActivity, 10) })

        return root
    }

    private fun save() {
        val t = title.text.toString()
        val b = body.text.toString()
        if (t.isBlank() && b.isBlank()) {
            finish()
            return
        }
        runCatching {
            entry?.let {
                store.updateNote(it, t, b)
                prefs.log("Edited a note")
            } ?: run {
                store.addNote(t, b)
                prefs.log("Wrote a note")
            }
        }.onSuccess { finish() }
            .onFailure { Toast.makeText(this, "Could not save: ${it.message}", Toast.LENGTH_LONG).show() }
    }

    companion object {
        const val EXTRA_ID = "id"
    }
}
