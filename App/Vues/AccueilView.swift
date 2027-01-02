import SwiftUI

/// La couleur de l'affiche en cours ; à part, pour que seul le fond se redessine quand elle change.
@MainActor @Observable final class Teinte { var couleur = Color.mousse }
private struct FondTeinte: View {
    let teinte: Teinte
    var body: some View {
        let c = teinte.couleur
        LinearGradient(colors: [c, c.opacity(0.35), .clear], startPoint: .top, endPoint: .bottom).frame(height: 620).ignoresSafeArea().animation(.easeInOut(duration: 0.8), value: c)
    }
}

struct AccueilView: View {
    @Environment(Magasin.self) private var magasin
    @Binding var onglet: Int
    @Environment(Lecteur.self) private var lecteur
    @Environment(Diffusion.self) private var diffusion
    @Environment(Navigation.self) private var navigation
    @State private var teinte = Teinte()
    @Environment(Telechargements.self) private var telechargements
    @State private var defile = false

    var body: some View {
        let v = magasin.vitrine
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 28) {
                entete
                raccourcis
                if !v.une.isEmpty { Une(oeuvres: v.une, teinte: teinte) }
                else if magasin.chargement { ProgressView("Chargement de ton catalogue…").controlSize(.large).frame(maxWidth: .infinity, minHeight: 380) }
                AvisReseau(echeance: true)
                ForEach(magasin.rangees.filter(\.visible)) { r in rangee(r.genre, v) }
            }.padding(.bottom, 28)
        }
        .background(alignment: .top) {
            FondTeinte(teinte: teinte).opacity(defile ? 0.35 : 1).animation(.easeOut(duration: 0.35), value: defile)
        }
        .scrollIndicators(.hidden)
        // L'heure et la batterie restent lisibles quand le contenu passe dessous.
        .overlay(alignment: .top) {
            GeometryReader { g in
                VStack(spacing: 0) { Color.nuit.frame(height: g.safeAreaInsets.top); LinearGradient(colors: [.nuit, .clear], startPoint: .top, endPoint: .bottom).frame(height: 24) }.ignoresSafeArea().opacity(defile ? 1 : 0).animation(.easeOut(duration: 0.2), value: defile)
            }.allowsHitTesting(false)
        }
        .onScrollGeometryChange(for: Bool.self) { $0.contentOffset.y + $0.contentInsets.top > 30 } action: { _, x in defile = x }
        .toolbar(.hidden, for: .navigationBar)
        .refreshable { await Task { await magasin.actualiser() }.value }
    }

    @ViewBuilder private func rangee(_ g: Rangee.Genre, _ v: Vitrine) -> some View {
        switch g {
        case .reprendre: reprendre
        case .chaines: chaines
        case .sport: if !magasin.menusMasques.contains(.sport) { RangeeSport { ouvrir(.sport) } }
        case .decouvrir: RangeesDecouvrir()
        case .episodes: RangeeOeuvres(titre: "Nouveaux épisodes", oeuvres: magasin.nouveauxEpisodes.map(Oeuvre.serie))
        case .avenir: RangeeAVenir(annonces: magasin.aVenir)
        case .liste: RangeeOeuvres(titre: "Ma liste", oeuvres: Array(magasin.oeuvresListe.prefix(20)), tout: magasin.oeuvresListe.count > 20 ? .liste : nil)
        case .tendances: if !magasin.tendances.isEmpty { RangeeTop(oeuvres: magasin.tendances) }
        case .films: RangeeOeuvres(titre: "Nouveaux films", oeuvres: v.filmsRecents.map(Oeuvre.film), largeur: 138)
        case .series: RangeeOeuvres(titre: "Nouvelles séries", oeuvres: v.seriesRecentes.map(Oeuvre.serie), largeur: 138)
        case .filmsNotes: RangeeOeuvres(titre: "Films les mieux notés", oeuvres: v.filmsNotes.map(Oeuvre.film))
        case .seriesNotees: RangeeOeuvres(titre: "Séries les mieux notées", oeuvres: v.seriesNotees.map(Oeuvre.serie))
        case .rayons: ForEach(v.films.prefix(6)) { r in RangeeOeuvres(titre: r.categorie.nom, oeuvres: r.elements.prefix(20).map(Oeuvre.film), tout: r.elements.count > 20 ? .rayon(.films, r.id) : nil) }
        }
    }

    private func ouvrir(_ m: MenuLucarne) { navigation.ouvrir(m, magasin) }
    /// Ce que l'utilisateur a sorti de la barre du bas reste à un geste.
    @ViewBuilder private var raccourcis: some View {
        let l = magasin.raccourcis
        if !l.isEmpty {
            HStack(spacing: 10) {
                ForEach(l) { m in NavigationLink(value: Etape.menu(m)) { Label(m.nom, systemImage: m.plein).font(.subheadline.weight(.semibold)).foregroundStyle(.craie).frame(maxWidth: .infinity, minHeight: 46).surface(14) }.buttonStyle(Enfonce()).accessibilityIdentifier("raccourci-" + m.rawValue) }
            }.padding(.horizontal, 18)
        }
    }
    private var entete: some View {
        HStack(spacing: 10) {
            SigleVivant()
            Text("Lucarne").font(.titre(29)).lineLimit(1).minimumScaleFactor(0.6).foregroundStyle(.craie).padding(.bottom, 3)
            Spacer(minLength: 0)
            if !telechargements.cles.isEmpty { NavigationLink(value: Etape.telechargements) { Image(systemName: "arrow.down.circle.fill").font(.system(size: 18)).foregroundStyle(.craie).frame(width: 40, height: 40).modifier(Rond()).frame(minWidth: 44, minHeight: 44) }.accessibilityLabel("Téléchargements") }
            if magasin.personnes.count > 1 { Button { magasin.demanderQui = true } label: { PastillePersonne(personne: magasin.personne, taille: 38).frame(minWidth: 44, minHeight: 44) }.accessibilityLabel("Profil \(magasin.personne.nom)").accessibilityIdentifier("profil") }
            BoutonDiffusion().frame(width: 40, height: 40).modifier(Rond()).frame(minWidth: 44, minHeight: 44)
            NavigationLink(value: Etape.reglages) { Image(systemName: "gearshape.fill").font(.system(size: 17)).foregroundStyle(.craie).frame(width: 40, height: 40).modifier(Rond()).frame(minWidth: 44, minHeight: 44) }.accessibilityLabel("Réglages")
        }.padding(.horizontal, 18).padding(.top, 4).padding(.bottom, -14)
    }

    @ViewBuilder private var reprendre: some View {
        let l = magasin.enCours
        if !l.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                Text("Reprendre").titreSection().padding(.horizontal, 18)
                ScrollView(.horizontal) {
                    LazyHStack(spacing: 12) {
                        ForEach(l) { x in
                            Button { Jouer(magasin: magasin, lecteur: lecteur, diffusion: diffusion).reprendre(x) } label: { CarteReprise(x: x) }.buttonStyle(Enfonce())
                                .accessibilityLabel("Reprendre \(x.titre), \(x.detail)").accessibilityIdentifier("reprendre")
                                .contextMenu { Button("Retirer de la liste", systemImage: "xmark") { magasin.oublier(x) } }
                        }
                    }.padding(.horizontal, 18).scrollTargetLayout()
                }.scrollIndicators(.hidden).scrollTargetBehavior(.viewAligned)
            }
        }
    }

    /// Tes favorites, et rien d'autre : sans favorite, pas de rangée. Les autres chaînes ont l'onglet Direct.
    @ViewBuilder private var chaines: some View {
        let l = Array(magasin.postesFavoris.prefix(16))
        if !l.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 8) {
                    Circle().fill(Color.tomate).frame(width: 8, height: 8)
                    Text("Tes chaînes favorites").titreSection()
                    Spacer()
                    Button("Tout voir") { ouvrir(.direct) }.font(.subheadline.weight(.semibold)).foregroundStyle(.craie.opacity(0.6)).frame(minHeight: 44)
                }.padding(.horizontal, 18).frame(minHeight: 30)
                ScrollView(.horizontal) {
                    LazyHStack(spacing: 12) { ForEach(l) { CarteDirect(poste: $0) } }.padding(.horizontal, 18).scrollTargetLayout()
                }.scrollIndicators(.hidden).scrollTargetBehavior(.viewAligned)
            }
        }
    }
}

