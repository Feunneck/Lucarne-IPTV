import CryptoKit
import Foundation

/// Une liste M3U sans compte Xtream. Elle est gardée sur l'iPhone et traduite dans la forme d'un serveur Xtream :
/// le reste de l'appli n'a pas à savoir d'où vient le catalogue. Mêmes règles et mêmes numéros que sur la télé.
enum ListeM3U {
    static let utilisateur = "#m3u"
    enum Genre: UInt8 { case direct, film, episode }
    struct Entree: Sendable {
        var nom = "", url = "", groupe = "", logo: String?, epg: String?, rattrapage: String?, source: String?, genre = Genre.direct, serie = "", saison = 0, numero = 0
        var id: Int { ListeM3U.numero(url) }
        var format: String { let f = ListeM3U.fichier(url); let e = f.split(separator: ".", omittingEmptySubsequences: false); return e.count > 1 && (2...4).contains(e.last!.count) ? e.last!.lowercased() : "mp4" }
    }
    /// « http://h/a/film.mkv?x=1 » → « film.mkv ».
    static func fichier(_ u: String) -> Substring { u.prefix { $0 != "?" && $0 != "|" }.split(separator: "/", omittingEmptySubsequences: false).last ?? "" }
    /// Le même numéro d'une mise à jour à l'autre, et le même que sur la télé : favoris et reprises se retrouvent.
    static func numero(_ s: String) -> Int {
        var h: UInt32 = 0x811c9dc5
        for c in s.utf16 { h ^= UInt32(c); h = h &* 16777619 }
        h ^= h >> 15
        return max(1, Int(h & 0x7fffffff))
    }
    /// Une adresse web qui n'est pas un compte Xtream déguisé.
    static func lien(_ t: String) -> String? {
        let s = t.trimmingCharacters(in: .whitespacesAndNewlines), b = s.lowercased()
        guard b.hasPrefix("http://") || b.hasPrefix("https://"), let c = URLComponents(string: s), c.host?.isEmpty == false else { return nil }
        let noms = Set((c.queryItems ?? []).filter { $0.value?.isEmpty == false }.map(\.name))
        return noms.isSuperset(of: ["username", "password"]) ? nil : s
    }
    static func empreinte(_ s: String) -> String { SHA256.hash(data: Data(s.utf8)).prefix(5).map { String(format: "%02x", $0) }.joined() }

