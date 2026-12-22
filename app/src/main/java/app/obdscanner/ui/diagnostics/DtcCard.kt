package app.obdscanner.ui.diagnostics

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.obdscanner.R
import app.obdscanner.domain.dtc.DriveAdvice
import app.obdscanner.domain.dtc.DtcCategory
import app.obdscanner.domain.dtc.DtcInfo
import app.obdscanner.domain.dtc.DtcSource
import app.obdscanner.domain.dtc.Severity
import app.obdscanner.ui.components.Chip
import app.obdscanner.ui.components.SectionCard
import app.obdscanner.ui.theme.AppColors

@Composable
fun categoryName(c: DtcCategory): String = stringResource(
    when (c) {
        DtcCategory.FUEL_AIR_METERING -> R.string.cat_fuel_air
        DtcCategory.INJECTOR_CIRCUIT -> R.string.cat_injector
        DtcCategory.IGNITION_MISFIRE -> R.string.cat_ignition
        DtcCategory.AUX_EMISSIONS -> R.string.cat_emissions
        DtcCategory.SPEED_IDLE_INPUTS -> R.string.cat_speed_idle
        DtcCategory.COMPUTER_OUTPUTS -> R.string.cat_computer
        DtcCategory.TRANSMISSION -> R.string.cat_transmission
        DtcCategory.HYBRID -> R.string.cat_hybrid
        DtcCategory.NETWORK -> R.string.cat_network
        DtcCategory.BODY -> R.string.cat_body
        DtcCategory.CHASSIS -> R.string.cat_chassis
        DtcCategory.UNKNOWN -> R.string.cat_unknown
    },
)

fun severityColor(s: Severity): Color = when (s) {
    Severity.LOW -> AppColors.Info
    Severity.MEDIUM -> AppColors.Idle
    Severity.HIGH, Severity.CRITICAL -> AppColors.Bad
    Severity.UNKNOWN -> AppColors.Muted
}

fun driveColor(d: DriveAdvice): Color = when (d) {
    DriveAdvice.SAFE -> AppColors.Good
    DriveAdvice.CAUTION -> AppColors.Idle
    DriveAdvice.STOP -> AppColors.Bad
    DriveAdvice.UNKNOWN -> AppColors.Muted
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DtcCard(info: DtcInfo, ecu: String?) {
    var expanded by rememberSaveable(info.code) { mutableStateOf(true) }
    SectionCard(Modifier.clickable { expanded = !expanded }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(info.code, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = severityColor(info.severity))
            Spacer(Modifier.width(12.dp))
            Text(
                info.text?.title ?: info.genericTitleEn ?: categoryName(info.category),
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(
                stringResource(
                    when (info.severity) {
                        Severity.LOW -> R.string.severity_low
                        Severity.MEDIUM -> R.string.severity_medium
                        Severity.HIGH -> R.string.severity_high
                        Severity.CRITICAL -> R.string.severity_critical
                        Severity.UNKNOWN -> R.string.severity_unknown
                    },
                ),
                severityColor(info.severity),
            )
            Chip(
                stringResource(
                    when (info.drive) {
                        DriveAdvice.SAFE -> R.string.drive_safe
                        DriveAdvice.CAUTION -> R.string.drive_caution
                        DriveAdvice.STOP -> R.string.drive_stop
                        DriveAdvice.UNKNOWN -> R.string.drive_unknown
                    },
                ),
                driveColor(info.drive),
            )
            if (ecu != null && ecu != "?") Chip(stringResource(R.string.ecu_label, ecu), AppColors.Muted)
        }
        if (!expanded) return@SectionCard
        Spacer(Modifier.height(8.dp))
        val t = info.text
        when {
            t != null -> {
                Text(t.meaning, style = MaterialTheme.typography.bodyMedium)
                if (t.causes.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.common_causes), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    t.causes.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.what_to_do), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Text(t.advice, style = MaterialTheme.typography.bodyMedium)
            }
            info.source == DtcSource.GENERIC_TITLE_ONLY ->
                Text(stringResource(R.string.source_generic_title) + " " + stringResource(R.string.source_category_only, categoryName(info.category)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            info.source == DtcSource.MANUFACTURER_SPECIFIC ->
                Text(stringResource(R.string.source_manufacturer, categoryName(info.category)), style = MaterialTheme.typography.bodyMedium, color = AppColors.Idle)
            else -> Text(stringResource(R.string.source_category_only, categoryName(info.category)), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
