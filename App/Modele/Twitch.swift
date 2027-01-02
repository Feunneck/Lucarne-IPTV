import Foundation
import Observation

/// Twitch par son API officielle : connexion par code (le mot de passe ne passe jamais par Lucarne), chaînes suivies, directs
/// les plus regardés, recherche. Droit demandé : lire la liste des chaînes suivies, rien d'autre.
@MainActor @Observable
final class Twitch {
    struct Direct: Hashable, Identifiable, Sendable { let login: String, nom: String, jeu: String, titre: String, spectateurs: Int, apercu: String?; var id: String { login } }
    struct Chaine: Hashable, Identifiable, Sendable { let login: String, nom: String, avatar: String?, enDirect: Bool, jeu: String; var id: String { login } }
    struct Jeu: Hashable, Identifiable, Sendable { let id: String, nom: String, affiche: String? }
    struct Code: Sendable { let appareil: String, code: String, adresse: String, pause: Int, expire: Int }
    enum Etape { case client, relier, code, pret }
    private struct Jetons: Codable { var jeton: String, relance: String; var user: String? = nil; var nom: String? = nil }

    private(set) var etape = Etape.client
    private(set) var suivis: [Direct]?
    private(set) var tendances: [Direct]?
    private(set) var jeux: [Jeu] = []
    private(set) var code: Code?
    private(set) var nom: String?
    var erreur: String?
    private(set) var occupe = false
    /// La liste d'où l'on vient : on passe d'une chaîne à l'autre dans le lecteur.
    var file: [String] = []
    @ObservationIgnored private var jetons: Jetons? { didSet { Coffre.secret("twitch", jetons.flatMap { try? JSONEncoder().encode($0) }.map { String(decoding: $0, as: UTF8.self) }); nom = jetons?.nom } }
    @ObservationIgnored private var lu = Date.distantPast
    @ObservationIgnored private var renouvellement: Task<Bool, Never>?
    private(set) var client: String { didSet { Coffre.secret("twitch.client", client) } }
    private static let session: URLSession = { let c = URLSessionConfiguration.ephemeral; c.timeoutIntervalForRequest = 15; return URLSession(configuration: c) }()
    /// Essais : répond à la place de Twitch.
    @ObservationIgnored var repondre: @Sendable (URLRequest) async -> (Int, Data) = { r in guard let (d, h) = try? await Twitch.session.data(for: r) else { return (0, Data()) }; return ((h as? HTTPURLResponse)?.statusCode ?? 0, d) }

    init() { client = Coffre.secret("twitch.client") ?? ""; jetons = Coffre.secret("twitch").flatMap { try? JSONDecoder().decode(Jetons.self, from: Data($0.utf8)) }; nom = jetons?.nom; etape = depart }
    private var depart: Etape { jetons != nil ? .pret : client.isEmpty ? .client : .relier }

    nonisolated static let creer = URL(string: "https://dev.twitch.tv/console/apps/create")!
    nonisolated static func clientValable(_ s: String) -> Bool { s.wholeMatch(of: /[a-z0-9]{20,40}/) != nil }
    func poserClient(_ s: String) -> Bool {
        let s = s.trimmingCharacters(in: .whitespacesAndNewlines)
        guard Self.clientValable(s) else { erreur = "Un ID client compte environ 30 lettres et chiffres, sans espace."; return false }
        client = s; erreur = nil; etape = .relier; return true
    }
    func changerClient() { erreur = nil; etape = .client }
    /// L'identifiant a été retiré sur un autre appareil.
    func retirerClient() { oublier(); client = ""; etape = depart }
    func oublier() { let j = jetons, c = client, f = repondre; jetons = nil; suivis = nil; tendances = nil; lu = .distantPast; etape = depart
        if let j { Task { _ = await f(Self.formulaire("revoke", ["client_id": c, "token": j.jeton])) } } }

    nonisolated private static func formulaire(_ chemin: String, _ v: [String: String]) -> URLRequest {
        var r = URLRequest(url: URL(string: "https://id.twitch.tv/oauth2/\(chemin)")!); r.httpMethod = "POST"
        r.httpBody = Data(v.sorted { $0.key < $1.key }.map { "\($0.key)=\($0.value.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "")" }.joined(separator: "&").utf8)
        r.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type"); return r
    }
    private static func objet(_ d: Data) -> [String: Any] { (try? JSONSerialization.jsonObject(with: d)) as? [String: Any] ?? [:] }

