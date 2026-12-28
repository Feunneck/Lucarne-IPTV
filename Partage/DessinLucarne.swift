import SwiftUI

/// Lit un tracé écrit comme en SVG : M, L, H, V, C et Z, en coordonnées absolues.
enum Trace {
    static func lire(_ s: String) -> Path {
        var p = Path(), ordre: Character = "M", n: [Double] = [], mot = ""
        func fin() { if let x = Double(mot) { n.append(x) }; mot = "" }
        func poser() {
            let o = p.currentPoint ?? .zero
            switch ordre {
            case "M": if n.count == 2 { p.move(to: CGPoint(x: n[0], y: n[1])); n = []; ordre = "L" }
            case "L": if n.count == 2 { p.addLine(to: CGPoint(x: n[0], y: n[1])); n = [] }
            case "H": if n.count == 1 { p.addLine(to: CGPoint(x: n[0], y: o.y)); n = [] }
            case "V": if n.count == 1 { p.addLine(to: CGPoint(x: o.x, y: n[0])); n = [] }
            case "C": if n.count == 6 { p.addCurve(to: CGPoint(x: n[4], y: n[5]), control1: CGPoint(x: n[0], y: n[1]), control2: CGPoint(x: n[2], y: n[3])); n = [] }
            default: n = []
            }
        }
        for c in s {
            if c.isLetter { fin(); poser(); if c == "Z" { p.closeSubpath() } else { ordre = c }; n = [] }
            else if c == " " || c == "," { fin(); poser() }
            else { mot.append(c) }
        }
        fin(); poser()
        return p
    }
}

/// Ce que fait le chat en ce moment.
enum Humeur: String, CaseIterable, Sendable {
    case eveille, dort, noel, match
    /// La nuit d'abord, puis un match à regarder, puis la saison. À l'heure de l'iPhone.
    static func du(_ t: Date = .now, match: Bool = false, calendrier c: Calendar = .current) -> Humeur {
        let m = c.component(.hour, from: t) * 60 + c.component(.minute, from: t)
        if (30..<390).contains(m) { return .dort }
        if match { return .match }
        return c.component(.month, from: t) == 12 && c.component(.day, from: t) >= 8 ? .noel : .eveille
    }
}

/// La lucarne, dessinée dans un carré de 1000 unités. Mêmes tracés que l'icône.
struct DessinLucarne {
    /// Lumière de la fenêtre, de 0 à 1.
    var lumiere = 1.0
    /// Rangées d'ardoises éclairées, de 0 à 3.
    var rangs = 3.0
    /// Balancement de la queue, en degrés.
    var queue = 0.0
    /// Pour les toutes petites tailles : moins de traits, plus épais.
    var simple = false
    var avecQueue = true
    var humeur = Humeur.eveille

