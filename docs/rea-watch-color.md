# REA: Galaxy Watch case colour (Rounds 547-548)

Question: can the Watch Now Bar theme follow the physical
case colour of the connected Galaxy Watch, for the whole
model catalog, without Shizuku/Accessibility/root and
without installing anything on the watch?

## Round 548 deep REA (watchmanager 2.2.72.26092361)

Tools: REA connector (jadx-headless inspect/trace) + dex
string/type/field/method parser + `unzip`/`strings` on
resources/assets. APK sha256 `2efebda0...40036`, 52,191 dex
strings, 45,793 fields, 6,440 class defs.

- **No case-colour field exists.** The only product-colour
  code is a dead SCSP catalog library
  (`com.samsung.scsp.odm.dos.product.ModelNameAndColor`,
  `ProductInfoV2WithColor{color, modelCode, ...}`,
  `ScspProduct.listV2WithColor`): xref shows **0 callers**
  in watchmanager. `caseColor` hits are Material
  "WhiteCase" UI. Grep 0 hits: `deviceColor`, `case_color`,
  `device_color`, `bandColor`, `strapColor`, `watchColor`,
  `colorCode`, `productCode`, `modelNumber`, `SM-R`, `SKU`,
  `imei`, Data Layer classes.
- **No full model code.** Room table `Device` (`uhm.db`):
  `_id, device_name, device_fixed_name, bt_id, package_name,
  last_launch, connected, model_name, ...` — `model_name`
  is a short name from the plugin, no colour/serial/SKU.
  `dashboard_table` 13 columns (`alias_name, battery_info,
  connection_status, device_id, device_name, device_order,
  fota_update_available, image, last_launch, package_name,
  paring_time, revision, watchface`) — no model, no colour.
- **Providers are signature-gated anyway.** Both
  `BaseContentProvider` and `DashboardContentProvider` call
  `ContentProviderAccessChecker` first; only
  `ACCESS_UNIFIED_HOST_MANAGER` (protectionLevel signature)
  or Samsung Health's release signature passes, everyone
  else gets `null`. Same for `DEVICE_DASHBOARD_PERMISSION`,
  `GALAXY_WEARABLE_PLUGIN`, `CONTROL_WEARABLE_STATUS`.
- **No Wear Data Layer** in watchmanager (0 hits for
  DataClient/MessageClient/NodeClient); Samsung-account
  code registers the *phone* with SCSP, CSC is the phone's.
  Colour, if anywhere, would be in the per-model plugin
  APKs (`com.samsung.wearable.watch7plugin` etc.), which
  are not on this VM and whose data surfaces are the same
  signature-gated providers above.

## Research: every other legal route

- **Full retail SKU does encode colour**, per base model:
  `SM-R861NZKA`=FE Black, `SM-R861NIDA`=Pink Gold,
  `SM-R861NZSA`=Silver (Samsung MSRP 03/2025 + Samsung
  store pages). The 2-letter code is **not universal**
  (ZK=Black on FE, Graphite on Watch6; Pink Gold=ID on
  FE/Fit3, ZD on Watch4/5; DA=Graphite Watch8, Pink Gold
  segment on Watch5), so mapping must be per base model.
  Short code `SM-R861` / About-watch carries no colour.
- **BluetoothDevice API**: name/alias/UUIDs/class/type/
  appearance only; no colour/model/serial. Hidden metadata
  needs `BLUETOOTH_PRIVILEGED` and has no colour key.
- **BLE DIS (0x180A)**: Fit3 exposes stack defaults
  (`RW-BLE-1.0`), no SKU; no evidence Wear OS watches
  expose DIS with model/serial to third parties.
- **BLE advertisement** (Samsung company ID 0x0075, Easy
  Setup): model family at pairing, no colour/SKU bytes.
- **Wear Data Layer**: same package+signature only;
  `Node` gives displayName/id/isNearby, nothing else.
- **Samsung Health Data SDK**: `Device` has model *name*,
  no colour/serial/SKU; partner registration required.
  Galaxy Wearable has no public third-party SDK for this.
- **GSMA TAC/IMEI**: model identity only, no colour, BT
  models have no IMEI.

Conclusion: the physical case colour is **not readable**
by a third-party app through any legal route found.
Round 547's per-model signature theme (Watch FE = Pink
Gold) was therefore a guess that misled on Black/Silver
units and is removed in Round 548.

## Implemented behaviour (Round 548)

Automatic colour, in order:

