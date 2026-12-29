import 'dart:math' as math;

import 'now_brief_content_settings.dart';
import 'now_brief_period.dart';

/// Feature F61: on-device auto-promotion ranker.
///
/// REA evidence (FEATURE-REA sec. M): native Smart
/// Suggestions filters period documents by preference,
/// groups them, applies weighted score/boost and
/// special-case forcing, then picks pill/widget cards
/// separately. Samsung's weights/thresholds are not in
/// the APK (likely server policy), so every weight
/// below is a labelled clone choice, not Samsung's.
///
/// Clone rules, in order:
/// 0. F86: weather is fixed first — always included,
///    never dragged, displaced, or promoted over.
///    Manual order and ranking arrange only the cards
///    below it.
/// 0b. F77: a user-dragged manual order renders
///    exactly as dragged below weather;
///    auto-promotion does not reorder it.
/// 1. A card the user excluded never renders, however
///    urgent its context or learned score.
/// 2. Cards the user manually prioritised always come
///    first (base order inside the group); auto
///    promotion can never jump over them.
/// 3. Remaining included cards are scored from real
///    context only (period, alarm proximity, severe
///    weather, low batteries, playing music, fresh
///    news, screen time) plus decayed on-device
///    interaction learning. No signal is invented:
///    a card with no data is demoted, not boosted.
/// 4. Ties keep the established base order, so the
///    page is stable when nothing is urgent.
class NowBriefRankContext {
  const NowBriefRankContext({
    required this.period,
    this.alarmIn,
    this.hasMorningAlarm = false,
    this.weatherCode,
    this.temperature,
    this.energyScore,
    this.hasHealth = false,
    this.lowestDeviceBattery,
    this.hasDevices = false,
    this.phoneBattery,
    this.phoneCharging = false,
    this.screenTime,
    this.musicPlaying = false,
    this.musicPaused = false,
    this.newsAge,
    this.hasNews = false,
  });

  final NowBriefPeriod period;

  /// Time until the next Samsung Clock morning alarm,
  /// null when there is none / it is not readable.
  final Duration? alarmIn;
  final bool hasMorningAlarm;
  final int? weatherCode;
  final double? temperature;
  final int? energyScore;
  final bool hasHealth;
  final int? lowestDeviceBattery;
  final bool hasDevices;
  final int? phoneBattery;
  final bool phoneCharging;
  final Duration? screenTime;
  final bool musicPlaying;
  final bool musicPaused;
  final Duration? newsAge;
  final bool hasNews;
}

/// Decayed interaction learning, stored only on this
/// device. A tap is a strong signal, a card reaching
/// the viewport a weak one; both decay with a 14-day
/// half-life so last month's habit cannot pin a card
/// forever. The learned boost is capped below urgent
/// context boosts (low battery, imminent alarm).
class NowBriefInteractionStats {
  NowBriefInteractionStats([Map<String, ({double score, int atMs})>? seed])
    : _entries = <String, ({double score, int atMs})>{...?seed};

  factory NowBriefInteractionStats.fromEncoded(Object? raw) {
    final Map<String, ({double score, int atMs})> entries =
        <String, ({double score, int atMs})>{};
    if (raw is List) {
      for (final Object? item in raw) {
        if (item is! String) continue;
        final List<String> parts = item.split('|');
        if (parts.length != 3) continue;
        if (!nowBriefContentCardIds.contains(parts[0])) continue;
        final double? score = double.tryParse(parts[1]);
        final int? atMs = int.tryParse(parts[2]);
        if (score == null || atMs == null || score <= 0) continue;
        entries[parts[0]] = (score: math.min(score, _cap), atMs: atMs);
      }
    }
    return NowBriefInteractionStats(entries);
  }

  static const double _cap = 12;
  static const double tapWeight = 1;
  static const double viewWeight = 0.15;
  static const int _halfLifeMs = 14 * 24 * 60 * 60 * 1000;

  final Map<String, ({double score, int atMs})> _entries;

  double decayedScore(String id, DateTime now) {
    final ({double score, int atMs})? entry = _entries[id];
    if (entry == null) return 0;
    final int ageMs = now.millisecondsSinceEpoch - entry.atMs;
    if (ageMs <= 0) return entry.score;
    return entry.score * math.pow(0.5, ageMs / _halfLifeMs);
  }

  void record(String id, double weight, DateTime now) {
    if (!nowBriefContentCardIds.contains(id) || weight <= 0) return;
    final double next = math.min(_cap, decayedScore(id, now) + weight);
    _entries[id] = (score: next, atMs: now.millisecondsSinceEpoch);
  }

  List<String> encode() => <String>[
    for (final String id in nowBriefContentCardIds)
      if (_entries[id] != null)
        '$id|${_entries[id]!.score.toStringAsFixed(3)}|${_entries[id]!.atMs}',
  ];
}

const Map<String, double> _baseScore = <String, double>{
  'weather': 50,
  'alarm': 46,
  'energy': 44,
  'health': 42,
  'devices': 40,
  'phone': 36,
  'wellbeing': 32,
  'music': 28,
  'news': 24,
};

