package com.example.frontend_android.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.frontend_android.core.ClientRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** No passwords or cached identity; tokens are encrypted using a non-exportable device key. */
class SessionStore(context: Context) {
    private val preferences = context.getSharedPreferences("hdr_session", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(Session(
        server = runCatching { ClientRules.server(preferences.getString("server", "")!!) }.getOrDefault("http://10.0.2.2:8080"),
        token = readToken(),
    ))
    val state = mutable.asStateFlow()

    @Synchronized fun login(expected: Session, token: String, user: User) {
        checkCurrent(expected)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        preferences.edit().putString("iv", encode(cipher.iv))
            .putString("token", encode(cipher.doFinal(token.toByteArray(Charsets.UTF_8)))).apply()
        mutable.value = expected.copy(token = token, user = user, revision = expected.revision + 1)
    }
    @Synchronized fun identify(expected: Session, user: User) {
        checkCurrent(expected)
        mutable.value = expected.copy(user = user)
    }
    @Synchronized fun logout(expected: Session? = null) {
        if (expected != null && expected.revision != mutable.value.revision) return
        preferences.edit().remove("token").remove("iv").apply()
        mutable.value = mutable.value.copy(token = null, user = null, revision = mutable.value.revision + 1)
    }
    @Synchronized fun server(value: String) {
        val normalized = ClientRules.server(value)
        if (normalized == mutable.value.server) return
        logout()
        preferences.edit().putString("server", normalized).apply()
        mutable.value = mutable.value.copy(server = normalized)
    }
    fun checkCurrent(expected: Session) {
        if (expected.revision != mutable.value.revision || expected.server != mutable.value.server) throw SessionChanged()
    }
    private fun readToken(): String? = runCatching {
        val token = preferences.getString("token", null) ?: return null
        val iv = preferences.getString("iv", null) ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(token, Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrElse {
        preferences.edit().remove("token").remove("iv").apply()
        null
    }
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("hdr_token", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("hdr_token", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun encode(value: ByteArray) = Base64.encodeToString(value, Base64.NO_WRAP)
}
