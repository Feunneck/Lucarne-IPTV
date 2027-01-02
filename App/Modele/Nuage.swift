import CryptoKit
import Foundation
import Observation

/// « Se connecter avec Google » : chacun avec son propre compte. Comptes IPTV, clés, favoris et reprises tiennent dans un seul fichier de
/// son Drive, chiffré par un code que Google ne connaît pas (`Coffret`). L'accès demandé se limite aux fichiers créés par Lucarne : elle ne voit rien d'autre, et rien ne passe par un autre serveur.
enum Nuage {
    struct Contenu { var comptes: [Compte] = [], /* tels qu'écrits par l'autre appareil : nom et chemin que l'iPhone ne connaît pas */ bruts: [String: [String: Any]] = [:], cles: [String: String] = [:], valeurs: [String: Echange.Valeurs] = [:], personnes: [Personne] = []
        /// Écrits par une autre version, illisibles ici : gardés tels quels, jamais pris pour des retraits.
        var autres: [[String: Any]] = []
        /// Combien de fois chaque appareil a écrit : s'il manque une écriture, une autre l'a recouverte.
        var appareils: [String: Int] = [:]
        /// Le profil principal, dès qu'il a un prénom.
        var moi: Personne? }
    static func empreinte(_ s: String) -> String { SHA256.hash(data: Data(s.utf8)).map { String(format: "%02x", $0) }.joined() }
    /// Sous quel nom ranger ce que l'on regarde avec ce compte ; n'en dit rien. La même personne se reconnaît à son prénom.
    static func marque(_ c: Compte, _ personne: String = "") -> String {
        String(empreinte(c.estListe ? "m3u|" + c.adresseListe : "xtream|" + (c.serveur.host() ?? "").lowercased() + "|" + c.utilisateur.lowercased()).prefix(16)) + personne
    }
    static func lire(_ d: Data) -> Contenu? {
        guard let o = try? JSONSerialization.jsonObject(with: d) as? [String: Any], o["format"] as? String == "lucarne-nuage", o["version"] as? Int == 1 else { return nil }
        var c = Contenu(comptes: (o["comptes"] as? [[String: Any]] ?? []).compactMap(Jumelage.compte), cles: o["cles"] as? [String: String] ?? [:])
        for x in o["comptes"] as? [[String: Any]] ?? [] { if let y = Jumelage.compte(x) { c.bruts[marque(y)] = x } else { c.autres.append(x) } }
        c.appareils = o["appareils"] as? [String: Int] ?? [:]; c.moi = Jumelage.moi(o["moi"])
        for (k, v) in o["valeurs"] as? [String: Any] ?? [:] { if let x = try? JSONSerialization.data(withJSONObject: v), let y = Echange.lire(x) { c.valeurs[k] = y } }
        c.personnes = (o["personnes"] as? [[String: Any]] ?? []).compactMap { p in (p["nom"] as? String).flatMap { $0.isEmpty ? nil : Personne(id: "x", nom: String($0.prefix(24)), couleur: min(5, max(0, p["couleur"] as? Int ?? 0)), enfant: p["enfant"] as? Bool ?? false) } }
        return c
    }
    static func ecrire(_ c: Contenu) -> Data {
        let v = c.valeurs.mapValues { (try? JSONSerialization.jsonObject(with: Echange.ecrire($0, date: Date(timeIntervalSince1970: 0)))) ?? [:] }
        var o: [String: Any] = ["format": "lucarne-nuage", "version": 1, "comptes": c.comptes.map { x -> [String: Any] in var b = c.bruts[marque(x)] ?? Jumelage.objet(x); if x.estListe { b["guide"] = x.adresseGuide } else { b["motDePasse"] = x.motDePasse }; return b } + c.autres, "appareils": c.appareils, "cles": c.cles, "valeurs": v, "personnes": c.personnes.map { ["nom": $0.nom, "couleur": $0.couleur, "enfant": $0.enfant] as [String: Any] }]
        if let p = c.moi { o["moi"] = ["nom": p.nom, "couleur": p.couleur] as [String: Any] }
        return ranger(o)
    }
    private static func ranger(_ o: Any) -> Data { (try? JSONSerialization.data(withJSONObject: o, options: .sortedKeys)) ?? Data() }
    static func pareil(_ a: Data, _ b: Data) -> Bool {
        guard var x = try? JSONSerialization.jsonObject(with: a) as? [String: Any], var y = try? JSONSerialization.jsonObject(with: b) as? [String: Any] else { return false }
        // L'ordre des comptes ne dit rien : chaque version a le sien.
        func comptes(_ o: [String: Any]) -> NSCountedSet { NSCountedSet(array: (o["comptes"] as? [Any] ?? []).map(simple)) }
        guard comptes(x).isEqual(comptes(y)) else { return false }
        x["comptes"] = nil; y["comptes"] = nil; return simple(x).isEqual(simple(y))
    }
    /// Chaque appli écrit ses reprises à sa façon : seuls comptent le titre, la position et la date.
    private static func simple(_ x: Any) -> NSObject {
        if let l = x as? [Any] { return l.map(simple) as NSArray }
        guard let o = x as? [String: Any] else { return x as? NSObject ?? NSNull() }
        if o["t"] as? String == "s", let v = o["v"] as? String, v.hasPrefix("{"), let r = try? JSONSerialization.jsonObject(with: Data(v.utf8)) as? [String: [String: Any]] { return r.mapValues { [($0["p"] as? NSNumber)?.int64Value ?? 0, ($0["t"] as? NSNumber)?.int64Value ?? 0] } as NSDictionary }
        return o.mapValues(simple) as NSDictionary
    }
    /// Le compte regardé en dernier, où que ce soit : c'est lui qui s'ouvre sur un appareil neuf.
    static func dernier(_ c: Contenu) -> Compte? {
        func date(_ a: Compte) -> Date { let m = marque(a); return c.valeurs.filter { $0.key.hasPrefix(m) }.values.flatMap { Echange.reprises($0).map(\.date) }.max() ?? .distantPast }
        return c.comptes.max { date($0) < date($1) }
    }
    /// Une valeur de chaque côté, et l'empreinte de la dernière connue : celle qui a changé gagne ; nil, elle a été retirée. Première rencontre : le fichier a raison, il sert déjà ailleurs.
    static func trancher(_ ici: String?, _ la: String?, _ avant: String?, _ h: (String) -> String = empreinte) -> String? {
        if ici == la { return ici }
        guard let avant else { return la ?? ici }
        guard let ici else { return la.flatMap { h($0) == avant ? nil : $0 } }
        guard let la else { return h(ici) == avant ? nil : ici }
        return h(ici) == avant ? la : ici
    }
    /// Un profil enfant ne cesse jamais de l'être par accident. `connu` : les deux côtés étaient d'accord un jour ; `change` : c'est ici que cela a changé depuis, et `code` dit qu'un code parental y veille.
    static func enfant(_ ici: Bool, _ la: Bool, connu: Bool, change: Bool, code: Bool) -> Bool { ici == la ? ici : !connu ? true : ici ? change : !change || !code }
}

