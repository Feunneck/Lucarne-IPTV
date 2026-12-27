import ActivityKit
import AppIntents
import SwiftUI

/// La télécommande de l'écran verrouillé, pendant une lecture sur la télé.
struct ActiviteTele: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var titre: String
        var detail: String
        var enPause = false
        var charge = false
        var position = 0.0
        /// nil en direct.
        var duree: Double?
        /// Instant où la position a été relevée : la barre avance ensuite toute seule.
        var releve = Date.now
        /// Reconnexion ou erreur : ce message remplace les commandes.
        var avis: String?
        /// Départ de l'épisode suivant.
        var suite: Date?
        /// Émission en cours, en direct.
        var emission: ClosedRange<Date>?
        var debut: Date { releve.addingTimeInterval(-position) }
    }
    var appareil: String
}

enum GesteTele {
    case pause, reculer, avancer, annuler
    /// Posé par l'appli, qui tient la liaison avec la télé.
    @MainActor static var agir: (@MainActor (GesteTele) async -> Void)?
    @MainActor static func faire(_ g: GesteTele) async {
        if let agir { await agir(g) }
        // Aura a été fermée : plus personne ne tient la télé, ces boutons n'ont plus de sens.
        else { for a in Activity<ActiviteTele>.activities { await a.end(nil, dismissalPolicy: .immediate) } }
    }
}
// Une commande par bouton : iOS perd parfois en route un geste passé en paramètre.
struct PauseTele: LiveActivityIntent {
    static let title: LocalizedStringResource = "Lecture ou pause sur la télé", isDiscoverable = false
    func perform() async throws -> some IntentResult { await GesteTele.faire(.pause); return .result() }
}
struct ReculerTele: LiveActivityIntent {
    static let title: LocalizedStringResource = "Reculer de 10 secondes sur la télé", isDiscoverable = false
    func perform() async throws -> some IntentResult { await GesteTele.faire(.reculer); return .result() }
}
struct AvancerTele: LiveActivityIntent {
    static let title: LocalizedStringResource = "Avancer de 10 secondes sur la télé", isDiscoverable = false
    func perform() async throws -> some IntentResult { await GesteTele.faire(.avancer); return .result() }
}
struct AnnulerTele: LiveActivityIntent {
    static let title: LocalizedStringResource = "Ne pas lancer l'épisode suivant", isDiscoverable = false
    func perform() async throws -> some IntentResult { await GesteTele.faire(.annuler); return .result() }
}