    private static let encre = Color(red: 12 / 255, green: 22 / 255, blue: 19 / 255)
    private static let socle = Trace.lire("M484 104H516L526 140H474Z"), eclat = Trace.lire("M486 84C486 77 491 72 498 72")
    private static let mur = Trace.lire("M205 700V250C300 130 700 130 795 250V700Z"), ombre = Trace.lire("M210.5 325V250C300 130 700 130 789.5 250V325C692 186 308 186 210.5 325Z")
    private static let vitre = Trace.lire("M272 664V340C322 232 678 232 728 340V664Z"), reflet = Trace.lire("M262 640L740 372V232L262 500Z"), croix = Trace.lire("M500 252V664M272 478H728")
    private static let chapeau = Trace.lire("M172 270C288 74 712 74 828 270L786 304C690 146 310 146 214 304Z"), arete = Trace.lire("M181 263C294 84 706 84 819 263L806 273C698 108 302 108 194 273Z")
    private static let console = Trace.lire("M206 714H794L778 752H222Z"), rebord = Trace.lire("M176 684L196 666H804L824 684V718H176Z"), lueur = Trace.lire("M250 671.5H750L766 688H234Z")
    private static let chat = Trace.lire("M1081 1049C1084 1045 1089 1048 1105 1065C1113 1063 1126 1063 1134 1065C1150 1048 1155 1045 1158 1049C1162 1062 1161 1076 1158 1088C1165 1100 1163 1113 1156 1123C1160 1134 1168 1141 1182 1147C1214 1160 1232 1200 1232 1250L1231 1283C1229 1297 1218 1301 1204 1301L1131 1301C1123 1301 1119 1297 1117 1292C1113 1299 1106 1300 1096 1300C1083 1300 1083 1282 1096 1276C1099 1240 1095 1222 1088 1205C1078 1180 1083 1155 1089 1133C1074 1118 1073 1100 1082 1086C1078 1074 1077 1060 1081 1049Z")
    private static let couche = Trace.lire("M516 690C500 690 495 676 500 660C506 640 520 628 535 622L531 594C531 588 537 586 542 590L562 608C569 607 577 607 584 609L604 592C609 588 615 590 615 596L611 624C616 628 620 633 622 638C636 612 664 598 694 602C730 607 750 636 749 668C748 683 742 690 730 690Z"), repli = Trace.lire("M722 662C712 640 684 634 662 646C644 656 634 668 612 670C598 671 588 668 580 663")
    private static let songes = [(Trace.lire("M612 548H638L612 574H638"), 6.5), (Trace.lire("M648 500H684L648 536H684"), 9.0)]
    private static let bonnet = Trace.lire("M555 460C562 432 592 412 622 420C640 425 650 440 652 456C644 450 636 448 630 450C632 456 632 460 631 466Z"), bord = Trace.lire("M550 458C574 448 606 450 636 462L633 482C606 470 576 469 553 477Z")
    private static let cuir = Trace.lire("M400 618L416 630L410 648H390L384 630Z"), coutures = Trace.lire("M400 618V600M416 630L433 623M410 648L421 664M390 648L379 664M384 630L367 623")
    private static let traine = Trace.lire("M695 668C700 702 664 710 650 732C639 750 638 776 653 783C663 787 670 779 665 771")
    private static let bois = Color(red: 0x2C / 255, green: 0x5A / 255, blue: 0x4A / 255), clair = Color(red: 0x6A / 255, green: 0xA5 / 255, blue: 0x8D / 255), givre = Color(red: 0xC4 / 255, green: 0xE0 / 255, blue: 0xCF / 255)
    private static let ardoise = Color(red: 0x1A / 255, green: 0x30 / 255, blue: 0x29 / 255), eveillee = Color(red: 0x23 / 255, green: 0x42 / 255, blue: 0x38 / 255), doree = Color(red: 0xC2 / 255, green: 0xA7 / 255, blue: 0x5A / 255)

