import 'package:flutter_test/flutter_test.dart';
import 'package:radar/services/news_alerts.dart';

NewsItem _item(String id, String at) => NewsItem(
      id: id,
      title: 'Matéria $id',
      synopsis: '',
      publisher: 'g1',
      category: 'ia',
      publishedAt: DateTime.parse(at),
    );

void main() {
  final feed = [
    _item('c', '2026-11-28T12:30:00Z'),
    _item('b', '2026-11-28T12:10:00Z'),
    _item('a', '2026-11-28T11:00:00Z'),
  ];

  test('primeira checagem não notifica o feed inteiro', () {
    expect(NewsAlerts.newItems(feed, lastSeen: null, notified: {}), isEmpty);
  });

  test('notifica só o que saiu depois da última vista, do mais antigo ao novo',
      () {
    final fresh = NewsAlerts.newItems(feed,
        lastSeen: DateTime.parse('2026-11-28T12:00:00Z'), notified: {});
    expect(fresh.map((a) => a.id), ['b', 'c']);
  });

  test('não repete matéria já notificada', () {
    final fresh = NewsAlerts.newItems(feed,
        lastSeen: DateTime.parse('2026-11-28T12:00:00Z'), notified: {'c'});
    expect(fresh.map((a) => a.id), ['b']);
  });

  test('lê a matéria do feed da API', () {
    final item = NewsItem.fromJson({
      'id': 'rss-1',
      'title': 'OpenAI lança modelo',
      'summary': ['Resumo da matéria.', ' ', ' '],
      'kicker': 'CNN Brasil',
      'category': 'ia',
      'publishedAt': '2026-11-28T12:00:00Z',
      'sources': [
        {'name': 'CNN Brasil', 'url': 'https://www.cnnbrasil.com.br/x'}
      ],
    });
    expect(item?.publisher, 'CNN Brasil');
    expect(item?.synopsis, 'Resumo da matéria.');
    expect(NewsItem.fromJson({'id': 'x'}), isNull);
  });
}
