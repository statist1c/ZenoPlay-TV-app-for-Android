# ZenoPlay TV & ZenoPlay Tab

Choose the Android app for your device. Both use a Bulgarian interface and share a release page. Each app keeps its own history, settings and updates.

| App | Devices | Download 1.7.5 |
| --- | --- | --- |
| ZenoPlay TV | Android TV and Google TV with a remote | [ZenoPlay-TV.apk](https://github.com/statist1c/ZenoPlay-TV-app-for-Android/releases/download/1.7.5/ZenoPlay-TV.apk) |
| ZenoPlay Tab | Android tablets and phones with touchscreens | [ZenoPlay-Tab.apk](https://github.com/statist1c/ZenoPlay-TV-app-for-Android/releases/download/1.7.5/ZenoPlay-Tab.apk) |

## ZenoPlay Tab

[Source, build instructions and phone preview](tablets/README.md)

Rotate the screen to reflow the posters. Tap the menu in the upper left during playback to open the controls. Swipe across the controls for subtitles and settings on narrow screens.

![ZenoPlay Tab on an Android tablet emulator](tablets/docs/tablet.png)

## Version 1.7.5 · Home screen rows

[Download TV APK 1.7.5](https://github.com/statist1c/ZenoPlay-TV-app-for-Android/releases/download/1.7.5/ZenoPlay-TV.apk)

New arrivals fill the last row of Movies and Series separately before starting another row. Existing posters stay in place while other sources load. Only the final row of each section can have empty spaces.

## Version 1.7.4 · Byse remote fallback

[Download signed APK 1.7.4](https://github.com/statist1c/ZenoPlay-TV-app-for-Android/releases/download/1.7.4/ZenoPlay-TV.apk)

On the Byse resume dialog press **← Continue** or **→ Start over**, then **OK**. When the WebView does not report the dialog, these keys mark the expected button positions before playback starts. Check the outline before confirming. **Back** cancels the fallback marker and **↑** opens the menu. Tested with a simulated two-button layout on Android TV, including a disabled dialog bridge. Actual TV scaling may differ.

## Version 1.7.3 · Byse remote controls

[Download signed APK 1.7.3](https://github.com/statist1c/ZenoPlay-TV-app-for-Android/releases/download/1.7.3/ZenoPlay-TV.apk)

On the Byse **Continue watching?** dialog, use **← Continue** or **→ Start over**, then press **OK**. A turquoise outline marks the selection. If your WebView cannot detect the dialog, the pointer remains available in the player menu. Both choices were tested with a simulated dialog on the Android TV emulator.

## Version 1.7.2 · Byse playback

[Download signed APK 1.7.2](https://github.com/statist1c/ZenoPlay-TV-app-for-Android/releases/download/1.7.2/ZenoPlay-TV.apk)

For Byse movies, ZenoPlay opens the original movie page and selects its player automatically. If the provider asks for human confirmation, press OK on the visible play button. The Android TV emulator reached that prompt on VsichkiFilmi. Playback beyond the prompt and Filmi9 remain unverified.

## Version 1.7.1 · Smart Engine Update

This patch restores Byse embed links listed by Filmi9 and VsichkiFilmi. Identical player URLs appear once. Provider availability and playback can vary.

[Previous APK 1.7.1](https://github.com/statist1c/ZenoPlay-TV-app-for-Android/releases/download/1.7.1/ZenoPlay-TV.apk) · [Подробен отчет и ограничения](docs/SMART-ENGINE.md) · [Проверка на Android TV и Fire TV](docs/TV-CHECKS.md)

Open **Настройки → Интелигентни функции → Статистика и научени предпочитания** for local playback statistics. The numbered player grid separates observed reliability from optional personal quality ratings. A confirmed 404 or 410 for a selected player document hides that entry for six hours. **Обнови наличността** clears these entries for the title and reloads the list.

Use **⚙ → Интелигентни функции** during playback for title-specific options. Manual masking, external subtitle timing memory and Bulgarian subtitle narration are experimental and off by default. Narration requires an installed offline Bulgarian voice. There is no automatic speech translation, OCR or audio normalization. No AI models are bundled or downloaded. Physical TV tests for 1.7.1 are pending. Hardware reports below refer to previous versions.

## Catalog

- **Начало**, **Филми** and **Сериали** combine results from [ZenoPlay](https://zenoplay.to/), [Filmi9](https://filmi9.com/), [Filmizip](https://filmizip.com/) and [VsichkiFilmi](https://vsichkifilmi.net/). Pages load on demand. Search uses the first three sources. VsichkiFilmi still contributes catalog entries and known matches. Selected genres combine all four sources. The collection index and year results also include Filmizip. TOP uses matching entries from the year catalog.
- The app matches titles by type, year, title or matching artwork, and checks TMDB IDs when available. It combines matching seasons and episodes and removes repeated players. Different translations or release years can still cause separate entries.
- **BG Player** has priority when available. Other options follow the quality stated by the provider. Unlabelled streams have no guaranteed resolution. Recognized **CAM** recordings come last.
- New sources use the in-app player with popup restrictions and a filter for known advertising domains. Embedded ads, verification prompts and provider restrictions can still occur. Availability depends on each site and the TV’s WebView.
- A New Year background adds teal and gold fireworks while keeping the original colors.

## Features

- Browse movies and series in a poster grid, or explore genres and collections. Use **Филми по години** or **Сериали по години** to browse by the year shown under each poster. Choose 4, 6 (default) or 8 rows under **Настройки → Размер на каталога**. Page numbers show recently discovered pages.
- Search by title and rerun up to 20 recent searches saved on the TV. On a series page, browse seasons from left to right and pick an episode to see its players.
- Browse **ТОП Заглавия** by year. The list uses TMDB popularity and viewer ratings and shows matching movies available in ZenoPlay.
- Open **Trailer** on the right of a movie page to watch its trailer in the app, where YouTube allows embedding.
- Resume a previously watched title or start it from the beginning. Progress is stored on the TV for supported embedded players.
- Choose a provider on the detail screen to open its player full-screen. Supported providers start automatically after you select a player, resume, or start over.

## App preview

![ZenoPlay TV 1.6.0 home screen on Android TV](docs/home-preview.png)

## Tested on a TV

I tested ZenoPlay TV on my Daewoo running Android TV 14, and it works great with the original remote.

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

Download the signed APK from the [latest GitHub release](https://github.com/statist1c/ZenoPlay-TV-app-for-Android/releases/latest).

The app supports Android TV and Google TV devices running Android 6.0 or later. Copy the APK to the TV and open it with a file manager, or install it with ADB.

```powershell
adb install -r ZenoPlay-TV.apk
```

Open **ZenoPlay TV** from the TV's apps screen. Use the D-pad to browse, OK to select, and Back to return.

## Amazon Fire TV Cube (3rd generation)

The same APK supports the Android 9 (API 28) baseline used by Fire OS 7. To sideload over the local network, enable ADB Debugging under **Settings → My Fire TV → Developer Options**, then connect and install from your computer.

```powershell
adb connect <cube-ip>:5555
adb install -r ZenoPlay-TV.apk
```

Accept the ADB authorization prompt on the Cube if it appears. Open **ZenoPlay TV** from your apps. During playback, the Fire TV remote's **Menu (☰)** button opens the controls. The D-pad and Play/Pause, Rewind, and Fast Forward buttons use the standard Fire TV key events. Provider control support depends on the installed WebView and the selected video provider.

**Tested on hardware.** I tested ZenoPlay TV on my Amazon Fire TV Cube (3rd generation) running Fire OS 7 and confirmed it works.

## Playback with a TV remote

- Use the gear at the right of the playback bar to enable the clock, show an estimated finish time, or choose video quality.
- Press OK on the playback screen to start or toggle playback. Press any arrow to show the app controls, then use Left and Right to select a control.
- The remote's Play/Pause, Stop, Rewind, and Fast Forward keys control supported embedded players. Rewind and Fast Forward seek by 10 seconds.
- Choose **Качество** in the top playback bar to see the resolutions reported by a supported player. For some providers, the button opens their own quality menu.
- If playback freezes, supported players attempt one automatic reload from the last reported position. Use **↻** in the control bar to reload manually, including when audio cuts out.
- For a provider's own captions, audio, quality, or other controls, open **Опции на плеъра**. Move the cursor with the arrows, press OK to click, and press Back to leave cursor mode.
- During movie playback, **Субтитри** looks up Bulgarian tracks in SAB, SubsUnacs, SubtitleDB, and SubsBG. Choose the release that matches your video. While an external track is active, ZenoPlay hides supported provider captions and restores them when you choose **Изключи външните субтитри**. External tracks require a compatible WebView and player.
- If WebView lacks playback features, ZenoPlay shows an update prompt on the first player open per app session. Use **Не показвай отново** to hide it or **Настройки → Проверявай WebView при отваряне на плеъра** to re-enable the check.
- The Prime Video shortcut is controlled by the TV firmware. A TV button remapper can use it as a ZenoPlay TV shortcut if the firmware exposes the button.

## Settings

**История** keeps up to 50 titles with total watched time and last position for supported players. **Промени** is the in-app version history.

## GitHub updates

Open **Настройки → Обновявания** on the home screen to check immediately. Use **Опции за обновяване** to control the startup check or opt into prereleases. The updater checks the repository's published GitHub Releases and prompts before downloading a newer APK. Android asks for installation confirmation.

To publish an update, increase both manifest version fields and attach the APK to a published release with a matching tag such as `v1.0.1`. Use `ZenoPlay-TV.apk` as the asset name and sign it with the same key as the installed app. Mark preview builds as prereleases. A source commit on `main` alone does not trigger an update.
