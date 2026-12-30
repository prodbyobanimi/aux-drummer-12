package com.onproductions.auxdrummer12

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

private val GOLD = 0xFFE8C268.toInt()
private val CREAM = 0xFFF7ECD0.toInt()

class MainActivity : Activity() {
    val engine = Engine()
    private lateinit var midi: MidiInput
    private lateinit var ui: Square
    var selected = 0
    private var loadingPad = 0

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ui = Square(this)
        setContentView(ui)
        midi = MidiInput(this, engine)
        midi.start()
    }

    override fun onResume() { super.onResume(); engine.start() }
    override fun onPause() { engine.stopAll(); engine.stop(); super.onPause() }
    override fun onDestroy() { midi.stop(); super.onDestroy() }

    override fun onWindowFocusChanged(focus: Boolean) {
        super.onWindowFocusChanged(focus)
        val bars = WindowCompat.getInsetsController(window, ui)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
    }

    fun pickSample() {
        loadingPad = selected
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*")
        startActivityForResult(intent, 1)
    }

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (result != RESULT_OK) return
        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val pad = loadingPad
        Thread {
            val ok = loadSample(this, engine, pad, uri)
            runOnUiThread { if (!ok) toast("Can't read that file"); ui.invalidate() }
        }.start()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    private fun presets() = getSharedPreferences("presets", Context.MODE_PRIVATE)

    fun savePreset() {
        val input = EditText(this)
        AlertDialog.Builder(this).setTitle("Preset name").setView(input)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) return@setPositiveButton
                val list = JSONArray()
                engine.pads.forEach {
                    list.put(JSONObject()
                        .put("vol", it.vol.toDouble()).put("pan", it.pan.toDouble())
                        .put("att", it.att.toDouble()).put("rel", it.rel.toDouble())
                        .put("vel", it.vel.toDouble()).put("mode", it.mode)
                        .put("choke", it.choke).put("uri", it.uri ?: ""))
                }
                val all = JSONObject().put("master", engine.master.toDouble()).put("pads", list)
                presets().edit().putString(name, all.toString()).apply()
                toast("Saved $name")
            }
            .setNegativeButton("Cancel", null).show()
    }

    fun choosePreset(delete: Boolean) {
        val names = presets().all.keys.sorted().toTypedArray()
        if (names.isEmpty()) { toast("No presets yet"); return }
        AlertDialog.Builder(this).setTitle(if (delete) "Delete preset" else "Load preset")
            .setItems(names) { _, i ->
                if (delete) presets().edit().remove(names[i]).apply()
                else applyPreset(JSONObject(presets().getString(names[i], "{}")!!))
            }.show()
    }

    private fun applyPreset(all: JSONObject) {
        engine.stopAll()
        engine.master = all.getDouble("master").toFloat()
        val list = all.getJSONArray("pads")
        Thread {
            for (i in 0 until 12) {
                val o = list.getJSONObject(i)
                val p = engine.pads[i]
                fun f(key: String) = o.getDouble(key).toFloat()
                p.vol = f("vol"); p.pan = f("pan"); p.att = f("att")
                p.rel = f("rel"); p.vel = f("vel")
                p.mode = o.getInt("mode"); p.choke = o.getInt("choke")
                val uri = o.getString("uri")
                engine.resetPad(i)
                if (uri.isNotEmpty() && !loadSample(this, engine, i, android.net.Uri.parse(uri))) {
                    p.label = "MISSING"
                }
            }
            runOnUiThread { ui.invalidate() }
        }.start()
    }
}

class Square(private val app: MainActivity) : View(app) {
    private val engine = app.engine
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val font = Typeface.createFromAsset(app.assets, "Oswald.ttf")
    private val logo = app.assets.open("logo.png").use { BitmapFactory.decodeStream(it) }
    private var scale = 1f
    private var left = 0f
    private var top = 0f
    private var mask = 0
    private val heldPads = HashMap<Int, Int>()
    private val heldFaders = HashMap<Int, Int>()

    private val pads = List(12) {
        val x = 20f + (it % 4) * 147
        val y = 222f + (it / 4) * 147
        RectF(x + 5, y + 5, x + 134, y + 134)
    }
    private val faderNames = listOf("VOLUME", "PAN", "ATTACK", "RELEASE", "VELOCITY", "MASTER")
    private val faders = List(6) {
        val x = 122f + (it % 2) * 284
        val y = 690f + (it / 2) * 60
        RectF(x, y, x + 180, y + 40)
    }
    private val buttons = listOf(278f, 328f, 378f, 428f, 528f, 578f, 628f, 812f)
        .map { RectF(628f, it, 868f, it + 42) }

