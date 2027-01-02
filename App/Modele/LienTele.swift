import Foundation
import Network
import Observation

/// Lucarne sur la télé : reliée une fois avec un code, elle partage ensuite reprises, favoris et épisodes vus, sans rien demander.
/// Les deux appareils se parlent directement sur le Wi-Fi. Le compte n'est jamais échangé.
@MainActor @Observable
final class LienTele {
    struct Tele: Codable, Identifiable, Hashable { var id = UUID().uuidString; var nom: String; var cle: String; var dernier: Date?; var appareil: String? = nil }
    struct Trouvee: Identifiable, Hashable { let nom: String; let endroit: NWEndpoint; var id: String { nom } }
    /// Pourquoi une télé reliée n'est pas à jour, en clair.
    private(set) var attente: [String: String] = [:]
    enum Etape: Equatable { case repos, travail, reliee(String), echec(String) }
    static let type = "_lucarne._tcp"

    private(set) var reliees: [Tele] { didSet { if let d = try? JSONEncoder().encode(reliees) { Coffre.secret("teles", reliees.isEmpty ? nil : String(decoding: d, as: UTF8.self)) } } }
    private(set) var trouvees: [Trouvee] = []
    private(set) var etape = Etape.repos
    @ObservationIgnored private var recherche: NWBrowser?
    @ObservationIgnored private var cadence: Task<Void, Never>?
    @ObservationIgnored private var encours = false
    @ObservationIgnored private weak var magasin: Magasin?
    @ObservationIgnored var occupe: () -> Bool = { false }

    init() { reliees = Coffre.secret("teles").flatMap { try? JSONDecoder().decode([Tele].self, from: Data($0.utf8)) } ?? [] }

    /// Appli à l'écran : on guette la télé. `voulu` : l'écran qui relie est ouvert ; sinon, rien ne part tant qu'aucune télé n'est reliée,
    /// et iOS ne demande pas l'accès au réseau local pour rien.
    func guetter(_ m: Magasin, voulu: Bool = false) {
        magasin = m
        guard voulu || !reliees.isEmpty, !m.demo else { return }
        if recherche == nil {
            let b = NWBrowser(for: .bonjour(type: Self.type, domain: nil), using: .tcp)
            b.browseResultsChangedHandler = { [weak self] l, _ in
                let a = l.compactMap { r -> Trouvee? in if case .service(let n, _, _, _) = r.endpoint { Trouvee(nom: n, endroit: r.endpoint) } else { nil } }.sorted { $0.nom < $1.nom }
                DispatchQueue.main.async { MainActor.assumeIsolated {
                    guard let self else { return }
                    let neuve = !Set(a).subtracting(self.trouvees).isEmpty
                    self.trouvees = a
                    if neuve { Task { await self.synchroniser() } }
                } }
            }
            b.stateUpdateHandler = { [weak self] s in if case .failed = s { DispatchQueue.main.async { MainActor.assumeIsolated { self?.recherche?.cancel(); self?.recherche = nil } } } }
            b.start(queue: .main); recherche = b
        }
        if cadence == nil { cadence = Task { [weak self] in while !Task.isCancelled { try? await Task.sleep(for: .seconds(300)); if Task.isCancelled { return }; await self?.synchroniser() } } }
    }
    func arreter() { recherche?.cancel(); recherche = nil; cadence?.cancel(); cadence = nil; trouvees = [] }

    // MARK: relier

