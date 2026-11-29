import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:home_widget/home_widget.dart';

import 'news_alerts.dart';

/// Widgets da tela inicial (pequeno: a última notícia; médio: as 3 últimas).
///
/// Android: o app grava as manchetes e pede para os widgets se redesenharem
/// (ver NewsWidgetProvider.kt). iOS: o widget busca o feed sozinho (WidgetKit,
/// ios/NewsWidget); aqui só pedimos para ele recarregar.
class NewsWidgets {
  NewsWidgets._();

  static const dataKey = 'news_items';
  static const _androidSmall = 'app.radar.radar.NewsWidgetSmall';
  static const _androidMedium = 'app.radar.radar.NewsWidgetMedium';
  static const iosKind = 'NewsWidget';

  static Future<void> update(List<NewsItem> items) async {
    if (kIsWeb) return;
    try {
      if (defaultTargetPlatform == TargetPlatform.android) {
        await HomeWidget.saveWidgetData<String>(
            dataKey, jsonEncode(items.take(3).map((a) => a.toJson()).toList()));
        await HomeWidget.updateWidget(qualifiedAndroidName: _androidSmall);
        await HomeWidget.updateWidget(qualifiedAndroidName: _androidMedium);
      } else if (defaultTargetPlatform == TargetPlatform.iOS) {
        await HomeWidget.updateWidget(iOSName: iosKind);
      }
    } on Object catch (e) {
      debugPrint('[widgets] falha ao atualizar: $e');
    }
  }
}
