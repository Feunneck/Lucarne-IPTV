import SwiftUI

/// Les couleurs de Lucarne : la nuit sur le toit, la lumière de la fenêtre.
extension Color {
    private static func hexa(_ n: Int) -> Color { Color(red: Double(n >> 16 & 255) / 255, green: Double(n >> 8 & 255) / 255, blue: Double(n & 255) / 255) }
    static let nuit = hexa(0x0F1A17), carte = hexa(0x1A2824), mousse = hexa(0x2C3D37), volet = hexa(0x4B8570), menthe = hexa(0x8FC2AB)
    /// La lumière de la fenêtre : ce qui se touche, ce qui avance, ce qui est choisi. Le texte posé dessus est couleur nuit.
    static let paille = hexa(0xF8D987), pailleClaire = hexa(0xFFF0C4)
    static let craie = hexa(0xF3EFE6), brume = hexa(0x9DAAA3)
    /// Le direct, et rien d'autre.
    static let tomate = hexa(0xF0503C)
    static let alerte = hexa(0xEB9A5E)

    /// Trois tons par affiche manquante : sombre, moyen, clair.
    private static let paysages: [(Int, Int, Int)] = [(0x7A2E1F, 0xD9643A, 0xF6C98A), (0x1D3F5E, 0x4E86A8, 0xF3E3C3), (0x4A2A4D, 0xA65A6E, 0xF2B7A0), (0x22503F, 0x6FA071, 0xF8E6A0), (0x5B1F2C, 0xB8433F, 0xFFDFA8), (0x20303F, 0x5B7486, 0xDFE8EA), (0x5A3A18, 0xC08A3E, 0xFBE3B0), (0x173F42, 0x2F7F80, 0xF4D9A6)]
    static func paysage(_ g: Int) -> (Color, Color, Color) { let p = paysages[Int((g &* 83).magnitude % 1009) % paysages.count]; return (hexa(p.0), hexa(p.1), hexa(p.2)) }
    private static let enseignes = [0xB04E34, 0x2F6F73, 0x7A3D57, 0x3F6E8E, 0x7D6D32, 0xA87432, 0x4C7A4E, 0x5C5A8A]
    static func enseigne(_ g: Int) -> Color { hexa(enseignes[Int((g &* 47).magnitude % 1009) % enseignes.count]) }
}
extension ShapeStyle where Self == Color {
    static var nuit: Color { .nuit }
    static var paille: Color { .paille }
    static var pailleClaire: Color { .pailleClaire }
    static var craie: Color { .craie }
    static var alerte: Color { .alerte }
    static var menthe: Color { .menthe }
}
extension Font {
    static let nomTitre = "YoungSerif-Regular"
    /// La police des titres.
    static func titre(_ taille: CGFloat) -> Font { .custom(nomTitre, fixedSize: taille) }
}
