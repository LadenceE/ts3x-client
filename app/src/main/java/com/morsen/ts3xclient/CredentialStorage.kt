package com.morsen.ts3xclient

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Credentials are stored as one authenticated record per preference file. */
internal interface CredentialStorage {
    fun read(): String?
    fun legacy(key: String): String?
    fun write(value: String)
}

internal class EncryptedPreferences(
    context: Context,
    private val name: String,
    private vararg val legacyKeys: String
) : CredentialStorage {
    private val prefs = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val alias = "ts3x.$name.v1"

    override fun read(): String? {
        val record = prefs.getString(RECORD, null) ?: return null
        return CredentialCipher.open(key(create = false), alias, record)
    }

    override fun legacy(key: String): String? = prefs.getString(key, null)

    override fun write(value: String) {
        val previous = prefs.getString(RECORD, null)
        val old = legacyKeys.associateWith(::legacy)
        val encrypted = CredentialCipher.seal(key(create = previous == null), alias, value)
        val editor = prefs.edit().putString(RECORD, encrypted)
        legacyKeys.forEach { editor.remove(it) }
        // A failed commit can still update SharedPreferences' in-memory map.
        // Roll that back as well so a later connection cannot use unsaved data.
        if (!editor.commit()) {
            val rollback = prefs.edit().putString(RECORD, previous)
            old.forEach { (key, data) -> rollback.putString(key, data) }
            rollback.commit()
            error("Credential storage write failed")
        }
    }

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create && !store.containsAlias(alias)) { "Saved credential key unavailable" }
        val spec = KeyGenParameterSpec.Builder(
            alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(spec)
            generateKey()
        }
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val RECORD = "credentials_v1"
    }
}

internal object CredentialCipher {
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_SIZE = 12
    private const val TAG_BITS = 128

    fun seal(key: SecretKey, domain: String, value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(domain.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        check(iv.size == IV_SIZE)
        val payload = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(iv + payload)
    }

    fun open(key: SecretKey, domain: String, record: String): String {
        val bytes = Base64.getDecoder().decode(record)
        require(bytes.size >= IV_SIZE + TAG_BITS / 8)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_SIZE))
        cipher.updateAAD(domain.toByteArray(Charsets.UTF_8))
        return String(cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE), Charsets.UTF_8)
    }
}
