import AVKit
import MediaPlayer
import Network
import Observation
import UIKit

@MainActor @Observable
final class Lecteur {
    enum Etat: Equatable { case attente, lecture, pause, fini, erreur(String) }

    private(set) var etat: Etat = .attente { didSet { if etat != oldValue { veiller() } } }
    /// Ce qui se passe pendant l'attente : « Connexion perdue… », « Essai en HD… ».
    private(set) var info: String?
    private(set) var media: Media?
    private(set) var flux: Flux?
    private(set) var moteur: (any Moteur)?
    private(set) var position = 0.0
    private(set) var duree: Double?
    private(set) var pistesAudio: [Piste] = []
    private(set) var pistesTexte: [Piste] = []
    private(set) var audioChoisi: Int?
    private(set) var texteChoisi: Int?
    private(set) var rythme: Float = 1
    private(set) var finMinuteur: Date?
    var remplir = false { didSet { moteur?.remplir(remplir) } }
    /// L'écran du lecteur est affiché (la lecture peut continuer sans lui, dans la petite fenêtre).
    var presente = false
    /// L'écran du lecteur est encore visible, même en train de se ranger : il garde l'image jusqu'au bout.
    var ecran = false
    /// La lecture continue en petit, au-dessus des onglets.
    /// L'épisode suivant a été refusé : fermer l'écran ne doit pas le lancer.
    @ObservationIgnored var suiteAnnulee = false
    /// L'image est sur un appareil AirPlay : l'iPhone n'a rien à montrer.
    private(set) var exterieur = false
    var mini: Bool { media != nil && !presente && !pip.actif }
    func reduire() { noterPosition(); moteur?.remplir(false); presente = false }
    func rouvrir() { presente = true; if discret { reprendre() } }
    func agrandi() { ecran = true; moteur?.remplir(remplir) }
    @ObservationIgnored private var pleinAvant = true
    @ObservationIgnored private var rendue = false
    let pip = ImageDansImage()

    @ObservationIgnored var noter: ((Media, Double, Double) -> Void)?
    /// Façons de lire encore à essayer, la prochaine en tête.
    @ObservationIgnored private var file: [Flux] = []
    /// L'automatique ajuste la qualité du direct ; la qualité choisie reste son plafond.
    private(set) var auto = false
    @ObservationIgnored var autoVoulue: () -> Bool = { true }
    @ObservationIgnored var langue: () -> (audio: String, texte: String) = { ("vf", "non") }
    @ObservationIgnored private var qualite = AutoQualite(0)
    @ObservationIgnored private var plafond = 0
    @ObservationIgnored private var tic = 0
    @ObservationIgnored private var relances = 0
    @ObservationIgnored private var aLu = false
    @ObservationIgnored private var dernierMotif: String?
    @ObservationIgnored private var depart = 0.0
    @ObservationIgnored private var horloge: Task<Void, Never>?
    @ObservationIgnored private var garde: Task<Void, Never>?
    @ObservationIgnored private var suite: Task<Void, Never>?
    @ObservationIgnored private var minuteur: Task<Void, Never>?
    @ObservationIgnored private var derniereNote = 0.0
    @ObservationIgnored private var ferme = -10.0
    /// Ce que les lectures passées ont appris sur ce fournisseur.
    @ObservationIgnored private var memoire = Rythme()
    @ObservationIgnored private var express = false
    /// Départ rapide du lecteur d'Apple ; abandonné pour la session si la connexion ne suit pas.
    @ObservationIgnored private var elance = true
    @ObservationIgnored private var ouvertA = 0.0
    @ObservationIgnored private var demande = 0.0
    /// Temps entre la demande d'une chaîne et sa première image.
    private(set) var delais: [Double] = []
    @ObservationIgnored private var chrono: Task<Void, Never>?
    @ObservationIgnored private let reseau = NWPathMonitor()
    @ObservationIgnored private var enLigne = true
    @ObservationIgnored private var attendReseau = false
    @ObservationIgnored private var suspendu = false
    @ObservationIgnored private var interrompu = false
    @ObservationIgnored private var demarre = false
    /// La chaîne envoie du son sans image, et plus aucun secours n'est disponible.
    private(set) var sansImage = false
    @ObservationIgnored private var imageVue = false
    @ObservationIgnored private var aveugle = 0
    @ObservationIgnored private var sansPiste = 0
    @ObservationIgnored private var aProuver: Int?
    /// Ce qui a été essayé, sans adresse ni identifiant, pour comprendre une chaîne qui résiste.
    private(set) var journal: [String] = []
    private static let cleVLC = "chainesVLC"
    private var chainesVLC: [Int] { UserDefaults.standard.array(forKey: Self.cleVLC) as? [Int] ?? [] }
    /// Qui a fini par montrer l'image, chaîne après chaîne : « a » pour Apple, « v » pour VLC. Oublié chaque semaine.
    private static let cleGagnants = "lecteursGagnants"
    static func toujoursVLC(_ s: String, depuis t: Date, a: Date = .now) -> Bool { a.timeIntervalSince(t) < 7 * 86400 && s.count >= 5 && s.suffix(5).filter { $0 == "v" }.count >= 4 }
    private func gagnant(_ c: String) {
        let d = UserDefaults.standard, t = d.object(forKey: Self.cleGagnants + ".date") as? Date ?? .distantPast
        if t.timeIntervalSinceNow < -7 * 86400 { d.set(Date.now, forKey: Self.cleGagnants + ".date"); d.set(c, forKey: Self.cleGagnants) }
        else { d.set(String(((d.string(forKey: Self.cleGagnants) ?? "") + c).suffix(5)), forKey: Self.cleGagnants) }
    }
    /// Chez certains fournisseurs, aucune chaîne ne passe par le lecteur d'Apple : inutile de le découvrir à chaque nouvelle chaîne.
    private var fournisseurVLC: Bool { let d = UserDefaults.standard; return Self.toujoursVLC(d.string(forKey: Self.cleGagnants) ?? "", depuis: d.object(forKey: Self.cleGagnants + ".date") as? Date ?? .distantPast) }
    static func oublierFournisseur() { for k in [cleGagnants, cleGagnants + ".date", cleVLC] { UserDefaults.standard.removeObject(forKey: k) } }
    /// Une chaîne que le lecteur d'Apple ne sait pas afficher commence directement par VLC.
    private func ordonner(_ l: [Flux]) -> [Flux] {
        let v = Set(chainesVLC), q4 = memoire.quatreKVLC, tout = fournisseurVLC
        guard !v.isEmpty || q4 || tout else { return l }
        var r: [Flux] = [], i = 0
        while i < l.count {
            var j = i
            while j < l.count, l[j].chaine == l[i].chaine { j += 1 }
            let g = l[i..<j]
            r += l[i].chaine.map(v.contains) == true || tout && l[i].chaine != nil || q4 && l[i].qualite == "4K" && l[i].chaine != nil ? g.filter { $0.moteur == .vlc } + g.filter { $0.moteur != .vlc } : Array(g)
            i = j
        }
        return r
    }
    private func noterJournal(_ t: String) {
        guard let f = flux else { return }
        let nom = "\(f.qualite ?? "Standard") · \(f.moteur == .natif ? "Apple" : "VLC") · \(f.format == .hls ? "HLS" : f.format == .ts ? "TS" : f.url.isFileURL ? "fichier local" : "fichier") : \(t)"
        if journal.last != nom { journal = journal.suffix(30) + [nom] }
    }
    /// Du son mais pas d'image : on change de lecteur, sans insister trois fois sur le même.
    private func voirImage(_ m: any Moteur) {
        if m.image {
            if !imageVue {
                imageVue = true; sansImage = false
                if let f = flux, f.qualite == "4K", let c = f.chaine, f.moteur == .natif || c == aProuver { memoire.noter4K(c, apple: f.moteur == .natif) }
                if media?.enDirect == true, flux?.moteur == .natif, flux?.qualite != "4K" { gagnant("a") }
                // VLC affiche ce qu'Apple ne montrait pas : la prochaine fois, on commence par lui.
                if flux?.moteur == .vlc, let c = aProuver, c == flux?.chaine { if flux?.qualite != "4K" { gagnant("v") }; UserDefaults.standard.set(Array(([c] + chainesVLC.filter { $0 != c }).prefix(400)), forKey: Self.cleVLC); aProuver = nil }
                let d = m.definition; noterJournal("image affichée" + (d.width > 0 ? " en \(Int(d.width)) × \(Int(d.height))" : "")) }
            return
        }
        guard !imageVue, !enDiffere, !sansImage, UIApplication.shared.applicationState == .active else { return }
        aveugle += 1
        sansPiste = m.sansPisteVideo ? sansPiste + 1 : 0
        // Aucune piste vidéo dans ce que le lecteur d'Apple a compris : la réponse est déjà connue.
        guard aveugle >= (flux?.moteur == .natif ? (sansPiste >= 4 ? 4 : 10) : 16), let f = flux else { return }
        noterJournal("du son, mais aucune image")
        if f.moteur == .natif {
            aProuver = f.chaine
            // VLC sait souvent lire la même adresse, si l'autre format n'est pas fourni.
            if f.format == .hls { file.insert(Flux(url: f.url, moteur: .vlc, format: .hls, qualite: f.qualite, chaine: f.chaine), at: min(2, file.count)) }
        }
        guard file.count > 1 else { sansImage = true; return }
        if media?.enDirect != true { depart = position }
        couper()
        file.removeFirst(); aLu = false; relances = 0
        etat = .attente; info = "Pas d'image, autre essai…"
        bientot(0.6)
    }
    @ObservationIgnored private var sain = 0
    @ObservationIgnored private var finCourte = -100.0
    /// Pistes choisies à la main, retrouvées par leur nom après une relance.
    @ObservationIgnored private var audioVoulu: String?
    @ObservationIgnored private var texteVoulu: String??
    @ObservationIgnored private var affiche: MPMediaItemArtwork?

