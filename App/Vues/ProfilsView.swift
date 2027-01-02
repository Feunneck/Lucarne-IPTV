import SwiftUI

extension Personne {
    /// Paille, menthe, brique, ciel, mauve, sable.
    var teinte: Color { [Color.paille, .menthe, .alerte, Color(red: 0.56, green: 0.72, blue: 0.87), Color(red: 0.77, green: 0.65, blue: 0.88), Color(red: 0.85, green: 0.76, blue: 0.63)][abs(couleur) % 6] }
}
struct PastillePersonne: View {
    let personne: Personne
    var taille: CGFloat = 40
    var body: some View { Text(personne.initiale).font(.titre(taille * 0.44)).foregroundStyle(Color.nuit).frame(width: taille, height: taille).background(personne.teinte, in: Circle()) }
}

/// Les six teintes des profils.
struct ChoixTeinte: View {
    @Binding var couleur: Int
    var body: some View {
        HStack(spacing: 0) {
            ForEach(0..<Personne.couleurs, id: \.self) { i in
                Button { couleur = i } label: { Circle().fill(Personne(id: "", nom: "", couleur: i).teinte).frame(width: 34, height: 34).padding(5).overlay { Circle().strokeBorder(Color.craie, lineWidth: couleur == i ? 2.5 : 0) }.frame(maxWidth: .infinity, minHeight: 48).contentShape(Rectangle()) }
                    .buttonStyle(.plain).accessibilityLabel(["Jaune", "Vert", "Orange", "Bleu", "Mauve", "Sable"][i]).accessibilityAddTraits(couleur == i ? .isSelected : [])
            }
        }.sensoryFeedback(.selection, trigger: couleur)
    }
}

/// « Qui regarde ? » : à l'ouverture dès qu'il y a deux profils, et depuis l'accueil.
struct QuiRegardeView: View {
    @Environment(Magasin.self) private var magasin
    @State private var code: Personne?
    var body: some View {
        VStack(spacing: 34) {
            Sigle(taille: 74, humeur: .du(.now, match: false))
            Text("Qui regarde ?").font(.titre(36)).foregroundStyle(.craie)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 100, maximum: 150), spacing: 14)], spacing: 26) {
                ForEach(magasin.personnes) { p in
                    // Passer d'un profil enfant, ou d'un foyer qui en a un, à un adulte demande le code s'il existe.
                    Button { if !p.enfant, CodeParental.actif, magasin.personnes.contains(where: \.enfant) { code = p } else { Task { await magasin.choisir(p) } } } label: {
                        VStack(spacing: 10) { PastillePersonne(personne: p, taille: 96); Text(p.nom).font(.headline).foregroundStyle(.craie).lineLimit(1); Text(p.enfant ? "Enfant" : " ").font(.caption).foregroundStyle(.secondary) }
                    }.buttonStyle(Enfonce()).accessibilityIdentifier("personne-" + p.nom)
                }
            }.frame(maxWidth: min(560, CGFloat(magasin.personnes.count) * 130))
        }.padding(28).frame(maxWidth: .infinity, maxHeight: .infinity).background { FondLucarne() }
        .sheet(item: $code) { p in CodeView { code = nil; Task { await magasin.choisir(p) } } }
    }
}

