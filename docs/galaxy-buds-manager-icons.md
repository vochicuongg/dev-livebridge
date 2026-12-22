# Galaxy Buds manager APKs and L/R/Hộp icons (Rounds 410-411)

REA of 14 Samsung manager APKs (resources.arsc + dex usage +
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
| pianomgr.apk | com.samsung.accessory.pianomgr | 7.0.25051551 | Buds Core (Round 411; newer 8.5.26070351 exists, not obtained) |
| gemstonemgr.apk | com.samsung.accessory.gemstonemgr | 8.0.25082151 | Buds3 FE (Round 411; newer 8.5.26070351 exists, not obtained) |

Round 411 obtained pianomgr/gemstonemgr (APK.now mirror;
Samsung certificate SHA-1
`9C:A5:17:0F:38:19:19:DF:E0:44:6F:CD:AB:18:B1:9A:14:3B:31:63`
verified, same as the other managers). Dex usage in
`HomeOneUI8xActivity` proves the sets below: pianomgr sets
only the generic trio (its `*_buds3` drawables are unused
shared-library entries); gemstonemgr sets only the buds3
trio. atticmgr 6.0.26031351 re-checked 2026-12-22 and is
still the latest Buds Pro Manager (AppBrain: latest,
updated March 2026).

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
| Buds Core | pianomgr | ic_battery_left | ic_battery_right | ic_battery_case |
| Buds3 | jellymgr | ic_battery_left_buds3 | ic_battery_right_buds3 | ic_battery_case_buds3 |
| Buds3 Pro | paranmgr | ic_battery_left_buds3 | ic_battery_right_buds3 | ic_battery_case_buds3 |
| Buds3 FE | gemstonemgr | ic_battery_left_buds3 | ic_battery_right_buds3 | ic_battery_case_buds3 |
| Buds4 / Buds4 Pro | budsunitemgr | ic_battery_left_buds4 | ic_battery_right_buds4 | ic_battery_case_buds4 |

The generic set is byte-identical across its managers;
the buds3 set across jellymgr/paranmgr/gemstonemgr. Buds3 L/R are exact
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
406) unchanged. Round 411 changed no mapping: the family
sets assumed in Round 410 were exactly right, now proven.
Feature REA of pianomgr/gemstonemgr/atticmgr found only the
shared hearablemgr library (fit/hearing/neck/lights/voice-
detect activities ship in every manager; model gating is
obfuscated), so no feature is proven or disproven by their
presence and the Round 353/354 catalog
(`docs/galaxy-buds-feature-matrix.md`) is unchanged.

## SystemUI L/R/Hộp and pill pair (2026-12-23 REA)

REA targets: `systemui-pa3q-android15.apk` (One UI 7) and
`systemui-pa3q-android16.apk` (One UI 8), resources.arsc
drawable table + dex const/field refs + jadx on the deciding
methods, plus the manager APKs above. Runtime lookup only;
no asset copied, nothing hand-drawn.

SystemUI has no `ic_battery_*` part icon. Its own L/R/Hộp
sets are the SoundCraft trios:

| Set | Names | Android 15 | Android 16 |
|---|---|---|---|
| Buds2 trio | `soundcraft_ic_buds2_left/right/case_solid` (21x22, 21x22, 22x22dp vectors) | absent | present |
| Buds2 pair | `soundcraft_ic_buds2_pair_solid` (38x22dp vector) | absent | present |
| Buds3 trio | `soundcraft_ic_buds3_left/right/case_solid` (54x66, 54x66, 66x66px webp) | present, set by the SoundCraft battery layout as L/R/Hộp icons | present |

