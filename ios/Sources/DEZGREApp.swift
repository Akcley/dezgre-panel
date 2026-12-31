import SwiftUI
import WidgetKit
import WebKit
import Security
import UIKit
import UserNotifications
import os

private struct APIError: LocalizedError {
    let status: Int
    let message: String
    let code: String?
    init(status:Int,message:String,code:String? = nil) { self.status=status; self.message=message; self.code=code }
    var errorDescription: String? { message }
}
private enum Vault {
    static let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "com.dezgre.mobile.session", kSecAttrAccount as String: "session"]
    static func load() -> [String:String] {
        var q = query
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &result) == errSecSuccess, let data = result as? Data else { return [:] }
        return (try? JSONDecoder().decode([String:String].self, from: data)) ?? [:]
    }
    static func save(_ value: [String:String]) throws {
        let data = try JSONEncoder().encode(value)
        let status = SecItemUpdate(query as CFDictionary, [kSecValueData as String: data] as CFDictionary)
        if status == errSecSuccess { return }
        if status == errSecItemNotFound {
            var q = query
            q[kSecValueData as String] = data
            q[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            if SecItemAdd(q as CFDictionary, nil) == errSecSuccess { return }
        }
        throw APIError(status: 0, message: "No se pudo guardar la sesión de forma segura.")
    }
    static func clear() { SecItemDelete(query as CFDictionary) }
}

private final class API {
    static let base = "https://api.dezgre.com/v1"
    let session: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 20
        config.httpShouldSetCookies = false
        return URLSession(configuration: config)
    }()
    func request(_ method: String, _ path: String, bearer: String? = nil, body: [String:Any]? = nil) async throws -> [String:Any] {
        guard let url = URL(string: Self.base + path) else { throw APIError(status: 0, message: "Ruta inválida.") }
        var req = URLRequest(url: url)
        req.httpMethod = method
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        req.setValue("DEZGRE-Mobile iOS", forHTTPHeaderField: "User-Agent")
        if let bearer = bearer, !bearer.isEmpty { req.setValue("Bearer " + bearer, forHTTPHeaderField: "Authorization") }
        if let body = body {
            req.httpBody = try JSONSerialization.data(withJSONObject: body)
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        let (data, response) = try await session.data(for: req)
        guard let http = response as? HTTPURLResponse else { throw APIError(status: 0, message: "Respuesta inválida.") }
        let json = ((try? JSONSerialization.jsonObject(with: data)) as? [String:Any]) ?? [:]
        guard (200...299).contains(http.statusCode) else { throw APIError(status: http.statusCode, message: json["error"] as? String ?? "No se pudo completar la operación.", code:json["code"] as? String) }
        return json
    }
}

private struct Store: Identifiable {
    let id: Int64
    let name: String
    let role: String
    let domain: String
    init?(_ json: [String:Any]) {
        if let n = json["id"] as? NSNumber { id = n.int64Value }
        else if let s = json["id"] as? String, let n = Int64(s) { id = n }
        else { return nil }
        name = json["name"] as? String ?? "Tienda"
        role = json["role"] as? String ?? ""
        domain = json["domain"] as? String ?? ""
    }
}

@MainActor private final class Model: ObservableObject {
    @Published var email = ""
    @Published var password = ""
    @Published var message = ""
    @Published var busy = false
    @Published var stores: [Store] = []
    @Published var panelURL: URL?
    @Published var hasSession = false
    @Published var panelColor = Color(uiColor: Look.startDark ? Look.darkPanel : Look.lightPanel)
    @Published var panelDark = Look.startDark
    /// "light", "dark" o "system": se elige en el panel y se queda en este iPhone.
    @Published var themeChoice = UserDefaults.standard.string(forKey:"theme_choice") ?? ""
    /// Falso mientras se abre el panel: la pantalla de carga tapa "Abriendo tu tienda…".
    @Published var panelReady = false
    @Published var notice: String?
    @Published var pushIssue: String?
    @Published var pushRoute: DEZGRENotificationRoute?
    private var reportedPushIssue = ""
    private let api = API()
    private let pushStore = DEZGREPushTokenStore()
    private var ticket = ""
    private var tokens = Vault.load()
    private var didStart = false
    private var webColors: [String:UIColor] = [:]
    private var lastReopen = Date.distantPast
    private var pushRegisteredFor = ""
    private var registeringPush = false
    private var pushRequested = false
    private let logger = Logger(subsystem: "com.dezgre.mobile", category: "push")
    // Permanente: las fotos y archivos de la web quedan en el iPhone. Al cerrar sesión se borra todo.
    let webData = WKWebsiteDataStore.default()
    var deviceId: String { tokens["deviceId"] ?? pushStore.deviceId() }
    var activeStoreId: String? {
        guard let access=tokens["access"] else{return nil}
        let parts=access.split(separator:".")
        guard parts.count==3,parts[0]=="v1" else{return nil}
        let raw=String(parts[1]).replacingOccurrences(of:"-",with:"+").replacingOccurrences(of:"_",with:"/")
        let padded=raw+String(repeating:"=",count:(4-raw.count%4)%4)
        guard let data=Data(base64Encoded:padded),
              let payload=(try? JSONSerialization.jsonObject(with:data)) as? [String:Any] else{return nil}
        if let value=payload["storeId"] as? NSNumber{return value.stringValue}
        if let value=payload["storeId"] as? String{return value}
        return nil
    }
    func accept(_ route:DEZGRENotificationRoute){
        // Los widgets no dicen de qué tienda son: valen para la que está abierta.
        if route.storeId.isEmpty{pushRoute=route;return}
        guard let current=activeStoreId else{return}
        guard current==route.storeId else{
            message="Esta notificación pertenece a otra tienda. Abre la tienda correspondiente para verla."
            return
        }
        pushRoute=route
    }
    private var soundSyncing = false

