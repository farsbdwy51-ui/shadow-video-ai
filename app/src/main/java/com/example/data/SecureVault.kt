package com.example.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.studioVaultDataStore: DataStore<Preferences> by preferencesDataStore(name = "shadow_studio_vault")

data class CustomEngineConfig(
    val id: String,
    val name: String,
    val endpointUrl: String,
    val engineType: String, // "HUGGINGFACE" or "CUSTOM_REST"
    val modelId: String
)

class SecureVault(private val context: Context) {

    private val keyAlias = "shadow_video_engine_vault_key"
    private val customEnginesKey = stringPreferencesKey("custom_engines_json")
    private val languageKey = stringPreferencesKey("studio_language")
    private val activeEngineKey = stringPreferencesKey("active_engine_id")

    private fun getOrCreateAesKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateAesKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        if (combined.size <= 12) return ""
        val iv = combined.copyOfRange(0, 12)
        val cipherBytes = combined.copyOfRange(12, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateAesKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }

    suspend fun saveEngineApiKey(engineId: String, rawApiKey: String) {
        val prefKey = stringPreferencesKey("enc_key_$engineId")
        context.studioVaultDataStore.edit { prefs ->
            if (rawApiKey.isBlank()) {
                prefs.remove(prefKey)
            } else {
                prefs[prefKey] = encrypt(rawApiKey.trim())
            }
        }
    }

    suspend fun getEngineApiKey(engineId: String): String {
        val prefKey = stringPreferencesKey("enc_key_$engineId")
        val encoded = context.studioVaultDataStore.data.first()[prefKey] ?: return ""
        return try {
            decrypt(encoded)
        } catch (_: Exception) {
            ""
        }
    }

    suspend fun hasEngineApiKey(engineId: String): Boolean =
        getEngineApiKey(engineId).isNotBlank()

    fun observeLanguage(): Flow<String> =
        context.studioVaultDataStore.data.map { it[languageKey] ?: "ar" }

    suspend fun saveLanguage(lang: String) {
        context.studioVaultDataStore.edit { prefs ->
            prefs[languageKey] = if (lang == "en") "en" else "ar"
        }
    }

    fun observeActiveEngineId(): Flow<String> =
        context.studioVaultDataStore.data.map { it[activeEngineKey] ?: "gemini_motion" }

    suspend fun saveActiveEngineId(engineId: String) {
        context.studioVaultDataStore.edit { prefs ->
            prefs[activeEngineKey] = engineId
        }
    }

    fun observeCustomEngines(): Flow<List<CustomEngineConfig>> =
        context.studioVaultDataStore.data.map { prefs ->
            parseCustomEngines(prefs[customEnginesKey].orEmpty())
        }

    suspend fun addCustomEngine(config: CustomEngineConfig) {
        context.studioVaultDataStore.edit { prefs ->
            val current = parseCustomEngines(prefs[customEnginesKey].orEmpty()).toMutableList()
            current.removeAll { it.id == config.id }
            current.add(config)
            prefs[customEnginesKey] = serializeCustomEngines(current)
        }
    }

    suspend fun removeCustomEngine(engineId: String) {
        context.studioVaultDataStore.edit { prefs ->
            val current = parseCustomEngines(prefs[customEnginesKey].orEmpty())
                .filterNot { it.id == engineId }
            prefs[customEnginesKey] = serializeCustomEngines(current)
            prefs.remove(stringPreferencesKey("enc_key_$engineId"))
        }
    }

    private fun parseCustomEngines(raw: String): List<CustomEngineConfig> {
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                CustomEngineConfig(
                    id = obj.optString("id"),
                    name = obj.optString("name"),
                    endpointUrl = obj.optString("endpointUrl"),
                    engineType = obj.optString("engineType", "CUSTOM_REST"),
                    modelId = obj.optString("modelId")
                ).takeIf { it.id.isNotBlank() && it.name.isNotBlank() }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun serializeCustomEngines(list: List<CustomEngineConfig>): String {
        val arr = JSONArray()
        list.forEach { cfg ->
            arr.put(JSONObject().apply {
                put("id", cfg.id)
                put("name", cfg.name)
                put("endpointUrl", cfg.endpointUrl)
                put("engineType", cfg.engineType)
                put("modelId", cfg.modelId)
            })
        }
        return arr.toString()
    }
}
