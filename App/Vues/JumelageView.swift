import AVFoundation
import CoreImage.CIFilterBuiltins
import SwiftUI

/// « Connecter un autre appareil » : lire son QR code, confirmer, et c'est prêt là-bas.
struct CopierVersView: View {
    @Environment(Magasin.self) private var magasin
    @Environment(LienTele.self) private var lien
    @Environment(\.dismiss) private var fermer
    @State var cible: Jumelage.Cible?
    /// Ouvert par un lien, pas par l'appareil photo de Lucarne : n'importe qui sur le Wi‑Fi a pu le fabriquer.
    var parLien = false
    @State private var appareil: Jumelage.Appareil?
    @State private var compte = true
    @State private var cles = true
    @State private var affaires = true
    @State private var avecGoogle = true
    @Environment(SynchroGoogle.self) private var google
    @State private var travail = false
    @State private var fini = false
    @State private var erreur: String?
    @State private var mauvais = false
    @State private var refusee = false

    var body: some View {
        NavigationStack {
            Group { if cible == nil { lecture } else if fini { reussi } else { confirmation } }
                .frame(maxWidth: .infinity, maxHeight: .infinity).background { FondLucarne() }
                .navigationTitle("Connecter un appareil").navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Fermer") { fermer() }.disabled(travail) } }
        }
        .interactiveDismissDisabled(travail)
        .onAppear { if parLien { avecGoogle = false; compte = false; cles = false; affaires = false } }
        .task(id: cible) { guard let c = cible else { return }; appareil = nil; erreur = nil; appareil = await Jumelage.qui(c); if appareil == nil, !Task.isCancelled { erreur = "Je ne trouve pas cet appareil. Vérifie que son QR code est toujours affiché, qu'il est sur le même Wi‑Fi que l'iPhone, et que Lucarne a le droit d'utiliser le réseau local (Réglages de l'iPhone, Lucarne)." } }
    }
    private var lecture: some View {
        VStack(spacing: 20) {
            if refusee {
                ContentUnavailableView { Label("Appareil photo non autorisé", systemImage: "camera.fill") } description: { Text("Autorise-le dans les réglages de l'iPhone. Tu peux aussi lire le QR code avec l'appli Appareil photo : elle proposera d'ouvrir Lucarne.") } actions: { Button("Ouvrir les réglages") { if let u = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(u) } } }
            } else {
                LecteurQr(refusee: $refusee) { t in if let c = Jumelage.Cible(t) { mauvais = false; UINotificationFeedbackGenerator().notificationOccurred(.success); withAnimation { cible = c } } else { mauvais = true } }
                    .aspectRatio(1, contentMode: .fit).clipShape(RoundedRectangle(cornerRadius: 28, style: .continuous)).overlay { RoundedRectangle(cornerRadius: 28, style: .continuous).strokeBorder(Color.paille.opacity(0.7), lineWidth: 2) }.frame(maxWidth: 420)
                Text(mauvais ? "Ce QR code n'est pas celui de Lucarne." : "Vise le QR code de l'autre appareil").font(.titre(21)).foregroundStyle(mauvais ? Color.alerte : .craie).multilineTextAlignment(.center)
                Text("Sur la télé, le Fold, l'iPad ou l'ordinateur, ouvre Lucarne et choisis « Se connecter avec mon téléphone ».").font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
            }
        }.padding(24)
    }
    private var confirmation: some View {
        Form {
            Section {
                VStack(spacing: 10) {
                    Image(systemName: icone).font(.system(size: 46)).foregroundStyle(Color.paille)
                    Text(appareil.map { "Connecter « \($0.nom) » ?" } ?? "Recherche de l'appareil…").font(.titre(24)).multilineTextAlignment(.center)
                    if appareil == nil, erreur == nil { ProgressView() }
                }.frame(maxWidth: .infinity).padding(.vertical, 8)
            }.listRowBackground(Color.clear)
            if parLien, appareil != nil, let h = cible?.adresse.host() {
                Section { Label("Ne continue que si cet appareil est le tien et que tu viens de lire le QR code affiché sur son écran. Son adresse : \(h). Coche ensuite ce que tu veux lui donner.", systemImage: "exclamationmark.shield.fill").foregroundStyle(Color.paille) }.listRowBackground(Color.carte)
            }
            if appareil != nil {
                Section {
                    Toggle(magasin.profils.count > 1 ? "Mes comptes" : "Mon compte", isOn: $compte)
                    if !magasin.clesUtilisateur.isEmpty { Toggle("Mes clés (TMDB, Trakt…)", isOn: $cles) }
                    Toggle("Mes favoris et mes reprises", isOn: $affaires)
                    if google.google.acces != nil { Toggle("Mon compte Google", isOn: $avecGoogle) }
                } footer: { Text("Tout part chiffré, directement d'un appareil à l'autre." + (google.google.acces != nil ? " Avec Google, cet appareil restera à jour même hors de chez toi : décoche-le si ce n'est pas le tien." : "") + " Pour Trakt et Twitch, il restera un code à valider là-bas.") }.disabled(travail).listRowBackground(Color.carte)
                Section { Button { envoyer() } label: { HStack { Spacer(); if travail { ProgressView().tint(.nuit) } else { Text("Connecter").fontWeight(.bold) }; Spacer() } }.foregroundStyle(Color.nuit).disabled(travail || !(compte || cles || affaires)).accessibilityIdentifier("connecter-appareil") }.listRowBackground(Color.paille)
            }
            if let erreur { Section { Label(erreur, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.alerte); if !parLien { Button("Lire un autre QR code") { cible = nil } } }.listRowBackground(Color.carte) }
        }.scrollContentBackground(.hidden).interrupteurs()
    }
    private var reussi: some View {
        VStack(spacing: 14) {
            Image(systemName: "checkmark.circle.fill").font(.system(size: 64)).foregroundStyle(.menthe)
            Text("« \(appareil?.nom ?? "L'appareil") » est connecté").font(.titre(26)).multilineTextAlignment(.center)
            if affaires { Text("Tes reprises et tes favoris suivront tout seuls quand Lucarne est ouvert sur les deux, sur le même Wi‑Fi.").foregroundStyle(.secondary).multilineTextAlignment(.center) }
            Button("Terminé") { fermer() }.fontWeight(.semibold).frame(minWidth: 180, minHeight: 50).background(Color.paille, in: Capsule()).foregroundStyle(Color.nuit).padding(.top, 10)
        }.padding(30)
    }
    private var icone: String { switch appareil?.genre { case "ordinateur": "desktopcomputer"; case "tablette": "ipad"; case "telephone": "iphone"; default: "tv" } }
    private func envoyer() {
        guard let c = cible, let a = appareil else { return }
        travail = true; erreur = nil
        Task {
            await magasin.attendreTout()
            var m = Jumelage.Message()
            if compte, let x = magasin.abonne { m.comptes = [x] + magasin.profils.map(\.compte).filter { $0 != x } }
            if cles { m.cles = magasin.clesUtilisateur }
            if avecGoogle { m.google = google.google.acces }
            m.moi = magasin.moi
            if affaires { m.valeurs = magasin.completer([:]); m.marque = magasin.abonne.map { Nuage.marque($0) } }
            // Une clé partagée, et les deux appareils restent à jour ensuite sans autre code. Un iPad ne rend pas de numéro : il n'a rien à garder.
            let k = affaires ? (0..<24).map { _ in String(format: "%02x", UInt8.random(in: .min ... .max)) }.joined() : nil
            switch await Jumelage.envoyer(Jumelage.ecrire(m, lien: k.map { ($0, UIDevice.current.name) }), a: c) {
            case .faite(let id): if let k, let id { lien.adopter(nom: a.nom, cle: k, appareil: id); lien.guetter(magasin) }; UINotificationFeedbackGenerator().notificationOccurred(.success); withAnimation { fini = true }
            case .ratee(let e): erreur = e
            }
            travail = false
        }
    }
}

