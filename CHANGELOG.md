# Changelog

All notable changes to **P Speed** (`com.patricknabil.pspeed`) are documented in this file.

## [26.06.26.5] - Signal Strength, Network Type & Location Accuracy

### Improved
- **Mobile Signal (Dual-SIM Aware)**: Read real Android Telephony API metrics for the default data SIM (`SubscriptionManager.getDefaultDataSubscriptionId()` + `createForSubscriptionId`) with 4G `RSRP`/`RSRQ`/`SINR`, 5G/5G NSA `SS-RSRP`/`SS-SINR`, operator name, and band/channel via `TelephonyDisplayInfo`. Enforced strict RSRP quality thresholds (`> -80` Excellent, `-80..-90` Good, `-90..-100` Fair, `< -100` Poor), 1-second update throttling, rationale-gated `READ_PHONE_STATE`, and `"Not available"` for unreported values.
- **Wi-Fi Signal**: Displayed real RSSI (dBm), 2.4 / 5 / 6 GHz band, IEEE channel, and link speed (Mbps) with strict RSSI quality thresholds (`> -50` Excellent, `-50..-60` Good, `-60..-70` Fair, `< -70` Poor). When location permission or Location Services is missing, shows `"Name hidden"` with a `"Fix"` button while keeping all other metrics working.
- **Fused Location Provider Accuracy**: Switched Speed Test history and Coverage Map recording to Google Play Services Fused Location Provider (`Priority.PRIORITY_HIGH_ACCURACY`), storing latitude, longitude, and accuracy in meters while rejecting readings older than 30 seconds or worse than 50 m (waiting up to 10 seconds), prompting for Precise location when only Approximate is granted for Coverage Map, and stopping location updates immediately when screens close or recording stops.
- **History & Coverage Storage (Room v6)**: Persisted signal dBm, quality, network type, operator, band/channel, location, accuracy (m), and timestamp in Room (`MIGRATION_5_6`), History Details, Coverage Map pins, and exports, and flagged speed tests as `"Network changed"` whenever network type or active data SIM changes mid-test.

## [26.06.26.4] - Speed Test Measurement Accuracy

### Improved
- **Download Accuracy**: Upgraded Cloudflare download testing to 6 separate HTTP/1.1 connections (preventing HTTP/2 stream multiplexing), ramping file sizes (`10 MB -> 25 MB -> 100 MB`), cache-busting query parameters with caching disabled, 12-second duration ignoring the first 2 seconds of slow start, background-thread byte counting, 200 ms sampling, smoothed live gauge updates, and final steady-state averaging ignoring the lowest 10% of samples.
- **Upload Accuracy**: Upgraded Cloudflare upload testing to 6 separate HTTP/1.1 connections streaming incompressible random payloads (`isOneShot() = true`) over bounded TCP send buffers (`SO_SNDBUF = 64 KB`) with 16 KB flushed writes so byte counts reflect bytes actually transmitted, using the same 12s / 2s / 200 ms trimmed steady-state rules.
- **Ping, Jitter, Packet Loss & Loaded Latency**: Measured 20 RTT probes over a reused HTTP/1.1 connection ignoring the first probe, reporting median ping, consecutive jitter, packet loss percentage, and concurrent loaded latency during download and upload.
- **Server Selection & Auto-Retry**: Probed resolved Cloudflare Anycast edge candidates to pick the lowest-latency edge, resolved and displayed server location from `/meta` / `cf-ray` (and M-Lab Locate metadata), and added a single automatic retry on M-Lab NDT7 when the first server produces unusual/anomalous results.
- **Reliability Checks & History**: Enforced foreground-only execution with keep-screen-on during active tests, stopped immediately with notice on Wi-Fi/mobile connection changes, added low-confidence detection when speed drops for more than 30% of the steady test, and persisted test length, connection count, server location, loaded latency, packet loss, and confidence in Room (migration `4 -> 5`), History Details, and Text/CSV exports.

## [26.06.26.3] - Speed Bottom Banner & Compact Latency Table

### Changed
- **Speed Screen**: Moved the blue Speed Test banner (title, server, refresh button, network type, operator, and signal) into a compact two-row bar pinned cleanly above the bottom navigation bar while scrolling, making the needle gauge card the first item at the top with zero content hidden behind the banner (including the Live Throughput graph).
- **Latency Screen**: Replaced large platform cards with a compact sortable table (`Platform`, `Latency (ms)`, `Status`, `Outage`) featuring 48dp rows, 13sp row / 12sp header typography, a sticky column header across the Apps and Games sections, colored status dots with short labels, small outage icon buttons, and row-tap retest/remove actions alongside Add and Reset Defaults.

## [26.06.26.2] - Classic Needle Speed Gauge

