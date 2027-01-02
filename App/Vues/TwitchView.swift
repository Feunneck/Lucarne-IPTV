import SwiftUI
import WebKit

/// Twitch : relier son compte une fois, puis les chaînes suivies, les directs les plus regardés et les jeux.
struct TwitchView: View {
    @Environment(Twitch.self) private var twitch
    @Environment(Lecteur.self) private var lecteur
    @State private var texte = ""
    @State private var trouves: [Twitch.Chaine]?
    @State private var jeu: (Twitch.Jeu, [Twitch.Direct])?
    @State private var regarde: Regarde?
    struct Regarde: Identifiable { let id: String }

    var body: some View {
        Group { if twitch.etape == .pret { contenu } else { RelierTwitch() } }
            .fullScreenCover(item: $regarde) { LecteurTwitch(depart: $0.id) }
    }
    private func ouvrir(_ l: [String], _ n: String) { twitch.file = l; if lecteur.prise != nil { lecteur.fermer() } else if lecteur.media != nil { lecteur.arreter() }; regarde = Regarde(id: n) }

    private var contenu: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 26) {
                HStack(spacing: 10) {
                    HStack { Image(systemName: "magnifyingglass").foregroundStyle(.secondary); TextField("Chercher une chaîne Twitch", text: $texte).autocorrectionDisabled().textInputAutocapitalization(.never); if !texte.isEmpty { Button { texte = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary) }.accessibilityLabel("Effacer") } }.padding(.horizontal, 14).frame(height: 46).surface(14)
                    Menu { if let n = twitch.nom { Text("Compte : \(n)") }; Button("Actualiser", systemImage: "arrow.clockwise") { Task { await twitch.charger(true) } }; Button("Ne plus relier ce compte", systemImage: "person.badge.minus", role: .destructive) { twitch.oublier() } } label: { Image(systemName: "ellipsis").frame(width: 46, height: 46).surface(14) }.accessibilityLabel("Compte Twitch")
                }.padding(.horizontal, 18)
                if let e = twitch.erreur { Text(e).font(.callout).foregroundStyle(.secondary).padding(.horizontal, 18) }
                if let l = trouves { rangee("Résultats", l.isEmpty ? "Aucune chaîne de ce nom" : nil) { ForEach(l) { c in CarteChaineTwitch(chaine: c) { ouvrir([c.login], c.login) } } } }
                if let (j, l) = jeu { rangee(j.nom, l.isEmpty ? "Aucun direct" : nil) { ForEach(l) { d in CarteDirectTwitch(direct: d) { ouvrir(l.map(\.login), d.login) } } } }
                rangee("Tes chaînes en direct", twitch.suivis == nil ? "Chargement…" : twitch.suivis!.isEmpty ? "Aucune des chaînes que tu suis n'est en direct" : nil) { ForEach(twitch.suivis ?? []) { d in CarteDirectTwitch(direct: d) { ouvrir((twitch.suivis ?? []).map(\.login), d.login) } } }
                if let t = twitch.tendances, !t.isEmpty { rangee("Les plus regardés en français", nil) { ForEach(t) { d in CarteDirectTwitch(direct: d) { ouvrir(t.map(\.login), d.login) } } } }
                if !twitch.jeux.isEmpty { rangee("Par jeu", nil) { ForEach(twitch.jeux) { j in
                    Button { Task { jeu = (j, await twitch.duJeu(j)) } } label: { VStack(alignment: .leading, spacing: 6) { Affiche(image: j.affiche, titre: j.nom, graine: j.nom.count, cote: 160, ratio: 3 / 4).frame(width: 114, height: 152).clipShape(RoundedRectangle(cornerRadius: 13, style: .continuous)); Text(j.nom).font(.caption.weight(.semibold)).foregroundStyle(.craie).lineLimit(1).frame(width: 114, alignment: .leading) } }.buttonStyle(Enfonce())
                } } }
            }.padding(.top, 10).padding(.bottom, 28)
        }
        .scrollDismissesKeyboard(.interactively).refreshable { await twitch.charger(true) }
        .task { while !Task.isCancelled { await twitch.charger(); try? await Task.sleep(for: .seconds(90)) } }
        .task(id: texte) { let t = texte.trimmingCharacters(in: .whitespaces); guard t.count > 1 else { trouves = nil; return }; try? await Task.sleep(for: .milliseconds(450)); if Task.isCancelled { return }; let l = await twitch.chercher(t); if !Task.isCancelled { trouves = l } }
    }
    private func rangee<C: View>(_ titre: String, _ vide: String?, @ViewBuilder _ c: () -> C) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(titre).titreSection().padding(.horizontal, 18)
            if let vide { Text(vide).font(.callout).foregroundStyle(.secondary).padding(.horizontal, 18) } else { ScrollView(.horizontal) { LazyHStack(alignment: .top, spacing: 12, content: c).padding(.horizontal, 18) }.scrollIndicators(.hidden) }
        }
    }
}

