import AVFoundation
import MediaPlayer
import UIKit

/// Les boutons de volume règlent la télé quand Aura est à l'écran, ou iPhone verrouillé.
/// Dans une autre appli, ils règlent l'iPhone : le module Chromecast, lui, les gardait partout.
@MainActor final class BoutonsVolume {
    /// Reçoit +1 ou -1 à chaque appui destiné à la télé.
    var appui: (Float) -> Void = { _ in }
    private var suivi: NSKeyValueObservation?
    private var vue: MPVolumeView?
    private var reference: Float = 0.5
    private var verrouille = false
    private var gardes: [NSObjectProtocol] = []

    func tenir(_ oui: Bool) {
        guard oui != (suivi != nil) else { return }
        guard oui else {
            suivi = nil; vue?.removeFromSuperview(); vue = nil
            for g in gardes { NotificationCenter.default.removeObserver(g) }; gardes = []
            return
        }
        let s = AVAudioSession.sharedInstance()
        reference = s.outputVolume
        verrouille = false
        let c = NotificationCenter.default
        gardes = [
            c.addObserver(forName: UIApplication.protectedDataWillBecomeUnavailableNotification, object: nil, queue: .main) { [weak self] _ in MainActor.assumeIsolated { self?.verrouille = true } },
            c.addObserver(forName: UIApplication.protectedDataDidBecomeAvailableNotification, object: nil, queue: .main) { [weak self] _ in MainActor.assumeIsolated { self?.verrouille = false } },
            c.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { [weak self] _ in MainActor.assumeIsolated { self?.verrouille = false; self?.placer() } },
            // Ailleurs que dans Aura, le volume affiché par iOS doit rester celui de l'iPhone.
            c.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in MainActor.assumeIsolated { self?.reference = s.outputVolume } },
        ]
        placer()
        suivi = s.observe(\.outputVolume, options: [.new]) { [weak self] _, n in
            guard let v = n.newValue else { return }
            DispatchQueue.main.async { MainActor.assumeIsolated { self?.changer(v) } }
        }
    }
    /// Cette vue d'Apple, hors de l'écran, permet de remettre le volume de l'iPhone où il était.
    private func placer() {
        guard vue == nil, UIApplication.shared.applicationState != .background, let f = UIApplication.shared.connectedScenes.compactMap({ ($0 as? UIWindowScene)?.keyWindow }).first else { return }
        let v = MPVolumeView(frame: CGRect(x: -2000, y: -2000, width: 100, height: 40))
        v.isUserInteractionEnabled = false; v.accessibilityElementsHidden = true
        f.addSubview(v); vue = v
        // Tout en haut ou tout en bas, iOS n'annonce plus les appuis : on garde un cran de chaque côté.
        if !(0.07...0.93).contains(reference) { reference = min(0.9375, max(0.0625, reference)); remettre() }
    }
    static func pourLaTele(actif: Bool, verrouille: Bool, autreSon: Bool) -> Bool { actif || verrouille && !autreSon }
    private func changer(_ v: Float) {
        let ecart = v - reference
        guard abs(ecart) > 0.005 else { return }
        let actif = UIApplication.shared.applicationState == .active
        // Un grand saut vient du centre de contrôle : c'est bien l'iPhone qu'on règle.
        guard abs(ecart) < 0.08, Self.pourLaTele(actif: actif, verrouille: verrouille, autreSon: AVAudioSession.sharedInstance().isOtherAudioPlaying) else { reference = v; return }
        appui(ecart > 0 ? 1 : -1)
        remettre()
        Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(150))
            guard let self else { return }
            // iOS a refusé de revenir en arrière : on repart du volume réel, sans perdre l'appui suivant.
            let reel = AVAudioSession.sharedInstance().outputVolume
            if abs(reel - self.reference) > 0.005 { self.reference = reel }
        }
    }
    private func remettre() { if let c = vue?.subviews.lazy.compactMap({ $0 as? UISlider }).first { c.setValue(reference, animated: false); c.sendActions(for: .touchUpInside) } }
}