/// L'appareil photo, qui ne fait que lire des QR codes : rien n'est enregistré.
private struct LecteurQr: UIViewRepresentable {
    @Binding var refusee: Bool
    let lu: (String) -> Void
    final class Vue: UIView { override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }; var couche: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer } }
    final class Relais: NSObject, AVCaptureMetadataOutputObjectsDelegate, @unchecked Sendable {
        let session = AVCaptureSession(), file = DispatchQueue(label: "io.aura.lecteur.qr"); var lu: (String) -> Void = { _ in }; private var dernier = ""
        func metadataOutput(_ o: AVCaptureMetadataOutput, didOutput l: [AVMetadataObject], from c: AVCaptureConnection) {
            guard let t = l.compactMap({ ($0 as? AVMetadataMachineReadableCodeObject)?.stringValue }).first, t != dernier else { return }
            dernier = t; lu(t)
        }
        func ouvrir() { file.async { [self] in
            guard session.inputs.isEmpty, let a = AVCaptureDevice.default(for: .video), let e = try? AVCaptureDeviceInput(device: a), session.canAddInput(e) else { return }
            let s = AVCaptureMetadataOutput(); guard session.canAddOutput(s) else { return }
            session.addInput(e); session.addOutput(s); s.setMetadataObjectsDelegate(self, queue: .main); s.metadataObjectTypes = [.qr]; session.startRunning() } }
        func fermer() { file.async { [session] in if session.isRunning { session.stopRunning() } } }
    }
    func makeCoordinator() -> Relais { Relais() }
    func makeUIView(context: Context) -> Vue {
        let v = Vue(), r = context.coordinator; v.backgroundColor = .black; v.couche.session = r.session; v.couche.videoGravity = .resizeAspectFill; r.lu = lu
        Task { @MainActor in if await AVCaptureDevice.requestAccess(for: .video) { r.ouvrir() } else { refusee = true } }
        return v
    }
    func updateUIView(_ v: Vue, context: Context) { context.coordinator.lu = lu }
    static func dismantleUIView(_ v: Vue, coordinator: Relais) { coordinator.fermer() }
}

