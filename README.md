<div align="center">

<img src="docs/icon.svg" alt="Galaxy Agent Icon" width="108" height="108" />

# Galaxy Agent

**An autonomous, vision-powered AI agent for Android & Samsung Galaxy devices.**

Control apps, run multi-step workflows, bulk drag-select photos, grind games infinitely, talk hands-free with **"Hey Galaxy"**, schedule tasks with auto mobile data, and trigger actions straight from **Samsung Modes & Routines**.

<p>
  <a href="https://github.com/redrealmlegit-debug/galaxy-agent/actions/workflows/build.yml">
    <img src="https://github.com/redrealmlegit-debug/galaxy-agent/actions/workflows/build.yml/badge.svg" alt="Build Status" />
  </a>
  <a href="https://github.com/redrealmlegit-debug/galaxy-agent/releases/latest">
    <img src="https://img.shields.io/github/v/release/redrealmlegit-debug/galaxy-agent?color=00E5FF&label=Release" alt="Latest Release" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026–35)-64FFDA?logo=android&logoColor=0A0F18" alt="Android 8+" />
  <img src="https://img.shields.io/badge/Kotlin-2.0%20%7C%20Compose-8B5CF6?logo=kotlin&logoColor=white" alt="Kotlin & Jetpack Compose" />
  <a href="https://github.com/redrealmlegit-debug/galaxy-agent/stargazers">
    <img src="https://img.shields.io/github/stars/redrealmlegit-debug/galaxy-agent?style=social" alt="GitHub Stars" />
  </a>
</p>

