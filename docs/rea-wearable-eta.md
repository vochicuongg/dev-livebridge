# REA: Galaxy Wearable remaining-time (ETA) formula

Date: 2026-12-25. Target: `watchmanager.apk` (Galaxy Wearable
2.2.72.26092361) in `dev-livebridge-analysis/managers/`, plus
owner-device samples (Galaxy Watch FE).

## What REA proves

- `watchmanager` contains no remaining-time formula. Its
  `dashboard_table` schema is:
  `package_name, device_name, alias_name, device_id, last_launch,
  connection_status, battery_info INTEGER, fota_update_available,
  image, watchface, paring_time, device_order, revision`.
  Only the percent is stored; there is no remaining-time column.
- REA `search_android_classes` for "battery" in watchmanager
  returns no battery classes (5496 classes scanned); dex strings
  show only `battery_info` accessors and WorkManager battery
  constraints. No ETA computation exists in this APK.
- The "16 gio 41 phut con lai" text in Galaxy Wearable is
  rendered by the separate per-watch plugin (not in this repo),
  which receives data from the watch itself. Outside apps cannot
  read it: the provider query is signature-gated
  (`ACCESS_UNIFIED_HOST_MANAGER`).

## Factors that move Samsung's ETA

Samsung's own manual wording: "The usage time left shows the
time remaining before the battery power runs out. Usage time
left may vary depending on your device settings and operating
conditions."

- Model/capacity: Watch FE is 247 mAh, rated up to 40h AOD off /
  30h AOD on. Bigger models (Ultra 590 mAh) rate far longer, so
  any prior must be per model, never one global number.
- AOD: the single biggest setting factor; Samsung rates the
  same watch 40h (AOD off) vs 30h (AOD on), a 25% swing.
- Usage: GPS workouts, LTE, heart-rate frequency, notifications,
  brightness, sleep tracking all change drain rate; Samsung's
  estimate follows recent usage, so it moves as usage changes.
- Battery health / aging (chai pin): a worn cell holds less
  charge, so percent falls faster for the same load. Samsung
  exposes no watch battery-health percent to outside apps, and
  the percent itself is already relative to the aged capacity,
  so aging shows up as a faster measured drain rate rather than
  a separate term.
- Temperature and power-saving mode also shift the estimate.

## Owner-device calibration

- 98% -> 16h41p remaining (1001 min) implies ~17.03h full life.
- 97% -> 16h32p remaining (992 min) implies ~17.05h full life.
- No single linear total fits both samples exactly under floor
  or round, which proves the plugin's rate is not a fixed
  percent-times-constant: it already reflects this watch's
  settings/usage/health at that moment (~17h, far below the
  30-40h headline, consistent with AOD on plus heavy use and/or
  an aged cell).

## How LiveBridge applies this

- Seed Watch ETA from the calibrated ~17.03h prior so ETA
  appears together with the percent.
- Measured drain (percent drop over time while not charging)
  then replaces the prior with 3:1 weighting. Measured drain
  implicitly captures AOD, usage, model and battery aging for
  this specific watch, which is the same set of factors Samsung
  uses, without claiming Samsung's exact number.
- Fit keeps its own 13-day prior; Buds untouched.

## Charging time-to-full (Round 536 REA)

- REA of watchmanager 2.2.72.26092361 (classes.dex strings):
  `dashboard_table` stores only `battery_info INTEGER`; charging
  strings are WorkManager constraints, Ring charging guide, and
  `isCharging` status. No charge-time formula, no remaining-time
  column, no taper table in watchmanager.
- The "9p to full at 95%" number is computed in the separate
  Watch plugin from watch-side data, like discharge ETA. It is
  not readable by outside apps.
- Owner sample: 95% charging -> Wearable 9p to full. A flat
  50%/hour rate gives 5-6p and is wrong because charging tapers
  near full (CC/CV). LiveBridge therefore uses a taper model
  (1.8 min/% above 90, slower near full, faster mid-range),
  scaled by measured charge rate, which reproduces 95% = 9p.
  This is a learned model matched to the sample, not Samsung's
  extracted formula; claiming otherwise would be false.
