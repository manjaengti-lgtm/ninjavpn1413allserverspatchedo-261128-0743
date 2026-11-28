package app.ninjavpn.android.viewmodel

import android.app.Application
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.ninjavpn.android.NinjaVpnApp
import app.ninjavpn.android.R
import app.ninjavpn.android.model.DnsMode
import app.ninjavpn.android.model.Protocol
import app.ninjavpn.android.model.Server
import app.ninjavpn.android.model.ServerCatalog
import app.ninjavpn.android.model.Settings
import app.ninjavpn.android.model.ThemeMode
import app.ninjavpn.android.vpn.ConnectionState
import app.ninjavpn.android.vpn.NinjaVpnService
import app.ninjavpn.android.vpn.VpnBus
import app.ninjavpn.android.vpn.VpnStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

class VpnViewModel(app: Application) : AndroidViewModel(app) {

    private val context = app.applicationContext
    private val repo = (app as NinjaVpnApp).container.settings

    val settings: StateFlow<Settings> = repo.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    val status: StateFlow<VpnStatus> = VpnBus.status

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _region = MutableStateFlow<String?>(null)
    val region: StateFlow<String?> = _region.asStateFlow()

    private val _consentEvent = MutableStateFlow<String?>(null)
    val consentEvent: StateFlow<String?> = _consentEvent.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun setQuery(value: String) {
        _query.value = value
    }

    fun setRegion(value: String?) {
        _region.value = value
    }

    fun clearError() {
        _error.value = null
    }

    /** Called when a server (premium or not) is tapped. Premium is never blocked. */
    fun connect(server: Server) {
        viewModelScope.launch { repo.setServer(server.id) }
        if (status.value.state == ConnectionState.CONNECTED && status.value.serverId == server.id) return
        val consent = VpnService.prepare(context)
        if (consent != null) {
            _consentEvent.value = server.id
        } else {
            startTunnel(server)
        }
    }

    fun reconnect() {
        val id = status.value.serverId ?: settings.value.serverId
        val server = ServerCatalog.byId(id) ?: ServerCatalog.smart
        connect(server)
    }

    fun onConsentResult(granted: Boolean) {
        val id = _consentEvent.value
        _consentEvent.value = null
        if (!granted) {
            _error.value = context.getString(R.string.err_denied)
            VpnBus.update(ConnectionState.DISCONNECTED)
            return
        }
        val server = ServerCatalog.byId(id) ?: ServerCatalog.smart
        startTunnel(server)
    }

    private fun startTunnel(server: Server) {
        val intent = Intent(context, NinjaVpnService::class.java).apply {
            action = NinjaVpnService.ACTION_CONNECT
            putExtra(NinjaVpnService.EXTRA_SERVER_ID, server.id)
            putExtra(NinjaVpnService.EXTRA_SERVER_NAME, server.display)
        }
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (t: Throwable) {
            _error.value = t.message ?: context.getString(R.string.err_generic)
            VpnBus.update(ConnectionState.ERROR, server.id, server.display, _error.value)
        }
    }

    fun disconnect() {
        val intent = Intent(context, NinjaVpnService::class.java).apply {
            action = NinjaVpnService.ACTION_DISCONNECT
        }
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (t: Throwable) {
            VpnBus.update(ConnectionState.DISCONNECTED)
        }
    }

    fun setAutoConnect(value: Boolean) = viewModelScope.launch { repo.setAutoConnect(value) }

    fun setKillSwitch(value: Boolean) = viewModelScope.launch { repo.setKillSwitch(value) }

    fun setProtocol(value: Protocol) = viewModelScope.launch { repo.setProtocol(value) }

    fun setDns(value: DnsMode) = viewModelScope.launch { repo.setDns(value) }

    fun setTheme(value: ThemeMode) = viewModelScope.launch { repo.setTheme(value) }

    fun resetSettings() = viewModelScope.launch {
        repo.reset()
        _query.value = ""
        _region.value = null
    }

    /** Used at cold start so the home screen always shows the remembered server. */
    suspend fun currentServer(): Server {
        val id = repo.settings.first().serverId
        return ServerCatalog.byId(id) ?: ServerCatalog.smart
    }
}
