import 'dart:async';

import 'package:flutter/material.dart';

import 'notification_color_picker.dart';

/// Round 571: Watch colour choice is no longer free-form.
/// The owner picks the device colour (automatic proven
/// colour), one official colour from the 18 Galaxy Watch
/// lines below (strap colours Bora Purple / Orange
/// included at his request), or the default blue.
const int watchDefaultBlueArgb = 0xFF2E7CF6;

/// Round 589: preview swatch while the real case colour is
/// still unknown. It must never be the default blue: a blue
/// "Màu thiết bị" row beside a blue "Xanh mặc định" row told
/// owners their watch colour IS blue (user feedback
/// 26/12/2026). Neutral grey claims nothing.
const int watchUnknownDeviceColorArgb = 0xFF6B7280;

class WatchColorSelection {
  const WatchColorSelection.device() : colorArgb = null;
  const WatchColorSelection.color(this.colorArgb);

  /// Null means "Màu thiết bị" (automatic).
  final int? colorArgb;
}

class WatchCatalogColor {
  const WatchCatalogColor(this.name, this.colorArgb);
  final String name;
  final int colorArgb;
}

class WatchCatalogLine {
  const WatchCatalogLine(this.line, this.colors);
  final String line;
  final List<WatchCatalogColor> colors;
}

const int _black = 0xFF383D42;
const int _midnightBlack = 0xFF2F343A;
const int _pinkGold = 0xFFD07482;
const int _silver = 0xFF8F9BA8;
const int _seaGreen = 0xFF3FA58A;
const int _cloudSilver = 0xFFA7B4BE;
const int _aquaBlack = 0xFF35424A;
const int _green = 0xFF3DA164;
const int _moonrockBeige = 0xFFCBB79A;
const int _thomBrowneSilver = 0xFFB8C0C8;
const int _graphite = 0xFF575F6C;
const int _sapphire = 0xFF2B5DB1;
const int _boraPurple = 0xFF8C78C4;
const int _blackTitanium = 0xFF3A3F45;
const int _grayTitanium = 0xFF66717D;
const int _cream = 0xFFD6BE96;
const int _white = 0xFF9FAAB5;
const int _titaniumBlue = 0xFF2E71B7;
const int _orange = 0xFFE86F28;
const int _feBlue = 0xFF6E9CC4;
// Round 591: default-strap colours that differ from case.
const int _lightPink = 0xFFE3A6B8;
const int _violet = 0xFF7B6FD6;
const int _brown = 0xFF8A5A33;
const int _olive = 0xFF7E914D;
const int _darkGray = 0xFF454B52;
const int _scarlet = 0xFFC93A3A;
const int _red = 0xFFD64545;
const int _yellow = 0xFFE3C341;
const int _fitBlue = 0xFF4A7FC7;
const int _fitPink = 0xFFD86F95;

