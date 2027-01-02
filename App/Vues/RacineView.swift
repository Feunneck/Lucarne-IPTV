import SwiftUI

/// Une étape dans la navigation ; `depuis` relie la fiche à l'affiche touchée pour l'effet de zoom.
enum Etape: Hashable {
    case fiche(Oeuvre, depuis: String)
    case rayon(TypeContenu, String)
    case liste
    case reglages
    case categories(TypeContenu)
    case rangees
    case personne(Tmdb.Personne)
    case service
    case telechargements
    case widgets
    case siri
    case tele, menus, profils, trakt, twitch, manette
    case menu(MenuLucarne)
    case etagere(String)
}

struct RacineView: View {
    @Environment(Magasin.self) private var magasin
    @Environment(Lecteur.self) private var lecteur
    @Environment(Diffusion.self) private var diffusion
    @Environment(Navigation.self) private var navigation

    var body: some View {
        @Bindable var lecteur = lecteur
        @Bindable var diffusion = diffusion
        @Bindable var navigation = navigation
        TabView(selection: $navigation.onglet) {
            Tab("Accueil", systemImage: "house.fill", value: 0) { Pile(accueil: true) { AccueilView(onglet: $navigation.onglet) } }
            ForEach(magasin.barreVisible) { m in Tab(m.nom, systemImage: m.plein, value: m.onglet) { Pile { EcranMenu(menu: m) } } }
            if !magasin.menusMasques.contains(.recherche) { Tab("Recherche", systemImage: "magnifyingglass", value: 4, role: .search) { Pile { RechercheView() } } }
        }
        .overlay { MiniLecteur() }
        // L'onglet ouvert vient d'être masqué, ou la personne suivante ne l'affiche pas.
        .onChange(of: magasin.barreVisible.map(\.onglet) + (magasin.menusMasques.contains(.recherche) ? [] : [4]), initial: true) { _, l in if navigation.onglet != 0, !l.contains(navigation.onglet) { navigation.onglet = 0 } }
        .fullScreenCover(isPresented: Bindable(magasin).demanderQui) { QuiRegardeView() }
        .fullScreenCover(isPresented: $lecteur.presente) { LecteurView() }
        .sheet(isPresented: $diffusion.telecommande) { TelecommandeView() }
        // Un mini-lecteur oublié en pause garderait la seule connexion de l'abonnement.
        .task(id: "\(lecteur.mini)-\(lecteur.etat)-\(lecteur.enDiffere)") {
            // Le direct en pause s'enregistre : on lui laisse son heure et demie.
            let limite: Double? = switch lecteur.etat { case .pause: lecteur.prise != nil ? nil : lecteur.enDiffere ? 5400 : 600; case .erreur: 120; default: nil }
            guard lecteur.mini, let limite else { return }
            try? await Task.sleep(for: .seconds(limite))
            if !Task.isCancelled { lecteur.fermer() }
        }
        // Dans la fenêtre flottante aussi : l'épisode suivant part, ou la fenêtre se ferme.
        .task(id: !lecteur.presente && lecteur.etat == .fini) {
            guard !lecteur.presente, lecteur.etat == .fini, let m = lecteur.media else { return }
            try? await Task.sleep(for: .seconds(4))
            guard !Task.isCancelled else { return }
            // Appli quittée : une nouvelle vidéo ne peut pas s'ouvrir dans la fenêtre flottante.
            if m.suivant != nil, magasin.enchainer, !lecteur.suiteAnnulee, !lecteur.pip.actif || UIApplication.shared.applicationState == .active { Jouer(magasin: magasin, lecteur: lecteur, diffusion: diffusion).suivant(m, reduit: true) } else { lecteur.arreter() }
        }
        .task(id: magasin.erreur) { await magasin.relancerApresPanne() }
        .task(id: Reseau.partage.passages) { await magasin.cheminChange() }
        .sensoryFeedback(.selection, trigger: navigation.onglet)
    }
}

/// Le contenu d'un menu, dans son onglet ou ouvert depuis l'accueil.
struct EcranMenu: View {
    let menu: MenuLucarne
    var body: some View {
        switch menu {
        case .direct: DirectView()
        case .films: CatalogueView(type: .films)
        case .series: CatalogueView(type: .series)
        case .recherche: RechercheView()
        case .guide: DirectView(fixe: .guide)
        case .sport: DirectView(fixe: .sport)
        case .twitch: DirectView(fixe: .twitch)
        }
    }
}

/// Navigation d'un onglet, avec les destinations communes et la barre de diffusion en bas.
struct Pile<C: View>: View {
    /// L'onglet qui s'ouvre quand un widget demande une fiche.
    var accueil = false
    @ViewBuilder let contenu: C
    @State private var chemin: [Etape] = []
    @Namespace private var espace
    @Environment(Navigation.self) private var navigation
    @Environment(Magasin.self) private var magasin

