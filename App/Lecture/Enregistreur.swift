import Foundation

/// Un direct gardé sur l'iPhone : un seul fichier, et la durée de chacun de ses morceaux pour la télé.
struct Bande: Codable, Sendable {
    struct Repere: Codable, Sendable { let duree: Double, taille: Int; var coupure = false }
    var reperes: [Repere] = []
    var duree: Double { reperes.reduce(0) { $0 + $1.duree } }
    static func voisin(_ u: URL) -> URL { u.appendingPathExtension("reperes") }
    static func lire(_ u: URL) -> Bande? { (try? Data(contentsOf: voisin(u))).flatMap { try? JSONDecoder().decode(Bande.self, from: $0) }.flatMap { $0.reperes.isEmpty ? nil : $0 } }
    func liste() -> String {
        var t = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:\(Int((reperes.map(\.duree).max() ?? 6).rounded(.up)))\n#EXT-X-MEDIA-SEQUENCE:0\n#EXT-X-PLAYLIST-TYPE:VOD\n"
        for (i, r) in reperes.enumerated() { if r.coupure, i > 0 { t += "#EXT-X-DISCONTINUITY\n" }; t += String(format: "#EXTINF:%.3f,\n", r.duree) + "\(i).ts\n" }
        return t + "#EXT-X-ENDLIST\n"
    }
    /// Un morceau du fichier, comme le demande la télé.
    func morceau(_ i: Int, de u: URL) -> Data? {
        guard reperes.indices.contains(i), let f = try? FileHandle(forReadingFrom: u) else { return nil }
        defer { try? f.close() }
        guard (try? f.seek(toOffset: UInt64(reperes[..<i].reduce(0) { $0 + $1.taille }))) != nil else { return nil }
        return try? f.read(upToCount: reperes[i].taille)
    }
}

/// Pendant une pause du direct ou un enregistrement, garde la suite sur l'iPhone et la redonne au lecteur comme une liste HLS locale.
final class Enregistreur: @unchecked Sendable {
    private let source: URL
    /// Ce qu'on enregistre pour le revoir plus tard. Sans elle, c'est une simple pause : rien n'est gardé.
    struct Fiche: Codable, Sendable { var id = UUID().uuidString; let titre: String; let sousTitre: String; let image: String?; var debut = Date.now }
    private static let racine = URL.applicationSupportDirectory.appending(path: "Direct")
    private let dossier = racine.appending(path: UUID().uuidString)
    private var fiche: Fiche?, livre = false, protege = false
    private let session: URLSession
    private let verrou = NSLock()
    private var morceaux: [Differe.Morceau] = []
    private var cible = 6.0, termine = false, octets = 0
    private var tache: Task<Void, Never>?
    private var serveur: ServeurLocal?
    private let jeton = UUID().uuidString
    /// Ce que la première liste contenait déjà : le direct du moment où la pause a commencé est à cette distance du début.
    private var avance: Double?
    private var dureeMax: Double { fiche == nil ? 5400 : 6 * 3600 }
    private var octetsMax: Int { fiche == nil ? 4_000_000_000 : 30_000_000_000 }

    init(_ u: URL, configuration c: URLSessionConfiguration = .ephemeral) {
        source = u
        c.timeoutIntervalForRequest = 12; c.httpMaximumConnectionsPerHost = 1
        session = URLSession(configuration: c)
    }
    deinit { arreter() }
    /// Des restes d'une session précédente, si l'appli a été fermée pendant une pause.
    static func nettoyer() {
        let l = (try? FileManager.default.contentsOfDirectory(at: URL.temporaryDirectory, includingPropertiesForKeys: nil)) ?? []
        for u in l where u.lastPathComponent.hasPrefix("direct-") { try? FileManager.default.removeItem(at: u) }
        for u in (try? FileManager.default.contentsOfDirectory(at: racine, includingPropertiesForKeys: nil)) ?? [] where lireFiche(u) == nil { try? FileManager.default.removeItem(at: u) }
    }
    /// Enregistrements coupés net (appli fermée, batterie vide) : tout ce qui était arrivé est encore là.
    static func restes() -> [URL] { ((try? FileManager.default.contentsOfDirectory(at: racine, includingPropertiesForKeys: nil)) ?? []).filter { lireFiche($0) != nil } }
    static func lireFiche(_ d: URL) -> Fiche? { (try? Data(contentsOf: d.appending(path: "fiche.json"))).flatMap { try? JSONDecoder().decode(Fiche.self, from: $0) } }

