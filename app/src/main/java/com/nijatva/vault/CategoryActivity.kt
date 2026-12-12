package com.nijatva.vault

import android.app.Activity
import android.app.ProgressDialog
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** One shelf: everything sealed under a single category, searchable. */
class CategoryActivity : Activity() {

    private lateinit var store: VaultStore
    private lateinit var prefs: Prefs
    private var category: String = Entry.FILE
    private var query = ""
    private lateinit var list: LinearLayout
    private lateinit var subtitle: TextView

    private val ui = Handler(Looper.getMainLooper())

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        store = Profile.store(this)
        prefs = Prefs(this)
        intent.getStringExtra(EXTRA_CATEGORY)?.let { category = it }
        if (!store.isUnlocked()) {
            finish()
            return
        }
        setContentView(build())
        render()
    }

    override fun onResume() {
        super.onResume()
        if (store.isUnlocked()) render()
    }

    private fun build(): View {
        val root = Ui.column(this)
        root.setBackgroundColor(Ui.BG)
        Ui.pad(root, this, 18, 16, 18, 0)

        val header = Ui.row(this)
        val back = Ui.text(this, "←", 17f, Ui.MUTED)
        back.gravity = Gravity.CENTER
        back.background = Ui.round(Ui.CARD, Ui.dp(this, 12).toFloat(), Ui.STROKE, Ui.dp(this, 1).toFloat())
        back.setOnClickListener { finish() }
        header.addView(back, LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36)).apply {
            rightMargin = Ui.dp(this@CategoryActivity, 10)
        })

        val titles = Ui.column(this)
        titles.addView(Ui.bold(this, Entry.categoryLabel(category), 14f, Ui.TEXT))
        subtitle = Ui.text(this, "AES-256-GCM container", 10f, Ui.MUTED)
        titles.addView(subtitle)
        header.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val encrypt = Ui.button(this, "+ Encrypt", true)
        encrypt.setOnClickListener { pick() }
        header.addView(encrypt)
        root.addView(header, Ui.matchWrap(this))

        val searchBox = Ui.row(this)
        searchBox.background = Ui.round(Ui.CARD, Ui.dp(this, 12).toFloat(), Ui.STROKE, Ui.dp(this, 1).toFloat())
        searchBox.setPadding(Ui.dp(this, 12), Ui.dp(this, 2), Ui.dp(this, 12), Ui.dp(this, 2))
        val search = EditText(this)
        search.hint = "Search encrypted files…"
        search.setHintTextColor(Ui.DIM)
        search.setTextColor(Ui.TEXT)
        search.textSize = 12f
        search.isSingleLine = true
        search.background = null
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                query = s?.toString()?.lowercase() ?: ""
                render()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        searchBox.addView(search, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(searchBox, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, 12, this))

        val sv = ScrollView(this)
        list = Ui.column(this)
        Ui.pad(list, this, 0, 12, 0, 20)
        sv.addView(list)
        root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun render() {
        list.removeAllViews()
        var shown = 0

        for (entry in store.list(category)) {
            if (query.isNotEmpty() && !entry.name.lowercase().contains(query)) continue
            shown++

            val row = Ui.card(this)
            row.setPadding(Ui.dp(this, 12), Ui.dp(this, 11), Ui.dp(this, 12), Ui.dp(this, 11))
            val line = Ui.row(this)

            val glyph = Ui.text(this, glyphFor(category), 15f, tint())
            glyph.gravity = Gravity.CENTER
            glyph.background = Ui.round(Ui.CARD_HI, Ui.dp(this, 10).toFloat())
            line.addView(glyph, LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32)).apply {
                rightMargin = Ui.dp(this@CategoryActivity, 11)
            })

            val col = Ui.column(this)
            col.addView(Ui.text(this, entry.name, 12f, Ui.TEXT))
            col.addView(Ui.text(this, "${Entry.sizeLabel(entry.size)}  ·  "
                + "${Prefs.whenLabel(entry.added)}  ·  AES-256-GCM", 10f, Ui.MUTED).apply {
                setPadding(0, Ui.dp(this@CategoryActivity, 2), 0, 0)
            })
            line.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            line.addView(Ui.text(this, "›", 16f, Ui.DIM))

            row.addView(line)
            row.setOnClickListener { open(entry) }
            list.addView(row, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8, this))
        }

        subtitle.text = "$shown ${if (shown == 1) "item" else "items"} · AES-256-GCM"

        if (shown == 0) {
            val empty = Ui.card(this)
            empty.addView(Ui.text(this, if (query.isEmpty()) "Nothing here yet" else "No match",
                13f, Ui.TEXT))
            empty.addView(Ui.text(this, if (query.isEmpty())
                "Tap Encrypt to seal a file. It is encrypted before it touches disk."
            else "Try a shorter search.", 11f, Ui.MUTED).apply {
                setPadding(0, Ui.dp(this@CategoryActivity, 5), 0, 0)
            })
            list.addView(empty, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8, this))
        }
    }

    private fun open(entry: Entry) {
        if (entry.isNote) {
            startActivity(Intent(this, NoteActivity::class.java).putExtra(NoteActivity.EXTRA_ID, entry.id))
        } else {
            startActivity(Intent(this, ViewerActivity::class.java).putExtra(ViewerActivity.EXTRA_ID, entry.id))
        }
    }

    // ---- adding ---------------------------------------------------------

    private fun pick() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        runCatching { startActivityForResult(intent, REQ_PICK) }
            .onFailure { Toast.makeText(this, "No file picker on this device", Toast.LENGTH_LONG).show() }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(req, res, data)
        if (req != REQ_PICK || res != RESULT_OK || data == null) return

        val uris = ArrayList<Uri>()
        data.clipData?.let { clip: ClipData ->
            for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri)
        } ?: data.data?.let { uris.add(it) }

        if (uris.isNotEmpty()) importFiles(uris)
    }

    private fun importFiles(uris: List<Uri>) {
        val progress = ProgressDialog(this).apply {
            setMessage("Sealing ${uris.size} ${if (uris.size == 1) "item…" else "items…"}")
            setCancelable(false)
            show()
        }
        Thread {
            var added = 0
            var problem: String? = null
            for (uri in uris) {
                try {
                    store.addUri(uri, displayName(uri), contentResolver.getType(uri))
                    added++
                } catch (e: Exception) {
                    problem = e.message
                }
            }
            val count = added
            val failure = problem
            ui.post {
                progress.dismiss()
                if (count > 0) prefs.log("Encrypted $count ${if (count == 1) "file" else "files"}")
                render()
                Toast.makeText(this, when {
                    failure != null -> "$count sealed, then: $failure"
                    count == 1 -> "1 file sealed"
                    else -> "$count files sealed"
                }, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun displayName(uri: Uri): String {
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { return it }
                }
        }
        return uri.lastPathSegment ?: "Untitled"
    }

    private fun glyphFor(cat: String) = when (cat) {
        Entry.PHOTO -> "▣"
        Entry.VIDEO -> "▶"
        Entry.AUDIO -> "♪"
        Entry.NOTE -> "≡"
        else -> "▤"
    }

    private fun tint() = when (category) {
        Entry.PHOTO -> Ui.GOLD
        Entry.VIDEO -> Ui.ROSE
        Entry.AUDIO -> Ui.EMERALD
        Entry.NOTE -> Ui.VIOLET
        else -> Ui.SKY
    }

    companion object {
        const val EXTRA_CATEGORY = "category"
        private const val REQ_PICK = 301
    }
}