/// Les quatre chiffres du code parental. `creer` le demande deux fois.
struct CodeView: View {
    var creer = false
    let bon: () -> Void
    @Environment(\.dismiss) private var fermer
    @State private var v = ""
    @State private var premier: String?
    @State private var mot: String?
    @State private var refus = 0
    var body: some View {
        VStack(spacing: 22) {
            Text(creer ? "Nouveau code parental" : "Code parental").font(.titre(24)).foregroundStyle(.craie)
            HStack(spacing: 16) { ForEach(0..<4, id: \.self) { i in Circle().fill(i < v.count ? Color.paille : .white.opacity(0.18)).frame(width: 15, height: 15) } }.accessibilityElement().accessibilityLabel("\(v.count) chiffres sur 4")
            Text(mot ?? (creer ? "Choisis quatre chiffres" : " ")).font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
            Grid(horizontalSpacing: 20, verticalSpacing: 14) {
                ForEach([["1", "2", "3"], ["4", "5", "6"], ["7", "8", "9"], ["", "0", "⌫"]], id: \.self) { l in
                    GridRow { ForEach(l, id: \.self) { c in
                        Button { toucher(c) } label: { Text(c).font(.title.weight(.semibold)).foregroundStyle(.craie).frame(width: 74, height: 74).background(.white.opacity(c.isEmpty || c == "⌫" ? 0 : 0.10), in: Circle()) }.buttonStyle(Enfonce()).disabled(c.isEmpty).accessibilityLabel(c == "⌫" ? "Effacer" : c)
                    } }
                }
            }
            Button("Annuler") { fermer() }.frame(minHeight: 44)
        }.padding(28).frame(maxWidth: .infinity, maxHeight: .infinity).background(Color.nuit).presentationDetents([.large]).sensoryFeedback(.error, trigger: refus)
    }
    private func toucher(_ c: String) {
        if c == "⌫" { v = String(v.dropLast()); return }
        guard v.count < 4 else { return }; v += c; guard v.count == 4 else { return }
        let x = v
        if creer {
            if premier == nil { premier = x; v = ""; mot = "Encore une fois, pour être sûr" } else if premier == x { CodeParental.poser(x); bon() } else { premier = nil; v = ""; mot = "Les deux codes sont différents. Recommence."; refus += 1 }
        } else if CodeParental.bon(x) { bon() } else { v = ""; refus += 1; let a = CodeParental.attente; mot = a > 0 ? "Trop d'essais. Réessaie dans \(a) secondes." : "Code incorrect" }
    }
}

struct ProfilsView: View {
    @Environment(Magasin.self) private var magasin
    @Environment(Trakt.self) private var trakt
    @State private var fiche: Personne?
    @State private var nouvelle = false
    @State private var code = CodeParental.actif
    @State private var garde: (() -> Void)?
    @State private var creer = false
    var body: some View {
        Form {
            Section {
                ForEach(magasin.personnes) { p in
                    Button { avecCode { fiche = p } } label: {
                        HStack(spacing: 14) { PastillePersonne(personne: p, taille: 38); VStack(alignment: .leading, spacing: 2) { Text(p.nom).foregroundStyle(.craie).fontWeight(.semibold); Text(p.enfant ? "Enfant : catégories jeunesse seulement" : "Ses favoris, ses reprises, ses menus").font(.footnote).foregroundStyle(.craie.opacity(0.6)) }
                            Spacer(); if p.id == magasin.personne.id { Image(systemName: "checkmark").foregroundStyle(Color.paille) } }
                    }.deleteDisabled(p.id.isEmpty)
                }.onDelete { i in let l = i.map { magasin.personnes[$0] }; avecCode { Task { for p in l { await magasin.retirer(p); trakt.oublier(si: p.id) } } } }
                if magasin.personnes.count < Personne.max { Button("Ajouter un profil", systemImage: "plus") { avecCode { nouvelle = true } }.accessibilityIdentifier("ajouter-profil") }
                if magasin.personnes.count > 1 { Button("Changer de profil", systemImage: "person.2") { magasin.demanderQui = true } }
            } header: { Text("Qui regarde") } footer: { Text("Chacun ses favoris, sa liste, ses reprises et ses menus, sur les mêmes serveurs IPTV. Les téléchargements sont partagés. Touche un profil pour le modifier, fais glisser vers la gauche pour le retirer.") }.listRowBackground(Color.carte)
            Section {
                Toggle("Code parental", isOn: Binding(get: { code }, set: { $0 ? (creer = true) : (garde = { CodeParental.poser(nil); code = false }) })).accessibilityIdentifier("code-parental").disabled(code && magasin.personnes.contains(where: \.enfant))
            } footer: { Text(code && magasin.personnes.contains(where: \.enfant) ? "Le code reste nécessaire tant qu'un profil enfant existe." : "Quatre chiffres demandés pour les catégories adultes, pour ajouter un serveur ou modifier les profils, et pour quitter un profil enfant.") }.listRowBackground(Color.carte)
        }
        .scrollContentBackground(.hidden).interrupteurs().barrePleine("Profils")
        .sheet(item: $fiche, onDismiss: { code = CodeParental.actif }) { PersonneView2(personne: $0) }
        .sheet(isPresented: $nouvelle, onDismiss: { code = CodeParental.actif }) { PersonneView2(personne: nil) }
        .sheet(isPresented: $creer) { CodeView(creer: true) { creer = false; code = true } }
        .sheet(isPresented: Binding(get: { garde != nil }, set: { if !$0 { garde = nil } })) { CodeView { let f = garde; garde = nil; DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { f?() } } }
    }
    private func avecCode(_ f: @escaping () -> Void) { if code { garde = f } else { f() } }
}