    // Pause du direct.
    /// Le direct est en pause ou lu en différé : `duree` est alors ce qui est déjà enregistré.
    private(set) var enDiffere = false
    /// En pause sans image : l'enregistreur a pris la place du lecteur.
    var pauseEnregistree: Bool { enDiffere && moteur == nil && etat == .pause }
    @ObservationIgnored private var differe: Enregistreur?
    @ObservationIgnored private var retard = 0.0
    @ObservationIgnored private let veilleuse = Veilleuse()
    @ObservationIgnored var pauseVoulue: () -> Bool = { true }

    // Enregistrement du direct.
    struct Prise: Equatable { let titre: String; let debut: Date; let fin: Date? }
    /// On regarde ce que l'iPhone enregistre, à quelques secondes du direct : l'abonnement n'a souvent qu'une connexion.
    private(set) var prise: Prise?
    /// Le lecteur est fermé, l'enregistrement continue sans image ni son. Le rouvrir ramène près du direct.
    private(set) var discret = false
    /// Reçoit le dossier d'un enregistrement terminé, quelle que soit la façon dont il s'est arrêté.
    @ObservationIgnored var livrer: (URL) -> Void = { _ in }
    @ObservationIgnored private var reprisesDiffere = 0
    private var copiable: Flux? { media?.flux.first { $0.chaine == flux?.chaine && $0.format == .hls } }
    var enregistrable: Bool { media?.enDirect == true && copiable != nil && !pip.actif && !exterieur && (etat == .lecture || enDiffere) }

    // Sous-titres ajoutés par Lucarne.
    private(set) var repliques: [Replique] = []
    private(set) var decalage = 0.0
    // Génériques.
    private(set) var passage: Passage?
    @ObservationIgnored private var passages: [Passage] = []
    @ObservationIgnored private var passagesDemandes = false
    @ObservationIgnored var chercherPassages: (Media, Double) async -> [Passage] = { _, _ in [] }
    @ObservationIgnored var sauterSeul: () -> Bool = { false }
    /// Une lecture par internet va commencer : rend vrai si un téléchargement a dû être coupé.
    @ObservationIgnored var avantReseau: () -> Bool = { false }

