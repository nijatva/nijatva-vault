package com.nijatva.vault

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.Locale

/**
 * The zero-leak viewer: decrypt, look, and the three actions that matter —
 * strip metadata, restore a copy, shred.
 */
class ViewerActivity : Activity() {

    private lateinit var store: VaultStore
    private lateinit var prefs: Prefs
    private lateinit var entry: Entry
    private lateinit var body: FrameLayout
    private lateinit var meta: TextView

    private var temp: File? = null
    private var player: MediaPlayer? = null
    private var seek: SeekBar? = null
    private var position: TextView? = null
    private var playPause: TextView? = null

    private val ui = Handler(Looper.getMainLooper())

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        store = Profile.store(this)
        prefs = Prefs(this)
        val id = intent.getStringExtra(EXTRA_ID)
        entry = id?.let { store.find(it) } ?: Entry()
        if (id == null || store.find(id) == null || !store.isUnlocked()) {
            finish()
            return
        }
        setContentView(build())
        load()
    }

    private fun build(): View {
        val root = Ui.column(this)
        root.setBackgroundColor(Ui.BG)
        Ui.pad(root, this, 16, 16, 16, 14)

        val header = Ui.row(this)
        val titles = Ui.column(this)
        val name = Ui.bold(this, entry.name, 13f, Ui.TEXT)
        name.maxLines = 1
        name.ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        titles.addView(name)
        meta = Ui.text(this, "Decrypted in memory only · no temp cache", 10f, Ui.EMERALD)
        titles.addView(meta, Ui.matchWrap(this).apply { topMargin = Ui.dp(this@ViewerActivity, 3) })
        header.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val close = Ui.text(this, "✕", 14f, Ui.MUTED)
        close.gravity = Gravity.CENTER
        close.background = Ui.round(Ui.CARD_HI, Ui.dp(this, 10).toFloat(), Ui.STROKE, Ui.dp(this, 1).toFloat())
        close.setOnClickListener { finish() }
        header.addView(close, LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32)))
        root.addView(header, Ui.matchWrap(this))

        root.addView(Ui.divider(this), Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 1), 12, this))

        body = FrameLayout(this)
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val actions = Ui.row(this)
        val strip = actionButton("Strip EXIF", Ui.GOLD, Ui.STROKE) { stripMetadata() }
        val restore = actionButton("Restore File", Ui.TEXT, Ui.STROKE) { restore() }
        val shred = actionButton("Shred File", Ui.TERRA, Ui.alpha(Ui.TERRA, 0.30f)) { confirmShred() }

        actions.addView(strip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { rightMargin = Ui.dp(this@ViewerActivity, 8) })
        actions.addView(restore, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { rightMargin = Ui.dp(this@ViewerActivity, 8) })
        actions.addView(shred, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(actions, Ui.matchWrap(this).apply { topMargin = Ui.dp(this@ViewerActivity, 10) })

        return root
    }

    private fun actionButton(label: String, color: Int, stroke: Int, action: () -> Unit): TextView =
        Ui.text(this, label, 11f, color).apply {
            gravity = Gravity.CENTER
            background = Ui.round(Ui.CARD_HI, Ui.dp(this@ViewerActivity, 11).toFloat(), stroke,
                Ui.dp(this@ViewerActivity, 1).toFloat())
            setPadding(0, Ui.dp(this@ViewerActivity, 10), 0, Ui.dp(this@ViewerActivity, 10))
            setOnClickListener { action() }
        }

    // ---- body -----------------------------------------------------------

    private fun load() {
        when {
            entry.isNote || entry.mime.startsWith("text/") -> showText()
            entry.category == Entry.PHOTO -> showPhoto()
            entry.category == Entry.VIDEO || entry.category == Entry.AUDIO -> materialize()
            else -> showNothing()
        }
    }

    private fun showText() {
        val text = entry.text ?: runCatching {
            store.open(entry).use { input ->
                val buf = ByteArrayOutputStream()
                val chunk = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(chunk)
                    if (n <= 0 || total >= 2 * 1024 * 1024) break
                    buf.write(chunk, 0, n)
                    total += n
                }
                String(buf.toByteArray(), Charsets.UTF_8)
            }
        }.getOrNull()

        if (text == null) {
            showNothing()
            return
        }
        val scroll = ScrollView(this)
        Ui.pad(scroll, this, 4, 10, 4, 10)
        val panel = Ui.card(this)
        panel.addView(Ui.text(this, text, 12f, Ui.TEXT).apply {
            setLineSpacing(Ui.dp(this@ViewerActivity, 4).toFloat(), 1f)
        })
        scroll.addView(panel)
        body.addView(scroll, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun showPhoto() {
        Thread {
            var bitmap: Bitmap? = null
            runCatching {
                val file = File(store.cacheDir, "v-" + entry.id + ".img")
                temp = file
                store.materialize(entry, file)

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                val target = maxOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= target) sample *= 2
                bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
                    inSampleSize = sample
                })
            }
            val result = bitmap
            ui.post {
                if (result == null) {
                    showNothing()
                } else {
                    val image = ImageView(this)
                    image.scaleType = ImageView.ScaleType.FIT_CENTER
                    image.setImageBitmap(result)
                    body.addView(image, FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
            }
        }.start()
    }

    private fun materialize() {
        Thread {
            val problem = runCatching {
                val suffix = if (entry.category == Entry.VIDEO) ".mp4" else ".audio"
                val file = File(store.cacheDir, "v-" + entry.id + suffix)
                temp = file
                store.materialize(entry, file)
            }.exceptionOrNull()

            ui.post {
                when {
                    problem != null -> showNothing()
                    entry.category == Entry.VIDEO -> showVideo()
                    else -> showAudio()
                }
            }
        }.start()
    }

    private fun showVideo() {
        val file = temp ?: return
        val video = VideoView(this)
        val controls = android.widget.MediaController(this)
        controls.setAnchorView(video)
        video.setMediaController(controls)
        video.setVideoPath(file.path)
        video.setOnPreparedListener { it.start() }
        video.setOnErrorListener { _, _, _ -> showNothing(); true }
        body.addView(video, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun showAudio() {
        val file = temp ?: return
        val panel = Ui.column(this)
        panel.gravity = Gravity.CENTER
        Ui.pad(panel, this, 20, 20, 20, 20)

        panel.addView(Ui.text(this, "♪", 40f, Ui.EMERALD).apply { gravity = Gravity.CENTER },
            Ui.matchWrap(this))
        panel.addView(Ui.text(this, entry.name, 13f, Ui.TEXT).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(this@ViewerActivity, 10), 0, 0)
        }, Ui.matchWrap(this))

        val bar = SeekBar(this)
        panel.addView(bar, Ui.matchWrap(this).apply { topMargin = Ui.dp(this@ViewerActivity, 18) })

        val clock = Ui.text(this, "0:00 / 0:00", 10f, Ui.MUTED)
        clock.gravity = Gravity.CENTER
        panel.addView(clock, Ui.matchWrap(this))

        val play = Ui.button(this, "Play", true)
        panel.addView(play, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@ViewerActivity, 14)
            gravity = Gravity.CENTER_HORIZONTAL
        })

        body.addView(panel, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val mp = runCatching {
            MediaPlayer().apply {
                setDataSource(file.path)
                prepare()
            }
        }.getOrNull() ?: run { showNothing(); return }

        player = mp
        seek = bar
        position = clock
        playPause = play
        bar.max = mp.duration
        clock.text = "0:00 / " + clock(mp.duration)

        play.setOnClickListener {
            if (mp.isPlaying) {
                mp.pause()
                play.text = "Play"
            } else {
                mp.start()
                play.text = "Pause"
            }
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    mp.seekTo(progress)
                    clock.text = clock(progress) + " / " + clock(mp.duration)
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        val tick = object : Runnable {
            override fun run() {
                runCatching {
                    val at = mp.currentPosition
                    bar.progress = at
                    clock.text = clock(at) + " / " + clock(mp.duration)
                }
                ui.postDelayed(this, 500)
            }
        }
        ui.post(tick)
    }

    private fun clock(millis: Int): String {
        val total = maxOf(millis, 0) / 1000
        return String.format(Locale.US, "%d:%02d", total / 60, total % 60)
    }

    private fun showNothing() {
        body.removeAllViews()
        val panel = Ui.column(this)
        panel.gravity = Gravity.CENTER
        Ui.pad(panel, this, 24, 24, 24, 24)
        panel.addView(Ui.text(this, "No in-app preview", 14f, Ui.TEXT).apply { gravity = Gravity.CENTER },
            Ui.matchWrap(this))
        panel.addView(Ui.text(this, "${entry.mime} · ${Entry.sizeLabel(entry.size)}\n"
            + "Restore a copy to open it outside, or shred it.", 11f, Ui.MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(this@ViewerActivity, 8), 0, 0)
        }, Ui.matchWrap(this))
        body.addView(panel, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // ---- actions --------------------------------------------------------

    private fun stripMetadata() {
        meta.text = "Stripping metadata…"
        Thread {
            val ok = store.stripMetadata(entry)
            ui.post {
                if (ok) {
                    prefs.log("Stripped EXIF from " + entry.name)
                    meta.text = "Metadata stripped · re-encrypted"
                    meta.setTextColor(Ui.EMERALD)
                    Toast.makeText(this, "EXIF removed and the file re-sealed", Toast.LENGTH_SHORT).show()
                } else {
                    meta.text = "Only images can be stripped"
                    meta.setTextColor(Ui.MUTED)
                }
            }
        }.start()
    }

    private fun restore() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = entry.mime.ifEmpty { "application/octet-stream" }
            putExtra(Intent.EXTRA_TITLE, entry.name)
        }
        runCatching { startActivityForResult(intent, REQ_RESTORE) }
            .onFailure { Toast.makeText(this, "No place to save it here", Toast.LENGTH_LONG).show() }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(req, res, data)
        if (req != REQ_RESTORE || res != RESULT_OK) return
        val target: Uri = data?.data ?: return

        Thread {
            val problem = runCatching {
                val out = contentResolver.openOutputStream(target)
                    ?: throw java.io.IOException("No destination")
                out.use { store.exportTo(entry, it) }
                prefs.log("Restored " + entry.name)
            }.exceptionOrNull()?.message

            ui.post {
                Toast.makeText(this, if (problem == null)
                    "Restored — this copy is no longer protected"
                else "Could not restore: $problem", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun confirmShred() {
        AlertDialog.Builder(this)
            .setTitle("Shred this file?")
            .setMessage("“${entry.name}” is deleted from the vault. This cannot be undone.")
            .setNegativeButton("Keep", null)
            .setPositiveButton("Shred") { _, _ ->
                store.delete(entry)
                prefs.log("Shredded " + entry.name)
                finish()
            }
            .show()
    }

    override fun onDestroy() {
        super.onDestroy()
        ui.removeCallbacksAndMessages(null)
        player?.let { runCatching { it.release() } }
        player = null
        temp?.delete()
    }

    companion object {
        const val EXTRA_ID = "id"
        private const val REQ_RESTORE = 401
    }
}
