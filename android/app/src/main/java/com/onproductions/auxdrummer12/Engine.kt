package com.onproductions.auxdrummer12

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import kotlin.math.*
import kotlin.random.Random

const val RATE = 48000

class Pad(val name: String, var vol: Float, var pan: Float, var rel: Float) {
    var att = 0.002f
    var vel = 0.85f
    var mode = 0      // 0 one-shot, 1 gate, 2 loop, 3 latch
    var choke = 0     // 0 none, 1 A, 2 B, 3 C
    var label = name
    var uri: String? = null
    var left = FloatArray(2)
    var right = left
    var rate = RATE
}

private class Voice(val pad: Int, val note: Int, val gain: Float) {
    var pos = 0.0
    var env = 0f
    var step = 0f
    var releasing = false
    var done = false
}

class Engine {
    val pads = listOf(
        Pad("Kick", 1f, 0f, .05f), Pad("Rim / Stick", .9f, -.15f, .03f),
        Pad("Snare", .95f, 0f, .06f), Pad("Clap", .85f, .1f, .08f),
        Pad("Closed Hat", .78f, -.25f, .025f), Pad("Open Hat", .72f, -.25f, .09f),
        Pad("Tambourine", .8f, .3f, .06f), Pad("Shaker Pulse", .75f, .25f, .08f),
        Pad("Conga High", .9f, -.35f, .05f), Pad("Conga Low", .95f, -.2f, .06f),
        Pad("Cowbell", .7f, .35f, .04f), Pad("Crash / Swell", .68f, .15f, .25f)
    )
    var master = 0.9f
    private val voices = ArrayList<Voice>()
    private val lock = Any()
    @Volatile private var running = false
    private var thread: Thread? = null

    init {
        pads[4].choke = 1; pads[5].choke = 1
        pads[8].choke = 2; pads[9].choke = 2
        pads[7].mode = 3
        pads[11].att = 0.008f
        for (i in pads.indices) resetPad(i)
    }

    fun setSample(i: Int, l: FloatArray, r: FloatArray, rate: Int, label: String, uri: String?) {
        synchronized(lock) {
            voices.removeAll { it.pad == i }
            val p = pads[i]
            p.left = l; p.right = r; p.rate = rate; p.label = label; p.uri = uri
        }
    }

    fun resetPad(i: Int) {
        val s = synth(i)
        setSample(i, s, s, RATE, pads[i].name, null)
    }

    private fun release(v: Voice, seconds: Float) {
        val step = max(v.env, 0.001f) / max(1f, seconds * RATE)
        v.step = if (v.releasing) max(v.step, step) else step
        v.releasing = true
    }

    // Notes 48-59 and 60-71 play the same pads at the same pitch
    fun noteOn(note: Int, velocity: Float) = synchronized(lock) {
        if (note !in 48..71) return@synchronized
        val i = (note - 48) % 12
        val p = pads[i]
        if (p.mode == 3) {
            val live = voices.filter { it.pad == i && !it.releasing }
            if (live.isNotEmpty()) {
                live.forEach { release(it, p.rel) }
                return@synchronized
            }
        }
        if (p.choke > 0) voices.forEach {
            if (it.pad != i && pads[it.pad].choke == p.choke) release(it, 0.025f)
        }
        if (voices.size >= 64) voices.removeAt(0)
        voices.add(Voice(i, note, p.vol * (1 - p.vel + p.vel * velocity)))
    }

    fun noteOff(note: Int) = synchronized(lock) {
        voices.forEach {
            val p = pads[it.pad]
            if (it.note == note && (p.mode == 1 || p.mode == 2)) release(it, p.rel)
        }
    }

    fun stopAll() = synchronized(lock) { voices.forEach { release(it, 0.02f) } }

    fun activeMask(): Int = synchronized(lock) {
        voices.fold(0) { mask, v -> mask or (1 shl v.pad) }
    }