    init() {
        // La petite fenêtre rend la lecture à l'endroit d'où elle vient : plein écran ou mini-lecteur.
        pip.ouverte = { [weak self] in if let s = self { s.pleinAvant = s.presente; s.rendue = false } }
        pip.restaurer = { [weak self] in if let s = self { s.rendue = true; if s.pleinAvant { s.presente = true } } }
        pip.fermee = { [weak self] in if let s = self { if !s.presente, !s.rendue { s.fermer() }; s.rendue = false } }
        brancherTelecommande()
        ecouterTelephone()
    }

    // MARK: réseau, appels, arrière-plan

    private func ecouterTelephone() {
        reseau.pathUpdateHandler = { [weak self] p in
            let oui = p.status != .unsatisfied
            DispatchQueue.main.async { MainActor.assumeIsolated {
                guard let self else { return }
                self.enLigne = oui
                if oui, self.attendReseau { self.attendReseau = false; self.info = nil; self.reessayer() }
            } }
        }
        reseau.start(queue: DispatchQueue(label: "io.aura.lecteur.reseau"))
        func sur(_ n: Notification.Name, _ f: @escaping @MainActor (Lecteur, Notification) -> Void) {
            NotificationCenter.default.addObserver(forName: n, object: nil, queue: .main) { [weak self] x in MainActor.assumeIsolated { if let self { f(self, x) } } }
        }
        sur(AVAudioSession.interruptionNotification) { l, n in
            guard l.media != nil, let t = n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt else { return }
            // L'appel a coupé le silence qui laisse l'enregistrement du direct continuer.
            if l.enDiffere, t == AVAudioSession.InterruptionType.ended.rawValue { l.veilleuse.eteindre(); l.veilleuse.allumer() }
            if l.discret { return }
            if t == AVAudioSession.InterruptionType.began.rawValue { l.demande = 0; l.interrompu = l.etat == .lecture || l.etat == .attente
                // Appel pendant le chargement : on coupe, sinon tous les secours s'épuisent pendant la conversation.
                if l.aLu { l.moteur?.pause() } else { l.couper() }
            }
            else if l.interrompu {
                l.interrompu = false
                let o = AVAudioSession.InterruptionOptions(rawValue: n.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0)
                if o.contains(.shouldResume) { try? AVAudioSession.sharedInstance().setActive(true) }
                if l.moteur == nil { if l.enDiffere { l.reprendreDiffere() } else if !l.attendReseau { l.etat = .attente; l.bientot() } } else if o.contains(.shouldResume) { l.moteur?.lire() }
            }
        }
        // Casque débranché : le film ne continue pas sur le haut-parleur.
        sur(AVAudioSession.routeChangeNotification) { l, n in
            if n.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue, l.etat == .lecture { l.moteur?.pause() }
        }
        sur(UIApplication.didEnterBackgroundNotification) { l, _ in
            l.noterPosition(); l.demande = 0
            if l.enDiffere { l.moteur?.pause(); return }
            // VLC n'a pas de petite fenêtre : écran verrouillé, il garderait la connexion pour rien.
            guard l.moteur is MoteurVLC, l.etat == .lecture || l.etat == .attente else { return }
            if l.media?.enDirect == true { l.suspendu = true; l.couper(); l.etat = .attente } else { l.moteur?.pause() }
        }
        sur(UIApplication.willEnterForegroundNotification) { l, _ in if l.suspendu { l.suspendu = false; l.bientot() } }
    }
    /// L'écran ne reste allumé que pendant la lecture.
    private func veiller() { UIApplication.shared.isIdleTimerDisabled = media != nil && (etat == .lecture || etat == .attente) }

    var enLecture: Bool { etat == .lecture || etat == .pause }

    // MARK: ouvrir, changer, fermer

    func ouvrir(_ m: Media, a position: Double = 0, reduit: Bool = false) {
        let zappe = media != nil
        suiteAnnulee = false
        chronoZero(); memoire.zap(Self.temps)
        liberer()
        // Zapper vite relance l'attente : seule la dernière chaîne demandée est ouverte.
        if zappe { ferme = Self.temps }
        if m.flux.first?.url.isFileURL == false, avantReseau() { ferme = Self.temps + 0.3 }
        passages = []; passage = nil; passagesDemandes = false
        (repliques, decalage) = RangementSousTitres.lire(m.id)
        finCourte = -100; sain = 0
        attendReseau = false; suspendu = false; info = nil; audioVoulu = nil; texteVoulu = nil; affiche = nil
        media = m; journal = []; file = ordonner(m.flux); flux = nil; relances = 0; qualite = AutoQualite(Self.temps); auto = m.enDirect && autoVoulue(); plafond = paliers.firstIndex { $0.id == m.flux.first?.chaine } ?? 0; aLu = false; dernierMotif = nil; depart = position; self.position = position; duree = nil; rythme = 1; derniereNote = position
        pistesAudio = []; pistesTexte = []
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
        try? AVAudioSession.sharedInstance().setActive(true)
        if !reduit { presente = true }
        etat = .attente; veiller()
        bientot(); chargerAffiche(m)
    }
    /// Même contenu, mieux connu : la suite des épisodes arrive après le début de la lecture.
    func completer(_ m: Media) { if media?.id == m.id, media != m { media = m; annoncer() } }
    /// Ferme le lecteur. Un enregistrement en cours va jusqu'au bout : seules l'image et le son s'arrêtent.
    func fermer() {
        guard prise != nil, enDiffere, let e = differe, !e.arrete else { arreter(); return }
        presente = false
        if discret { return }
        discret = true; couper(); etat = .pause; info = nil; duree = nil; veiller()
        // Fermé juste après avoir lancé l'enregistrement : la copie n'a peut-être pas encore commencé.
        suite = Task {
            for _ in 0..<30 where MoteurVLC.arrets > 0 && !Task.isCancelled { try? await Task.sleep(for: .milliseconds(100)) }
            if !Task.isCancelled { e.demarrer() }
        }
        demarrerHorloge()
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
    }
    /// Coupe le flux tout de suite : l'abonnement n'accepte souvent qu'une connexion.
    func arreter() {
        liberer()
        media = nil; flux = nil; etat = .attente; presente = false; attendReseau = false; suspendu = false; info = nil
        minuteur?.cancel(); finMinuteur = nil; veiller()
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
    }
    private func liberer() {
        noterPosition()
        couper(); terminerDiffere()
    }
    private func couper() {
        for t in [horloge, garde, suite, chrono] { t?.cancel() }
        pip.debrancher()
        if let m = moteur { m.fermer(); moteur = nil; ferme = Self.temps }
    }
    /// Laisse au serveur le temps de libérer la connexion précédente : beaucoup d'abonnements n'en acceptent qu'une.
    /// Ce délai évite aussi d'ouvrir cinq chaînes quand on zappe cinq fois de suite.
    private func bientot(_ delai: Double? = nil) {
        let delai = delai ?? (media?.enDirect == true ? memoire.delai(Self.temps) : Rythme.prudent)
        express = delai < Rythme.prudent && Self.temps - ferme < 1
        suite?.cancel()
        suite = Task { [weak self] in
            let reste = delai - (Self.temps - (self?.ferme ?? 0))
            if reste > 0 { try? await Task.sleep(for: .seconds(reste)) }
            for _ in 0..<30 where MoteurVLC.arrets > 0 && !Task.isCancelled { try? await Task.sleep(for: .milliseconds(100)) }
            if !Task.isCancelled { self?.lancer() }
        }
    }