    var body: some View {
        NavigationStack(path: $chemin) {
            contenu
                .background { FondLucarne() }
                .safeAreaInset(edge: .bottom, spacing: 0) { BarreTele() }
                .navigationDestination(for: Etape.self) { e in
                    Group {
                        switch e {
                        case .fiche(let o, let d): FicheView(oeuvre: o).navigationTransition(.zoom(sourceID: d, in: espace))
                        case .rayon(let t, let id): GrilleView(type: t, rayon: id)
                        case .liste: MaListeView()
                        case .reglages: if magasin.personne.enfant { ReglagesEnfantView() } else { ReglagesView() }
                        case .categories(let t): CategoriesView(type: t)
                        case .rangees: RangeesView()
                        case .personne(let p): PersonneView(personne: p)
                        case .service: ServiceView()
                        case .telechargements: TelechargementsView()
                        case .widgets: WidgetsView()
                        case .siri: SiriView()
                        case .tele: LienTeleView()
                        case .menus: MenusView()
                        case .menu(let m): EcranMenu(menu: m)
                        case .profils: ProfilsView()
                        case .trakt: TraktView()
                        case .twitch: TwitchView()
                        case .manette: ManetteView()
                        case .etagere(let id): EtagereView(id: id)
                        }
                    }
                    .background { FondLucarne() }
                    .safeAreaInset(edge: .bottom, spacing: 0) { BarreTele() }
                }
        }
        .environment(\.espaceZoom, espace)
        .onChange(of: navigation.demande, initial: true) { if accueil, let d = navigation.demande { chemin = [d]; navigation.demande = nil } }
    }
}
extension EnvironmentValues { @Entry var espaceZoom: Namespace.ID? = nil }

struct SourceZoom: ViewModifier {
    let id: String
    var rayon: CGFloat = 12
    @Environment(\.espaceZoom) private var espace
    func body(content: Content) -> some View {
        if let espace { content.matchedTransitionSource(id: id, in: espace) { $0.clipShape(.rect(cornerRadius: rayon)) } } else { content }
    }
}

/// Affiche qu'on touche pour ouvrir la fiche.
struct CarteOeuvre: View {
    let oeuvre: Oeuvre
    let rayon: String
    var largeur: CGFloat? = 122
    /// Année et note sous l'affiche, pour départager des titres proches.
    var legende = false
    @Environment(Magasin.self) private var magasin
    @Environment(\.horizontalSizeClass) private var place
    private var depuis: String { rayon + "/" + oeuvre.id }
    /// Sur l'iPad, les mêmes rangées avec des affiches à la taille de l'écran.
    private var l: CGFloat? { largeur.map { Self.largeur($0, place) } }
    static func largeur(_ l: CGFloat, _ place: UserInterfaceSizeClass?) -> CGFloat { place == .regular ? (l * 1.32).rounded() : l }

    var body: some View {
        if legende {
            VStack(alignment: .leading, spacing: 5) {
                lien
                HStack(spacing: 4) {
                    if let a = oeuvre.annee { Text(String(a)) }
                    if let n = oeuvre.note { Image(systemName: "star.fill").font(.system(size: 9)).foregroundStyle(.paille); Text(n.formatted(.number.precision(.fractionLength(1)).locale(Locale(identifier: "fr_FR")))) }
                    Text(" ")
                }.font(.caption2.weight(.medium)).foregroundStyle(.craie.opacity(0.6)).lineLimit(1).padding(.leading, 3).accessibilityHidden(true)
            }
        } else { lien }
    }
    private var lien: some View {
        NavigationLink(value: Etape.fiche(oeuvre, depuis: depuis)) {
            Affiche(image: oeuvre.affiche, titre: oeuvre.titre, graine: oeuvre.graine, cote: (l ?? (place == .regular ? 160 : 122)) * 1.5, ratio: 2 / 3)
                .aspectRatio(2 / 3, contentMode: .fit).frame(width: l)
                .clipShape(RoundedRectangle(cornerRadius: 13, style: .continuous)).contour(13)
                .overlay(alignment: .topTrailing) {
                    if case .film(let f) = oeuvre, f.versions.contains(where: { $0.poids == 4 }) {
                        Text("4K").font(.system(size: 10, weight: .heavy)).padding(.horizontal, 5).padding(.vertical, 2).background(.black.opacity(0.6), in: RoundedRectangle(cornerRadius: 4)).padding(6)
                    }
                }
                .overlay { Repere(oeuvre: oeuvre) }
        }
        .buttonStyle(Enfonce()).modifier(SourceZoom(id: depuis))
        .accessibilityLabel([oeuvre.titre, oeuvre.estSerie ? "série" : "film", oeuvre.annee.map(String.init)].compactMap { $0 }.joined(separator: ", ")).accessibilityValue(magasin.vus.contains(oeuvre.id) ? "Déjà vu" : magasin.entames[oeuvre.id] != nil ? "Commencé" : "").accessibilityIdentifier(oeuvre.id)
        .contextMenu { MenuListe(oeuvre: oeuvre) }
    }
}

