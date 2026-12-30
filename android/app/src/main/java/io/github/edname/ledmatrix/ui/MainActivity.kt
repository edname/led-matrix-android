package io.github.edname.ledmatrix.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.edname.ledmatrix.anim.Border
import io.github.edname.ledmatrix.anim.Gif
import io.github.edname.ledmatrix.anim.PhotoGif
import io.github.edname.ledmatrix.anim.Picture
import io.github.edname.ledmatrix.anim.Sound
import io.github.edname.ledmatrix.anim.TextAnim
import io.github.edname.ledmatrix.anim.Visuals
import io.github.edname.ledmatrix.audio.Mic
import io.github.edname.ledmatrix.ble.LedLink
import io.github.edname.ledmatrix.proto.CoolLed
import io.github.edname.ledmatrix.proto.Loy
import java.util.concurrent.Executors

/**
 * One screen: connection status on top, five tabs at the bottom – Draw, GIFs, Text, Music, Settings. Views are built in code.
 * On the Draw tab the phone may be turned sideways: the canvas then fills the screen (big drawing mode).
 */
class MainActivity : Activity(), LedLink.Listener {

    private lateinit var link: LedLink
    private lateinit var status: TextView
    private lateinit var connectBtn: Button
    private lateinit var content: FrameLayout
    private lateinit var draw: DrawView
    private lateinit var drawHint: TextView
    /** Upload progress, above the pages: visible on every tab and however far a page is scrolled. */
    private lateinit var progress: ProgressBar
    private lateinit var progressText: TextView
    private lateinit var textField: EditText
    private lateinit var textPreview: FramesView
    private var textFrames: List<ByteArray> = emptyList()
    private var effect = TextAnim.Effect.FLY
    private var textColor = RAINBOW
    private var border = Border.NONE
    private var borderColor = 0
    private var speed = 1
    private lateinit var lightBar: SeekBar
    private lateinit var lightText: TextView
    private lateinit var infoText: TextView
    private val tabs = mutableListOf<Button>()
    private val pages = mutableListOf<View>()
    private var busy = false
    private lateinit var root: LinearLayout
    private lateinit var drawHolder: FrameLayout
    private var bigRoot: View? = null
    private var isBig = false
    private var currentTab = 1
    private val swatches = mutableListOf<Pair<View, Int>>()
    private val brushButtons = mutableListOf<Button>()
    private val fillButtons = mutableListOf<Button>()
    private var outlinePage = -1

    private val bg = 0xFF0E1020.toInt()
    private val card = 0xFF1A1D33.toInt()
    private val accent = 0xFF4FC3F7.toInt()

    /** Something in the Store: a GIF file, or a sign made from a word the user can change. */
    private sealed class Item(val id: String, val title: String)
    private class Movie(id: String, title: String, val file: String) : Item(id, title)
    private class Sign(id: String, title: String, val word: String, val effect: TextAnim.Effect, val color: Int,
                       val border: Border, val borderColor: Int) : Item(id, title)

