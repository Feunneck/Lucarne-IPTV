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

    /// Le premier choix : un compte Xtream ou une liste M3U.
    private enum Mode { case xtream, liste }
    @State private var mode: Mode?
    @State private var guide = ""

    /// Un lien Xtream collé côté M3U est reconnu, et l'inverse aussi.
    private var compte: Compte? {
        if let c = Compte(saisie: serveur, utilisateur: mode == .liste ? "" : utilisateur, motDePasse: mode == .liste ? "" : motDePasse) { return c }
        return mode == .liste || serveur.lowercased().contains(".m3u") && utilisateur.isEmpty ? Compte(liste: serveur, guide: guide) : nil
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 22) {
                SceneToit(seuil: 0.72, plafond: 0.26).frame(height: 360).padding(.horizontal, -24).padding(.bottom, -46)
                VStack(spacing: 4) {
                    Text("Lucarne").font(.titre(46)).foregroundStyle(.craie)
                    Text(mode == nil ? "Comment te connectes-tu ?" : mode == .liste ? "Colle ton lien M3U" : "Connecte ton compte Xtream").foregroundStyle(.secondary)
                }
                if mode == nil {
                    choix("Compte Xtream", "Serveur, utilisateur et mot de passe, donnés par ton fournisseur", "person.badge.key", "choix-xtream") { mode = .xtream }
                    choix("Lien M3U", "L'adresse d'une liste de chaînes, avec ou sans guide", "link", "choix-m3u") { mode = .liste }
                } else {
                    VStack(spacing: 12) {
                        ligne(mode == .liste ? "Lien M3U, en entier" : "Serveur, par exemple http://serveur:8080", texte: $serveur, n: 0).keyboardType(.URL).textContentType(.URL)
                        if mode == .liste { ligne("Adresse du guide XMLTV (facultatif)", texte: $guide, n: 1).keyboardType(.URL) } else {
                            ligne("Nom d'utilisateur", texte: $utilisateur, n: 1).textContentType(.username)
                            SecureField("Mot de passe", text: $motDePasse).textContentType(.password).focused($champ, equals: 2).submitLabel(.go).onSubmit(connecter).modifier(Cadre())
                        }
                    }
                }
                if let erreur { Label(erreur, systemImage: "exclamationmark.triangle.fill").font(.callout).foregroundStyle(.alerte).frame(maxWidth: .infinity, alignment: .leading) }
                if mode != nil { Button(action: connecter) {
                    Group { if enCours { ProgressView().tint(.nuit) } else { Text("Se connecter").fontWeight(.bold) } }
                        .frame(maxWidth: .infinity, minHeight: 52).background(Color.paille, in: RoundedRectangle(cornerRadius: 15, style: .continuous)).foregroundStyle(Color.nuit)
                }
                .disabled(compte == nil || enCours).opacity(compte == nil ? 0.45 : 1).accessibilityIdentifier("connexion")
                    Button("Revenir au choix") { mode = nil; erreur = nil }.frame(minHeight: 44).disabled(enCours)
                }
                if ajout == nil, mode == nil {
                    Button { restaurer = true } label: { Label("Restaurer une sauvegarde", systemImage: "arrow.counterclockwise").frame(maxWidth: .infinity, minHeight: 48).surface(15) }.disabled(enCours).accessibilityIdentifier("restaurer")
                    Button("Découvrir avec des contenus de démonstration") { Task { await magasin.ouvrirDemo() } }.font(.callout).frame(minHeight: 44)
                }
                if let compte, (compte.estListe ? compte.adresseListe.lowercased().hasPrefix("http:") : compte.serveur.scheme != "https") {
                    Label("Adresse en http : tes identifiants circulent en clair sur le réseau. Si ton fournisseur propose une adresse https, préfère-la.", systemImage: "lock.open")
                        .font(.footnote).foregroundStyle(.secondary)
                }
                Text((mode == .xtream ? "Tu peux aussi coller ton lien complet dans le champ Serveur. " : "") + "Tes identifiants restent dans le trousseau de cet iPhone et ne sont envoyés qu'à ton serveur.")
                    .font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
            }
            .padding(.horizontal, 24).padding(.bottom, 32).frame(maxWidth: 520).frame(maxWidth: .infinity)
        }
        .restauration($restaurer).scrollDismissesKeyboard(.interactively).ignoresSafeArea(.container, edges: .top).background { FondLucarne() }
    }

    private func choix(_ t: String, _ d: String, _ i: String, _ id: String, _ f: @escaping () -> Void) -> some View {
        Button { withAnimation(.snappy) { f() } } label: {
            HStack(spacing: 16) { Image(systemName: i).font(.title2).foregroundStyle(Color.paille).frame(width: 34)
                VStack(alignment: .leading, spacing: 3) { Text(t).font(.titre(20)).foregroundStyle(.craie); Text(d).font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.leading) }
                Spacer(minLength: 0); Image(systemName: "chevron.right").font(.footnote.weight(.bold)).foregroundStyle(.secondary) }.padding(18).frame(maxWidth: .infinity).surface(20).contentShape(Rectangle())
        }.buttonStyle(Enfonce()).accessibilityIdentifier(id)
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
