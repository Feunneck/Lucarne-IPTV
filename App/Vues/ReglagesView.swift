import LocalAuthentication
import SwiftUI

struct ReglagesView: View {
    @Environment(Magasin.self) private var magasin
    @Environment(Rappels.self) private var rappels
    @Environment(MiseAJour.self) private var maj
    @Environment(LienTele.self) private var lien
    @State private var demandeCode: (() -> Void)?
    @State private var passage: String?
    @State private var ajouter = false
    @State private var erreurCompte: String?
    @State private var confirmer = false
    @State private var retirer: Magasin.Profil?
    @State private var cle = ""
    @State private var cleSousTitres = ""
    @State private var essai = false
    @State private var message: String?
    @State private var sauvegarde: URL?
    @State private var importer = false
    @State private var complete = false
    @State private var copier = false
    @State private var relierGoogle = false
    @State private var quitterGoogle = false
    @State private var codeVu = false
    @Environment(SynchroGoogle.self) private var google
    private let fr = Locale(identifier: "fr_FR")

    var body: some View {
        @Bindable var magasin = magasin
        @Bindable var maj = maj
        Form {
            if let v = maj.neuve {
                Section { Link(destination: MiseAJour.page) { Label(v == Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ? "Une mise à jour de Lucarne est disponible" : "Lucarne \(v) est disponible", systemImage: "arrow.down.app.fill") } } footer: { Text("Ouvre la page du projet : télécharge la nouvelle version et installe-la par-dessus, tout est gardé.") }.listRowBackground(Color.carte)
            }
            if let d = magasin.infos?.expiration, d.timeIntervalSinceNow < 15 * 86400 {
                Section { Label("Ton abonnement \(d > .now ? "se termine" : "s'est terminé") le \(d.formatted(.dateTime.day().month(.wide).locale(fr))).", systemImage: "exclamationmark.triangle.fill").foregroundStyle(.alerte) }.listRowBackground(Color.carte)
            }
            if !magasin.demo {
                Section {
                    Button { protege { copier = true } } label: { Titre("Connecter un autre appareil", "qrcode.viewfinder") }.foregroundStyle(.craie).accessibilityIdentifier("connecter-autre")
                    if google.possible {
                        if google.relie {
                            Button { if google.codeVoulu { protege { relierGoogle = true } } else { Task { await google.synchroniser() } } } label: { HStack { Titre(google.adresse ?? "Compte Google", "person.crop.circle.badge.checkmark"); Spacer(); if google.travail { ProgressView() } } }.foregroundStyle(.craie)
                            if google.codeVoulu { Button("Taper le code Lucarne") { protege { relierGoogle = true } } }
                            else { Button { if codeVu { codeVu = false } else { protege { codeVu = true } } } label: { HStack { Titre("Code Lucarne", "key"); Spacer(); Text(codeVu ? google.google.coffret.map { Coffret.lisible($0.code) } ?? "Aucun" : "Afficher").font(.body.monospaced()).foregroundStyle(.secondary) } }.foregroundStyle(.craie) }
                            Button("Ne plus relier Google", role: .destructive) { protege { quitterGoogle = true } }
                        } else { Button { protege { relierGoogle = true } } label: { Titre("Relier mon compte Google", "person.crop.circle") }.foregroundStyle(.craie).accessibilityIdentifier("relier-google") }
                    }
                } header: { Text("Mes appareils") } footer: {
                    if let e = google.erreur { Text(e).foregroundStyle(.alerte) }
                    else if google.relie { Text((google.enfants.isEmpty ? "" : "Crée un code parental (Profils) pour recevoir le profil enfant \(google.enfants.joined(separator: ", ")).\n") + (google.le.map { "À jour : " + $0.formatted(.relative(presentation: .named).locale(fr)) + ". Touche l'adresse pour mettre à jour maintenant." } ?? "Première mise à jour en cours.")) }
                    else { Text(google.possible ? "Lis le QR code d'une télé, d'un Fold, d'un iPad ou d'un ordinateur, et il est prêt. Avec Google, tes comptes, tes favoris et tes reprises te suivent partout, même hors de chez toi." : "Lis le QR code d'une télé, d'un Fold, d'un iPad ou d'un ordinateur : il reçoit ton compte, tes clés et tes favoris.") }
                }.listRowBackground(Color.carte)
            }
            Section("Profils et menus") {
                NavigationLink(value: Etape.profils) { HStack { Titre("Profils", "person.2"); Spacer(); Text(magasin.personne.nom).foregroundStyle(.secondary) } }.accessibilityIdentifier("profils")
                NavigationLink(value: Etape.menus) { HStack { Titre("Menus et barre du bas", "square.grid.3x1.below.line.grid.1x2"); Spacer(); if !magasin.menusMasques.isEmpty { Text("\(magasin.menusMasques.count) masqué\(magasin.menusMasques.count > 1 ? "s" : "")").foregroundStyle(.secondary) } } }.accessibilityIdentifier("menus")
            }.listRowBackground(Color.carte)
            Section {
                Picker(selection: $magasin.langue) { Text("Français").tag("vf"); Text("Version originale").tag("vo") } label: { Titre("Langue", "waveform") }
                Picker(selection: $magasin.sousTitres) { Text("Aucun").tag("non"); Text("Français").tag("fr"); Text("Ceux du film").tag("auto") } label: { Titre("Sous-titres", "captions.bubble") }
                Toggle(isOn: $magasin.autoQualite) { Titre("Qualité automatique du direct", "gauge.with.dots.needle.67percent") }
                Toggle(isOn: $magasin.miniLecteur) { Titre("Continuer en petit à la fermeture", "pip") }
                Toggle(isOn: $magasin.castDirect) { Titre("Chromecast sans l'iPhone", "tv.badge.wifi") }
                Toggle(isOn: $magasin.enchainer) { Titre("Enchaîner les épisodes", "forward.end") }
                Toggle(isOn: $magasin.sauterGeneriques) { Titre("Passer les génériques tout seul", "forward") }
                Toggle(isOn: $magasin.pauseDirect) { Titre("Mettre le direct en pause", "pause.circle") }
                Toggle(isOn: $magasin.zapFavoris) { Titre("Zapper entre mes favoris", "heart") }
                Picker(selection: $magasin.qualite) { Text("Équilibrée").tag("auto"); Text("La meilleure").tag("max"); Text("Économique").tag("eco") } label: { Titre("Qualité des chaînes", "sparkles.tv") }
            } header: { Text("Lecture") } footer: { Text("Équilibrée choisit la Full HD, puis la 4K en secours. En automatique, la qualité baisse si le réseau faiblit et remonte ensuite. Tu peux toujours la changer pendant la lecture.\n« Chromecast sans l'iPhone » : la télé ouvre elle-même l'adresse de ton serveur, avec tes identifiants. À réserver à un Wi-Fi de confiance. AirPlay fonctionne toujours ainsi.") }.listRowBackground(Color.carte)
            Section("Contenu et accueil") {
                NavigationLink(value: Etape.rangees) { Titre("Rangées de l'accueil", "rectangle.grid.1x2") }
                NavigationLink(value: Etape.telechargements) { Titre("Téléchargements", "arrow.down.circle") }
                NavigationLink(value: Etape.siri) { Titre("Siri et Raccourcis", "mic") }
                NavigationLink(value: Etape.widgets) { Titre("Widgets de l'écran d'accueil", "square.grid.2x2") }
                NavigationLink(value: Etape.tele) { Titre("Lucarne sur la télé", "tv") }
                if !lien.reliees.isEmpty { NavigationLink(value: Etape.manette) { Titre("Télécommande de la télé", "appletvremote.gen4") } }
                NavigationLink(value: Etape.trakt) { Titre("Suivi Trakt", "checkmark.seal") }
            }.listRowBackground(Color.carte)
            Section {
                NavigationLink(value: Etape.categories(.direct)) { Titre("Chaînes", "tv") }
                NavigationLink(value: Etape.categories(.films)) { Titre("Films", "film") }
                NavigationLink(value: Etape.categories(.series)) { Titre("Séries", "rectangle.stack") }
                Toggle(isOn: Binding(get: { magasin.adulte }, set: { $0 ? deverrouiller() : magasin.montrerAdulte(false) })) { Titre("Afficher les catégories adultes", "eye") }
            } header: { Text("Catégories affichées") } footer: { Text("Masque les pays et les genres qui ne t'intéressent pas : l'accueil et la recherche n'en tiendront plus compte.") }.listRowBackground(Color.carte)
            if !magasin.demo {
                Section {
                    LabeledContent("Programmes jusqu'au", value: magasin.guideFin.flatMap { $0 > .now ? $0.formatted(.dateTime.weekday(.wide).day().month(.wide).locale(fr)) : nil } ?? "Pas encore téléchargé")
                    if magasin.guideTravail {
                        HStack(spacing: 12) { ProgressView(); Text(magasin.guideEtape ?? "En cours…").monospacedDigit(); Spacer(); Button("Arrêter") { magasin.arreterGuide() }.buttonStyle(.borderless).foregroundStyle(Color.tomate) }
                    } else { Button("Télécharger maintenant") { magasin.demanderGuide() } }
                    Toggle("Wi-Fi seulement", isOn: $magasin.guideWifi)
                    if let m = magasin.guideMessage { Text(m).font(.footnote).foregroundStyle(.alerte) }
                } header: { Text("Guide TV complet") } footer: { Text("Plusieurs jours de programmes gardés sur l'iPhone, remplis une à deux fois par jour. « Télécharger maintenant » utilise aussi la 4G ou la 5G ; le fichier peut peser plus de 50 Mo et prendre plusieurs minutes. Garde Lucarne ouverte pendant ce temps.") }.listRowBackground(Color.carte)
            }
            if !rappels.liste.isEmpty {
                Section("Mes rappels") {
                    ForEach(rappels.liste) { r in
                        VStack(alignment: .leading, spacing: 2) { Text(r.titre).fontWeight(.semibold); Text((r.chaque ? "Chaque semaine · " : "") + (r.date?.formatted(.dateTime.weekday(.wide).day().month().locale(fr)) ?? "") + " · " + r.detail.replacingOccurrences(of: "Dans deux minutes sur ", with: "")).font(.caption).foregroundStyle(.secondary) }
                    }.onDelete { i in i.map { rappels.liste[$0].id }.forEach(rappels.retirer) }
                }.listRowBackground(Color.carte)
            }
            Section {
                if magasin.tmdb == nil {
                    SecureField("Clé d'API TMDB", text: $cle).textInputAutocapitalization(.never).autocorrectionDisabled()
                    Button { Task { essai = true; message = await Tmdb(cle: cle.trimmingCharacters(in: .whitespaces)).essayer(); essai = false; if message == nil { magasin.enregistrerTmdb(cle.trimmingCharacters(in: .whitespaces)); cle = "" } } } label: { HStack { Text("Activer"); if essai { Spacer(); ProgressView() } } }.disabled(cle.count < 20 || essai)
                } else { LabeledContent("TMDB", value: "Activé"); Button("Retirer la clé", role: .destructive) { magasin.enregistrerTmdb(nil) } }
                if let message { Text(message).font(.footnote).foregroundStyle(.alerte) }
            } header: { Text("Fiches enrichies") } footer: { Text("Facultatif : logos, distribution avec photos, sagas et Top 10 de la semaine. La clé est gratuite sur themoviedb.org et reste dans le trousseau. Lucarne utilise l'API TMDB sans être approuvée ni certifiée par TMDB.") }.listRowBackground(Color.carte)
            Section {
                if magasin.openSubtitles == nil {
                    SecureField("Clé d'API OpenSubtitles", text: $cleSousTitres).textInputAutocapitalization(.never).autocorrectionDisabled()
                    Button("Activer") { magasin.enregistrerOpenSubtitles(cleSousTitres.trimmingCharacters(in: .whitespaces)); cleSousTitres = "" }.disabled(cleSousTitres.count < 16)
                } else { LabeledContent("OpenSubtitles", value: "Activé"); Button("Retirer la clé", role: .destructive) { magasin.enregistrerOpenSubtitles(nil) } }
            } header: { Text("Sous-titres en ligne") } footer: { Text("Facultatif : pendant un film ou un épisode, menu « … » puis « Chercher des sous-titres ». La clé est gratuite sur opensubtitles.com et reste dans le trousseau.") }.listRowBackground(Color.carte)
            Section {
                if !magasin.demo || ProcessInfo.processInfo.arguments.contains("-commandes") { Button("Sauvegarde complète avec mot de passe") { complete = true }.accessibilityIdentifier("sauvegarde-complete") }
                if let u = sauvegarde { ShareLink(item: u) { Text("Enregistrer la sauvegarde simple") } } else { Button("Sauvegarde simple, sans identifiants") { sauvegarde = magasin.exporter() } }
                Button("Restaurer une sauvegarde") { importer = true }
            } header: { Text("Sauvegarde") } footer: { Text("La complète contient le serveur, tes identifiants, tes clés, tes favoris, tes reprises et tes réglages. La simple n'a ni identifiants ni clés. Les téléchargements et l'affichage des catégories adultes n'y sont pas.") }.listRowBackground(Color.carte)
            if !magasin.demo {
                Section {
                    ForEach(magasin.profils) { p in
                        let ici = p.id == magasin.profilActif
                        HStack {
                            Button { changer(p) } label: { HStack { VStack(alignment: .leading, spacing: 2) { Text(p.nom).foregroundStyle(Color.craie); Text(ici ? "En service" : "Touche pour y passer").font(.footnote).foregroundStyle(ici ? Color.paille : Color.craie.opacity(0.6)) }; Spacer(); if passage == p.id { ProgressView() } }.contentShape(Rectangle()) }.buttonStyle(.borderless).disabled(passage != nil)
                            Button { protege { retirer = p } } label: { Image(systemName: "trash").foregroundStyle(Color.alerte).frame(minWidth: 44, minHeight: 44) }.buttonStyle(.borderless).disabled(passage != nil).accessibilityLabel("Retirer ce serveur").accessibilityIdentifier("retirer-serveur")
                        }
                    }
                    Button("Ajouter un serveur", systemImage: "plus") { if CodeParental.actif { demandeCode = { ajouter = true } } else { ajouter = true } }.disabled(passage != nil)
                    if let erreurCompte { Text(erreurCompte).font(.footnote).foregroundStyle(.alerte) }
                } header: { Text("Mes serveurs IPTV") } footer: { Text("Autant que tu veux, Xtream ou M3U. Chacun garde ses favoris, sa liste et ses reprises, pour chaque profil.") }.listRowBackground(Color.carte)
            }
            Section("Abonnement et informations") {
                NavigationLink(value: Etape.service) { Titre("État du service", "waveform.path.ecg") }
                LabeledContent { Text(magasin.serveurAffiche) } label: { Titre("Serveur", "server.rack") }
                if let d = magasin.infos?.expiration { LabeledContent { Text(d.formatted(.dateTime.day().month(.wide).year().locale(fr))) } label: { Titre("Expire le", "calendar") } }
                if let m = magasin.infos?.connexionsMax { LabeledContent { Text("\(m)") } label: { Titre("Écrans en même temps", "rectangle.on.rectangle") } }
                LabeledContent { Text(magasin.vitrine.nbPostes.formatted(.number.locale(fr))) } label: { Titre("Chaînes", "tv") }
                LabeledContent { Text(magasin.vitrine.nbFilms.formatted(.number.locale(fr))) } label: { Titre("Films", "film") }
                LabeledContent { Text(magasin.vitrine.nbSeries.formatted(.number.locale(fr))) } label: { Titre("Séries", "rectangle.stack") }
                Button { Task { await magasin.actualiser() } } label: { HStack { Titre("Actualiser le catalogue", "arrow.clockwise"); Spacer(); if magasin.chargement { ProgressView() } } }.disabled(magasin.chargement)
            }.listRowBackground(Color.carte)
            Section {
                Toggle("Prévenir des nouvelles versions", isOn: $maj.active)
                Button(magasin.demo ? "Quitter la démonstration" : "Se déconnecter", role: .destructive) { confirmer = true }
            } footer: { Text("Lucarne ne fournit aucun contenu : elle lit ceux de ton propre abonnement.\nVersion \(Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "") · lecteurs AVPlayer et VLC (VLCKit, licence LGPL 2.1) · génériques : TheIntroDB") }.listRowBackground(Color.carte)
        }
        .scrollContentBackground(.hidden).interrupteurs().barrePleine("Réglages")
        .task { await rappels.actualiser() }
        .sheet(isPresented: Binding(get: { demandeCode != nil }, set: { if !$0 { demandeCode = nil } })) { CodeView { let f = demandeCode; demandeCode = nil; DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { f?() } } }
        .restauration($importer).sheet(isPresented: $complete) { SauvegardeView() }
        .sheet(isPresented: $ajouter) { ConnexionView(ajout: { ajouter = false }).overlay(alignment: .topTrailing) { Button("Fermer") { ajouter = false }.padding(20) } }
        .sheet(isPresented: $copier) { CopierVersView() }.sheet(isPresented: $relierGoogle) { GoogleView { _ in } }
        .confirmationDialog("Ne plus relier Google ?", isPresented: $quitterGoogle, titleVisibility: .visible) {
            Button("Ne plus relier cet iPhone") { Task { await google.oublier(effacer: false) } }
            Button("Ne plus relier, et effacer ce que Google garde", role: .destructive) { Task { await google.oublier(effacer: true) } }
        } message: { Text("Cet iPhone garde tout ce qu'il a.") }
        .confirmationDialog(magasin.demo ? "Quitter la démonstration ?" : "Se déconnecter ?", isPresented: $confirmer, titleVisibility: .visible) {
            Button(magasin.demo ? "Quitter" : "Se déconnecter", role: .destructive) { withAnimation { sortir() } }
        } message: { if !magasin.demo { Text("Ce serveur sera retiré de cet iPhone. Tes favoris et ta liste sont conservés." + (google.relie ? " Google sera délié ici, tes autres appareils ne changent pas." : "")) } }
        .confirmationDialog("Retirer ce serveur ?", isPresented: Binding(get: { retirer != nil }, set: { if !$0 { retirer = nil } }), titleVisibility: .visible, presenting: retirer) { p in
            Button("Retirer", role: .destructive) { enlever(p) }
        } message: { p in Text(avis(p)) }
    }
    /// Ce qui donne accès au compte demande le code parental, s'il y en a un.
    private func protege(_ f: @escaping () -> Void) { if CodeParental.actif { demandeCode = f } else { f() } }
    private func changer(_ p: Magasin.Profil) {
        guard p.id != magasin.profilActif else { return }
        passage = p.id; erreurCompte = nil
        Task { do { try await magasin.passer(p.compte) } catch { erreurCompte = error.localizedDescription }; passage = nil }
    }
    private func enlever(_ p: Magasin.Profil) {
        guard magasin.profils.count > 1 else { withAnimation { sortir() }; return }
        passage = p.id; erreurCompte = nil
        Task { do { try await magasin.retirerServeur(p) } catch { erreurCompte = "L'autre serveur ne répond pas, rien n'a été retiré : " + error.localizedDescription }; passage = nil }
    }
    /// Se déconnecter ne doit rien retirer des autres appareils : Google est délié ici d'abord.
    private func sortir() { if !magasin.demo { google.delierIci() }; magasin.deconnecter() }
    private func avis(_ p: Magasin.Profil) -> String {
        if magasin.profils.count < 2 { return p.nom + "\nC'est ton seul serveur : Lucarne reviendra à l'écran de départ." + (google.relie ? " Google sera délié sur cet iPhone, tes autres appareils ne changent pas." : "") }
        return p.nom + "\n" + (p.id == magasin.profilActif ? "Lucarne passera à un autre de tes serveurs. " : "") + "Ses favoris et ses reprises partent avec lui" + (google.relie ? ", aussi sur tes appareils reliés à Google." : ".")
    }
    private func deverrouiller() {
        if CodeParental.actif { demandeCode = { magasin.montrerAdulte(true) }; return }
        let c = LAContext()
        guard c.canEvaluatePolicy(.deviceOwnerAuthentication, error: nil) else { magasin.montrerAdulte(true); return }
        Task { if (try? await c.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: "Afficher les catégories adultes")) == true { magasin.montrerAdulte(true) } }
    }
}

/// Ligne de réglage avec son icône, toutes alignées.
private struct Titre: View {
    let texte: String, icone: String
    init(_ t: String, _ i: String) { texte = t; icone = i }
    var body: some View { Label { Text(texte) } icon: { Image(systemName: icone).foregroundStyle(Color.paille) } }
}

struct CategoriesView: View {
    let type: TypeContenu
    private var titre: String { switch type { case .direct: "Chaînes"; case .films: "Films"; case .series: "Séries" } }
    @Environment(Magasin.self) private var magasin
    @State private var recherche = ""
    var body: some View {
        let l = magasin.categories(type).filter { (magasin.adulte || !$0.estAdulte) && (recherche.isEmpty || $0.nom.correspond(a: recherche)) }
        List {
            Section {
                HStack {
                    Button(recherche.isEmpty ? "Tout afficher" : "Afficher ces résultats") { magasin.masquer(type, l, false) }
                    Spacer()
                    Button(recherche.isEmpty ? "Tout masquer" : "Masquer ces résultats") { magasin.masquer(type, l, true) }
                }.buttonStyle(.borderless)
            }.listRowBackground(Color.carte)
            Section { ForEach(l) { c in Toggle(c.nom, isOn: Binding(get: { !magasin.estMasquee(type, c) }, set: { magasin.masquer(type, [c], !$0) })) } }.listRowBackground(Color.carte)
        }
        .searchable(text: $recherche, placement: .navigationBarDrawer(displayMode: .always), prompt: "FR, sport, cinéma…").autocorrectionDisabled()
        .scrollContentBackground(.hidden).background { FondLucarne() }.interrupteurs().barrePleine(titre)
    }
}

struct RangeesView: View {
    @Environment(Magasin.self) private var magasin
    var body: some View {
        List {
            Section {
                ForEach(magasin.rangees) { r in
                    Toggle(r.genre.nom, isOn: Binding(get: { r.visible }, set: { v in magasin.ranger(magasin.rangees.map { $0.genre == r.genre ? Rangee(genre: r.genre, visible: v) : $0 }) }))
                }.onMove { de, vers in var l = magasin.rangees; l.move(fromOffsets: de, toOffset: vers); magasin.ranger(l) }
            } footer: { Text("Fais glisser pour changer l'ordre.") }.listRowBackground(Color.carte)
            Button("Rétablir l'ordre d'origine") { magasin.ranger(Rangee.lire(nil)) }.listRowBackground(Color.carte)
        }
        .environment(\.editMode, .constant(.active)).scrollContentBackground(.hidden).interrupteurs().barrePleine("Accueil")
    }
}

/// Internet, serveur, abonnement : dit d'où vient une panne.
struct ServiceView: View {
    @Environment(Magasin.self) private var magasin
    @State private var internet: Bool?
    @State private var serveur: String?
    @State private var bon: Bool?
    @State private var infos: InfosCompte?
    @State private var delai = 0
    var body: some View {
        Form {
            Section {
                ligne("Internet", internet, internet == false ? "Pas de connexion" : "Connecté")
                ligne("Serveur", bon, bon == true ? "Répond en \(delai) ms" : serveur ?? "")
                if let i = infos {
                    if let e = i.expiration { ligne("Abonnement", e > .now, (e > .now ? "Jusqu'au " : "Expiré le ") + e.formatted(.dateTime.day().month().year().locale(Locale(identifier: "fr_FR")))) }
                    if let a = i.connexionsActives, let m = i.connexionsMax { ligne("Écrans utilisés", a < max(m, 1), "\(a) sur \(m)") }
                }
            } footer: { if let i = infos, let a = i.connexionsActives, let m = i.connexionsMax, a >= m, m > 0 { Text("Tous tes écrans sont pris : arrête la lecture sur un autre appareil si une chaîne refuse de démarrer.") } }.listRowBackground(Color.carte)
            Button("Vérifier à nouveau") { Task { await verifier() } }.listRowBackground(Color.carte)
        }
        .scrollContentBackground(.hidden).barrePleine("État du service").task { await verifier() }
    }
    private func ligne(_ n: String, _ ok: Bool?, _ t: String) -> some View {
        LabeledContent { HStack { if ok == nil { ProgressView() } else { Text(t).multilineTextAlignment(.trailing); Image(systemName: ok! ? "checkmark.circle.fill" : "exclamationmark.triangle.fill").foregroundStyle(ok! ? .menthe : .alerte) } } } label: { Text(n) }
    }
    private func verifier() async {
        internet = nil; bon = nil; infos = nil
        var r = URLRequest(url: URL(string: "https://www.apple.com/library/test/success.html")!, cachePolicy: .reloadIgnoringLocalCacheData); r.timeoutInterval = 8
        internet = (try? await URLSession.shared.data(for: r)) != nil
        let t = Date.now
        do { infos = try await magasin.source?.infos(); delai = Int(Date.now.timeIntervalSince(t) * 1000); bon = true } catch { serveur = error.localizedDescription; bon = false }
    }
}
