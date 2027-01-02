import Foundation
import Observation

/// Le suivi Trakt, facultatif : chacun crée sa clé gratuite et la colle dans les Réglages. Ce qui est vu ici y est noté, et ce qui a été
/// vu ailleurs se coche ici. Rien d'autre que le numéro TMDB du titre et l'avancement ne part.
@MainActor @Observable
final class Trakt {
    struct Titre: Hashable, Codable, Sendable { var tmdb: Int, saison = 0, numero = 0; var film: Bool { numero == 0 } }
    struct Code: Sendable { let appareil: String, code: String, adresse: String, pause: Int, expire: Int }
    private struct Etat: Codable { var client = "", secret = "", jeton = "", relance = ""; var qui: String? = nil }
    /// Trakt appartient au profil qui l'a relié : ce que regardent les autres n'y va pas, et ses « vus » ne se cochent pas chez eux.
    @ObservationIgnored var personne: () -> String = { "" }
    var aMoi: Bool { (etat.qui ?? "") == personne() }
    private(set) var etape = 0   // 0 : clés, 1 : à relier, 2 : relié
    private(set) var code: Code?
    var erreur: String?
    @ObservationIgnored private var etat: Etat { didSet { Coffre.secret("trakt", etat.client.isEmpty ? nil : (try? JSONEncoder().encode(etat)).map { String(decoding: $0, as: UTF8.self) }); etape = etat.client.isEmpty ? 0 : etat.jeton.isEmpty ? 1 : 2 } }
    @ObservationIgnored private var envois: [Titre: Task<Void, Never>] = [:]
    @ObservationIgnored private var renouvellement: Task<Bool, Never>?
    private static let session: URLSession = { let c = URLSessionConfiguration.ephemeral; c.timeoutIntervalForRequest = 20; return URLSession(configuration: c) }()
    @ObservationIgnored var repondre: @Sendable (URLRequest) async -> (Int, Data) = { r in guard let (d, h) = try? await Trakt.session.data(for: r) else { return (0, Data()) }; return ((h as? HTTPURLResponse)?.statusCode ?? 0, d) }

    init() { let e = Coffre.secret("trakt").flatMap { try? JSONDecoder().decode(Etat.self, from: Data($0.utf8)) } ?? Etat(); etat = e; etape = e.client.isEmpty ? 0 : e.jeton.isEmpty ? 1 : 2 }
    nonisolated static let creer = URL(string: "https://trakt.tv/oauth/applications/new")!
    var relie: Bool { etape == 2 }
    func cles(_ c: String, _ s: String) -> Bool {
        let c = c.trimmingCharacters(in: .whitespacesAndNewlines), s = s.trimmingCharacters(in: .whitespacesAndNewlines), m = /[A-Za-z0-9_-]{32,128}/
        guard c.wholeMatch(of: m) != nil, s.wholeMatch(of: m) != nil else { erreur = "Les deux clés comptent 64 lettres et chiffres. Recopie-les en entier."; return false }
        erreur = nil; etat = Etat(client: c, secret: s); return true
    }
    /// Les deux clés, séparées par une espace.
    var clesEnPlace: String? { etat.client.isEmpty ? nil : etat.client + " " + etat.secret }
    /// Le profil qui l'avait relié n'existe plus.
    func oublier(si qui: String) { if relie, !qui.isEmpty, etat.qui == qui { oublier() } }
    func oublier(tout: Bool = false) { if tout { etat = Etat() } else { etat.jeton = ""; etat.relance = "" } }

    private func requete(_ chemin: String, _ corps: [String: Any]? = nil, jeton: Bool = false) -> URLRequest {
        var r = URLRequest(url: URL(string: "https://api.trakt.tv/\(chemin)")!)
        r.setValue("2", forHTTPHeaderField: "trakt-api-version"); r.setValue(etat.client, forHTTPHeaderField: "trakt-api-key"); r.setValue("application/json", forHTTPHeaderField: "Content-Type")
        if jeton { r.setValue("Bearer \(etat.jeton)", forHTTPHeaderField: "Authorization") }
        if let corps { r.httpMethod = "POST"; r.httpBody = try? JSONSerialization.data(withJSONObject: corps) }
        return r
    }
    private static func objet(_ d: Data) -> [String: Any] { (try? JSONSerialization.jsonObject(with: d)) as? [String: Any] ?? [:] }
    func relier() async {
        erreur = nil; defer { code = nil }
        let (c, d) = await repondre(requete("oauth/device/code", ["client_id": etat.client])), o = Self.objet(d)
        guard c == 200, let a = o["device_code"] as? String, let u = o["user_code"] as? String else { erreur = "Trakt n'a pas accepté ces clés, ou Internet ne répond pas."; return }
        let x = Code(appareil: a, code: u, adresse: o["verification_url"] as? String ?? "https://trakt.tv/activate", pause: max(3, o["interval"] as? Int ?? 5), expire: o["expires_in"] as? Int ?? 600); code = x
        let fin = Date.now.addingTimeInterval(Double(x.expire))
        while Date.now < fin {
            try? await Task.sleep(for: .seconds(x.pause)); if Task.isCancelled { return }
            let (c, d) = await repondre(requete("oauth/device/token", ["code": x.appareil, "client_id": etat.client, "client_secret": etat.secret]))
            if c == 200 { if retenir(d) { return }; break }
            if c != 400, c != 429, c != 0, c < 500 { break }
        }
        erreur = "Le code n'est plus valable. Demande-en un nouveau."
    }
    private func retenir(_ d: Data) -> Bool { let o = Self.objet(d); guard let j = o["access_token"] as? String else { return false }; var e = etat; e.jeton = j; e.relance = o["refresh_token"] as? String ?? ""; if etape != 2 { e.qui = personne() }; etat = e; return true }
    private func renouveler(_ avant: String) async -> Bool {
        if let t = renouvellement { return await t.value }
        if etat.jeton != avant { return relie }
        let t = Task { () -> Bool in
            let (c, d) = await repondre(requete("oauth/token", ["refresh_token": etat.relance, "client_id": etat.client, "client_secret": etat.secret, "redirect_uri": "urn:ietf:wg:oauth:2.0:oob", "grant_type": "refresh_token"]))
            if c == 400 || c == 401 { oublier() }
            return c == 200 && retenir(d)
        }
        renouvellement = t; let ok = await t.value; renouvellement = nil; return ok
    }
    private func appel(_ chemin: String, _ corps: [String: Any]? = nil) async -> (Int, Data) {
        guard relie else { return (401, Data()) }
        let j = etat.jeton, r = await repondre(requete(chemin, corps, jeton: true))
        return r.0 == 401 ? (await renouveler(j) ? await repondre(requete(chemin, corps, jeton: true)) : r) : r
    }

