import ActivityKit
import AVFoundation
import GoogleCast
import Observation
import SwiftUI

/// Lecture sur un Chromecast : l'iPhone devient la télécommande.
@MainActor @Observable
final class Diffusion: NSObject, GCKSessionManagerListener, GCKRemoteMediaClientListener, GCKRequestDelegate {
    enum Etat: Equatable { case repos, chargement, lecture, pause, fini, erreur(String) }

    private(set) var connecte = false
    private(set) var appareil = ""
    private(set) var media: Media?
    private(set) var etat: Etat = .repos
    private(set) var position = 0.0
    private(set) var duree: Double?
    private(set) var volume: Float = 0.5
    private(set) var parIPhone = false
    /// La télé lit le fichier téléchargé, pas l'abonnement.
    private(set) var fichier = false
    private(set) var pistes: [Piste] = []
    private(set) var textes: [Piste] = []
    private(set) var actives: Set<Int> = []
    var telecommande = false
    /// Pendant un chargement : ce qui traîne, et à quelle vitesse.
    private(set) var debit: String?
    /// Ce que la télé jouait quand la liaison est tombée : elle reprendra là.
    @ObservationIgnored private var perdu: (media: Media, position: Double, plan: [EnvoiTele], rang: Int, pause: Bool, appareil: String, quand: Date, duree: Double?)?
    /// Dernière fois que la télé a pris des octets pendant une coupure de liaison.
    @ObservationIgnored private var servi = Date.distantPast
    /// Liaison tombée : la télé lit peut-être encore à travers l'iPhone, qui continue de la servir un moment.
    private(set) var enSursis = false
    @ObservationIgnored private var sursis: Task<Void, Never>?
    /// L'iPhone a besoin de l'abonnement : vrai si une connexion vient d'être libérée.
    func lacher() -> Bool {
        guard enSursis else { return false }
        sursis?.cancel(); sursis = nil; enSursis = false; perdu = nil
        relais.arreter(); veilleuse.eteindre(); montrer()
        return true
    }

    /// Secondes avant l'épisode suivant ; nil si rien n'est prévu.
    private(set) var compte: Int?
    @ObservationIgnored private var enchainement: Task<Void, Never>?
    @ObservationIgnored var enchaineVoulu: () -> Bool = { true }
    @ObservationIgnored var enchainer: ((Media) -> Void)?
    /// Ce que dit le fournisseur quand rien ne démarre : abonnement expiré, écrans pris.
    @ObservationIgnored var diagnostiquer: () async -> (texte: String, sur: Bool)? = { nil }
    @ObservationIgnored var langue: () -> (audio: String, texte: String) = { ("vf", "non") }
    @ObservationIgnored private var langueReglee = false
    @ObservationIgnored private var sousTitre = false
    @ObservationIgnored private var activite: Activity<ActiviteTele>?
    @ObservationIgnored private var affichage: Task<Void, Never>?
    /// Un appui vient de l'écran verrouillé ou de l'îlot : sa réponse doit s'y voir.
    @ObservationIgnored private var gestes = 0
    private var silences: [Veilleuse] { gestes > 0 ? [veilleuse] : [] }
    @ObservationIgnored private var attendu = (pause: false, jusque: Date.distantPast)
    @ObservationIgnored private var saut = Date.distantPast
    @ObservationIgnored private var depart6 = Date.now
    /// Programmes de la chaîne envoyée : l'écran verrouillé suit l'émission.
    @ObservationIgnored var programmes: (Poste) async -> [Programme] = { _ in [] }
    @ObservationIgnored private var grille: [Programme] = []
    @ObservationIgnored private var suiviGrille: Task<Void, Never>?
    private var emission: Programme? { let t = Date.now; return grille.first { $0.debut <= t && $0.fin > t } }
    @ObservationIgnored private var montre: ActiviteTele.ContentState?
    @ObservationIgnored var surConnexion: (() -> Void)?
    /// Libère l'abonnement (téléchargement en cours) ; vrai si une connexion vient d'être coupée.
    @ObservationIgnored var avantReseau: () -> Bool = { false }
    @ObservationIgnored private var libre = 0.0
    @ObservationIgnored var noter: ((Media, Double, Double) -> Void)?
    @ObservationIgnored private let relais = Relais()
    @ObservationIgnored private let veilleuse = Veilleuse()
    @ObservationIgnored private let boutons = BoutonsVolume()
    @ObservationIgnored private var appareilId = ""
    @ObservationIgnored private var plan: [EnvoiTele] = []
    @ObservationIgnored private var rang = 0
    @ObservationIgnored private var depart = 0.0
    @ObservationIgnored private var aLu = false
    @ObservationIgnored private var garde: Task<Void, Never>?
    @ObservationIgnored private var envoi: Task<Void, Never>?
    @ObservationIgnored private var horloge: Task<Void, Never>?
    @ObservationIgnored private var requete: GCKRequest?
    @ObservationIgnored private var derniereNote = 0.0

