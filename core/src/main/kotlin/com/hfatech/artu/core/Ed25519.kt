package com.hfatech.artu.core

import java.math.BigInteger
import java.security.MessageDigest

/**
 * Ed25519 signature VERIFICATION only (port of the desktop's _ed25519.py; no signing, no dependencies).
 * Artu uses it to check that a Store skill was signed by the publisher. Only the public key ships in the app.
 * Points use extended coordinates (no division per step), so a check takes a few milliseconds.
 */
object Ed25519 {
    private val TWO: BigInteger = BigInteger.valueOf(2)
    private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val L: BigInteger = BigInteger.ONE.shiftLeft(252).add(BigInteger("27742317777372353535851937790883648493"))
    private val D: BigInteger = BigInteger.valueOf(-121665).multiply(inv(BigInteger.valueOf(121666))).mod(P)
    private val D2: BigInteger = D.shiftLeft(1).mod(P)
    private val I: BigInteger = BigInteger.valueOf(2).modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)

    private fun inv(x: BigInteger): BigInteger = x.modPow(P.subtract(TWO), P)

    /** Extended coordinates: x = X/Z, y = Y/Z, x*y = T/Z. */
    private class Pt(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger)

    private val ZERO_PT = Pt(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)

    private fun add(p: Pt, q: Pt): Pt {
        val a = p.y.subtract(p.x).multiply(q.y.subtract(q.x)).mod(P)
        val b = p.y.add(p.x).multiply(q.y.add(q.x)).mod(P)
        val c = p.t.multiply(D2).multiply(q.t).mod(P)
        val d = p.z.shiftLeft(1).multiply(q.z).mod(P)
        val e = b.subtract(a)
        val f = d.subtract(c)
        val g = d.add(c)
        val h = b.add(a)
        return Pt(e.multiply(f).mod(P), g.multiply(h).mod(P), f.multiply(g).mod(P), e.multiply(h).mod(P))
    }

    private fun mul(p: Pt, e: BigInteger): Pt {
        var q = ZERO_PT
        for (i in e.bitLength() - 1 downTo 0) {
            q = add(q, q)
            if (e.testBit(i)) q = add(q, p)
        }
        return q
    }

    private fun xRecover(y: BigInteger): BigInteger {
        val yy = y.multiply(y)
        val xx = yy.subtract(BigInteger.ONE).multiply(inv(D.multiply(yy).add(BigInteger.ONE))).mod(P)
        var x = xx.modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P)
        if (x.multiply(x).subtract(xx).mod(P).signum() != 0) x = x.multiply(I).mod(P)
        if (x.testBit(0)) x = P.subtract(x)
        return x
    }

    private val BY: BigInteger = BigInteger.valueOf(4).multiply(inv(BigInteger.valueOf(5))).mod(P)
    private val BX: BigInteger = xRecover(BY)
    private val B = Pt(BX, BY, BigInteger.ONE, BX.multiply(BY).mod(P))

    private fun leInt(b: ByteArray): BigInteger = BigInteger(1, b.reversedArray())

    private fun onCurve(x: BigInteger, y: BigInteger): Boolean {
        val xx = x.multiply(x)
        val yy = y.multiply(y)
        return yy.subtract(xx).subtract(BigInteger.ONE).subtract(D.multiply(xx).multiply(yy)).mod(P).signum() == 0
    }

    private fun decodePoint(s: ByteArray): Pt {
        val yb = s.copyOf()
        val sign = (yb[31].toInt() shr 7) and 1
        yb[31] = (yb[31].toInt() and 0x7f).toByte()
        val y = leInt(yb)
        if (y >= P) throw IllegalArgumentException("y out of range")
        var x = xRecover(y)
        if ((if (x.testBit(0)) 1 else 0) != sign) x = P.subtract(x)
        if (!onCurve(x, y)) throw IllegalArgumentException("point is not on the curve")
        return Pt(x, y, BigInteger.ONE, x.multiply(y).mod(P))
    }

    private fun same(p: Pt, q: Pt): Boolean =
        p.x.multiply(q.z).subtract(q.x.multiply(p.z)).mod(P).signum() == 0 &&
            p.y.multiply(q.z).subtract(q.y.multiply(p.z)).mod(P).signum() == 0

    /** True only if signature is a valid Ed25519 signature of message by publicKey. */
    fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
        return try {
            if (publicKey.size != 32 || signature.size != 64) return false
            val r = decodePoint(signature.copyOfRange(0, 32))
            val a = decodePoint(publicKey)
            val s = leInt(signature.copyOfRange(32, 64))
            if (s >= L) return false
            val md = MessageDigest.getInstance("SHA-512")
            md.update(signature, 0, 32)
            md.update(publicKey)
            md.update(message)
            val h = leInt(md.digest()).mod(L)
            same(mul(B, s), add(r, mul(a, h)))
        } catch (e: Exception) {
            false
        }
    }
}

/** URL-safe base64 without padding, as the website writes it. */
object B64u {
    fun decode(text: String): ByteArray {
        val t = text.trim()
        return java.util.Base64.getUrlDecoder().decode(t + "=".repeat((4 - t.length % 4) % 4))
    }

    fun encode(bytes: ByteArray): String = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
