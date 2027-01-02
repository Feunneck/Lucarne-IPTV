import CryptoKit
import Foundation
import Observation
import UIKit

/// « Connecter un autre appareil » : l'autre Lucarne affiche un QR code avec son adresse et une clé neuve. L'iPhone le lit, demande
/// confirmation, puis envoie le compte, les clés et les favoris, chiffrés avec cette clé (AES-GCM). La clé ne passe jamais par le réseau.
enum Jumelage {
    private static let sceau = Data("lucarne-1".utf8)
    /// L'appareil qui attend. Son adresse est forcément celle d'un réseau local : un QR code trafiqué n'enverra rien sur Internet.
    struct Cible: Hashable, Identifiable, Sendable {
        let adresse: URL, cle: Data
        var id: URL { adresse }
        init?(_ texte: String) {
            guard let c = URLComponents(string: texte.trimmingCharacters(in: .whitespacesAndNewlines)) else { return nil }
            if c.scheme == "aura", c.host == "copier" { self.init(c.queryItems?.first { $0.name == "a" }?.value, c.queryItems?.first { $0.name == "k" }?.value); return }
            guard c.scheme == "http", let k = c.fragment else { return nil }
            var d = c; d.fragment = nil; self.init(d.string, k)
        }
        private init?(_ a: String?, _ k: String?) {
            guard let a, let k, let u = URL(string: a), u.scheme == "http", u.port != nil, let h = u.host(), Self.locale(h), u.query() == nil, a.count < 200, let c = Jumelage.cle(k) else { return nil }
            adresse = u; cle = c
        }
        static func locale(_ h: String) -> Bool {
            let n = h.split(separator: ".", omittingEmptySubsequences: false).map { UInt8($0) }
            guard n.count == 4, let a = n[0], let b = n[1], n[2] != nil, n[3] != nil else { return false }
            return a == 10 || a == 192 && b == 168 || a == 172 && (16...31).contains(b)
        }
    }
    static func cle(_ t: String) -> Data? {
        var s = t.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/"); while s.count % 4 != 0 { s += "=" }
        return Data(base64Encoded: s).flatMap { $0.count == 32 ? $0 : nil }
    }
    static func texte(_ k: Data) -> String { k.base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "") }
    static func fermer(_ d: Data, _ k: Data) -> Data? { try? AES.GCM.seal(d, using: SymmetricKey(data: k), authenticating: sceau).combined }
    static func ouvrir(_ d: Data, _ k: Data) -> Data? { (try? AES.GCM.SealedBox(combined: d)).flatMap { try? AES.GCM.open($0, using: SymmetricKey(data: k), authenticating: sceau) } }

    struct Message { var comptes: [Compte] = [], cles: [String: String] = [:], valeurs: Echange.Valeurs = [:], google: Google.Acces?
        /// Le prénom et la couleur du profil, pour un appareil neuf.
        var moi: Personne?
        /// Le compte auquel les favoris et les reprises appartiennent ; chez un autre fournisseur, les numéros désignent d'autres titres.
        var marque: String? }
    static func objet(_ c: Compte) -> [String: Any] { c.estListe ? ["nom": "", "liste": c.adresseListe, "guide": c.adresseGuide] : ["nom": "", "serveur": c.serveur.absoluteString, "utilisateur": c.utilisateur, "motDePasse": c.motDePasse] }
    static func compte(_ o: [String: Any]) -> Compte? {
        if let l = o["liste"] as? String, !l.isEmpty { return Compte(liste: l, guide: o["guide"] as? String ?? "") }
        guard let s = o["serveur"] as? String, let u = o["utilisateur"] as? String, let p = o["motDePasse"] as? String, !u.isEmpty, !p.isEmpty else { return nil }
        return Compte(saisie: s, utilisateur: u, motDePasse: p)
    }
    static func ecrire(_ m: Message, lien: (cle: String, nom: String)? = nil) -> Data {
        var o: [String: Any] = ["version": 1, "comptes": m.comptes.map(objet), "cles": m.cles]
        if !m.valeurs.isEmpty { o["valeurs"] = try? JSONSerialization.jsonObject(with: Echange.ecrire(m.valeurs)) }
        if let x = m.marque { o["marque"] = x }
        if let g = m.google { o["google"] = g.objet }
        if let p = m.moi { o["moi"] = ["nom": p.nom, "couleur": p.couleur] as [String: Any] }
        if let lien { o["lien"] = ["cle": lien.cle, "nom": lien.nom] }
        return (try? JSONSerialization.data(withJSONObject: o)) ?? Data()
    }
    static func moi(_ o: Any?) -> Personne? { guard let o = o as? [String: Any], let n = (o["nom"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines), !n.isEmpty else { return nil }; return Personne(id: "", nom: String(n.prefix(24)), couleur: min(Personne.couleurs - 1, max(0, o["couleur"] as? Int ?? 0))) }
    static func lire(_ d: Data) -> Message? {
        guard let o = try? JSONSerialization.jsonObject(with: d) as? [String: Any], o["version"] as? Int == 1 else { return nil }
        var m = Message(comptes: (o["comptes"] as? [[String: Any]] ?? []).prefix(20).compactMap(compte), cles: (o["cles"] as? [String: String] ?? [:]).filter { !$0.value.isEmpty })
        if let v = o["valeurs"], let x = try? JSONSerialization.data(withJSONObject: v) { m.valeurs = Echange.lire(x) ?? [:] }
        m.marque = o["marque"] as? String; m.moi = moi(o["moi"])
        m.google = (o["google"] as? [String: Any]).flatMap { Google.Acces($0) }
        return m.comptes.isEmpty && m.cles.isEmpty && m.valeurs.isEmpty ? nil : m
    }

    // MARK: l'iPhone envoie

    struct Appareil: Sendable { let nom: String, genre: String }
    private static let session: URLSession = { let c = URLSessionConfiguration.ephemeral; c.timeoutIntervalForRequest = 60; c.waitsForConnectivity = false; c.allowsCellularAccess = false; return URLSession(configuration: c) }()
    static func qui(_ c: Cible) async -> Appareil? {
        var r = URLRequest(url: c.adresse.appending(path: "qui")); r.timeoutInterval = 8
        // La première fois, iOS demande l'accès au réseau local : la réponse de l'utilisateur prend un moment.
        for i in 0..<4 {
            if i > 0 { try? await Task.sleep(for: .seconds(1.5)) }
            if Task.isCancelled { return nil }
            if let (d, h) = try? await session.data(for: r), (h as? HTTPURLResponse)?.statusCode == 200, let o = try? JSONSerialization.jsonObject(with: d) as? [String: Any], o["lucarne"] != nil {
                return Appareil(nom: String((o["nom"] as? String ?? "Lucarne").prefix(40)), genre: o["genre"] as? String ?? "")
            }
        }
        return nil
    }
    enum Issue: Equatable { case faite(id: String?), ratee(String) }
    static func envoyer(_ d: Data, a c: Cible) async -> Issue {
        guard let corps = fermer(d, c.cle) else { return .ratee("L'envoi n'a pas pu être préparé.") }
        var r = URLRequest(url: c.adresse.appending(path: "lucarne")); r.httpMethod = "POST"; r.httpBody = corps; r.setValue("application/octet-stream", forHTTPHeaderField: "Content-Type")
        guard let (x, h) = try? await session.data(for: r) else { return .ratee("L'autre appareil ne répond plus. Laisse son QR code affiché, sur le même Wi-Fi que l'iPhone.") }
        guard (h as? HTTPURLResponse)?.statusCode == 200, let o = try? JSONSerialization.jsonObject(with: x) as? [String: Any] else { return .ratee("Ce QR code n'est plus valable. Affiche-en un nouveau sur l'autre appareil.") }
        if let e = o["erreur"] as? String { return .ratee(e) }
        return .faite(id: o["id"] as? String)
    }
}

