import CryptoKit
import Foundation

/// Une personne du foyer : ses favoris, ses reprises, sa liste et ses menus sont à elle. Le principal a un identifiant vide.
struct Personne: Codable, Hashable, Identifiable, Sendable {
    var id: String, nom: String, couleur = 0, enfant = false
    static let principal = Personne(id: "", nom: "Moi")
    static let max = 6
    static let couleurs = 6
    var initiale: String { nom.trimmingCharacters(in: .whitespaces).first.map { String($0).uppercased() } ?? "?" }
    /// La même personne sur la télé et l'iPhone se reconnaît à son prénom : les reprises ne se mélangent pas.
    var cle: String { id.isEmpty ? "" : "~" + nom.pourIndex }
    static func neuve(_ l: [Personne], _ nom: String, _ enfant: Bool) -> Personne {
        Personne(id: String(UUID().uuidString.lowercased().filter { $0 != "-" }.prefix(6)), nom: String(nom.trimmingCharacters(in: .whitespaces).prefix(24)), couleur: (0..<6).first { c in !l.contains { $0.couleur == c } } ?? l.count % 6, enfant: enfant)
    }
}

/// Les menus que chacun affiche ou non. L'accueil et les réglages restent toujours là : sans eux, rien ne permettrait de revenir.
enum MenuLucarne: String, CaseIterable, Identifiable {
    case direct, guide, films, series, sport, twitch, recherche
    var id: String { rawValue }
    var nom: String { switch self { case .direct: "Direct"; case .guide: "Guide"; case .films: "Films"; case .series: "Séries"; case .sport: "Sport"; case .twitch: "Twitch"; case .recherche: "Recherche" } }
    var detail: String { switch self { case .direct: "Chaînes en direct et replay"; case .guide: "Programmes des prochains jours"; case .films: "Le catalogue de films"; case .series: "Le catalogue de séries"; case .sport: "Calendrier des matchs, et sa rangée d'accueil"; case .twitch: "Chaînes suivies et directs"; case .recherche: "Dans tout le catalogue" } }
    var icone: String { switch self { case .direct: "tv"; case .guide: "calendar"; case .films: "film"; case .series: "rectangle.stack"; case .sport: "sportscourt"; case .twitch: "bubble.left.and.text.bubble.right"; case .recherche: "magnifyingglass" } }
    var plein: String { switch self { case .direct: "tv.fill"; case .films: "film.fill"; case .series: "rectangle.stack.fill"; case .sport: "sportscourt.fill"; case .twitch: "bubble.left.and.text.bubble.right.fill"; default: icone } }
    /// Le numéro de son onglet ; 0 est l'accueil.
    var onglet: Int { switch self { case .direct: 1; case .films: 2; case .series: 3; case .recherche: 4; case .guide: 5; case .sport: 6; case .twitch: 7 } }
    /// Ceux qui se rangent dans l'onglet Direct quand ils ne sont pas dans la barre.
    var dansDirect: Bool { [.guide, .sport, .twitch].contains(self) }
}

/// Quatre chiffres pour les catégories adultes, les comptes et quitter un profil enfant. Gardés en empreinte salée, dans le trousseau.
enum CodeParental {
    static var actif: Bool { Coffre.secret("parental") != nil }
    private static func empreinte(_ sel: String, _ c: String) -> String {
        var d = Data(SHA256.hash(data: Data((sel + c).utf8))); for _ in 0..<20_000 { d = Data(SHA256.hash(data: d + Data(sel.utf8))) }
        return d.map { String(format: "%02x", $0) }.joined()
    }
    static func poser(_ c: String?) { rates = 0; attendre = .distantPast; guard let c else { Coffre.secret("parental", nil); return }; let s = UUID().uuidString; Coffre.secret("parental", s + ":" + empreinte(s, c)) }
    private static var rates: Int { get { UserDefaults.standard.integer(forKey: "parental.rates") } set { UserDefaults.standard.set(newValue, forKey: "parental.rates") } }
    private static var attendre: Date { get { Date(timeIntervalSince1970: UserDefaults.standard.double(forKey: "parental.attendre")) } set { UserDefaults.standard.set(max(0, newValue.timeIntervalSince1970), forKey: "parental.attendre") } }
    /// Secondes à attendre après cinq erreurs ; 0 si l'on peut essayer.
    static var attente: Int { min(300, max(0, Int(attendre.timeIntervalSinceNow.rounded(.up)))) }
    static func bon(_ c: String) -> Bool {
        guard let p = Coffre.secret("parental")?.split(separator: ":").map(String.init), p.count == 2 else { return true }
        guard attente == 0 else { return false }
        if empreinte(p[0], c) == p[1] { rates = 0; return true }
        rates += 1; if rates >= 5 { rates = 0; attendre = .now.addingTimeInterval(60) }
        return false
    }
}
