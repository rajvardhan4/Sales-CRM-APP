package com.salespipeline.dialer.recorder

import android.content.Context
import android.os.Build
import com.salespipeline.dialer.core.SelfSignedCert
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec

/** This app's identity for the phone's own wireless debugging. The key stays in the app's private storage, not in backups. */
class Adb(context: Context) : AbsAdbConnectionManager() {
    private val key: PrivateKey
    private val cert: Certificate

    init {
        api = Build.VERSION.SDK_INT
        val keyFile = File(context.noBackupFilesDir, "adb.key")
        val certFile = File(context.noBackupFilesDir, "adb.crt")
        val saved = runCatching {
            KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes())) to
                certFile.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
        }.getOrNull()
        if (saved != null) {
            key = saved.first; cert = saved.second
        } else {
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            key = pair.private; cert = SelfSignedCert.create(pair, "Sales Dialer")
            keyFile.writeBytes(key.encoded); certFile.writeBytes(cert.encoded)
        }
    }

    override fun getPrivateKey() = key
    override fun getCertificate() = cert
    override fun getDeviceName() = "Sales Dialer"
}