/// Cet appareil attend : il affiche le QR code, et reçoit ce que l'autre iPhone envoie.
@MainActor @Observable
final class ReceptionJumelage {
    private(set) var code: String?
    private(set) var erreur: String?
    private(set) var travail = false
    @ObservationIgnored private var serveur: ServeurLocal?

    func ouvrir(_ m: Magasin, _ google: SynchroGoogle, fini: @escaping @MainActor () -> Void) async {
        guard serveur == nil else { return }
        let cle = Data((0..<32).map { _ in UInt8.random(in: .min ... .max) }), jeton = String((0..<8).map { _ in "abcdefghjkmnpqrstuvwxyz23456789".randomElement()! })
        let qui = (try? JSONSerialization.data(withJSONObject: ["lucarne": 1, "nom": UIDevice.current.name, "genre": UIDevice.current.userInterfaceIdiom == .pad ? "tablette" : "telephone"] as [String: Any])) ?? Data()
        let s = ServeurLocal(ouvert: true, corps: { [weak self, weak m, weak google] ligne, d in
            guard ligne.hasPrefix("POST /\(jeton)/lucarne "), let x = Jumelage.ouvrir(d, cle).flatMap(Jumelage.lire) else { return .init(code: 403, type: "application/json", corps: Data("{}".utf8)) }
            let e = await self?.poser(x, m) ?? "Lucarne a été fermé."
            if e.isEmpty { if let g = x.google { await google?.adopter(g) }; Task { @MainActor in try? await Task.sleep(for: .seconds(0.6)); fini() } }
            return .init(code: 200, type: "application/json", corps: (try? JSONSerialization.data(withJSONObject: e.isEmpty ? [:] : ["erreur": e])) ?? Data("{}".utf8))
        }) { ligne in
            if ligne.hasPrefix("GET /\(jeton)/qui ") { return .init(type: "application/json", corps: qui) }
            guard ligne.hasPrefix("GET /\(jeton)") else { return .init(code: 404) }
            return .init(type: "text/html; charset=utf-8", corps: Data(Self.page.utf8))
        }
        serveur = s
        guard let p = await s.demarrer(), let a = Relais.adresseWifi() else { erreur = "Connecte cet appareil au Wi-Fi, et autorise « Réseau local » pour Lucarne dans ses réglages."; fermer(); return }
        code = "http://\(a):\(p)/\(jeton)#\(Jumelage.texte(cle))"
    }
    func fermer() { serveur?.arreter(); serveur = nil; code = nil }
    private func poser(_ x: Jumelage.Message, _ m: Magasin?) async -> String? {
        guard let m, !travail else { return "Une autre connexion est en cours." }
        travail = true; defer { travail = false }
        do { try await m.adopter(x); return "" } catch { return error.localizedDescription }
    }
    /// Lu avec l'appareil photo : la page propose d'ouvrir Lucarne.
    nonisolated private static let page = "<!doctype html><html lang=fr><meta charset=utf-8><meta name=viewport content=\"width=device-width,initial-scale=1\"><title>Lucarne</title><style>body{margin:0;background:#0f1a17;color:#f3efe6;font:17px/1.45 system-ui,sans-serif}main{max-width:460px;margin:auto;padding:36px 22px}h1{font-size:27px;margin:0 0 10px}p{color:#9daaa3}a{display:block;margin-top:26px;padding:16px;text-align:center;font-weight:600;border-radius:14px;background:#f8d987;color:#0f1a17;text-decoration:none}</style><main><h1>Connecter cet appareil</h1><p>Ouvre Lucarne sur l'iPhone où tu es déjà connecté.</p><a id=l>Ouvrir dans Lucarne</a></main><script>l.href='aura://copier?a='+encodeURIComponent(location.href.split('#')[0])+'&k='+location.hash.slice(1)</script></html>"
}