struct VueActiviteTele: View {
    let appareil: String
    let etat: ActiviteTele.ContentState
    var body: some View {
        VStack(spacing: 10) {
            HStack(spacing: 12) {
                Image(systemName: "tv.and.mediabox").font(.title3.weight(.semibold)).foregroundStyle(LinearGradient(colors: [Color(red: 0.49, green: 0.36, blue: 0.96), Color(red: 0.24, green: 0.84, blue: 0.80)], startPoint: .leading, endPoint: .trailing))
                VStack(alignment: .leading, spacing: 1) {
                    Text(etat.titre).font(.headline).lineLimit(1)
                    (etat.suite.map { Text("Épisode suivant dans ") + Text(timerInterval: .now...max(.now, $0), countsDown: true, showsHours: false) } ?? Text(etat.avis ?? (etat.charge ? "Chargement sur \(appareil)" : "\(etat.detail.isEmpty ? "" : etat.detail + " · ")Sur \(appareil)"))).font(.caption).foregroundStyle(.white.opacity(0.65)).lineLimit(1)
                }
                Spacer(minLength: 0)
                if etat.avis == nil { BoutonsTele(etat: etat) }
            }
            BarreActivite(etat: etat)
        }.foregroundStyle(.white)
    }
}
struct BoutonsTele: View {
    let etat: ActiviteTele.ContentState
    var body: some View {
        HStack(spacing: 2) {
            if etat.suite != nil { Button(intent: AnnulerTele()) { Text("Annuler").font(.subheadline.weight(.semibold)).padding(.horizontal, 14).frame(height: 38).background(.white.opacity(0.14), in: Capsule()) }.buttonStyle(.plain) } else {
            if etat.duree != nil { bouton(ReculerTele(), "gobackward.10", "Reculer de 10 secondes") }
            bouton(PauseTele(), etat.enPause ? "play.fill" : "pause.fill", etat.enPause ? "Lecture" : "Pause")
            if etat.duree != nil { bouton(AvancerTele(), "goforward.10", "Avancer de 10 secondes") }
            }
        }
    }
    private func bouton(_ g: some LiveActivityIntent, _ i: String, _ n: String) -> some View {
        Button(intent: g) { Image(systemName: i).font(.system(size: 18, weight: .semibold)).frame(width: 44, height: 44).contentShape(Rectangle()) }.buttonStyle(.plain).accessibilityLabel(n)
    }
}
/// Le temps restant, qu'iOS décompte tout seul dans l'îlot.
struct ResteTele: View {
    let etat: ActiviteTele.ContentState
    var body: some View {
        if etat.avis != nil { Image(systemName: "ellipsis").font(.caption2).foregroundStyle(Color.ilotTurquoise) }
        else if etat.enPause { Image(systemName: "pause.fill").font(.caption2).foregroundStyle(Color.ilotTurquoise) }
        else if etat.charge { Image(systemName: "ellipsis").font(.caption2).foregroundStyle(Color.ilotTurquoise) }
        else if let d = etat.duree, d > etat.position {
            // Sans largeur fixe, un compte à rebours étirerait l'îlot sur tout l'écran.
            Text(timerInterval: etat.debut...etat.debut.addingTimeInterval(d), countsDown: true, showsHours: true).font(.caption2.weight(.semibold)).monospacedDigit().foregroundStyle(Color.ilotTurquoise).multilineTextAlignment(.trailing).lineLimit(1).minimumScaleFactor(0.7).frame(width: d - etat.position >= 3600 ? 56 : 40)
        } else { Image(systemName: "dot.radiowaves.left.and.right").font(.caption2).foregroundStyle(Color.ilotTurquoise) }
    }
}
struct VueMontreTele: View {
    let appareil: String
    let etat: ActiviteTele.ContentState
    var body: some View {
        HStack(spacing: 8) {
            VStack(alignment: .leading, spacing: 0) {
                Text(etat.titre).font(.headline).lineLimit(1)
                Text(etat.avis ?? (etat.suite != nil ? "Épisode suivant…" : "Sur \(appareil)")).font(.caption).foregroundStyle(.white.opacity(0.7)).lineLimit(1)
            }
            Spacer(minLength: 0)
            if etat.avis != nil || etat.charge && etat.suite == nil { ProgressView() }
            else if etat.suite != nil { Button(intent: AnnulerTele()) { Image(systemName: "xmark").font(.title3).frame(width: 44, height: 44) }.buttonStyle(.plain).accessibilityLabel("Annuler la suite") }
            else { Button(intent: PauseTele()) { Image(systemName: etat.enPause ? "play.fill" : "pause.fill").font(.title3).frame(width: 44, height: 44) }.buttonStyle(.plain).accessibilityLabel(etat.enPause ? "Lecture" : "Pause") }
        }.foregroundStyle(.white)
    }
}
struct BarreActivite: View {
    let etat: ActiviteTele.ContentState
    var body: some View {
        if let d = etat.duree, d > 0 {
            Group {
                if etat.enPause || etat.charge { ProgressView(value: min(1, max(0, etat.position / d))) }
                else { ProgressView(timerInterval: etat.debut...etat.debut.addingTimeInterval(d), countsDown: false, label: { EmptyView() }, currentValueLabel: { EmptyView() }) }
            }.tint(Color(red: 0.24, green: 0.84, blue: 0.80))
        } else if let e = etat.emission {
            ProgressView(timerInterval: e, countsDown: false, label: { EmptyView() }, currentValueLabel: { EmptyView() }).tint(Color(red: 0.24, green: 0.84, blue: 0.80))
        }
    }
}