/// Un QR code net à toutes les tailles, sur fond blanc.
struct CodeQr: View {
    let texte: String
    var body: some View {
        if let i = Self.image(texte) { Image(decorative: i, scale: 1).interpolation(.none).resizable().aspectRatio(1, contentMode: .fit).padding(14).background(.white, in: RoundedRectangle(cornerRadius: 18, style: .continuous)).accessibilityLabel("QR code à lire avec Lucarne sur l'iPhone") }
    }
    static func image(_ t: String) -> CGImage? { let f = CIFilter.qrCodeGenerator(); f.message = Data(t.utf8); f.correctionLevel = "L"; return f.outputImage.flatMap { CIContext().createCGImage($0, from: $0.extent) } }
}

/// Cet appareil attend l'iPhone déjà connecté.
struct AttendreIphoneView: View {
    let fini: () -> Void
    @Environment(Magasin.self) private var magasin
    @Environment(\.dismiss) private var fermer
    @State private var reception = ReceptionJumelage()
    @Environment(SynchroGoogle.self) private var google
    var body: some View {
        NavigationStack {
            ScrollView { VStack(spacing: 20) {
                if reception.travail { ProgressView().controlSize(.large).frame(height: 260); Text("Connexion à ton serveur…").font(.titre(22)) }
                else if let c = reception.code { CodeQr(texte: c).frame(maxWidth: 300); Text("Lis ce code avec ton iPhone").font(.titre(24))
                    Text("Sur l'iPhone où tu es déjà connecté, ouvre Lucarne, puis Réglages et « Connecter un autre appareil ». Les deux doivent être sur le même Wi‑Fi. Laisse cette page ouverte.").foregroundStyle(.secondary).multilineTextAlignment(.center) }
                else if let e = reception.erreur { Label(e, systemImage: "wifi.exclamationmark").foregroundStyle(.alerte).padding(.top, 60) } else { ProgressView().frame(height: 260) }
            }.padding(28).frame(maxWidth: 480).frame(maxWidth: .infinity) }
                .background { FondLucarne() }.navigationTitle("Avec mon iPhone").navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Fermer") { fermer() } } }
        }
        .task { UIApplication.shared.isIdleTimerDisabled = true; await reception.ouvrir(magasin, google) { fini() } }
        .onDisappear { UIApplication.shared.isIdleTimerDisabled = false; reception.fermer() }
    }
}