/// La conversation avec Google : un code à valider, puis un seul fichier. Les jetons restent dans le trousseau.
final class Google: @unchecked Sendable {
    struct Code: Sendable, Equatable { let appareil: String, code: String, adresse: String, pause: Int, expire: Int }
    enum Reponse { case attente, ralentir, relie, refus }
    struct Panne: LocalizedError { let code: Int; var errorDescription: String? { code == 401 ? "Ton compte Google n'est plus relié." : code == 0 ? "Google ne répond pas. Vérifie Internet." : "Google a répondu \(code)." } }
    /// `lien` change à chaque liaison : ce que l'iPhone a retenu d'une liaison d'avant ne vaut plus rien.
    private struct Etat: Codable { var relance = "", adresse: String?, lien = UUID().uuidString }
    private static let dossier = "https://www.googleapis.com/auth/drive.file", fichier = "Lucarne - ne pas supprimer.json", drive = "https://www.googleapis.com/drive/v3", envoi = "https://www.googleapis.com/upload/drive/v3"
    private static let session: URLSession = { let c = URLSessionConfiguration.ephemeral; c.timeoutIntervalForRequest = 30; return URLSession(configuration: c) }()
    private let id: String, secret: String, coffre: String, verrou = NSLock()
    private var jeton: (String, Date)?
    var demander: @Sendable (URLRequest) async -> (Int, Data) = { r in guard let (d, h) = try? await Google.session.data(for: r) else { return (0, Data()) }; return ((h as? HTTPURLResponse)?.statusCode ?? 0, d) }