    /// Demande un code, puis attend que l'utilisateur l'ait validé chez Twitch. Quitter l'écran arrête l'attente.
    func relier() async {
        occupe = true; erreur = nil; defer { occupe = false; if etape == .code { code = nil; etape = .relier } }
        let (c, d) = await repondre(Self.formulaire("device", ["client_id": client, "scopes": "user:read:follows"])), o = Self.objet(d)
        guard c == 200, let a = o["device_code"] as? String, let u = o["user_code"] as? String else { erreur = "Twitch n'a pas accepté cet ID client, ou Internet ne répond pas. Vérifie-le, et que l'application créée est bien de type « Public »."; return }
        let x = Code(appareil: a, code: u, adresse: o["verification_uri"] as? String ?? "https://www.twitch.tv/activate", pause: max(3, o["interval"] as? Int ?? 5), expire: o["expires_in"] as? Int ?? 1800)
        code = x; etape = .code; occupe = false
        let fin = Date.now.addingTimeInterval(Double(x.expire))
        while Date.now < fin {
            try? await Task.sleep(for: .seconds(x.pause)); if Task.isCancelled { return }
            let (c, d) = await repondre(Self.formulaire("token", ["client_id": client, "scopes": "user:read:follows", "device_code": x.appareil, "grant_type": "urn:ietf:params:oauth:grant-type:device_code"])), o = Self.objet(d)
            if c == 200, let j = o["access_token"] as? String {
                // Le code ne sert qu'une fois : le jeton est gardé tout de suite, le nom du compte vient après.
                jetons = Jetons(jeton: j, relance: o["refresh_token"] as? String ?? ""); code = nil; etape = .pret; _ = await quiEstCe(); await charger(true); return
            }
            let t = String(decoding: d, as: UTF8.self)
            if c != 0, c != 429, c < 500, !t.contains("authorization_pending"), !t.contains("slow_down") { break }
        }
        erreur = "Le code n'est plus valable. Demande-en un nouveau."
    }
    private func quiEstCe() async -> String? {
        if let u = jetons?.user { return u }
        guard let j = jetons?.jeton else { return nil }
        var r = URLRequest(url: URL(string: "https://id.twitch.tv/oauth2/validate")!); r.setValue("OAuth \(j)", forHTTPHeaderField: "Authorization")
        let (c, d) = await repondre(r)
        if c == 401 { return await renouveler(j) ? await quiEstCe() : nil }
        guard c == 200 else { return nil }
        let o = Self.objet(d); jetons?.user = o["user_id"] as? String; jetons?.nom = o["login"] as? String; return jetons?.user
    }
    /// Un jeton de relance ne sert qu'une fois : jamais deux renouvellements à la fois.
    private func renouveler(_ avant: String) async -> Bool {
        if let t = renouvellement { return await t.value }
        guard let j = jetons else { return false }; if j.jeton != avant { return true }
        let t = Task { () -> Bool in
            let (c, d) = await repondre(Self.formulaire("token", ["grant_type": "refresh_token", "client_id": client, "refresh_token": j.relance])), o = Self.objet(d)
            // Accès retiré par l'utilisateur ; une simple panne ne délie pas le compte.
            if c == 400 || c == 401, String(decoding: d, as: UTF8.self).lowercased().contains("refresh token") { jetons = nil; return false }
            guard c == 200, let n = o["access_token"] as? String else { return false }
            jetons?.jeton = n; if let r = o["refresh_token"] as? String { jetons?.relance = r }; return true
        }
        renouvellement = t; let ok = await t.value; renouvellement = nil; return ok
    }
    /// nil : pas de réponse, on garde ce qui est affiché.
    private func lire(_ chemin: String, _ q: [(String, String)]) async -> [[String: Any]]? {
        for essai in 0..<2 {
            guard let j = jetons?.jeton else { return nil }
            var u = URLComponents(string: "https://api.twitch.tv/helix/\(chemin)")!; u.queryItems = q.map { URLQueryItem(name: $0.0, value: $0.1) }; u.percentEncodedQuery = u.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
            var r = URLRequest(url: u.url!); r.setValue(client, forHTTPHeaderField: "Client-Id"); r.setValue("Bearer \(j)", forHTTPHeaderField: "Authorization")
            let (c, d) = await repondre(r)
            if c == 200 { return Self.objet(d)["data"] as? [[String: Any]] ?? [] }
            guard c == 401, essai == 0, await renouveler(j) else { return nil }
        }
        return nil
    }
    private static func directs(_ l: [[String: Any]]) -> [Direct] {
        // L'adresse change toutes les cinq minutes, sinon l'aperçu resterait figé.
        let t = Int(Date.now.timeIntervalSince1970 / 300); var vus = Set<String>()
        return l.compactMap { o in
            guard let n = o["user_login"] as? String, !n.isEmpty, vus.insert(n).inserted else { return nil }
            let a = (o["thumbnail_url"] as? String).flatMap { $0.hasPrefix("https") ? $0.replacingOccurrences(of: "{width}", with: "640").replacingOccurrences(of: "{height}", with: "360") + "?t=\(t)" : nil }
            return Direct(login: n, nom: o["user_name"] as? String ?? n, jeu: o["game_name"] as? String ?? "", titre: o["title"] as? String ?? "", spectateurs: o["viewer_count"] as? Int ?? 0, apercu: a)
        }
    }
    func charger(_ force: Bool = false) async {
        guard etape == .pret, force || Date.now.timeIntervalSince(lu) > 60 else { return }
        if let u = await quiEstCe(), let l = await lire("streams/followed", [("first", "100"), ("user_id", u)]) { suivis = Self.directs(l).sorted { $0.spectateurs > $1.spectateurs }; lu = .now }
        if let l = await lire("streams", [("first", "60"), ("language", "fr")]) { tendances = Self.directs(l) }
        if jeux.isEmpty, let l = await lire("games/top", [("first", "40")]) { jeux = l.compactMap { o in (o["id"] as? String).map { Jeu(id: $0, nom: o["name"] as? String ?? "", affiche: (o["box_art_url"] as? String)?.replacingOccurrences(of: "{width}", with: "285").replacingOccurrences(of: "{height}", with: "380")) } } }
        if jetons == nil { etape = depart; erreur = "Ton compte Twitch n'est plus relié." } else { erreur = suivis == nil && tendances == nil ? "Twitch ne répond pas pour le moment." : nil }
    }
    func duJeu(_ j: Jeu) async -> [Direct] { Self.directs(await lire("streams", [("first", "60"), ("game_id", j.id)]) ?? []) }
    func chercher(_ t: String) async -> [Chaine] {
        (await lire("search/channels", [("query", t), ("first", "30")]) ?? []).compactMap { o in
            (o["broadcaster_login"] as? String).map { Chaine(login: $0, nom: o["display_name"] as? String ?? $0, avatar: (o["thumbnail_url"] as? String).flatMap { $0.hasPrefix("https") ? $0 : nil }, enDirect: o["is_live"] as? Bool ?? false, jeu: o["game_name"] as? String ?? "") }
        }.enumerated().sorted { ($0.element.enDirect ? 0 : 1, $0.offset) < ($1.element.enDirect ? 0 : 1, $1.offset) }.map(\.element)
    }
    nonisolated static func compte(_ n: Int) -> String { n >= 10_000 ? "\(n / 1000) k" : n >= 1000 ? (n % 1000 / 100 == 0 ? "\(n / 1000) k" : "\(n / 1000),\(n % 1000 / 100) k") : "\(n)" }

