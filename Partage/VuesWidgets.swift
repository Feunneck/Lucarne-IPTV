import SwiftUI
import UIKit
import WidgetKit

/// Les widgets tels qu'ils s'affichent, partagés avec la page « Widgets » de l'appli.
enum TailleWidget { case petit, moyen, grand, ligne }

struct FondWidget: View { var body: some View { Color.carte } }

struct ImageWidget: View {
    let nom: String?
    let titre: String
    let graine: Int
    var ajustee = false
    var body: some View {
        if let nom, let u = ContenuWidgets.dossier?.appending(path: nom), let i = UIImage(contentsOfFile: u.path) {
            if ajustee { Image(uiImage: i).resizable().widgetAccentedRenderingMode(.fullColor).scaledToFit() }
            else { Color.clear.overlay { Image(uiImage: i).resizable().widgetAccentedRenderingMode(.fullColor).scaledToFill() }.clipped() }
        } else {
            Color.paysage(graine).1
                .overlay(alignment: .bottomLeading) { Text(titre).font(.system(size: 12, weight: .bold)).foregroundStyle(.craie).lineLimit(3).minimumScaleFactor(0.7).padding(7) }
        }
    }
}
private struct Jauge: View {
    let valeur: Double
    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .leading) { Capsule().fill(.white.opacity(0.22)); Capsule().fill(Color.paille).frame(width: max(4, g.size.width * min(1, valeur))) }
        }.frame(height: 4)
    }
}
private struct Titre: View {
    /// Teinté ou transparent, iOS aplatit les couleurs : le dessin deviendrait une tache.
    @Environment(\.widgetRenderingMode) private var rendu
    let texte: String
    let icone: String
    var body: some View {
        HStack(spacing: 6) { Image(systemName: icone).font(.system(size: 11, weight: .bold)).foregroundStyle(Color.paille); Text(texte).font(.titre(14.5)); Spacer(minLength: 0); if rendu == .fullColor { Sigle(taille: 26).padding(.vertical, -5) } }.foregroundStyle(.craie)
    }
}
private struct Rien: View {
    var ligne = false
    @Environment(\.widgetRenderingMode) private var rendu
    let texte: String
    var body: some View {
        VStack(spacing: 6) { if !ligne, rendu == .fullColor { Sigle(taille: 44, lumiere: 0) }; Text(texte).font(.caption).multilineTextAlignment(.center).foregroundStyle(.craie.opacity(0.7)) }.frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}
private func lien(_ s: String) -> URL { URL(string: s) ?? URL(string: "aura://accueil")! }

struct VueNouveautes: View {
    let titre: String
    let cartes: [ContenuWidgets.Carte]
    let taille: TailleWidget
    /// Petit widget : l'affiche du moment, qui change au fil de la journée.
    var rang = 0
    var body: some View {
        if cartes.isEmpty { Rien(texte: "Ouvre Lucarne pour remplir ce widget.").padding(12) }
        else if taille == .petit {
            let c = cartes[rang % cartes.count]
            ImageWidget(nom: c.image, titre: "", graine: c.graine)
                .overlay { LinearGradient(colors: [.clear, .black.opacity(0.85)], startPoint: .center, endPoint: .bottom) }
                .overlay(alignment: .bottomLeading) {
                    VStack(alignment: .leading, spacing: 1) { Text("NOUVEAU").font(.system(size: 9, weight: .heavy)).foregroundStyle(Color.paille); Text(c.titre).font(.titre(14.5)).foregroundStyle(.craie).lineLimit(2) }.padding(13)
                }
                .widgetURL(lien(c.lien))
        } else {
            VStack(alignment: .leading, spacing: 8) {
                Titre(texte: titre, icone: "sparkles")
                let n = taille == .grand ? 2 : 1
                ForEach(0..<n, id: \.self) { r in
                    HStack(spacing: 8) {
                        ForEach(0..<4, id: \.self) { i in
                            let k = r * 4 + i
                            if k < cartes.count {
                                let c = cartes[k]
                                Link(destination: lien(c.lien)) {
                                    ImageWidget(nom: c.image, titre: c.titre, graine: c.graine).frame(maxWidth: .infinity, maxHeight: .infinity).clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))
                                }.accessibilityLabel(c.titre)
                            } else { Color.clear.frame(maxWidth: .infinity) }
                        }
                    }
                }
            }.padding(13)
        }
    }
}