/// Round 591 (owner request): colours of all 18 Galaxy
/// Watch lines follow the manufacturer's DEFAULT strap
/// shipped in the box, not the case. Round 592 (owner
/// feedback): every chip is labelled explicitly
/// "Vỏ <case> · Dây <default strap>" because the demo
/// that shortened chips to the strap name read as case
/// colours (Watch8 "White", Watch9 "Black/Olive",
/// Ultra2 "Olive/Black") and hid Titanium Silver.
/// Size/material qualifiers separate look-alikes:
/// Active2 aluminium vs stainless (two black straps),
/// Watch4/4 Classic/5 Silver by size. The two Ultra
/// generations are "bản đầu" / "bản nâng cấp" — the
/// owner removed years from picker labels, so no
/// (2024)/(2025). Swatch is always the strap colour.
/// Researched 26/12/2026 from Samsung Newsroom,
/// datasheets, support colour tables and store buy
/// pages; audit table in docs/rea-watch-color.md.
const List<WatchCatalogLine> watchColorCatalog = <WatchCatalogLine>[
  WatchCatalogLine('Galaxy Watch', <WatchCatalogColor>[
    WatchCatalogColor('46mm · Vỏ Silver · Dây Black', _black),
    WatchCatalogColor('Vỏ Midnight Black · Dây Black', _midnightBlack),
    WatchCatalogColor('42mm · Vỏ Rose Gold · Dây Pink', _lightPink),
  ]),
  WatchCatalogLine('Galaxy Watch Active', <WatchCatalogColor>[
    WatchCatalogColor('Vỏ Silver · Dây Silver', _silver),
    WatchCatalogColor('Vỏ Black · Dây Black', _black),
    WatchCatalogColor('Vỏ Rose Gold · Dây Rose Gold', _pinkGold),
    WatchCatalogColor('Vỏ Sea Green · Dây Sea Green', _seaGreen),
  ]),
  WatchCatalogLine('Galaxy Watch Active2', <WatchCatalogColor>[
    WatchCatalogColor('Nhôm · Vỏ Cloud Silver · Dây Cloud Silver', _cloudSilver),
    WatchCatalogColor('Nhôm · Vỏ Aqua Black · Dây Aqua Black', _aquaBlack),
    WatchCatalogColor('Nhôm · Vỏ Pink Gold · Dây Pink Gold', _pinkGold),
    WatchCatalogColor('Nhôm 40mm · Vỏ Rose Gold · Dây Phantom Violet', _violet),
    WatchCatalogColor('Thép · Vỏ Silver · Dây Black', _black),
    WatchCatalogColor('Thép · Vỏ Black · Dây Black', _black),
    WatchCatalogColor('Thép 44mm · Vỏ Gold · Dây Brown', _brown),
    WatchCatalogColor('Thép 40mm · Vỏ Gold · Dây Pink', _lightPink),
  ]),
  WatchCatalogLine('Galaxy Watch3', <WatchCatalogColor>[
    WatchCatalogColor('41mm · Vỏ Mystic Bronze · Dây Pink', _lightPink),
    WatchCatalogColor('Vỏ Mystic Silver · Dây Black', _black),
    WatchCatalogColor('45mm · Vỏ Mystic Black · Dây Black', _black),
  ]),
  WatchCatalogLine('Galaxy Watch4', <WatchCatalogColor>[
    WatchCatalogColor('Vỏ Black · Dây Black', _black),
    WatchCatalogColor('44mm · Vỏ Silver · Dây Silver', _silver),
    WatchCatalogColor('40mm · Vỏ Silver · Dây White', _white),
    WatchCatalogColor('40mm · Vỏ Pink Gold · Dây Pink Gold', _pinkGold),
    WatchCatalogColor('44mm · Vỏ Green · Dây Green', _green),
    WatchCatalogColor('Vỏ Moonrock Beige · Dây Moonrock Beige', _moonrockBeige),
  ]),
  WatchCatalogLine('Galaxy Watch4 Classic', <WatchCatalogColor>[
    WatchCatalogColor('Vỏ Black · Dây Black', _black),
    WatchCatalogColor('46mm · Vỏ Silver · Dây Silver', _silver),
    WatchCatalogColor('42mm · Vỏ Silver · Dây White', _white),
    WatchCatalogColor('Vỏ Thom Browne Silver · Dây Thom Browne Silver', _thomBrowneSilver),
  ]),
  WatchCatalogLine('Galaxy Watch5', <WatchCatalogColor>[
    WatchCatalogColor('Vỏ Graphite · Dây Graphite', _graphite),
    WatchCatalogColor('44mm · Vỏ Silver · Dây White', _white),
    // Bora Purple is the 40mm Silver case's default strap.
    WatchCatalogColor('40mm · Vỏ Silver · Dây Bora Purple', _boraPurple),
    WatchCatalogColor('40mm · Vỏ Pink Gold · Dây Pink Gold', _pinkGold),
    WatchCatalogColor('44mm · Vỏ Sapphire · Dây Sapphire', _sapphire),
  ]),
  WatchCatalogLine('Galaxy Watch5 Pro', <WatchCatalogColor>[
    WatchCatalogColor('Vỏ Black Titanium · Dây Black Titanium', _blackTitanium),
    WatchCatalogColor('Vỏ Gray Titanium · Dây Gray Titanium', _grayTitanium),
  ]),
  WatchCatalogLine('Galaxy Watch6', <WatchCatalogColor>[
    WatchCatalogColor('Vỏ Graphite · Dây Graphite', _graphite),
    WatchCatalogColor('40mm · Vỏ Gold · Dây Cream', _cream),
    WatchCatalogColor('44mm · Vỏ Silver · Dây Silver', _silver),
  ]),
  WatchCatalogLine('Galaxy Watch6 Classic', <WatchCatalogColor>[
    WatchCatalogColor('Vỏ Black · Dây Black', _black),
    WatchCatalogColor('Vỏ Silver · Dây Silver', _silver),
  ]),
  // Samsung lists the FE case as Black / Pink Gold /
  // Silver; the Silver case ships with a blue band and
  // is widely sold/recognised as the blue FE.
  WatchCatalogLine('Galaxy Watch FE', <WatchCatalogColor>[
    WatchCatalogColor('Vỏ Black · Dây Black', _black),
    WatchCatalogColor('Vỏ Pink Gold · Dây Pink Gold', _pinkGold),
    WatchCatalogColor('Vỏ Silver · Dây Blue', _feBlue),
  ]),
  WatchCatalogLine('Galaxy Watch7', <WatchCatalogColor>[
    WatchCatalogColor('Vỏ Green · Dây Green', _green),
    WatchCatalogColor('40mm · Vỏ Cream · Dây Cream', _cream),
    WatchCatalogColor('44mm · Vỏ Silver · Dây Silver', _silver),
  ]),
  WatchCatalogLine('Galaxy Watch Ultra (bản đầu)', <WatchCatalogColor>[
    WatchCatalogColor('Vỏ Titanium Silver · Dây Dark Gray', _darkGray),
    // Orange is Titanium Gray's default Marine band.
    WatchCatalogColor('Vỏ Titanium Gray · Dây Orange', _orange),
    WatchCatalogColor('Vỏ Titanium White · Dây White', _white),
  ]),
  WatchCatalogLine('Galaxy Watch8', <WatchCatalogColor>[
    WatchCatalogColor('Vỏ Graphite · Dây Graphite', _graphite),
    WatchCatalogColor('Vỏ Silver · Dây White', _white),
  ]),
  WatchCatalogLine('Galaxy Watch8 Classic', <WatchCatalogColor>[
    WatchCatalogColor('Vỏ Black · Dây Black', _black),
    WatchCatalogColor('Vỏ White · Dây White', _white),
  ]),
  WatchCatalogLine('Galaxy Watch Ultra (bản nâng cấp)', <WatchCatalogColor>[
    WatchCatalogColor('Vỏ Titanium Blue · Dây Blue', _titaniumBlue),
    WatchCatalogColor('Vỏ Titanium Gray · Dây Orange', _orange),
    WatchCatalogColor('Vỏ Titanium Silver · Dây Dark Gray', _darkGray),
    WatchCatalogColor('Vỏ Titanium White · Dây White', _white),
  ]),
  WatchCatalogLine('Galaxy Watch9', <WatchCatalogColor>[
    WatchCatalogColor('Vỏ Graphite · Dây Black', _black),
    WatchCatalogColor('40mm · Vỏ Cream · Dây Cream', _cream),
    WatchCatalogColor('44mm · Vỏ Silver · Dây Olive', _olive),
  ]),
  WatchCatalogLine('Galaxy Watch Ultra2', <WatchCatalogColor>[
    WatchCatalogColor('Vỏ Titanium Silver · Dây Olive', _olive),
    WatchCatalogColor('Vỏ Titanium Gray · Dây Black', _black),
  ]),
];