1. Per-watch user choice (Thiết bị trên Now Bar → Màu Now
   Bar đồng hồ) — always wins, stored by capsule key.
2. Proven full-SKU colour if a retail SKU ever appears in
   the Bluetooth name/alias (`SM-R861NZKA...`), mapped per
   base model in `GalaxyWatchTheme.SKU_COLORS`
   (FE/Fit3/Watch4/5/6/7/8/Classic/Ultra); unknown
   base/code pairs stay neutral.
3. Explicit colour word in the name/alias (English +
   Vietnamese) — the owner's own naming.
4. Otherwise **neutral capsule blue** — claims nothing
   about the case. No model signature guessing.

`watchStyle=548` in the capsule signature reposts once so
the pink FE pill clears on upgrade. Buds, ranking (Buds
first, Watch immediately after), pill/card geometry, ETA
and ~1s charging refresh are untouched.

## Round 549: Easy Setup deviceCode (supersedes the BLE line above)

The Round 548 research missed the Easy Setup variant byte.
REA of the same watchmanager APK (jadx via REA connector,
sha256 `2efebda0...40036`) proves:

- `WatchMFFormat` parses the 0x0075 manufacturer payload
  (after `ManufacturerUtil.addHeaderFromScanResult` prepends
  a 4-byte AD header; offsets here are payload-relative):
  `[0]=1` version, `[2]=2` service, `[4]=1` plugin,
  `[5]=purpose` (1 = setup, else auto-connection),
  `[6]=0xFF` type means deviceId present, `[9..10]` =
  2-byte deviceId, `[11]` category, `[12]` OS version.
- `SamsungMFFormat` parses the same bytes as SS_LE
  (`[1]=9,[3]=2,[4]=feature bits`, fields from `[5]`:
  packet 1B, proximity 2B, device 6B with
  `MANUFACTURER_OFFSET_SS_LE_DEVICE_ICON=1` inside it,
  connectivity 18B, associated-service-data length byte
  then the same 2-byte deviceId), old type 1
  (`[1]=0,[2]=2`, deviceId `[3..4]`) and BR/EDR type 2
  (`[1]=9,[3]=0`, category `[6]`, icon `[7]`,
  `MANUFACTURER_OFFSET_SS_BREDR_DEVICE_ICON=11` in
  header-added offsets, deviceId after length byte `[27]`).
- `WearableDevice.convertByteToInt`:
  `deviceCode = (deviceId[0]<<8)|deviceId[1]`, looked up in
  SharedPreferences `support_devices_info` or the built-in
  DeviceNameManager map (`b7.d`, 107 entries). That map is
  model-only: watchmanager never decodes colour, and the
  pairing image is chosen by category name, not by code.
- The low byte is a per-variant index (model + size + case
  colour). Watch codes: Watch4 Classic 17152-17155/17163,
  Watch4 17156-17162/17164, Watch5 17169-17172/17175,
  Watch5 Pro 17173-17174, Watch5 Golf 17176-17177,
  Watch6 17179-17181, Watch6 Classic 17182-17183,
  Watch6 Golf 17184-17185, Watch6 TB 17187, Ring
  17188-17190, Watch7 17197-17199, **Watch FE
  17201-17203**, Ultra 17204-17206, Watch8 17208-17209,
  Watch8 Classic 17210-17211, Watch9 17213-17215,
  Ultra2 17217-17218, Fit4 17220-17222.
- Colour order is proven only where the public Easy Setup
  catalog labels (scraped Samsung popup names, e.g.
  `0x01` = "White Watch4 Classic 44mm" on frame
  `01 00 02 00 01 01 FF 00 00 43 <variant>`, code
  `0x4301`=17153) agree with Samsung's model map:
  Watch4 Classic White/Black/White (17153-17155), Watch4
  Black/Silver/Green 44 + Black/White/Pink Gold 40
  (17156-17161), Watch5 Black/Sapphire/Bora Purple/Pink
  Gold/White (17169-17172, 17175), Watch5 Pro Black/Gray
  (17173-17174), Watch6 Graphite/Gold/Silver
  (17179-17181), Watch6 Classic Black (17182). Labels
  conflicting with the Samsung map (Golf/TB, `0x0C`,
  `0x20`) are excluded. **FE 17201 = Black** is pinned by
  direct device evidence (Round 554 below); 17202/17203
  Pink Gold vs Silver and Watch7/8/Classic/Ultra/9 order
  remain not proven - no guessing.