How SystemUI maps models to generations (jadx):
`ManufacturerData.getDeviceIcon` category 21 (earbuds):
iconIndex 3 = stem if `isBuds3Device()` else
`list_ic_true_wireless_earbuds`, 4 =
`list_ic_true_wireless_earbuds`, 5 = `list_ic_earbuds_stem`,
6 = `list_ic_earbuds_buds4`.
`CachedBluetoothDevice.getIconDrawableForSolid` mirrors it:
index 3/4 = `systemui_ic_buds2_solid`, 5 =
`systemui_ic_buds3_solid`, 6 = `systemui_ic_buds4_solid`.
SoundCraft volume iconType 4 = `soundcraft_ic_buds2_left_solid`
(Android 16; `ic_buds2` on Android 15), 5 = `ic_buds3_pro`.
`MediaBluetoothHelper.getBudsIconDrawable`: semIconIndex
5379/5380 = `ic_buds2_left`, 5381 = `ic_buds3_left`.
So SystemUI has generation icons, not per-model icons: the
whole bean line (Buds/+/Live/Pro/Buds2/Buds2 Pro/FE/Core)
is the Buds2 family. `list_ic_bean` (Live bean shape) and
`ic_buds2`/`ic_buds3_pro`/`ic_buds3f` are single-earbud
glyphs; `ic_buds` is the two-earbud STEM pair.

Mapping now probed in `SamsungDeviceIcons`:

| Model | Pill pair (SystemUI) | L/R/Hộp first | Fallback |
|---|---|---|---|
| Buds (2019) | `soundcraft_ic_buds2_pair_solid` | fridaymgr `fd_home_gear_triathlon_left/right`; Hộp: popcornmgr `widget_buds_cradle_white`, then SystemUI `soundcraft_ic_buds2_case_solid` | generic manager trio |
| Buds Live | SystemUI `list_ic_bean` detailed solid + speaker grille/two holes, mirrored pair (Round 424) | SystemUI `list_ic_bean` detailed solid L / R (mirror), nub removed, grille/two holes, neobeanmgr `widget_buds_cradle_white` detailed solid Hộp (Round 426) | neobeanmgr widget L/R (no nub), Buds2 pair/trio, then generic manager trio |
| Buds+, Pro, Buds2, Buds2 Pro, FE, Core | `soundcraft_ic_buds2_pair_solid` | SystemUI `soundcraft_ic_buds2_left/right/case_solid` | exact manager generic trio, then other generic managers |
| Buds3, Buds3 Pro, Buds3 FE | `ic_buds` (stem pair) | SystemUI `soundcraft_ic_buds3_*_solid` (solid, see below) | manager `ic_buds3_main_*_solid`, then outline `ic_battery_*_buds3`, then buds4 set |
| Buds4, Buds4 Pro | exact SystemUI `systemui_ic_buds4_solid` composed as mirrored pair (Round 418) | exact SystemUI `systemui_ic_buds4_solid` L + mirror R, solid SystemUI `soundcraft_ic_buds3_case_solid` case (Round 420) | outline `list_ic_earbuds_buds4` pair, `ic_buds`; part fallback manager solid case, then exact outline Buds4 trio |
| UNKNOWN | `ic_buds`, then Buds2 pair | SystemUI `soundcraft_ic_buds3_*_solid` | manager `ic_buds3_main_*_solid`, buds3 outline sets, buds4 set |

On Android 15 none of the Buds2 trio/pair names exists, so
bean models fall through whole to the manager generic trio
(L/R/Hộp never mix generations) and the pill falls to the
single bean glyphs (`ic_buds2`, `systemui_ic_buds2_solid`
absent there, `list_ic_true_wireless_earbuds`,
`tw_ic_audio_buds_solid`) before the stem pair.

Buds (2019) case: fridaymgr's full drawable table has no
case/cradle drawable. The closest Samsung case is
popcornmgr `widget_buds_cradle_white` (Buds+ wide pill
case, 168x108px, outline like fridaymgr's L/R; neobeanmgr/
atticmgr cradles are the square Live/Pro case, 135x108px),
then SystemUI's Buds2 case, then the generic manager case
(small outline pill, the style mismatch beside solid L/R).