/// Round 635: official colours of the seven released
/// Galaxy Fit / Gear Fit lines. Fit4 is not listed: its
/// colours are not proven yet, so no catalog is invented.
const List<WatchCatalogLine> fitColorCatalog = <WatchCatalogLine>[
  WatchCatalogLine('Galaxy Fit3', <WatchCatalogColor>[
    WatchCatalogColor('Gray', _grayTitanium),
    WatchCatalogColor('Silver', _silver),
    WatchCatalogColor('Pink Gold', _pinkGold),
  ]),
  WatchCatalogLine('Galaxy Fit2', <WatchCatalogColor>[
    WatchCatalogColor('Black', _black),
    WatchCatalogColor('Scarlet', _scarlet),
  ]),
  WatchCatalogLine('Galaxy Fit', <WatchCatalogColor>[
    WatchCatalogColor('Black', _black),
    WatchCatalogColor('Silver', _silver),
  ]),
  WatchCatalogLine('Galaxy Fit e', <WatchCatalogColor>[
    WatchCatalogColor('Black', _black),
    WatchCatalogColor('White', _white),
    WatchCatalogColor('Yellow', _yellow),
  ]),
  WatchCatalogLine('Gear Fit2 Pro', <WatchCatalogColor>[
    WatchCatalogColor('Black', _black),
    WatchCatalogColor('Red', _red),
  ]),
  WatchCatalogLine('Gear Fit2', <WatchCatalogColor>[
    WatchCatalogColor('Black', _black),
    WatchCatalogColor('Blue', _fitBlue),
    WatchCatalogColor('Pink', _fitPink),
  ]),
  WatchCatalogLine('Gear Fit', <WatchCatalogColor>[
    WatchCatalogColor('Black', _black),
    WatchCatalogColor('Gray', _grayTitanium),
    WatchCatalogColor('Orange', _orange),
  ]),
];

