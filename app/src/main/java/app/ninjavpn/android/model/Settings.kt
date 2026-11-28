package app.ninjavpn.android.model

import androidx.annotation.StringRes
import app.ninjavpn.android.R

enum class Protocol(@StringRes val labelRes: Int, @StringRes val noteRes: Int) {
    AUTO(R.string.protocol_auto, R.string.protocol_auto_note),
    UDP(R.string.protocol_udp, R.string.protocol_udp_note),
    TCP(R.string.protocol_tcp, R.string.protocol_tcp_note);

    companion object {
        fun fromName(name: String?): Protocol = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class DnsMode(@StringRes val labelRes: Int, val primary: String, val secondary: String?) {
    AUTO(R.string.dns_auto, "1.1.1.1", "8.8.8.8"),
    CLOUDFLARE(R.string.dns_cloudflare, "1.1.1.1", null),
    GOOGLE(R.string.dns_google, "8.8.8.8", null);

    companion object {
        fun fromName(name: String?): DnsMode = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class ThemeMode(@StringRes val labelRes: Int) {
    DARK(R.string.theme_dark),
    LIGHT(R.string.theme_light),
    SYSTEM(R.string.theme_system);

    companion object {
        fun fromName(name: String?): ThemeMode = entries.firstOrNull { it.name == name } ?: DARK
    }
}

data class Settings(
    val autoConnect: Boolean = false,
    val killSwitch: Boolean = false,
    val protocol: Protocol = Protocol.AUTO,
    val dns: DnsMode = DnsMode.AUTO,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val serverId: String = ServerCatalog.smart.id
)
