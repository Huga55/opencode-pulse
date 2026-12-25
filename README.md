# OpenCode Pulse

Android companion for OpenCode Manager. It shows projects, session history,
assistant activity logs, and notifies you when a response ends. When the desktop
explicitly enables prompt access for this phone, prompts are run by the desktop.
Optional Russian/English voice input fills an editable draft and never sends it
automatically. The app does not list project files.

Links to local project photos and videos in assistant replies (Markdown links,
image links, `file://` or `ocfile://` links, and bare media paths) open an in-app
full-screen viewer with pinch/double-tap zoom and video playback controls. When a
message contains several media items, swipe left/right or use the side arrows to
move between them; neighbors are preloaded from the disk cache. Media is cached
inside the app cache with a short freshness window, a 7-day expiry and a 200 MB
LRU cap. Images load progressively: a small preview appears immediately, then
the full-resolution original replaces it in the background without blocking
the viewer. Slow mobile/Tailscale transfers run with sensible socket timeouts,
prefer the last working desktop address, ask for missing byte ranges after a
drop and resume the partial download instead of starting over. Media is fetched
only from the paired desktop over the pinned TLS connection and only from the
selected project folder, never from arbitrary hosts or folders.

## Hidden waiting and background jobs

When an agent finishes a turn but a background job is still running (background
shell command, image/video generation, codemode or subagent), OpenCode keeps the
work in its background job list and wakes the agent when the result arrives
without spending tokens in between. OpenCode Pulse shows these jobs from
`/api/experimental/job` and `experimental.job.updated` in the session header,
session card and chat as “waiting for result”, so a session that is quietly
waiting is clearly distinguishable from a crashed one.

## Pairing

1. Put the phone and desktop on the same trusted Wi-Fi network.
2. In OpenCode Manager, open **Mobile sync** and choose **Start sharing**.
3. Scan the QR code, or enter the desktop address, temporary code, and certificate
   fingerprint in OpenCode Pulse.
4. The one-time pairing code expires after 60 seconds. The desktop can stop all
   connections or revoke an individual paired phone.

The desktop accepts pairing only while sharing is enabled. Pairing uses HTTPS and
the QR/manual fingerprint pins the desktop's self-signed TLS certificate. After
pairing, the app stores its device credential encrypted with Android Keystore.
The WebSocket protocol accepts prompt and device-rename commands. Prompt sending
is disabled for every new or re-paired phone until enabled individually on the
desktop after confirmation. The phone uses Android's available speech-recognition
activity for dictation; language can be switched between Russian and English.
Recognized speech is inserted into the draft and must be reviewed and sent
manually. No microphone permission is requested by OpenCode Pulse itself.

Android keeps a foreground connection while paired so session-completion
notifications can arrive while the app is in the background. Android may still
stop background work under battery or network restrictions; the app reconnects
when the service is restarted. The desktop must be running and both devices must
be on the same reachable network.
On Android 14 and newer, allow full-screen alerts from the prompt on the app's
home screen if you want session notifications to wake the display.

## Build locally

Install JDK 17 and Android SDK Platform 35, then run:

```powershell
.\gradlew.bat assembleDebug
```

The debug APK is written to `app\build\outputs\apk\debug\app-debug.apk`.

## Signed GitHub releases and updates

This project has its own GitHub repository and release stream. Create a signing
key once and keep it outside source control:

```powershell
keytool -genkeypair -v -keystore opencode-pulse-release.jks -alias opencode-pulse `
  -keyalg RSA -keysize 2048 -validity 10000
```

Add these Actions repository secrets:

- `ANDROID_KEYSTORE_BASE64` — base64-encoded keystore file
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

Every push to `master` builds a signed APK, increments the patch version from
the latest `vMAJOR.MINOR.PATCH` tag, and publishes a GitHub Release. Pushes to
other branches build a debug APK and store it as a workflow artifact. You can
also run the workflow manually with a specific version, or leave the version
blank to increment the latest patch version.
The app checks the latest release, downloads a newer APK, and opens Android's
system installer. Android always requires user confirmation to install a
sideloaded update; the user must also allow installs from this app once in system
settings.

The update endpoint defaults to `Huga55/opencode-pulse` in
`app\build.gradle.kts`. Change it before creating the separate repository if a
different owner or repository name is chosen.
