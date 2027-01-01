PROGRESS.md for GalaxyAgent Android App

[x] settings.gradle.kts & root build.gradle.kts
[x] app/build.gradle.kts & gradle.properties
[x] app/src/main/AndroidManifest.xml (added SYSTEM_ALERT_WINDOW, FOREGROUND_SERVICE_SPECIAL_USE, POST_NOTIFICATIONS, QUERY_ALL_PACKAGES, AMOLED theme, OverlayService)
[x] app/src/main/res/values/styles.xml (pitch-black AMOLED window theme)
[x] app/src/main/res/xml/accessibility_service_config.xml
[x] app/src/main/res/values/strings.xml
[x] app/src/main/java/com/realm/galaxyagent/AgentAccessibilityService.kt (screenshot Base64 Vision, switch toggling, IME enter, targeted setText)
[x] app/src/main/java/com/realm/galaxyagent/AgentTileService.kt
[x] app/src/main/java/com/realm/galaxyagent/AppLauncher.kt (One UI hotspot settings, enhanced Finder auto-type & tap fallback)
[x] app/src/main/java/com/realm/galaxyagent/LlmClient.kt (multi-step planner, Gemini Vision inlineData, Live Watch guidance)
[x] app/src/main/java/com/realm/galaxyagent/ModelManager.kt
[x] app/src/main/java/com/realm/galaxyagent/AgentExecutor.kt (AgentStateBus, hotspot/wifi/bt/flashlight toggle automation, multi-step loop, WhatsApp workflow fallback)
[x] app/src/main/java/com/realm/galaxyagent/OverlayService.kt (draggable dark-glass floating bubble & Gemini Live-style continuous screen/screenshot loop)
[x] app/src/main/java/com/realm/galaxyagent/MainActivity.kt (AMOLED dark mode, premium frosted glass UI, pulsing orb, Live Assist, quick toggles, overlay controls)