    init(id: String = Bundle.main.infoDictionary?["GoogleID"] as? String ?? "", secret: String = Bundle.main.infoDictionary?["GoogleSecret"] as? String ?? "", coffre: String = "google") { self.id = id; self.secret = secret; self.coffre = coffre }
    var possible: Bool { !id.isEmpty }
    private var etat: Etat? { Coffre.secret(coffre).flatMap { try? JSONDecoder().decode(Etat.self, from: Data($0.utf8)) } }
    var relie: Bool { etat != nil }
    var adresse: String? { etat?.adresse }
    var lien: String { etat?.lien ?? "" }
    private static func objet(_ d: Data) -> [String: Any] { (try? JSONSerialization.jsonObject(with: d)) as? [String: Any] ?? [:] }
    private func poster(_ chemin: String, _ v: [String: String]) async -> (Int, [String: Any]) {
        var r = URLRequest(url: URL(string: "https://oauth2.googleapis.com/\(chemin)")!); r.httpMethod = "POST"; r.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        r.httpBody = Data(v.map { "\($0.key)=\($0.value.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "")" }.joined(separator: "&").utf8)
        let (c, d) = await demander(r); return (c, Self.objet(d))
    }
    func demanderCode() async -> Code? {
        let (c, o) = await poster("device/code", ["client_id": id, "scope": "openid email " + Self.dossier])
        guard c == 200, let a = o["device_code"] as? String, let u = o["user_code"] as? String else { return nil }
        return Code(appareil: a, code: u, adresse: o["verification_url"] as? String ?? "https://www.google.com/device", pause: max(3, o["interval"] as? Int ?? 5), expire: o["expires_in"] as? Int ?? 1800)
    }
    func verifier(_ x: Code) async -> Reponse {
        let (c, o) = await poster("token", ["client_id": id, "client_secret": secret, "device_code": x.appareil, "grant_type": "urn:ietf:params:oauth:grant-type:device_code"])
        if c == 200 {
            guard let r = o["refresh_token"] as? String else { return .refus }
            // Sans cette case, Google relie le compte mais refuse le fichier. Rien à révoquer : Google délierait aussi les autres appareils.
            guard (o["scope"] as? String ?? "").contains(Self.dossier) else { return .refus }
            garder(o)
            if let d = try? JSONEncoder().encode(Etat(relance: r, adresse: Self.courriel(o["id_token"] as? String))) { Coffre.secret(coffre, String(decoding: d, as: UTF8.self)) }
            return relie ? .relie : .refus
        }
        if o["error"] as? String == "slow_down" { return .ralentir }
        return c == 0 || c >= 500 || o["error"] as? String == "authorization_pending" ? .attente : .refus
    }
    private func garder(_ o: [String: Any]) { verrou.withLock { jeton = (o["access_token"] as? String).map { ($0, Date.now.addingTimeInterval(Double(o["expires_in"] as? Int ?? 3600) - 120)) } } }
    private static func courriel(_ t: String?) -> String? {
        guard let p = t?.split(separator: "."), p.count == 3 else { return nil }
        var s = p[1].replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/"); while s.count % 4 != 0 { s += "=" }
        return Data(base64Encoded: s).flatMap { objet($0)["email"] as? String }
    }
    private func acces(_ force: Bool) async throws -> String {
        if !force, let j = verrou.withLock({ jeton }), j.1 > .now { return j.0 }
        guard let e = etat else { throw Panne(code: 401) }
        let (c, o) = await poster("token", ["client_id": id, "client_secret": secret, "refresh_token": e.relance, "grant_type": "refresh_token"])
        if c == 400, o["error"] as? String == "invalid_grant" { delier(); throw Panne(code: 401) }
        guard c == 200, let j = o["access_token"] as? String else { throw Panne(code: c) }
        garder(o); return j
    }
    /// Le code Lucarne et sa clé, dans le trousseau.
    var coffret: Coffret.Cle? {
        get { Coffre.secret(coffre + ".code").flatMap { try? JSONDecoder().decode(Coffret.Cle.self, from: Data($0.utf8)) } }
        set { Coffre.secret(coffre + ".code", newValue.flatMap { try? JSONEncoder().encode($0) }.map { String(decoding: $0, as: UTF8.self) }) }
    }
    /// La connexion entière, pour un autre appareil : elle part dans le même envoi chiffré que le compte.
    struct Acces: Equatable, Sendable {
        var relance: String, adresse: String?, coffret: Coffret.Cle
        var objet: [String: Any] { ["relance": relance, "adresse": adresse ?? "", "code": coffret.code, "sel": coffret.sel.base64EncodedString(), "tours": coffret.tours, "cle": coffret.cle.base64EncodedString()] }
        init(relance: String, adresse: String?, coffret: Coffret.Cle) { self.relance = relance; self.adresse = adresse; self.coffret = coffret }
        init?(_ o: [String: Any]) {
            guard let r = o["relance"] as? String, (10...2000).contains(r.count), let c = o["code"] as? String, Coffret.nettoyer(c) == c, let t = o["tours"] as? Int,
                  let s = (o["sel"] as? String).flatMap({ Data(base64Encoded: $0) }), s.count == 16, let k = (o["cle"] as? String).flatMap({ Data(base64Encoded: $0) }), k.count == 32 else { return nil }
            self.init(relance: r, adresse: (o["adresse"] as? String).flatMap { $0.isEmpty ? nil : $0 }, coffret: .init(code: c, sel: s, tours: t, cle: k))
        }
    }
    var acces: Acces? { guard let e = etat, let k = coffret else { return nil }; return Acces(relance: e.relance, adresse: e.adresse, coffret: k) }
    func adopter(_ a: Acces) {
        verrou.withLock { jeton = nil }; coffret = a.coffret
        if let d = try? JSONEncoder().encode(Etat(relance: a.relance, adresse: a.adresse)) { Coffre.secret(coffre, String(decoding: d, as: UTF8.self)) }
    }
    /// Google ne reconnaît plus cet iPhone : il faudra le relier, mais son code Lucarne reste bon.
    private func delier() { verrou.withLock { jeton = nil }; Coffre.secret(coffre, nil) }
    /// Délie cet appareil ; les autres restent reliés.
    func oublier() { verrou.withLock { jeton = nil }; Coffre.secret(coffre, nil); coffret = nil }