### Changed
- **Classic Needle Speed Gauge**: Redesigned the Speed screen meter using Jetpack Compose `Canvas` (no new libraries or images) with a 270° rounded track (~22dp), evenly spaced `0, 10, 25, 50, 100, 250, 500, 1000` scale marks (converted automatically for `MB/s`) with accurate piecewise-linear needle interpolation, blue-to-grey download gradient (`#2F5BEA` to `#5A6B8C`), red upload gradient (`#E53935` to `#C43B74`), red rounded-tip needle (`#E53935`) with center cap, and large bold readout below center.
- **Smooth Needle Choreography & Haptics**: Added an intro sweep to full scale and back on Start, smooth critically-damped live needle tracking with no jumping or shaking, automatic return-to-zero between Download and Upload, light haptic feedback on completion, and full support for the Reduce Animations setting.
- **Speed Screen Layout**: Arranged the Speed screen as Connection Type at the top, followed by the gauge, then Ping / Jitter / Upload cards, and the red-gradient Start / Cancel button, with left-to-right gauge orientation preserved in Arabic RTL and screen reader content descriptions.

## [26.06.26.1] - Startup Crash Fix & Stability

### Fixed
- **First-Open Crash on Real Phones**: Moved and resized the splash logo and onboarding/empty-state JPEGs into `res/drawable-nodpi/` so high-density Android devices no longer upscale them to 36–69 MB bitmaps on first launch.
- **Language Switching Context**: Replaced raw `createConfigurationContext` override with `LocalizedActivityContextWrapper` so live English/Arabic RTL switching preserves the `Activity` context, theme, and `startActivity()` behavior with zero restart loops.
- **Startup Main-Thread & Permission Safety**: Initialized feature ViewModels lazily on screen open, moved `NetworkMonitor` and LAN subnet checks onto `Dispatchers.IO`, gated Wi-Fi SSID and cellular signal queries behind runtime permission checks, and added DataStore corruption recovery plus Room downgrade fallback alongside migrations `1→2→3→4`.
- **Launcher & Notification Icons**: Removed the invalid color-JPEG `<monochrome>` layer from the adaptive launcher icon, switched `Theme.MyApplication` to `android:Theme.Material.Light.NoActionBar`, and added a vector monochrome notification small icon for `CoverageRecordingService`.

### Added
- **Crash Handler & Recovery Screen**: Added `PSpeedApplication` and `CrashReporter` to save uncaught exceptions safely on disk and show a self-contained next-launch recovery screen (English & Arabic) with **Copy** and **Continue** buttons.

## [26.06.26.0] - First Release

### Added
- **Speed Test**: Multi-connection Cloudflare speed testing (`speed.cloudflare.com`) for Wi-Fi, 4G, and 5G with live throughput chart, animated gauge, ping, jitter, Cancel support, mobile data warning, and opt-in M-Lab NDT7 fallback (with IP publication privacy notice).
- **Latency & Status**: Multi-sample HTTPS latency checks across 7 popular apps and 9 Android games (labeled as estimates), add/remove custom platforms, local-only connectivity status messaging, and Downdetector / web search outage report links.
- **Tools Hub**:
  - **Video Streaming Test**: Real adaptive HLS/DASH playback (480p to 4K) via Media3 ExoPlayer measuring start-up time, buffering count/duration, average bitrate, peak resolution, and dropped frames with quality recommendations.
  - **Share Wi-Fi by QR**: Standard `WIFI:` QR code generator with character escaping, AES-256-GCM encrypted on-device storage (excluded from cloud backup), CameraX live QR scanner, gallery image fallback, and confirmation prompt before joining.
  - **Connected Devices**: Wi-Fi-only subnet scanner combining ping, TCP probes, mDNS (`NsdManager`), and SSDP with Android 17+ local network permission rationale, device type guesses, response times, This Phone / Router badges, custom naming, and unknown device highlighting (without showing or inventing MAC addresses).
  - **Coverage Map**: OpenStreetMap map via osmdroid (proper user agent & attribution, no paid API keys) with battery-friendly foreground recording (4G / 5G / 5G NSA via `TelephonyDisplayInfo`) and visible Stop notification, Points & Grid Squares views, network/operator/date filters, saved speed test pins, measured-places-only disclaimer, and anonymized duplicate-safe JSON export/import.
- **History**: Private on-device Room storage for speed tests and video streaming tests with network filters, detail view, delete, and Text/CSV export.
- **Settings & Localization**: Full English and Arabic (RTL) support, Light/Dark/System themes, Plus Jakarta Sans & Noto Sans Arabic typography, text size options, Mbps / MB/s units, optional GPS saving, and in-app Release Notes viewer.
- **Versioning**: Automated version tracking in `version.properties` starting at `26.06.26.0` with Gradle tasks (`bumpVersion`, `exportVersionedApk`) outputting `APKs/P Speed <version>.apk`.
