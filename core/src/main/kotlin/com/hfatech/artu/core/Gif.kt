package com.hfatech.artu.core

import java.io.ByteArrayOutputStream
import java.io.OutputStream

/**
 * A small animated-GIF writer (GIF89a, looping) in pure Kotlin. Frames come in as ARGB pixels (what Android's Bitmap
 * gives); each frame gets its own 256-colour palette (median cut), then LZW compression.
 */
class GifEncoder(private val out: OutputStream, private val width: Int, private val height: Int, private val loop: Boolean = true) {
    private var started = false
    var frames = 0
        private set

    private fun writeShort(v: Int) {
        out.write(v and 0xff)
        out.write((v shr 8) and 0xff)
    }

    private fun header() {
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        writeShort(width)
        writeShort(height)
        out.write(0x70) // no global colour table, 8 bits of colour resolution
        out.write(0)
        out.write(0)
        if (loop) { // NETSCAPE2.0: loop forever
            out.write(0x21)
            out.write(0xff)
            out.write(11)
            out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
            out.write(3)
            out.write(1)
            writeShort(0)
            out.write(0)
        }
        started = true
    }

    /** argb: width*height pixels. delayMs: how long this frame stays (GIF counts in 1/100 s). */
    fun addFrame(argb: IntArray, delayMs: Int) {
        require(argb.size == width * height) { "frame size does not match" }
        if (!started) header()
        val (palette, indices) = Quantizer.quantize(argb, 256)
        // graphic control extension
        out.write(0x21)
        out.write(0xf9)
        out.write(4)
        out.write(0)
        writeShort(maxOf(2, delayMs / 10))
        out.write(0)
        out.write(0)
        // image descriptor with a local colour table of 256 entries
        out.write(0x2c)
        writeShort(0)
        writeShort(0)
        writeShort(width)
        writeShort(height)
        out.write(0x87)
        for (k in 0 until 256) {
            val c = if (k < palette.size) palette[k] else 0
            out.write((c shr 16) and 0xff)
            out.write((c shr 8) and 0xff)
            out.write(c and 0xff)
        }
        Lzw.write(out, indices, 8)
        frames++
    }

    fun finish() {
        if (!started) header()
        out.write(0x3b)
        out.flush()
    }
}

/** Median-cut colour reduction with a nearest-colour cache. */
object Quantizer {
    fun quantize(argb: IntArray, maxColors: Int): Pair<IntArray, ByteArray> {
        val step = maxOf(1, argb.size / 40_000) // a sample is enough to choose the palette
        val sample = IntArray((argb.size + step - 1) / step) { argb[it * step] and 0xffffff }
        val boxes = ArrayList<IntArray>()
        boxes.add(sample)
        while (boxes.size < maxColors) {
            var best = -1
            var bestRange = -1
            var bestChannel = 0
            for ((bi, box) in boxes.withIndex()) {
                if (box.size < 2) continue
                for (ch in 0..2) {
                    val shift = 16 - ch * 8
                    var lo = 255
                    var hi = 0
                    for (c in box) {
                        val v = (c shr shift) and 0xff
                        if (v < lo) lo = v
                        if (v > hi) hi = v
                    }
                    if (hi - lo > bestRange) {
                        bestRange = hi - lo
                        best = bi
                        bestChannel = ch
                    }
                }
            }
            if (best < 0 || bestRange <= 0) break
            val shift = 16 - bestChannel * 8
            val sorted = boxes[best].sortedBy { (it shr shift) and 0xff }.toIntArray()
            val mid = sorted.size / 2
            boxes[best] = sorted.copyOfRange(0, mid)
            boxes.add(sorted.copyOfRange(mid, sorted.size))
        }
        val palette = IntArray(boxes.size) { i ->
            val b = boxes[i]
            var r = 0L
            var g = 0L
            var bl = 0L
            for (c in b) {
                r += (c shr 16) and 0xff
                g += (c shr 8) and 0xff
                bl += c and 0xff
            }
            val n = maxOf(1, b.size)
            (((r / n).toInt()) shl 16) or (((g / n).toInt()) shl 8) or (bl / n).toInt()
        }
        val cache = HashMap<Int, Int>()
        val idx = ByteArray(argb.size)
        for (i in argb.indices) {
            val c = argb[i] and 0xffffff
            val key = c and 0xf8fcf8 // nearby colours share an answer
            val k = cache.getOrPut(key) { nearest(palette, c) }
            idx[i] = k.toByte()
        }
        return palette to idx
    }

    private fun nearest(p: IntArray, c: Int): Int {
        val r = (c shr 16) and 0xff
        val g = (c shr 8) and 0xff
        val b = c and 0xff
        var best = 0
        var bestD = Int.MAX_VALUE
        for (i in p.indices) {
            val dr = ((p[i] shr 16) and 0xff) - r
            val dg = ((p[i] shr 8) and 0xff) - g
            val db = (p[i] and 0xff) - b
            val d = 2 * dr * dr + 4 * dg * dg + 3 * db * db
            if (d < bestD) {
                bestD = d
                best = i
            }
        }
        return best
    }
}

/** GIF's variable-length LZW, written in 255-byte sub-blocks. */
object Lzw {
    fun write(out: OutputStream, indices: ByteArray, minCodeSize: Int) {
        out.write(minCodeSize)
        val data = encode(indices, minCodeSize)
        var i = 0
        while (i < data.size) {
            val n = minOf(255, data.size - i)
            out.write(n)
            out.write(data, i, n)
            i += n
        }
        out.write(0)
    }

    fun encode(indices: ByteArray, minCodeSize: Int): ByteArray {
        val clear = 1 shl minCodeSize
        val eoi = clear + 1
        val buf = ByteArrayOutputStream()
        var bitBuf = 0L
        var bitCount = 0
        var codeSize = minCodeSize + 1
        fun emit(code: Int) {
            bitBuf = bitBuf or (code.toLong() shl bitCount)
            bitCount += codeSize
            while (bitCount >= 8) {
                buf.write((bitBuf and 0xff).toInt())
                bitBuf = bitBuf ushr 8
                bitCount -= 8
            }
        }
        val dict = HashMap<Int, Int>() // (prefix code shl 8 | next byte) -> code
        var next = eoi + 1
        emit(clear)
        if (indices.isEmpty()) {
            emit(eoi)
        } else {
            var prefix = indices[0].toInt() and 0xff
            for (k in 1 until indices.size) {
                val c = indices[k].toInt() and 0xff
                val key = (prefix shl 8) or c
                val found = dict[key]
                if (found != null) {
                    prefix = found
                    continue
                }
                emit(prefix)
                if (next < 4096) {
                    dict[key] = next++
                    if (next > (1 shl codeSize) && codeSize < 12) codeSize++
                } else {
                    emit(clear)
                    dict.clear()
                    next = eoi + 1
                    codeSize = minCodeSize + 1
                }
                prefix = c
            }
            emit(prefix)
            emit(eoi)
        }
        if (bitCount > 0) buf.write((bitBuf and 0xff).toInt())
        return buf.toByteArray()
    }
}