    private func appeler(_ methode: String, _ u: String, _ corps: Data? = nil, _ genre: String = "application/json; charset=utf-8") async throws -> Data {
        for i in 0..<2 {
            var r = URLRequest(url: URL(string: u)!); r.httpMethod = methode; r.httpBody = corps
            if corps != nil { r.setValue(genre, forHTTPHeaderField: "Content-Type") }
            r.setValue("Bearer " + (try await acces(i == 1)), forHTTPHeaderField: "Authorization")
            let (c, d) = await demander(r)
            if (200..<300).contains(c) { return d }
            if c != 401 || i == 1 { throw Panne(code: c) }
        }
        throw Panne(code: 401)
    }
    /// Le fichier (numéro, marque de version), ou nil s'il n'existe pas encore.
    private func fiche() async throws -> (String, String)? {
        var c = URLComponents(string: Self.drive + "/files")!
        c.queryItems = [.init(name: "spaces", value: "drive"), .init(name: "q", value: "appProperties has { key='lucarne' and value='1' } and trashed = false"), .init(name: "orderBy", value: "createdTime"), .init(name: "fields", value: "files(id,headRevisionId,modifiedTime)")]
        guard let f = (Self.objet(try await appeler("GET", c.url!.absoluteString))["files"] as? [[String: Any]])?.first, let n = f["id"] as? String else { return nil }
        return (n, (f["headRevisionId"] as? String ?? "") + (f["modifiedTime"] as? String ?? ""))
    }
    func version() async throws -> String? { try await fiche()?.1 }
    func lire() async throws -> (numero: String, version: String, texte: Data)? {
        guard let (n, v) = try await fiche() else { return nil }
        return (n, v, try await appeler("GET", Self.drive + "/files/\(n)?alt=media"))
    }
    func ecrire(_ n: String?, _ d: Data) async throws {
        if let n { _ = try await appeler("PATCH", Self.envoi + "/files/\(n)?uploadType=media&fields=id", d); return }
        let b = "lucarne" + UUID().uuidString, t = "\r\nContent-Type: application/json; charset=utf-8\r\n\r\n"
        let corps = Data("--\(b)\(t){\"name\":\"\(Self.fichier)\",\"mimeType\":\"application/json\",\"appProperties\":{\"lucarne\":\"1\"}}\r\n--\(b)\(t)".utf8) + d + Data("\r\n--\(b)--".utf8)
        _ = try await appeler("POST", Self.envoi + "/files?uploadType=multipart&fields=id", corps, "multipart/related; boundary=\(b)")
    }
    func effacer() async throws { while let (n, _) = try await fiche() { _ = try await appeler("DELETE", Self.drive + "/files/\(n)") } }
}

