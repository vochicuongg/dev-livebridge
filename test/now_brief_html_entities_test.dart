import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/now_brief_html_entities.dart';
import 'package:livebridge/screens/redesign/now_brief_news_language.dart';

void main() {
  group('F88 HTML entities in news', () {
    test('named Vietnamese entities decode', () {
      expect(
        decodeNowBriefHtmlEntities('mức độ nghi&ecirc;m trọng đến đ&acirc;u?'),
        'mức độ nghiêm trọng đến đâu?',
      );
      expect(
        decodeNowBriefHtmlEntities(
          '&Agrave; &aacute; &ocirc; &ugrave; &yacute; &dstrok;',
        ),
        'À á ô ù ý đ',
      );
    });

    test('numeric decimal and hex references decode', () {
      expect(
        decodeNowBriefHtmlEntities('nghi&#234;m &#x111;&#xE2;u &#128512;'),
        'nghiêm đâu 😀',
      );
    });

    test('double and triple encoding unwrap', () {
      expect(decodeNowBriefHtmlEntities('nghi&amp;ecirc;m'), 'nghiêm');
      expect(decodeNowBriefHtmlEntities('đ&amp;amp;acirc;u'), 'đâu');
    });

    test('common punctuation and legacy references decode', () {
      expect(
        decodeNowBriefHtmlEntities(
          'A &amp; B &quot;C&quot; &apos;D&apos; '
          '&hellip; &mdash; &rsquo; &copy 2026',
        ),
        'A & B "C" \'D\' … — ’ © 2026',
      );
    });

    test('unknown and malformed references stay literal', () {
      expect(
        decodeNowBriefHtmlEntities('AT&T &notanentity; &#xZZ; &#; &ecircx;'),
        'AT&T &notanentity; &#xZZ; &#; &ecircx;',
      );
      expect(decodeNowBriefHtmlEntities('&#0;'), '�');
      expect(decodeNowBriefHtmlEntities('&#xD800;'), '�');
    });

    test('sanitize decodes an old cached card item', () {
      final Map<dynamic, dynamic>? clean = nowBriefSanitizeNews(
        'vi',
        <dynamic, dynamic>{
          'language': 'vi',
          'items': <dynamic>[
            <dynamic, dynamic>{
              'source': 'VnExpress',
              'link': 'https://vnexpress.net/bai.html?a=1&amp;b=2',
              'title':
                  'Google vừa bị hack, nghi&ecirc;m '
                  'trọng đến đ&amp;acirc;u?',
              'summary': 'Tóm tắt &hellip;',
              'imageUrl': 'https://example.com/a.jpg?x=1&amp;y=2',
            },
          ],
        },
      );
      final Map<dynamic, dynamic> item =
          (clean!['items'] as List<dynamic>).single as Map<dynamic, dynamic>;
      expect(item['title'], 'Google vừa bị hack, nghiêm trọng đến đâu?');
      expect(item['summary'], 'Tóm tắt …');
      expect(item['link'], 'https://vnexpress.net/bai.html?a=1&b=2');
      expect(item['imageUrl'], 'https://example.com/a.jpg?x=1&y=2');
    });
  });
}
