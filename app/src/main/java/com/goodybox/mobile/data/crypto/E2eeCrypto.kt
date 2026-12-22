package com.goodybox.mobile.data.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.goodybox.mobile.data.remote.SyncItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 跨端端到端加密原语（E2EE v1，与 Windows 桌面端 E2eeCrypto.cpp 字节级一致）：
 * - 密钥派生：PBKDF2WithHmacSHA256，200,000 次迭代，32B（AES-256）
 *   Salt = SHA-256("goodybox-e2ee-v1:" + username.trim().lowercase())
 * - 密文信封："gb1:" + Base64( IV[12] || Ciphertext[N] || Tag[16] )
 * - 本机保护：Android Keystore AES-256-GCM 封装密钥，明文口令与原始密钥永不落盘。
 */
object E2eeCrypto {
    const val KEY_BYTES = 32
    const val IV_BYTES = 12
    const val TAG_BITS = 128
    const val PBKDF2_ITERATIONS = 200_000
    private const val PREFIX = "gb1:"
    private const val KEYSTORE_ALIAS = "goodybox_e2ee_wrap_key"

    private val random = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    private data class SecretTodoFields(
        val title: String = "",
        val desc: String = "",
        val text: String = "",
        val done: Boolean = false,
        val time: String = "",
        val remindMinutes: Int = -1,
    )

    fun isEncryptedEnvelope(value: String?): Boolean = value?.startsWith(PREFIX) == true

    fun deriveMasterKey(username: String, passphrase: String): ByteArray {
        if (passphrase.isEmpty()) return ByteArray(0)
        val saltInput = "goodybox-e2ee-v1:${username.trim().lowercase()}".toByteArray(Charsets.UTF_8)
        val salt = MessageDigest.getInstance("SHA-256").digest(saltInput)
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BYTES * 8)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun encryptEnvelope(key32: ByteArray, plaintext: ByteArray, aad: ByteArray): String {
        if (key32.size != KEY_BYTES) return ""
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key32, "AES"), GCMParameterSpec(TAG_BITS, iv))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        val ctAndTag = cipher.doFinal(plaintext)
        val combined = ByteArray(iv.size + ctAndTag.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ctAndTag, 0, combined, iv.size, ctAndTag.size)
        return PREFIX + Base64.getEncoder().encodeToString(combined)
    }

    fun decryptEnvelope(key32: ByteArray, envelope: String, aad: ByteArray): ByteArray? {
        if (key32.size != KEY_BYTES || !isEncryptedEnvelope(envelope)) return null
        return runCatching {
            val combined = Base64.getDecoder().decode(envelope.removePrefix(PREFIX))
            if (combined.size < IV_BYTES + 16) return null
            val iv = combined.copyOfRange(0, IV_BYTES)
            val ctAndTag = combined.copyOfRange(IV_BYTES, combined.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key32, "AES"), GCMParameterSpec(TAG_BITS, iv))
            if (aad.isNotEmpty()) cipher.updateAAD(aad)
            cipher.doFinal(ctAndTag)
        }.getOrNull()
    }

    fun encryptSyncItem(plain: SyncItem, key32: ByteArray): SyncItem {
        if (key32.size != KEY_BYTES || plain.deleted) return plain
        val payload = json.encodeToString(
            SecretTodoFields(
                title = plain.title,
                desc = plain.desc,
                text = plain.text,
                done = plain.done,
                time = plain.time,
                remindMinutes = plain.remindMinutes,
            ),
        ).toByteArray(Charsets.UTF_8)
        val aad = "todo:${plain.uuid}".toByteArray(Charsets.UTF_8)
        val env = encryptEnvelope(key32, payload, aad)
        if (env.isEmpty()) return plain
        return plain.copy(
            title = "",
            desc = "",
            text = "",
            done = false,
            time = "",
            remindMinutes = -1,
            cipher = env,
        )
    }

    fun decryptSyncItem(wire: SyncItem, key32: ByteArray?): Pair<SyncItem, Boolean> {
        if (!isEncryptedEnvelope(wire.cipher)) return wire to true
        if (key32 == null || key32.size != KEY_BYTES) {
            return lockedFallback(wire) to false
        }
        val aad = "todo:${wire.uuid}".toByteArray(Charsets.UTF_8)
        val plainBytes = decryptEnvelope(key32, wire.cipher, aad) ?: return lockedFallback(wire) to false
        return runCatching {
            val fields = json.decodeFromString<SecretTodoFields>(plainBytes.toString(Charsets.UTF_8))
            wire.copy(
                title = fields.title,
                desc = fields.desc,
                text = fields.text,
                done = fields.done,
                time = fields.time,
                remindMinutes = fields.remindMinutes,
                cipher = "",
            ) to true
        }.getOrElse { lockedFallback(wire) to false }
    }

    private fun lockedFallback(wire: SyncItem): SyncItem {
        val label = "🔒 已加密（请在设置输入同步加密口令）"
        return wire.copy(title = label, text = label, desc = "")
    }

    /** Android Keystore 封装 32 字节主密钥 → "iv_b64:ct_b64" */
    fun wrapKeyWithKeystore(key32: ByteArray): String? {
        if (key32.size != KEY_BYTES) return null
        return runCatching {
            val ksKey = getOrCreateKeystoreKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, ksKey)
            val ct = cipher.doFinal(key32)
            val ivB64 = Base64.getEncoder().encodeToString(cipher.iv)
            val ctB64 = Base64.getEncoder().encodeToString(ct)
            "$ivB64:$ctB64"
        }.getOrNull()
    }

    /** Android Keystore 解封 32 字节主密钥 */
    fun unwrapKeyWithKeystore(wrapped: String?): ByteArray? {
        if (wrapped.isNullOrBlank()) return null
        val parts = wrapped.split(":", limit = 2)
        if (parts.size != 2) return null
        return runCatching {
            val ksKey = getOrCreateKeystoreKey()
            val iv = Base64.getDecoder().decode(parts[0])
            val ct = Base64.getDecoder().decode(parts[1])
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, ksKey, GCMParameterSpec(TAG_BITS, iv))
            cipher.doFinal(ct).takeIf { it.size == KEY_BYTES }
        }.getOrNull()
    }

    private fun getOrCreateKeystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }
}