    /// Un seul écran par abonnement : quand rien ne démarre, un autre appareil en lecture est la première cause.
    @ObservationIgnored var diagnostiquer: () async -> (texte: String, sur: Bool)? = { nil }
    private func expliquer() {
        guard let id = media?.id, flux?.url.isFileURL == false else { return }
        Task { [weak self] in
            // Le serveur compte encore notre propre essai pendant un instant.
            // Deux réponses pleines à dix secondes d'écart : c'est bien quelqu'un d'autre.
            try? await Task.sleep(for: .seconds(1))
            guard let self, case .erreur = self.etat, self.media?.id == id, let d = await self.diagnostiquer(), case .erreur = self.etat, self.media?.id == id else { return }
            // Compte expiré ou refusé : rien à revérifier.
            if d.sur { self.etat = .erreur(d.texte); return }
            try? await Task.sleep(for: .seconds(10))
            guard case .erreur = self.etat, self.media?.id == id, let t = await self.diagnostiquer()?.texte else { return }
            if case .erreur = self.etat, self.media?.id == id { self.etat = .erreur(t) }
        }
    }
    /// Un nouveau départ demandé à la main : le chrono repart.
    private func chronoZero() { demande = Self.temps; attendu = 0; rates = 0; reste = [] }
    /// Au-delà, on le dit au lieu de faire patienter ; « Réessayer » continue avec les versions pas encore tentées.
    @ObservationIgnored var patience = 40.0
    /// Temps passé sur des versions muettes ; une coupure du réseau ou une pause ne compte pas.
    @ObservationIgnored private var attendu = 0.0
    @ObservationIgnored private var rates = 0
    @ObservationIgnored private(set) var reste: [Flux] = []
    /// Deux versions muettes de suite : si le compte est expiré ou refusé, inutile d'essayer les autres.
    private func verifierCompte() {
        guard let id = media?.id, flux?.url.isFileURL == false else { return }
        Task { [weak self] in
            guard let self, let d = await self.diagnostiquer(), d.sur, self.media?.id == id, !self.aLu, self.etat == .attente, !self.attendReseau else { return }
            self.couper(); self.info = nil; self.etat = .erreur(d.texte); self.annoncer()
        }
    }
    private func bientotApresCoupure() { ferme = Self.temps; etat = .attente; bientot(0.7) }
    private func lancer() {
        guard media != nil, let f = file.first else {
            info = nil
            etat = .erreur(dernierMotif ?? (media?.enDirect == false ? "Ce contenu ne répond pas pour le moment." : "Cette chaîne ne répond pas pour le moment."))
            expliquer()
            return
        }
        // Le fichier local ne marche pas : on passe par le serveur, donc plus de téléchargement en même temps.
        if !f.url.isFileURL, avantReseau() { bientotApresCoupure(); return }
        flux = f; etat = .attente; langueReglee = false; demarre = false; sain = 0; imageVue = false; aveugle = 0; sansPiste = 0; sansImage = false
        let m: any Moteur = f.moteur == .natif ? MoteurApple() : MoteurVLC()
        if media?.enDirect == true { (m as? MoteurApple)?.rapide = elance; (m as? MoteurVLC)?.direct = true }
        (m as? MoteurApple)?.soigne = f.format == .hls
        moteur = m; ouvertA = Self.temps
        m.evenement = { [weak self, weak m] e in if let self, let m, m === self.moteur { self.recevoir(e) } }
        if let a = m as? MoteurApple { pip.brancher(a.vueApple.couche) }
        m.remplir(remplir && presente)
        m.ouvrir(f.url, a: depart)
        surveiller(f.moteur == .natif ? 10 : 15)
        demarrerHorloge(); chronometrer(m)
        annoncer()
    }

