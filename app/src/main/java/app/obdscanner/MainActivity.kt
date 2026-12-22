package app.obdscanner

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import app.obdscanner.session.ConnectionState
import app.obdscanner.ui.AppViewModel
import app.obdscanner.ui.LocalFmt
import app.obdscanner.ui.format.Fmt
import app.obdscanner.ui.nav.AppNav
import app.obdscanner.ui.theme.ObdTheme

class MainActivity : AppCompatActivity() {
    private val app: AppViewModel by viewModels()

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestOptionalPermissions()
        setContent {
            val settings by app.settings.collectAsState()
            val conn by app.connection.collectAsState()
            val s = settings
            LaunchedEffect(s?.autoConnect) {
                if (s?.autoConnect == true && app.connection.value is ConnectionState.Idle) app.connect()
            }
            LaunchedEffect(s?.keepScreenOn, conn) {
                if (s?.keepScreenOn == true && conn !is ConnectionState.Idle) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            ObdTheme {
                if (s != null) {
                    val context = LocalContext.current
                    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
                    CompositionLocalProvider(LocalFmt provides Fmt(context, s.units, s.currencySymbol, locale)) {
                        AppNav(app)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Opening the app after walking away: try the adapter again (it may be back in range).
        if (app.connection.value is ConnectionState.AdapterAway) app.connect()
    }

    /** Location (trip maps) and notifications (engine alerts) are optional; the app works without them. */
    private fun requestOptionalPermissions() {
        val wanted = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty()) permissions.launch(wanted.toTypedArray())
    }
}
