# ZenoPlay TV

ZenoPlay TV is an Android TV and Google TV app for browsing the live [ZenoPlay catalog](https://zenoplay.to/) with a remote. The interface is in Bulgarian.

- Browse movies and series in a poster grid, or explore genres and collections.
- Search by title and open series by season and episode.
- Choose a ZenoPlay provider on the detail screen and open its player full-screen. Playback and player controls depend on the provider.

## Build on Windows

Install JDK 17, Android SDK Platform 35, and Android SDK Build-Tools 35.0.0. Download [jsoup 1.18.3](https://repo.maven.apache.org/maven2/org/jsoup/jsoup/1.18.3/jsoup-1.18.3.jar).

Run this from the repository root, replacing the placeholder paths with your own.

```powershell
.\build.ps1 -AndroidJar '<sdk>\platforms\android-35\android.jar' `
    -BuildTools '<sdk>\build-tools\35.0.0' -Jdk '<jdk-17>' `
    -Jsoup '<path>\jsoup-1.18.3.jar' -SigningKey '.\tv-signing.jks'
```

The script builds and signs `ZenoPlay-TV.apk` and verifies its signature. Keep the signing key in a safe place. Installing an update over an existing copy requires the same signing key.

## Install on a TV

The app supports Android TV and Google TV devices running Android 6.0 or later. Copy the APK to the TV and open it with a file manager, or install it with ADB.

```powershell
adb install -r ZenoPlay-TV.apk
```

Open **ZenoPlay TV** from the TV's apps screen. Use the D-pad to browse, OK to select, and Back to return.
