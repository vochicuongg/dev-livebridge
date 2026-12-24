# Wear OS companion (Galaxy Watch FE) — Round 484

LiveBridge phone app mirrors each Live Update to a small companion app on
the Galaxy Watch FE over the official Wearable Data Layer. No Shizuku, no
Accessibility, no root — "Chỉ mỗi LiveBridge là đủ".

- Phone → watch: `WearCompanionSync` publishes
  `/livebridge/update/<notificationId>` (title, text, progress) whenever a
  mirrored Live Update is posted; cancelling the phone mirror deletes the
  data item, which removes it on the watch.
- Watch → phone: swiping the update away on the watch sends
  `/livebridge/dismiss` (payload = mirrorKey); `WearDismissListenerService`
  dismisses the mirrored notification and its source on the phone.
- Control (Round 487): no standalone toggle. Companion sync is embedded
  in the Watch item itself — Quy tắc → Mạng & Kết nối → Thiết bị trên
  Now Bar → bật "Watch FE của Chí Cường" leases both the phone Watch
  capsule and Wear OS sync; tắt stops sync and clears what the watch
  shows. The Watch item line shows the companion state (connected / not
  installed yet / watch not reachable) via CapabilityClient, so enabling
  never fails silently — the old standalone toggle did nothing visible
  because the companion was not installed on the watch yet and Data
  Layer puts succeed locally with no node listening.
- Watch → phone battery: the companion reports its own battery on
  `/livebridge/watch/battery` (Bluetooth stack has no Watch FE level);
  the phone Watch capsule follows the Buds form — percent pill, lock
  pill two lines (percent / name · Đồng hồ), standby percent, charging
  bolt, expanded card on the Round 481 head geometry.
- The watch app (`android/wear`, same applicationId
  `com.locnall.KimGiSa`) renders each update as an ongoing notification so
  it appears in the watch Now Bar / ongoing-activity area.

Round 488: the percent only ever comes from the companion — Bluetooth
stack battery is proven unknown for the Watch FE (rounds 83-84,
DeviceBatteryReader) and no Galaxy Wearable notification carries the
level. Until the companion reports, the Watch card keeps the full
Buds form (two-line lock pill, no foot) with the reason in the
subtitle (not installed / watch unreachable / fetching percent), and
the Watch item in Thiết bị ngoài offers the install guide in-app.
The moment the companion answers, the pill flips to percent +
standby percent + charging bolt by itself.

## Installing the companion — easiest path first (Round 490)

The companion is mandatory for the Watch percent (REA Round 489:
Samsung locks the level behind signature permissions, Bluetooth stack
battery is unknown), so installing it must feel like installing any
normal app. Paths compared, easiest first:

1. **Play Store (default, mainstream)** — the wear module ships in the
   same Play listing as the phone app (same applicationId, version
   synced from pubspec). Play offers the watch app during phone
   install / in the watch Play Store. In-app, the Watch item's
   "Cài companion lên đồng hồ" button opens the listing **on the
   watch** via RemoteActivityHelper — one tap on Install there. No
   pairing code, no Developer options, no PC. This is the UI default.
2. **Galaxy Store** — same idea if a Galaxy Store listing exists;
   Wear OS watches install third-party apps through Play, Galaxy
   Store does not distribute Wear OS companion APKs the same way, so
   Play is the store path. Not implemented as a separate button.
3. **Phone → watch via Data Layer** — Data Layer cannot install apps;
   it only syncs data between already-installed apps. No install path.
4. **Wireless ADB in-app (sideload/GitHub fallback)** — for builds
   outside Play: the wear APK is embedded in the phone APK at build
   time (`copyWearCompanionApk`, assets/wear/companion.apk) and the
   sheet's fallback form pairs (6-digit code) + connects + installs
   entirely in-app via libadb-android (Apache-2.0/GPL-3.0). Still
   needs Developer options + Wireless debugging on the watch, so it
   is never the default for non-technical users.

After install by any path, the Watch item polling flips to ready and
the percent pill appears by itself.

## Build and install on Watch FE (one-time Wireless ADB pairing)

Phone APK is built as usual; the watch APK is a separate module:

```bat
cd /d D:\livebridge
git pull origin merge-upstream-2.2.0
D:\src\flutter\bin\flutter build apk --release
adb install -r "D:\livebridge\build\app\outputs\flutter-apk\app-release.apk"
cd android
gradlew.bat :wear:assembleRelease
```

On the watch: Settings → About watch → tap Software version 7 times to
enable Developer options, then Developer options → enable ADB debugging
and Wireless debugging, tap "Pair new device" and note the pairing code
and port. On the PC (same Wi-Fi):

```bat
adb pair <watch-ip>:<pairing-port>
adb connect <watch-ip>:<debug-port>
adb -s <watch-ip>:<debug-port> install -r wear\build\outputs\apk\release\wear-release.apk
```

Open LiveBridge on the watch once and allow notifications. After that,
Live Updates appear on the watch automatically; pairing is one-time.

## Galaxy Fit / Band limit

Galaxy Fit/Band devices (e.g. Galaxy Fit3, SM-R390) run RTOS/FreeRTOS,
not Wear OS, and cannot install third-party companion apps. There is no
honest way to put a LiveBridge companion on a Band, so Band keeps the
existing phone-side display (connected-device Now Bar capsule) only. No
fake Band button is added.
