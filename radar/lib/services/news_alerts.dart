import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_local_notifications/flutter_local_notifications.dart';
import 'package:http/http.dart' as http;
import 'package:shared_preferences/shared_preferences.dart';
import 'package:workmanager/workmanager.dart';

import 'news_widgets.dart';

/// Identificador da checagem em segundo plano. No iOS é o mesmo registrado em
/// BGTaskSchedulerPermittedIdentifiers (Info.plist) e no AppDelegate.
const newsCheckTask = 'app.radar.radar.newsCheck';

/// Ponto de entrada da checagem em segundo plano (isolate próprio).
@pragma('vm:entry-point')
void newsCallbackDispatcher() {
  Workmanager().executeTask((task, input) async {
    try {
      await NewsAlerts.check();
    } on Object catch (e) {
      debugPrint('[news-alerts] checagem falhou: $e');
    }
    // true mesmo em falha: a próxima rodada tenta de novo, sem backoff.
    return true;
  });
}

/// Notificações de notícias novas sem servidor de push.
///
/// O próprio celular consulta o feed em segundo plano (WorkManager no Android,
/// a cada ~15 min; BGTaskScheduler no iOS, quando o sistema libera) e mostra
/// uma notificação para cada matéria nova dos tópicos seguidos. Os widgets da
/// tela inicial são atualizados na mesma rodada.
class NewsAlerts {
  NewsAlerts._();

  static const _apiUrl = String.fromEnvironment('RADAR_API_URL');
  static const _kEnabled = 'news_alerts_enabled';
  static const _kTopics = 'news_alerts_topics';
  static const _kLastSeen = 'news_alerts_last_seen';
  static const _kToken = 'news_alerts_token';
  static const _kNotified = 'news_alerts_notified';

  /// Máximo de notificações individuais por rodada; o resto vira um resumo.
  static const maxPerRound = 3;

  static final _plugin = FlutterLocalNotificationsPlugin();
  static bool _ready = false;

  static bool get supported =>
      !kIsWeb &&
      (defaultTargetPlatform == TargetPlatform.android ||
          defaultTargetPlatform == TargetPlatform.iOS);

  /// Prepara o plugin. [onOpen] recebe o id da matéria quando a pessoa toca
  /// numa notificação com o app aberto ou em segundo plano.
  static Future<void> init({void Function(String articleId)? onOpen}) async {
    if (!supported || _ready) return;
    await _plugin.initialize(
      settings: const InitializationSettings(
        android: AndroidInitializationSettings('@mipmap/ic_launcher'),
        iOS: DarwinInitializationSettings(
          // A permissão é pedida na hora certa (pré-permissão), não no boot.
          requestAlertPermission: false,
          requestBadgePermission: false,
          requestSoundPermission: false,
        ),
      ),
      onDidReceiveNotificationResponse: (response) {
        final id = response.payload;
        if (id != null && id.isNotEmpty) onOpen?.call(id);
      },
    );
    _ready = true;
  }

  /// Matéria da notificação que abriu o app (app estava fechado).
  static Future<String?> launchArticleId() async {
    if (!supported) return null;
    final details = await _plugin.getNotificationAppLaunchDetails();
    if (details?.didNotificationLaunchApp != true) return null;
    final id = details?.notificationResponse?.payload;
    return id == null || id.isEmpty ? null : id;
  }

  /// Prompt do sistema. true se a pessoa permitiu.
  static Future<bool> requestPermission() async {
    if (!supported) return false;
    await init();
    if (defaultTargetPlatform == TargetPlatform.android) {
      final android = _plugin.resolvePlatformSpecificImplementation<
          AndroidFlutterLocalNotificationsPlugin>();
      return await android?.requestNotificationsPermission() ?? false;
    }
    final ios = _plugin.resolvePlatformSpecificImplementation<
        IOSFlutterLocalNotificationsPlugin>();
    return await ios?.requestPermissions(
            alert: true, badge: true, sound: true) ??
        false;
  }

  /// Liga a checagem periódica. Chamado depois da permissão concedida e a
  /// cada abertura do app (re-registra se o sistema tiver descartado).
  static Future<void> enable() async {
    if (!supported) return;
    final prefs = await SharedPreferences.getInstance();
    await prefs.setBool(_kEnabled, true);
    await _schedule();
  }