**[Download Latest APK](https://github.com/redrealmlegit-debug/galaxy-agent/releases/latest)** · **[Quick Setup](#-quick-setup)** · **[Samsung Routines](#-samsung-modes--routines--adb)** · **[AI Providers](#-supported-ai-providers)**

</div>

---

## ✨ Highlights

| Feature | What It Does |
| :--- | :--- |
| **Multi-Step Autonomous Agent** | Reads live Accessibility UI trees + optional Vision screenshots to execute up to **60 steps** — or flip on **Unlimited Steps Mode (∞)** to keep running until you tap **Stop**. |
| **Real Drag & Bulk Selection** | Chains true `long_press` → continuous `dragWaypoints` gestures to bulk-select photos in Gallery, drag sliders, or interact across games. |
| **Vision in Normal & Live Mode** | Automatically sends screenshots on visual/sparse apps (Samsung Gallery, Camera, PDF viewers, VidMate, YouTube, Subway Surfers, games) so the agent *sees* what is on screen instead of guessing. |
| **Game Mode** | Dedicated **Turbo Reflex** (fast auto-dodge + auto-tap Play/Retry for runners like *Subway Surfers*) and **AI Vision** (screenshot-driven loop for idle/coding/farming games like *The Farmer Was Replaced*). |
| **"Hey Galaxy" & Live Voice** | Hands-free wake phrase, continuous microphone listening, spoken TTS answers, and echo-safe pause/resume while speaking. |
| **On-Screen Annotations & Action Pill** | Floating translucent frosted-glass pill shows live steps and `"Fill:"` text inputs over other apps, plus glowing **boxes, arrows, and circles** when asking for confirmation. |
| **Scheduled Tasks + Auto Mobile Data** | Schedule one-shot or daily tasks with `AlarmManager` (reboot-safe) and optionally toggle **Mobile Data ON** automatically before running. |
| **Samsung Modes & Routines Ready** | Exported broadcast receiver (`com.realm.galaxyagent.ACTION_RUN_TASK`) lets Routines, Tasker, MacroDroid, or ADB kick off tasks or Game Mode. |
| **Smart App Launching** | Launches real apps (e.g. Samsung Gallery `com.sec.android.gallery3d`, **Poweramp** for music playback, VidMate, Modes & Routines) while filtering out home-screen Gemini/search widgets, with Samsung Finder fallback. |
| **6 AI Backends** | Switch seamlessly between **Gemini**, **OpenAI**, **Claude**, **OpenRouter**, **Ollama**, and **Local OpenAI-compatible / GGUF** endpoints with separate persisted keys. |
| **In-App GitHub Self-Updater** | Pre-release toggle, **Wi-Fi-only automatic downloads**, optional **GitHub access token**, and in-place installs via `PackageInstaller.Session`. |
| **Clean Searchable Settings Hub** | Uncluttered grouped menus (**General**, **Automation & AI**, **Updates**, **Backup**) with live search, **Visuals** customization, and locked **Developer** options. |
| **Encrypted App Lock** | Knox Vault / StrongBox hardware-backed AES-256-GCM credentials (**PIN** with optional **digit scrambler**, **Password**, or custom **2×2–7×7 Pattern** incl. **3×5**), optional **Face-only / Fingerprint-only / Both** biometric convenience, and **Forgot Password** recovery. |
| **Backup & Restore** | Export/Import settings as JSON, automatic backups on exit (newest 5 kept, On change / Daily / Weekly), and an **Include API keys** toggle (lock secrets never exported). |
| **AMOLED Frosted-Glass UI** | Pitch-black OLED palette, translucent frosted cards with 1dp specular edge highlights, GPU-friendly spring motion, floating Home/Settings dock, and a **Lightweight Visual Mode** toggle. |

---

## 🏗️ Architecture

```mermaid
flowchart LR
    U["Voice / Text / Routine / Alarm"] --> O["OverlayService & MainActivity"]
    O --> E["AgentExecutor (60 or ∞ steps)"]
    O --> G["GameModeController (Turbo / AI Vision)"]
    E --> A["AgentAccessibilityService\n(UI Tree, Tap, Drag, Swipe, Screenshot)"]
    G --> A
    E --> L["LlmClient\n(Gemini / OpenAI / Claude / OpenRouter / Ollama / Local)"]
    G --> L
    E --> P["AppLauncher\n(Direct Intents, Poweramp, Gallery, Finder)"]
    A --> V["ScreenAnnotationView\n(Boxes, Arrows, Labels)"]
    O --> W["WakeWordManager + LiveVoiceResponder"]
```

---

## 🤖 Supported AI Providers

Configure each provider independently under **Settings → AI Providers** (keys and models are stored separately and never wiped when switching tabs).

| Provider | Vision Support | Default Model / Endpoint |
| :--- | :---: | :--- |
| **Gemini** | ✅ | `gemini-3.5-flash-lite` (fallback: `gemini-3.1-flash-lite`) |
| **OpenAI** | ✅ | `gpt-4.1-mini` |
| **Claude (Anthropic)** | ✅ | `claude-sonnet-4-5` |
| **OpenRouter** | ✅ | `google/gemini-2.5-flash` |
| **Ollama** | ✅ | `llama3.2-vision` (`http://127.0.0.1:11434/api/chat`) |
| **Local** | — | `http://127.0.0.1:8080/v1/chat/completions` (+ GGUF import/download) |

---

## 🚀 Quick Setup

1. **Install the APK** from the [latest GitHub Release](https://github.com/redrealmlegit-debug/galaxy-agent/releases/latest).
2. Open **Galaxy Agent → Settings**:
   - **AI Providers**: Pick a provider, paste your API key (or Ollama/Local URL), and tap **Test**.
   - **System Permissions**:
     - Enable **Accessibility Service** (required for reading screen nodes, tapping, dragging, swiping, and screenshots on Android 11+).
     - Enable **Draw over other apps** (for the floating action pill and glowing boxes/arrows).
     - Set **Battery** to Unrestricted (recommended for wake phrase, Live mode, and scheduled tasks).
     - Enable **Allow Exact Alarms** (for on-time scheduled tasks) and **Install Unknown Apps** (for in-app GitHub updates).
3. Head to **Home**, type a task (or tap **Mic** / **Start Live** / **Start Game**), and let Galaxy Agent run.

> **Tip:** Enable **Unlimited Steps Mode** in **Settings → Vision, Live & Visuals** for continuous games or endless automation loops. Tap **Stop** anytime to cancel immediately.

---

## 🔗 Samsung Modes & Routines / ADB

Trigger Galaxy Agent automatically from **Samsung Modes & Routines**, **Tasker**, **MacroDroid**, or **ADB** using the exported broadcast receiver:

- **Action:** `com.realm.galaxyagent.ACTION_RUN_TASK`
- **Extras:**
  - `command` *(String)* — Natural language task (or game hint when `game_mode` is `true`)
  - `auto_data` *(Boolean, optional)* — Turn on mobile data first and wait 2.5s before running
  - `game_mode` *(Boolean, optional)* — Start Game Mode loop directly

**Example via ADB:**
```bash
# Run a task and auto-enable mobile data first
adb shell am broadcast \
  -a com.realm.galaxyagent.ACTION_RUN_TASK \
  --es command "open Gallery and select the top 4 photos" \
  --ez auto_data true

# Launch Game Mode for Subway Surfers
adb shell am broadcast \
  -a com.realm.galaxyagent.ACTION_RUN_TASK \
  --es command "Subway Surfers" \
  --ez game_mode true
```

---

## 🎯 Example Commands

- `"open Gallery"` / `"open Google Photos"` → launches the exact app directly (never taps a home-screen widget).
- `"open Finder"` → launches **Samsung Finder** (`com.samsung.android.app.galaxyfinder`) or the One UI App Drawer Search bar.
- `"start a stopwatch"` / `"start a 10-minute timer"` → opens **Clock** directly and starts it.
- `"draw benzene"` / `"draw MKBHD logo"` / `"draw Mrwhosetheboss"` → smart internet search with rendered SVG thumbnails & relevance review (picks structural formulas for molecules and logos instead of random faces!).
- `"draw all Samsung S series phones"` → opens a **generation-ordered interactive carousel** (S1 → S26 Ultra) inside the **opaque corner mini window** (tap to expand smoothly, tap outside to minimize, `⋮` for Save to Gallery / Go to source / Pin / Transparent bg / Resize!).
- `"draw pikachu"` / `"draw charizard"` → strict official Pokédex internet artwork (1,025 Pokémon, Gen 1–9).
- `"draw rectangle 200 by 100"` / `"draw cube 10 cm"` / `"draw circle radius 80"` → exact mathematical 2D & 3D shapes with crisp dimension labels!
- `"who was US president in May 2024 and show me"` → answers the question AND immediately fetches & displays the verified photo.
- `"send hi to Alex on WhatsApp at 11:15 pm"` → automatically schedules a **one-shot task** and waits until 11:15 PM (never fires immediately or repeats!).
- `"turn off double tap to turn on screen"` → knows exact **Samsung One UI Settings** paths (Advanced features → Motions and gestures, NOT Display!).
- `"set a reminder to study tomorrow at 11 pm"` → opens **Samsung Reminder**, sets the text **and** the Alert/Time picker, and taps Done/Save.
- `"tell me the news"` / `"what's new on YouTube"` → reads **Google News / Discover** & **YouTube Subscriptions** directly inside Galaxy Agent via RSS (supports Google Play Services & microG ReServices!).
- `"remember I prefer dark mode"` / `"forget dark mode"` → manages persistent memories under **Settings → Memory & Tasks**.
- **Foldables, Flips & Tablets**: responsive two-pane **Settings** layout (menu on left, active options on right like WhatsApp Web) on unfolded foldables/tablets, plus compact scaling for flip cover screens.
- **Continuous Multi-Turn Chat**: toggle **Continuous Chat** on Home to converse continuously using your active API key while preserving rolling context.
- **12 Unified Themes & Custom Icon Import**: `Dynamic Tonal`, `Ocean Teal`, `Aurora`, `Lavender`, `Sage Mint`, `Warm Coral`, `Berry Rose`, `Midnight Indigo`, `Cyber Lime`, `Solar Gold`, `Crimson Noir`, and `AMOLED`, plus **custom PNG/JPEG icon import**, **Wi-Fi / Mobile Data image resolution (`240p`–`8K`)**, **Animation Speed (`0.4×–2.5×`)**, and **pick-and-throw** interactive 3D background shapes.
- **Dark Frosted Lock Screen Now Bar**: custom high-contrast dark glassy notification card & expanded timeline view for crisp readability on both light and dark lock screens.
- **Knox/Keystore Encrypted Security & App Lock**: primary **PIN** (optional digit scrambler), **Password**, or customizable **`2×2`–`7×7` Pattern** (with spacious sliders + tappable number badges), **previous-password check** on change, **Samsung Pass** support, instant **Biometric Convenience** (`Fingerprint only`, `Face only`, `Both`), and **Forgot Password** recovery.
- **Power-User Developer Options**: Wireless Debugging status/launcher, TCP probe, **Shizuku Mode** (instant app-list rescan), and **direct Samsung Modes & Routines** trigger.
- **Backup & Restore**: JSON Export/Import, automatic backup on exit (newest 5 kept), frequency selector, and optional **Include API keys** toggle (lock secrets never exported).
- **AI Custom Widgets**: describe a style & apps in plain English inside **Widgets** — synced with all 12 app themes.

---

## 🛠️ Cloud Builds & Self-Updates

Every push to `main` runs [`.github/workflows/build.yml`](.github/workflows/build.yml) (JDK 17, persistent cached keystore signing), uploads `app-debug.apk` as an artifact, and publishes a versioned GitHub Release so installed apps can update **in place** without uninstalling.

> To sign releases with your own keystore, add `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` as repository secrets in GitHub Actions.

---

## ⭐ Support

If Galaxy Agent saves you time or inspires your own Android automation workflows, please **give this repository a star** ⭐ — it helps others discover the project!

Built with Kotlin, Jetpack Compose, Android AccessibilityService APIs, and Material 3.
