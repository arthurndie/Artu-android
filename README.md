# Artu for Android 1.0.0

Artu is HFA Tech's voice assistant, now on your phone. You talk or type ("open WhatsApp and tell Mum I'm on my way",
"make an Excel file of my shop sales", "tidy my Download folder", "remind me at 6 pm to call Paul") and Artu does it,
asking you first before anything risky. It speaks and understands **English and French**, and its whole screen can be
switched between the two.

This folder is the full source code (Kotlin, Jetpack Compose). It is a normal Android Studio project.

- `core/`: Artu's brain logic in plain Kotlin (no Android code): the agent loop, the AI brain formats, the quick
  commands in English and French, files, Office documents, signed skills, reminders, memory. It is tested with 78
  automatic checks.
- `app/`: everything that needs Android: the chat screen, voice, the phone tools (apps, settings, messages, screen
  actions, notifications, media), the default-assistant service, the tile, the widget, Settings.

What Artu can and cannot do compared with the Windows version is listed in **FEATURES.md**.

---

## 1. Get the APK for free with GitHub (no PC power needed)

GitHub builds the app for you on its own computers. You only need a free GitHub account.

1. On github.com, press **New repository**. Name it, for example, `artu-android`. Choose **Private**. Create it.
2. Upload the project: on the new repository page press **uploading an existing file**, then drag in **everything
   inside** the `ArtuAndroid` folder (including the hidden `.github` folder and `gradle/wrapper/gradle-wrapper.jar`).
   Press **Commit changes**.
   (With Git on a PC it is: `git init`, `git add .`, `git commit -m "Artu 1.0.0"`, `git remote add origin ...`, `git push -u origin main`.)
3. Open the **Actions** tab. The workflow **Android build** starts by itself on every upload. Wait until the circle
   turns into a green tick (about 5 to 10 minutes the first time).
4. Click the finished run. At the bottom, under **Artifacts**, download **Artu-debug-apk**. It is a `.zip` that
   contains `app-debug.apk`.
5. Send `app-debug.apk` to your phone (USB cable, Telegram "Saved messages", Google Drive...).

If the run shows a red cross, click it and open the step that failed: the message says why (for example a test that
did not pass). The debug APK is fine for your own phone. For giving Artu to other people, make a signed release (part 5).

## 2. Build it with Android Studio (on a PC)

1. Install Android Studio (Ladybug 2024.2 or newer).
2. **File → Open** and choose the `ArtuAndroid` folder. Let it "sync" (it downloads Gradle and the libraries the first
   time; that needs internet and some patience).
3. Plug in your phone with USB debugging on (Settings → About phone → tap **Build number** 7 times → Developer options →
   **USB debugging**), choose it at the top and press the green **Run** button.

From a terminal the same build is `./gradlew :app:assembleDebug` (Windows: `gradlew.bat :app:assembleDebug`). The APK
lands in `app/build/outputs/apk/debug/`.

The project uses Gradle 8.14.3 (downloaded by the wrapper), the Android Gradle Plugin 8.7.3, Kotlin 2.1.21 and Java 17.
Android Studio brings its own Java.

## 3. Install it on your phone (Infinix X6886 / XOS)

1. Open `app-debug.apk` on the phone. Android asks to allow installing from that app (Files, Telegram...): allow it,
   then press **Install**.
2. Open **Artu**. The welcome steps ask for your language, your brain and the important permissions. You can skip any
   of them and come back later in **Settings → Permissions**: each line says why Artu needs it, has a button that opens
   the right Android screen, and shows live whether it is granted.

Permissions, in the order worth giving them:

