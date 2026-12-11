package com.salespipeline.dialer.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The recorder listens on a port inside the phone. Other apps can reach that port too, so both ends first prove
 * that they know the secret key. The key itself is never sent.
 */
object Handshake {
    private const val NONCE = 16
    private const val PROOF = 32

    fun newKey(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }.toHex()

    /** Recorder side. Throws when the caller does not know the key. */
    fun asRecorder(key: String, input: DataInputStream, output: DataOutputStream) {
        val mine = nonce()
        output.write(mine); output.flush()
        val theirs = ByteArray(NONCE).also { input.readFully(it) }
        val proof = ByteArray(PROOF).also { input.readFully(it) }
        check(proof, proof(key, "app", mine, theirs))
        output.write(proof(key, "recorder", mine, theirs)); output.flush()
    }

    /** App side. Throws when the program on that port is not our recorder. */
    fun asApp(key: String, input: DataInputStream, output: DataOutputStream) {
        val theirs = ByteArray(NONCE).also { input.readFully(it) }
        val mine = nonce()
        output.write(mine); output.write(proof(key, "app", theirs, mine)); output.flush()
        val proof = ByteArray(PROOF).also { input.readFully(it) }
        check(proof, proof(key, "recorder", theirs, mine))
    }

    private fun nonce() = ByteArray(NONCE).also { SecureRandom().nextBytes(it) }

    private fun check(got: ByteArray, want: ByteArray) {
        if (!MessageDigest.isEqual(got, want)) throw IOException("wrong key")
    }

    private fun proof(key: String, who: String, a: ByteArray, b: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key.toByteArray(), "HmacSHA256"))
            update(who.toByteArray()); update(a); update(b)
            doFinal()
        }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}
