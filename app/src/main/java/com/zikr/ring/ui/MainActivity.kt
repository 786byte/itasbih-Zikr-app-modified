package com.zikr.ring.ui

import android.Manifest
import android.os.Build
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.zikr.ring.App
import com.zikr.ring.service.RingService

enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Filled.Home),
    Today("Today", Icons.Filled.CheckCircle),
    Debt("Debt", Icons.Filled.List),
    Analysis("Analysis", Icons.Filled.DateRange),
    Settings("Settings", Icons.Filled.Settings),
}

/** Screens opened on top of a tab (with a back button). */
enum class Sub(val title: String) { Plan("Zikr plan"), Lab("Lab"), Duas("My duas") }

class MainActivity : ComponentActivity() {
    private val startTab = mutableStateOf<Tab?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as App
        startTab.value = tabFrom(intent)
        setContent { AppTheme { Root(app, startTab) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        tabFrom(intent)?.let { startTab.value = it }
    }

    private fun tabFrom(i: Intent?) = i?.getStringExtra(EXTRA_TAB)?.let { n -> Tab.entries.firstOrNull { it.name == n } }

    companion object { const val EXTRA_TAB = "tab" }
}

private fun neededPermissions(): Array<String> {
    val l = mutableListOf<String>()
    if (Build.VERSION.SDK_INT >= 31) l += listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else l += Manifest.permission.ACCESS_FINE_LOCATION
    if (Build.VERSION.SDK_INT >= 33) l += Manifest.permission.POST_NOTIFICATIONS
    return l.toTypedArray()
}

@Composable
private fun Root(app: App, startTab: androidx.compose.runtime.MutableState<Tab?>) {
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
    var sub by rememberSaveable { mutableStateOf<Sub?>(null) }
    LaunchedEffect(startTab.value) { startTab.value?.let { tab = it; sub = null; startTab.value = null } }
    BackHandler(enabled = sub != null) { sub = null }

    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        modifier = Modifier.background(MaterialTheme.colorScheme.background).islamicPattern(LocalOrnament.current.pattern),
        bottomBar = {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
            Tab.entries.forEach { t ->
                NavigationBarItem(selected = tab == t && sub == null, onClick = { tab = t; sub = null }, icon = { Icon(t.icon, null) }, label = { Text(t.label) })
            }
        }
    }) { pad ->
        val m = Modifier.padding(pad).fillMaxSize()
        val s = sub
        if (s != null) {
            Column(m) {
                Row(Modifier.padding(start = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { sub = null }) { Icon(Icons.Filled.ArrowBack, "Back") }
                    Text(s.title, style = MaterialTheme.typography.titleMedium)
                }
                val sm = Modifier.weight(1f).fillMaxWidth()
                when (s) {
                    Sub.Plan -> PlanScreen(app, sm)
                    Sub.Lab -> LabScreen(app, sm)
                    Sub.Duas -> DuasScreen(app, sm)
                }
            }
            return@Scaffold
        }
        when (tab) {
            Tab.Home -> HomeScreen(app, m, requestBt = if (granted) null else ({ launcher.launch(neededPermissions()) }), openPlan = { sub = Sub.Plan }, openLab = { sub = Sub.Lab })
            Tab.Today -> TodayScreen(app, m, openDuas = { sub = Sub.Duas })
            Tab.Debt -> DebtScreen(app, m)
            Tab.Analysis -> AnalysisScreen(app, m)
            Tab.Settings -> SettingsScreen(app, m, openLab = { sub = Sub.Lab }, openPlan = { sub = Sub.Plan })
        }
    }
}
