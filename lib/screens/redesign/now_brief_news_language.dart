/// F40: last line of defence for news language.
///
/// F38 split feeds/cache by language, but the page only
/// trusted the `language` field of a news map. A poisoned
/// process/native cache (or an English item syndicated
/// inside a Vietnamese feed) could therefore still render
/// English stories in a Vietnamese app. Every item is now
/// re-checked here by source, link host and, for
/// Vietnamese, by clearly-English wording before it can
/// reach the card or the summary line. The native side
/// applies the same rules and purges a mismatched cache.
library;

import 'now_brief_html_entities.dart';

const Map<String, Set<String>> nowBriefNewsSources =
    <String, Set<String>>{
  'vi': <String>{
    'VnExpress',
    'VnExpress Số hóa',
    'VnExpress Kinh doanh',
    'VnExpress Thể thao',
    'VnExpress Giải trí',
    'VnExpress Thế giới',
    'Tuổi Trẻ',
    'Tuổi Trẻ Công nghệ',
    'Tuổi Trẻ Kinh doanh',
    'Tuổi Trẻ Thể thao',
    'Tuổi Trẻ Giải trí',
    'Tuổi Trẻ Thế giới',
    'Thanh Niên',
    'Thanh Niên Công nghệ',
    'Thanh Niên Kinh tế',
    'Thanh Niên Thể thao',
    'Thanh Niên Giải trí',
    'Thanh Niên Thế giới',
  },
  'en': <String>{
    'CNBC Top News',
    'CNBC Tech',
    'CNBC Investing',
    'CNBC Business',
    'CNBC World',
  },
  'ru': <String>{
    'Lenta.ru',
    'Lenta.ru Наука',
    'Lenta.ru Экономика',
    'Lenta.ru Спорт',
    'Lenta.ru Мир',
    'Lenta.ru Культура',
    'РБК',
    'Интерфакс',
  },
};

const Map<String, Set<String>> nowBriefNewsHosts =
    <String, Set<String>>{
  'vi': <String>{
    'vnexpress.net',
    'tuoitre.vn',
    'thanhnien.vn',
  },
  'en': <String>{'cnbc.com'},
  'ru': <String>{
    'lenta.ru',
    'rbc.ru',
    'interfax.ru',
  },
};

String nowBriefNewsLanguage(String? raw) {
  final String code = (raw ?? '').trim().toLowerCase();
  if (code.startsWith('vi')) return 'vi';
  if (code.startsWith('ru')) return 'ru';
  return 'en';
}

bool _hostAllowed(String language, String link) {
  final Uri? uri = Uri.tryParse(link.trim());
  if (uri == null || uri.host.isEmpty) return false;
  final String host = uri.host.toLowerCase();
  return (nowBriefNewsHosts[language] ?? const <String>{})
      .any((String allowed) =>
          host == allowed || host.endsWith('.$allowed'));
}

/// Vietnamese diacritics (precomposed + combining marks).
final RegExp _vietnameseMarks = RegExp(
  '[àáâãèéêìíòóôõùúýăđơưạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ'
  '\u0300-\u036f]',
  caseSensitive: false,
);

/// Unambiguous English function words. Ambiguous tokens
/// that are also Vietnamese words (in, to, on, an, ma...)
/// are deliberately absent.
const Set<String> _englishStopwords = <String>{
  'the', 'and', 'of', 'for', 'with', 'from', 'will',
  'says', 'said', 'after', 'before', 'over', 'under',
  'into', 'about', 'against', 'between', 'through',
  'during', 'without', 'within', 'across', 'behind',
  'beyond', 'except', 'but', 'not', 'are', 'was', 'were',
  'has', 'have', 'had', 'its', 'this', 'that', 'these',
  'those', 'than', 'then', 'when', 'while', 'who',
  'what', 'where', 'why', 'how', 'all', 'any', 'more',
  'most', 'other', 'some', 'such', 'only', 'own',
  'same', 'too', 'very', 'can', 'could', 'would',
  'should', 'now', 'new', 'first', 'last', 'year',
  'years', 'day', 'days', 'week', 'market', 'stock',
  'stocks', 'shares', 'company', 'world', 'global',
};

