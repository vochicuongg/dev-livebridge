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

## Installing the companion — Wireless ADB in-app (Round 491)

The companion is mandatory for the Watch percent (REA Round 489:
Samsung locks the level behind signature permissions, Bluetooth stack
battery is unknown). LiveBridge is **not on Play Store**, so a store
install path does not exist today; the default — only — path is
Wireless ADB entirely inside the phone app, made as easy as possible
for non-technical users, no PC:

1. In the Watch item (Thiết bị ngoài), tap "Cài companion lên đồng
   hồ". The sheet shows short steps: enable Developer options on the
   watch (tap Software version 7 times), turn on Wireless debugging,
   open "Pair new device".
2. The user types only the 6-digit pairing code shown on the watch.
   The phone auto-discovers the watch over mDNS/NSD
   (`_adb-tls-pairing._tcp`, then `_adb-tls-connect._tcp`, multicast
   lock held while browsing) — no IP or port entry.
3. The app pairs, connects and installs the wear APK embedded in the
   phone APK at build time (`copyWearCompanionApk`,
   assets/wear/companion.apk) via libadb-android
   (Apache-2.0/GPL-3.0), streaming stage progress
   (discovering/pairing/connecting/installing) to the sheet with
   clear localized errors and retry. If no pairing service answers
   but a connect service does (already paired earlier), it connects
   directly. No Shizuku, no Accessibility, no root.

Future note only: if LiveBridge is ever listed on Play Store, the
wear module (same applicationId, version synced from pubspec) can
ship in that listing and Play will offer it on the watch; the
in-app Wireless ADB flow then becomes the sideload fallback. Galaxy
Store does not distribute Wear OS companion APKs the same way, and
Data Layer cannot install apps.

After install, the Watch item polling flips to ready and the percent
pill appears by itself.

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

## Round 501: battery-only companion

The companion ONLY reports watch battery/charging to the phone;
the phone shows the Watch Now Bar pill. It posts no watch
notifications and receives no Live Updates, so it never competes
with Samsung's own phone-to-watch notification bridging. Legacy
notifications/items from Rounds 484-500 are cleared on update.

Wi-Fi: once the watch is Connected to the phone, Data Layer
rides Bluetooth, so watch Wi-Fi can stay off and battery still
reports. Wi-Fi (same network) is only needed for the first
Wireless ADB pairing/install of the companion.

## Standard Wear OS lifecycle (Round 508)

Per Android Developers Data Layer guidance: `DataClient` for
persistent state (battery DataItem, survives disconnect and
syncs on reconnect), `MessageClient` only for the
fire-and-forget battery-request command, `CapabilityClient`
with `FILTER_REACHABLE` to discover the companion, and
`WearableListenerService` peer/capability callbacks for
session lifecycle. There is no manual Disconnect session in
the standard model — the Data Layer owns connect/disconnect;
the app reacts via `onPeerConnected` (fresh battery report),
`onPeerDisconnected` (mark unreachable), and
`onCapabilityChanged` (re-check companion install). Version
handshake rides the battery DataItem (`companionVersion`)
plus the capability declaration; stale DataItems are
rejected by age. Companion updates install over the old
version with the same applicationId/signing; no session
teardown is needed before updating.
