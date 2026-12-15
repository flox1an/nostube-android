# NosTube for Android

Native Android client for [Nostube](https://github.com/flox1an/nostube) (nostu.be): watch, create and share videos on [Nostr](https://nostr.com). Videos are signed NIP-71 events and the media lives on content-addressed [Blossom](https://github.com/hzrd149/blossom) servers, so there is no central video host.

## Features

- **Playback:** Media3 ExoPlayer for MP4 and HLS, quality selection, playback speed, chapters, WebVTT subtitles, double-tap seek, collapsible mini-player, Picture-in-Picture, background audio with media notification controls, offline downloads.
- **Shorts:** full-screen vertical feed (kind 34236) with neighbour preloading, looping and quick social actions.
- **Resilient delivery:** Blossom URL ladder with automatic failover between mirrors, disk cache for re-watching, Room cache so feeds open instantly.
- **Social:** NIP-22 comments, NIP-25 reactions, NIP-57 zaps (NWC and LNURL), subscriptions, channel pages, watch history, watch later, playlists.
- **Search:** relay NIP-50 search, local search and [Nostube Search](https://github.com/flox1an/nostube-search).
- **Accounts:** browse without signing in. Sign in with Amber (NIP-55) or an nsec (kept in Android Keystore-backed encrypted storage).
- **Create:** record or pick a video, edit it in the built-in Clip Studio, upload to Blossom and publish as a NIP-71 event.
- **Adaptive UI:** phone and tablet layouts, Material 3, dark and light themes.
- **Languages:** English plus 30 translations, see [Translations](#translations).

## Build

Requirements: JDK 17 and the Android SDK (API 37.2). Android Studio sets both up; for the command line, point `sdk.dir` in `local.properties` at your SDK.

```sh
./gradlew :app:assembleDebug      # build a debug APK
./gradlew :app:installDebug       # install on a connected device (app id be.nostu.android.debug)
./gradlew :app:testDebugUnitTest  # run unit tests
```

Minimum Android version is 8.0 (API 26).

See [ANDROID_RELEASE.md](ANDROID_RELEASE.md) for signed release builds and Zapstore publishing.

## Source

Public repository on Nostr Git: <https://gitworkshop.dev/npub1klr0dy2ul2dx9llk58czvpx73rprcmrvd5dc7ck8esg8f8es06qs427gxc/relay.ngit.dev/nostube-android>

```sh
git clone nostr://npub1klr0dy2ul2dx9llk58czvpx73rprcmrvd5dc7ck8esg8f8es06qs427gxc/relay.ngit.dev/nostube-android
```

## Translations

UI text lives in Android string resources: `app/src/main/res/values/` holds the English source and `values-<locale>/` the translations. The per-app language picker (Android 13+, Settings, Apps, NosTube, Language) is generated from those folders, so adding a language means adding its `values-<locale>/` folder with `strings_app.xml`, `strings_feed.xml`, `strings_watch.xml` and `clip_strings.xml`. Keep every key and placeholder (`%1$s`, `{n}`) identical to the English files.

Available: Bulgarian, Catalan, Chinese (Simplified and Traditional), Croatian, Czech, Danish, Dutch, English, Estonian, Finnish, French, German, Greek, Hungarian, Italian, Japanese, Korean, Latvian, Lithuanian, Norwegian Bokmål, Polish, Portuguese, Romanian, Russian, Slovak, Slovenian, Spanish, Swedish, Turkish and Ukrainian.

All translations except the originals from the Clip web app were written by an AI model and have not been reviewed by native speakers. Corrections are welcome as pull requests.

## Project layout

| Path | Contents |
| ---- | -------- |
| `app/src/main/java/be/nostu/android/core/nostr` | Relay pool, event parsing, signing, zaps, Blossom client, search |
| `.../data` | Room database and repositories |
| `.../player` | Media3 player, cache, Blossom failover data source |
| `.../ui` | Compose screens, components and theme |
| `.../clip` | Clip Studio: camera, editor, export |

## License

[MIT](LICENSE). Bundled fonts and libraries are listed in [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).