/// True when [text] reads as English: no Vietnamese
/// diacritics and at least two English function words.
/// A Vietnamese headline mentioning a product name
/// ("iPhone 17 Pro Max ra mắt tại Việt Nam") carries
/// diacritics and passes; a syndicated English headline
/// does not.
bool nowBriefLooksEnglish(String text) {
  if (_vietnameseMarks.hasMatch(text)) return false;
  int hits = 0;
  for (final String token in text
      .toLowerCase()
      .split(RegExp(r'[^a-z]+'))
      .where((String t) => t.isNotEmpty)) {
    if (_englishStopwords.contains(token)) {
      hits++;
      if (hits >= 2) return true;
    }
  }
  return false;
}

bool nowBriefNewsItemAllowed(
  String language,
  Map<dynamic, dynamic> item,
) {
  final String lang = nowBriefNewsLanguage(language);
  final String source = decodeNowBriefHtmlEntities(
    item['source']?.toString() ?? '',
  ).trim();
  if (!(nowBriefNewsSources[lang] ?? const <String>{})
      .contains(source)) {
    return false;
  }
  if (!_hostAllowed(
    lang,
    decodeNowBriefHtmlEntities(item['link']?.toString() ?? ''),
  )) {
    return false;
  }
  if (lang == 'vi') {
    final String text = decodeNowBriefHtmlEntities(
      '${item['title'] ?? ''} ${item['summary'] ?? ''}',
    );
    if (nowBriefLooksEnglish(text)) return false;
  }
  return true;
}

/// Returns a copy of [news] keeping only items allowed
/// for [language], or null when the map itself belongs
/// to another language. An empty item list is kept empty:
/// offline with no valid cache shows the honest empty
/// state, never another language's stories.
Map<dynamic, dynamic>? nowBriefSanitizeNews(
  String language,
  Object? news,
) {
  if (news is! Map) return null;
  final String lang = nowBriefNewsLanguage(language);
  if (nowBriefNewsLanguage(news['language']?.toString()) !=
      lang) {
    return null;
  }
  final Object? rawItems = news['items'];
  final List<dynamic> items = <dynamic>[
    if (rawItems is List)
      for (final Object? rawItem in rawItems)
        if (rawItem is Map)
          // F88: decode at the card boundary too, so a
          // process/native cache written before the RSS
          // decoder existed cannot render "&ecirc;".
          if (nowBriefNewsItemAllowed(
            lang,
            _decodedNewsItem(rawItem.cast<dynamic, dynamic>()),
          ))
            _decodedNewsItem(rawItem.cast<dynamic, dynamic>()),
  ];
  return <dynamic, dynamic>{...news, 'items': items};
}

/// True when [news] carries items that sanitising would
/// drop, i.e. the cache behind it is poisoned and must
/// be refetched instead of trusted as fresh.
bool nowBriefNewsPoisoned(String language, Object? news) {
  if (news is! Map) return false;
  final Object? rawItems = news['items'];
  if (rawItems is! List || rawItems.isEmpty) return false;
  final Map<dynamic, dynamic>? clean =
      nowBriefSanitizeNews(language, news);
  if (clean == null) return true;
  final Object? cleanItems = clean['items'];
  return cleanItems is! List ||
      cleanItems.length != rawItems.length;
}

Map<dynamic, dynamic> _decodedNewsItem(
  Map<dynamic, dynamic> item,
) {
  final Map<dynamic, dynamic> decoded =
      <dynamic, dynamic>{...item};
  for (final String key in <String>[
    'title',
    'summary',
    'source',
    'link',
    'imageUrl',
  ]) {
    final Object? value = decoded[key];
    if (value is String) {
      decoded[key] = decodeNowBriefHtmlEntities(value);
    }
  }
  return decoded;
}
