package com.example.ai

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AiModelCatalogItem
import com.example.model.AiProviderType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.aiProviderDataStore by preferencesDataStore(name = "vibecode_ai_providers")

data class LocalAiProviderConfig(
    val geminiApiKey: String = "",
    val openRouterApiKey: String = "",
    val openCodeBaseUrl: String = "https://opencode.ai/zen/v1",
    val openCodeApiKey: String = "",
    val openCodeModelId: String = "big-pickle",
    val autoFailoverEnabled: Boolean = true,
    val hasManualModelOverride: Boolean = false,
    val voiceAutoSpeak: Boolean = true,
    val openRouterLastSyncedMs: Long = 0L,
    val openCodeLastSyncedMs: Long = 0L,
    val cachedOpenRouterModels: List<AiModelCatalogItem> = emptyList(),
    val cachedOpenCodeModels: List<AiModelCatalogItem> = emptyList()
)

/**
 * Stores user-entered AI API keys (Gemini BYOK, OpenRouter, OpenCode) AND daily synced
 * free open-source model catalogs strictly locally on-device via Jetpack DataStore.
 * Keys are NEVER synced to Firestore or hardcoded in the APK.
 */
class AiProviderPreferencesStore(private val context: Context) {

    private companion object {
        val KEY_GEMINI_API = stringPreferencesKey("user_gemini_api_key")
        val KEY_OPENROUTER_API = stringPreferencesKey("user_openrouter_api_key")
        val KEY_OPENCODE_URL = stringPreferencesKey("user_opencode_base_url")
        val KEY_OPENCODE_API = stringPreferencesKey("user_opencode_api_key")
        val KEY_OPENCODE_MODEL = stringPreferencesKey("user_opencode_model_id")
        val KEY_AUTO_FAILOVER = booleanPreferencesKey("ai_auto_failover_enabled")
        val KEY_MANUAL_MODEL_OVERRIDE = booleanPreferencesKey("ai_manual_model_override")
        val KEY_VOICE_AUTO_SPEAK = booleanPreferencesKey("voice_auto_speak_enabled")
        val KEY_OPENROUTER_SYNC_TS = longPreferencesKey("openrouter_last_synced_ms")
        val KEY_OPENCODE_SYNC_TS = longPreferencesKey("opencode_last_synced_ms")
        val KEY_OPENROUTER_CACHE = stringPreferencesKey("openrouter_daily_cache_json")
        val KEY_OPENCODE_CACHE = stringPreferencesKey("opencode_daily_cache_json")
    }

    val configFlow: Flow<LocalAiProviderConfig> = context.aiProviderDataStore.data.map { prefs ->
        LocalAiProviderConfig(
            geminiApiKey = prefs[KEY_GEMINI_API].orEmpty(),
            openRouterApiKey = prefs[KEY_OPENROUTER_API].orEmpty(),
            openCodeBaseUrl = prefs[KEY_OPENCODE_URL]?.ifBlank { "https://opencode.ai/zen/v1" }
                ?: "https://opencode.ai/zen/v1",
            openCodeApiKey = prefs[KEY_OPENCODE_API].orEmpty(),
            openCodeModelId = prefs[KEY_OPENCODE_MODEL]?.ifBlank { "big-pickle" } ?: "big-pickle",
            autoFailoverEnabled = prefs[KEY_AUTO_FAILOVER] ?: true,
            hasManualModelOverride = prefs[KEY_MANUAL_MODEL_OVERRIDE] ?: false,
            voiceAutoSpeak = prefs[KEY_VOICE_AUTO_SPEAK] ?: true,
            openRouterLastSyncedMs = prefs[KEY_OPENROUTER_SYNC_TS] ?: 0L,
            openCodeLastSyncedMs = prefs[KEY_OPENCODE_SYNC_TS] ?: 0L,
            cachedOpenRouterModels = decodeCatalog(prefs[KEY_OPENROUTER_CACHE], AiProviderType.OPENROUTER),
            cachedOpenCodeModels = decodeCatalog(prefs[KEY_OPENCODE_CACHE], AiProviderType.OPENCODE)
        )
    }

    suspend fun getConfig(): LocalAiProviderConfig = configFlow.first()

    suspend fun saveGeminiApiKey(key: String) {
        context.aiProviderDataStore.edit { prefs ->
            val trimmed = key.trim()
            if (trimmed.isBlank()) prefs.remove(KEY_GEMINI_API) else prefs[KEY_GEMINI_API] = trimmed
        }
    }

    suspend fun saveOpenRouterApiKey(key: String) {
        context.aiProviderDataStore.edit { prefs ->
            val trimmed = key.trim()
            if (trimmed.isBlank()) prefs.remove(KEY_OPENROUTER_API) else prefs[KEY_OPENROUTER_API] = trimmed
        }
    }

    suspend fun saveOpenCodeSettings(baseUrl: String, apiKey: String, modelId: String) {
        context.aiProviderDataStore.edit { prefs ->
            prefs[KEY_OPENCODE_URL] = baseUrl.trim().ifBlank { "https://opencode.ai/zen/v1" }
            val trimmedKey = apiKey.trim()
            if (trimmedKey.isBlank()) prefs.remove(KEY_OPENCODE_API) else prefs[KEY_OPENCODE_API] = trimmedKey
            prefs[KEY_OPENCODE_MODEL] = modelId.trim().ifBlank { "big-pickle" }
        }
    }

    suspend fun setAutoFailover(enabled: Boolean) {
        context.aiProviderDataStore.edit { it[KEY_AUTO_FAILOVER] = enabled }
    }

    suspend fun setManualModelOverride(enabled: Boolean) {
        context.aiProviderDataStore.edit { it[KEY_MANUAL_MODEL_OVERRIDE] = enabled }
    }

    suspend fun setVoiceAutoSpeak(enabled: Boolean) {
        context.aiProviderDataStore.edit { it[KEY_VOICE_AUTO_SPEAK] = enabled }
    }

    suspend fun saveOpenRouterDailyCache(models: List<AiModelCatalogItem>, timestampMs: Long) {
        context.aiProviderDataStore.edit { prefs ->
            prefs[KEY_OPENROUTER_SYNC_TS] = timestampMs
            prefs[KEY_OPENROUTER_CACHE] = encodeCatalog(models)
        }
    }

    suspend fun saveOpenCodeDailyCache(models: List<AiModelCatalogItem>, timestampMs: Long) {
        context.aiProviderDataStore.edit { prefs ->
            prefs[KEY_OPENCODE_SYNC_TS] = timestampMs
            prefs[KEY_OPENCODE_CACHE] = encodeCatalog(models)
        }
    }

    private fun encodeCatalog(items: List<AiModelCatalogItem>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.displayName)
                    .put("badge", item.badge)
                    .put("desc", item.description)
            )
        }
        return arr.toString()
    }

    private fun decodeCatalog(raw: String?, provider: AiProviderType): List<AiModelCatalogItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = obj.optString("id").trim()
                if (id.isBlank()) return@mapNotNull null
                AiModelCatalogItem(
                    id = id,
                    displayName = obj.optString("name").ifBlank { id },
                    provider = provider,
                    badge = obj.optString("badge").ifBlank { "Daily Free" },
                    description = obj.optString("desc"),
                    isFree = true
                )
            }
        }.getOrDefault(emptyList())
    }
}
