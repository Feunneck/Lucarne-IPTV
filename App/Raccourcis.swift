import AppIntents
import SwiftUI

/// Ce que Siri et Raccourcis demandent à l'appli. Même chemin que les liens et les widgets : une demande arrivée trop tôt attend l'ouverture.
@MainActor enum Commande {
    static var agir: ((URL) -> Void)? { didSet { if let u = enAttente, let f = agir { enAttente = nil; f(u) } } }
    private static var enAttente: URL?
    static func envoyer(_ s: String) { guard let u = URL(string: "aura://" + s) else { return }; if let f = agir { f(u) } else { enAttente = u } }
}

/// Les chaînes que Siri connaît : un petit fichier, lisible même quand l'appli n'est pas ouverte. Que des noms et des numéros.
enum ChainesSiri {
    struct Entree: Codable, Hashable, Sendable { let id: Int; let nom: String; let proche: Bool }
    private static let fichier = URL.applicationSupportDirectory.appending(path: "chaines-siri.json")
    static func lire() -> [Entree] { (try? Data(contentsOf: fichier)).flatMap { try? JSONDecoder().decode([Entree].self, from: $0) } ?? [] }
    /// Favoris et chaînes récentes d'abord : ce sont elles que Siri propose et reconnaît le mieux.
    @MainActor static func garder(_ m: Magasin) {
        let proches = m.postesFavoris + m.postesRecents
        var vus = Set<Int>()
        let l = proches.filter { vus.insert($0.id).inserted }.map { Entree(id: $0.id, nom: $0.nom, proche: true) } + m.vitrine.tousPostes.lazy.filter { $0.francais && !vus.contains($0.id) }.prefix(1500).map { Entree(id: $0.id, nom: $0.nom, proche: false) }
        Task.detached(priority: .utility) {
            guard l != lire(), let d = try? JSONEncoder().encode(l) else { return }
            try? d.write(to: fichier, options: .atomic)
            RaccourcisLucarne.updateAppShortcutParameters()
        }
    }
    static func oublier() { try? FileManager.default.removeItem(at: fichier) }
    /// « TF1 » avant « TF1 Séries Films », et sans se soucier des accents ni des espaces.
    static func chercher(_ t: String, _ l: [Entree]) -> [Entree] {
        let q = t.pourIndex, colle = q.replacingOccurrences(of: " ", with: "")
        guard !q.isEmpty else { return [] }
        func note(_ e: Entree) -> Int? {
            let n = e.nom.pourIndex, c = n.replacingOccurrences(of: " ", with: "")
            return c == colle ? 0 : c.hasPrefix(colle) ? 1 : n.contains(q) || c.contains(colle) ? 2 : nil
        }
        return l.enumerated().compactMap { i, e in note(e).map { ($0, i, e) } }.sorted { ($0.0, $0.1) < ($1.0, $1.1) }.prefix(12).map(\.2)
    }
}

struct ChaineSiri: AppEntity {
    static let typeDisplayRepresentation = TypeDisplayRepresentation(name: "Chaîne")
    static let defaultQuery = RechercheChaine()
    let id: Int
    let nom: String
    var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(nom)") }
}
struct RechercheChaine: EntityStringQuery {
    func entities(for ids: [Int]) async throws -> [ChaineSiri] { let l = ChainesSiri.lire(); return ids.compactMap { i in l.first { $0.id == i }.map { ChaineSiri(id: $0.id, nom: $0.nom) } } }
    func entities(matching t: String) async throws -> [ChaineSiri] { ChainesSiri.chercher(t, ChainesSiri.lire()).map { ChaineSiri(id: $0.id, nom: $0.nom) } }
    func suggestedEntities() async throws -> [ChaineSiri] { ChainesSiri.lire().prefix(40).map { ChaineSiri(id: $0.id, nom: $0.nom) } }
}

