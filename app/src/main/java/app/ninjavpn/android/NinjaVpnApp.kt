package app.ninjavpn.android

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import app.ninjavpn.android.data.SettingsRepository

/**
 * Holds the manual dependency graph (no Hilt/Dagger) and creates the notification
 * channel once at process start.
 */
class AppContainer(context: Context) {
    val settings: SettingsRepository = SettingsRepository(context)
}

class NinjaVpnApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        createChannel()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "ninja_vpn_status"
    }
}