    private func lire<T>(_ f: () -> T) -> T { verrou.lock(); defer { verrou.unlock() }; return f() }
    var duree: Double { lire { morceaux.reduce(0) { $0 + $1.duree } } }
    var pret: Bool { lire { !morceaux.isEmpty } }
    var arrete: Bool { lire { termine } }
    var debutDirect: Double? { lire { avance } }
    /// La chaîne est chiffrée ou découpée d'une façon qui ne se recolle pas : on peut la mettre en pause, pas la garder.
    var refuse: Bool { lire { protege } }

    /// À partir d'ici, ce qui est déjà là et tout ce qui suit sera gardé.
    func garder(_ f: Fiche) {
        preparer()
        verrou.lock(); fiche = f; if morceaux.contains(where: { !$0.entetes.isEmpty }) { protege = true }; verrou.unlock()
        try? JSONEncoder().encode(f).write(to: dossier.appending(path: "fiche.json"), options: .atomic)
    }
    /// Arrête et rend le dossier à assembler ; nil si ce n'était qu'une pause.
    func cloturer() -> URL? {
        let garde = lire { () -> Bool in guard fiche != nil, !morceaux.isEmpty, !protege else { return false }; livre = true; termine = true; return true }
        arreter()
        return garde ? dossier : nil
    }
    private func preparer() {
        try? FileManager.default.createDirectory(at: dossier, withIntermediateDirectories: true, attributes: [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication])
        var r = Self.racine, v = URLResourceValues(); v.isExcludedFromBackup = true; try? r.setResourceValues(v)
    }
    /// Recolle les morceaux dans l'ordre et les efface au fur et à mesure : pas besoin du double de place.
    /// Interrompu, il reprend où il en était. Rend nil s'il n'y a rien d'utile.
    static func assembler(_ d: URL, vers cible: URL) -> Bande? {
        let f = FileManager.default, sortie = d.appending(path: "sortie"), texte = (try? String(contentsOf: d.appending(path: "index.txt"), encoding: .utf8)) ?? ""
        var b = Bande(), fin = 0
        if !f.fileExists(atPath: sortie.path) { f.createFile(atPath: sortie.path, contents: nil, attributes: [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication]) }
        guard let e = try? FileHandle(forWritingTo: sortie) else { return nil }
        for (i, l) in texte.split(separator: "\n").enumerated() {
            let p = l.split(separator: " ")
            guard p.count == 3, let duree = Double(p[0]), let taille = Int(p[1]) else { continue }
            let u = d.appending(path: "\(i).ts"), deja = Int((try? e.seekToEnd()) ?? 0)
            if deja < fin + taille {
                guard let x = try? Data(contentsOf: u, options: .mappedIfSafe), x.count == taille else { break }
                do { try e.truncate(atOffset: UInt64(fin)); try e.seekToEnd(); try e.write(contentsOf: x) } catch { try? e.close(); return nil }
            }
            try? f.removeItem(at: u)
            fin += taille; b.reperes.append(.init(duree: duree, taille: taille, coupure: p[2] == "1"))
        }
        try? e.truncate(atOffset: UInt64(fin)); try? e.close()
        guard fin > 0, let j = try? JSONEncoder().encode(b) else { try? f.removeItem(at: d); return nil }
        try? f.removeItem(at: cible)
        guard (try? j.write(to: Bande.voisin(cible), options: .atomic)) != nil, (try? f.moveItem(at: sortie, to: cible)) != nil else { return nil }
        try? f.removeItem(at: d)
        return b
    }