class WatchColorCatalogPickerSheet extends StatefulWidget {
  const WatchColorCatalogPickerSheet({
    super.key,
    required this.currentColorArgb,
    required this.deviceColorArgb,
    required this.isUserChoice,
    this.refreshDeviceColorArgb,
    this.title = 'Màu Now Bar đồng hồ',
    this.catalog = watchColorCatalog,
    this.catalogTitle =
        'Custom theo màu dây mặc định 18 dòng Galaxy Watch\n(chấm màu là dây; nhãn ghi Vỏ · Dây)',
    this.deviceNoun = 'đồng hồ',
  });

  /// Effective colour now (automatic or user choice).
  final int? currentColorArgb;

  /// Round 572: automatic device colour, previewed on the
  /// "Màu thiết bị" row even while a custom colour is active.
  final int? deviceColorArgb;
  final bool isUserChoice;

  /// Round 590: while the real colour is still unknown the
  /// sheet polls this loader, so the preview turns into the
  /// detected case colour in place once automatic capture
  /// lands — no close/reopen, no manual capture tap.
  final Future<int?> Function()? refreshDeviceColorArgb;
  final String title;
  final List<WatchCatalogLine> catalog;
  final String catalogTitle;
  final String deviceNoun;

  @override
  State<WatchColorCatalogPickerSheet> createState() =>
      _WatchColorCatalogPickerSheetState();
}

