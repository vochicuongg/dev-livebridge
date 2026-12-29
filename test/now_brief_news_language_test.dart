import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/now_brief_news_language.dart';

Map<dynamic, dynamic> item({
  required String source,
  required String link,
  required String title,
  String summary = '',
}) =>
    <dynamic, dynamic>{
      'source': source,
      'link': link,
      'title': title,
      'summary': summary,
    };

void main() {
  group('F40 news language guard', () {
    test('Vietnamese item from Vietnamese source passes', () {
      expect(
        nowBriefNewsItemAllowed(
          'vi',
          item(
            source: 'VnExpress',
            link: 'https://vnexpress.net/bai-viet-1.html',
            title: 'Thị trường chứng khoán tăng điểm',
          ),
        ),
        isTrue,
      );
    });

    test('CNBC item can never pass as Vietnamese', () {
      expect(
        nowBriefNewsItemAllowed(
          'vi',
          item(
            source: 'CNBC Tech',
            link: 'https://www.cnbc.com/2026/12/29/story.html',
            title: 'Stocks rise as investors await the data',
          ),
        ),
        isFalse,
      );
    });

    test('English item syndicated in a Vietnamese feed drops', () {
      expect(
        nowBriefNewsItemAllowed(
          'vi',
          item(
            source: 'Thanh Niên',
            link: 'https://thanhnien.vn/story-1.html',
            title: 'The market rallied after the report',
            summary: 'Shares rose for the third day',
          ),
        ),
        isFalse,
      );
    });

    test('Vietnamese headline with product names passes', () {
      expect(
        nowBriefLooksEnglish(
          'iPhone 17 Pro Max ra mắt tại Việt Nam, giá từ 35 triệu',
        ),
        isFalse,
      );
    });

    test('wrong host drops even with a Vietnamese source name', () {
      expect(
        nowBriefNewsItemAllowed(
          'vi',
          item(
            source: 'VnExpress',
            link: 'https://www.cnbc.com/story.html',
            title: 'Tin tức trong ngày',
          ),
        ),
        isFalse,
      );
    });

    test('sanitize drops poisoned cache items, keeps valid', () {
      final Map<dynamic, dynamic> news = <dynamic, dynamic>{
        'language': 'vi',
        'fetchedAt': 123,
        'items': <dynamic>[
          item(
            source: 'Tuổi Trẻ',
            link: 'https://tuoitre.vn/tin-1.html',
            title: 'Thời tiết hôm nay nắng đẹp',
          ),
          item(
            source: 'CNBC Investing',
            link: 'https://www.cnbc.com/story.html',
            title: 'Markets climb for the week',
          ),
        ],
      };
      final Map<dynamic, dynamic>? clean =
          nowBriefSanitizeNews('vi', news);
      expect((clean!['items'] as List<dynamic>).length, 1);
      expect(nowBriefNewsPoisoned('vi', news), isTrue);
      expect(nowBriefNewsPoisoned('vi', clean), isFalse);
    });

    test('other-language or unlabelled cache never renders', () {
      expect(
        nowBriefSanitizeNews('vi', <dynamic, dynamic>{
          'language': 'en',
          'items': <dynamic>[],
        }),
        isNull,
      );
      expect(
        nowBriefSanitizeNews('vi', <dynamic, dynamic>{
          'items': <dynamic>[],
        }),
        isNull,
      );
    });

    test('English app keeps CNBC, drops Vietnamese sources', () {
      expect(
        nowBriefNewsItemAllowed(
          'en',
          item(
            source: 'CNBC Tech',
            link: 'https://www.cnbc.com/story.html',
            title: 'The chip rally continues',
          ),
        ),
        isTrue,
      );
      expect(
        nowBriefNewsItemAllowed(
          'en',
          item(
            source: 'VnExpress',
            link: 'https://vnexpress.net/tin.html',
            title: 'Tin tức',
          ),
        ),
        isFalse,
      );
    });
  });
}