Aspect bug (owner screenshot 2026-12-23, Buds2 pill pair
squeezed narrow in the blue square): `loadBitmap` stretched
every drawable's bounds to the full 192x192 canvas. The
Buds2 pair is 38x22dp, so it was compressed to 58% width.
`fittedBounds` now fits the intrinsic aspect inside the
square canvas, centred; square glyphs are unchanged. This
also fixes `widget_buds_cradle_white` (168x108) and
`soundcraft_ic_buds3_left_solid` (54x66).

## Solid vs outline from Buds3 on (2026-12-23 REA)

Owner: Buds3 and later icons must be solid white, not white
outline. Every candidate drawable was rasterised (vector
pathData flattened, PNG/webp alpha) and measured: alpha
coverage and enclosed-hole fraction inside the glyph bbox.
Outline glyphs have a large enclosed hole; solid glyphs only
a small detail cutout.

| Drawable | Coverage | Enclosed hole | Verdict |
|---|---|---|---|
| manager `ic_battery_left/right_buds3` (= SystemUI `list_ic_earbuds_stem`) | 0.30 | 0.27 | outline |
| manager `ic_battery_case_buds3` | 0.34 | 0.55 | outline |
| budsunitemgr `ic_battery_left/right_buds4` | 0.38 | 0.26 | outline |
| budsunitemgr `ic_battery_case_buds4` | 0.47 | 0.48 | outline |
| SystemUI `soundcraft_ic_buds3_left/right_solid` (A15 = A16 assets) | 0.46 | 0.07 | solid |
| SystemUI `soundcraft_ic_buds3_case_solid` | 0.80 | 0.00 | solid |
| manager `ic_buds3_main_left/right_solid` (jelly/paran/gemstone) | 0.46 | 0.07 | solid, same assets as SoundCraft |
| manager `ic_buds3_mainpair_solid` | 0.80 | 0.00 | solid **case** despite the name |
| SystemUI `ic_buds` (pair) | 0.47 | 0.03 | solid pair, unchanged |
| SystemUI `ic_buds3_pro` / `ic_buds3f` | 0.50 | 0.08 | solid |
| SystemUI `list_ic_earbuds_steam_solid` / `tw_ic_audio_buds3_solid` / `systemui_ic_buds3_solid` | 0.49-0.50 | 0.08 | solid |
| SystemUI `list_ic_earbuds_buds4` | 0.35 | 0.28 | outline |
| SystemUI `systemui_ic_buds4_solid` (A16 only, single left-shape glyph) | 0.42 | 0.01 | solid, no right/case |
| `widget_ic_buds_white` / `widget_ic_case_white` (jellymgr) | 0.27 / 0.40 | 0.38 / 0.48 | outline |

No solid Buds4 L/R/Hộp trio exists in SystemUI Android 15/16,
budsunitemgr 9.0/9.5, watchmanager, or any other manager APK
on hand (full drawable-name search for `buds4.*solid` /
`main_*_solid`); berry/zenith/pearl managers carry only
`ic_buds3_mainpair_solid` (case), so they are never listed for
the main-solid set. Buds4/4 Pro therefore probe the solid
Buds3 trio first (straight stem, square case) with the exact
outline buds4 trio next — solid per owner direction, shape
compromise flagged for device test. Pair/single fallbacks
likewise probe `*_solid` before the outline stem/buds4
glyphs. The solid trio PNG/webp assets carry padding (glyph
42x56 in a 54x66 canvas), so they render slightly smaller in
the same slot than the outline vectors; no trim applied.

Round 418: bean pair/single glyphs are alpha-normalized to 29/30 of the
192px canvas (aspect preserved, only transparent padding cropped) so
Galaxy Buds (2019) and the other bean models match the Buds3+ pair
visual size in the Now Bar badge. Buds4/4 Pro use their exact SystemUI
glyph as above.