/// Garde cet iPhone et le fichier Google à jour l'un avec l'autre : à l'ouverture, toutes les quelques minutes, et en quittant.
@MainActor @Observable
final class SynchroGoogle {
    enum Fin { case pret, vide }
    let google: Google
    private(set) var relie: Bool
    private(set) var adresse: String?
    private(set) var le: Date?
    private(set) var travail = false
    private(set) var code: Google.Code?
    private(set) var occupe = false
    var erreur: String?
    /// Le fichier demande un code que cet iPhone n'a pas, ou n'a plus.
    private(set) var codeVoulu = false
    /// Des profils enfants attendent qu'un code parental existe ici.
    private(set) var enfants: [String] = UserDefaults.standard.stringArray(forKey: "google.enfants") ?? []
    /// À la connexion : le code à noter (compte neuf), ou à taper (compte qui a déjà quelque chose).
    private(set) var aNoter: String?
    private(set) var aTaper = false
    private(set) var verifie = false
    var faux = false
    @ObservationIgnored private var suite: CheckedContinuation<String?, Never>?
    func note() { repondre("") }
    func taper(_ s: String) { if let c = Coffret.nettoyer(s) { faux = false; repondre(c) } else { faux = true } }
    func perdu() { repondre(nil) }
    private func repondre(_ s: String?) { suite?.resume(returning: s); suite = nil }
    /// La fenêtre se ferme : personne ne répondra plus.
    func abandonner() { abandon = true; repondre(nil) }
    @ObservationIgnored private var abandon = false
    private func attendre() async -> String? { await withCheckedContinuation { suite = $0 } }
    private func montrer(_ c: String) async { aNoter = Coffret.lisible(c); _ = await attendre(); aNoter = nil }
    /// Oublie ce qui a été échangé, pas ce que l'iPhone a : au prochain passage, tout se complète et rien n'est pris pour un retrait.
    private func raz() { for k in ["google.le", "google.memo", "google.enfants"] { reglages.removeObject(forKey: k) }; enfants = []; magasin?.oublierGoogle() }
    private func neuf() async -> String? {
        raz()
        if let k = google.coffret { return k.code }
        guard let k = await Task.detached(operation: { Coffret.cle(Coffret.code()) }).value else { return nil }
        google.coffret = k; return google.coffret?.code
    }
    /// Ce que Google garde est chiffré : cet iPhone doit connaître le code. Faux : on a renoncé.
    private func deverrouiller() async throws -> Bool {
        abandon = false; defer { aTaper = false; aNoter = nil; faux = false; verifie = false }
        guard let f = try await google.lire() else { guard let c = await neuf() else { throw ErreurGoogle.illisible }; await montrer(c); return !abandon }
        guard let x = Coffret.Ferme(f.texte) else { throw ErreurGoogle.illisible }
        if let k = google.coffret, x.pour(k), x.ouvrir(k) != nil { return true }
        while true {
            aTaper = true; let c = await attendre()
            if abandon { return false }
            guard let c else { aTaper = false; try await google.effacer(); google.coffret = nil; guard let n = await neuf() else { throw ErreurGoogle.illisible }; await montrer(n); return !abandon }
            verifie = true; let k = await Task.detached { Coffret.cle(c, sel: x.sel, tours: x.tours) }.value; verifie = false
            if let k, x.ouvrir(k) != nil { raz(); google.coffret = k; return true }
            faux = true
        }
    }
    private func lireClair() async throws -> (numero: String, version: String, texte: Data)? {
        guard let f = try await google.lire() else { return nil }
        guard let x = Coffret.Ferme(f.texte) else { throw ErreurGoogle.illisible }
        guard let k = google.coffret, let d = x.ouvrir(k) else { throw ErreurGoogle.code }
        return (f.numero, f.version, d)
    }
    @ObservationIgnored private weak var magasin: Magasin?
    @ObservationIgnored private var cadence: Task<Void, Never>?
    @ObservationIgnored private let reglages = UserDefaults.standard

