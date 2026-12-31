// © DEZGRE EIRL. Desarrollado por Nick Bryan.
// Todos los derechos reservados. Consulte NOTICE para las condiciones de uso.
import SwiftUI
import WidgetKit

struct Card: Decodable {
    struct Stat: Decodable { let color: String; let label: String; let value: String }
    let title: String
    let badge: String
    let value: String
    let sub: String
    let progress: Double?
    let stats: [Stat]
    let event: String?
}
private struct Panel: Decodable { let cards: [String: Card] }

struct Entry: TimelineEntry {
    let date: Date
    let card: Card?
    let notice: String
}

/// El servidor decide qué ve cada rol; aquí solo se pinta.
struct Provider: TimelineProvider {
    let key: String

    func placeholder(in context: Context) -> Entry { Entry(date: Date(), card: nil, notice: "Cargando…") }
    func getSnapshot(in context: Context, completion: @escaping (Entry) -> Void) {
        load { completion($0) }
    }
    func getTimeline(in context: Context, completion: @escaping (Timeline<Entry>) -> Void) {
        load { completion(Timeline(entries: [$0], policy: .after(Date().addingTimeInterval(1800)))) }
    }

    private func entry(_ data: Data?, _ problem: String) -> Entry {
        guard let data, let panel = try? JSONDecoder().decode(Panel.self, from: data) else {
            return Entry(date: Date(), card: nil, notice: problem)
        }
        return Entry(date: Date(), card: panel.cards[key], notice: "No disponible para tu rol")
    }

    private func load(_ done: @escaping (Entry) -> Void) {
        guard WidgetShare.shared else {
            done(entry(nil, "La firma de la app no permite compartir datos con el widget"))
            return
        }
        let shared = WidgetShare.defaults
        guard let origin = shared?.string(forKey: "origin"), let cookie = shared?.string(forKey: "cookie"),
              let url = URL(string: origin + "/api/panel/widgets") else {
            done(entry(nil, "Abre DEZGRE para iniciar sesión"))
            return
        }
        var request = URLRequest(url: url, timeoutInterval: 10)
        request.httpShouldHandleCookies = false
        request.setValue(cookie, forHTTPHeaderField: "Cookie")
        URLSession.shared.dataTask(with: request) { data, response, _ in
            let status = (response as? HTTPURLResponse)?.statusCode ?? 0
            if status == 200, let data {
                shared?.set(data, forKey: "json")
                done(entry(data, "Abre DEZGRE para actualizar"))
            } else if status == 401 || status == 403 {
                shared?.removeObject(forKey: "json")
                done(entry(nil, "Abre DEZGRE para iniciar sesión"))
            } else {
                // Sin Internet: se queda con lo último que se vio.
                done(entry(shared?.data(forKey: "json"), "Abre DEZGRE para actualizar"))
            }
        }.resume()
    }
}

private func color(_ hex: String) -> Color {
    let value = UInt64(hex.dropFirst(), radix: 16) ?? 0x888888
    return Color(red: Double((value >> 16) & 255) / 255, green: Double((value >> 8) & 255) / 255, blue: Double(value & 255) / 255)
}

struct CardView: View {
    @Environment(\.widgetFamily) private var family
    let entry: Entry
    let title: String
    let event: String
    let key: String

    private var target: URL? {
        // Alertas solo lleva a Conexiones si hay un WhatsApp caído.
        let down = entry.card?.stats.contains { $0.label.hasPrefix("WhatsApp") && $0.value != "0" } == true
        if let custom = entry.card?.event { return URL(string: "dezgre://aviso/" + custom) }
        return URL(string: "dezgre://aviso/" + (event == "ALERTAS" ? (down ? "WHATSAPP_CONNECTION_DISCONNECTED" : "NOTIFICATION_TEST") : event))
    }

