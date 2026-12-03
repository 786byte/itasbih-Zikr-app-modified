package com.zikr.ring.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zikr.ring.App

@Composable
fun AnalysisScreen(app: App, modifier: Modifier) {
    Column(modifier.padding(20.dp)) { ScreenHeader("Analysis"); Text("Coming in step 3.") }
}
