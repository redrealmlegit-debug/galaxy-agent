# Project Rules (Strict)
- Environment: Android phone running Termux (NO Android Studio, NO local SDK).
- NEVER run `./gradlew`, `gradle`, `javac`, or build commands locally. GitHub Actions compiles the APK in the cloud.
- Target: Kotlin + Jetpack Compose single-module Android app (`com.realm.galaxyagent`) with an `AccessibilityService`.
- Token saving: Write complete files in one pass. Do NOT summarize code you just wrote. Keep replies under 5 lines.
- Checkpointing: Always maintain `PROGRESS.md` with `[x]` for completed files and `[ ]` for remaining files.
