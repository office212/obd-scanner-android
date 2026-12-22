package app.obdscanner.ui.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.obdscanner.R
import app.obdscanner.ui.components.ScreenTopBar
import app.obdscanner.ui.components.SectionCard

@Composable
fun MoreScreen(navigate: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.more_title))
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Entry(Icons.Filled.DirectionsCar, R.string.vehicles_title, R.string.more_vehicles_sub) { navigate("vehicles") }
            Entry(Icons.Filled.Wifi, R.string.connection_title, R.string.more_connection_sub) { navigate("connection") }
            Entry(Icons.Filled.Speed, R.string.performance_title, R.string.more_performance_sub) { navigate("performance") }
            Entry(Icons.Filled.Visibility, R.string.hud_title, R.string.more_hud_sub) { navigate("hud") }
            Entry(Icons.Filled.Terminal, R.string.terminal_title, R.string.more_terminal_sub) { navigate("terminal") }
            Entry(Icons.Filled.Settings, R.string.settings_title, null) { navigate("settings") }
            Entry(Icons.Filled.Info, R.string.about_title, null) { navigate("about") }
        }
    }
}

@Composable
private fun Entry(icon: ImageVector, title: Int, sub: Int?, onClick: () -> Unit) {
    SectionCard(Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column {
                Text(stringResource(title), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                if (sub != null) Text(stringResource(sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun AboutScreen(dtcCurated: Int, dtcTitles: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.about_title), onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard(title = stringResource(R.string.app_name)) {
                Text(stringResource(R.string.about_body))
                Text(stringResource(R.string.version, version), style = MaterialTheme.typography.bodySmall)
            }
            SectionCard(title = stringResource(R.string.set_privacy)) { Text(stringResource(R.string.privacy_text)) }
            SectionCard(title = stringResource(R.string.tab_codes)) {
                Text(stringResource(R.string.about_sources))
                Text(stringResource(R.string.about_dtc_db, dtcCurated, dtcTitles), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
