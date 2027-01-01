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
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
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
private val AccentCyan = Color(0xFF00E5FF)
private val AccentAqua = Color(0xFF64FFDA)
private val AccentViolet = Color(0xFF8B5CF6)
private val AccentPink = Color(0xFFFF4D9D)
private val AccentEmerald = Color(0xFF00E676)
private val AccentAmber = Color(0xFFFFD740)
private val AccentRed = Color(0xFFFF5252)
private val TextPrimary = Color(0xFFF5F8FF)
private val TextMuted = Color(0xFF93A4BD)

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
            if (!cmd.isNullOrEmpty()) triggerCommand.value = cmd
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
        val appUpdater = remember { AppUpdater(context.applicationContext, prefs) }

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

        // Updater state
        var autoUpdate by remember { mutableStateOf(appUpdater.autoUpdateEnabled()) }
        var checkingUpdate by remember { mutableStateOf(false) }
        var downloadingUpdate by remember { mutableStateOf(false) }
        var updateProgress by remember { mutableFloatStateOf(0f) }
        var updateStatus by remember { mutableStateOf("Installed v${appUpdater.installedVersionName()} (build #${appUpdater.installedBuildCode()})") }
        var availableUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
        var needsInstallPerm by remember { mutableStateOf(false) }

        val logs = remember { mutableStateListOf<String>() }
        val listState = rememberLazyListState()

        val busState by AgentStateBus.state.collectAsState()
        val accConnected by AgentAccessibilityService.connectedFlow.collectAsState()
        val accEnabledInSettings = remember(resumeTick, accConnected) {
            AgentAccessibilityService.isEnabledInSettings(context)
        }
        val overlayAllowed = remember(resumeTick) { OverlayService.canDrawOverlays(context) }
        val batteryUnrestricted = remember(resumeTick) {
            (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .isIgnoringBatteryOptimizations(context.packageName)
        }
        val canInstallApk = remember(resumeTick) { appUpdater.canInstall() }

        val notifLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { _ -> }

        val micLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                OverlayService.startWakeWord(context)
            } else {
                Toast.makeText(context, "Mic permission needed for \"Hey Galaxy\"", Toast.LENGTH_SHORT).show()
            }
        }

        fun ensureNotifPermission() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }

        fun hasMicPermission(): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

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

        fun installUpdate(info: UpdateInfo) {
            if (downloadingUpdate) return
            downloadingUpdate = true
            needsInstallPerm = false
            updateProgress = 0f
            updateStatus = "Preparing ${info.tagName}..."
            scope.launch {
                val res = appUpdater.downloadAndInstall(info) { frac, label ->
                    scope.launch(Dispatchers.Main) {
                        updateProgress = frac
                        updateStatus = label
                    }
                }
                downloadingUpdate = false
                needsInstallPerm = res.needsPermission
                updateStatus = res.message
                appendLog(res.message)
                if (res.needsPermission) {
                    appUpdater.openInstallPermission()
                }
            }
        }

        fun checkForUpdates(triggerAutoInstall: Boolean) {
            if (checkingUpdate || downloadingUpdate) return
            checkingUpdate = true
            updateStatus = "Checking GitHub Releases..."
            scope.launch {
                val res = appUpdater.checkLatest()
                checkingUpdate = false
                updateStatus = res.message
                availableUpdate = res.info?.takeIf { it.isNewer }
                appendLog(res.message)
                if (triggerAutoInstall && res.success && res.info?.isNewer == true) {
                    installUpdate(res.info)
                }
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
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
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
            if (uri == null) return@rememberLauncherForActivityResult
            val name = queryDisplayName(context, uri) ?: "imported_${System.currentTimeMillis()}.gguf"
            scope.launch {
                val res = withContext(Dispatchers.IO) { modelManager.importLocalModel(uri, name) }
                appendLog(res.message)
                AgentStateBus.update(status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR, message = res.message)
                modelList = modelManager.listModels()
            }
        }

        // Auto-check on launch when Auto Update is enabled.
        LaunchedEffect(Unit) {
            if (autoUpdate) {
                checkForUpdates(triggerAutoInstall = true)
            }
        }

        LaunchedEffect(logs.size) {
            if (logs.isNotEmpty()) listState.animateScrollToItem(logs.lastIndex)
        }

        LaunchedEffect(incomingCommand) {
            if (!incomingCommand.isNullOrBlank()) {
                commandInput = incomingCommand
                onConsumeIncoming()
                executeCommand(incomingCommand)
            }
        }

        // Smooth animated liquid shimmer and breathing orb
        val infiniteTransition = rememberInfiniteTransition(label = "liquid")
        val pulse by infiniteTransition.animateFloat(
            initialValue = 0.55f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "pulse"
        )
        val sheenPhase by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(6500, easing = LinearEasing), RepeatMode.Reverse),
            label = "sheen"
        )

        val orbColor = when {
            busState.isLiveActive -> AccentCyan
            busState.isWakeActive -> AccentAqua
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
            focusedBorderColor = AccentCyan.copy(alpha = 0.85f),
            unfocusedBorderColor = Color(0x36FFFFFF),
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary,
            focusedLabelColor = AccentCyan,
            unfocusedLabelColor = TextMuted,
            cursorColor = AccentCyan,
            focusedContainerColor = Color(0x3A060B14),
            unfocusedContainerColor = Color(0x28000000)
        )

        Box(modifier = Modifier.fillMaxSize().background(AmoledBlack)) {
            // Soft blurred ambient liquid orbs over pure #000000 AMOLED
            val orbLayerMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier.fillMaxSize().blur(52.dp)
            } else {
                Modifier.fillMaxSize()
            }
            Canvas(modifier = orbLayerMod) {
                val shiftX = (sheenPhase - 0.5f) * size.width * 0.16f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(AccentCyan.copy(alpha = 0.28f), Color.Transparent),
                        center = Offset(size.width * 0.16f + shiftX, size.height * 0.08f),
                        radius = size.width * 0.55f
                    ),
                    radius = size.width * 0.55f,
                    center = Offset(size.width * 0.16f + shiftX, size.height * 0.08f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(AccentViolet.copy(alpha = 0.30f), Color.Transparent),
                        center = Offset(size.width * 0.86f - shiftX, size.height * 0.30f),
                        radius = size.width * 0.52f
                    ),
                    radius = size.width * 0.52f,
                    center = Offset(size.width * 0.86f - shiftX, size.height * 0.30f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(AccentPink.copy(alpha = 0.14f), Color.Transparent),
                        center = Offset(size.width * 0.22f - shiftX, size.height * 0.68f),
                        radius = size.width * 0.45f
                    ),
                    radius = size.width * 0.45f,
                    center = Offset(size.width * 0.22f - shiftX, size.height * 0.68f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(AccentAqua.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * 0.78f + shiftX, size.height * 0.90f),
                        radius = size.width * 0.55f
                    ),
                    radius = size.width * 0.55f,
                    center = Offset(size.width * 0.78f + shiftX, size.height * 0.90f)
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
                    // Header with Liquid Orb + Bubble Pill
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
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                orbColor.copy(alpha = pulse * 0.85f),
                                                Color(0xAA0A1020),
                                                AccentViolet.copy(alpha = 0.40f)
                                            )
                                        )
                                    )
                                    .border(1.2.dp, Color(0x99FFFFFF), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("GA", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            Column {
                                Text("GalaxyAgent", color = TextPrimary, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text(
                                    text = when {
                                        busState.isLiveActive -> "Live Vision Active"
                                        busState.isWakeActive -> "Listening: \"Hey Galaxy\""
                                        busState.isRunning -> "Executing Task..."
                                        accConnected -> "Liquid Glass • Ready"
                                        else -> "Enable Accessibility"
                                    },
                                    color = orbColor,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        LiquidPillButton(
                            label = when {
                                !overlayAllowed -> "Grant Overlay"
                                busState.isOverlayActive -> "Bubble ON"
                                else -> "Bubble"
                            },
                            accent = if (busState.isOverlayActive) AccentCyan else Color(0x66FFFFFF),
                            active = busState.isOverlayActive,
                            onClick = {
                                ensureNotifPermission()
                                if (!overlayAllowed) openOverlayPermission()
                                else if (busState.isOverlayActive) OverlayService.stopAll(context)
                                else OverlayService.startOverlay(context)
                            }
                        )
                    }

                    // Hey Galaxy Wake Word Liquid Glass Card
                    LiquidGlassCard(glowColor = if (busState.isWakeActive) AccentAqua else AccentCyan, sheen = sheenPhase) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Wake Word: \"Hey Galaxy\"", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(busState.wakeStatus, color = if (busState.isWakeActive) AccentAqua else TextMuted, fontSize = 11.sp)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                LiquidPillButton(
                                    label = "Mic",
                                    accent = AccentCyan,
                                    active = false,
                                    onClick = {
                                        ensureNotifPermission()
                                        if (!hasMicPermission()) {
                                            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        } else {
                                            OverlayService.triggerVoiceOnce(context)
                                        }
                                    }
                                )
                                LiquidPillButton(
                                    label = if (busState.isWakeActive) "Wake ON" else "Start Wake",
                                    accent = if (busState.isWakeActive) AccentEmerald else AccentAqua,
                                    active = busState.isWakeActive,
                                    onClick = {
                                        ensureNotifPermission()
                                        if (busState.isWakeActive) {
                                            OverlayService.stopWakeWord(context)
                                        } else if (!hasMicPermission()) {
                                            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        } else {
                                            OverlayService.startWakeWord(context)
                                        }
                                    }
                                )
                            }
                        }
                    }

                    // Permissions & Visual Annotations Card
                    LiquidGlassCard(glowColor = if (accConnected) AccentEmerald else AccentAmber, sheen = sheenPhase) {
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
                            StatusPill(if (overlayAllowed) "Overlay: ON" else "Overlay: OFF", if (overlayAllowed) AccentCyan else AccentAmber)
                            StatusPill(if (batteryUnrestricted) "Battery: OK" else "Battery: Restricted", if (batteryUnrestricted) AccentEmerald else AccentAmber)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GlassActionBtn("Accessibility", Modifier.weight(1f)) {
                                runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                                    .onFailure { appendLog("Accessibility error: ${it.message}") }
                            }
                            GlassActionBtn("Draw Over Apps", Modifier.weight(1f)) { openOverlayPermission() }
                            GlassActionBtn(if (batteryUnrestricted) "Battery" else "Unrestrict", Modifier.weight(1f)) {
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
                                    runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                                }
                            }
                        }
                    }

                    // Command Runner Liquid Glass Card
                    LiquidGlassCard(glowColor = if (busState.isRunning) AccentViolet else AccentCyan, sheen = sheenPhase) {
                        val backendLabel = when (llmMode) {
                            LlmMode.LOCAL -> "Local • $localEndpoint"
                            LlmMode.GEMINI -> "Gemini • $geminiModel${if (useVision) " + Vision" else ""}"
                        }
                        Text(backendLabel, color = TextMuted, fontSize = 11.sp)

                        OutlinedTextField(
                            value = commandInput,
                            onValueChange = { commandInput = it },
                            label = { Text("Task or Multi-Step Command") },
                            placeholder = { Text("e.g. open WhatsApp and send hello to Rahul") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                            maxLines = 3,
                            enabled = !busState.isRunning,
                            colors = fieldColors,
                            shape = RoundedCornerShape(18.dp),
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
                                shape = RoundedCornerShape(18.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentCyan,
                                    contentColor = Color.Black,
                                    disabledContainerColor = Color(0x3300E5FF)
                                ),
                                onClick = { executeCommand(commandInput) }
                            ) {
                                if (busState.isRunning) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Running...", color = Color.White, fontWeight = FontWeight.Bold)
                                } else {
                                    Text("Run Test", fontWeight = FontWeight.Bold)
                                }
                            }
                            if (busState.isRunning) {
                                Button(
                                    modifier = Modifier.height(46.dp),
                                    shape = RoundedCornerShape(18.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
                                    onClick = { AgentStateBus.requestStop() }
                                ) {
                                    Text("Stop", fontWeight = FontWeight.Bold)
                                }
                            }
                        }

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
                            QuickPill("Flash") { executeCommand("toggle flashlight") }
                            QuickPill("WA Demo") { commandInput = "open WhatsApp and send hello to Mom" }
                            QuickPill("Demo Arrow") {
                                ensureNotifPermission()
                                if (!overlayAllowed) openOverlayPermission()
                                else {
                                    OverlayService.startOverlay(context)
                                    AgentStateBus.setAnnotations(
                                        listOf(
                                            ScreenAnnotation(
                                                kind = AnnotationKind.ARROW,
                                                x1 = 220f,
                                                y1 = 320f,
                                                x2 = 760f,
                                                y2 = 470f,
                                                label = "Tap here to continue?",
                                                colorHex = AndroidColor.parseColor("#FFAB40"),
                                                normalized = true
                                            )
                                        )
                                    )
                                }
                            }
                            QuickPill("Demo Box") {
                                ensureNotifPermission()
                                if (!overlayAllowed) openOverlayPermission()
                                else {
                                    OverlayService.startOverlay(context)
                                    AgentStateBus.setAnnotations(
                                        listOf(
                                            ScreenAnnotation(
                                                kind = AnnotationKind.BOX,
                                                x1 = 120f,
                                                y1 = 360f,
                                                x2 = 880f,
                                                y2 = 520f,
                                                label = "Need confirmation",
                                                colorHex = AndroidColor.parseColor("#00E5FF"),
                                                normalized = true
                                            )
                                        )
                                    )
                                }
                            }
                            QuickPill("Clear Marks") { AgentStateBus.clearAnnotations() }
                            QuickPill("Lock") { executeQuickAction("lock_screen", "Lock Screen") }
                            QuickPill("Home") { executeQuickAction("home", "Home") }
                            QuickPill("Back") { executeQuickAction("back", "Back") }
                            QuickPill("Recents") { executeQuickAction("recents", "Recents") }
                            QuickPill("Notif") { executeQuickAction("notifications", "Notifications") }
                            QuickPill("QS") { executeQuickAction("quick_settings", "Quick Settings") }
                            QuickPill("Shot") { executeQuickAction("screenshot", "Screenshot") }
                        }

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
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = statusColor)
                                }
                                Text(busState.message, color = statusColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    // Live Screen Assist Card
                    LiquidGlassCard(glowColor = if (busState.isLiveActive) AccentCyan else AccentViolet, sheen = sheenPhase) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Live Screen Assist", color = TextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("Streams screenshots & draws boxes/arrows to guide you", color = TextMuted, fontSize = 11.sp)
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
                            placeholder = { Text("Guide me or point out buttons") },
                            singleLine = true,
                            colors = fieldColors,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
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

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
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

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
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

                    // App Updates Liquid Glass Card (Direct check & Auto-update)
                    LiquidGlassCard(glowColor = if (availableUpdate != null) AccentEmerald else AccentCyan, sheen = sheenPhase) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("App Updates (GitHub)", color = TextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(updateStatus, color = if (availableUpdate != null) AccentEmerald else TextMuted, fontSize = 11.sp)
                            }
                            if (!canInstallApk) {
                                TextButton(onClick = { appUpdater.openInstallPermission() }) {
                                    Text("Allow Install", color = AccentAmber, fontSize = 11.sp)
                                }
                            }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Auto Update", color = TextPrimary, fontSize = 12.sp)
                                Text("Checks & downloads latest release on launch", color = TextMuted, fontSize = 10.sp)
                            }
                            Switch(
                                checked = autoUpdate,
                                onCheckedChange = {
                                    autoUpdate = it
                                    appUpdater.setAutoUpdateEnabled(it)
                                    appendLog("Auto Update ${if (it) "enabled" else "disabled"}")
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = AccentEmerald, checkedTrackColor = AccentEmerald.copy(alpha = 0.35f))
                            )
                        }

                        if (downloadingUpdate) {
                            LinearProgressIndicator(
                                progress = { updateProgress },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                                color = AccentEmerald,
                                trackColor = Color(0x33FFFFFF)
                            )
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                modifier = Modifier.weight(1f),
                                enabled = !checkingUpdate && !downloadingUpdate,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan.copy(alpha = 0.22f), contentColor = AccentCyan),
                                onClick = { checkForUpdates(triggerAutoInstall = false) }
                            ) {
                                if (checkingUpdate) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = AccentCyan)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Checking...")
                                } else {
                                    Text("Directly Check for Updates", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            availableUpdate?.let { info ->
                                Button(
                                    enabled = !downloadingUpdate,
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald, contentColor = Color.Black),
                                    onClick = { installUpdate(info) }
                                ) {
                                    Text("Install ${info.tagName}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        if (needsInstallPerm) {
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                onClick = { appUpdater.openInstallPermission() }
                            ) {
                                Text("Grant 'Install Unknown Apps' Permission", color = AccentAmber, fontSize = 12.sp)
                            }
                        }
                    }

                    // Execution Log Glass Card
                    LiquidGlassCard(sheen = sheenPhase) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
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
                                    item { Text("No events yet.", color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
                                } else {
                                    items(logs) { line ->
                                        val color = when {
                                            line.contains("error", ignoreCase = true) || line.contains("failed", ignoreCase = true) -> AccentRed
                                            line.contains("Success:", ignoreCase = true) || line.contains("Done:", ignoreCase = true) || line.contains("LLM OK", ignoreCase = true) -> AccentEmerald
                                            line.contains("Fallback", ignoreCase = true) || line.contains("Note:", ignoreCase = true) || line.contains("Ask user:", ignoreCase = true) -> AccentAmber
                                            else -> Color(0xFFD6DEEB)
                                        }
                                        Text(line, color = color, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp)
                                    }
                                }
                            }
                        }
                    }

                    // Collapsible AI & Model Settings Card
                    LiquidGlassCard(sheen = sheenPhase) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { settingsExpanded = !settingsExpanded },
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
                                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = AccentCyan.copy(alpha = 0.25f), selectedLabelColor = AccentCyan, labelColor = TextMuted)
                                )
                                FilterChip(
                                    selected = llmMode == LlmMode.GEMINI,
                                    onClick = {
                                        llmMode = LlmMode.GEMINI
                                        saveSettings(showFeedback = false)
                                        appendLog("Switched backend to GEMINI")
                                    },
                                    label = { Text("Gemini API") },
                                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = AccentViolet.copy(alpha = 0.30f), selectedLabelColor = TextPrimary, labelColor = TextMuted)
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

                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                                val res = llmClient.testConnection(llmMode, apiKey, localEndpoint, geminiModel)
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
                                OutlinedButton(shape = RoundedCornerShape(14.dp), onClick = { saveSettings(showFeedback = true) }) {
                                    Text("Save", color = TextPrimary)
                                }
                            }

                            if (llmMode == LlmMode.LOCAL) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GlassActionBtn("Download Model", Modifier.weight(1f)) {
                                        val name = modelUrl.trim().substringAfterLast('/').substringBefore('?')
                                            .ifBlank { "model_${System.currentTimeMillis()}.gguf" }
                                        val res = modelManager.downloadModel(modelUrl, name)
                                        appendLog(res.message)
                                        AgentStateBus.update(status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR, message = res.message)
                                        modelList = modelManager.listModels()
                                    }
                                    GlassActionBtn("Import .gguf", Modifier.weight(1f)) { importLauncher.launch(arrayOf("*/*")) }
                                }
                                modelList.forEach { file ->
                                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                        val sizeMb = String.format(Locale.US, "%.1f", file.length() / 1024.0 / 1024.0)
                                        Text("${file.name} ($sizeMb MB)", color = TextMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                        TextButton(onClick = { copyToClipboard("model path", file.absolutePath) }) { Text("Copy", color = AccentCyan, fontSize = 11.sp) }
                                        TextButton(onClick = {
                                            val res = modelManager.deleteModel(file)
                                            appendLog(res.message)
                                            modelList = modelManager.listModels()
                                        }) { Text("Del", color = AccentRed, fontSize = 11.sp) }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                }
            }
        }
    }

    /** Multi-layered Liquid Glass surface with moving specular sheen and refractive inner bevel. */
    @Composable
    private fun LiquidGlassCard(
        glowColor: Color = Color(0x40FFFFFF),
        sheen: Float = 0.5f,
        cornerRadius: Dp = 26.dp,
        content: @Composable ColumnScope.() -> Unit
    ) {
        val shape = RoundedCornerShape(cornerRadius)
        val glassSurface = Brush.linearGradient(
            colors = listOf(
                Color(0x28FFFFFF),
                Color(0x9A0B1220),
                Color(0xBA04070D),
                glowColor.copy(alpha = 0.14f)
            )
        )
        val rimBorder = Brush.linearGradient(
            colors = listOf(
                Color(0x7AFFFFFF),
                Color(0x1EFFFFFF),
                glowColor.copy(alpha = 0.55f),
                Color(0x2AFFFFFF)
            )
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(glassSurface)
                .drawBehind {
                    // Animated liquid light sheen sweeping across top edge
                    val sx = size.width * (sheen * 1.4f - 0.2f)
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0x22FFFFFF), Color.Transparent),
                            center = Offset(sx, 0f),
                            radius = size.width * 0.55f
                        )
                    )
                    // Subtle inner refractive bevel stroke
                    val inset = 2.dp.toPx()
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(Color(0x35FFFFFF), Color.Transparent)
                        ),
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - inset * 2, size.height - inset * 2),
                        cornerRadius = CornerRadius(cornerRadius.toPx() - inset, cornerRadius.toPx() - inset),
                        style = Stroke(width = 1.dp.toPx())
                    )
                }
                .border(1.dp, rimBorder, shape)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }

    @Composable
    private fun StatusPill(label: String, color: Color) {
        Surface(
            color = color.copy(alpha = 0.15f),
            shape = RoundedCornerShape(50),
            modifier = Modifier.border(1.dp, color.copy(alpha = 0.50f), RoundedCornerShape(50))
        ) {
            Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
        }
    }

    @Composable
    private fun LiquidPillButton(label: String, accent: Color, active: Boolean, onClick: () -> Unit) {
        Surface(
            color = if (active) accent.copy(alpha = 0.26f) else Color(0x1EFFFFFF),
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .border(
                    1.dp,
                    Brush.linearGradient(listOf(Color(0x70FFFFFF), accent.copy(alpha = if (active) 0.9f else 0.45f))),
                    RoundedCornerShape(50)
                )
                .clickable(onClick = onClick)
        ) {
            Text(
                text = label,
                color = if (active) accent else TextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
            )
        }
    }

    @Composable
    private fun GlassActionBtn(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
        Surface(
            color = Color(0x1FFFFFFF),
            shape = RoundedCornerShape(16.dp),
            modifier = modifier
                .border(1.dp, Brush.linearGradient(listOf(Color(0x55FFFFFF), Color(0x18FFFFFF))), RoundedCornerShape(16.dp))
                .clickable(onClick = onClick)
        ) {
            Box(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                Text(label, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }

    @Composable
    private fun QuickPill(label: String, onClick: () -> Unit) {
        Surface(
            color = Color(0x1FFFFFFF),
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .border(1.dp, Brush.linearGradient(listOf(Color(0x50FFFFFF), Color(0x18FFFFFF))), RoundedCornerShape(50))
                .clickable(onClick = onClick)
        ) {
            Text(label, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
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
                surface = Color(0xFF0A0F18),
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
