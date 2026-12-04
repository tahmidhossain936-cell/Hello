package com.example.core.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Provides authenticated cryptography for Hello:
 * - ECDH (secp256r1) + HKDF-SHA256 + AES-256-GCM for private 1-to-1 E2EE messaging
 * - Android Keystore AES-256-GCM master key wrapping for identity private keys & local secrets
 * - AES-256-GCM encryption/decryption for Google Drive backup archives & local voice/cache files
 * - SHA-256 integrity hashing for P2P file transfers & privacy-preserving phone lookup
 */
class CryptoManager(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    data class EncryptedPayload(
        val ciphertextBase64: String,
        val ivBase64: String
    )

    @Synchronized
    fun getOrCreateIdentityKeyPair(uid: String): Pair<PublicKey, PrivateKey> {
        val pubKeyB64 = prefs.getString("pub_$uid", null)
        val wrappedPrivB64 = prefs.getString("priv_wrapped_$uid", null)
        val wrapIvB64 = prefs.getString("priv_iv_$uid", null)

        if (!pubKeyB64.isNullOrBlank() && !wrappedPrivB64.isNullOrBlank() && !wrapIvB64.isNullOrBlank()) {
            try {
                val pubBytes = Base64.decode(pubKeyB64, Base64.NO_WRAP)
                val wrappedBytes = Base64.decode(wrappedPrivB64, Base64.NO_WRAP)
                val wrapIv = Base64.decode(wrapIvB64, Base64.NO_WRAP)
                val privBytes = unwrapWithKeystore(wrappedBytes, wrapIv)
                val kf = KeyFactory.getInstance("EC")
                val pub = kf.generatePublic(X509EncodedKeySpec(pubBytes))
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privBytes))
                return pub to priv
            } catch (_: Exception) {
                // Regenerate if wrapped key cannot be recovered
            }
        }

        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        val pair = kpg.generateKeyPair()
        val (wrappedPriv, wrapIv) = wrapWithKeystore(pair.private.encoded)

        prefs.edit()
            .putString("pub_$uid", Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP))
            .putString("priv_wrapped_$uid", Base64.encodeToString(wrappedPriv, Base64.NO_WRAP))
            .putString("priv_iv_$uid", Base64.encodeToString(wrapIv, Base64.NO_WRAP))
            .apply()

        return pair.public to pair.private
    }

    fun getPublicKeyBase64(uid: String): String {
        val (pub, _) = getOrCreateIdentityKeyPair(uid)
        return Base64.encodeToString(pub.encoded, Base64.NO_WRAP)
    }

    fun encryptForPeer(
        senderUid: String,
        peerPublicKeyBase64: String,
        plaintext: String
    ): EncryptedPayload {
        val (_, privKey) = getOrCreateIdentityKeyPair(senderUid)
        val peerPubBytes = Base64.decode(peerPublicKeyBase64, Base64.NO_WRAP)
        val peerPubKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(peerPubBytes))
        val aesKey = deriveSharedAesKey(privKey, peerPubKey)
        return encryptAesGcm(aesKey, plaintext.toByteArray(StandardCharsets.UTF_8))
    }

    fun decryptFromPeer(
        receiverUid: String,
        peerPublicKeyBase64: String,
        ciphertextBase64: String,
        ivBase64: String
    ): String {
        val (_, privKey) = getOrCreateIdentityKeyPair(receiverUid)
        val peerPubBytes = Base64.decode(peerPublicKeyBase64, Base64.NO_WRAP)
        val peerPubKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(peerPubBytes))
        val aesKey = deriveSharedAesKey(privKey, peerPubKey)
        val plainBytes = decryptAesGcm(
            aesKey,
            Base64.decode(ciphertextBase64, Base64.NO_WRAP),
            Base64.decode(ivBase64, Base64.NO_WRAP)
        )
        return String(plainBytes, StandardCharsets.UTF_8)
    }

    private fun deriveSharedAesKey(privateKey: PrivateKey, peerPublicKey: PublicKey): SecretKey {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(peerPublicKey, true)
        val sharedSecret = agreement.generateSecret()
        // HKDF-Extract + Expand (RFC 5869) using HMAC-SHA256
        val prkMac = Mac.getInstance("HmacSHA256")
        prkMac.init(SecretKeySpec(HKDF_SALT, "HmacSHA256"))
        val prk = prkMac.doFinal(sharedSecret)

        val expandMac = Mac.getInstance("HmacSHA256")
        expandMac.init(SecretKeySpec(prk, "HmacSHA256"))
        expandMac.update(HKDF_INFO)
        expandMac.update(0x01.toByte())
        val okm = expandMac.doFinal()
        return SecretKeySpec(okm.copyOf(32), "AES")
    }

    fun getOrCreateBackupKey(uid: String, passphrase: String? = null): SecretKey {
        if (!passphrase.isNullOrBlank()) {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update("hello-backup-v1:$uid:".toByteArray(StandardCharsets.UTF_8))
            digest.update(passphrase.toByteArray(StandardCharsets.UTF_8))
            return SecretKeySpec(digest.digest(), "AES")
        }
        val wrapped = prefs.getString("backup_key_$uid", null)
        val iv = prefs.getString("backup_iv_$uid", null)
        if (!wrapped.isNullOrBlank() && !iv.isNullOrBlank()) {
            val raw = unwrapWithKeystore(
                Base64.decode(wrapped, Base64.NO_WRAP),
                Base64.decode(iv, Base64.NO_WRAP)
            )
            return SecretKeySpec(raw, "AES")
        }
        val keyGen = KeyGenerator.getInstance("AES")
        keyGen.init(256, SecureRandom())
        val key = keyGen.generateKey()
        val (wrappedBytes, wrapIv) = wrapWithKeystore(key.encoded)
        prefs.edit()
            .putString("backup_key_$uid", Base64.encodeToString(wrappedBytes, Base64.NO_WRAP))
            .putString("backup_iv_$uid", Base64.encodeToString(wrapIv, Base64.NO_WRAP))
            .apply()
        return key
    }

    fun encryptBytesWithKey(key: SecretKey, plainBytes: ByteArray): ByteArray {
        val iv = ByteArray(12).apply { SecureRandom().nextBytes(this) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(plainBytes)
        return iv + encrypted
    }

    fun decryptBytesWithKey(key: SecretKey, ivAndCiphertext: ByteArray): ByteArray {
        require(ivAndCiphertext.size > 12) { "Corrupt encrypted payload" }
        val iv = ivAndCiphertext.copyOfRange(0, 12)
        val ciphertext = ivAndCiphertext.copyOfRange(12, ivAndCiphertext.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }

    fun encryptLocalFile(plainBytes: ByteArray): ByteArray {
        val master = getOrCreateMasterKey()
        val iv = ByteArray(12).apply { SecureRandom().nextBytes(this) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, master, GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(plainBytes)
        return iv + encrypted
    }

    fun decryptLocalFile(ivAndCiphertext: ByteArray): ByteArray {
        require(ivAndCiphertext.size > 12) { "Corrupt encrypted file" }
        val master = getOrCreateMasterKey()
        val iv = ivAndCiphertext.copyOfRange(0, 12)
        val ciphertext = ivAndCiphertext.copyOfRange(12, ivAndCiphertext.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, master, GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun encryptAesGcm(key: SecretKey, plainBytes: ByteArray): EncryptedPayload {
        val iv = ByteArray(12).apply { SecureRandom().nextBytes(this) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(plainBytes)
        return EncryptedPayload(
            ciphertextBase64 = Base64.encodeToString(encrypted, Base64.NO_WRAP),
            ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        )
    }

    private fun decryptAesGcm(key: SecretKey, ciphertext: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val existing = keyStore.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun wrapWithKeystore(plainBytes: ByteArray): Pair<ByteArray, ByteArray> {
        val master = getOrCreateMasterKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, master)
        val wrapped = cipher.doFinal(plainBytes)
        return wrapped to cipher.iv
    }

    private fun unwrapWithKeystore(wrappedBytes: ByteArray, iv: ByteArray): ByteArray {
        val master = getOrCreateMasterKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, master, GCMParameterSpec(128, iv))
        return cipher.doFinal(wrappedBytes)
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.trim().toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256File(file: File): String {
        return file.inputStream().use { sha256Stream(it) }
    }

    fun sha256Stream(inputStream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        var read = inputStream.read(buffer)
        while (read > 0) {
            digest.update(buffer, 0, read)
            read = inputStream.read(buffer)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val PREFS_NAME = "hello_crypto_keystore_prefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val MASTER_KEY_ALIAS = "hello_master_wrap_key_v1"
        private val HKDF_SALT = "HelloMessengerE2EESalt".toByteArray(StandardCharsets.UTF_8)
        private val HKDF_INFO = "hello-e2ee-v1".toByteArray(StandardCharsets.UTF_8)
    }
}