/// Créer un profil, ou modifier celui-ci.
private struct PersonneView2: View {
    let personne: Personne?
    @Environment(Magasin.self) private var magasin
    @Environment(\.dismiss) private var fermer
    @State private var nom = ""
    @State private var enfant = false
    @State private var couleur = 0
    /// Sans code, l'enfant n'aurait qu'à choisir un autre profil : il se crée ici, une fois.
    @State private var code = false
    var body: some View {
        NavigationStack {
            Form {
                TextField("Prénom", text: $nom).listRowBackground(Color.carte).accessibilityIdentifier("prenom")
                Section("Couleur") { ChoixTeinte(couleur: $couleur) }.listRowBackground(Color.carte)
                if personne?.id != "" { Section { Toggle("Profil enfant", isOn: Binding(get: { enfant }, set: { if $0, !CodeParental.actif { code = true } else { enfant = $0 } })) } footer: { Text("Seulement les catégories jeunesse de ton fournisseur, et pas de réglages. Un code à quatre chiffres garde la sortie.") }.listRowBackground(Color.carte) }
            }
            .scrollContentBackground(.hidden).background(Color.nuit).interrupteurs().navigationTitle(personne == nil ? "Nouveau profil" : "Modifier le profil").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Annuler") { fermer() } }
                ToolbarItem(placement: .confirmationAction) { Button("Enregistrer") { var p = personne ?? .neuve(magasin.personnes, nom, enfant); p.nom = String(nom.trimmingCharacters(in: .whitespaces).prefix(24)); p.enfant = enfant; p.couleur = couleur; magasin.garder(p); fermer() }.disabled(nom.trimmingCharacters(in: .whitespaces).isEmpty) }
            }
        }.presentationDetents([.medium]).sheet(isPresented: $code) { CodeView(creer: true) { code = false; enfant = true } }.onAppear { nom = personne?.nom ?? ""; enfant = personne?.enfant ?? false; couleur = (personne ?? .neuve(magasin.personnes, "", false)).couleur }
    }
}

/// Ce qu'un profil enfant voit à la place des réglages.
struct ReglagesEnfantView: View {
    @Environment(Magasin.self) private var magasin
    var body: some View {
        VStack(spacing: 16) {
            PastillePersonne(personne: magasin.personne, taille: 96); Text(magasin.personne.nom).font(.titre(32)).foregroundStyle(.craie)
            Text("Ce profil ne montre que les programmes pour enfants.").foregroundStyle(.secondary).multilineTextAlignment(.center)
            Button { magasin.demanderQui = true } label: { Text("Changer de profil").fontWeight(.bold).foregroundStyle(Color.nuit).padding(.horizontal, 26).frame(minHeight: 52).background(Color.paille, in: Capsule()) }
        }.padding(30).frame(maxWidth: .infinity, maxHeight: .infinity).barrePleine("")
    }
}