    private func chronometrer(_ m: any Moteur) {
        chrono?.cancel()
        guard demande > 0 else { return }
        chrono = Task { [weak self, weak m] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(100))
                guard let self, let m, m === self.moteur, !Task.isCancelled else { return }
                guard m.image, self.etat == .lecture else { continue }
                self.delais = self.delais.suffix(19) + [Self.temps - self.demande]; self.demande = 0
                return
            }
        }
    }
    private func recevoir(_ e: EvenementMoteur) {
        if case .erreur = etat { return }
        switch e {
        case .lecture:
            garde?.cancel(); qualite.pret(Self.temps)
            if !aLu { memoire.reussite() }
            aLu = true; info = nil; attendReseau = false
            // Une relance retrouve la langue, les sous-titres et la vitesse choisis.
            if !demarre { demarre = true; lirePistes(); if rythme != 1 { moteur?.vitesse(rythme) } }
            etat = .lecture
        case .attente:
            // VLC manque d'avance : les prochaines ouvertures en garderont davantage.
            if etat == .lecture, sain > 4, !enDiffere, let v = moteur as? MoteurVLC, v.direct { MoteurVLC.avanceDirect = 1500 }
            etat = .attente; if aLu { qualite.tampon(Self.temps); surveiller(25) }
        case .pause: if aLu, etat != .fini { etat = .pause; garde?.cancel(); noterPosition() }
        case .fin:
            // Un direct ne se termine pas : c'est une coupure.
            if media?.enDirect == true { echec(nil) }
            // Coupé loin de la fin : le serveur a lâché, l'épisode n'est pas terminé.
            else if let d = duree, d - position > max(45, d * 0.03), abs(position - finCourte) > 5 { finCourte = position; echec(nil) }
            else { etat = .fini; if let d = duree { position = d }; noterPosition() }
        case .echec(let motif): echec(motif)
        case .pistes: lirePistes()
        }
        annoncer()
    }
    /// Sans image au bout du délai, on passe à la suite plutôt que de laisser tourner la roue.
    private func surveiller(_ s: Double) {
        garde?.cancel()
        garde = Task { [weak self] in
            try? await Task.sleep(for: .seconds(s))
            // La lecture a commencé, l'image arrive : un dernier délai plutôt que de changer de flux.
            if !Task.isCancelled, self?.moteur?.amorceEnCours == true { try? await Task.sleep(for: .seconds(7)) }
            if !Task.isCancelled { self?.garde = nil; self?.noterJournal("aucune réponse en \(Int(s)) s"); self?.echec(nil) }
        }
    }
    private func echec(_ motif: String?) {
        // Le différé est arrivé au bout, ou n'a pas marché : on revient au direct sans rien demander.
        // Pendant un enregistrement, un accroc de lecture ne doit pas arrêter la copie : on se remet simplement à la regarder.
        if enDiffere, prise != nil, let e = differe, !e.arrete, reprisesDiffere < 6 {
            reprisesDiffere += 1
            let p = position
            couper(); etat = .attente; info = "Reconnexion…"; demarrerHorloge()
            suite = Task { [weak self] in
                try? await Task.sleep(for: .seconds(3))
                guard !Task.isCancelled, let u = await e.adresse(), !Task.isCancelled, let self, self.differe === e else { return }
                self.lancerDiffere(u, a: max(0, min(p, e.duree - 12)))
            }
            return
        }
        if enDiffere {
            let vide = prise != nil && differe?.pret != true
            couper(); terminerDiffere(); etat = .attente; info = vide ? "L'enregistrement n'a pas pu démarrer. Retour au direct…" : "Retour au direct…"; bientot(0.6); return
        }
        if let motif { dernierMotif = motif; noterJournal(motif) } else if garde?.isCancelled == false, moteur != nil { noterJournal("arrêt du flux") }
        if media?.enDirect != true, aLu { depart = position }
        couper()
        // Hors ligne, rien ne sert d'épuiser les secours : on reprend au même endroit quand le réseau revient.
        // Un fichier téléchargé n'attend rien du réseau : hors ligne, on le dit plutôt que de promettre une reprise.
        let local = flux?.url.isFileURL == true
        if !enLigne, local {
            file = Array(file.prefix(1)) + file.dropFirst().filter { $0.url.isFileURL }
            if file.count < 2, !aLu || relances >= 3 { info = nil; etat = .erreur("Ce téléchargement ne s'ouvre pas. Supprime-le, puis relance-le quand tu auras du réseau."); annoncer(); return }
        }
        guard enLigne || local else { attendReseau = true; etat = .attente; info = "Connexion perdue. Reprise automatique…"; return }
        // Un flux qui marchait mérite trois relances avant de changer de qualité.
        if aLu, relances < 3 { relances += 1 }
        // Ouverte juste après la précédente : le serveur comptait peut-être encore l'ancienne connexion. On lui laisse le temps, une fois.
        else if !aLu, express, media?.enDirect == true { memoire.soupconner(); express = false; bientotApresCoupure(); return }
        else {
            // Le second essai, sans se presser, rate aussi : la vitesse n'y était pour rien.
            if !aLu { memoire.innocenter(); express = false }
            if !file.isEmpty { file.removeFirst() }
            if aLu { attendu = 0; rates = 0 } else { attendu += min(Self.temps - ouvertA, 25); rates += 1; if rates == 2 { verifierCompte() } }
            aLu = false; relances = 0
            if !file.isEmpty, attendu > patience { reste = file; file = [] } }
        etat = .attente
        if relances > 0 { info = "Reconnexion…" }
        else if let q = file.first?.qualite, q != flux?.qualite { info = "Essai en \(q)…" }
        else if !file.isEmpty { info = "Autre essai…" }
        bientot(relances > 1 ? Double(relances) * 1.5 : 0.6)
    }
    func reessayer() {
        couper(); terminerDiffere()
        // Reprend par la version en cours si elle avait marché, sinon depuis le début de la liste.
        let l = media?.flux ?? [], suivants = reste; chronoZero()
        file = aLu && imageVue ? l.filter { $0.chaine == flux?.chaine && $0.moteur == flux?.moteur } + l.filter { $0.chaine != flux?.chaine || $0.moteur != flux?.moteur } : suivants.isEmpty ? ordonner(l) : suivants + l.filter { !suivants.contains($0) }
        relances = 0; aLu = false; dernierMotif = nil; info = nil; etat = .attente; bientot()
    }

    // MARK: qualité

    private static var temps: Double { ProcessInfo.processInfo.systemUptime }
    /// Une version par qualité, de la plus lourde à la plus légère.
    var paliers: [Chaine] {
        guard let m = media, m.enDirect, let p = m.poste else { return [] }
        var vus = Set<Int>()
        return p.variantes.filter { $0.poids > 0 && vus.insert($0.poids).inserted }.sorted { $0.poids > $1.poids }
    }
    /// Change de version sans quitter la chaîne ; les autres restent en secours.
    func passer(a c: Chaine, automatique: Bool = false) {
        guard let m = media else { return }
        file = ordonner(m.flux.filter { $0.chaine == c.id } + m.flux.filter { $0.chaine != c.id })
        aLu = false; relances = 0; dernierMotif = nil
        chronoZero(); if automatique { demande = 0 }
        if !automatique { plafond = paliers.firstIndex { $0.poids == c.poids } ?? 0; auto = false; qualite = AutoQualite(Self.temps) }
        couper(); terminerDiffere(); etat = .attente; info = "Passage en \(c.qualite ?? "autre version")…"
        bientot()
    }
    func activerAuto() { auto = true; plafond = 0; qualite = AutoQualite(Self.temps) }
    private func ajuster() {
        let l = paliers
        guard auto, !enDiffere, l.count > 1, let m = moteur, let i = l.firstIndex(where: { $0.poids == (media?.poste?.variantes.first { $0.id == flux?.chaine }?.poids) }) else { return }
        switch qualite.seconde(Self.temps, palier: i, paliers: l.count, plafond: plafond, lecture: etat == .lecture, reserve: m.reserve) {
        // Avant de sacrifier la qualité, on rend à VLC sa réserve habituelle.
        case .descendre where (m as? MoteurVLC).map { $0.avance < 1500 } == true: MoteurVLC.avanceDirect = 1500; couper(); etat = .attente; info = "Reconnexion…"; bientot(0.6)
        case .descendre where elance && m is MoteurApple && Self.temps - ouvertA < 25: elance = false; couper(); etat = .attente; info = "Reconnexion…"; bientot(0.6)
        case .descendre: passer(a: l[i + 1], automatique: true)
        case .monter: passer(a: l[i - 1], automatique: true)
        case .rester: break
        }
    }

    // MARK: commandes

    func pauseOuLecture() { etat == .pause || etat == .fini ? reprendre() : pause() }
    func reprendre() {
        if pauseEnregistree { let fin = discret; discret = false; reprendreDiffere(presDuDirect: fin); return }
        if etat == .fini { depart = 0; position = 0; aLu = false; couper(); if file.isEmpty { file = media?.flux ?? [] }; etat = .attente; bientot() } else { moteur?.lire() }
    }
    func pause() { if !pauserDirect() { moteur?.pause() } }

    // MARK: pause du direct

    /// Rend faux quand ce n'est pas possible : la pause est alors une pause ordinaire, qui reprendra au direct.
    private func pauserDirect(garder: Enregistreur.Fiche? = nil) -> Bool {
        guard media?.enDirect == true, !enDiffere, etat == .lecture, pauseVoulue() || garder != nil, !pip.actif, (moteur as? MoteurApple)?.enExterieur != true, let m = moteur, let f = copiable else { return false }
        retard = m.retard
        couper()
        let e = Enregistreur(f.url)
        if let garder { e.garder(garder) }
        differe = e; enDiffere = true; position = 0; duree = nil; info = nil; etat = .pause
        // iOS endormirait l'appli, et l'enregistrement avec, dès que l'écran s'éteint.
        veilleuse.allumer()
        suite = Task {
            try? await Task.sleep(for: .milliseconds(300))
            for _ in 0..<30 where MoteurVLC.arrets > 0 && !Task.isCancelled { try? await Task.sleep(for: .milliseconds(100)) }
            if !Task.isCancelled { e.demarrer() }
        }
        demarrerHorloge(); annoncer()
        return true
    }
    private func reprendreDiffere(presDuDirect: Bool = false) {
        guard let e = differe else { return }
        etat = .attente; info = presDuDirect ? "Retour à la chaîne…" : "Reprise là où tu t'es arrêté…"
        suite?.cancel()
        suite = Task { [weak self] in
            for _ in 0..<30 where MoteurVLC.arrets > 0 && !Task.isCancelled { try? await Task.sleep(for: .milliseconds(100)) }
            if !Task.isCancelled { e.demarrer() }
            for _ in 0..<60 where !e.pret && !e.arrete && !Task.isCancelled { try? await Task.sleep(for: .milliseconds(200)) }
            let u = e.pret && !Task.isCancelled ? await e.adresse() : nil
            guard !Task.isCancelled, let self, self.differe === e else { return }
            guard let u else { self.echec(nil); return }
            self.lancerDiffere(u, a: max(0, presDuDirect ? e.duree - 12 : (e.debutDirect ?? 0) - self.retard - 2))
        }
    }
    /// Garde la chaîne sur l'iPhone jusqu'à l'heure dite, ou jusqu'à ce qu'on l'arrête.
    func enregistrer(_ f: Enregistreur.Fiche, jusque fin: Date?) {
        guard prise == nil, enregistrable else { return }
        reprisesDiffere = 0
        if enDiffere { differe?.garder(f) } else {
            guard pauserDirect(garder: f) else { return }
            reprendreDiffere(); info = "L'enregistrement démarre…"
        }
        prise = Prise(titre: f.titre, debut: .now, fin: fin)
    }
    func arreterEnregistrement(seul: Bool = false) {
        guard prise != nil else { return }
        // En pause au moment prévu : on range sans relancer le son dans la pièce.
        if seul, etat == .pause { arreter() } else { reessayer(); info = "Enregistrement terminé. Retour au direct…" }
    }
    private func surveillerPrise(_ e: Enregistreur) {
        guard let p = prise else { return }
        if e.refuse, discret { arreter() }
        else if e.refuse { reessayer(); info = "Cette chaîne est protégée : impossible de l'enregistrer." }
        else if e.arrete || p.fin.map({ $0 <= .now }) == true { arreterEnregistrement(seul: true) }
    }
    private func lancerDiffere(_ u: URL, a p: Double) {
        langueReglee = false; demarre = false; sain = 0; position = p
        let m: any Moteur
        if flux?.moteur == .vlc { m = MoteurVLC() } else { let a = MoteurApple(); a.suivreDirect = false; a.soigne = true; m = a }
        moteur = m
        m.evenement = { [weak self, weak m] e in if let self, let m, m === self.moteur { self.recevoir(e) } }
        if let a = m as? MoteurApple { pip.brancher(a.vueApple.couche) }
        m.remplir(remplir && presente); m.ouvrir(u, a: p)
        surveiller(15); demarrerHorloge(); annoncer()
    }
    func revenirAuDirect() { guard enDiffere else { return }; reessayer(); info = "Retour au direct…" }
    private func terminerDiffere() {
        guard enDiffere else { return }
        if prise != nil, let d = differe?.cloturer() { livrer(d) } else { differe?.arreter() }
        prise = nil; differe = nil; enDiffere = false; discret = false; ferme = Self.temps; duree = nil; position = 0
        veilleuse.eteindre()
        // La veilleuse partage le son avec les autres applis ; un film le garde pour lui.
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
    }

    // MARK: sous-titres et génériques

    var instant: Double { moteur?.position ?? position }
    func poserSousTitres(_ d: Data) -> Bool {
        let l = Srt.lire(d)
        guard !l.isEmpty, let media else { return false }
        repliques = l; decalage = 0; RangementSousTitres.ecrire(media.id, d)
        if texteChoisi != nil { choisirTexte(nil) }
        return true
    }
    func retirerSousTitres() { repliques = []; decalage = 0; if let media { RangementSousTitres.retirer(media.id) } }
    func decaler(_ s: Double) { decalage = ((decalage + s) * 10).rounded() / 10; if let media { RangementSousTitres.decaler(media.id, decalage) } }
    private func suivrePassages() {
        guard let media, let duree, !media.enDirect else { return }
        if !passagesDemandes {
            passagesDemandes = true
            Task { [weak self] in
                guard let l = await self?.chercherPassages(media, duree), let self, self.media?.id == media.id else { return }
                self.passages = l
            }
        }
        let p = Passage.a(position, passages, duree: duree, suite: media.suivant != nil)
        guard p != passage else { return }
        passage = p
        if let p, p.genre != .fin, sauterSeul() { passer(p) }
    }
    func passer(_ p: Passage) { if let f = p.fin { allerA(f); passage = nil } }
    /// L'épisode est vu, même si le générique de fin n'a pas défilé.
    func finirMaintenant() { if let media, let duree { position = duree; noter?(media, duree, duree) } }
    func allerA(_ s: Double) {
        let cible = max(0, min(s, (duree ?? s) - (enDiffere ? 8 : 1)))
        position = cible; moteur?.allerA(cible); annoncer()
    }
    func sauter(_ s: Double) { if duree != nil { allerA(position + s) } }
    func choisirAudio(_ id: Int) { audioVoulu = pistesAudio.first { $0.id == id }?.nom; moteur?.choisirAudio(id); lirePistes() }
    func choisirTexte(_ id: Int?) { texteVoulu = .some(pistesTexte.first { $0.id == id }?.nom); moteur?.choisirTexte(id); texteChoisi = id }
    func changerVitesse(_ v: Float) { rythme = v; moteur?.vitesse(v) }
    func programmerArret(_ minutes: Int?) {
        minuteur?.cancel()
        finMinuteur = minutes.map { Date.now.addingTimeInterval(Double($0) * 60) }
        guard let minutes else { return }
        minuteur = Task { [weak self] in
            try? await Task.sleep(for: .seconds(Double(minutes) * 60))
            if !Task.isCancelled { self?.fermer() }
        }
    }
    @ObservationIgnored private var langueReglee = false
    static func francaise(_ p: Piste) -> Bool { p.nom.range(of: #"fran|french|\bfr[ae]?\b|\bvff?\b"#, options: [.regularExpression, .caseInsensitive]) != nil }
    private func lirePistes() {
        guard let m = moteur else { return }
        // Une fois par lecture : la langue préférée, si le fichier la propose.
        if !langueReglee, demarre, !m.pistesAudio.isEmpty {
            langueReglee = true
            let l = langue(), sons = m.pistesAudio
            if let n = audioVoulu, let x = sons.first(where: { $0.nom == n }) { m.choisirAudio(x.id) }
            else if sons.count > 1, let x = l.audio == "vf" ? sons.first(where: Self.francaise) : sons.first(where: { !Self.francaise($0) }), x.id != m.audioChoisi { m.choisirAudio(x.id) }
            if let t = texteVoulu { m.choisirTexte(t.flatMap { n in m.pistesTexte.first { $0.nom == n }?.id }) }
            else if l.texte == "non", m.texteChoisi != nil { m.choisirTexte(nil) }
            else if l.texte == "fr", let x = m.pistesTexte.first(where: Self.francaise) { m.choisirTexte(x.id) }
        }
        pistesAudio = m.pistesAudio; pistesTexte = m.pistesTexte; audioChoisi = m.audioChoisi; texteChoisi = m.texteChoisi
    }

    // MARK: suivi

    private func demarrerHorloge() {
        horloge?.cancel()
        horloge = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(500))
                guard let self, !Task.isCancelled else { return }
                self.tic += 1
                let dehors = (self.moteur as? MoteurApple)?.enExterieur == true
                if dehors != self.exterieur { self.exterieur = dehors }
                if self.tic % 2 == 0, self.aLu, self.etat == .lecture || self.etat == .attente { self.ajuster(); if Task.isCancelled { return } }
                if let e = self.differe, self.tic % 2 == 0 {
                    let d = e.duree
                    if d > 0, d != self.duree { self.duree = d }
                    self.surveillerPrise(e); if Task.isCancelled { return }
                    if self.moteur == nil { self.position = max(0, (e.debutDirect ?? 0) - self.retard - 2); if e.arrete { self.veilleuse.eteindre() } }
                }
                guard self.etat == .lecture, let m = self.moteur else { continue }
                self.voirImage(m)
                if Task.isCancelled { return }
                // Vingt secondes sans incident : les relances repartent de zéro.
                self.sain += 1; if self.sain == 40 { self.relances = 0; self.reprisesDiffere = 0 }
                if !self.enDiffere {
                    let d = self.media?.enDirect == true ? nil : m.duree
                    if d != self.duree { self.duree = d; self.annoncer() }
                }
                self.position = m.position
                self.suivrePassages()
                if abs(self.position - self.derniereNote) > 60 { self.noterPosition() }
            }
        }
    }
    private func noterPosition() {
        guard let media, let duree, duree > 0 else { return }
        derniereNote = position
        noter?(media, position, duree)
    }

    // MARK: écran verrouillé et centre de contrôle

    private func annoncer() {
        guard let media else { return }
        var i: [String: Any] = [MPMediaItemPropertyTitle: media.titre, MPMediaItemPropertyArtist: media.sousTitre,
                                MPNowPlayingInfoPropertyIsLiveStream: media.enDirect, MPNowPlayingInfoPropertyElapsedPlaybackTime: position,
                                MPNowPlayingInfoPropertyPlaybackRate: etat == .lecture ? Double(rythme) : 0]
        if let duree { i[MPMediaItemPropertyPlaybackDuration] = duree }
        if let affiche { i[MPMediaItemPropertyArtwork] = affiche }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = i
        let c = MPRemoteCommandCenter.shared()
        for k in [c.skipForwardCommand, c.skipBackwardCommand, c.changePlaybackPositionCommand] { k.isEnabled = duree != nil }
    }
    private func chargerAffiche(_ m: Media) {
        guard let u = m.image else { return }
        Task { [weak self] in
            guard let i = await Images.partage.charger(u, 600), let self, self.media?.id == m.id else { return }
            self.affiche = MPMediaItemArtwork(boundsSize: i.size) { _ in i }
            self.annoncer()
        }
    }
    private func brancherTelecommande() {
        let c = MPRemoteCommandCenter.shared()
        func lier(_ k: MPRemoteCommand, _ f: @escaping @MainActor (Lecteur) -> Void) {
            k.addTarget { [weak self] _ in
                guard let self, MainActor.assumeIsolated({ self.media != nil && !self.discret }) else { return .noActionableNowPlayingItem }
                MainActor.assumeIsolated { f(self) }
                return .success
            }
        }
        lier(c.playCommand) { $0.reprendre() }; lier(c.pauseCommand) { $0.pause() }; lier(c.togglePlayPauseCommand) { $0.pauseOuLecture() }
        c.skipForwardCommand.preferredIntervals = [10]; c.skipBackwardCommand.preferredIntervals = [10]
        lier(c.skipForwardCommand) { $0.sauter(10) }; lier(c.skipBackwardCommand) { $0.sauter(-10) }
        c.changePlaybackPositionCommand.addTarget { [weak self] e in
            guard let s = (e as? MPChangePlaybackPositionCommandEvent)?.positionTime, let self else { return .commandFailed }
            MainActor.assumeIsolated { self.allerA(s) }
            return .success
        }
    }
}