    init(_ g: Google = Google()) { google = g; relie = g.relie; adresse = g.adresse; le = UserDefaults.standard.object(forKey: "google.le") as? Date }
    var possible: Bool { google.possible }
    private func relire() { relie = google.relie; adresse = google.adresse; le = reglages.object(forKey: "google.le") as? Date }

    func adopter(_ a: Google.Acces) { guard google.possible else { return }; raz(); google.adopter(a); codeVoulu = false; erreur = nil; relire() }
    func suivre(_ m: Magasin) { magasin = m
        guard cadence == nil else { return }
        cadence = Task { [weak self] in while !Task.isCancelled { let ok = await Task { await self?.synchroniser() ?? true }.value; try? await Task.sleep(for: .seconds(ok || self?.relie != true || self?.erreur != nil ? 600 : 20)) } }
        }
    /// Un compte vient d'arriver, ou Google d'être relié : la première mise à jour n'attend pas.
    func relancer(_ m: Magasin) { suspendre(); suivre(m)
    }
    func suspendre() { cadence?.cancel(); cadence = nil }

    /// Demande un code, attend qu'il soit validé, puis ramène ce que le compte garde. Quitter l'écran arrête l'attente.
    func entrer(_ m: Magasin, reprendre: Bool) async -> Fin? {
        magasin = m; erreur = nil; occupe = true; defer { occupe = false; code = nil }
        if !google.relie {
            guard let c = await google.demanderCode() else { erreur = "Google ne répond pas. Vérifie Internet, puis réessaie."; return nil }
            code = c; var pause = Double(c.pause); let fin = Date.now.addingTimeInterval(Double(c.expire)); var oui = false
            attente: while !oui, Date.now < fin {
                try? await Task.sleep(for: .seconds(pause)); if Task.isCancelled { return nil }
                switch await google.verifier(c) { case .relie: oui = true; case .refus: break attente; case .ralentir: pause += 5; case .attente: break }
            }
            code = nil; relire()
            guard oui else { erreur = "Le code n'a pas été validé. Sur la page de Google, pense à cocher la case des fichiers de Lucarne."; return nil }
        }
        do { guard try await deverrouiller() else { return nil } } catch { erreur = error.localizedDescription; return nil }
        codeVoulu = false
        // Depuis les réglages, l'iPhone a déjà son compte : les deux se complètent.
        if !reprendre { return await synchroniser() ? .pret : nil }
        do {
            guard let f = try await lireClair() else { return .vide }
            guard let c = Nuage.lire(f.texte) else { erreur = "Le fichier de ce compte Google est illisible. Mets Lucarne à jour."; return nil }
            guard let a = Nuage.dernier(c) else { return .vide }
            try await m.adopter(.init(comptes: [a] + c.comptes.filter { $0 != a }, cles: c.cles, valeurs: c.valeurs[Nuage.marque(a)] ?? [:], moi: c.moi)); return .pret
        } catch { erreur = "Google est relié, mais : " + error.localizedDescription; return nil }
    }