    func start() async {
        guard !didStart else { return }
        didStart = true
        guard !tokens.isEmpty else { return }
        if tokens["deviceId"] == nil && pushStore.existingDeviceId() == nil {
            clearSession(message:"Inicia sesión nuevamente para vincular esta instalación.")
            return
        }
        await retry()
    }
    func login() async {
        guard !busy else { return }
        guard !email.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, !password.isEmpty else { message = "Completa tu correo y contraseña."; return }
        busy = true; message = ""
        Vault.clear(); tokens=[:]; ticket=""; stores=[]
        defer { busy = false }
        do {
            let result = try await api.request("POST", "/auth/login", body: ["email":email.trimmingCharacters(in:.whitespacesAndNewlines), "password":password, "deviceId":deviceId])
            password = ""
            if let access = result["access_token"] as? String, !access.isEmpty {
                try persist(result)
                try await openPanel()
            } else if result["needs_store_selection"] as? Bool == true,
                      let selection = result["selection_ticket"] as? String,
                      let rows = result["stores"] as? [[String:Any]] {
                ticket = selection
                stores = rows.compactMap(Store.init)
                if stores.isEmpty { throw APIError(status:0, message:"No hay tiendas disponibles.") }
            } else { throw APIError(status:0,message:"La API no devolvió una sesión válida.") }
        } catch { message = error.localizedDescription }
    }
    func select(_ store: Store) async {
        guard !busy else { return }; busy = true; message = ""
        defer { busy = false }
        do {
            let result = try await api.request("POST", "/auth/select-store", bearer:ticket, body:["storeId":store.id])
            try persist(result)
            ticket = ""; stores = []
            try await openPanel()
        } catch { message = error.localizedDescription }
    }
    func loginWithCode(_ raw: String) async {
        guard !busy else { return }
        let value = raw.replacingOccurrences(of:"-",with:"")
        guard value.count == 8 else { message = "El código tiene 8 letras o números."; return }
        busy = true; message = ""
        Vault.clear(); tokens=[:]; ticket=""; stores=[]
        defer { busy = false }
        do {
            let result = try await api.request("POST", "/auth/code", body: ["code":value, "deviceId":deviceId])
            guard let access = result["access_token"] as? String, !access.isEmpty else { throw APIError(status:0,message:"No se pudo iniciar la sesión. Inténtalo nuevamente.") }
            try persist(result)
            try await openPanel()
        } catch { message = error.localizedDescription }
    }
    func forgotPassword(_ email: String) async {
        let value = email.trimmingCharacters(in:.whitespacesAndNewlines)
        guard value.contains("@"), value.contains(".") else { notice = "Escribe un correo válido."; return }
        do {
            let result = try await api.request("POST", "/auth/forgot-password", body: ["email":value])
            notice = result["message"] as? String ?? "Si el correo está registrado, te llegará un enlace."
        } catch { notice = error.localizedDescription }
    }
    func switchStore(_ storeId: Int64) async {
        guard !busy, storeId > 0 else { return }
        busy = true; message = ""
        defer { busy = false }
        do {
            let body: [String:Any] = ["storeId":storeId, "deviceId":deviceId]
            let result: [String:Any]
            do { result = try await api.request("POST", "/auth/switch-store", bearer:tokens["access"], body:body) }
            catch let error as APIError where error.status == 401 {
                try await refresh()
                result = try await api.request("POST", "/auth/switch-store", bearer:tokens["access"], body:body)
            }
            panelURL = nil; WidgetShare.clear(); WidgetCenter.shared.reloadAllTimelines()
            try persist(result)
            pushRegisteredFor = ""
            try await openPanel()
        } catch { message = error.localizedDescription }
    }
    /// La web pidió iniciar sesión: se renueva el acceso o se vuelve al inicio de la app.
    func sessionExpired() {
        guard panelURL != nil else { return }
        panelURL = nil; WidgetShare.clear(); WidgetCenter.shared.reloadAllTimelines()
        let again = Date().timeIntervalSince(lastReopen) < 60
        lastReopen = Date()
        Task { if again { await self.logout() } else { await self.retry() } }
    }
    func chooseTheme(_ choice: String) {
        guard ["light","dark","system"].contains(choice) else { return }
        UserDefaults.standard.set(choice, forKey:"theme_choice")
        themeChoice = choice
    }
    func applyTheme(_ mode: String, _ hex: String?) {
        guard mode == "dark" || mode == "light" else { return }
        let dark = mode == "dark"
        // Un fondo claro en tema oscuro (o al revés) es una lectura a medio pintar: se ignora.
        if let hex = hex, let color = Look.color(hex), Look.isDark(color) == dark { webColors[mode] = color }
        UserDefaults.standard.set(dark, forKey:"panel_dark")
        panelDark = dark
        panelColor = Color(uiColor: webColors[mode] ?? (dark ? Look.darkPanel : Look.lightPanel))
    }
    private func persist(_ json: [String:Any]) throws {
        guard let access = json["access_token"] as? String, !access.isEmpty else { throw APIError(status:0,message:"Sesión inválida.") }
        let next = ["access":access,"refresh":json["refresh_token"] as? String ?? "", "deviceId":deviceId]
        do { try Vault.save(next) } catch { Vault.clear(); tokens = [:]; hasSession = false; throw error }
        tokens = next; hasSession = true
    }
    private func refresh() async throws {
        guard let r = tokens["refresh"], !r.isEmpty else { throw APIError(status:401,message:"Tu sesión terminó. Inicia sesión nuevamente.") }
        let result = try await api.request("POST", "/auth/refresh", body:["refreshToken":r,"deviceId":deviceId])
        try persist(result)
    }
    private func accessPanel() async throws -> URL {
        let json = try await api.request("GET", "/mobile/panel-access", bearer:tokens["access"])
        let first = json["url"] as? String ?? ""
        let raw = first.isEmpty ? ((json["data"] as? [String:Any])?["redirect_url"] as? String ?? "") : first
        guard let url = URL(string:raw), url.scheme == "https", url.host != nil, url.user == nil, url.password == nil else {
            throw APIError(status:0,message:"No se recibió una dirección segura del panel.")
        }
        return url
    }
    private func openPanel() async throws {
        if tokens["access"]?.isEmpty != false { try await refresh() }
        var next: URL
        do { next = try await accessPanel() }
        catch let error as APIError where error.status == 401 || error.status == 403 {
            try await refresh()
            next = try await accessPanel()
        }
        panelReady = false
        panelURL = next
        hasSession = true
        if !pushRequested {
            pushRequested = true
            PushDelegate.request()
        }
        await syncPush()
        Task { await self.syncSounds() }
        if let issue = PushDelegate.currentIssue { reportPushIssue(issue) }
    }
    func reportPushIssue(_ issue: String) {
        guard hasSession, issue != reportedPushIssue else { return }
        reportedPushIssue = issue
        pushIssue = issue
    }
    func syncPush() async {
        guard hasSession, let access = tokens["access"], !access.isEmpty,
              let token = PushDelegate.currentToken, !token.isEmpty else { return }
        let identity = access + ":" + token
        guard !registeringPush, pushRegisteredFor != identity else { return }
        registeringPush = true
        defer { registeringPush = false }
        do {
            _ = try await api.request("PUT", "/notifications/devices", bearer:access, body:[
                "platform":"ios", "provider":"apns", "pushToken":token,
                "deviceId":deviceId, "appVersion":"0.1.59"
            ])
            if tokens["access"] == access { pushRegisteredFor = identity }
            logger.info("APNs device registered in DEZGRE")
        } catch {
            logger.error("APNs registration to DEZGRE failed")
            let code = (error as? APIError)?.status ?? 0
            reportPushIssue("Apple entregó un token, pero DEZGRE no pudo registrar el dispositivo (HTTP " + String(code) + ").")
        }
    }
    func syncSounds() async {
        guard hasSession,!soundSyncing,let access=tokens["access"],!access.isEmpty else{return}
        soundSyncing=true
        defer{soundSyncing=false}
        do {
            let json=try await api.request("GET","/notifications/config",bearer:access)
            guard tokens["access"]==access,let store=json["storeId"] as? String,let configs=json["configs"] as? [[String:Any]] else{return}
            for config in configs {
                guard tokens["access"]==access else{return}
                guard config["soundMode"] as? String == "custom",let url=config["soundUrl"] as? String,let revision=config["soundRevision"] as? String else{continue}
                await DEZGRESoundCache.shared.prepare(store:store,url:url,revision:revision)
            }
        }catch{logger.info("Notification sound sync unavailable; will retry")}
    }
    private func clearSession(message:String = "") {
        Vault.clear(); tokens=[:]; pushRegisteredFor=""; hasSession=false; pushRequested=false;pushRoute=nil
        WidgetShare.clear();WidgetCenter.shared.reloadAllTimelines();panelURL=nil;password="";stores=[];ticket="";self.message=message
        webData.removeData(ofTypes:WKWebsiteDataStore.allWebsiteDataTypes(),modifiedSince:.distantPast){}
    }
    func retry() async {
        guard !busy else { return }; busy = true; message = ""; hasSession = !tokens.isEmpty
        defer { busy = false }
        do { try await openPanel() }
        catch let error as APIError where error.status == 401 || error.status == 403 {
            clearSession(message: error.code == "REFRESH_DEVICE_MISMATCH" ? "Tu instalación cambió. Inicia sesión nuevamente." : error.message)
        } catch { message = error.localizedDescription }
    }
    func logout() async {
        guard !busy else { return }; busy = true; message = ""
        defer { busy = false }
        do {
            if tokens["refresh"]?.isEmpty == false { try await refresh() }
            if let access=tokens["access"],!access.isEmpty {
                // El registro de avisos se quita antes de revocar la sesión; si no existe, se sigue.
                _ = try? await api.request("DELETE","/notifications/devices/"+deviceId,bearer:access)
                // If server is offline keep the session so the user can retry securely.
                _ = try await api.request("POST","/auth/logout",bearer:access,body:["deviceId":deviceId])
            }
            clearSession()
        } catch let error as APIError where error.status == 401 || error.status == 403 {
            clearSession()
        } catch { message = error.localizedDescription }
    }
    func backToLogin() { stores = []; ticket = ""; password = ""; message = "" }
}

/// Ícono de la pantalla de inicio. «auto» tiene versión clara y oscura y sigue los íconos del iPhone (iOS 18).
@MainActor private enum AppIcon {
    /// «original» también tiene su propio ícono: en iOS 26, volver al principal con nil a veces no
    /// actualiza la pantalla de inicio y el iPhone se queda con el anterior.
    private static let assets = ["original":"AppIconOriginal", "claro":"AppIconClaro", "oscuro":"AppIconOscuro", "auto":"AppIconAuto"]
    static var options: String {
        guard UIApplication.shared.supportsAlternateIcons else { return "" }
        if #available(iOS 18.0, *) { return "auto,original,claro,oscuro" }
        return "original,claro,oscuro"
    }
    /// Lo elegido se guarda aquí: justo después del cambio, el iPhone puede seguir respondiendo con el ícono anterior.
    private static let key = "dezgreAppIcon"
    private static var saved: String? { UserDefaults.standard.string(forKey: key).flatMap { assets[$0] == nil ? nil : $0 } }
    static var current: String { saved ?? assets.first { $0.value == UIApplication.shared.alternateIconName }?.key ?? "original" }
    /// Lo que la página lee para marcar el ícono puesto.
    static var script: String {
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""
        return "window.__dezgreAppIcons='\(options)';window.__dezgreAppIcon='\(current)';window.__dezgreAppVersion='\(version)';"
    }
    static func choose(_ choice: String, done: @escaping @MainActor () -> Void) {
        guard let asset = assets[choice] else { return }
        if saved == choice && asset == UIApplication.shared.alternateIconName { return }
        if asset == UIApplication.shared.alternateIconName {
            UserDefaults.standard.set(choice, forKey: key)
            done()
            return
        }
        UIApplication.shared.setAlternateIconName(asset) { error in
            let accepted = error == nil
            Task { @MainActor in
                if accepted { UserDefaults.standard.set(choice, forKey: key) }
                done()
            }
        }
    }
}

