package com.onproductions.auxdrummer12

import android.content.Context
import android.media.*
import android.media.midi.*
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import java.nio.ByteOrder

class MidiInput(context: Context, private val engine: Engine) {
    private val manager = context.getSystemService(Context.MIDI_SERVICE) as? MidiManager
    private val handler = Handler(Looper.getMainLooper())
    private val open = HashMap<Int, MidiDevice>()

    private val callback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(info: MidiDeviceInfo) = connect(info)
        override fun onDeviceRemoved(info: MidiDeviceInfo) {
            open.remove(info.id)?.close()
            engine.stopAll()
        }
    }

    @Suppress("DEPRECATION")
    fun start() {
        val m = manager ?: return
        m.registerDeviceCallback(callback, handler)
        m.devices.forEach { connect(it) }
    }

    fun stop() {
        manager?.unregisterDeviceCallback(callback)
        open.values.forEach { it.close() }
        open.clear()
    }

    private fun connect(info: MidiDeviceInfo) {
        if (info.outputPortCount == 0 || open.containsKey(info.id)) return
        manager?.openDevice(info, { device ->
            if (device != null) {
                open[info.id] = device
                for (port in 0 until info.outputPortCount) {
                    device.openOutputPort(port)?.connect(receiver())
                }
            }
        }, handler)
    }

    private fun receiver() = object : MidiReceiver() {
        private var status = 0
        private var first = -1

        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
            for (i in offset until offset + count) {
                val b = msg[i].toInt() and 0xff
                if (b >= 0xf8) continue
                if (b >= 0x80) {
                    status = if (b < 0xf0) b else 0
                    first = -1
                    continue
                }
                val type = status and 0xf0
                if (type != 0x80 && type != 0x90 && type != 0xb0) continue
                if (first < 0) { first = b; continue }
                when {
                    type == 0x90 && b > 0 -> engine.noteOn(first, b / 127f)
                    type == 0x80 || type == 0x90 -> engine.noteOff(first)
                    first == 120 || first == 123 -> engine.stopAll()
                }
                first = -1
            }
        }
    }
}

// Reads WAV, MP3, OGG and similar files (up to 60 seconds). Run off the main thread.
fun loadSample(context: Context, engine: Engine, pad: Int, uri: Uri): Boolean {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        extractor.setDataSource(context, uri, null)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/")
        } ?: return false
        val format = extractor.getTrackFormat(track)
        extractor.selectTrack(track)
        codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, 0)
        codec.start()

        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var encoding = AudioFormat.ENCODING_PCM_16BIT
        var left = FloatArray(RATE)
        var right = FloatArray(RATE)
        var size = 0
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var idle = 0

        while (idle < 500) {
            if (!inputDone) {
                val i = codec.dequeueInputBuffer(5000)
                if (i >= 0) {
                    val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                    if (n < 0) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val o = codec.dequeueOutputBuffer(info, 5000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val f = codec.outputFormat
                rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                if (f.containsKey(MediaFormat.KEY_PCM_ENCODING))
                    encoding = f.getInteger(MediaFormat.KEY_PCM_ENCODING)
            }
            if (o < 0) { idle++; continue }
            idle = 0

            val data = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
            data.position(info.offset)
            data.limit(info.offset + info.size)
            val width = when (encoding) {
                AudioFormat.ENCODING_PCM_FLOAT, 22 -> 4
                21 -> 3
                else -> 2
            }
            fun next(): Float = when (encoding) {
                AudioFormat.ENCODING_PCM_FLOAT -> data.float
                22 -> data.int / 2147483648f
                21 -> {
                    val a = data.get().toInt() and 0xff
                    val b = data.get().toInt() and 0xff
                    val c = data.get().toInt()
                    (a or (b shl 8) or (c shl 16)) / 8388608f
                }
                else -> data.short / 32768f
            }
            while (data.remaining() >= width * channels && size < rate * 60) {
                if (size == left.size) {
                    left = left.copyOf(size * 2)
                    right = right.copyOf(size * 2)
                }
                left[size] = next()
                right[size] = if (channels > 1) next() else left[size]
                repeat(channels - 2) { next() }
                size++
            }
            codec.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || size >= rate * 60) break
        }
        if (size < 2) return false

        var name = "Sample"
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) name = it.getString(0).substringBeforeLast('.').take(18)
        }
        engine.setSample(pad, left.copyOf(size), right.copyOf(size), rate, name, uri.toString())
        return true
    } catch (e: Exception) {
        return false
    } finally {
        codec?.release()
        extractor.release()
    }
}