/// Les sous-titres ajoutés sont gardés par titre, avec leur décalage : ils reviennent tout seuls, même hors ligne.
enum RangementSousTitres {
    private static var dossier: URL { URL.applicationSupportDirectory.appending(path: "SousTitres") }
    private static func nom(_ id: String) -> String { String(id.map { $0.isASCII && ($0.isLetter || $0.isNumber) ? $0 : "-" }.suffix(90)) }
    static func lire(_ id: String) -> ([Replique], Double) {
        guard let d = try? Data(contentsOf: dossier.appending(path: nom(id) + ".srt")) else { return ([], 0) }
        return (Srt.lire(d), UserDefaults.standard.double(forKey: "srt." + nom(id)))
    }
    static func ecrire(_ id: String, _ d: Data) {
        try? FileManager.default.createDirectory(at: dossier, withIntermediateDirectories: true)
        try? d.write(to: dossier.appending(path: nom(id) + ".srt")); decaler(id, 0)
    }
    static func decaler(_ id: String, _ s: Double) { UserDefaults.standard.set(s, forKey: "srt." + nom(id)) }
    static func retirer(_ id: String) { try? FileManager.default.removeItem(at: dossier.appending(path: nom(id) + ".srt")); UserDefaults.standard.removeObject(forKey: "srt." + nom(id)) }
}

