import SwiftUI

extension View {
    /// Verre d'iOS 26 quand il existe, matière translucide sinon.
    @ViewBuilder func verre(_ forme: some Shape = Capsule()) -> some View {
        if #available(iOS 26, *) { glassEffect(.regular, in: forme) } else { background(.ultraThinMaterial, in: forme) }
    }
    /// Carte posée sur le fond : un contour fin qui accroche la lumière en haut.
    func surface(_ rayon: CGFloat = 16, _ fond: Color = .carte.opacity(0.72)) -> some View {
        background(fond, in: RoundedRectangle(cornerRadius: rayon, style: .continuous)).contour(rayon)
    }
    func contour(_ rayon: CGFloat) -> some View {
        overlay { RoundedRectangle(cornerRadius: rayon, style: .continuous).strokeBorder(LinearGradient(colors: [.white.opacity(0.17), .white.opacity(0.06)], startPoint: .top, endPoint: .bottom), lineWidth: 1).allowsHitTesting(false) }
    }
    /// Le vert des volets, sur les listes de réglages seulement : posé plus haut, ce style bloquerait les cases des menus.
    func interrupteurs() -> some View { toggleStyle(SwitchToggleStyle(tint: .volet)) }
    /// Titre en petit, et barre pleine dès que le contenu passe dessous.
    func barrePleine(_ titre: String = "") -> some View { modifier(BarrePleine(titre: titre)) }
    func titreSection() -> some View { font(.custom(Font.nomTitre, size: 21, relativeTo: .title3)).foregroundStyle(Color.craie) }
}

/// Des cartes d'au moins 340 points : une par ligne sur l'iPhone, deux ou trois sur l'iPad.
/// Des rangées simples plutôt qu'une grille : une grille dans une liste à en-tête collant se remesure sans fin.
struct EnColonnes<E: Identifiable, Carte: View>: View {
    let liste: [E]
    var espace: CGFloat = 10
    @ViewBuilder let carte: (E) -> Carte
    @Environment(\.colonnes) private var n
    /// Le nombre de colonnes fait partie de l'identité : sinon la liste garde la carte seule d'avant la mesure.
    private struct Rang: Identifiable { struct Cle: Hashable { let n: Int; let premier: E.ID }; let id: Cle; let l: [E] }
    var body: some View {
        if n < 2 { ForEach(liste) { carte($0) } }
        else {
            ForEach(stride(from: 0, to: liste.count, by: n).map { Rang(id: .init(n: n, premier: liste[$0].id), l: Array(liste[$0..<min($0 + n, liste.count)])) }) { r in
                HStack(alignment: .top, spacing: espace) {
                    ForEach(r.l) { carte($0).frame(maxWidth: .infinity) }
                    ForEach(r.l.count..<n, id: \.self) { _ in Color.clear.frame(maxWidth: .infinity, maxHeight: 1) }
                }
            }
        }
    }
}
private struct CleColonnes: EnvironmentKey { static let defaultValue = 1 }
extension EnvironmentValues { var colonnes: Int { get { self[CleColonnes.self] } set { self[CleColonnes.self] = newValue } } }
private struct CompteColonnes: ViewModifier {
    // Juste dès la première image en plein écran ; la mesure corrige en fenêtre partagée.
    @State private var n = Self.nombre(UIScreen.main.bounds.width)
    private static func nombre(_ l: CGFloat) -> Int { max(1, Int((l - 18) / 350)) }
    func body(content: Content) -> some View {
        content.environment(\.colonnes, n).onGeometryChange(for: Int.self) { Self.nombre($0.size.width) } action: { n = $0 }
    }
}
extension View {
    /// À poser sur l'écran qui défile : sa largeur décide du nombre de colonnes.
    func enColonnes() -> some View { modifier(CompteColonnes()) }
}

private struct BarrePleine: ViewModifier {
    let titre: String
    @State private var defile = false
    func body(content: Content) -> some View {
        content.navigationTitle(titre).navigationBarTitleDisplayMode(.inline)
            // Une barre au fond imposé ignore la police réglée pour toute l'appli.
            .toolbar { if !titre.isEmpty { ToolbarItem(placement: .principal) { Text(titre).font(.titre(18)).foregroundStyle(.craie).lineLimit(1).accessibilityAddTraits(.isHeader) } } }
            .toolbarBackground(Color.nuit, for: .navigationBar).toolbarBackground(defile ? .visible : .hidden, for: .navigationBar)
            .onScrollGeometryChange(for: Bool.self) { $0.contentOffset.y + $0.contentInsets.top > 8 } action: { _, x in withAnimation(.easeOut(duration: 0.2)) { defile = x } }
    }
}
struct FondLucarne: View {
    var body: some View { Color.nuit.ignoresSafeArea() }
}