struct RangeeOeuvres: View {
    let titre: String
    let oeuvres: [Oeuvre]
    var tout: Etape? = nil
    var largeur: CGFloat = 122
    var body: some View {
        if !oeuvres.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Text(titre).titreSection().lineLimit(1)
                    Spacer()
                    if let tout {
                        NavigationLink(value: tout) { Text("Tout voir").font(.subheadline.weight(.semibold)).foregroundStyle(.craie.opacity(0.6)).frame(minHeight: 44) }
                    }
                }.padding(.horizontal, 18).frame(minHeight: 30)
                ScrollView(.horizontal) {
                    LazyHStack(spacing: 10) { ForEach(oeuvres) { CarteOeuvre(oeuvre: $0, rayon: titre, largeur: largeur) } }.padding(.horizontal, 18).scrollTargetLayout()
                }.scrollIndicators(.hidden).scrollTargetBehavior(.viewAligned)
            }
        }
    }
}

/// Le prochain épisode de tes séries, avec son jour.
struct RangeeAVenir: View {
    @Environment(\.horizontalSizeClass) private var place
    let annonces: [Annonce]
    var body: some View {
        if !annonces.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                Text("À venir").titreSection().padding(.horizontal, 18).frame(minHeight: 30)
                ScrollView(.horizontal) {
                    LazyHStack(spacing: 10) {
                        ForEach(annonces) { a in
                            VStack(alignment: .leading, spacing: 6) {
                                CarteOeuvre(oeuvre: .serie(a.serie), rayon: "avenir", largeur: 122)
                                Text(a.detail).font(.caption.weight(.semibold)).foregroundStyle(.menthe).lineLimit(1).minimumScaleFactor(0.8).frame(width: CarteOeuvre.largeur(122, place), alignment: .leading)
                            }
                        }
                    }.padding(.horizontal, 18).scrollTargetLayout()
                }.scrollIndicators(.hidden).scrollTargetBehavior(.viewAligned)
            }
        }
    }
}

/// Les dix titres du moment, numérotés.
struct RangeeTop: View {
    @Environment(\.horizontalSizeClass) private var place
    let oeuvres: [Oeuvre]
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Top 10 de la semaine").titreSection().padding(.horizontal, 18)
            ScrollView(.horizontal) {
                LazyHStack(spacing: 14) {
                    ForEach(Array(oeuvres.enumerated()), id: \.element.id) { i, o in
                        VStack(alignment: .leading, spacing: 6) {
                            CarteOeuvre(oeuvre: o, rayon: "top", largeur: 138)
                            HStack(alignment: .firstTextBaseline, spacing: 7) {
                                Text("\(i + 1)").font(.titre(26)).foregroundStyle(Color.paille)
                                Text(o.titre).font(.caption.weight(.semibold)).foregroundStyle(.craie.opacity(0.75)).lineLimit(1)
                            }.frame(width: CarteOeuvre.largeur(138, place), alignment: .leading)
                        }
                    }
                }.padding(.horizontal, 18).scrollTargetLayout()
            }.scrollIndicators(.hidden).scrollTargetBehavior(.viewAligned)
        }
    }
}

struct GrilleView: View {
    let type: TypeContenu
    let rayon: String
    @Environment(Magasin.self) private var magasin
    @AppStorage private var tri: TriOeuvres
    @State private var filtre: FiltreOeuvres = []
    init(type: TypeContenu, rayon: String) { self.type = type; self.rayon = rayon; _tri = AppStorage(wrappedValue: .ajout, "tri-" + type.rawValue) }
    var body: some View {
        let v = magasin.vitrine
        let nom = (type == .films ? v.films.first { $0.id == rayon }?.categorie : v.series.first { $0.id == rayon }?.categorie)?.nom ?? ""
        ScrollView { GrilleTriee(type: type, rayon: rayon, prefixe: "grille-", tri: tri, filtre: $filtre).padding(.bottom, 24) }
            .barrePleine(nom)
            .toolbar { ToolbarItem(placement: .topBarTrailing) { MenuTri(type: type, tri: $tri, filtre: $filtre, barre: true) } }
    }
}
struct GrilleOeuvres: View {
    let oeuvres: [Oeuvre]
    let rayon: String
    var legende = false
    @Environment(\.horizontalSizeClass) private var place
    var body: some View {
        let e: CGFloat = place == .regular ? 14 : 9
        LazyVGrid(columns: [GridItem(.adaptive(minimum: place == .regular ? 148 : 106, maximum: place == .regular ? 220 : 170), spacing: e)], spacing: e) {
            ForEach(oeuvres) { CarteOeuvre(oeuvre: $0, rayon: rayon, largeur: nil, legende: legende) }
        }
    }
}

struct MaListeView: View {
    @Environment(Magasin.self) private var magasin
    var body: some View {
        ScrollView {
            if magasin.oeuvresListe.isEmpty { Vide(icone: "plus.circle", titre: "Ta liste est vide", texte: "Touche « Ma liste » sur un film ou une série pour le retrouver ici.").padding(.top, 60) }
            else { GrilleOeuvres(oeuvres: magasin.oeuvresListe, rayon: "liste").padding(.horizontal, 14).padding(.bottom, 24) }
        }.barrePleine("Ma liste")
    }
}