Implemented: the existing passive Buds BLE scan (same
`BLUETOOTH_SCAN`, no new scan/connection) also parses watch
frames, logs `Watch EasySetup adv ... deviceCode=...
model=... colour=known|unknown` once per change, and a
proven-subset colour fills a still-neutral Watch theme.
User choice and SKU/explicit-name colour win; unknown code
stays neutral. Matching: exact address, advertised-name
match, or (single bonded watch only) fresh strong-signal
same-model observation. Whether a bonded Watch advertises
this frame while connected is exactly what the device log
must settle; `purpose` is logged for that.

Ranking (same round): Buds (IMPORTANCE_MAX channel,
sortKey `000_..._buds`) -> Watch (DEFAULT,
`000_..._watch`) -> Charging (DEFAULT, `001_..._charging`)
now also holds by ranking time: charging anchors 1ms below
the older active Buds/Watch post instead of below Buds
only, so its 30s tick cannot lift it above Watch with or
without Buds. Charging alone keeps `when=now`.

## Samsung Find REA (2.0.01.12, Galaxy Store build)

APKMirror latest 2.0.02.15 was not downloadable from the VM
(Cloudflare); the newest obtainable build was 2.0.01.12 via
Galaxy Store (file kept outside the repo). REA result: Find
has no Watch FE/black image catalog in the APK. The black
image is selected server-side by the full `deviceModelCode`
of the Samsung-Account-registered device and cached
internally. No exported provider/intent/deep-link lets a
third-party app read the device list, model code or image
without Samsung credentials. So Find confirms Samsung knows
the colour in its account registry, but that route is closed
to LiveBridge; the Easy Setup deviceCode above is the open
route; Cường's black FE log has since pinned 17201 =
Black (Round 554), 17202/17203 still unproven.

## Full deviceCode catalog (25/12/2026)

Sources: **S** = Samsung Cloud device-name catalog
(`api.samsungcloud.com/resource/device/v1/names?deviceGroups=33`,
the endpoint watchmanager's DeviceNameManager itself uses,
fetched read-only 25/12/2026), **B** = watchmanager
2.2.72 built-in map `b7.d`. Model per code is
Samsung-proven; neither source is a superset, union used
in `GalaxyWatchEasySetup.MODEL_NAMES` (59 codes).

| Code | Model | Src | Colour order |
|---|---|---|---|
| 17152-17155, 17163 | Watch4 Classic | S+B | 17153 White, 17154 Black, 17155 White labelled; 17152/17163 unknown |
| 17156-17162, 17164 | Watch4 | S+B | 17156 Black, 17157 Silver, 17158 Green, 17159 Black, 17160 White, 17161 Pink Gold labelled; 17162 French ed., 17164 conflict, unknown |
| 17169-17172, 17175 | Watch5 | S+B | Black/Sapphire/Bora Purple/Pink Gold/White labelled |
| 17173-17174 | Watch5 Pro | S+B | Black/Gray labelled |
| 17176-17177 | Watch5 Golf Edition | S+B | unknown (labels conflict) |
| 17179-17181 | Watch6 | S+B | Graphite/Gold/Silver labelled |
| 17182-17183, 17185 | Watch6 Classic | S+B, S fixes 17185 (B: Golf) | 17182 Black labelled; 17183/17185 unknown ("Green" label = band, not case) |
| 17184 | Watch6 Golf Edition | S+B | unknown |
| 17187 | Watch6 TB Edition | S+B | unknown |
| 17188-17191 | Galaxy Ring | S+B, 17191 S only | unknown (4 codes; retail Titanium Black/Silver/Gold) |
| 17192-17194 | Galaxy Fit3 | S only | unknown (retail Gray/Silver/Pink Gold, order unproven) |
| 17197-17199 | Watch7 | S+B | unknown (retail Green/Cream/Silver) |
| 17201-17203 | Watch FE | S+B | 17201 Black (device-pinned 25/12/2026); 17202/17203 unknown, Pink Gold/Silver order unproven |
| 17204-17207 | Watch Ultra | S+B, 17207 S only | unknown (2024 Gray/Silver/White + 2025 Blue = 4, order unproven) |
| 17208-17209 | Watch8 | S+B | unknown (Graphite/Silver) |
| 17210-17211 | Watch8 Classic | S+B | unknown (Black/White) |
| 17213-17215 | Watch9 | S+B | unknown, unreleased |
| 17217-17218 | Watch Ultra2 | S+B | unknown, unreleased |
| 17220-17222 | Galaxy Fit4 | B only | unknown, unreleased |

