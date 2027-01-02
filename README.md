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

- `"open Gallery"` / `"open Google Photos"` → launches Samsung Gallery or Google Photos directly (never clicks a home-screen Gemini widget).
- `"open YouTube Morphe"` → punctuation-insensitive fuzzy matching launches `app.morphe.android.youtube` directly (never jumps to Play Store).
- `"open Finder"` → launches **Samsung Finder** (`com.samsung.android.app.galaxyfinder`) or One UI App Drawer Search bar below (never opens Play Store).
- `"start a stopwatch"` / `"start a 10-minute timer"` → opens **Clock** directly and starts the stopwatch or timer (never searches Google).
- `"draw bidoof"` / `"draw taj mahal"` / `"draw ferrari"` / `"draw a horse"` → matches **all 1,025 Pokémon (Gen 1–9)** via PokéAPI official artwork (even without saying "Pokémon"), or fetches crisp real pictures for almost anything else via Wikipedia (zero API key, disk-cached with vibrant glowing card borders). Say `"sketch cat"` / `"draw pokeball"` for smooth Bézier vector outlines, or `"draw 400 + 200 on the screen"` for glowing math cards.
- `"open WhatsApp and point at dad's chat"` → snaps the glowing **box** tightly to the exact live Accessibility bounds of Dad's chat row (never draws a random guessed box).
- `"save the images my dad sent me in WhatsApp to gallery"` (works in chats **and groups/albums**!) → lists visible `MediaImage` thumbnails, verifies header matches the sender/group, blocks accidental **Forward / Share / Send**, and runs **`save_whatsapp_image`** (auto-reveals hidden toolbar → top-right `⋮` **More options** → nested **More / More options** submenu → **Save**).
- `"show BDTS on the map"` → understands Indian railway codes & slangs (`BDTS` → Bandra Terminus, `NDB` → Nandurbar, `NK`/`NSK` → Nashik, `CSMT`, `LTT`, etc.) and launches Google Maps directly.
- `"nashik to ndb distance"` → asks your configured AI API first and displays the answer; falls back to Google Search with an animated box around the answer area.
- `"set a reminder for tomorrow at 10 pm"` → opens **Samsung Reminder**, taps the bottom bar, fills details, and completes multi-stage **Set / Done / Save / Tick (`✓`)** confirmation.
- `"remember I prefer Poweramp"` / `"forget Poweramp"` → manages persistent memories under **Settings → Memory**.
- `"open VidMate and download ..."` → forces high-res visual-first screenshots (`1080px`) + anti-repeat-tap guard to pick the exact video download tray icon instead of duplicate/ad download agents.
- `"open offline games and play the first game in easy mode and win the first match"` → falls back to **Samsung Finder** (`com.samsung.android.app.galaxyfinder`) if needed, and uses Vision AI multi-step control (`multi_tap` supported for Easter Eggs too).
- `"set continuous alarms from 4 am to 10 am with an interval of 5 minutes, repeating every day"` → creates all daily alarms automatically via Clock.
- `"open MovieBox and download <movie>"` → searches & downloads **1080p or lower**, checks **View Download**, and falls back to **Telegram X → iPopcorn bot** (1080p or lower, ≤ ~2 GB) if MovieBox fails.
- **Voice, Hindi & Wispr Flow**: pick **English (IN)**, **Hindi (हिन्दी)**, or **Auto** in **Settings**, or launch **Wispr Flow** (`com.wispr.flowapp`).
- **One UI Live Chip & Now Bar**: works even when the floating pill is OFF — displays live step progress (`3/60 • 4s`), active goal, expanded timestamped activity trail, and exact elapsed duration (live while running, frozen on completion).
- **Visuals Category (All Themes, Icons & Effects in One Place)**:
  - **8 Unified App & Widget Themes**: `Dynamic Tonal`, `Ocean Teal`, `Aurora`, `Lavender`, `Sage Mint`, `Warm Coral`, `Berry Rose`, and `AMOLED`.
  - **Card Colors**: live preview card + `Default`, `Accent`, `Gradient` (with dual-color preset swatches), and `Solid`.
  - **Material Expressive Logo & Icon Picker**: 6 switchable home-screen launcher icons (`Expressive`, `Ocean Teal`, `Lavender`, `Sage Mint`, `Sunset`, `AMOLED`) + 5 live-swappable floating pill icons (`Logo`, `Sparkle`, `Orbit`, `Crystal`, `Minimal G`).
  - **Effects & 11 Physics Background Animations**: `Outlines`, scrolling **Top App Bar Blur**, `Backdrop Glow`, `Lightweight Mode`, and 11 continuous delta-time physics animations (no loop breaks!) with smooth crossfade transitions, **device tilt & touch/drag reactivity** everywhere — including **3D wireframe polyhedra (`Shapes`)**, **forward warp-speed (`Space`)**, **slow peaceful crystal snowfall (`Snow`, no seasonal forcing)**, **organic metaballs (`Lava lamp`)**, `Circles`, `Rings`, `Mesh`, `Grid`, `Particles`, `None`, and `Random`.
  - **Fonts, ZIP Import, UI Scale & Restore Defaults**: pick `System`, `Comic Sans`, `Rounded`, `Serif`, `Mono`, `Condensed`, `Light`, or import any **`.zip` / `.ttf` / `.otf`** font pack, adjust **UI Scale** (`0.82×`–`1.24×`), or tap **Restore Visual Defaults**.
- **Security & App Lock (All Modes)**: lock Galaxy Agent on launch and background return with **Fingerprint Only** (Class-3 strong biometric, **no Face unlock**), **Face & Fingerprint**, **PIN Only** (4–8 digits), **Password Only**, or **3×3 Pattern Only** (salted SHA-256).
- **Power-User Developer Options (Locked behind Warning)**: unlock after confirming the warning dialog to check **Wireless Debugging** status, open system Wireless Debugging settings, save ADB `ip:port` + pairing port, run a live **Test TCP** check, and enable verbose node diagnostics.
- **Always-Internet Draw**: saying `"draw <anything>"` fetches real pictures from the internet first (all 1,025 Pokémon via PokéAPI → Wikipedia → Wikimedia Commons), falling back to vector/AI sketches only if offline or explicitly asked to `"sketch"`.
- **AI Custom Widgets**: describe a style & apps in plain English inside **Widgets** — renders multi-layered ambient glow orbs, specular glass sheen, and shortcuts integrated with **Google Apps** & **Samsung Apps**.

---

## 🛠️ Cloud Builds & Self-Updates

Every push to `main` runs [`.github/workflows/build.yml`](.github/workflows/build.yml) (JDK 17, persistent cached keystore signing), uploads `app-debug.apk` as an artifact, and publishes a versioned GitHub Release so installed apps can update **in place** without uninstalling.

> To sign releases with your own keystore, add `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` as repository secrets in GitHub Actions.

---

## ⭐ Support

If Galaxy Agent saves you time or inspires your own Android automation workflows, please **give this repository a star** ⭐ — it helps others discover the project!

Built with Kotlin, Jetpack Compose, Android AccessibilityService APIs, and Material 3.
