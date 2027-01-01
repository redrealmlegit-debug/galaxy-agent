package com.realm.galaxyagent

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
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

private val AmoledBlack = Color(0xFF000000)
private val GlassFill = Color(0xB80A0F18)
private val GlassChipFill = Color(0x22FFFFFF)
private val AccentCyan = Color(0xFF00E5FF)
private val AccentViolet = Color(0xFF7C4DFF)
private val AccentEmerald = Color(0xFF00E676)
private val AccentAmber = Color(0xFFFFD740)
private val AccentRed = Color(0xFFFF5252)
private val TextPrimary = Color(0xFFF2F5FA)
private val TextMuted = Color(0xFF8C9BB0)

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
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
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
        val executor = remember { AgentExecutor(context.applicationContext, appLauncher, llmClient) }
        val modelManager = remember { ModelManager(context.applicationContext) }

        var commandInput by remember { mutableStateOf("") }
        var llmMode by remember { mutableStateOf(llmClient.getSavedMode()) }
        var apiKey by remember { mutableStateOf(llmClient.getSavedGeminiKey()) }
        var showApiKey by remember { mutableStateOf(false) }
        var geminiModel by remember { mutableStateOf(llmClient.getSavedGeminiModel()) }
        var localEndpoint by remember { mutableStateOf(llmClient.getSavedLocalEndpoint()) }
        var modelUrl by remember { mutableStateOf(prefs.getString(LlmClient.PREF_MODEL_URL, "") ?: "") }
        var useVision by remember { mutableStateOf(llmClient.getSavedUseVision()) }
        var liveIntervalSec by remember { mutableIntStateOf(llmClient.getSavedLiveIntervalSec()) }
        var liveAutoAct by remember { mutableStateOf(llmClient.getSavedLiveAutoAct()) }
        var liveGoal by remember { mutableStateOf(llmClient.getSavedLiveGoal()) }
        var modelList by remember { mutableStateOf<List<File>>(modelManager.listModels()) }
        var settingsExpanded by remember { mutableStateOf(false) }

        var isTestingConnection by remember { mutableStateOf(false) }
        val logs = remember { mutableStateListOf<String>() }
        val listState = rememberLazyListState()

        val busState by AgentStateBus.state.collectAsState()
        val accConnected by AgentAccessibilityService.connectedFlow.collectAsState()
        val accEnabledInSettings = remember(resumeTick, accConnected) {
            AgentAccessibilityService.isEnabledInSettings(context)
        }
        val overlayAllowed = remember(resumeTick) {
            OverlayService.canDrawOverlays(context)
        }
        val batteryUnrestricted = remember(resumeTick) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(context.packageName)
        }

        val notifLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { _ -> }

        fun ensureNotifPermission() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        fun appendLog(msg: String) {
            val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            Log.i(TAG, msg)
            logs.add("[$ts] $msg")
            if (logs.size > 240) logs.removeAt(0)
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
                .putBoolean(LlmClient.PREF_USE_VISION, useVision)
                .putInt(LlmClient.PREF_LIVE_INTERVAL_SEC, liveIntervalSec)
                .putBoolean(LlmClient.PREF_LIVE_AUTO_ACT, liveAutoAct)
                .putString(LlmClient.PREF_LIVE_GOAL, liveGoal.trim())
                .apply()
            if (showFeedback) {
                appendLog("Saved settings (mode=${llmMode.name}, vision=$useVision)")
                Toast.makeText(context, "Settings saved", Toast.LENGTH_SHORT).show()
            }
        }

        fun executeCommand(cmd: String) {
            if (busState.isRunning) {
                appendLog("Locked: ignoring duplicate tap while running")
                return
            }
            saveSettings(showFeedback = false)
            scope.launch {
                try {
                    val result = executor.runCommand(
                        rawCommand = cmd,
                        mode = llmMode,
                        apiKey = apiKey,
                        localEndpoint = localEndpoint,
                        geminiModel = geminiModel,
                        useVision = useVision,
                        onLog = { line ->
                            scope.launch(Dispatchers.Main) { appendLog(line) }
                        }
                    )
                    if (!result.success && result.detail.isNotBlank() && result.detail != result.summary) {
                        appendLog("Detail: ${result.detail}")
                    }
                } catch (e: Exception) {
                    val err = "Crash prevented: ${e.message ?: e.javaClass.simpleName}"
                    Log.e(TAG, err, e)
                    appendLog(err)
                    AgentStateBus.update(status = OverlayStatus.ERROR, message = err, isRunning = false)
                }
            }
        }

        fun executeQuickAction(action: String, label: String) {
            if (busState.isRunning) {
                appendLog("Locked: wait before running $label")
                return
            }
            scope.launch {
                executor.runQuickAction(action) { line ->
                    scope.launch(Dispatchers.Main) { appendLog(line) }
                }
            }
        }

        fun openOverlayPermission() {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } catch (e: Exception) {
                appendLog("Overlay settings error: ${e.message}")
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
                AgentStateBus.update(
                    status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                    message = res.message
                )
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

        val infiniteTransition = rememberInfiniteTransition(label = "orb")
        val pulse by infiniteTransition.animateFloat(
            initialValue = 0.55f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(1400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulse"
        )

        val orbColor = when {
            busState.isLiveActive -> AccentCyan
            busState.isRunning -> AccentViolet
            busState.status == OverlayStatus.ERROR -> AccentRed
            busState.status == OverlayStatus.WARNING -> AccentAmber
            accConnected -> AccentEmerald
            else -> TextMuted
        }

        val statusColor = when (busState.status) {
            OverlayStatus.IDLE -> TextMuted
            OverlayStatus.RUNNING -> AccentViolet
            OverlayStatus.LIVE -> AccentCyan
            OverlayStatus.SUCCESS -> AccentEmerald
            OverlayStatus.WARNING -> AccentAmber
            OverlayStatus.ERROR -> AccentRed
        }

        val fieldColors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AccentCyan,
            unfocusedBorderColor = Color(0x33FFFFFF),
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary,
            focusedLabelColor = AccentCyan,
            unfocusedLabelColor = TextMuted,
            cursorColor = AccentCyan,
            focusedContainerColor = Color(0x40000000),
            unfocusedContainerColor = Color(0x28000000)
        )

        Box(modifier = Modifier.fillMaxSize().background(AmoledBlack)) {
            // Subtle ambient AMOLED glow orbs behind frosted glass cards.
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(AccentCyan.copy(alpha = 0.14f), Color.Transparent),
                        center = Offset(size.width * 0.15f, size.height * 0.08f),
                        radius = size.width * 0.65f
                    ),
                    radius = size.width * 0.65f,
                    center = Offset(size.width * 0.15f, size.height * 0.08f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(AccentViolet.copy(alpha = 0.15f), Color.Transparent),
                        center = Offset(size.width * 0.9f, size.height * 0.35f),
                        radius = size.width * 0.6f
                    ),
                    radius = size.width * 0.6f,
                    center = Offset(size.width * 0.9f, size.height * 0.35f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(AccentCyan.copy(alpha = 0.07f), Color.Transparent),
                        center = Offset(size.width * 0.45f, size.height * 0.88f),
                        radius = size.width * 0.7f
                    ),
                    radius = size.width * 0.7f,
                    center = Offset(size.width * 0.45f, size.height * 0.88f)
                )
            }

            Scaffold(containerColor = Color.Transparent) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Header with pulsing live orb
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(
                                            listOf(
                                                orbColor.copy(alpha = if (busState.isLiveActive || busState.isRunning) pulse else 0.75f),
                                                orbColor.copy(alpha = 0.15f)
                                            )
                                        )
                                    )
                                    .border(1.dp, orbColor.copy(alpha = 0.8f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("GA", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            Column {
                                Text(
                                    text = "GalaxyAgent",
                                    color = TextPrimary,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = when {
                                        busState.isLiveActive -> "Live Assist Streaming"
                                        busState.isRunning -> "Executing Autonomous Loop"
                                        accConnected -> "Ready • Full Control Active"
                                        else -> "Setup Required"
                                    },
                                    color = orbColor,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        // Floating Overlay Bubble toggle
                        Surface(
                            color = if (busState.isOverlayActive) AccentCyan.copy(alpha = 0.22f) else GlassChipFill,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .border(
                                    1.dp,
                                    if (busState.isOverlayActive) AccentCyan else Color(0x33FFFFFF),
                                    RoundedCornerShape(50)
                                )
                                .clickable {
                                    ensureNotifPermission()
                                    if (!overlayAllowed) {
                                        openOverlayPermission()
                                    } else if (busState.isOverlayActive) {
                                        OverlayService.stopAll(context)
                                    } else {
                                        OverlayService.startOverlay(context)
                                    }
                                }
                        ) {
                            Text(
                                text = when {
                                    !overlayAllowed -> "Grant Overlay"
                                    busState.isOverlayActive -> "Bubble ON"
                                    else -> "Bubble OFF"
                                },
                                color = if (busState.isOverlayActive) AccentCyan else TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }

                    // Permissions & Status Glass Card
                    GlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StatusPill(
                                label = when {
                                    accConnected -> "Accessibility: ON"
                                    accEnabledInSettings -> "Accessibility: Unbound"
                                    else -> "Accessibility: OFF"
                                },
                                color = when {
                                    accConnected -> AccentEmerald
                                    accEnabledInSettings -> AccentAmber
                                    else -> AccentRed
                                }
                            )
                            StatusPill(
                                label = if (overlayAllowed) "Overlay: ON" else "Overlay: OFF",
                                color = if (overlayAllowed) AccentCyan else AccentAmber
                            )
                            StatusPill(
                                label = if (batteryUnrestricted) "Battery: OK" else "Battery: Restricted",
                                color = if (batteryUnrestricted) AccentEmerald else AccentAmber
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GlassButton(
                                label = "Accessibility",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    try {
                                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                    } catch (e: Exception) {
                                        appendLog("Accessibility settings error: ${e.message}")
                                    }
                                }
                            )
                            GlassButton(
                                label = "Draw Over Apps",
                                modifier = Modifier.weight(1f),
                                onClick = { openOverlayPermission() }
                            )
                            GlassButton(
                                label = if (batteryUnrestricted) "Battery" else "Unrestrict",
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
                                    } catch (_: Exception) {
                                        try {
                                            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                        } catch (e2: Exception) {
                                            appendLog("Battery settings error: ${e2.message}")
                                        }
                                    }
                                }
                            )
                        }
                    }

                    // Autonomous Command Runner Glass Card
                    GlassCard(glowColor = if (busState.isRunning) AccentViolet else AccentCyan) {
                        val backendLabel = when (llmMode) {
                            LlmMode.LOCAL -> "Local • $localEndpoint"
                            LlmMode.GEMINI -> "Gemini • $geminiModel${if (useVision) " + Vision" else ""}"
                        }
                        Text(
                            text = backendLabel,
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                        OutlinedTextField(
                            value = commandInput,
                            onValueChange = { commandInput = it },
                            label = { Text("Command or Multi-Step Goal") },
                            placeholder = { Text("e.g. open WhatsApp and send hi to Rahul") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                            maxLines = 3,
                            enabled = !busState.isRunning,
                            colors = fieldColors,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                modifier = Modifier.weight(1f).height(46.dp),
                                enabled = !busState.isRunning,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentCyan,
                                    contentColor = Color.Black,
                                    disabledContainerColor = Color(0x3300E5FF)
                                ),
                                onClick = { executeCommand(commandInput) }
                            ) {
                                if (busState.isRunning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Running...", color = Color.White, fontWeight = FontWeight.Bold)
                                } else {
                                    Text("Run Test", fontWeight = FontWeight.Bold)
                                }
                            }
                            if (busState.isRunning) {
                                Button(
                                    modifier = Modifier.height(46.dp),
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AccentRed,
                                        contentColor = Color.White
                                    ),
                                    onClick = { AgentStateBus.requestStop() }
                                ) {
                                    Text("Stop", fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        // Quick Test Preset Chips
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            QuickPill("YouTube") {
                                commandInput = "open YouTube"
                                executeCommand("open YouTube")
                            }
                            QuickPill("Hotspot ON") {
                                commandInput = "turn on mobile hotspot"
                                executeCommand("turn on mobile hotspot")
                            }
                            QuickPill("Hotspot OFF") {
                                commandInput = "turn off mobile hotspot"
                                executeCommand("turn off mobile hotspot")
                            }
                            QuickPill("Flash") {
                                executeCommand("toggle flashlight")
                            }
                            QuickPill("WA Demo") {
                                commandInput = "open WhatsApp and send hello to Mom"
                            }
                            QuickPill("Lock") { executeQuickAction("lock_screen", "Lock Screen") }
                            QuickPill("Home") { executeQuickAction("home", "Home") }
                            QuickPill("Back") { executeQuickAction("back", "Back") }
                            QuickPill("Recents") { executeQuickAction("recents", "Recents") }
                            QuickPill("Notif") { executeQuickAction("notifications", "Notifications") }
                            QuickPill("QS") { executeQuickAction("quick_settings", "Quick Settings") }
                            QuickPill("Shot") { executeQuickAction("screenshot", "Screenshot") }
                        }

                        // Glass status banner
                        Surface(
                            color = statusColor.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, statusColor.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (busState.isRunning || busState.isLiveActive) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = statusColor
                                    )
                                }
                                Text(
                                    text = busState.message,
                                    color = statusColor,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    // Continuous Live Assist (Gemini Live-style) Glass Card
                    GlassCard(glowColor = if (busState.isLiveActive) AccentCyan else Color(0x28FFFFFF)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Live Screen Assist",
                                    color = TextPrimary,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Continuously reads screen & sends screenshots like Gemini Live",
                                    color = TextMuted,
                                    fontSize = 11.sp
                                )
                            }
                            Button(
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (busState.isLiveActive) AccentRed else AccentViolet,
                                    contentColor = Color.White
                                ),
                                onClick = {
                                    ensureNotifPermission()
                                    saveSettings(showFeedback = false)
                                    if (busState.isLiveActive) {
                                        OverlayService.stopLiveAssist(context)
                                        appendLog("Stopped Live Screen Assist")
                                    } else {
                                        if (!overlayAllowed) {
                                            Toast.makeText(
                                                context,
                                                "Tip: grant Draw Over Apps for floating live bubble",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                        OverlayService.startLiveAssist(context)
                                        appendLog("Started Live Screen Assist (${liveIntervalSec}s, vision=$useVision, autoAct=$liveAutoAct)")
                                    }
                                }
                            ) {
                                Text(if (busState.isLiveActive) "Stop Live" else "Start Live", fontWeight = FontWeight.Bold)
                            }
                        }

                        OutlinedTextField(
                            value = liveGoal,
                            onValueChange = {
                                liveGoal = it
                                prefs.edit().putString(LlmClient.PREF_LIVE_GOAL, it.trim()).apply()
                            },
                            label = { Text("Live Goal (optional)") },
                            placeholder = { Text("e.g. Guide me or auto-complete tasks") },
                            singleLine = true,
                            colors = fieldColors,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Send Screenshots (Vision)", color = TextPrimary, fontSize = 12.sp)
                            Switch(
                                checked = useVision,
                                onCheckedChange = {
                                    useVision = it
                                    prefs.edit().putBoolean(LlmClient.PREF_USE_VISION, it).apply()
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = AccentCyan, checkedTrackColor = AccentCyan.copy(alpha = 0.35f))
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Auto-Act on Live Screen", color = TextPrimary, fontSize = 12.sp)
                            Switch(
                                checked = liveAutoAct,
                                onCheckedChange = {
                                    liveAutoAct = it
                                    prefs.edit().putBoolean(LlmClient.PREF_LIVE_AUTO_ACT, it).apply()
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = AccentViolet, checkedTrackColor = AccentViolet.copy(alpha = 0.35f))
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Interval:", color = TextMuted, fontSize = 12.sp)
                            listOf(2, 4, 6, 10).forEach { sec ->
                                FilterChip(
                                    selected = liveIntervalSec == sec,
                                    onClick = {
                                        liveIntervalSec = sec
                                        prefs.edit().putInt(LlmClient.PREF_LIVE_INTERVAL_SEC, sec).apply()
                                    },
                                    label = { Text("${sec}s", fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = AccentCyan.copy(alpha = 0.25f),
                                        selectedLabelColor = AccentCyan,
                                        labelColor = TextMuted
                                    )
                                )
                            }
                        }
                    }

                    // Execution Log Glass Card
                    GlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Execution Log (${logs.size})", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Row {
                                TextButton(onClick = { if (logs.isNotEmpty()) copyToClipboard("log", logs.joinToString("\n")) }) {
                                    Text("Copy", color = AccentCyan, fontSize = 12.sp)
                                }
                                TextButton(onClick = { logs.clear() }) {
                                    Text("Clear", color = TextMuted, fontSize = 12.sp)
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(150.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0x99000000))
                                .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(14.dp))
                        ) {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(10.dp),
                                state = listState,
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                if (logs.isEmpty()) {
                                    item {
                                        Text(
                                            "No events yet.",
                                            color = TextMuted,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp
                                        )
                                    }
                                } else {
                                    items(logs) { line ->
                                        val color = when {
                                            line.contains("error", ignoreCase = true) ||
                                                line.contains("failed", ignoreCase = true) -> AccentRed
                                            line.contains("Success:", ignoreCase = true) ||
                                                line.contains("Done:", ignoreCase = true) ||
                                                line.contains("LLM OK", ignoreCase = true) -> AccentEmerald
                                            line.contains("Fallback", ignoreCase = true) ||
                                                line.contains("Note:", ignoreCase = true) -> AccentAmber
                                            else -> Color(0xFFD6DEEB)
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

                    // Collapsible AI & Model Settings Glass Card
                    GlassCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { settingsExpanded = !settingsExpanded },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("AI & Model Settings", color = TextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(if (settingsExpanded) "Hide ▲" else "Show ▼", color = AccentCyan, fontSize = 12.sp)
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
                                    label = { Text("Local 127.0.0.1") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = AccentCyan.copy(alpha = 0.25f),
                                        selectedLabelColor = AccentCyan,
                                        labelColor = TextMuted
                                    )
                                )
                                FilterChip(
                                    selected = llmMode == LlmMode.GEMINI,
                                    onClick = {
                                        llmMode = LlmMode.GEMINI
                                        saveSettings(showFeedback = false)
                                        appendLog("Switched backend to GEMINI")
                                    },
                                    label = { Text("Gemini API") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = AccentViolet.copy(alpha = 0.30f),
                                        selectedLabelColor = TextPrimary,
                                        labelColor = TextMuted
                                    )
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
                                            Text(if (showApiKey) "Hide" else "Show", color = AccentCyan, fontSize = 11.sp)
                                        }
                                    },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    colors = fieldColors,
                                    shape = RoundedCornerShape(14.dp),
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
                                    colors = fieldColors,
                                    shape = RoundedCornerShape(14.dp),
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
                                    colors = fieldColors,
                                    shape = RoundedCornerShape(14.dp),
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
                                    colors = fieldColors,
                                    shape = RoundedCornerShape(14.dp),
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
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentViolet, contentColor = Color.White),
                                    onClick = {
                                        saveSettings(showFeedback = false)
                                        isTestingConnection = true
                                        AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Testing ${llmMode.name} connection...")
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
                                                    AgentStateBus.update(status = OverlayStatus.SUCCESS, message = msg)
                                                } else {
                                                    val msg = res.error ?: "Connection test failed"
                                                    appendLog("Connection failed: $msg")
                                                    AgentStateBus.update(status = OverlayStatus.ERROR, message = msg)
                                                }
                                            } finally {
                                                isTestingConnection = false
                                            }
                                        }
                                    }
                                ) {
                                    if (isTestingConnection) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.White)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Testing...")
                                    } else {
                                        Text("Test Connection")
                                    }
                                }
                                OutlinedButton(
                                    shape = RoundedCornerShape(14.dp),
                                    onClick = { saveSettings(showFeedback = true) }
                                ) {
                                    Text("Save", color = TextPrimary)
                                }
                            }

                            if (llmMode == LlmMode.LOCAL) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    GlassButton(
                                        label = "Download Model",
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            val name = modelUrl.trim().substringAfterLast('/').substringBefore('?')
                                                .ifBlank { "model_${System.currentTimeMillis()}.gguf" }
                                            val res = modelManager.downloadModel(modelUrl, name)
                                            appendLog(res.message)
                                            AgentStateBus.update(
                                                status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                                                message = res.message
                                            )
                                            modelList = modelManager.listModels()
                                        }
                                    )
                                    GlassButton(
                                        label = "Import .gguf",
                                        modifier = Modifier.weight(1f),
                                        onClick = { importLauncher.launch(arrayOf("*/*")) }
                                    )
                                }
                                modelList.forEach { file ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val sizeMb = String.format(Locale.US, "%.1f", file.length() / 1024.0 / 1024.0)
                                        Text("${file.name} ($sizeMb MB)", color = TextMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                        TextButton(onClick = { copyToClipboard("model path", file.absolutePath) }) {
                                            Text("Copy", color = AccentCyan, fontSize = 11.sp)
                                        }
                                        TextButton(onClick = {
                                            val res = modelManager.deleteModel(file)
                                            appendLog(res.message)
                                            modelList = modelManager.listModels()
                                        }) {
                                            Text("Del", color = AccentRed, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }

    @Composable
    private fun GlassCard(
        glowColor: Color = Color(0x28FFFFFF),
        content: @Composable ColumnScope.() -> Unit
    ) {
        val shape = RoundedCornerShape(22.dp)
        val borderBrush = Brush.linearGradient(
            listOf(
                Color(0x45FFFFFF),
                Color(0x14FFFFFF),
                glowColor.copy(alpha = 0.55f)
            )
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(GlassFill)
                .border(1.dp, borderBrush, shape)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }

    @Composable
    private fun StatusPill(label: String, color: Color) {
        Surface(
            color = color.copy(alpha = 0.14f),
            shape = RoundedCornerShape(50),
            modifier = Modifier.border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(50))
        ) {
            Text(
                text = label,
                color = color,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
    }

    @Composable
    private fun GlassButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
        Surface(
            color = GlassChipFill,
            shape = RoundedCornerShape(14.dp),
            modifier = modifier
                .border(1.dp, Color(0x2FFFFFFF), RoundedCornerShape(14.dp))
                .clickable(onClick = onClick)
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }

    @Composable
    private fun QuickPill(label: String, onClick: () -> Unit) {
        Surface(
            color = GlassChipFill,
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .border(1.dp, Color(0x2FFFFFFF), RoundedCornerShape(50))
                .clickable(onClick = onClick)
        ) {
            Text(
                text = label,
                color = TextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
            )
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
            colorScheme = darkColorScheme(
                primary = AccentCyan,
                secondary = AccentViolet,
                background = AmoledBlack,
                surface = GlassFill,
                onPrimary = Color.Black,
                onSecondary = Color.White,
                onBackground = TextPrimary,
                onSurface = TextPrimary,
                error = AccentRed
            ),
            typography = Typography(),
            content = content
        )
    }
}