Gaps with no Samsung assignment: 17165-17168, 17178
(public label "Fallback Watch", unconfirmed), 17186,
17195-17196, 17200, 17212, 17216, 17219. No Fit/Fit2 or
pre-Watch4 codes exist in either source.

Rules proven by retail counts (Samsung store/MSRP):
from Watch6 on, code count = unique case colours, so size
and BT/LTE are merged and colour is the only axis; Watch4
splits by size/edition, Watch5 by marketing variant.
Listing/SKU order does **not** prove code order (Samsung
reorders colours between MSRP and store), so every
unlabelled code above stays neutral and is only logged.
Plugins (watch/fit/ring), EasySetup, BeaconManager, Find
and SystemUI contain no deviceCode colour mapping.

## Round 550: code while connected (SDP/GATT probe)

Cường's Round 549 test: bonded Watch FE stayed neutral
blue, no deviceCode logged. Expected cause: the Easy
Setup advertisement is a setup/auto-connect frame
(purpose 1/2); a watch already connected over ACL/GATT
has no reason to emit it, so the passive BLE scan can
stay silent indefinitely while connected. Round 549's
route therefore only fires on disconnect/reconnect or
pairing - not acceptable as the sole route.

Round 550 adds connected-state routes in
`GalaxyWatchCodeProbe`, each logged under
`Watch code probe ...`:

1. `sdp-cache`: `BluetoothDevice.getUuids()` - the SDP
   service list cached at pairing. Samsung's device-ID
   UUID `d908aab5-7a90-4cbe-8641-86a553db<code>` is
   proven for Buds (Round 300); if the Watch publishes
   the same UUID, tail `4331/4332/4333` is the FE
   deviceCode, readable with zero radio traffic.
2. `sdp-fetch`: `fetchUuidsWithSdp()` + `ACTION_UUID`,
   fresh SDP over the existing ACL, 10-minute throttle.
3. `gatt`: short LE GATT connect + service discovery
   (device-ID UUID among services) + Device Information
   0x180A model/serial/manufacturer reads logged raw,
   30-minute throttle, 20s timeout, always closed.
4. `adv none while connected` diagnostic line confirms
   or refutes the silent-advertisement cause on device.

Whether Watch publishes the device-ID UUID over SDP/GATT
is exactly what the log settles; it is proven for Buds,
not yet for Watch. Even with the code captured, FE
17201-17203 colour order was unproven by any source, so
the pill stayed neutral until Cường's black FE code was
read once and pinned (Round 554: 17201 = Black); FE black
units now auto-colour with no disconnect once the code is
held. 17202/17203 remain unproven; no guessing, user
choice still wins.

## Round 551 device log + Round 552 capture window

Cường's Round 551 log (25/12/2026 19:47) settles the
connected routes: SDP cache and fresh SDP fetch list only
standard UUIDs (110a/110e/1112/111e/111f, ae00, 5e8945b0) -
no Samsung device-ID UUID, deviceCode=null; GATT closes
state=0 status=147; advertisement none while connected.
SDP/GATT are closed for Watch (proven for Buds only).

Remaining route: the Easy Setup advertisement during a
disconnect/reconnect window. Round 552 keeps the passive
low-latency scan live across ACL disconnect/connect
(boostWatchCapture, no scan restart), persists every
captured code per Bluetooth address in prefs immediately
(survives process death/upgrade), and treats a persisted
code as permanent under the single-watch model fallback.
Bluetooth metadata (type/class/alias) is logged with probe
status; hidden metadata needs BLUETOOTH_PRIVILEGED and has
no colour key. Wearable/Find product images stay behind
signature-gated providers / Samsung Account (Round 549);
notification icons are app icons, no case colour. The
in-app colour row now tells the user the one-time action:
toggle Bluetooth on the watch once so the app can capture
the code, or pick the colour manually.

Round 553: pairing windows. A brand-new pair emits the
purpose=1 setup frame, the richest capture opportunity -
provided external devices are already on so the passive
scan is live before pairing starts; BONDING/BONDED and
unpair (BOND_NONE) all open the capture window, and unpair
drops that address's held code so a replacement same-model
watch never inherits its predecessor's colour. Re-pairing
is never required for an already-paired watch: the Round
552 disconnect/reconnect window captures the same code.

## Round 554: FE 17201 = Black pinned

