# Ultron AI v5.0 (Native Android Kotlin Upgrade)

Upgraded from `com.ultron.ai` v4.1.0 to **v5.0.0** (`versionCode = 5`, `compileSdk = 35`, `minSdk = 26`).

## What's New in v5.0
1. **Upgraded HUD & Chat Feed**: Live Neural Log showing conversation history, Type Command bar (for silent commands), Quick Action Chips (`Good Morning`, `Live News`, `Weather`, `Battery`, `Torch`, `Screenshot`, `Read Screen`), and instant `MUTE` button.
2. **Persistent AI Memory + Gemini Helium / 3.8 Flash**: Conversation history is saved across restarts (up to 16 turns, clearable anytime via UI or `"memory clear karo"`), with live Google Search grounding and Free Live Web GK fallback.
3. **New Voice & Hands-Free Controls**: Voice Tone Presets (`Deep Ultron`, `Balanced`, `Fast Tactical`), persistent male voice selection, and Continuous Follow-Up listening toggle.
4. **New Phone Automation Commands**:
   - **Smart Routines**: `"Good morning"` (Time + Battery + Live Weather + Top India News), `"Good night"` (Vibrate + Low Brightness)
   - **Accessibility Controls**: `"Screenshot lo"`, `"Screen lock karo"`, `"Notification kholo"`, `"Quick settings kholo"`
   - **Media Controls**: `"Gaana bajao"`, `"Pause karo"`, `"Next song"`, `"Pichhla gaana"`
   - **SMS & Quick Notes**: `"SMS Rahul Hello"`, `"Note likho kal 10 baje meeting"`, `"Mere notes padho"`
   - **Upgraded Floating Orb**: Shows live floating captions above the orb and long-press to mute immediately.

## Mobile APK Build (No PC Needed via GitHub Actions)
1. Unzip this project and push/upload all files (including `.github/workflows/build-apk.yml`) to a GitHub repository.
2. Open the **Actions** tab on GitHub → run **Build Ultron AI v5.0 APK**.
3. Download the artifact **`Ultron-AI-v5.0-debug-apk`** and install `app-debug.apk` directly over v4.1.0.
