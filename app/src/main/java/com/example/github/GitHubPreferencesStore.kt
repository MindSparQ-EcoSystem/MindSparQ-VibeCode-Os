package com.example.github

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.githubDataStore by preferencesDataStore(name = "vibecode_github_vault")

class GitHubPreferencesStore(private val context: Context) {

    private val tokenKey = stringPreferencesKey("github_pat_local")

    val tokenFlow: Flow<String> = context.githubDataStore.data.map { prefs ->
        prefs[tokenKey].orEmpty()
    }

    suspend fun getToken(): String = tokenFlow.first()

    suspend fun saveToken(token: String) {
        context.githubDataStore.edit { prefs ->
            val trimmed = token.trim()
            if (trimmed.isBlank()) {
                prefs.remove(tokenKey)
            } else {
                prefs[tokenKey] = trimmed
            }
        }
    }

    suspend fun clearToken() {
        context.githubDataStore.edit { prefs ->
            prefs.remove(tokenKey)
        }
    }
}
