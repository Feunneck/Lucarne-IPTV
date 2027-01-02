import AVFoundation
import SwiftUI
import Network
import XCTest
@testable import Lucarne

/// Un faux fournisseur, pour vérifier le relais de bout en bout sans réseau.
final class FauxServeur: URLProtocol {
    nonisolated(unsafe) static var entetes: [String: String] = [:]
    /// Refus à donner avant de répondre, comme un abonnement encore occupé.
    nonisolated(unsafe) static var refus: [String: Int] = [:]
    nonisolated(unsafe) static var reponses: [String: (Int, String, Data)] = [:]
    override class func canInit(with r: URLRequest) -> Bool { ["origine.test", "faux.test"].contains(r.url?.host) }
    override class func canonicalRequest(for r: URLRequest) -> URLRequest { r }
    override func startLoading() {
        let u = request.url!
        if let n = Self.refus[u.path], n > 0 {
            Self.refus[u.path] = n - 1
            client?.urlProtocol(self, didReceive: HTTPURLResponse(url: u, statusCode: 403, httpVersion: "HTTP/1.1", headerFields: [:])!, cacheStoragePolicy: .notAllowed); client?.urlProtocolDidFinishLoading(self); return
        }
        var code = 200, h = ["Content-Type": "application/octet-stream"], d = Data()
        if u.host == "faux.test" { let r = Self.reponses[u.path] ?? (404, "text/plain", Data()); code = r.0; h["Content-Type"] = r.1; h["Content-Length"] = "\(r.2.count)"; d = r.2 }
        else { switch u.path {
        case "/live/1.m3u8": h["Content-Type"] = "application/x-mpegURL"; d = Data("#EXTM3U\n#EXTINF:6,\nseg.ts?x=1\n".utf8)
        case "/piege.m3u8": d = Data(repeating: 0x47, count: 200_000)
        case "/live/seg.ts": d = Data(repeating: 7, count: 3_000_000)
        case "/film.mp4": Self.entetes = request.allHTTPHeaderFields ?? [:]; code = 206; h["Content-Range"] = "bytes 5-9/100"; h["Content-Length"] = "5"; d = Data("56789".utf8)
        default: code = 404
        } }
        client?.urlProtocol(self, didReceive: HTTPURLResponse(url: u, statusCode: code, httpVersion: "HTTP/1.1", headerFields: h)!, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: d); client?.urlProtocolDidFinishLoading(self)
    }
    override func stopLoading() {}
}