struct VueReprendre: View {
    let cartes: [ContenuWidgets.Carte]
    let taille: TailleWidget
    var body: some View {
        if cartes.isEmpty { Rien(ligne: taille == .ligne, texte: taille == .ligne ? "Rien à reprendre" : "Ce que tu commences dans Lucarne apparaîtra ici.").padding(taille == .ligne ? 0 : 12) }
        else {
            switch taille {
            case .ligne:
                let c = cartes[0]
                VStack(alignment: .leading, spacing: 3) {
                    Label("Reprendre", systemImage: "play.fill").font(.caption2.weight(.semibold)).opacity(0.7)
                    Text(c.titre).font(.headline).lineLimit(1)
                    if c.avancement > 0 { Gauge(value: min(1, c.avancement)) { Text(c.detail) }.gaugeStyle(.accessoryLinearCapacity).labelsHidden() } else { Text(c.detail).font(.caption).lineLimit(1) }
                }.frame(maxWidth: .infinity, alignment: .leading).widgetURL(lien(c.lien))
            case .petit:
                let c = cartes[0]
                ImageWidget(nom: c.image, titre: "", graine: c.graine)
                    .overlay { LinearGradient(colors: [.clear, .black.opacity(0.88)], startPoint: .top, endPoint: .bottom) }
                    .overlay(alignment: .topTrailing) { Image(systemName: "play.circle.fill").font(.title2).foregroundStyle(.craie).padding(11) }
                    .overlay(alignment: .bottomLeading) {
                        VStack(alignment: .leading, spacing: 4) { Text(c.titre).font(.titre(14.5)).lineLimit(2); Text(c.detail).font(.caption2).opacity(0.75).lineLimit(1); if c.avancement > 0 { Jauge(valeur: c.avancement) } }.foregroundStyle(.craie).padding(13)
                    }
                    .widgetURL(lien(c.lien))
            default:
                VStack(alignment: .leading, spacing: 8) {
                    Titre(texte: "Reprendre", icone: "play.fill")
                    HStack(spacing: 9) {
                        ForEach(0..<3, id: \.self) { i in
                            if i < cartes.count {
                                let c = cartes[i]
                                Link(destination: lien(c.lien)) {
                                    VStack(alignment: .leading, spacing: 4) {
                                        ImageWidget(nom: c.image, titre: "", graine: c.graine).frame(maxWidth: .infinity, maxHeight: .infinity).clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))
                                            .overlay(alignment: .bottom) { if c.avancement > 0 { Jauge(valeur: c.avancement).padding(6) } }
                                        Text(c.titre).font(.system(size: 11, weight: .semibold)).lineLimit(1)
                                        Text(c.detail).font(.system(size: 10)).opacity(0.65).lineLimit(1)
                                    }.foregroundStyle(.craie)
                                }
                            } else { Color.clear.frame(maxWidth: .infinity) }
                        }
                    }
                }.padding(13)
            }
        }
    }
}

struct VueDirect: View {
    let chaines: [ContenuWidgets.Chaine]
    let taille: TailleWidget
    let date: Date
    var body: some View {
        if chaines.isEmpty { Rien(ligne: taille == .ligne, texte: "Ajoute des chaînes favorites dans Lucarne.").padding(taille == .ligne ? 0 : 12) }
        else {
            switch taille {
            case .ligne:
                let c = chaines[0], e = c.emission(date)
                VStack(alignment: .leading, spacing: 3) {
                    Label(c.nom, systemImage: "tv").font(.caption2.weight(.semibold)).opacity(0.7).lineLimit(1)
                    Text(e?.titre ?? "En direct").font(.headline).lineLimit(1)
                    if let e { ProgressView(timerInterval: e.debut...e.fin, countsDown: false).labelsHidden() }
                }.frame(maxWidth: .infinity, alignment: .leading).widgetURL(lien(c.lien))
            case .petit:
                let c = chaines[0], e = c.emission(date)
                VStack(alignment: .leading, spacing: 4) {
                    ImageWidget(nom: c.image, titre: c.nom, graine: c.id, ajustee: true).frame(width: 64, height: 40).clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                    Spacer(minLength: 0)
                    Text(c.nom).font(.caption2.weight(.semibold)).opacity(0.65).lineLimit(1)
                    Text(e?.titre ?? "En direct").font(.titre(14.5)).lineLimit(2)
                    if let e { Jauge(valeur: date.timeIntervalSince(e.debut) / max(1, e.fin.timeIntervalSince(e.debut))) }
                }.foregroundStyle(.craie).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading).padding(13).widgetURL(lien(c.lien))
            default:
                VStack(alignment: .leading, spacing: taille == .grand ? 10 : 7) {
                    Titre(texte: "En direct", icone: "dot.radiowaves.left.and.right")
                    ForEach(chaines.prefix(taille == .grand ? 6 : 3)) { c in
                        let e = c.emission(date), s = c.emissions.first { $0.debut >= e?.fin ?? date }
                        Link(destination: lien(c.lien)) {
                            HStack(spacing: 10) {
                                ImageWidget(nom: c.image, titre: "", graine: c.id, ajustee: true).frame(width: 46, height: taille == .grand ? 34 : 28).clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
                                VStack(alignment: .leading, spacing: 1) {
                                    HStack(spacing: 5) {
                                        Text(e?.titre ?? "En direct").font(.system(size: 13, weight: .bold)).lineLimit(1)
                                        Spacer(minLength: 0)
                                        if let e { Text(e.fin, format: .dateTime.hour().minute()).font(.system(size: 11).monospacedDigit()).opacity(0.6) }
                                    }
                                    Text(taille == .grand ? s.map { "Ensuite : \($0.titre)" } ?? c.nom : c.nom).font(.system(size: 11)).opacity(0.6).lineLimit(1)
                                }
                            }.foregroundStyle(.craie).frame(maxHeight: .infinity)
                        }
                    }
                }.padding(13)
            }
        }
    }
}