struct MenusView: View {
    @Environment(Magasin.self) private var magasin
    @State private var ajoute: MenuLucarne?
    private var ailleurs: [MenuLucarne] { let b = magasin.barreVisible; return MenuLucarne.allCases.filter { $0 != .recherche && !magasin.menusMasques.contains($0) && !b.contains($0) } }
    private func titre(_ m: MenuLucarne, _ detail: String) -> some View {
        Label { VStack(alignment: .leading, spacing: 2) { Text(m.nom); Text(detail).font(.footnote).foregroundStyle(.secondary) } } icon: { Image(systemName: m.icone).foregroundStyle(Color.paille) }
    }
    private func mettre(_ m: MenuLucarne, aLaPlaceDe x: MenuLucarne? = nil) {
        var l = magasin.barreVisible; if let x, let i = l.firstIndex(of: x) { l[i] = m } else { l.append(m) }; withAnimation { magasin.ranger(barre: l) }
    }
    private var loupe: Bool { !magasin.menusMasques.contains(.recherche) }
    var body: some View {
        let barre = magasin.barreVisible
        List {
            Section {
                ForEach(barre) { m in
                    HStack {
                        titre(m, "Maintiens pour déplacer"); Spacer()
                        Button { withAnimation { magasin.ranger(barre: barre.filter { $0 != m }) } } label: { Image(systemName: "minus.circle.fill").font(.title2).foregroundStyle(Color.alerte).frame(minWidth: 44, minHeight: 44) }.buttonStyle(.borderless).accessibilityLabel("Sortir \(m.nom) de la barre").accessibilityIdentifier("sortir-" + m.rawValue)
                    }
                }.onMove { de, vers in var l = barre; l.move(fromOffsets: de, toOffset: vers); magasin.ranger(barre: l) }
                if barre.isEmpty { Text(loupe ? "Seulement l'accueil et la recherche." : "Seulement l'accueil.").foregroundStyle(.secondary) }
            } header: { Text("Dans la barre du bas") } footer: { Text("\(barre.count) sur \(magasin.places). L'accueil reste à gauche" + (loupe ? ", la recherche à droite." : ".")) }.listRowBackground(Color.carte)
            if !ailleurs.isEmpty {
                Section {
                    ForEach(ailleurs) { m in
                        HStack {
                            titre(m, m.dansDirect ? (barre.contains(.direct) ? "Dans l'onglet Direct" : "Dans Direct, depuis l'accueil") : "Raccourci en haut de l'accueil"); Spacer()
                            Button { if barre.count < magasin.places { mettre(m) } else { ajoute = m } } label: { Image(systemName: "plus.circle.fill").font(.title2).foregroundStyle(Color.menthe).frame(minWidth: 44, minHeight: 44) }.buttonStyle(.borderless).accessibilityLabel("Mettre \(m.nom) dans la barre").accessibilityIdentifier("mettre-" + m.rawValue)
                        }
                    }
                } header: { Text("Accessibles ailleurs") }.listRowBackground(Color.carte)
            }
            Section {
                ForEach(MenuLucarne.allCases) { m in Toggle(isOn: Binding(get: { !magasin.menusMasques.contains(m) }, set: { x in withAnimation { magasin.cacher(m, !x) } })) { titre(m, m.detail) }.accessibilityIdentifier("menu-" + m.rawValue) }
            } header: { Text("Affichés ou masqués") } footer: { Text("Un menu masqué disparaît de partout. L'accueil et les réglages restent toujours là. Chaque profil a ses menus et sa barre.") }.listRowBackground(Color.carte)
        }
        .scrollContentBackground(.hidden).interrupteurs().barrePleine("Menus")
        .confirmationDialog("La barre est pleine", isPresented: Binding(get: { ajoute != nil }, set: { if !$0 { ajoute = nil } }), titleVisibility: .visible, presenting: ajoute) { m in
            ForEach(barre) { x in Button("Remplacer \(x.nom)") { mettre(m, aLaPlaceDe: x) } }
        } message: { m in Text("Quel menu laisse sa place à \(m.nom) ?") }
    }
}

// MARK: plateformes et genres

