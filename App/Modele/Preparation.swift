import Foundation

/// Garde d'avance les prochains épisodes des séries en cours, et efface ceux qui ont été vus.
@MainActor
final class Preparation {
    private var encours = false, encore = false
    private static let series = 5, jours = 21.0

    /// Les épisodes à garder d'avance après le dernier touché. Les bonus ne se préparent pas.
    nonisolated static func suite(_ l: [Episode], apres vu: Episode, nombre: Int) -> [Episode] {
        guard nombre > 0, vu.saison > 0 else { return [] }
        return Array(l.filter { $0.saison > 0 && ($0.saison, $0.numero) > (vu.saison, vu.numero) }.sorted { ($0.saison, $0.numero) < ($1.saison, $1.numero) }.prefix(nombre))
    }
    func passer(_ m: Magasin, _ t: Telechargements, occupe: @escaping (String) -> Bool) async {
        guard !encours else { encore = true; return }
        encours = true; defer { encours = false }
        repeat {
            encore = false
            await m.attendreTout()
            guard m.connecte, !m.demo else { return }
            var voulus = Set<String>(), complet = true
            let session = m.session
            for (s, r) in t.avance > 0 ? m.seriesEnCours(depuis: Self.jours, nombre: Self.series) : [] {
                guard let vu = r.episode else { continue }
                // Hors ligne ou serveur occupé : on ne sait pas, donc on n'efface rien pour cette raison.
                guard let l = await m.episodes(s) else { complet = false; if m.session != session { return }; continue }
                guard m.session == session else { return }
                for e in Self.suite(l, apres: vu, nombre: t.avance) {
                    let k = s.cleEpisode(e.saison, e.numero)
                    voulus.insert(k)
                    guard t.trouver(k) == nil, !t.refus.contains(k), !t.rateRecemment(k), m.reprises[k]?.terminee != true, t.placePourPreparer else { continue }
                    t.ajouter(m.media(s, e, l), prepare: true)
                }
            }
            if !complet { voulus.formUnion(t.liste.filter(\.prepare).map(\.id)) }
            t.menage(voulus: voulus, vu: { m.reprises[$0]?.terminee == true }, occupe: occupe)
        } while encore
    }
}