    static func preparer() {
        let o = GCKCastOptions(discoveryCriteria: GCKDiscoveryCriteria(applicationID: kGCKDefaultMediaReceiverApplicationID))
        // Voir BoutonsVolume : le module les prendrait aussi dans les autres applis.
        o.physicalVolumeButtonsWillControlDeviceVolume = false
        o.disableAnalyticsLogging = true
        // Par défaut, Google coupe la liaison dès qu'on quitte l'appli. Lucarne reste éveillée pendant une diffusion : la liaison aussi.
        o.suspendSessionsWhenBackgrounded = false
        GCKCastContext.setSharedInstanceWith(o)
        GCKCastContext.sharedInstance().useDefaultExpandedMediaControls = false
    }
    #if targetEnvironment(simulator)
    /// Le simulateur n'a pas de télé : montre seulement l'écran de la télécommande.
    func simuler(_ m: Media) { connecte = true; appareil = "Télé du salon"; media = m; etat = .lecture; position = 1504; duree = m.enDirect ? nil : 6780; telecommande = true; montrer() }
    #endif
    func brancher() {
        for a in Activity<ActiviteTele>.activities { Task { await a.end(nil, dismissalPolicy: .immediate) } }
        GesteTele.agir = { [weak self] g in
            guard let self, self.media != nil else { return }
            self.gestes += 1; defer { self.gestes -= 1 }
            switch g { case .pause: self.pauseOuLecture(); case .reculer: self.sauter(-10); case .avancer: self.sauter(10); case .annuler: self.annulerSuite() }
            // iOS redessine la télécommande quand le geste est fini : elle doit déjà être à jour.
            self.montrer()
            await self.affichage?.value
        }
        boutons.appui = { [weak self] s in if let self { self.regler(min(1, max(0, self.volume + s * 0.05))) } }
        GCKCastContext.sharedInstance().sessionManager.add(self)
        // Un appel coupe le silence qui garde le relais éveillé : on le relance aussitôt après.
        NotificationCenter.default.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] n in
            guard n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt == AVAudioSession.InterruptionType.ended.rawValue else {
                // Pendant l'appel, iOS accorde encore un moment à l'appli : la télé fait des réserves.
                MainActor.assumeIsolated { if let self, self.connecte, self.media != nil { self.tenir() } }
                return
            }
            MainActor.assumeIsolated { if let self, (self.connecte && self.media != nil) || self.enSursis { self.veilleuse.eteindre(); self.veilleuse.allumer() } }
        }
    }
    private func tenir() {
        let app = UIApplication.shared
        var id = UIBackgroundTaskIdentifier.invalid
        id = app.beginBackgroundTask { app.endBackgroundTask(id); id = .invalid }
        Task { try? await Task.sleep(for: .seconds(25)); if id != .invalid { app.endBackgroundTask(id); id = .invalid } }
    }
    private var session: GCKCastSession? { GCKCastContext.sharedInstance().sessionManager.currentCastSession }
    private var client: GCKRemoteMediaClient? { session?.remoteMediaClient }

    // MARK: connexion

    private func ouverte(_ s: GCKCastSession) {
        connecte = true; appareilId = s.device.deviceID; UserDefaults.standard.set(appareilId, forKey: Self.cleTele); appareil = s.device.friendlyName ?? "la télé"; volume = s.currentDeviceVolume
        s.remoteMediaClient?.add(self)
        surConnexion?()
        // Après une coupure : la télé joue encore, on reprend la main ; elle est revenue à son accueil, on relance au même endroit.
        let meme = perdu?.appareil == s.device.deviceID ? perdu : nil
        sursis?.cancel(); sursis = nil; perdu = nil
        if meme == nil, enSursis { relais.arreter(); veilleuse.eteindre() }
        enSursis = false
        // Tout de suite : une seconde coupure juste après doit retrouver ce que la télé jouait.
        if media == nil, let p = meme {
            media = p.media; plan = p.plan; rang = p.rang; duree = p.duree; aLu = true; etat = p.pause ? .pause : .chargement
            // La télé a continué sans nous, au plus tard jusqu'à ce qu'elle cesse de se servir.
            position = p.media.enDirect || p.pause ? p.position : min(p.position + max(0, servi.timeIntervalSince(p.quand)), p.duree ?? .infinity)
            let e = plan.indices.contains(rang) ? plan[rang] : nil
            parIPhone = e?.parIPhone == true; fichier = e?.url.isFileURL == true
            veilleuse.allumer(); suivre()
        }
        montrer()
        Task { [weak self] in
            for tour in 0..<3 {
                try? await Task.sleep(for: .seconds(2))
                guard let self, self.connecte else { return }
                let s = self.client?.mediaStatus, e = s?.playerState ?? .unknown
                // Sans réponse, on redemande ; au troisième silence, c'est que la télé n'a plus rien à lire.
                if e == .unknown, tour < 2 { self.client?.requestStatus(); continue }
                guard e == .idle || e == .unknown, let m = self.media, !m.flux.isEmpty else {
                    if self.media == nil { self.relais.arreter(); self.veilleuse.eteindre() }
                    return
                }
                guard self.aLu, self.etat != .fini else { return }
                if s?.idleReason == .finished || self.duree.map({ self.position > $0 - 30 }) == true { self.terminer() }
                else if meme?.pause == true { self.etat = .pause }
                else { self.relancer() }
                return
            }
        }
    }
    private func relancer() { depart = media?.enDirect == true ? 0 : position; rang = 0; essayer() }
    private func fermee(coupure: Bool = false) {
        // Une reconnexion ratée ne doit pas couper ce que la télé lit encore à travers l'iPhone.
        if enSursis, media == nil { return }
        noterPosition(); annulerSuite()
        let a = appareilId
        perdu = coupure && aLu && etat != .fini ? media.flatMap { $0.flux.isEmpty ? nil : ($0, $0.enDirect ? 0 : position, plan, rang, etat == .pause, a, .now, duree) } : nil
        servi = .now
        debit = nil
        connecte = false; media = nil; plan = []; etat = .repos; telecommande = false; pistes = []; textes = []
        for t in [garde, envoi, horloge] { t?.cancel() }
        montrer()
        guard perdu != nil else { relais.arreter(); veilleuse.eteindre(); return }
        enSursis = true; veilleuse.allumer()
        // Tant que la télé continue de se servir, l'iPhone la sert.
        sursis = Task { [weak self] in
            var vu = self?.relais.avance ?? 0, calme = 0
            while calme < 12 {
                try? await Task.sleep(for: .seconds(15))
                guard let self, !Task.isCancelled else { return }
                self.veilleuse.verifier()
                let n = self.relais.avance
                if n > vu { self.servi = .now; calme = 0 } else { calme += 1 }
                vu = n
            }
            _ = self?.lacher()
        }
    }
    nonisolated func sessionManager(_ g: GCKSessionManager, didStart s: GCKCastSession) { MainActor.assumeIsolated { ouverte(s) } }
    nonisolated func sessionManager(_ g: GCKSessionManager, didResumeCastSession s: GCKCastSession) { MainActor.assumeIsolated { ouverte(s) } }
    nonisolated func sessionManager(_ g: GCKSessionManager, didEnd s: GCKCastSession, withError e: Error?) { let c = e != nil; MainActor.assumeIsolated { fermee(coupure: c) } }
    nonisolated func sessionManager(_ g: GCKSessionManager, didFailToStart s: GCKCastSession, withError e: Error) { MainActor.assumeIsolated { fermee() } }
    nonisolated func sessionManager(_ g: GCKSessionManager, session s: GCKSession, didReceiveDeviceVolume v: Float, muted m: Bool) { MainActor.assumeIsolated { volume = v } }
    private static let cleTele = "derniereTele"
    /// Retrouve la dernière télé utilisée, ou la seule du Wi-Fi. Une appli tout juste ouverte met quelques secondes à la voir.
    func rejoindre() async -> Bool {
        if connecte { return true }
        let c = GCKCastContext.sharedInstance(), d = c.discoveryManager, voulue = UserDefaults.standard.string(forKey: Self.cleTele)
        d.startDiscovery()
        for i in 0..<40 {
            let l = (0..<d.deviceCount).map { d.device(at: $0) }
            if let t = l.first(where: { $0.deviceID == voulue }) ?? (i > 12 && l.count == 1 ? l.first : nil) {
                guard c.sessionManager.startSession(with: t) else { return false }
                for _ in 0..<60 where !connecte { try? await Task.sleep(for: .milliseconds(250)) }
                return connecte
            }
            try? await Task.sleep(for: .milliseconds(250))
            if connecte { return true }
        }
        return false
    }
    func deconnecter() { GCKCastContext.sharedInstance().sessionManager.endSessionAndStopCasting(true) }

    // MARK: envoi

    /// `apresLecture` : l'iPhone vient de fermer un flux du même abonnement.
    func envoyer(_ m: Media, a position: Double = 0, apresLecture: Bool = false) {
        noterPosition(); annulerSuite()
        if apresLecture { libre = ProcessInfo.processInfo.systemUptime + 0.8 }
        media = m; plan = EnvoiTele.plan(m, direct: UserDefaults.standard.bool(forKey: "castDirect")); rang = 0; depart = position; self.position = position; duree = nil; derniereNote = position
        telecommande = true
        grille = []; suiviGrille?.cancel()
        if m.enDirect, let p = m.poste {
            suiviGrille = Task { [weak self] in
                // Le guide passe par une autre porte du serveur que la vidéo : il ne prend pas la connexion de l'abonnement.
                while !Task.isCancelled, let l = await self?.programmes(p), let self, !Task.isCancelled, self.media?.id == m.id { self.grille = l; self.montrer(); try? await Task.sleep(for: .seconds(1800)) }
            }
        }
        essayer()
    }
    func completer(_ m: Media) { if media?.id == m.id { media = m } }
    func reessayer() { if media != nil { rang = 0; essayer() } }
    private func essayer() {
        garde?.cancel(); envoi?.cancel(); aLu = false; langueReglee = false; essaiRequete = -1; etat = .chargement; pistes = []; textes = []
        guard let media, let client else { return }
        guard plan.indices.contains(rang) else {
            etat = .erreur(parIPhone && Relais.adresseWifi() == nil ? "Ton iPhone n'est pas sur un Wi-Fi : connecte-le au même réseau que la télé." : media.enDirect ? "La télé n'arrive pas à lire cette chaîne." : "La télé n'arrive pas à lire ce format.")
            relais.arreter(); veilleuse.eteindre(); montrer()
            // Le fournisseur sait peut-être pourquoi : un abonnement expiré n'a rien à voir avec la télé.
            if !fichier { let id = media.id; Task {
                guard var d = await diagnostiquer() else { return }
                // Le serveur compte encore notre propre essai pendant un instant : on redemande avant d'accuser un autre écran.
                if !d.sur { try? await Task.sleep(for: .seconds(10)); guard let e = await diagnostiquer() else { return }; d = e }
                if self.media?.id == id, case .erreur = etat { etat = .erreur(d.texte) }
            } }
            return
        }
        let e = plan[rang], essai = rang
        parIPhone = e.parIPhone; fichier = e.url.isFileURL
        // L'essai d'avant, un téléchargement ou une lecture tient peut-être encore l'unique connexion de l'abonnement.
        let h = ProcessInfo.processInfo.systemUptime
        if rang > 0 { relais.couper(); if !e.url.isFileURL { libre = max(libre, h + 0.8) } }
        if !e.url.isFileURL, avantReseau() { libre = max(libre, h + 0.8) }
        let attente = e.url.isFileURL ? 0 : libre - h
        envoi = Task { [weak self] in
            if attente > 0 { try? await Task.sleep(for: .seconds(attente)) }
            guard let self, !Task.isCancelled else { return }
            var url = e.url, texte: URL?
            let (l, dec) = media.enDirect ? ([], 0) : RangementSousTitres.lire(media.id), ajout = l.isEmpty ? nil : Srt.vtt(l, decalage: dec)
            self.sousTitre = ajout != nil
            if e.parIPhone {
                guard let h = Relais.adresseWifi() else { self.suivant(essai); return }
                var u: URL?
                if e.decoupe { u = await self.relais.decouper(e.url, francais: self.langue().audio == "vf", ajout: ajout, hote: h) } else {
                    if !e.url.isFileURL, e.format != .hls, !media.enDirect { u = await self.relais.devancer(e.url, hote: h) }
                    if u == nil, !Task.isCancelled { u = await self.relais.servir(e.url, hote: h) }
                }
                guard let u, !Task.isCancelled else { if !Task.isCancelled { self.suivant(essai) }; return }
                url = u
                // À côté d'un fichier, les sous-titres forment une piste à part ; dans les morceaux, ils y sont déjà.
                if let ajout, e.format != .hls, !media.enDirect { texte = await self.relais.poser(ajout, hote: h) }
            } else { self.relais.arreter() }
            self.veilleuse.allumer()
            guard !Task.isCancelled else { return }
            let i = GCKMediaInformationBuilder(contentURL: url)
            i.contentID = url.absoluteString
            i.contentType = e.type
            i.streamType = media.enDirect ? .live : .buffered
            if e.decoupe, e.url.pathExtension.lowercased() != "ts" { i.hlsSegmentFormat = .FMP4; i.hlsVideoSegmentFormat = .FMP4 }
            else if e.format == .hls { i.hlsSegmentFormat = .TS; i.hlsVideoSegmentFormat = .MPEG2_TS }
            if let texte { i.mediaTracks = [GCKMediaTrack(identifier: 900, contentIdentifier: texte.absoluteString, contentType: "text/vtt", type: .text, textSubtype: .subtitles, name: "Ajoutés dans Lucarne", languageCode: "fr", customData: nil)].compactMap { $0 } }
            i.metadata = Self.habillage(media)
            let r = GCKMediaLoadRequestDataBuilder()
            r.mediaInformation = i.build()
            r.autoplay = true
            if texte != nil { r.activeTrackIDs = [900] }
            if !media.enDirect, self.depart > 0 { r.startTime = self.depart }
            self.essaiRequete = essai
            self.requete = client.loadMedia(with: r.build())
            self.requete?.delegate = self
            self.garde = Task { [weak self] in
                // Connexion lente : tant que la vidéo continue d'arriver, on laisse à la télé le temps de remplir sa réserve.
                var vu = self?.relais.avance ?? 0
                for tour in 0..<4 {
                    try? await Task.sleep(for: .seconds(tour == 0 ? 20 : 15))
                    guard let self, !Task.isCancelled else { return }
                    let n = self.relais.avance
                    if !e.parIPhone || n - vu < 500_000 { break }
                    vu = n
                }
                if !Task.isCancelled { self?.suivant(essai) }
            }
        }
        suivre()
    }
    private static func habillage(_ m: Media) -> GCKMediaMetadata {
        let d = GCKMediaMetadata(metadataType: .generic)
        d.setString(m.titre, forKey: kGCKMetadataKeyTitle); d.setString(m.sousTitre, forKey: kGCKMetadataKeySubtitle)
        // Une affiche venue du serveur de l'abonnement donnerait son adresse à la télé.
        if let i = m.image, let u = URL(string: i), u.scheme == "https", u.host()?.hasSuffix(".tmdb.org") == true { d.addImage(GCKImage(url: u, width: 480, height: 720)) }
        return d
    }
    /// Un même échec arrive parfois deux fois : le numéro évite de sauter un essai.
    private func suivant(_ n: Int) { guard !aLu, n == rang else { return }; rang += 1; essayer() }
    @ObservationIgnored private var essaiRequete = -1
    nonisolated func request(_ r: GCKRequest, didFailWithError e: GCKError) { MainActor.assumeIsolated { if r === requete { suivant(essaiRequete) } } }

    // MARK: état de la télé

    nonisolated func remoteMediaClient(_ c: GCKRemoteMediaClient, didUpdate s: GCKMediaStatus?) { MainActor.assumeIsolated { changer(s) } }
    private func changer(_ s: GCKMediaStatus?) {
        guard let s else { return }
        if media == nil {
            // L'appli a été relancée pendant que la télé jouait : on retrouve la télécommande.
            guard let i = s.mediaInformation, s.playerState != .idle else { return }
            media = Media(id: "tele", titre: i.metadata?.string(forKey: kGCKMetadataKeyTitle) ?? "Lecture en cours", sousTitre: i.metadata?.string(forKey: kGCKMetadataKeySubtitle) ?? "",
                          image: (i.metadata?.images().first as? GCKImage)?.url.absoluteString, contexte: .externe(direct: i.streamType == .live), flux: [])
            aLu = true; suivre()
        }
        switch s.playerState {
        // Juste après un appui, la télé raconte encore l'état d'avant : le bouton ne doit pas revenir en arrière.
        case .playing: garde?.cancel(); aLu = true; if !(attendu.pause && Date.now < attendu.jusque) { etat = .lecture }
        case .paused: garde?.cancel(); if attendu.pause || Date.now >= attendu.jusque { etat = .pause }
        case .buffering, .loading: etat = .chargement
        case .idle:
            if s.idleReason == .finished, aLu { terminer() }
            if s.idleReason == .error { if aLu { aLu = false; if media?.enDirect == false { depart = position }; essayer() } else { suivant(essaiRequete) } }
        default: break
        }
        if let d = s.mediaInformation?.streamDuration, d.isFinite, d > 0, media?.enDirect == false { duree = d }
        let l = s.mediaInformation?.mediaTracks ?? []
        func noms(_ t: GCKMediaTrackType) -> [Piste] {
            l.filter { $0.type == t }.map { p in
                Piste(id: p.identifier, nom: p.name ?? p.languageCode.flatMap { Locale(identifier: "fr_FR").localizedString(forLanguageCode: $0)?.capitalized } ?? "Piste \(p.identifier)")
            }
        }
        pistes = noms(.audio); textes = noms(.text)
        actives = Set((s.activeTrackIDs ?? []).map(\.intValue))
        reglerLangue()
        montrer()
    }
    /// Comme sur l'iPhone : la langue et les sous-titres préférés, une fois par lecture.
    private func reglerLangue() {
        guard !langueReglee, etat == .lecture, media?.id != "tele", !pistes.isEmpty || !textes.isEmpty else { return }
        langueReglee = true
        let l = langue(); var a = actives
        if pistes.count > 1, let p = pistes.first(where: { Lecteur.francaise($0) == (l.audio == "vf") }) { a.subtract(pistes.map(\.id)); a.insert(p.id) }
        let voulu = sousTitre ? textes.first { $0.nom.hasPrefix("Ajoutés") } : l.texte == "fr" ? textes.first(where: Lecteur.francaise) : nil
        a.subtract(textes.map(\.id)); if let voulu { a.insert(voulu.id) }
        if a != actives { client?.setActiveTrackIDs(a.map { NSNumber(value: $0) }) }
    }

    // MARK: fin et enchaînement

    /// L'appli reste éveillée jusqu'au départ de l'épisode suivant, même iPhone verrouillé.
    private func terminer() {
        guard etat != .fini else { return }
        noterPosition(fin: true); etat = .fini
        guard let m = media, m.suivant != nil, enchaineVoulu(), enchainer != nil else { veilleuse.eteindre(); montrer(); return }
        enchainement?.cancel()
        depart6 = .now.addingTimeInterval(6)
        enchainement = Task { [weak self] in
            for n in stride(from: 6, to: 0, by: -1) {
                self?.compte = n
                if n == 6 { self?.montrer() }
                try? await Task.sleep(for: .seconds(1))
                if Task.isCancelled { return }
            }
            guard let self else { return }
            self.compte = nil; self.enchainement = nil
            if self.connecte, self.etat == .fini, self.media?.id == m.id { self.enchainer?(m) }
            self.montrer()
        }
    }
    func annulerSuite() { if enchainement != nil { enchainement?.cancel(); enchainement = nil; compte = nil; if etat == .fini { veilleuse.eteindre(); montrer() } } }

    // MARK: écran verrouillé

    private func montrer() {
        boutons.tenir(connecte && media != nil)
        guard connecte, let m = media, enchainement != nil || etat != .fini, etat != .repos, !{ if case .erreur = etat { true } else { false } }() else {
            // Micro-coupure du Wi-Fi : la télé continue, et iOS ne laisserait pas rouvrir la télécommande écran éteint. On la garde.
            if perdu != nil, let a = activite, var e = montre {
                guard e.avis == nil else { return }
                e.avis = "Reconnexion à la télé…"; e.charge = true; e.position = position; montre = e
                let c = ActivityContent(state: e, staleDate: nil), avant = affichage
                affichage = Task { await avant?.value; await Veilleuse.redessiner(silences) { await a.update(c) } }; return
            }
            if case .erreur = etat, let a = activite, var e = montre {
                e.avis = "Lecture impossible, ouvre Lucarne"; activite = nil; montre = nil
                let c = ActivityContent(state: e, staleDate: nil), avant = affichage
                affichage = Task { await avant?.value; await Veilleuse.redessiner { await a.end(c, dismissalPolicy: .after(.now.addingTimeInterval(300))) } }; return
            }
            if let a = activite { activite = nil; montre = nil; let avant = affichage; affichage = Task { await avant?.value; await Veilleuse.redessiner { await a.end(nil, dismissalPolicy: .immediate) } } }
            return
        }
        let e = ActiviteTele.ContentState(titre: m.titre, detail: m.sousTitre, enPause: etat == .pause, charge: etat == .chargement || etat == .fini, position: position, duree: m.enDirect ? nil : duree,
            suite: enchainement != nil && etat == .fini ? depart6 : nil, emission: m.enDirect ? emission.map { $0.debut...max($0.debut, $0.fin) } : nil)
        // iOS fait avancer la barre : on ne le dérange que pour un vrai changement.
        if let v = montre, v.titre == e.titre, v.detail == e.detail, v.avis == nil, v.enPause == e.enPause, v.charge == e.charge, v.duree == e.duree, v.suite == e.suite, v.emission == e.emission, m.enDirect || abs((v.enPause || v.charge ? v.position : e.releve.timeIntervalSince(v.debut)) - e.position) < 4 { return }
        montre = e
        let c = ActivityContent(state: e, staleDate: nil)
        // L'un après l'autre : deux mises à jour qui se doublent laisseraient l'ancienne à l'écran.
        if let a = activite { let avant = affichage; affichage = Task { await avant?.value; await Veilleuse.redessiner(silences) { await a.update(c) } } }
        else if ActivityAuthorizationInfo().areActivitiesEnabled, UIApplication.shared.applicationState != .background { activite = try? Activity.request(attributes: ActiviteTele(appareil: appareil), content: c) }
    }
    private func suivre() {
        horloge?.cancel()
        horloge = Task { [weak self] in
            var recus = 0, lent = 0
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                guard let self, !Task.isCancelled else { return }
                if self.etat != .fini { self.veilleuse.verifier() }
                let n = self.parIPhone && self.etat == .chargement ? self.relais.avance : 0
                lent = self.etat == .chargement ? lent + 1 : 0
                let d = lent < 5 || !self.parIPhone ? nil : (self.relais.enAvance ? "Le Wi-Fi vers la télé est lent" : "Internet ou le serveur est lent") + (n >= recus ? " : \(ByteCountFormatter.string(fromByteCount: Int64(n - recus), countStyle: .file))/s" : "")
                recus = n
                if d != self.debit { self.debit = d }
                guard self.etat == .lecture, let c = self.client else { continue }
                let p = c.approximateStreamPosition()
                // Après une avance, la télé annonce encore l'ancien endroit : la barre ne revient pas en arrière.
                if p.isFinite, abs(p - self.position) < 6 || Date.now >= self.saut { self.position = p }
                if let t = self.emission?.titre, let m = self.media, m.enDirect, m.sousTitre != t { self.media?.sousTitre = t }
                self.montrer()
                if abs(self.position - self.derniereNote) > 60 { self.noterPosition() }
            }
        }
    }
    private func noterPosition(fin: Bool = false) {
        guard let media, let duree, aLu else { return }
        derniereNote = position; noter?(media, fin ? duree : position, duree)
    }

    // MARK: commandes

    func pauseOuLecture() {
        if etat == .fini { revoir(); return }
        if case .erreur = etat { reessayer(); return }
        guard etat == .pause else {
            client?.pause()
            if etat == .lecture { if let p = client?.approximateStreamPosition(), p.isFinite { position = p }; etat = .pause; attendu = (true, .now.addingTimeInterval(2.5)); confirmer() }
            return
        }
        // La télé a tout oublié pendant une coupure : lecture veut dire recommencer là où l'on était.
        if let m = media, !m.flux.isEmpty, client?.mediaStatus.map({ $0.playerState == .idle || $0.playerState == .unknown }) ?? true { relancer() } else { client?.play(); etat = .lecture; attendu = (false, .now.addingTimeInterval(2.5)); confirmer() }
    }
    /// Le bouton change dès l'appui, puis se recale sur ce que dit vraiment la télé.
    private func confirmer() {
        montrer()
        Task { [weak self] in try? await Task.sleep(for: .seconds(3)); if let self, let s = self.client?.mediaStatus { self.montre = nil; self.changer(s) } }
    }
    var icone: String { switch etat { case .erreur: "arrow.clockwise"; case .pause: "play.fill"; case .fini: "arrow.counterclockwise"; default: "pause.fill" } }
    var geste: String { switch etat { case .erreur: "Réessayer"; case .pause: "Lecture"; case .fini: "Revoir"; default: "Pause" } }
    func revoir() { guard let m = media, !m.flux.isEmpty else { return }; annulerSuite(); depart = 0; position = 0; rang = 0; essayer() }
    func allerA(_ s: Double) {
        let o = GCKMediaSeekOptions(); o.interval = max(0, s)
        position = o.interval; client?.seek(with: o)
        saut = .now.addingTimeInterval(4)
    }
    func sauter(_ s: Double) { allerA(min(position + s, (duree ?? .infinity) - 2)) }
    func regler(_ v: Float) { volume = v; session?.setDeviceVolume(v) }
    func activer(_ p: Piste?, parmi l: [Piste]) {
        var a = actives.subtracting(l.map(\.id))
        if let p { a.insert(p.id) }
        actives = a
        client?.setActiveTrackIDs(a.map { NSNumber(value: $0) })
    }
}

/// Le bouton officiel, qui liste les appareils du Wi-Fi.
struct BoutonDiffusion: UIViewRepresentable {
    /// Le bouton de Google se cache tant qu'il n'a rien trouvé, alors que c'est lui qui lance la recherche.
    final class ToujoursVisible: GCKUICastButton { override var isHidden: Bool { get { false } set { super.isHidden = false } } }
    func makeUIView(context: Context) -> GCKUICastButton {
        let b = ToujoursVisible(frame: CGRect(x: 0, y: 0, width: 24, height: 24))
        b.tintColor = .white
        b.accessibilityIdentifier = "chromecast"
        return b
    }
    func updateUIView(_ b: GCKUICastButton, context: Context) {}
}
