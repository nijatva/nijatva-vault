package com.nijatva.vault

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** The dashboard: bridge card, six shelves, recent items. */
class VaultActivity : Activity() {

    private lateinit var store: VaultStore
    private lateinit var prefs: Prefs
    private lateinit var body: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        store = Profile.store(this)
        prefs = Prefs(this)
        if (!store.isUnlocked()) {
            startActivity(Intent(this, UnlockActivity::class.java))
            finish()
            return
        }
        setContentView(build())
    }

    override fun onResume() {
        super.onResume()
        if (!store.isUnlocked()) {
            startActivity(Intent(this, UnlockActivity::class.java))
            finish()
            return
        }
        render()
    }

    private fun build(): View {
        val root = Ui.column(this)
        root.setBackgroundColor(Ui.BG)
        val sv = ScrollView(this)
        body = Ui.column(this)
        Ui.pad(body, this, 18, 16, 18, 20)
        sv.addView(body)
        root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun render() {
        body.removeAllViews()

        // header
        val header = Ui.row(this)
        val titles = Ui.column(this)
        val titleRow = Ui.row(this)
        titleRow.addView(Ui.bold(this, "Nijatva ", 16f, Ui.TEXT))
        titleRow.addView(Ui.bold(this, "Vault", 16f, Ui.GOLD))
        titles.addView(titleRow)
        titles.addView(Ui.text(this, Profile.label(), 11f, Ui.MUTED),
            Ui.matchWrap(this).apply { topMargin = Ui.dp(this@VaultActivity, 3) })
        header.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        header.addView(icon("▦", Ui.MUTED, Ui.CARD, Ui.STROKE) {
            startActivity(Intent(this, CalcActivity::class.java))
        }, iconLp())
        header.addView(icon("⚙", Ui.MUTED, Ui.CARD, Ui.STROKE) {
            startActivity(Intent(this, SecurityActivity::class.java))
        }, iconLp())
        header.addView(icon("⚿", Ui.ROSE, Ui.alpha(Ui.ROSE, 0.10f), Ui.alpha(Ui.ROSE, 0.30f)) {
            lockNow()
        }, iconLp())
        body.addView(header, Ui.matchWrap(this))

        if (!Profile.decoy) {
            body.addView(ecosystemCard(), Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 14, this))
        }

        val shelfHeader = Ui.row(this)
        shelfHeader.addView(Ui.section(this, "All-in-one encrypted vault"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        shelfHeader.addView(Ui.text(this, "Tap to open", 10f, Ui.DIM))
        body.addView(shelfHeader, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, 18, this))

        body.addView(gridRow(
            tile("Photos", Entry.PHOTO, Ui.GOLD, "▣"),
            tile("Videos", Entry.VIDEO, Ui.ROSE, "▶"),
        ), Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10, this))
        body.addView(gridRow(
            tile("Music & Audio", Entry.AUDIO, Ui.EMERALD, "♪"),
            tile("Files & Docs", Entry.FILE, Ui.SKY, "▤"),
        ), Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10, this))
        body.addView(gridRow(
            tile("Secure Notes", Entry.NOTE, Ui.VIOLET, "≡"),
            intruderTile(),
        ), Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10, this))

        body.addView(Ui.section(this, "Recently attached items"), Ui.lp(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 20, this))

        val all = store.list(null)
        if (all.isEmpty()) {
            val empty = Ui.card(this)
            empty.addView(Ui.text(this, "Nothing sealed yet", 13f, Ui.TEXT))
            empty.addView(Ui.text(this, "Open a shelf and tap Encrypt. Anything you add is "
                + "sealed before it touches disk.", 11f, Ui.MUTED).apply {
                setPadding(0, Ui.dp(this@VaultActivity, 5), 0, 0)
            })
            body.addView(empty, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, this))
        } else {
            all.take(5).forEach { entry ->
                val row = Ui.card(this)
                row.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10))
                val line = Ui.row(this)
                val glyph = Ui.text(this, glyphFor(entry.category), 15f, colorFor(entry.category))
                glyph.setPadding(0, 0, Ui.dp(this, 12), 0)
                val col = Ui.column(this)
                col.addView(Ui.text(this, entry.name, 12f, Ui.TEXT))
                col.addView(Ui.text(this, Entry.categoryLabel(entry.category) + "  ·  "
                    + Entry.sizeLabel(entry.size) + "  ·  " + Prefs.whenLabel(entry.added), 10f, Ui.MUTED))
                line.addView(glyph)
                line.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(line)
                row.setOnClickListener { openEntry(entry) }
                body.addView(row, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 8, this))
            }
        }
    }

    // ---- pieces ---------------------------------------------------------

    private fun iconLp() = LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36)).apply {
        leftMargin = Ui.dp(this@VaultActivity, 8)
    }

    private fun icon(glyph: String, tint: Int, fill: Int, stroke: Int, action: () -> Unit): TextView =
        Ui.iconButton(this, glyph, tint, fill, stroke).apply { setOnClickListener { action() } }

    private fun ecosystemCard(): LinearLayout {
        val card = Ui.card(this)

        val top = Ui.row(this)
        val left = Ui.row(this)
        val link = Ui.text(this, "⛭", 13f, Ui.GOLD)
        link.setPadding(0, 0, Ui.dp(this, 6), 0)
        left.addView(link)
        left.addView(Ui.bold(this, "Nijatva Ecosystem Bridge", 12f, Ui.TEXT))
        top.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val installed = installedSuite()
        top.addView(Ui.pill(this, "${installed.size} apps linked", Ui.GOLD,
            Ui.alpha(Ui.GOLD, 0.15f), Ui.alpha(Ui.GOLD, 0.25f)))
        card.addView(top)

        card.addView(Ui.text(this, "Vaults inside Nijatva apps attach here over the "
            + "signature-protected provider. Nothing leaves the device.", 11f, Ui.MUTED).apply {
            setLineSpacing(Ui.dp(this@VaultActivity, 2).toFloat(), 1f)
            setPadding(0, Ui.dp(this@VaultActivity, 6), 0, Ui.dp(this@VaultActivity, 10))
        })

        val chips = Ui.row(this)
        if (installed.isEmpty()) {
            chips.addView(Ui.text(this, "No Nijatva apps installed", 10f, Ui.DIM))
        } else {
            installed.forEach { name ->
                val chip = Ui.row(this)
                chip.background = Ui.round(Ui.CARD_HI, Ui.dp(this, 8).toFloat(), Ui.STROKE,
                    Ui.dp(this, 1).toFloat())
                chip.setPadding(Ui.dp(this, 7), Ui.dp(this, 3), Ui.dp(this, 7), Ui.dp(this, 3))
                val dot = View(this)
                dot.background = Ui.round(Ui.EMERALD, Ui.dp(this, 3).toFloat())
                chip.addView(dot, LinearLayout.LayoutParams(Ui.dp(this, 6), Ui.dp(this, 6)).apply {
                    rightMargin = Ui.dp(this@VaultActivity, 5)
                })
                chip.addView(Ui.text(this, name, 10f, Ui.MUTED))
                chips.addView(chip, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = Ui.dp(this@VaultActivity, 6)
                })
            }
        }
        card.addView(chips)

        val scan = Ui.outline(this, "Scan & auto-attach app staging vaults", Ui.GOLD)
        scan.setOnClickListener {
            prefs.log("Scanned for app staging vaults")
            Toast.makeText(this, if (installed.isEmpty()) "No Nijatva apps found on this phone"
            else "${installed.size} Nijatva apps linked. They can send files straight into the vault.",
                Toast.LENGTH_LONG).show()
        }
        card.addView(scan, Ui.matchWrap(this).apply { topMargin = Ui.dp(this@VaultActivity, 10) })
        return card
    }

    private fun gridRow(a: LinearLayout, b: LinearLayout): LinearLayout {
        val row = Ui.row(this)
        row.addView(a, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        row.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
            leftMargin = Ui.dp(this@VaultActivity, 10)
        })
        return row
    }

    private fun tile(label: String, category: String, color: Int, glyph: String): LinearLayout {
        val cell = Ui.card(this)
        cell.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12))

        val badge = Ui.text(this, glyph, 15f, color)
        badge.gravity = Gravity.CENTER
        badge.background = Ui.round(Ui.CARD_HI, Ui.dp(this, 11).toFloat())
        cell.addView(badge, LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32)))

        cell.addView(Ui.bold(this, label, 12f, Ui.TEXT),
            Ui.matchWrap(this).apply { topMargin = Ui.dp(this@VaultActivity, 9) })

        val count = store.list(category).size
        cell.addView(Ui.text(this, "$count ${if (count == 1) "item" else "items"} · "
            + if (category == Entry.NOTE) "Encrypted" else "AES-256-GCM", 10f, Ui.MUTED),
            Ui.matchWrap(this).apply { topMargin = Ui.dp(this@VaultActivity, 2) })

        cell.setOnClickListener {
            startActivity(Intent(this, CategoryActivity::class.java)
                .putExtra(CategoryActivity.EXTRA_CATEGORY, category))
        }
        return cell
    }

    private fun intruderTile(): LinearLayout {
        val cell = Ui.card(this)
        cell.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12))

        val badge = Ui.text(this, "◉", 15f, Ui.TERRA)
        badge.gravity = Gravity.CENTER
        badge.background = Ui.round(Ui.CARD_HI, Ui.dp(this, 11).toFloat())
        cell.addView(badge, LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32)))

        cell.addView(Ui.bold(this, "Intruder Logs", 12f, Ui.TEXT),
            Ui.matchWrap(this).apply { topMargin = Ui.dp(this@VaultActivity, 9) })

        val alerts = intruderCount()
        cell.addView(Ui.text(this, if (alerts == 0) "No alerts · Quiet"
        else "$alerts ${if (alerts == 1) "alert" else "alerts"} · Break-in", 10f,
            if (alerts == 0) Ui.MUTED else Ui.TERRA))
        cell.setOnClickListener { startActivity(Intent(this, SecurityActivity::class.java)) }
        return cell
    }

    // ---- helpers --------------------------------------------------------

    private fun intruderCount(): Int {
        val log = prefs.logEntries()
        var n = 0
        for (i in 0 until log.length()) {
            val e = runCatching { log.getJSONObject(i).optString("e") }.getOrDefault("")
            if (e.contains("break-in", ignoreCase = true)) n++
        }
        return n
    }

    private fun installedSuite(): List<String> = SUITE.filter { (pkg, _) ->
        runCatching { packageManager.getPackageInfo(pkg, 0) }.isSuccess
    }.map { it.second }

    private fun openEntry(entry: Entry) {
        if (entry.isNote) {
            startActivity(Intent(this, NoteActivity::class.java).putExtra(NoteActivity.EXTRA_ID, entry.id))
        } else {
            startActivity(Intent(this, ViewerActivity::class.java).putExtra(ViewerActivity.EXTRA_ID, entry.id))
        }
    }

    private fun lockNow() {
        store.lock()
        prefs.log("Vault locked")
        startActivity(Intent(this, UnlockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    companion object {
        private val SUITE = listOf(
            "com.nijatva.gallery" to "Gallery",
            "com.nijatva.video" to "Video",
            "com.nijatva.music.player" to "Music",
            "com.nijatva.file" to "File Manager",
            "com.nijatva.camera" to "Camera",
            "com.nijatva.photos" to "Photos",
            "com.nijatva.notes" to "Notes",
        )

        private fun glyphFor(category: String) = when (category) {
            Entry.PHOTO -> "▣"
            Entry.VIDEO -> "▶"
            Entry.AUDIO -> "♪"
            Entry.NOTE -> "≡"
            else -> "▤"
        }

        private fun colorFor(category: String) = when (category) {
            Entry.PHOTO -> Ui.GOLD
            Entry.VIDEO -> Ui.ROSE
            Entry.AUDIO -> Ui.EMERALD
            Entry.NOTE -> Ui.VIOLET
            else -> Ui.SKY
        }
    }
}
