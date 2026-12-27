import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif
#if canImport(Glibc)
import Glibc
#endif

/// Un film chez le fournisseur, lu comme s'il était déjà sur l'iPhone : ce qui manque arrive par une seule connexion,
/// puis quelques minutes d'avance s'accumulent sur le disque pour absorber les trous du réseau.
final class Flot: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    private(set) var taille = 0
    private(set) var base = UnsafeRawPointer(bitPattern: 1)!
    /// Vrai si une lecture a échoué : ce qui vient d'être fabriqué ne vaut rien.
    private(set) var perdu = false
    /// Rend faux dès que plus personne n'attend le résultat.
    var voulu: () -> Bool = { true }
    /// La lecture du film a commencé : on prend de l'avance au lieu de lire par petits bouts.
    var continu: Bool { get { verrou.withLock { suivre } } set { verrou.withLock { suivre = newValue; regler() } } }
    var recus: Int { verrou.withLock { total } }
    /// Le lecteur attend le fournisseur : le retard ne vient pas de la télé.
    var aSec: Bool { verrou.withLock { attend } }

    private let url: URL
    private let verrou = NSCondition()
    private var session: URLSession!
    private var fichier: Int32 = -1
    /// Zones présentes sur le disque, rangées et disjointes.
    private var zones: [Range<Int>] = []
    private var tache: URLSessionDataTask?
    private var position = 0, limite = 0, lecture = 0, total = 0
    private var echecs = 0, pasAvant = Date.distantPast, dernier = Date()
    private var attend = false, suivre = false
    private var mort = false, ferme = false
    private var haut = 200_000_000
    /// Ce qui reste derrière la lecture, pour le son et les petits retours en arrière.
    private var arriere: Int { min(160_000_000, haut) }
    private static let bout = 1_000_000

    /// Bloque le temps de la première réponse : jamais sur la file principale.
    init?(_ u: URL, configuration: URLSessionConfiguration = .ephemeral, voulu: @escaping () -> Bool = { true }) {
        url = u
        super.init()
        self.voulu = voulu
        configuration.timeoutIntervalForRequest = 20
        configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
        configuration.urlCache = nil
        let q = OperationQueue(); q.maxConcurrentOperationCount = 1
        session = URLSession(configuration: configuration, delegate: self, delegateQueue: q)
        guard exiger(0..<64), taille > 64 else { fermer(); return nil }
    }
    deinit {
        if taille > 0 { munmap(UnsafeMutableRawPointer(mutating: base), taille) }
        if fichier >= 0 { close(fichier) }
    }
    func fermer() {
        verrou.withLock { ferme = true; tache?.cancel(); tache = nil; verrou.broadcast() }
        session.invalidateAndCancel()
    }
    /// Environ trois minutes d'avance, dans la limite de la place libre.
    func debit(_ parSeconde: Double) {
        let libre = (try? FileManager.default.attributesOfFileSystem(forPath: NSTemporaryDirectory())[.systemFreeSize] as? NSNumber)?.intValue ?? 1_000_000_000
        verrou.withLock { haut = max(24_000_000, min(Int(max(0, min(parSeconde, 1e8)) * 180), 400_000_000, libre / 4)) }
    }
    func recommencer() { verrou.withLock { perdu = false; echecs = 0 } }

    // MARK: lire

    /// Attend que ces octets soient là. Appelé par un seul lecteur à la fois.
    func exiger(_ r: Range<Int>) -> Bool {
        verrou.lock(); defer { verrou.unlock() }
        guard !perdu else { return false }
        lecture = r.lowerBound; dernier = Date()
        while !(taille > 0 && presente(r)) {
            // Hors du verrou : la réponse vient d'une file qui peut elle-même être en train de nous fermer.
            attend = true; verrou.unlock(); let v = voulu(); verrou.lock()
            guard v, !ferme, !mort, echecs < 6, Date().timeIntervalSince(dernier) < 25 else { perdu = true; attend = false; return false }
            if taille > 0, presente(r) { break }
            var m = fin(r.lowerBound)
            // Le lecteur saute par-dessus des images qu'il voudra juste après : on repart de ce qui est déjà là.
            if suivre, let z = zones.last(where: { $0.upperBound <= m }), m - z.upperBound < 6_000_000 { m = z.upperBound }
            if tache == nil || !(position <= m && m < limite && m - position < 6_000_000) {
                // La connexion en cours lit trop loin d'ici : elle cède la place.
                if let t = tache { t.cancel(); tache = nil; if suivre { pasAvant = max(pasAvant, Date().addingTimeInterval(0.25)) } }
                if Date() >= pasAvant { demander(m) }
            }
            _ = verrou.wait(until: Date().addingTimeInterval(0.1))
        }
        attend = false
        regler()
        return true
    }
    /// Étendue déjà là autour de ce point, pour ne pas tout redemander octet par octet.
    func etendue(_ i: Int) -> Range<Int> { verrou.withLock { i..<min(fin(i), i + 2_000_000) } }

    private func presente(_ r: Range<Int>) -> Bool { fin(r.lowerBound) >= min(r.upperBound, taille) }
    /// Premier octet manquant à partir de `i`.
    private func fin(_ i: Int) -> Int { zones.first { $0.contains(i) }?.upperBound ?? i }

    private func demander(_ m: Int) {
        guard !ferme, !mort, taille == 0 || m < taille else { return }
        // On s'arrête là où la suite est déjà connue.
        let suite = zones.first { $0.lowerBound > m }?.lowerBound ?? (taille > 0 ? taille : .max)
        limite = suivre ? suite : min(suite, m + Self.bout)
        position = m
        var r = URLRequest(url: url)
        r.setValue(limite == taille || limite == .max ? "bytes=\(m)-" : "bytes=\(m)-\(limite - 1)", forHTTPHeaderField: "Range")
        r.setValue("identity", forHTTPHeaderField: "Accept-Encoding")
        let t = session.dataTask(with: r)
        tache = t; t.resume()
    }
    /// Entretient l'avance et rend la place des passages déjà vus.
    private func regler() {
        guard suivre, !ferme, !mort, taille > 0 else { return }
        let f = fin(lecture)
        if tache == nil, f < taille, f - lecture < haut * 2 / 3, Date() >= pasAvant { demander(f) }
        let bas = lecture - arriere, loin = lecture + haut + 40_000_000
        guard zones.contains(where: { $0.lowerBound < bas - 16_000_000 || $0.upperBound > loin + 16_000_000 }) else { return }
        garder(bas, loin)
    }
    private func garder(_ bas: Int, _ loin: Int) {
        zones = zones.flatMap { z -> [Range<Int>] in
            let a = max(z.lowerBound, min(z.upperBound, bas)), b = max(a, min(z.upperBound, loin))
            vider(z.lowerBound..<a); if b < z.upperBound { vider(b..<z.upperBound) }
            return a < b ? [a..<b] : []
        }
    }
    private func vider(_ z: Range<Int>) {
        #if canImport(Darwin)
        let a = (z.lowerBound + 16_383) / 16_384 * 16_384, b = z.upperBound / 16_384 * 16_384
        guard b > a else { return }
        var p = fpunchhole_t(fp_flags: 0, reserved: 0, fp_offset: off_t(a), fp_length: off_t(b - a))
        _ = fcntl(fichier, F_PUNCHHOLE, &p)
        #endif
    }

    // MARK: recevoir

    private func echouer(_ s: Double) { tache = nil; echecs += 1; pasAvant = Date().addingTimeInterval(s * Double(echecs)); verrou.broadcast() }

    func urlSession(_ s: URLSession, dataTask t: URLSessionDataTask, didReceive r: URLResponse, completionHandler suite: @escaping (URLSession.ResponseDisposition) -> Void) {
        verrou.lock(); defer { verrou.unlock() }
        guard t === tache, let h = r as? HTTPURLResponse else { suite(.cancel); return }
        guard h.statusCode == 206, let c = h.value(forHTTPHeaderField: "Content-Range"), let n = c.split(separator: "/").last.flatMap({ Int($0) }), n > 64, taille == 0 || n == taille,
              c.split(whereSeparator: { " -".contains($0) }).dropFirst().first.flatMap({ Int($0) }) == position else {
            suite(.cancel)
            // Abonnement encore compté sur la connexion d'avant, ou serveur débordé : cela passe souvent tout seul.
            if [401, 403, 429, 458].contains(h.statusCode) || (500..<600).contains(h.statusCode) { echouer(0.6) } else { mort = true; tache = nil; verrou.broadcast() }
            return
        }
        if taille == 0, !preparer(n) { suite(.cancel); mort = true; tache = nil; verrou.broadcast(); return }
        limite = min(limite, taille); dernier = Date()
        suite(.allow)
    }
    private func preparer(_ n: Int) -> Bool {
        var modele = Array((NSTemporaryDirectory() + "/flot-XXXXXX").utf8CString)
        fichier = mkstemp(&modele)
        guard fichier >= 0 else { return false }
        // Sans nom, le fichier disparaît de lui-même à la fermeture, même si l'appli est arrêtée brutalement.
        unlink(modele)
        guard ftruncate(fichier, off_t(n)) == 0, let p = mmap(nil, n, PROT_READ, MAP_SHARED, fichier, 0), p != MAP_FAILED else { return false }
        base = UnsafeRawPointer(p); taille = n
        return true
    }
    func urlSession(_ s: URLSession, dataTask t: URLSessionDataTask, didReceive d: Data) {
        verrou.lock(); defer { verrou.unlock() }
        guard t === tache, taille > 0 else { return }
        total += d.count; dernier = Date(); echecs = 0
        let n = min(d.count, limite - position)
        var ecrits = 0, serre = false
        d.withUnsafeBytes { b in
            while ecrits < n {
                let k = pwrite(fichier, b.baseAddress! + ecrits, n - ecrits, off_t(position + ecrits))
                if k > 0 { ecrits += k; continue }
                // iPhone plein : on rend ce qui est déjà vu, on réduit l'avance, et on réessaie une fois.
                guard !serre else { break }
                serre = true; haut = 24_000_000; garder(lecture - 8_000_000, lecture + haut)
            }
        }
        ajouter(position..<(position + ecrits)); position += ecrits
        if ecrits < n { mort = true; t.cancel(); tache = nil } // plus de place
        else if position >= limite { if n < d.count { t.cancel(); tache = nil } }
        // Assez d'avance : la connexion est rendue à l'abonnement jusqu'à ce qu'il en faille d'autre.
        else if suivre, position - lecture > haut { t.cancel(); tache = nil }
        verrou.broadcast()
    }
    private func ajouter(_ r: Range<Int>) {
        guard !r.isEmpty else { return }
        var n = r, l: [Range<Int>] = []
        for z in zones { if z.upperBound < n.lowerBound || z.lowerBound > n.upperBound { l.append(z) } else { n = min(z.lowerBound, n.lowerBound)..<max(z.upperBound, n.upperBound) } }
        l.append(n); zones = l.sorted { $0.lowerBound < $1.lowerBound }
    }
    func urlSession(_ s: URLSession, task t: URLSessionTask, didCompleteWithError e: Error?) {
        verrou.lock(); defer { verrou.unlock() }
        guard t === tache else { return }
        if e != nil || position < limite { echouer(0.4) } else { tache = nil; verrou.broadcast() }
        guard suivre, !ferme else { return }
        // Une coupure pendant que la télé lit son avance : on n'attend pas qu'elle réclame la suite.
        DispatchQueue.global().asyncAfter(deadline: .now() + 0.05 + max(0, pasAvant.timeIntervalSinceNow)) { [weak self] in guard let self else { return }; self.verrou.withLock { if self.echecs < 6 { self.regler() } } }
    }
}