/// Les plateformes en tuiles, puis une rangée par genre. Rien n'est montré qui ne soit pas au catalogue.
struct RangeesDecouvrir: View {
    @Environment(Magasin.self) private var magasin
    @Environment(\.horizontalSizeClass) private var place
    var body: some View {
        let p = magasin.etageres.filter(\.plateforme)
        if p.count > 1 {
            VStack(alignment: .leading, spacing: 10) {
                Text("Plateformes").titreSection().padding(.horizontal, 18)
                ScrollView(.horizontal) {
                    LazyHStack(spacing: 12) {
                        ForEach(p) { e in
                            NavigationLink(value: Etape.etagere(e.id)) {
                                HStack(spacing: 12) { Affiche(image: e.logo, titre: e.titre, graine: e.titre.count, cote: 54, titreVisible: false).frame(width: 54, height: 54).clipShape(RoundedRectangle(cornerRadius: 13, style: .continuous))
                                    VStack(alignment: .leading, spacing: 2) { Text(e.titre).font(.headline).foregroundStyle(.craie); Text("\(e.oeuvres.count) titres").font(.caption).foregroundStyle(.secondary) } }
                                    .padding(.leading, 10).padding(.trailing, 18).frame(height: 76).surface(18)
                            }.buttonStyle(Enfonce())
                        }
                    }.padding(.horizontal, 18)
                }.scrollIndicators(.hidden)
            }
        }
        ForEach(magasin.etageres.filter { !$0.plateforme }) { e in RangeeOeuvres(titre: e.titre, oeuvres: Array(e.oeuvres.prefix(20)), tout: e.oeuvres.count > 20 ? .etagere(e.id) : nil) }
    }
}
struct EtagereView: View {
    let id: String
    @Environment(Magasin.self) private var magasin
    var body: some View {
        let e = magasin.etageres.first { $0.id == id }
        ScrollView { GrilleOeuvres(oeuvres: e?.oeuvres ?? [], rayon: "etagere-" + id).padding(.horizontal, 14).padding(.bottom, 24) }.barrePleine(e?.titre ?? "")
    }
}

// MARK: la télé depuis l'iPhone

struct OuvrirSurTele: ViewModifier {
    let oeuvre: Oeuvre
    @Environment(Magasin.self) private var magasin
    @Environment(LienTele.self) private var lien
    func body(content: Content) -> some View {
        content.toolbar {
            if let t = lien.reliees.first {
                ToolbarItem(placement: .topBarTrailing) { Button { let n = magasin.version(oeuvre).id, r = oeuvre.estSerie ? "series/\(n)" : "vod/\(n)"; Task { if let e = await lien.commander(t, "ouvrir", r) { magasin.avis = e } } } label: { Image(systemName: "tv") }.accessibilityLabel("Ouvrir sur \(t.nom)") }
            }
        }
    }
}

/// La télécommande de Lucarne sur la télé.
struct ManetteView: View {
    @Environment(Magasin.self) private var magasin
    @Environment(LienTele.self) private var lien
    @State private var choisie: String?
    @State private var mot: String?
    @State private var recherche = ""
    @State private var appuis = 0
    private var tele: LienTele.Tele? { lien.reliees.first { $0.id == choisie } ?? lien.reliees.first }
    var body: some View {
        ScrollView {
            VStack(spacing: 24) {
                if lien.reliees.count > 1 { Picker("Télé", selection: Binding(get: { tele?.id ?? "" }, set: { choisie = $0 })) { ForEach(lien.reliees) { Text($0.nom).tag($0.id) } }.pickerStyle(.segmented) } else if let t = tele { Text(t.nom).font(.headline).foregroundStyle(.secondary) }
                if let mot { Label(mot, systemImage: "exclamationmark.triangle.fill").font(.callout).foregroundStyle(.alerte) }
                ZStack {
                    Circle().fill(Color.carte).overlay { Circle().strokeBorder(.white.opacity(0.10)) }
                    fleche("chevron.up", "Haut", "haut").offset(y: -100); fleche("chevron.down", "Bas", "bas").offset(y: 100)
                    fleche("chevron.left", "Gauche", "gauche").offset(x: -100); fleche("chevron.right", "Droite", "droite").offset(x: 100)
                    Button { toucher("ok") } label: { Text("OK").font(.title2.weight(.bold)).foregroundStyle(Color.nuit).frame(width: 108, height: 108).background(Color.paille, in: Circle()) }.buttonStyle(Enfonce())
                }.frame(width: 286, height: 286)
                HStack(spacing: 12) { bouton("Retour", "arrow.uturn.backward", "retour"); bouton("Menu", "ellipsis", "menu"); bouton("Pause", "playpause.fill", "lecture") }
                HStack(spacing: 12) { bouton("Chaîne −", "minus", "chaine-"); bouton("Chaîne +", "plus", "chaine+") }
                TextField("Chercher sur la télé", text: $recherche).submitLabel(.search).autocorrectionDisabled().padding(.horizontal, 16).frame(minHeight: 52).surface(14)
                    .onSubmit { let q = recherche.trimmingCharacters(in: .whitespaces); guard !q.isEmpty, let t = tele else { return }; Task { mot = await lien.commander(t, "chercher", q); if mot == nil { recherche = "" } } }
            }.padding(.horizontal, 22).padding(.vertical, 12).frame(maxWidth: 480).frame(maxWidth: .infinity)
        }
        .scrollDismissesKeyboard(.interactively).barrePleine("Télécommande").sensoryFeedback(.impact(weight: .light), trigger: appuis).onAppear { lien.guetter(magasin, voulu: true) }
    }
    private func toucher(_ k: String) { appuis += 1; guard let t = tele else { return }; Task { mot = await lien.commander(t, "touche", k) } }
    private func fleche(_ i: String, _ n: String, _ k: String) -> some View { Button { toucher(k) } label: { Image(systemName: i).font(.title2.weight(.bold)).foregroundStyle(.craie.opacity(0.8)).frame(width: 84, height: 84).contentShape(Rectangle()) }.accessibilityLabel(n) }
    private func bouton(_ t: String, _ i: String, _ k: String) -> some View { Button { toucher(k) } label: { Label(t, systemImage: i).font(.subheadline.weight(.semibold)).foregroundStyle(.craie).frame(maxWidth: .infinity, minHeight: 50).surface(15) }.buttonStyle(Enfonce()) }
}

