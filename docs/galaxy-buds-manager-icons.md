# Galaxy Buds manager APKs and L/R/Hộp icons (Round 410)

REA of 12 Samsung manager APKs (resources.arsc + dex usage +
jadx on the deciding methods). Presence in arsc is not usage:
the shared hearablemgr library puts `ic_battery_left_buds3` /
`_buds4` in almost every manager; the trio below is what each
manager's code actually sets. Only four real sets exist.

## APKs obtained

Already on hand, skipped: `jellymgr.apk` (Buds3 Manager
8.5.26070351), `budsunitemgr.apk` (Galaxy Buds 9.0.10.3704).
Downloaded to `dev-livebridge-analysis/managers/` (APKMirror
itself returned Cloudflare 403 from the VM, so files came from
a mirror for the same package/version; MD5, zip validity and
Samsung certificate SHA-1 verified per file):

| File | Package | Version | Model |
|---|---|---|---|
| paranmgr.apk | com.samsung.accessory.paranmgr | 8.5.26112751 | Buds3 Pro |
| berrymgr.apk | com.samsung.accessory.berrymgr | 8.5.26070351 | Buds2 |
| zenithmgr.apk | com.samsung.accessory.zenithmgr | 8.5.26070351 | Buds2 Pro |
| budsunitemgr-9.5.apk | com.samsung.accessory.budsunitemgr | 9.5.00.2904 | Buds4/4 Pro |
| atticmgr.apk | com.samsung.accessory.atticmgr | 6.0.26031351 | Buds Pro |
| fridaymgr.apk | com.samsung.accessory.fridaymgr | 2.1.26031351 | Buds (2019) |
| popcornmgr.apk | com.samsung.accessory.popcornmgr | 6.0.26031351 | Buds+ |
| neobeanmgr.apk | com.samsung.accessory.neobeanmgr | 6.0.26031351 | Buds Live |
| pearlmgr.apk | com.samsung.accessory.pearlmgr | 8.5.26070351 | Buds FE |
| watchmanager.apk | com.samsung.android.app.watchmanager | 2.2.72.26092361 | Galaxy Wearable (routing only, no part icons) |

Not obtained: Buds Core `com.samsung.accessory.pianomgr` and
Buds3 FE `com.samsung.accessory.gemstonemgr` (package names
proven from budsunitemgr/watchmanager routing tables; every
download route failed). Their icon sets below are family
inference, unproven until those APKs are REA'd.

## L / R / Hộp trio per model (proven)

| Model | Package | L | R | Hộp |
|---|---|---|---|---|
| Buds (2019) | fridaymgr | fd_home_gear_triathlon_left | fd_home_gear_triathlon_right | none exists |
| Buds+ | popcornmgr | ic_battery_left | ic_battery_right | ic_battery_case |
| Buds Live | neobeanmgr | ic_battery_left | ic_battery_right | ic_battery_case |
| Buds Pro | atticmgr | ic_battery_left | ic_battery_right | ic_battery_case |
| Buds2 | berrymgr | ic_battery_left | ic_battery_right | ic_battery_case |
| Buds2 Pro | zenithmgr | ic_battery_left | ic_battery_right | ic_battery_case |
| Buds FE | pearlmgr | ic_battery_left | ic_battery_right | ic_battery_case |
| Buds Core | pianomgr (APK missing) | generic set assumed | | |
| Buds3 | jellymgr | ic_battery_left_buds3 | ic_battery_right_buds3 | ic_battery_case_buds3 |
| Buds3 Pro | paranmgr | ic_battery_left_buds3 | ic_battery_right_buds3 | ic_battery_case_buds3 |
| Buds3 FE | gemstonemgr (APK missing) | buds3 set assumed | | |
| Buds4 / Buds4 Pro | budsunitemgr | ic_battery_left_buds4 | ic_battery_right_buds4 | ic_battery_case_buds4 |

The generic set is byte-identical across its six managers;
the buds3 set across jellymgr/paranmgr. Buds3 L/R are exact
mirrors (straight stem); buds4 L/R are exact mirrors (slanted
stem). SystemUI (Android 15/16) has no `ic_battery_*` part
icon at all.

## Bug fixed

Part fallback used to be per-part independent: on a phone
without jellymgr but with budsunitemgr, Buds3 Pro L took
budsunitemgr's lone `ic_battery_left_buds3` (straight) while
R/Hộp fell through to the buds4 set (slanted). Round 410
selects one whole set per model from a package proven to
carry the full trio; partial carriers are never listed.
Runtime lookup only, nothing copied, pair icon rule (Round
406) unchanged. Per-model features remain the Round 353/354
catalog (`docs/galaxy-buds-feature-matrix.md`); no feature
change in this round.