    private val ticker = object : Runnable {
        override fun run() {
            val now = engine.activeMask()
            if (now != mask) { mask = now; invalidate() }
            postOnAnimation(this)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(ticker) }
    override fun onDetachedFromWindow() { removeCallbacks(ticker); super.onDetachedFromWindow() }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        scale = min(w, h) / 900f
        left = (w - 900 * scale) / 2
        top = (h - 900 * scale) / 2
    }

    private fun squircle(r: RectF) = Path().apply {
        for (i in 0..96) {
            val a = 2 * PI.toFloat() * i / 96
            val x = r.centerX() + sign(cos(a)) * abs(cos(a)).pow(0.45f) * r.width() / 2
            val y = r.centerY() + sign(sin(a)) * abs(sin(a)).pow(0.45f) * r.height() / 2
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    private fun pill(r: RectF, radius: Float) =
        Path().apply { addRoundRect(r, radius, radius, Path.Direction.CW) }

    private fun gradient(r: RectF, from: Int, to: Int) =
        LinearGradient(r.left, r.top, r.right, r.bottom, from, to, Shader.TileMode.CLAMP)

    private fun glass(c: Canvas, p: Path, lit: Boolean = false, edge: Boolean = false) {
        val r = RectF()
        p.computeBounds(r, true)
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = 0x55000000
        c.save(); c.translate(0f, 5f); c.drawPath(p, paint); c.restore()

        paint.color = Color.BLACK
        paint.shader = gradient(r,
            if (lit) 0xF2FFF0BE.toInt() else 0x2AFFFFFF,
            if (lit) 0xDDA07020.toInt() else 0x22E8C268)
        c.drawPath(p, paint)

        if (r.height() < 150) {
            val top = RectF(r.left + r.width() * .08f, r.top,
                r.right - r.width() * .08f, r.top + r.height() * .4f)
            paint.shader = LinearGradient(0f, top.top, 0f, top.bottom,
                0x33FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
            c.save(); c.clipPath(p); c.drawOval(top, paint); c.restore()
        }

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (edge) 3f else 1.5f
        paint.shader = if (edge) null else gradient(r, 0x77FFFFFF, 0x66E8C268)
        paint.color = if (edge) GOLD else Color.BLACK
        c.drawPath(p, paint)
        paint.shader = null
        paint.style = Paint.Style.FILL
    }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float,
                     color: Int = CREAM, center: Boolean = true, width: Float = 230f) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.typeface = font
        paint.color = color
        paint.textSize = size
        paint.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
        val measured = paint.measureText(s)
        if (measured > width) paint.textSize = size * width / measured
        c.drawText(s, x, y, paint)
    }

    private fun drummer(c: Canvas) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = GOLD
        c.save()
        c.translate(330f, 14f)
        c.drawCircle(120f, 32f, 18f, paint)
        c.drawArc(RectF(99f, 11f, 141f, 57f), 180f, 180f, false, paint)
        c.drawRoundRect(95f, 27f, 103f, 44f, 4f, 4f, paint)
        c.drawRoundRect(137f, 27f, 145f, 44f, 4f, 4f, paint)
        fun line(vararg v: Float) {
            val p = Path()
            p.moveTo(v[0], v[1])
            for (i in 2 until v.size step 2) p.lineTo(v[i], v[i + 1])
            c.drawPath(p, paint)
        }
        line(108f,54f, 86f,60f, 76f,90f, 56f,74f, 84f,62f, 112f,92f)
        line(132f,54f, 154f,60f, 164f,90f, 186f,70f, 158f,58f, 130f,90f)
        line(70f,96f, 170f,96f, 180f,138f, 60f,138f, 70f,96f)
        for (x in listOf(84f, 110f, 136f)) {
            c.drawRect(x, 103f, x + 20, 115f, paint)
            c.drawRect(x, 121f, x + 20, 132f, paint)
        }
        line(120f,138f, 120f,156f)
        line(96f,156f, 144f,156f)
        c.restore()
        paint.style = Paint.Style.FILL
    }

    private fun value(i: Int): Float {
        val p = engine.pads[app.selected]
        return when (i) {
            0 -> p.vol / 1.5f
            1 -> (p.pan + 1) / 2
            2 -> (p.att - .001f) / .249f
            3 -> (p.rel - .005f) / .795f
            4 -> p.vel
            else -> engine.master / 1.25f
        }
    }