private struct CarteDirectTwitch: View {
    let direct: Twitch.Direct
    let ouvrir: () -> Void
    var body: some View {
        Button(action: ouvrir) {
            VStack(alignment: .leading, spacing: 4) {
                Affiche(image: direct.apercu, titre: direct.nom, graine: direct.login.count, cote: 244, ratio: 16 / 9, titreVisible: false).frame(width: 244, height: 137).clipShape(RoundedRectangle(cornerRadius: 15, style: .continuous)).contour(15)
                    .overlay(alignment: .bottomLeading) { HStack(spacing: 6) { Circle().fill(Color.tomate).frame(width: 7, height: 7); Text(Twitch.compte(direct.spectateurs)).font(.caption.weight(.bold)) }.padding(.horizontal, 9).padding(.vertical, 4).background(.black.opacity(0.6), in: Capsule()).padding(8) }.padding(.bottom, 4)
                Text(direct.nom).font(.subheadline.weight(.bold)); Text(direct.titre.isEmpty ? direct.jeu : direct.titre).font(.caption).foregroundStyle(.secondary); if !direct.titre.isEmpty { Text(direct.jeu).font(.caption).foregroundStyle(.secondary) }
            }.foregroundStyle(.craie).lineLimit(1).frame(width: 244, alignment: .leading)
        }.buttonStyle(Enfonce()).accessibilityElement(children: .combine).accessibilityIdentifier("twitch-" + direct.login)
    }
}
private struct CarteChaineTwitch: View {
    let chaine: Twitch.Chaine
    let ouvrir: () -> Void
    var body: some View {
        Button(action: ouvrir) {
            VStack(spacing: 6) { Affiche(image: chaine.avatar, titre: chaine.nom, graine: chaine.login.count, cote: 92, titreVisible: false).frame(width: 92, height: 92).clipShape(Circle()).overlay { if chaine.enDirect { Circle().strokeBorder(Color.tomate, lineWidth: 3) } }
                Text(chaine.nom).font(.caption.weight(.semibold)).foregroundStyle(.craie).lineLimit(1); Text(chaine.enDirect ? "En direct" : "Hors ligne").font(.caption2).foregroundStyle(chaine.enDirect ? Color.tomate : .secondary) }.frame(width: 100)
        }.buttonStyle(Enfonce())
    }
}

