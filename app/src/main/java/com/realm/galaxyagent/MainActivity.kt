package com.realm.galaxyagent

import android.accessibilityservice.AccessibilityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.input.KeyboardOptions
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.util.*

class MainActivity : ComponentActivity() {

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val pm = PowerManager.context.getSystemService(POWER_SERVICE) as PowerManager
            val isIgnoring = pm.isIgnoringBatteryOptimizations(context.packageName)
            // update UI state via callback
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registerReceiver(batteryReceiver, IntentFilter().apply { addAction("android.intent.action.BATTERY_CHANGED") })
        // runtime permission checks for battery opt can happen later
    }

    @Composable
    fun GalaxyAgentScreen(
        vararg noinline content: @Composable () -> Unit
    ) {
        val context = LocalContext.current
        var textInput by remember { mutableStateOf("") }
        var log by remember { mutableStateOf("") }
        var llmMode by remember { mutableStateOf(LlmMode.LOCAL) }
        var apiKey by remember { mutableStateOf("") }
        var modelUrl by remember { mutableStateOf("") }
        var modelList by remember { mutableStateOf<List<File>>(emptyList()) }
        var expanded by remember { mutableStateOf(false) }

        // Accessibility & battery quick checks
        val accManager = context.getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        val accEnabled = accManager.isEnabled
        val powerManager = context.getSystemService(POWER_SERVICE) as PowerManager
        val batteryUnrestricted = !powerManager.isIgnoringBatteryOptimizations(context.packageName)

        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.Top,
            horizontalAlignment = Alignment.Start
        ) {
            // ---- Accessibility Bar ----
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = if (accEnabled) "Accessibility: Enabled" else "Accessibility: Disabled",
                            style = MaterialTheme.typography.h6
                        )
                        Button(
                            onClick = { /* open Accessibility settings */ }
                        ) {
                            Text("Open Settings")
                        }
                        Button(
                            onClick = { /* set battery unrestricted */ }
                        ) {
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
                    Button(onClick = { /*run test with textInput*/ }) {
                        Text("Run Test")
                    }
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(
                        modifier = Modifier.fillMaxHeight().weight(1f).padding(4.dp),
                        contentPadding = PaddingValues(4.dp),
                        state = rememberScrollState()
                    ) {
                        items(log.split("\n")) { line ->
                            Text(line)
                        }
                    }
                }
            }

            // ---- AI & Model Settings (collapsible) ----
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
                        Text(
                            if (expanded) "Collapse AI & Model Settings" else "AI & Model Settings",
                            style = MaterialTheme.typography.h6
                        )
                        Icon(
                            if (expanded) Icons.Foundation.ArrowDropUp else Icons.Foundation.ArrowDropDown
                        )
                    }
                    if (expanded) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween) {
                            ToggleChip(
                                selected = llmMode == LlmMode.LOCAL,
                                onSelected = { llmMode = LlmMode.LOCAL }
                            ) { Text("Local (127.0.0.1:8080)") }
                            ToggleChip(
                                selected = llmMode == LlmMode.GEMINI,
                                onSelected = { llmMode = LlmMode.GEMINI }
                            ) { Text("Gemini API") }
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
                        Button(onClick = { /* download model */ }) {
                            Text("Download Model")
                        }
                        Button(onClick = { /* import .gguf */ }) {
                            Text("Import .gguf")
                        }
                        modelList.forEach { file ->
                            Row(modifier = Modifier.fillMaxWidth().padding(2.dp)) {
                                Text("${file.name} (${(file.length() / 1024 / 1024).formatted("%.1f")} MB)")
                                Button(onClick = { /* copy path */ }) { Text("Copy") }
                                Button(onClick = { /* delete model */ }) { Text("Del") }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun MaterialTheme(
        vararg content: @Composable () -> Unit
    ) {
        MaterialTheme(
            colorScheme = ColorScheme.light(
                primary = Color.Unspecified,
                secondary = Color.Unspecified,
                surface = Color.Unspecified,
                onSurface = Color.Unspecified
            ) { false },
            typography = Typography(),
            content = content
        )
    }
}