import XCTest
@testable import Lucarne

/// « Connecter un autre appareil » et le fichier gardé chez Google : mêmes messages et mêmes règles que sur Android et Windows.
final class JumelageTests: XCTestCase {
    private let cle = Data((0..<32).map { UInt8($0) })

    func testMessage() throws {
        let d = try XCTUnwrap(Data(base64Encoded: "AAECAwQFBgcICQoLPCCgfreWq3TjY62rgMVYT+C56kSEHixeAke+/j8Hb98jKo7e/KB+9xqGU82q9E1KmDwV/3jsg/hX415pIszamoYSowK2vFYNeXrMHNW3PtAIqOVCVBYnAZGU7a0Mlcz/6cJ5xMAkpXW8MB6QJRpVO983A9iQoAegbd2UZKnJUz+ZLyzmz/WlPGXDcoEf+GDiFJiKRkF0sXCsfYADjqKa1Ly4+22MkrwSwk27iPDs78jpq+RPuN5RkEX9p7IYodLRKWyo2HCA+ukVNb+DyWPjpJpcjBtZYpjLUbP7pSJq8tZjAbjGg04hH3I8mmvZdF5riLHYF/xS6Md2CQYR6v4j43Wzk/L8uClcFr0TZdZPW2i71quv4engzRBNDDNrltspYGH8ZJrnoHj/HgB6KPzwu/ekPnw0uO817lBxc+JPNsvztQQI7Q8KhMKUWRp98XwX4Xv68Oo59XosxQtEoZFqiTxdirDqOlDxAJ6IA7XRA1zh3yVZ390g4+mEWKm5JHsIhfjiv+ZxjLDIBptdBGBppZYpVpu9UzegHzz+ZDvEgXZCWGBJnqwsD91EtkqIPRTLIbvIr0koj/dU")), m = try XCTUnwrap(Jumelage.ouvrir(d, cle).flatMap(Jumelage.lire))
        XCTAssertEqual(m.comptes.first?.motDePasse, "é+/=1"); XCTAssertEqual(m.comptes.first?.serveur.absoluteString, "http://tv.exemple.fr:8080"); XCTAssertEqual(m.comptes.last?.adresseListe, "https://exemple.fr/liste.m3u")
        XCTAssertEqual(m.cles, ["tmdb": "abc"]); XCTAssertEqual(Echange.ensemble(m.valeurs, "fav_live"), ["7"])
        XCTAssertNil(Jumelage.ouvrir(d, Data(count: 32))); XCTAssertNil(Jumelage.lire(Data("{}".utf8)))
        let r = try XCTUnwrap(Jumelage.lire(Jumelage.ecrire(m))); XCTAssertEqual(r.comptes, m.comptes); XCTAssertEqual(r.cles, m.cles); XCTAssertEqual(Echange.ensemble(r.valeurs, "fav_live"), ["7"])
    }
    func testAvecGoogle() throws {
        let m = try XCTUnwrap(Jumelage.lire(Data(#"{"version":1,"cles":{"tmdb":"k"},"google":{"relance":"1//abcdefghij","adresse":"a@b.c","code":"K7QM2XHD9FTA","sel":"AAECAwQFBgcICQoLDA0ODw==","tours":300000,"cle":"AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="}}"#.utf8))), g = try XCTUnwrap(m.google); XCTAssertEqual(g.coffret.code, "K7QM2XHD9FTA"); XCTAssertEqual(g.adresse, "a@b.c")
        XCTAssertEqual(Jumelage.lire(Jumelage.ecrire(m))?.google, g); XCTAssertNil(Jumelage.lire(Data(#"{"version":1,"cles":{"tmdb":"k"},"google":{"relance":"x"}}"#.utf8))?.google)
    }
    func testCible() {
        let k = Jumelage.texte(cle)
        XCTAssertEqual(Jumelage.Cible("http://192.168.1.20:4000/abcd#\(k)")?.adresse.absoluteString, "http://192.168.1.20:4000/abcd"); XCTAssertEqual(Jumelage.Cible("http://10.0.0.2:4000/abcd#\(k)")?.cle, cle)
        XCTAssertEqual(Jumelage.Cible("aura://copier?a=http%3A%2F%2F192.168.1.20%3A4000%2Fabcd&k=\(k)")?.adresse.port, 4000)
        // Jamais vers Internet, ni sans une vraie clé.
        for x in ["http://8.8.8.8:80/a#\(k)", "http://exemple.fr:80/a#\(k)", "http://192.168.1.20.exemple.fr:80/a#\(k)", "https://192.168.1.20:80/a#\(k)", "http://192.168.1.20/a#\(k)", "http://192.168.1.20:80/a#court", "http://192.168.1.20:80/a", "aura://copier?a=http%3A%2F%2F8.8.8.8%3A80%2F&k=\(k)", "aura://fiche/film-1", ""] { XCTAssertNil(Jumelage.Cible(x), x) }
        XCTAssertNotNil(CodeQr.image("http://192.168.1.20:4000/abcd#\(k)"))
    }
    func testParLeReseau() async throws {
        let s = ServeurLocal(corps: { l, d in .init(code: l.hasPrefix("POST /x/lucarne ") ? 200 : 403, type: "application/json", corps: Data("{\"n\":\(d.count)}".utf8)) }) { _ in .init(type: "text/plain", corps: Data("ok".utf8)) }
        let p = await s.demarrer(), port = try XCTUnwrap(p); defer { s.arreter() }
        var r = URLRequest(url: URL(string: "http://127.0.0.1:\(port)/x/lucarne")!); r.httpMethod = "POST"; r.httpBody = Data(count: 300_000)
        let (d, _) = try await URLSession.shared.data(for: r); XCTAssertEqual(String(decoding: d, as: UTF8.self), "{\"n\":300000}")
        let (g, _) = try await URLSession.shared.data(from: URL(string: "http://127.0.0.1:\(port)/a")!); XCTAssertEqual(String(decoding: g, as: UTF8.self), "ok")
    }
    func testNuage() throws {
        let c = try XCTUnwrap(Compte(saisie: "http://tv.exemple.fr:8080", utilisateur: "Demo", motDePasse: "é+/")), l = try XCTUnwrap(Compte(liste: "https://exemple.fr/l.m3u", guide: "https://exemple.fr/g.xml"))
        XCTAssertEqual(Nuage.marque(c), "6beddb04a0430576"); XCTAssertEqual(Nuage.marque(l, "~lea"), "37ec6243ea80b117~lea")
        let x = Nuage.Contenu(comptes: [c, l], cles: ["tmdb": "k"], valeurs: ["a": ["fav_live": .ensemble(["9", "1"])]], personnes: [Personne(id: "x", nom: "Léa", couleur: 2, enfant: true)])
        let d = Nuage.ecrire(x), y = try XCTUnwrap(Nuage.lire(d)); XCTAssertEqual(y.comptes, x.comptes); XCTAssertEqual(y.valeurs, x.valeurs); XCTAssertEqual(y.personnes, x.personnes); XCTAssertTrue(Nuage.pareil(d, Nuage.ecrire(y))); XCTAssertNil(Nuage.lire(Data("{}".utf8)))
        let h = Nuage.empreinte("vieux"); XCTAssertEqual(Nuage.trancher("vieux", "neuf", h), "neuf"); XCTAssertEqual(Nuage.trancher("neuf", "vieux", h), "neuf"); XCTAssertNil(Nuage.trancher(nil, "vieux", h)); XCTAssertNil(Nuage.trancher("vieux", nil, h)); XCTAssertEqual(Nuage.trancher(nil, "x", nil), "x")
    }
    /// Les mêmes valeurs sont vérifiées par les essais d'Android et de Windows.
    func testVecteurs() throws {
        func x(_ h: String, _ u: String) -> String { Compte(saisie: h, utilisateur: u, motDePasse: "p").map { Nuage.marque($0) } ?? "refusé" }
        func l(_ u: String) -> String { ListeM3U.lien(u).flatMap { Compte(liste: $0, guide: "") }.map { Nuage.marque($0) } ?? "refusé" }
        func p(_ n: String) -> String { Personne(id: "x", nom: n, couleur: 0, enfant: false).cle }
        XCTAssertEqual([x("http://mon_serveur.exemple.fr:8080", "Demo"), x("https://Exemple.FR/chemin/", "ÉLODIE"), x("192.168.1.9:80", "a b"), l("http://mon_hote.exemple.fr/l.m3u?t={x}"), l("https://exemple.fr/été.m3u"), p("Élodie"), p("Jean-Paul"), p("Zoé 2"), p("Straße"), p("🦊 Max"), p("Œuvre"), p("Øyvind"), p("Иван")],
                       ["b2d124d3b27bdef7", "bab636986345fe79", "903020f2f3dc5e2a", "ddb9577833a491d9", "4cfdd019f3294938", "~elodie", "~jean paul", "~zoe 2", "~strasse", "~max", "~œuvre", "~øyvind", "~иван"])
        let t = Data(#"{"format":"lucarne-nuage","version":1,"comptes":[{"nom":"","serveur":"","utilisateur":"","motDePasse":"","futur":1},{"nom":"Salon","serveur":"http://mon_serveur.exemple.fr:8080","utilisateur":"Demo","motDePasse":"p"}],"cles":{},"valeurs":{},"personnes":[],"appareils":{"a":3}}"#.utf8)
        let c = try XCTUnwrap(Nuage.lire(t)); XCTAssertEqual(c.comptes.count, 1); XCTAssertEqual(c.autres.count, 1); XCTAssertEqual(c.appareils, ["a": 3]); XCTAssertTrue(Nuage.pareil(t, Nuage.ecrire(c)), "l'inconnu est gardé, dans n'importe quel ordre")
        for c in [true, false] { XCTAssertTrue(Nuage.enfant(false, true, connu: false, change: true, code: c)); XCTAssertTrue(Nuage.enfant(true, false, connu: false, change: true, code: c)) }
        XCTAssertFalse(Nuage.enfant(true, false, connu: true, change: false, code: true)); XCTAssertTrue(Nuage.enfant(true, false, connu: true, change: true, code: true)); XCTAssertTrue(Nuage.enfant(false, true, connu: true, change: false, code: true)); XCTAssertFalse(Nuage.enfant(false, true, connu: true, change: true, code: true)); XCTAssertTrue(Nuage.enfant(false, true, connu: true, change: true, code: false))
        XCTAssertEqual(Nuage.trancher("ici", "la", nil), "la")
    }
    func testCoffret() throws {
        let f = try XCTUnwrap(Coffret.Ferme(Data(#"{"format": "lucarne-coffre", "version": 1, "tours": 200000, "sel": "AAECAwQFBgcICQoLDA0ODw==", "boite": "AAECAwQFBgcICQoLRTOOlyk9YCP+s/hO305akKfJM2L/DqECOMM="}"#.utf8))), k = try XCTUnwrap(Coffret.cle("K7QM2XHD9FTA", sel: f.sel, tours: f.tours)); XCTAssertEqual(f.ouvrir(k), Data("bonjour é".utf8))
        XCTAssertNil(f.ouvrir(try XCTUnwrap(Coffret.cle("K7QM2XHD9FTB", sel: f.sel, tours: f.tours))))
        let n = try XCTUnwrap(Coffret.cle(Coffret.code())), d = try XCTUnwrap(Coffret.fermer(Data("secret".utf8), n)); XCTAssertFalse(String(decoding: d, as: UTF8.self).contains("secret")); XCTAssertEqual(Coffret.Ferme(d)?.ouvrir(n), Data("secret".utf8)); XCTAssertNotEqual(d, Coffret.fermer(Data("secret".utf8), n))
        XCTAssertEqual(Coffret.nettoyer(" k7qm-2xhd-9fta "), "K7QM2XHD9FTA"); XCTAssertEqual(Coffret.lisible("K7QM2XHD9FTA"), "K7QM-2XHD-9FTA"); for x in ["K7QM-2XHD-9FT", "K7QM-2XHD-9FTAB", "K7QM-2XHD-9FT0", ""] { XCTAssertNil(Coffret.nettoyer(x), x) }
        XCTAssertNil(Coffret.Ferme(Data(#"{"format": "lucarne-coffre", "version": 1, "tours": 1000, "sel": "AAECAwQFBgcICQoLDA0ODw==", "boite": "AAECAwQFBgcICQoLRTOOlyk9YCP+s/hO305akKfJM2L/DqECOMM="}"#.utf8)))
    }
    func testGoogle() async throws {
        final class Faux: @unchecked Sendable { var fichier: Data?, tours = 0, refuse = false }
        let f = Faux(), g = Google(id: "id", secret: "s", coffre: "google-essai"); g.oublier(); defer { g.oublier() }
        g.demander = { r in
            let u = r.url!.absoluteString, c = String(decoding: r.httpBody ?? Data(), as: UTF8.self); func j(_ t: String, _ n: Int = 200) -> (Int, Data) { (n, Data(t.utf8)) }
            if u.hasSuffix("device/code") { return j(#"{"device_code":"d","user_code":"ABCD-EFGH","verification_url":"https://www.google.com/device","interval":1}"#) }
            if u.hasSuffix("/token"), c.contains("device%5Fcode=d") || c.contains("device_code=d") { f.tours += 1; return f.tours == 1 ? j(#"{"error":"authorization_pending"}"#, 428) : j(#"{"access_token":"a1","refresh_token":"r","expires_in":3600,"scope":"\#(f.refuse ? "openid" : "https://www.googleapis.com/auth/drive.file")"}"#) }
            if u.hasSuffix("/token") { return j(#"{"access_token":"a2","expires_in":3600}"#) }
            if u.hasSuffix("revoke") { return j("") }
            if r.value(forHTTPHeaderField: "Authorization") == "Bearer a1" { return j("", 401) }
            if u.contains("/upload/") { f.fichier = r.httpMethod == "PATCH" ? r.httpBody : Data((c.components(separatedBy: "\r\n\r\n").last ?? "").components(separatedBy: "\r\n--")[0].utf8); return j("{}") }
            if u.contains("alt=media") { return (200, f.fichier!) }
            if r.httpMethod == "DELETE" { f.fichier = nil; return j("", 204) }
            return j(f.fichier == nil ? #"{"files":[]}"# : #"{"files":[{"id":"f","headRevisionId":"1"}]}"#)
        }
        let demande = await g.demanderCode(), c = try XCTUnwrap(demande); var r = await g.verifier(c); XCTAssertEqual(r, .attente); r = await g.verifier(c); XCTAssertEqual(r, .relie); XCTAssertTrue(g.relie)
        var l = try await g.lire(); XCTAssertNil(l); try await g.ecrire(nil, Data("un".utf8)); l = try await g.lire(); XCTAssertEqual(l?.texte, Data("un".utf8))
        try await g.ecrire("f", Data("deux".utf8)); l = try await g.lire(); XCTAssertEqual(l?.texte, Data("deux".utf8)); try await g.effacer(); l = try await g.lire(); XCTAssertNil(l)
        g.oublier(); f.refuse = true; r = await g.verifier(c); XCTAssertEqual(r, .refus); XCTAssertFalse(g.relie)
    }
}