    private fun setFader(i: Int, x: Float) {
        val v = ((x - faders[i].left) / faders[i].width()).coerceIn(0f, 1f)
        val p = engine.pads[app.selected]
        when (i) {
            0 -> p.vol = v * 1.5f
            1 -> p.pan = v * 2 - 1
            2 -> p.att = .001f + v * .249f
            3 -> p.rel = .005f + v * .795f
            4 -> p.vel = v
            else -> engine.master = v * 1.25f
        }
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.BLACK)
        c.translate(left, top)
        c.scale(scale, scale)
        c.clipRect(0f, 0f, 900f, 900f)
        c.drawColor(0xFF050505.toInt())
        fun glow(x: Float, y: Float, r: Float, color: Int) {
            paint.color = Color.BLACK
            paint.shader = RadialGradient(x, y, r, color, 0x00E8C268, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, 900f, 900f, paint)
            paint.shader = null
        }
        glow(110f, 70f, 420f, 0x5CE8C268)
        glow(790f, 560f, 440f, 0x40E8C268)
        glow(310f, 860f, 340f, 0x29E8C268)

        paint.color = Color.WHITE
        c.drawBitmap(logo, null, RectF(24f, 20f, 144f, 140f), paint)
        drummer(c)
        text(c, "AUX DRUMMER 12", 450f, 208f, 34f, GOLD, width = 600f)

        val notes = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        pads.forEachIndexed { i, r ->
            val lit = mask and (1 shl i) != 0
            glass(c, squircle(r), lit, app.selected == i)
            val color = if (lit) 0xFF140E02.toInt() else CREAM
            text(c, engine.pads[i].label.uppercase(), r.centerX(), r.centerY() - 4, 20f, color, width = 112f)
            text(c, "${notes[i]}3 / ${notes[i]}4", r.centerX(), r.centerY() + 24, 17f, color)
        }

        glass(c, pill(RectF(20f, 665f, 600f, 880f), 24f))
        glass(c, pill(RectF(616f, 222f, 880f, 880f), 28f))

        faders.forEachIndexed { i, r ->
            val y = r.centerY()
            text(c, faderNames[i], r.left - 90, y + 6, 17f, center = false, width = 72f)
            val x = r.left + value(i) * r.width()
            paint.color = 0x22FFFFFF
            c.drawRoundRect(r.left, y - 5, r.right, y + 5, 5f, 5f, paint)
            paint.color = GOLD
            c.drawRoundRect(r.left, y - 5, x, y + 5, 5f, 5f, paint)
            glass(c, pill(RectF(x - 18, y - 13, x + 18, y + 13), 13f))
        }

        val p = engine.pads[app.selected]
        text(c, "PAD ${app.selected + 1}: ${p.label.uppercase()}", 748f, 260f, 22f, GOLD)
        val labels = listOf("LOAD SAMPLE", "RESET TO SYNTH",
            "MODE: " + listOf("1-SHOT", "GATE", "LOOP", "LATCH")[p.mode],
            "CHOKE: " + listOf("NONE", "A", "B", "C")[p.choke],
            "SAVE PRESET", "LOAD PRESET", "DELETE PRESET", "STOP ALL")
        buttons.forEachIndexed { i, r ->
            glass(c, pill(r, 21f))
            text(c, labels[i], r.centerX(), r.centerY() + 7, 19f)
        }

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.color = GOLD
        c.drawRect(0f, 0f, 900f, 900f, paint)
        paint.style = Paint.Style.FILL
    }

    private fun press(i: Int) {
        val p = engine.pads[app.selected]
        when (i) {
            0 -> app.pickSample()
            1 -> engine.resetPad(app.selected)
            2 -> p.mode = (p.mode + 1) % 4
            3 -> p.choke = (p.choke + 1) % 4
            4 -> app.savePreset()
            5 -> app.choosePreset(false)
            6 -> app.choosePreset(true)
            7 -> engine.stopAll()
        }
        invalidate()
    }

    private fun lift(id: Int) {
        heldPads.remove(id)?.let { engine.noteOff(60 + it) }
        heldFaders.remove(id)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val index = e.actionIndex
        val id = e.getPointerId(index)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = (e.getX(index) - left) / scale
                val y = (e.getY(index) - top) / scale
                val pad = pads.indexOfFirst { it.contains(x, y) }
                val fader = faders.indexOfFirst {
                    x >= it.left - 20 && x <= it.right + 20 && y >= it.top - 8 && y <= it.bottom + 8
                }
                if (pad >= 0) {
                    app.selected = pad
                    heldPads[id] = pad
                    engine.noteOn(60 + pad, 0.88f)
                    invalidate()
                } else if (fader >= 0) {
                    heldFaders[id] = fader
                    setFader(fader, x)
                } else {
                    val button = buttons.indexOfFirst { it.contains(x, y) }
                    if (button >= 0) press(button)
                }
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) {
                heldFaders[e.getPointerId(i)]?.let { setFader(it, (e.getX(i) - left) / scale) }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> lift(id)
            MotionEvent.ACTION_CANCEL -> {
                heldPads.values.forEach { engine.noteOff(60 + it) }
                heldPads.clear()
                heldFaders.clear()
            }
        }
        return true
    }
}
