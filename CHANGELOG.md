# Changelog

## 1.6.1

### Fixes
- Home: no more Movies, Series and Live TV chips under the search bar, which repeated the bottom bar and the rails (My list stays a row of its own).

## 1.6.0

### Changes
- Headers in the style of the Apple app: the night sky of the app's icon (its stars, constellation and hills) behind the top of Home and the sections, on phones, foldables, tablets and TV, fading out before the rows. The moon is left out: it would sit under Cast and the provider's avatar.
- Movies, Series, Live TV and Settings show their constellation logo beside their title, drawn with thicker lines than on Apple to stay legible; the bars keep Material's icons.

## 1.5.2

### Fixes
- Hidden lists: "All" and the search no longer show their items (an Italian film with the Italian films list hidden, say). A stream the provider lists once per list is kept once with all its lists, instead of its first entry only, so it is hidden as soon as one of them is, as on iptv for Apple.

## 1.5.1

### Fixes
- Home matches its design on phones and tablets: under the search bar, chips open Movies, Series and Live TV, then My list when it holds anything.

## 1.5.0

### Changes
- New Material 3 headers, from the Zaptiva design for Android:
  - **Phones**: Home opens on a pill search bar with the app's logo at its start and the provider's avatar at its end (Cast after it). Movies, Series, Live TV and Settings get a large title with their icon, Cast, a magnifier that opens the search under it (the keyboard comes up at once; a search typed stays open), and the provider's avatar.
  - **Foldables and tablets in portrait**: the rail starts with the provider as a floating button (as on iPhone Duo, above the tabs), then the five sections from the top.
  - **Tablets in landscape**: an expanded rail with the logo and name, the provider as an extended button, then the sections with their labels.
  - **Android TV**: Google TV's bar along the top replaces the rail: logo, Search and the sections on the left, Settings and the provider on the right. The focus is a white pill, the section on screen is in bold with a line under it.
  - Live TV shows the time beside its title, in red.
- The provider's avatar (or the rail's button) lists the providers to switch to, then Manage providers (Settings).
- Search leaves the rails: it opens from Home's search bar and each section's magnifier, as on phones (TV keeps it in its bar).

### Fixes
- Adding a provider on a phone: the server URL, username, password and MAC address get a Paste button, the form no longer loses its text menu while the keyboard opens, and the keyboard stops correcting addresses and logins.
- The MAC address no longer types in a jumbled order: only its digits are typed, the colons are drawn between them, so the cursor no longer lands before a colon just added.

## 1.4.1

### Fixes
- Settings › Filters: the languages (often dozens) no longer fill the screen with tags. A "Languages — All" (or "4 of 60") row opens them on a screen of their own, with Show all and Hide all, as on iptv for Apple. Qualities, a handful, stay in place.

## 1.4.0

