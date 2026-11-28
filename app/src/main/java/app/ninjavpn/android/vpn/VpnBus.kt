package app.ninjavpn.android.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ConnectionState { DISCONNECTED, CONNECTING, CONNECTED, DISCONNECTING, ERROR }

data class VpnStatus(
    val state: ConnectionState = ConnectionState.DISCONNECTED,
    val serverId: String? = null,
    val serverName: String? = null,
    val message: String? = null
)

/**
 * Process-wide status holder. The service writes, the ViewModel reads. No binder needed.
 */
object VpnBus {

    private val _status = MutableStateFlow(VpnStatus())
    val status: StateFlow<VpnStatus> = _status.asStateFlow()

    fun update(
        state: ConnectionState,
        serverId: String? = null,
        serverName: String? = null,
        message: String? = null
    ) {
        _status.value = VpnStatus(state, serverId, serverName, message)
    }
}
