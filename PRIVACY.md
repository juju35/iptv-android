# Privacy policy — Zaptiva for Android

_Last updated: December 4, 2026_

Zaptiva is a video player for Android phones, tablets and Android TV. It doesn't provide any channels or content: it plays
the subscription you get from your own provider. It has no account of its own, no ads, no analytics and no tracking, and
its developer doesn't collect, receive or sell any data about you.

## What stays on your devices

- **Your providers** (name, server address, username, password, MAC address) are saved on the device, sealed by the
  Android Keystore.
- **Your settings, My list, filters and watch progress** are saved on the device.
- **Caches** (lists, programme guide, artwork, TMDB / TVmaze / iTunes answers) stay on the device and can be emptied in
  Settings.

## Sync through your Google account (optional)

If you turn it on in Settings › Sync, the app keeps a sync file in its own hidden folder of your Google Drive
(`appDataFolder`, only this app can read it; it doesn't show among your files). The file holds your providers, settings,
My list, filters and progress. With a passphrase (Settings › Sync), it is encrypted on the device before it is sent;
without one, it holds the provider passwords as they are. The developer has no access to it. Turning sync off and
removing the app's data in your Google account's Drive settings deletes it.

## What the app sends over the network

The app only talks to the services needed for what you ask it to do:

- **Your IPTV provider**, at the address you entered, with your credentials, to list and play its channels, films and
  series; and the **Chromecast** or **DLNA TV** you cast to (TVs are found on
  your Wi-Fi only while a Cast button is on screen).
- **Google**, for the optional sync above.
- **TMDB, TVmaze and the iTunes Search API**, with the title of a film, series or programme, to show artwork,
  summaries, episode titles, trailers and cast. TMDB is only used with your own key.
- **YouTube or Vimeo**, when you open a trailer.
- **The public programme guide** chosen in Settings (xmltvfr.fr by default), to fill in what's on now.
- **The encrypted DNS resolver** chosen in Settings, if any.

These services receive your IP address like any website you visit, under their own privacy policies.

## Children

The app isn't directed at children and collects no data from anyone.

## Contact

Questions: open an issue on [github.com/juju35/iptv-android](https://github.com/juju35/iptv-android/issues).
