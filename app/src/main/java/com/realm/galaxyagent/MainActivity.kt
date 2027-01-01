package com.realm.galaxyagent

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class StatusKind { IDLE, RUNNING, SUCCESS, WARNING, ERROR }

class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "GalaxyAgentUI"
    }

    private var receiverRegistered = false
    private val resumeTick = mutableIntStateOf(0)
    private val triggerCommand = mutableStateOf<String?>(null)

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            resumeTick.intValue++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        try {
            ContextCompat.registerReceiver(
                this,
                batteryReceiver,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_EXPORTED
            )
            receiverRegistered = true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register batteryReceiver", e)
        }
        handleIncomingIntent(intent)
        setContent {
            GalaxyAgentTheme {
                GalaxyAgentScreen(
                    resumeTick = resumeTick.intValue,
                    incomingCommand = triggerCommand.value,
                    onConsumeIncoming = { triggerCommand.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            try {
                unregisterReceiver(batteryReceiver)
            } catch (e: Exception) {
                Log.w(TAG, "unregisterReceiver failed", e)
            }
            receiverRegistered = false
        }
        super.onDestroy()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == "com.realm.galaxyagent.ACTION_TRIGGER") {
            val cmd = intent.getStringExtra("command")?.trim()
            if (!cmd.isNullOrEmpty()) {
                triggerCommand.value = cmd
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun GalaxyAgentScreen(
        resumeTick: Int,
        incomingCommand: String?,
        onConsumeIncoming: () -> Unit
    ) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val prefs = remember { context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE) }
        val llmClient = remember { LlmClient(context.applicationContext, prefs) }
        val appLauncher = remember { AppLauncher(context.applicationContext) }
        val executor = remember { AgentExecutor(appLauncher, llmClient) }
        val modelManager = remember { ModelManager(context.applicationContext) }

        var commandInput by remember { mutableStateOf("") }
        var llmMode by remember { mutableStateOf(llmClient.getSavedMode()) }
        var apiKey by remember { mutableStateOf(llmClient.getSavedGeminiKey()) }
        var showApiKey by remember { mutableStateOf(false) }
        var geminiModel by remember { mutableStateOf(llmClient.getSavedGeminiModel()) }
        var localEndpoint by remember { mutableStateOf(llmClient.getSavedLocalEndpoint()) }
        var modelUrl by remember { mutableStateOf(prefs.getString(LlmClient.PREF_MODEL_URL, "") ?: "") }
        var modelList by remember { mutableStateOf<List<File>>(modelManager.listModels()) }
        var settingsExpanded by remember { mutableStateOf(false) }

        var isRunning by remember { mutableStateOf(false) }
        var isTestingConnection by remember { mutableStateOf(false) }
        var statusKind by remember { mutableStateOf(StatusKind.IDLE) }
        var statusMessage by remember { mutableStateOf("Ready. Enter a command like \"open YouTube\" and tap Run Test.") }
        val logs = remember { mutableStateListOf<String>() }
        val listState = rememberLazyListState()

        val accConnected by AgentAccessibilityService.connectedFlow.collectAsState()
        val accEnabledInSettings = remember(resumeTick, accConnected) {
            AgentAccessibilityService.isEnabledInSettings(context)
        }
        val batteryUnrestricted = remember(resumeTick) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(context.packageName)
        }

        fun appendLog(msg: String) {
            val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            val line = "[$ts] $msg"
            Log.i(TAG, msg)
            logs.add(line)
            if (logs.size > 200) {
                logs.removeAt(0)
            }
        }

        fun saveSettings(showFeedback: Boolean = false) {
            val cleanedKey = llmClient.cleanApiKey(apiKey)
            val cleanedModel = geminiModel.trim().ifEmpty { LlmClient.DEFAULT_GEMINI_MODEL }
            val cleanedEndpoint = localEndpoint.trim().ifEmpty { LlmClient.DEFAULT_LOCAL_ENDPOINT }
            val cleanedModelUrl = modelUrl.trim()
            apiKey = cleanedKey
            geminiModel = cleanedModel
            localEndpoint = cleanedEndpoint
            modelUrl = cleanedModelUrl
            prefs.edit()
                .putString(LlmClient.PREF_MODE, llmMode.name)
                .putString(LlmClient.PREF_GEMINI_KEY, cleanedKey)
                .putString(LlmClient.PREF_GEMINI_MODEL, cleanedModel)
                .putString(LlmClient.PREF_LOCAL_ENDPOINT, cleanedEndpoint)
                .putString(LlmClient.PREF_MODEL_URL, cleanedModelUrl)
                .apply()
            if (showFeedback) {
                val msg = "Saved settings (mode=${llmMode.name}, endpoint/model updated)"
                appendLog(msg)
                Toast.makeText(context, "Settings saved", Toast.LENGTH_SHORT).show()
            }
        }

        fun executeCommand(cmd: String) {
            if (isRunning) {
                appendLog("Locked: ignoring duplicate tap while running")
                return
            }
            saveSettings(showFeedback = false)
            isRunning = true
            statusKind = StatusKind.RUNNING
            statusMessage = "Running \"$cmd\"..."
            scope.launch {
                try {
                    val result = executor.runCommand(
                        rawCommand = cmd,
                        mode = llmMode,
                        apiKey = apiKey,
                        localEndpoint = localEndpoint,
                        geminiModel = geminiModel,
                        onLog = { line ->
                            scope.launch(Dispatchers.Main) { appendLog(line) }
                        }
                    )
                    statusKind = when {
                        result.success && result.usedFallback -> StatusKind.WARNING
                        result.success -> StatusKind.SUCCESS
                        else -> StatusKind.ERROR
                    }
                    statusMessage = result.summary
                } catch (e: Exception) {
                    val err = "Crash prevented: ${e.message ?: e.javaClass.simpleName}"
                    Log.e(TAG, err, e)
                    appendLog(err)
                    statusKind = StatusKind.ERROR
                    statusMessage = err
                } finally {
                    isRunning = false
                }
            }
        }

        fun executeQuickAction(action: String, label: String) {
            if (isRunning) {
                appendLog("Locked: wait for active command to finish before $label")
                return
            }
            isRunning = true
            statusKind = StatusKind.RUNNING
            statusMessage = "Running $label..."
            scope.launch {
                try {
                    val result = executor.runQuickAction(action) { line ->
                        scope.launch(Dispatchers.Main) { appendLog(line) }
                    }
                    statusKind = if (result.success) StatusKind.SUCCESS else StatusKind.ERROR
                    statusMessage = result.summary
                } finally {
                    isRunning = false
                }
            }
        }

        fun copyToClipboard(label: String, text: String) {
            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText(label, text))
            Toast.makeText(context, "Copied $label", Toast.LENGTH_SHORT).show()
        }

        val importLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri: Uri? ->
            if (uri == null) {
                appendLog("Import cancelled")
                return@rememberLauncherForActivityResult
            }
            val displayName = queryDisplayName(context, uri) ?: "imported_${System.currentTimeMillis()}.gguf"
            scope.launch {
                appendLog("Importing $displayName...")
                val res = withContext(Dispatchers.IO) { modelManager.importLocalModel(uri, displayName) }
                appendLog(res.message)
                statusKind = if (res.success) StatusKind.SUCCESS else StatusKind.ERROR
                statusMessage = res.message
                modelList = modelManager.listModels()
            }
        }

        LaunchedEffect(logs.size) {
            if (logs.isNotEmpty()) {
                listState.animateScrollToItem(logs.lastIndex)
            }
        }

        LaunchedEffect(incomingCommand) {
            if (!incomingCommand.isNullOrBlank()) {
                commandInput = incomingCommand
                onConsumeIncoming()
                executeCommand(incomingCommand)
            }
        }

        val statusBg = when (statusKind) {
            StatusKind.IDLE -> MaterialTheme.colorScheme.surfaceVariant
            StatusKind.RUNNING -> Color(0xFFE3F2FD)
            StatusKind.SUCCESS -> Color(0xFFE8F5E9)
            StatusKind.WARNING -> Color(0xFFFFF8E1)
            StatusKind.ERROR -> Color(0xFFFFEBEE)
        }
        val statusFg = when (statusKind) {
            StatusKind.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
            StatusKind.RUNNING -> Color(0xFF0D47A1)
            StatusKind.SUCCESS -> Color(0xFF1B5E20)
            StatusKind.WARNING -> Color(0xFFE65100)
            StatusKind.ERROR -> Color(0xFFB71C1C)
        }

        val accLabel = when {
            accConnected -> "Accessibility: Connected"
            accEnabledInSettings -> "Accessibility: Enabled (Not Bound)"
            else -> "Accessibility: Disabled"
        }
        val accColor = when {
            accConnected -> Color(0xFF1B5E20)
            accEnabledInSettings -> Color(0xFFE65100)
            else -> Color(0xFFB71C1C)
        }

        Scaffold { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "GalaxyAgent",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )

                // Service & Permissions Card
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(text = accLabel, color = accColor, fontWeight = FontWeight.SemiBold)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    try {
                                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                    } catch (e: Exception) {
                                        val msg = "Failed to open Accessibility Settings: ${e.message}"
                                        appendLog(msg)
                                        statusKind = StatusKind.ERROR
                                        statusMessage = msg
                                    }
                                }
                            ) {
                                Text("Open Settings", maxLines = 1)
                            }
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    try {
                                        val intent = if (!batteryUnrestricted) {
                                            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                                data = Uri.parse("package:$packageName")
                                            }
                                        } else {
                                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                        }
                                        startActivity(intent)
                                    } catch (e: Exception) {
                                        try {
                                            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                        } catch (e2: Exception) {
                                            appendLog("Battery settings error: ${e2.message}")
                                        }
                                    }
                                }
                            ) {
                                Text(if (batteryUnrestricted) "Battery: OK" else "Set Unrestricted", maxLines = 1)
                            }
                        }

                        // Quick System Actions Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(enabled = !isRunning, onClick = { executeQuickAction("lock_screen", "Lock Screen") }) {
                                Text("Lock")
                            }
                            OutlinedButton(enabled = !isRunning, onClick = { executeQuickAction("home", "Home") }) {
                                Text("Home")
                            }
                            OutlinedButton(enabled = !isRunning, onClick = { executeQuickAction("back", "Back") }) {
                                Text("Back")
                            }
                            OutlinedButton(enabled = !isRunning, onClick = { executeQuickAction("recents", "Recents") }) {
                                Text("Recents")
                            }
                            OutlinedButton(enabled = !isRunning, onClick = { executeQuickAction("notifications", "Notifications") }) {
                                Text("Notif")
                            }
                            OutlinedButton(enabled = !isRunning, onClick = { executeQuickAction("quick_settings", "Quick Settings") }) {
                                Text("QS")
                            }
                            OutlinedButton(enabled = !isRunning, onClick = { executeQuickAction("screenshot", "Screenshot") }) {
                                Text("Shot")
                            }
                        }
                    }
                }

                // Command Runner & Live Feedback Card
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val activeBackendText = when (llmMode) {
                            LlmMode.LOCAL -> "Active backend: Local ($localEndpoint)"
                            LlmMode.GEMINI -> {
                                val keyState = if (llmClient.cleanApiKey(apiKey).isBlank()) "no key set" else "key set"
                                "Active backend: Gemini ($geminiModel, $keyState)"
                            }
                        }
                        Text(
                            text = activeBackendText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = commandInput,
                            onValueChange = { commandInput = it },
                            label = { Text("Command") },
                            placeholder = { Text("e.g. open YouTube, lock screen, go home") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                            singleLine = true,
                            enabled = !isRunning,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                modifier = Modifier.weight(1f),
                                enabled = !isRunning,
                                onClick = { executeCommand(commandInput) }
                            ) {
                                if (isRunning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Running...")
                                } else {
                                    Text("Run Test")
                                }
                            }
                            OutlinedButton(
                                enabled = !isRunning,
                                onClick = {
                                    commandInput = "open YouTube"
                                    executeCommand("open YouTube")
                                }
                            ) {
                                Text("YouTube")
                            }
                        }

                        // Status Banner
                        Surface(
                            color = statusBg,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (statusKind == StatusKind.RUNNING) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = statusFg
                                    )
                                }
                                Text(
                                    text = statusMessage,
                                    color = statusFg,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Execution Log (${logs.size})",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Row {
                                TextButton(
                                    onClick = {
                                        if (logs.isNotEmpty()) {
                                            copyToClipboard("log", logs.joinToString("\n"))
                                        }
                                    }
                                ) {
                                    Text("Copy")
                                }
                                TextButton(onClick = { logs.clear() }) {
                                    Text("Clear")
                                }
                            }
                        }

                        Surface(
                            color = Color(0xFF121212),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().height(170.dp),
                                contentPadding = PaddingValues(8.dp),
                                state = listState,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                if (logs.isEmpty()) {
                                    item {
                                        Text(
                                            text = "No events yet.",
                                            color = Color(0xFF9E9E9E),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp
                                        )
                                    }
                                } else {
                                    items(logs) { line ->
                                        val color = when {
                                            line.contains("error", ignoreCase = true) ||
                                                line.contains("failed", ignoreCase = true) -> Color(0xFFEF9A9A)
                                            line.contains("Success:", ignoreCase = true) ||
                                                line.contains("LLM OK", ignoreCase = true) -> Color(0xFFA5D6A7)
                                            line.contains("Fallback", ignoreCase = true) ||
                                                line.contains("Note:", ignoreCase = true) -> Color(0xFFFFE082)
                                            else -> Color(0xFFE0E0E0)
                                        }
                                        Text(
                                            text = line,
                                            color = color,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            lineHeight = 14.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // AI & Model Settings Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { settingsExpanded = !settingsExpanded },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "AI & Model Settings",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (settingsExpanded) "Hide ▲" else "Show ▼",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        if (settingsExpanded) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = llmMode == LlmMode.LOCAL,
                                    onClick = {
                                        llmMode = LlmMode.LOCAL
                                        saveSettings(showFeedback = false)
                                        appendLog("Switched backend to LOCAL")
                                    },
                                    label = { Text("Local (127.0.0.1:8080)") }
                                )
                                FilterChip(
                                    selected = llmMode == LlmMode.GEMINI,
                                    onClick = {
                                        llmMode = LlmMode.GEMINI
                                        saveSettings(showFeedback = false)
                                        appendLog("Switched backend to GEMINI")
                                    },
                                    label = { Text("Gemini API") }
                                )
                            }

                            if (llmMode == LlmMode.GEMINI) {
                                OutlinedTextField(
                                    value = apiKey,
                                    onValueChange = {
                                        apiKey = it
                                        prefs.edit().putString(LlmClient.PREF_GEMINI_KEY, llmClient.cleanApiKey(it)).apply()
                                    },
                                    label = { Text("Gemini API Key") },
                                    singleLine = true,
                                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        TextButton(onClick = { showApiKey = !showApiKey }) {
                                            Text(if (showApiKey) "Hide" else "Show")
                                        }
                                    },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = geminiModel,
                                    onValueChange = {
                                        geminiModel = it
                                        prefs.edit().putString(LlmClient.PREF_GEMINI_MODEL, it.trim()).apply()
                                    },
                                    label = { Text("Gemini Model ID") },
                                    placeholder = { Text(LlmClient.DEFAULT_GEMINI_MODEL) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                OutlinedTextField(
                                    value = localEndpoint,
                                    onValueChange = {
                                        localEndpoint = it
                                        prefs.edit().putString(LlmClient.PREF_LOCAL_ENDPOINT, it.trim()).apply()
                                    },
                                    label = { Text("Local Endpoint URL") },
                                    placeholder = { Text(LlmClient.DEFAULT_LOCAL_ENDPOINT) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = modelUrl,
                                    onValueChange = {
                                        modelUrl = it
                                        prefs.edit().putString(LlmClient.PREF_MODEL_URL, it.trim()).apply()
                                    },
                                    label = { Text("GGUF Model Download URL") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    modifier = Modifier.weight(1f),
                                    enabled = !isTestingConnection,
                                    onClick = {
                                        saveSettings(showFeedback = false)
                                        isTestingConnection = true
                                        statusKind = StatusKind.RUNNING
                                        statusMessage = "Testing ${llmMode.name} connection..."
                                        scope.launch {
                                            try {
                                                val res = llmClient.testConnection(
                                                    mode = llmMode,
                                                    apiKey = apiKey,
                                                    localEndpoint = localEndpoint,
                                                    geminiModel = geminiModel
                                                )
                                                if (res.success) {
                                                    val msg = "Connection OK (${res.endpoint}, ${res.latencyMs}ms)"
                                                    appendLog("Success: $msg")
                                                    statusKind = StatusKind.SUCCESS
                                                    statusMessage = msg
                                                } else {
                                                    val msg = res.error ?: "Connection test failed"
                                                    appendLog("Connection failed: $msg")
                                                    statusKind = StatusKind.ERROR
                                                    statusMessage = msg
                                                }
                                            } finally {
                                                isTestingConnection = false
                                            }
                                        }
                                    }
                                ) {
                                    if (isTestingConnection) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Testing...")
                                    } else {
                                        Text("Test Connection")
                                    }
                                }
                                OutlinedButton(onClick = { saveSettings(showFeedback = true) }) {
                                    Text("Save")
                                }
                            }

                            if (llmMode == LlmMode.LOCAL) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            val name = modelUrl.trim().substringAfterLast('/').substringBefore('?')
                                                .ifBlank { "model_${System.currentTimeMillis()}.gguf" }
                                            val res = modelManager.downloadModel(modelUrl, name)
                                            appendLog(res.message)
                                            statusKind = if (res.success) StatusKind.SUCCESS else StatusKind.ERROR
                                            statusMessage = res.message
                                            modelList = modelManager.listModels()
                                        }
                                    ) {
                                        Text("Download Model")
                                    }
                                    OutlinedButton(
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            importLauncher.launch(arrayOf("*/*"))
                                        }
                                    ) {
                                        Text("Import .gguf")
                                    }
                                }

                                modelList.forEach { file ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        val sizeMb = String.format(Locale.US, "%.1f", file.length() / 1024.0 / 1024.0)
                                        Text(
                                            text = "${file.name} ($sizeMb MB)",
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = { copyToClipboard("model path", file.absolutePath) }) {
                                            Text("Copy")
                                        }
                                        TextButton(
                                            onClick = {
                                                val res = modelManager.deleteModel(file)
                                                appendLog(res.message)
                                                modelList = modelManager.listModels()
                                            }
                                        ) {
                                            Text("Del")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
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