    func relier(_ t: Trouvee, code: String, nom: String) async {
        etape = .travail
        let n = nom.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "iPhone"
        let r = await Self.demander(t.endroit, "GET", "/lier?code=\(code)&nom=\(n)")
        switch r.code {
        case 200:
            guard let o = try? JSONSerialization.jsonObject(with: r.corps) as? [String: Any], let k = o["cle"] as? String, k.count >= 32 else { etape = .echec("La réponse de la télé est illisible."); return }
            let a = o["id"] as? String
            // Reliée une deuxième fois : la nouvelle clé remplace l'ancienne.
            for x in reliees where a != nil && x.appareil == a { oublier(x) }
            reliees.append(Tele(nom: t.nom, cle: k, appareil: a))
            etape = .reliee(t.nom)
            await synchroniser()
        case 403: etape = .echec("Ce n'est pas le bon code.")
        case 409: etape = .echec("Le code n'est plus affiché. Sur la télé, rouvre « Relier un téléphone ».")
        default: etape = .echec("La télé ne répond pas. Vérifie que Lucarne est ouvert dessus et que l'iPhone est sur le même Wi-Fi.")
        }
    }
    /// Connectée par QR code : la clé est déjà partagée.
    func adopter(nom: String, cle: String, appareil: String) { for x in reliees where x.appareil == appareil { oublier(x) }; reliees.append(Tele(nom: nom, cle: cle, appareil: appareil)) }
    func oublier(_ t: Tele) { reliees.removeAll { $0.id == t.id }; magasin?.oublierEchange(t.id); etape = .repos }
    func oublierTout() { for t in reliees { magasin?.oublierEchange(t.id) }; reliees = []; arreter() }

    // MARK: échanger

    /// Une télé peut avoir changé de nom sur le réseau : c'est sa clé qui la fait reconnaître.
    func synchroniser() async {
        guard !encours, let m = magasin, m.connecte, !m.demo, !m.nouveauFournisseur, !reliees.isEmpty, !trouvees.isEmpty, !occupe() else { return }
        encours = true; defer { encours = false }
        await m.attendreTout()
        for t in reliees {
            for l in trouvees.sorted(by: { ($0.nom == t.nom ? 0 : 1) < ($1.nom == t.nom ? 0 : 1) }) {
                let r = await echanger(t, l.endroit, m)
                if r == .faite { attente[t.id] = nil }
                guard r != .inconnue, r != .muette else { continue }
                if r == .faite, let i = reliees.firstIndex(where: { $0.id == t.id }) { reliees[i].dernier = .now; reliees[i].nom = l.nom }
                break
            }
        }
    }
    private enum Issue { case faite, inconnue, muette, refusee }
    private func echanger(_ t: Tele, _ e: NWEndpoint, _ m: Magasin) async -> Issue {
        // La télé a pu noter quelque chose pendant la fusion : on repart alors de ce qu'elle a.
        for _ in 0..<3 {
            let r = await Self.demander(e, "GET", "/etat", ["X-Cle": t.cle])
            if r.code == 401 { return .inconnue }
            guard r.code == 200, let marque = r.marque, let v = Echange.lire(r.corps) else { return .muette }
            // Même serveur ou même nom : le même abonnement, ou un renouvellement. Sinon les numéros ne désignent plus les mêmes titres.
            guard let ici = m.marqueCompte(t.cle), let la = r.compte, zip(ici.prefix(2), la.prefix(2)).contains(where: ==) else { attente[t.id] = "Cette télé n'utilise pas le même abonnement que l'iPhone : rien n'est échangé."; return .refusee }
            // Deux personnes du même foyer : chacun ses reprises.
            guard ici.dropFirst(2).first == la.dropFirst(2).first else { attente[t.id] = "La télé est sur le profil d'une autre personne : rien n'est échangé."; return .refusee }
            let session = m.session
            _ = await m.recevoir(v, de: t.id)
            // Le compte a changé pendant la fusion : ce qui suit ne concernerait plus la même personne.
            guard m.session == session else { return .refusee }
            let retour = m.completer(v, de: t.id)
            // Rien de neuf pour elle : inutile de lui faire tout réécrire.
            if Echange.pareil(retour, v) { m.retenirEchange(t.id, retour); return .faite }
            let p = await Self.demander(e, "PUT", "/etat", ["X-Cle": t.cle, "If-Match": marque, "Content-Type": "application/json"], Echange.ecrire(retour))
            if p.code == 200 { guard m.session == session else { return .refusee }; m.retenirEchange(t.id, retour); return .faite }
            if p.code == 423 { attente[t.id] = "La télé est en pleine lecture : elle se mettra à jour ensuite."; return .refusee }
            guard p.code == 412 else { return .muette }
        }
        return .muette
    }

