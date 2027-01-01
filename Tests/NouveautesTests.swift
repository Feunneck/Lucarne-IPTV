import XCTest
@testable import Lucarne

/// Les mêmes cas que sur la télé : les deux applis doivent lire une liste de la même façon.
final class NouveautesTests: XCTestCase {
    private func liste(_ s: String) -> [ListeM3U.Entree] { var l: [ListeM3U.Entree] = []; XCTAssertNotNil(ListeM3U.lire(Data(s.utf8)) { l.append($0) }); return l }

    func testListeVirgule() {
        let l = liste("\u{FEFF}#EXTM3U\r\n#EXTINF:-1 tvg-id=\"Un.fr\" group-title=\"Infos, débats\",Chaîne 1, HD\r\n#EXTVLCOPT:http-user-agent=x\r\nhttp://h/a.ts\r\n")
        XCTAssertEqual(l.count, 1); XCTAssertEqual(l.first?.nom, "Chaîne 1, HD"); XCTAssertEqual(l.first?.groupe, "Infos, débats"); XCTAssertEqual(l.first?.epg, "Un.fr"); XCTAssertEqual(l.first?.genre, .direct)
    }
    func testListeGenres() {
        let l = liste("#EXTM3U\n#EXTINF:-1 group-title=\"Cinéma\",Un film (2020)\nhttp://h/movie/a/b/12.mkv\n#EXTINF:-1 group-title=\"Séries FR\",La série S02 E05\nhttp://h/series/a/b/99.mp4\n#EXTINF:-1,Autre 1x03\nhttp://h/x.mp4\n#EXTINF:-1,Plus S01E01\nhttp://h/live/plus.m3u8\n#EXTINF:-1,Chaîne\n#EXTGRP:Sport\nhttp://h/123\n")
        XCTAssertEqual(l.map(\.genre), [.film, .episode, .episode, .direct, .direct]); guard l.count == 5 else { return }
        XCTAssertEqual(l[1].serie, "La série"); XCTAssertEqual(l[1].saison, 2); XCTAssertEqual(l[1].numero, 5); XCTAssertEqual(l[2].serie, "Autre"); XCTAssertEqual(l[4].groupe, "Sport"); XCTAssertEqual(l[0].format, "mkv")
        XCTAssertNil(ListeM3U.lire(Data("<html><body>Erreur</body></html>".utf8)) { _ in })
    }
    func testListeRediffusion() {
        func u(_ a: String, _ url: String) -> String? { let e = ListeM3U.entree("#EXTINF:-1 \(a),A", url, nil); return e.rattrapage.map { ListeM3U.rediffusion(e.url, $0, e.source, debut: 1_700_000_000, minutes: 60, maintenant: 1_700_010_000) } }
        XCTAssertNil(u("", "http://h/a.m3u8"))
        XCTAssertEqual(u("catchup=\"shift\" catchup-days=\"7\"", "http://h/a.m3u8"), "http://h/a.m3u8?utc=1700000000&lutc=1700010000")
        XCTAssertEqual(u("catchup=\"append\" catchup-source=\"?s={utc}&d={duration}\"", "http://h/a.m3u8"), "http://h/a.m3u8?s=1700000000&d=3600")
        XCTAssertEqual(u("catchup=\"default\" catchup-source=\"http://h/r/{Y}-{m}-{d}/{duration:60}\"", "http://h/a.m3u8"), "http://h/r/2023-11-14/60")
        XCTAssertEqual(u("catchup=\"flussonic\"", "http://h/c/index.m3u8?token=x"), "http://h/c/archive-1700000000-3600.m3u8?token=x")
        XCTAssertEqual(u("catchup=\"xc\"", "http://h:80/live/a/b/12.ts")?.hasPrefix("http://h:80/timeshift/a/b/60/"), true)
    }
    func testListeCompte() throws {
        XCTAssertNil(ListeM3U.lien("http://h:80/get.php?username=a&password=b&type=m3u_plus")); XCTAssertNotNil(ListeM3U.lien("https://h/liste.m3u")); XCTAssertNil(ListeM3U.lien("h.tld:8080"))
        let c = try XCTUnwrap(Compte(liste: "https://h/prive/cle123.m3u", guide: "https://g/g.xml"))
        XCTAssertFalse((c.serveur.absoluteString + c.utilisateur).contains("cle123")); XCTAssertEqual(c.adresseGuide, "https://g/g.xml"); XCTAssertTrue(c.estListe); XCTAssertEqual(c.adresseListe, "https://h/prive/cle123.m3u")
        XCTAssertNotEqual(Magasin.empreinte(c), Magasin.empreinte(try XCTUnwrap(Compte(liste: "https://h/prive/autre.m3u", guide: ""))))
    }
    /// Cent mille titres : la lecture reste courte, et les adresses se retrouvent par numéro.
    func testListeVolume() {
        var s = "#EXTM3U\n"; for i in 1...100_000 { s += "#EXTINF:-1 tvg-id=\"\" tvg-logo=\"http://h/\(i).jpg\" group-title=\"Groupe \(i % 90)\",Titre \(i)\nhttp://h/movie/u/p/\(i).mkv\n" }
        let d = Data(s.utf8), t = Date.now; var n = 0; _ = ListeM3U.lire(d) { _ in n += 1 }; print("LISTE 100 000 titres :", Date.now.timeIntervalSince(t)); XCTAssertEqual(n, 100_000); XCTAssertLessThan(Date.now.timeIntervalSince(t), 20)
    }
    func testCategoriesEnfant() {
        func c(_ n: String) -> Categorie { Categorie(id: "1", nom: n) }
        for n in ["FR | ENFANTS", "Kids", "Dessins animés", "Disney +", "Animation"] { XCTAssertTrue(c(n).estJeunesse, n) }
        for n in ["Action", "Sport", "Adultes", "XXX Animation"] { XCTAssertFalse(c(n).estJeunesse, n) }
    }
    func testRayonDoublon() {
        func c(_ n: String) -> Categorie { Categorie(id: "1", nom: n) }
        for n in ["Films Récemment Ajoutés", "RECEMMENT AJOUTE", "FR | NOUVEAUTÉS", "Nouveauté", "⚡ Recently Added", "NEW RELEASES", "LATEST", "Latest Movies", "Ajouts récents", "Dernières sorties", "VOD | NEWLY ADDED", "Just Added"] {
            XCTAssertTrue(c(n).estNouveautes, n); XCTAssertFalse(rayonUnique(c(n), recentsVides: false, notesVides: false), n)
        }
        for n in ["Action", "Comédie", "Nouvelle-Zélande", "Le Nouveau Monde", "Cinéma récent 2024"] { XCTAssertFalse(c(n).estNouveautes, n) }
        for n in ["Les mieux notés", "TOP FILMS", "TOP 250 IMDB", "Meilleurs films", "Best Rated", "Top Rated"] {
            XCTAssertTrue(c(n).estMieuxNotes, n); XCTAssertFalse(rayonUnique(c(n), recentsVides: false, notesVides: false), n)
        }
        for n in ["Top Gun", "Stop Motion", "Action"] { XCTAssertFalse(c(n).estMieuxNotes, n) }
        // Si l'appli n'a pas pu calculer sa propre rangée (pas de dates d'ajout, pas de notes), on garde le rayon du fournisseur.
        XCTAssertTrue(rayonUnique(c("Nouveautés"), recentsVides: true, notesVides: false))
        XCTAssertTrue(rayonUnique(c("Top 100"), recentsVides: false, notesVides: true))
        XCTAssertTrue(rayonUnique(c("Action"), recentsVides: false, notesVides: false))
    }
    /// Ni par une liste, ni par un numéro venu d'un lien ou d'un widget.
    func testCatalogueEnfant() {
        var c = Catalogue(); c.categoriesFilms = [Categorie(id: "1", nom: "Action"), Categorie(id: "2", nom: "FR - Enfants")]
        c.films = [1, 2].map { n in Film(titre: "Film \(n)", cle: "film\(n)", annee: nil, affiche: nil, note: nil, ajout: 0, tmdb: 0, versions: [Version(id: n, nom: "Film \(n)", langue: nil, poids: 0, format: "mkv", categorie: "\(n)")], bandeAnnonce: nil) }
        let v = Vitrine.preparer(c, masquees: [], adulte: true, enfant: true); XCTAssertNil(v.filmParId[1]); XCTAssertNotNil(v.filmParId[2]); XCTAssertEqual(v.nbFilms, 1)
        XCTAssertNotNil(Vitrine.preparer(c, masquees: [], adulte: false).filmParId[1])
    }
    func testCodeParental() {
        defer { CodeParental.poser(nil) }
        CodeParental.poser("1234"); XCTAssertTrue(CodeParental.actif); XCTAssertTrue(CodeParental.bon("1234"))
        for _ in 0..<5 { XCTAssertFalse(CodeParental.bon("0000")) }
        XCTAssertGreaterThan(CodeParental.attente, 0); XCTAssertFalse(CodeParental.bon("1234"), "Après cinq erreurs, il faut attendre")
        CodeParental.poser(nil); XCTAssertFalse(CodeParental.actif)
    }
    /// Chacun garde ses favoris et ses menus ; un profil enfant ne voit que la jeunesse.
    @MainActor func testPersonnes() async throws {
        let d = UserDefaults(suiteName: "personnes-essai")!; d.removePersistentDomain(forName: "personnes-essai"); defer { d.removePersistentDomain(forName: "personnes-essai") }
        let m = Magasin(reglages: d); m.cacher(.sport, true); XCTAssertEqual(m.menusMasques, [.sport])
        let p = Personne.neuve(m.personnes, " Lou ", true); XCTAssertEqual(p.nom, "Lou"); m.garder(p); await m.choisir(p)
        XCTAssertEqual(m.personne.id, p.id); XCTAssertEqual(m.menusMasques, [.sport, .twitch]); m.cacher(.twitch, false)
        await m.choisir(.principal); XCTAssertEqual(m.menusMasques, [.sport]); XCTAssertEqual(Magasin(reglages: d).personnes.map(\.nom), ["Moi", "Lou"])
        await m.retirer(p); XCTAssertEqual(m.personnes.count, 1)
    }
    /// Une sauvegarde faite par l'un, relue chez l'autre : chacun retrouve les siennes.
    @MainActor func testSauvegardePersonnes() async throws {
        func reglages(_ n: String) -> UserDefaults { let d = UserDefaults(suiteName: n)!; d.removePersistentDomain(forName: n); d.set(["a", "b"], forKey: "empreinte"); return d }
        let d1 = reglages("sauve-un"), d2 = reglages("sauve-deux"); defer { for n in ["sauve-un", "sauve-deux"] { UserDefaults().removePersistentDomain(forName: n) } }
        d1.set([1], forKey: "favoris"); let m = Magasin(reglages: d1); let p = Personne.neuve(m.personnes, "Lou", false); m.garder(p); await m.choisir(p)
        XCTAssertNil(d1.object(forKey: "favoris"), "Lou part d'une page blanche"); d1.set([2], forKey: "favoris"); m.cacher(.films, true)
        let f = try Data(contentsOf: try XCTUnwrap(m.exporter()))
        d2.set([9], forKey: "favoris"); let n = Magasin(reglages: d2); let lu = await n.importer(f); XCTAssertTrue(lu)
        XCTAssertEqual(n.personne.id, p.id); XCTAssertEqual(d2.array(forKey: "favoris") as? [Int], [2]); XCTAssertEqual(n.menusMasques, [.films])
        await n.choisir(.principal); XCTAssertEqual(d2.array(forKey: "favoris") as? [Int], [1])
    }
    func testVuesDuDirect() {
        XCTAssertEqual(DirectView.Vue.affichees([.sport, .guide]), [.chaines, .twitch]); XCTAssertTrue(DirectView.Vue.affichees([.direct, .sport, .guide, .twitch]).isEmpty)
    }
    @MainActor func testTwitch() async throws {
        XCTAssertFalse(Twitch.clientValable("ABC")); XCTAssertTrue(Twitch.clientValable(String(repeating: "a1", count: 15)))
        XCTAssertEqual(Twitch.compte(950), "950"); XCTAssertEqual(Twitch.compte(1840), "1,8 k"); XCTAssertEqual(Twitch.compte(23_400), "23 k"); XCTAssertTrue(Twitch.page("abc").contains("parent:[\"localhost\"]"))
        let t = Twitch(); defer { t.oublier(); t.changerClient() }
        t.repondre = { r in
            let u = r.url!.absoluteString, corps = String(decoding: r.httpBody ?? Data(), as: UTF8.self)
            func j(_ s: String) -> (Int, Data) { (200, Data(s.utf8)) }
            if u.hasSuffix("/device") { XCTAssertTrue(corps.contains("user%3Aread%3Afollows")); return j(#"{"device_code":"d","user_code":"ABCD","verification_uri":"https://www.twitch.tv/activate","interval":3,"expires_in":60}"#) }
            if u.hasSuffix("/token") { return j(#"{"access_token":"x","refresh_token":"y"}"#) }
            if u.hasSuffix("/validate") { return j(#"{"user_id":"7","login":"camille"}"#) }
            if u.contains("streams/followed") { return j(#"{"data":[{"user_login":"a","user_name":"A","viewer_count":5},{"user_login":"b","user_name":"B","viewer_count":9}]}"#) }
            return j(#"{"data":[]}"#)
        }
        XCTAssertTrue(t.poserClient(String(repeating: "a1", count: 15))); await t.relier()
        XCTAssertEqual(t.etape, .pret); XCTAssertEqual(t.nom, "camille"); XCTAssertEqual(t.suivis?.map(\.login), ["b", "a"])
    }
    func testTrakt() throws {
        let f = Trakt.corpsVu(.init(tmdb: 12), .now), e = Trakt.corpsPause(.init(tmdb: 5, saison: 2, numero: 3), 41.26)
        XCTAssertNotNil(f["movies"]); XCTAssertNil(f["shows"]); XCTAssertEqual(e["progress"] as? Double, 41.3); XCTAssertEqual((e["episode"] as? [String: Int])?["number"], 3)
    }
}