    private func plein(_ c: GraphicsContext, _ p: Path, _ f: Color, _ e: Double? = nil) {
        c.fill(p, with: .color(f))
        if let e { c.stroke(p, with: .color(Self.encre), style: .init(lineWidth: e, lineJoin: .round)) }
    }
    func dessiner(_ c: GraphicsContext) {
        let e = simple ? 26.0 : 13.0
        if !simple {
            plein(c, Self.socle, Color(red: 0xA9 / 255, green: 0x56 / 255, blue: 0x2C / 255), e)
            plein(c, Path(ellipseIn: CGRect(x: 473, y: 61, width: 54, height: 54)), Color(red: 0xD9 / 255, green: 0x77 / 255, blue: 0x3F / 255), e)
            c.stroke(Self.eclat, with: .color(Color(red: 1, green: 0xC7 / 255, blue: 0x9C / 255)), style: .init(lineWidth: 7, lineCap: .round))
        }
        plein(c, Self.mur, .volet, e)
        if !simple { plein(c, Self.ombre, Self.bois) }
        // Éteinte, la vitre garde un reflet de nuit : le chat s'y voit encore.
        plein(c, Self.vitre, Color(red: 0x3A / 255, green: 0x55 / 255, blue: 0x4C / 255))
        var v = c; v.clip(to: Self.vitre)
        v.fill(Self.reflet, with: .color(.white.opacity(0.07)))
        var l = v; l.opacity = lumiere
        l.fill(Self.vitre, with: .color(.paille)); l.fill(Self.reflet, with: .color(.pailleClaire))
        c.stroke(Self.vitre, with: .color(Self.encre), style: .init(lineWidth: e + 7, lineJoin: .round))
        c.stroke(Self.croix, with: .color(Self.encre), lineWidth: simple ? 30 : 20)
        plein(c, Self.chapeau, simple ? Color(red: 0x8F / 255, green: 0xC2 / 255, blue: 0xAB / 255) : Self.clair, e)
        if !simple { plein(c, Self.arete, Self.givre); plein(c, Self.console, Self.bois, e) }
        plein(c, Self.rebord, Self.clair, e)
        if !simple { var r = c; r.opacity = lumiere; r.fill(Self.lueur, with: .color(.pailleClaire)) }
        var h = c
        let k = simple ? 1.18 : 1.0
        h.translateBy(x: (simple ? 622 : 628) - 1156 * k, y: 690 - 1301 * k); h.scaleBy(x: k, y: k)
        // En tout petit, les accessoires feraient des taches : le chat reste assis.
        guard !simple else { h.fill(Self.chat, with: .color(Self.encre)); return }
        if humeur == .dort {
            c.fill(Self.couche, with: .color(Self.encre))
            c.stroke(Self.repli, with: .color(Color.paille.opacity(0.5)), style: .init(lineWidth: 5, lineCap: .round))
            for (p, l) in Self.songes { c.stroke(p, with: .color(Self.encre), style: .init(lineWidth: l, lineCap: .round, lineJoin: .round)) }
            return
        }
        h.fill(Self.chat, with: .color(Self.encre))
        if humeur == .noel {
            plein(c, Self.bonnet, Color(red: 0xC8 / 255, green: 0x40 / 255, blue: 0x2F / 255), 7)
            plein(c, Path(ellipseIn: CGRect(x: 642, y: 450, width: 24, height: 24)), .craie, 6)
            plein(c, Self.bord, .craie, 7)
        }
        if humeur == .match {
            plein(c, Path(ellipseIn: CGRect(x: 362, y: 596, width: 76, height: 76)), .craie, 11)
            c.fill(Self.cuir, with: .color(Self.encre)); c.stroke(Self.coutures, with: .color(Self.encre), lineWidth: 7)
        }
        if avecQueue { trainer(c) }
    }
    func trainer(_ c: GraphicsContext) {
            var q = c; q.translateBy(x: 695, y: 668); q.rotate(by: .degrees(queue)); q.translateBy(x: -695, y: -668)
            q.stroke(Self.traine, with: .color(Self.encre), style: .init(lineWidth: 18, lineCap: .round, lineJoin: .round))
    }
    /// Le toit, rangée par rangée, dans le repère de l'icône : le bas de la lucarne est à 796.
    func toit(_ c: GraphicsContext, x: ClosedRange<Double>, y: ClosedRange<Double>) {
        let w = 142.0, h = 82.0
        // De bas en haut : chaque ardoise recouvre celle du dessous.
        for r in stride(from: Int(((y.upperBound - 796) / h).rounded(.up)) + 1, through: Int(((y.lowerBound - 796) / h).rounded(.down)), by: -1) {
            let bas = 796 + Double(r) * h, decale = r % 2 == 0 ? w / 2 : 0
            for i in Int(((x.lowerBound - 500 - decale) / w).rounded(.down))...Int(((x.upperBound - 500 - decale) / w).rounded(.up)) {
                let g = 500 + Double(i) * w + decale, milieu = abs(g + w / 2 - 500)
                var p = Path()
                p.move(to: CGPoint(x: g, y: bas - 170)); p.addLine(to: CGPoint(x: g, y: bas - 42))
                p.addCurve(to: CGPoint(x: g + w / 2, y: bas), control1: CGPoint(x: g, y: bas - 13), control2: CGPoint(x: g + 34, y: bas))
                p.addCurve(to: CGPoint(x: g + w, y: bas - 42), control1: CGPoint(x: g + w - 34, y: bas), control2: CGPoint(x: g + w, y: bas - 13))
                p.addLine(to: CGPoint(x: g + w, y: bas - 170)); p.closeSubpath()
                c.fill(p, with: .color(Self.ardoise))
                if (1...3).contains(r), milieu <= Double(3 + r) * w / 2 - w / 2 + 1 {
                    var l = c; l.opacity = min(1, max(0, rangs - Double(r - 1)))
                    l.fill(p, with: .color(r == 1 ? .pailleClaire : r == 2 ? .paille : Self.doree))
                } else if (-5...0).contains(r), milieu < 480 { var l = c; l.opacity = lumiere; l.fill(p, with: .color(Self.eveillee)) }
                c.stroke(p, with: .color(Self.encre), style: .init(lineWidth: 10, lineJoin: .round))
            }
        }
    }
    /// La lucarne posée sur le toit, comme dans l'icône.
    static func place(_ c: GraphicsContext) -> GraphicsContext { var l = c; l.translateBy(x: 500, y: 796); l.scaleBy(x: 1.1, y: 1.1); l.translateBy(x: -500, y: -752); return l }
}