### Added
- Settings › About, as on Apple: version, privacy policy ([PRIVACY.md](PRIVACY.md)), source code and licenses, the reminder that the app provides no content, and the credits with their logos (TMDB's logo and notice, TVmaze, libVLC by VideoLAN). On TV the links show their address and the section can take focus, so the remote scrolls down to it.

### Changes
- The TMDB, TVmaze and VLC logos and credits move from Settings › Metadata to Settings › About.

## 1.3.0

### Added
- Settings › Metadata: TVmaze's and VLC's logos with their credits (TVmaze, CC BY-SA 4.0; libVLC by VideoLAN, LGPL 2.1), below TMDB's, as in Settings › About on Apple.

## 1.2.0

### Added
- Settings › Metadata: TMDB's official logo and its notice ("This product uses the TMDB API but is not endorsed or certified by TMDB."), as TMDB's terms ask, as in Settings › About on Apple.

## 1.1.0

### Changes
- The app is now called **Zaptiva**, as on Apple: name under the icon and on Android TV, Play Store titles and descriptions (en, fr, es, de), feature graphic and TV banner, README. The package (`me.jstephan.iptv`), the repository and the user agent sent to providers don't change.

## 1.0.4

### Fixes
- Settings › Filters: "Hide test channels and separator lines" sits under the Live TV lists, as on iptv for Apple, as a whole row to tap or to focus on TV, instead of a small switch lost between the quality tags and the lists.
- Test channels and separator lines are hidden by default; the switch shows them again.
- List names lose their special characters (★, emojis, |, symbols) as on iptv for Apple, not only once a text to take out is added in Settings (Settings › Filters › Clean list names, on by default), without a doubled space or one opening or closing them (tabs, no-break spaces and invisible marks included).
- A channel whose name the provider frames with invisible marks (zero-width space, BOM) is no longer taken for a separator line and hidden, as on iptv for Apple.

## 1.0.3

### Fixes
- Phones and tablets: no more bar of its own at the top. "Updating lists…" (a small spinner) and the Cast button sit at the end of the screen's top row: the search field of Films, Series, Live TV and Search, Home's search field (now on tablets too, opening Search), the title of Settings and of a Home list opened in full; only on a film's or series' page, small in the top right corner.
- Settings: adding a provider while the lists were loading no longer closes the form by itself when they finish.

## 1.0.2

### Fixes
- Phones and tablets: "Updating lists…", the Cast button and Home's Search sit in a bar of their own above the screen, instead of floating over the search fields of Films, Series, Live TV and Search.
- TV: "Updating lists…" at the bottom right, away from the search fields.

## 1.0.1

### Fixes
- Google sync: an account file that can't be read (cut short, damaged) is replaced by this device's state instead of being taken as empty, which deleted the providers, My list and hidden lists here and in the account.
- Providers the Keystore can't open are never written over as if there were none: they are set aside, the sync leaves the providers alone meanwhile, and the next one merges the account's back in.
- Sync: an answer that isn't Google's (a Wi-Fi sign-in page, a proxy) is a failed sync instead of closing the app.
- Zapping quickly ends on the last channel asked for: only one stream is asked for at a time.
- Refresh in the guide settings no longer stays greyed out after a download is cancelled.
- Chromecast: a Stalker film's container (`stream=123.mkv`) is told to the receiver; the poster comes from the same place as in the player.

## 1.0.0

First stable version: the features of iptv for Apple on Android phones, tablets and Android TV (Xtream and Stalker providers, live TV with its guide and preview, films and series with Continue watching and My list, VLC and Media3, Chromecast, Google sync). No change since 0.14.4.

## 0.14.4

### Fixes
- Player: a Stop button (top left) ends playback on phones and tablets, where only the system's Back did; the film's or series' poster shows beside the title, as large as on iptv for Apple (half again on a TV); live, the programme's poster with the channel's logo in its bottom right corner (the logo alone when the programme has none).
- Films and Series: a My list chip (that kind's titles), as on Live TV.
- Films and Series: a Continue watching row of that kind above the posters (under "All", without a search), as on iptv for Apple.
- A phone in landscape: the side menu shows its icons only (the chosen tab keeps its label) so every tab fits, Settings included.
- Google sign-in: an account picked without access to Drive says why on screen (Google's refusal, or a build whose SHA-1 has no OAuth client) instead of doing nothing.
- "Updating lists…" no longer stays on screen: a filter applied during the download put it back, and a list that never finishes downloading is given up after 5 minutes (the copy on the device is kept).
- The Settings icon is a cog (it read as a sun).
- Live TV: another channel picked from the list in the player (or zapped to) shows its picture, not only its sound.
- Player: as on iptv for Apple, what plays (poster, channel, NOW with its time slot and summary, NEXT) sits at the bottom above the controls, on a shade darkening towards the bottom, in white with a shadow, so it reads over any picture.
- Chromecast: the Cast button is always shown (beside Search, and in the player), instead of waiting for a device the search only finds from that button.
- Google TV: Back closes the player (or the open channel list) instead of only showing the controls again.
- Live TV (tablets, TV): the selected channel plays silently in its panel, as on iptv for Apple, once the selection has rested 0.7 s (not for every channel passed), never while something plays; its logo until the picture comes, a tap opens the player. On TV the focus selects the channel, as on Apple TV.
- Splash screen as on iptv for Apple: the icon's gradient edge to edge with its TV large in the middle, the provider and "Loading…" at the bottom, then after 6 s the other providers and Settings.
- Continue watching is per provider: another provider's films and episodes no longer show in its row (Home, Films, Series, the TV home screen).
- Choosing another provider (or adding one) goes straight to the loading screen, then its Home, instead of staying in Settings.
- Stalker films and series have their sound: files other than HLS or MP4 (MKV, AVI…) play in VLC from the start, as on iptv for Apple, and any stream whose sound Media3 can't decode (AC3, DTS…) moves to VLC where it was instead of playing silently.
- Android 12+: the system's launch screen no longer shows the icon large before the app's splash; it is the splash's violet, then the splash.
- Live TV's preview lets go of its stream as soon as a channel is asked for the player (portals often allow one stream), and follows the panel's rounded corners.
- Live TV on TV: the focus selects a channel once it rests 0.3 s (its guide and TMDB are only asked for then), and a click plays it.
- A film or episode started in VLC for its container (MKV…) falls back to Media3 where it stopped if VLC fails, even without the sound.
- Choosing a tab closes the film, series or channel page opened over it, instead of staying on it.
- Live TV channel page: the programme's poster (TMDB) beside its summary.
- The system's media controls (and Android TV's "now playing") show the film's poster or the channel's logo.
- Language and quality filters: "Show all" and "Hide all", as on iptv for Apple, to keep a single language without unticking every other one.
- Settings: Live TV, film and series lists each open their own screen ("All" or "12 of 40" beside them), with a search and "Show all" / "Hide all" (or only the lists found), as on iptv for Apple.
- The filters saved are applied to the lists from launch: lists indexed before the settings were read showed every language.

## 0.14.3

### Security
- Sync: an optional passphrase seals the file in Drive (AES-GCM), provider passwords included; a device without it is told so and never overwrites the file.
- Errors shown on screen (loading, connection test) no longer show the provider's username, password or MAC address.
- Cleartext is refused for the services the app reaches on its own (Google, TMDB, TVmaze, iTunes, DoH, guides, trailers); IPTV portals keep plain http.
- TV home screen links carry a per-install key: another app can no longer start playback through them. Demo extras are read only in debug builds.
- README: a Security section on accounts in Xtream URLs, sync, cleartext and the guide reader.

### Fixes
- A catalog that fails to load shows an error instead of crashing the app; a failed reorganization keeps the previous lists.
- Duplicate ids from providers (channels, episodes, cast) no longer crash lists; My list ignores duplicates.
- Search rebuilds reuse the previous normalized titles: reorganizing a huge catalog is much faster.
- Progress saves no longer race each other, and a corrupted settings file is reset instead of crashing at launch.
- The TV home screen is updated only when nothing plays (no work during playback or casting).

## 0.14.2

### Fixes
- Downloads stop when they're no longer wanted (another provider chosen, a guide refreshed): the connection is cut instead of reading tens of megabytes to the end.
- A list cut midway no longer stands for the whole one, and a kind that failed to download (no series this time) keeps the copy on the device instead of wiping it on screen and on disk.
- VLC: the picture follows picture-in-picture, tabletop and folds (the old view is detached), and one libVLC serves every channel, so zapping is faster.
- Xtream: a channel without programmes no longer turns off the day's guide for all the others.
- Settings and providers are read off the main thread (the Keystore can take tens of milliseconds).
- Refresh and a new guide setting restart a guide download already running instead of being ignored.
- Episode titles follow a change of the app's language; the trailers and cast kept in memory are capped to the last 200 pages.

## 0.14.1

### Fixes
- Stalker: an expired token (or one another session took for the MAC) is renewed with a new handshake and the call made again, instead of every later call failing; calls made at once share one handshake.
- Settings and the connection test use the selected provider's client already signed in, so they no longer end its session on portals that allow one per MAC.
- Switching provider stops the previous provider's guide download.
- A live channel whose stream ends is opened again (twice at most), then a message says it stopped, instead of a frozen picture.
- Google sync no longer uploads at every return to the app when nothing changed.
- Stalker portals get the device's time zone instead of Europe/Paris.
- Encrypted DNS and VLC: a stream's host is swapped for the encrypted resolver's address only when the network's own answer serves no stream (an internet provider's block page, nothing, a sinkhole), not merely a different address (a CDN's), which servers hosting several sites refused.
- Metadata cache: its folder is counted once and trimmed only when it may be over the cap, instead of listed at every answer saved.

### Security
- Provider passwords and the TMDB key are sealed on the device with a key of the Android Keystore; what was stored before is read as it is and sealed at the next change.

## 0.14.0

### Features
- See all: Home's My list and list rows open their whole list as a grid of posters.
- While a provider's lists load, Home's shape pulses where the rows will appear, the provider and the progress below.

## 0.13.0

### Features
- Search everything at once: channels, films and series as one row each, best matches first. A Search tab in the rail on tablets and Android TV; on phones, a magnifying glass over Home. A channel found plays straight away, a film or series opens its page.

## 0.12.0

### Features
- Subscriptions in Settings: each provider shows when it expires (orange within 14 days and once expired, "No expiry" for unlimited accounts) and its connections (used / allowed for Xtream). Stalker portals' end date is read under the names they use.
- Test the connection from the provider form, before saving: "Connected" with the subscription's end, or the provider's answer.

## 0.11.0

### Features
- Audio and subtitles: a button in the player lists the stream's audio tracks and subtitles (named by the stream or by their language), Off included; with Media3 and VLC alike.
- Picture-in-picture on phones and tablets: leaving the app while something plays keeps the picture in a small window (on its own from Android 12, on Home before).
- Media session: the system's media controls, headset buttons, the remote's media keys and Google Assistant on Android TV drive Media3 playback.

### Fixes
- Playback pauses when the app is left (stopped), not as soon as something covers it.

## 0.10.1

### Fixes
- Live TV: the next programmes' times stay on one line with 12-hour clocks ("10:00 AM").

### Maintenance
- The demo mode shows guides at a fixed 9:30, so the screenshots no longer change with the time of day.

## 0.10.0

### Features
- Spanish and German, beside English and French; the app's language can be chosen on its own in Android 13+'s settings (per-app language).

## 0.9.1

### Fixes
- Text without a colour of its own (row titles, titles on film and series pages, channel and programme names, episode titles) showed black on the dark background: it is light now. Found by the new emulator screenshots, the app's first run on a device.

## 0.9.0

### Features
- Foldables, tabletop posture: half folded on a table, the picture plays above the fold and the controls stay on the lower half.
- Foldables, book posture: open with the hinge down the middle, Live TV puts the lists and channels on the left page and the selected channel with its guide on the right one, nothing under the hinge.

## 0.8.0

### Features
- Android TV home screen: films and episodes in progress go to the system's Continue watching row (Watch Next), with how far they've gone; a film resumes straight from its card, a series opens on its page. Cards taken off the row by the user stay off.
- A "My list" channel on the home screen with the films, series and channels of My list: a channel card plays it, the others open their page, switching provider when needed.

## 0.7.0

### Features
- Chromecast: the Cast button (phones and tablets, when a Chromecast is on the network) sends films, episodes and live channels to the TV through Google's default media receiver. A bar shows what plays there, with back / forward 10 s, play / pause, previous / next channel for live TV and Stop.
- Picking a Chromecast while something plays here moves it there, where it was; progress keeps being saved while casting, so Resume and Continue watching follow.

## 0.6.0

### Features
- Sync through the Google account (Settings › Sync): providers, My list, filters, lists, list name clean-up, Home rows, playback progress and the TMDB key, encrypted DNS and fallback guide settings follow the user from one Android device to the next. Stored in the app's hidden Drive folder (`drive.appdata`: the app sees nothing else of the Drive).
- Changes on both devices are merged against what they last agreed on: a provider added on one and another deleted on the other both stay so, My list merges item by item, progress keeps each film's or episode's latest position. The selected provider, the player engine, the guide's lifetime and the metadata cache's cap stay on each device.
- Syncs at launch, when the app comes back, a few seconds after a change, and a minute after playback stops.

## 0.5.0

### Features
- Trailers and cast: with a TMDB key (Settings › Metadata, checked there), films and series show their videos (trailers first, in the app's language first) opening in YouTube or the browser, their cast with photos and roles, and who directed or created them and wrote the music. Without a key, series still get their cast from TVmaze.
- Live TV: what a channel shows now gets its summary, cast and videos when it's a film or series of exactly that title.
- Missing episode titles and summaries filled in from TMDB (in the app's language), then the French iTunes Store, then TVmaze; generic titles ("Episode 3") count as missing.
- Encrypted DNS (Settings › Encrypted DNS): Cloudflare, Quad9, Google or a custom DNS-over-HTTPS resolver for lists, guides, images and Media3, for providers the internet provider's DNS blocks. VLC plays such streams by address.

### Performance
- Metadata answers kept on the device for a week, in a cache capped from 25 to 500 MB (100 MB by default), least recently used first; its size shown and emptied from Settings.

## 0.4.0

### Features
- My list: films, series and channels kept with + My list on their page (or a long press on a channel). Films and series make a row on Home, channels a list of their own in Live TV.
- Filters, as in the iOS app: languages (read from names and lists: "FR | Movies", "(VOSTFR)", "MULTi") and live channel qualities (4K, FHD, HD…) to hide, each with how many items carry it; test channels and separator lines ("★★★ SPORT ★★★") can be hidden too. A hidden list takes its items out of "All" and of the search.
- Lists: each list of the provider shown or hidden, and the film and series lists chosen as Home's rows (the provider's first ones when none is chosen).
- Text removed from list names ("FR |", "★"), whole words only, with a preview of the names before and after; symbols and emoji left around are tidied away.
- Loading screen while a provider's lists download (at first launch, or after switching), offering another provider after 6 s.

### Performance
- A filter change applies to the lists already loaded, worked out again off the main thread: nothing is downloaded again.

## 0.3.0

### Features
- The player has its own controls, the same with both engines: play / pause, 10 s back and forward, a scrub bar that moves while dragged and seeks when let go, and the time left. They hide after 4 s and come back with a tap or any key on the remote.
- Media3 plays first; a stream it can't play goes to VLC where it stopped. Settings › Player can keep VLC for everything, which brings an audio delay from −1 to +1 s in steps of 50 ms.
- Live TV: up / down on the remote (or Channel +/-) zap through the list the channel was picked from, the list of channels opens over the video, and the guide shows over the controls.
- Films and episodes remember where they were left (saved every 10 s): Resume, with the time left, and From the beginning; a series resumes its episode in progress, else plays the one after the last watched. Episodes show their progress or a Watched checkmark; the last 30 s count as watched.
- Next episode offered 30 s before the end, and played when the episode ends.
- Continue watching on Home, with how far each film or series has gone.
- Playback pauses when the app goes to the background; Stalker portals still hear from the box every 30 s.
- A long press on a Continue watching card (or holding OK on the remote) takes it off the row.

### Release
- One APK per processor (arm64-v8a, armeabi-v7a, x86_64, x86) instead of a single one: VLC's native libraries made it huge. Most Android TV boxes take armeabi-v7a, recent phones and TVs arm64-v8a.

## 0.2.0

### Features
- Programme guide: the provider's whole guide (XMLTV, `xmltv.php`) is downloaded and kept for a chosen time (off, 3 h, 6 h, 12 h, 1 day, 3 days), the short guide of the channels on screen fills its holes, and the day's table (`get_simple_data_table`) brings back the programme on now that the short guide has dropped.
- Fallback guide from xmltvfr.fr (Complete by default, France, TNT, or a custom XMLTV address), refreshed every 12 h: it only fills the hours the provider's guides leave empty, a programme running into the provider's next one cut where that one starts. Channels are found by guide id, else by name ("FR | TF1 FHD" is TF1), by name only for French-speaking channels.
- Programmes merged like the iOS app: the same programme listed twice (more than half of the shorter one overlapping) kept once, the longest; a programme still on that the provider no longer lists stays.
- In the player, over the controls of a channel: its name, the programme on now with its progress, and the next one.

### Performance
- XMLTV guides (over 100 MB unpacked) are read as a stream, `.xz` and `.gz` unpacked on the fly, only the provider's channels kept, between 6 h ago and 36 h ahead; both guides are cached on the device.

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