struct TraktView: View {
    @Environment(Trakt.self) private var trakt
    @Environment(Magasin.self) private var magasin
    @State private var client = ""
    @State private var secret = ""
    @State private var attente: Task<Void, Never>?
    var body: some View {
        Form {
            if let c = trakt.code {
                Section { Text(c.code).font(.system(size: 42, weight: .bold, design: .rounded)).foregroundStyle(Color.paille).frame(maxWidth: .infinity).textSelection(.enabled); if let u = URL(string: c.adresse + "/" + c.code) { Link("Valider ce code sur Trakt", destination: u) } } footer: { Text("Reviens ici ensuite, la suite est automatique.") }.listRowBackground(Color.carte)
            } else if trakt.etape == 0 {
                Section {
                    Link("Ouvrir la page de Trakt", destination: Trakt.creer)
                    LabeledContent("Name", value: "Lucarne"); LabeledContent("Redirect uri") { Text("urn:ietf:wg:oauth:2.0:oob").textSelection(.enabled).font(.footnote.monospaced()) }; LabeledContent("Permissions", value: "/scrobble")
                } header: { Text("1. Crée une application gratuite") } footer: { Text("Trakt demande une clé à chacun. Touche l'adresse longtemps pour la copier.") }.listRowBackground(Color.carte)
                Section("2. Colle ses deux clés") {
                    TextField("Client ID", text: $client).textInputAutocapitalization(.never).autocorrectionDisabled(); SecureField("Client Secret", text: $secret)
                    Button("Relier mon compte") { if trakt.cles(client, secret) { client = ""; secret = ""; relier() } }.disabled(client.count < 32 || secret.count < 32)
                }.listRowBackground(Color.carte)
            } else if trakt.etape == 1 {
                Section { Button("Relier mon compte") { relier() }; Button("Changer les clés", role: .destructive) { trakt.oublier(tout: true) } }.listRowBackground(Color.carte)
            } else {
                Section { Label("Ton compte est relié.", systemImage: "checkmark.circle.fill").foregroundStyle(.menthe); Button("Relire maintenant") { lire() }; Button("Ne plus relier", role: .destructive) { trakt.oublier() } } footer: { Text("Les films et les épisodes vus par le profil qui l'a relié sont notés sur Trakt, avec l'endroit où il s'est arrêté. Ceux vus dans une autre appli se cochent ici.") }.listRowBackground(Color.carte)
            }
            if let e = trakt.erreur { Section { Label(e, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.alerte) }.listRowBackground(Color.carte) }
        }.scrollContentBackground(.hidden).barrePleine("Suivi Trakt").onDisappear { attente?.cancel() }
    }
    private func relier() { attente = Task { await trakt.relier(); if trakt.relie { lire() } } }
    private func lire() { Task { if let v = await trakt.vusAilleurs(force: true) { magasin.cocher(films: v.films, episodes: v.episodes) } } }
}