/// Les manipulations à faire une seule fois, guidées à l'écran.
private struct RelierTwitch: View {
    @Environment(Twitch.self) private var twitch
    @State private var id = ""
    @State private var copie: String?
    @State private var attente: Task<Void, Never>?
    private static let champs = [("Nom", "Lucarne de (ton pseudo)", "Lucarne de "), ("URL de redirection OAuth", "http://localhost", "http://localhost"), ("Catégorie", "Application Integration", "Application Integration"), ("Type de client", "Public", "Public")]
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                switch twitch.etape {
                case .code:
                    Text("Valide le code chez Twitch").font(.titre(28)).foregroundStyle(.craie)
                    Text("La page de Twitch affiche ce même code. Vérifie qu'il est identique, puis autorise.").foregroundStyle(.secondary)
                    Text(twitch.code?.code ?? "").font(.system(size: 42, weight: .bold, design: .rounded)).foregroundStyle(Color.paille).frame(maxWidth: .infinity).padding(.vertical, 10)
                    if let u = twitch.code.flatMap({ URL(string: $0.adresse) }) { Link(destination: u) { principal("Ouvrir Twitch") } }
                    Text("Reviens ici ensuite, la suite est automatique. Ton mot de passe ne passe jamais par Lucarne.").font(.footnote).foregroundStyle(.secondary)
                case .relier:
                    Text("Relie ton compte Twitch").font(.titre(28)).foregroundStyle(.craie)
                    Text("Lucarne pourra seulement lire la liste des chaînes que tu suis.").foregroundStyle(.secondary)
                    Button { attente = Task { await twitch.relier() } } label: { principal(twitch.occupe ? "Un instant…" : "Relier mon compte") }.disabled(twitch.occupe).accessibilityIdentifier("relier-twitch")
                    Button("Changer l'ID client") { twitch.changerClient() }.frame(maxWidth: .infinity, minHeight: 48)
                default:
                    Text("Activer Twitch").font(.titre(28)).foregroundStyle(.craie)
                    Text("À faire une seule fois. Touche une ligne jaune pour la copier, puis colle-la sur la page de Twitch.").foregroundStyle(.secondary)
                    Link(destination: Twitch.creer) { principal("Ouvrir la page de Twitch") }
                    Text("Connecte-toi. Twitch demande d'avoir activé la validation en deux étapes.").font(.callout)
                    ForEach(Self.champs, id: \.0) { c in
                        Button { UIPasteboard.general.string = c.2; copie = c.0 } label: { HStack { VStack(alignment: .leading, spacing: 2) { Text(c.0).font(.caption).foregroundStyle(.secondary); Text(c.1).fontWeight(.semibold).foregroundStyle(Color.paille) }; Spacer(); if copie == c.0 { Text("Copié").font(.caption).foregroundStyle(.menthe) } }.padding(.horizontal, 14).padding(.vertical, 11).surface(13) }.buttonStyle(Enfonce())
                    }
                    Text("Touche Créer, puis Gérer, et copie l'« ID client ». Ne crée pas de « secret », Lucarne n'en a pas besoin.").font(.callout)
                    TextField("Colle ici l'ID client", text: $id).textInputAutocapitalization(.never).autocorrectionDisabled().padding(.horizontal, 16).frame(minHeight: 52).surface(14).accessibilityIdentifier("id-twitch")
                    Button { if twitch.poserClient(id) { attente = Task { await twitch.relier() } } } label: { principal("Valider") }.disabled(id.count < 20).opacity(id.count < 20 ? 0.45 : 1)
                }
                if let e = twitch.erreur { Label(e, systemImage: "exclamationmark.triangle.fill").font(.callout).foregroundStyle(.alerte) }
            }.padding(.horizontal, 20).padding(.vertical, 18).frame(maxWidth: 560, alignment: .leading).frame(maxWidth: .infinity)
        }.scrollDismissesKeyboard(.interactively).onDisappear { attente?.cancel() }
    }
    private func principal(_ t: String) -> some View { Text(t).fontWeight(.bold).foregroundStyle(Color.nuit).frame(maxWidth: .infinity, minHeight: 52).background(Color.paille, in: RoundedRectangle(cornerRadius: 15, style: .continuous)) }
}

/// Le direct : l'image en haut et le tchat dessous, ou côte à côte quand il y a la place.
struct LecteurTwitch: View {
    let depart: String
    @Environment(Twitch.self) private var twitch
    @Environment(\.dismiss) private var fermer
    @State private var login = ""
    @State private var tchat = true
    @State private var etat = ""
    private var ici: String { login.isEmpty ? depart : login }
    var body: some View {
        GeometryReader { g in
            let large = g.size.width > g.size.height
            VStack(spacing: 0) {
                entete
                let c = large ? AnyLayout(HStackLayout(spacing: 0)) : AnyLayout(VStackLayout(spacing: 0))
                c {
                    PageTwitch(login: ici, chat: false) { etat = $0 }.frame(maxWidth: .infinity).frame(height: large ? nil : max(300, g.size.width * 9 / 16)).frame(maxHeight: large ? .infinity : nil)
                        .overlay { if etat == "fini" || etat == "erreur" { Text(etat == "fini" ? "Cette chaîne n'est plus en direct" : "Le lecteur Twitch ne s'ouvre pas").font(.headline).padding(20).background(.regularMaterial, in: RoundedRectangle(cornerRadius: 16)) } }
                    if tchat { PageTwitch(login: ici, chat: true) { _ in }.frame(width: large ? min(340, g.size.width * 0.34) : nil).frame(maxHeight: .infinity) } else if !large { Spacer(minLength: 0) }
                }
            }
        }
        .background(Color.nuit).onAppear { Ecran.autoriser(.allButUpsideDown); UIApplication.shared.isIdleTimerDisabled = true }
        .onDisappear { Ecran.autoriser(.portrait); Ecran.tourner(.portrait); UIApplication.shared.isIdleTimerDisabled = false }
    }
    private var entete: some View {
        HStack(spacing: 8) {
            Button { fermer() } label: { Image(systemName: "chevron.down").frame(width: 44, height: 44) }.accessibilityLabel("Fermer").accessibilityIdentifier("fermer-twitch")
            Text(ici).font(.titre(18)).lineLimit(1); Spacer(minLength: 0)
            if twitch.file.count > 1 { Button { aller(-1) } label: { Image(systemName: "backward.end.fill").frame(width: 40, height: 44) }.accessibilityLabel("Chaîne précédente"); Button { aller(1) } label: { Image(systemName: "forward.end.fill").frame(width: 40, height: 44) }.accessibilityLabel("Chaîne suivante") }
            Button { withAnimation(.snappy) { tchat.toggle() } } label: { Image(systemName: tchat ? "bubble.left.and.text.bubble.right.fill" : "bubble.left.and.text.bubble.right").frame(width: 44, height: 44) }.accessibilityLabel(tchat ? "Masquer le tchat" : "Afficher le tchat")
        }.foregroundStyle(.craie).padding(.horizontal, 8)
    }
    private func aller(_ n: Int) { let l = twitch.file; guard let i = l.firstIndex(of: ici) else { return }; etat = ""; login = l[(i + n + l.count) % l.count] }
}