final class LucarneTests: XCTestCase {
    /// Une grosse grille ne gonfle pas la mémoire : iOS fermerait l'appli.
    func testMemoireGuide() throws {
        func memoire() -> Double {
            var i = task_vm_info_data_t(), n = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<natural_t>.size)
            _ = withUnsafeMutablePointer(to: &i) { $0.withMemoryRebound(to: integer_t.self, capacity: Int(n)) { task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &n) } }
            return Double(i.phys_footprint) / 1e6
        }
        let x = URL.temporaryDirectory.appending(path: "grosse.xml"); defer { try? FileManager.default.removeItem(at: x) }
        FileManager.default.createFile(atPath: x.path, contents: Data("<tv>".utf8)); let f = try FileHandle(forWritingTo: x); try f.seekToEnd()
        let un = "<programme start=\"20261225201500 +0100\" stop=\"20261225230000 +0100\" channel=\"b\"><title>Un titre assez long pour compter</title><desc>" + String(repeating: "Un résumé qui prend de la place. ", count: 10) + "</desc></programme>\n"
        let bloc = Data(String(repeating: un, count: 2000).utf8); for _ in 0..<60 { try f.write(contentsOf: bloc) }; try f.write(contentsOf: Data("</tv>".utf8)); try f.close()
        let avant = memoire(), debut = Date.now; var n = 0, haut = 0.0
        let ok = Xmltv(canaux: ["b"], de: 0, a: .max) { _, _, _, _, _ in n += 1; if n % 5000 == 0 { haut = max(haut, memoire()) } }.lire(x)
        print("GUIDE \(bloc.count * 60 / 1_000_000) Mo, +\(Int(haut - avant)) Mo en mémoire, \(Date.now.timeIntervalSince(debut)) s")
        XCTAssertTrue(ok); XCTAssertEqual(n, 120_000); XCTAssertLessThan(haut - avant, 60)
    }
    /// Un serveur muet : l'appli finit par le dire, et « Réessayer » passe aux versions pas encore tentées.
    @MainActor func testPatience() async throws {
        let f = (1...4).map { Flux(url: URL(string: "http://127.0.0.1:9/\($0).m3u8")!, moteur: .natif, format: .hls, qualite: nil, chaine: nil) }
        let l = Lecteur(); l.patience = -1
        l.ouvrir(Media(id: "essai", titre: "Essai", sousTitre: "", image: nil, contexte: .externe(direct: false), flux: f))
        for _ in 0..<300 { if case .erreur = l.etat { break }; try await Task.sleep(for: .milliseconds(100)) }
        guard case .erreur = l.etat else { return XCTFail("L'appli insiste sans rien dire") }
        XCTAssertEqual(l.reste.count, 3)
        l.reessayer(); for _ in 0..<50 where l.flux == f[0] { try await Task.sleep(for: .milliseconds(100)) }
        XCTAssertEqual(l.flux, f[1]); l.arreter()
    }
    /// Compte refusé : on n'essaie pas les autres versions.
    @MainActor func testCompteRefuse() async throws {
        let f = (1...8).map { Flux(url: URL(string: "http://127.0.0.1:9/\($0).m3u8")!, moteur: .natif, format: .hls, qualite: nil, chaine: nil) }
        let l = Lecteur(); l.diagnostiquer = { ("Abonnement expiré.", true) }
        l.ouvrir(Media(id: "essai", titre: "Essai", sousTitre: "", image: nil, contexte: .externe(direct: false), flux: f))
        for _ in 0..<300 { if case .erreur = l.etat { break }; try await Task.sleep(for: .milliseconds(100)) }
        guard case .erreur(let t) = l.etat else { return XCTFail() }
        XCTAssertEqual(t, "Abonnement expiré."); l.arreter()
    }
    /// Le dessin de la lucarne, la police et le contraste des boutons ; les images servent à la relecture.
    @MainActor func testIdentite() throws {
        let t = Trace.lire("M10 20H110V70L10 70C10 60 10 30 10 20Z")
        XCTAssertEqual(t.boundingRect, CGRect(x: 10, y: 20, width: 100, height: 50))
        XCTAssertNotNil(UIFont(name: Font.nomTitre, size: 20), "La police des titres n'est pas dans l'appli")
        func lum(_ c: Color) -> Double {
            var r = CGFloat(0), v = CGFloat(0), b = CGFloat(0); UIColor(c).getRed(&r, green: &v, blue: &b, alpha: nil)
            let l = [r, v, b].map { Double($0) <= 0.04045 ? Double($0) / 12.92 : pow((Double($0) + 0.055) / 1.055, 2.4) }
            return 0.2126 * l[0] + 0.7152 * l[1] + 0.0722 * l[2]
        }
        func contraste(_ a: Color, _ b: Color) -> Double { let x = lum(a), y = lum(b); return (max(x, y) + 0.05) / (min(x, y) + 0.05) }
        XCTAssertGreaterThan(contraste(.nuit, .paille), 7); XCTAssertGreaterThan(contraste(.craie, .carte), 7); XCTAssertGreaterThan(contraste(.brume, .carte), 4.5); XCTAssertGreaterThan(contraste(.tomate, .nuit), 4.5)
        for g in [Int.min, -1, 0, 7, Int.max] { _ = Color.paysage(g); _ = Color.enseigne(g) }
        try? FileManager.default.createDirectory(atPath: "/tmp/captures", withIntermediateDirectories: true)
        func rendre(_ nom: String, _ v: some View) throws { let r = ImageRenderer(content: v.environment(\.colorScheme, .dark)); r.scale = 2; try XCTUnwrap(r.uiImage?.pngData()).write(to: URL(fileURLWithPath: "/tmp/captures/\(nom).png")) }
        for (n, l, r) in [("00-ouverture-debut", 0.0, 0.0), ("00-ouverture-milieu", 1.0, 1.4), ("00-ouverture-fin", 1.0, 3.0)] {
            try rendre(n, ZStack(alignment: .bottom) { Color.nuit; SceneToit(lumiere: l, rangs: r); Text("Lucarne").font(.titre(54)).foregroundStyle(.craie).padding(.bottom, 84) }.frame(width: 440, height: 956))
        }
        try rendre("00-paysage", SceneToit().frame(width: 956, height: 440).background(Color.nuit))
        try rendre("00-sigles", HStack(spacing: 14) { ForEach([15.0, 22, 24, 32, 42, 88], id: \.self) { x in VStack { Sigle(taille: x); Sigle(taille: x, lumiere: 0) } }; Vide(icone: "magnifyingglass", titre: "Rien trouvé", texte: "Essaie un autre mot.").frame(width: 260) }.foregroundStyle(.craie).padding(20).background(Color.nuit))
    }

    func testRelais() async throws {
        let c = URLSessionConfiguration.ephemeral; c.protocolClasses = [FauxServeur.self]
        let r = Relais(configuration: c); defer { r.arreter() }
        let servie = await r.servir(URL(string: "http://origine.test/live/1.m3u8")!, hote: "127.0.0.1")
        let u = try XCTUnwrap(servie)
        let (d, rep) = try await URLSession.shared.data(from: u)
        let h = rep as! HTTPURLResponse
        XCTAssertEqual(h.statusCode, 200); XCTAssertEqual(h.value(forHTTPHeaderField: "Access-Control-Allow-Origin"), "*"); XCTAssertEqual(h.value(forHTTPHeaderField: "Content-Type"), "application/x-mpegURL")
        let ligne = try XCTUnwrap(String(decoding: d, as: UTF8.self).split(separator: "\n").last.map(String.init))
        XCTAssertFalse(ligne.contains("origine.test")); XCTAssertFalse(u.absoluteString.contains(Data("http://origine".utf8).base64EncodedString().prefix(12)))
        let (seg, rs) = try await URLSession.shared.data(from: URL(string: ligne, relativeTo: u)!)
        XCTAssertEqual(seg.count, 3_000_000); XCTAssertEqual((rs as! HTTPURLResponse).value(forHTTPHeaderField: "Content-Type"), "video/mp2t")

        let film = await r.servir(URL(string: "http://origine.test/film.mp4")!, hote: "127.0.0.1")
        var q = URLRequest(url: try XCTUnwrap(film)); q.setValue("bytes=5-9", forHTTPHeaderField: "Range")
        let (m, rm) = try await URLSession.shared.data(for: q)
        XCTAssertEqual(String(decoding: m, as: UTF8.self), "56789"); XCTAssertEqual((rm as! HTTPURLResponse).statusCode, 206); XCTAssertEqual(FauxServeur.entetes["Range"], "bytes=5-9")

        // L'abonnement est encore occupé : le relais insiste, la télé ne voit rien.
        FauxServeur.refus["/film.mp4"] = 2
        let (m2, r2) = try await URLSession.shared.data(for: q)
        XCTAssertEqual(String(decoding: m2, as: UTF8.self), "56789"); XCTAssertEqual((r2 as! HTTPURLResponse).statusCode, 206); XCTAssertEqual(r.avance > 3_000_000, true)

        // Un serveur qui renvoie de la vidéo à la place d'une liste : refus immédiat, rien n'est gardé.
        let piege = await r.servir(URL(string: "http://origine.test/piege.m3u8")!, hote: "127.0.0.1")
        let (_, rp) = try await URLSession.shared.data(from: XCTUnwrap(piege))
        XCTAssertEqual((rp as! HTTPURLResponse).statusCode, 502)

        // Sans le jeton, rien ne sort.
        var p = URLComponents(url: u, resolvingAgainstBaseURL: false)!; p.path = "/devine/" + u.pathComponents[2] + "/flux.m3u8"
        let (_, refus) = try await URLSession.shared.data(from: p.url!)
        XCTAssertEqual((refus as! HTTPURLResponse).statusCode, 404)
        // Avec le jeton, seules les adresses du flux en cours sont ouvertes.
        p.path = "/" + u.pathComponents[1] + "/" + Data("http://ailleurs.test/".utf8).base64EncodedString() + "/flux.ts"
        let (_, autre) = try await URLSession.shared.data(from: p.url!)
        XCTAssertEqual((autre as! HTTPURLResponse).statusCode, 404)
    }

    @MainActor func testMagasin() async throws {
        let d = UserDefaults(suiteName: UUID().uuidString)!
        let m = Magasin(reglages: d); await m.ouvrirDemo()
        XCTAssertEqual(m.vitrine.nbPostes, 15); XCTAssertEqual(m.postesFavoris.count, 3)
        let p = m.vitrine.direct[0].elements
        m.basculerFavori(p[1]); m.deplacerFavoris(IndexSet(integer: 3), 0)
        XCTAssertEqual(m.postesFavoris.first?.id, p[1].id)
        m.noterVue(p[3]); m.noterVue(p[2]); m.noterVue(p[3]); XCTAssertEqual(m.postesRecents.map(\.id), [p[3].id, p[2].id])
        XCTAssertEqual(m.media(p[0], variante: 9003).flux.first?.chaine, 9003)
        XCTAssertEqual(m.media(p[0]).flux.first?.chaine, 9002); m.choisir(p[0].variantes.first { $0.poids == 4 }, p[0]); XCTAssertEqual(m.media(p[0]).flux.first?.chaine, 9003); m.choisir(nil, p[0])

        let f = m.vitrine.filmsRecents[0], media = m.media(f)
        m.noter(media, 10, 6000); XCTAssertNil(m.reprise(film: f))
        m.noter(media, 600, 6000); XCTAssertEqual(m.reprise(film: f)?.position, 600)
        let s = m.vitrine.seriesRecentes[0], e = try await m.details(.serie(s)).episodes
        m.noter(m.media(s, e[0], e), 900, 3000)
        XCTAssertEqual(m.enCours.map(\.titre), [s.titre, f.titre]); XCTAssertEqual(m.media(s, e[0], e).suivant?.id, e[1].id)
        m.marquerVu(Array(e.prefix(3)), s, true); XCTAssertEqual(m.derniere(serie: s)?.episode?.numero, 3); m.marquerVu(Array(e.prefix(3)), s, false); m.noter(m.media(s, e[0], e), 900, 3000)
        // Épisode fini : le suivant est proposé, puis disparaît avec la série quand on la retire.
        m.noter(m.media(s, e[0], e), 2990, 3000); XCTAssertEqual(m.enCours.first { $0.oeuvre.estSerie }?.episode?.id, e[1].id)
        m.oublier(m.enCours.first { $0.oeuvre.estSerie }!); XCTAssertFalse(m.enCours.contains { $0.oeuvre.estSerie }); XCTAssertEqual(m.reprise(s, e[0])?.terminee, true)
        m.noter(m.media(s, e[0], e), 900, 3000)
        XCTAssertEqual(m.versions(.film(f)).count, 3); m.choisir(f.versions[2], .film(f)); XCTAssertEqual(m.version(.film(f)).id, f.versions[2].id)
        m.noter(media, 5900, 6000); XCTAssertEqual(m.enCours.map(\.titre), [s.titre])

        await m.finirEcritures()
        let autre = Magasin(reglages: d); await autre.ouvrirDemo()
        XCTAssertEqual(autre.postesFavoris.first?.id, p[1].id); XCTAssertEqual(autre.enCours.count, 1)
    }
    /// Lancement : l'accueil s'affiche avec un extrait, puis les listes complètes le remplacent sans que rien ne bouge.
    @MainActor func testOuvertureRapide() async throws {
        let d = UserDefaults(suiteName: UUID().uuidString)!
        let a = Magasin(reglages: d); await a.ouvrirCache(SourceDemo()); await a.actualiser()
        a.basculerFavori(a.vitrine.tousPostes[9]); a.basculerListe(.serie(a.vitrine.toutesSeries.last!))
        await a.ecrireCache().value; await a.garderAccueil()
        let b = Magasin(reglages: d); await b.ouvrirCache(SourceDemo())
        XCTAssertTrue(b.partiel); XCTAssertEqual(b.vitrine.une, a.vitrine.une); XCTAssertEqual(b.vitrine.filmsRecents, a.vitrine.filmsRecents); XCTAssertEqual(b.vitrine.filmsNotes, a.vitrine.filmsNotes)
        XCTAssertEqual(b.postesFavoris, a.postesFavoris); XCTAssertEqual(b.oeuvresListe, a.oeuvresListe)
        await b.attendreTout()
        XCTAssertFalse(b.partiel); XCTAssertEqual(b.vitrine.nbPostes, a.vitrine.nbPostes); XCTAssertEqual(b.vitrine.nbFilms, a.vitrine.nbFilms); XCTAssertGreaterThan(b.vitrine.numero, 0)
        // Se déconnecter pendant la lecture ne doit pas ramener les listes de l'ancien compte.
        let c = Magasin(reglages: d); await c.ouvrirCache(SourceDemo()); c.deconnecter(); try await Task.sleep(for: .seconds(1))
        XCTAssertEqual(c.vitrine.nbPostes, 0); XCTAssertFalse(c.connecte)
    }
    @MainActor func testRogner() {
        let f = UIGraphicsImageRendererFormat(); f.scale = 1
        let i = UIGraphicsImageRenderer(size: CGSize(width: 200, height: 200), format: f).image { c in UIColor.red.setFill(); c.fill(CGRect(x: 40, y: 80, width: 120, height: 30)) }
        let r = Images.rogner(i); XCTAssertEqual(r.size.width, 120, accuracy: 1); XCTAssertEqual(r.size.height, 30, accuracy: 1)
        let h = UIGraphicsImageRenderer(size: CGSize(width: 200, height: 200), format: f).image { c in UIColor.red.setFill(); c.fill(CGRect(x: 0, y: 10, width: 60, height: 20)) }
        XCTAssertEqual(Images.rogner(h).size.height, 20, accuracy: 1)
    }
    /// Se déconnecter pendant une lecture ne touche pas à l'historique conservé.
    @MainActor func testDeconnexionEnLecture() async throws {
        let d = UserDefaults(suiteName: UUID().uuidString)!
        let m = Magasin(reglages: d); await m.ouvrirDemo()
        let f = try XCTUnwrap(m.vitrine.films.first?.elements.first), x = m.media(f)
        m.deconnecter(); m.noter(x, 600, 5000); await m.finirEcritures()
        XCTAssertTrue(m.reprises.isEmpty); XCTAssertTrue(d.dictionaryRepresentation().keys.filter { $0.contains("reprises") }.isEmpty)
    }
    @MainActor func testEmpreinte() {
        func c(_ h: String, _ u: String) -> [String] { Magasin.empreinte(Compte(saisie: h, utilisateur: u, motDePasse: "x")!) }
        XCTAssertEqual(c("http://a.test:80", "Moi"), c("A.test:8080", "moi")); XCTAssertNotEqual(c("a.test", "moi")[1], c("a.test", "toi")[1]); XCTAssertEqual(c("a.test", "moi")[0], c("a.test", "toi")[0])
        XCTAssertFalse(c("a.test", "moi").joined().contains("moi"))
    }
    /// Changer de fournisseur : les anciens films gardés ne prennent pas la place des nouveaux.
    @MainActor func testAutreFournisseur() async throws {
        let m = Magasin(reglages: UserDefaults(suiteName: UUID().uuidString)!); await m.ouvrirDemo()
        let d = URL.temporaryDirectory.appending(path: UUID().uuidString), t = Telechargements(dossier: d, configuration: .ephemeral), f = m.vitrine.filmsRecents[0]
        t.ajouter(m.media(f)); XCTAssertEqual(t.cle(f), t.liste[0].id)
        t.archiver(); XCTAssertNil(t.cle(f)); XCTAssertEqual(t.liste.count, 1); t.archiver(); XCTAssertEqual(t.liste[0].id.components(separatedBy: Telecharge.ancien).count, 2)
        t.ajouter(m.media(f)); XCTAssertEqual(t.liste.count, 2); XCTAssertNotEqual(t.liste[0].fichier, t.liste[1].fichier); XCTAssertNotNil(t.cle(f))
    }
    /// Un film téléchargé arrive entier à la télé, et par tranches quand elle avance.
    func testRelaisFichier() async throws {
        let u = FileManager.default.temporaryDirectory.appending(path: "essai-\(UUID().uuidString).mkv"), d = Data((0..<3_200_000).map { UInt8(truncatingIfNeeded: $0 &* 31 >> 3) })
        try d.write(to: u); defer { try? FileManager.default.removeItem(at: u) }
        let r = Relais(); defer { r.arreter() }
        let servi = await r.servir(u, hote: "127.0.0.1"), a = try XCTUnwrap(servi)
        XCTAssertFalse(a.absoluteString.contains("essai-"))
        let (tout, h) = try await URLSession.shared.data(from: a)
        XCTAssertEqual(tout, d); XCTAssertEqual((h as? HTTPURLResponse)?.value(forHTTPHeaderField: "Content-Type"), "video/x-matroska")
        var q = URLRequest(url: a); q.setValue("bytes=3000000-", forHTTPHeaderField: "Range")
        let (bout, g) = try await URLSession.shared.data(for: q)
        XCTAssertEqual(bout, d.suffix(200_000)); XCTAssertEqual((g as? HTTPURLResponse)?.statusCode, 206)
        q.setValue("bytes=9000000-", forHTTPHeaderField: "Range")
        let (_, k) = try await URLSession.shared.data(for: q); XCTAssertEqual((k as? HTTPURLResponse)?.statusCode, 416)
    }
    private func morceau(_ n: Int) -> URL? { Bundle(for: Self.self).url(forResource: "direct-\(n)", withExtension: "seg") }
    /// Un direct pris entre deux images complètes : jamais de son devant une image figée.
    @MainActor func testDemarrageDuDirect() async throws {
        for soigne in [false, true] { for (premier, fin) in [(1, 8), (0, 6)] {
            let direct = premier == 0, f = [morceau(0), morceau(1), morceau(2), morceau(3), morceau(4), morceau(5), morceau(6), morceau(7)]
            let s = ServeurLocal { l in
                if l.contains(".m3u8") { return .init(type: "application/vnd.apple.mpegurl", corps: Data(("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:\(premier)\n" + (premier..<fin).map { "#EXTINF:1.96,\n/\($0).ts\n" }.joined() + (direct ? "" : "#EXT-X-ENDLIST\n")).utf8)) }
                guard let n = l.split(separator: "/").dropFirst().first?.prefix(1), let i = Int(n), let u = f[i] else { return .init(code: 404) }
                return .init(type: "video/mp2t", fichier: u)
            }
            let ouvert = await s.demarrer(), port = try XCTUnwrap(ouvert)
            let m = MoteurApple(); m.rapide = true; m.soigne = soigne
            let w = UIWindow(frame: CGRect(x: 0, y: 0, width: 320, height: 180)); m.vue.frame = w.bounds; w.addSubview(m.vue); w.isHidden = false
            var pret: Double?; let debut = ProcessInfo.processInfo.systemUptime
            m.evenement = { if case .lecture = $0, pret == nil { pret = ProcessInfo.processInfo.systemUptime - debut } }
            m.ouvrir(URL(string: "http://127.0.0.1:\(port)/l.m3u8")!, a: 0)
            let o = AVPlayerItemVideoOutput(pixelBufferAttributes: nil); m.player.currentItem?.add(o)
            var derniere = -9.0, seul = 0, images = 0
            // Nombre de contrôles (40 ms) où l'on entend le son sans image à l'heure.
            for _ in 0..<110 {
                try await Task.sleep(for: .milliseconds(40))
                let t = m.player.currentTime(); var v = CMTime.invalid
                if o.hasNewPixelBuffer(forItemTime: t), o.copyPixelBuffer(forItemTime: t, itemTimeForDisplay: &v) != nil { derniere = v.seconds; images += 1 }
                let entendu = m.player.timeControlStatus == .playing && !m.player.isMuted
                if entendu, abs(derniere - t.seconds) > 0.35 { seul += 1 }
            }
            print("DEPART soigné \(soigne) liste \(premier)-\(fin) : prêt \(pret ?? -1), son seul \(seul), saut \(m.saut), images \(images)")
            if soigne { XCTAssertNotNil(pret); XCTAssertLessThan(seul, 5); XCTAssertFalse(m.player.isMuted); XCTAssertGreaterThan(images, 20) }
            m.fermer(); s.arreter()
        } }
    }
    @MainActor func testDemarrageVLC() async throws {
        var d = Data(); for i in 1..<8 { d += try Data(contentsOf: XCTUnwrap(morceau(i))) }
        let corps = d, s = ServeurLocal { _ in .init(type: "video/mp2t", corps: corps) }
        let ouvert = await s.demarrer(), port = try XCTUnwrap(ouvert); defer { s.arreter() }
        do {
            let m = MoteurVLC(); m.direct = true
            let w = UIWindow(frame: CGRect(x: 0, y: 0, width: 320, height: 180)); m.vue.frame = w.bounds; w.addSubview(m.vue); w.isHidden = false
            var pret: Double?, images = 0; let debut = ProcessInfo.processInfo.systemUptime
            m.evenement = { if case .lecture = $0, pret == nil { pret = ProcessInfo.processInfo.systemUptime - debut; images = m.montrees } }
            m.ouvrir(URL(string: "http://127.0.0.1:\(port)/d.ts")!, a: 0)
            // Le fichier commence par quatre secondes de son sans image : VLC les jouerait telles quelles.
            var sourd = 0
            for _ in 0..<80 where pret == nil { try await Task.sleep(for: .milliseconds(100)); if m.retenu, m.position > 0.3 { sourd += 1; XCTAssertEqual(m.volume, 0) } }
            print("DEPART VLC : prêt \(pret ?? -1), images \(images), contrôles muets \(sourd)")
            XCTAssertNotNil(pret); XCTAssertFalse(m.retenu); XCTAssertGreaterThan(images, 0); XCTAssertGreaterThan(sourd, 5); XCTAssertEqual(m.volume, 100)
            m.fermer()
            for _ in 0..<40 where MoteurVLC.arrets > 0 { try await Task.sleep(for: .milliseconds(100)) }
        }
    }
    /// Vu et entamé se lisent sur les affiches ; marquer comme vu vaut pour toutes les versions.
    @MainActor func testVus() async throws {
        let m = Magasin(reglages: UserDefaults(suiteName: UUID().uuidString)!); await m.ouvrirDemo()
        let f = m.vitrine.filmsRecents[0]
        m.noter(m.media(f), 1000, 5000); XCTAssertEqual(m.entames[f.cleListe], 0.2); XCTAssertFalse(m.vus.contains(f.cleListe))
        m.marquerVu(f, true); XCTAssertTrue(m.vus.contains(f.cleListe)); XCTAssertNil(m.entames[f.cleListe]); XCTAssertNil(m.reprise(film: f)); XCTAssertTrue(m.enCours.isEmpty)
        m.marquerVu(f, false); XCTAssertFalse(m.vus.contains(f.cleListe))
        let p = m.vitrine.direct[0].elements; XCTAssertNil(m.precedente(p[0])); m.noterVue(p[1]); m.noterVue(p[0]); XCTAssertEqual(m.precedente(p[0])?.id, p[1].id); m.noterVue(p[1]); XCTAssertEqual(m.precedente(p[1])?.id, p[0].id)
        let r = m.vitrine.chercher("les", max: 1); XCTAssertEqual(r.films.count, 1); XCTAssertGreaterThan(r.nbFilms, 1)
        XCTAssertNil(Magasin.occupation(InfosCompte(expiration: nil, connexionsMax: 1, connexionsActives: 0))); XCTAssertNil(Magasin.occupation(InfosCompte(expiration: nil, connexionsMax: 0, connexionsActives: 3)))
        XCTAssertNotNil(Magasin.occupation(InfosCompte(expiration: nil, connexionsMax: 1, connexionsActives: 1)))
        m.reseauCher = { true }; XCTAssertEqual(m.delaiCatalogue, 86400); m.reseauCher = { false }; XCTAssertEqual(m.delaiCatalogue, 21600)
    }
    /// Le fichier complet : rien de lisible sans le mot de passe, et la moindre altération se voit.
    @MainActor func testSauvegardeScellee() async throws {
        let clair = try PropertyListSerialization.data(fromPropertyList: ["aura": 1, "langue": "vo", "note": "http://serveur.test/secret"] as [String: Any], format: .xml, options: 0)
        let f = try XCTUnwrap(Scelle.fermer(clair, "mot de passé"))
        XCTAssertTrue(Scelle.estScelle(f)); XCTAssertFalse(Scelle.estScelle(clair)); XCTAssertNil(f.range(of: Data("serveur.test".utf8)))
        XCTAssertNotEqual(f, Scelle.fermer(clair, "mot de passé"), "un sel neuf à chaque fois")
        XCTAssertEqual(Scelle.ouvrir(f, "mot de passe\u{301}"), clair, "le même accent, saisi autrement"); XCTAssertNil(Scelle.ouvrir(f, "mot de passe"))
        var g = f; g[g.count - 20] ^= 1; XCTAssertNil(Scelle.ouvrir(g, "mot de passé"))
        g = f; g[8] = 0xFF; XCTAssertNil(Scelle.ouvrir(g, "mot de passé")); XCTAssertNil(Scelle.ouvrir(f.prefix(40), "x"))
        let m = Magasin(reglages: UserDefaults(suiteName: UUID().uuidString)!)
        let refus = await m.restaurer(f, "faux"); XCTAssertEqual(refus, .motFaux); XCTAssertEqual(m.langue, "vf")
        let bon = await m.restaurer(f, "mot de passé"); XCTAssertEqual(bon, .bon); XCTAssertEqual(m.langue, "vo")
        await m.ouvrirDemo(); let demo = await m.exporterComplet("12345678"); XCTAssertNil(demo)
    }
    @MainActor func testSansImages() throws {
        let j = #"{"a":{"position":1,"episode":{"image":"http://serveur.test/x.jpg","titre":"T"},"suivant":{"image":"http://serveur.test/y.jpg"}}}"#
        let t = String(decoding: Magasin.sansImages(Data(j.utf8)), as: UTF8.self)
        XCTAssertFalse(t.contains("serveur.test")); XCTAssertTrue(t.contains("titre"))
        XCTAssertFalse(Reprise(position: 1e300, duree: 5, date: .now).plausible); XCTAssertTrue(Reprise(position: 60, duree: 5000, date: .now).plausible)
    }
    func testRythme() {
        let d = UserDefaults(suiteName: UUID().uuidString)!
        var r = Rythme(d); r.zap(100); XCTAssertEqual(r.delai(100), Rythme.vif)
        r.zap(100.5); XCTAssertEqual(r.delai(100.5), Rythme.prudent, "zapping en rafale"); r.zap(110); XCTAssertEqual(r.delai(110), Rythme.vif)
        r.soupconner(); r.reussite(); r.reussite(); r.soupconner(); r.reussite(); XCTAssertEqual(r.delai(110), Rythme.vif); r.soupconner(); r.zap(120); r.reussite(); XCTAssertEqual(r.delai(120), Rythme.vif, "chaîne morte")
        for _ in 0..<3 { r.soupconner(); r.innocenter(); r.reussite() }; XCTAssertEqual(r.delai(120), Rythme.vif, "HLS mort, VLC marche")
        for _ in 0..<2 { r.soupconner(); r.reussite() }; XCTAssertEqual(r.delai(110), Rythme.prudent); XCTAssertEqual(Rythme(d).delai(0), Rythme.prudent)
        XCTAssertFalse(r.quatreKVLC); r.noter4K(1, apple: false); r.noter4K(1, apple: false); XCTAssertFalse(r.quatreKVLC); r.noter4K(2, apple: false); XCTAssertTrue(r.quatreKVLC); r.noter4K(3, apple: true); XCTAssertFalse(r.quatreKVLC)
    }
    func testRangees() {
        var l = Rangee.lire("sport,-films,inconnue"); XCTAssertEqual(l.prefix(2).map(\.genre), [.sport, .films]); XCTAssertFalse(l[1].visible); XCTAssertEqual(l.count, Rangee.Genre.allCases.count)
        l.swapAt(0, 1); XCTAssertEqual(Rangee.lire(Rangee.ecrire(l)), l)
        // L'ancien ordre d'origine passe au nouveau ; un ordre choisi reste.
        XCTAssertEqual(Rangee.lire(Rangee.Genre.ancienOrdre), Rangee.lire(nil)); XCTAssertEqual(Rangee.lire("chaines,reprendre").first?.genre, .chaines)
    }
    @MainActor func testSauvegarde() async throws {
        let a = Magasin(reglages: UserDefaults(suiteName: UUID().uuidString)!), b = Magasin(reglages: UserDefaults(suiteName: UUID().uuidString)!)
        a.langue = "vo"; a.ranger(a.rangees.reversed())
        let u = try XCTUnwrap(a.exporter()); let ok = await b.importer(try XCTUnwrap(Magasin.lireFichier(u))); XCTAssertTrue(ok); XCTAssertEqual(b.langue, "vo"); XCTAssertEqual(b.rangees, a.rangees)
    }
    func testSilence() { XCTAssertEqual(Veilleuse.silence.count, 44 + 16_000) }
    func testTaillesAffiches() {
        XCTAssertEqual(Images.adapter("https://image.tmdb.org/t/p/w600_and_h900_bestv2/x.jpg", 340), "https://image.tmdb.org/t/p/w342/x.jpg")
        XCTAssertEqual(Images.adapter("http://a.test/x.jpg", 340), "http://a.test/x.jpg")
    }
    /// Pause du direct : la liste du fournisseur est copiée, puis redonnée au lecteur par l'iPhone lui-même.
    func testEnregistreur() async throws {
        FauxServeur.reponses = ["/live/d.m3u8": (200, "application/x-mpegURL", Data("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXT-X-MEDIA-SEQUENCE:7\n#EXTINF:4,\na7.ts\n#EXTINF:3.5,\na8.ts\n".utf8)),
                                "/live/a7.ts": (200, "video/mp2t", Data("sept".utf8)), "/live/a8.ts": (200, "video/mp2t", Data("huit!".utf8))]
        let c = URLSessionConfiguration.ephemeral; c.protocolClasses = [FauxServeur.self]
        let e = Enregistreur(URL(string: "http://faux.test/live/d.m3u8")!, configuration: c)
        e.demarrer(); defer { e.arreter() }
        for _ in 0..<50 where e.duree < 7 { try await Task.sleep(for: .milliseconds(100)) }
        XCTAssertEqual(e.duree, 7.5, accuracy: 0.01); XCTAssertEqual(e.debutDirect ?? 0, 7.5, accuracy: 0.01)
        let adresse = await e.adresse(), u = try XCTUnwrap(adresse)
        let (l, _) = try await URLSession.shared.data(from: u)
        XCTAssertTrue(String(decoding: l, as: UTF8.self).contains("#EXTINF:3.500,\n1.ts"))
        var q = URLRequest(url: u.deletingLastPathComponent().appending(path: "1.ts")); q.setValue("bytes=1-2", forHTTPHeaderField: "Range")
        let (m, r) = try await URLSession.shared.data(for: q)
        XCTAssertEqual(String(decoding: m, as: UTF8.self), "ui"); XCTAssertEqual((r as? HTTPURLResponse)?.statusCode, 206)
        let (_, refus) = try await URLSession.shared.data(from: u.deletingLastPathComponent().deletingLastPathComponent().appending(path: "x/1.ts"))
        XCTAssertEqual((refus as? HTTPURLResponse)?.statusCode, 404)
    }
    /// Un enregistrement : assemblé dans l'ordre, repris après une coupure, et relu morceau par morceau par la télé.
    func testEnregistrement() async throws {
        FauxServeur.reponses = ["/live/e.m3u8": (200, "application/x-mpegURL", Data("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXT-X-MEDIA-SEQUENCE:7\n#EXTINF:4,\nb7.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:3.5,\nb8.ts\n#EXTINF:4,\nb9.ts\n".utf8)),
                                "/live/b7.ts": (200, "video/mp2t", Data("sept".utf8)), "/live/b8.ts": (200, "video/mp2t", Data("huit!".utf8)), "/live/b9.ts": (200, "video/mp2t", Data("neuf".utf8)),
                                "/live/p.m3u8": (200, "application/x-mpegURL", Data("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXT-X-KEY:METHOD=AES-128,URI=\"k\"\n#EXTINF:4,\nb7.ts\n".utf8))]
        let c = URLSessionConfiguration.ephemeral; c.protocolClasses = [FauxServeur.self]
        func copier(_ nom: String, _ d: Double, garder: Bool = true) async throws -> Enregistreur {
            let e = Enregistreur(URL(string: "http://faux.test/live/\(nom).m3u8")!, configuration: c)
            if garder { e.garder(.init(titre: "Journal", sousTitre: "Aurore 1", image: nil)) }
            e.demarrer(); for _ in 0..<50 where e.duree < d { try await Task.sleep(for: .milliseconds(100)) }
            return e
        }
        let cible = URL.temporaryDirectory.appending(path: "\(UUID().uuidString).ts")
        let e = try await copier("e", 11), dossier = try XCTUnwrap(e.cloturer())
        XCTAssertEqual(Enregistreur.lireFiche(dossier)?.titre, "Journal"); XCTAssertTrue(Enregistreur.restes().contains { $0.lastPathComponent == dossier.lastPathComponent })
        // Coupé en plein assemblage : le début est déjà écrit, et la moitié du morceau suivant aussi.
        try Data("septhu".utf8).write(to: dossier.appending(path: "sortie")); try FileManager.default.removeItem(at: dossier.appending(path: "0.ts"))
        let b = try XCTUnwrap(Enregistreur.assembler(dossier, vers: cible))
        XCTAssertEqual(try String(contentsOf: cible, encoding: .utf8), "septhuit!neuf"); XCTAssertEqual(b.duree, 11.5, accuracy: 0.01); XCTAssertFalse(FileManager.default.fileExists(atPath: dossier.path))
        let l = try XCTUnwrap(Bande.lire(cible)); XCTAssertEqual(l.morceau(1, de: cible), Data("huit!".utf8)); XCTAssertNil(l.morceau(3, de: cible)); XCTAssertTrue(l.liste().contains("0.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:3.500,\n1.ts"))
        // Une simple pause ne laisse rien ; une chaîne protégée le dit.
        let pause = try await copier("e", 4, garder: false); XCTAssertNil(pause.cloturer())
        let protegee = try await copier("p", 4); XCTAssertTrue(protegee.refuse); XCTAssertNil(protegee.cloturer())
        // Rangé avec les téléchargements, il part vers la télé en morceaux, et disparaît en entier.
        let e2 = try await copier("e", 11), d2 = try XCTUnwrap(e2.cloturer()), place = URL.temporaryDirectory.appending(path: UUID().uuidString)
        try Data("4000 200000 0\n".utf8).write(to: d2.appending(path: "index.txt")); try Data(count: 200_000).write(to: d2.appending(path: "0.ts"))
        try await verifierRangement(d2, place)
    }
    @MainActor private func verifierRangement(_ d: URL, _ place: URL) async throws {
        let t = Telechargements(dossier: place, configuration: .ephemeral)
        t.accueillir(d); for _ in 0..<50 where t.liste.isEmpty { try await Task.sleep(for: .milliseconds(100)) }
        let x = try XCTUnwrap(t.liste.first); XCTAssertEqual(x.titre, "Journal"); XCTAssertEqual(x.duree, 4000); XCTAssertEqual(x.enregistrement, true)
        let u = try XCTUnwrap(t.local(x.id)), m = Media(id: x.id, titre: x.titre, sousTitre: "", image: nil, contexte: .externe(direct: false), flux: Magasin.locaux(u))
        XCTAssertEqual(m.flux.map(\.moteur), [.vlc]); XCTAssertEqual(EnvoiTele.plan(m).first?.decoupe, true)
        let r = Relais(), a = await r.decouper(u, francais: true, ajout: nil, hote: "127.0.0.1"), liste = try XCTUnwrap(a)
        let (l, _) = try await URLSession.shared.data(from: liste); XCTAssertTrue(String(decoding: l, as: UTF8.self).contains("0.ts"))
        let (o, h) = try await URLSession.shared.data(from: liste.deletingLastPathComponent().appending(path: "0.ts")); XCTAssertEqual(o.count, 200_000); XCTAssertEqual((h as? HTTPURLResponse)?.value(forHTTPHeaderField: "Content-Type"), "video/mp2t")
        r.arreter(); t.retirer(x.id); XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: place.path), ["liste.json"])
    }
    /// La suite d'une série se prépare, passe après le reste, et s'efface une fois vue.
    @MainActor func testPreparation() async throws {
        let m = Magasin(reglages: UserDefaults(suiteName: UUID().uuidString)!); await m.ouvrirDemo()
        let s = m.vitrine.seriesRecentes[0], l = try await m.details(.serie(s)).episodes
        XCTAssertEqual(Preparation.suite(l, apres: l[0], nombre: 2).map(\.id), [l[1].id, l[2].id]); XCTAssertEqual(Preparation.suite(l, apres: l.last!, nombre: 3), []); XCTAssertEqual(Preparation.suite(l, apres: l[0], nombre: 0), [])
        m.noter(m.media(s, l[0], l), 2900, 3000); XCTAssertEqual(m.seriesEnCours(depuis: 21, nombre: 5).map(\.0.id), [s.id])
        XCTAssertEqual(FicheView.dernierVu(l, m.derniere(serie: s))?.id, l[0].id); m.noter(m.media(s, l[1], l), 900, 3000); XCTAssertEqual(FicheView.dernierVu(l, m.derniere(serie: s))?.id, l[0].id); XCTAssertNil(FicheView.dernierVu(l, nil))
        UserDefaults.standard.removeObject(forKey: "telechargements.refus")
        let t = Telechargements(dossier: URL.temporaryDirectory.appending(path: UUID().uuidString), configuration: .ephemeral); t.bloquer(true)
        func media(_ e: Episode) -> Media { var x = m.media(s, e, l); x.flux = [Flux(url: URL(string: "http://faux.test/x.mp4")!, moteur: .natif, format: .mp4)]; return x }
        let k = l.prefix(4).map { s.cleEpisode($0.saison, $0.numero) }
        t.ajouter(media(l[1]), prepare: true); t.ajouter(media(l[2]), prepare: true); t.ajouter(media(l[3]))
        // Rien n'est touché tant que c'est voulu, pas vu, ou en train d'être lu.
        t.menage(voulus: Set(k), vu: { _ in false }, occupe: { _ in false }); XCTAssertEqual(t.liste.count, 3)
        t.menage(voulus: Set(k), vu: { _ in true }, occupe: { $0 == k[1] }); XCTAssertEqual(t.liste.map(\.id), [k[1], k[3]], "Un téléchargement demandé à la main ne s'efface jamais seul")
        t.garder(k[1]); t.menage(voulus: [], vu: { _ in true }, occupe: { _ in false }); XCTAssertEqual(t.liste.count, 2)
        t.ajouter(media(l[2]), prepare: true); t.retirer(k[2]); XCTAssertTrue(t.refus.contains(k[2])); t.ajouter(media(l[2])); XCTAssertFalse(t.refus.contains(k[2]))
    }
    /// La liste d'une version d'avant, sans les nouveaux champs, se relit entière.
    @MainActor func testAncienneListe() async throws {
        let m = Magasin(reglages: UserDefaults(suiteName: UUID().uuidString)!); await m.ouvrirDemo()
        let f = m.vitrine.filmsRecents[0], t = Telecharge(id: f.cleListe, titre: f.titre, sousTitre: "", image: nil, film: f, version: f.versions[0], fichier: "x.mp4", octets: 5, total: 5, etat: .fini)
        var j = try XCTUnwrap(JSONSerialization.jsonObject(with: JSONEncoder().encode(t)) as? [String: Any]); for k in ["auto", "enregistrement", "duree"] { j[k] = nil }
        let d = URL.temporaryDirectory.appending(path: UUID().uuidString); try FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        try JSONSerialization.data(withJSONObject: [j]).write(to: d.appending(path: "liste.json")); try Data(count: 5).write(to: d.appending(path: "x.mp4"))
        XCTAssertEqual(Telechargements(dossier: d, configuration: .ephemeral).liste.map(\.titre), [f.titre])
    }
    /// Avec Google, chaque retrait suit : le dernier favori, un film décoché, et sans se perdre en changeant de profil.
    @MainActor func testRetraitsGoogle() async throws {
        let m = Magasin(reglages: UserDefaults(suiteName: UUID().uuidString)!); await m.ouvrirDemo()
        let g = m.echangeGoogle, f = m.vitrine.filmsRecents[0], vu = "vod:\(f.id)"; XCTAssertTrue(g.hasPrefix("google."))
        func passer(_ v: Echange.Valeurs) async -> Echange.Valeurs { _ = await m.recevoir(v, de: g); let r = m.completer(v, de: g); m.retenirEchange(g, r); return r }
        let cent = Oeuvre.film(try XCTUnwrap(m.vitrine.filmParId[101])); for k in m.maListe { let n = Int(k.split(separator: "-")[1])!; if let x = k.hasPrefix("film") ? m.vitrine.filmParId[n].map(Oeuvre.film) : m.vitrine.serieParId[n].map(Oeuvre.serie) { m.basculerListe(x) } }; m.postesFavoris.forEach { m.basculerFavori($0) }; XCTAssertTrue(m.maListe.isEmpty); for x in m.enCours { m.oublier(x) }
        var la = await passer(["fav_vod": .ensemble(["101"]), "continue": .texte("{}"), "watched": .ensemble([vu])])
        XCTAssertEqual(m.maListe, ["film-101"]); XCTAssertEqual(m.reprises[f.cleListe]?.terminee, true)
        // Le seul favori retiré ici ne revient pas du fichier, et le film décoché ici le reste.
        m.basculerListe(cent); m.marquerVu(f, false); la = await passer(la)
        XCTAssertTrue(m.maListe.isEmpty); XCTAssertEqual(Echange.ensemble(la, "fav_vod"), []); XCTAssertNil(m.reprises[f.cleListe]); XCTAssertFalse(Echange.ensemble(la, "watched").contains(vu))
        // Coché ici, puis décoché sur la télé.
        m.marquerVu(f, true); la = await passer(la); XCTAssertTrue(Echange.ensemble(la, "watched").contains(vu))
        la["watched"] = .ensemble(Echange.ensemble(la, "watched").subtracting([vu])); la = await passer(la)
        XCTAssertNil(m.reprises[f.cleListe]); XCTAssertFalse(Echange.ensemble(la, "watched").contains(vu))
        // Un épisode décoché là-bas : la série reste à reprendre, à cet épisode.
        let s = m.vitrine.seriesRecentes[0], l = try await m.details(.serie(s)).episodes, sid = s.versions[0].id; m.marquerVu([l[0]], s, true, parmi: l); la = await passer(la); let e = "ep:\(sid):\(l[0].id)"; XCTAssertTrue(Echange.ensemble(la, "watched").contains(e))
        la["watched"] = .ensemble(Echange.ensemble(la, "watched").subtracting([e])); la = await passer(la); XCTAssertFalse(Echange.ensemble(la, "watched").contains(e)); XCTAssertEqual(m.reprise(s, l[0])?.terminee, false); XCTAssertTrue(m.enCours.contains { $0.oeuvre.id == s.cleListe })
        let stable = await passer(la); XCTAssertTrue(Echange.pareil(stable, la), "Un échange sans nouveauté doit être stable")
        // Le dernier favori retiré sur la télé part d'ici aussi.
        m.basculerListe(cent); la = await passer(la); la["fav_vod"] = .ensemble([]); _ = await passer(la); XCTAssertTrue(m.maListe.isEmpty)
    }
    /// La télé répond, on fusionne, on lui rend ; si elle a changé entre-temps, on repart de ce qu'elle a.
    @MainActor func testLienTele() async throws {
        let r = LienTele.lire(Data("HTTP/1.1 200 OK\r\nETag: \"abc\"\r\nContent-Length: 2\r\n\r\n{}".utf8)); XCTAssertEqual(r.code, 200); XCTAssertEqual(r.marque, "\"abc\""); XCTAssertEqual(r.corps, Data("{}".utf8))
        XCTAssertEqual(LienTele.lire(Data("HTTP/1.1 200 OK\r\nContent-Length: 9\r\n\r\n{}".utf8)).code, 0); XCTAssertEqual(LienTele.lire(Data("rien".utf8)).code, 0)
        let m = Magasin(reglages: UserDefaults(suiteName: UUID().uuidString)!); await m.ouvrirDemo()
        let f = m.vitrine.filmsRecents[0], tv: Echange.Valeurs = ["fav_vod": .ensemble(["101"]), "audio": .texte("fr"), "continue": .texte("{}")]
        // Deux télés : retirer un favori sur l'une ne l'efface pas de ce que l'autre croit savoir.
        _ = await m.recevoir(tv, de: "salon"); m.retenirEchange("salon"); XCTAssertTrue(m.maListe.contains("film-101"))
        _ = await m.recevoir(["fav_vod": .ensemble([])], de: "chambre"); XCTAssertTrue(m.maListe.contains("film-101"))
        m.noter(m.media(f), 1200, 6000)
        let retour = m.completer(tv); XCTAssertNotEqual(retour, tv); XCTAssertEqual(retour["audio"], .texte("fr")); XCTAssertTrue(Echange.reprises(retour).contains { $0.cle == "vod:\(f.id)" })
        let relu = try XCTUnwrap(Echange.lire(Echange.ecrire(retour))); XCTAssertTrue(Echange.pareil(m.completer(relu), relu), "Un échange sans nouveauté doit être stable"); XCTAssertFalse(Echange.pareil(tv, retour))
        // Retirée de « Reprendre » ici : elle ne revient pas de la télé, sauf si on l'y a relancée depuis.
        m.retenirEchange("salon", relu)
        for x in m.enCours { m.oublier(x) }
        XCTAssertFalse(Echange.reprises(m.completer(relu, de: "salon")).contains { $0.cle == "vod:\(f.id)" })
        _ = await m.recevoir(relu, de: "salon"); XCTAssertNil(m.reprise(film: f))
        var e = Echange.reprises(relu); for i in e.indices { e[i].date += 60 }
        var plus = relu; plus["continue"] = .texte(Echange.texte(e)); _ = await m.recevoir(plus, de: "salon"); XCTAssertNotNil(m.reprise(film: f))
        // Retirée sur la télé : elle part d'ici. Une télé remise à neuf, elle, n'a rien retiré.
        m.retenirEchange("salon", plus); var moins = plus; moins["continue"] = .texte("{}"); _ = await m.recevoir(moins, de: "salon"); XCTAssertNil(m.reprise(film: f))
        m.noter(m.media(f), 1200, 6000); let liste = m.maListe; m.retenirEchange("salon", m.completer(moins))
        _ = await m.recevoir([:], de: "salon"); XCTAssertEqual(m.maListe, liste); XCTAssertNotNil(m.reprise(film: f))
        // Une série inconnue de l'iPhone au moment de l'échange n'a pas été « retirée » : la télé la garde.
        var inconnue = moins; inconnue["continue"] = .texte(Echange.texte([.init(cle: "ep:\(m.vitrine.seriesRecentes[0].id):999999", position: 300, duree: 3000, date: .now)]))
        _ = await m.recevoir(inconnue, de: "bureau"); m.retenirEchange("bureau", m.completer(inconnue, de: "bureau"))
        XCTAssertTrue(Echange.reprises(m.completer(inconnue, de: "bureau")).contains { $0.cle.hasSuffix(":999999") })
        // Une série finie sur la télé : ses épisodes vus sont cochés ici, puis elle sort de « Reprendre ».
        let s = m.vitrine.seriesRecentes[0], l = try await m.details(.serie(s)).episodes, der = try XCTUnwrap(l.last), sid = s.versions[0].id
        var serie = moins; serie["continue"] = .texte(Echange.texte([.init(cle: "ep:\(sid):\(der.id)", position: 300, duree: 3000, date: .now.addingTimeInterval(120))]))
        _ = await m.recevoir(serie, de: "salon"); m.retenirEchange("salon", serie); XCTAssertEqual(m.enCours.first { $0.oeuvre.id == s.cleListe }?.episode?.id, der.id)
        serie["continue"] = .texte("{}"); serie["watched"] = .ensemble(["ep:\(sid):\(der.id)"]); _ = await m.recevoir(serie, de: "salon")
        XCTAssertFalse(m.enCours.contains { $0.oeuvre.id == s.cleListe }); XCTAssertEqual(m.reprise(s, der)?.terminee, true)
        await m.repartirDeZero(); await m.attendreTout(); _ = await m.recevoir(tv, de: "salon"); XCTAssertTrue(m.maListe.contains("film-101"), "Repartir de zéro ne doit rien retirer à la télé")
        XCTAssertEqual(Magasin.marques("Serveur.exemple", "Nom", "cle"), ["8147f0b7759791de", "74049fe7f39b4530"])
    }
    /// Une fausse télé sur ce Mac : l'échange complet passe par le vrai réseau, avec un conflit au premier envoi.
    @MainActor func testLienTeleReseau() async throws {
        final class Fausse: @unchecked Sendable { var recu: [String] = []; var envois = 0; let verrou = NSLock() }
        let f = Fausse(), etat = Echange.ecrire(["fav_vod": .ensemble(["101"]), "continue": .texte("{}")])
        let l = try NWListener(using: .tcp); let pret = expectation(description: "prêt")
        l.stateUpdateHandler = { if case .ready = $0 { pret.fulfill() } }
        l.newConnectionHandler = { c in
            var d = Data()
            func lire() { c.receive(minimumIncompleteLength: 1, maximumLength: 65536) { x, _, fin, _ in
                if let x { d += x }
                let t = String(decoding: d, as: UTF8.self)
                guard let r = t.range(of: "\r\n\r\n"), let n = t[..<r.lowerBound].components(separatedBy: "Content-Length: ").last.flatMap({ Int($0.prefix(while: \.isNumber)) }), t[r.upperBound...].utf8.count >= n else { if !fin { lire() }; return }
                f.verrou.lock(); f.recu.append(t); let envoi = t.hasPrefix("PUT"); if envoi { f.envois += 1 }; let k = f.envois; f.verrou.unlock()
                let tete = envoi ? (k == 1 ? "412 Precondition Failed" : "200 OK") : "200 OK", corps = envoi ? Data("{}".utf8) : etat
                c.send(content: Data("HTTP/1.1 \(tete)\r\nETag: \"t\"\r\nX-Compte: a.b\r\nContent-Length: \(corps.count)\r\nConnection: close\r\n\r\n".utf8) + corps, contentContext: .finalMessage, isComplete: true, completion: .contentProcessed { _ in c.cancel() })
            } }
            c.start(queue: .global()); lire()
        }
        l.start(queue: .global()); await fulfillment(of: [pret], timeout: 10); defer { l.cancel() }
        let e = NWEndpoint.hostPort(host: "127.0.0.1", port: try XCTUnwrap(l.port))
        let g = await LienTele.demander(e, "GET", "/etat", ["X-Cle": "k"]); XCTAssertEqual(g.code, 200); XCTAssertEqual(g.marque, "\"t\""); XCTAssertEqual(g.compte ?? [], ["a", "b"]); XCTAssertNotNil(Echange.lire(g.corps))
        let gros = Data(repeating: 97, count: 300_000)
        let p1 = await LienTele.demander(e, "PUT", "/etat", ["If-Match": "\"t\""], gros), p2 = await LienTele.demander(e, "PUT", "/etat", [:], gros)
        XCTAssertEqual([p1.code, p2.code], [412, 200]); XCTAssertTrue(f.recu.first?.contains("X-Cle: k\r\n") == true); XCTAssertTrue(f.recu.last?.hasSuffix("aaa") == true)
        let mort = await LienTele.demander(.hostPort(host: "127.0.0.1", port: 9), "GET", "/etat"); XCTAssertEqual(mort.code, 0)
    }
    /// Deux abonnements : chacun retrouve ses favoris et ses reprises, rien ne passe de l'un à l'autre.
    @MainActor func testComptes() async throws {
        let r = UserDefaults(suiteName: UUID().uuidString)!, m = Magasin(reglages: r)
        let a = try XCTUnwrap(Compte(saisie: "http://a.exemple:80", utilisateur: "alice", motDePasse: "1")), b = try XCTUnwrap(Compte(saisie: "http://b.exemple:80", utilisateur: "bob", motDePasse: "2"))
        XCTAssertEqual(Magasin.Profil(compte: a).nom, "a.exemple · al•••"); XCTAssertNotEqual(Magasin.Profil(compte: a).id, Magasin.Profil(compte: b).id)
        r.set([1, 2], forKey: "favoris"); r.set(["film-9"], forKey: "liste"); r.set(["x"], forKey: "echangetele"); r.set("fr", forKey: "langue")
        m.archiver("A"); m.ouvrirArchive("B"); XCTAssertNil(r.array(forKey: "favoris")); XCTAssertNil(r.array(forKey: "liste")); XCTAssertNil(r.array(forKey: "echangetele")); XCTAssertEqual(r.string(forKey: "langue"), "fr")
        r.set([7], forKey: "favoris"); m.archiver("B"); m.ouvrirArchive("A")
        XCTAssertEqual(r.array(forKey: "favoris") as? [Int], [1, 2]); XCTAssertEqual(r.stringArray(forKey: "liste"), ["film-9"]); XCTAssertNil(r.dictionary(forKey: "archive.A")); XCTAssertNotNil(r.dictionary(forKey: "archive.B"))
    }
    /// Même serveur : les mêmes numéros. Un compte neuf y part avec ce que l'ancien avait ; ailleurs, d'une page blanche.
    func testMemeServeur() throws {
        let a = Magasin.empreinte(try XCTUnwrap(Compte(saisie: "http://a.exemple", utilisateur: "alice", motDePasse: "1"))), b = Magasin.empreinte(try XCTUnwrap(Compte(saisie: "http://A.exemple:8080", utilisateur: "bob", motDePasse: "2"))), c = Magasin.empreinte(try XCTUnwrap(Compte(saisie: "http://c.exemple", utilisateur: "bob2", motDePasse: "2")))
        XCTAssertTrue(zip(a, b).contains(where: ==)); XCTAssertFalse(zip(a, c).contains(where: ==))
    }
    /// Les téléchargements d'un compte attendent son retour, sans se mêler à ceux de l'autre.
    @MainActor func testTelechargementsParCompte() throws {
        let d = URL.temporaryDirectory.appending(path: UUID().uuidString); try FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        try Data("film".utf8).write(to: d.appending(path: "a.mp4")); try Data("direct".utf8).write(to: d.appending(path: "b.ts"))
        var x = Telecharge(id: "film-1", titre: "A", sousTitre: "", image: nil, fichier: "a.mp4", octets: 4, total: 4, etat: .fini); x.ajout = .now
        var y = Telecharge(id: "direct-1", titre: "Direct", sousTitre: "", image: nil, fichier: "b.ts", octets: 6, total: 6, etat: .fini); y.enregistrement = true
        try JSONEncoder().encode([x, y]).write(to: d.appending(path: "liste.json"))
        let t = Telechargements(dossier: d, configuration: .ephemeral); XCTAssertEqual(t.liste.count, 2)
        t.changerCompte(de: "A", vers: "B"); XCTAssertEqual(t.liste.map(\.id), ["direct-1"]); XCTAssertTrue(FileManager.default.fileExists(atPath: d.appending(path: "a.mp4").path))
        t.changerCompte(de: "B", vers: "A"); XCTAssertEqual(Set(t.liste.map(\.id)), ["film-1", "direct-1"])
        t.changerCompte(de: "A", vers: "B"); t.oublierCompte("A"); XCTAssertFalse(FileManager.default.fileExists(atPath: d.appending(path: "a.mp4").path))
        t.changerCompte(de: "B", vers: "A"); XCTAssertEqual(t.liste.map(\.id), ["direct-1"])
    }
    /// La barre du bas : trois places, ce qui en sort reste accessible, et un menu masqué n'y prend pas de place.
    @MainActor func testBarre() async throws {
        let r = UserDefaults(suiteName: UUID().uuidString)!, m = Magasin(reglages: r), place = m.places
        XCTAssertEqual(m.barreVisible, [.direct, .films, .series]); XCTAssertEqual(m.vuesDirect, [.direct, .guide, .sport, .twitch]); XCTAssertTrue(m.raccourcis.isEmpty)
        m.ranger(barre: [.direct, .twitch, .films]); XCTAssertEqual(m.vuesDirect, [.direct, .guide, .sport]); XCTAssertEqual(m.raccourcis, [.series])
        let n = Navigation(); n.ouvrir(.twitch, m); XCTAssertEqual(n.onglet, 7); n.ouvrir(.sport, m); XCTAssertEqual(n.onglet, 1); n.ouvrir(.series, m); XCTAssertEqual(n.onglet, 0); XCTAssertEqual(n.demande, .menu(.series))
        m.ranger(barre: [.films, .series, .twitch]); XCTAssertEqual(m.raccourcis, [.direct]); n.ouvrir(.guide, m); XCTAssertEqual(n.demande, .menu(.direct))
        m.cacher(.films, true); XCTAssertEqual(m.barreVisible, [.series, .twitch]); m.cacher(.recherche, true); XCTAssertEqual(m.places, place + 1)
        XCTAssertEqual(Magasin(reglages: r).barreVisible, [.series, .twitch])
        // Direct sans rien à montrer n'occupe pas d'onglet.
        for x in [MenuLucarne.direct, .guide, .sport] { m.cacher(x, true) }; m.ranger(barre: [.direct, .twitch]); XCTAssertEqual(m.barreVisible, [.twitch]); XCTAssertFalse(m.raccourcis.contains(.direct))
    }
    @MainActor func testProfilPrincipal() {
        let r = UserDefaults(suiteName: UUID().uuidString)!, m = Magasin(reglages: r); XCTAssertNil(m.moi); m.nommer("   ", 1); XCTAssertNil(m.moi); m.nommer(" Camille ", 3); XCTAssertEqual(m.moi?.nom, "Camille"); XCTAssertEqual(Magasin(reglages: r).moi?.couleur, 3); XCTAssertEqual(m.personne.cle, "")
        let x = Jumelage.Message(cles: ["tmdb": "k"], moi: m.moi); XCTAssertEqual(Jumelage.lire(Jumelage.ecrire(x))?.moi, m.moi)
        let c = Nuage.lire(Nuage.ecrire(.init(moi: m.moi))); XCTAssertEqual(c?.moi, m.moi); XCTAssertNil(Nuage.lire(Nuage.ecrire(.init()))?.moi)
    }
    @MainActor func testMiseAJour() {
        XCTAssertEqual(MiseAJour.nom(Data(#"{"nom":"2.2"}"#.utf8)), "2.2"); XCTAssertNil(MiseAJour.nom(Data("<html>".utf8))); XCTAssertNil(MiseAJour.nom(Data(#"{"nom":"tout de suite"}"#.utf8)))
        XCTAssertTrue(MiseAJour.plusRecente("2.10", que: "2.9")); XCTAssertFalse(MiseAJour.plusRecente("2.1", que: "2.1")); XCTAssertFalse(MiseAJour.plusRecente("2.0", que: "2.1"))
        let r = UserDefaults(suiteName: UUID().uuidString)!; r.set("9.0", forKey: "maj.nom")
        let m = MiseAJour(reglages: r, ici: "2.1"); XCTAssertEqual(m.neuve, "9.0"); m.active = false; XCTAssertNil(m.neuve); XCTAssertNil(MiseAJour(reglages: r, ici: "2.1").neuve)
        // Toujours 1.0, mais construite plus tard.
        XCTAssertEqual(MiseAJour.bati(Data(#"{"nom":"1.0","bati":130}"#.utf8)), 130); let q = UserDefaults(suiteName: UUID().uuidString)!; q.set("1.0", forKey: "maj.nom"); q.set(130, forKey: "maj.bati")
        XCTAssertEqual(MiseAJour(reglages: q, ici: "1.0", bati: 122).neuve, "1.0"); XCTAssertNil(MiseAJour(reglages: q, ici: "1.0", bati: 130).neuve)
        let f = Tmdb.fiche(["next_episode_to_air": ["season_number": 2, "episode_number": 7, "air_date": "2027-01-07"]], serie: true); XCTAssertEqual(f.prochain?.numero, 7); XCTAssertNil(Tmdb.fiche([:]).prochain)
    }
    @MainActor func testSiriEtChat() {
        let l = ["TF1 Séries Films", "TF1", "France 2", "beIN SPORTS 1", "L'Équipe", "Canal+"].enumerated().map { ChainesSiri.Entree(id: $0.offset, nom: $0.element, proche: false) }
        for (q, r) in [("tf1", "TF1"), ("TF 1", "TF1"), ("france2", "France 2"), ("bein sport 1", nil), ("bein sports 1", "beIN SPORTS 1"), ("l'equipe", "L'Équipe")] as [(String, String?)] { XCTAssertEqual(ChainesSiri.chercher(q, l).first?.nom, r, q) }
        var c = Calendar(identifier: .gregorian); c.timeZone = TimeZone(identifier: "Europe/Paris")!
        func t(_ m: Int, _ j: Int, _ h: Int) -> Date { c.date(from: DateComponents(year: 2027, month: m, day: j, hour: h))! }
        XCTAssertEqual(Humeur.du(t(3, 4, 3), match: true, calendrier: c), .dort); XCTAssertEqual(Humeur.du(t(12, 24, 21), calendrier: c), .noel); XCTAssertEqual(Humeur.du(t(12, 24, 21), match: true, calendrier: c), .match); XCTAssertEqual(Humeur.du(t(6, 1, 21), calendrier: c), .eveille)
        XCTAssertTrue(Lecteur.toujoursVLC("avvvv", depuis: .now)); XCTAssertFalse(Lecteur.toujoursVLC("aavvv", depuis: .now)); XCTAssertFalse(Lecteur.toujoursVLC("vvvv", depuis: .now)); XCTAssertFalse(Lecteur.toujoursVLC("vvvvv", depuis: .now.addingTimeInterval(-8 * 86400)))
    }
    func testBornes() {
        XCTAssertEqual(ServeurLocal.bornes("Range: bytes=0-", 10), 0..<10); XCTAssertEqual(ServeurLocal.bornes("range: bytes=-3", 10), 7..<10); XCTAssertEqual(ServeurLocal.bornes("Range: bytes=8-99", 10), 8..<10); XCTAssertNil(ServeurLocal.bornes("Range: bytes=12-", 10))
    }
    @MainActor func testTelechargement() async throws {
        FauxServeur.reponses = ["/movie/a.mp4": (200, "video/mp4", Data(count: 400_000)), "/movie/b.mp4": (404, "text/html", Data("non".utf8))]
        let c = URLSessionConfiguration.ephemeral; c.protocolClasses = [FauxServeur.self]
        let d = URL.temporaryDirectory.appending(path: UUID().uuidString), t = Telechargements(dossier: d, configuration: c)
        t.wifiSeul = false
        t.adresse = { URL(string: "http://faux.test/movie/\($0.id == "film-100" ? "a" : "b").mp4") }
        let m = Magasin(reglages: UserDefaults(suiteName: UUID().uuidString)!); await m.ouvrirDemo()
        func media(_ i: Int) -> Media { var x = m.media(m.vitrine.filmParId[i]!); x.flux = [Flux(url: URL(string: "http://faux.test/movie/x.mp4")!, moteur: .natif, format: .mp4)]; return x }
        t.bloquer(true); t.ajouter(media(100)); t.ajouter(media(101)); XCTAssertEqual(t.liste.map(\.etat), [.attente, .attente])
        t.bloquer(false)
        for _ in 0..<60 where t.liste.contains(where: { $0.etat == .attente || $0.etat == .encours }) { try await Task.sleep(for: .milliseconds(100)) }
        XCTAssertEqual(t.liste.map(\.etat), [.fini, .erreur])
        // Une fois sur l'iPhone, le fichier passe devant le serveur, y compris vers la télé.
        m.fichierLocal = { t.local($0) }
        let f = m.media(m.vitrine.filmParId[100]!); XCTAssertEqual(f.flux.first?.url.isFileURL, true); XCTAssertEqual(EnvoiTele.plan(f).first?.url.isFileURL, true); XCTAssertGreaterThan(EnvoiTele.plan(f).count, 1)
        // L'appli relancée retrouve sa liste.
        XCTAssertEqual(Telechargements(dossier: d, configuration: .ephemeral).liste.first?.etat, .fini)
        t.retirer("film-100"); XCTAssertNil(t.local("film-100"))
    }
    /// Un film de 240 Mo qui change de main en route (réglage, écran éteint, retour, lecture) arrive entier et dans l'ordre.
    @MainActor func testTelechargementsQuiChangentDeMain() async throws {
        let avant = UserDefaults.standard.object(forKey: "telechargements.wifi"); defer { UserDefaults.standard.set(avant, forKey: "telechargements.wifi") }
        var bloc = Data(count: 1_000_000); let gros = URL.temporaryDirectory.appending(path: "gros-\(UUID().uuidString)"); defer { try? FileManager.default.removeItem(at: gros) }
        FileManager.default.createFile(atPath: gros.path, contents: nil); let h = try FileHandle(forWritingTo: gros)
        for i in 0..<240 { bloc[0] = UInt8(i); bloc[999_999] = UInt8(255 - i); try h.write(contentsOf: bloc) }; try h.close()
        let s = ServeurLocal { l in l.contains("absent") ? .init(code: 404) : .init(type: "video/mp4", fichier: gros) }
        let ouvert = await s.demarrer(), port = try XCTUnwrap(ouvert); defer { s.arreter() }
        let m = Magasin(reglages: UserDefaults(suiteName: UUID().uuidString)!); await m.ouvrirDemo()
        let u = URL(string: "http://127.0.0.1:\(port)/film.mp4")!
        var x = m.media(m.vitrine.filmParId[100]!); x.flux = [Flux(url: u, moteur: .natif, format: .mp4)]
        let d = URL.temporaryDirectory.appending(path: UUID().uuidString), t = Telechargements(dossier: d, session: "essai.\(UUID().uuidString)"); defer { try? FileManager.default.removeItem(at: d) }
        t.adresse = { _ in u }; t.sursis = 0
        func attendre(_ s: Double, _ c: () -> Bool) async throws { for _ in 0..<Int(s * 100) where !c() { try await Task.sleep(for: .milliseconds(10)) } }
        for cas in ["ouverte", "reglage", "fermee", "allerRetour", "lecture"] {
            t.wifiSeul = cas == "reglage"
            let debut = Date.now
            t.ajouter(x); try await attendre(10) { (t.liste.first?.total ?? 0) > 0 }
            let quand = t.liste.first?.octets ?? -1
            switch cas {
            case "reglage": t.wifiSeul = false
            case "fermee": t.premierPlan(false)
            case "allerRetour": t.premierPlan(false); try await Task.sleep(for: .milliseconds(400)); t.premierPlan(true)
            case "lecture": XCTAssertTrue(t.bloquer(true) || t.liste.first?.etat == .fini); try await Task.sleep(for: .milliseconds(300)); t.bloquer(false)
            default: break
            }
            try await attendre(90) { t.liste.first?.etat == .fini || t.liste.first?.etat == .erreur }
            print("CHANGE \(cas) : \(t.liste.first?.etat.rawValue ?? "?") \(t.liste.first?.motif ?? "") bascule à \(quand), \(Date.now.timeIntervalSince(debut)) s")
            XCTAssertEqual(t.liste.first?.etat, .fini, cas)
            if let f = t.local("film-100") { XCTAssertTrue(FileManager.default.contentsEqual(atPath: f.path, andPath: gros.path), cas) }
            if cas == "fermee" { t.premierPlan(true); try await Task.sleep(for: .seconds(1)) }
            t.retirer("film-100")
            XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: d.path), ["liste.json"], cas)
        }
        t.adresse = { _ in URL(string: "http://127.0.0.1:\(port)/absent.mp4")! }
        t.ajouter(x); try await attendre(10) { t.liste.first?.etat == .erreur }; XCTAssertEqual(t.liste.first?.etat, .erreur); t.retirer("film-100")
    }
    /// Un MKV au son Dolby arrive sur la télé en AAC : bons canaux, bonne heure, aucun trou entre les morceaux.
    func testSonDolbyPourLaTele() throws {
        let u = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "film-dolby", withExtension: "mkv")), m = try XCTUnwrap(Matroska(u))
        let d = try XCTUnwrap(Decoupage(m, conversion: SonTele.conversion)); XCTAssertTrue(d.pret)
        for n in 0..<2 {
            var t = try XCTUnwrap(d.reponse("a\(n).mp4")).corps
            for k in 0..<d.nombre { t += try XCTUnwrap(d.reponse("a\(n)-\(k).m4s")).corps }
            let f = URL.temporaryDirectory.appending(path: "son-\(UUID().uuidString).m4a"); try t.write(to: f); defer { try? FileManager.default.removeItem(at: f) }
            let l = try AVAudioFile(forReading: f), b = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: l.processingFormat, frameCapacity: AVAudioFrameCount(l.length))); try l.read(into: b)
            let v = try XCTUnwrap(b.floatChannelData), nb = Int(b.frameLength), r = l.processingFormat.sampleRate
            XCTAssertEqual(l.processingFormat.channelCount, 2)
            func force(_ c: Int, _ a: Double, _ z: Double) -> Float { let i = Int(a * r), j = min(nb, Int(z * r)); return j > i ? (stride(from: i, to: j, by: 1).reduce(Float(0)) { $0 + v[c][$1] * v[c][$1] } / Float(j - i)).squareRoot() : 0 }
            let seuil: Float = 0.05, debut = stride(from: 2.5, to: 3.5, by: 0.002).first { force(0, $0, $0 + 0.004) > seuil } ?? 0
            let creux = stride(from: 3.2, to: Double(nb) / r - 0.2, by: 0.01).map { force(0, $0, $0 + 0.01) }.min() ?? 0
            // AVAudioFile retire toujours les 2 112 premiers échantillons d'un AAC ; un lecteur vidéo, non.
            print("DOLBY \(n) : gauche seule \(force(0, 1.2, 1.8)) / \(force(1, 1.2, 1.8)), centre \(force(0, 4, 5)) / \(force(1, 4, 5)), arrivée \(debut) s, creux \(creux), durée \(Double(nb) / r)")
            XCTAssertGreaterThan(force(0, 1.2, 1.8), 0.15); XCTAssertLessThan(force(1, 1.2, 1.8), 0.02)
            XCTAssertGreaterThan(force(0, 4, 5), 0.1); XCTAssertEqual(force(0, 4, 5), force(1, 4, 5), accuracy: 0.02)
            XCTAssertEqual(debut, 3 - 2112 / 48_000, accuracy: 0.02); XCTAssertGreaterThan(creux, 0.1); XCTAssertEqual(Double(nb) / r, 14, accuracy: 0.2)
        }
    }
    /// Le même film, servi comme à la télé et lu par le lecteur d'Apple : image, deux langues, sous-titres, avance rapide.
    @MainActor func testMkvEnMorceaux() async throws {
        let u = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "film-dolby", withExtension: "mkv"))
        let f = ServeurLocal { l in l.contains("absent") ? .init(code: 404) : .init(type: "video/x-matroska", fichier: u) }
        let ouvert = await f.demarrer(), port = try XCTUnwrap(ouvert); defer { f.arreter() }
        for x in [u, URL(string: "http://127.0.0.1:\(port)/film.mkv")!] {
            let r = Relais(); defer { r.arreter() }
            let servi = await r.decouper(x, francais: true, ajout: Srt.vtt([Replique(debut: 1, fin: 2, texte: "Ajouté")], decalage: 0.5), hote: "127.0.0.1"), a = try XCTUnwrap(servi)
            let (liste, _) = try await URLSession.shared.data(from: a); let texte = String(decoding: liste, as: UTF8.self)
            XCTAssertTrue(texte.contains("Ajoutés dans Lucarne")); XCTAssertFalse(a.absoluteString.contains("dolby"))
            let (v, _) = try await URLSession.shared.data(from: a.deletingLastPathComponent().appending(path: "sous.vtt")); XCTAssertTrue(String(decoding: v, as: UTF8.self).contains("00:00:01.500 --> 00:00:02.500"))
            let (_, non) = try await URLSession.shared.data(from: a.deletingLastPathComponent().appending(path: "a9-0.m4s")); XCTAssertEqual((non as? HTTPURLResponse)?.statusCode, 404)
            let p = AVPlayer(url: a), w = UIWindow(frame: CGRect(x: 0, y: 0, width: 320, height: 180)), c = AVPlayerLayer(player: p); c.frame = w.bounds; w.layer.addSublayer(c); w.isHidden = false
            p.isMuted = true; p.play()
            for _ in 0..<150 where p.currentTime().seconds < 2 { try await Task.sleep(for: .milliseconds(100)) }
            let i = try XCTUnwrap(p.currentItem), sons = try await i.asset.loadMediaSelectionGroup(for: .audible), duree = try await i.asset.load(.duration).seconds
            print("MORCEAUX \(x.isFileURL ? "téléchargé" : "à distance") : \(i.status.rawValue) \(String(describing: i.error)), position \(p.currentTime().seconds), durée \(duree), sons \(sons?.options.map(\.displayName) ?? []), image \(c.isReadyForDisplay)")
            XCTAssertGreaterThan(p.currentTime().seconds, 1.9); XCTAssertEqual(duree, 14, accuracy: 0.3); XCTAssertEqual(sons?.options.count, 3); XCTAssertTrue(c.isReadyForDisplay)
            await p.seek(to: CMTime(seconds: 9, preferredTimescale: 600))
            for _ in 0..<80 where p.currentTime().seconds < 10 { try await Task.sleep(for: .milliseconds(100)) }
            XCTAssertGreaterThan(p.currentTime().seconds, 9.9); p.pause()
        }
        // Le même serveur, en fichier entier : la télé en demande un bout au milieu.
        let r = Relais(); defer { r.arreter() }
        let servi = await r.devancer(URL(string: "http://127.0.0.1:\(port)/film.mkv")!, hote: "127.0.0.1"), absent = await r.devancer(URL(string: "http://127.0.0.1:\(port)/absent.mkv")!, hote: "127.0.0.1")
        XCTAssertNil(absent)
        var q = URLRequest(url: try XCTUnwrap(servi)); q.setValue("bytes=5000-9999", forHTTPHeaderField: "Range")
        let (bout, rep) = try await URLSession.shared.data(for: q)
        XCTAssertEqual((rep as? HTTPURLResponse)?.statusCode, 206); XCTAssertEqual(bout, try Data(contentsOf: u)[5000..<10_000])
        let plan = EnvoiTele.plan(Media(id: "film-1", titre: "", sousTitre: "", image: nil, contexte: .externe(direct: false), flux: Magasin.locaux(u)))
        XCTAssertEqual(plan.map(\.decoupe), [true, false])
    }
    @MainActor func testBoutonsVolume() {
        XCTAssertTrue(BoutonsVolume.pourLaTele(actif: true, verrouille: false, autreSon: true), "Lucarne à l'écran")
        XCTAssertFalse(BoutonsVolume.pourLaTele(actif: false, verrouille: false, autreSon: false), "une autre appli garde ses boutons")
        XCTAssertTrue(BoutonsVolume.pourLaTele(actif: false, verrouille: true, autreSon: false)); XCTAssertFalse(BoutonsVolume.pourLaTele(actif: false, verrouille: true, autreSon: true))
    }
    func testPlage() {
        XCTAssertEqual(Ecrivain.plage("bytes 100-999/1000")?.0, 100); XCTAssertEqual(Ecrivain.plage("bytes 100-999/1000")?.1, 1000)
        XCTAssertEqual(Ecrivain.plage("bytes 0-9/*")?.1, 0); XCTAssertNil(Ecrivain.plage(nil)); XCTAssertNil(Ecrivain.plage("n'importe quoi"))
    }
    @MainActor func testEchange() async throws {
        let m = Magasin(reglages: UserDefaults(suiteName: UUID().uuidString)!); await m.ouvrirDemo()
        let s = m.vitrine.seriesRecentes[0], e = try await m.details(.serie(s)).episodes, seul = m.postesFavoris.count
        let tv: Echange.Valeurs = ["aspect": .entier(1), "fav_live": .ensemble(["9003", "9010"]), "fav_vod": .ensemble(["100"]), "watched": .ensemble([]),
                                   "continue": .texte(Echange.texte([.init(cle: "vod:103", position: 600, duree: 6000, date: .now), .init(cle: "ep:\(s.id):\(e[1].id)", position: 0, duree: 0, date: .now, suivant: true)]))]
        let r = await m.recevoir(tv)
        // 9003 est la 4K d'une chaîne déjà favorite : pas de doublon.
        XCTAssertEqual(m.postesFavoris.count, seul + 1, r); XCTAssertTrue(m.oeuvresListe.contains { $0.id == "film-100" })
        XCTAssertEqual(m.reprise(film: m.vitrine.filmParId[103]!)?.position, 600); XCTAssertEqual(m.enCours.first { $0.oeuvre.id == s.cleListe }?.episode?.id, e[1].id)
        let v = m.completer(tv)
        XCTAssertEqual(v["aspect"], .entier(1)); XCTAssertTrue(Echange.ensemble(v, "fav_live").contains("9003")); XCTAssertEqual(Echange.ensemble(v, "fav_live").count, m.postesFavoris.count)
        XCTAssertTrue(Echange.reprises(v).contains { $0.cle == "ep:\(s.id):\(e[1].id)" && $0.suivant })
        m.retenirEchange()
        // Retiré sur la TV depuis : retiré ici aussi.
        var apres = v; apres["fav_vod"] = .ensemble(Echange.ensemble(v, "fav_vod").subtracting(["100"])); _ = await m.recevoir(apres)
        XCTAssertFalse(m.oeuvresListe.contains { $0.id == "film-100" })
    }
    func testWidgets() throws { let d = try JSONEncoder().encode(ContenuWidgets.exemple); XCTAssertEqual(try JSONDecoder().decode(ContenuWidgets.self, from: d).films.count, 8); XCTAssertNotNil(ContenuWidgets.dossier, "Le groupe partagé manque") }
    @MainActor func testChargerGrille() async throws {
        FauxServeur.reponses = ["/xmltv.php": (200, "text/xml", Data("<tv></tv>".utf8)), "/refus.php": (403, "text/html", Data())]
        let c = URLSessionConfiguration.ephemeral; c.protocolClasses = [FauxServeur.self]
        let bon = await Magasin.chargerGrille(URL(string: "http://faux.test/xmltv.php")!, c) { _ in }
        XCTAssertEqual(try String(contentsOf: bon.get(), encoding: .utf8), "<tv></tv>")
        let refus = await Magasin.chargerGrille(URL(string: "http://faux.test/refus.php")!, c) { _ in }
        guard case .failure(let e) = refus else { return XCTFail("Un refus passe pour une réussite") }
        XCTAssertEqual(e as? ErreurLucarne, .serveur(403))
        // Arrêter rend la main tout de suite.
        let t = Task { await Magasin.chargerGrille(URL(string: "http://10.255.255.1/xmltv.php")!, .ephemeral) { _ in } }
        try await Task.sleep(for: .milliseconds(300)); t.cancel()
        guard case .failure = await t.value else { return XCTFail("L'arrêt ne coupe pas le téléchargement") }
    }
}
