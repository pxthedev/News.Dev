import SwiftUI
import WidgetKit

// Widgets da tela inicial do iPhone: pequeno (a notícia mais recente) e médio
// (as 3 mais recentes). O widget busca o feed sozinho na API, com um token
// anônimo próprio, e se renova a cada ~30 min (o iOS decide o momento exato).
// Tocar numa notícia abre a matéria no app (radar://materia/{id}).

struct Headline: Identifiable, Codable {
  let id: String
  let title: String
  let publisher: String
  let publishedAt: Date?

  var link: URL {
    let id = self.id.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? self.id
    return URL(string: "radar://materia/\(id)?source=widget")!
  }
}

struct NewsEntry: TimelineEntry {
  let date: Date
  let headlines: [Headline]
}

enum NewsAPI {
  static var baseURL: String {
    let value = Bundle.main.object(forInfoDictionaryKey: "RadarAPIURL") as? String ?? ""
    return value.hasSuffix("/") ? String(value.dropLast()) : value
  }

  private static let tokenKey = "news_widget_token"
  private static let cacheKey = "news_widget_cache"

  /// Última lista que deu certo, para o widget não ficar vazio sem internet.
  static var cached: [Headline] {
    guard let data = UserDefaults.standard.data(forKey: cacheKey) else { return [] }
    return (try? JSONDecoder().decode([Headline].self, from: data)) ?? []
  }

  static func latest() async -> [Headline] {
    guard !baseURL.isEmpty else { return cached }
    for _ in 0..<2 {
      guard let token = await token(),
        let url = URL(string: "\(baseURL)/v1/feed?limit=3&filter=for-you")
      else { return cached }
      var request = URLRequest(url: url, timeoutInterval: 15)
      request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
      request.setValue("application/json", forHTTPHeaderField: "Accept")
      guard let (data, response) = try? await URLSession.shared.data(for: request),
        let status = (response as? HTTPURLResponse)?.statusCode
      else { return cached }
      if status == 401 {
        UserDefaults.standard.removeObject(forKey: tokenKey)
        continue
      }
      guard status == 200 else { return cached }
      let items = parse(data)
      if !items.isEmpty, let encoded = try? JSONEncoder().encode(items) {
        UserDefaults.standard.set(encoded, forKey: cacheKey)
      }
      return items.isEmpty ? cached : items
    }
    return cached
  }

  static func parse(_ data: Data) -> [Headline] {
    guard let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
      let items = json["items"] as? [[String: Any]]
    else { return [] }
    let iso = ISO8601DateFormatter()
    iso.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
    let plain = ISO8601DateFormatter()
    return items.compactMap { item in
      guard let id = item["id"] as? String, let title = item["title"] as? String else {
        return nil
      }
      let source = (item["sources"] as? [[String: Any]])?.first?["name"] as? String
      let publisher = (item["kicker"] as? String) ?? source ?? ""
      let raw = item["publishedAt"] as? String ?? ""
      return Headline(
        id: id, title: title, publisher: publisher,
        publishedAt: iso.date(from: raw) ?? plain.date(from: raw))
    }
  }

  private static func token() async -> String? {
    if let saved = UserDefaults.standard.string(forKey: tokenKey), !saved.isEmpty {
      return saved
    }
    guard let url = URL(string: "\(baseURL)/v1/auth/anonymous") else { return nil }
    var request = URLRequest(url: url, timeoutInterval: 15)
    request.httpMethod = "POST"
    request.setValue("application/json", forHTTPHeaderField: "Content-Type")
    request.httpBody = try? JSONSerialization.data(withJSONObject: ["platform": "ios"])
    guard let (data, _) = try? await URLSession.shared.data(for: request),
      let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
      let token = json["token"] as? String
    else { return nil }
    UserDefaults.standard.set(token, forKey: tokenKey)
    return token
  }
}

struct NewsProvider: TimelineProvider {
  static let sample = [
    Headline(
      id: "exemplo", title: "As notícias de tecnologia aparecem aqui", publisher: "NewsHertz",
      publishedAt: Date())
  ]

  func placeholder(in context: Context) -> NewsEntry {
    NewsEntry(date: Date(), headlines: NewsProvider.sample)
  }

