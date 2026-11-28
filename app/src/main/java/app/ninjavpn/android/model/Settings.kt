package app.ninjavpn.android.model

enum class Protocol(val label: String, val note: String) {
    AUTO("Automatic", "Best protocol is picked for you"),
    UDP("UDP", "Fastest — best for streaming"),
    TCP("TCP", "Most reliable on strict networks");

    companion object {
        fun fromName(name: String?): Protocol = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class DnsMode(val label: String, val primary: String, val secondary: String?) {
    AUTO("Automatic (Cloudflare + Google)", "1.1.1.1", "8.8.8.8"),
    CLOUDFLARE("Cloudflare", "1.1.1.1", null),
    GOOGLE("Google", "8.8.8.8", null);

    companion object {
        fun fromName(name: String?): DnsMode = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class ThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("System");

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
    val serverId: String = ServerCatalog.default.id
)
