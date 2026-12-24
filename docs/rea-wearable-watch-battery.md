# REA Galaxy Wearable — Watch FE battery (2026-12-24)

Target: `watchmanager.apk` = com.samsung.android.app.watchmanager
2.2.72.26092361, sha256 2efebda0…40036.

## Where the battery number lives

- `DashboardContentProvider`
  (authority `com.samsung.android.wearable.deviceinfocontentprovider.provider`,
  exported) serves `dashboard_table` with a `battery_info` column;
  `DashboardHelper.updateColumnBatteryInfo()` writes it. The writer is
  the Samsung plugin (watch7plugin/watch6plugin family), not the
  Bluetooth stack.
- Provider `writePermission` =
  `com.samsung.android.wearable.permission.DEVICE_DASHBOARD_PERMISSION`,
  protectionLevel `signature` (0x2). An outside app cannot hold it.
- Provider has no manifest `readPermission`, but `query()` first calls
  `ContentProviderAccessChecker.checkCallingPackageAccessOnlyUnified()`,
  which returns true only for callers holding
  `com.samsung.android.hostmanager.permission.ACCESS_UNIFIED_HOST_MANAGER`
  — also protectionLevel `signature`. Everyone else gets `null` and
  the log "query() : doesn't have a permission to query".
  (`checkCallingPackageAccess()` additionally allows Samsung Health
  with Samsung's release signature; same conclusion.)
- `GALAXY_WEARABLE_PLUGIN` and `CONTROL_WEARABLE_STATUS` are likewise
  signature-level. No Samsung permission here is obtainable by a
  third-party app without Shizuku/root, which the owner forbids.

## Pair-direct routes

- Bluetooth stack `BluetoothDevice.getBatteryLevel()` (where HFP and
  BLE Battery Service land): proven unknown for the BR/EDR Watch FE
  on the owner's phone, rounds 83–84 (`DeviceBatteryReader`).
- BLE GATT in watchmanager (`BLEDeviceManager`/`BluetoothLeService`)
  is the setup/RTOS-device channel; Wear OS watches are reached over
  the Wearable Data Layer (`isSetupModeUUIDStatus() : data layer
  found`, `WEAROS_WATCH_UUID`). The watch does not expose a standard
  Battery Service an outside app can read.
- Galaxy Wearable notifications carry no watch battery percent.

## Conclusion

No pair-direct or provider route exists for an outside app. The only
real source is the watch reporting its own battery, i.e. the Wear OS
companion over the official Data Layer (Round 487–488). The companion
is already minimal: 5 Kotlin files, ~290 lines, no UI beyond a status
screen, battery read from `ACTION_BATTERY_CHANGED` on demand.