    nonisolated static func corpsVu(_ x: Titre, _ quand: Date) -> [String: Any] {
        let d = quand.formatted(.iso8601), ids = ["tmdb": x.tmdb]
        return x.film ? ["movies": [["ids": ids, "watched_at": d] as [String: Any]]] : ["shows": [["ids": ids, "seasons": [["number": x.saison, "episodes": [["number": x.numero, "watched_at": d] as [String: Any]]] as [String: Any]]] as [String: Any]]]
    }
    nonisolated static func corpsPause(_ x: Titre, _ pourcent: Double) -> [String: Any] {
        var o: [String: Any] = ["progress": (pourcent * 10).rounded() / 10]; let t: [String: Any] = ["ids": ["tmdb": x.tmdb]]
        if x.film { o["movie"] = t } else { o["show"] = t; o["episode"] = ["season": x.saison, "number": x.numero] }; return o
    }
    /// Une position notée toutes les dix secondes : on n'envoie que la dernière, quand la lecture s'est arrêtée.
    func noter(_ x: Titre, _ position: Double, _ duree: Double, vu: Bool) {
        guard relie, aMoi, x.tmdb > 0 else { return }; envois[x]?.cancel(); envois[x] = nil
        let p = duree > 0 ? position / duree * 100 : 0; guard vu || (2...93).contains(p) else { return }
        envois[x] = Task { if !vu { try? await Task.sleep(for: .seconds(90)); if Task.isCancelled { return } }
            if vu { let c = await appel("sync/history", Self.corpsVu(x, .now)).0; if !(200..<300).contains(c), c != 404, c != 422 { mettreDeCote(x) } } else { _ = await appel("scrobble/pause", Self.corpsPause(x, p)) }
            if !Task.isCancelled { envois[x] = nil } }
    }
    private struct Garde: Codable { let t: Titre, d: Date }
    private var gardes: [Garde] { get { UserDefaults.standard.data(forKey: "trakt.attente").flatMap { try? JSONDecoder().decode([Garde].self, from: $0) } ?? [] } set { UserDefaults.standard.set(try? JSONEncoder().encode(Array(newValue.suffix(300))), forKey: "trakt.attente") } }
    private func mettreDeCote(_ x: Titre) { gardes.append(Garde(t: x, d: .now)) }
    /// Ce qui a été vu ailleurs ; nil si Trakt ne répond pas ou a déjà été lu il y a peu.
    func vusAilleurs(force: Bool = false) async -> (films: Set<Int>, episodes: [Titre])? {
        guard relie, aMoi, force || Date.now.timeIntervalSince1970 - UserDefaults.standard.double(forKey: "trakt.lu") > 6 * 3600 else { return nil }
        for g in gardes { let c = await appel("sync/history", Self.corpsVu(g.t, g.d)).0; if (200..<300).contains(c) || c == 404 || c == 422 { gardes.removeAll { $0.t == g.t && $0.d == g.d } } else { break } }
        let (c, d) = await appel("sync/watched/movies"), (e, s) = await appel("sync/watched/shows"); guard c == 200, e == 200 else { return nil }
        UserDefaults.standard.set(Date.now.timeIntervalSince1970, forKey: "trakt.lu")
        func liste(_ d: Data) -> [[String: Any]] { (try? JSONSerialization.jsonObject(with: d)) as? [[String: Any]] ?? [] }
        func tmdb(_ o: [String: Any], _ k: String) -> Int { ((o[k] as? [String: Any])?["ids"] as? [String: Any])?["tmdb"] as? Int ?? 0 }
        return (Set(liste(d).map { tmdb($0, "movie") }.filter { $0 > 0 }), liste(s).flatMap { o -> [Titre] in let t = tmdb(o, "show"); return t <= 0 ? [] : (o["seasons"] as? [[String: Any]] ?? []).flatMap { x in (x["episodes"] as? [[String: Any]] ?? []).compactMap { y in (y["number"] as? Int).map { Titre(tmdb: t, saison: x["number"] as? Int ?? 0, numero: $0) } } } })
    }
}