  func getSnapshot(in context: Context, completion: @escaping (NewsEntry) -> Void) {
    if context.isPreview {
      completion(NewsEntry(date: Date(), headlines: NewsProvider.sample))
      return
    }
    Task { completion(NewsEntry(date: Date(), headlines: await NewsAPI.latest())) }
  }

  func getTimeline(in context: Context, completion: @escaping (Timeline<NewsEntry>) -> Void) {
    Task {
      let entry = NewsEntry(date: Date(), headlines: await NewsAPI.latest())
      let next = Calendar.current.date(byAdding: .minute, value: 30, to: Date())!
      completion(Timeline(entries: [entry], policy: .after(next)))
    }
  }
}

// MARK: - Visual

private let lime = Color(red: 0.83, green: 1.0, blue: 0.23)
private let card = Color(red: 0.11, green: 0.11, blue: 0.12)
private let secondary = Color(white: 0.92).opacity(0.6)

private func ago(_ date: Date?) -> String {
  guard let date else { return "" }
  let minutes = max(0, Int(Date().timeIntervalSince(date) / 60))
  switch minutes {
  case ..<1: return "agora"
  case ..<60: return "há \(minutes) min"
  case ..<(60 * 24): return "há \(minutes / 60) h"
  default:
    let days = minutes / (60 * 24)
    return days == 1 ? "há 1 dia" : "há \(days) dias"
  }
}

private func meta(_ headline: Headline) -> String {
  [headline.publisher, ago(headline.publishedAt)].filter { !$0.isEmpty }.joined(separator: " · ")
}

struct NewsWidgetView: View {
  @Environment(\.widgetFamily) var family
  let entry: NewsEntry

  var body: some View {
    content
      .modifier(WidgetBackground())
  }

  @ViewBuilder
  private var content: some View {
    if entry.headlines.isEmpty {
      VStack(alignment: .leading, spacing: 6) {
        brand
        Spacer()
        Text("Abra o app para carregar as notícias")
          .font(.system(size: 13, weight: .semibold))
          .foregroundColor(secondary)
      }
      .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    } else if family == .systemSmall {
      small(entry.headlines[0])
    } else {
      medium
    }
  }

  private var brand: some View {
    Text("NewsHertz").font(.system(size: 12, weight: .bold)).foregroundColor(lime)
  }

  private func small(_ headline: Headline) -> some View {
    VStack(alignment: .leading, spacing: 6) {
      brand
      Text(headline.title)
        .font(.system(size: 15, weight: .bold))
        .foregroundColor(.white)
        .lineLimit(4)
      Spacer(minLength: 0)
      Text(meta(headline)).font(.system(size: 11)).foregroundColor(secondary).lineLimit(1)
    }
    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    .widgetURL(headline.link)
  }

  private var medium: some View {
    VStack(alignment: .leading, spacing: 6) {
      HStack {
        brand
        Spacer()
        Text(ago(entry.headlines.first?.publishedAt)).font(.system(size: 11)).foregroundColor(
          secondary)
      }
      ForEach(entry.headlines.prefix(3)) { headline in
        Link(destination: headline.link) {
          VStack(alignment: .leading, spacing: 1) {
            Text(headline.title)
              .font(.system(size: 13, weight: .semibold))
              .foregroundColor(.white)
              .lineLimit(2)
            Text(meta(headline)).font(.system(size: 10)).foregroundColor(secondary).lineLimit(1)
          }
          .frame(maxWidth: .infinity, alignment: .leading)
        }
      }
      Spacer(minLength: 0)
    }
    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
  }
}

/// iOS 17 exige containerBackground; antes disso, fundo e margens manuais.
struct WidgetBackground: ViewModifier {
  func body(content: Content) -> some View {
    if #available(iOSApplicationExtension 17.0, *) {
      content.containerBackground(card, for: .widget)
    } else {
      content.padding(14).background(card)
    }
  }
}

struct NewsWidget: Widget {
  let kind = "NewsWidget"

  var body: some WidgetConfiguration {
    StaticConfiguration(kind: kind, provider: NewsProvider()) { entry in
      NewsWidgetView(entry: entry)
    }
    .configurationDisplayName("Notícias")
    .description("As notícias mais recentes de tecnologia.")
    .supportedFamilies([.systemSmall, .systemMedium])
  }
}

@main
struct NewsWidgetBundle: WidgetBundle {
  var body: some Widget {
    NewsWidget()
  }
}
