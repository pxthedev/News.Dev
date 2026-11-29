import Flutter
import UIKit
import UserNotifications
import flutter_local_notifications
import workmanager_apple

@main
@objc class AppDelegate: FlutterAppDelegate, FlutterImplicitEngineDelegate {
  /// Checagem de notícias novas em segundo plano (BGAppRefreshTask). Mesmo
  /// identificador de lib/services/news_alerts.dart e do Info.plist.
  static let newsCheckTask = "app.radar.radar.newsCheck"

  override func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
  ) -> Bool {
    // Notificações aparecem também com o app aberto e o toque volta pro Flutter.
    UNUserNotificationCenter.current().delegate = self
    // O iOS decide quando roda; 15 min é só o intervalo mínimo pedido.
    WorkmanagerPlugin.registerPeriodicTask(
      withIdentifier: AppDelegate.newsCheckTask,
      frequency: NSNumber(value: 15 * 60))
    return super.application(application, didFinishLaunchingWithOptions: launchOptions)
  }

  func didInitializeImplicitFlutterEngine(_ engineBridge: FlutterImplicitEngineBridge) {
    // A checagem em segundo plano roda num engine próprio, que também precisa
    // dos plugins (notificações, preferências, widgets).
    FlutterLocalNotificationsPlugin.setPluginRegistrantCallback { registry in
      GeneratedPluginRegistrant.register(with: registry)
    }
    WorkmanagerPlugin.setPluginRegistrantCallback { registry in
      GeneratedPluginRegistrant.register(with: registry)
    }
    GeneratedPluginRegistrant.register(with: engineBridge.pluginRegistry)
  }
}
