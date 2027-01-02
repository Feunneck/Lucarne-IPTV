import Foundation
import Observation

/// Prévient quand une nouvelle version est sur la page GitHub du projet. Une demande par jour, sans rien envoyer sur l'utilisateur.
/// iOS ne laisse pas une appli se remplacer elle-même : l'installation passe par AltStore ou l'appli équivalente.
@MainActor @Observable
final class MiseAJour {
    static let page = URL(string: "https://github.com/Feunneck/Lucarne-IPTV#installation")!
    private static let adresse = URL(string: "https://github.com/Feunneck/Lucarne-IPTV/raw/resultats/version.json")!
    private(set) var neuve: String?
    var active: Bool { didSet { reglages.set(active, forKey: "maj.active"); if !active { neuve = nil } } }
    @ObservationIgnored private let reglages: UserDefaults
    @ObservationIgnored private let ici: String

    init(reglages: UserDefaults = .standard, ici: String = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "") {
        self.reglages = reglages; self.ici = ici
        active = reglages.object(forKey: "maj.active") as? Bool ?? true
        if active, let n = reglages.string(forKey: "maj.nom"), Self.plusRecente(n, que: ici) { neuve = n }
    }
    /// Rend le nom de la version si elle n'a pas encore été annoncée.
    func chercher() async -> String? {
        guard active, Date.now.timeIntervalSince1970 - reglages.double(forKey: "maj.vu") > 20 * 3600 else { return nil }
        var r = URLRequest(url: Self.adresse); r.timeoutInterval = 10; r.cachePolicy = .reloadIgnoringLocalCacheData
        guard let (d, h) = try? await URLSession(configuration: .ephemeral).data(for: r), (h as? HTTPURLResponse)?.statusCode == 200, let n = Self.nom(d) else { return nil }
        reglages.set(Date.now.timeIntervalSince1970, forKey: "maj.vu"); reglages.set(n, forKey: "maj.nom")
        guard Self.plusRecente(n, que: ici) else { neuve = nil; return nil }
        neuve = n
        guard reglages.string(forKey: "maj.annonce") != n else { return nil }
        reglages.set(n, forKey: "maj.annonce"); return n
    }
    nonisolated static func nom(_ d: Data) -> String? {
        guard let n = (try? JSONSerialization.jsonObject(with: d) as? [String: Any])?["nom"] as? String, n.count < 12, n.first?.isNumber == true else { return nil }
        return n
    }
    /// « 2.10 » vient après « 2.9 ».
    nonisolated static func plusRecente(_ a: String, que b: String) -> Bool { a.compare(b, options: .numeric) == .orderedDescending }
}