/// À part : l'heure qui avance ne redessine que le chat, pas tout l'accueil.
private struct SigleVivant: View {
    @Environment(SportMagasin.self) private var sport
    @Environment(Magasin.self) private var magasin
    private var suivi: Bool { magasin.rangees.contains { $0.genre == .sport && $0.visible } && !magasin.menusMasques.contains(.sport) }
    var body: some View {
        Sigle(taille: 42, humeur: humeur)
            // Le calendrier s'ouvre ici : la rangée du sport n'existe pas encore tant qu'aucun match n'est connu.
            .task(id: suivi) { if suivi { await sport.ouvrir(magasin) } }
    }
    /// Le chat suit l'heure, la saison et les matchs du soir.
    private var humeur: Humeur {
        #if targetEnvironment(simulator)
        if let h = ProcessInfo.processInfo.arguments.compactMap({ $0.hasPrefix("-chat=") ? Humeur(rawValue: String($0.dropFirst(6))) : nil }).first { return h }
        #endif
        let t = Horloge.partage.t
        return Humeur.du(t, match: sport.matchs.contains { $0.discipline == .foot && ($0.enCours(t) || ($0.etat == .avenir && $0.debut > t && $0.debut < t.addingTimeInterval(3600))) })
    }
}
private struct Rond: ViewModifier {
    func body(content: Content) -> some View { content.background(.white.opacity(0.09), in: Circle()).overlay { Circle().strokeBorder(.white.opacity(0.12), lineWidth: 1).allowsHitTesting(false) } }
}
/// Hors connexion, on mène à ce qui se regarde sans réseau ; sinon, on dit ce que le serveur a répondu.
struct AvisReseau: View {
    var marge: CGFloat = 18
    var echeance = false
    @Environment(Magasin.self) private var magasin
    @Environment(Telechargements.self) private var telechargements
    var body: some View {
        if !Reseau.partage.enLigne {
            HStack(spacing: 12) {
                Image(systemName: "wifi.slash").foregroundStyle(.alerte)
                VStack(alignment: .leading, spacing: 2) {
                    Text("Hors connexion").font(.subheadline.weight(.bold))
                    Text(telechargements.cles.isEmpty ? "Le direct et les films reviendront avec le réseau." : "Tes téléchargements restent disponibles.").font(.footnote).foregroundStyle(.craie.opacity(0.65))
                }
                Spacer(minLength: 0)
                if !telechargements.cles.isEmpty { NavigationLink(value: Etape.telechargements) { Text("Ouvrir").font(.subheadline.weight(.bold)).foregroundStyle(Color.paille).frame(minHeight: 44) }.accessibilityLabel("Ouvrir mes téléchargements").accessibilityIdentifier("hors-ligne") }
            }.padding(.horizontal, 14).padding(.vertical, 8).surface(14).padding(.horizontal, marge)
        } else if let e = magasin.erreur { Avertissement(texte: e) { Task { await magasin.actualiser() } } }
        else if echeance, let d = magasin.infos?.expiration, d.timeIntervalSinceNow < 7 * 86400 {
            HStack(spacing: 12) {
                Image(systemName: "calendar.badge.exclamationmark").foregroundStyle(.alerte)
                Text("Ton abonnement \(d > .now ? "se termine" : "s'est terminé") \(d.formatted(.dateTime.weekday(.wide).day().month(.wide).locale(Locale(identifier: "fr_FR")))).").font(.subheadline)
                Spacer(minLength: 0)
            }.padding(.horizontal, 14).padding(.vertical, 12).surface(14).padding(.horizontal, marge)
        }
    }
}
struct Avertissement: View {
    let texte: String
    let relancer: () -> Void
    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: "wifi.exclamationmark").foregroundStyle(.alerte)
            Text(texte).font(.subheadline)
            Spacer(minLength: 0)
            Button("Réessayer", action: relancer).font(.subheadline.weight(.bold)).frame(minHeight: 44)
        }.padding(.horizontal, 14).padding(.vertical, 6).background(Color.carte, in: RoundedRectangle(cornerRadius: 14)).padding(.horizontal, 18)
    }
}