/// La web llega justo hasta el teclado y sube con él, como en WhatsApp. Antes iOS empujaba la página
/// entera (desaparecían el encabezado y la caja de escribir) y recién después la app se achicaba.
private final class PanelHost: UIView {
    let web: WKWebView
    private var lock: NSKeyValueObservation?
    /// Mientras sube el teclado, la página no se mueve de donde estaba.
    private var openingOffset: CGFloat?

    init(web: WKWebView) {
        self.web = web
        super.init(frame: .zero)
        web.translatesAutoresizingMaskIntoConstraints = false
        addSubview(web)
        NSLayoutConstraint.activate([
            web.topAnchor.constraint(equalTo: topAnchor),
            web.leadingAnchor.constraint(equalTo: leadingAnchor),
            web.trailingAnchor.constraint(equalTo: trailingAnchor),
            web.bottomAnchor.constraint(equalTo: keyboardLayoutGuide.topAnchor)
        ])
        let center = NotificationCenter.default
        // El tamaño ya lo ajusta la línea de arriba: WebKit no debe además desplazar la página.
        for name in [UIResponder.keyboardWillShowNotification, UIResponder.keyboardWillHideNotification,
                     UIResponder.keyboardWillChangeFrameNotification, UIResponder.keyboardDidChangeFrameNotification] {
            center.removeObserver(web, name: name, object: nil)
        }
        center.addObserver(self, selector: #selector(keyboardRising), name: UIResponder.keyboardWillShowNotification, object: nil)
        center.addObserver(self, selector: #selector(keyboardUp), name: UIResponder.keyboardDidShowNotification, object: nil)
        center.addObserver(self, selector: #selector(keyboardLeaving), name: UIResponder.keyboardWillHideNotification, object: nil)
        // Con el teclado abierto tampoco se puede arrastrar la página fuera de la pantalla.
        lock = web.scrollView.observe(\.contentOffset) { [weak self] scroll, _ in
            MainActor.assumeIsolated { self?.hold(scroll) }
        }
        Self.hideFormBar(web)
    }

    required init?(coder: NSCoder) { fatalError("init(coder:)") }

    private func hold(_ scroll: UIScrollView) {
        let limit = openingOffset ?? max(0, scroll.contentSize.height - scroll.bounds.height)
        if scroll.contentOffset.y > limit + 0.5 { scroll.contentOffset.y = limit }
    }

    @objc private func keyboardRising() { openingOffset = max(0, web.scrollView.contentOffset.y) }
    @objc private func keyboardLeaving() { openingOffset = nil }
    @objc private func keyboardUp() {
        guard openingOffset != nil else { return }
        openingOffset = nil
        // En una página larga, el campo que se está escribiendo queda a la vista.
        web.evaluateJavaScript("document.activeElement&&document.activeElement!==document.body&&document.activeElement.scrollIntoView({block:'nearest'})")
    }

    /// Sin la barra «Done» sobre el teclado (WhatsApp tampoco la tiene). Se cierra tocando fuera del campo.
    private static func hideFormBar(_ web: WKWebView) {
        guard let content = web.scrollView.subviews.first(where: { String(describing: type(of: $0)).hasPrefix("WKContent") }) else { return }
        let name = "DEZGREContentSinBarra"
        var subclass: AnyClass? = NSClassFromString(name)
        if subclass == nil, let base: AnyClass = object_getClass(content), let made = objc_allocateClassPair(base, name, 0) {
            let none: @convention(block) (AnyObject) -> UIView? = { _ in nil }
            class_addMethod(made, NSSelectorFromString("inputAccessoryView"), imp_implementationWithBlock(none), "@@:")
            objc_registerClassPair(made)
            subclass = made
        }
        if let subclass { object_setClass(content, subclass) }
    }
}

private struct Panel: UIViewRepresentable {
    let url: URL
    let dataStore: WKWebsiteDataStore
    let background: UIColor
    let onError: (String) -> Void
    let onLogin: () -> Void
    let onLogout: () -> Void
    let onSwitch: (Int64) -> Void
    let onReady: () -> Void
    let onTheme: (String, String?) -> Void
    let onChoice: (String) -> Void
    let systemDark: Bool
    let themeChoice: String
    let pushRoute: DEZGRENotificationRoute?
    /// Lo que la página necesita para "Sistema": el tema real del iPhone y lo elegido aquí.
    private var themeState: String {
        "window.__dezgreSystemDark=\(systemDark);window.__dezgreThemeChoice='\(["light","dark","system"].contains(themeChoice) ? themeChoice : "")';"
    }
    func makeCoordinator() -> Coordinator {
        Coordinator(initialHost:url.host ?? "", onError:onError, onLogin:onLogin, onLogout:onLogout, onSwitch:onSwitch, onReady:onReady, onTheme:onTheme, onChoice:onChoice)
    }
    func makeUIView(context: Context) -> PanelHost {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = dataStore
        config.allowsInlineMediaPlayback = true
        config.mediaTypesRequiringUserActionForPlayback = []
        config.allowsAirPlayForMediaPlayback = true
        config.allowsPictureInPictureMediaPlayback = true
        // DEZGRE-APP/2: el panel sirve el diseño de app. DEZGRE-NATIVE: cambia de tienda y sale por su cuenta.
        config.applicationNameForUserAgent = "DEZGRE-Mobile/iOS DEZGRE-APP/2 DEZGRE-NATIVE/4"
        config.userContentController.add(context.coordinator,name:"dezgrePanelColor")
        let themeBridge = """
        window.DEZGRENativeTheme = {
          onThemeChanged: function (mode) { window.webkit.messageHandlers.dezgrePanelColor.postMessage({ mode: String(mode) }); },
          onColor: function (mode, color) { window.webkit.messageHandlers.dezgrePanelColor.postMessage({ mode: String(mode), color: String(color) }); },
          systemDark: function () { return window.__dezgreSystemDark === true; },
          preference: function () { return window.__dezgreThemeChoice || ''; },
          onPreference: function (choice) { window.__dezgreThemeChoice = String(choice); window.webkit.messageHandlers.dezgrePanelColor.postMessage({ choice: String(choice) }); },
          appVersion: function () { return window.__dezgreAppVersion || ''; },
          appIcons: function () { return window.__dezgreAppIcons || ''; },
          appIcon: function () { return window.__dezgreAppIcon || 'original'; },
          onLayout: function (layout) { window.webkit.messageHandlers.dezgrePanelColor.postMessage({ layout: String(layout) }); },
          onAppIcon: function (choice) { window.__dezgreAppIcon = String(choice); window.webkit.messageHandlers.dezgrePanelColor.postMessage({ icon: String(choice) }); }
        };
        """
        // Con la escala fija, el iPhone no hace zoom al abrir el teclado en un campo de texto.
        let fixedScale = """
        (() => {
          const want = 'width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no';
          const fix = () => { const meta = document.querySelector('meta[name="viewport"]'); if (meta && meta.content !== want) meta.content = want; };
          fix();
          new MutationObserver(fix).observe(document.documentElement, { childList: true, subtree: true });
        })();
        """
        config.userContentController.addUserScript(WKUserScript(source:themeState + AppIcon.script,injectionTime:.atDocumentStart,forMainFrameOnly:true))
        config.userContentController.addUserScript(WKUserScript(source:themeBridge,injectionTime:.atDocumentStart,forMainFrameOnly:true))
        config.userContentController.addUserScript(WKUserScript(source:fixedScale,injectionTime:.atDocumentEnd,forMainFrameOnly:true))
        let web = WKWebView(frame:.zero, configuration:config)
        web.navigationDelegate = context.coordinator
        web.uiDelegate = context.coordinator
        web.allowsBackForwardNavigationGestures = true
        web.scrollView.bounces = false
        web.isOpaque = false
        web.backgroundColor = background
        web.scrollView.backgroundColor = background
        web.underPageBackgroundColor = background
        web.scrollView.contentInsetAdjustmentBehavior = .never
        web.customUserAgent = nil
        context.coordinator.themeState = themeState
        context.coordinator.watch(web)
        web.load(URLRequest(url:url))
        return PanelHost(web:web)
    }
    func updateUIView(_ host: PanelHost, context: Context) {
        let web = host.web
        if context.coordinator.themeState != themeState {
            context.coordinator.themeState = themeState
            web.evaluateJavaScript(themeState + "window.dispatchEvent(new Event('dezgre:system-theme'));")
        }
        web.backgroundColor = background
        web.scrollView.backgroundColor = background
        web.underPageBackgroundColor = background
        if let route=pushRoute {context.coordinator.navigate(web,for:route)}
    }
    static func dismantleUIView(_ host: PanelHost, coordinator: Coordinator) {
        let web = host.web
        coordinator.unwatch()
        web.configuration.userContentController.removeScriptMessageHandler(forName:"dezgrePanelColor")
        web.navigationDelegate=nil
        web.uiDelegate=nil
        web.stopLoading()
    }
    final class Coordinator: NSObject, WKNavigationDelegate, WKUIDelegate, WKScriptMessageHandler, WKDownloadDelegate {
        private var downloads:[ObjectIdentifier:URL]=[:]
        private var loaded=false
        private var pendingRoute:DEZGRENotificationRoute?
        private var lastRouteId=""
        var themeState=""
        private weak var currentWebView:WKWebView?
        private func presenter(_ web:WKWebView)->UIViewController? {
            var controller=web.window?.rootViewController
            while let next=controller?.presentedViewController {controller=next}
            return controller
        }
        private func presentDialog(_ alert:UIAlertController,on web:WKWebView,fallback:()->Void) {
            guard let controller=presenter(web) else {fallback();return}
            controller.present(alert,animated:true)
        }
        func webView(_ webView:WKWebView,runJavaScriptAlertPanelWithMessage message:String,initiatedByFrame frame:WKFrameInfo,completionHandler:@escaping()->Void) {
            let alert=UIAlertController(title:"DEZGRE",message:String(message.prefix(600)),preferredStyle:.alert)
            alert.addAction(UIAlertAction(title:"Aceptar",style:.default,handler:{_ in completionHandler()}))
            presentDialog(alert,on:webView,fallback:completionHandler)
        }
        func webView(_ webView:WKWebView,runJavaScriptConfirmPanelWithMessage message:String,initiatedByFrame frame:WKFrameInfo,completionHandler:@escaping(Bool)->Void) {
            let alert=UIAlertController(title:"DEZGRE",message:String(message.prefix(600)),preferredStyle:.alert)
            alert.addAction(UIAlertAction(title:"Cancelar",style:.cancel,handler:{_ in completionHandler(false)}))
            alert.addAction(UIAlertAction(title:"Aceptar",style:.default,handler:{_ in completionHandler(true)}))
            presentDialog(alert,on:webView,fallback:{completionHandler(false)})
        }
        func webView(_ webView:WKWebView,runJavaScriptTextInputPanelWithPrompt prompt:String,defaultText:String?,initiatedByFrame frame:WKFrameInfo,completionHandler:@escaping(String?)->Void) {
            let alert=UIAlertController(title:"DEZGRE",message:String(prompt.prefix(600)),preferredStyle:.alert)
            alert.addTextField {field in field.text=defaultText}
            alert.addAction(UIAlertAction(title:"Cancelar",style:.cancel,handler:{_ in completionHandler(nil)}))
            alert.addAction(UIAlertAction(title:"Aceptar",style:.default,handler:{[weak alert] _ in completionHandler(alert?.textFields?.first?.text)}))
            presentDialog(alert,on:webView,fallback:{completionHandler(nil)})
        }
        func webView(_ webView:WKWebView,requestMediaCapturePermissionFor origin:WKSecurityOrigin,initiatedByFrame frame:WKFrameInfo,type:WKMediaCaptureType,decisionHandler:@escaping(WKPermissionDecision)->Void) {
            // Let iOS show its own camera/microphone approval; never auto-grant.
            decisionHandler(.prompt)
        }
        func webView(_ webView:WKWebView,navigationAction:WKNavigationAction,didBecome download:WKDownload) {
            currentWebView=webView
            download.delegate=self
        }
        func webView(_ webView:WKWebView,navigationResponse:WKNavigationResponse,didBecome download:WKDownload) {
            currentWebView=webView
            download.delegate=self
        }
        func download(_ download:WKDownload,decideDestinationUsing response:URLResponse,suggestedFilename:String,completionHandler:@escaping(URL?)->Void) {
            let original=(suggestedFilename as NSString).lastPathComponent
            let allowedCharacters=CharacterSet.alphanumerics.union(CharacterSet(charactersIn:"-_. "))
            let safe=String(String.UnicodeScalarView(original.unicodeScalars.map{allowedCharacters.contains($0) ? $0 : "_"}))
            let filename=safe.isEmpty ? "DEZGRE-archivo" : String(safe.prefix(120))
            let directory=FileManager.default.temporaryDirectory.appendingPathComponent("DEZGRE-Downloads",isDirectory:true)
            do {
                try FileManager.default.createDirectory(at:directory,withIntermediateDirectories:true)
                let destination=directory.appendingPathComponent(UUID().uuidString+"-"+filename)
                downloads[ObjectIdentifier(download)]=destination
                completionHandler(destination)
            }catch{completionHandler(nil);onError("No se pudo guardar la descarga de DEZGRE.")}
        }
        func downloadDidFinish(_ download:WKDownload) {
            guard let destination=downloads.removeValue(forKey:ObjectIdentifier(download)),
                  let web=currentWebView,let controller=presenter(web) else{return}
            let picker=UIDocumentPickerViewController(forExporting:[destination],asCopy:true)
            controller.present(picker,animated:true)
        }
        func download(_ download:WKDownload,didFailWithError error:Error,resumeData:Data?) {
            if let destination=downloads.removeValue(forKey:ObjectIdentifier(download)){try? FileManager.default.removeItem(at:destination)}
            onError("No se pudo descargar este archivo.")
        }
        func navigate(_ webView:WKWebView,for route:DEZGRENotificationRoute){
            guard route.eventId != lastRouteId else{return}
            guard loaded else {pendingRoute=route;return}
            guard let current=webView.url,allowed(current), !current.path.hasSuffix("/panel/access") else {pendingRoute=route;return}
            // La web decide qué abrir según el tipo y el número.
            let type=route.type.filter { $0.isASCII && ($0.isLetter || $0 == "_") }
            let id=(route.resourceId ?? "").filter { $0.isASCII && $0.isNumber }
            let js="window.__dezgreAviso={type:'\(type)',id:'\(id)'};window.dispatchEvent(new Event('dezgre:aviso'));"
            lastRouteId=route.eventId
            webView.evaluateJavaScript(js,completionHandler:nil)
        }
        let initialHost: String
        let onError: (String) -> Void
        let onLogin: () -> Void
        let onLogout: () -> Void
        let onSwitch: (Int64) -> Void
        let onReady: () -> Void
        let onTheme: (String, String?) -> Void
        let onChoice: (String) -> Void
        private var urlWatch: NSKeyValueObservation?
        private var askedLogin = false
        init(initialHost:String, onError:@escaping (String)->Void, onLogin:@escaping ()->Void, onLogout:@escaping ()->Void,
             onSwitch:@escaping (Int64)->Void, onReady:@escaping ()->Void, onTheme:@escaping (String,String?)->Void, onChoice:@escaping (String)->Void) {
            self.initialHost=initialHost; self.onError=onError; self.onLogin=onLogin; self.onLogout=onLogout
            self.onSwitch=onSwitch; self.onReady=onReady; self.onTheme=onTheme; self.onChoice=onChoice
        }
        /// Los cambios de página dentro de la web no recargan: se siguen por la dirección.
        func watch(_ web: WKWebView) {
            urlWatch = web.observe(\.url, options:[.new]) { [weak self] web, _ in
                DispatchQueue.main.async { self?.moved(web) }
            }
        }
        func unwatch() { urlWatch?.invalidate(); urlWatch = nil }
        private func moved(_ web: WKWebView) {
            guard let url=web.url, allowed(url) else { return }
            let path = url.path.lowercased()
            if path == "/panel/login" || path.hasSuffix("/panel/login") || path == "/admin/login" {
                if !askedLogin { askedLogin = true; onLogin() }
            } else if !path.hasSuffix("/panel/access") {
                if let route = pendingRoute { pendingRoute = nil; navigate(web, for: route) }
                let ready = onReady
                DispatchQueue.main.asyncAfter(deadline:.now()+0.45) { ready() }
            }
        }
        func userContentController(_ userContentController:WKUserContentController,didReceive message:WKScriptMessage) {
            guard message.name == "dezgrePanelColor", message.frameInfo.isMainFrame,
                let url=message.frameInfo.request.url, allowed(url),
                let body=message.body as? [String:Any] else { return }
            if let choice=body["choice"] as? String { onChoice(choice); return }
            if let layout=body["layout"] as? String { SavedLayout.store(layout); return }
            if let icon=body["icon"] as? String {
                let web=message.webView
                // Si el iPhone no acepta el cambio, la página vuelve a marcar el que sigue puesto.
                AppIcon.choose(icon) { web?.evaluateJavaScript(AppIcon.script + "window.dispatchEvent(new Event('dezgre:app-icon'));") }
                return
            }
            guard let mode=body["mode"] as? String else { return }
            onTheme(mode, body["color"] as? String)
        }
        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            guard let url=webView.url,allowed(url) else{return}
            loaded=true
            currentWebView=webView
            // El panel termina de iniciar sesión sin recargar la página: se vuelve a mirar unos segundos después.
            for delay in [0.0,4.0,12.0] {
                DispatchQueue.main.asyncAfter(deadline:.now()+delay) { [weak webView] in
                    guard let webView, let host=webView.url?.host else{return}
                    webView.configuration.websiteDataStore.httpCookieStore.getAllCookies { cookies in
                        let mine=cookies.filter { host==$0.domain || host.hasSuffix($0.domain.hasPrefix(".") ? $0.domain : "."+$0.domain) }
                        guard !mine.isEmpty else{return}
                        WidgetShare.save(origin:"https://"+host,cookie:mine.map { $0.name+"="+$0.value }.joined(separator:"; "))
                        WidgetCenter.shared.reloadAllTimelines()
                    }
                }
            }
            // El guion inicial guarda el valor de cuando se creó la vista: se refresca en cada carga.
            webView.evaluateJavaScript(themeState + AppIcon.script + "window.dispatchEvent(new Event('dezgre:system-theme'));")
            if let route=pendingRoute {pendingRoute=nil;navigate(webView,for:route)}
            moved(webView)
        }
        private func allowed(_ url:URL) -> Bool {
            guard url.scheme == "https", let host=url.host?.lowercased() else { return false }
            return host == initialHost.lowercased() || host == "dezgre.com" || host.hasSuffix(".dezgre.com")
        }
        func webView(_ webView:WKWebView, decidePolicyFor action:WKNavigationAction, decisionHandler:@escaping (WKNavigationActionPolicy)->Void) {
            guard let url=action.request.url else { decisionHandler(.cancel); return }
            if action.targetFrame?.isMainFrame == false {decisionHandler(.allow);return}
            if url.scheme?.lowercased() == "dezgre", let current=webView.url, allowed(current) {
                let host=url.host?.lowercased() ?? ""
                if host == "session", url.path == "/logout" { decisionHandler(.cancel); onLogout(); return }
                if host == "store", url.path == "/switch" {
                    decisionHandler(.cancel)
                    let items=URLComponents(url:url,resolvingAgainstBaseURL:false)?.queryItems
                    if let value=items?.first(where:{$0.name == "id"})?.value, let id=Int64(value) { onSwitch(id) }
                    return
                }
            }
            if allowed(url){
                decisionHandler(action.shouldPerformDownload ? .download : .allow)
            }else{
                decisionHandler(.cancel)
                if url.scheme?.lowercased()=="dezgre",["pay","sms"].contains(url.host?.lowercased() ?? ""),url.path=="/setup" {
                    let isPay=url.host?.lowercased()=="pay"
                    let info=isPay
                      ? "En iPhone puedes gestionar pagos desde el CRM. Apple no permite leer automáticamente las notificaciones de Yape u otras apps bancarias; esa captura permanece en Android."
                      : "En iPhone puedes usar la configuración web, pero Apple no permite que DEZGRE lea o envíe SMS automáticamente. Los SMS requieren autorización manual."
                    let alert=UIAlertController(title:isPay ? "DEZGRE PAY en iOS" : "SMS en iOS",message:info,preferredStyle:.alert)
                    alert.addAction(UIAlertAction(title:"Aceptar",style:.cancel))
                    alert.addAction(UIAlertAction(title:"Ir a Integraciones",style:.default,handler:{_ in
                        guard let current=webView.url,let host=current.host,let scheme=current.scheme else{return}
                        let target=URL(string:scheme+"://"+host+"/panel/integraciones")
                        if let target=target {webView.load(URLRequest(url:target))}
                    }))
                    presentDialog(alert,on:webView,fallback:{})
                }else if ["https","mailto","tel","sms"].contains(url.scheme?.lowercased() ?? ""){
                    UIApplication.shared.open(url)
                }
            }
        }
        func webView(_ webView:WKWebView,decidePolicyFor response:WKNavigationResponse,decisionHandler:@escaping(WKNavigationResponsePolicy)->Void) {
            if let url=response.response.url,allowed(url),!response.canShowMIMEType {decisionHandler(.download)}
            else {decisionHandler(.allow)}
        }
        func webView(_ webView:WKWebView, createWebViewWith configuration:WKWebViewConfiguration, for navigationAction:WKNavigationAction, windowFeatures:WKWindowFeatures)->WKWebView? {
            if navigationAction.targetFrame == nil, let url=navigationAction.request.url {
                if allowed(url) { webView.load(navigationAction.request) } else if ["https","mailto","tel","sms"].contains(url.scheme ?? "") { UIApplication.shared.open(url) }
            }
            return nil
        }
        func webView(_ webView:WKWebView, didFailProvisionalNavigation navigation:WKNavigation!, withError error:Error) {
            if (error as NSError).code != NSURLErrorCancelled { onReady(); onError("No se pudo cargar DEZGRE. Revisa tu conexión.") }
        }
        func webView(_ webView:WKWebView, didFail navigation:WKNavigation!, withError error:Error) {
            if (error as NSError).code != NSURLErrorCancelled { onReady(); onError("No se pudo cargar DEZGRE.") }
        }
    }
}
/// Los mismos tonos blanco y negro de la app de Android.
private enum Look {
    static let lightPanel = UIColor(red:244/255,green:244/255,blue:245/255,alpha:1)
    static let darkPanel = UIColor(red:11/255,green:11/255,blue:12/255,alpha:1)
    /// El tema del iPhone, sin contar lo que la app le imponga a su ventana.
    @MainActor static var systemDark: Bool { UIScreen.main.traitCollection.userInterfaceStyle == .dark }
    @MainActor static var startDark: Bool {
        UserDefaults.standard.string(forKey:"theme_choice") == "system" ? systemDark : UserDefaults.standard.bool(forKey:"panel_dark")
    }
    static let ink = Color(red:11/255,green:11/255,blue:12/255)
    static let field = Color(red:244/255,green:244/255,blue:245/255)
    static let line = Color(red:228/255,green:228/255,blue:231/255)
    static let muted = Color(red:113/255,green:113/255,blue:122/255)
    static let faint = Color(red:161/255,green:161/255,blue:170/255)
    static let danger = Color(red:180/255,green:35/255,blue:24/255)
    static func color(_ hex: String) -> UIColor? {
        let text = hex.trimmingCharacters(in:.whitespaces)
        guard text.count == 7, text.hasPrefix("#"), let value = UInt32(text.dropFirst(), radix:16) else { return nil }
        return UIColor(red:CGFloat((value >> 16) & 255)/255, green:CGFloat((value >> 8) & 255)/255, blue:CGFloat(value & 255)/255, alpha:1)
    }
    static func isDark(_ color: UIColor) -> Bool {
        var r:CGFloat=0,g:CGFloat=0,b:CGFloat=0,a:CGFloat=0
        guard color.getRed(&r,green:&g,blue:&b,alpha:&a) else { return false }
        return 0.299*r+0.587*g+0.114*b < 0.62
    }
}

private struct PrimaryButton: View {
    let title: String
    let action: () -> Void
    var body: some View {
        Button(action:action) {
            Text(title).font(.system(size:16,weight:.bold)).foregroundColor(.white)
                .frame(maxWidth:.infinity).frame(height:54).background(Look.ink,in:RoundedRectangle(cornerRadius:16))
        }.buttonStyle(.plain)
    }
}

private struct FieldBox<Content: View>: View {
    let icon: String
    let focused: Bool
    @ViewBuilder var content: Content
    var body: some View {
        HStack(spacing:10) {
            Image(systemName:icon).font(.system(size:17)).foregroundColor(Look.muted).frame(width:22)
            content.font(.system(size:16)).foregroundColor(Look.ink)
        }
        .padding(.leading,15).padding(.trailing,6).frame(height:56)
        .background(focused ? Color.white : Look.field,in:RoundedRectangle(cornerRadius:16))
        .overlay(RoundedRectangle(cornerRadius:16).stroke(focused ? Look.ink : Color.clear,lineWidth:1.5))
    }
}

/// Cabecera negra y hoja blanca, como el inicio de la app de Android.
private struct LoginView: View {
    @ObservedObject var model: Model
    @State private var byCode = false
    @State private var code = ""
    @State private var passwordVisible = false
    @State private var forgotOpen = false
    @State private var forgotEmail = ""
    @State private var appeared = false
    @FocusState private var focus: String?

    init(model: Model) { _model = ObservedObject(wrappedValue:model) }

    var body: some View {
        GeometryReader { geometry in
            ScrollView(showsIndicators:false) {
                VStack(spacing:0) {
                    hero
                    VStack(spacing:0) {
                        tabs.padding(.bottom,18)
                        if byCode { codePanel } else { mailPanel }
                        if model.busy { ProgressView().tint(Look.ink).padding(.top,16) }
                        Spacer(minLength:22)
                        Text("Versión " + (Bundle.main.object(forInfoDictionaryKey:"CFBundleShortVersionString") as? String ?? ""))
                            .font(.system(size:12)).foregroundColor(Look.muted)
                    }
                    .padding(.horizontal,22).padding(.vertical,20)
                    .frame(maxWidth:480).frame(maxWidth:.infinity, maxHeight:.infinity, alignment:.top)
                    .background(Color.white)
                    .clipShape(UnevenTop())
                    .offset(y:appeared ? 0 : 70).opacity(appeared ? 1 : 0)
                }
                .frame(minHeight:geometry.size.height)
                .disabled(model.busy)
            }
        }
        .background(VStack(spacing:0) { Look.ink; Color.white }.ignoresSafeArea())
        .onAppear { withAnimation(.spring(response:0.55,dampingFraction:0.82)) { appeared = true } }
        .alert("Recupera tu contraseña",isPresented:$forgotOpen) {
            TextField("Correo electrónico",text:$forgotEmail).keyboardType(.emailAddress).textInputAutocapitalization(.never).autocorrectionDisabled()
            Button("Enviar enlace") { Task { await model.forgotPassword(forgotEmail) } }
            Button("Cancelar",role:.cancel) {}
        } message: { Text("Te enviaremos un enlace a tu correo para crear una contraseña nueva.") }
        .alert("DEZGRE",isPresented:Binding(get:{model.notice != nil},set:{if !$0 {model.notice=nil}})) {
            Button("Listo",role:.cancel) {model.notice=nil}
        } message: { Text(model.notice ?? "") }
    }
    private var hero: some View {
        VStack(spacing:0) {
            Image("BrandMono").resizable().scaledToFit().frame(width:74,height:74).accessibilityLabel("DEZGRE")
                .scaleEffect(appeared ? 1 : 0.55).padding(.bottom,16)
            Text("DEZGRE").font(.system(size:12,weight:.bold)).tracking(4).foregroundColor(Look.faint).padding(.bottom,10)
            Text("Accede a tu operación").font(.system(size:25,weight:.bold)).foregroundColor(.white).padding(.bottom,7)
            Text("Tus ventas, pedidos y mensajes en el celular").font(.system(size:13)).foregroundColor(Look.faint)
        }
        .multilineTextAlignment(.center).padding(.horizontal,24).padding(.top,36).padding(.bottom,30).frame(maxWidth:.infinity)
    }
    private var tabs: some View {
        HStack(spacing:0) {
            ForEach([false,true],id:\.self) { option in
                Button { withAnimation(.easeOut(duration:0.22)) { byCode = option; model.message = "" } } label: {
                    Text(option ? "Con código" : "Correo").font(.system(size:14,weight:.bold))
                        .foregroundColor(byCode == option ? .white : Look.muted)
                        .frame(maxWidth:.infinity).frame(height:40)
                        .background(byCode == option ? Look.ink : Color.clear,in:RoundedRectangle(cornerRadius:12))
                }.buttonStyle(.plain)
            }
        }.padding(4).background(Look.field,in:RoundedRectangle(cornerRadius:15))
    }
    private var errorText: some View {
        Group { if !model.message.isEmpty { Text(model.message).font(.system(size:13)).foregroundColor(Look.danger).multilineTextAlignment(.center).padding(.bottom,10) } }
    }
    private var mailPanel: some View {
        VStack(spacing:0) {
            FieldBox(icon:"envelope",focused:focus == "email") {
                TextField("Correo electrónico",text:$model.email).keyboardType(.emailAddress).textContentType(.username)
                    .textInputAutocapitalization(.never).autocorrectionDisabled().focused($focus,equals:"email")
                    .submitLabel(.next).onSubmit { focus = "password" }
            }
            FieldBox(icon:"lock",focused:focus == "password") {
                HStack(spacing:0) {
                    Group {
                        if passwordVisible { TextField("Contraseña",text:$model.password).textInputAutocapitalization(.never).autocorrectionDisabled() }
                        else { SecureField("Contraseña",text:$model.password).textContentType(.password) }
                    }.focused($focus,equals:"password").submitLabel(.go).onSubmit { Task { await model.login() } }
                    Button { passwordVisible.toggle() } label: {
                        Image(systemName:passwordVisible ? "eye.slash" : "eye").foregroundColor(Look.muted).frame(width:48,height:52)
                    }.accessibilityLabel(passwordVisible ? "Ocultar contraseña" : "Mostrar contraseña")
                }
            }.padding(.top,12)
            HStack {
                Spacer()
                Button("¿Olvidaste tu contraseña?") { forgotEmail = model.email; forgotOpen = true }
                    .font(.system(size:13,weight:.bold)).foregroundColor(Look.ink).padding(.vertical,14)
            }
            errorText
            PrimaryButton(title:model.busy ? "Entrando…" : "Entrar") { focus = nil; Task { await model.login() } }
        }
    }
    private var codePanel: some View {
        VStack(spacing:0) {
            Text("En la computadora entra a DEZGRE, abre Mi cuenta, Sesiones, y toca «Código para la app».")
                .font(.system(size:13)).foregroundColor(Look.muted).multilineTextAlignment(.center).padding(.bottom,16)
            TextField("XXXX-XXXX",text:$code)
                .font(.system(size:27,weight:.bold,design:.monospaced)).multilineTextAlignment(.center).foregroundColor(Look.ink)
                .textInputAutocapitalization(.characters).autocorrectionDisabled().keyboardType(.asciiCapable)
                .focused($focus,equals:"code").frame(height:68)
                .background(focus == "code" ? Color.white : Look.field,in:RoundedRectangle(cornerRadius:16))
                .overlay(RoundedRectangle(cornerRadius:16).stroke(focus == "code" ? Look.ink : Color.clear,lineWidth:1.5))
                .onChange(of:code) { value in
                    let clean = String(value.uppercased().filter { $0.isASCII && ($0.isLetter || $0.isNumber) }.prefix(8))
                    let shown = clean.count > 4 ? String(clean.prefix(4)) + "-" + String(clean.dropFirst(4)) : clean
                    if shown != value { code = shown }
                }
                .padding(.bottom,14)
            errorText
            PrimaryButton(title:model.busy ? "Entrando…" : "Entrar con código") { focus = nil; Task { await model.loginWithCode(code) } }
        }
    }
}

private struct UnevenTop: Shape {
    func path(in rect: CGRect) -> Path {
        Path(UIBezierPath(roundedRect:rect,byRoundingCorners:[.topLeft,.topRight],cornerRadii:CGSize(width:30,height:30)).cgPath)
    }
}

/// Primero logo y rueda; luego el esqueleto de la app mientras se conecta. Igual que en Android.
private struct Loading: View {
    let color: Color
    let dark: Bool
    @State private var skeleton = false
    var body: some View {
        ZStack {
            color.ignoresSafeArea()
            if skeleton {
                if let saved = SavedLayout.last {
                    SavedSkeleton(layout:saved,dark:dark).transition(.opacity)
                } else {
                    Skeleton(dark:dark).transition(.opacity)
                }
            } else {
                VStack(spacing:20) {
                    Image("Brand").resizable().scaledToFit().frame(width:78,height:78).clipShape(RoundedRectangle(cornerRadius:18))
                    ProgressView().tint(dark ? .white : Look.ink)
                }.transition(.opacity)
            }
        }
        .task {
            try? await Task.sleep(nanoseconds:600_000_000)
            withAnimation(.easeOut(duration:0.2)) { skeleton = true }
        }
    }
}

/// Forma de la última pantalla de Inicio de este iPhone: solo cajas y colores, sin contenido.
private struct SavedLayout: Decodable {
    let width: Double
    let boxes: [[Double]]
    static func store(_ text: String) {
        if text.count <= 20000 { UserDefaults.standard.set(text, forKey:"dezgre.homeLayout") }
    }
    static var last: SavedLayout? {
        guard let text = UserDefaults.standard.string(forKey:"dezgre.homeLayout"),
              let saved = try? JSONDecoder().decode(SavedLayout.self, from:Data(text.utf8)),
              saved.width >= 200 else { return nil }
        return saved
    }
}

private struct SavedSkeleton: View {
    let layout: SavedLayout
    let dark: Bool
    private var card: Color { dark ? Color(red:0.09,green:0.09,blue:0.10) : .white }
    private var base: Color { dark ? Color(red:0.15,green:0.15,blue:0.17) : Color(red:0.91,green:0.91,blue:0.92) }
    private var bar: Color { dark ? card : Color(red:0.05,green:0.05,blue:0.06) }
    @State private var shine = false
    var body: some View {
        GeometryReader { space in
            let scale = space.size.width / CGFloat(layout.width)
            ZStack(alignment:.topLeading) {
                ForEach(layout.boxes.indices, id:\.self) { index in
                    let box = layout.boxes[index].map { CGFloat($0) }
                    if box.count == 6 {
                        RoundedRectangle(cornerRadius:box[4]*scale)
                            .fill(box[5] == 1 ? card : box[5] == 2 ? bar : base)
                            .frame(width:box[2]*scale, height:box[3]*scale)
                            .opacity(box[5] == 0 && shine ? 0.45 : 1)
                            .offset(x:box[0]*scale, y:box[1]*scale)
                    }
                }
            }
            .frame(width:space.size.width, height:space.size.height, alignment:.topLeading)
            .clipped()
        }
        .onAppear { withAnimation(.easeInOut(duration:0.7).repeatForever(autoreverses:true)) { shine = true } }
    }
}

private struct Skeleton: View {
    let dark: Bool
    @State private var shine = false
    private var page: Color { dark ? Color(red:0.04,green:0.04,blue:0.05) : Color(red:0.96,green:0.96,blue:0.96) }
    private var card: Color { dark ? Color(red:0.09,green:0.09,blue:0.10) : .white }
    private var base: Color { dark ? Color(red:0.15,green:0.15,blue:0.17) : Color(red:0.93,green:0.93,blue:0.94) }
    private func block(_ width: CGFloat?, _ height: CGFloat, _ color: Color? = nil) -> some View {
        RoundedRectangle(cornerRadius:min(12,height/2)).fill(color ?? base).frame(width:width,height:height)
            .opacity(shine ? 0.45 : 1)
    }
    var body: some View {
        VStack(spacing:12) {
            // Cabecera: avatar, saludo y nombre, dos botones redondos.
            HStack(spacing:10) {
                Circle().fill(base).frame(width:44,height:44)
                VStack(alignment:.leading,spacing:8) { block(118,9); block(92,16) }
                Spacer()
                Circle().fill(card).frame(width:44,height:44)
                Circle().fill(card).frame(width:44,height:44)
            }
            .padding(.top,62)
            // Tarjeta oscura: ventas del día y meta.
            VStack(alignment:.leading,spacing:10) {
                block(120,11,base); block(188,10,base)
                block(240,30,base); block(180,10,base)
                Spacer(minLength:0)
                block(nil,9,base)
            }
            .padding(18).frame(height:218).frame(maxWidth:.infinity,alignment:.leading)
            .background(card,in:RoundedRectangle(cornerRadius:28))
            // Tarjeta blanca: ventas del mes, barra segmentada y leyenda.
            VStack(alignment:.leading,spacing:10) {
                HStack { block(130,16); Spacer(); block(72,28) }
                block(230,30)
                block(120,9)
                block(nil,24)
                LazyVGrid(columns:[GridItem(.flexible()),GridItem(.flexible()),GridItem(.flexible())],alignment:.leading,spacing:12) {
                    ForEach(0..<6,id:\.self) { _ in VStack(alignment:.leading,spacing:6) { block(58,9); block(34,14) } }
                }
            }
            .padding(18).frame(maxWidth:.infinity,alignment:.leading).background(card,in:RoundedRectangle(cornerRadius:28))
            // Expandir.
            HStack { Spacer(); block(90,12); Spacer() }.padding(.vertical,14).background(card,in:RoundedRectangle(cornerRadius:22))
            // Herramientas.
            HStack { block(120,18); Spacer(); block(96,36) }.padding(.top,6)
            HStack(spacing:10) {
                VStack(alignment:.leading,spacing:8) { block(44,44); block(90,11) }.padding(12).frame(maxWidth:.infinity,alignment:.leading).background(card,in:RoundedRectangle(cornerRadius:20))
                VStack(alignment:.leading,spacing:8) { block(44,44); block(90,11) }.padding(12).frame(maxWidth:.infinity,alignment:.leading).background(card,in:RoundedRectangle(cornerRadius:20))
            }
            HStack(spacing:10) {
                VStack(alignment:.leading,spacing:8) { block(44,44); block(90,11) }.padding(12).frame(maxWidth:.infinity,alignment:.leading).background(card,in:RoundedRectangle(cornerRadius:20))
                VStack(alignment:.leading,spacing:8) { block(44,44); block(90,11) }.padding(12).frame(maxWidth:.infinity,alignment:.leading).background(card,in:RoundedRectangle(cornerRadius:20))
            }
            Spacer(minLength:0)
            // Barra de abajo, entera.
            Capsule().fill(dark ? card : Color(red:0.05,green:0.05,blue:0.06)).frame(height:60).padding(.horizontal,-6)
        }
        .padding(.horizontal,16).padding(.bottom,10)
        .background(page)
        .onAppear { withAnimation(.easeInOut(duration:0.7).repeatForever(autoreverses:true)) { shine = true } }
    }
}

private struct Root: View {
    @StateObject private var model = Model()
    @Environment(\.scenePhase) private var scenePhase
    @State private var systemDark = Look.systemDark
    // La entrada se alcanza a ver al abrir la app desde cero; al volver se sigue donde estaba.
    @State private var intro = true
    var body: some View {
        Group {
            if let url=model.panelURL {
                ZStack(alignment:.bottom) {
                    model.panelColor.ignoresSafeArea()
                    // La web queda entre la barra de estado y la barra de inicio, igual que en Android.
                    Panel(url:url,dataStore:model.webData,background:UIColor(model.panelColor),
                          onError:{ model.message=$0 },onLogin:{ model.sessionExpired() },onLogout:{ Task { await model.logout() } },
                          onSwitch:{ id in Task { await model.switchStore(id) } },onReady:{ model.panelReady = true },
                          onTheme:{ mode,hex in model.applyTheme(mode,hex) },onChoice:{ model.chooseTheme($0) },
                          systemDark:systemDark,themeChoice:model.themeChoice,pushRoute:model.pushRoute)
                        .id(url)
                    if !model.panelReady || intro {
                        Loading(color:model.panelColor,dark:model.panelDark).transition(.opacity)
                            .task(id:url) {
                                try? await Task.sleep(nanoseconds:12_000_000_000)
                                if !Task.isCancelled { model.panelReady = true }
                            }
                    }
                    if !model.message.isEmpty {
                        VStack(spacing:8) {
                            Text(model.message).font(.footnote)
                            Button("Reintentar") { Task { await model.retry() } }
                        }.padding().background(.regularMaterial,in:RoundedRectangle(cornerRadius:12)).padding()
                    }
                }.frame(maxWidth:.infinity,maxHeight:.infinity)
                // El hueco del teclado lo maneja PanelHost.
                .ignoresSafeArea(.keyboard, edges: .bottom)
                    .animation(.easeOut(duration:0.2),value:model.panelReady)
                    .preferredColorScheme(model.panelDark ? .dark : .light)
            } else if !model.stores.isEmpty {
                ScrollView {
                    selection.padding(.horizontal,22).padding(.vertical,34).frame(maxWidth:480).frame(maxWidth:.infinity).disabled(model.busy)
                }.background(Color.white.ignoresSafeArea()).preferredColorScheme(.light)
            } else if model.hasSession {
                if model.busy || model.message.isEmpty {
                    // La misma pantalla de carga que sigue después: el logo y la rueda no se mueven.
                    Loading(color:model.panelColor,dark:model.panelDark).preferredColorScheme(model.panelDark ? .dark : .light)
                } else {
                    ZStack {
                        model.panelColor.ignoresSafeArea()
                        VStack(spacing:14) {
                            Image("Brand").resizable().scaledToFit().frame(width:78,height:78).clipShape(RoundedRectangle(cornerRadius:18))
                            Text(model.message).font(.system(size:13)).foregroundColor(Look.danger).multilineTextAlignment(.center)
                            Button("Reintentar") { Task { await model.retry() } }.font(.system(size:15,weight:.bold))
                            Button("Cerrar sesión",role:.destructive) { Task { await model.logout() } }
                        }.padding(24).foregroundColor(model.panelDark ? .white : Look.ink)
                    }.preferredColorScheme(model.panelDark ? .dark : .light)
                }
            } else {
                LoginView(model:model).preferredColorScheme(.light)
            }
        }.tint(Look.ink).task {
            await model.start()
            if let pending=PushDelegate.pendingRoute {model.accept(pending)}
        }
        .task {
            try? await Task.sleep(nanoseconds:1_100_000_000)
            if !Task.isCancelled { withAnimation(.easeOut(duration:0.2)) { intro = false } }
        }
        .task(id:scenePhase) {
            guard scenePhase == .active else{return}
            while !Task.isCancelled {
                await model.syncSounds()
                try? await Task.sleep(nanoseconds:60_000_000_000)
            }
        }
        .task(id:scenePhase) {
            // El tema del iPhone puede cambiar con la app abierta (Centro de control o al anochecer).
            guard scenePhase == .active else{return}
            while !Task.isCancelled {
                let now = Look.systemDark
                if now != systemDark { systemDark = now }
                try? await Task.sleep(nanoseconds:1_500_000_000)
            }
        }
        .onReceive(NotificationCenter.default.publisher(for:PushDelegate.routeReceived)) {notification in
            if let route=notification.object as? DEZGRENotificationRoute {model.accept(route)}
        }
        .onReceive(NotificationCenter.default.publisher(for:PushDelegate.tokenChanged)) { _ in Task { await model.syncPush() } }
        .onReceive(NotificationCenter.default.publisher(for:PushDelegate.failed)) { _ in
            if let issue=PushDelegate.currentIssue { model.reportPushIssue(issue) }
        }
        .alert("Notificaciones de iOS",isPresented:Binding(get:{model.pushIssue != nil},set:{if !$0 {model.pushIssue=nil}})) {
            Button("Aceptar",role:.cancel) {model.pushIssue=nil}
        } message: {
            Text(model.pushIssue ?? "")
        }
    }
    private var selection: some View {
        VStack(alignment:.leading,spacing:0) {
            Text("DEZGRE · TIENDAS").font(.system(size:12,weight:.bold)).tracking(2).foregroundColor(Look.muted).padding(.bottom,8)
            Text("Selecciona tu tienda").font(.system(size:29,weight:.bold)).foregroundColor(Look.ink).padding(.bottom,7)
            Text("Tu usuario tiene acceso a varias tiendas. Elige con cuál quieres trabajar.").font(.system(size:14)).foregroundColor(Look.muted).padding(.bottom,22)
            ForEach(model.stores) { store in
                Button { Task { await model.select(store) } } label: {
                    StoreCard(store:store)
                }.buttonStyle(.plain).padding(.bottom,12)
            }
            if !model.message.isEmpty { Text(model.message).font(.system(size:13)).foregroundColor(Look.danger).padding(.bottom,10) }
            if model.busy { ProgressView().padding(.bottom,10) }
            Button("Volver",action:model.backToLogin).font(.system(size:14,weight:.semibold)).padding(.top,8)
        }
    }
}

private struct StoreCard: View {
    let store: Store
    var body: some View {
        HStack(spacing:12) {
            Text(String(store.name.prefix(1)).uppercased())
                .font(.system(size:18,weight:.bold)).foregroundColor(.white)
                .frame(width:46,height:46).background(Look.ink,in:RoundedRectangle(cornerRadius:14))
            VStack(alignment:.leading,spacing:3) {
                Text(store.name).font(.system(size:17,weight:.bold)).foregroundColor(Look.ink)
                Text(store.domain.isEmpty ? store.role : store.role + " · " + store.domain).font(.system(size:12)).foregroundColor(Look.muted)
            }
            Spacer()
            Image(systemName:"chevron.right").foregroundColor(Look.faint)
        }
        .padding(14)
        .background(Look.field, in:RoundedRectangle(cornerRadius:18))
    }
}

final class PushDelegate: NSObject, UIApplicationDelegate {
    static let tokenChanged = Notification.Name("DEZGREAPNSTokenChanged")
    static var currentToken: String?
    static let failed = Notification.Name("DEZGREAPNSFailed")
    static let routeReceived=Notification.Name("DEZGREAPNSRoute")
    static var pendingRoute:DEZGRENotificationRoute?
    static var currentIssue: String?
    private let coordinator = DEZGRENotificationCoordinator()
    private let logger = Logger(subsystem:"com.dezgre.mobile",category:"apns")
    func application(_ application:UIApplication,didFinishLaunchingWithOptions launchOptions:[UIApplication.LaunchOptionsKey:Any]? = nil)->Bool {
        coordinator.configure()
        coordinator.onRoute={route in
            DispatchQueue.main.async {
                Self.pendingRoute=route
                NotificationCenter.default.post(name:Self.routeReceived,object:route)
            }
        }
        return true
    }
    static func openWidget(_ type:String) {
        let route=DEZGRENotificationRoute(kind:.home,resourceId:nil,storeId:"",eventId:UUID().uuidString,type:type)
        pendingRoute=route
        NotificationCenter.default.post(name:routeReceived,object:route)
    }
    static func request() {
        UNUserNotificationCenter.current().requestAuthorization(options:[.alert,.sound,.badge]) { granted,error in
            DispatchQueue.main.async {
                if granted {
                    UIApplication.shared.registerForRemoteNotifications()
                    DispatchQueue.main.asyncAfter(deadline:.now()+15) {
                        guard Self.currentToken == nil, Self.currentIssue == nil else { return }
                        Self.currentIssue = "El permiso está concedido, pero Apple todavía no entregó un token APNs. Verifica la firma y la conexión. No se confirmó el registro push."
                        NotificationCenter.default.post(name:Self.failed,object:nil)
                    }
                }
                else if let error=error {
                    Self.currentIssue="No se pudo solicitar el permiso de notificaciones: " + String((error as NSError).code)
                    NotificationCenter.default.post(name:Self.failed,object:nil)
                }
            }
        }
    }
    func application(_ application:UIApplication,didRegisterForRemoteNotificationsWithDeviceToken deviceToken:Data) {
        _ = coordinator.acceptAPNSToken(deviceToken)
        Self.currentIssue = nil
        Self.currentToken = deviceToken.map { String(format:"%02x",$0) }.joined()
        NotificationCenter.default.post(name:Self.tokenChanged,object:nil)
        logger.info("Received APNs token")
    }
    func application(_ application:UIApplication,didFailToRegisterForRemoteNotificationsWithError error:Error) {
        logger.error("APNs device registration failed: \(error.localizedDescription, privacy: .public)")
        let code=(error as NSError).code
        Self.currentIssue = "Apple no registró este iPhone para notificaciones push (" + String(code) + "). " + error.localizedDescription
        NotificationCenter.default.post(name:Self.failed,object:nil)
    }
}
@main struct DEZGREApp: App {
    @UIApplicationDelegateAdaptor(PushDelegate.self) var delegate
    var body: some Scene {
        WindowGroup {
            Root().onOpenURL { url in
                // Toque en un widget: dezgre://aviso/TIPO
                guard url.scheme=="dezgre",url.host=="aviso" else{return}
                PushDelegate.openWidget(url.lastPathComponent)
            }
        }
    }
}