/// Le lecteur officiel de Twitch, ou son tchat, dans une page servie par l'appareil.
private struct PageTwitch: UIViewRepresentable {
    let login: String
    let chat: Bool
    let dire: (String) -> Void
    func makeCoordinator() -> Relais { Relais() }
    func makeUIView(context: Context) -> WKWebView {
        let c = WKWebViewConfiguration(); c.allowsInlineMediaPlayback = true; c.mediaTypesRequiringUserActionForPlayback = []; c.allowsPictureInPictureMediaPlayback = true
        // L'iPad se présente comme un ordinateur : le tchat reste alors vide.
        c.defaultWebpagePreferences.preferredContentMode = .mobile
        c.userContentController.add(Faible(context.coordinator), name: "lucarne")
        let v = WKWebView(frame: .zero, configuration: c); v.isOpaque = false; v.backgroundColor = .black; v.scrollView.isScrollEnabled = chat; v.scrollView.contentInsetAdjustmentBehavior = .never; v.navigationDelegate = context.coordinator; v.uiDelegate = context.coordinator
        return v
    }
    func updateUIView(_ v: WKWebView, context: Context) {
        let r = context.coordinator; r.dire = dire
        guard r.charge != login else { return }; r.charge = login
        if chat { if let u = URL(string: "https://www.twitch.tv/embed/\(login)/chat?parent=localhost&darkpopout") { v.load(URLRequest(url: u)) } } else { v.loadHTMLString(Twitch.page(login), baseURL: URL(string: "https://localhost")) }
    }
    static func dismantleUIView(_ v: WKWebView, coordinator: Relais) { v.stopLoading(); v.loadHTMLString("", baseURL: nil); v.configuration.userContentController.removeAllScriptMessageHandlers() }

    final class Relais: NSObject, WKScriptMessageHandler, WKNavigationDelegate, WKUIDelegate {
        var dire: (String) -> Void = { _ in }
        var charge: String?
        func userContentController(_ c: WKUserContentController, didReceive m: WKScriptMessage) { if let t = m.body as? String { dire(String(t.prefix(20))) } }
        /// Un lien du tchat ou du lecteur ne remplace pas la page.
        func webView(_ v: WKWebView, decidePolicyFor a: WKNavigationAction, decisionHandler d: @escaping @MainActor (WKNavigationActionPolicy) -> Void) { let h = a.request.url?.host ?? ""; d(a.targetFrame?.isMainFrame != true || h == "localhost" || h.isEmpty || h.hasSuffix("twitch.tv") && a.navigationType == .other ? .allow : .cancel) }
        func webView(_ v: WKWebView, didFailProvisionalNavigation n: WKNavigation!, withError e: Error) { dire("erreur") }
        func webViewWebContentProcessDidTerminate(_ v: WKWebView) { charge = nil; dire("erreur") }
    }
    /// La page garde son interlocuteur en vie : ce relais casse la boucle.
    private final class Faible: NSObject, WKScriptMessageHandler { weak var vrai: Relais?; init(_ r: Relais) { vrai = r }; func userContentController(_ c: WKUserContentController, didReceive m: WKScriptMessage) { vrai?.userContentController(c, didReceive: m) } }
}
