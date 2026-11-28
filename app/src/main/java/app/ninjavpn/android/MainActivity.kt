package app.ninjavpn.android

import android.Manifest
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.ninjavpn.android.ui.screens.AboutScreen
import app.ninjavpn.android.ui.screens.HomeScreen
import app.ninjavpn.android.ui.screens.ServerListScreen
import app.ninjavpn.android.ui.screens.SettingsScreen
import app.ninjavpn.android.ui.theme.NinjaTheme
import app.ninjavpn.android.viewmodel.VpnViewModel
import app.ninjavpn.android.vpn.ConnectionState

class MainActivity : ComponentActivity() {

    private val vm: VpnViewModel by viewModels()

    private val consentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        vm.onConsentResult(result.resultCode == RESULT_OK)
    }

    private val notificationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* the tunnel works with or without the notification permission */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermission()
        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            val consent by vm.consentEvent.collectAsStateWithLifecycle()
            val status by vm.status.collectAsStateWithLifecycle()

            LaunchedEffect(consent) {
                if (consent != null) {
                    val intent = VpnService.prepare(this@MainActivity)
                    if (intent != null) {
                        consentLauncher.launch(intent)
                    } else {
                        vm.onConsentResult(true)
                    }
                }
            }

            var autoStarted by rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(settings.autoConnect, status.state) {
                if (!autoStarted && settings.autoConnect && status.state == ConnectionState.DISCONNECTED) {
                    autoStarted = true
                    val remembered = vm.currentServer()
                    vm.connect(remembered)
                }
            }

            NinjaTheme(mode = settings.themeMode) {
                NinjaNavHost()
            }
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    @Composable
    private fun NinjaNavHost() {
        val navController = rememberNavController()
        NavHost(navController = navController, startDestination = "home") {
            composable("home") {
                HomeScreen(
                    vm = vm,
                    onPickServer = { navController.navigate("servers") },
                    onSettings = { navController.navigate("settings") },
                    onAbout = { navController.navigate("about") }
                )
            }
            composable("servers") {
                ServerListScreen(
                    vm = vm,
                    onBack = { navController.popBackStack() },
                    onConnected = {
                        navController.popBackStack("home", inclusive = false)
                    }
                )
            }
            composable("settings") {
                SettingsScreen(vm = vm, onBack = { navController.popBackStack() })
            }
            composable("about") {
                AboutScreen(onBack = { navController.popBackStack() })
            }
        }
    }
}
