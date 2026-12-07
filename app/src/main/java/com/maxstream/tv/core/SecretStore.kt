package com.maxstream.tv.core

import android.content.Context
import android.security.KeyPairGeneratorSpec
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Calendar
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton
import javax.security.auth.x500.X500Principal

/** API 21: a random AES key is wrapped by an RSA key that never leaves AndroidKeyStore. */
@Singleton
class SecretStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = context.getSharedPreferences("vault", Context.MODE_PRIVATE)
    private val random = SecureRandom()
    private val alias = "maxstream_wrapping_v1"
    @Volatile private var cachedKey: SecretKeySpec? = null
    private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun un64(text: String) = Base64.decode(text, Base64.NO_WRAP)
    @Suppress("DEPRECATION")
    @Synchronized private fun key(): SecretKeySpec {
        cachedKey?.let { return it }
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!ks.containsAlias(alias)) {
            val start = Calendar.getInstance()
            val end = Calendar.getInstance().apply { add(Calendar.YEAR, 30) }
            val spec = KeyPairGeneratorSpec.Builder(context).setAlias(alias)
                .setSubject(X500Principal("CN=MAX STREAM"))
                .setSerialNumber(BigInteger.ONE).setStartDate(start.time).setEndDate(end.time).build()
            KeyPairGenerator.getInstance("RSA", "AndroidKeyStore").apply { initialize(spec) }.generateKeyPair()
        }
        var wrapped = prefs.getString("wrapped", null)
        if (wrapped == null) {
            val bytes = ByteArray(32).also { random.nextBytes(it) }
            val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            cipher.init(Cipher.ENCRYPT_MODE, ks.getCertificate(alias).publicKey)
            wrapped = b64(cipher.doFinal(bytes))
            check(prefs.edit().putString("wrapped", wrapped).commit())
        }
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.DECRYPT_MODE, ks.getKey(alias, null))
        return SecretKeySpec(cipher.doFinal(un64(wrapped)), "AES").also { cachedKey = it }
    }
    fun encrypt(text: String): String {
        if (text.isEmpty()) return ""
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return "enc:" + b64(iv + cipher.doFinal(text.toByteArray(Charsets.UTF_8)))
    }
    fun decrypt(text: String): String {
        if (!text.startsWith("enc:")) return text
        val bytes = un64(text.removePrefix("enc:"))
        require(bytes.size >= 28) { "Invalid encrypted value" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        return cipher.doFinal(bytes.copyOfRange(12, bytes.size)).toString(Charsets.UTF_8)
    }
}
