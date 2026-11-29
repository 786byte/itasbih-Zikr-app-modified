package com.zikr.ring.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.zikr.ring.App
import com.zikr.ring.service.RingService

enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Filled.Home),
    Plan("Plan", Icons.Filled.List),
    History("History", Icons.Filled.DateRange),
    Lab("Lab", Icons.Filled.Build),
    Settings("Settings", Icons.Filled.Settings),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as App
        setContent { AppTheme { Root(app) } }
    }
}

private fun neededPermissions(): Array<String> {
    val l = mutableListOf<String>()
    if (Build.VERSION.SDK_INT >= 31) l += listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else l += Manifest.permission.ACCESS_FINE_LOCATION
    if (Build.VERSION.SDK_INT >= 33) l += Manifest.permission.POST_NOTIFICATIONS
    return l.toTypedArray()
}

@Composable
private fun Root(app: App) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var granted by remember { mutableStateOf(app.conn.hasPermissions()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = app.conn.hasPermissions()
        if (granted) RingService.start(ctx)
    }
    LaunchedEffect(Unit) {
        app.engine.start()
        if (granted) RingService.start(ctx) else launcher.launch(neededPermissions())
    }
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }

    Scaffold(bottomBar = {
        NavigationBar {
            Tab.entries.forEach { t ->
                NavigationBarItem(selected = tab == t, onClick = { tab = t }, icon = { Icon(t.icon, null) }, label = { Text(t.label) })
            }
        }
    }) { pad ->
        val m = Modifier.padding(pad).fillMaxSize()
        if (!granted) {
            Column(m.padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Bluetooth permission is needed to talk to the ring.", style = MaterialTheme.typography.bodyLarge)
                Button(onClick = { launcher.launch(neededPermissions()) }, modifier = Modifier.padding(top = 16.dp)) { Text("Grant permission") }
                Text("If Android does not ask again, allow it in system Settings > Apps > Zikr Ring.", Modifier.padding(top = 16.dp))
            }
            return@Scaffold
        }
        when (tab) {
            Tab.Home -> HomeScreen(app, m)
            Tab.Plan -> PlanScreen(app, m)
            Tab.History -> HistoryScreen(app, m)
            Tab.Lab -> LabScreen(app, m)
            Tab.Settings -> SettingsScreen(app, m)
        }
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val green = Color(0xFF1B7F5B)
    val scheme = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xFF6FD3A8)) else lightColorScheme(primary = green)
    MaterialTheme(colorScheme = scheme, content = content)
}