/// Le grand carrousel : une affiche par page, le fond prend sa couleur.
private struct Une: View {
    let oeuvres: [Oeuvre]
    let teinte: Teinte
    @Environment(\.accessibilityReduceMotion) private var calme
    @Environment(Magasin.self) private var magasin
    @Environment(Lecteur.self) private var lecteur
    @Environment(Diffusion.self) private var diffusion
    @State private var visible: String?
    @State private var couleurs: [String: Color] = [:]

    var body: some View {
        VStack(spacing: 12) {
            ScrollView(.horizontal) {
                LazyHStack(spacing: 14) {
                    ForEach(oeuvres) { o in
                        page(o).containerRelativeFrame(.horizontal) { l, _ in min(l, 420) }.id(o.id)
                            .scrollTransition(axis: .horizontal) { v, p in v.scaleEffect(p.isIdentity ? 1 : 0.94).opacity(p.isIdentity ? 1 : 0.6) }
                    }
                }.scrollTargetLayout()
            }
            .contentMargins(.horizontal, 22, for: .scrollContent).scrollIndicators(.hidden).scrollTargetBehavior(.viewAligned).scrollPosition(id: $visible)
            HStack(spacing: 6) {
                ForEach(oeuvres) { o in Capsule().fill(.white.opacity(courante == o.id ? 0.95 : 0.25)).frame(width: courante == o.id ? 18 : 6, height: 6) }
            }.animation(.spring(duration: 0.35), value: courante).accessibilityHidden(true)
        }
        .onChange(of: courante) { if let c = couleurs[courante ?? ""] { teinte.couleur = c } }
        .task(id: visible) {
            // Avance toute seule, et repart de zéro dès qu'on touche.
            guard !calme, !UIAccessibility.isVoiceOverRunning, !ProcessInfo.processInfo.arguments.contains("-demo") else { return }
            try? await Task.sleep(for: .seconds(8))
            guard !Task.isCancelled, !lecteur.presente, let i = oeuvres.firstIndex(where: { $0.id == courante }) else { return }
            withAnimation(.smooth(duration: 0.7)) { visible = oeuvres[(i + 1) % oeuvres.count].id }
        }
    }
    private var courante: String? { visible ?? oeuvres.first?.id }

