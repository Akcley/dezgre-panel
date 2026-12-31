// © DEZGRE EIRL. Desarrollado por Nick Bryan.
// Todos los derechos reservados. Consulte NOTICE para las condiciones de uso.
import Foundation

/// Lo que la app le presta a sus widgets: de qué tienda leer y la sesión del panel.
enum WidgetShare {
    private static var group: String {
        // AltStore y SideStore renombran el grupo al firmar y lo anotan en el Info.plist.
        let renamed = (Bundle.main.object(forInfoDictionaryKey: "ALTAppGroups") as? [String])?
            .first { $0.contains("com.dezgre.mobile") }
        return renamed ?? "group.com.dezgre.mobile"
    }
    /// false cuando la firma de instalación quitó el permiso de compartir entre app y widget.
    static var shared: Bool { FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group) != nil }
    static var defaults: UserDefaults? { UserDefaults(suiteName: group) }
    static func save(origin: String, cookie: String) {
        defaults?.set(origin, forKey: "origin")
        defaults?.set(cookie, forKey: "cookie")
    }
    static func clear() {
        ["cookie", "json"].forEach { defaults?.removeObject(forKey: $0) }
    }
}