double nowBriefCardScore(
  String id,
  NowBriefRankContext context,
  NowBriefInteractionStats stats,
  DateTime now,
) {
  double score = _baseScore[id] ?? 0;
  final NowBriefPeriod period = context.period;
  switch (id) {
    case 'weather':
      if (period == NowBriefPeriod.morning) score += 10;
      if (period == NowBriefPeriod.midday) score += 6;
      final int? code = context.weatherCode;
      if (code == null || context.temperature == null) {
        score -= 12;
      } else if (code >= 95) {
        score += 35; // thunderstorm
      } else if ((code >= 51 && code <= 82) || code >= 85) {
        score += 18; // drizzle/rain/snow/showers
      }
      final double? temp = context.temperature;
      if (temp != null && (temp >= 35 || temp <= 10)) score += 15;
    case 'alarm':
      if (!context.hasMorningAlarm) {
        score -= 20;
      } else {
        if (period == NowBriefPeriod.evening) score += 22;
        if (period == NowBriefPeriod.night) score += 26;
        if (period == NowBriefPeriod.morning) score -= 6;
        final Duration? alarmIn = context.alarmIn;
        if (alarmIn != null && !alarmIn.isNegative) {
          if (alarmIn <= const Duration(hours: 3)) {
            score += 30;
          } else if (alarmIn <= const Duration(hours: 12)) {
            score += 18;
          }
        }
      }
    case 'energy':
      if (period == NowBriefPeriod.morning) score += 18;
      final int? energy = context.energyScore;
      if (energy == null) {
        score -= 8;
      } else if (energy < 60) {
        score += 20;
      } else if (energy < 75) {
        score += 10;
      }
    case 'health':
      if (period == NowBriefPeriod.morning) score += 14;
      if (period == NowBriefPeriod.evening) score += 12;
      if (!context.hasHealth) score -= 10;
    case 'devices':
      if (period == NowBriefPeriod.evening) score += 8;
      if (!context.hasDevices) {
        score -= 10;
      } else {
        final int? lowest = context.lowestDeviceBattery;
        if (lowest != null && lowest <= 20) {
          score += 30;
        } else if (lowest != null && lowest <= 35) {
          score += 15;
        }
      }
    case 'phone':
      if (period == NowBriefPeriod.evening ||
          period == NowBriefPeriod.night) {
        score += 6;
      }
      final int? level = context.phoneBattery;
      if (level == null) {
        score -= 6;
      } else if (!context.phoneCharging && level <= 20) {
        score += 35;
      } else if (!context.phoneCharging && level <= 35) {
        score += 18;
      } else if (context.phoneCharging) {
        score += 4;
      }
    case 'wellbeing':
      if (period == NowBriefPeriod.evening) score += 16;
      if (period == NowBriefPeriod.night) score += 10;
      final Duration? screen = context.screenTime;
      if (screen == null) {
        score -= 8;
      } else if (screen >= const Duration(hours: 6)) {
        score += 18;
      } else if (screen >= const Duration(hours: 4)) {
        score += 10;
      }
    case 'music':
      if (period == NowBriefPeriod.afternoon) score += 6;
      if (period == NowBriefPeriod.night) score -= 4;
      if (context.musicPlaying) {
        score += 34;
      } else if (context.musicPaused) {
        score += 12;
      } else {
        score -= 14;
      }
    case 'news':
      if (period == NowBriefPeriod.morning) score += 8;
      if (period == NowBriefPeriod.midday) score += 6;
      if (period == NowBriefPeriod.night) score -= 8;
      if (!context.hasNews) {
        score -= 14;
      } else {
        final Duration? age = context.newsAge;
        if (age != null && age <= const Duration(hours: 2)) {
          score += 10;
        }
      }
  }
  // Learned boost, capped so habit alone never beats
  // an urgent context signal.
  score += math.min(stats.decayedScore(id, now), 10) * 2.2;
  return score;
}

/// Render order for one Brief entry. The caller freezes
/// this list for the whole visit: data merges landing
/// mid-scroll must not reorder cards under the user's
/// finger (F60 smoothness rule). The next entry, or a
/// manual customize change, re-ranks.
List<String> nowBriefRankedCardIds({
  required NowBriefContentSettings settings,
  required NowBriefRankContext context,
  required NowBriefInteractionStats stats,
  required DateTime now,
}) {
  if (settings.customOrder) {
    // orderedIncludedIds already pins weather first.
    return settings.orderedIncludedIds;
  }
  final List<String> manual = <String>[
    for (final String id in nowBriefContentCardIds)
      if (settings.isPrioritized(id)) id,
  ];
  final List<String> auto = <String>[
    for (final String id in nowBriefContentCardIds)
      if (id != nowBriefFixedFirstCardId &&
          settings.includes(id) &&
          !settings.isPrioritized(id))
        id,
  ];
  final Map<String, double> scores = <String, double>{
    for (final String id in auto)
      id: nowBriefCardScore(id, context, stats, now),
  };
  auto.sort((String a, String b) {
    final int byScore = scores[b]!.compareTo(scores[a]!);
    if (byScore != 0) return byScore;
    return nowBriefContentCardIds
        .indexOf(a)
        .compareTo(nowBriefContentCardIds.indexOf(b));
  });
  // F86: weather fixed first whatever the scores say;
  // urgent cards promote only within the movable list.
  return <String>[nowBriefFixedFirstCardId, ...manual, ...auto];
}