  static Future<void> disable() async {
    if (!supported) return;
    final prefs = await SharedPreferences.getInstance();
    await prefs.setBool(_kEnabled, false);
    await Workmanager().cancelByUniqueName(newsCheckTask);
  }

  /// Re-registra a checagem se estiver ligada (o iOS esquece tarefas quando o
  /// app é atualizado ou fica muito tempo sem abrir).
  static Future<void> resume() async {
    if (!supported) return;
    final prefs = await SharedPreferences.getInstance();
    if (prefs.getBool(_kEnabled) ?? false) await _schedule();
  }

  static Future<void> _schedule() async {
    await Workmanager().initialize(newsCallbackDispatcher);
    await Workmanager().registerPeriodicTask(
      newsCheckTask,
      newsCheckTask,
      frequency: const Duration(minutes: 15),
      constraints: Constraints(networkType: NetworkType.connected),
      existingWorkPolicy: ExistingPeriodicWorkPolicy.update,
    );
  }

  /// Tópicos seguidos, para a checagem em segundo plano pedir o mesmo feed.
  static Future<void> saveTopics(Iterable<String> slugs) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_kTopics, (slugs.toList()..sort()).join(','));
  }

  /// A pessoa viu o feed no app: o que já está lá não precisa notificar.
  static Future<void> markSeen(DateTime newest) async {
    final prefs = await SharedPreferences.getInstance();
    final current = DateTime.tryParse(prefs.getString(_kLastSeen) ?? '');
    if (current == null || newest.isAfter(current)) {
      await prefs.setString(_kLastSeen, newest.toUtc().toIso8601String());
    }
  }

  /// Uma rodada: busca o feed, notifica o que é novo e atualiza os widgets.
  /// Devolve quantas matérias novas foram encontradas.
  static Future<int> check({http.Client? client}) async {
    if (_apiUrl.isEmpty) return 0;
    WidgetsFlutterBinding.ensureInitialized();
    final prefs = await SharedPreferences.getInstance();
    final http.Client http0 = client ?? http.Client();
    try {
      final items = await _feed(http0, prefs);
      await NewsWidgets.update(items);
      if (!(prefs.getBool(_kEnabled) ?? false)) return 0;
      final fresh = newItems(
        items,
        lastSeen: DateTime.tryParse(prefs.getString(_kLastSeen) ?? ''),
        notified: (prefs.getStringList(_kNotified) ?? const []).toSet(),
      );
      if (items.isNotEmpty) {
        await prefs.setString(
            _kLastSeen, items.first.publishedAt.toUtc().toIso8601String());
      }
      if (fresh.isEmpty) return 0;
      await init();
      await _notify(fresh);
      final notified = <String>[
        ...fresh.map((a) => a.id),
        ...(prefs.getStringList(_kNotified) ?? const <String>[]),
      ].take(100).toList();
      await prefs.setStringList(_kNotified, notified);
      return fresh.length;
    } finally {
      if (client == null) http0.close();
    }
  }

  /// Matérias mais novas que [lastSeen] e ainda não notificadas, da mais
  /// antiga para a mais recente. Na primeira rodada ([lastSeen] nulo) não há
  /// o que comparar: nada é notificado, para não despejar o feed inteiro.
  @visibleForTesting
  static List<NewsItem> newItems(List<NewsItem> items,
      {required DateTime? lastSeen, required Set<String> notified}) {
    if (lastSeen == null) return const [];
    return items
        .where(
            (a) => a.publishedAt.isAfter(lastSeen) && !notified.contains(a.id))
        .toList()
      ..sort((a, b) => a.publishedAt.compareTo(b.publishedAt));
  }

  static Future<void> _notify(List<NewsItem> fresh) async {
    const android = AndroidNotificationDetails(
      'news',
      'Notícias novas',
      channelDescription: 'Matérias novas dos tópicos que você segue',
      importance: Importance.high,
      priority: Priority.high,
      groupKey: 'news',
    );
    const ios = DarwinNotificationDetails(threadIdentifier: 'news');
    const details = NotificationDetails(android: android, iOS: ios);
    final shown = fresh.reversed.take(maxPerRound).toList();
    for (final item in shown) {
      await _plugin.show(
        id: item.id.hashCode & 0x7fffffff,
        title: item.title,
        body: item.synopsis.isEmpty ? item.publisher : item.synopsis,
        notificationDetails: NotificationDetails(
          android: AndroidNotificationDetails(
            'news',
            'Notícias novas',
            channelDescription: 'Matérias novas dos tópicos que você segue',
            importance: Importance.high,
            priority: Priority.high,
            groupKey: 'news',
            subText: item.publisher,
            styleInformation: BigTextStyleInformation(
                item.synopsis.isEmpty ? item.publisher : item.synopsis),
          ),
          iOS: DarwinNotificationDetails(
              threadIdentifier: 'news', subtitle: item.publisher),
        ),
        payload: item.id,
      );
    }
    final rest = fresh.length - shown.length;
    if (rest > 0) {
      await _plugin.show(
        id: 1,
        title: 'NewsHertz',
        body: rest == 1
            ? 'Mais 1 notícia nova nos seus tópicos'
            : 'Mais $rest notícias novas nos seus tópicos',
        notificationDetails: details,
      );
    }
  }

  static Future<List<NewsItem>> _feed(
      http.Client client, SharedPreferences prefs) async {
    final base = _apiUrl.endsWith('/')
        ? _apiUrl.substring(0, _apiUrl.length - 1)
        : _apiUrl;
    final uri = Uri.parse('$base/v1/feed').replace(queryParameters: {
      'limit': '10',
      'filter': 'for-you',
      'topics': prefs.getString(_kTopics) ?? '',
    });
    for (var attempt = 0; attempt < 2; attempt++) {
      final token = await _token(client, prefs, base);
      final response = await client.get(uri, headers: {
        'Authorization': 'Bearer $token',
        'Accept': 'application/json',
      }).timeout(const Duration(seconds: 20));
      if (response.statusCode == 401) {
        await prefs.remove(_kToken);
        continue;
      }
      if (response.statusCode != 200) return const [];
      final json = jsonDecode(utf8.decode(response.bodyBytes));
      final raw = json is Map ? json['items'] : null;
      if (raw is! List) return const [];
      return raw
          .whereType<Map>()
          .map((m) => NewsItem.fromJson(m.cast<String, Object?>()))
          .whereType<NewsItem>()
          .toList()
        ..sort((a, b) => b.publishedAt.compareTo(a.publishedAt));
    }
    return const [];
  }

  /// Token anônimo próprio da checagem: o do app fica no cofre seguro, que o
  /// segundo plano não deve tocar.
  static Future<String> _token(
      http.Client client, SharedPreferences prefs, String base) async {
    final saved = prefs.getString(_kToken);
    if (saved != null && saved.isNotEmpty) return saved;
    final response = await client
        .post(Uri.parse('$base/v1/auth/anonymous'),
            headers: {'Content-Type': 'application/json'},
            body: jsonEncode({
              'platform': defaultTargetPlatform == TargetPlatform.iOS
                  ? 'ios'
                  : 'android'
            }))
        .timeout(const Duration(seconds: 20));
    final token = (jsonDecode(response.body) as Map)['token'] as String;
    await prefs.setString(_kToken, token);
    return token;
  }
}

