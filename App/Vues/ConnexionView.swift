import SwiftUI

struct ConnexionView: View {
    /// Ouvert depuis les réglages, pour un compte de plus.
    var ajout: (() -> Void)?
    @Environment(Magasin.self) private var magasin
    @State private var serveur = ""
    @State private var utilisateur = ""
    @State private var motDePasse = ""
    @State private var enCours = false
    @State private var restaurer = false
    @State private var erreur: String?
    @FocusState private var champ: Int?

    private enum Mode { case xtream, liste }
    @State private var mode = Mode.xtream
    @State private var attendre = false
    @State private var avecGoogle = false
    @State private var vide = false
    @Environment(SynchroGoogle.self) private var google
    @State private var guide = ""

    /// Un lien Xtream collé côté M3U est reconnu, et l'inverse aussi.
    private var compte: Compte? {
        if let c = Compte(saisie: serveur, utilisateur: mode == .liste ? "" : utilisateur, motDePasse: mode == .liste ? "" : motDePasse) { return c }
        return mode == .liste || serveur.lowercased().contains(".m3u") && utilisateur.isEmpty ? Compte(liste: serveur, guide: guide) : nil
    }

    /// D'abord son profil, puis les serveurs qu'on y range. Un profil déjà nommé passe directement à la suite.
    private enum Etape { case profil, serveur }
    @State private var etape = Etape.profil
    @State private var prenom = ""
    @State private var couleur = 0
    @FocusState private var nomme: Bool

    var body: some View {
        ScrollView {
            VStack(spacing: 22) {
                if ajout == nil { SceneToit(seuil: 0.78, plafond: 0.3).frame(height: 250).padding(.horizontal, -24).padding(.bottom, -46) }
                if ajout == nil, etape == .profil { profil.transition(.move(edge: .leading).combined(with: .opacity)) } else { serveurs.transition(.move(edge: .trailing).combined(with: .opacity)) }
            }
            .padding(.horizontal, 24).padding(.bottom, 32).padding(.top, ajout == nil ? 0 : 76).frame(maxWidth: 520).frame(maxWidth: .infinity)
        }
        .onAppear { if let m = magasin.moi { prenom = m.nom; couleur = m.couleur; etape = .serveur } }
        .sheet(isPresented: $attendre) { AttendreIphoneView { attendre = false; ajout?() } }
        .sheet(isPresented: $avecGoogle) { GoogleView(reprendre: true) { f in if f == .vide { withAnimation { vide = true; if let m = magasin.moi { prenom = m.nom; couleur = m.couleur; etape = .serveur } } } else { ajout?() } } }
        .restauration($restaurer).scrollDismissesKeyboard(.interactively).ignoresSafeArea(.container, edges: ajout == nil ? .top : []).background { FondLucarne() }
        .sensoryFeedback(.selection, trigger: etape)
    }

    private var nomPropre: String { prenom.trimmingCharacters(in: .whitespacesAndNewlines) }
    private func creer() {
        guard !nomPropre.isEmpty else { return }
        nomme = false; magasin.nommer(prenom, couleur); withAnimation(.snappy) { etape = .serveur }
    }
    @ViewBuilder private var profil: some View {
        VStack(spacing: 4) {
            Text("Lucarne").font(.titre(46)).foregroundStyle(.craie)
            Text("Crée ton profil. Tu y rangeras tes serveurs IPTV, tes favoris et tes reprises.").foregroundStyle(.secondary).multilineTextAlignment(.center)
        }
        if vide { relie }
        VStack(spacing: 14) {
            HStack(spacing: 14) {
                PastillePersonne(personne: Personne(id: "", nom: nomPropre, couleur: couleur), taille: 52).animation(.snappy, value: couleur)
                TextField("Ton prénom", text: $prenom).textContentType(.givenName).textInputAutocapitalization(.words).autocorrectionDisabled().submitLabel(.continue).focused($nomme).onSubmit(creer).modifier(Cadre()).accessibilityIdentifier("prenom-profil")
            }
            ChoixTeinte(couleur: $couleur)
        }
        Button(action: creer) { Text("Créer mon profil").fontWeight(.bold).frame(maxWidth: .infinity, minHeight: 52).background(Color.paille, in: RoundedRectangle(cornerRadius: 15, style: .continuous)).foregroundStyle(Color.nuit) }
            .disabled(nomPropre.isEmpty).opacity(nomPropre.isEmpty ? 0.45 : 1).accessibilityIdentifier("creer-profil")
        HStack(spacing: 12) { trait; Text("J'ai déjà un profil").font(.footnote).foregroundStyle(.secondary).fixedSize(); trait }
        VStack(spacing: 10) {
            autre("Le retrouver avec mon iPhone", "qrcode", "avec-iphone") { attendre = true }
            if google.possible { autre("Le retrouver avec Google", "person.crop.circle", "avec-google") { avecGoogle = true } }
            autre("Restaurer une sauvegarde", "arrow.counterclockwise", "restaurer") { restaurer = true }
        }
        Button("Découvrir avec des contenus de démonstration") { Task { await magasin.ouvrirDemo() } }.font(.callout).frame(minHeight: 44).disabled(enCours)
        Text("Ton profil reste sur cet iPhone. Il n'y a pas de compte à créer chez nous.").font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
    }
    private var relie: some View { Label("Ton compte Google est relié, et encore vide. Ce que tu ajoutes ici y sera gardé, chiffré, pour tes autres appareils.", systemImage: "checkmark.circle.fill").font(.callout).foregroundStyle(Color.paille) }