Cường's on-device log, 25/12/2026 19:57, after toggling
Bluetooth on his black Watch FE:
`Watch EasySetup adv ... name=Galaxy Watch FE (G0RV)
rssi=-32 frame=watchmf purpose=3 deviceCode=17201
(0x4331) model=Galaxy Watch FE colour=unknown`.
That settles one code by direct device evidence:
**17201 = Black**. Round 554 adds it to
`GalaxyWatchTheme.DEVICE_CODE_COLORS` and bumps
`watchStyle=554` so a held/persisted 17201 reposts black
on upgrade with no new capture. 17202/17203 stay neutral:
Pink Gold vs Silver order is still unproven and must not
be inferred from 17201 or from listing order.

## Round 554 inference: remaining codes, proven vs inferred

Cường asked about every other model's codes. Three
independent checks: (1) public/community labelled
catalogs, (2) ordering-pattern analysis against proven
codes, (3) Samsung-side ordering sources (plugin REA,
Newsroom, store, FAQ, MSRP/SCSP/Cloud).

- **No public labelled catalog past Watch6.** Every
  EasySetup catalog in the wild (Flipper/RogueMaster
  `easysetup.c` lineage, scraped by Spooks4576) stops at
  variant `0x20` (Watch6 Classic Green label). Exact
  decimal/hex searches for 17188-17211, Gadgetbridge,
  BLE dumps: zero colour pairings. Group sizes still
  match retail colour counts (Fit3/Watch7/FE 3=3,
  Watch8/Classic 2=2, Ultra 4 = 3 launch + 2025 Blue;
  Ring 4 vs 3 colours is the exception).
- **No Samsung ordering source matches all proven
  orders.** Plugin `WatchImageType`/`WatchFrameModel`
  enum order (watchuniteplugin REA) and Newsroom
  launch prose each match 3/4 proven models, failing
  different ones (Watch5 middle pair; Watch6
  Gold/Silver). MSRP is SKU-lexicographic and fails FE
  (Pink Gold first). Drawable/R order is alphabetical.
  SCSP catalog is server-side/dead library; Cloud
  device-names is model-only. Strongest single pattern:
  **darkest/hero colour first** in every proven model
  (Watch4 Classic included once 17152 heads the
  size-descending block).

Pinned as **high-confidence inference** (all covering
sources agree + darkest-first pattern), explicitly not
device-proven: 17152 Watch4 Classic Black, 17183
Watch6 Classic Silver, 17192 Fit3 Gray, 17197 Watch7
Green, 17202 FE Pink Gold, 17203 FE Silver, 17204
Ultra Titanium Gray, 17207 Ultra Titanium Blue (2025
addition, Cloud-only, last in both enums), 17208
Watch8 Graphite, 17209 Watch8 Silver, 17210 Watch8
Classic Black, 17211 Watch8 Classic White.

Kept **neutral, evidence split**: Watch7 17198/17199
Cream vs Silver (plugin enums themselves disagree),
Ultra 17205/17206 Silver vs White, Ring 17188-17191
(4 codes/3 colours, possible Two Tone), Fit3
17193/17194, Watch9 17213-17215, Ultra2 17217/17218
(launch prose Silver-first breaks darkest-first),
Fit4 17220-17222. A device log of any of these, like
Cường's FE log, pins it proven and can flip an
inferred neighbour; user colour choice still wins.

## Round 557: one-tap colour capture

Toggling Bluetooth on the watch by hand is friction, so the
colour row now offers "Tự nhận màu đồng hồ": one tap opens
the capture window and cycles only that Watch's classic
profiles (HEADSET/A2DP) for a few seconds, then reconnects
them. Profile disconnect/connect are hidden Android APIs
(@UnsupportedAppUsage / @SystemApi, BLUETOOTH_CONNECT only
for disconnect and A2DP connect), invoked reflectively with
every failure logged; Headset connect needs
MODIFY_PHONE_STATE, so HFP returns via the stack's
PhonePolicy after A2DP reconnects (~6-10s) when the user's
Calls policy allows it. Guards: explicit tap only, never
during a call or headset audio, never when another device
(Buds) holds a classic profile, reconnect scheduled even
on timeout and retried. The passive scan already runs
continuously low-latency while external devices are on, so
any frame the watch emits while connected is captured
without the tap. Honest limit: if the companion/GATT link
stays up, the watch may not emit the Easy Setup frame on a
profile-only cycle; then the row falls back to manual
colour choice, and any later natural disconnect/reconnect
still captures the code automatically. On-device test on
Watch5 settles whether the profile cycle emits the frame.

