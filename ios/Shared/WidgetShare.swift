// © DEZGRE EIRL. Desarrollado por Nick Bryan.
// Todos los derechos reservados. Consulte NOTICE para las condiciones de uso.
import Foundation

/// Lo que la app le presta a sus widgets: de qué tienda leer y la sesión del panel.
enum WidgetShare {
    static var defaults: UserDefaults? {
        // AltStore y SideStore renombran el grupo al firmar y lo anotan en el Info.plist.
        let renamed = (Bundle.main.object(forInfoDictionaryKey: "ALTAppGroups") as? [String])?
            .first { $0.contains("com.dezgre.mobile") }
        return UserDefaults(suiteName: renamed ?? "group.com.dezgre.mobile")
    }
    static func save(origin: String, cookie: String) {
        defaults?.set(origin, forKey: "origin")
        defaults?.set(cookie, forKey: "cookie")
    }
    static func clear() {
        ["cookie", "json"].forEach { defaults?.removeObject(forKey: $0) }
    }
}