    private func page(_ o: Oeuvre) -> some View {
        // Les boutons sont posés à côté du lien, pas dedans : VoiceOver peut les atteindre.
        NavigationLink(value: Etape.fiche(o, depuis: "une/" + o.id)) {
            Affiche(image: o.affiche, titre: o.titre, graine: o.graine, cote: 450, ratio: 2 / 3, titreVisible: false, couleur: Binding(get: { couleurs[o.id] ?? .carte }, set: { couleurs[o.id] = $0; if courante == o.id { teinte.couleur = $0 } }))
                .aspectRatio(0.78, contentMode: .fit)
                .overlay { // Presque opaque sous les boutons : beaucoup d'affiches portent déjà leur titre à cet endroit.
                    LinearGradient(stops: [.init(color: .nuit.opacity(0), location: 0.34), .init(color: .nuit.opacity(0.62), location: 0.55), .init(color: .nuit.opacity(0.95), location: 0.74), .init(color: .nuit, location: 0.82)], startPoint: .top, endPoint: .bottom) }
                .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
                .overlay { RoundedRectangle(cornerRadius: 22, style: .continuous).stroke(.white.opacity(0.13), lineWidth: 1) }
        }.buttonStyle(Enfonce()).modifier(SourceZoom(id: "une/" + o.id, rayon: 22)).accessibilityLabel(o.titre).accessibilityIdentifier("une-" + o.id)
            .overlay(alignment: .bottom) { legende(o) }
    }
    private func legende(_ o: Oeuvre) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(o.titre).font(.titre(32)).multilineTextAlignment(.leading).lineLimit(2).minimumScaleFactor(0.7).allowsHitTesting(false).accessibilityHidden(true)
            HStack(spacing: 8) {
                Text(o.estSerie ? "Série" : "Film")
                if let a = o.annee { Text("·"); Text(String(a)) }
                if let n = o.note { Text("·"); Image(systemName: "star.fill").font(.caption2).foregroundStyle(.paille); Text(n.formatted(.number.precision(.fractionLength(1)).locale(Locale(identifier: "fr_FR")))) }
                if case .film(let f) = o, let q = f.qualite { Etiquette(texte: q) }
            }.font(.subheadline.weight(.medium)).foregroundStyle(.craie.opacity(0.8)).allowsHitTesting(false)
            HStack(spacing: 10) {
                if case .film(let f) = o {
                    BoutonLecture(texte: magasin.reprise(film: f) == nil ? "Lecture" : "Reprendre") { Jouer(magasin: magasin, lecteur: lecteur, diffusion: diffusion).film(f) }
                } else {
                    NavigationLink(value: Etape.fiche(o, depuis: "une/" + o.id)) {
                        Label("Épisodes", systemImage: "rectangle.stack.fill").font(.headline).frame(maxWidth: .infinity, minHeight: 50).modifier(FondBouton())
                    }.buttonStyle(Enfonce())
                }
                Button { magasin.basculerListe(o) } label: {
                    Label("Ma liste", systemImage: magasin.estDansListe(o) ? "checkmark" : "plus").font(.headline).frame(maxWidth: .infinity, minHeight: 50).surface(15, .white.opacity(0.16)).foregroundStyle(.craie)
                        .contentTransition(.symbolEffect(.replace))
                }.buttonStyle(Enfonce())
            }.padding(.top, 4)
        }.foregroundStyle(.craie).padding(16)
    }
}

