package com.salespipeline.dialer.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** A small self-signed certificate. Wireless debugging only looks at the key in it; the phone checks that key at pairing. */
object SelfSignedCert {
    fun create(pair: KeyPair, commonName: String, now: Date = Date()): X509Certificate {
        val sha256Rsa = seq(tlv(0x06, hex("2A864886F70D01010B")), byteArrayOf(5, 0))
        val name = seq(tlv(0x31, seq(tlv(0x06, hex("550403")), tlv(0x0C, commonName.toByteArray()))))
        val day = 86_400_000L
        val body = seq(
            tlv(0xA0, int(BigInteger.valueOf(2))),
            int(BigInteger.valueOf(now.time)),
            sha256Rsa,
            name,
            seq(time(Date(now.time - day)), time(Date(now.time + 20 * 365 * day))),
            name,
            pair.public.encoded,
        )
        val signature = Signature.getInstance("SHA256withRSA").run { initSign(pair.private); update(body); sign() }
        val der = seq(body, sha256Rsa, tlv(0x03, byteArrayOf(0) + signature))
        return CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate
    }

    private fun seq(vararg parts: ByteArray) = tlv(0x30, parts.fold(ByteArray(0)) { a, b -> a + b })
    private fun int(v: BigInteger) = tlv(0x02, v.toByteArray())
    private fun time(d: Date) = tlv(0x17, SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).run { timeZone = TimeZone.getTimeZone("UTC"); format(d) }.toByteArray())
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun tlv(tag: Int, value: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        write(tag)
        val n = value.size
        when {
            n < 0x80 -> write(n)
            n < 0x100 -> { write(0x81); write(n) }
            else -> { write(0x82); write(n shr 8); write(n and 0xff) }
        }
        write(value)
    }.toByteArray()
}