| Permission | Why | If you say no |
|---|---|---|
| Microphone | To hear you | You can still type |
| Notifications | Reminders, and to show when the mic is on | No reminder pop-ups |
| Accessibility (screen actions) | Tap, type and scroll in other apps for you, flip Wi-Fi/Bluetooth in Quick Settings, lock, screenshots | Artu opens the right screen and you press the switch |
| Notification access | "What did Paul just send me?" | Artu cannot read your messages |
| All files access | Find, tidy, copy, edit your files | Attach files in the chat instead |
| Display over other apps | The floating orb, opening apps while Artu works | No floating orb |
| Change system settings | Brightness | No brightness control |
| Do Not Disturb access | DND on/off | Artu opens the DND screen |
| Contacts / Phone calls / Send SMS | Call and text people by name, after your yes | The dialer or SMS app opens with everything ready |
| Install apps | Hand an APK you chose to Android's own installer | No APK installs |
| Default digital assistant | Long-press power or home opens Artu, listening | Use the mic button, tile or widget |
| Ignore battery optimisation | XOS closes background apps very quickly | Reminders and "Hey Artu" can stop |

**"Restricted setting" (Android 13 and newer).** For an app installed from an APK, Android greys out Accessibility and
Notification access. Fix: Settings → Apps → Artu (or the **App info** button Artu shows) → the **⋮** menu at the top
right → **Allow restricted settings** → confirm. Then turn the switch on.

**XOS (Infinix) tips**, so Artu is not closed behind your back:
- Phone Settings → Apps → Artu → Battery → **No restrictions** (or the "Ignore battery optimisation" line in Artu).
- Phone Manager / "Auto-start management": allow Artu to **auto-start** (reminders come back after a restart).
- In Recents, pull down on Artu's card (or press the lock icon) to **lock** it so "Clean up" does not close it.

**Make Artu your assistant instead of Google's:** Artu Settings → Permissions → **Default digital assistant** → Open →
"Digital assistant app" → choose **Artu**. Then a long press on the power or home button opens Artu already listening.
(On some XOS versions the power button long-press is reserved for the power menu: use the home gesture, the Quick
Settings tile "Talk to Artu", or the home-screen widget.)

## 4. Using Artu

