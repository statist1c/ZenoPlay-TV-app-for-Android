# ZenoPlay Tab

ZenoPlay Tab is a standalone touch app for Android tablets and phones running Android 6 or later. Its package is `com.zenoplay.tab`. The catalog, history and subtitle features are based on ZenoPlay TV 1.7.5. Local data stays separate from the TV app.

[Download ZenoPlay-Tab.apk](https://github.com/statist1c/ZenoPlay-TV-app-for-Android/releases/download/1.7.5/ZenoPlay-Tab.apk)

Use the bottom tabs to browse. Tap the magnifier for search or the sliders for settings and history. Swipe the shortcut row for more filters. During playback tap ☰ and swipe horizontally to reach additional controls.

<img src="docs/tablet.png" width="640" alt="Tablet home screen"> <img src="docs/phone.png" width="200" alt="Phone movie details">

## Build

Run the following command from this directory in PowerShell with JDK 17, Android SDK platform 35, Android build tools 35 and jsoup. Set the environment variable `ZENOPLAY_TAB_PASSWORD` through your local secret manager. Keep your signing key outside the source tree. The first build creates a new key if the supplied path is missing. Use the same key for future updates.

```powershell
./build.ps1 -AndroidJar $androidJar -BuildTools $buildTools -Jdk $jdk -Jsoup $jsoup -SigningKey $keyPath -Output ZenoPlay-Tab.apk
```

Upload **ZenoPlay-Tab.apk** alongside **ZenoPlay-TV.apk** under the shared version tag. The Tab updater accepts only its own filename and checks the package and signing certificate. Keep the two signing keys separate.

## Validation

Tested on an Android 13 emulator with tablet and phone display sizes. Checks included installation alongside TV, portrait and landscape layouts, touch navigation, BG Player startup, visible Bulgarian subtitles, the resume prompt and rotating during playback. Physical devices and other providers have not been verified.