    private val store = listOf(
        Sign("open", "🟢  Blinking sign", "OPEN", TextAnim.Effect.BLINK, 4, Border.SWAP, 0),
        Sign("sale", "🏷️  Sale sign", "SALE", TextAnim.Effect.STEADY, 3, Border.STRIPES, 2),
        Sign("welcome", "🌈  Rainbow sign", "WELCOME", TextAnim.Effect.SCROLL, RAINBOW, Border.STRIPES, 5),
        Movie("bedtime", "Christmas bedtime story", "bedtime-96x20.gif"),
        Movie("snowman", "Snowman's Christmas", "snowman-christmas-96x20.gif"),
        Movie("rainbow", "Rainbow", "test-96x20.gif"),
    )
    private val firstItems = listOf("bedtime", "snowman", "rainbow")
    private val palette = intArrayOf(
        0xFF0000, 0xFF7A00, 0xFFD800, 0x00D040, 0x00B0FF, 0x2040FF, 0xA040FF, 0xFF40B0, 0xFFFFFF, 0x8B4A1C,
    )

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
    private fun round(color: Int, r: Int = 14) = GradientDrawable().apply { setColor(color); cornerRadius = dp(r).toFloat() }
    private fun text(s: String, size: Float = 16f, color: Int = Color.WHITE) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
    }
    private fun button(s: String, color: Int = accent, onClick: () -> Unit) = Button(this).apply {
        text = s; isAllCaps = false; textSize = 16f; isSingleLine = true; setTextColor(Color.BLACK); background = round(color)
        setPadding(dp(16), dp(10), dp(16), dp(10)); setOnClickListener { onClick() }
    }
    private fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, top: Int = 0) =
        LinearLayout.LayoutParams(w, h).apply { topMargin = dp(top) }
    private fun weight(h: Int, start: Int = 0, end: Int = 0) =
        LinearLayout.LayoutParams(0, dp(h), 1f).apply { marginStart = dp(start); marginEnd = dp(end) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        link = LedLink(this, this)

        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg); fitsSystemWindows = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        // Status only: a child cannot disconnect by accident. Tapping it reconnects; Connect/Disconnect is on the Settings tab.
        status = text("", 15f).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(0, dp(6), 0, dp(6))
            setOnClickListener { if (link.state == LedLink.State.IDLE) onConnectClick() }
        }
        top.addView(status)
        root.addView(top)
        progressText = text("", 15f).apply { setPadding(dp(16), 0, dp(16), dp(4)); visibility = View.GONE }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; visibility = View.GONE; setPadding(dp(16), 0, dp(16), dp(8))
        }
        root.addView(progressText); root.addView(progress, lp())

        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        pages += drawPage(); pages += moviePage(); pages += textPage(); pages += musicPage(); pages += stripPage()
        pages.forEach { content.addView(it); it.visibility = View.GONE }

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        TABS.forEachIndexed { i, (icon, name) ->
            val b = Button(this).apply {
                text = "$icon\n$name"; isAllCaps = false; textSize = 13f; maxLines = 2; setTextColor(Color.WHITE); background = round(card)
                setPadding(0, 0, 0, 0)
                setOnClickListener { showTab(i) }
            }
            tabs += b
            bar.addView(b, weight(56, 3, 3))
        }
        root.addView(bar)
        setContentView(root)
        applyTabs()
        showTab(firstTab())
        onState(LedLink.State.IDLE, null, null)
        onConnectClick()
    }

    override fun onStop() { stopMusic(); super.onStop() }     // the microphone only works while the app is on screen
    override fun onDestroy() { photoRun++; media.shutdownNow(); link.stop(); super.onDestroy() }

    // ---- tabs the user has switched off are only hidden, nothing in them is lost ----

    private fun shownTabs() = Shelf.parse(getPreferences(MODE_PRIVATE).getString("tabs", null), HIDEABLE, HIDEABLE)
    private fun isShown(tab: Int) = tab == SETTINGS_TAB || TABS[tab].second in shownTabs()
    /** GIFs if it is there, otherwise the first one left; Settings is always there. */
    private fun firstTab() = if (isShown(1)) 1 else TABS.indices.first { isShown(it) }
    private fun applyTabs() = tabs.forEachIndexed { i, b -> b.visibility = if (isShown(i)) View.VISIBLE else View.GONE }

    private fun tabSwitches(): View {
        val box = cardBox()
        box.addView(text("Tabs", 17f))
        box.addView(text("Switch off what you do not need. Nothing is deleted.", 13f, 0xFFB0B8E0.toInt()))
        TABS.dropLast(1).forEach { (icon, name) ->
            box.addView(Switch(this).apply {
                text = "$icon  $name"; textSize = 16f; setTextColor(Color.WHITE); minHeight = dp(48)
                isChecked = name in shownTabs()
                setOnCheckedChangeListener { _, on ->
                    val now = if (on) shownTabs() + name else shownTabs() - name
                    getPreferences(MODE_PRIVATE).edit().putString("tabs", Shelf.save(now)).apply()
                    applyTabs()
                }
            }, lp())
        }
        return box
    }

    private fun showTab(i: Int) {
        currentTab = i
        if (i != 3) stopMusic(resume = i != 0)
        pages.forEachIndexed { k, v -> v.visibility = if (k == i) View.VISIBLE else View.GONE }
        tabs.forEachIndexed { k, b -> b.background = round(if (k == i) 0xFF2E3A6B.toInt() else card) }
        if (i == 0) { draw.clear(); link.startDrawing() }
        if (i != 2) hideKeyboard()
        // Only the Draw tab follows the phone's rotation (even with auto-rotate off), the others stay portrait.
        requestedOrientation = if (i == 0) ActivityInfo.SCREEN_ORIENTATION_SENSOR else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    // ---- big drawing mode (landscape) ----

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val big = currentTab == 0 && newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (big == isBig) return
        isBig = big
        (draw.parent as? ViewGroup)?.removeView(draw)
        if (big) {
            val b = bigRoot ?: bigLayout().also { bigRoot = it }
            draw.stretch = true
            bigRoot?.findViewWithTag<Button>("brushIcon")?.text = brushIcon()
            (b as ViewGroup).addView(draw, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            setContentView(b)
        } else {
            draw.stretch = false
            drawHolder.addView(draw)
            setContentView(root)
        }
        fullScreen(big)
    }

    /** The canvas fills the whole screen (cells stretched) above a single row of colours and tool icons. */
    private fun bigLayout(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(bg)
            setPadding(dp(8), dp(8), dp(8), dp(4))
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(paletteRows(10, 44), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 10f))
        fun icon(t: String, c: Int, onClick: () -> Unit) = Button(this).apply {
            text = t; textSize = 22f; isAllCaps = false; setPadding(0, 0, 0, 0); background = round(c); setOnClickListener { onClick() }
        }
        val tool = { LinearLayout.LayoutParams(0, dp(48), 1.2f).apply { marginStart = dp(6) } }
        row.addView(icon("🧽", 0xFF9AA0B8.toInt()) { pickColor(Color.BLACK) }, tool())
        val brush = icon(brushIcon(), 0xFFFFD54F.toInt()) {}.apply { tag = "brushIcon" }
        brush.setOnClickListener { draw.brush = if (draw.brush == 2) 1 else 2; brushButtons.forEach { it.text = brushLabel() }; brush.text = brushIcon() }
        row.addView(brush, tool())
        row.addView(icon("🎨", fillOff) { setFill(!draw.fillMode) }.also { fillButtons += it }, tool())
        row.addView(icon("🐻", 0xFFCE93D8.toInt()) { nextOutline() }, tool())
        row.addView(icon("🗑", 0xFFFF8A80.toInt()) { draw.clear(); link.clearScreen() }, tool())
        row.addView(icon("▶", 0xFFA5D6A7.toInt()) { link.play(1) }, tool())
        setFill(draw.fillMode)
        col.addView(row, lp(top = 4))
        // Keep the canvas and buttons out of a camera cut-out.
        col.setOnApplyWindowInsetsListener { v, insets ->
            val c = insets.displayCutout
            v.setPadding(maxOf(dp(8), c?.safeInsetLeft ?: 0), maxOf(dp(8), c?.safeInsetTop ?: 0),
                maxOf(dp(8), c?.safeInsetRight ?: 0), maxOf(dp(4), c?.safeInsetBottom ?: 0))
            insets
        }
        return col
    }

    @Suppress("DEPRECATION")
    private fun fullScreen(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            val c = window.insetsController ?: return
            if (on) {
                c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                c.hide(WindowInsets.Type.systemBars())
            } else c.show(WindowInsets.Type.systemBars())
        } else {
            window.decorView.systemUiVisibility = if (on) View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY else 0
        }
    }

    // ---- pages ----

    private fun drawPage(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)) }
        drawHint = text("", 15f, 0xFFB0B8E0.toInt())
        col.addView(drawHint)
        draw = DrawView(this).apply {
            onPixel = { x, y, c -> link.drawPixel(x, y, c) }
            // The remote control (or anything else) may have replaced the picture: restore it before a new stroke.
            onStrokeStart = { link.resyncDrawing(snapshot(), cols, rows) }
        }
        drawHolder = FrameLayout(this).apply { addView(draw) }
        col.addView(drawHolder, lp(top = 10))
        col.addView(paletteRows(5, 54), lp(top = 14))
        col.addView(toolsRow(withMovie = false), lp(top = 14))
        val book = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        book.addView(button("🐻 Picture", 0xFFCE93D8.toInt()) { nextOutline() }, weight(56, end = 6))
        book.addView(button("🎨 Fill", fillOff) { setFill(!draw.fillMode) }.also { fillButtons += it }, weight(56, start = 6))
        col.addView(book, lp(top = 12))
        col.addView(button("▶ Back to the GIF", 0xFFA5D6A7.toInt()) { link.play(1) }, lp(top = 12))
        return ScrollView(this).apply { addView(col) }
    }

    /** The colour swatches, [perRow] in a row. Both drawing layouts have their own swatches; the choice is shared. */
    private fun paletteRows(perRow: Int, height: Int): View {
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        palette.toList().chunked(perRow).forEach { row ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.forEach { c ->
                val argb = 0xFF000000.toInt() or c
                val v = View(this).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(argb) }
                    setOnClickListener { pickColor(argb) }
                }
                swatches += v to argb
                r.addView(v, LinearLayout.LayoutParams(0, dp(height), 1f).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) })
            }
            grid.addView(r)
        }
        pickColor(draw.color)
        return grid
    }

    private fun toolsRow(withMovie: Boolean): View {
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tools.addView(button("🧽 Erase", 0xFF9AA0B8.toInt()) { pickColor(Color.BLACK) }, weight(56, end = 6))
        val brush = button(brushLabel(), 0xFFFFD54F.toInt()) {
            draw.brush = if (draw.brush == 2) 1 else 2
            brushButtons.forEach { it.text = brushLabel() }
        }
        brushButtons += brush
        tools.addView(brush, weight(56, 6, 6))
        tools.addView(button("🗑 Clear", 0xFFFF8A80.toInt()) { draw.clear(); link.clearScreen() },
            weight(56, start = 6, end = if (withMovie) 6 else 0))
        if (withMovie) tools.addView(button("▶ GIF", 0xFFA5D6A7.toInt()) { link.play(1) }, weight(56, start = 6))
        return tools
    }

    private val fillOff = 0xFFB0BEC5.toInt()
    private val fillOn = 0xFF4FC3F7.toInt()

    private fun setFill(on: Boolean) {
        draw.fillMode = on
        fillButtons.forEach { it.background = round(if (on) fillOn else fillOff); it.alpha = if (on) 1f else 0.85f }
    }

    /** Colouring book: the next page of three white outlines; the fill tool is switched on for easy colouring. */
    private fun nextOutline() {
        val figs = Outlines.FIGURES
        val perPage = maxOf(1, draw.cols / Outlines.FIGURE_W)
        val pages = (figs.size + perPage - 1) / perPage
        outlinePage = (outlinePage + 1) % pages
        val top = maxOf(0, (draw.rows - Outlines.FIGURE_H) / 2)
        val left = (draw.cols - perPage * Outlines.FIGURE_W) / 2
        val cells = mutableListOf<Pair<Int, Int>>()
        for (k in 0 until perPage) {
            val rows = figs.getOrNull(outlinePage * perPage + k)?.second ?: continue
            rows.forEachIndexed { y, line -> line.forEachIndexed { x, ch -> if (ch == '#') cells += (left + k * Outlines.FIGURE_W + x) to (top + y) } }
        }
        draw.loadOutline(cells)
        link.sendPicture(draw.snapshot(), draw.cols, draw.rows)
        setFill(true)
        if (draw.color == Color.BLACK || draw.color == 0xFFFFFFFF.toInt()) pickColor(0xFFFF0000.toInt())
    }

    private fun brushLabel() = if (draw.brush == 2) "✏️ Thick" else "✏️ Thin"
    private fun brushIcon() = if (draw.brush == 2) "⬤" else "•"

    private fun pickColor(c: Int) {
        draw.color = c
        for ((v, argb) in swatches) {
            val s = if (argb == c) 1.25f else 1f
            v.scaleX = s; v.scaleY = s
        }
    }

    private fun moviePage(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)) }
        col.addView(button("🛍️ Store – add or remove", 0xFFFFD54F.toInt()) { openStore() })
        shelf = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(shelf)
        col.addView(photoCard(), lp(top = 12))
        fillShelf()
        return ScrollView(this).apply { addView(col) }
    }

    // ---- Store: everything built in; the user decides what is on the GIFs tab ----

    private lateinit var shelf: LinearLayout
    /** Rebuild the signs on the GIFs tab for another strip size. */
    private val signUpdates = mutableListOf<() -> Unit>()

    private fun shown() = Shelf.parse(getPreferences(MODE_PRIVATE).getString("shelf", null), store.map { it.id }, firstItems)

    private fun show(ids: List<String>) {
        getPreferences(MODE_PRIVATE).edit().putString("shelf", Shelf.save(ids)).apply()
        fillShelf()
    }

    private fun fillShelf() {
        shelf.removeAllViews(); signUpdates.clear()
        for (id in shown()) {
            val item = store.first { it.id == id }
            val box = cardBox()
            val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            head.addView(text(item.title, 17f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val remove = text("✕", 18f, 0xFFB0B8E0.toInt()).apply {
                gravity = Gravity.CENTER; contentDescription = "Remove ${item.title}"
                setOnClickListener { show(shown() - item.id); toast("Removed. You can add it again in the Store.") }
            }
            when (item) {
                is Sign -> fillSign(box, head, item)
                is Movie -> {
                    box.addView(head)
                    box.addView(moviePreview(item), moviePreviewSize(48))
                    box.addView(button("▶ Show on the strip") { upload(item) }, lp(top = 10))
                }
            }
            head.addView(remove, LinearLayout.LayoutParams(dp(48), dp(44)))
            shelf.addView(box, lp(top = 12))
        }
    }

    private fun cardBox() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = round(card); setPadding(dp(12), dp(8), dp(12), dp(12))
    }

    private fun moviePreviewSize(margins: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
        (resources.displayMetrics.widthPixels - dp(margins)) * 20 / 96).apply { topMargin = dp(8) }

    @SuppressLint("ThreadConstraint") // small GIFs (≤ 54 KB) decode quickly on the UI thread
    private fun moviePreview(m: Movie): View = ImageView(this).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER            // FIT_XY leaves an animated GIF at its own tiny size
        runCatching {
            val d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(assets, "gifs/${m.file}")) { dec, _, _ ->
                dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            d.isFilterBitmap = false
            setImageDrawable(d)
            (d as? AnimatedImageDrawable)?.start()
        }
    }

    private fun openStore() {
        hideKeyboard()
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(12)); setBackgroundColor(bg) }
        for (item in store) {
            val box = cardBox()
            box.addView(text(item.title, 17f))
            when (item) {
                is Movie -> box.addView(moviePreview(item), moviePreviewSize(96))
                is Sign -> box.addView(FramesView(this).apply {
                    val (w, h) = stripSize()
                    play(signFrames(item, word(item)), textPalette, w, h, TextAnim.DELAY_CS * 10L)
                }, lp(top = 8))
            }
            val b = button("") {}
            fun mark() {
                val on = item.id in shown()
                b.text = if (on) "✓ On the GIFs tab · remove" else "＋ Add to the GIFs tab"
                b.background = round(if (on) 0xFFB0BEC5.toInt() else 0xFFA5D6A7.toInt())
            }
            b.setOnClickListener { show(if (item.id in shown()) shown() - item.id else Shelf.add(shown(), item.id)); mark() }
            mark()
            box.addView(b, lp(top = 10))
            list.addView(box, lp(top = 8))
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("🛍️ Store")
            .setView(ScrollView(this).apply { addView(list) }).setPositiveButton("Done", null).show()
    }

    // ---- ready-made signs: one tap, only the word can be changed ----

    private fun word(s: Sign) = getPreferences(MODE_PRIVATE).getString("word-${s.id}", null) ?: s.word

    private fun signFrames(s: Sign, word: String) = textFrames(word, s.effect, s.color, s.border, s.borderColor, 1f)

    private fun fillSign(box: LinearLayout, head: LinearLayout, s: Sign) {
        var frames: List<ByteArray> = emptyList()
        val preview = FramesView(this)
        val field = EditText(this).apply {
            setText(word(s)); hint = "Your word"; contentDescription = "Word on the sign: ${s.title}"; textSize = 17f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); setHintTextColor(0xFF8890B0.toInt()); background = round(0xFF2E3A6B.toInt())
            setPadding(dp(12), dp(8), dp(12), dp(8)); isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
            filters = arrayOf(InputFilter.LengthFilter(MAX_TEXT))
            setOnEditorActionListener { _, _, _ -> hideKeyboard(); true }
        }
        fun update() {
            val (w, h) = stripSize()
            frames = signFrames(s, field.text.toString())
            preview.play(frames, textPalette, w, h, TextAnim.DELAY_CS * 10L)
        }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) {
                getPreferences(MODE_PRIVATE).edit().putString("word-${s.id}", e.toString()).apply(); update()
            }
        })
        head.addView(field, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f))
        box.addView(head)
        box.addView(preview, lp(top = 8))
        box.addView(button("▶ Show on the strip") {
            hideKeyboard()
            if (frames.isEmpty()) toast("Type a word first") else sendText(frames, field.text.toString())
        }, lp(top = 10))
        signUpdates += ::update
        update()
    }

    // ---- photo, GIF or video from the phone ----

    private lateinit var photoEditor: LinearLayout
    private lateinit var photoInfo: TextView
    private lateinit var photoPreview: FramesView
    private lateinit var crop: CropView
    private lateinit var zoomBar: SeekBar
    private val media = Executors.newSingleThreadExecutor()
    private var clip: List<Picture> = emptyList()
    private var photoGif: PhotoGif.Result? = null
    private var vivid = true
    /** Grows with every change; results of older changes are thrown away. */
    @Volatile private var photoRun = 0
    private val makePhoto = Runnable { makePhoto() }

    private fun photoCard(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = round(card); setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        box.addView(text("From your phone", 17f))
        box.addView(button("🖼️ Choose a photo, GIF or video") { pickMedia() }, lp(top = 8))
        photoInfo = text("", 14f, 0xFFB0B8E0.toInt()).apply { visibility = View.GONE }
        box.addView(photoInfo, lp(top = 8))

        photoEditor = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        crop = CropView(this).apply { contentDescription = "Picture with the part shown on the strip" }
        photoEditor.addView(crop, lp(h = dp(220), top = 8))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(text("🔍", 18f))
        zoomBar = SeekBar(this).apply {
            max = 100; contentDescription = "Zoom"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) { if (fromUser) crop.zoom = p / 100f }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }
        row.addView(zoomBar, LinearLayout.LayoutParams(0, dp(44), 1f))
        val colors = button("") {}
        fun mark() { colors.text = if (vivid) "🎨 Vivid" else "🎨 Natural" }
        colors.setOnClickListener { vivid = !vivid; mark(); photoChanged() }
        mark()
        row.addView(colors, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
        photoEditor.addView(row, lp(top = 8))
        crop.onZoom = { zoomBar.progress = (it * 100).toInt() }
        crop.onChange = { photoChanged() }
        photoPreview = FramesView(this)
        photoEditor.addView(photoPreview, lp(top = 8))
        photoEditor.addView(button("▶ Show on the strip") {
            photoGif?.let { send(it.gif, it.seconds, "your picture") } ?: toast("Still preparing the picture…")
        }, lp(top = 10))
        box.addView(photoEditor)
        return box
    }

    @Suppress("DEPRECATION") // Activity API; the system picker needs no storage permission
    private fun pickMedia() {
        val i = Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
        runCatching { startActivityForResult(i, REQ_MEDIA) }.onFailure { toast("No app to choose pictures with") }
    }

    private fun loadMedia(uri: Uri) {
        val run = ++photoRun
        photoEditor.visibility = View.GONE
        photoInfo.text = "Opening…"; photoInfo.visibility = View.VISIBLE
        media.execute {
            val r = runCatching {
                Media.load(this, uri) { done, total ->
                    if (run != photoRun) throw InterruptedException()     // another file was chosen or the app closed
                    runOnUiThread { if (run == photoRun) photoInfo.text = "Opening… ${done * 100 / total} %" }
                }
            }
            runOnUiThread {
                if (run != photoRun) return@runOnUiThread
                val p = r.getOrNull()
                if (p == null) { photoInfo.text = "This file cannot be opened"; return@runOnUiThread }
                clip = p
                val (w, h) = stripSize()
                photoEditor.visibility = View.VISIBLE
                crop.setPicture(p[0], w, h)
                zoomBar.progress = (crop.zoom * 100).toInt()
            }
        }
    }

    /** Prepares the picture again shortly after the last change, not on every step of a drag. */
    private fun photoChanged() {
        photoRun++; photoGif = null
        crop.removeCallbacks(makePhoto); crop.postDelayed(makePhoto, 120)
    }

    private fun makePhoto() {
        if (clip.isEmpty()) return
        val run = photoRun; val src = clip; val f = crop.frame(); val strong = vivid
        val (w, h) = stripSize()
        media.execute {
            if (run != photoRun) return@execute
            val r = PhotoGif.make(src.map { p ->
                PhotoGif.shrink(p, f.left, f.top, f.width(), w, h).let { if (strong) PhotoGif.vivid(it) else it }
            }, w, h)
            runOnUiThread {
                if (run != photoRun) return@runOnUiThread
                photoGif = r
                photoPreview.play(r.frames, r.palette, w, h, r.delayMs)
                val kind = if (src.size > 1) "Animation, ${r.seconds} s" else "Picture"
                photoInfo.text = "$kind, ${(r.gif.size + 1023) / 1024} KB. Drag the frame, pinch to zoom."
            }
        }
    }

    /** A sign from the user's own text: colour, animation and speed with a live preview. */
    private fun textPage(): View {
        val prefs = getPreferences(MODE_PRIVATE)
        effect = TextAnim.Effect.entries.firstOrNull { it.name == prefs.getString("effect", null) } ?: effect
        textColor = prefs.getInt("color", RAINBOW).coerceIn(RAINBOW, TEXT_COLORS)
        speed = prefs.getInt("speed", 1).coerceIn(0, SPEEDS.size - 1)
        border = Border.entries.firstOrNull { it.name == prefs.getString("border", null) } ?: border
        borderColor = prefs.getInt("borderColor", 0).coerceIn(0, BORDER_COLORS.size - 1)

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)) }
        textField = EditText(this).apply {
            setText(prefs.getString("text", "HELLO")); hint = "Your text"; textSize = 22f
            setTextColor(Color.WHITE); setHintTextColor(0xFF8890B0.toInt()); background = round(card)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
            filters = arrayOf(InputFilter.LengthFilter(MAX_TEXT))
            setOnEditorActionListener { _, _, _ -> hideKeyboard(); true }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = updateText()
            })
        }
        col.addView(textField, lp())
        textPreview = FramesView(this)
        col.addView(textPreview, lp(top = 12))

        val swatchViews = mutableListOf<View>()
        fun markColor() = swatchViews.forEachIndexed { i, v -> (if (i == textColor) 1.2f else 0.9f).let { v.scaleX = it; v.scaleY = it } }
        (RAINBOW..TEXT_COLORS).chunked(5).forEach { part ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in part) {
                val v = View(this).apply {
                    contentDescription = if (i == RAINBOW) "Rainbow" else "Colour $i"
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        if (i == RAINBOW) {
                            gradientType = GradientDrawable.SWEEP_GRADIENT
                            colors = (RAINBOW_COLORS + RAINBOW_COLORS[0]).map { 0xFF000000.toInt() or textPalette[it] }.toIntArray()
                        } else setColor(0xFF000000.toInt() or textPalette[i])
                    }
                    setOnClickListener { textColor = i; markColor(); updateText() }
                }
                swatchViews += v
                r.addView(v, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(8), dp(6), dp(8), dp(6)) })
            }
            col.addView(r, lp(top = if (part.first() == RAINBOW) 10 else 0))
        }
        markColor()

        val effectButtons = mutableListOf<Button>()
        fun markEffect() = effectButtons.forEachIndexed { i, b ->
            b.background = round(if (i == effect.ordinal) accent else 0xFFB0BEC5.toInt())
        }
        TextAnim.Effect.entries.chunked(4).forEach { part ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            part.forEachIndexed { k, e ->
                val b = button(e.label) { effect = e; markEffect(); updateText() }.apply { textSize = 15f; setPadding(0, 0, 0, 0) }
                effectButtons += b
                r.addView(b, weight(50, if (k == 0) 0 else 4, if (k == part.size - 1) 0 else 4))
            }
            col.addView(r, lp(top = 8))
        }
        markEffect()
        val borderButtons = mutableListOf<Button>()
        val frameColorBtn = button("", 0xFFFFD54F.toInt()) {}
        fun markBorder() {
            borderButtons.forEachIndexed { i, b -> b.background = round(if (i == border.ordinal) accent else 0xFFB0BEC5.toInt()) }
            frameColorBtn.text = "Frame colour: ${BORDER_COLORS[borderColor].first}"
            frameColorBtn.visibility = if (border == Border.NONE) View.GONE else View.VISIBLE
        }
        Border.entries.chunked(3).forEachIndexed { n, part ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            part.forEachIndexed { k, e ->
                val b = button(e.label) { border = e; markBorder(); updateText() }.apply { textSize = 15f; setPadding(0, 0, 0, 0) }
                borderButtons += b
                r.addView(b, weight(50, if (k == 0) 0 else 4, if (k == part.size - 1) 0 else 4))
            }
            col.addView(r, lp(top = if (n == 0) 16 else 8))
        }
        frameColorBtn.setOnClickListener { borderColor = (borderColor + 1) % BORDER_COLORS.size; markBorder(); updateText() }
        col.addView(frameColorBtn, lp(top = 8))
        markBorder()
        val speedBtn = button("Speed: ${SPEEDS[speed].first}", 0xFFFFD54F.toInt()) {}
        speedBtn.setOnClickListener { speed = (speed + 1) % SPEEDS.size; speedBtn.text = "Speed: ${SPEEDS[speed].first}"; updateText() }
        col.addView(speedBtn, lp(top = 8))
        col.addView(button("▶ Show on the strip", 0xFFA5D6A7.toInt()) { uploadText() }, lp(top = 16))
        updateText()
        return ScrollView(this).apply { addView(col) }
    }

    private fun stripSize() = (link.info?.width ?: 96) to (link.info?.height ?: 20)

    /** Frames for the connected strip, empty if there is nothing to show. */
    private fun textFrames(s: String, effect: TextAnim.Effect, color: Int, border: Border, borderColor: Int, speed: Float): List<ByteArray> {
        val (w, h) = stripSize()
        val iw = border.innerWidth(w); val ih = border.innerHeight(h)
        val pages = if (effect == TextAnim.Effect.SCROLL) listOf(TextRaster.line(s.trim(), ih)) else TextRaster.pages(s, iw, ih)
        if (pages.all { it.isEmpty() }) return emptyList()
        val frames = TextAnim.frames(pages, effect, iw, ih, speed) { if (color == RAINBOW) RAINBOW_COLORS[it % RAINBOW_COLORS.size] else color }
        return border.around(frames, w, h, BORDER_COLORS[borderColor].second, speed)
    }

    /** Rebuilds the animation and the preview after any change. */
    private fun updateText() {
        val s = textField.text.toString()
        val (w, h) = stripSize()
        textFrames = textFrames(s, effect, textColor, border, borderColor, SPEEDS[speed].second)
        textPreview.play(textFrames, textPalette, w, h, TextAnim.DELAY_CS * 10L)
        getPreferences(MODE_PRIVATE).edit().putString("text", s).putString("effect", effect.name).putInt("color", textColor).putInt("speed", speed)
            .putString("border", border.name).putInt("borderColor", borderColor).apply()
    }

    private fun uploadText() {
        hideKeyboard()
        if (textFrames.isEmpty()) return toast("Type some text first")
        sendText(textFrames, "your text")
    }

    private fun sendText(frames: List<ByteArray>, title: String) {
        val (w, h) = stripSize()
        send(Gif.encode(frames, textPalette, w, h, TextAnim.DELAY_CS), frames.size * TextAnim.DELAY_CS / 100, title)
    }

    private fun hideKeyboard() {
        root.requestFocus()                              // takes it from any text field
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(root.windowToken, 0)
    }

    // ---- music ----

    private lateinit var musicPreview: FramesView
    private lateinit var musicBtn: Button
    private lateinit var musicInfo: TextView
    private var visual = Visuals.Kind.BARS
    private var theme = 0
    /** For strips that draw the music themselves. */
    @Volatile private var style = 1
    private lateinit var styleRow: LinearLayout
    private lateinit var visualsBox: LinearLayout
    private lateinit var visuals: Visuals
    private var visualsSize = 0 to 0
    private val mic by lazy { Mic(this) { s, dt -> onSound(s, dt) } }
    @Volatile private var listening = false
    @Volatile private var sensitivity = 5

    private fun musicPage(): View {
        val prefs = getPreferences(MODE_PRIVATE)
        visual = Visuals.Kind.entries.firstOrNull { it.name == prefs.getString("visual", null) } ?: visual
        theme = prefs.getInt("theme", 0).coerceIn(0, THEMES.size - 1)
        sensitivity = prefs.getInt("sensitivity", 5).coerceIn(0, 10)
        style = prefs.getInt("style", 1).coerceIn(1, CoolLed.STYLES)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)) }
        col.addView(text("Play some music near the phone and the strip dances to it.", 15f, 0xFFB0B8E0.toInt()))
        musicPreview = FramesView(this)
        col.addView(musicPreview, lp(top = 10))
        musicBtn = button("") { if (listening) stopMusic() else startMusic() }
        col.addView(musicBtn, lp(top = 12))
        musicInfo = text("", 14f, 0xFFB0B8E0.toInt())
        col.addView(musicInfo, lp(top = 6))

        styleRow = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        styleRow.addView(text("This strip draws the music in its own way. Choose a style:", 15f, 0xFFB0B8E0.toInt()))
        val styleButtons = mutableListOf<Button>()
        fun markStyle() = styleButtons.forEachIndexed { i, b -> b.background = round(if (i + 1 == style) accent else 0xFFB0BEC5.toInt()) }
        val styles = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (n in 1..CoolLed.STYLES) {
            val b = button("$n") { style = n; prefs.edit().putInt("style", n).apply(); markStyle() }.apply { setPadding(0, 0, 0, 0) }
            styleButtons += b
            styles.addView(b, weight(54, if (n == 1) 0 else 4, if (n == CoolLed.STYLES) 0 else 4))
        }
        markStyle()
        styleRow.addView(styles, lp(top = 8))
        col.addView(styleRow, lp(top = 8))

        visualsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val kindButtons = mutableListOf<Button>()
        fun mark() = kindButtons.forEachIndexed { i, b -> b.background = round(if (i == visual.ordinal) accent else 0xFFB0BEC5.toInt()) }
        Visuals.Kind.entries.chunked(4).forEach { part ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            part.forEachIndexed { k, v ->
                val b = button(v.label) { visual = v; prefs.edit().putString("visual", v.name).apply(); mark() }
                    .apply { textSize = 15f; setPadding(0, 0, 0, 0) }
                kindButtons += b
                r.addView(b, weight(54, if (k == 0) 0 else 4, if (k == 3) 0 else 4))
            }
            visualsBox.addView(r, lp(top = 8))
        }
        mark()
        val themeBtn = button("Colours: ${THEMES[theme].first}", 0xFFFFD54F.toInt()) {}
        themeBtn.setOnClickListener {
            theme = (theme + 1) % THEMES.size; themeBtn.text = "Colours: ${THEMES[theme].first}"; prefs.edit().putInt("theme", theme).apply()
        }
        visualsBox.addView(themeBtn, lp(top = 8))
        col.addView(visualsBox)
        adaptToStrip()
        col.addView(text("Sensitivity (raise it for quiet music)", 15f), lp(top = 16))
        col.addView(SeekBar(this).apply {
            max = 10; progress = sensitivity
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) { sensitivity = p }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) { prefs.edit().putInt("sensitivity", s.progress).apply() }
            })
        }, lp(top = 6))
        col.addView(text("The sound is only analysed on this phone. Nothing is recorded or sent.", 13f, 0xFF8890B0.toInt()), lp(top = 12))
        showMusicState()
        return ScrollView(this).apply { addView(col) }
    }

    /** Shows only what the connected strip can do. */
    private fun adaptToStrip() {
        styleRow.visibility = if (link.cool) View.VISIBLE else View.GONE
        visualsBox.visibility = if (link.cool) View.GONE else View.VISIBLE
        drawHint.text = "Draw with your finger – the strip shows it " + (if (link.cool) "when you pause" else "right away") +
            ". Turn the phone sideways for a big canvas."
    }

    private fun showMusicState() {
        musicBtn.text = if (listening) "⏹ Stop" else "🎤 Start listening"
        musicBtn.background = round(if (listening) 0xFFFF8A80.toInt() else 0xFFA5D6A7.toInt())
        if (!listening) musicInfo.text = ""
    }

    private fun startMusic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            return requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
        if (!mic.start()) return toast("The microphone is not available")
        listening = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        link.startLive()
        showMusicState()
        content.removeCallbacks(musicTick)
        content.post(musicTick)
    }

    /** @param resume bring back the strip's own program (GIF or text) */
    private fun stopMusic(resume: Boolean = true) {
        if (!listening) return
        listening = false
        mic.stop()
        link.stopLive()
        if (resume && !link.cool) link.play(1)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showMusicState()
    }

    /** Once a second: how fast the strip keeps up. */
    private val musicTick = object : Runnable {
        private var last = 0
        override fun run() {
            if (!listening) return
            val n = link.liveConfirmed
            musicInfo.text = if (link.state == LedLink.State.READY) "Listening · ${maxOf(0, n - last)} updates/s on the strip"
                else "Listening · preview only, the strip is not connected"
            last = n
            content.postDelayed(this, 1000)
        }
    }

    /** Microphone thread, about 43 times a second. */
    private fun onSound(s: Sound, dt: Float) {
        if (!listening) return
        val size = stripSize()
        if (size != visualsSize) { visuals = Visuals(size.first, size.second); visualsSize = size }
        mic.spectrum.gateDb = -25f - 5f * sensitivity
        val cool = link.cool
        val f = visuals.render(if (cool) Visuals.Kind.BARS else visual, s, dt)
        val colors = THEMES[theme].second
        if (cool) {
            val per = s.bands.size / CoolLed.BANDS
            link.showLevels(style, IntArray(CoolLed.BANDS) { b ->
                ((b * per until (b + 1) * per).maxOf { s.bands[it] } * size.second).toInt().coerceIn(0, size.second)
            })
        } else {
            val strip = IntArray(colors.size) { c -> colors[c].let { Loy.rgb(it shr 16 and 0xFF, it shr 8 and 0xFF, it and 0xFF) } }
            link.showLive(IntArray(f.size) { strip[f[it].toInt()] })
        }
        runOnUiThread { if (listening) musicPreview.show(f, colors, size.first, size.second) }
    }

    private fun stripPage(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8)) }
        lightText = text("Brightness", 17f)
        col.addView(lightText, lp(top = 8))
        lightBar = SeekBar(this).apply {
            max = 14
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) { lightText.text = "Brightness: ${p + 1} / 15" }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) { link.setLight(s.progress + 1) }
            })
        }
        col.addView(lightBar, lp(top = 8))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("Turn on", 0xFFA5D6A7.toInt()) { link.setPower(true) }, weight(56, end = 6))
        row.addView(button("Turn off", 0xFFFF8A80.toInt()) { link.setPower(false) }, weight(56, start = 6))
        col.addView(row, lp(top = 24))
        connectBtn = button("Connect") { onConnectClick() }
        col.addView(connectBtn, lp(top = 24))
        col.addView(button("🔎 Find strips") { onFindClick() }, lp(top = 8))
        col.addView(tabSwitches(), lp(top = 24))
        infoText = text("", 13f, 0xFF8890B0.toInt())
        col.addView(infoText, lp(top = 24))
        col.addView(text("LED Matrix ${packageManager.getPackageInfo(packageName, 0).versionName}", 15f, 0xFFB0B8E0.toInt()).apply {
            gravity = Gravity.CENTER
        }, lp(top = 16))
        return ScrollView(this).apply { addView(col) }
    }

    // ---- actions ----

    private fun upload(m: Movie) {
        val gif = assets.open("gifs/${m.file}").use { it.readBytes() }
        val (w, h, seconds) = Loy.gifInfo(gif)
        val i = link.info
        if (i != null && !link.cool && (w != i.width || h != i.height)) return toast("This GIF is $w×$h, the strip is ${i.width}×${i.height}")
        send(gif, seconds, m.title)
    }

    private fun send(gif: ByteArray, seconds: Int, title: String) {
        if (link.state != LedLink.State.READY) return toast("Connect to the strip first")
        if (busy) return toast("Still sending the previous one")
        busy = true
        progressText.removeCallbacks(hideResult)
        progress.isIndeterminate = true; progress.visibility = View.VISIBLE      // until the first part is confirmed
        progressText.text = "Sending: $title"; progressText.visibility = View.VISIBLE
        sending = title
        link.uploadGif(gif, 1, seconds) { ok ->
            busy = false
            progress.visibility = View.GONE
            progressText.text = if (ok) "✓ Now on the strip: $title" else "Sending failed – please try again"
            progressText.postDelayed(hideResult, 5000)
        }
    }

    private var sending = ""
    private val hideResult = Runnable { progressText.visibility = View.GONE }

    override fun onProgress(done: Int, total: Int) {
        val percent = done * 100 / total
        progress.isIndeterminate = false; progress.progress = percent
        progress.visibility = if (done < total) View.VISIBLE else View.GONE
        if (busy) progressText.text = "Sending: $sending · $percent %"
    }

    @SuppressLint("MissingPermission") // hasPermissions() is checked first
    private fun onConnectClick() {
        findAfterPermission = false
        when (link.state) {
            LedLink.State.IDLE -> when {
                !hasPermissions() -> requestPermissions(neededPermissions(), REQ_PERM)
                !link.bluetoothOn -> startActivityForResult(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_BT)
                else -> link.start()
            }
            else -> link.stop()
        }
    }

    // ---- strips nearby ----

    private var findAfterPermission = false

    @SuppressLint("MissingPermission") // hasPermissions() is checked first
    private fun onFindClick() {
        findAfterPermission = true
        when {
            !hasPermissions() -> requestPermissions(neededPermissions(), REQ_PERM)
            !link.bluetoothOn -> startActivityForResult(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_BT)
            else -> showFinder()
        }
    }

    /** Bluetooth is ready: open the list if the user asked for it, otherwise connect to the usual strip. */
    private fun bluetoothReady() = if (findAfterPermission) showFinder() else link.start()

    private fun showFinder() {
        findAfterPermission = false
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8)) }
        val hint = "Looking for strips… A strip is only visible while it is powered on and not connected to any phone."
        list.addView(text(hint, 14f, 0xFFB0B8E0.toInt()))
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Strips nearby").setView(ScrollView(this).apply { addView(list) })
            .setNegativeButton("Close", null).setOnDismissListener { link.stopFinding() }.show()
        link.find { found ->
            list.removeAllViews()
            for (f in found) list.addView(stripRow(f) { dialog.dismiss(); link.connectTo(f) }, lp(top = 8))
        }
    }

    private fun stripRow(f: LedLink.Found, onClick: () -> Unit): View {
        val s = f.strip
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = round(card); setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener { if (s.supported) onClick() else toast("${s.model} is recognised, but this app cannot control it yet") }
        }
        box.addView(text("${if (s.supported) "🟢" else "🟡"}  ${s.model}", 18f))
        val about = listOfNotNull(s.size, s.colors?.label, s.version?.let { "version $it" }, f.seen).joinToString(" · ")
        if (about.isNotEmpty()) box.addView(text(about, 14f, 0xFFB0B8E0.toInt()))
        val signal = when { f.rssi >= -60 -> "strong"; f.rssi >= -75 -> "medium"; else -> "weak" }
        box.addView(text("${s.name} · signal $signal" + if (s.supported) " · tap to connect" else " · not supported yet", 13f, 0xFF8890B0.toInt()))
        return box
    }

    override fun onState(state: LedLink.State, name: String?, info: Loy.DevInfo?) {
        status.text = when (state) {
            LedLink.State.IDLE -> "⚪  Not connected"
            LedLink.State.SCANNING -> "🔎  Looking for the strip…"
            LedLink.State.CONNECTING -> "🔗  Connecting: ${name ?: ""}"
            LedLink.State.READY -> "🟢  ${name ?: "Strip"} · ${info?.width ?: "?"}×${info?.height ?: "?"}"
        }
        connectBtn.text = if (state == LedLink.State.IDLE) "Connect" else "Disconnect"
        status.text = status.text.toString() + if (state == LedLink.State.IDLE) "  · tap to connect" else ""
        if (state == LedLink.State.READY && info != null) {
            draw.setSize(info.width, info.height)
            adaptToStrip()
            if (clip.isNotEmpty()) crop.setStrip(info.width, info.height)
            updateText(); signUpdates.forEach { it() }
            if (info.light in 1..15) lightBar.progress = info.light - 1
            infoText.text = info.text.split(",").let { p ->
                "ID ${p.getOrNull(0) ?: "?"}\nModel ${p.getOrNull(1) ?: "?"}\nFirmware ${p.getOrNull(2) ?: "?"}"
            }
            if (pages[0].visibility == View.VISIBLE) link.startDrawing()
            if (listening) link.startLive()
        }
    }

    override fun onError(msg: String) = toast(msg)
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    // ---- permissions ----

    private fun neededPermissions() = if (Build.VERSION.SDK_INT >= 31)
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun hasPermissions() = neededPermissions().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    @SuppressLint("MissingPermission") // hasPermissions() is checked first
    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code == REQ_MIC) {
            if (res.firstOrNull() == PackageManager.PERMISSION_GRANTED) startMusic() else toast("Without the microphone the strip cannot hear the music")
        }
        if (code != REQ_PERM) return
        if (!hasPermissions()) return toast("Without the Bluetooth permission the strip cannot be found")
        if (!link.bluetoothOn) startActivityForResult(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_BT) else bluetoothReady()
    }

    @Deprecated("Activity API")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(code, result, data)
        if (code == REQ_BT && link.bluetoothOn) bluetoothReady()
        if (code == REQ_MEDIA && result == RESULT_OK) data?.data?.let { loadMedia(it) }
    }

    /** Index 0 is the background, 1..[TEXT_COLORS] the colours of the Text tab. */
    private val textPalette = intArrayOf(0x000000) + palette.copyOf(TEXT_COLORS)

    companion object {
        val TABS = listOf("🖌" to "Draw", "🎞️" to "GIFs", "🔤" to "Text", "🎵" to "Music", "⚙️" to "Settings")
        val SETTINGS_TAB = TABS.lastIndex
        val HIDEABLE = TABS.dropLast(1).map { it.second }
        const val REQ_PERM = 1
        const val REQ_BT = 2
        const val REQ_MIC = 3
        const val REQ_MEDIA = 4
        const val RAINBOW = 0
        const val TEXT_COLORS = 9
        /** Keeps the animation at a size the strip is known to accept (about 50 KB). */
        const val MAX_TEXT = 40
        val RAINBOW_COLORS = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        /** Black, low, middle, high, accent ([Visuals]). */
        val THEMES = listOf(
            "classic" to intArrayOf(0, 0x00D040, 0xFFD800, 0xFF0000, 0xFFFFFF),
            "ocean" to intArrayOf(0, 0x2040FF, 0x00B0FF, 0x00FFC0, 0xFFFFFF),
            "fire" to intArrayOf(0, 0xFF2000, 0xFF7A00, 0xFFD800, 0xFFFFFF),
            "candy" to intArrayOf(0, 0xA040FF, 0xFF40B0, 0x00B0FF, 0xFFD800),
        )
        /** Names and indexes in the text palette. */
        val BORDER_COLORS = listOf("white" to intArrayOf(9), "yellow" to intArrayOf(3), "red" to intArrayOf(1),
            "green" to intArrayOf(4), "blue" to intArrayOf(5), "rainbow" to RAINBOW_COLORS)
        val SPEEDS = listOf("slow" to 0.6f, "normal" to 1f, "fast" to 1.7f)
    }
}
