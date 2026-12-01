# Artu desktop (Windows 1.13) → Artu for Android 1.0.0

**Done** = works like on the PC. **Done, Android limits** = works, but Android changes how (explained).
**Not possible** = Android does not allow it to an ordinary app, or it would break a safety rule (explained).
**Not in 1.0** = possible on Android, left for a later version.

## Chat window and look

| Desktop feature | Android | Notes |
|---|---|---|
| Chat with Artu's orb face (happy / sad) | Done | Same face, drawn from the same shapes as `face.py`; it looks sad after an error. |
| Several chats (new, go back, rename, delete) | Done | Each chat keeps its own conversation. |
| Attach files (paperclip, drag and drop) | Done, Android limits | Paperclip, plus **Share → Artu** from any app (Gallery, WhatsApp, Files...). No drag and drop on a phone. |
| Files Artu makes shown under the answer (Open, Folder) | Done, Android limits | **Open** and **Share** (Android has no dependable "show in folder" for other apps). Pictures show a preview. |
| Several requests at once (1 to 3, each answer tagged) | Done | Settings → Smarter. Screen actions take turns. Stop stops everything. |
| Token meter per answer, daily total per brain | Done | Settings → Smarter. |
| Plan card, question card, yes/no card | Done | |
| Floating orb | Done | Optional; needs "Display over other apps". |
| Tray icon and Ctrl+Alt+Space shortcut | Done, Android limits | Replaced by: default-assistant gesture (long-press power/home), Quick Settings tile "Talk to Artu", home-screen widget, long-press app shortcut. |
| Local web page to talk to Artu (`webui.py`) | Not in 1.0 | Not needed: Artu itself is on the phone. |
| Start with Windows | Done, Android limits | Reminders come back after a restart. "Hey Artu" restarts when Artu is next opened: Android 14 forbids starting the microphone from boot. |
| English / French screen | Done | Settings → Language (or the phone's language), Android 13 per-app language too. |
| Welcome steps (terms, brain, permissions) | Done | 5 steps, each skippable. |

## Voice

| Desktop feature | Android | Notes |
|---|---|---|
| Push to talk | Done | Mic button, assistant gesture, tile, widget, shortcut. |
| "Hey Artu" wake word | Done, Android limits | Off by default. A foreground service with a visible notification listens with Android's speech recognizer; it uses more battery and some phones beep each time it restarts. Pauses while Artu speaks. |
| Follow-up without the name | Done | "thanks" / "merci" closes it. |
| "Artu, stop" / Stop button | Done | The red Stop button stops every running request; "stop" works by voice too. |
| Understanding fast / balanced / accurate (Whisper on the PC) | Done, Android limits | Android's own recognizer (Google) does the listening; there is no model choice. |
| English and French, reply in the language used | Done | Voice per language (Text-to-speech); install the French voice in Android if missing. |
| Voice replies on/off, voice choice, speed, test | Done | Long answers start speaking before they are finished (streaming). |
| Say "yes" / "no" to a confirmation | Done | "yes, go ahead, oui, d'accord" / "no, non, stop". Only a clear yes approves. Can be switched off. |
| Change the name Artu answers to | Done | Settings → Voice. |
| Default digital assistant | New on Android | Artu can replace Google's assistant (VoiceInteractionService). |

## Brains

| Desktop feature | Android | Notes |
|---|---|---|
| HFA free brain (relay) | Done | Same relay protocol (`/api/activate`, then `/api/brain/v1` with the activation token, models "main"/"quick"). |
| Your own keys: Claude, DeepSeek, Gemini, OpenAI, Groq, Cerebras, Mistral, OpenRouter, xAI, Meta, custom | Done | Keys encrypted with the Android Keystore (AES-GCM), never in the APK. |
| Claude Code subscription brain | Not possible | It needs the Claude Code program running on a PC. Use a Claude API key instead. |
| Local brain (Ollama) | Done, Android limits | Ollama runs on your PC; Artu reaches it over Wi-Fi (`http://192.168.x.x:11434`, start Ollama with `OLLAMA_HOST=0.0.0.0`). |
| Test, model list, order, fallback to the next brain, plain error messages | Done | |
| Pictures to brains that can see (per-brain switch) | Done | |
| Smart routing, fast model, escalation to the strongest brain | Done | Settings → Smarter. |
| Pro licence for the relay / Store | Done | Settings → Skills Store. |

## The agent (how Artu thinks)

| Desktop feature | Android | Notes |
|---|---|---|
| Agent loop with tools, parallel read-only steps, repeat guard | Done | Ported from `agent.py` / `kernel.py`. |
| Instant commands, no brain, offline (EN + FR) | Done, Android limits | Time, date, volume, brightness, media keys, lock, battery, screenshot, alarms, timers, calls, search, open app/site, Wi-Fi/Bluetooth/airplane/dark mode/hotspot (see "Phone settings"). |
| Long conversations summarised | Done | |
| Plan first for big jobs | Done | |
| Self-check after each step, never "done" when nothing was done | Done | |
| Learns from mistakes (lessons) | Done | "What have you learned?", Settings → Smarter. |
| Shortcuts from repeated requests (routines) | Done | |
| Advice after a task | Done | |
| Offline queue (runs when internet comes back) | Done | |
| Undo the last request's file changes | Done | "undo that" / "annule". |
| Sub-agents (research, several at once) | Done | Web pages are read in a research mode with no phone tools. |
| Reply language line, token saving on old steps | Done | |
| Background jobs (`start_job`, `job_status`) | Done, Android limits | Requests already run side by side, and downloads continue in Android's download manager. No separate job list. |
| Test bench (`--bench`) | Not in 1.0 | The 78 automatic checks run on GitHub instead. |
| `--doctor` | Done, Android limits | Replaced by **Test** on each brain and the live permission list. |

## Phone / PC control

| Desktop tool | Android | Notes |
|---|---|---|
| `open_app` | Done | Checks the app really opened. |
| `close_app`, `is_app_running`, `list_windows`, `focus_window`, `window_control` | Not possible | Android does not let an app see or close other apps' windows. Artu can go Home, Back or to Recents. |
| `type_text`, `press_keys`, `click`, `scroll`, `wait` | Done, Android limits | Through Accessibility: tap by text or number, type into a field, scroll, back/home/recents/enter. Never in password fields, never in banking, mobile money or password apps. |
| `screenshot` / `save_screenshot` | Done, Android limits | Through Accessibility on Android 9+ (saved by Android in Pictures/Screenshots). Letting the brain look at the screen needs Android 11+. |
| `set_radio` Wi-Fi / Bluetooth, airplane, camera, dark mode | Done, Android limits | Android 10+ forbids apps to switch these directly. Artu flips the Quick Settings tile through Accessibility, or opens the right switch panel for you to press. |
| Wi-Fi: connect to a known network; Bluetooth: list devices | Not possible | Android 10+ only lets you choose networks yourself; Artu opens the panel. |
| `set_volume`, `set_brightness`, `media_control` | Done | Brightness needs "Change system settings". |
| Do Not Disturb | Done | Needs DND access. |
| `open_settings` | Done | Many pages by name. |
| `power` (lock, shutdown, restart, sleep) | Done, Android limits | Lock and the power menu work; turning off or restarting needs your own press (Android rule). |
| `clock` (set the time from the internet) | Not possible | Android sets the time itself; Artu opens Date & time settings. |
| `system_info` | Done | `device_info`: battery, storage, memory, network, Android version. |
| `run_command`, `run_python`, own plugins (`p_*.py`) | Not possible | Android has no shell for apps, and Artu never runs code. |
| `winget`, `run_installer`, `update_all` | Done, Android limits | `install_apk` hands an APK you chose to Android's installer after your yes; `uninstall_app` uses Android's dialog. App updates are the Play Store's job (Artu can open it). |
| `security_check` (Defender, daily) | Not possible | Apps cannot scan other apps on Android; Google Play Protect does that. |
| MCP connections | Not possible | MCP servers are programs (Node.js) that a phone cannot run, and Artu never runs code. |
| Helpers (your n8n webhooks) | Done | Settings → Smarter → Helpers. https, or http on your own Wi-Fi. Asks before the first call. |
| Phone notifications through ntfy (`notify_phone`) | Done, Android limits | Not needed: Artu is on the phone, its `notify` tool shows a normal notification. |
| Calls, SMS, WhatsApp, Telegram | New on Android | Always asks first. WhatsApp and SMS: Artu shows the exact message, and sends it only after your yes (without Accessibility for WhatsApp, or the SMS permission, the chat opens with the text ready and you press Send). Telegram: opens the chat with the text ready. |
| Read notifications ("what did Paul send me?") | New on Android | Needs Notification access; one-time codes are hidden. |
| Alarms, timers, calendar events, contacts | New on Android | Through the Clock, Calendar and Contacts apps. |
| Reminders and repeating tasks | Done, Android limits | Reminders ring on time (exact alarms). A scheduled *job* ("every morning read me the news") shows a notification; tap it to run it, because Android limits work in the background. |

## Files

| Desktop feature | Android | Notes |
|---|---|---|
| Find, read, write, copy, move, rename, new folder | Done, Android limits | Full access needs "All files access"; without it, attached files and Artu's own folders work. |
| Delete to the Recycle Bin | Done | Artu's own trash (restorable), always asks first. |
| Zip / unzip (safe paths only) | Done | |
| Tidy a folder (by type, date, numbering), undo | Done | Shows the plan, asks, never deletes. |
| Exact text edits, search inside files (text, Word, PDF) | Done | |
| Read documents (Word, Excel, PowerPoint, PDF) | Done | PDF text extraction plus `render_pdf` to look at scanned pages. |
| Download a file (500 MB limit) | Done | Into Download/Artu, through Android's download manager. |
| Download videos from sites (`download_media`, yt-dlp) | Not possible | yt-dlp is a separate Python program. Direct file links work; "what can I download from this page?" works. |
| `word_write_document` (types into Microsoft Word) | Done, Android limits | Artu writes the `.docx` file itself; open it in Word, WPS or Google Docs. |
| Office files: Word, Excel (with totals), PowerPoint | Done | Same writers as the desktop (no Office needed). |
| Clipboard | Done, Android limits | Android 10+ only lets an app read the clipboard while it is on screen. |

## Pictures, video, sound

| Desktop feature | Android | Notes |
|---|---|---|
| Look at a picture | Done | With a brain that can see. |
| Edit pictures (resize, crop, rotate, flip, convert, compress, brightness, contrast, text) | Done | Always a NEW file. |
| Create a picture | Done | Needs a Gemini or OpenAI key. |
| Charts (bar, line, pie) | Done | |
| Video: length/size, trim, mute, take out the sound, pictures from a video, GIF | Done | Android's own Media3 engine; GIF with Artu's own encoder. |
| Video: convert to other formats, make smaller, join two videos | Not in 1.0 | Android has no FFmpeg; possible later with Media3. |
| Sound: cut a song, convert to MP3 | Done, Android limits | Cutting and taking out the sound work (AAC `.m4a`); Android has no MP3 encoder. |
| Write down what is said (transcription) | Done, Android limits | Needs a free Groq key or an OpenAI key; the free HFA brain has no transcription service yet. |
| VLC control | Done, Android limits | `media_control` works with any player (VLC for Android included); `open_file` plays a video. |
| Browser control (Edge/Chrome DevTools) | Done, Android limits | Artu reads pages itself (`web_fetch`, `web_search`) and can tap in Chrome through Accessibility. It never types passwords. |

## Memory, skills, community

| Desktop feature | Android | Notes |
|---|---|---|
| Remember / recall / forget, words to learn | Done | |
| Plans with dates and reminders | Done | |
| Skills (built-in) and the signed Skills Store | Done | Same Ed25519 check and the same public key as the desktop. Skills are text, never code. |
| Your own skills (`.md` in the data folder) | Not in 1.0 | Artu's data folder is private on Android. |
| Gmail: sort, label, draft replies | Not in 1.0 | Needs a Google Cloud sign-in set up for Android. Artu can share files to Gmail and read Gmail notifications. |
| Activation, feedback, update check | Done | Updates come from `updates/artu-android.json`. |
| Opt-in usage counts | Done | Off by default, and no address is set in this copy, so nothing is ever sent. |

## Safety

| Desktop feature | Android | Notes |
|---|---|---|
| Ask before deleting, installing, sending, calling, money/accounts | Done | Card plus voice yes/no. |
| "Ask before every action" mode | Done | Settings → Privacy. |
| Emails/pages cannot give orders | Done | Research mode has no phone tools; notifications and helper answers are marked as information. |
| Keys encrypted | Done | Android Keystore, backups off. |
| Never types passwords; blocked apps | Done | Built-in list (banks, mobile money, payment, password managers) plus your own list. |
| Activity log | New on Android | Settings → Privacy → Activity log. |