private struct CarteReprise: View {
    let x: Magasin.EnCours
    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            Affiche(image: x.image, titre: x.titre, graine: x.graine, cote: 230, titreVisible: false).frame(width: 214, height: 120)
                .overlay { LinearGradient(colors: [.clear, .black.opacity(0.5)], startPoint: .center, endPoint: .bottom) }
                .overlay { Image(systemName: "play.fill").font(.system(size: 17, weight: .bold)).foregroundStyle(.craie).frame(width: 44, height: 44).background(.black.opacity(0.45), in: Circle()).overlay(Circle().stroke(.white.opacity(0.8), lineWidth: 1.5)) }
                .overlay(alignment: .bottom) { if x.avancement > 0 { Barre(valeur: x.avancement).padding(9) } }
                .clipShape(RoundedRectangle(cornerRadius: 13, style: .continuous))
            Text(x.titre).font(.subheadline.weight(.semibold)).lineLimit(1)
            Text(x.detail).font(.caption).foregroundStyle(.secondary)
        }.frame(width: 214, alignment: .leading).foregroundStyle(.craie)
    }
}

/// Chaîne et programme en cours, dans une carte.
struct CarteDirect: View {
    let poste: Poste
    @Environment(Magasin.self) private var magasin
    @Environment(Lecteur.self) private var lecteur
    @Environment(Diffusion.self) private var diffusion
    @State private var programmes: [Programme] = []
    var body: some View {
        let t = Horloge.partage.t, p = programmes.first { $0.fin > t && $0.debut <= t }
        Button { Jouer(magasin: magasin, lecteur: lecteur, diffusion: diffusion).poste(poste) } label: {
            VStack(alignment: .leading, spacing: 0) {
                LogoChaine(poste: poste, largeur: 74, hauteur: 48)
                Spacer(minLength: 10)
                Text(poste.nom).font(.caption.weight(.semibold)).foregroundStyle(.craie.opacity(0.6)).lineLimit(1)
                Text(p?.titre ?? "En direct").font(.subheadline.weight(.bold)).lineLimit(1).padding(.top, 1)
                Barre(valeur: p?.avancement(a: t) ?? 0).opacity(p == nil ? 0 : 1).padding(.top, 8)
                Text(p.map { $0.reste(t) } ?? " ").font(.caption2.weight(.medium)).foregroundStyle(.craie.opacity(0.55)).lineLimit(1).padding(.top, 5)
            }
            .padding(13).frame(width: 186, height: 156, alignment: .leading)
            // La lumière de la chaîne, discrète, en haut de sa carte.
            .background { LinearGradient(colors: [LogoChaine.teinte(poste).opacity(0.45), .clear], startPoint: .topTrailing, endPoint: UnitPoint(x: 0.35, y: 0.8)).clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous)) }
            .surface(18).foregroundStyle(.craie)
        }
        .buttonStyle(Enfonce()).accessibilityIdentifier("direct-\(poste.id)")
        .task(id: "\(poste.id)-\(Horloge.partage.tranche)") { programmes = magasin.programmesConnus(poste); programmes = await magasin.programmes(poste) }
    }
}