class _WatchColorCatalogPickerSheetState
    extends State<WatchColorCatalogPickerSheet> {
  Timer? _detectTimer;
  int? _deviceColorArgb;
  int _detectAttempts = 0;
  bool _detecting = false;

  @override
  void initState() {
    super.initState();
    _deviceColorArgb = widget.deviceColorArgb;
    if (_deviceColorArgb == null &&
        widget.refreshDeviceColorArgb != null) {
      _detecting = true;
      _detectTimer = Timer.periodic(
        const Duration(seconds: 1),
        (_) => unawaited(_pollDeviceColor()),
      );
      unawaited(_pollDeviceColor());
    }
  }

  Future<void> _pollDeviceColor() async {
    if (!mounted || _deviceColorArgb != null) return;
    _detectAttempts++;
    int? color;
    try {
      color = await widget.refreshDeviceColorArgb?.call();
    } catch (_) {}
    if (!mounted) return;
    if (color != null) {
      _detectTimer?.cancel();
      setState(() {
        _deviceColorArgb = color;
        _detecting = false;
      });
    } else if (_detectAttempts >= 25) {
      _detectTimer?.cancel();
      setState(() => _detecting = false);
    }
  }

  @override
  void dispose() {
    _detectTimer?.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final int? currentColorArgb = widget.currentColorArgb;
    final int? deviceColorArgb = _deviceColorArgb;
    final bool isUserChoice = widget.isUserChoice;
    final TextTheme textTheme = Theme.of(context).textTheme;
    return ConstrainedBox(
      constraints: BoxConstraints(
        maxHeight: MediaQuery.sizeOf(context).height * 0.78,
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(
            widget.title,
            style: textTheme.titleMedium?.copyWith(
              fontWeight: FontWeight.w800,
            ),
          ),
          const SizedBox(height: 12),
          _ChoiceRow(
            label: 'Màu thiết bị',
            description: deviceColorArgb != null
                ? 'Tự nhận diện màu thiết bị thật'
                : _detecting
                ? 'Đang tự nhận diện màu thiết bị thật…'
                : 'Chưa nhận diện được màu thiết bị thật · app sẽ tự '
                      'thử lại khi ${widget.deviceNoun} kết nối lại',
            colorArgb:
                deviceColorArgb ?? watchUnknownDeviceColorArgb,
            selected: !isUserChoice,
            onTap: () => Navigator.of(context)
                .pop(const WatchColorSelection.device()),
          ),
          _ChoiceRow(
            label: 'Xanh mặc định',
            description: 'Luôn dùng xanh Now Bar mặc định',
            colorArgb: watchDefaultBlueArgb,
            selected:
                isUserChoice && currentColorArgb == watchDefaultBlueArgb,
            onTap: () => Navigator.of(context).pop(
              const WatchColorSelection.color(watchDefaultBlueArgb),
            ),
          ),
          const Divider(height: 24),
          Text(
            widget.catalogTitle,
            style: textTheme.titleSmall?.copyWith(
              fontWeight: FontWeight.w700,
            ),
          ),
          const SizedBox(height: 8),
          Flexible(
            child: ListView.builder(
              shrinkWrap: true,
              itemCount: widget.catalog.length,
              itemBuilder: (BuildContext context, int index) {
                final WatchCatalogLine line = widget.catalog[index];
                return Padding(
                  padding: const EdgeInsets.only(bottom: 14),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Text(line.line, style: textTheme.labelLarge),
                      const SizedBox(height: 8),
                      Wrap(
                        spacing: 8,
                        runSpacing: 8,
                        children: <Widget>[
                          for (final WatchCatalogColor color in line.colors)
                            _ColorChip(
                              color: color,
                              selected: isUserChoice &&
                                  currentColorArgb == color.colorArgb,
                              onTap: () => Navigator.of(context).pop(
                                WatchColorSelection.color(color.colorArgb),
                              ),
                            ),
                        ],
                      ),
                    ],
                  ),
                );
              },
            ),
          ),
        ],
      ),
    );
  }
}

class _ChoiceRow extends StatelessWidget {
  const _ChoiceRow({
    required this.label,
    required this.description,
    required this.colorArgb,
    required this.selected,
    required this.onTap,
  });

  final String label;
  final String description;
  final int colorArgb;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return ListTile(
      contentPadding: EdgeInsets.zero,
      leading: NotificationColorSwatch(colorArgb: colorArgb, size: 32),
      title: Text(label),
      subtitle: Text(description),
      trailing: selected ? const Icon(Icons.check_circle) : null,
      onTap: onTap,
    );
  }
}

class _ColorChip extends StatelessWidget {
  const _ColorChip({
    required this.color,
    required this.selected,
    required this.onTap,
  });

  final WatchCatalogColor color;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    return InkWell(
      borderRadius: BorderRadius.circular(999),
      onTap: onTap,
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 7),
        decoration: BoxDecoration(
          borderRadius: BorderRadius.circular(999),
          border: Border.all(
            color: selected ? scheme.primary : scheme.outlineVariant,
            width: selected ? 2 : 1,
          ),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            NotificationColorSwatch(colorArgb: color.colorArgb, size: 18),
            const SizedBox(width: 7),
            Text(color.name),
            if (selected) ...<Widget>[
              const SizedBox(width: 5),
              Icon(Icons.check, size: 16, color: scheme.primary),
            ],
          ],
        ),
      ),
    );
  }
}