/// La lucarne seule : en-tête, widgets, attente.
struct Sigle: View, Animatable {
    var taille: CGFloat = 72
    var lumiere = 1.0
    var humeur = Humeur.eveille
    var animatableData: Double { get { lumiere } set { lumiere = newValue } }
    var body: some View {
        Canvas { c, t in
            let simple = taille < 28, cadre = simple ? CGRect(x: 150, y: 80, width: 700, height: 660) : CGRect(x: 140, y: 40, width: 720, height: 750)
            let k = min(t.width / cadre.width, t.height / cadre.height)
            var d = c; d.translateBy(x: (t.width - cadre.width * k) / 2 - cadre.minX * k, y: (t.height - cadre.height * k) / 2 - cadre.minY * k); d.scaleBy(x: k, y: k)
            DessinLucarne(lumiere: lumiere, simple: simple, humeur: humeur).dessiner(d)
        }.frame(width: taille, height: taille).accessibilityHidden(true)
    }
}
/// Le toit et sa lucarne, sur toute la largeur. La queue du chat a sa propre feuille : quand elle bouge, le toit n'est pas redessiné.
struct SceneToit: View {
    var lumiere = 1.0
    var rangs = 3.0
    var queue = 0.0
    /// Hauteur, dans la vue, du bas de la lucarne.
    var seuil = 0.55
    /// Taille du dessin, en points par unité, au plus.
    var plafond = 0.62
    var humeur = Humeur.du()
    var body: some View {
        ZStack { Toit(lumiere: lumiere, rangs: rangs, seuil: seuil, plafond: plafond, humeur: humeur); if humeur != .dort { Traine(queue: queue, seuil: seuil, plafond: plafond) } }
            .mask { LinearGradient(stops: [.init(color: .black, location: 0), .init(color: .black, location: min(0.97, seuil + 0.13)), .init(color: .clear, location: min(1, seuil + 0.27))], startPoint: .top, endPoint: .bottom) }
            .accessibilityHidden(true)
    }
    /// Les trois rangées éclairées tiennent toujours sous la lucarne.
    fileprivate static func repere(_ c: GraphicsContext, _ t: CGSize, _ seuil: Double, _ plafond: Double) -> (GraphicsContext, ClosedRange<Double>, ClosedRange<Double>) {
        let k = min(t.width / 1010, t.height * seuil / 840, plafond), x = t.width / 2 / k, haut = 796 - t.height * seuil / k
        var d = c; d.scaleBy(x: k, y: k); d.translateBy(x: x - 500, y: -haut)
        return (d, (500 - x)...(500 + x), haut...(haut + t.height / k))
    }
}
private struct Toit: View, Animatable {
    var lumiere: Double, rangs: Double
    let seuil: Double, plafond: Double, humeur: Humeur
    var animatableData: AnimatablePair<Double, Double> { get { .init(lumiere, rangs) } set { lumiere = newValue.first; rangs = newValue.second } }
    var body: some View {
        Canvas { c, t in
            guard t.width > 1, t.height > 1 else { return }
            let (d, x, y) = SceneToit.repere(c, t, seuil, plafond), l = DessinLucarne(lumiere: lumiere, rangs: rangs, avecQueue: false, humeur: humeur)
            l.toit(d, x: x, y: y); l.dessiner(DessinLucarne.place(d))
        }
    }
}
private struct Traine: View, Animatable {
    var queue: Double
    let seuil: Double, plafond: Double
    var animatableData: Double { get { queue } set { queue = newValue } }
    var body: some View {
        Canvas { c, t in
            guard t.width > 1, t.height > 1 else { return }
            DessinLucarne(queue: queue).trainer(DessinLucarne.place(SceneToit.repere(c, t, seuil, plafond).0))
        }
    }
}
