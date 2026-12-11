package com.akiracode.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ProviderStore(context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val prefs: SharedPreferences = runCatching {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "akiracode_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }.getOrElse {
        context.getSharedPreferences("akiracode_fallback_prefs", Context.MODE_PRIVATE)
    }

    private val _profile = MutableStateFlow(loadProfile())
    val profile: StateFlow<ProviderProfile> = _profile.asStateFlow()

    private fun loadProfile(): ProviderProfile {
        val raw = prefs.getString(KEY_PROFILE, null) ?: return ProviderProfile()
        return runCatching { json.decodeFromString<ProviderProfile>(raw) }
            .getOrDefault(ProviderProfile())
    }

    fun updateProfile(transform: (ProviderProfile) -> ProviderProfile) {
        val updated = transform(_profile.value)
        _profile.value = updated
        prefs.edit().putString(KEY_PROFILE, json.encodeToString(updated)).apply()
    }

    fun saveProfile(profile: ProviderProfile) {
        _profile.value = profile
        prefs.edit().putString(KEY_PROFILE, json.encodeToString(profile)).apply()
    }

    fun getDefaultWorkspace(context: Context): String {
        val saved = prefs.getString(KEY_WORKSPACE, null)
        if (!saved.isNullOrBlank()) return saved
        val defaultDir = context.filesDir.resolve("workspace").apply { mkdirs() }
        return defaultDir.absolutePath
    }

    fun setDefaultWorkspace(path: String) {
        prefs.edit().putString(KEY_WORKSPACE, path).apply()
    }

    companion object {
        private const val KEY_PROFILE = "active_provider_profile"
        private const val KEY_WORKSPACE = "default_workspace_path"
    }
}