    // MARK: télécommande

    /// Une touche, une recherche ou une fiche à ouvrir. Rend ce qui ne va pas, ou nil.
    func commander(_ t: Tele, _ quoi: String, _ valeur: String) async -> String? {
        var o = [quoi: valeur]; if quoi == "ouvrir" { o["compte"] = magasin?.marqueCompte(t.cle)?.prefix(2).joined(separator: ".") }
        guard let d = try? JSONSerialization.data(withJSONObject: o) else { return nil }
        for l in trouvees.sorted(by: { ($0.nom == t.nom ? 0 : 1) < ($1.nom == t.nom ? 0 : 1) }) {
            let r = await Self.demander(l.endroit, "POST", "/commande", ["X-Cle": t.cle, "Content-Type": "application/json"], d)
            switch r.code { case 200: return nil; case 401: continue; case 404: return "Mets Lucarne à jour sur la télé."; case 409: return "Ouvre Lucarne sur la télé."; case 412: return "La télé n'a pas le même abonnement."; default: continue }
        }
        return "La télé ne répond pas. Lucarne doit y être ouvert, sur le même Wi-Fi."
    }

    struct Reponse: Sendable { var code = 0; var marque: String?; var compte: [String]?; var corps = Data() }
    /// Une demande HTTP à la main : l'adresse vient de Bonjour, pas d'une URL.
    nonisolated static func demander(_ e: NWEndpoint, _ methode: String, _ chemin: String, _ entetes: [String: String] = [:], _ corps: Data = Data()) async -> Reponse {
        await withCheckedContinuation { suite in
            let q = DispatchQueue(label: "io.aura.lecteur.tele"), p = NWParameters.tcp
            p.prohibitedInterfaceTypes = [.cellular]
            let c = NWConnection(to: e, using: p)
            var tout = Data(), rendu = false
            func finir() { guard !rendu else { return }; rendu = true; c.cancel(); suite.resume(returning: lire(tout)) }
            func recevoir() { c.receive(minimumIncompleteLength: 1, maximumLength: 262_144) { d, _, fini, err in if let d { tout += d }; if fini || err != nil || tout.count > 20_000_000 { finir() } else { recevoir() } } }
            c.stateUpdateHandler = { s in
                switch s {
                case .ready:
                    var t = "\(methode) \(chemin) HTTP/1.1\r\nHost: lucarne\r\nConnection: close\r\nContent-Length: \(corps.count)\r\n"
                    for (k, v) in entetes { t += "\(k): \(v)\r\n" }
                    c.send(content: Data((t + "\r\n").utf8) + corps, completion: .contentProcessed { _ in }); recevoir()
                case .failed, .cancelled: finir()
                case .waiting(let x) where x == .posix(.ECONNREFUSED): finir()
                default: break
                }
            }
            q.asyncAfter(deadline: .now() + 15) { finir() }
            c.start(queue: q)
        }
    }
    nonisolated static func lire(_ d: Data) -> Reponse {
        guard let r = d.range(of: Data("\r\n\r\n".utf8)) else { return Reponse() }
        let l = String(decoding: d[..<r.lowerBound], as: UTF8.self).components(separatedBy: "\r\n")
        var x = Reponse(code: Int((l.first ?? "").split(separator: " ").dropFirst().first ?? "") ?? 0)
        func valeur(_ n: String) -> String? { l.first { $0.lowercased().hasPrefix(n + ":") }.map { $0.dropFirst(n.count + 1).trimmingCharacters(in: .whitespaces) } }
        x.marque = valeur("etag"); x.compte = valeur("x-compte")?.split(separator: ".").map(String.init); x.corps = Data(d[r.upperBound...])
        // Coupée en route : une moitié de réponse ne vaut rien.
        if let n = valeur("content-length").flatMap({ Int($0) }), n != x.corps.count { return Reponse() }
        return x
    }
}
