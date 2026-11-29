# Changelog

## 0.1.0

### Features
- First version for Android phones, tablets and Android TV, with the iOS app's look: dark indigo with violet glows, the TV-with-antennas icon as an adaptive and themed icon, and an Android TV banner.
- Xtream Codes (username and password) and Stalker / Ministra portals (MAC address, formatted while typed), several providers.
- Home with the Top 10 of films and series and the provider's lists, Movies and Series as lazy grids with the lists as chips, Live TV with each channel's programme on now.
- Layout follows the window: bottom bar on phones, navigation rail on tablets and Android TV, Live TV in three panes (lists, channels, selected channel and its guide) on tablets in landscape and Android TV. Everything works with the remote.
- Film and series pages: artwork, Play, summary, seasons and episodes with their own titles and summaries (the panel's copied summaries and release tags left out).
- Playback with Media3 (HLS, MPEG-TS, MP4, MKV), the portal's headers, and the Stalker watchdog every 30 s.

### Performance
- Big lists (100,000 entries) are read as they arrive, without building the whole JSON tree.
- A binary copy of each provider's catalog is kept on the device: the lists show at once, then update in the background.
- Lists, counts, Top 10 and the search index are worked out once per catalog, off the main thread.
- Search forgives accents, punctuation, spacing and word order, waits for a 300 ms pause in typing and drops searches overtaken by a newer one.
- Channel guides are asked only for the rows on screen, 4 at a time, and kept until their last programme ends (10 min at most).
- Stalker pages are fetched 4 at a time; images go through a 512 MB disk cache.