    func demarrer() {
        guard tache == nil else { return }
        preparer()
        tache = Task.detached(priority: .userInitiated) { [weak self] in await self?.boucle() }
    }
    func arreter() {
        tache?.cancel(); tache = nil
        serveur?.arreter(); serveur = nil
        session.invalidateAndCancel()
        if !lire({ livre }) { try? FileManager.default.removeItem(at: dossier) }
    }
    /// L'adresse à donner au lecteur.
    func adresse() async -> URL? {
        let j = jeton, d = dossier
        let s = ServeurLocal { [weak self] ligne in
            guard let self, let c = ligne.split(separator: " ").dropFirst().first.map(String.init), c.hasPrefix("/\(j)/") else { return .init(code: 404) }
            let nom = String(c.dropFirst(j.count + 2))
            if nom == "direct.m3u8" { return .init(type: "application/vnd.apple.mpegurl", corps: Data(self.liste().utf8)) }
            guard nom.range(of: #"^\d+\.ts$"#, options: .regularExpression) != nil else { return .init(code: 404) }
            return .init(type: "video/mp2t", fichier: d.appending(path: nom))
        }
        serveur?.arreter(); serveur = s
        guard let p = await s.demarrer() else { return nil }
        return URL(string: "http://127.0.0.1:\(p)/\(j)/direct.m3u8")
    }
    private func liste() -> String { lire { Differe.ecrire(morceaux, cible: cible, finie: termine) } }

    private func charger(_ u: URL) async -> (Data, URL)? {
        guard let (d, r) = try? await session.data(from: u), (r as? HTTPURLResponse).map({ (200..<300).contains($0.statusCode) }) ?? true else { return nil }
        return (d, r.url ?? u)
    }
    private func boucle() async {
        var url = source, dernier = -1, rates = 0
        let depart = ProcessInfo.processInfo.systemUptime
        while !Task.isCancelled {
            var attente = 2.0
            if let (d, base) = await charger(url) {
                switch Differe.lire(String(decoding: d, as: UTF8.self), base: base) {
                case .maitre(let u): url = u; continue
                case .impossible: finir(); return
                case .liste(let l):
                    rates = 0; attente = max(1, l.cible / 2)
                    // Un numéro qui repart en arrière : le fournisseur a relancé la chaîne.
                    let relance = (l.morceaux.last?.numero ?? 0) < dernier - 5
                    if relance { dernier = -1 }
                    if lire({ avance }) == nil { verrou.lock(); avance = l.finie ? 0 : l.morceaux.reduce(0) { $0 + $1.duree }; cible = l.cible; verrou.unlock() }
                    for (i, var m) in l.morceaux.enumerated() where m.numero > dernier {
                        // Une liste complète (rediffusion) ne se télécharge pas d'un coup.
                        if l.finie, duree > ProcessInfo.processInfo.systemUptime - depart + 60 { break }
                        guard !Task.isCancelled, let (t, _) = await charger(m.url) else { attente = 1; break }
                        if (relance && i == 0) || (dernier >= 0 && m.numero > dernier + 1) { m.coupure = true }
                        guard let place = garder(t, m) else { finir(); return }
                        dernier = m.numero
                        if !place { finir(); return }
                    }
                    if l.finie, dernier == l.morceaux.last?.numero { finir(); return }
                }
            } else { rates += 1; if rates > 20 { finir(); return } }
            try? await Task.sleep(for: .seconds(attente))
        }
    }
    /// nil : écriture impossible ; false : limite atteinte.
    private func garder(_ d: Data, _ m: Differe.Morceau) -> Bool? {
        let n = lire { morceaux.count }
        guard (try? d.write(to: dossier.appending(path: "\(n).ts"))) != nil else { return nil }
        let libre = (try? dossier.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]))?.volumeAvailableCapacityForImportantUsage ?? .max
        verrou.lock(); defer { verrou.unlock() }
        guard !livre else { return false }
        // Écrit au fil de l'eau : si l'appli s'arrête d'un coup, l'enregistrement se retrouve au prochain lancement.
        let index = dossier.appending(path: "index.txt")
        if n == 0 { FileManager.default.createFile(atPath: index.path, contents: nil, attributes: [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication]) }
        if let h = try? FileHandle(forWritingTo: index) { _ = try? h.seekToEnd(); try? h.write(contentsOf: Data("\(m.duree) \(d.count) \(m.coupure ? 1 : 0)\n".utf8)); try? h.close() }
        morceaux.append(m); octets += d.count
        if fiche != nil, !m.entetes.isEmpty { protege = true }
        return morceaux.reduce(0) { $0 + $1.duree } < dureeMax && octets < octetsMax && libre > (fiche == nil ? 800_000_000 : 1_500_000_000)
    }
    private func finir() { verrou.lock(); termine = true; verrou.unlock() }
}
