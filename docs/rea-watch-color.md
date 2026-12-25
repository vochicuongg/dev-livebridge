# REA: Galaxy Watch case colour (Round 547)

Question: can the Watch Now Bar theme follow the physical
case colour of the connected Galaxy Watch, for the whole
model catalog, without Shizuku/Accessibility/root and
without installing anything on the watch?

## Evidence

- Galaxy Wearable (`com.samsung.android.app.watchmanager`
  2.2.72.26092361, REA 2026-12-25): no colour classes, no
  `device_color` / `watch_color` / `color_code` /
  `deviceColor` / `watchColor` strings, no `SM-R...` model
  codes in dex strings.
- `DashboardContentProvider`
  (`com.samsung.android.wearable.deviceinfocontentprovider.provider`,
  see `docs/rea-wearable-watch-battery.md`): `dashboard_table`
  has no colour column, and reads are signature-gated
  (`ACCESS_UNIFIED_HOST_MANAGER`).
- Samsung Battery widget (hidden host, Rounds 510-546):
  carries label + percent + charging bolt node only.
- Bluetooth stack: name/alias, service UUIDs, class, stack
  battery. Unlike Galaxy Buds (device-ID service UUID
  `d908aab5-...` maps to model+colour, Round 431), no Watch
  device-ID-to-colour mapping was found in watchmanager or
  public sources.
- Model alone cannot prove case colour: Watch FE ships
  Black / Pink Gold / Silver; Watch8 Graphite / Silver;
  Watch8 Classic Black / White; Watch Ultra Titanium
  Blue / Silver / Gray / White (Samsung, 2026-12-25).

## Conclusion / implemented behaviour

Exact case colour is not readable for every watch. Round
547 therefore applies, in order:

1. User choice per watch (Thiết bị trên Now Bar → Màu Now
   Bar đồng hồ), stored by capsule key, always wins.
2. Explicit colour word in the Bluetooth name/alias
   (English + Vietnamese, e.g. "Pink Gold", "xanh lá").
3. Signature theme colour for the recognised model (same
   model set as the ETA catalog) — a model theme, not a
   claim about the physical case.
4. Default capsule blue for an unrecognised watch.

Theme colours are dark/saturated so white pill text stays
readable. Only the single-Watch capsule bridge/chip colour
changes; Buds, ranking (Buds first, Watch immediately
after), pill/card geometry, ETA and ~1s charging refresh
are untouched.