Round 419: the Buds4/4 Pro mirrored pair no longer draws the single
glyph's whole square 192px canvas into each 96x192 half (that squeezed
it 50% horizontally, owner screenshot 2026-12-23). The glyph is cropped
to its alpha bounds and both copies are placed with one uniform scale
in the same 29/30 visual box, centred with an 8px gap, so the pair
keeps Samsung's proportions at the same visual size as the other pairs.

Round 420: REA of SystemUI Android 15/16 and budsunitemgr
9.0/9.5 found no exact solid Buds4 case. The only Buds4
case candidates are outline `ic_battery_case_buds4`
(coverage 0.47, enclosed hole 0.48) and, in 9.5,
`ic_device_t1_case` (even-odd outline path). Buds4 and
later therefore use SystemUI's solid
`soundcraft_ic_buds3_case_solid` first (coverage 0.80,
hole 0.00), then the identical manager
`ic_buds3_mainpair_solid`, with the exact outline Buds4
case only after both. L/R remain the exact solid SystemUI
Buds4 glyph and its mirror.

Round 421: Buds Live REA. SystemUI Android 15/16 ships exactly
one Live-shaped glyph, `list_ic_bean` (24x24dp single bean,
byte-identical in both, outline stroke #252525, coverage
0.136); no Live pair and no Live L/R/case trio exists in
SystemUI, and the name/id has no dex usage there (legacy
settingslib resource). The exact bean trio is neobeanmgr's
widget PNGs `widget_buds_left_white` /
`widget_buds_right_white` / `widget_buds_cradle_white`
(108x108, 108x108, 135x108, outline, dex-used). Per the
owner's solid direction, Live probes
`list_ic_bean#livedetailpair` first for the pill, the
widget L/R with `#livedetail`, and the cradle with
`#detail`. Round 421 flood-filled the enclosed interior plain
and the owner screenshot (2026-12-23) showed a detail-less
blob: the rear-bean arc, L/R sensor marks and cradle lid
line were erased. Round 423 fills the interior solid, then
carves Samsung's own stroke/detail alpha back out as
transparent grooves (`255 - alpha` inside the flood
boundary, exterior transparent), so the body stays solid
with Samsung's detail legible. Nothing copied or
hand-drawn; Buds2 pair/trio and the generic manager trio
remain fallbacks. The exact manager L/R/Hộp trio stays
ahead of SystemUI for parts because it carries the sensor
marks and cradle the single SystemUI bean glyph lacks.


Round 424: owner supplied a Buds Live earbud photo and asked
for its small details in the pill/L/R icons, narrowed to the
speaker grille and two small holes. Those three details are
carved into the Round 423 detailed-solid body at fractions of
Samsung's own glyph alpha bounds (pill profile accounts for
`list_ic_bean`'s rear-bean arc inside its bounds; part profile
maps the manager bean body directly). The grille is a tilted
transparent oval with a restored mesh-dot grid; the holes sit
on the convex side. Orientation is detected from the glyph's
mid-height insets (convex side reaches its bound, concave side
is inset), so manager L/R mirror correctly. Only the largest
connected stroke is carved as the outline groove, so the
manager glyphs' separate interior marks do not duplicate the
photo details. Silhouette remains Samsung's; nothing copied.

Round 425: owner asked to drop the two rear-bean nubs atop
the pill pair and the spare outline ring on pill/L/R, and to
sharpen the icon. The detailed-solid mask now keeps only its
largest connected component: the carved outline groove
separates the body interior from `list_ic_bean`'s rear-bean
crescent and from the stroke's outer anti-aliased fringe
(`255 - alpha` had turned that fringe into a faint ring).
The same mask serves pill and manager L/R, so both lose the
ring; the cradle (`#detail`) is unchanged. A steepened alpha
ramp (midpoint unchanged) crisps the body edge, grille and
holes at Now Bar size. Grille/hole placement still uses the
original glyph bounds.