/// Le code à valider chez Google. `reprendre` : à la connexion, le compte Google rend ce qu'il garde.
struct GoogleView: View {
    var reprendre = false
    let fini: (SynchroGoogle.Fin) -> Void
    @Environment(Magasin.self) private var magasin
    @Environment(SynchroGoogle.self) private var google
    @Environment(\.dismiss) private var fermer
    @Environment(\.openURL) private var ouvrir
    @State private var tour = 0
    @State private var saisie = ""
    @State private var perdu = false
    var body: some View {
        NavigationStack {
            ScrollView { VStack(spacing: 18) {
                Image(systemName: "person.crop.circle.badge.checkmark").font(.system(size: 52)).foregroundStyle(Color.paille).padding(.top, 20)
                if let n = google.aNoter {
                    Text("Ton code Lucarne").font(.titre(26))
                    Text(n).font(.system(size: 30, weight: .bold, design: .monospaced)).foregroundStyle(Color.paille).textSelection(.enabled).minimumScaleFactor(0.5).lineLimit(1)
                    Text("Note-le : il ouvre tes affaires sur chaque nouvel appareil. Tout est chiffré avec lui, ni Google ni personne d'autre ne peut lire ton fichier. Tu le retrouveras dans les réglages de tes appareils connectés.").foregroundStyle(.secondary).multilineTextAlignment(.center)
                    ShareLink(item: n) { Label("Copier ou enregistrer", systemImage: "square.and.arrow.up").frame(maxWidth: .infinity, minHeight: 50).surface(15) }
                    gros("C'est noté") { google.note() }
                } else if google.aTaper, perdu {
                    Text("Sans ce code, personne ne peut ouvrir ce que Google garde. Recommencer efface ce fichier : tu rempliras ton compte une nouvelle fois, et tu auras un nouveau code. Tes appareils déjà connectés gardent leurs affaires, et te demanderont le nouveau code.").foregroundStyle(.secondary).multilineTextAlignment(.center)
                    gros("Garder le code") { perdu = false }
                    Button("Effacer et recommencer", role: .destructive) { perdu = false; google.perdu() }.frame(minHeight: 44)
                } else if google.aTaper {
                    Text("Tape ton code Lucarne").font(.titre(26))
                    Text("Il est dans les réglages de tes appareils déjà connectés, à « Mes appareils » ou « Compte Google ».").foregroundStyle(.secondary).multilineTextAlignment(.center)
                    TextField("XXXX-XXXX-XXXX", text: $saisie).textInputAutocapitalization(.characters).autocorrectionDisabled().font(.title2.monospaced().weight(.semibold)).multilineTextAlignment(.center).padding(.horizontal, 16).frame(minHeight: 56).surface(14).submitLabel(.go).onSubmit { google.taper(saisie) }
                    if google.faux { Text("Ce n'est pas le bon code.").foregroundStyle(.alerte) }
                    if google.verifie { ProgressView() } else { gros("Valider") { google.taper(saisie) } }
                    Button("J'ai perdu ce code") { perdu = true }.frame(minHeight: 44)
                } else if let c = google.code {
                    Text(c.code).font(.system(size: 38, weight: .bold, design: .rounded)).foregroundStyle(Color.paille).textSelection(.enabled).minimumScaleFactor(0.6).lineLimit(1)
                    Text("Colle ce code sur la page de Google, puis choisis ton compte. **Si Google montre une case pour les fichiers de Lucarne, coche-la** : tes comptes, tes favoris et tes reprises y sont gardés, chiffrés, dans ton Drive. Ne valide jamais un code que quelqu'un t'envoie.").foregroundStyle(.secondary).multilineTextAlignment(.center)
                    Button { UIPasteboard.general.string = c.code; if let u = URL(string: c.adresse) { ouvrir(u) } } label: { Text("Copier et ouvrir Google").fontWeight(.bold).frame(maxWidth: .infinity, minHeight: 52).background(Color.paille, in: RoundedRectangle(cornerRadius: 15, style: .continuous)).foregroundStyle(Color.nuit) }
                    Text("Reviens ensuite dans Lucarne : la suite se fait toute seule.").font(.footnote).foregroundStyle(.secondary)
                } else if let e = google.erreur { Text(e).foregroundStyle(.alerte).multilineTextAlignment(.center); Button("Réessayer") { tour += 1 }.fontWeight(.semibold).frame(minHeight: 44) }
                else { ProgressView().padding(30); Text(google.relie ? "Lucarne retrouve tes affaires…" : "Un instant…").foregroundStyle(.secondary) }
            }.padding(28).frame(maxWidth: 480).frame(maxWidth: .infinity) }
                .background { FondLucarne() }.navigationTitle("Compte Google").navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Fermer") { fermer() } } }
        }
        .interactiveDismissDisabled(google.aNoter != nil)
        .onDisappear { google.abandonner() }
        .task(id: tour) { if let f = await google.entrer(magasin, reprendre: reprendre) { fini(f); fermer() } }
    }
    private func gros(_ t: String, _ f: @escaping () -> Void) -> some View { Button(action: f) { Text(t).fontWeight(.bold).frame(maxWidth: .infinity, minHeight: 52).background(Color.paille, in: RoundedRectangle(cornerRadius: 15, style: .continuous)).foregroundStyle(Color.nuit) } }
}