    /// Rend vrai si tout est à jour des deux côtés.
    @discardableResult func synchroniser() async -> Bool {
        guard google.relie, !travail, let m = magasin, m.connecte, !m.demo, !m.nouveauFournisseur, !m.chargement, !m.catalogue.postes.isEmpty || !m.catalogue.films.isEmpty else { return false }
        travail = true; erreur = nil; defer { travail = false; relire() }
        do { for _ in 0..<3 { if try await passer(m) { reglages.set(Date.now, forKey: "google.le"); codeVoulu = false; return true } } } catch { if case .illisible? = error as? ErreurGoogle {} else if error is ErreurGoogle { codeVoulu = true }; erreur = error.localizedDescription }
        return false
    }
    private func passer(_ m: Magasin) async throws -> Bool {
        await m.attendreTout()
        guard let actif = m.abonne else { return true }
        let session = m.session, qui = m.personne.cle, k = Nuage.marque(actif, qui)
        if (reglages.dictionary(forKey: "google.memo") as? [String: String])?["lien"] != google.lien { raz() }
        let memo = reglages.dictionary(forKey: "google.memo") as? [String: String] ?? [:], f = try await lireClair(); var la: Nuage.Contenu?
        if f == nil, !memo.isEmpty { throw ErreurGoogle.parti }
        if let f { guard let x = Nuage.lire(f.texte) else { throw ErreurGoogle.illisible }; la = x }
        // Deux appareils ont écrit au même instant et le nôtre a perdu : ce qui manque là-bas n'a pas été retiré.
        let rang = la?.appareils[google.lien] ?? 0; if rang < Int(memo["rang"] ?? "") ?? 0 { raz(); return false }
        guard let sel = google.coffret?.cle.map({ String(format: "%02x", $0) }).joined() else { throw ErreurGoogle.code }
        func h(_ x: String) -> String { Nuage.empreinte(sel + "|" + x) }
        let v = la?.valeurs[k] ?? [:]
        guard m.session == session, m.personne.cle == qui else { return false }
        let de = m.echangeGoogle; if la?.valeurs[k] == nil { m.oublierEchange(de) }
        _ = await m.recevoir(v, de: de)
        guard m.session == session, m.personne.cle == qui else { return false }
        let tout = m.completer(v, de: de).filter { ["fav_live", "fav_vod", "fav_series", "continue", "watched"].contains($0.key) }

        // Comptes, mots de passe, clés et profils : ce qui a changé depuis le dernier passage gagne, d'où que cela vienne.
        var neuf: [String: String] = [:]
        func liste(_ n: String) -> Set<String>? { !memo.isEmpty ? Set((memo[n] ?? "").split(separator: "\n").map(String.init)) : nil }
        let miens = Dictionary(m.profils.map { (Nuage.marque($0.compte), $0.compte) }, uniquingKeysWith: { a, _ in a }), leurs = Dictionary((la?.comptes ?? []).map { (Nuage.marque($0), $0) }, uniquingKeysWith: { a, _ in a })
        let gardes = Echange.fusionner(ici: Set(miens.keys), la: Set(leurs.keys), avant: liste("comptes")).union([Nuage.marque(actif)])
        var comptes: [Compte] = []
        for x in gardes { guard var c = miens[x] ?? leurs[x] else { continue }
            c.motDePasse = Nuage.trancher(miens[x]?.motDePasse, leurs[x]?.motDePasse, memo["c:" + x], h) ?? c.motDePasse
            neuf["c:" + x] = h(c.motDePasse); comptes.append(c); if miens[x] != c { m.retenir(c) } }
        for (x, c) in miens where !gardes.contains(x) { m.oublierProfil(.init(compte: c)) }
        let a = m.clesUtilisateur, b = la?.cles ?? [:]; var cles: [String: String] = [:]
        for x in Set(a.keys).union(b.keys) {
            // En changer ferait perdre la liaison Trakt ou Twitch de cet iPhone : il garde la sienne.
            let fixe = a[x] != nil && b[x] != nil && ["trakt", "twitch"].contains(x)
            if let y = fixe ? b[x] : Nuage.trancher(a[x], b[x], memo["k:" + x], h) { cles[x] = y; neuf["k:" + x] = h(y) }
        }
        m.poserCles(cles.filter { a[$0.key] != $0.value && (a[$0.key] == nil || !["trakt", "twitch"].contains($0.key)) }, retirer: Set(a.keys).subtracting(cles.keys))

        let moi = Dictionary(m.personnes.filter { !$0.id.isEmpty }.map { ($0.cle, $0) }, uniquingKeysWith: { a, _ in a }), eux = Dictionary((la?.personnes ?? []).map { ($0.cle, $0) }, uniquingKeysWith: { a, _ in a })
        let noms = Echange.fusionner(ici: Set(moi.keys), la: Set(eux.keys), avant: liste("personnes")).union(qui.isEmpty ? [] : [qui]).sorted()
        var attente: [String] = [], places: [String] = [], personnes: [Personne] = []
        func fiche(_ p: Personne) -> String { "\(p.couleur)|\(p.enfant)" }
        for x in noms {
            let i = moi[x]; guard var p = eux[x] ?? i else { continue }
            let w = Nuage.trancher(i.map(fiche), eux[x].map(fiche), memo["p:" + x], h) ?? fiche(p)
            p.couleur = Int(w.split(separator: "|")[0]) ?? p.couleur; p.enfant = w.hasSuffix("true")
            if let i, let j = eux[x] { p.enfant = Nuage.enfant(i.enfant, j.enfant, connu: memo["p:" + x] != nil, change: memo["p:" + x] != h(fiche(i)), code: CodeParental.actif) }
            let z = fiche(p); personnes.append(p)
            // Sans code parental, on sortirait d'un profil enfant d'un simple appui : il attend dans le fichier.
            if p.enfant, !CodeParental.actif, i?.enfant != true { attente.append(p.nom); if i != nil { places.append(x); neuf["p:" + x] = memo["p:" + x] }; continue }
            if var n = i { if fiche(n) != z { n.couleur = p.couleur; n.enfant = p.enfant; m.garder(n) } }
            else { guard m.personnes.count < Personne.max else { continue }; var n = Personne.neuve(m.personnes, p.nom, p.enfant); n.couleur = p.couleur; m.garder(n) }
            places.append(x); neuf["p:" + x] = h(z)
        }
        for (x, p) in moi where !noms.contains(x) { await m.retirer(p) }
        guard m.session == session else { return false }

        // Le prénom et la couleur du profil principal.
        func trait(_ p: Personne) -> String { "\(p.couleur)|\(p.nom)" }
        let mien = m.moi, sien = la?.moi; var moiFin = mien ?? sien
        if let w = Nuage.trancher(mien.map(trait), sien.map(trait), memo["moi"], h), let p = sien, trait(p) == w { moiFin = p }
        if let p = moiFin { if mien.map(trait) != trait(p) { m.nommer(p.nom, p.couleur) }; neuf["moi"] = h(trait(p)) }

        // Toujours dans le même ordre : un fichier identique n'est pas renvoyé.
        func contenu(_ r: Int) -> Data { Nuage.ecrire(.init(comptes: comptes.sorted { Nuage.marque($0) < Nuage.marque($1) }, bruts: la?.bruts ?? [:], cles: cles, valeurs: (la?.valeurs ?? [:]).merging([k: tout]) { _, n in n }, personnes: personnes, autres: la?.autres ?? [], appareils: (la?.appareils ?? [:]).merging(r > 0 ? [google.lien: r] : [:]) { _, n in n }, moi: moiFin)) }
        var tour = rang; if f == nil || !Nuage.pareil(contenu(rang), f!.texte) { tour += 1
            // Quelqu'un d'autre a écrit entre-temps : on reprend depuis ce qu'il a mis.
            if try await google.version() != f?.version { return false }
            guard let c = google.coffret, let x = Coffret.fermer(contenu(tour), c) else { throw ErreurGoogle.code }
            try await google.ecrire(f?.numero, x)
        }
        guard m.session == session else { return false }
        m.retenirEchange(de, tout); neuf["comptes"] = gardes.joined(separator: "\n"); neuf["personnes"] = places.joined(separator: "\n"); neuf["lien"] = google.lien; neuf["rang"] = String(tour); reglages.set(neuf, forKey: "google.memo"); enfants = attente; reglages.set(attente, forKey: "google.enfants")
        return true
    }
    private enum ErreurGoogle: LocalizedError { case illisible, code, parti; var errorDescription: String? { self == .parti ? "Lucarne n'a plus rien dans ton Google Drive : le fichier a été effacé. Relie à nouveau cet iPhone si tu veux le recréer." : self == .code ? "Le code Lucarne a changé, ou n'est pas connu de cet iPhone." : "Le fichier de Lucarne dans ce Google Drive est illisible. Mets Lucarne à jour." } }
    /// Sur cet iPhone seulement ; le fichier et les autres appareils ne changent pas.
    func delierIci() { suspendre(); google.oublier(); raz(); codeVoulu = false; erreur = nil; relire() }
    func oublier(effacer: Bool) async {
        erreur = nil
        do { if effacer { try await google.effacer() } } catch { erreur = error.localizedDescription; return }
        google.oublier(); raz(); codeVoulu = false; relire()
    }
}
