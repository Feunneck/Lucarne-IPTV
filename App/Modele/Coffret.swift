import CommonCrypto
import CryptoKit
import Foundation

/// Ce que Google garde est illisible sans le code Lucarne : douze caractères tirés au hasard (60 bits), que seuls les appareils de l'utilisateur
/// connaissent. La clé en est tirée par PBKDF2-SHA256, le contenu est chiffré et signé par AES-GCM.
enum Coffret {
    private static let alphabet = Array("23456789ABCDEFGHJKLMNPQRSTUVWXYZ"), toursNeufs = 300_000, sceau = Data("lucarne-coffre-1".utf8)
    struct Cle: Codable, Equatable, Sendable { let code: String, sel: Data, tours: Int, cle: Data }

    static func code() -> String { var g = SystemRandomNumberGenerator(); return String((0..<12).map { _ in alphabet.randomElement(using: &g)! }) }
    static func lisible(_ c: String) -> String { stride(from: 0, to: c.count, by: 4).map { String(c.dropFirst($0).prefix(4)) }.joined(separator: "-") }
    /// Tapé en minuscules, avec ou sans tirets ; nil s'il n'a pas la bonne forme.
    static func nettoyer(_ s: String) -> String? { let x = s.uppercased().filter { $0.isLetter || $0.isNumber }; return x.count == 12 && x.allSatisfy(alphabet.contains) ? x : nil }

    static func cle(_ code: String, sel: Data = Data((0..<16).map { _ in UInt8.random(in: .min ... .max) }), tours: Int = toursNeufs) -> Cle? {
        let m = Array(code.utf8).map { CChar(bitPattern: $0) }, s = Array(sel); var k = [UInt8](repeating: 0, count: 32)
        let r = CCKeyDerivationPBKDF(CCPBKDFAlgorithm(kCCPBKDF2), m, m.count, s, s.count, CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256), UInt32(tours), &k, k.count)
        return r == kCCSuccess ? Cle(code: code, sel: sel, tours: tours, cle: Data(k)) : nil
    }
    static func fermer(_ d: Data, _ k: Cle) -> Data? {
        guard let b = try? AES.GCM.seal(d, using: SymmetricKey(data: k.cle), authenticating: sceau).combined else { return nil }
        return try? JSONSerialization.data(withJSONObject: ["format": "lucarne-coffre", "version": 1, "tours": k.tours, "sel": k.sel.base64EncodedString(), "boite": b.base64EncodedString()] as [String: Any])
    }
    /// Le fichier tel qu'il est chez Google.
    struct Ferme: Sendable {
        let sel: Data, tours: Int, boite: Data
        init?(_ d: Data) {
            guard let o = try? JSONSerialization.jsonObject(with: d) as? [String: Any], o["format"] as? String == "lucarne-coffre", o["version"] as? Int == 1,
                  // Un fichier trafiqué ne doit ni affaiblir la clé, ni occuper l'iPhone pendant des heures.
                  let n = o["tours"] as? Int, (200_000...2_000_000).contains(n), let s = (o["sel"] as? String).flatMap({ Data(base64Encoded: $0) }), s.count == 16, let b = (o["boite"] as? String).flatMap({ Data(base64Encoded: $0) }), b.count > 28 else { return nil }
            sel = s; tours = n; boite = b
        }
        func pour(_ k: Cle) -> Bool { k.sel == sel && k.tours == tours }
        /// nil : mauvais code, ou fichier modifié.
        func ouvrir(_ k: Cle) -> Data? { (try? AES.GCM.SealedBox(combined: boite)).flatMap { try? AES.GCM.open($0, using: SymmetricKey(data: k.cle), authenticating: sceau) } }
    }
}