    /// Attributs « nom="valeur" » et titre après la virgule qui ferme les attributs.
    static func lireInfo(_ l: String) -> ([String: String], String) { let u = Array(l.utf8); return u.withUnsafeBufferPointer(lireInfo) }
    /// Une liste compte souvent plus de cent mille lignes : tout se lit en octets, sans créer de texte inutile.
    private static func lireInfo(_ u: UnsafeBufferPointer<UInt8>) -> ([String: String], String) {
        var a: [String: String] = [:], i = 0, nom = ""; let n = u.count
        guard n > 0 else { return (a, nom) }
        func guillemet(_ d: Int) -> Int { d < n ? trouver(34, u.baseAddress!, d, n) : n }
        func mot(_ x: UInt8) -> Bool { x == 45 || x == 95 || (x >= 48 && x <= 57) || (x >= 65 && x <= 90) || (x >= 97 && x <= 122) }
        while i < n {
            let x = u[i]
            if x == 44 { nom = texte(u, i + 1, n); break }
            if x == 61, i + 1 < n, u[i + 1] == 34 {
                var d = i; while d > 0, mot(u[d - 1]) { d -= 1 }
                let f = guillemet(i + 2)
                // Un attribut vide ne sert à rien : pas la peine de le retenir.
                if d < i, f > i + 2 { a[texte(u, d, i).lowercased()] = texte(u, i + 2, f) }
                i = f + 1; continue
            }
            if x == 34 { i = guillemet(i + 1) }
            i += 1
        }
        return (a, nom)
    }
    private static func trouver(_ x: Int32, _ base: UnsafePointer<UInt8>, _ d: Int, _ n: Int) -> Int {
        guard let p = memchr(base + d, x, n - d) else { return n }
        return UnsafeRawPointer(p) - UnsafeRawPointer(base)
    }
    /// Le texte entre deux positions, sans les blancs des bords.
    private static func texte(_ u: UnsafeBufferPointer<UInt8>, _ d: Int, _ f: Int) -> String {
        var d = d, f = f
        while d < f, u[d] <= 32 { d += 1 }
        while d < f, u[f - 1] <= 32 { f -= 1 }
        return d < f ? String(decoding: UnsafeBufferPointer(rebasing: u[d..<f]), as: UTF8.self) : ""
    }
    /// « S02 » ou « 2x05 » quelque part : sans cela, inutile de chercher un épisode.
    private static func peutEtreEpisode(_ n: String) -> Bool {
        var avant: UInt8 = 0, encore: UInt8 = 0
        for c in n.utf8 { if c >= 48, c <= 57, avant == 83 || avant == 115 || ((avant == 120 || avant == 88) && encore >= 48 && encore <= 57) { return true }; encore = avant; avant = c }
        return false
    }
    /// « La série S02 E05 » ou « La série 2x05 » → (série, 2, 5).
    static func episode(_ n: String) -> (String, Int, Int)? {
        guard peutEtreEpisode(n) else { return nil }
        let bords = CharacterSet(charactersIn: " -._")
        if let m = n.firstMatch(of: /(?i)^(.*?)[\s._-]*\bS(\d{1,2})[\s._-]*E(\d{1,4})\b/) { return (String(m.1).trimmingCharacters(in: bords), Int(m.2) ?? 0, Int(m.3) ?? 0) }
        if let m = n.firstMatch(of: /(?i)^(.*?)[\s._-]+(\d{1,2})x(\d{1,3})\b/) { return (String(m.1).trimmingCharacters(in: bords), Int(m.2) ?? 0, Int(m.3) ?? 0) }
        return nil
    }
    private static let videos: Set<String> = ["mp4", "mkv", "avi", "mov", "m4v", "wmv", "flv", "mpg", "mpeg", "webm"]
    static func entree(_ info: String, _ brute: String, _ groupe: String?) -> Entree { entree(lireInfo(info), brute, groupe) }
    private static func entree(_ info: ([String: String], String), _ brute: String, _ groupe: String?) -> Entree {
        let (a, n) = info
        func v(_ k: String) -> String? { a[k].flatMap { $0.isEmpty ? nil : $0 } }
        var e = Entree(); e.url = String(brute.prefix { $0 != "|" })
        e.nom = n.isEmpty ? v("tvg-name") ?? String(fichier(e.url)) : n
        let chemin = e.url.prefix { $0 != "?" }.lowercased(), ext = fichier(e.url).split(separator: ".").last.map { $0.lowercased() } ?? ""
        let video = videos.contains(ext) || chemin.contains("/movie/") || chemin.contains("/series/")
        let m = video ? episode(e.nom) : nil
        e.genre = m != nil ? .episode : video ? .film : .direct
        let g = v("group-title") ?? groupe ?? (e.genre == .direct ? "Chaînes" : e.genre == .film ? "Films" : "Séries")
        e.groupe = String(g.prefix { $0 != ";" }).trimmingCharacters(in: .whitespaces)
        e.logo = (v("tvg-logo") ?? v("logo")).flatMap { $0.lowercased().hasPrefix("http") ? $0 : nil }
        e.epg = v("tvg-id") ?? v("tvg-name")
        let t = v("catchup") ?? v("catchup-type") ?? ((v("timeshift").flatMap { Int($0) } ?? 0) > 0 ? "shift" : nil)
        e.rattrapage = t.map { $0.lowercased() }.flatMap { $0 == "none" || $0 == "0" ? nil : $0 }
        e.source = v("catchup-source")
        if let m { e.serie = m.0.isEmpty ? e.groupe : m.0; e.saison = m.1; e.numero = m.2 }
        return e
    }
    /// Lit une liste ligne à ligne. Rend les guides annoncés en tête ; nil si ce n'est pas une liste.
    static func lire(_ d: Data, _ f: (Entree) -> Void) -> [String]? {
        var guides: [String] = [], info: ([String: String], String)?, groupe: String?, vue = false, refus = false
        d.withUnsafeBytes { (brut: UnsafeRawBufferPointer) in
            guard let base = brut.baseAddress?.assumingMemoryBound(to: UInt8.self) else { return }
            let n = brut.count; var debut = n >= 3 && base[0] == 0xEF && base[1] == 0xBB && base[2] == 0xBF ? 3 : 0
            while debut < n {
                let fin = trouver(10, base, debut, n)
                var x = debut, y = fin; debut = fin + 1
                while x < y, base[x] <= 32 { x += 1 }
                while x < y, base[y - 1] <= 32 { y -= 1 }
                if x == y { continue }
                let l = UnsafeBufferPointer(start: base + x, count: y - x)
                if l[0] == 35 {
                    let b = String(decoding: UnsafeBufferPointer(rebasing: l.prefix(8)), as: UTF8.self).uppercased()
                    if b.hasPrefix("#EXTINF") { info = lireInfo(l); groupe = nil; vue = true }
                    else if b.hasPrefix("#EXTM3U") { vue = true; let (a, _) = lireInfo(l); guides += (a["url-tvg"] ?? a["x-tvg-url"] ?? a["tvg-url"] ?? "").split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { $0.lowercased().hasPrefix("http") } }
                    else if b == "#EXTGRP:" { let g = texte(l, 8, l.count); groupe = g.isEmpty ? nil : g }
                } else {
                    let i = info; info = nil; let s = String(decoding: l, as: UTF8.self)
                    if s.contains("://") { f(entree(i ?? ([:], ""), s, groupe)) } else if !vue { refus = true; return }
                }
            }
        }
        return vue && !refus ? guides : nil
    }
    /// L'adresse d'une rediffusion, selon ce que la liste annonce.
    static func rediffusion(_ url: String, _ type: String, _ source: String?, debut: Int, minutes: Int, maintenant: Int = Int(Date.now.timeIntervalSince1970)) -> String {
        let duree = minutes * 60, fin = debut + duree
        func remplir(_ s: String) -> String {
            var c = Calendar(identifier: .gregorian); c.timeZone = TimeZone(identifier: "UTC")!
            let x = c.dateComponents([.year, .month, .day, .hour, .minute, .second], from: Date(timeIntervalSince1970: Double(debut))); var r = s
            for (k, v) in [("utc", debut), ("start", debut), ("utcend", fin), ("end", fin), ("lutc", maintenant), ("now", maintenant), ("timestamp", maintenant), ("duration", duree), ("offset", maintenant - debut)] { r = r.replacingOccurrences(of: "${\(k)}", with: "\(v)").replacingOccurrences(of: "{\(k)}", with: "\(v)") }
            for (k, v, l) in [("Y", x.year!, 4), ("m", x.month!, 2), ("d", x.day!, 2), ("H", x.hour!, 2), ("M", x.minute!, 2), ("S", x.second!, 2)] { r = r.replacingOccurrences(of: "{\(k)}", with: String(format: "%0\(l)d", v)) }
            return r.replacing(/\$?\{duration:(\d+)\}/) { "\(duree / max(1, Int($0.1) ?? 1))" }
        }
        if let s = source { return s.lowercased().hasPrefix("http") ? remplir(s) : url + remplir(s) }
        if type.hasPrefix("flussonic") || type == "fs" {
            if let m = url.firstMatch(of: /\/(video|index|mono)?[^\/]*\.m3u8/) { return url.replacingCharacters(in: m.range, with: "/archive-\(debut)-\(duree).m3u8") }
            return url.split(separator: "/", omittingEmptySubsequences: false).dropLast().joined(separator: "/") + "/archive-\(debut)-\(duree).ts"
        }
        if type == "xc", let m = url.wholeMatch(of: /(https?:\/\/[^\/]+)\/(?:live\/)?([^\/]+)\/([^\/]+)\/(\d+)(?:\.(\w+))?/) {
            let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd:HH-mm"
            return "\(m.1)/timeshift/\(m.2)/\(m.3)/\(minutes)/\(f.string(from: Date(timeIntervalSince1970: Double(debut))))/\(m.4).\(m.5.map(String.init) ?? "ts")"
        }
        return url + (url.contains("?") ? "&" : "?") + "utc=\(debut)&lutc=\(maintenant)"
    }
}

