package app.obdscanner.ui.hud

import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import app.obdscanner.R
import app.obdscanner.obd.pid.Pid
import app.obdscanner.ui.AppViewModel
import app.obdscanner.ui.LocalFmt
import app.obdscanner.ui.theme.AppColors

/** Speed, mirrored for reflection in the windshield. Pure black so only the digits glow. */
@Composable
fun HudScreen(app: AppViewModel, onBack: () -> Unit) {
    val live by app.live.collectAsState()
    val fmt = LocalFmt.current
    var mode by rememberSaveable { mutableStateOf(1) } // 0 normal, 1 mirror left-right, 2 mirror top-bottom
    val activity = androidx.activity.compose.LocalActivity.current
    DisposableEffect(Unit) {
        val w = activity?.window
        val old = w?.attributes?.screenBrightness
        w?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        w?.attributes = w?.attributes?.apply { screenBrightness = 1f }
        onDispose { w?.attributes = w?.attributes?.apply { screenBrightness = old ?: -1f } }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(
                Modifier.fillMaxSize().graphicsLayer { if (mode == 1) scaleX = -1f; if (mode == 2) scaleY = -1f }.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                Text(fmt.speed(live?.v(Pid.SPEED)), color = AppColors.Good, fontSize = 180.sp, fontWeight = FontWeight.Bold)
                Text(fmt.speedUnit, color = AppColors.Good, fontSize = 32.sp)
                Row {
                    Text((live?.v(Pid.RPM)?.toInt()?.toString() ?: "–") + " " + stringResource(R.string.unit_rpm), color = Color.White, fontSize = 28.sp)
                    Spacer(Modifier.width(32.dp))
                    val l = live
                    Text(
                        if (l?.instantLper100 != null) fmt.economyFromL100(l.instantLper100) + " " + fmt.economyUnit else fmt.flow(l?.fuelLph) + " " + fmt.flowUnit,
                        color = AppColors.Idle, fontSize = 28.sp,
                    )
                }
                if (live?.simulated == true) Text(stringResource(R.string.simulated_label), color = AppColors.Sim, fontSize = 20.sp)
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { mode = (mode + 1) % 3 }) {
                Text(
                    stringResource(R.string.hud_mirror) + ": " + stringResource(
                        when (mode) { 1 -> R.string.hud_mode_h; 2 -> R.string.hud_mode_v; else -> R.string.hud_mode_off },
                    ),
                    color = Color.Gray,
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onBack) { Text(stringResource(R.string.hud_exit), color = Color.Gray) }
        }
    }
}
