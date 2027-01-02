package com.realm.galaxyagent

import android.Manifest
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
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
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AppTab(val label: String) {
    HOME("Home"),
    WIDGETS("Widgets"),
    SETTINGS("Settings")
}

private enum class SettingsPage(val title: String) {
    HUB("Settings"),
    VISUALS("Visuals"),
    SECURITY("Security"),
    DEVELOPER("Developer"),
    AI_PROVIDERS("AI Providers"),
    PERMISSIONS("Permissions"),
    AUTOMATION("Voice & Live"),
    MEMORY_TASKS("Memory & Tasks"),
    UPDATES("Updates"),
    GOOGLE_FEEDS("Google & Feeds"),
    BACKUP("Backup & Restore")
}

class MainActivity : FragmentActivity() {

    companion object {
        private const val TAG = "GalaxyAgentUI"
        private const val PREF_LIGHTWEIGHT_GLASS = "lightweight_glass"
        private const val PREF_EXPRESSIVE_PALETTE = "expressive_palette"
        private const val PREF_GLASS_BLUR_MODE = "glass_blur_mode"
        private const val PREF_CARD_STYLE = "visual_card_style"
        private const val PREF_GRADIENT_PRESET = "visual_gradient_preset"
        private const val PREF_SHOW_OUTLINES = "visual_show_outlines"
        private const val PREF_TOP_BAR_BLUR = "visual_top_bar_blur"
        private const val PREF_BG_ANIMATION = "visual_bg_animation"
        private const val PREF_PARALLAX = "visual_parallax"
    }

    private var receiverRegistered = false
    private val resumeTick = mutableIntStateOf(0)
    private val triggerCommand = mutableStateOf<String?>(null)
    private val sharedYtLink = mutableStateOf<String?>(null)
    private val appUnlocked = mutableStateOf(true)
    private var wentToBackground = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            resumeTick.intValue++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LiveChipNotifier.init(applicationContext)
        appUnlocked.value = AppLockManager.getMode(this) == AppLockMode.OFF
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
                    onConsumeIncoming = { triggerCommand.value = null },
                    incomingSharedYt = sharedYtLink.value,
                    onConsumeSharedYt = { sharedYtLink.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onStop() {
        super.onStop()
        wentToBackground = true
        runCatching { BackupManager.maybeRunAutoBackup(this) }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
        if (wentToBackground) {
            wentToBackground = false
            if (AppLockManager.getMode(this) != AppLockMode.OFF && AppLockManager.getLockOnBackground(this)) {
                appUnlocked.value = false
            }
        }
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
        if (intent == null) return
        when (intent.action) {
            "com.realm.galaxyagent.ACTION_TRIGGER" -> {
                val cmd = intent.getStringExtra("command")?.trim()
                if (!cmd.isNullOrEmpty()) triggerCommand.value = cmd
            }
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("text/") == true) {
                    val shared = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
                    val ytUrl = GoogleServicesHelper.extractYouTubeUrl(shared)
                    if (!ytUrl.isNullOrBlank()) {
                        sharedYtLink.value = ytUrl
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
    @Composable
    fun GalaxyAgentScreen(
        resumeTick: Int,
        incomingCommand: String?,
        onConsumeIncoming: () -> Unit,
        incomingSharedYt: String? = null,
        onConsumeSharedYt: () -> Unit = {}
    ) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val prefs = remember { context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE) }
        val llmClient = remember { LlmClient(context.applicationContext, prefs) }
        val appLauncher = remember { AppLauncher(context.applicationContext) }
        val executor = remember { AgentExecutor(context.applicationContext, appLauncher, llmClient) }
        val modelManager = remember { ModelManager(context.applicationContext) }
        val appUpdater = remember { AppUpdater(context.applicationContext, prefs) }
        val taskScheduler = remember { TaskScheduler(context.applicationContext) }

        val tabs = remember { AppTab.values().toList() }
        val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
        val activeTab = tabs[pagerState.currentPage]
        val homeScroll = rememberScrollState()
        val widgetsScroll = rememberScrollState()
        val settingsScroll = rememberScrollState()
        val recommendedLightweight = remember { isLightweightGlassRecommended(context) }
        var lightweightGlass by remember {
            mutableStateOf(prefs.getBoolean(PREF_LIGHTWEIGHT_GLASS, recommendedLightweight))
        }
        var expressivePalette by remember {
            val saved = prefs.getString(PREF_EXPRESSIVE_PALETTE, ExpressivePalette.DYNAMIC.name)
            mutableStateOf(runCatching { ExpressivePalette.valueOf(saved ?: "") }.getOrDefault(ExpressivePalette.DYNAMIC))
        }
        var glassBlurMode by remember {
            val saved = prefs.getString(PREF_GLASS_BLUR_MODE, GlassBlurMode.SOFT.name)
            mutableStateOf(runCatching { GlassBlurMode.valueOf(saved ?: "") }.getOrDefault(GlassBlurMode.SOFT))
        }
        var cardStyle by remember {
            val saved = prefs.getString(PREF_CARD_STYLE, CardStyleMode.DEFAULT.name)
            mutableStateOf(runCatching { CardStyleMode.valueOf(saved ?: "") }.getOrDefault(CardStyleMode.DEFAULT))
        }
        var gradientPreset by remember {
            val saved = prefs.getString(PREF_GRADIENT_PRESET, GradientPreset.OCEAN_TEAL.name)
            mutableStateOf(runCatching { GradientPreset.valueOf(saved ?: "") }.getOrDefault(GradientPreset.OCEAN_TEAL))
        }
        var showOutlines by remember { mutableStateOf(prefs.getBoolean(PREF_SHOW_OUTLINES, true)) }
        var topBarBlur by remember { mutableStateOf(prefs.getBoolean(PREF_TOP_BAR_BLUR, true)) }
        var bgAnimation by remember {
            val saved = prefs.getString(PREF_BG_ANIMATION, BgAnimationType.SHAPES.name)
            mutableStateOf(runCatching { BgAnimationType.valueOf(saved ?: "") }.getOrDefault(BgAnimationType.SHAPES))
        }
        var parallaxEnabled by remember { mutableStateOf(prefs.getBoolean(PREF_PARALLAX, true)) }
        var appIconVariant by remember { mutableStateOf(AppIconManager.getSavedAppIcon(context)) }
        var pillIconStyle by remember { mutableStateOf(AppIconManager.getSavedPillIcon(context)) }
        var appFontChoice by remember { mutableStateOf(FontManager.getSavedFontChoice(context)) }
        var customFontPath by remember { mutableStateOf(FontManager.getSavedCustomFontPath(context)) }
        var importedFonts by remember { mutableStateOf(FontManager.listImportedFonts(context)) }
        var uiScale by remember { mutableFloatStateOf(FontManager.getSavedUiScale(context)) }
        val touchRippleState = remember { TouchRippleState() }

        // Settings Hub navigation & search
        var settingsPage by remember { mutableStateOf(SettingsPage.HUB) }
        var settingsSearchOpen by remember { mutableStateOf(false) }
        var settingsQuery by remember { mutableStateOf("") }

        // App Lock, Knox Encryption & Biometrics state
        var appLockMode by remember { mutableStateOf(AppLockManager.getMode(context)) }
        var bioConvenience by remember { mutableStateOf(AppLockManager.getBioConvenience(context)) }
        var scramblePin by remember { mutableStateOf(AppLockManager.isScramblePin(context)) }
        var patternRows by remember { mutableIntStateOf(AppLockManager.getPatternRows(context)) }
        var patternCols by remember { mutableIntStateOf(AppLockManager.getPatternCols(context)) }
        var lockOnBg by remember { mutableStateOf(AppLockManager.getLockOnBackground(context)) }
        var pendingLockSetupMode by remember { mutableStateOf<AppLockMode?>(null) }

        // Updates extras (Pre-release, Wi-Fi only, Access Token)
        var preReleaseUpdates by remember { mutableStateOf(appUpdater.prereleaseEnabled()) }
        var wifiOnlyUpdates by remember { mutableStateOf(appUpdater.wifiOnlyEnabled()) }
        var githubTokenText by remember { mutableStateOf(appUpdater.githubToken()) }
        var showTokenDialog by remember { mutableStateOf(false) }

        // Backup & Restore state
        var autoBackupEnabled by remember { mutableStateOf(BackupManager.isAutoEnabled(context)) }
        var backupFreq by remember { mutableStateOf(BackupManager.getFrequency(context)) }
        var backupIncludeKeys by remember { mutableStateOf(BackupManager.includeApiKeys(context)) }
        var lastBackupLabel by remember { mutableStateOf(BackupManager.lastBackupLabel(context)) }

        // Power-user Developer Options & Wireless Debugging state (locked by default!)
        var devUnlocked by remember { mutableStateOf(DeveloperOptionsManager.isUnlocked(context)) }
        var showDevWarning by remember { mutableStateOf(false) }
        var adbHost by remember { mutableStateOf(DeveloperOptionsManager.getAdbHost(context)) }
        var adbPairPort by remember { mutableStateOf(DeveloperOptionsManager.getAdbPairPort(context)) }
        var preferAdb by remember { mutableStateOf(DeveloperOptionsManager.getPreferAdb(context)) }
        var verboseCoords by remember { mutableStateOf(DeveloperOptionsManager.getVerboseCoords(context)) }
        var adbTestStatus by remember { mutableStateOf("") }
        var isTestingAdb by remember { mutableStateOf(false) }
        var shizukuMode by remember { mutableStateOf(DeveloperOptionsManager.isShizukuModeEnabled(context)) }

        // Image Overlay, Resolution (240p-8K), Animation Speed & Custom Icon state
        var imgCorner by remember { mutableStateOf(ImageOverlayPrefs.getCorner(context)) }
        var imgMiniDp by remember { mutableIntStateOf(ImageOverlayPrefs.getMiniSizeDp(context)) }
        var imgTransparent by remember { mutableStateOf(ImageOverlayPrefs.isTransparentBg(context)) }
        var imgStartMini by remember { mutableStateOf(ImageOverlayPrefs.getStartMini(context)) }
        var wifiImgRes by remember { mutableStateOf(ImageFinderHelper.getWifiResolution(context)) }
        var mobileImgRes by remember { mutableStateOf(ImageFinderHelper.getMobileResolution(context)) }
        var animSpeed by remember { mutableFloatStateOf(ImageOverlayPrefs.getAnimSpeed(context)) }
        var hasCustomIcon by remember { mutableStateOf(AppIconManager.hasCustomIcon(context)) }

        // Continuous Chat & Google/microG Feeds state
        var continuousChat by remember { mutableStateOf(false) }
        var chatHistory by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
        var googleEmail by remember { mutableStateOf(GoogleServicesHelper.getStatus(context).savedEmail) }
        var ytChannels by remember { mutableStateOf(GoogleServicesHelper.getSavedChannels(context)) }
        var newsRegion by remember { mutableStateOf(GoogleServicesHelper.getNewsRegion(context)) }
        var newsTopics by remember { mutableStateOf(GoogleServicesHelper.getNewsTopics(context)) }
        var newsUseMemory by remember { mutableStateOf(GoogleServicesHelper.isNewsUsingMemory(context)) }
        var newsTapDetails by remember { mutableStateOf(GoogleServicesHelper.isNewsTapShowsDetails(context)) }
        var readNewsUrls by remember { mutableStateOf(GoogleServicesHelper.getReadUrls(context)) }
        var newsItems by remember { mutableStateOf<List<FeedItem>>(emptyList()) }
        var newsVisibleCount by remember { mutableIntStateOf(6) }
        var ytKind by remember { mutableStateOf(YouTubeFeedKind.VIDEOS) }
        var ytItems by remember { mutableStateOf<List<FeedItem>>(emptyList()) }
        var ytShortsItems by remember { mutableStateOf<List<FeedItem>>(emptyList()) }
        var ytVisibleCount by remember { mutableIntStateOf(6) }
        var homeFeedVisibleCount by remember { mutableIntStateOf(5) }
        var selectedNewsItem by remember { mutableStateOf<FeedItem?>(null) }
        var feedPreview by remember { mutableStateOf("") }

        val expressiveColors = rememberExpressiveColors(expressivePalette, context)
        val appFontFamily = remember(appFontChoice, customFontPath, importedFonts.size) {
            FontManager.resolveFontFamily(context, appFontChoice, customFontPath)
        }
        val appTypography = remember(appFontFamily) { FontManager.buildTypography(appFontFamily) }
        val visualSettings = remember(cardStyle, gradientPreset, showOutlines, topBarBlur, bgAnimation, parallaxEnabled) {
            VisualSettingsState(
                cardStyle = cardStyle,
                gradientPreset = gradientPreset,
                showOutlines = showOutlines,
                topBarBlur = topBarBlur,
                bgAnimation = bgAnimation,
                parallaxEnabled = parallaxEnabled
            )
        }

        fun goToTab(target: AppTab) {
            scope.launch {
                pagerState.animateScrollToPage(
                    target.ordinal,
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = 420f)
                )
            }
        }

        // Per-provider persistent state
        var llmMode by remember { mutableStateOf(llmClient.getSavedMode()) }
        var geminiKey by remember { mutableStateOf(llmClient.getApiKey(LlmMode.GEMINI)) }
        var geminiModel by remember { mutableStateOf(llmClient.getModel(LlmMode.GEMINI)) }
        var openaiKey by remember { mutableStateOf(llmClient.getApiKey(LlmMode.OPENAI)) }
        var openaiModel by remember { mutableStateOf(llmClient.getModel(LlmMode.OPENAI)) }
        var claudeKey by remember { mutableStateOf(llmClient.getApiKey(LlmMode.CLAUDE)) }
        var claudeModel by remember { mutableStateOf(llmClient.getModel(LlmMode.CLAUDE)) }
        var ollamaEndpoint by remember { mutableStateOf(llmClient.getEndpoint(LlmMode.OLLAMA)) }
        var ollamaModel by remember { mutableStateOf(llmClient.getModel(LlmMode.OLLAMA)) }
        var ollamaKey by remember { mutableStateOf(llmClient.getApiKey(LlmMode.OLLAMA)) }
        var openrouterKey by remember { mutableStateOf(llmClient.getApiKey(LlmMode.OPENROUTER)) }
        var openrouterModel by remember { mutableStateOf(llmClient.getModel(LlmMode.OPENROUTER)) }
        var localEndpoint by remember { mutableStateOf(llmClient.getEndpoint(LlmMode.LOCAL)) }
        var modelUrl by remember { mutableStateOf(prefs.getString(LlmClient.PREF_MODEL_URL, "") ?: "") }
        var showSecret by remember { mutableStateOf(false) }

        var useVision by remember { mutableStateOf(llmClient.getSavedUseVision()) }
        var showActionPill by remember { mutableStateOf(llmClient.getSavedShowActionPill()) }
        var unlimitedSteps by remember { mutableStateOf(llmClient.getSavedUnlimitedSteps()) }
        var gameUseAi by remember { mutableStateOf(llmClient.getSavedGameUseAi()) }
        var gameIntervalMs by remember { mutableStateOf(llmClient.getSavedGameIntervalMs()) }
        var gameHint by remember { mutableStateOf("") }
        var scheduledTasks by remember { mutableStateOf(taskScheduler.listTasks()) }
        var schedCmd by remember { mutableStateOf("") }
        var schedHour by remember { mutableIntStateOf(9) }
        var schedMinute by remember { mutableIntStateOf(0) }
        var schedAutoData by remember { mutableStateOf(true) }
        var schedRepeatDaily by remember { mutableStateOf(false) }
        val initialWidget = remember { WidgetCatalog.load(context) }
        var widgetTitle by remember { mutableStateOf(initialWidget.title) }
        var widgetSubtitle by remember { mutableStateOf(initialWidget.subtitle) }
        var widgetTheme by remember { mutableStateOf(initialWidget.theme) }
        var widgetStyle by remember { mutableStateOf(initialWidget.style) }
        var widgetSlots by remember { mutableStateOf(initialWidget.selectedIds) }
        var widgetCustomShortcuts by remember { mutableStateOf(initialWidget.customShortcuts) }
        var widgetCustomAccent by remember { mutableStateOf(initialWidget.customAccentHex) }
        var widgetCustomBgStart by remember { mutableStateOf(initialWidget.customBgStartHex) }
        var widgetCustomBgEnd by remember { mutableStateOf(initialWidget.customBgEndHex) }
        var widgetAiPrompt by remember { mutableStateOf("") }
        var isDesigningWidget by remember { mutableStateOf(false) }

        val memoryStore = remember { MemoryStore(context.applicationContext) }
        var memories by remember { mutableStateOf(memoryStore.list()) }
        var memoryDraft by remember { mutableStateOf("") }

        var speechLang by remember {
            mutableStateOf(prefs.getString(WakeWordManager.PREF_SPEECH_LANG, "en-IN") ?: "en-IN")
        }
        val wisprInstalled = remember(resumeTick) { WakeWordManager.isWisprFlowInstalled(context) }

        var liveIntervalSec by remember { mutableIntStateOf(llmClient.getSavedLiveIntervalSec()) }
        var liveAutoAct by remember { mutableStateOf(llmClient.getSavedLiveAutoAct()) }
        var liveGoal by remember { mutableStateOf(llmClient.getSavedLiveGoal()) }
        var modelList by remember { mutableStateOf<List<File>>(modelManager.listModels()) }
        var availableModels by remember { mutableStateOf(llmClient.getCuratedModels(llmMode)) }
        var isLoadingModels by remember { mutableStateOf(false) }
        var commandInput by remember { mutableStateOf("") }
        var isTestingConnection by remember { mutableStateOf(false) }

        // Updater state
        var autoUpdate by remember { mutableStateOf(appUpdater.autoUpdateEnabled()) }
        var checkingUpdate by remember { mutableStateOf(false) }
        var downloadingUpdate by remember { mutableStateOf(false) }
        var updateProgress by remember { mutableFloatStateOf(0f) }
        var updateStatus by remember {
            mutableStateOf("Installed v${appUpdater.installedVersionName()} (build #${appUpdater.installedBuildCode()})")
        }
        var availableUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
        var needsInstallPerm by remember { mutableStateOf(false) }
        var signatureMismatchFile by remember { mutableStateOf<File?>(null) }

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
        val canExactAlarm = remember(resumeTick) { taskScheduler.canScheduleExact() }

        var pendingLiveStartAfterMic by remember { mutableStateOf(false) }

        val notifLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { _ -> }

        val micLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                if (pendingLiveStartAfterMic) {
                    pendingLiveStartAfterMic = false
                    OverlayService.startLiveAssist(context)
                } else {
                    OverlayService.startWakeWord(context)
                }
            } else {
                pendingLiveStartAfterMic = false
                Toast.makeText(context, "Mic permission needed for voice mode", Toast.LENGTH_SHORT).show()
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

        fun currentKey(mode: LlmMode): String = when (mode) {
            LlmMode.GEMINI -> llmClient.cleanApiKey(geminiKey)
            LlmMode.OPENAI -> llmClient.cleanApiKey(openaiKey)
            LlmMode.CLAUDE -> llmClient.cleanApiKey(claudeKey)
            LlmMode.OLLAMA -> llmClient.cleanApiKey(ollamaKey)
            LlmMode.OPENROUTER -> llmClient.cleanApiKey(openrouterKey)
            LlmMode.LOCAL -> ""
        }

        fun currentModel(mode: LlmMode): String = when (mode) {
            LlmMode.GEMINI -> geminiModel.trim().ifEmpty { LlmClient.DEFAULT_GEMINI_MODEL }
            LlmMode.OPENAI -> openaiModel.trim().ifEmpty { LlmClient.DEFAULT_OPENAI_MODEL }
            LlmMode.CLAUDE -> claudeModel.trim().ifEmpty { LlmClient.DEFAULT_CLAUDE_MODEL }
            LlmMode.OLLAMA -> ollamaModel.trim().ifEmpty { LlmClient.DEFAULT_OLLAMA_MODEL }
            LlmMode.OPENROUTER -> openrouterModel.trim().ifEmpty { LlmClient.DEFAULT_OPENROUTER_MODEL }
            LlmMode.LOCAL -> "local"
        }

        fun currentEndpoint(mode: LlmMode): String = when (mode) {
            LlmMode.OLLAMA -> ollamaEndpoint.trim().ifEmpty { LlmClient.DEFAULT_OLLAMA_ENDPOINT }
            LlmMode.LOCAL -> localEndpoint.trim().ifEmpty { LlmClient.DEFAULT_LOCAL_ENDPOINT }
            else -> llmClient.getEndpoint(mode)
        }

        fun saveSettings(showFeedback: Boolean = false) {
            prefs.edit()
                .putString(LlmClient.PREF_MODE, llmMode.name)
                .putString(LlmClient.PREF_GEMINI_KEY, llmClient.cleanApiKey(geminiKey))
                .putString(LlmClient.PREF_GEMINI_MODEL, geminiModel.trim().ifEmpty { LlmClient.DEFAULT_GEMINI_MODEL })
                .putString(LlmClient.PREF_OPENAI_KEY, llmClient.cleanApiKey(openaiKey))
                .putString(LlmClient.PREF_OPENAI_MODEL, openaiModel.trim().ifEmpty { LlmClient.DEFAULT_OPENAI_MODEL })
                .putString(LlmClient.PREF_CLAUDE_KEY, llmClient.cleanApiKey(claudeKey))
                .putString(LlmClient.PREF_CLAUDE_MODEL, claudeModel.trim().ifEmpty { LlmClient.DEFAULT_CLAUDE_MODEL })
                .putString(LlmClient.PREF_OLLAMA_ENDPOINT, ollamaEndpoint.trim().ifEmpty { LlmClient.DEFAULT_OLLAMA_ENDPOINT })
                .putString(LlmClient.PREF_OLLAMA_MODEL, ollamaModel.trim().ifEmpty { LlmClient.DEFAULT_OLLAMA_MODEL })
                .putString(LlmClient.PREF_OLLAMA_KEY, llmClient.cleanApiKey(ollamaKey))
                .putString(LlmClient.PREF_OPENROUTER_KEY, llmClient.cleanApiKey(openrouterKey))
                .putString(LlmClient.PREF_OPENROUTER_MODEL, openrouterModel.trim().ifEmpty { LlmClient.DEFAULT_OPENROUTER_MODEL })
                .putString(LlmClient.PREF_LOCAL_ENDPOINT, localEndpoint.trim().ifEmpty { LlmClient.DEFAULT_LOCAL_ENDPOINT })
                .putString(LlmClient.PREF_MODEL_URL, modelUrl.trim())
                .putBoolean(LlmClient.PREF_USE_VISION, useVision)
                .putBoolean(LlmClient.PREF_SHOW_ACTION_PILL, showActionPill)
                .putBoolean(LlmClient.PREF_UNLIMITED_STEPS, unlimitedSteps)
                .putBoolean(LlmClient.PREF_GAME_USE_AI, gameUseAi)
                .putLong(LlmClient.PREF_GAME_INTERVAL_MS, gameIntervalMs)
                .putInt(LlmClient.PREF_LIVE_INTERVAL_SEC, liveIntervalSec)
                .putBoolean(LlmClient.PREF_LIVE_AUTO_ACT, liveAutoAct)
                .putString(LlmClient.PREF_LIVE_GOAL, liveGoal.trim())
                .putString(WakeWordManager.PREF_SPEECH_LANG, speechLang)
                .putBoolean(PREF_LIGHTWEIGHT_GLASS, lightweightGlass)
                .putString(PREF_EXPRESSIVE_PALETTE, expressivePalette.name)
                .putString(PREF_GLASS_BLUR_MODE, glassBlurMode.name)
                .putString(PREF_CARD_STYLE, cardStyle.name)
                .putString(PREF_GRADIENT_PRESET, gradientPreset.name)
                .putBoolean(PREF_SHOW_OUTLINES, showOutlines)
                .putBoolean(PREF_TOP_BAR_BLUR, topBarBlur)
                .putString(PREF_BG_ANIMATION, bgAnimation.name)
                .putBoolean(PREF_PARALLAX, parallaxEnabled)
                .putString(FontManager.PREF_FONT_CHOICE, appFontChoice.name)
                .putString(FontManager.PREF_CUSTOM_FONT_PATH, customFontPath)
                .putFloat(FontManager.PREF_UI_SCALE, uiScale)
                .apply()
            BackupManager.markDirty(context)
            if (showFeedback) {
                appendLog("Saved settings (provider=${llmMode.displayName}, model=${currentModel(llmMode)})")
                Toast.makeText(context, "Settings saved", Toast.LENGTH_SHORT).show()
            }
        }

        fun installUpdate(info: UpdateInfo) {
            if (downloadingUpdate) return
            downloadingUpdate = true
            needsInstallPerm = false
            signatureMismatchFile = null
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
                signatureMismatchFile = if (res.signatureMismatch) res.downloadedApk else null
                updateStatus = res.message
                appendLog(res.message)
                if (res.needsPermission) appUpdater.openInstallPermission()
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
                    if (appUpdater.wifiOnlyEnabled() && !appUpdater.isOnUnmeteredWifi()) {
                        updateStatus = "${res.info.tagName} available — waiting for Wi-Fi"
                        appendLog("Skipped auto-download (Wi-Fi only enabled)")
                    } else {
                        installUpdate(res.info)
                    }
                }
            }
        }