extension Compte {
    /// L'adresse de la liste vaut un identifiant : elle est rangée dans le trousseau, à la place du mot de passe. L'hôte affiché n'en dit rien.
    init?(liste: String, guide: String) {
        guard let l = ListeM3U.lien(liste), let h = URLComponents(string: l)?.host, let u = URL(string: "m3u://\(h)/\(ListeM3U.empreinte(l))") else { return nil }
        serveur = u; utilisateur = ListeM3U.utilisateur + "-" + ListeM3U.empreinte(l); motDePasse = l + "\n" + guide.trimmingCharacters(in: .whitespacesAndNewlines)
    }
    var estListe: Bool { utilisateur.hasPrefix(ListeM3U.utilisateur) }
    var adresseListe: String { String(motDePasse.prefix { $0 != "\n" }) }
    var adresseGuide: String { String(motDePasse.drop { $0 != "\n" }.dropFirst()) }
    var source: any Source { estListe ? SourceM3U(compte: self) : SourceXtream(compte: self) }
}

final class SourceM3U: Source, @unchecked Sendable {
    let compte: Compte
    var abonne: Compte? { compte }
    private let dossier: URL
    private let verrou = NSLock()
    private var travail: Task<Traduite, Error>?
    private struct Traduite: Sendable { var categories: [TypeContenu: [[String: String]]] = [:]; var direct: [Ligne] = [], films: [Ligne] = [], series: [Ligne] = [] }
    fileprivate struct Ligne: Sendable { let id: Int; let nom: String; let image: String?; let cat: String; var epg: String?; var format = ""; var archive = false }
    /// Où lire chaque titre : numéro → adresse, type et modèle de rediffusion.
    private var table: [Int: (String, String?, String?)]?