    private fun mix(out: FloatArray) = synchronized(lock) {
        out.fill(0f)
        for (v in voices) {
            val p = pads[v.pad]
            val len = p.left.size
            val loop = p.mode >= 2
            val gl = min(1f, 1 - p.pan) * v.gain * master
            val gr = min(1f, 1 + p.pan) * v.gain * master
            val speed = p.rate.toDouble() / RATE
            for (n in 0 until out.size / 2) {
                v.env = if (v.releasing) v.env - v.step
                        else min(1f, v.env + 1f / (p.att * RATE))
                if (v.pos >= len) {
                    if (loop) v.pos %= len.toDouble() else v.done = true
                }
                if (v.releasing && v.env <= 0f) v.done = true
                if (v.done) break
                val a = v.pos.toInt()
                val b = if (loop) (a + 1) % len else min(a + 1, len - 1)
                val f = (v.pos - a).toFloat()
                out[n * 2] += (p.left[a] + f * (p.left[b] - p.left[a])) * v.env * gl
                out[n * 2 + 1] += (p.right[a] + f * (p.right[b] - p.right[a])) * v.env * gr
                v.pos += speed
            }
        }
        voices.removeAll { it.done }
        for (n in out.indices) out[n] = out[n].coerceIn(-1f, 1f)
    }

    fun start() {
        if (running) return
        running = true
        thread = Thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val format = AudioFormat.Builder()
                .setSampleRate(RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val track = AudioTrack.Builder()
                .setAudioFormat(format)
                .setAudioAttributes(attributes)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .setBufferSizeInBytes(AudioTrack.getMinBufferSize(
                    RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT))
                .build()
            val block = FloatArray(192 * 2)
            track.setBufferSizeInFrames(192 * 3)
            track.play()
            while (running) {
                mix(block)
                track.write(block, 0, block.size, AudioTrack.WRITE_BLOCKING)
            }
            track.release()
        }.also { it.start() }
    }

    fun stop() {
        running = false
        thread?.join()
        thread = null
    }

    private fun synth(i: Int): FloatArray {
        // duration, start Hz, end Hz, tone, noise, cutoff, Q, decay
        val kit = arrayOf(
            doubleArrayOf(.55, 155.0, 38.0, 1.0, .0, .0, .0, .5),
            doubleArrayOf(.12, 920.0, 380.0, .8, .0, .0, .0, .09),
            doubleArrayOf(.3, 210.0, 125.0, .6, .7, 1600.0, .0, .22),
            doubleArrayOf(.32, .0, .0, .0, 1.0, 1350.0, 1.1, .28),
            doubleArrayOf(.09, .0, .0, .0, .65, 7200.0, .0, .075),
            doubleArrayOf(.65, .0, .0, .0, .55, 6400.0, .0, .58),
            doubleArrayOf(.26, .0, .0, .0, 1.0, 8800.0, 1.6, .22),
            doubleArrayOf(.6, .0, .0, .0, .9, 5600.0, 1.2, .25),
            doubleArrayOf(.3, 340.0, 245.0, .9, .0, .0, .0, .26),
            doubleArrayOf(.4, 215.0, 145.0, .95, .0, .0, .0, .36),
            doubleArrayOf(.28, 560.0, 560.0, .3, .0, .0, .0, .22),
            doubleArrayOf(1.8, .0, .0, .0, .55, 4200.0, .0, 1.7)
        )
        val (dur, f0, f1, tone, noise) = kit[i]
        val cutoff = kit[i][5]
        val q = kit[i][6]
        val decay = kit[i][7]

        val w = 2 * PI * cutoff / RATE
        val c = cos(w)
        val alpha = sin(w) / (2 * if (q > 0) q else .707)
        val a0 = 1 + alpha
        val b0 = if (q > 0) alpha / a0 else (1 + c) / 2 / a0
        val b1 = if (q > 0) 0.0 else -(1 + c) / a0
        val b2 = if (q > 0) -alpha / a0 else b0
        val a1 = -2 * c / a0
        val a2 = (1 - alpha) / a0

        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        var ph = 0.0; var ph2 = 0.0
        val random = Random(i + 1)

        return FloatArray((dur * RATE).toInt()) { n ->
            var t = n.toDouble() / RATE
            if (i == 3) t = if (t < .033) (t % .011) * 4 else t - .033
            if (i == 7) t %= .3
            if (f0 > 0) ph += f0 * (f1 / f0).pow(min(1.0, t / .09)) / RATE
            ph2 += 845.0 / RATE
            var s = if (i == 10)
                (if (ph % 1 < .5) 1.0 else -1.0) + (if (ph2 % 1 < .5) 1.0 else -1.0)
            else sin(2 * PI * ph)
            s *= tone
            if (noise > 0) {
                val x = random.nextDouble() * 2 - 1
                val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
                x2 = x1; x1 = x; y2 = y1; y1 = y
                s += y * noise
            }
            val fade = if (i == 7) min(1.0, t / .035) else 1.0
            (s * exp(-6.9 * t / decay) * fade).toFloat()
        }
    }
}