/// Pendant une attente, la lumière de la fenêtre va et vient.
struct Veille: View {
    var taille: CGFloat = 56
    @Environment(\.accessibilityReduceMotion) private var calme
    @State private var allumee = false
    var body: some View {
        Group {
            if calme { ProgressView().controlSize(.large).tint(.paille) } else {
                Sigle(taille: taille, lumiere: allumee ? 1 : 0.12)
                    .animation(.easeInOut(duration: 0.75).repeatForever(autoreverses: true), value: allumee)
                    .onAppear { allumee = true }
            }
        }.accessibilityElement(children: .ignore).accessibilityLabel("Chargement")
    }
}
/// L'ouverture : la fenêtre s'allume, puis la lumière descend sur les ardoises.
struct Ouverture: View {
    @Environment(\.accessibilityReduceMotion) private var calme
    @State private var lumiere = 0.0
    @State private var rangs = 0.0
    @State private var queue = 0.0
    var body: some View {
        ZStack(alignment: .bottom) {
            Color.nuit
            SceneToit(lumiere: lumiere, rangs: rangs, queue: queue)
            Text("Lucarne").font(.titre(54)).foregroundStyle(.craie).padding(.bottom, 84)
        }.ignoresSafeArea()
        .onAppear {
            if calme { lumiere = 1; rangs = 3; return }
            withAnimation(.easeOut(duration: 0.22)) { lumiere = 1 }
            withAnimation(.easeOut(duration: 0.5).delay(0.14)) { rangs = 3 }
            withAnimation(.easeInOut(duration: 1.1).repeatForever(autoreverses: true)) { queue = -9 }
        }
    }
}
/// Rangée de filtres : celui qui est actif vient se placer au milieu.
struct RangeeFiltres<A: Hashable, C: View>: View {
    let actif: A
    var marge: CGFloat = 14
    @ViewBuilder let contenu: C
    var body: some View {
        ScrollViewReader { d in
            ScrollView(.horizontal) { HStack(spacing: 8) { contenu }.padding(.horizontal, marge) }
                .scrollIndicators(.hidden).frame(height: 46)
                // Les bords s'estompent : aucune pastille coupée net.
                .mask { HStack(spacing: 0) { LinearGradient(colors: [.clear, .black], startPoint: .leading, endPoint: .trailing).frame(width: marge); Color.black; LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing).frame(width: 22) } }
                .onChange(of: actif) { withAnimation(.snappy(duration: 0.35)) { d.scrollTo(actif, anchor: .center) } }
                .onAppear { d.scrollTo(actif, anchor: .center) }
        }
    }
}
/// Choix entre deux ou trois vues, avec la vue active en couleur.
struct Selecteur<T: Hashable>: View {
    let choix: [(T, String)]
    @Binding var actif: T
    @Namespace private var espace
    var body: some View {
        HStack(spacing: 2) {
            ForEach(choix, id: \.0) { x in
                Button { withAnimation(.snappy(duration: 0.28)) { actif = x.0 } } label: {
                    Text(x.1).font(.subheadline.weight(.semibold)).lineLimit(1).fixedSize().foregroundStyle(actif == x.0 ? Color.nuit : .craie.opacity(0.7)).padding(.horizontal, 14).frame(height: 32)
                        .background { if actif == x.0 { Capsule().fill(Color.paille).matchedGeometryEffect(id: "actif", in: espace) } }
                        .contentShape(Capsule())
                }.buttonStyle(.plain).accessibilityAddTraits(actif == x.0 ? .isSelected : []).accessibilityIdentifier("vue-" + x.1)
            }
        }.padding(3).background(.white.opacity(0.08), in: Capsule())
    }
}

struct Etiquette: View {
    let texte: String
    var body: some View {
        Text(texte).font(.system(size: 10.5, weight: .heavy)).padding(.horizontal, 5).padding(.vertical, 2)
            .overlay(RoundedRectangle(cornerRadius: 4).stroke(.white.opacity(0.35), lineWidth: 1)).foregroundStyle(.craie.opacity(0.85))
    }
}

struct Barre: View {
    let valeur: Double
    var hauteur: CGFloat = 5
    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .leading) {
                Capsule().fill(.white.opacity(0.22))
                Capsule().fill(Color.paille).frame(width: max(hauteur, g.size.width * min(1, valeur)))
            }
        }.frame(height: hauteur).accessibilityHidden(true)
    }
}

struct Pastille: View {
    let texte: String
    var icone: String? = nil
    let active: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) { if let icone { Image(systemName: icone).font(.caption.weight(.bold)) }; Text(texte).lineLimit(1) }
                .font(.subheadline.weight(.semibold)).padding(.horizontal, 15).frame(height: 38)
                .background(active ? Color.paille : .white.opacity(0.08), in: Capsule())
                .overlay { if !active { Capsule().strokeBorder(.white.opacity(0.10), lineWidth: 1) } }.foregroundStyle(active ? Color.nuit : .craie.opacity(0.85))
                .frame(minHeight: 44).contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityAddTraits(active ? .isSelected : [])
    }
}

/// Appui qui s'enfonce légèrement, comme une vraie touche.
struct Enfonce: ButtonStyle {
    func makeBody(configuration c: Configuration) -> some View {
        c.label.scaleEffect(c.isPressed ? 0.96 : 1).animation(.spring(duration: 0.25), value: c.isPressed)
    }
}

struct FondBouton: ViewModifier {
    func body(content: Content) -> some View {
        content.foregroundStyle(Color.nuit).background(Color.paille, in: RoundedRectangle(cornerRadius: 15, style: .continuous))
    }
}
struct BoutonLecture: View {
    let texte: String
    var icone = "play.fill"
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Label(texte, systemImage: icone).font(.headline).lineLimit(1).minimumScaleFactor(0.8).frame(maxWidth: .infinity, minHeight: 50).modifier(FondBouton())
        }.buttonStyle(Enfonce())
    }
}

struct Vide: View {
    let icone: String
    let titre: String
    let texte: String
    var body: some View {
        VStack(spacing: 10) {
            // La fenêtre est éteinte : il n'y a personne.
            Sigle(taille: 88, lumiere: 0).overlay(alignment: .bottomTrailing) { Image(systemName: icone).font(.system(size: 13, weight: .bold)).foregroundStyle(.nuit).frame(width: 32, height: 32).background(.paille, in: Circle()).overlay { Circle().strokeBorder(Color.nuit, lineWidth: 3) }.offset(x: 6, y: 6) }.padding(.bottom, 6)
            Text(titre).font(.titre(20)).multilineTextAlignment(.center)
            Text(texte).font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
        }.padding(36).frame(maxWidth: .infinity)
    }
}
