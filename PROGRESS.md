PROGRESS.md for GalaxyAgent Android App

[x] settings.gradle.kts & root build.gradle.kts
[x] app/build.gradle.kts (CI versionCode/versionName + optional persistent signing keystore)
[x] .github/workflows/build.yml (publishes latest GitHub Release for in-app updater)
[x] app/src/main/AndroidManifest.xml (RECORD_AUDIO, VIBRATE, REQUEST_INSTALL_PACKAGES, FileProvider)
[x] app/src/main/res/xml/file_paths.xml (FileProvider APK update paths)
[x] app/src/main/res/values/styles.xml (pitch-black AMOLED window theme)
[x] app/src/main/res/xml/accessibility_service_config.xml
[x] app/src/main/res/values/strings.xml
[x] app/src/main/java/com/realm/galaxyagent/AgentAccessibilityService.kt
[x] app/src/main/java/com/realm/galaxyagent/AgentTileService.kt
[x] app/src/main/java/com/realm/galaxyagent/AppLauncher.kt
[x] app/src/main/java/com/realm/galaxyagent/LlmClient.kt (draw_box, draw_arrow, circle, ask_user prompts)
[x] app/src/main/java/com/realm/galaxyagent/ModelManager.kt
[x] app/src/main/java/com/realm/galaxyagent/AgentExecutor.kt (annotation actions + ask_user pause)
[x] app/src/main/java/com/realm/galaxyagent/WakeWordManager.kt ("Hey Galaxy" wake phrase & voice task capture)
[x] app/src/main/java/com/realm/galaxyagent/ScreenAnnotationView.kt (non-touchable full-screen boxes, arrows, circles, labels)
[x] app/src/main/java/com/realm/galaxyagent/AppUpdater.kt (direct check & auto-update via GitHub Releases)
[x] app/src/main/java/com/realm/galaxyagent/OverlayService.kt (Liquid Glass bubble + annotation canvas + wake word + Live Assist)
[x] app/src/main/java/com/realm/galaxyagent/MainActivity.kt (Liquid Glass AMOLED UI, Hey Galaxy, annotation demos, App Updates card)