    /// La page du lecteur officiel. Twitch exige de connaître le site qui l'affiche : ici l'appareil lui-même.
    nonisolated static func page(_ login: String) -> String {
        """
        <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1"><style>html,body,#v{margin:0;height:100%;background:#000;overflow:hidden}iframe{border:0;width:100%;height:100%}</style></head><body><div id="v"></div><script src="https://player.twitch.tv/js/embed/v1.js"></script><script>
        function dire(m){try{webkit.messageHandlers.lucarne.postMessage(m)}catch(e){}}
        try{var p=new Twitch.Player("v",{channel:"\(login)",width:"100%",height:"100%",parent:["localhost"],autoplay:true,muted:false,playsinline:true});
        p.addEventListener(Twitch.Player.READY,function(){dire("pret")});p.addEventListener(Twitch.Player.PLAYING,function(){dire("lecture")});p.addEventListener(Twitch.Player.OFFLINE,function(){dire("fini")});p.addEventListener(Twitch.Player.ENDED,function(){dire("fini")})}catch(e){dire("erreur")}
        </script></body></html>
        """
    }
    #if targetEnvironment(simulator)
    func simuler() {
        func d(_ l: String, _ j: String, _ t: String, _ n: Int) -> Direct { Direct(login: l, nom: l, jeu: j, titre: t, spectateurs: n, apercu: nil) }
        nom = "camille"; suivis = [d("atelier_du_bois", "Artisanat", "On termine la bibliothèque", 1840), d("lune_rousse", "Discussion", "Questions du soir", 620)]; tendances = (1...6).map { d("chaine\($0)", "Jeu \($0)", "Direct numéro \($0)", 9000 / $0) }; jeux = (1...8).map { Jeu(id: "\($0)", nom: "Jeu \($0)", affiche: nil) }; lu = .distantFuture; etape = .pret
    }
    #endif
}