/// Image dans l'image : par le bouton, ou toute seule quand on quitte l'appli pendant la lecture.
@MainActor @Observable
final class ImageDansImage: NSObject, AVPictureInPictureControllerDelegate {
    private(set) var actif = false
    private(set) var possible = false
    @ObservationIgnored var restaurer: (() -> Void)?
    @ObservationIgnored var fermee: (() -> Void)?
    @ObservationIgnored var ouverte: (() -> Void)?
    @ObservationIgnored private var demarree: (() -> Void)?
    @ObservationIgnored private var controleur: AVPictureInPictureController?

    func brancher(_ couche: AVPlayerLayer) {
        guard AVPictureInPictureController.isPictureInPictureSupported() else { return }
        controleur = AVPictureInPictureController(playerLayer: couche)
        controleur?.canStartPictureInPictureAutomaticallyFromInline = true
        controleur?.delegate = self
        possible = controleur != nil
    }
    func debrancher() { controleur?.delegate = nil; if actif { controleur?.stopPictureInPicture() }; controleur = nil; possible = false; actif = false }
    /// La petite fenêtre s'ouvre, puis l'écran du lecteur se range pour laisser parcourir l'appli.
    func demarrer(_ puis: @escaping () -> Void) { demarree = puis; controleur?.startPictureInPicture() }

    nonisolated func pictureInPictureControllerDidStartPictureInPicture(_ c: AVPictureInPictureController) {
        MainActor.assumeIsolated { ouverte?(); actif = true; demarree?(); demarree = nil }
    }
    nonisolated func pictureInPictureController(_ c: AVPictureInPictureController, failedToStartPictureInPictureWithError e: Error) { MainActor.assumeIsolated { demarree = nil } }
    nonisolated func pictureInPictureControllerDidStopPictureInPicture(_ c: AVPictureInPictureController) { MainActor.assumeIsolated { actif = false; fermee?() } }
    nonisolated func pictureInPictureController(_ c: AVPictureInPictureController, restoreUserInterfaceForPictureInPictureStopWithCompletionHandler fini: @escaping (Bool) -> Void) {
        MainActor.assumeIsolated { restaurer?() }
        fini(true)
    }
}