    init(compte: Compte, racine: URL = URL.applicationSupportDirectory.appending(path: "Listes")) { self.compte = compte; dossier = racine.appending(path: ListeM3U.empreinte(compte.adresseListe)) }
    private var fichier: URL { dossier.appending(path: "liste.m3u") }
    private var guides: URL { dossier.appending(path: "guides.txt") }
    private static let session: URLSession = { let c = URLSessionConfiguration.ephemeral; c.timeoutIntervalForRequest = 60; c.httpAdditionalHeaders = ["User-Agent": "VLC/3.0.20 LibVLC/3.0.20"]; return URLSession(configuration: c) }()

    private func telecharger() async throws -> Data {
        guard let u = URL(string: compte.adresseListe) else { throw ErreurLucarne.reponse }
        let d: Data, r: URLResponse
        do { (d, r) = try await Self.session.data(from: u) } catch is CancellationError { throw CancellationError() } catch let e as URLError where e.code == .cancelled { throw CancellationError() } catch { throw ErreurLucarne.reseau(error.localizedDescription) }
        let code = (r as? HTTPURLResponse)?.statusCode ?? 200
        if code == 401 || code == 403 { throw ErreurLucarne.identifiants }
        guard (200..<300).contains(code) else { throw ErreurLucarne.serveur(code) }
        return d
    }
    /// Le début de la liste suffit à savoir si l'adresse est bonne.
    func infos() async throws -> InfosCompte {
        let i = InfosCompte(expiration: nil, connexionsMax: nil, connexionsActives: nil, fuseau: TimeZone.current.identifier)
        if FileManager.default.fileExists(atPath: fichier.path) { return i }
        guard let u = URL(string: compte.adresseListe) else { throw ErreurLucarne.reponse }
        var debut = Data()
        do {
            let (octets, r) = try await Self.session.bytes(from: u); let code = (r as? HTTPURLResponse)?.statusCode ?? 200
            if code == 401 || code == 403 { throw ErreurLucarne.identifiants }; guard (200..<300).contains(code) else { throw ErreurLucarne.serveur(code) }
            for try await o in octets { debut.append(o); if debut.count >= 4096 { break } }
        } catch let e as ErreurLucarne { throw e } catch is CancellationError { throw CancellationError() } catch { throw ErreurLucarne.reseau(error.localizedDescription) }
        let t = String(decoding: debut, as: UTF8.self)
        guard t.contains("#EXTM3U") || t.contains("#EXTINF") else { throw ErreurLucarne.reponse }
        return i
    }
    /// Une seule lecture pour les six parties du catalogue, même demandées ensemble.
    private func traduite() async throws -> Traduite {
        let t: Task<Traduite, Error> = verrou.withLock {
            if let travail { return travail }
            let n = Task.detached(priority: .userInitiated) { [self] () throws -> Traduite in
                let d = try await telecharger()
                guard let r = Self.traduire(d) else { throw ErreurLucarne.reponse }
                try? FileManager.default.createDirectory(at: dossier, withIntermediateDirectories: true)
                // L'adresse de chaque titre contient souvent un identifiant : jamais dans une sauvegarde.
                var u = dossier, v = URLResourceValues(); v.isExcludedFromBackup = true; try? u.setResourceValues(v)
                try? d.write(to: fichier, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication]); try? r.1.joined(separator: "\n").write(to: guides, atomically: true, encoding: .utf8)
                verrou.withLock { table = nil }
                return r.0
            }
            travail = n; return n
        }
        // La prochaine actualisation relit la liste ; les demandes qui arrivent ensemble partagent celle-ci.
        defer { Task { try? await Task.sleep(for: .seconds(90)); verrou.withLock { if travail == t { travail = nil } } } }
        do { return try await t.value } catch { verrou.withLock { if travail == t { travail = nil } }; throw error }
    }
    private static func traduire(_ d: Data) -> (Traduite, [String])? {
        var t = Traduite(), vus = Set<Int>(), cats: [TypeContenu: [String: Int]] = [:], ordre: [TypeContenu: [[String: String]]] = [:], rangs: [String: Int] = [:]
        func cat(_ k: TypeContenu, _ g: String) -> String {
            if let n = cats[k]?[g] { return "\(n)" }
            let n = ListeM3U.numero("\(k == .direct ? "live_cat" : k == .films ? "vod_cat" : "series_cat"):\(g)"); cats[k, default: [:]][g] = n; ordre[k, default: []].append(["category_id": "\(n)", "category_name": g]); return "\(n)"
        }
        let guides = ListeM3U.lire(d) { e in
            switch e.genre {
            case .direct: if vus.insert(e.id).inserted { t.direct.append(Ligne(id: e.id, nom: e.nom, image: e.logo, cat: cat(.direct, e.groupe), epg: e.epg ?? e.nom, archive: e.rattrapage != nil)) }
            case .film: if vus.insert(e.id).inserted { t.films.append(Ligne(id: e.id, nom: e.nom, image: e.logo, cat: cat(.films, e.groupe), format: e.format)) }
            case .episode:
                let k = e.groupe + "\u{0}" + e.serie.lowercased()
                if rangs[k] == nil { rangs[k] = t.series.count; t.series.append(Ligne(id: ListeM3U.numero(k), nom: e.serie, image: e.logo, cat: cat(.series, e.groupe))) }
            }
        }
        guard let guides else { return nil }
        t.categories = ordre
        return (t, guides)
    }
    func categories(_ type: TypeContenu) async throws -> [Categorie] { try Lecture.categories(try await traduite().categories[type] ?? []) }
    func chaines() async throws -> [Chaine] { try Lecture.chaines(try await traduite().direct.map { l -> [String: Any] in ["stream_id": l.id, "name": l.nom, "stream_icon": l.image ?? "", "category_id": l.cat, "epg_channel_id": l.epg ?? "", "tv_archive": l.archive ? 1 : 0, "tv_archive_duration": l.archive ? 7 : 0] }) }
    func films(_ c: [Categorie]) async throws -> [Film] { try Lecture.films(try await traduite().films.map { l -> [String: Any] in ["stream_id": l.id, "name": l.nom, "stream_icon": l.image ?? "", "category_id": l.cat, "container_extension": l.format] }, c) }
    func series(_ c: [Categorie]) async throws -> [Serie] { try Lecture.series(try await traduite().series.map { l -> [String: Any] in ["series_id": l.id, "name": l.nom, "cover": l.image ?? "", "category_id": l.cat] }, c) }
    /// Le programme vient du guide XMLTV, rangé sur l'iPhone.
    func programmes(_ chaine: Chaine, complet: Bool) async -> [Programme]? { [] }
    func details(film: Version) async throws -> Details { Details() }
    func details(serie v: Version) async throws -> Details {
        let f = fichier
        return await Task.detached(priority: .userInitiated) { () -> Details in
            guard let d = try? Data(contentsOf: f, options: .mappedIfSafe) else { return Details() }
            var l: [String: [[String: Any]]] = [:], vus = Set<Int>()
            _ = ListeM3U.lire(d) { e in
                guard e.genre == .episode, ListeM3U.numero(e.groupe + "\u{0}" + e.serie.lowercased()) == v.id, vus.insert(e.id).inserted else { return }
                l["\(e.saison)", default: []].append(["id": e.id, "title": e.nom, "season": e.saison, "episode_num": e.numero, "container_extension": e.format, "info": ["movie_image": e.logo ?? ""]])
            }
            return Lecture.details(reponse: ["info": [String: Any](), "episodes": l])
        }.value
    }
    func grilleComplete() -> URL? {
        let l = [compte.adresseGuide] + ((try? String(contentsOf: guides, encoding: .utf8)) ?? "").split(separator: "\n").map(String.init)
        return l.lazy.filter { !$0.isEmpty }.compactMap { URL(string: $0) }.first
    }
    private func adresse(_ id: Int) -> (String, String?, String?)? {
        verrou.lock(); defer { verrou.unlock() }
        if table == nil, let d = try? Data(contentsOf: fichier, options: .mappedIfSafe) { var t: [Int: (String, String?, String?)] = [:]; _ = ListeM3U.lire(d) { e in if t[e.id] == nil { t[e.id] = (e.url, e.rattrapage, e.source) } }; table = t }
        return table?[id]
    }
    /// À faire hors de l'écran : la première adresse demande de relire la liste.
    func preparer() { _ = adresse(0) }
    func flux(_ c: Cible) -> [Flux] {
        func les(_ u: String, _ q: String? = nil, _ n: Int? = nil) -> [Flux] {
            guard let url = URL(string: u) ?? u.addingPercentEncoding(withAllowedCharacters: .urlFragmentAllowed).flatMap(URL.init(string:)) else { return [] }
            let b = u.prefix { $0 != "?" }.lowercased(), ext = String(ListeM3U.fichier(u).split(separator: ".", omittingEmptySubsequences: false).dropFirst().last ?? "")
            let f: Flux.Format = b.hasSuffix(".m3u8") ? .hls : Flux.format(ext), vlc = Flux(url: url, moteur: .vlc, format: f == .autre && n != nil ? .ts : f, qualite: q, chaine: n)
            // Sans extension, une chaîne peut être une liste HLS : le lecteur d'iOS le voit tout de suite, VLC prend la suite sinon.
            return f == .hls || f == .mp4 || f == .autre && n != nil && ext.isEmpty ? [Flux(url: url, moteur: .natif, format: f == .autre ? .hls : f, qualite: q, chaine: n), vlc] : [vlc]
        }
        switch c {
        case .chaine(let c): return adresse(c.id).map { les($0.0, c.qualite, c.id) } ?? []
        case .rediffusion(let c, let p): return adresse(c.id).flatMap { a in a.1.map { les(ListeM3U.rediffusion(a.0, $0, a.2, debut: Int(p.debut.timeIntervalSince1970), minutes: p.minutes), c.qualite, c.id) } } ?? []
        case .film(let v): return adresse(v.id).map { les($0.0) } ?? []
        case .episode(let e): return adresse(e.id).map { les($0.0) } ?? []
        }
    }
}
