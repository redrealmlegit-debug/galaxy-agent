PROGRESS.md for Galaxy Agent Android App

[x] settings.gradle.kts & root build.gradle.kts
[x] app/build.gradle.kts & .github/workflows/build.yml (persistent cached signing keystore + GitHub Release)
[x] app/src/main/AndroidManifest.xml (custom adaptive icon, UPDATE_PACKAGES_WITHOUT_USER_ACTION, UpdateInstallReceiver, Poweramp/VidMate queries)
[x] app/src/main/res/drawable/ic_launcher_background.xml & ic_launcher_foreground.xml & mipmap-anydpi-v26/ic_launcher*.xml
[x] app/src/main/res/values/strings.xml ("Galaxy Agent") & styles.xml & xml/file_paths.xml
[x] app/src/main/res/xml/accessibility_service_config.xml
[x] app/src/main/java/com/realm/galaxyagent/FrostedGlass.kt
[x] app/src/main/java/com/realm/galaxyagent/LiveVoiceResponder.kt
[x] app/src/main/java/com/realm/galaxyagent/WakeWordManager.kt
[x] app/src/main/java/com/realm/galaxyagent/ScreenAnnotationView.kt
[x] app/src/main/java/com/realm/galaxyagent/UpdateInstallReceiver.kt (PackageInstaller result handler)
[x] app/src/main/java/com/realm/galaxyagent/AppUpdater.kt (archive/signature check + PackageInstaller.Session)
[x] app/src/main/java/com/realm/galaxyagent/AgentAccessibilityService.kt
[x] app/src/main/java/com/realm/galaxyagent/AgentTileService.kt
[x] app/src/main/java/com/realm/galaxyagent/AppLauncher.kt (Poweramp playMusicInPoweramp + VidMate alias)
[x] app/src/main/java/com/realm/galaxyagent/LlmClient.kt (Gemini, OpenAI, Claude, Ollama, OpenRouter, Local + Vision)
[x] app/src/main/java/com/realm/galaxyagent/ModelManager.kt
[x] app/src/main/java/com/realm/galaxyagent/AgentExecutor.kt (MAX_STEPS=60, auto-vision for VidMate/sparse UI, Poweramp routing, Fill status pill)
[x] app/src/main/java/com/realm/galaxyagent/OverlayService.kt (auto-show action/Fill pill, continuous Live mic+TTS, 60 steps)
[x] app/src/main/java/com/realm/galaxyagent/MainActivity.kt (Home & Settings floating dock, all 6 AI providers, updater mismatch actions)