    @ViewBuilder private var serveurs: some View {
        VStack(spacing: 6) {
            if ajout == nil {
                Button { withAnimation(.snappy) { etape = .profil } } label: { HStack(spacing: 8) { PastillePersonne(personne: Personne(id: "", nom: nomPropre, couleur: couleur), taille: 30); Text(nomPropre).fontWeight(.semibold); Image(systemName: "pencil").font(.footnote) }.foregroundStyle(.craie).frame(minHeight: 44) }.buttonStyle(Enfonce()).accessibilityLabel("Modifier le profil \(nomPropre)").accessibilityIdentifier("modifier-profil")
            }
            Text(ajout == nil ? "Ajoute ton serveur IPTV" : "Nouveau serveur IPTV").font(.titre(30)).foregroundStyle(.craie).multilineTextAlignment(.center)
            Text(ajout == nil ? "Ceux de ton abonnement. Tu pourras en ajouter d'autres dans les réglages." : "Il rejoint ceux que tu as déjà.").foregroundStyle(.secondary).multilineTextAlignment(.center)
        }
        if vide { relie } else if ajout == nil, google.possible, !google.relie {
            autre("Lier ce profil à mon compte Google", "person.crop.circle.badge.plus", "lier-google") { avecGoogle = true }
            Text("Facultatif. Tes serveurs, tes favoris et tes reprises te suivent sur tous tes appareils, chiffrés.").font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
        }
        Picker("Type de serveur", selection: $mode.animation(.snappy)) { Text("Compte Xtream").tag(Mode.xtream); Text("Lien M3U").tag(Mode.liste) }.pickerStyle(.segmented).controlSize(.large).accessibilityIdentifier("type-compte")
        VStack(spacing: 12) {
            ligne(mode == .liste ? "Lien M3U, en entier" : "Serveur, par exemple http://serveur:8080", texte: $serveur, n: 0).keyboardType(.URL).textContentType(.URL)
            if mode == .liste { ligne("Adresse du guide XMLTV (facultatif)", texte: $guide, n: 1).keyboardType(.URL) } else {
                ligne("Nom d'utilisateur", texte: $utilisateur, n: 1).textContentType(.username)
                SecureField("Mot de passe", text: $motDePasse).textContentType(.password).focused($champ, equals: 2).submitLabel(.go).onSubmit(connecter).modifier(Cadre())
            }
        }
        if let erreur { Label(erreur, systemImage: "exclamationmark.triangle.fill").font(.callout).foregroundStyle(.alerte).frame(maxWidth: .infinity, alignment: .leading) }
        Button(action: connecter) {
            Group { if enCours { ProgressView().tint(.nuit) } else { Text("Ajouter ce serveur").fontWeight(.bold) } }
                .frame(maxWidth: .infinity, minHeight: 52).background(Color.paille, in: RoundedRectangle(cornerRadius: 15, style: .continuous)).foregroundStyle(Color.nuit)
        }
        .disabled(compte == nil || enCours).opacity(compte == nil ? 0.45 : 1).accessibilityIdentifier("connexion")
        if let compte, (compte.estListe ? compte.adresseListe.lowercased().hasPrefix("http:") : compte.serveur.scheme != "https") {
            Label("Adresse en http : tes identifiants circulent en clair sur le réseau. Si ton fournisseur propose une adresse https, préfère-la.", systemImage: "lock.open")
                .font(.footnote).foregroundStyle(.secondary)
        }
        Text((mode == .xtream ? "Tu peux aussi coller ton lien complet dans le champ Serveur. " : "") + (google.relie ? "Tes identifiants restent dans le trousseau de cet iPhone et dans ton Google Drive, chiffrés." : "Tes identifiants restent dans le trousseau de cet iPhone et ne sont envoyés qu'à ton serveur."))
            .font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
    }

    private var trait: some View { Rectangle().fill(.white.opacity(0.12)).frame(height: 1) }
    private func autre(_ t: String, _ i: String, _ id: String, _ f: @escaping () -> Void) -> some View {
        Button(action: f) { Label(t, systemImage: i).fontWeight(.medium).frame(maxWidth: .infinity, minHeight: 50).surface(15) }.buttonStyle(Enfonce()).disabled(enCours).accessibilityIdentifier(id)
    }
    private func ligne(_ titre: String, texte: Binding<String>, n: Int) -> some View {
        TextField(titre, text: texte).textInputAutocapitalization(.never).autocorrectionDisabled()
            .focused($champ, equals: n).submitLabel(.next).onSubmit { champ = n + 1 }.modifier(Cadre())
    }
    private func connecter() {
        guard let compte, !enCours else { return }
        champ = nil; enCours = true; erreur = nil
        Task {
            do { if let ajout { try await magasin.passer(compte); ajout() } else { try await magasin.connecter(compte) } } catch { erreur = error.localizedDescription }
            enCours = false
        }
    }
}

private struct Cadre: ViewModifier {
    func body(content: Content) -> some View {
        content.padding(.horizontal, 16).frame(minHeight: 52).surface(14)
    }
}
