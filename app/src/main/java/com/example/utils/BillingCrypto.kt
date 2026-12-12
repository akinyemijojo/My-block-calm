package com.example.utils

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.BuildConfig
import com.example.R
import com.example.data.remote.OPayBillingInfo
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts Admin OPay receiving details at rest:
 * - Cloud envelope (Firestore /app_config/billing): AES-256-GCM with random 96-bit IV and
 *   app-bound HKDF-SHA256 key so raw OPay numbers & WhatsApp contacts are never stored in plaintext.
 * - Local cache (SharedPreferences): Hardware-backed AndroidKeyStore AES-256-GCM key.
 */
object BillingCrypto {

    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_LENGTH_BYTES = 12
    private const val GCM_TAG_LENGTH_BITS = 128

    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val LOCAL_KEY_ALIAS = "blockmaster_billing_local_aes_key"
    private const val LOCAL_PREFS_NAME = "bm_secure_billing_cache"
    private const val LOCAL_PREF_CIPHER_KEY = "encrypted_billing_blob"

    private val secureRandom = SecureRandom()

    fun maskAccountNumber(accountNumber: String): String {
        val digits = accountNumber.filter { it.isDigit() }
        return if (digits.length >= 4) "******${digits.takeLast(4)}" else "**********"
    }

    fun encryptBillingEnvelope(context: Context, info: OPayBillingInfo): String {
        val payloadJson = JSONObject().apply {
            put("bankName", info.bankName.trim())
            put("accountNumber", info.accountNumber.filter { it.isDigit() })
            put("accountName", info.accountName.trim())
            put("whatsappNumber", info.whatsappNumber.trim())
        }.toString()

        val key = deriveCloudEnvelopeKey(context)
        val iv = ByteArray(GCM_IV_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        val cipherBytes = cipher.doFinal(payloadJson.toByteArray(StandardCharsets.UTF_8))

        val combined = ByteArray(iv.size + cipherBytes.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(cipherBytes, 0, combined, iv.size, cipherBytes.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    fun decryptBillingEnvelope(context: Context, encryptedBase64: String): OPayBillingInfo? {
        if (encryptedBase64.isBlank()) return null
        return runCatching {
            val combined = Base64.decode(encryptedBase64.trim(), Base64.DEFAULT)
            if (combined.size <= GCM_IV_LENGTH_BYTES + 16) return null
            val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
            val cipherBytes = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)

            val key = deriveCloudEnvelopeKey(context)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            val plainJson = String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
            val json = JSONObject(plainJson)

            val accountNumber = json.optString("accountNumber", "").filter { it.isDigit() }
            if (accountNumber.length != 10) return null

            OPayBillingInfo(
                bankName = json.optString("bankName", "OPay (OPay Digital Services Ltd / Paycom)").ifBlank {
                    "OPay (OPay Digital Services Ltd / Paycom)"
                },
                accountNumber = accountNumber,
                accountName = json.optString("accountName", "Akinyemi Joseph Olusegun").ifBlank {
                    "Akinyemi Joseph Olusegun"
                },
                whatsappNumber = json.optString("whatsappNumber", "").trim()
            )
        }.getOrNull()
    }

    fun saveEncryptedLocalCache(context: Context, info: OPayBillingInfo) {
        if (!info.isAccountConfigured) return
        runCatching {
            val payloadJson = JSONObject().apply {
                put("bankName", info.bankName.trim())
                put("accountNumber", info.accountNumber.filter { it.isDigit() })
                put("accountName", info.accountName.trim())
                put("whatsappNumber", info.whatsappNumber.trim())
            }.toString()

            val localKey = getOrCreateAndroidKeyStoreKey() ?: return
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, localKey)
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(payloadJson.toByteArray(StandardCharsets.UTF_8))

            val combined = ByteArray(1 + iv.size + cipherBytes.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(cipherBytes, 0, combined, 1 + iv.size, cipherBytes.size)
            val encoded = Base64.encodeToString(combined, Base64.NO_WRAP)

            context.applicationContext
                .getSharedPreferences(LOCAL_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(LOCAL_PREF_CIPHER_KEY, encoded)
                .apply()
        }
    }

    fun loadEncryptedLocalCache(context: Context): OPayBillingInfo? {
        return runCatching {
            val encoded = context.applicationContext
                .getSharedPreferences(LOCAL_PREFS_NAME, Context.MODE_PRIVATE)
                .getString(LOCAL_PREF_CIPHER_KEY, null)
                ?: return null
            val combined = Base64.decode(encoded, Base64.DEFAULT)
            if (combined.size < 16) return null
            val ivLen = combined[0].toInt() and 0xFF
            if (ivLen < 12 || combined.size <= 1 + ivLen + 16) return null
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val cipherBytes = combined.copyOfRange(1 + ivLen, combined.size)

            val localKey = getOrCreateAndroidKeyStoreKey() ?: return null
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, localKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            val json = JSONObject(String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8))
            val accountNumber = json.optString("accountNumber", "").filter { it.isDigit() }
            if (accountNumber.length != 10) return null

            OPayBillingInfo(
                bankName = json.optString("bankName", "OPay (OPay Digital Services Ltd / Paycom)"),
                accountNumber = accountNumber,
                accountName = json.optString("accountName", "Akinyemi Joseph Olusegun"),
                whatsappNumber = json.optString("whatsappNumber", "").trim()
            )
        }.getOrNull()
    }

    /**
     * HKDF-SHA256 derivation bound to the project's Firebase configuration resources + appId
     * (compatible with Android minSdk 24+).
     */
    private fun deriveCloudEnvelopeKey(context: Context): SecretKey {
        val appCtx = context.applicationContext
        val res = appCtx.resources
        val dbId = runCatching { res.getString(R.string.firestore_database_id) }.getOrDefault("")
        val googleKeyResId = res.getIdentifier("google_api_key", "string", appCtx.packageName)
        val googleApiKey = if (googleKeyResId != 0) {
            runCatching { res.getString(googleKeyResId) }.getOrDefault("")
        } else {
            runCatching { com.google.firebase.FirebaseApp.getInstance().options.apiKey }.getOrDefault("")
        }
        val appId = BuildConfig.APPLICATION_ID

        val ikm = "$appId|$dbId|$googleApiKey|blockmaster_opay_v2".toByteArray(StandardCharsets.UTF_8)
        val salt = "AJO_BLOCKMASTER_OPAY_AES256_SALT_V2".toByteArray(StandardCharsets.UTF_8)
        val info = "opay_billing_envelope_aes_256_gcm".toByteArray(StandardCharsets.UTF_8)

        // HKDF-Extract
        val extractMac = Mac.getInstance("HmacSHA256").apply {
            init(SecretKeySpec(salt, "HmacSHA256"))
        }
        val prk = extractMac.doFinal(ikm)

        // HKDF-Expand (single 32-byte block for AES-256)
        val expandMac = Mac.getInstance("HmacSHA256").apply {
            init(SecretKeySpec(prk, "HmacSHA256"))
            update(info)
            update(0x01.toByte())
        }
        val keyBytes = expandMac.doFinal().copyOf(32)
        return SecretKeySpec(keyBytes, "AES")
    }

    private fun getOrCreateAndroidKeyStoreKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(LOCAL_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val builder = KeyGenParameterSpec.Builder(
            LOCAL_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setUnlockedDeviceRequired(false)
        }
        keyGenerator.init(builder.build())
        return keyGenerator.generateKey()
    }
}
