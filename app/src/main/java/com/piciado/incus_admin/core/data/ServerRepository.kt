package com.piciado.incus_admin.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.piciado.incus_admin.core.model.ServerProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.serverDataStore: DataStore<Preferences> by preferencesDataStore(name = "incus_servers")

class ServerRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val serversKey = stringPreferencesKey("servers_json")
    private val activeServerIdKey = stringPreferencesKey("active_server_id")

    val serversFlow: Flow<List<ServerProfile>> = context.serverDataStore.data.map { prefs ->
        val raw = prefs[serversKey] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<ServerProfile>>(raw) }.getOrDefault(emptyList())
    }

    val activeServerIdFlow: Flow<String?> = context.serverDataStore.data.map { prefs ->
        prefs[activeServerIdKey]
    }

    suspend fun saveServer(profile: ServerProfile) {
        context.serverDataStore.edit { prefs ->
            val current = prefs[serversKey]
                ?.let { runCatching { json.decodeFromString<List<ServerProfile>>(it) }.getOrNull() }
                .orEmpty()
            val updated = current.filterNot { it.id == profile.id } + profile
            prefs[serversKey] = json.encodeToString(updated)
            prefs[activeServerIdKey] = profile.id
        }
    }

    suspend fun deleteServer(serverId: String) {
        context.serverDataStore.edit { prefs ->
            val current = prefs[serversKey]
                ?.let { runCatching { json.decodeFromString<List<ServerProfile>>(it) }.getOrNull() }
                .orEmpty()
            val updated = current.filterNot { it.id == serverId }
            prefs[serversKey] = json.encodeToString(updated)
            if (prefs[activeServerIdKey] == serverId) {
                if (updated.isNotEmpty()) {
                    prefs[activeServerIdKey] = updated.first().id
                } else {
                    prefs.remove(activeServerIdKey)
                }
            }
        }
    }

    suspend fun setActiveServer(serverId: String) {
        context.serverDataStore.edit { prefs ->
            prefs[activeServerIdKey] = serverId
        }
    }

    suspend fun getServer(serverId: String): ServerProfile? {
        return serversFlow.first().firstOrNull { it.id == serverId }
    }
}
