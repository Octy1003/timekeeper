# Timekeeper

See what time it is in **CET, PT, UTC** and friends at a glance, without doing math, and check how accurate your phone's clock really is.

An Android app in Jetpack Compose. Mint on black by default, with Material You and custom colors.

> **Status: early development.** Timezones (with a zone picker and a day/night map), Calibrate, Timemaster and About work. Timemaster is still experimental.

## Features

**Timezones**
- Sideways, the navigation moves to the right, and the Timezones screen puts the UTC card and the map on the left with the timezone entries on the right
- A pinned UTC card, plus one block per timezone code (CET/CEST, ACST/ACDT, PST/PDT...)
- The active half (standard or daylight) is highlighted, with the date of the next switch
- Both offsets shown (UTC+1 / UTC+2), and a small **+** or **−** when the zone's date differs from UTC's
- Cities in each zone scroll by underneath (lists that fit stay still)
- The pencil opens an editor: drag the handle to reorder, swipe a row sideways to remove it, and **+ Add zone** opens a searchable picker (code, city or UTC offset)
- A world map with the night side shaded, following the corrected time, with your own places marked on it (Budapest to start with); tap the map to hide the places, show them, or show them with their names
- UTC is also a pickable zone, and both the UTC card and the map can be switched off
- Works offline, using the timezone rules built into Android
- The clocks follow the corrected time from Calibrate

**Calibrate**
- Measures your phone's clock against an NTP server (PTB, Germany's national time institute, by default)
- Big server clock with milliseconds. Under it: the zone it shows (tap to change), the offset Δt (positive means the phone is ahead of the server) and its error
- Tap the server name to pick another one from the server list (search it, or add a new one; the list is shared with Timemaster; long names scroll), **Stratum** for an explanation of what it means and details about the server, or the numbers for the four NTP timestamps, the delay and how Δt is calculated
- A small **stopwatch** counts down to the next measurement and shows the refresh interval next to it (tap the interval to change it). Tap the stopwatch to measure now. It lights up while a measurement is only waiting for the 15 s rule
- Measures when the app opens, unless the server was asked less than 15 s ago
- The interval list is 30 s, 64 s, 5 min, 15 min and 1 h (a 15 s option can be switched on under Custom values). A **Paused** checkbox keeps the chosen interval but stops automatic measuring; press and hold the stopwatch to toggle it. While paused, the label can show the time since the last sync
- Tap the small milliseconds for a full-screen **film mode**: big seconds for filming against a watch with a high-speed camera, with the error and the age of the last sync. Measuring pauses while it is open, and the back gesture closes it
- Polite by design: never more than one request per server every 15 s, measures only while the app is open, and backs off after errors or when a server says to slow down

**Timemaster** (experimental)
- Asks many NTP servers in turn and shows the combined offset. A dot slides down the list to show which server is being asked, and the list moves on page by page
- Tap **NTP servers** to edit the list, the same way as the timezones: tick servers on and off, drag them into order, swipe them away, search them, and press Done to apply (going back drops the changes). New servers are added on top; you can paste a whole list, one server per line, and it keeps its order. Empty lines, `#` lines and servers you already have are skipped
- Servers that answer with a stratum above 8 (15 and 16 mean "not synchronized") are ignored
- Tap the **s/request** label to choose how often each server is asked (30 s by default, never below 15 s). With N servers a request goes out every interval / N, and each server still sees the same polite rate. Only asks while this tab is open
- **Δt<sub>i</sub>** is the newest single answer. The big offset below it is the combined result, which updates after every request, every 1, 5 or 10 s, or a custom time. The first combining formula is a draft
- Its stopwatch shows when the displayed offset updates; press and hold it to stop asking servers
- A **histogram** of the answers' Δt (the newest 1000, kept until the app closes). The pill above it picks the scope: all servers, with their names scrolling by, or one server (shown by its provider, with its address scrolling). Tap the x axis for the width of a column (or Auto), and tap the plot to choose between a smooth line, dots, and dots with error bars (a faint bar behind each dot, as long as the average error of its answers; the x axis widens so every bar fits). Sideways, the histogram sits on the right
- Has its own film mode. It does not change the time on the other screens, since Calibrate keeps its own server

**About, appearance and custom values**
- **Material You** (the default, follows your wallpaper, Android 12+), **Mint** (the fallback) or **Custom**
- System, light or dark mode
- Custom lets you pick a primary color (cards, pills) and a secondary color (text, icons) with hue / saturation / brightness bars or a hex code, warns when a color is hard to read, and saves palettes under a name
- Pure black / white background, or a soft gray
- A choice of dark or light app icon
- Choose which parts of the Timezones screen to show
- Custom values: add places to the map by tapping it or typing coordinates (no location permission)
- A Credits and licences page, with expandable licence texts

**Later**
- Timemaster background capture (at a gentler pace), and saving or exporting the data
- A drift log for your watch and other devices

## Install

There is no need for Android Studio. Every push runs a GitHub Actions workflow that builds a signed release APK:

1. Open the **Actions** tab and pick the latest run.
2. Download **Timekeeper-apk** from Artifacts (the run summary shows its SHA-256 and the signing fingerprint).
3. Install it on your phone (Android may ask to allow installs from your browser or file manager).

If you fork this repo, add your own signing key as repository secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`). Without them the build falls back to the debug key, and updates won't install over builds signed with another key.

To build locally you need JDK 17 and Gradle 9.6 or newer, then run `gradle assembleRelease`.

## Tech

Kotlin, Jetpack Compose with Material 3, Android Gradle Plugin 9.5, minSdk 26. Timekeeper includes its own small SNTP client; there are no other runtime dependencies besides AndroidX.

## Credits

- Time reference: [PTB](https://www.ptb.de) time servers.
- Icons: [Material Icons](https://fonts.google.com/icons) by Google, Apache 2.0.
- Day/night map: inspired by [world-daylight-map](https://github.com/pauljnoble/world-daylight-map) by Paul Noble (MIT), whose land outlines (Natural Earth) it uses. The license notice is in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## A note on how it's made

Timekeeper is vibe-coded: the UI/UX is designed by Em ([Octy1003](https://github.com/Octy1003)) and most of the code is written by [Claude](https://claude.ai) (Sonnet 5.5), an LLM trained by Anthropic. Expect rough edges.

## License

MIT