        fun executeCommand(cmd: String) {
            val trimmed = cmd.trim()
            if (trimmed.isEmpty()) return
            if (busState.isRunning) {
                appendLog("Locked: ignoring duplicate tap while running")
                return
            }
            saveSettings(showFeedback = false)
            ensureNotifPermission()

            // 1) Natural-language scheduled command (e.g. "send hi to Alex on WhatsApp at 11:15 pm")
            //    WAITS until target time and runs strictly ONCE (unless "every day"/"daily" is specified!).
            UniversalLibrary.parseScheduledCommand(trimmed)?.let { parsed ->
                val task = taskScheduler.addTask(
                    command = parsed.cleanCommand,
                    hour = parsed.hour24,
                    minute = parsed.minute,
                    autoMobileData = false,
                    repeatDaily = parsed.repeatDaily
                )
                scheduledTasks = taskScheduler.listTasks()
                val modeLabel = if (parsed.repeatDaily) "daily" else "once"
                val msg = "Scheduled for ${parsed.displayTime} ($modeLabel): \"${parsed.cleanCommand}\""
                appendLog(msg)
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                AgentStateBus.update(status = OverlayStatus.SUCCESS, message = "Scheduled: ${parsed.displayTime} ($modeLabel)", isRunning = false)
                commandInput = ""
                return
            }

            // 2) Continuous Chat multi-turn mode (uses active API key with full rolling context!).
            if (continuousChat) {
                val userMsg = trimmed
                chatHistory = (chatHistory + ("You" to userMsg)).takeLast(14)
                commandInput = ""
                scope.launch {
                    AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Chatting with ${llmMode.displayName}...", isRunning = true)
                    val res = llmClient.chatWithHistory(chatHistory.dropLast(1), userMsg, llmMode)
                    if (res.success && res.content.isNotBlank()) {
                        val reply = res.content.trim()
                        chatHistory = (chatHistory + ("Galaxy" to reply)).takeLast(14)
                        appendLog("Galaxy: $reply")
                        AgentStateBus.update(status = OverlayStatus.SUCCESS, message = reply.take(80), isRunning = false)
                    } else {
                        val err = res.error ?: "Chat failed"
                        appendLog("Chat Error: $err")
                        AgentStateBus.update(status = OverlayStatus.ERROR, message = err, isRunning = false)
                    }
                }
                return
            }

            // 3) Shizuku instant app-list rescan so launching apps is always instant & fresh.
            if (shizukuMode) {
                val count = appLauncher.rescanInstalledApps()
                appendLog("Shizuku Mode: scanned $count installed apps")
            }

            if (showActionPill && overlayAllowed) {
                OverlayService.startOverlay(context)
            }
            scope.launch {
                try {
                    val result = executor.runCommand(
                        rawCommand = trimmed,
                        mode = llmMode,
                        apiKey = currentKey(llmMode),
                        endpoint = currentEndpoint(llmMode),
                        model = currentModel(llmMode),
                        useVision = useVision,
                        unlimitedSteps = unlimitedSteps,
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
            runCatching {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }.onFailure {
                appendLog("Overlay settings error: ${it.message}")
            }
        }

        fun copyToClipboard(label: String, text: String) {
            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText(label, text))
            Toast.makeText(context, "Copied $label", Toast.LENGTH_SHORT).show()
        }

        val backupExportLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("application/json")
        ) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val (ok, msg) = withContext(Dispatchers.IO) { BackupManager.exportToUri(context, uri) }
                lastBackupLabel = BackupManager.lastBackupLabel(context)
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                appendLog((if (ok) "Backup: " else "Error: ") + msg)
            }
        }

        val backupImportLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val (ok, msg) = withContext(Dispatchers.IO) { BackupManager.importFromUri(context, uri) }
                if (ok) {
                    // Refresh live UI state immediately from restored prefs!
                    expressivePalette = runCatching { ExpressivePalette.valueOf(prefs.getString(PREF_EXPRESSIVE_PALETTE, "") ?: "") }.getOrDefault(expressivePalette)
                    cardStyle = runCatching { CardStyleMode.valueOf(prefs.getString(PREF_CARD_STYLE, "") ?: "") }.getOrDefault(cardStyle)
                    gradientPreset = runCatching { GradientPreset.valueOf(prefs.getString(PREF_GRADIENT_PRESET, "") ?: "") }.getOrDefault(gradientPreset)
                    showOutlines = prefs.getBoolean(PREF_SHOW_OUTLINES, showOutlines)
                    topBarBlur = prefs.getBoolean(PREF_TOP_BAR_BLUR, topBarBlur)
                    bgAnimation = runCatching { BgAnimationType.valueOf(prefs.getString(PREF_BG_ANIMATION, "") ?: "") }.getOrDefault(bgAnimation)
                    parallaxEnabled = prefs.getBoolean(PREF_PARALLAX, parallaxEnabled)
                    appFontChoice = FontManager.getSavedFontChoice(context)
                    customFontPath = FontManager.getSavedCustomFontPath(context)
                    uiScale = FontManager.getSavedUiScale(context)
                    preReleaseUpdates = appUpdater.prereleaseEnabled()
                    wifiOnlyUpdates = appUpdater.wifiOnlyEnabled()
                    autoBackupEnabled = BackupManager.isAutoEnabled(context)
                    backupFreq = BackupManager.getFrequency(context)
                    backupIncludeKeys = BackupManager.includeApiKeys(context)
                    GalaxyWidgetProvider.updateAllWidgets(context)
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                appendLog((if (ok) "Restore: " else "Error: ") + msg)
            }
        }

        val googleAccountLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult()
        ) { res ->
            val picked = res.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME).orEmpty()
            if (picked.isNotBlank()) {
                googleEmail = picked
                GoogleServicesHelper.saveAccountEmail(context, picked)
                Toast.makeText(context, "Signed in as $picked", Toast.LENGTH_SHORT).show()
                appendLog("Connected Google/microG account: $picked")
            }
        }

        val customIconLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val (ok, msg) = withContext(Dispatchers.IO) { AppIconManager.importCustomIcon(context, uri) }
                if (ok) {
                    hasCustomIcon = true
                    OverlayService.refreshPillIcon(context)
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                appendLog(msg)
            }
        }

        val fontImportLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            val name = queryDisplayName(context, uri)
            scope.launch {
                val res = withContext(Dispatchers.IO) { FontManager.importFontsFromUri(context, uri, name) }
                importedFonts = FontManager.listImportedFonts(context)
                if (res.success && res.importedFiles.isNotEmpty()) {
                    appFontChoice = AppFontChoice.CUSTOM
                    customFontPath = res.importedFiles.first().absolutePath
                }
                Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                appendLog(res.message)
            }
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

        LaunchedEffect(Unit) {
            if (autoUpdate) checkForUpdates(triggerAutoInstall = true)
        }

        LaunchedEffect(resumeTick, busState.isRunning) {
            memories = memoryStore.list()
            if (!busState.isRunning && busState.message.contains("widget", ignoreCase = true)) {
                val latest = WidgetCatalog.load(context)
                widgetTitle = latest.title
                widgetSubtitle = latest.subtitle
                widgetTheme = latest.theme
                widgetStyle = latest.style
                widgetSlots = latest.selectedIds
                widgetCustomShortcuts = latest.customShortcuts
                widgetCustomAccent = latest.customAccentHex
                widgetCustomBgStart = latest.customBgStartHex
                widgetCustomBgEnd = latest.customBgEndHex
            }
        }

        LaunchedEffect(logs.size) {
            if (logs.isNotEmpty()) listState.animateScrollToItem(logs.lastIndex)
        }

        LaunchedEffect(incomingCommand) {
            if (!incomingCommand.isNullOrBlank()) {
                goToTab(AppTab.HOME)
                commandInput = incomingCommand
                onConsumeIncoming()
                executeCommand(incomingCommand)
            }
        }

        LaunchedEffect(incomingSharedYt) {
            if (!incomingSharedYt.isNullOrBlank()) {
                val rawUrl = incomingSharedYt
                onConsumeSharedYt()
                goToTab(AppTab.SETTINGS)
                settingsPage = SettingsPage.GOOGLE_FEEDS
                feedPreview = "Adding shared YouTube link..."
                val (ok, msg) = GoogleServicesHelper.addSharedYouTubeLink(context, rawUrl)
                ytChannels = GoogleServicesHelper.getSavedChannels(context)
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                appendLog(msg)
                if (ok) {
                    val (vids, errs) = GoogleServicesHelper.fetchYouTubeSubscriptionsDetailed(context)
                    ytItems = vids
                    feedPreview = buildString {
                        append("✓ ").append(msg)
                        if (vids.isNotEmpty()) append(" • Loaded ${vids.size} videos below")
                        else append(" • No videos returned yet")
                        if (errs.isNotEmpty()) {
                            append("\n\nIssues:\n• ")
                            append(errs.joinToString("\n• "))
                        }
                    }
                } else {
                    feedPreview = "✗ $msg"
                }
            }
        }

        val infiniteTransition = rememberInfiniteTransition(label = "ambient")
        val orbScaleState = infiniteTransition.animateFloat(
            initialValue = 0.94f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "orbScale"
        )
        val driftPhaseState = infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(11000, easing = LinearEasing), RepeatMode.Reverse),
            label = "driftPhase"
        )

        val orbColor = when {
            busState.isLiveActive -> FrostedTokens.CyanAccent
            busState.isWakeActive -> FrostedTokens.MintAccent
            busState.isRunning -> FrostedTokens.VioletAccent
            busState.status == OverlayStatus.ERROR -> FrostedTokens.RedAccent
            busState.status == OverlayStatus.WARNING -> FrostedTokens.AmberAccent
            accConnected -> FrostedTokens.GreenAccent
            else -> FrostedTokens.TextMuted
        }

        val statusColor = when (busState.status) {
            OverlayStatus.IDLE -> FrostedTokens.TextMuted
            OverlayStatus.RUNNING -> FrostedTokens.VioletAccent
            OverlayStatus.LIVE -> FrostedTokens.CyanAccent
            OverlayStatus.SUCCESS -> FrostedTokens.GreenAccent
            OverlayStatus.WARNING -> FrostedTokens.AmberAccent
            OverlayStatus.ERROR -> FrostedTokens.RedAccent
        }

        val fieldColors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = expressiveColors.primary.copy(alpha = 0.88f),
            unfocusedBorderColor = Color(0x36FFFFFF),
            focusedTextColor = FrostedTokens.TextHigh,
            unfocusedTextColor = FrostedTokens.TextHigh,
            focusedLabelColor = expressiveColors.primary,
            unfocusedLabelColor = FrostedTokens.TextMuted,
            cursorColor = expressiveColors.primary,
            focusedContainerColor = Color(0x3A060B14),
            unfocusedContainerColor = Color(0x26000000)
        )

        val baseDensity = LocalDensity.current
        val scaledDensity = remember(baseDensity.density, baseDensity.fontScale, uiScale) {
            Density(density = baseDensity.density * uiScale, fontScale = baseDensity.fontScale)
        }

        CompositionLocalProvider(LocalDensity provides scaledDensity) {
        MaterialTheme(colorScheme = MaterialTheme.colorScheme, typography = appTypography) {
        ProvideExpressiveGlass(expressiveColors) {
        ProvideVisualSettings(visualSettings) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(FrostedTokens.PitchBlack)
                .pointerInput(Unit) {
                    // Passive observer: reacts to every touch/drag across the app without blocking scroll/clicks!
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull()
                            if (change != null) {
                                if (change.pressed) {
                                    val prevX = touchRippleState.xPx
                                    val prevY = touchRippleState.yPx
                                    val nx = change.position.x
                                    val ny = change.position.y
                                    if (touchRippleState.active) {
                                        touchRippleState.vxPx = (nx - prevX).coerceIn(-80f, 80f)
                                        touchRippleState.vyPx = (ny - prevY).coerceIn(-80f, 80f)
                                    } else {
                                        touchRippleState.vxPx = 0f
                                        touchRippleState.vyPx = 0f
                                    }
                                    touchRippleState.xPx = nx
                                    touchRippleState.yPx = ny
                                    touchRippleState.active = true
                                    touchRippleState.energy = 1f
                                } else {
                                    touchRippleState.active = false
                                }
                            }
                        }
                    }
                }
        ) {
            AnimatedExpressiveBackground(
                animationType = bgAnimation,
                parallaxEnabled = parallaxEnabled,
                lightweight = lightweightGlass,
                blurMode = glassBlurMode,
                touchState = touchRippleState
            )

            Scaffold(
                containerColor = Color.Transparent,
                topBar = {
                    val activeScroll = when (activeTab) {
                        AppTab.HOME -> homeScroll
                        AppTab.WIDGETS -> widgetsScroll
                        AppTab.SETTINGS -> settingsScroll
                    }
                    Box(modifier = Modifier.fillMaxWidth()) {
                        FloatingBlurredTopBarBackground(
                            scrollOffsetProvider = { activeScroll.value },
                            blurEnabled = topBarBlur,
                            lightweight = lightweightGlass,
                            modifier = Modifier.matchParentSize()
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val activeAnim = busState.isLiveActive || busState.isRunning || busState.isWakeActive
                                MaterialExpressiveLogo(
                                    size = 42.dp,
                                    bgStart = Color(appIconVariant.bgStartHex),
                                    bgEnd = Color(appIconVariant.bgEndHex),
                                    accent = if (activeAnim) orbColor else expressiveColors.primary,
                                    modifier = Modifier.graphicsLayer {
                                        val s = if (activeAnim && !lightweightGlass) orbScaleState.value else 1f
                                        scaleX = s
                                        scaleY = s
                                    }
                                )
                                Column {
                                    Text(
                                        "Galaxy Agent",
                                        color = FrostedTokens.TextHigh,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = when {
                                            busState.isLiveActive -> "Live Voice & Vision"
                                            busState.isWakeActive -> "Listening: \"Hey Galaxy\""
                                            busState.isRunning -> if (unlimitedSteps) "Executing Task (∞ steps)" else "Executing Task (max 60 steps)"
                                            accConnected -> "${llmMode.displayName} • Ready"
                                            else -> "Setup in Settings"
                                        },
                                        color = orbColor,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FrostedPill(
                                    label = "✦",
                                    accent = expressiveColors.primary,
                                    active = activeTab == AppTab.SETTINGS,
                                    onClick = { goToTab(AppTab.SETTINGS) }
                                )
                                FrostedPill(
                                    label = when {
                                        !overlayAllowed -> "Overlay"
                                        busState.isOverlayActive -> "Pill ON"
                                        else -> "Pill"
                                    },
                                    accent = if (busState.isOverlayActive) FrostedTokens.CyanAccent else Color(0x88FFFFFF),
                                    active = busState.isOverlayActive,
                                    onClick = {
                                        ensureNotifPermission()
                                        if (!overlayAllowed) openOverlayPermission()
                                        else if (busState.isOverlayActive) OverlayService.stopAll(context)
                                        else OverlayService.startOverlay(context)
                                    }
                                )
                            }
                        }
                    }
                },
                bottomBar = {
                    SwipeableDockBar(
                        pagerState = pagerState,
                        hasUpdate = availableUpdate != null,
                        lightweight = lightweightGlass,
                        onSelectTab = { goToTab(it) }
                    )
                }
            ) { innerPadding ->
                CompositionLocalProvider(LocalOverscrollConfiguration provides null) {
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        userScrollEnabled = true,
                        key = { tabs[it].ordinal },
                        modifier = Modifier
                            .fillMaxSize()
                            .rubberBandOverscrollHorizontal()
                    ) { page ->
                        val tab = tabs[page]
                        val pageScroll = when (tab) {
                            AppTab.HOME -> homeScroll
                            AppTab.WIDGETS -> widgetsScroll
                            AppTab.SETTINGS -> settingsScroll
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                                .rubberBandOverscrollVertical()
                                .verticalScroll(pageScroll)
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                        if (tab == AppTab.HOME) {
                            // ===== HOME SECTION =====
                            // Compact readiness pills
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FrostedStatusChip(
                                    label = if (accConnected) "Accessibility ON" else if (accEnabledInSettings) "Toggle OFF/ON" else "Accessibility OFF",
                                    color = if (accConnected) FrostedTokens.GreenAccent else if (accEnabledInSettings) FrostedTokens.AmberAccent else FrostedTokens.RedAccent
                                )
                                FrostedStatusChip(if (overlayAllowed) "Overlay ON" else "Overlay OFF", if (overlayAllowed) FrostedTokens.CyanAccent else FrostedTokens.AmberAccent)
                                FrostedStatusChip("${llmMode.displayName}${if (llmMode.supportsVision && useVision) " Vision" else ""}", FrostedTokens.VioletAccent)
                                if (unlimitedSteps) {
                                    FrostedStatusChip("∞ Steps", FrostedTokens.MintAccent)
                                }
                                FrostedStatusChip("v${appUpdater.installedVersionName()}", FrostedTokens.MintAccent)
                            }

                            if (!accConnected && accEnabledInSettings) {
                                Surface(
                                    color = FrostedTokens.AmberAccent.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, FrostedTokens.AmberAccent.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                                        .clickable {
                                            runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                                        }
                                ) {
                                    Text(
                                        text = "Accessibility is enabled in Settings but disconnected. Tap here and turn Galaxy Agent OFF and back ON to reconnect.",
                                        color = FrostedTokens.AmberAccent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                                    )
                                }
                            }

                            // Hero Command Runner
                            FrostedSurfaceCard(
                                accentColor = if (busState.isRunning) FrostedTokens.VioletAccent else FrostedTokens.CyanAccent,
                                lightweight = lightweightGlass,
                                revealIndex = 0
                            ) {
                                OutlinedTextField(
                                    value = commandInput,
                                    onValueChange = { commandInput = it },
                                    label = { Text("Tell Galaxy Agent what to do") },
                                    placeholder = { Text("e.g. play music, download video in VidMate, send WhatsApp...") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                                    maxLines = 4,
                                    enabled = !busState.isRunning,
                                    colors = fieldColors,
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Button(
                                        modifier = Modifier.weight(1f).height(48.dp),
                                        enabled = !busState.isRunning,
                                        shape = RoundedCornerShape(50),
                                        colors = ButtonDefaults.buttonColors(containerColor = expressiveColors.primary, contentColor = Color.Black, disabledContainerColor = expressiveColors.primary.copy(alpha = 0.25f)),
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
                                            modifier = Modifier.height(48.dp),
                                            shape = RoundedCornerShape(18.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = FrostedTokens.RedAccent, contentColor = Color.White),
                                            onClick = { AgentStateBus.requestStop() }
                                        ) { Text("Stop", fontWeight = FontWeight.Bold) }
                                    } else {
                                        FrostedPill("Mic", FrostedTokens.MintAccent) {
                                            ensureNotifPermission()
                                            if (!hasMicPermission()) {
                                                pendingLiveStartAfterMic = false
                                                micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            } else {
                                                OverlayService.triggerVoiceOnce(context)
                                            }
                                        }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    FilterChip(
                                        selected = continuousChat,
                                        onClick = { continuousChat = !continuousChat },
                                        label = { Text(if (continuousChat) "Continuous Chat ON" else "Continuous Chat", fontSize = 11.sp) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = expressiveColors.primary.copy(alpha = 0.25f),
                                            selectedLabelColor = expressiveColors.primary,
                                            labelColor = FrostedTokens.TextMuted
                                        )
                                    )
                                    if (chatHistory.isNotEmpty()) {
                                        TextButton(onClick = { chatHistory = emptyList() }) {
                                            Text("Clear (${chatHistory.size})", color = FrostedTokens.TextMuted, fontSize = 10.5.sp)
                                        }
                                    }
                                }
                                if (continuousChat && chatHistory.isNotEmpty()) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(Color(0x48000000))
                                            .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(14.dp))
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        chatHistory.takeLast(6).forEach { (role, msg) ->
                                            Text(
                                                text = "$role: $msg",
                                                color = if (role == "You") expressiveColors.primary else FrostedTokens.TextHigh,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                }

                                Surface(
                                    color = statusColor.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth().border(1.dp, statusColor.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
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

                            // Voice & Live Assist Card
                            FrostedSurfaceCard(
                                accentColor = if (busState.isLiveActive || busState.isWakeActive) FrostedTokens.MintAccent else FrostedTokens.VioletAccent,
                                lightweight = lightweightGlass,
                                revealIndex = 1
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Live Voice & Screen", color = FrostedTokens.TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                        Text("Continuous mic + spoken answers + live screenshots", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                                    }
                                    Button(
                                        shape = RoundedCornerShape(50),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (busState.isLiveActive) FrostedTokens.RedAccent else FrostedTokens.VioletAccent,
                                            contentColor = Color.White
                                        ),
                                        onClick = {
                                            ensureNotifPermission()
                                            saveSettings(false)
                                            if (busState.isLiveActive) {
                                                OverlayService.stopLiveAssist(context)
                                            } else if (!hasMicPermission()) {
                                                pendingLiveStartAfterMic = true
                                                micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            } else {
                                                OverlayService.startLiveAssist(context)
                                            }
                                        }
                                    ) {
                                        Text(if (busState.isLiveActive) "Stop Live" else "Start Live", fontWeight = FontWeight.Bold)
                                    }
                                }

                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Hey Galaxy Wake Phrase: ${busState.wakeStatus}", color = if (busState.isWakeActive) FrostedTokens.MintAccent else FrostedTokens.TextMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                    FrostedPill(
                                        label = if (busState.isWakeActive) "Wake ON" else "Wake OFF",
                                        accent = FrostedTokens.MintAccent,
                                        active = busState.isWakeActive
                                    ) {
                                        ensureNotifPermission()
                                        if (busState.isWakeActive) OverlayService.stopWakeWord(context)
                                        else if (!hasMicPermission()) {
                                            pendingLiveStartAfterMic = false
                                            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        } else OverlayService.startWakeWord(context)
                                    }
                                }
                            }

                            // Game Mode Card
                            val gameActive = busState.isRunning && busState.message.startsWith("Game")
                            var gameStrategy by remember {
                                mutableStateOf(if (gameUseAi) GameModeStrategy.AI_VISION else GameModeStrategy.TURBO_REFLEX)
                            }
                            FrostedSurfaceCard(
                                accentColor = if (gameActive) FrostedTokens.GreenAccent else FrostedTokens.VioletAccent,
                                lightweight = lightweightGlass,
                                revealIndex = 2
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Game Mode", color = FrostedTokens.TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                        Text("Subway Surfers, 10,000 Offline Games, WaterSort & idle games", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                                    }
                                    Button(
                                        shape = RoundedCornerShape(50),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (gameActive) FrostedTokens.RedAccent else FrostedTokens.GreenAccent,
                                            contentColor = if (gameActive) Color.White else Color.Black
                                        ),
                                        onClick = {
                                            ensureNotifPermission()
                                            saveSettings(false)
                                            if (gameActive) {
                                                OverlayService.stopGameMode(context)
                                                appendLog("Stopping Game Mode...")
                                            } else {
                                                OverlayService.startGameMode(context, gameHint.trim(), gameStrategy.name)
                                                appendLog("Started Game Mode (${gameStrategy.label}, ${gameIntervalMs}ms)")
                                            }
                                        }
                                    ) {
                                        Text(if (gameActive) "Stop Game" else "Start Game", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    GameModeStrategy.values().forEach { strat ->
                                        val stratColor = when (strat) {
                                            GameModeStrategy.TURBO_REFLEX -> FrostedTokens.CyanAccent
                                            GameModeStrategy.PUZZLE_SMART -> FrostedTokens.MintAccent
                                            GameModeStrategy.AI_VISION -> FrostedTokens.VioletAccent
                                        }
                                        FilterChip(
                                            selected = gameStrategy == strat,
                                            onClick = {
                                                gameStrategy = strat
                                                gameUseAi = strat != GameModeStrategy.TURBO_REFLEX
                                                saveSettings(false)
                                            },
                                            label = { Text(strat.label, fontSize = 11.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = stratColor.copy(alpha = 0.25f),
                                                selectedLabelColor = stratColor,
                                                labelColor = FrostedTokens.TextMuted
                                            )
                                        )
                                    }
                                    listOf(350L, 550L, 1000L, 2000L).forEach { ms ->
                                        FilterChip(
                                            selected = gameIntervalMs == ms,
                                            onClick = { gameIntervalMs = ms; saveSettings(false) },
                                            label = { Text("${ms}ms", fontSize = 11.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = FrostedTokens.MintAccent.copy(alpha = 0.25f),
                                                selectedLabelColor = FrostedTokens.MintAccent,
                                                labelColor = FrostedTokens.TextMuted
                                            )
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = gameHint,
                                    onValueChange = { gameHint = it },
                                    label = { Text("Game name / goal (optional for Puzzle & AI Vision)") },
                                    placeholder = { Text("e.g. Water Sort Puzzle, 10,000 Offline Games, Subway Surfers") },
                                    singleLine = true,
                                    colors = fieldColors,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            // Quick Presets Card
                            FrostedSurfaceCard(lightweight = lightweightGlass, revealIndex = 3) {
                                Text("Quick Actions", color = FrostedTokens.TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FrostedPill("Benzene") { commandInput = "draw benzene"; executeCommand("draw benzene") }
                                    FrostedPill("MKBHD Logo") { commandInput = "draw mkbhd logo"; executeCommand("draw mkbhd logo") }
                                    FrostedPill("Galaxy S Series") { commandInput = "draw all samsung s series phones"; executeCommand("draw all samsung s series phones") }
                                    FrostedPill("Pikachu") { commandInput = "draw pikachu"; executeCommand("draw pikachu") }
                                    FrostedPill("Rect 200×100") { commandInput = "draw rectangle 200 by 100"; executeCommand("draw rectangle 200 by 100") }
                                    FrostedPill("Cube 10cm") { commandInput = "draw cube 10 cm"; executeCommand("draw cube 10 cm") }
                                    FrostedPill("Latest News") { commandInput = "tell me the news"; executeCommand("tell me the news") }
                                    FrostedPill("YT Updates") { commandInput = "what's new on youtube"; executeCommand("what's new on youtube") }
                                    FrostedPill("YT Shorts") { commandInput = "latest youtube shorts"; executeCommand("latest youtube shorts") }
                                    FrostedPill("Maps Tokyo") { commandInput = "show Tokyo on the map"; executeCommand("show Tokyo on the map") }
                                    FrostedPill("Reminder") { commandInput = "set reminder buy groceries tomorrow at 9 am" }
                                    FrostedPill("Wispr Flow") {
                                        if (!WakeWordManager.launchWisprFlow(context)) {
                                            val r = appLauncher.openPlayStoreSearch("Wispr Flow")
                                            appendLog(r.message)
                                        } else {
                                            appendLog("Opened Wispr Flow")
                                        }
                                    }
                                    FrostedPill("Stopwatch") { commandInput = "start a stopwatch"; executeCommand("start a stopwatch") }
                                    FrostedPill("10m Timer") { commandInput = "start a 10-minute timer"; executeCommand("start a 10-minute timer") }
                                    FrostedPill("Draw Star") { commandInput = "draw a star"; executeCommand("draw a star") }
                                    FrostedPill("Google Photos") { commandInput = "open Google Photos"; executeCommand("open Google Photos") }
                                    FrostedPill("Finder") { commandInput = "open Finder"; executeCommand("open Finder") }
                                    FrostedPill("Gallery") { commandInput = "open Gallery"; executeCommand("open Gallery") }
                                    FrostedPill("Data ON") { executeCommand("turn on mobile data") }
                                    FrostedPill("Routines") { commandInput = "open modes and routines"; executeCommand("open modes and routines") }
                                    FrostedPill("YouTube") { commandInput = "open YouTube"; executeCommand("open YouTube") }
                                    FrostedPill("Play Music") { commandInput = "play music"; executeCommand("play music") }
                                    FrostedPill("Hotspot ON") { executeCommand("turn on mobile hotspot") }
                                    FrostedPill("Hotspot OFF") { executeCommand("turn off mobile hotspot") }
                                    FrostedPill("Flash") { executeCommand("toggle flashlight") }
                                    FrostedPill("Gallery PDF") {
                                        commandInput = "Open Samsung Gallery, select the top 4 photos using long press or drag, create PDF, and open More menu to Share"
                                    }
                                    FrostedPill("Demo Arrow") {
                                        if (!overlayAllowed) openOverlayPermission()
                                        else {
                                            OverlayService.startOverlay(context)
                                            AgentStateBus.setAnnotations(listOf(ScreenAnnotation(AnnotationKind.ARROW, 220f, 320f, 760f, 470f, "Tap here?", AndroidColor.parseColor("#FFAB40"), true)))
                                        }
                                    }
                                    FrostedPill("Demo Box") {
                                        if (!overlayAllowed) openOverlayPermission()
                                        else {
                                            OverlayService.startOverlay(context)
                                            AgentStateBus.setAnnotations(listOf(ScreenAnnotation(AnnotationKind.BOX, 120f, 360f, 880f, 520f, "Need confirm", AndroidColor.parseColor("#00E5FF"), true)))
                                        }
                                    }
                                    FrostedPill("Clear Marks") { AgentStateBus.clearAnnotations() }
                                    FrostedPill("Lock") { executeQuickAction("lock_screen", "Lock") }
                                    FrostedPill("Home") { executeQuickAction("home", "Home") }
                                    FrostedPill("Back") { executeQuickAction("back", "Back") }
                                    FrostedPill("Notif") { executeQuickAction("notifications", "Notifications") }
                                    FrostedPill("QS") { executeQuickAction("quick_settings", "Quick Settings") }
                                    FrostedPill("Shot") { executeQuickAction("screenshot", "Screenshot") }
                                }
                            }

                            // Chat / Live Feed Thumbnail Results Card (News, YouTube Videos, YouTube Shorts!)
                            if (busState.latestFeedItems.isNotEmpty()) {
                                LaunchedEffect(busState.latestFeedSeq) { homeFeedVisibleCount = 5 }
                                val isYtFeed = busState.latestFeedKind == "videos" || busState.latestFeedKind == "shorts"
                                val feedAccent = if (isYtFeed) FrostedTokens.RedAccent else FrostedTokens.CyanAccent
                                FrostedSurfaceCard(accentColor = feedAccent, lightweight = lightweightGlass, revealIndex = 3) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "${busState.latestFeedTitle} (${busState.latestFeedItems.size})",
                                            color = FrostedTokens.TextHigh,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = { AgentStateBus.clearFeedItems() }) {
                                            Text("Clear", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                                        }
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                        busState.latestFeedItems.take(homeFeedVisibleCount).forEach { item ->
                                            val isRead = !item.isVideo && readNewsUrls.contains(item.url.trim())
                                            FeedItemCard(
                                                item = item,
                                                accent = if (item.isVideo) FrostedTokens.RedAccent else FrostedTokens.CyanAccent,
                                                badgeText = when {
                                                    item.isShort -> "⚡ Short • Morphe"
                                                    item.isVideo -> "▶ Morphe"
                                                    newsTapDetails -> "Details"
                                                    else -> "Open ↗"
                                                },
                                                isRead = isRead,
                                                onToggleRead = if (!item.isVideo) {
                                                    { readNewsUrls = GoogleServicesHelper.setArticleRead(context, item.url, !isRead) }
                                                } else null,
                                                onClick = {
                                                    if (item.isVideo) {
                                                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                        cb.setPrimaryClip(ClipData.newPlainText("YouTube link", item.url))
                                                        val launched = GoogleServicesHelper.openInYouTubeMorphe(context, item.url)
                                                        Toast.makeText(
                                                            context,
                                                            if (launched != null) "Copied link & opening in $launched" else "Copied link (no video app found)",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    } else {
                                                        readNewsUrls = GoogleServicesHelper.setArticleRead(context, item.url, true)
                                                        if (newsTapDetails) {
                                                            selectedNewsItem = item
                                                        } else {
                                                            val opened = GoogleServicesHelper.openUrlInBrowser(context, item.url)
                                                            if (!opened) Toast.makeText(context, "Couldn't open article link", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    }
                                    if (busState.latestFeedItems.size > homeFeedVisibleCount) {
                                        OutlinedButton(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(14.dp),
                                            onClick = { homeFeedVisibleCount += 6 }
                                        ) {
                                            Text(
                                                "Load more (${busState.latestFeedItems.size - homeFeedVisibleCount} left)",
                                                color = feedAccent,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }

                            // Execution Log Card
                            FrostedSurfaceCard(lightweight = lightweightGlass, revealIndex = 3) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Activity Log (${logs.size})", color = FrostedTokens.TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Row {
                                        TextButton(onClick = { if (logs.isNotEmpty()) copyToClipboard("log", logs.joinToString("\n")) }) { Text("Copy", color = FrostedTokens.CyanAccent, fontSize = 12.sp) }
                                        TextButton(onClick = { logs.clear() }) { Text("Clear", color = FrostedTokens.TextMuted, fontSize = 12.sp) }
                                    }
                                }
                                Box(
                                    modifier = Modifier.fillMaxWidth().height(155.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x99000000)).border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(14.dp))
                                ) {
                                    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp), state = listState, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        if (logs.isEmpty()) item { Text("Ready for commands.", color = FrostedTokens.TextMuted, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
                                        else items(logs) { line ->
                                            val c = when {
                                                line.contains("error", true) || line.contains("failed", true) -> FrostedTokens.RedAccent
                                                line.contains("Success:", true) || line.contains("Done:", true) || line.contains("LLM OK", true) -> FrostedTokens.GreenAccent
                                                line.contains("Fallback", true) || line.contains("Note:", true) || line.contains("Ask user:", true) -> FrostedTokens.AmberAccent
                                                else -> Color(0xFFD6DEEB)
                                            }
                                            Text(line, color = c, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp)
                                        }
                                    }
                                }
                            }
                        } else if (tab == AppTab.WIDGETS) {
                            // ===== PIXEL-STYLE CUSTOM WIDGET MAKER =====
                            val currentWidgetConfig = CustomWidgetConfig(
                                title = widgetTitle,
                                subtitle = widgetSubtitle,
                                theme = widgetTheme,
                                selectedIds = widgetSlots,
                                style = widgetStyle,
                                customShortcuts = widgetCustomShortcuts,
                                customAccentHex = widgetCustomAccent,
                                customBgStartHex = widgetCustomBgStart,
                                customBgEndHex = widgetCustomBgEnd
                            )
                            val themeAccent = Color(currentWidgetConfig.effectiveAccent(context))
                            val widgetBgStart = Color(currentWidgetConfig.effectiveBgStart(context))
                            val widgetBgEnd = Color(currentWidgetConfig.effectiveBgEnd(context))
                            val previewShortcuts = currentWidgetConfig.resolvedShortcuts()

                            // Live Widget Preview Card (shows exact selected layout!)
                            FrostedSurfaceCard(accentColor = themeAccent, lightweight = lightweightGlass, revealIndex = 0) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Widget Studio", color = FrostedTokens.TextHigh, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text("${widgetStyle.displayName} • ${widgetStyle.shortHint}", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                                    }
                                    FrostedStatusChip(
                                        if (widgetTheme == WidgetTheme.EXPRESSIVE_SYNC && widgetCustomAccent == null) "Synced" else widgetTheme.displayName,
                                        themeAccent
                                    )
                                }

                                // Style Picker Row (4 distinct Pixel-inspired layouts!)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    WidgetStyle.values().forEach { st ->
                                        FilterChip(
                                            selected = widgetStyle == st,
                                            onClick = {
                                                widgetStyle = st
                                                val updated = currentWidgetConfig.copy(style = st)
                                                WidgetCatalog.save(context, updated)
                                                GalaxyWidgetProvider.updateAllWidgets(context)
                                            },
                                            label = { Text(st.displayName, fontSize = 11.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = themeAccent.copy(alpha = 0.28f),
                                                selectedLabelColor = themeAccent,
                                                labelColor = FrostedTokens.TextMuted
                                            )
                                        )
                                    }
                                }

                                val previewCorner = if (widgetStyle == WidgetStyle.COMPACT_DOCK) 42.dp else 28.dp
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(previewCorner))
                                        .background(Brush.linearGradient(listOf(widgetBgStart, widgetBgEnd)))
                                        .border(
                                            1.2.dp,
                                            Brush.verticalGradient(
                                                listOf(Color(0x99FFFFFF), themeAccent.copy(alpha = 0.72f), themeAccent.copy(alpha = 0.22f))
                                            ),
                                            RoundedCornerShape(previewCorner)
                                        )
                                ) {
                                    Canvas(modifier = Modifier.matchParentSize()) {
                                        drawCircle(
                                            brush = Brush.radialGradient(
                                                colors = listOf(themeAccent.copy(alpha = 0.36f), Color.Transparent),
                                                center = Offset(size.width * 0.14f, size.height * 0.10f),
                                                radius = size.width * 0.54f
                                            ),
                                            radius = size.width * 0.54f,
                                            center = Offset(size.width * 0.14f, size.height * 0.10f)
                                        )
                                        drawCircle(
                                            brush = Brush.radialGradient(
                                                colors = listOf(expressiveColors.secondary.copy(alpha = 0.28f), Color.Transparent),
                                                center = Offset(size.width * 0.88f, size.height * 0.94f),
                                                radius = size.width * 0.50f
                                            ),
                                            radius = size.width * 0.50f,
                                            center = Offset(size.width * 0.88f, size.height * 0.94f)
                                        )
                                        drawRect(
                                            brush = Brush.verticalGradient(
                                                colors = listOf(Color(0x36FFFFFF), Color.Transparent),
                                                startY = 0f,
                                                endY = size.height * 0.46f
                                            )
                                        )
                                    }

                                    when (widgetStyle) {
                                        WidgetStyle.PILL_HUB -> {
                                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text(widgetTitle.ifBlank { "Galaxy Agent" }, color = themeAccent, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        Text(widgetSubtitle.ifBlank { "Expressive Quick Hub" }, color = Color(0xFFD0DCF0), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    }
                                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        Surface(color = Color(0x30FFFFFF), shape = RoundedCornerShape(50)) {
                                                            Text("Mic", color = expressiveColors.tertiary, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                                                        }
                                                        Surface(color = themeAccent.copy(alpha = 0.24f), shape = RoundedCornerShape(50)) {
                                                            Text("Live", color = themeAccent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                                                        }
                                                    }
                                                }
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                                    for (i in 0 until 4) {
                                                        val s = previewShortcuts.getOrNull(i)
                                                        Column(
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .clip(RoundedCornerShape(16.dp))
                                                                .background(Brush.verticalGradient(listOf(Color(0x30FFFFFF), Color(0x16FFFFFF))))
                                                                .border(0.8.dp, Color(0x46FFFFFF), RoundedCornerShape(16.dp))
                                                                .padding(vertical = 7.dp, horizontal = 4.dp),
                                                            horizontalAlignment = Alignment.CenterHorizontally,
                                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                                        ) {
                                                            AppIconBadge(appLauncher, s?.first ?: "—", s?.second ?: "", themeAccent, 28)
                                                            Text(s?.first ?: "—", color = FrostedTokens.TextHigh, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        WidgetStyle.BENTO_GRID -> {
                                            Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Text(widgetTitle.ifBlank { "Galaxy Agent" }, color = themeAccent, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold)
                                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                        Surface(color = Color(0x30FFFFFF), shape = RoundedCornerShape(50)) {
                                                            Text("Mic", color = expressiveColors.tertiary, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                                                        }
                                                        Surface(color = themeAccent.copy(alpha = 0.24f), shape = RoundedCornerShape(50)) {
                                                            Text("Live", color = themeAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                                                        }
                                                    }
                                                }
                                                for (rowIdx in 0..1) {
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                                        for (colIdx in 0..1) {
                                                            val s = previewShortcuts.getOrNull(rowIdx * 2 + colIdx)
                                                            Row(
                                                                modifier = Modifier
                                                                    .weight(1f)
                                                                    .clip(RoundedCornerShape(18.dp))
                                                                    .background(Brush.verticalGradient(listOf(Color(0x30FFFFFF), Color(0x16FFFFFF))))
                                                                    .border(0.8.dp, Color(0x46FFFFFF), RoundedCornerShape(18.dp))
                                                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                            ) {
                                                                AppIconBadge(appLauncher, s?.first ?: "—", s?.second ?: "", themeAccent, 26)
                                                                Text(s?.first ?: "—", color = FrostedTokens.TextHigh, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        WidgetStyle.AT_A_GLANCE -> {
                                            val todayStr = remember { SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date()) }
                                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                Column {
                                                    Text(todayStr, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                                    Text(widgetSubtitle.ifBlank { "Galaxy Agent ready" }, color = Color(0xFFD0DCF0), fontSize = 11.sp)
                                                }
                                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Row(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .clip(RoundedCornerShape(50))
                                                            .background(Color(0x2EFFFFFF))
                                                            .border(0.9.dp, Color(0x4DFFFFFF), RoundedCornerShape(50))
                                                            .padding(horizontal = 12.dp, vertical = 7.dp),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text("Ask Galaxy...", color = Color(0xFFE2ECFF), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                                        Text("LIVE", color = themeAccent, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                                                    }
                                                    for (i in 0 until 4) {
                                                        val s = previewShortcuts.getOrNull(i)
                                                        AppIconBadge(appLauncher, s?.first ?: "—", s?.second ?: "", themeAccent, 28)
                                                    }
                                                }
                                            }
                                        }
                                        WidgetStyle.COMPACT_DOCK -> {
                                            Row(
                                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                                            ) {
                                                for (i in 0 until 4) {
                                                    val s = previewShortcuts.getOrNull(i)
                                                    AppIconBadge(appLauncher, s?.first ?: "—", s?.second ?: "", themeAccent, 34)
                                                }
                                                Spacer(Modifier.weight(1f))
                                                Surface(color = Color(0x30FFFFFF), shape = RoundedCornerShape(50)) {
                                                    Text("Mic", color = expressiveColors.tertiary, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp))
                                                }
                                                Surface(color = themeAccent.copy(alpha = 0.28f), shape = RoundedCornerShape(50)) {
                                                    Text("Live", color = themeAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp))
                                                }
                                            }
                                        }
                                    }
                                }

                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(50),
                                        colors = ButtonDefaults.buttonColors(containerColor = themeAccent, contentColor = Color.Black),
                                        onClick = {
                                            WidgetCatalog.save(context, currentWidgetConfig)
                                            GalaxyWidgetProvider.updateAllWidgets(context)
                                            Toast.makeText(context, "${widgetStyle.displayName} saved & updated!", Toast.LENGTH_SHORT).show()
                                            appendLog("Saved widget (${widgetStyle.displayName}, ${widgetTheme.displayName}, ${previewShortcuts.size} apps)")
                                        }
                                    ) { Text("Apply Style", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                                    FrostedButton("Pin to Home", Modifier.weight(1f)) {
                                        WidgetCatalog.save(context, currentWidgetConfig)
                                        GalaxyWidgetProvider.updateAllWidgets(context)
                                        val pinned = GalaxyWidgetProvider.pinToHomeScreen(context)
                                        Toast.makeText(
                                            context,
                                            if (pinned) "Confirm on your Home screen" else "Long-press Home → Widgets → Galaxy Agent",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                }
                            }

                            // AI Widget Designer Card
                            FrostedSurfaceCard(accentColor = expressiveColors.secondary, lightweight = lightweightGlass, revealIndex = 1) {
                                Text("Ask AI to Design Widget", color = FrostedTokens.TextHigh, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("Describe any vibe, layout, or Google/Samsung/Android apps — AI chooses colors, style & shortcuts.", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                                OutlinedTextField(
                                    value = widgetAiPrompt,
                                    onValueChange = { widgetAiPrompt = it },
                                    label = { Text("Describe your widget") },
                                    placeholder = { Text("e.g. bento lavender study hub with Reminder, YouTube, Clock, Maps") },
                                    maxLines = 3,
                                    enabled = !isDesigningWidget,
                                    colors = fieldColors,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    modifier = Modifier.fillMaxWidth().height(44.dp),
                                    enabled = !isDesigningWidget && widgetAiPrompt.isNotBlank(),
                                    shape = RoundedCornerShape(50),
                                    colors = ButtonDefaults.buttonColors(containerColor = expressiveColors.secondary, contentColor = Color.White),
                                    onClick = {
                                        val promptText = widgetAiPrompt.trim()
                                        saveSettings(false)
                                        isDesigningWidget = true
                                        scope.launch {
                                            try {
                                                val res = llmClient.designWidget(promptText, llmMode)
                                                if (!res.success) {
                                                    val msg = res.error ?: "AI widget design failed"
                                                    appendLog("Error: $msg")
                                                    Toast.makeText(context, msg.take(80), Toast.LENGTH_SHORT).show()
                                                } else {
                                                    val parsed = WidgetCatalog.parseAiWidgetJson(res.content)
                                                    if (parsed == null) {
                                                        appendLog("Error: Could not parse AI widget JSON")
                                                        Toast.makeText(context, "AI returned invalid widget spec", Toast.LENGTH_SHORT).show()
                                                    } else {
                                                        widgetTitle = parsed.title
                                                        widgetSubtitle = parsed.subtitle
                                                        widgetTheme = parsed.theme
                                                        widgetStyle = parsed.style
                                                        widgetSlots = parsed.selectedIds
                                                        widgetCustomShortcuts = parsed.customShortcuts
                                                        widgetCustomAccent = parsed.customAccentHex
                                                        widgetCustomBgStart = parsed.customBgStartHex
                                                        widgetCustomBgEnd = parsed.customBgEndHex
                                                        WidgetCatalog.save(context, parsed)
                                                        GalaxyWidgetProvider.updateAllWidgets(context)
                                                        appendLog("Success: AI designed '${parsed.title}' (${parsed.style.displayName})")
                                                        Toast.makeText(context, "Widget '${parsed.title}' applied!", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            } finally {
                                                isDesigningWidget = false
                                            }
                                        }
                                    }
                                ) {
                                    if (isDesigningWidget) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Designing...", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    } else {
                                        Text("Design with AI", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }
                            }

                            FrostedSurfaceCard(lightweight = lightweightGlass, revealIndex = 2) {
                                Text("Theme & Labels", color = FrostedTokens.TextHigh, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                OutlinedTextField(
                                    value = widgetTitle,
                                    onValueChange = { widgetTitle = it },
                                    label = { Text("Widget Title") },
                                    singleLine = true,
                                    colors = fieldColors,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = widgetSubtitle,
                                    onValueChange = { widgetSubtitle = it },
                                    label = { Text("Widget Subtitle / Greeting") },
                                    singleLine = true,
                                    colors = fieldColors,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    WidgetTheme.values().forEach { th ->
                                        val c = if (th == WidgetTheme.EXPRESSIVE_SYNC) expressiveColors.primary else Color(th.accentHex)
                                        FilterChip(
                                            selected = widgetTheme == th && widgetCustomAccent == null,
                                            onClick = {
                                                widgetTheme = th
                                                widgetCustomAccent = null
                                                widgetCustomBgStart = null
                                                widgetCustomBgEnd = null
                                                val updated = currentWidgetConfig.copy(
                                                    theme = th,
                                                    customAccentHex = null,
                                                    customBgStartHex = null,
                                                    customBgEndHex = null
                                                )
                                                WidgetCatalog.save(context, updated)
                                                GalaxyWidgetProvider.updateAllWidgets(context)
                                            },
                                            label = { Text(th.displayName, fontSize = 11.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = c.copy(alpha = 0.28f),
                                                selectedLabelColor = c,
                                                labelColor = FrostedTokens.TextMuted
                                            )
                                        )
                                    }
                                }
                            }

                            FrostedSurfaceCard(accentColor = expressiveColors.primary, lightweight = lightweightGlass, revealIndex = 3) {
                                Text(
                                    if (widgetCustomShortcuts.isNotEmpty()) "App Shortcuts (AI custom ${widgetCustomShortcuts.size}/4 — tap preset to override)"
                                    else "App Shortcuts (${widgetSlots.size}/4 selected)",
                                    color = FrostedTokens.TextHigh,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                WidgetAppGroup.values().forEach { group ->
                                    Text(group.label, color = FrostedTokens.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        WidgetCatalog.ALL_SHORTCUTS.filter { it.group == group }.forEach { shortcut ->
                                            val selected = widgetCustomShortcuts.isEmpty() && widgetSlots.contains(shortcut.id)
                                            FilterChip(
                                                selected = selected,
                                                onClick = {
                                                    if (widgetCustomShortcuts.isNotEmpty()) {
                                                        widgetCustomShortcuts = emptyList()
                                                    }
                                                    widgetSlots = if (selected) {
                                                        widgetSlots.filterNot { it == shortcut.id }
                                                    } else if (widgetSlots.size < 4) {
                                                        widgetSlots + shortcut.id
                                                    } else {
                                                        Toast.makeText(context, "Max 4 shortcuts — tap one to remove first", Toast.LENGTH_SHORT).show()
                                                        widgetSlots
                                                    }
                                                },
                                                label = { Text(shortcut.label, fontSize = 11.sp) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = themeAccent.copy(alpha = 0.26f),
                                                    selectedLabelColor = themeAccent,
                                                    labelColor = FrostedTokens.TextMuted
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            // ===== SETTINGS SECTION =====
                            val isWideFold = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
                            LaunchedEffect(isWideFold) {
                                if (isWideFold && settingsPage == SettingsPage.HUB) {
                                    settingsPage = SettingsPage.VISUALS
                                }
                            }
                            BackHandler(enabled = !isWideFold && pagerState.currentPage == AppTab.SETTINGS.ordinal && settingsPage != SettingsPage.HUB) {
                                settingsPage = SettingsPage.HUB
                            }
                            // ColorOS Control Center leftward bouncy spring transition (GPU-composited, scaled by animSpeed!).
                            val pageSlideX = remember { androidx.compose.animation.core.Animatable(0f) }
                            val pageAlpha = remember { androidx.compose.animation.core.Animatable(1f) }
                            LaunchedEffect(settingsPage, animSpeed) {
                                val fromLeft = settingsPage == SettingsPage.HUB
                                pageSlideX.snapTo(if (fromLeft) -64f else 92f)
                                pageAlpha.snapTo(0.25f)
                                val stiff = (420f * animSpeed).coerceIn(140f, 1200f)
                                launch {
                                    pageSlideX.animateTo(
                                        0f,
                                        animationSpec = spring(dampingRatio = 0.62f, stiffness = stiff)
                                    )
                                }
                                launch {
                                    pageAlpha.animateTo(
                                        1f,
                                        animationSpec = tween((220f / animSpeed).toInt().coerceIn(80, 520))
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(if (isWideFold) 12.dp else 0.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                if (isWideFold) {
                                    // Unfolded Foldable / Tablet: WhatsApp-Web-style persistent left menu pane!
                                    Box(modifier = Modifier.weight(0.36f)) {
                                        FrostedSurfaceCard(
                                            accentColor = expressiveColors.primary,
                                            lightweight = lightweightGlass,
                                            revealIndex = 0
                                        ) {
                                        Text("Settings", color = FrostedTokens.TextHigh, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                        SettingsPage.values().filter { it != SettingsPage.HUB }.forEach { p ->
                                            val sel = settingsPage == p
                                            Surface(
                                                color = if (sel) expressiveColors.primary.copy(alpha = 0.22f) else Color.Transparent,
                                                shape = RoundedCornerShape(14.dp),
                                                modifier = Modifier.fillMaxWidth().clickable { settingsPage = p }
                                            ) {
                                                Text(
                                                    p.title,
                                                    color = if (sel) expressiveColors.primary else FrostedTokens.TextHigh,
                                                    fontSize = 12.5.sp,
                                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                                )
                                            }
                                        }
                                    }
                                    } // end sidebar Box
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(if (isWideFold) 0.64f else 1f)
                                        .graphicsLayer {
                                            translationX = pageSlideX.value
                                            alpha = pageAlpha.value
                                        },
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                            if (!isWideFold && settingsPage != SettingsPage.HUB) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable { settingsPage = SettingsPage.HUB }
                                        .padding(horizontal = 4.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(expressiveColors.primary.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Canvas(modifier = Modifier.size(16.dp)) {
                                            val w = size.width
                                            val h = size.height
                                            val stroke = 2.2.dp.toPx()
                                            val c = expressiveColors.primary
                                            drawLine(
                                                color = c,
                                                start = Offset(w * 0.85f, h * 0.5f),
                                                end = Offset(w * 0.16f, h * 0.5f),
                                                strokeWidth = stroke,
                                                cap = androidx.compose.ui.graphics.StrokeCap.Round
                                            )
                                            drawLine(
                                                color = c,
                                                start = Offset(w * 0.46f, h * 0.20f),
                                                end = Offset(w * 0.16f, h * 0.5f),
                                                strokeWidth = stroke,
                                                cap = androidx.compose.ui.graphics.StrokeCap.Round
                                            )
                                            drawLine(
                                                color = c,
                                                start = Offset(w * 0.46f, h * 0.80f),
                                                end = Offset(w * 0.16f, h * 0.5f),
                                                strokeWidth = stroke,
                                                cap = androidx.compose.ui.graphics.StrokeCap.Round
                                            )
                                        }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(settingsPage.title, color = FrostedTokens.TextHigh, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text("Back to Settings", color = FrostedTokens.TextMuted, fontSize = 10.sp)
                                    }
                                }
                            }

                            if (settingsPage == SettingsPage.HUB) {
                                val q = settingsQuery.trim().lowercase(Locale.ROOT)
                                fun match(vararg terms: String): Boolean =
                                    q.isEmpty() || terms.any { it.lowercase(Locale.ROOT).contains(q) }

                                // Top Settings Header with Search toggle (Photo 1)
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Settings", color = FrostedTokens.TextHigh, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                                        Text("v${appUpdater.installedVersionName()} • Clean modular menus", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(if (settingsSearchOpen) expressiveColors.primary.copy(alpha = 0.24f) else Color(0x1CFFFFFF))
                                            .border(1.dp, if (settingsSearchOpen) expressiveColors.primary else Color(0x28FFFFFF), CircleShape)
                                            .clickable {
                                                settingsSearchOpen = !settingsSearchOpen
                                                if (!settingsSearchOpen) settingsQuery = ""
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(if (settingsSearchOpen) "✕" else "🔍", fontSize = 14.sp)
                                    }
                                }

                                if (settingsSearchOpen) {
                                    OutlinedTextField(
                                        value = settingsQuery,
                                        onValueChange = { settingsQuery = it },
                                        placeholder = { Text("Search visuals, lock, backup, updates...") },
                                        singleLine = true,
                                        colors = fieldColors,
                                        shape = RoundedCornerShape(18.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                // GENERAL (Photo 1)
                                val showVisuals = match("visuals", "theme", "font", "comic sans", "icon", "pill", "blur", "animation", "snow", "space", "shapes", "ui scale")
                                val showSecurity = match("security", "lock", "pin", "scramble", "password", "pattern", "face", "fingerprint", "biometric", "knox", "forgot")
                                val showVoiceLive = match("voice", "live", "vision", "screenshot", "hindi", "wispr", "unlimited", "steps", "overlay")
                                if (showVisuals || showSecurity || showVoiceLive) {
                                    SettingsSectionHeader("⚙", "General")
                                    FrostedSurfaceCard(accentColor = expressiveColors.primary, lightweight = lightweightGlass, revealIndex = 0) {
                                        if (showVisuals) {
                                            SettingsMenuRow(
                                                glyph = "✦",
                                                title = "Visuals",
                                                subtitle = "${expressivePalette.displayName} • ${bgAnimation.displayName} • Fonts & Icons",
                                                onClick = { settingsPage = SettingsPage.VISUALS }
                                            )
                                        }
                                        if (showVisuals && (showSecurity || showVoiceLive)) {
                                            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                        }
                                        if (showSecurity) {
                                            SettingsMenuRow(
                                                glyph = "🛡",
                                                title = "Security",
                                                subtitle = when {
                                                    appLockMode == AppLockMode.OFF -> "Off — PIN, Password, Pattern & Biometric"
                                                    appLockMode == AppLockMode.PATTERN -> "Pattern ${patternRows}×${patternCols}${if (bioConvenience != BiometricConvenience.NONE) " + ${bioConvenience.displayName}" else ""}"
                                                    else -> "${appLockMode.displayName}${if (bioConvenience != BiometricConvenience.NONE) " + ${bioConvenience.displayName}" else ""}"
                                                },
                                                badge = if (appLockMode != AppLockMode.OFF) "ON" else null,
                                                badgeColor = FrostedTokens.MintAccent,
                                                onClick = { settingsPage = SettingsPage.SECURITY }
                                            )
                                        }
                                        if (showSecurity && showVoiceLive) {
                                            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                        }
                                        if (showVoiceLive) {
                                            SettingsMenuRow(
                                                glyph = "◉",
                                                title = "Voice & Live",
                                                subtitle = "Screenshots, ${if (unlimitedSteps) "Unlimited steps" else "60 steps"}, Hindi & Wispr Flow",
                                                onClick = { settingsPage = SettingsPage.AUTOMATION }
                                            )
                                        }
                                    }
                                }

                                // AUTOMATION & AI
                                val showAi = match("ai", "providers", "gemini", "openai", "claude", "openrouter", "ollama", "local", "model", "api key")
                                val showPerms = match("permissions", "accessibility", "draw over", "battery", "install", "notification", "live chip")
                                val showMemory = match("memory", "tasks", "schedule", "routine", "modes", "samsung", "remember")
                                val showDev = match("developer", "adb", "wireless", "debugging", "power user", "verbose")
                                if (showAi || showPerms || showMemory || showDev) {
                                    SettingsSectionHeader("◈", "Automation & AI")
                                    FrostedSurfaceCard(accentColor = expressiveColors.secondary, lightweight = lightweightGlass, revealIndex = 1) {
                                        if (showAi) {
                                            SettingsMenuRow(
                                                glyph = "✧",
                                                title = "AI Providers",
                                                subtitle = "${llmMode.displayName} • ${currentModel(llmMode)}",
                                                onClick = { settingsPage = SettingsPage.AI_PROVIDERS }
                                            )
                                        }
                                        if (showAi && (showPerms || showMemory || showDev)) {
                                            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                        }
                                        if (showPerms) {
                                            SettingsMenuRow(
                                                glyph = "✓",
                                                title = "Permissions",
                                                subtitle = if (accConnected) "Accessibility connected • Overlay & Battery" else "Accessibility needed — tap to configure",
                                                badge = if (!accConnected) "ACTION" else null,
                                                badgeColor = FrostedTokens.AmberAccent,
                                                onClick = { settingsPage = SettingsPage.PERMISSIONS }
                                            )
                                        }
                                        if (showPerms && (showMemory || showDev)) {
                                            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                        }
                                        if (showMemory) {
                                            SettingsMenuRow(
                                                glyph = "◷",
                                                title = "Memory & Tasks",
                                                subtitle = "${memories.size} memories • ${scheduledTasks.size} scheduled • Modes & Routines",
                                                onClick = { settingsPage = SettingsPage.MEMORY_TASKS }
                                            )
                                        }
                                        if (showMemory && showDev) {
                                            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                        }
                                        if (showDev) {
                                            SettingsMenuRow(
                                                glyph = "</>",
                                                title = "Developer",
                                                subtitle = if (devUnlocked) "Wireless Debugging & verbose diagnostics" else "Locked — warning required to unlock power tools",
                                                badge = if (!devUnlocked) "LOCKED" else "ON",
                                                badgeColor = if (!devUnlocked) FrostedTokens.AmberAccent else FrostedTokens.GreenAccent,
                                                onClick = { settingsPage = SettingsPage.DEVELOPER }
                                            )
                                        }
                                    }
                                }

                                // UPDATES (Photo 2)
                                val showPreRel = match("updates", "pre-release", "prerelease", "beta", "early")
                                val showAutoUpd = match("updates", "automatic", "wifi", "wi-fi", "download")
                                val showTokens = match("updates", "access", "token", "github", "private", "pull request")
                                val showCheckUpd = match("updates", "check", "install", "version", "release")
                                if (showPreRel || showAutoUpd || showTokens || showCheckUpd) {
                                    SettingsSectionHeader("↻", "Updates")
                                    FrostedSurfaceCard(accentColor = if (availableUpdate != null) FrostedTokens.GreenAccent else FrostedTokens.CyanAccent, lightweight = lightweightGlass, revealIndex = 2) {
                                        if (showPreRel) {
                                            SettingsMenuRow(
                                                glyph = "★",
                                                title = "Pre-release updates",
                                                subtitle = "Early access to new Galaxy Agent versions",
                                                trailingSwitch = preReleaseUpdates,
                                                onToggle = {
                                                    preReleaseUpdates = it
                                                    appUpdater.setPrereleaseEnabled(it)
                                                    BackupManager.markDirty(context)
                                                }
                                            )
                                        }
                                        if (showPreRel && (showAutoUpd || showTokens || showCheckUpd)) {
                                            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                        }
                                        if (showAutoUpd) {
                                            SettingsMenuRow(
                                                glyph = "↻",
                                                title = "Automatic updates",
                                                subtitle = when {
                                                    autoUpdate && wifiOnlyUpdates -> "Download on Wi-Fi only"
                                                    autoUpdate -> "Enabled on any network"
                                                    wifiOnlyUpdates -> "Off (Wi-Fi only when enabled)"
                                                    else -> "Off — tap to configure"
                                                },
                                                onClick = { settingsPage = SettingsPage.UPDATES }
                                            )
                                        }
                                        if (showAutoUpd && (showTokens || showCheckUpd)) {
                                            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                        }
                                        if (showTokens) {
                                            SettingsMenuRow(
                                                glyph = "🔑",
                                                title = "Access tokens",
                                                subtitle = "Unlocks pre-release sources & private repositories",
                                                badge = if (githubTokenText.isNotBlank()) "SET" else null,
                                                badgeColor = FrostedTokens.GreenAccent,
                                                onClick = { showTokenDialog = true }
                                            )
                                        }
                                        if (showTokens && showCheckUpd) {
                                            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                        }
                                        if (showCheckUpd) {
                                            SettingsMenuRow(
                                                glyph = "↓",
                                                title = "Check for updates",
                                                subtitle = updateStatus,
                                                badge = availableUpdate?.let { "NEW" },
                                                badgeColor = FrostedTokens.GreenAccent,
                                                onClick = { settingsPage = SettingsPage.UPDATES }
                                            )
                                        }
                                    }
                                }

                                // GOOGLE & FEEDS
                                if (match("google", "microg", "sign in", "news", "discover", "youtube", "subscriptions", "feeds")) {
                                    SettingsSectionHeader("G", "Google & Feeds")
                                    FrostedSurfaceCard(accentColor = expressiveColors.primary, lightweight = lightweightGlass, revealIndex = 3) {
                                        SettingsMenuRow(
                                            glyph = "G",
                                            title = "Google & Feeds",
                                            subtitle = if (googleEmail.isNotBlank()) "$googleEmail • Discover News & YouTube Subs" else "Sign in with Google/microG • News & YouTube RSS",
                                            onClick = { settingsPage = SettingsPage.GOOGLE_FEEDS }
                                        )
                                    }
                                }

                                // BACKUP (Photo 3)
                                if (match("backup", "restore", "export", "import", "json", "auto backup")) {
                                    SettingsSectionHeader("☁", "Backup")
                                    FrostedSurfaceCard(accentColor = FrostedTokens.MintAccent, lightweight = lightweightGlass, revealIndex = 3) {
                                        SettingsMenuRow(
                                            glyph = "⇄",
                                            title = "Backup & Restore",
                                            subtitle = "Last backup: $lastBackupLabel • ${backupFreq.displayName}",
                                            onClick = { settingsPage = SettingsPage.BACKUP }
                                        )
                                    }
                                }
                            } // end HUB

                            if (settingsPage == SettingsPage.VISUALS) {
                            // ===== VISUALS CATEGORY (ALL visual customization in one place!) =====
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Visuals", color = expressiveColors.primary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text("Theme • Icons • Effects", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                            }

                            // 1) App Theme + Live Card Colors Preview (matches reference Appearance screen!)
                            FrostedSurfaceCard(accentColor = expressiveColors.primary, lightweight = lightweightGlass, revealIndex = 0) {
                                Text("App Theme", color = FrostedTokens.TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text("Same expressive themes as Widgets — updates both app and synced widgets.", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ExpressivePalette.values().forEach { pal ->
                                        FilterChip(
                                            selected = expressivePalette == pal,
                                            onClick = {
                                                expressivePalette = pal
                                                saveSettings(false)
                                                GalaxyWidgetProvider.updateAllWidgets(context)
                                                appendLog("App theme set to ${pal.displayName}")
                                            },
                                            label = { Text(pal.displayName, fontSize = 11.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = expressiveColors.primary.copy(alpha = 0.28f),
                                                selectedLabelColor = expressiveColors.primary,
                                                labelColor = FrostedTokens.TextMuted
                                            )
                                        )
                                    }
                                }

                                Text("Card Colors", color = FrostedTokens.TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                // Live preview card showing exact active theme, card style & Material Expressive logo!
                                val previewBrush = when (cardStyle) {
                                    CardStyleMode.GRADIENT -> Brush.horizontalGradient(listOf(gradientPreset.startColor, gradientPreset.midColor, gradientPreset.endColor))
                                    CardStyleMode.ACCENT -> Brush.horizontalGradient(listOf(expressiveColors.primary.copy(alpha = 0.34f), expressiveColors.surfaceBody))
                                    CardStyleMode.SOLID -> Brush.verticalGradient(listOf(Color(0xE6101622), Color(0xEE0B1019)))
                                    CardStyleMode.DEFAULT -> Brush.verticalGradient(listOf(expressiveColors.surfaceTop, expressiveColors.surfaceBody, expressiveColors.surfaceBottom))
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(previewBrush)
                                        .then(if (showOutlines) Modifier.border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(22.dp)) else Modifier)
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        MaterialExpressiveLogo(
                                            size = 42.dp,
                                            bgStart = Color(appIconVariant.bgStartHex),
                                            bgEnd = Color(appIconVariant.bgEndHex),
                                            accent = expressiveColors.primary
                                        )
                                        Column {
                                            Text("Galaxy Agent", color = FrostedTokens.TextHigh, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                            Text("${expressivePalette.displayName} • ${cardStyle.displayName}", color = FrostedTokens.TextHigh.copy(alpha = 0.78f), fontSize = 11.sp)
                                        }
                                    }
                                    Box(
                                        modifier = Modifier.size(34.dp).clip(CircleShape).background(Color.White),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("✦", color = Color(0xFF0A1020), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                    }
                                }

                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    CardStyleMode.values().forEach { style ->
                                        val selected = cardStyle == style
                                        Surface(
                                            color = if (selected) expressiveColors.primary.copy(alpha = 0.28f) else Color(0x1EFFFFFF),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .border(
                                                    1.dp,
                                                    if (selected) expressiveColors.primary else Color(0x28FFFFFF),
                                                    RoundedCornerShape(14.dp)
                                                )
                                                .clickable { cardStyle = style; saveSettings(false) }
                                        ) {
                                            Box(Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = style.displayName,
                                                    color = if (selected) expressiveColors.primary else FrostedTokens.TextMuted,
                                                    fontSize = 11.sp,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }

                                if (cardStyle == CardStyleMode.GRADIENT) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        GradientPreset.values().forEach { gp ->
                                            val sel = gradientPreset == gp
                                            Box(
                                                modifier = Modifier
                                                    .height(34.dp)
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Brush.horizontalGradient(listOf(gp.startColor, gp.midColor, gp.endColor)))
                                                    .border(
                                                        width = if (sel) 2.dp else 1.dp,
                                                        color = if (sel) Color.White else Color(0x44FFFFFF),
                                                        shape = RoundedCornerShape(50)
                                                    )
                                                    .clickable { gradientPreset = gp; saveSettings(false) }
                                                    .padding(horizontal = 12.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(gp.displayName, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                                }
                            }

                            // 2) App Icon & Floating Pill Icon Selection
                            FrostedSurfaceCard(accentColor = expressiveColors.secondary, lightweight = lightweightGlass, revealIndex = 0) {
                                Text("App Icon & Pill Logo", color = FrostedTokens.TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text("Pick a Material Expressive home-screen launcher icon and floating pill emblem.", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    AppIconVariant.values().forEach { variant ->
                                        val selected = appIconVariant == variant
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(if (selected) expressiveColors.primary.copy(alpha = 0.20f) else Color(0x16FFFFFF))
                                                .border(
                                                    width = if (selected) 1.5.dp else 1.dp,
                                                    color = if (selected) expressiveColors.primary else Color(0x28FFFFFF),
                                                    shape = RoundedCornerShape(16.dp)
                                                )
                                                .clickable {
                                                    appIconVariant = variant
                                                    AppIconManager.applyAppIcon(context, variant)
                                                    Toast.makeText(context, "Launcher icon set to ${variant.displayName} (may take a moment)", Toast.LENGTH_SHORT).show()
                                                    appendLog("App icon switched to ${variant.displayName}")
                                                }
                                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                        ) {
                                            MaterialExpressiveLogo(
                                                size = 44.dp,
                                                bgStart = Color(variant.bgStartHex),
                                                bgEnd = Color(variant.bgEndHex),
                                                accent = Color(variant.accentHex)
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                variant.displayName,
                                                color = if (selected) expressiveColors.primary else FrostedTokens.TextMuted,
                                                fontSize = 10.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                            )
                                        }
                                    }
                                }

                                Text("Floating Pill Icon", color = FrostedTokens.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    PillIconStyle.values().forEach { style ->
                                        FilterChip(
                                            selected = pillIconStyle == style,
                                            onClick = {
                                                pillIconStyle = style
                                                AppIconManager.savePillIcon(context, style)
                                                OverlayService.refreshPillIcon(context)
                                                appendLog("Floating pill icon set to ${style.displayName}")
                                            },
                                            label = { Text("${style.glyph} ${style.displayName}", fontSize = 11.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = expressiveColors.tertiary.copy(alpha = 0.28f),
                                                selectedLabelColor = expressiveColors.tertiary,
                                                labelColor = FrostedTokens.TextMuted
                                            )
                                        )
                                    }
                                }
                            }

                            // 3) Effects & Background Animation (matches Morphe Appearance & Background Animation screens!)
                            FrostedSurfaceCard(accentColor = expressiveColors.tertiary, lightweight = lightweightGlass, revealIndex = 0) {
                                Text("Effects", color = FrostedTokens.TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                SettingSwitchRow("Outlines", "Draws a thin edge around cards, panels and buttons", showOutlines) {
                                    showOutlines = it; saveSettings(false)
                                }
                                SettingSwitchRow("Blur", "Blurs content scrolling under the top app bar and panels", topBarBlur) {
                                    topBarBlur = it; saveSettings(false)
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Backdrop Glow:", color = FrostedTokens.TextMuted, fontSize = 12.sp)
                                    GlassBlurMode.values().forEach { bm ->
                                        FilterChip(
                                            selected = glassBlurMode == bm,
                                            onClick = {
                                                glassBlurMode = bm
                                                if (bm != GlassBlurMode.OFF && lightweightGlass) lightweightGlass = false
                                                saveSettings(false)
                                                appendLog("Backdrop glow set to ${bm.displayName}")
                                            },
                                            label = { Text(bm.displayName, fontSize = 11.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = expressiveColors.tertiary.copy(alpha = 0.26f),
                                                selectedLabelColor = expressiveColors.tertiary,
                                                labelColor = FrostedTokens.TextMuted
                                            )
                                        )
                                    }
                                }
                                SettingSwitchRow("Lightweight Visual Mode", if (recommendedLightweight) "Recommended on this device" else "Maximum FPS & battery saver", lightweightGlass) {
                                    lightweightGlass = it; saveSettings(false)
                                }

                                Spacer(Modifier.height(2.dp))
                                Text("Background Animation", color = FrostedTokens.TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text("Physics-driven animations that react to touch & device tilt (no loop breaks).", color = FrostedTokens.TextMuted, fontSize = 10.sp)
                                // 3-column grid of all 11 animated backgrounds
                                val animRows = remember { BgAnimationType.values().toList().chunked(3) }
                                animRows.forEach { rowItems ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        rowItems.forEach { anim ->
                                            val sel = bgAnimation == anim
                                            Surface(
                                                color = if (sel) expressiveColors.primary.copy(alpha = 0.26f) else Color(0x1CFFFFFF),
                                                shape = RoundedCornerShape(16.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .border(
                                                        width = if (sel) 1.5.dp else 1.dp,
                                                        color = if (sel) expressiveColors.primary else Color(0x22FFFFFF),
                                                        shape = RoundedCornerShape(16.dp)
                                                    )
                                                    .clickable {
                                                        bgAnimation = anim
                                                        if (lightweightGlass && anim != BgAnimationType.NONE) lightweightGlass = false
                                                        saveSettings(false)
                                                        appendLog("Background animation set to ${anim.displayName}")
                                                    }
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                                ) {
                                                    Text(anim.glyph, color = if (sel) expressiveColors.primary else FrostedTokens.TextHigh, fontSize = 16.sp)
                                                    Text(anim.displayName, color = if (sel) expressiveColors.primary else FrostedTokens.TextMuted, fontSize = 10.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                                                }
                                            }
                                        }
                                        repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                                SettingSwitchRow("Parallax & tilt physics", "Smooth background shifting & gravity when tilting", parallaxEnabled) {
                                    parallaxEnabled = it; saveSettings(false)
                                }
                            }

                            // 4) Fonts (Comic Sans & ZIP Import), UI Scale & Restore Defaults
                            FrostedSurfaceCard(accentColor = expressiveColors.primary, lightweight = lightweightGlass, revealIndex = 0) {
                                Text("Fonts & UI Scale", color = FrostedTokens.TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    AppFontChoice.values().forEach { font ->
                                        FilterChip(
                                            selected = appFontChoice == font,
                                            onClick = {
                                                appFontChoice = font
                                                FontManager.saveFontSelection(context, font, customFontPath)
                                                saveSettings(false)
                                                appendLog("Font set to ${font.displayName}")
                                            },
                                            label = { Text(font.displayName, fontSize = 11.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = expressiveColors.primary.copy(alpha = 0.28f),
                                                selectedLabelColor = expressiveColors.primary,
                                                labelColor = FrostedTokens.TextMuted
                                            )
                                        )
                                    }
                                }
                                OutlinedButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    onClick = {
                                        fontImportLauncher.launch(arrayOf("application/zip", "font/ttf", "font/otf", "application/x-font-ttf", "application/octet-stream", "*/*"))
                                    }
                                ) {
                                    Text("Import Font Pack (.zip / .ttf / .otf)", color = expressiveColors.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                                if (importedFonts.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        importedFonts.forEach { file ->
                                            val active = appFontChoice == AppFontChoice.CUSTOM && customFontPath == file.absolutePath
                                            FilterChip(
                                                selected = active,
                                                onClick = {
                                                    appFontChoice = AppFontChoice.CUSTOM
                                                    customFontPath = file.absolutePath
                                                    FontManager.saveFontSelection(context, AppFontChoice.CUSTOM, file.absolutePath)
                                                    saveSettings(false)
                                                },
                                                label = { Text(file.nameWithoutExtension.take(18), fontSize = 10.sp) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = expressiveColors.tertiary.copy(alpha = 0.28f),
                                                    selectedLabelColor = expressiveColors.tertiary,
                                                    labelColor = FrostedTokens.TextMuted
                                                )
                                            )
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("UI Scale", color = FrostedTokens.TextHigh, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    Text("${String.format(Locale.US, "%.2f", uiScale)}×", color = expressiveColors.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                                Slider(
                                    value = uiScale,
                                    onValueChange = { uiScale = it.coerceIn(0.82f, 1.24f) },
                                    onValueChangeFinished = { FontManager.saveUiScale(context, uiScale) },
                                    valueRange = 0.82f..1.24f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = expressiveColors.primary,
                                        activeTrackColor = expressiveColors.primary
                                    )
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("Small" to 0.88f, "Normal" to 1.0f, "Large" to 1.12f, "XL" to 1.20f).forEach { (lbl, valScale) ->
                                        FilterChip(
                                            selected = kotlin.math.abs(uiScale - valScale) < 0.03f,
                                            onClick = { uiScale = valScale; FontManager.saveUiScale(context, valScale) },
                                            label = { Text(lbl, fontSize = 10.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = expressiveColors.primary.copy(alpha = 0.26f),
                                                selectedLabelColor = expressiveColors.primary,
                                                labelColor = FrostedTokens.TextMuted
                                            )
                                        )
                                    }
                                }
                                OutlinedButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    onClick = {
                                        expressivePalette = ExpressivePalette.DYNAMIC
                                        cardStyle = CardStyleMode.DEFAULT
                                        gradientPreset = GradientPreset.OCEAN_TEAL
                                        showOutlines = true
                                        topBarBlur = true
                                        glassBlurMode = GlassBlurMode.SOFT
                                        lightweightGlass = recommendedLightweight
                                        bgAnimation = BgAnimationType.SHAPES
                                        parallaxEnabled = true
                                        appFontChoice = AppFontChoice.SYSTEM
                                        customFontPath = ""
                                        uiScale = 1.0f
                                        pillIconStyle = PillIconStyle.EXPRESSIVE_LOGO
                                        appIconVariant = AppIconVariant.EXPRESSIVE
                                        FontManager.saveFontSelection(context, AppFontChoice.SYSTEM, "")
                                        FontManager.saveUiScale(context, 1.0f)
                                        AppIconManager.savePillIcon(context, PillIconStyle.EXPRESSIVE_LOGO)
                                        AppIconManager.applyAppIcon(context, AppIconVariant.EXPRESSIVE)
                                        OverlayService.refreshPillIcon(context)
                                        saveSettings(false)
                                        GalaxyWidgetProvider.updateAllWidgets(context)
                                        Toast.makeText(context, "Visuals restored to defaults", Toast.LENGTH_SHORT).show()
                                        appendLog("Restored all visual defaults")
                                    }
                                ) {
                                    Text("Restore Visual Defaults", color = FrostedTokens.AmberAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }

                            // 5) Image Overlay, Mini Window, Wi-Fi/Mobile Resolution (240p-8K) & Animation Speed
                            FrostedSurfaceCard(accentColor = FrostedTokens.CyanAccent, lightweight = lightweightGlass, revealIndex = 1) {
                                Text("Image Overlay & Resolution", color = FrostedTokens.TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text("Images open crisp & opaque (zero muddy transparency) in a corner mini window. Tap to expand; tap outside to shrink back.", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                                SettingSwitchRow("Start in mini corner window", "Tap mini preview to expand smoothly into main view", imgStartMini) {
                                    imgStartMini = it; ImageOverlayPrefs.setStartMini(context, it)
                                }
                                SettingSwitchRow("Transparent image background", "Off by default so photos stay vivid & razor-sharp", imgTransparent) {
                                    imgTransparent = it; ImageOverlayPrefs.setTransparentBg(context, it)
                                    OverlayService.refreshPillIcon(context)
                                }
                                Text("Corner Position", color = FrostedTokens.TextHigh, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    MiniCorner.values().forEach { c ->
                                        FilterChip(
                                            selected = imgCorner == c,
                                            onClick = { imgCorner = c; ImageOverlayPrefs.setCorner(context, c) },
                                            label = { Text(c.displayName, fontSize = 11.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = expressiveColors.primary.copy(alpha = 0.25f),
                                                selectedLabelColor = expressiveColors.primary,
                                                labelColor = FrostedTokens.TextMuted
                                            )
                                        )
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Mini Size", color = FrostedTokens.TextMuted, fontSize = 11.sp, modifier = Modifier.width(62.dp))
                                    Slider(
                                        value = imgMiniDp.toFloat(),
                                        onValueChange = { imgMiniDp = Math.round(it).coerceIn(88, 220) },
                                        onValueChangeFinished = { ImageOverlayPrefs.setMiniSizeDp(context, imgMiniDp) },
                                        valueRange = 88f..220f,
                                        modifier = Modifier.weight(1f),
                                        colors = SliderDefaults.colors(thumbColor = expressiveColors.primary, activeTrackColor = expressiveColors.primary)
                                    )
                                    Text("${imgMiniDp}dp", color = expressiveColors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                                Text("Wi-Fi Image Resolution: ${wifiImgRes.label}", color = FrostedTokens.TextHigh, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ImageResolution.values().forEach { r ->
                                        FilterChip(
                                            selected = wifiImgRes == r,
                                            onClick = { wifiImgRes = r; ImageFinderHelper.setWifiResolution(context, r) },
                                            label = { Text(r.label, fontSize = 10.5.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = FrostedTokens.GreenAccent.copy(alpha = 0.24f),
                                                selectedLabelColor = FrostedTokens.GreenAccent,
                                                labelColor = FrostedTokens.TextMuted
                                            )
                                        )
                                    }
                                }
                                Text("Mobile Data Image Resolution: ${mobileImgRes.label}", color = FrostedTokens.TextHigh, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ImageResolution.values().forEach { r ->
                                        FilterChip(
                                            selected = mobileImgRes == r,
                                            onClick = { mobileImgRes = r; ImageFinderHelper.setMobileResolution(context, r) },
                                            label = { Text(r.label, fontSize = 10.5.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = FrostedTokens.AmberAccent.copy(alpha = 0.24f),
                                                selectedLabelColor = FrostedTokens.AmberAccent,
                                                labelColor = FrostedTokens.TextMuted
                                            )
                                        )
                                    }
                                }
                                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Anim Speed", color = FrostedTokens.TextMuted, fontSize = 11.sp, modifier = Modifier.width(68.dp))
                                    Slider(
                                        value = animSpeed,
                                        onValueChange = { animSpeed = (Math.round(it * 10f) / 10f).coerceIn(0.4f, 2.5f) },
                                        onValueChangeFinished = { ImageOverlayPrefs.setAnimSpeed(context, animSpeed) },
                                        valueRange = 0.4f..2.5f,
                                        modifier = Modifier.weight(1f),
                                        colors = SliderDefaults.colors(thumbColor = expressiveColors.primary, activeTrackColor = expressiveColors.primary)
                                    )
                                    Text("${String.format(Locale.US, "%.1f", animSpeed)}×", color = expressiveColors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                                Text("Controls expand-from-pill, image expand/collapse, and bouncy menu transition speeds.", color = FrostedTokens.TextMuted, fontSize = 10.sp)
                                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FrostedButton("Import Custom Icon", Modifier.weight(1f)) {
                                        customIconLauncher.launch(arrayOf("image/*"))
                                    }
                                    if (hasCustomIcon) {
                                        OutlinedButton(shape = RoundedCornerShape(14.dp), onClick = {
                                            AppIconManager.clearCustomIcon(context)
                                            hasCustomIcon = false
                                            OverlayService.refreshPillIcon(context)
                                            Toast.makeText(context, "Custom icon removed", Toast.LENGTH_SHORT).show()
                                        }) { Text("Reset Icon", color = FrostedTokens.AmberAccent, fontSize = 11.sp) }
                                    }
                                }
                            }

                            } // end VISUALS

                            if (settingsPage == SettingsPage.SECURITY) {
                            // 5) Security & App Lock (Primary Credential + Biometric Convenience + Knox/Keystore + 2x2..7x7 Pattern + Scramble PIN!)
                            val knoxBadge = remember(appLockMode) { AppLockManager.protectionBadge(context) }
                            val hasRecovery = remember(appLockMode) { AppLockManager.hasRecovery(context) }
                            val secQ = remember(appLockMode) { AppLockManager.getSecurityQuestion(context) }
                            val hasFaceHw = remember { AppLockManager.hasFaceHardware(context) }

                            FrostedSurfaceCard(accentColor = FrostedTokens.MintAccent, lightweight = lightweightGlass, revealIndex = 0) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Security & App Lock", color = FrostedTokens.TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Surface(
                                        color = FrostedTokens.MintAccent.copy(alpha = 0.18f),
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier.border(0.8.dp, FrostedTokens.MintAccent.copy(alpha = 0.55f), RoundedCornerShape(50))
                                    ) {
                                        Text(
                                            knoxBadge,
                                            color = FrostedTokens.MintAccent,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                Text(
                                    "Your PIN, Password, or Pattern is always the encrypted primary lock. Biometric is an optional fast convenience layer on top.",
                                    color = FrostedTokens.TextMuted,
                                    fontSize = 11.sp
                                )

                                // Primary Credential Grid
                                Text("Primary Lock Credential", color = FrostedTokens.TextHigh, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                val lockRows = remember { AppLockMode.values().toList().chunked(2) }
                                lockRows.forEach { pair ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        pair.forEach { mode ->
                                            val sel = appLockMode == mode
                                            Surface(
                                                color = if (sel) FrostedTokens.MintAccent.copy(alpha = 0.24f) else Color(0x1CFFFFFF),
                                                shape = RoundedCornerShape(14.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .border(
                                                        width = if (sel) 1.5.dp else 1.dp,
                                                        color = if (sel) FrostedTokens.MintAccent else Color(0x28FFFFFF),
                                                        shape = RoundedCornerShape(14.dp)
                                                    )
                                                    .clickable {
                                                        when (mode) {
                                                            AppLockMode.OFF -> {
                                                                appLockMode = AppLockMode.OFF
                                                                AppLockManager.setMode(context, AppLockMode.OFF)
                                                                appUnlocked.value = true
                                                                Toast.makeText(context, "App Lock turned off", Toast.LENGTH_SHORT).show()
                                                            }
                                                            AppLockMode.PIN, AppLockMode.PASSWORD, AppLockMode.PATTERN -> {
                                                                pendingLockSetupMode = mode
                                                            }
                                                        }
                                                    }
                                            ) {
                                                Column(Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
                                                    Text(mode.displayName, color = if (sel) FrostedTokens.MintAccent else FrostedTokens.TextHigh, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                    Text(mode.subtitle, color = FrostedTokens.TextMuted, fontSize = 9.sp, maxLines = 2)
                                                }
                                            }
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }

                                if (appLockMode != AppLockMode.OFF) {
                                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))

                                    // Biometric Convenience Layer
                                    Text("Biometric Convenience", color = FrostedTokens.TextHigh, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    val bioRows = remember { BiometricConvenience.values().toList().chunked(2) }
                                    bioRows.forEach { pair ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            pair.forEach { bio ->
                                                val sel = bioConvenience == bio
                                                Surface(
                                                    color = if (sel) expressiveColors.primary.copy(alpha = 0.24f) else Color(0x1CFFFFFF),
                                                    shape = RoundedCornerShape(14.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .border(
                                                            width = if (sel) 1.5.dp else 1.dp,
                                                            color = if (sel) expressiveColors.primary else Color(0x28FFFFFF),
                                                            shape = RoundedCornerShape(14.dp)
                                                        )
                                                        .clickable {
                                                            if (bio == BiometricConvenience.NONE || AppLockManager.canUseBiometric(context, bio)) {
                                                                bioConvenience = bio
                                                                AppLockManager.setBioConvenience(context, bio)
                                                                Toast.makeText(context, "Biometric: ${bio.displayName}", Toast.LENGTH_SHORT).show()
                                                            } else {
                                                                Toast.makeText(context, "${bio.displayName} is not enrolled in Android Settings", Toast.LENGTH_LONG).show()
                                                            }
                                                        }
                                                ) {
                                                    Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                                        Text(bio.displayName, color = if (sel) expressiveColors.primary else FrostedTokens.TextHigh, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                        Text(bio.subtitle, color = FrostedTokens.TextMuted, fontSize = 9.sp, maxLines = 2)
                                                    }
                                                }
                                            }
                                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                    if (bioConvenience == BiometricConvenience.FACE_ONLY) {
                                        Text(
                                            if (hasFaceHw) "Face unlock preferred. Android's system prompt governs whether fallback biometrics are shown."
                                            else "Note: Face hardware flag not reported by device; Galaxy Agent uses Class-2 biometric prompt where Face unlock is supported.",
                                            color = FrostedTokens.AmberAccent,
                                            fontSize = 10.sp
                                        )
                                    }

                                    // PIN Digit Scrambler
                                    if (appLockMode == AppLockMode.PIN) {
                                        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                        SettingSwitchRow(
                                            "Scramble PIN digits",
                                            "Randomly shuffles keypad numbers 0–9 every time to prevent shoulder surfing",
                                            scramblePin
                                        ) {
                                            scramblePin = it
                                            AppLockManager.setScramblePin(context, it)
                                        }
                                    }

                                    // Pattern Grid Size (2x2 up to 7x7, rectangular e.g. 3x5!)
                                    if (appLockMode == AppLockMode.PATTERN) {
                                        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                        Text("Pattern Grid Size: ${patternRows}×${patternCols}", color = FrostedTokens.TextHigh, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            listOf(2 to 2, 3 to 3, 3 to 5, 4 to 4, 5 to 5, 7 to 7).forEach { (r, c) ->
                                                val sel = patternRows == r && patternCols == c
                                                FilterChip(
                                                    selected = sel,
                                                    onClick = {
                                                        patternRows = r
                                                        patternCols = c
                                                        AppLockManager.setPatternGrid(context, r, c)
                                                        Toast.makeText(context, "Grid set to ${r}×${c}. Tap Change Pattern to save a matching pattern.", Toast.LENGTH_SHORT).show()
                                                    },
                                                    label = { Text("${r}×${c}", fontSize = 11.sp) },
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = FrostedTokens.MintAccent.copy(alpha = 0.24f),
                                                        selectedLabelColor = FrostedTokens.MintAccent,
                                                        labelColor = FrostedTokens.TextMuted
                                                    )
                                                )
                                            }
                                        }
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Text("Rows: $patternRows", color = FrostedTokens.TextMuted, fontSize = 11.sp, modifier = Modifier.width(60.dp))
                                            Slider(
                                                value = patternRows.toFloat(),
                                                onValueChange = {
                                                    patternRows = Math.round(it).coerceIn(2, 7)
                                                },
                                                onValueChangeFinished = {
                                                    AppLockManager.setPatternGrid(context, patternRows, patternCols)
                                                },
                                                valueRange = 2f..7f,
                                                steps = 4,
                                                colors = SliderDefaults.colors(thumbColor = FrostedTokens.MintAccent, activeTrackColor = FrostedTokens.MintAccent),
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Text("Cols: $patternCols", color = FrostedTokens.TextMuted, fontSize = 11.sp, modifier = Modifier.width(60.dp))
                                            Slider(
                                                value = patternCols.toFloat(),
                                                onValueChange = {
                                                    patternCols = Math.round(it).coerceIn(2, 7)
                                                },
                                                onValueChangeFinished = {
                                                    AppLockManager.setPatternGrid(context, patternRows, patternCols)
                                                },
                                                valueRange = 2f..7f,
                                                steps = 4,
                                                colors = SliderDefaults.colors(thumbColor = FrostedTokens.MintAccent, activeTrackColor = FrostedTokens.MintAccent),
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Text("Changing grid size requires re-recording your pattern with \"Change Pattern\".", color = FrostedTokens.TextMuted, fontSize = 10.sp)
                                    }

                                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                    SettingSwitchRow("Lock when returning from background", "Re-prompts whenever you switch back to Galaxy Agent", lockOnBg) {
                                        lockOnBg = it
                                        AppLockManager.setLockOnBackground(context, it)
                                    }
                                    Text(
                                        if (hasRecovery) "✓ Forgot-password recovery active${if (secQ.isNotBlank()) " (Question + 8-char recovery code)" else " (8-char recovery code)"}"
                                        else "No recovery question set — tap Change ${appLockMode.displayName} to add Forgot Password recovery.",
                                        color = if (hasRecovery) FrostedTokens.GreenAccent else FrostedTokens.AmberAccent,
                                        fontSize = 10.5.sp
                                    )
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp), onClick = { pendingLockSetupMode = appLockMode }) {
                                            Text("Change ${appLockMode.displayName}", color = FrostedTokens.MintAccent, fontSize = 11.sp)
                                        }
                                        Button(
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(14.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = FrostedTokens.MintAccent, contentColor = Color.Black),
                                            onClick = { appUnlocked.value = false }
                                        ) { Text("Lock Now", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                    }
                                }
                            }
                            } // end SECURITY

                            if (settingsPage == SettingsPage.DEVELOPER) {
                            // 6) Power-User Developer Options (Locked behind Warning Dialog!)
                            FrostedSurfaceCard(
                                accentColor = if (devUnlocked) FrostedTokens.AmberAccent else FrostedTokens.TextMuted,
                                lightweight = lightweightGlass,
                                revealIndex = 0
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Developer Options", color = if (devUnlocked) FrostedTokens.AmberAccent else FrostedTokens.TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                        Text(
                                            if (devUnlocked) "Unlocked — Wireless Debugging & power-user agent tools" else "Locked — tap Unlock to view warning & enable power tools",
                                            color = FrostedTokens.TextMuted,
                                            fontSize = 11.sp
                                        )
                                    }
                                    FrostedPill(
                                        label = if (devUnlocked) "Lock" else "Unlock",
                                        accent = FrostedTokens.AmberAccent,
                                        active = devUnlocked
                                    ) {
                                        if (devUnlocked) {
                                            devUnlocked = false
                                            DeveloperOptionsManager.setUnlocked(context, false)
                                            Toast.makeText(context, "Developer Options locked", Toast.LENGTH_SHORT).show()
                                        } else {
                                            showDevWarning = true
                                        }
                                    }
                                }
                                if (devUnlocked) {
                                    val wifiAdbOn = remember(resumeTick) { DeveloperOptionsManager.isWirelessDebuggingOn(context) }
                                    val usbAdbOn = remember(resumeTick) { DeveloperOptionsManager.isUsbDebuggingOn(context) }
                                    val shizukuInstalled = remember(resumeTick) { DeveloperOptionsManager.isShizukuInstalled(context) }
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FrostedStatusChip(if (wifiAdbOn) "Wireless ADB ON" else "Wireless ADB OFF", if (wifiAdbOn) FrostedTokens.GreenAccent else FrostedTokens.AmberAccent)
                                        FrostedStatusChip(if (usbAdbOn) "USB ADB ON" else "USB ADB OFF", if (usbAdbOn) FrostedTokens.GreenAccent else FrostedTokens.TextMuted)
                                        FrostedStatusChip(if (shizukuInstalled) "Shizuku Ready" else "Shizuku Missing", if (shizukuInstalled) FrostedTokens.CyanAccent else FrostedTokens.TextMuted)
                                    }
                                    SettingSwitchRow(
                                        "Shizuku Mode (Instant App Scan)",
                                        "Rescans your installed apps list on every command for instant app launching",
                                        shizukuMode
                                    ) {
                                        shizukuMode = it
                                        DeveloperOptionsManager.setShizukuModeEnabled(context, it)
                                        if (it) {
                                            val count = appLauncher.rescanInstalledApps()
                                            Toast.makeText(context, "Scanned $count apps for instant launch", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FrostedButton(if (shizukuInstalled) "Open Shizuku" else "Install Shizuku", Modifier.weight(1f)) {
                                            if (!DeveloperOptionsManager.openShizuku(context)) {
                                                appLauncher.openPlayStoreSearch("Shizuku")
                                            }
                                        }
                                        FrostedButton("Direct Modes & Routines", Modifier.weight(1f)) {
                                            val res = appLauncher.openModesAndRoutines()
                                            appendLog(res.message)
                                        }
                                    }
                                    OutlinedTextField(
                                        value = adbHost,
                                        onValueChange = { adbHost = it },
                                        label = { Text("Wireless Debugging IP:Port") },
                                        placeholder = { Text("e.g. 192.168.1.12:38421 or 127.0.0.1:5555") },
                                        singleLine = true,
                                        colors = fieldColors,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = adbPairPort,
                                        onValueChange = { adbPairPort = it },
                                        label = { Text("Pairing Port (optional)") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        colors = fieldColors,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(14.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = FrostedTokens.AmberAccent, contentColor = Color.Black),
                                            onClick = { DeveloperOptionsManager.openDeveloperSettings(context) }
                                        ) { Text("Wireless Debug", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                        OutlinedButton(
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(14.dp),
                                            enabled = !isTestingAdb,
                                            onClick = {
                                                DeveloperOptionsManager.saveConfig(context, adbHost, adbPairPort, preferAdb, verboseCoords)
                                                isTestingAdb = true
                                                adbTestStatus = "Testing $adbHost..."
                                                scope.launch {
                                                    val (ok, msg) = DeveloperOptionsManager.testAdbTcp(adbHost)
                                                    isTestingAdb = false
                                                    adbTestStatus = (if (ok) "✓ " else "✗ ") + msg
                                                    appendLog(adbTestStatus)
                                                }
                                            }
                                        ) { Text(if (isTestingAdb) "Testing..." else "Test TCP", color = FrostedTokens.AmberAccent, fontSize = 11.sp) }
                                    }
                                    if (adbTestStatus.isNotEmpty()) {
                                        Text(adbTestStatus, color = if (adbTestStatus.startsWith("✓")) FrostedTokens.GreenAccent else FrostedTokens.AmberAccent, fontSize = 11.sp)
                                    }
                                    SettingSwitchRow("Prefer Wireless ADB Config", "Saves endpoint & flags for advanced agent shell actions", preferAdb) {
                                        preferAdb = it; DeveloperOptionsManager.saveConfig(context, adbHost, adbPairPort, preferAdb, verboseCoords)
                                    }
                                    SettingSwitchRow("Verbose Node IDs & Coords", "Extra diagnostics in Activity Log during automation", verboseCoords) {
                                        verboseCoords = it; DeveloperOptionsManager.saveConfig(context, adbHost, adbPairPort, preferAdb, verboseCoords)
                                    }
                                }
                            }
                            } // end DEVELOPER

                            if (settingsPage == SettingsPage.AI_PROVIDERS) {
                            // AI Providers Card
                            FrostedSurfaceCard(accentColor = expressiveColors.secondary, lightweight = lightweightGlass, revealIndex = 0) {
                                Text("AI Providers", color = FrostedTokens.TextHigh, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    LlmMode.values().forEach { provider ->
                                        FilterChip(
                                            selected = llmMode == provider,
                                            onClick = {
                                                llmMode = provider
                                                availableModels = llmClient.getCuratedModels(provider)
                                                saveSettings(false)
                                                appendLog("Switched provider to ${provider.displayName}")
                                            },
                                            label = { Text(provider.displayName, fontSize = 11.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = expressiveColors.primary.copy(alpha = 0.25f),
                                                selectedLabelColor = expressiveColors.primary,
                                                labelColor = FrostedTokens.TextMuted
                                            )
                                        )
                                    }
                                }

                                when (llmMode) {
                                    LlmMode.GEMINI -> {
                                        SecretField("Gemini API Key", geminiKey, showSecret, { geminiKey = it }, { showSecret = !showSecret }, fieldColors)
                                        OutlinedTextField(value = geminiModel, onValueChange = { geminiModel = it }, label = { Text("Gemini Model ID") }, singleLine = true, colors = fieldColors, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                                    }
                                    LlmMode.OPENAI -> {
                                        SecretField("OpenAI API Key", openaiKey, showSecret, { openaiKey = it }, { showSecret = !showSecret }, fieldColors)
                                        OutlinedTextField(value = openaiModel, onValueChange = { openaiModel = it }, label = { Text("OpenAI Model ID") }, singleLine = true, colors = fieldColors, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                                    }
                                    LlmMode.CLAUDE -> {
                                        SecretField("Claude (Anthropic) API Key", claudeKey, showSecret, { claudeKey = it }, { showSecret = !showSecret }, fieldColors)
                                        OutlinedTextField(value = claudeModel, onValueChange = { claudeModel = it }, label = { Text("Claude Model ID") }, singleLine = true, colors = fieldColors, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                                    }
                                    LlmMode.OPENROUTER -> {
                                        SecretField("OpenRouter API Key", openrouterKey, showSecret, { openrouterKey = it }, { showSecret = !showSecret }, fieldColors)
                                        OutlinedTextField(value = openrouterModel, onValueChange = { openrouterModel = it }, label = { Text("OpenRouter Model ID") }, placeholder = { Text(LlmClient.DEFAULT_OPENROUTER_MODEL) }, singleLine = true, colors = fieldColors, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                                    }
                                    LlmMode.OLLAMA -> {
                                        OutlinedTextField(value = ollamaEndpoint, onValueChange = { ollamaEndpoint = it }, label = { Text("Ollama Server URL") }, placeholder = { Text("http://192.168.1.x:11434/api/chat") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), colors = fieldColors, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                                        OutlinedTextField(value = ollamaModel, onValueChange = { ollamaModel = it }, label = { Text("Ollama Model Name") }, placeholder = { Text(LlmClient.DEFAULT_OLLAMA_MODEL) }, singleLine = true, colors = fieldColors, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                                        SecretField("Ollama Bearer Key (optional)", ollamaKey, showSecret, { ollamaKey = it }, { showSecret = !showSecret }, fieldColors)
                                    }
                                    LlmMode.LOCAL -> {
                                        OutlinedTextField(value = localEndpoint, onValueChange = { localEndpoint = it }, label = { Text("Local Server Endpoint URL") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), colors = fieldColors, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                                        OutlinedTextField(value = modelUrl, onValueChange = { modelUrl = it }, label = { Text("GGUF Download URL") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), colors = fieldColors, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            FrostedButton("Download Model", Modifier.weight(1f)) {
                                                val name = modelUrl.trim().substringAfterLast('/').substringBefore('?').ifBlank { "model_${System.currentTimeMillis()}.gguf" }
                                                val res = modelManager.downloadModel(modelUrl, name)
                                                appendLog(res.message)
                                                modelList = modelManager.listModels()
                                            }
                                            FrostedButton("Import .gguf", Modifier.weight(1f)) { importLauncher.launch(arrayOf("*/*")) }
                                        }
                                        modelList.forEach { file ->
                                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                Text("${file.name} (${String.format(Locale.US, "%.1f", file.length() / 1024.0 / 1024.0)} MB)", color = FrostedTokens.TextMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                                TextButton(onClick = { copyToClipboard("path", file.absolutePath) }) { Text("Copy", color = expressiveColors.primary, fontSize = 11.sp) }
                                                TextButton(onClick = { modelManager.deleteModel(file); modelList = modelManager.listModels() }) { Text("Del", color = FrostedTokens.RedAccent, fontSize = 11.sp) }
                                            }
                                        }
                                    }
                                }

                                // Available Models Catalog (FREE in bright green, PAID in amber!)
                                if (llmMode != LlmMode.LOCAL) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(
                                            "Available Models (${availableModels.size})",
                                            color = FrostedTokens.TextMuted,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        TextButton(
                                            enabled = !isLoadingModels,
                                            onClick = {
                                                isLoadingModels = true
                                                scope.launch {
                                                    try {
                                                        val fetched = llmClient.fetchAvailableModels(
                                                            mode = llmMode,
                                                            apiKey = currentKey(llmMode),
                                                            endpoint = currentEndpoint(llmMode)
                                                        )
                                                        availableModels = fetched
                                                        val freeCnt = fetched.count { it.isFree }
                                                        appendLog("Loaded ${fetched.size} ${llmMode.displayName} models ($freeCnt free)")
                                                    } finally {
                                                        isLoadingModels = false
                                                    }
                                                }
                                            }
                                        ) {
                                            Text(
                                                if (isLoadingModels) "Loading..." else "Refresh List",
                                                color = expressiveColors.primary,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    val selectedModelId = currentModel(llmMode)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(148.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(Color(0x5A000000))
                                            .border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(14.dp))
                                            .verticalScroll(rememberScrollState())
                                            .padding(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        availableModels.forEach { opt ->
                                            val isSelected = selectedModelId.equals(opt.id, ignoreCase = true)
                                            val badgeColor = if (opt.isFree) FrostedTokens.GreenAccent else FrostedTokens.AmberAccent
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(11.dp))
                                                    .background(
                                                        if (isSelected) expressiveColors.primary.copy(alpha = 0.20f)
                                                        else Color(0x18FFFFFF)
                                                    )
                                                    .border(
                                                        0.8.dp,
                                                        if (isSelected) expressiveColors.primary.copy(alpha = 0.72f) else Color(0x20FFFFFF),
                                                        RoundedCornerShape(11.dp)
                                                    )
                                                    .clickable {
                                                        when (llmMode) {
                                                            LlmMode.GEMINI -> geminiModel = opt.id
                                                            LlmMode.OPENAI -> openaiModel = opt.id
                                                            LlmMode.CLAUDE -> claudeModel = opt.id
                                                            LlmMode.OPENROUTER -> openrouterModel = opt.id
                                                            LlmMode.OLLAMA -> ollamaModel = opt.id
                                                            LlmMode.LOCAL -> Unit
                                                        }
                                                        saveSettings(false)
                                                        appendLog("Selected ${if (opt.isFree) "FREE" else "PAID"} model: ${opt.id}")
                                                        Toast.makeText(context, "Model: ${opt.label}", Toast.LENGTH_SHORT).show()
                                                    }
                                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(opt.label, color = FrostedTokens.TextHigh, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(opt.id, color = FrostedTokens.TextMuted, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                if (opt.supportsVision) {
                                                    Surface(color = expressiveColors.primary.copy(alpha = 0.16f), shape = RoundedCornerShape(50)) {
                                                        Text("VIS", color = expressiveColors.primary, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                                    }
                                                }
                                                Surface(
                                                    color = badgeColor.copy(alpha = 0.20f),
                                                    shape = RoundedCornerShape(50),
                                                    modifier = Modifier.border(0.7.dp, badgeColor.copy(alpha = 0.65f), RoundedCornerShape(50))
                                                ) {
                                                    Text(
                                                        if (opt.isFree) "FREE" else "PAID",
                                                        color = badgeColor,
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        modifier = Modifier.weight(1f),
                                        enabled = !isTestingConnection,
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = FrostedTokens.VioletAccent, contentColor = Color.White),
                                        onClick = {
                                            saveSettings(false)
                                            isTestingConnection = true
                                            scope.launch {
                                                try {
                                                    val res = llmClient.testConnection(llmMode, currentKey(llmMode), currentEndpoint(llmMode), currentModel(llmMode))
                                                    val msg = if (res.success) "${llmMode.displayName} OK (${res.latencyMs}ms)" else (res.error ?: "Connection failed")
                                                    appendLog(if (res.success) "Success: $msg" else "Error: $msg")
                                                    Toast.makeText(context, msg.take(80), Toast.LENGTH_SHORT).show()
                                                } finally {
                                                    isTestingConnection = false
                                                }
                                            }
                                        }
                                    ) {
                                        if (isTestingConnection) CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.White)
                                        else Text("Test ${llmMode.displayName}")
                                    }
                                    OutlinedButton(shape = RoundedCornerShape(14.dp), onClick = { saveSettings(true) }) {
                                        Text("Save", color = FrostedTokens.TextHigh)
                                    }
                                }
                            }
                            } // end AI_PROVIDERS

                            if (settingsPage == SettingsPage.PERMISSIONS) {
                            // Permissions Card
                            FrostedSurfaceCard(accentColor = if (accConnected) FrostedTokens.GreenAccent else FrostedTokens.AmberAccent, lightweight = lightweightGlass, revealIndex = 0) {
                                Text("System Permissions", color = FrostedTokens.TextHigh, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FrostedButton("Accessibility", Modifier.weight(1f)) {
                                        runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                                    }
                                    FrostedButton("Draw Over Apps", Modifier.weight(1f)) { openOverlayPermission() }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FrostedButton(if (batteryUnrestricted) "Battery OK" else "Unrestrict Battery", Modifier.weight(1f)) {
                                        try {
                                            val intent = if (!batteryUnrestricted) Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply { data = Uri.parse("package:$packageName") }
                                            else Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                            startActivity(intent)
                                        } catch (_: Exception) {
                                            runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                                        }
                                    }
                                    FrostedButton(if (canInstallApk) "Install APK OK" else "Allow Installs", Modifier.weight(1f)) { appUpdater.openInstallPermission() }
                                }
                                FrostedButton("Live Chip & Now Bar Notification Settings", Modifier.fillMaxWidth()) {
                                    runCatching {
                                        val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                                        }
                                        startActivity(i)
                                    }.onFailure {
                                        appendLog("Open Settings -> Notifications -> Galaxy Agent")
                                    }
                                }
                            }
                            } // end PERMISSIONS

                            if (settingsPage == SettingsPage.AUTOMATION) {
                            // Vision, Live, Overlay & Display Card
                            FrostedSurfaceCard(accentColor = expressiveColors.primary, lightweight = lightweightGlass, revealIndex = 0) {
                                Text("Vision & Live Automation", color = FrostedTokens.TextHigh, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                SettingSwitchRow("Send Screenshots (Normal & Live)", "Auto-enabled for VidMate, Gallery, WhatsApp & sparse screens", useVision) { useVision = it; saveSettings(false) }
                                SettingSwitchRow("Unlimited Steps Mode", "No 60-step cap — play games or run endless loops until Stop", unlimitedSteps) { unlimitedSteps = it; saveSettings(false) }
                                SettingSwitchRow("Show On-Screen Action / Fill Pill", "Shows active step & text fills over other apps", showActionPill) { showActionPill = it; saveSettings(false) }
                                SettingSwitchRow("Auto-Act in Live Mode", "Executes actions toward your Live Goal", liveAutoAct) { liveAutoAct = it; saveSettings(false) }
                                OutlinedTextField(value = liveGoal, onValueChange = { liveGoal = it; saveSettings(false) }, label = { Text("Default Live Goal") }, singleLine = true, colors = fieldColors, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Live Interval:", color = FrostedTokens.TextMuted, fontSize = 12.sp)
                                    listOf(2, 4, 6, 10).forEach { sec ->
                                        FilterChip(
                                            selected = liveIntervalSec == sec,
                                            onClick = { liveIntervalSec = sec; saveSettings(false) },
                                            label = { Text("${sec}s", fontSize = 11.sp) },
                                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = expressiveColors.primary.copy(alpha = 0.25f), selectedLabelColor = expressiveColors.primary, labelColor = FrostedTokens.TextMuted)
                                        )
                                    }
                                }
                            }

                            // Voice, Hindi & Wispr Flow Card
                            FrostedSurfaceCard(accentColor = FrostedTokens.MintAccent, lightweight = lightweightGlass, revealIndex = 1) {
                                Text("Voice, Hindi & Wispr Flow", color = FrostedTokens.TextHigh, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("Choose voice recognition language (supports Hindi & Hinglish) or launch Wispr Flow dictation.", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Speech Language:", color = FrostedTokens.TextMuted, fontSize = 12.sp)
                                    listOf("en-IN" to "English (IN)", "hi-IN" to "Hindi (हिन्दी)", "auto" to "Auto").forEach { (code, label) ->
                                        FilterChip(
                                            selected = speechLang == code,
                                            onClick = {
                                                speechLang = code
                                                saveSettings(false)
                                                appendLog("Speech language set to $label ($code)")
                                            },
                                            label = { Text(label, fontSize = 11.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = FrostedTokens.MintAccent.copy(alpha = 0.25f),
                                                selectedLabelColor = FrostedTokens.MintAccent,
                                                labelColor = FrostedTokens.TextMuted
                                            )
                                        )
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    FrostedButton(
                                        if (wisprInstalled) "Open Wispr Flow (Installed)" else "Install Wispr Flow (Play Store)",
                                        Modifier.weight(1f)
                                    ) {
                                        if (WakeWordManager.launchWisprFlow(context)) {
                                            appendLog("Launched Wispr Flow (com.wispr.flowapp)")
                                        } else {
                                            val r = appLauncher.openPlayStoreSearch("Wispr Flow")
                                            appendLog(r.message)
                                        }
                                    }
                                }
                            }
                            } // end AUTOMATION

                            if (settingsPage == SettingsPage.MEMORY_TASKS) {
                            // Memory Card
                            FrostedSurfaceCard(accentColor = FrostedTokens.VioletAccent, lightweight = lightweightGlass, revealIndex = 3) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Memory (${memories.size})", color = FrostedTokens.TextHigh, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    if (memories.isNotEmpty()) {
                                        TextButton(onClick = {
                                            memoryStore.clearAll()
                                            memories = memoryStore.list()
                                            appendLog("Cleared all saved memories")
                                        }) { Text("Clear All", color = FrostedTokens.RedAccent, fontSize = 11.sp) }
                                    }
                                }
                                Text("Facts & preferences injected into AI prompts. You can also say \"remember ...\" or \"forget ...\".", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = memoryDraft,
                                        onValueChange = { memoryDraft = it },
                                        label = { Text("Add a memory") },
                                        placeholder = { Text("e.g. Prefer dark mode, use Metric units") },
                                        singleLine = true,
                                        colors = fieldColors,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = FrostedTokens.VioletAccent, contentColor = Color.White),
                                        onClick = {
                                            val entry = memoryStore.add(memoryDraft)
                                            if (entry != null) {
                                                memories = memoryStore.list()
                                                memoryDraft = ""
                                                appendLog("Remembered: ${entry.text}")
                                                Toast.makeText(context, "Saved to memory", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    ) { Text("Remember", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                }
                                if (memories.isEmpty()) {
                                    Text("No memories saved yet.", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                                } else {
                                    memories.forEach { entry ->
                                        Surface(
                                            color = Color(0x33000000),
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth().border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(12.dp))
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(entry.text, color = FrostedTokens.TextHigh, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                                TextButton(onClick = {
                                                    memoryStore.remove(entry.id)
                                                    memories = memoryStore.list()
                                                    appendLog("Deleted memory: ${entry.text}")
                                                }) { Text("Del", color = FrostedTokens.RedAccent, fontSize = 11.sp) }
                                            }
                                        }
                                    }
                                }
                            }

                            // Scheduled Tasks Card
                            FrostedSurfaceCard(accentColor = FrostedTokens.MintAccent, lightweight = lightweightGlass, revealIndex = 3) {
                                Text("Scheduled Tasks", color = FrostedTokens.TextHigh, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("Runs tasks automatically at a chosen time, optionally turning on mobile data first.", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                                OutlinedTextField(
                                    value = schedCmd,
                                    onValueChange = { schedCmd = it },
                                    label = { Text("Task command to schedule") },
                                    placeholder = { Text("e.g. open WhatsApp and check messages") },
                                    singleLine = true,
                                    colors = fieldColors,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    FrostedButton(
                                        String.format(Locale.US, "Time: %02d:%02d", schedHour, schedMinute),
                                        Modifier.weight(1f)
                                    ) {
                                        TimePickerDialog(
                                            context,
                                            { _, h, m ->
                                                schedHour = h
                                                schedMinute = m
                                            },
                                            schedHour,
                                            schedMinute,
                                            true
                                        ).show()
                                    }
                                    Button(
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = FrostedTokens.MintAccent, contentColor = Color.Black),
                                        onClick = {
                                            val cmd = schedCmd.trim()
                                            if (cmd.isEmpty()) {
                                                Toast.makeText(context, "Enter a task command first", Toast.LENGTH_SHORT).show()
                                                return@Button
                                            }
                                            ensureNotifPermission()
                                            val added = taskScheduler.addTask(cmd, schedHour, schedMinute, schedAutoData, schedRepeatDaily)
                                            scheduledTasks = taskScheduler.listTasks()
                                            schedCmd = ""
                                            appendLog("Scheduled #${added.id} at ${added.formattedTime()} (autoData=$schedAutoData, daily=$schedRepeatDaily): ${added.command}")
                                            Toast.makeText(context, "Scheduled for ${added.formattedTime()}", Toast.LENGTH_SHORT).show()
                                        }
                                    ) { Text("Schedule Task", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                                }
                                SettingSwitchRow("Auto Turn On Mobile Data", "Turns on mobile data before executing the task", schedAutoData) { schedAutoData = it }
                                SettingSwitchRow("Repeat Daily", "Reschedules automatically for the next day", schedRepeatDaily) { schedRepeatDaily = it }
                                if (!canExactAlarm) {
                                    OutlinedButton(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), onClick = { taskScheduler.openExactAlarmSettings() }) {
                                        Text("Allow Exact Alarms for On-Time Tasks", color = FrostedTokens.AmberAccent, fontSize = 11.sp)
                                    }
                                }
                                if (scheduledTasks.isEmpty()) {
                                    Text("No scheduled tasks yet.", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                                } else {
                                    scheduledTasks.forEach { task ->
                                        Surface(
                                            color = Color(0x33000000),
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth().border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(12.dp))
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(
                                                        "${task.formattedTime()}${if (task.repeatDaily) " • Daily" else ""}${if (task.autoMobileData) " • Data ON" else ""}",
                                                        color = FrostedTokens.MintAccent,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    Text(task.command, color = FrostedTokens.TextHigh, fontSize = 11.sp, maxLines = 2)
                                                }
                                                TextButton(onClick = {
                                                    ensureNotifPermission()
                                                    OverlayService.runTaskFromExternal(context, task.command, task.autoMobileData)
                                                    appendLog("Triggered scheduled task #${task.id} now")
                                                }) { Text("Run", color = FrostedTokens.CyanAccent, fontSize = 11.sp) }
                                                TextButton(onClick = {
                                                    taskScheduler.removeTask(task.id)
                                                    scheduledTasks = taskScheduler.listTasks()
                                                    appendLog("Deleted scheduled task #${task.id}")
                                                }) { Text("Del", color = FrostedTokens.RedAccent, fontSize = 11.sp) }
                                            }
                                        }
                                    }
                                }
                            }

                            // Samsung Modes & Routines Card
                            FrostedSurfaceCard(accentColor = FrostedTokens.VioletAccent, lightweight = lightweightGlass, revealIndex = 4) {
                                Text("Samsung Modes & Routines", color = FrostedTokens.TextHigh, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Trigger Galaxy Agent from Modes & Routines, Tasker, or ADB using broadcast action ${TriggerReceiver.ACTION_RUN_TASK} with extras: command (String), auto_data (Boolean), game_mode (Boolean).",
                                    color = FrostedTokens.TextMuted,
                                    fontSize = 11.sp
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FrostedButton("Open Modes & Routines", Modifier.weight(1f)) {
                                        val res = appLauncher.openModesAndRoutines()
                                        appendLog(res.message)
                                    }
                                    FrostedButton("Copy Trigger Action", Modifier.weight(1f)) {
                                        copyToClipboard("trigger action", TriggerReceiver.ACTION_RUN_TASK)
                                    }
                                }
                            }

                            } // end MEMORY_TASKS

                            if (settingsPage == SettingsPage.UPDATES) {
                            // App Updates Card (Photo 2!)
                            FrostedSurfaceCard(accentColor = if (availableUpdate != null) FrostedTokens.GreenAccent else FrostedTokens.CyanAccent, lightweight = lightweightGlass, revealIndex = 0) {
                                Text("Updates", color = FrostedTokens.TextHigh, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(updateStatus, color = if (availableUpdate != null) FrostedTokens.GreenAccent else if (signatureMismatchFile != null) FrostedTokens.AmberAccent else FrostedTokens.TextMuted, fontSize = 11.sp)
                                SettingSwitchRow("Pre-release updates", "Early access to new Galaxy Agent versions", preReleaseUpdates) {
                                    preReleaseUpdates = it
                                    appUpdater.setPrereleaseEnabled(it)
                                    BackupManager.markDirty(context)
                                }
                                SettingSwitchRow("Automatic updates", "Checks & installs latest GitHub release on launch", autoUpdate) {
                                    autoUpdate = it
                                    appUpdater.setAutoUpdateEnabled(it)
                                    BackupManager.markDirty(context)
                                }
                                SettingSwitchRow("Download on Wi-Fi only", "Waits for unmetered Wi-Fi before auto-downloading APKs", wifiOnlyUpdates) {
                                    wifiOnlyUpdates = it
                                    appUpdater.setWifiOnlyEnabled(it)
                                    BackupManager.markDirty(context)
                                }
                                SettingsMenuRow(
                                    glyph = "🔑",
                                    title = "Access tokens",
                                    subtitle = if (githubTokenText.isNotBlank()) "Token configured — unlocks private/pre-release repos" else "Unlocks pre-release sources & higher rate limits",
                                    badge = if (githubTokenText.isNotBlank()) "SET" else null,
                                    badgeColor = FrostedTokens.GreenAccent,
                                    onClick = { showTokenDialog = true }
                                )
                                if (downloadingUpdate) {
                                    LinearProgressIndicator(progress = { updateProgress }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)), color = FrostedTokens.GreenAccent, trackColor = Color(0x33FFFFFF))
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        modifier = Modifier.weight(1f),
                                        enabled = !checkingUpdate && !downloadingUpdate,
                                        shape = RoundedCornerShape(16.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = expressiveColors.primary.copy(alpha = 0.24f), contentColor = expressiveColors.primary),
                                        onClick = { checkForUpdates(false) }
                                    ) { Text(if (checkingUpdate) "Checking..." else "Directly Check for Updates", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                                    availableUpdate?.let { info ->
                                        Button(
                                            enabled = !downloadingUpdate,
                                            shape = RoundedCornerShape(16.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = FrostedTokens.GreenAccent, contentColor = Color.Black),
                                            onClick = { installUpdate(info) }
                                        ) { Text("Install ${info.tagName}", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                    }
                                }
                                if (signatureMismatchFile != null) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp), onClick = { appUpdater.openUninstallSelf() }) {
                                            Text("1. Uninstall Old", color = FrostedTokens.AmberAccent, fontSize = 11.sp)
                                        }
                                        Button(modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = FrostedTokens.GreenAccent, contentColor = Color.Black), onClick = {
                                            signatureMismatchFile?.let { runCatching { appUpdater.openWithFileProvider(it) } }
                                        }) { Text("2. Install New", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                    }
                                }
                                if (needsInstallPerm) {
                                    OutlinedButton(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), onClick = { appUpdater.openInstallPermission() }) {
                                        Text("Allow 'Install Unknown Apps'", color = FrostedTokens.AmberAccent, fontSize = 12.sp)
                                    }
                                }
                            }
                            } // end UPDATES

                            if (settingsPage == SettingsPage.BACKUP) {
                                SettingsSectionHeader("⇄", "Import and export")
                                FrostedSurfaceCard(accentColor = expressiveColors.primary, lightweight = lightweightGlass, revealIndex = 0) {
                                    SettingsMenuRow(
                                        glyph = "↑",
                                        title = "Export",
                                        subtitle = "Save Galaxy Agent settings & preferences to a JSON file",
                                        onClick = {
                                            val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                            backupExportLauncher.launch("galaxy_agent_backup_$ts.json")
                                        }
                                    )
                                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                    SettingsMenuRow(
                                        glyph = "↓",
                                        title = "Import",
                                        subtitle = "Restore settings from a previously exported JSON backup",
                                        onClick = {
                                            backupImportLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
                                        }
                                    )
                                }

                                SettingsSectionHeader("⏱", "Automatic backup")
                                FrostedSurfaceCard(accentColor = FrostedTokens.MintAccent, lightweight = lightweightGlass, revealIndex = 1) {
                                    SettingsMenuRow(
                                        glyph = "☁",
                                        title = "Back up automatically",
                                        subtitle = "Last backup: $lastBackupLabel",
                                        trailingSwitch = autoBackupEnabled,
                                        onToggle = {
                                            autoBackupEnabled = it
                                            BackupManager.setAutoEnabled(context, it)
                                        }
                                    )
                                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                    SettingsMenuRow(
                                        glyph = "📁",
                                        title = "Folder",
                                        subtitle = BackupManager.folderDisplayPath(context),
                                        onClick = {
                                            val count = BackupManager.listLocalBackups(context).size
                                            Toast.makeText(context, "$count local backup(s) stored in ${BackupManager.folderDisplayPath(context)}", Toast.LENGTH_LONG).show()
                                        }
                                    )
                                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("Backup frequency", color = FrostedTokens.TextHigh, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            BackupFrequency.values().forEach { freq ->
                                                FilterChip(
                                                    selected = backupFreq == freq,
                                                    onClick = {
                                                        backupFreq = freq
                                                        BackupManager.setFrequency(context, freq)
                                                    },
                                                    label = { Text(freq.displayName, fontSize = 11.sp) },
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = FrostedTokens.MintAccent.copy(alpha = 0.24f),
                                                        selectedLabelColor = FrostedTokens.MintAccent,
                                                        labelColor = FrostedTokens.TextMuted
                                                    )
                                                )
                                            }
                                        }
                                    }
                                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                                    SettingSwitchRow(
                                        "Include API keys",
                                        "Off by default for safer sharing. App Lock secrets are never exported.",
                                        backupIncludeKeys
                                    ) {
                                        backupIncludeKeys = it
                                        BackupManager.setIncludeApiKeys(context, it)
                                    }
                                    Button(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(16.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = FrostedTokens.MintAccent, contentColor = Color.Black),
                                        onClick = {
                                            scope.launch {
                                                val (ok, msg) = withContext(Dispatchers.IO) {
                                                    BackupManager.saveBackupNow(context, backupIncludeKeys)
                                                }
                                                lastBackupLabel = BackupManager.lastBackupLabel(context)
                                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                                appendLog((if (ok) "Backup: " else "Error: ") + msg)
                                            }
                                        }
                                    ) { Text("Back up now", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                }
                                Text(
                                    "A copy is saved when you leave Galaxy Agent after changing something. The newest 5 are kept.",
                                    color = FrostedTokens.TextMuted,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            } // end BACKUP

                            if (settingsPage == SettingsPage.GOOGLE_FEEDS) {
                                val gStatus = remember(resumeTick, googleEmail) { GoogleServicesHelper.getStatus(context) }
                                SettingsSectionHeader("G", "Google Account & microG")
                                FrostedSurfaceCard(accentColor = expressiveColors.primary, lightweight = lightweightGlass, revealIndex = 0) {
                                    Text(gStatus.serviceLabel, color = if (gStatus.gmsInstalled) FrostedTokens.GreenAccent else FrostedTokens.AmberAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        if (googleEmail.isNotBlank()) "Signed in: $googleEmail" else "Sign in with Google or microG ReServices (zero-key RSS feeds work even without signing in!)",
                                        color = FrostedTokens.TextMuted,
                                        fontSize = 11.sp
                                    )
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(14.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = expressiveColors.primary, contentColor = Color.Black),
                                            onClick = {
                                                runCatching {
                                                    googleAccountLauncher.launch(GoogleServicesHelper.buildAccountPickerIntent(context))
                                                }.onFailure {
                                                    Toast.makeText(context, "No Google/microG account picker available", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        ) { Text(if (googleEmail.isBlank()) "Sign in with Google" else "Switch Account", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                        if (googleEmail.isNotBlank()) {
                                            OutlinedButton(shape = RoundedCornerShape(14.dp), onClick = {
                                                googleEmail = ""
                                                GoogleServicesHelper.saveAccountEmail(context, "")
                                            }) { Text("Sign Out", color = FrostedTokens.TextMuted, fontSize = 11.sp) }
                                        }
                                    }
                                }

                                SettingsSectionHeader("📰", "News From Your Context")
                                FrostedSurfaceCard(accentColor = FrostedTokens.CyanAccent, lightweight = lightweightGlass, revealIndex = 1) {
                                    Text(
                                        "Galaxy Agent pulls fresh headlines tailored to YOUR interests & saved Memories — no browser needed. Just ask \"tell me the news\".",
                                        color = FrostedTokens.TextMuted,
                                        fontSize = 11.sp
                                    )
                                    OutlinedTextField(
                                        value = newsTopics,
                                        onValueChange = { newsTopics = it; GoogleServicesHelper.saveNewsTopics(context, it) },
                                        label = { Text("Your News Topics (comma-separated)") },
                                        placeholder = { Text("e.g. Android, AI, Gaming, Space, Cricket") },
                                        singleLine = true,
                                        colors = fieldColors,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    SettingSwitchRow(
                                        "Use my Memories for News context",
                                        "Automatically mixes topics from your saved Memories into your news feed",
                                        newsUseMemory
                                    ) {
                                        newsUseMemory = it
                                        GoogleServicesHelper.setNewsUsingMemory(context, it)
                                    }
                                    SettingSwitchRow(
                                        "Show details instead of opening site",
                                        if (newsTapDetails) "Tapping a news card opens an in-app preview with thumbnail & summary"
                                        else "Tapping a news card opens the full website directly",
                                        newsTapDetails
                                    ) {
                                        newsTapDetails = it
                                        GoogleServicesHelper.setNewsTapShowsDetails(context, it)
                                    }
                                    val activeCtx = remember(newsTopics, newsUseMemory, memories.size) {
                                        GoogleServicesHelper.buildPersonalizedNewsQuery(context)
                                    }
                                    Text(
                                        if (activeCtx.isNotBlank()) "Live news context: $activeCtx" else "Live news context: Top headlines for $newsRegion",
                                        color = expressiveColors.primary,
                                        fontSize = 10.5.sp
                                    )
                                    OutlinedTextField(
                                        value = newsRegion,
                                        onValueChange = { newsRegion = it.uppercase(Locale.ROOT).take(2); GoogleServicesHelper.saveNewsRegion(context, newsRegion) },
                                        label = { Text("Country / Region Code (e.g. IN, US, GB)") },
                                        singleLine = true,
                                        colors = fieldColors,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Button(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = FrostedTokens.CyanAccent, contentColor = Color.Black),
                                        onClick = {
                                            scope.launch {
                                                feedPreview = "Loading your personalized news..."
                                                val items = GoogleServicesHelper.fetchTopNews(context, limit = 18)
                                                newsItems = items
                                                newsVisibleCount = 6
                                                feedPreview = if (items.isEmpty()) "No headlines loaded — check internet." else ""
                                            }
                                        }
                                    ) { Text("Load My News Feed", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                    if (newsItems.isNotEmpty()) {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            newsItems.take(newsVisibleCount).forEach { item ->
                                                val isRead = readNewsUrls.contains(item.url.trim())
                                                FeedItemCard(
                                                    item = item,
                                                    accent = FrostedTokens.CyanAccent,
                                                    badgeText = if (newsTapDetails) "Details" else "Open ↗",
                                                    isRead = isRead,
                                                    onToggleRead = {
                                                        readNewsUrls = GoogleServicesHelper.setArticleRead(context, item.url, !isRead)
                                                    },
                                                    onClick = {
                                                        readNewsUrls = GoogleServicesHelper.setArticleRead(context, item.url, true)
                                                        if (newsTapDetails) {
                                                            selectedNewsItem = item
                                                        } else {
                                                            val opened = GoogleServicesHelper.openUrlInBrowser(context, item.url)
                                                            if (!opened) {
                                                                Toast.makeText(context, "Couldn't open article link", Toast.LENGTH_SHORT).show()
                                                            }
                                                        }
                                                    }
                                                )
                                            }
                                            if (newsItems.size > newsVisibleCount) {
                                                OutlinedButton(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    shape = RoundedCornerShape(14.dp),
                                                    onClick = { newsVisibleCount += 6 }
                                                ) {
                                                    Text(
                                                        "Load more news (${newsItems.size - newsVisibleCount} left)",
                                                        color = FrostedTokens.CyanAccent,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                SettingsSectionHeader("▶", "YouTube Feed (Videos & Shorts)")
                                FrostedSurfaceCard(accentColor = FrostedTokens.RedAccent, lightweight = lightweightGlass, revealIndex = 2) {
                                    Text(
                                        "How to add any channel in 5 seconds:\n• In YouTube, tap Share → Galaxy Agent on ANY channel OR video!\n• Or type an @handle (like @MKBHD) or tap a starter button below.\n• Tap any thumbnail to copy its link & open in YouTube Morphe.",
                                        color = FrostedTokens.TextMuted,
                                        fontSize = 11.sp
                                    )
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf("@MKBHD", "@Mrwhosetheboss", "@LinusTechTips", "@Fireship", "@TheVerge").forEach { handle ->
                                            FrostedPill("+ $handle") {
                                                ytChannels = GoogleServicesHelper.appendChannel(context, handle)
                                                Toast.makeText(context, "Added $handle", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                    OutlinedTextField(
                                        value = ytChannels,
                                        onValueChange = { ytChannels = it; GoogleServicesHelper.saveChannels(context, it) },
                                        label = { Text("Channels (@handles, links, or UC... IDs)") },
                                        placeholder = { Text("@MKBHD, @Mrwhosetheboss") },
                                        colors = fieldColors,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        val isVidTab = ytKind == YouTubeFeedKind.VIDEOS
                                        Button(
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(14.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = if (isVidTab) FrostedTokens.RedAccent else Color(0x33FFFFFF),
                                                contentColor = Color.White
                                            ),
                                            onClick = {
                                                ytKind = YouTubeFeedKind.VIDEOS
                                                ytVisibleCount = 6
                                                scope.launch {
                                                    feedPreview = "Loading latest videos..."
                                                    val (vids, errs) = GoogleServicesHelper.fetchYouTubeFeedDetailed(context, YouTubeFeedKind.VIDEOS, 15)
                                                    ytItems = vids
                                                    feedPreview = buildString {
                                                        if (vids.isEmpty()) append("No videos loaded yet.")
                                                        if (errs.isNotEmpty()) {
                                                            if (isNotEmpty()) append("\n\n")
                                                            append("Issues:\n• ")
                                                            append(errs.joinToString("\n• "))
                                                        }
                                                    }
                                                }
                                            }
                                        ) { Text("Load Videos", fontSize = 11.sp, fontWeight = FontWeight.Bold) }

                                        Button(
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(14.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = if (!isVidTab) FrostedTokens.RedAccent else Color(0x33FFFFFF),
                                                contentColor = Color.White
                                            ),
                                            onClick = {
                                                ytKind = YouTubeFeedKind.SHORTS
                                                ytVisibleCount = 6
                                                scope.launch {
                                                    feedPreview = "Loading latest Shorts..."
                                                    val (shorts, errs) = GoogleServicesHelper.fetchYouTubeFeedDetailed(context, YouTubeFeedKind.SHORTS, 15)
                                                    ytShortsItems = shorts
                                                    feedPreview = buildString {
                                                        if (shorts.isEmpty()) append("No Shorts loaded yet.")
                                                        if (errs.isNotEmpty()) {
                                                            if (isNotEmpty()) append("\n\n")
                                                            append("Issues:\n• ")
                                                            append(errs.joinToString("\n• "))
                                                        }
                                                    }
                                                }
                                            }
                                        ) { Text("Load Shorts", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                    }
                                    val activeYtList = if (ytKind == YouTubeFeedKind.SHORTS) ytShortsItems else ytItems
                                    if (activeYtList.isNotEmpty()) {
                                        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                            activeYtList.take(ytVisibleCount).forEach { item ->
                                                FeedItemCard(
                                                    item = item,
                                                    accent = FrostedTokens.RedAccent,
                                                    badgeText = if (item.isShort) "⚡ Short • Morphe" else "▶ Morphe",
                                                    onClick = {
                                                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                        cb.setPrimaryClip(ClipData.newPlainText("YouTube link", item.url))
                                                        val launched = GoogleServicesHelper.openInYouTubeMorphe(context, item.url)
                                                        val toastMsg = if (launched != null) {
                                                            "Copied link & opening in $launched"
                                                        } else {
                                                            "Copied link (no video app found)"
                                                        }
                                                        Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
                                                    }
                                                )
                                            }
                                            if (activeYtList.size > ytVisibleCount) {
                                                OutlinedButton(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    shape = RoundedCornerShape(14.dp),
                                                    onClick = { ytVisibleCount += 6 }
                                                ) {
                                                    Text(
                                                        "Load more ${ytKind.label.lowercase(Locale.ROOT)} (${activeYtList.size - ytVisibleCount} left)",
                                                        color = FrostedTokens.RedAccent,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (feedPreview.isNotBlank()) {
                                        Surface(color = Color(0x44000000), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                            Text(feedPreview, color = FrostedTokens.TextHigh, fontSize = 11.sp, modifier = Modifier.padding(10.dp))
                                        }
                                    }
                                }
                            } // end GOOGLE_FEEDS
                                } // end detail Column
                            } // end foldable Row
                        }

                        Spacer(Modifier.height(24.dp))
                    }
                    }
                }
            }

            if (showDevWarning) {
                DeveloperWarningDialog(
                    onDismiss = { showDevWarning = false },
                    onConfirmUnlock = {
                        showDevWarning = false
                        devUnlocked = true
                        DeveloperOptionsManager.setUnlocked(context, true)
                        Toast.makeText(context, "Developer Options unlocked", Toast.LENGTH_SHORT).show()
                        appendLog("Unlocked power-user Developer Options")
                    }
                )
            }

            pendingLockSetupMode?.let { setupMode ->
                CredentialSetupDialog(
                    mode = setupMode,
                    initialRows = patternRows,
                    initialCols = patternCols,
                    requirePrevCheck = appLockMode != AppLockMode.OFF,
                    prevMode = appLockMode,
                    onCancel = { pendingLockSetupMode = null },
                    onSaved = { secret, r, c, q, a, code ->
                        patternRows = r
                        patternCols = c
                        AppLockManager.setPatternGrid(context, r, c)
                        AppLockManager.saveSecret(context, secret, q, a, code)
                        AppLockManager.setMode(context, setupMode)
                        appLockMode = setupMode
                        pendingLockSetupMode = null
                        Toast.makeText(context, "${setupMode.displayName} lock saved & Knox/Keystore protected", Toast.LENGTH_LONG).show()
                        appendLog("Enabled ${setupMode.displayName} app lock (${AppLockManager.protectionBadge(context)})")
                    }
                )
            }

            if (showTokenDialog) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { showTokenDialog = false },
                    containerColor = Color(0xFF0E1422),
                    title = { Text("GitHub Access Token", color = FrostedTokens.TextHigh, fontWeight = FontWeight.Bold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Optional token for pre-release/private repositories and higher GitHub API rate limits.",
                                color = FrostedTokens.TextMuted,
                                fontSize = 11.sp
                            )
                            OutlinedTextField(
                                value = githubTokenText,
                                onValueChange = { githubTokenText = it },
                                label = { Text("Personal Access Token (ghp_...)") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showTokenDialog = false }) { Text("Cancel", color = FrostedTokens.TextMuted) }
                    },
                    confirmButton = {
                        Button(onClick = {
                            appUpdater.setGithubToken(githubTokenText)
                            showTokenDialog = false
                            BackupManager.markDirty(context)
                            Toast.makeText(context, if (githubTokenText.isBlank()) "Access token cleared" else "Access token saved", Toast.LENGTH_SHORT).show()
                        }) { Text("Save") }
                    }
                )
            }

            selectedNewsItem?.let { article ->
                var detailBmp by remember(article.url, article.thumbnailUrl) { mutableStateOf<Bitmap?>(null) }
                var detailSummary by remember(article.url, article.summary) { mutableStateOf(article.summary) }
                var loadingPreview by remember(article.url) { mutableStateOf(article.summary.isBlank() || article.thumbnailUrl.isBlank()) }
                var relatedItems by remember(article.url) { mutableStateOf<List<FeedItem>>(emptyList()) }
                var loadingRelated by remember(article.url) { mutableStateOf(true) }
                val isArticleRead = readNewsUrls.contains(article.url.trim())

                LaunchedEffect(article.url, article.thumbnailUrl) {
                    var thumbUrl = article.thumbnailUrl
                    if (thumbUrl.isBlank() || detailSummary.isBlank()) {
                        val preview = GoogleServicesHelper.fetchArticlePreview(article.url)
                        if (thumbUrl.isBlank() && preview.imageUrl.isNotBlank()) thumbUrl = preview.imageUrl
                        if (detailSummary.isBlank() && preview.summary.isNotBlank()) detailSummary = preview.summary
                    }
                    loadingPreview = false
                    if (thumbUrl.isNotBlank()) {
                        detailBmp = GoogleServicesHelper.loadThumbnail(thumbUrl)
                    }
                }
                LaunchedEffect(article.url) {
                    loadingRelated = true
                    relatedItems = GoogleServicesHelper.fetchRelatedNews(context, article, limit = 4)
                    loadingRelated = false
                }
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { selectedNewsItem = null },
                    containerColor = Color(0xFF0E1422),
                    title = {
                        Text(
                            article.title,
                            color = FrostedTokens.TextHigh,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    text = {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.verticalScroll(rememberScrollState())
                        ) {
                            detailBmp?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = article.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(14.dp))
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    buildString {
                                        append(article.source)
                                        if (article.published.isNotBlank()) append(" • ${article.published.take(16)}")
                                    },
                                    color = FrostedTokens.CyanAccent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f).padding(end = 6.dp)
                                )
                                Surface(
                                    color = if (isArticleRead) FrostedTokens.GreenAccent.copy(alpha = 0.2f) else Color(0x22FFFFFF),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.clickable {
                                        readNewsUrls = GoogleServicesHelper.setArticleRead(context, article.url, !isArticleRead)
                                    }
                                ) {
                                    Text(
                                        if (isArticleRead) "✓ Read" else "Mark read",
                                        color = if (isArticleRead) FrostedTokens.GreenAccent else FrostedTokens.TextMuted,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            when {
                                detailSummary.isNotBlank() -> Text(
                                    detailSummary,
                                    color = FrostedTokens.TextHigh,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp
                                )
                                loadingPreview -> Text(
                                    "Fetching preview summary...",
                                    color = FrostedTokens.TextMuted,
                                    fontSize = 11.5.sp
                                )
                                else -> Text(
                                    "Tap \"Open Full Site\" to read this article directly on ${article.source}.",
                                    color = FrostedTokens.TextMuted,
                                    fontSize = 11.5.sp,
                                    lineHeight = 17.sp
                                )
                            }
                            if (loadingRelated || relatedItems.isNotEmpty()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "More on this topic",
                                    color = FrostedTokens.CyanAccent,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                if (loadingRelated && relatedItems.isEmpty()) {
                                    Text("Finding related stories...", color = FrostedTokens.TextMuted, fontSize = 10.5.sp)
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        relatedItems.forEach { rel ->
                                            val relRead = readNewsUrls.contains(rel.url.trim())
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(Color(0x44FFFFFF).copy(alpha = 0.08f))
                                                    .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(10.dp))
                                                    .clickable {
                                                        readNewsUrls = GoogleServicesHelper.setArticleRead(context, rel.url, true)
                                                        selectedNewsItem = rel
                                                    }
                                                    .padding(8.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(Modifier.weight(1f).alpha(if (relRead) 0.58f else 1f)) {
                                                    Text(
                                                        rel.title,
                                                        color = FrostedTokens.TextHigh,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        rel.source,
                                                        color = FrostedTokens.TextMuted,
                                                        fontSize = 9.5.sp
                                                    )
                                                }
                                                Text(
                                                    if (relRead) "✓" else "→",
                                                    color = if (relRead) FrostedTokens.GreenAccent else FrostedTokens.CyanAccent,
                                                    fontSize = 12.sp,
                                                    modifier = Modifier.padding(start = 6.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
                    dismissButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = {
                                copyToClipboard("article link", article.url)
                            }) { Text("Copy Link", color = FrostedTokens.CyanAccent, fontSize = 12.sp) }
                            TextButton(onClick = { selectedNewsItem = null }) {
                                Text("Close", color = FrostedTokens.TextMuted, fontSize = 12.sp)
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            colors = ButtonDefaults.buttonColors(containerColor = FrostedTokens.CyanAccent, contentColor = Color.Black),
                            onClick = {
                                readNewsUrls = GoogleServicesHelper.setArticleRead(context, article.url, true)
                                val opened = GoogleServicesHelper.openUrlInBrowser(context, article.url)
                                if (!opened) {
                                    Toast.makeText(context, "Couldn't open article link", Toast.LENGTH_SHORT).show()
                                }
                                selectedNewsItem = null
                            }
                        ) { Text("Open Full Site", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    }
                )
            }

            if (appLockMode != AppLockMode.OFF && !appUnlocked.value) {
                AppLockOverlay(
                    mode = appLockMode,
                    bioConvenience = bioConvenience,
                    scramblePin = scramblePin,
                    patternRows = patternRows,
                    patternCols = patternCols,
                    activity = this@MainActivity,
                    onUnlocked = { appUnlocked.value = true },
                    onForgotReset = {
                        // Verified via Security Question or Recovery Code — unlock and let user set a new credential!
                        val prevMode = appLockMode
                        appUnlocked.value = true
                        AppLockManager.setMode(context, AppLockMode.OFF)
                        appLockMode = AppLockMode.OFF
                        pendingLockSetupMode = if (prevMode != AppLockMode.OFF) prevMode else AppLockMode.PIN
                        Toast.makeText(context, "Verified! Set a new lock credential.", Toast.LENGTH_LONG).show()
                    }
                )
            }
        }
        }
        }
        }
        }
    }

    @Composable
    private fun SettingsSectionHeader(glyph: String, title: String) {
        val accent = LocalExpressiveColors.current.primary
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 6.dp, top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(glyph, color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(title, color = accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }

    @Composable
    private fun SettingsMenuRow(
        glyph: String,
        title: String,
        subtitle: String,
        badge: String? = null,
        badgeColor: Color = LocalExpressiveColors.current.primary,
        trailingSwitch: Boolean? = null,
        onToggle: ((Boolean) -> Unit)? = null,
        onClick: (() -> Unit)? = null
    ) {
        val accent = LocalExpressiveColors.current.primary
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .clickable(enabled = onClick != null) { onClick?.invoke() }
                .padding(horizontal = 4.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Text(glyph, color = accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, color = FrostedTokens.TextHigh, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    if (!badge.isNullOrBlank()) {
                        Surface(
                            color = badgeColor.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(badge, color = badgeColor, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                        }
                    }
                }
                Text(subtitle, color = FrostedTokens.TextMuted, fontSize = 11.sp, maxLines = 2)
            }
            if (trailingSwitch != null && onToggle != null) {
                Switch(
                    checked = trailingSwitch,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(checkedThumbColor = accent, checkedTrackColor = accent.copy(alpha = 0.35f))
                )
            } else {
                Text("›", color = FrostedTokens.TextMuted, fontSize = 22.sp, fontWeight = FontWeight.Light, modifier = Modifier.padding(end = 4.dp))
            }
        }
    }

    @Composable
    private fun SwipeableDockBar(
        pagerState: PagerState,
        hasUpdate: Boolean,
        lightweight: Boolean,
        onSelectTab: (AppTab) -> Unit
    ) {
        val tabs = remember { AppTab.values().toList() }
        val palette = LocalExpressiveColors.current
        val haptic = LocalHapticFeedback.current
        val density = LocalDensity.current
        var dragging by remember { mutableStateOf(false) }
        var dragPosPx by remember { mutableFloatStateOf(0f) }
        var pendingTargetPage by remember { mutableStateOf<Int?>(null) }
        var lastHapticIndex by remember { mutableIntStateOf(pagerState.currentPage) }

        LaunchedEffect(pagerState.currentPage, pagerState.isScrollInProgress) {
            if (!pagerState.isScrollInProgress && pendingTargetPage == pagerState.currentPage) {
                pendingTargetPage = null
            }
        }

        val capsuleLift by animateFloatAsState(
            targetValue = if (dragging) 1.09f else 1f,
            animationSpec = FrostedTokens.PressSpring,
            label = "dockLift"
        )

        val dockShape = remember { RoundedCornerShape(50) }
        val dockBg = remember(palette, lightweight) {
            Brush.verticalGradient(
                if (lightweight) listOf(Color(0xE0111622), Color(0xEC080C14))
                else listOf(palette.surfaceTop, Color(0xCF0A101E))
            )
        }
        val dockBorder = remember(palette) {
            Brush.verticalGradient(listOf(palette.borderTop, Color(0x28FFFFFF)))
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .clip(dockShape)
                    .background(dockBg)
                    .border(1.dp, dockBorder, dockShape)
                    .padding(5.dp)
            ) {
                val itemWidth = maxWidth / tabs.size
                val itemWidthPx = with(density) { itemWidth.toPx().coerceAtLeast(1f) }
                val totalTravelPx = itemWidthPx * (tabs.size - 1)
                val livePage = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                    .coerceIn(0f, (tabs.size - 1).toFloat())
                val highlightedIndex = when {
                    dragging -> ((dragPosPx + itemWidthPx * 0.5f) / itemWidthPx).toInt().coerceIn(0, tabs.lastIndex)
                    pendingTargetPage != null -> pendingTargetPage!!.coerceIn(0, tabs.lastIndex)
                    else -> pagerState.currentPage.coerceIn(0, tabs.lastIndex)
                }
                val settledTargetX = (pendingTargetPage?.toFloat() ?: livePage) * itemWidthPx
                val smoothCapsuleX by animateFloatAsState(
                    targetValue = settledTargetX,
                    animationSpec = spring(dampingRatio = 0.56f, stiffness = 480f),
                    label = "dockSmoothX"
                )
                val targetAccent = when (tabs[highlightedIndex]) {
                    AppTab.HOME -> palette.primary
                    AppTab.WIDGETS -> palette.tertiary
                    AppTab.SETTINGS -> if (hasUpdate) FrostedTokens.GreenAccent else palette.secondary
                }

                val capsuleFill = remember(targetAccent) {
                    Brush.verticalGradient(
                        listOf(targetAccent.copy(alpha = 0.40f), targetAccent.copy(alpha = 0.16f))
                    )
                }
                val capsuleBorder = remember(targetAccent) {
                    Brush.verticalGradient(
                        listOf(Color(0xB8FFFFFF), targetAccent.copy(alpha = 0.80f))
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(tabs.size, itemWidthPx) {
                            detectHorizontalDragGestures(
                                onDragStart = { startOffset ->
                                    pendingTargetPage = null
                                    dragging = true
                                    dragPosPx = (startOffset.x - itemWidthPx * 0.5f).coerceIn(0f, totalTravelPx)
                                    val idx = ((dragPosPx + itemWidthPx * 0.5f) / itemWidthPx).toInt().coerceIn(0, tabs.lastIndex)
                                    lastHapticIndex = idx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    dragPosPx = (dragPosPx + dragAmount).coerceIn(0f, totalTravelPx)
                                    val idx = ((dragPosPx + itemWidthPx * 0.5f) / itemWidthPx).toInt().coerceIn(0, tabs.lastIndex)
                                    if (idx != lastHapticIndex) {
                                        lastHapticIndex = idx
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                },
                                onDragEnd = {
                                    val idx = ((dragPosPx + itemWidthPx * 0.5f) / itemWidthPx).toInt().coerceIn(0, tabs.lastIndex)
                                    // Lock target immediately so capsule glides straight there and never snaps back!
                                    pendingTargetPage = idx
                                    dragging = false
                                    onSelectTab(tabs[idx])
                                },
                                onDragCancel = {
                                    dragging = false
                                    pendingTargetPage = null
                                }
                            )
                        }
                ) {
                    // GPU-translated luminous expressive capsule (zero layout pass & zero bounce-back!)
                    Box(
                        modifier = Modifier
                            .width(itemWidth)
                            .fillMaxHeight()
                            .graphicsLayer {
                                translationX = if (dragging) dragPosPx.coerceIn(0f, totalTravelPx) else smoothCapsuleX
                                scaleX = capsuleLift
                                scaleY = capsuleLift
                            }
                            .clip(dockShape)
                            .background(capsuleFill)
                            .border(1.dp, capsuleBorder, dockShape)
                    )

                    Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        tabs.forEachIndexed { idx, tab ->
                            val selected = highlightedIndex == idx
                            val label = if (tab == AppTab.SETTINGS && hasUpdate) "Settings •" else tab.label
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(dockShape)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        pendingTargetPage = idx
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelectTab(tab)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                val tabLabelScale by animateFloatAsState(
                                    targetValue = if (selected) 1.07f else 0.96f,
                                    animationSpec = FrostedTokens.BounceSwitchSpring,
                                    label = "tabLabelPop"
                                )
                                Text(
                                    text = label,
                                    color = if (selected) FrostedTokens.TextHigh else FrostedTokens.TextMuted,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    modifier = Modifier.graphicsLayer {
                                        scaleX = tabLabelScale
                                        scaleY = tabLabelScale
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun AppIconBadge(
        appLauncher: AppLauncher,
        label: String,
        query: String,
        accent: Color,
        sizeDp: Int
    ) {
        val context = LocalContext.current
        var iconBmp by remember(query) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
        LaunchedEffect(query) {
            if (query.isBlank()) {
                iconBmp = null
            } else {
                iconBmp = withContext(Dispatchers.IO) {
                    runCatching {
                        val pkg = appLauncher.resolvePackageForWidget(query) ?: return@runCatching null
                        val d = context.packageManager.getApplicationIcon(pkg)
                        val px = 96
                        val bmp = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
                        val c = android.graphics.Canvas(bmp)
                        d.setBounds(0, 0, px, px)
                        d.draw(c)
                        bmp.asImageBitmap()
                    }.getOrNull()
                }
            }
        }
        val shape = remember { RoundedCornerShape(30) }
        val loadedIcon = iconBmp
        if (loadedIcon != null) {
            Image(
                bitmap = loadedIcon,
                contentDescription = label,
                modifier = Modifier
                    .size(sizeDp.dp)
                    .clip(shape)
                    .border(0.8.dp, Color(0x55FFFFFF), shape)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(sizeDp.dp)
                    .clip(shape)
                    .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.72f), accent.copy(alpha = 0.28f))))
                    .border(0.8.dp, Color(0x4DFFFFFF), shape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label.trim().firstOrNull()?.uppercase() ?: "G",
                    color = Color.White,
                    fontSize = (sizeDp * 0.42f).sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }

    @Composable
    private fun FeedItemCard(
        item: FeedItem,
        accent: Color,
        badgeText: String,
        isRead: Boolean = false,
        onToggleRead: (() -> Unit)? = null,
        onClick: () -> Unit
    ) {
        var thumbBmp by remember(item.url, item.thumbnailUrl) { mutableStateOf<Bitmap?>(null) }
        var isLoadingThumb by remember(item.url, item.thumbnailUrl) { mutableStateOf(true) }
        LaunchedEffect(item.url, item.thumbnailUrl, item.isVideo) {
            isLoadingThumb = true
            val resolvedUrl = item.thumbnailUrl.ifBlank {
                if (!item.isVideo) GoogleServicesHelper.resolveArticleOgImage(item.url) else ""
            }
            if (resolvedUrl.isNotBlank()) {
                thumbBmp = GoogleServicesHelper.loadThumbnail(resolvedUrl)
            }
            isLoadingThumb = false
        }

        if (item.isVideo) {
            // YouTube-style full-width thumbnail card (Videos & Shorts!)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x66000000))
                    .border(1.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                    .clickable(onClick = onClick)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .background(Color(0xFF141926)),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = thumbBmp
                    when {
                        bmp != null -> {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        isLoadingThumb -> CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                            color = accent
                        )
                        else -> Text("▶", color = accent, fontSize = 30.sp)
                    }
                    // Centered YouTube-like play badge
                    if (!isLoadingThumb) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color(0xBB000000))
                                .border(1.dp, Color(0x55FFFFFF), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("▶", color = Color.White, fontSize = 16.sp)
                        }
                    }
                    if (item.isShort) {
                        Surface(
                            color = Color(0xFFE53935),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                        ) {
                            Text(
                                "SHORTS",
                                color = Color.White,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Surface(
                        color = Color(0xCC000000),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                    ) {
                        Text(
                            badgeText,
                            color = Color.White,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.22f))
                            .border(1.dp, accent.copy(alpha = 0.45f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            item.source.take(1).uppercase(Locale.ROOT).ifBlank { "Y" },
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            item.title,
                            color = FrostedTokens.TextHigh,
                            fontSize = 12.5.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            buildString {
                                append(item.source)
                                if (item.published.isNotBlank()) append(" • ${item.published.take(10)}")
                            },
                            color = FrostedTokens.TextMuted,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            return
        }

        // News Card with thumbnail, preview summary, Read/Unread dimming, and Mark Read toggle!
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (isRead) 0.56f else 1f)
                .clip(RoundedCornerShape(14.dp))
                .background(if (isRead) Color(0x33000000) else Color(0x55000000))
                .border(1.dp, if (isRead) Color(0x18FFFFFF) else accent.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                .clickable(onClick = onClick)
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(108.dp)
                    .height(76.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.14f))
                    .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumbBmp
                when {
                    bmp != null -> Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    isLoadingThumb -> CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = accent
                    )
                    else -> Text("📰", color = accent, fontSize = 18.sp)
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    item.title,
                    color = FrostedTokens.TextHigh,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    fontWeight = if (isRead) FontWeight.Normal else FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.summary.isNotBlank()) {
                    Text(
                        item.summary,
                        color = FrostedTokens.TextMuted,
                        fontSize = 9.5.sp,
                        lineHeight = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        buildString {
                            if (isRead) append("✓ Read • ")
                            append(item.source)
                            if (item.published.isNotBlank()) append(" • ${item.published.take(11)}")
                        },
                        color = if (isRead) FrostedTokens.GreenAccent else FrostedTokens.TextMuted,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 4.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (onToggleRead != null) {
                            Surface(
                                color = if (isRead) FrostedTokens.GreenAccent.copy(alpha = 0.2f) else Color(0x1FFFFFFF),
                                shape = RoundedCornerShape(7.dp),
                                modifier = Modifier.clickable { onToggleRead() }
                            ) {
                                Text(
                                    if (isRead) "Unread" else "Read",
                                    color = if (isRead) FrostedTokens.GreenAccent else FrostedTokens.TextMuted,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Surface(
                            color = accent.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(7.dp)
                        ) {
                            Text(
                                badgeText,
                                color = accent,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun SettingSwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        val accent = LocalExpressiveColors.current.primary
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(title, color = FrostedTokens.TextHigh, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Text(subtitle, color = FrostedTokens.TextMuted, fontSize = 10.sp)
            }
            Switch(
                checked = checked,
                onCheckedChange = onChange,
                colors = SwitchDefaults.colors(checkedThumbColor = accent, checkedTrackColor = accent.copy(alpha = 0.35f))
            )
        }
    }

    @Composable
    private fun SecretField(
        label: String,
        value: String,
        visible: Boolean,
        onValueChange: (String) -> Unit,
        onToggleVisible: () -> Unit,
        colors: androidx.compose.material3.TextFieldColors
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            singleLine = true,
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(onClick = onToggleVisible) {
                    Text(if (visible) "Hide" else "Show", color = LocalExpressiveColors.current.primary, fontSize = 11.sp)
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            colors = colors,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }

    @Composable
    fun GalaxyAgentTheme(content: @Composable () -> Unit) {
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = FrostedTokens.CyanAccent,
                secondary = FrostedTokens.VioletAccent,
                background = FrostedTokens.PitchBlack,
                surface = Color(0xFF0A0F18),
                onPrimary = Color.Black,
                onSecondary = Color.White,
                onBackground = FrostedTokens.TextHigh,
                onSurface = FrostedTokens.TextHigh,
                error = FrostedTokens.RedAccent
            ),
            typography = Typography(),
            content = content
        )
    }
}
