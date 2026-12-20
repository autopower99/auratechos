# AuraCast Kiosk Browser APK (Android TV, LED Controller & Tablet Player)

Dedicated, zero-license, zero-ad Android Kiosk Browser built specifically for **AuraCast Command OS**.

Pre-configured Terminal URL:
`https://auracastos.ai.studio/?mode=terminal&kiosk=1`

---

## Key Capabilities
- **True Edge-to-Edge Immersive Fullscreen:** Hides Android status bar, title bar, and navigation bar completely.
- **Auto-Boot After Power Loss:** Launches automatically into fullscreen playback when the TV or Android controller powers back on.
- **Unattended Autoplay:** Video & BGM audio play immediately without any user touch or browser popups.
- **Network & Renderer Watchdog:** Auto-retries every 5 seconds on boot if Wi-Fi is still connecting, and auto-recovers if Android kills the WebView renderer.
- **Hidden Operator Controls:** Tap the **top-right corner 5 times** (or press **Menu / Info / F9** on a TV remote) to change Server URL, clear cache, or toggle Auto-Boot.
- **Universal Android Support:** Runs on Android 7.0+ (SDK 24+) TVs, LED controller boxes, tablets, and AOSP signage sticks—no Chrome or Google Play required.

---

## Option 1: Build the APK in the Cloud for Free (No Android Studio Required)
1. Create a private/public repository on **GitHub** and upload the contents of this folder.
2. Open the **Actions** tab -> select **Build AuraCast Kiosk APK** -> click **Run workflow** (or push to `main`).
3. Wait ~2 minutes, then download **`AuraCast-Kiosk-Browser-Release-APK`** from the workflow Artifacts.
4. Copy the `.apk` file onto a USB drive (or install via `adb install app-release.apk`) and install on any Android LED/LCD/TV.

## Option 2: Build Locally (Android Studio or Gradle CLI)
- **Android Studio:** Open this folder -> **Build -> Build Bundle(s) / APK(s) -> Build APK(s)**.
- **Command Line:** Run `gradle assembleRelease` (requires JDK 17 + Android SDK 34). Output will be in `app/build/outputs/apk/release/app-release.apk`.
