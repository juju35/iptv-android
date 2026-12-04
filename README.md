# Zaptiva for Android

[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-FFDD00?logo=buymeacoffee&logoColor=black)](https://buymeacoffee.com/julienstep9)

Streaming-style IPTV client for **Android phones, tablets and Android TV**, built with Jetpack Compose and Media3 — the
Android counterpart of [juju35/iptv](https://github.com/juju35/iptv) (iOS, macOS, tvOS).

Supports two provider protocols:

- **Xtream Codes** — username / password (`player_api.php`)
- **Stalker / Ministra portals** — MAC-address authentication (handshake + `create_link`)

## Screenshots

Taken from the demo mode by the Screenshots workflow (made-up catalogue, no real titles).

| Phone | Tablet | Android TV |
| --- | --- | --- |
| ![Home on a phone](screenshots/phone-1-home.png) | ![Home on a tablet](screenshots/tablet-1-home.png) | ![Home on Android TV](screenshots/tv-1-home.png) |
| ![A series on a phone](screenshots/phone-4-series.png) | ![A series on a tablet](screenshots/tablet-4-series.png) | ![A series on Android TV](screenshots/tv-4-series.png) |
| ![Live TV on a phone](screenshots/phone-5-live.png) | ![Live TV on a tablet](screenshots/tablet-5-live.png) | ![Live TV on Android TV](screenshots/tv-5-live.png) |

## Features

- Home with the Top 10 of films and series and the provider's lists; Movies and Series grids with the lists as chips
- Live TV with each channel's programme on now; three panes on tablets in landscape and Android TV
- Adaptive Material 3 layout: bottom bar on phones, navigation rail on foldables, expanded rail on tablets, Google TV-style top bar on Android TV with full remote support; switch providers from the header or the rail
- Android TV home screen: Continue watching (Watch Next) and a My list channel
- Foldables: tabletop playback and book-posture Live TV
- English, French, Spanish and German (per-app language on Android 13+)
- Film and series pages with seasons and episodes, trailers, cast and credits (TMDB key optional; TVmaze and iTunes fill missing episode titles)
- Encrypted DNS (DNS over HTTPS) for providers blocked by the network's DNS
- Sync of providers, My list, filters, progress and settings through the Google account (hidden Drive app folder)
- Playback with Media3 (HLS, MPEG-TS, MP4, MKV), VLC as fallback, and Chromecast; audio and subtitle tracks, picture-in-picture
- Built for very large catalogs: streamed parsing, on-device catalog cache, precomputed search index and lists,
  guides asked only for the rows on screen

## Build

Requires JDK 17 and the Android SDK:

```sh
./gradlew assembleDebug
```

Demo mode (made-up catalogue, no network), for screenshots:

```sh
adb shell am start -n me.jstephan.iptv/.MainActivity --ez demo true
```

## Google sync

Sync uses Google's Authorization API with the `drive.appdata` scope, which needs a Google Cloud project:

1. Enable the **Google Drive API**.
2. OAuth consent screen: external, scope `.../auth/drive.appdata`; while in testing, add the accounts that will sign in as test users.
3. Credentials › OAuth client ID › **Android**, package `me.jstephan.iptv`, one client per signing certificate SHA-1:
   the release keystore (APKs from GitHub releases), Play App Signing's key (Play Console › App integrity) and the debug keystore.

`keytool -list -v -keystore release.jks -alias <alias>` prints a keystore's SHA-1. No client ID goes in the app.

## Privacy

No account, no ads, no analytics, no tracking: see the [privacy policy](PRIVACY.md).

## Security

- **Provider accounts** are kept on the device sealed by the Android Keystore. Xtream puts the username and password in every
  stream address (the protocol leaves no choice), so they travel with the stream to the provider and, when casting, to the
  Chromecast. Errors shown on screen have the username, password and MAC address masked.
- **Sync** goes to the app's hidden Drive folder, which only this app can read. An optional passphrase (Settings › Sync)
  seals the file with AES-GCM (PBKDF2-SHA256 key, 210,000 iterations): enter the same one on each device; it is kept sealed
  by the Keystore and never synced. Without it, the file holds the provider passwords as they are.
- **Cleartext**: IPTV portals and streams are very often plain `http`, so cleartext stays allowed for them; the services the
  app reaches on its own (Google, TMDB, TVmaze, iTunes, DNS over HTTPS, xmltvfr.fr, YouTube, Vimeo) are https only.
- **XMLTV guides** are read by a streaming reader of our own that knows only XML's five predefined entities: a `DOCTYPE` or a
  declared entity is ignored, never resolved (no XXE).
- **TV home screen links** carry a key generated on install: another app can't start playback through them.

## Release

Bump `appVersion` in `app/build.gradle.kts`, add its `## x.y.z` section to [CHANGELOG.md](CHANGELOG.md) and push to
`main`: the Release workflow tags `vx.y.z` and publishes the APK and bundle, signed with the `SIGNING_KEYSTORE_BASE64`,
`SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and `SIGNING_KEY_PASSWORD` secrets. With `PLAY_SERVICE_ACCOUNT_JSON`, the
bundle also goes to Google Play (track from the `PLAY_TRACK` variable, status from `PLAY_RELEASE_STATUS`).

The store listing (title, short and full description, icon, feature graphic, TV banner, captioned phone and tablet screenshots,
TV screenshots, in English, French, Spanish and German) is in `play/listing/<locale>/`. `python3 play/graphics.py` makes the
images again from `screenshots/` once the Screenshots workflow has updated those.
The Play listing workflow checks it against Google Play's limits (`play/check_listing.py`) on pull requests, and sends it to
Google Play with fastlane supply once on `main` when `PLAY_SERVICE_ACCOUNT_JSON` is set (the account needs the "Manage store presence" permission).

## License

MIT — © juju35

## Support

If you find this project useful, you can support its development:

<a href="https://buymeacoffee.com/julienstep9"><img src="https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png" alt="Buy Me a Coffee" height="50"></a>