    var body: some View {
        let content = VStack(alignment: .leading, spacing: 2) {
            HStack {
                Text(entry.card?.title ?? title).font(.system(size: 11, weight: .semibold)).foregroundColor(.secondary)
                Spacer(minLength: 4)
                if family != .systemSmall && key != "dato1" && key != "dato2" { Text(entry.card?.badge ?? "").font(.system(size: 11, weight: .bold)) }
            }
            .lineLimit(1)
            if key != "lista" || entry.card == nil {
                Text(entry.card?.value ?? "—").font(.system(size: 26, weight: .heavy)).lineLimit(1).minimumScaleFactor(0.6)
            }
            Text(entry.card?.sub ?? entry.notice).font(.system(size: 11)).foregroundColor(.secondary).lineLimit(3)
            if let progress = entry.card?.progress {
                ProgressView(value: min(max(progress, 0), 100), total: 100).tint(.primary)
            }
            Spacer(minLength: 0)
            if key == "lista", let rows = entry.card?.stats {
                ForEach(rows.indices, id: \.self) { index in
                    HStack(spacing: 6) {
                        Circle().fill(color(rows[index].color)).frame(width: 7, height: 7)
                        Text(rows[index].label).font(.system(size: 13))
                        Spacer(minLength: 4)
                        Text(rows[index].value).font(.system(size: 12, weight: .bold))
                    }
                    .lineLimit(1)
                    Spacer(minLength: 0)
                }
            } else if family != .systemSmall, let stats = entry.card?.stats, !stats.isEmpty {
                HStack(alignment: .top) {
                    ForEach(stats.indices, id: \.self) { index in
                        VStack(alignment: .leading, spacing: 1) {
                            HStack(spacing: 4) {
                                Circle().fill(color(stats[index].color)).frame(width: 7, height: 7)
                                Text(stats[index].label).font(.system(size: 10)).foregroundColor(.secondary)
                            }
                            Text(stats[index].value).font(.system(size: 17, weight: .bold))
                        }
                        .lineLimit(1)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
            }
        }
        .widgetURL(target)
        if #available(iOS 17.0, *) {
            content.containerBackground(for: .widget) { Color(uiColor: .secondarySystemGroupedBackground) }
        } else {
            content.padding(14)
        }
    }
}

private func configuration(_ key: String, _ title: String, _ event: String, _ families: [WidgetFamily] = [.systemSmall, .systemMedium]) -> some WidgetConfiguration {
    StaticConfiguration(kind: "dezgre." + key, provider: Provider(key: key)) { entry in
        CardView(entry: entry, title: title, event: event, key: key)
    }
    .configurationDisplayName(title)
    .description("Datos de tu tienda según tu rol.")
    .supportedFamilies(families)
}

struct VentasWidget: Widget { var body: some WidgetConfiguration { configuration("ventas", "Ventas de hoy", "ORDER_RECEIVED") } }
struct PedidosWidget: Widget { var body: some WidgetConfiguration { configuration("pedidos", "Pedidos", "ORDER_RECEIVED") } }
struct LogisticaWidget: Widget { var body: some WidgetConfiguration { configuration("logistica", "Logística", "ORDER_RECEIVED") } }
struct DisenoWidget: Widget { var body: some WidgetConfiguration { configuration("diseno", "Mis páginas", "PRODUCT_REVIEW_CREATED") } }
struct AlertasWidget: Widget { var body: some WidgetConfiguration { configuration("alertas", "Alertas", "ALERTAS") } }
struct Dato1Widget: Widget { var body: some WidgetConfiguration { configuration("dato1", "Mi mes / Shalom", "ORDER_RECEIVED", [.systemSmall]) } }
struct Dato2Widget: Widget { var body: some WidgetConfiguration { configuration("dato2", "Mi meta / puesto", "ORDER_RECEIVED", [.systemSmall]) } }
struct ListaWidget: Widget { var body: some WidgetConfiguration { configuration("lista", "Mi lista", "ORDER_RECEIVED", [.systemMedium, .systemLarge]) } }

struct MasWidgets: WidgetBundle {
    var body: some Widget {
        Dato1Widget()
        Dato2Widget()
        ListaWidget()
    }
}

@main struct DEZGREWidgetBundle: WidgetBundle {
    var body: some Widget {
        VentasWidget()
        PedidosWidget()
        LogisticaWidget()
        DisenoWidget()
        AlertasWidget()
        MasWidgets().body
    }
}