Round 426: owner reversed Round 425's nub removal — the
rear-bean crescent stays on the pill pair and on L/R —
and called the edge jagged. L/R therefore switch from
the neobeanmgr widget bean (no nub) to SystemUI
`list_ic_bean` itself, mirrored for the left ear, with
the neobeanmgr cradle still answering Hộp and the
widget trio as fallback. The mask keeps the body plus
compact substantial components (crescent ~13% of body
area, bbox ~79%x41% of body, fill ~0.31) and still
drops the fringe ring (whole-glyph bbox, fill < 0.1).
Anti-jaggies: the Live glyph renders at 4x (768), the
mask gets a smoothstep S-curve instead of Round 425's
clipped linear ramp, then box-downsamples (area
average) back to 192. The speaker grille shrinks to
0.066/0.074 of glyph bounds (was 0.088/0.098).


Round 427: owner called the small-size Buds Live pill pair
quite large beside the other pill icons. Measured in the
192px canvas, the composed Live pair was 186x156px, while
Samsung's designed pair glyphs are about 186x111px (bean
pair, alpha-normalized) and 192x119px (stem pair). Only the
Live pill pair now caps its height at 60% of the canvas
(115px, pair about 140x115px, centred, aspect preserved);
L/R part icons and the Buds4 mirrored pair are unchanged.

Round 428: owner asked for larger L/R icons in the Now
Bar. The battery-row L/R slot grows from 22dp wide with
2dp top padding (18dp effective) to 24dp wide with no
top padding (20dp effective), margin end 8dp -> 6dp so
the label/bar footprint is unchanged; the case slot is
unchanged. The Buds Live bean glyph itself is only
about 128px tall in its 192px canvas, so its L/R bitmap
is alpha-normalized to 80% of the canvas (about 154px,
roughly 16dp in the row); other models keep Samsung's
shipped part-icon scale. The same round converts every
Buds train/liquid AVD animator from dozens of sequential
15-16ms objectAnimators to one objectAnimator clock with
keyframes carrying the identical endpoints, durations and
interval interpolators, so SystemUI interpolates the
destination liquid continuously at vsync instead of
chaining animator start/stop boundaries that read as
steps entering the station.
Far jumps also align to the golden two-mode head speed
in this round: 3-mode 1<->3 and 4-mode 1<->4 already
span the full width and keep 520+260ms (Now Bar) /
573+317ms (home), while 4-mode 1<->3 and 2<->4 (and
reverse) scale travel by span and arrival by arrival
head distance to 347+158ms / 382+194ms, the same
average head speed as two-mode in both legs. Adjacent
hops keep the Round 417 sub-linear timing.
The liquid source/destination animators are single
objectAnimators driven by C1 monotone-cubic path
interpolators fitted to the Round 421 curve, so
SystemUI evaluates one smooth path at vsync instead of
chained 15ms linear segments whose velocity jumps made
the destination liquid climb in visible steps.
Three/four-mode arrival also keeps head speed at tail
entry (end slope 1) and post-fill starts at the exact
cap liquid velocity, instead of both easing through
rest at the 1/3 / 1/2 cap; that collapse-and-surge was
the remaining step-climb. Golden two-mode still eases
to rest at full. Simulated 3/4-mode switches confirm
before the arrival-post deadline instead of parking
130ms at the hold.

Round 430: owner reported the Buds Live L/R icons were
swapped. The native SystemUI `list_ic_bean` glyph is the
left earbud (as the pill pair already assumed), so the
part icons now use it as-is for L and mirrored for R;
Round 426 had the mirror on L. Pill, case, fallback trio,
size and grille/holes detail are unchanged.
Round 430 also removes the rear-bean nub from the
Buds Live pill pair and L/R icons (owner: Buds Live
has no nub); only the bean body survives the mask,
grille and two holes unchanged.
Round 430 also enlarges only the small-size Buds
Live pill (standby chip) to the same 186px-wide
visual box as the other small pill icons; the
standard Now Bar pill keeps Round 427's 60% height
cap (about 140x115px) unchanged.