- **Brain.** Settings → Brains. The **HFA (free)** brain needs nothing but internet: press **Activate** once (type an
  activation key only if HFA gave you one). You can also add your own keys (Groq, Gemini, DeepSeek, OpenAI, Claude,
  Mistral, OpenRouter, xAI, Cerebras, Meta, any OpenAI-compatible server, or Ollama on your PC's Wi-Fi). Keys are
  stored **encrypted with the Android Keystore**, never in plain text. Each brain has **Test**, a model list and an
  order: if the first brain fails, the next one answers. A free Groq key also unlocks voice-note transcription.
- **Talking.** The mic button in the chat, the long-press assistant gesture, the Quick Settings tile, the widget, or
  "Share" from another app. "Hey Artu" hands-free listening is in Settings → Voice; it is **off** by default because it
  keeps the mic on (a notification shows it) and uses battery. After a spoken answer, Artu keeps listening a moment
  for a follow-up; "thanks" / "merci" closes it. Say "stop" or press Stop to cut Artu off.
- **Yes / no by voice.** Before deleting, sending, calling, installing or anything with money or accounts, Artu shows a
  card, says what it wants to do and listens: "yes", "go ahead", "oui", "d'accord" approve; "no", "non", "stop" refuse.
  Only a clear yes counts. The buttons always work too.
- **Several at once.** Ask something new while Artu is busy: up to 3 requests run together (Settings → Smarter). Each
  answer is tagged with its request.
- **Files.** Every file Artu makes appears under the answer with **Open** and **Share**. Deleted files go to Artu's
  trash first, and "undo that" / "annule" puts back the changes of your last request.
- **Language.** Settings → Language switches the whole screen between English and French (or follows the phone).
  Artu answers in the language you used.

## 5. A signed release APK (for giving Artu to others)

A release APK must be signed with **your** keystore (your digital stamp). The keystore never goes into the code: it
lives only in your repository's encrypted **Secrets**, and the workflow deletes its copy after use.

1. Make a keystore once, on any PC with Java (Android Studio includes it):
   ```
   keytool -genkeypair -v -keystore artu-release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias artu
   ```
   Choose a strong password and **keep the file and the password safe**: every future update must be signed with the
   same keystore, or phones will refuse to update.
2. Turn it into text:
   - Linux / macOS: `base64 -w0 artu-release.jks > artu-release.txt` (macOS: `base64 -i artu-release.jks -o artu-release.txt`)
   - Windows PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("artu-release.jks")) > artu-release.txt`
3. On GitHub: your repository → **Settings → Secrets and variables → Actions → New repository secret**, four times:

   | Name | Value |
   |---|---|
   | `ARTU_KEYSTORE_BASE64` | the whole content of `artu-release.txt` |
   | `ARTU_KEYSTORE_PASSWORD` | the keystore password |
   | `ARTU_KEY_ALIAS` | `artu` (the alias you chose) |
   | `ARTU_KEY_PASSWORD` | the key password (the same as the keystore password if you pressed Enter) |

4. Publish a version: change `versionName` (and raise `versionCode`) in `app/build.gradle.kts` and push to `main`:
   a new version number is published by itself (you can also push a tag such as `v1.0.1`, or use
   **Actions → Android release → Run workflow**).
   GitHub builds it, signs it with your key and publishes the release `v1.0.1` with `Artu-Android-1.0.1.apk` and its
   `.sha256` fingerprint, ready for the website. Then delete `artu-release.txt` from your PC (keep the `.jks` safe).
   Without the four secrets, the same workflow publishes the tested debug build as a **beta** instead.

To build a signed APK on your own PC instead, set the same four values as environment variables
(`ARTU_KEYSTORE_PATH` pointing at the `.jks` file instead of the base64 one) and run `./gradlew :app:assembleRelease`.
Without them, the release build is simply left unsigned.

Note: a debug APK and a release APK have different signatures. To switch from one to the other, uninstall the first.

## 6. Tests

- With Gradle: `./gradlew :core:test` (GitHub runs it on every push).
- Without Gradle, with only a Kotlin compiler: `KOTLINC=/path/to/kotlinc/bin/kotlinc bash scripts/run-core-tests.sh`.
  It prints each check and the total (78 checks: brain formats, quick commands EN/FR, language detection, routing,
  self-check, Ed25519 signatures and signed skills, Excel/Word/PowerPoint files, GIF encoder, folder tidying, the
  website protocol, helpers, the agent loop with pretend brains, memory stores).

## 7. Privacy and safety, in short

- No API key is ever inside the app or the code. You type keys in Settings; they are encrypted on the phone.
- No hidden tracking. Usage counts are opt-in, off by default, and switched off completely in this copy (no address
  to send them to). Feedback is only sent when you press Send in Settings → About.
- Artu never downloads and runs code. Skills from the HFA Store are signed text, checked with the same Ed25519 key as
  the desktop app. Downloaded APKs are only handed to Android's own installer after your yes.
- Artu never types passwords and never acts inside banking, mobile money, payment or password-manager apps (a built-in
  list, plus your own in Settings → Privacy). One-time codes in notifications are hidden from the brain.
- Settings → Privacy → **Activity log** shows every action Artu took.
- Web addresses: https only; plain http is allowed only to your own Wi-Fi network (an Ollama or n8n on your PC).
- Android backups of Artu's data are switched off, so keys and chats do not leave the phone.

## 8. If something does not work

- **"No brain is working"**: Settings → Brains → **Test**; the message says why in plain words (wrong key, no credit,
  model not found, no internet).
- **The mic does not react**: check the Microphone permission, and that a speech service is installed
  (Google app / "Speech Services by Google"). You can always type.
- **French voice sounds English**: phone Settings → System → Languages & input → Text-to-speech → install French.
- **Accessibility switch greyed out**: see "Restricted setting" in part 3.
- **Reminders arrive late or not at all**: battery optimisation and auto-start, part 3.

## 9. For the HFA website (publisher notes)

- The app checks `https://hfatech.pages.dev/updates/artu-android.json` once a day:
  `{"version": "1.0.1", "notes": "What changed", "url": "https://hfatech.pages.dev/apps/artu/"}`. Until that file
  exists, nothing is shown.
- The free brain uses the same relay as the desktop (`/api/activate`, `/api/brain/v1`). The app reports itself as
  system `Android 14` (or its version) when activating, so Android installs can be told apart in the admin page.
