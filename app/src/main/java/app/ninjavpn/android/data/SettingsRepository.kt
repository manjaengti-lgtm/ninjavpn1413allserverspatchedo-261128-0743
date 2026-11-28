package app.ninjavpn.android.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.ninjavpn.android.model.DnsMode
import app.ninjavpn.android.model.Protocol
import app.ninjavpn.android.model.ServerCatalog
import app.ninjavpn.android.model.Settings
import app.ninjavpn.android.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "ninja_vpn_settings")

class SettingsRepository(context: Context) {

    private val appContext = context.applicationContext

    private object Keys {
        val AUTO_CONNECT = booleanPreferencesKey("auto_connect")
        val KILL_SWITCH = booleanPreferencesKey("kill_switch")
        val PROTOCOL = stringPreferencesKey("protocol")
        val DNS = stringPreferencesKey("dns")
        val THEME = stringPreferencesKey("theme")
        val SERVER = stringPreferencesKey("server_id")
    }

    val settings: Flow<Settings> = appContext.dataStore.data.map { prefs ->
        Settings(
            autoConnect = prefs[Keys.AUTO_CONNECT] ?: false,
            killSwitch = prefs[Keys.KILL_SWITCH] ?: false,
            protocol = Protocol.fromName(prefs[Keys.PROTOCOL]),
            dns = DnsMode.fromName(prefs[Keys.DNS]),
            themeMode = ThemeMode.fromName(prefs[Keys.THEME]),
            serverId = prefs[Keys.SERVER] ?: ServerCatalog.default.id
        )
    }

    suspend fun setAutoConnect(value: Boolean) = edit { it[Keys.AUTO_CONNECT] = value }

    suspend fun setKillSwitch(value: Boolean) = edit { it[Keys.KILL_SWITCH] = value }

    suspend fun setProtocol(value: Protocol) = edit { it[Keys.PROTOCOL] = value.name }

    suspend fun setDns(value: DnsMode) = edit { it[Keys.DNS] = value.name }

    suspend fun setTheme(value: ThemeMode) = edit { it[Keys.THEME] = value.name }

    suspend fun setServer(id: String) = edit { it[Keys.SERVER] = id }

    suspend fun reset() {
        edit { prefs ->
            prefs.clear()
        }
    }

    private suspend fun edit(block: (MutablePreferences) -> Unit) {
        appContext.dataStore.edit(block)
    }
}
