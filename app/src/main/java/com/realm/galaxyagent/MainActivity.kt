package com.realm.galaxyagent

import android.view.accessibility.AccessibilityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.io.File

class MainActivity : ComponentActivity() {

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val ctx = context ?: return
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            pm.isIgnoringBatteryOptimizations(ctx.packageName)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registerReceiver(batteryReceiver, IntentFilter().apply { addAction(Intent.ACTION_BATTERY_CHANGED) })
        setContent {
            GalaxyAgentTheme {
                GalaxyAgentScreen()
            }
        }
    }

    @Composable
    fun GalaxyAgentScreen() {
        val context = LocalContext.current
        var textInput by remember { mutableStateOf("") }
        var log by remember { mutableStateOf("") }
        var llmMode by remember { mutableStateOf(LlmMode.LOCAL) }
        var apiKey by remember { mutableStateOf("") }
        var modelUrl by remember { mutableStateOf("") }
        var modelList by remember { mutableStateOf<List<File>>(emptyList()) }
        var expanded by remember { mutableStateOf(false) }

        val accManager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val accEnabled = accManager.isEnabled
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryUnrestricted = !powerManager.isIgnoringBatteryOptimizations(context.packageName)

        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.Top,
            horizontalAlignment = Alignment.Start
        ) {
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = if (accEnabled) "Accessibility: Enabled" else "Accessibility: Disabled",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Button(onClick = { }) {
                            Text("Open Settings")
                        }
                        Button(onClick = { }) {
                            Text(if (batteryUnrestricted) "Unrestricted" else "Set Unrestricted")
                        }
                    }
                    OutlinedTextField(
                        value = textInput,
                        onValueChange = { textInput = it },
                        label = { Text("Command") },
                        placeholder = { Text("Enter UI action command") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    )
                    Button(onClick = { }) {
                        Text("Run Test")
                    }
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(
                        modifier = Modifier.fillMaxHeight().weight(1f).padding(4.dp),
                        contentPadding = PaddingValues(4.dp),
                        state = rememberLazyListState()
                    ) {
                        items(log.split("\n")) { line ->
                            Text(line)
                        }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
                        Text(
                            if (expanded) "Collapse AI & Model Settings" else "AI & Model Settings",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    if (expanded) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween) {
                            FilterChip(
                                selected = llmMode == LlmMode.LOCAL,
                                onClick = { llmMode = LlmMode.LOCAL },
                                label = { Text("Local (127.0.0.1:8080)") }
                            )
                            FilterChip(
                                selected = llmMode == LlmMode.GEMINI,
                                onClick = { llmMode = LlmMode.GEMINI },
                                label = { Text("Gemini API") }
                            )
                        }
                        if (llmMode == LlmMode.GEMINI) {
                            OutlinedTextField(
                                value = apiKey,
                                onValueChange = { apiKey = it },
                                label = { Text("API Key") },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                            )
                        }
                        if (llmMode == LlmMode.LOCAL) {
                            OutlinedTextField(
                                value = modelUrl,
                                onValueChange = { modelUrl = it },
                                label = { Text("Model URL") },
                            )
                        }
                        Button(onClick = { }) {
                            Text("Download Model")
                        }
                        Button(onClick = { }) {
                            Text("Import .gguf")
                        }
                        modelList.forEach { file ->
                            Row(modifier = Modifier.fillMaxWidth().padding(2.dp)) {
                                Text("${file.name} (${String.format("%.1f", file.length() / 1024.0 / 1024.0)} MB)")
                                Button(onClick = { }) { Text("Copy") }
                                Button(onClick = { }) { Text("Del") }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun GalaxyAgentTheme(content: @Composable () -> Unit) {
        MaterialTheme(
            colorScheme = lightColorScheme(),
            typography = Typography(),
            content = content
        )
    }
}
