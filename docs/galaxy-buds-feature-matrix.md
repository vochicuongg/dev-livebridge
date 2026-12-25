# Galaxy Buds feature matrix (Round 579)

Catalog source of truth: `GalaxyBudsModel.kt`. UI visibility and
the native command guard both use it; a feature not listed for
the connected model is hidden and its SPP command is refused.
UNKNOWN guesses nothing: About only, no noise slider.

Legend: **direct** = LiveBridge sends a real SPP command
and/or runs the phone-side engine itself (Round 579: 360,
neck, Bixby/voice, voice notifications, hearing, Blade
Lights — no Samsung-app delegation); **delegate** column
below is historical Round 353 wording, superseded by the
Round 579 notes; **hidden** = not offered by that model.
Firmware update is excluded by owner decision.

| Model | Noise | EQ | Touch | Direct extras | Delegate | Hidden / unproven |
|---|---|---|---|---|---|---|
| Buds SM-R170 | Ambient/Off | 5 presets | tap/hold | in-ear, find, rename, reset | notifications | gaming, seamless, balance, voice wake-up, 360, fit |
| Buds+ SM-R175 | Ambient/Off | 5 presets | tap/hold | gaming, seamless (rev ≥11), in-ear, find, rename, reset | notifications | balance, voice wake-up, 360, fit |
| Buds Live SM-R180 | ANC/Off | 5 presets | tap/hold | gaming, seamless (rev ≥3), balance (rev ≥7), in-ear, find, rename, reset | notifications, voice, 360, hearing | fit, voice detect, adaptive |
| Buds Pro SM-R190 | ANC/Ambient/Off | 5 presets | tap/hold | gaming, seamless, voice detect, balance (rev ≥5), one-ear (rev ≥8), in-ear, find, rename, reset | notifications, voice, 360 | fit, adaptive, hearing |
| Buds2 SM-R177 | ANC/Ambient/Off | 5 presets | tap/hold, call (rev ≥7) | gaming, seamless, balance, one-ear (rev ≥3), fit, in-ear, find, rename, reset | notifications, voice, 360 | voice detect, adaptive |
| Buds2 Pro SM-R510 | ANC/Ambient/Off | 5 presets | tap/hold, call (rev ≥1) | gaming, seamless, voice detect, balance, one-ear, fit, in-ear, find, rename, reset | notifications, voice, 360, hearing, neck | adaptive EQ (Samsung TBU), custom EQ |
| Buds FE SM-R400N | ANC/Ambient/Off | 5 presets | tap/hold, call | gaming, seamless, balance, one-ear, fit, in-ear, find, rename, reset | notifications, voice, hearing | 360, voice detect, adaptive |
| Buds Core SM-R410 | ANC/Ambient/Off | 5 presets | tap/hold, call | gaming, seamless, balance, one-ear, in-ear, find, rename, reset | notifications | voice wake-up, 360, fit/hearing (unresolved in Samsung docs) |
| Buds3 SM-R530 | ANC/Off | 6 presets + custom 9-band | pinch/swipe/call | gaming, seamless, adaptive EQ, balance, one-ear, voice boost pair (rev ≥3), in-ear, find, rename, reset | notifications, voice, 360, neck | ambient, voice detect, fit, lights, hearing |
| Buds3 Pro SM-R630 | ANC/Adaptive/Ambient/Off | 6 presets + custom | pinch/swipe/call | gaming, seamless, voice detect, adaptive EQ, balance, one-ear, fit, in-ear, find, rename, reset | notifications, voice, 360, hearing, lights, neck | voice boost pair (not proven for this model) |
| Buds3 FE SM-R420 | ANC/Ambient/Off | 6 presets, no custom (REA) | pinch/swipe/call | gaming, seamless, balance, one-ear, fit, in-ear, find, rename, reset | notifications, voice, 360 | voice detect, adaptive, neck, lights |
| Buds4 SM-R540 | ANC/Adaptive/Ambient/Off | 6 presets + custom | pinch/swipe/call | gaming, seamless, adaptive EQ, balance, one-ear, in-ear, find, rename, reset | notifications, voice, 360, neck | voice detect, fit, hearing, lights |
| Buds4 Pro SM-R640 | ANC/Adaptive/Ambient/Off | 6 presets + custom | pinch/swipe/call | gaming, seamless, voice detect, adaptive EQ, balance, one-ear, fit, in-ear, find, rename, reset | notifications, voice, 360, hearing, neck | lights (removed), voice boost pair |
| UNKNOWN | none | none | none | About only | none | everything until model is identified |

## Protocol notes

- Noise: modern msg 120 (Buds Pro onward); legacy Ambient
  msg 128 (Buds/Buds+); legacy ANC msg 152 (Live). UUIDs:
  legacy `00001102…`, standard `00001101…`, modern
  `2e73a4ad…`.
- Touch lock msg 144 payload by generation: 5 bytes legacy,
  5/7 standard tap, 9 Buds3 pinch, 10 Buds4 pinch.
- Gaming: msg 135 payload `[2/0]` pre-Buds3, msg 133
  payload `[1/0]` Buds3 generation (REA).
- Preset EQ msg 134: original Buds `[enabled, preset+5]`;
  pre-Buds3 one byte `0=off, 1..5`; Buds3 generation
  `0=Balanced, 1..5, 7=Custom`. Custom table msg 137 is
  Buds3 generation only and is never forgotten by presets.
- Find start: msg 160 older models, msg 166 Buds3
  generation incl. Pro/FE/Buds4 (REA).
- Fit test msg 157/158 only on catalogued models. Buds3
  firmware ignores it (device proof 2026-12-21).
- Round 579 REA protocol: Blade Lights style rides msg 144
  10-byte payload [8] (3 Pro/3 FE only), sync/off msg 142;
  hearing customize-ambient msg 130 6-byte, readback ext
  [25]/[26]; 360 msg 124 [spatial, head] (1-byte Live/Pro),
  sensor control msg 195, GRV msg 194, phone rendering via
  headtracking parameters gated by Samsung floating feature;
  neck msg 201 + pose engine + reminder notification;
  Bixby wake msg 151, language 153, keyword 102, hot
  commands msg 100, wake event msg 154; voice notifications
  phone TTS with msg 164 start/done and msg 165 stop.
- Revision-gated features stay hidden/refused until an
  extended-status frame proves the firmware revision.

## Evidence still needed

Only Buds3 on the owner's Flip5 is device-proven. Before
calling another model supported, capture on that model:
model/device-ID detection, status/extended-status frames
(charging byte offset, ext revision), noise ACK + confirmed
mode, EQ preset ACK/audible change, touch payload ACK,
find start/stop/mute, fit result (where catalogued), and
reset only with a pair the owner accepts re-pairing.
Round 579 features still need per-model device logs
(ACK/readback + audible/visible effect) before being called
device-proven; only Buds3 is owner-testable today. Siren,
auto-power and head gestures stay hidden until REA proves
payload + model + revision.