/// O essencial de uma matéria para notificação e widget.
class NewsItem {
  const NewsItem({
    required this.id,
    required this.title,
    required this.synopsis,
    required this.publisher,
    required this.category,
    required this.publishedAt,
  });

  final String id;
  final String title;
  final String synopsis;
  final String publisher;
  final String category;
  final DateTime publishedAt;

  static NewsItem? fromJson(Map<String, Object?> json) {
    final id = json['id'], title = json['title'];
    final published = DateTime.tryParse('${json['publishedAt']}');
    if (id is! String || title is! String || published == null) return null;
    final summary = json['summary'];
    final sources = json['sources'];
    final source = sources is List && sources.isNotEmpty && sources.first is Map
        ? (sources.first as Map)['name']
        : null;
    return NewsItem(
      id: id,
      title: title,
      synopsis: summary is List && summary.isNotEmpty && summary.first is String
          ? (summary.first as String).trim()
          : '',
      publisher: '${json['kicker'] ?? source ?? ''}'.trim(),
      category: '${json['category'] ?? ''}',
      publishedAt: published,
    );
  }

  Map<String, Object?> toJson() => {
        'id': id,
        'title': title,
        'publisher': publisher,
        'category': category,
        'publishedAt': publishedAt.toUtc().toIso8601String(),
      };
}
