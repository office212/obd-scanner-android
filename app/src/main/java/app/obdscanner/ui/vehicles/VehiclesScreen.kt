package app.obdscanner.ui.vehicles

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.obdscanner.R
import app.obdscanner.ui.AppViewModel
import app.obdscanner.ui.LocalFmt
import app.obdscanner.ui.components.Chip
import app.obdscanner.ui.components.ScreenTopBar
import app.obdscanner.ui.components.SectionCard
import app.obdscanner.ui.containerFactory
import app.obdscanner.ui.theme.AppColors
import kotlinx.coroutines.launch

@Composable
fun VehiclesScreen(app: AppViewModel, onBack: () -> Unit, onEdit: (Long) -> Unit) {
    val vm: VehiclesViewModel = viewModel(factory = containerFactory { VehiclesViewModel(it) })
    val list by vm.vehicles.collectAsState()
    val settings by app.settings.collectAsState()
    val fmt = LocalFmt.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val res = androidx.compose.ui.platform.LocalResources.current
    val importOk = stringResource(R.string.import_done)
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val msg = runCatching {
                val text = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                vm.import(text); importOk
            }.getOrElse { res.getString(R.string.import_failed, it.message) }
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }
    Scaffold(
        topBar = {
            ScreenTopBar(stringResource(R.string.vehicles_title), onBack, actions = {
                IconButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Icon(Icons.Filled.FileOpen, stringResource(R.string.import_profile)) }
            })
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { onEdit(0) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text(stringResource(R.string.add_vehicle)) })
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.id }) { v ->
                val active = settings?.activeVehicleId == v.id
                SectionCard(Modifier.clickable { onEdit(v.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        VehicleAvatar(v.photoPath, v.colorArgb)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(v.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            Text(listOfNotNull(v.year?.toString(), v.make.ifBlank { null }, v.model.ifBlank { null }).joinToString(" "), style = MaterialTheme.typography.bodySmall)
                            Text(fmt.distance(v.distanceCounterKm, 0) + (v.vin?.let { " · " + stringResource(R.string.v_vin) + " …" + it.takeLast(6) } ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (v.isSimulator) Text(stringResource(R.string.simulator_profile), style = MaterialTheme.typography.labelSmall, color = AppColors.Sim)
                        }
                        if (active) Chip(stringResource(R.string.active), AppColors.Good)
                        else TextButton(onClick = { app.selectVehicle(v.id) }) { Text(stringResource(R.string.select)) }
                    }
                }
            }
        }
    }
}
