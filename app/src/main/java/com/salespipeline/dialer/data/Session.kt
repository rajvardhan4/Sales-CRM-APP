package com.salespipeline.dialer.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import com.salespipeline.dialer.core.Meta
import com.salespipeline.dialer.core.User
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** A signed-in user. Holds the session cookie, never the password. */
data class Session(val server: String, val cookie: String, val csrf: String, val user: User, val meta: Meta, internal val raw: JSONObject) {
    val account: String get() = "$server#${user.id}"
}

/**
 * Keeps the session between app starts, encrypted with a key that never leaves the phone's secure storage (Android
 * Keystore). The password is not stored anywhere. The file is not part of backups.
 */
class SessionStore(context: Context) {
    private val file = File(context.noBackupFilesDir, "session.bin")
    private val state = MutableStateFlow(load())
    val session = state.asStateFlow()
    /** Why the user was signed out, for the login page. */
    val message = MutableStateFlow<String?>(null)

    fun current(): Session? = state.value

    /** [me] is the answer of GET /api/auth/me. */
    @Synchronized fun save(server: String, cookie: String, me: JSONObject) {
        val o = JSONObject().put("server", server).put("cookie", cookie).put("me", me)
        runCatching {
            val c = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
            file.writeBytes(byteArrayOf(c.iv.size.toByte()) + c.iv + c.doFinal(o.toString().toByteArray()))
        }.onFailure { file.delete(); Log.w("SalesDialer", "session is not kept: ${it.javaClass.simpleName}") }
        message.value = null
        state.value = read(o)
    }

    @Synchronized fun clear(why: String? = null) {
        file.delete()
        message.value = why
        state.value = null
    }

    private fun load(): Session? = runCatching {
        if (!file.exists()) return null
        val b = file.readBytes()
        val n = b[0].toInt()
        val c = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 1, n)) }
        read(JSONObject(String(c.doFinal(b, 1 + n, b.size - 1 - n))))
    }.getOrElse { file.delete(); null }

    private fun read(o: JSONObject): Session {
        val me = o.getJSONObject("me")
        return Session(o.getString("server"), o.getString("cookie"), me.getString("csrfToken"), User.of(me.getJSONObject("user")), Meta.of(me.optJSONObject("meta") ?: JSONObject()), o)
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
            )
        }.generateKey()
    }

    private companion object { const val ALIAS = "session"; const val CIPHER = "AES/GCM/NoPadding" }
}