struct RegarderChaine: AppIntent {
    static let title: LocalizedStringResource = "Regarder une chaîne"
    static let description = IntentDescription("Ouvre Lucarne sur la chaîne de ton choix.")
    static let openAppWhenRun = true
    @Parameter(title: "Chaîne", requestValueDialog: "Quelle chaîne ?") var chaine: ChaineSiri
    static var parameterSummary: some ParameterSummary { Summary("Regarder \(\.$chaine)") }
    @MainActor func perform() async throws -> some IntentResult { Commande.envoyer("chaine/\(chaine.id)"); return .result() }
}
struct RegarderChaineTele: AppIntent {
    static let title: LocalizedStringResource = "Mettre une chaîne sur la télé"
    static let description = IntentDescription("Envoie la chaîne sur ton Chromecast.")
    static let openAppWhenRun = true
    @Parameter(title: "Chaîne", requestValueDialog: "Quelle chaîne ?") var chaine: ChaineSiri
    static var parameterSummary: some ParameterSummary { Summary("Mettre \(\.$chaine) sur la télé") }
    @MainActor func perform() async throws -> some IntentResult { Commande.envoyer("chaine/\(chaine.id)?tele"); return .result() }
}
struct ReprendreLecture: AppIntent {
    static let title: LocalizedStringResource = "Reprendre ma lecture"
    static let description = IntentDescription("Relance le dernier film ou la dernière série, là où tu t'es arrêté.")
    static let openAppWhenRun = true
    @MainActor func perform() async throws -> some IntentResult { Commande.envoyer("reprendre/derniere"); return .result() }
}
struct ReprendreLectureTele: AppIntent {
    static let title: LocalizedStringResource = "Reprendre ma lecture sur la télé"
    static let description = IntentDescription("Relance sur ton Chromecast le dernier film ou la dernière série.")
    static let openAppWhenRun = true
    @MainActor func perform() async throws -> some IntentResult { Commande.envoyer("reprendre/derniere?tele"); return .result() }
}

struct RaccourcisLucarne: AppShortcutsProvider {
    static let shortcutTileColor: ShortcutTileColor = .teal
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: RegarderChaineTele(), phrases: ["Mets \(\.$chaine) sur la télé avec \(.applicationName)", "Mets une chaîne sur la télé avec \(.applicationName)"], shortTitle: "Chaîne sur la télé", systemImageName: "tv")
        AppShortcut(intent: RegarderChaine(), phrases: ["Mets \(\.$chaine) sur \(.applicationName)", "Mets \(\.$chaine) avec \(.applicationName)", "Regarder \(\.$chaine) sur \(.applicationName)", "Mets une chaîne sur \(.applicationName)"], shortTitle: "Regarder une chaîne", systemImageName: "play.tv")
        AppShortcut(intent: ReprendreLectureTele(), phrases: ["Reprends ma série sur la télé avec \(.applicationName)", "Reprends mon film sur la télé avec \(.applicationName)"], shortTitle: "Reprendre sur la télé", systemImageName: "tv.badge.wifi")
        AppShortcut(intent: ReprendreLecture(), phrases: ["Reprends ma série sur \(.applicationName)", "Reprends ma série avec \(.applicationName)", "Reprends mon film sur \(.applicationName)", "Reprends \(.applicationName)"], shortTitle: "Reprendre", systemImageName: "play.circle")
    }
}

struct SiriView: View {
    var body: some View {
        List {
            Section {
                ForEach(["Mets France 2 sur Lucarne", "Mets TF1 sur la télé avec Lucarne", "Reprends ma série sur Lucarne", "Reprends ma série sur la télé avec Lucarne"], id: \.self) { Text("« Dis Siri, \($0.prefix(1).lowercased() + $0.dropFirst()) »") }
            } header: { Text("À dire à Siri") } footer: { Text("Il faut toujours dire « Lucarne » dans la phrase : c'est ainsi que Siri sait à qui s'adresser. Tes favoris et tes chaînes récentes sont les mieux reconnus. Pour la télé, l'iPhone doit être sur le même Wi-Fi.") }.listRowBackground(Color.carte)
            Section {
                ShortcutsLink().shortcutsLinkStyle(.darkOutline).frame(maxWidth: .infinity)
            } footer: { Text("Dans Raccourcis, ces actions peuvent aussi aller sur le bouton Action, sur l'écran d'accueil ou dans une automatisation.") }.listRowBackground(Color.clear)
        }.scrollContentBackground(.hidden).barrePleine("Siri et Raccourcis")
    }
}
