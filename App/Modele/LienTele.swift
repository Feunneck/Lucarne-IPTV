import Foundation
import Network
import Observation

/// Lucarne sur la télé : reliée une fois avec un code, elle partage ensuite reprises, favoris et épisodes vus, sans rien demander.
/// Les deux appareils se parlent directement sur le Wi-Fi. Le compte n'est jamais échangé.
@MainActor @Observable
final class LienTele {
    struct Tele: Codable, Identifiable, Hashable { var id = UUID().uuidString; var nom: String; var cle: String; var dernier: Date? }
    struct Trouvee: Identifiable, Hashable { let nom: String; let endroit: NWEndpoint; var id: String { nom } }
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
            reliees.append(Tele(nom: t.nom, cle: k))
            etape = .reliee(t.nom)
            await synchroniser()
        case 403: etape = .echec("Ce n'est pas le bon code.")
        case 409: etape = .echec("Le code n'est plus affiché. Sur la télé, rouvre « Relier un iPhone ».")
        default: etape = .echec("La télé ne répond pas. Vérifie que Lucarne est ouvert dessus et que l'iPhone est sur le même Wi-Fi.")
        }
    }
    func oublier(_ t: Tele) { reliees.removeAll { $0.id == t.id }; magasin?.oublierEchange(t.id); etape = .repos }
    func oublierTout() { for t in reliees { magasin?.oublierEchange(t.id) }; reliees = []; arreter() }

    // MARK: échanger

    /// Une télé peut avoir changé de nom sur le réseau : c'est sa clé qui la fait reconnaître.
    func synchroniser() async {
        guard !encours, let m = magasin, m.connecte, !m.demo, !reliees.isEmpty, !trouvees.isEmpty, !occupe() else { return }
        encours = true; defer { encours = false }
        await m.attendreTout()
        for t in reliees {
            for l in trouvees.sorted(by: { ($0.nom == t.nom ? 0 : 1) < ($1.nom == t.nom ? 0 : 1) }) {
                let r = await echanger(t, l.endroit, m)
                guard r != .inconnue else { continue }
                if r == .faite, let i = reliees.firstIndex(where: { $0.id == t.id }) { reliees[i].dernier = .now; reliees[i].nom = l.nom }
                break
            }
        }
    }
    private enum Issue { case faite, inconnue, ratee }
    private func echanger(_ t: Tele, _ e: NWEndpoint, _ m: Magasin) async -> Issue {
        // La télé a pu noter quelque chose pendant la fusion : on repart alors de ce qu'elle a.
        for _ in 0..<3 {
            let r = await Self.demander(e, "GET", "/etat", ["X-Cle": t.cle])
            if r.code == 401 { return .inconnue }
            guard r.code == 200, let marque = r.marque, let v = Echange.lire(r.corps) else { return .ratee }
            _ = await m.recevoir(v, de: t.id)
            let retour = m.completer(v)
            // Rien de neuf pour elle : inutile de lui faire tout réécrire.
            if retour == v { m.retenirEchange(t.id); return .faite }
            let p = await Self.demander(e, "PUT", "/etat", ["X-Cle": t.cle, "If-Match": marque, "Content-Type": "application/json"], Echange.ecrire(retour))
            if p.code == 200 { m.retenirEchange(t.id); return .faite }
            guard p.code == 412 else { return .ratee }
        }
        return .ratee
    }

    struct Reponse: Sendable { var code = 0; var marque: String?; var corps = Data() }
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
        x.marque = valeur("etag"); x.corps = Data(d[r.upperBound...])
        // Coupée en route : une moitié de réponse ne vaut rien.
        if let n = valeur("content-length").flatMap({ Int($0) }), n != x.corps.count { return Reponse() }
        return x
    }
}
