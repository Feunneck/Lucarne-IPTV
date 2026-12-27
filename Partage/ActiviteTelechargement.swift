import ActivityKit
import AppIntents
import SwiftUI

/// Un téléchargement suivi dans l'îlot et sur l'écran verrouillé.
struct ActiviteTelechargement: ActivityAttributes {
    enum Etape: String, Codable, Hashable { case encours, pause, attente, fini, erreur }
    struct ContentState: Codable, Hashable {
        var titre: String
        var detail = ""
        var etape = Etape.encours
        /// De 0 à 1.
        var avancement = 0.0
        var octets: Int64 = 0
        var total: Int64 = 0
        /// Octets par seconde, quand elle est connue.
        var vitesse: Double?
        /// Titres qui suivent dans la file.
        var suite = 0
        var motif: String?

        /// Sans nouvelles depuis dix minutes : on ne montre pas une vitesse qui n'est plus vraie.
        func vue(ancien: Bool) -> Self { guard ancien, etape == .encours else { return self }; var x = self; x.etape = .attente; x.motif = "Ouvre Aura pour voir où il en est"; return x }
        /// Instant du relevé et vitesse : iOS fait avancer l'anneau, la barre et le compte à rebours sans nous.
        var releve = Date.now
        var course: ClosedRange<Date>? {
            guard etape == .encours, let v = vitesse, v > 20_000, total > octets else { return nil }
            return releve.addingTimeInterval(-Double(octets) / v)...releve.addingTimeInterval(Double(total - octets) / v)
        }
        var pourcent: String { "\(Int((avancement * 100).rounded(.down))) %" }
        private static func taille(_ n: Int64) -> String { ByteCountFormatter.string(fromByteCount: n, countStyle: .file) }
        var reste: String? {
            guard let v = vitesse, v > 20_000, total > octets else { return nil }
            let s = Double(total - octets) / v
            return s < 60 ? "moins d'une minute" : s < 5400 ? "\(Int((s / 60).rounded())) min" : "\(Int(s / 3600)) h \(String(format: "%02d", Int(s / 60) % 60))"
        }
        /// Ce qui se lit sous la barre.
        var resume: String {
            switch etape {
            case .fini: return "Prêt à regarder, même sans internet"
            case .erreur: return motif ?? "Téléchargement interrompu"
            case .attente: return motif ?? "En attente"
            case .pause: return "En pause · \(Self.taille(octets))" + (total > 0 ? " sur \(Self.taille(total))" : "")
            case .encours:
                if let v = vitesse, total > 0 { return "\(Self.taille(total)) à \(Self.taille(Int64(v)))/s" }
                return total > 0 ? "\(Self.taille(octets)) sur \(Self.taille(total))" : "Connexion au serveur…"
            }
        }
    }
}

struct CommandeTelechargement: LiveActivityIntent {
    static let title: LocalizedStringResource = "Pause ou reprise du téléchargement"
    static let isDiscoverable = false
    /// Posé par l'appli, qui tient la file.
    @MainActor static var agir: (@MainActor () async -> Void)?
    init() {}
    @MainActor func perform() async throws -> some IntentResult { await Self.agir?(); return .result() }
}

extension Color {
    static let ilotViolet = Color(red: 0.49, green: 0.36, blue: 0.96), ilotTurquoise = Color(red: 0.24, green: 0.84, blue: 0.80)
}
extension LinearGradient { static let ilot = LinearGradient(colors: [.ilotViolet, .ilotTurquoise], startPoint: .leading, endPoint: .trailing) }