Purpose values are REA-proven from watchmanager's
WatchMFFormat$Purpose enum: 1=SETUP, 2=AUTOCONNECTION,
3=AUTOCONNECTION_MODE2 (phone-switching support, the FE
frame after Bluetooth toggle), 4=WEARING, 5=SWITCHING.
A bonded connected Watch does not periodically emit the
frame, and no lawful trigger exists short of a
disconnect/reconnect window. Round 557 also restarts the
passive scan once on capture-window open when it is older
than four minutes, because Android silently downgrades
long-running filtered scans to LOW_POWER and a downgraded
scan can miss the short reconnect burst.


## Round 590: Watch FE blue variant

Samsung's official FE case colours are Black, Pink Gold
and Silver (Newsroom launch release, 13/06/2024). The
Silver case ships with a blue band, and retail listings
widely name that variant Blue / Silver-Blue. Since strap
colours are in scope for the picker (Bora Purple, Orange),
the FE catalog now also offers Blue, and deviceCode 17203
(the inferred Silver code) previews the blue band colour
`#6E9CC4` instead of silver, matching how owners
recognise that variant. 17201 Black stays device-pinned;
17202 Pink Gold / 17203 Silver-Blue remain high-confidence
inference, not device-proven.

## Round 591: preview follows default strap, all 18 lines

Owner request 26/12/2026: update by the manufacturer's
default in-box strap colour across the 18 Galaxy Watch
lines. Catalog chips are named for their variant; where
the default strap differs from the case the chip names
the strap ("Silver / Blue band") and the swatch, the
deviceCode colour and the SKU colour are the strap.
Stored case colours from earlier builds stay allowed.

Mismatches found in the audit (case -> default strap):
Watch 46 Silver->Black, 42 Rose Gold->Pink; Active2
stainless Silver->Black leather, Gold 44->Brown /
40->Pink leather, Rose Gold->Violet; Watch3 Mystic
Bronze->Pink, Mystic Silver->Black; Watch4 40
Silver->White (44 Silver->Silver); Watch4 Classic 42
Silver->White (46->Silver); Watch5 40 Silver->Bora
Purple, 44 Silver->White; Watch6 Gold->Cream; FE
Silver->Blue; Ultra/Ultra 2025 Titanium Gray->Orange
Marine, Titanium Silver->Dark Gray Marine; Watch8
Silver->White; Watch9 Graphite->Black, Silver->Olive;
Ultra2 Titanium Gray->Black Marine, Titanium
Silver->Olive Marine. All other standard variants ship
a strap matching the case colour name/hue. Watch9 and
Ultra2 launched 22/07/2026, available 07/08/2026.

Sources: Samsung Newsroom launch releases per line;
Samsung US Watch4/4 Classic datasheets (explicit Case
vs Band colours); Samsung America Watch5/FE spec
sheets; Samsung Watch6 spec sheet; Samsung Support
Watch7/Ultra colour table (Gray->Orange, Silver->Dark
Gray); Samsung store buy pages for Watch8/9, Ultra
2025 and Ultra2 default bands. Bespoke/configurator
band swaps and special editions are out of scope: a
swapped band cannot be detected, user choice wins.

## Round 592: labels name case and strap explicitly

Owner feedback 26/12/2026 on the 18-line demo: chips
shortened to the strap name read as case colours
(Watch8 "White" is the Silver case's band; Watch9
"Black/Olive" are the Graphite/Silver cases' bands;
Ultra2 "Olive/Black" are the Titanium Silver/Gray
cases' Marine bands), Titanium Silver looked missing
from both Ultra generations, Active2 showed "Black"
twice with aluminium and stainless mixed, and Watch4
Silver looked duplicated/unlabelled. Catalog chips now
all read "Vỏ <case> · Dây <default strap>" with
size/material qualifiers (Active2 Nhôm/Thép, Watch4/
4 Classic/5 Silver by size, Active2 Gold by size);
the picker heading states the swatch is the strap.
The two Ultra generations are labelled "bản đầu" and
"bản nâng cấp" instead of years, per the owner's
earlier no-year picker rule; Titanium Silver is named
in both (Dark Gray Marine band, Samsung support colour
table) and in Ultra2 (Olive Marine; Titanium Gray
ships Black Marine, Samsung store SKUs). Active2
Rose Gold/Phantom Violet is the later 40mm aluminium
variant (Samsung Newsroom SG), grouped with aluminium.
No colour values changed; labelling only.