/// L'anneau d'Aura qui se remplit.
struct AnneauTelechargement: View {
    let etat: ActiviteTelechargement.ContentState
    var taille = 20.0
    private var symbole: String { switch etat.etape { case .encours: "arrow.down"; case .pause: "pause.fill"; case .attente: "hourglass"; case .fini: "checkmark"; case .erreur: "exclamationmark" } }
    var body: some View {
        ZStack {
            if let c = etat.course { ProgressView(timerInterval: c, countsDown: false, label: { EmptyView() }, currentValueLabel: { EmptyView() }).progressViewStyle(.circular).tint(.ilotTurquoise).frame(width: taille, height: taille) } else {
            Circle().stroke(.white.opacity(0.2), lineWidth: taille * 0.13)
            Circle().trim(from: 0, to: etat.etape == .fini ? 1 : max(0.02, min(1, etat.avancement)))
                .stroke(etat.etape == .erreur ? AnyShapeStyle(Color.orange) : AnyShapeStyle(LinearGradient.ilot), style: .init(lineWidth: taille * 0.13, lineCap: .round)).rotationEffect(.degrees(-90))
            }
            Image(systemName: symbole).font(.system(size: taille * 0.42, weight: .bold)).foregroundStyle(.white)
        }.frame(width: taille, height: taille).padding(taille * 0.07)
        .accessibilityElement(children: .ignore).accessibilityLabel("Téléchargement").accessibilityValue(etat.pourcent)
    }
}
struct VueActiviteTelechargement: View {
    let etat: ActiviteTelechargement.ContentState
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 12) {
                AnneauTelechargement(etat: etat, taille: 38)
                VStack(alignment: .leading, spacing: 1) {
                    Text(etat.titre).font(.headline).lineLimit(1)
                    Text([etat.detail, etat.suite > 0 ? "\(etat.suite) à suivre" : ""].filter { !$0.isEmpty }.joined(separator: " · ")).font(.caption).foregroundStyle(.white.opacity(0.65)).lineLimit(1)
                }
                Spacer(minLength: 0)
                if etat.etape != .fini, etat.etape != .erreur, etat.etape != .attente {
                    ResteTelechargement(etat: etat, police: .title3.weight(.bold), large: 78)
                    Button(intent: CommandeTelechargement()) { Image(systemName: etat.etape == .pause ? "play.fill" : "pause.fill").font(.system(size: 17, weight: .semibold)).frame(width: 40, height: 40).background(.white.opacity(0.12), in: Circle()) }
                        .buttonStyle(.plain).accessibilityLabel(etat.etape == .pause ? "Reprendre" : "Pause")
                }
            }
            if etat.etape != .fini, etat.etape != .erreur {
                if let c = etat.course { ProgressView(timerInterval: c, countsDown: false, label: { EmptyView() }, currentValueLabel: { EmptyView() }).tint(.ilotTurquoise).accessibilityHidden(true) }
                else { GeometryReader { g in Capsule().fill(.white.opacity(0.15)).overlay(alignment: .leading) { Capsule().fill(LinearGradient.ilot).frame(width: max(5, g.size.width * min(1, etat.avancement))) } }.frame(height: 5).accessibilityHidden(true) }
            }
            Text(etat.resume).font(.caption).foregroundStyle(etat.etape == .erreur ? .orange : .white.opacity(0.75)).monospacedDigit().lineLimit(1)
        }.foregroundStyle(.white)
    }
}
/// Le temps restant décompté par iOS ; à défaut de vitesse connue, le pourcentage.
struct ResteTelechargement: View {
    let etat: ActiviteTelechargement.ContentState
    var police = Font.caption2.weight(.semibold)
    var large = 40.0
    var body: some View {
        if let c = etat.course { Text(timerInterval: c, countsDown: true, showsHours: true).font(police).monospacedDigit().multilineTextAlignment(.trailing).frame(width: c.upperBound.timeIntervalSince(etat.releve) >= 3600 ? large * 1.3 : large, alignment: .trailing).lineLimit(1).minimumScaleFactor(0.7) }
        else { Text(etat.etape == .fini ? "Prêt" : etat.etape == .erreur ? "!" : etat.pourcent).font(police).monospacedDigit() }
    }
}
/// Sur l'Apple Watch, l'essentiel tient en deux lignes.
struct VueMontreTelechargement: View {
    let etat: ActiviteTelechargement.ContentState
    var body: some View {
        HStack(spacing: 8) {
            AnneauTelechargement(etat: etat, taille: 30)
            VStack(alignment: .leading, spacing: 0) {
                Text(etat.titre).font(.headline).lineLimit(1)
                Text(etat.etape == .encours ? etat.pourcent : etat.resume).font(.caption).foregroundStyle(.white.opacity(0.7)).lineLimit(1)
            }
            Spacer(minLength: 0)
        }.foregroundStyle(.white)
    }
}
