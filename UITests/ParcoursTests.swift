import XCTest

final class ParcoursTests: XCTestCase {
    func photo(_ nom: String) { try? XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: "/tmp/captures/\(nom).png")) }
    override func setUp() { continueAfterFailure = false; try? FileManager.default.createDirectory(atPath: "/tmp/captures", withIntermediateDirectories: true) }
    @MainActor func ouvrir(_ plus: [String] = []) -> XCUIApplication { let a = XCUIApplication(); a.launchArguments = ["-demo", "-commandes"] + plus; a.launch(); return a }
    /// Ferme le lecteur, puis le mini-lecteur qui a pris la suite.
    @MainActor func arreter(_ a: XCUIApplication) {
        a.buttons["fermer"].firstMatch.tap()
        XCTAssertTrue(a.buttons["mini-fermer"].waitForExistence(timeout: 8)); sleep(1); a.buttons["mini-fermer"].tap(); sleep(2)
    }
    @MainActor func onglet(_ a: XCUIApplication, _ n: String) {
        // Sur iPad, les onglets sont en haut, hors de la barre du bas.
        if UIDevice.current.userInterfaceIdiom == .pad { a.buttons[n].firstMatch.tap(); sleep(2); return }
        // En défilant, la barre d'onglets se réduit : un petit geste vers le bas la redéploie.
        if !a.tabBars.buttons[n].firstMatch.exists { a.swipeDown(); sleep(1) }
        // Une machine de test très lente peut perdre l'appui : on vérifie que l'onglet a bien changé.
        let b = a.tabBars.buttons[n].firstMatch
        for essai in 1...3 {
            b.tap(); sleep(2)
            // La loupe laisse sa place au champ de recherche : l'onglet est ouvert.
            if n == "Recherche", a.searchFields.firstMatch.exists { return }
            if b.exists, b.isSelected { return }
            print("ONGLET \(n) pas ouvert à l'essai \(essai)")
        }
        XCTAssertTrue(b.isSelected, "L'onglet \(n) ne s'ouvre pas")
    }
    /// Attend qu'un bouton disparaisse, sans imposer la vitesse de la machine.
    @MainActor func disparu(_ b: XCUIElement, _ s: Int = 30) -> Bool { for _ in 0..<s { if !b.exists { return true }; sleep(1) }; return !b.exists }

    @MainActor func test1Connexion() {
        let app = XCUIApplication(); app.launch()
        XCTAssertTrue(app.buttons["creer-profil"].waitForExistence(timeout: 40)); XCTAssertFalse(app.buttons["creer-profil"].isEnabled); sleep(1); photo("01-profil")
        let p = app.textFields["prenom-profil"]; p.tap(); p.typeText("Camille"); app.buttons["Bleu"].tap(); sleep(1); photo("01a-profil-rempli"); if app.keyboards.count > 0 { app.swipeDown() }
        if !app.buttons["creer-profil"].isHittable { app.swipeUp() }; app.buttons["creer-profil"].tap()
        XCTAssertTrue(app.buttons["connexion"].waitForExistence(timeout: 10)); XCTAssertFalse(app.buttons["connexion"].isEnabled); sleep(1); photo("01-connexion")
        app.buttons["Lien M3U"].tap(); sleep(1); photo("01b-m3u"); app.buttons["Compte Xtream"].tap(); app.swipeDown(); app.buttons["modifier-profil"].tap(); sleep(1)
        app.swipeUp(); app.buttons["avec-iphone"].tap(); XCTAssertTrue(app.staticTexts["Lis ce code avec ton iPhone"].waitForExistence(timeout: 15), "Le QR code ne s'affiche pas"); sleep(1); photo("01c-qr")
        // Seules les versions bâties par le projet portent l'identifiant de Google.
        app.buttons["Fermer"].firstMatch.tap(); sleep(1)
        if app.buttons["avec-google"].exists { app.buttons["avec-google"].tap(); XCTAssertTrue(app.buttons["Copier et ouvrir Google"].waitForExistence(timeout: 30), "Google ne donne pas de code"); sleep(1); photo("01d-google") }
    }
    @MainActor func test2Direct() {
        let app = ouvrir()
        XCTAssertTrue(app.buttons["une-film-100"].waitForExistence(timeout: 40)); sleep(2); photo("02-accueil")
        app.swipeUp(); sleep(1); photo("03-accueil-bas")
        onglet(app, "Direct"); photo("04-direct")
        app.buttons["chaine-9002"].firstMatch.tap()
        XCTAssertTrue(app.buttons["fermer"].waitForExistence(timeout: 30), "La chaîne ne s'ouvre pas"); sleep(10)
        // Le tout premier flux de la machine de test est parfois lent.
        for _ in 0..<25 where !app.buttons["lecture-pause"].isEnabled { sleep(1) }; sleep(2); photo("05-chaine")
        XCTAssertTrue(app.buttons["lecture-pause"].isEnabled, "La vidéo ne démarre pas")
        reveiller(app, "qualite"); app.buttons["qualite"].firstMatch.tap(); sleep(1); photo("05b-qualites")
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'HD'")).firstMatch.tap(); sleep(9); XCTAssertTrue(app.buttons["lecture-pause"].isEnabled, "Changer de qualité coupe la lecture")
        // Pause du direct : la suite s'enregistre, puis reprend au même endroit.
        app.buttons["lecture-pause"].tap(); sleep(7); photo("25-direct-pause")
        app.buttons["lecture-pause"].tap(); sleep(9); photo("26-direct-differe")
        XCTAssertTrue(app.buttons["revenir"].waitForExistence(timeout: 20), "Le différé ne démarre pas"); XCTAssertTrue(app.buttons["lecture-pause"].isEnabled)
        reveiller(app, "revenir"); app.buttons["revenir"].tap(); XCTAssertTrue(disparu(app.buttons["revenir"]), "Le retour au direct ne se fait pas")
        reveiller(app, "Plein écran"); app.buttons["Plein écran"].tap(); sleep(2); photo("06-chaine-large")
        for _ in 0..<3 where !app.buttons["Fermer la liste"].exists { reveiller(app, "liste-chaines"); app.buttons["liste-chaines"].tap(); sleep(2) }; photo("37-liste-rapide")
        app.buttons["Fermer la liste"].tap(); sleep(1)
        // Fermer réduit : la vidéo continue au-dessus des onglets, d'un onglet à l'autre.
        app.buttons["fermer"].tap(); XCTAssertTrue(app.buttons["mini-pause"].waitForExistence(timeout: 8)); sleep(3); photo("38-mini")
        XCTAssertTrue(app.buttons["mini-pause"].isEnabled, "Le mini-lecteur ne joue pas")
        onglet(app, "Films"); photo("39-mini-films"); XCTAssertTrue(app.buttons["mini-pause"].isEnabled)
        app.buttons["mini-ouvrir"].tap(); XCTAssertTrue(app.buttons["fermer"].waitForExistence(timeout: 8)); sleep(2); photo("40-rouvert")
        app.buttons["fermer"].tap(); XCTAssertTrue(app.buttons["mini-fermer"].waitForExistence(timeout: 8)); sleep(1)
        // Toucher la chaîne déjà en cours l'agrandit.
        onglet(app, "Direct"); app.buttons["chaine-9002"].firstMatch.tap(); XCTAssertTrue(app.buttons["fermer"].waitForExistence(timeout: 8)); XCTAssertTrue(app.buttons["lecture-pause"].isEnabled, "La chaîne a été relancée")
        app.buttons["fermer"].tap(); let mini = app.buttons["mini-ouvrir"]; XCTAssertTrue(mini.waitForExistence(timeout: 8)); sleep(1)
        // Glisser vers le bas l'arrête, sans rouvrir le lecteur.
        let d = mini.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)); d.press(forDuration: 0.05, thenDragTo: d.withOffset(CGVector(dx: 0, dy: 75))); sleep(2)
        XCTAssertFalse(app.buttons["mini-pause"].exists, "Glisser ne l'arrête pas"); XCTAssertFalse(app.buttons["fermer"].exists, "Le lecteur se rouvre tout seul")
        app.buttons["Programme de Aurore 1"].firstMatch.tap(); sleep(2); photo("07-programme")
        app.buttons["fermer-fiche"].firstMatch.tap(); sleep(2); XCTAssertFalse(app.buttons["fermer-fiche"].exists)
        sleep(1); app.buttons["vue-Guide"].firstMatch.tap(); sleep(3); photo("21-guide"); XCTAssertTrue(app.buttons["vue-Guide"].firstMatch.isSelected, "Le guide ne s'ouvre pas")
        app.buttons["toutes"].firstMatch.tap(); sleep(2); photo("44-categories"); app.buttons["Fermer"].firstMatch.tap(); sleep(1)
        app.buttons["vue-Sport"].firstMatch.tap(); sleep(3); photo("22-sport")
        app.buttons["match-d2"].firstMatch.tap(); sleep(2); photo("23-match")
    }
    /// Profils, menus masqués, Twitch.
    @MainActor func test0Nouveautes() {
        let app = ouvrir(["-profils", "-twitch"])
        XCTAssertTrue(app.buttons["personne-Camille"].waitForExistence(timeout: 40), "« Qui regarde ? » ne s'ouvre pas"); sleep(1); photo("60-qui")
        app.buttons["personne-Camille"].tap(); XCTAssertTrue(app.buttons["une-film-100"].waitForExistence(timeout: 30)); sleep(2); photo("61-accueil-profil")
        onglet(app, "Direct"); app.buttons["vue-Twitch"].firstMatch.tap(); XCTAssertTrue(app.buttons["twitch-atelier_du_bois"].waitForExistence(timeout: 10)); sleep(1); photo("62-twitch")
        app.buttons["twitch-atelier_du_bois"].tap(); XCTAssertTrue(app.buttons["fermer-twitch"].waitForExistence(timeout: 10)); sleep(6); photo("63-twitch-lecteur"); sleep(14); photo("63b-twitch-lecteur"); print("TCHAT", app.webViews.count, app.webViews.staticTexts.allElementsBoundByIndex.prefix(12).map(\.label)); app.buttons["fermer-twitch"].tap(); sleep(2)
        onglet(app, "Accueil"); app.buttons["Réglages"].firstMatch.tap(); sleep(2)
        for _ in 0..<8 where !app.buttons["menus"].isHittable { app.swipeUp(velocity: .slow) }; photo("64-reglages"); app.buttons["menus"].tap(); sleep(1)
        photo("65-barre"); app.buttons["sortir-series"].firstMatch.tap(); sleep(1); app.buttons["mettre-twitch"].firstMatch.tap(); sleep(1)
        XCTAssertTrue(app.tabBars.buttons["Twitch"].exists, "Twitch n'est pas dans la barre"); XCTAssertFalse(app.tabBars.buttons["Séries"].exists); app.swipeUp(); sleep(1)
        for m in ["sport", "films"] { for _ in 0..<4 where !app.switches["menu-" + m].firstMatch.isHittable { app.swipeUp(velocity: .slow) }; let b = app.switches["menu-" + m].firstMatch; b.coordinate(withNormalizedOffset: CGVector(dx: 0.93, dy: 0.5)).tap(); sleep(1) }; photo("65-menus")
        XCTAssertFalse(app.tabBars.buttons["Films"].exists, "L'onglet Films reste affiché")
        onglet(app, "Twitch"); photo("65b-onglet-twitch"); onglet(app, "Accueil")
        app.navigationBars.buttons.firstMatch.tap(); sleep(1); app.buttons["profils"].tap(); sleep(1); photo("66-profils")
        app.buttons["ajouter-profil"].tap(); sleep(1); photo("67-nouveau-profil"); app.buttons["Annuler"].tap(); sleep(1)
        app.switches["code-parental"].coordinate(withNormalizedOffset: CGVector(dx: 0.93, dy: 0.5)).tap(); sleep(1); photo("68-code"); app.buttons["Annuler"].tap(); sleep(1)
    }
    /// Enregistrer une chaîne tout en la regardant, fermer le lecteur, rouvrir, arrêter, puis relire ce qui a été gardé. Sur iPhone et sur iPad.
    @MainActor func test9Enregistrer() {
        let app = ouvrir(["-chat=match"]); XCTAssertTrue(app.buttons["une-film-100"].waitForExistence(timeout: 40)); sleep(1); photo("51-chat-match")
        onglet(app, "Direct"); app.buttons["chaine-9002"].firstMatch.tap()
        XCTAssertTrue(app.buttons["fermer"].waitForExistence(timeout: 10)); for _ in 0..<40 where !app.buttons["lecture-pause"].isEnabled { sleep(1) }; sleep(3)
        for _ in 0..<3 where !app.buttons["Enregistrer"].firstMatch.exists { reveiller(app, "Options"); app.buttons["Options"].firstMatch.tap(); sleep(2) }
        app.buttons["Enregistrer"].firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap(); sleep(2); photo("52-enregistrer")
        app.buttons["Jusqu'à ce que j'arrête"].firstMatch.tap()
        for _ in 0..<40 where !app.buttons["enregistrement"].exists { sleep(1) }; sleep(20); reveiller(app, "enregistrement"); photo("53-enregistrement")
        XCTAssertTrue(app.buttons["lecture-pause"].isEnabled, "On ne voit plus la chaîne pendant l'enregistrement")
        // Fermer le lecteur, puis le mini-lecteur : l'enregistrement continue, sans image ; la barre ramène à la chaîne.
        arreter(app); let barre = app.buttons["mini-enregistrement"]; XCTAssertTrue(barre.waitForExistence(timeout: 8), "L'enregistrement s'arrête avec le lecteur"); sleep(15); photo("53b-enregistre-ferme")
        XCTAssertTrue(barre.exists); XCTAssertFalse(app.buttons["mini-pause"].exists); barre.tap(); XCTAssertTrue(app.buttons["fermer"].waitForExistence(timeout: 10))
        for _ in 0..<40 where !app.buttons["lecture-pause"].isEnabled { sleep(1) }; sleep(3); reveiller(app, "enregistrement"); photo("53c-rouvert"); XCTAssertTrue(app.buttons["enregistrement"].exists, "Rouvrir la chaîne perd l'enregistrement")
        app.buttons["enregistrement"].firstMatch.tap(); sleep(1); photo("54-arreter"); app.buttons["Arrêter et garder"].firstMatch.tap(); sleep(8)
        XCTAssertFalse(app.buttons["enregistrement"].exists)
        arreter(app); onglet(app, "Accueil"); app.buttons["Téléchargements"].firstMatch.tap(); sleep(2); photo("55-enregistre")
        let l = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'telechargement-direct-'")).firstMatch
        XCTAssertTrue(l.waitForExistence(timeout: 15), "L'enregistrement n'est pas rangé"); l.tap()
        XCTAssertTrue(app.buttons["fermer"].waitForExistence(timeout: 10)); for _ in 0..<25 where !app.buttons["lecture-pause"].isEnabled { sleep(1) }; sleep(3); photo("56-relecture")
        XCTAssertTrue(app.buttons["lecture-pause"].isEnabled, "L'enregistrement ne se relit pas")
    }
    @MainActor func test3Films() {
        let app = ouvrir(); XCTAssertTrue(app.buttons["une-film-100"].waitForExistence(timeout: 40))
        onglet(app, "Films"); photo("08-films")
        let genre = app.buttons["Science-fiction"].firstMatch
        if genre.frame.midX > app.windows.firstMatch.frame.width - 60 { app.buttons["Aventure"].firstMatch.swipeLeft(); sleep(1) }; genre.tap(); sleep(2); photo("42-filtre-centre")
        XCTAssertLessThan(abs(genre.frame.midX - app.windows.firstMatch.frame.midX), 45, "Le filtre choisi n'est pas au milieu")
        // Sur une machine lente, l'appui peut tomber pendant l'ouverture du menu.
        for _ in 0..<2 where !app.buttons["Tout afficher"].firstMatch.exists { app.buttons["trier"].firstMatch.tap(); sleep(3); photo("45-filtres"); app.buttons["Notés 7 et plus"].firstMatch.tap(); sleep(1); app.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.7)).tap(); sleep(2) }; photo("46-filtre-actif"); XCTAssertTrue(app.buttons["Tout afficher"].firstMatch.exists, "Le filtre ne s'applique pas")
        app.swipeDown(); app.buttons["Aventure"].firstMatch.tap(); sleep(1); if app.buttons["À la une"].firstMatch.isHittable == false { app.buttons["Catalogue"].firstMatch.tap(); sleep(1) }; app.buttons["À la une"].firstMatch.tap(); sleep(2)
        app.buttons["film-101"].firstMatch.tap(); XCTAssertTrue(app.staticTexts["titre-fiche"].waitForExistence(timeout: 10)); sleep(2); photo("09-film"); app.buttons["vu"].firstMatch.tap(); sleep(1); photo("51-film-vu"); XCTAssertTrue(app.buttons["Revoir"].firstMatch.exists || app.buttons["lecture"].firstMatch.label.contains("Revoir")); app.buttons["vu"].firstMatch.tap(); sleep(1)
        app.buttons["lecture"].tap(); XCTAssertTrue(app.buttons["fermer"].waitForExistence(timeout: 10)); sleep(14); for _ in 0..<40 where !app.buttons["lecture-pause"].isEnabled { sleep(1) }; photo("10-film-lecture"); XCTAssertGreaterThan(app.windows.firstMatch.frame.width, app.windows.firstMatch.frame.height, "Le film ne passe pas en largeur")
        XCTAssertTrue(app.buttons["lecture-pause"].isEnabled, "Le film ne démarre pas")
        for _ in 0..<5 { app.buttons["Avancer de 10 secondes"].tap() }; sleep(4)
        arreter(app); photo("11-film-reprise")
        onglet(app, "Accueil"); app.swipeUp(); sleep(1); photo("12-reprendre")
        XCTAssertTrue(app.buttons["reprendre"].firstMatch.exists)
    }
    /// Sur une machine lente, les commandes du lecteur s'effacent avant l'appui : on les rappelle.
    @MainActor private func reveiller(_ app: XCUIApplication, _ id: String) {
        for _ in 0..<3 where !app.buttons[id].firstMatch.exists { app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)).tap(); sleep(1) }
    }
    /// Les réglages se construisent au défilement : une ligne plus bas que l'écran n'existe pas encore.
    @MainActor func montrer(_ app: XCUIApplication, _ nom: String) {
        let b = app.buttons[nom].firstMatch
        for sens in [true, false] { for _ in 0..<5 { if b.exists, b.isHittable, b.frame.maxY < app.frame.height - 110 { return }; if sens { app.swipeUp(velocity: .slow) } else { app.swipeDown(velocity: .slow) }; usleep(600_000) } }
    }
    @MainActor func test4Series() {
        let app = ouvrir(); XCTAssertTrue(app.buttons["une-film-100"].waitForExistence(timeout: 40))
        onglet(app, "Séries"); app.buttons["serie-500"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["titre-fiche"].waitForExistence(timeout: 10)); sleep(2); photo("13-serie")
        app.buttons["lecture"].firstMatch.tap(); XCTAssertTrue(app.buttons["passer"].waitForExistence(timeout: 65)); photo("27-generique")
        // Les commandes s'effacent seules : on les rappelle jusqu'à ce que le menu soit ouvert.
        for _ in 0..<4 where !app.buttons["Chercher des sous-titres"].firstMatch.exists { reveiller(app, "Options"); if app.buttons["Options"].firstMatch.exists { app.buttons["Options"].firstMatch.tap() }; _ = app.buttons["Chercher des sous-titres"].firstMatch.waitForExistence(timeout: 4) }
        app.buttons["Chercher des sous-titres"].firstMatch.tap(); sleep(2)
        // Le premier appui tombe parfois pendant l'ouverture du menu.
        if !app.staticTexts["Démonstration.FR"].firstMatch.exists, app.buttons["Chercher des sous-titres"].firstMatch.exists { app.buttons["Chercher des sous-titres"].firstMatch.tap(); sleep(2) }
        photo("28-sous-titres")
        app.staticTexts["Démonstration.FR"].firstMatch.tap(); sleep(3); photo("29-sous-titres-poses")
        arreter(app); photo("58-rappel")
        app.buttons["saison-entiere"].firstMatch.tap(); sleep(1); photo("50-saison"); XCTAssertTrue(app.buttons["Télécharger"].firstMatch.exists, "La saison ne se télécharge pas"); app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.12)).tap(); sleep(1)
        app.swipeUp(); sleep(1); photo("14-episodes")
        onglet(app, "Accueil"); app.buttons["Téléchargements"].firstMatch.tap(); sleep(2); photo("30-telechargements"); app.navigationBars.buttons.firstMatch.tap(); sleep(1)
        app.buttons["Réglages"].firstMatch.tap(); sleep(2)
        montrer(app, "Lucarne sur la télé"); app.buttons["Lucarne sur la télé"].firstMatch.tap(); sleep(2); photo("59-lien-tele"); app.navigationBars.buttons.firstMatch.tap(); sleep(1)
        montrer(app, "Siri et Raccourcis"); app.buttons["Siri et Raccourcis"].firstMatch.tap(); sleep(2); photo("57-siri"); app.navigationBars.buttons.firstMatch.tap(); sleep(1)
        montrer(app, "Widgets de l'écran d'accueil"); app.buttons["Widgets de l'écran d'accueil"].firstMatch.tap(); sleep(2); photo("31-widgets"); app.swipeUp(); sleep(1); photo("32-widgets-bas"); app.navigationBars.buttons.firstMatch.tap(); sleep(1)
        photo("15-reglages"); app.swipeUp(); app.swipeUp(); sleep(1); if app.buttons["sauvegarde-complete"].firstMatch.isHittable { app.buttons["sauvegarde-complete"].firstMatch.tap(); sleep(2); photo("43-sauvegarde"); app.buttons["Fermer"].firstMatch.tap(); sleep(1) }; app.swipeDown(); app.swipeDown(); sleep(1); app.buttons["Rangées de l'accueil"].firstMatch.tap(); sleep(1); photo("24-rangees")
        onglet(app, "Recherche")
        let c = app.searchFields.firstMatch; if !c.waitForExistence(timeout: 3) { app.tabBars.buttons["Recherche"].firstMatch.tap() }
        c.tap(); c.typeText("les"); sleep(2); photo("16-recherche"); app.buttons["vue-Films"].firstMatch.tap(); sleep(2); photo("47-recherche-films"); app.buttons["vue-Tout"].firstMatch.tap(); sleep(1); c.tap(); c.typeText(" bat"); sleep(3); photo("34-emissions")
    }
    @MainActor func test5VLC() {
        let app = ouvrir(["-vlc"]); XCTAssertTrue(app.buttons["une-film-100"].waitForExistence(timeout: 40))
        onglet(app, "Films"); app.buttons["film-101"].firstMatch.tap(); XCTAssertTrue(app.buttons["lecture"].waitForExistence(timeout: 10)); sleep(1)
        app.buttons["lecture"].tap(); XCTAssertTrue(app.buttons["fermer"].waitForExistence(timeout: 10)); sleep(16); photo("17-vlc")
        XCTAssertTrue(app.buttons["lecture-pause"].isEnabled, "VLC ne démarre pas")
        app.buttons["Avancer de 10 secondes"].tap(); sleep(3); photo("18-vlc-avance")
        app.buttons["fermer"].tap(); XCTAssertTrue(app.buttons["mini-fermer"].waitForExistence(timeout: 8)); sleep(3); photo("41-mini-vlc"); app.buttons["mini-fermer"].tap(); XCTAssertTrue(app.staticTexts["titre-fiche"].waitForExistence(timeout: 10))
    }
    /// Une chaîne dont le lecteur d'Apple ne joue que le son : VLC doit prendre la suite tout seul.
    @MainActor func test7Noir() {
        let app = ouvrir(["-noir"]); XCTAssertTrue(app.buttons["une-film-100"].waitForExistence(timeout: 40))
        onglet(app, "Direct"); app.buttons["chaine-9002"].firstMatch.tap()
        XCTAssertTrue(app.buttons["fermer"].waitForExistence(timeout: 10)); sleep(24); for _ in 0..<30 where !app.buttons["lecture-pause"].isEnabled { sleep(1) }; photo("35-noir")
        app.buttons["Options"].firstMatch.tap(); app.buttons["Infos de lecture"].firstMatch.tap(); sleep(2); photo("36-infos")
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'VLC' AND label CONTAINS 'image affichée'")).firstMatch.exists, "VLC n'a pas pris la suite")
    }
    @MainActor func test8HorsLigne() {
        let app = ouvrir(["-horsligne"]); XCTAssertTrue(app.buttons["une-film-100"].waitForExistence(timeout: 40)); sleep(2); photo("48-hors-ligne")
        XCTAssertTrue(app.buttons["hors-ligne"].exists); onglet(app, "Direct"); photo("49-direct-hors-ligne")
    }
    @MainActor func test6Tele() {
        let app = ouvrir(["-tele"]); XCTAssertTrue(app.buttons["Réduire"].waitForExistence(timeout: 40)); sleep(2); photo("19-tele")
        app.buttons["Réduire"].tap(); sleep(2); photo("20-barre-tele")
        // La télécommande de l'écran verrouillé, dans l'îlot puis dans le centre de notifications.
        XCUIDevice.shared.press(.home); sleep(3); photo("52-ilot"); sleep(8); photo("52b-ilot")
        let accueil = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        accueil.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.005)).press(forDuration: 0.1, thenDragTo: accueil.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.8))); sleep(3); photo("53-ecran-verrouille")
        for n in ["Allow", "Autoriser"] where accueil.buttons[n].exists { accueil.buttons[n].tap(); sleep(1) }
        // Le bouton doit changer dès l'appui, pas seulement la télé.
        let pause = accueil.buttons["Pause"].firstMatch
        if !pause.waitForExistence(timeout: 8) { accueil.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.005)).press(forDuration: 0.2, thenDragTo: accueil.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.85))) }
        XCTAssertTrue(pause.waitForExistence(timeout: 12)); pause.tap(); sleep(2); photo("57-verrou-pause"); sleep(6); photo("58-verrou-pause")
        let change = accueil.buttons["Lecture"].firstMatch.waitForExistence(timeout: 8)
        app.activate(); sleep(3); photo("59-retour")
        XCTAssertTrue(change)
    }
    @MainActor func test7IlotTelechargement() {
        let app = ouvrir(["-ilot"]); sleep(6); XCTAssertTrue(app.exists)
        XCUIDevice.shared.press(.home); sleep(3); photo("54-ilot-telechargement")
        // L'icône, telle qu'elle apparaît sur l'écran d'accueil puis dans les réglages de l'iPhone.
        let pages = XCUIApplication(bundleIdentifier: "com.apple.springboard"); for _ in 0..<2 where !pages.icons["Lucarne"].firstMatch.isHittable { pages.swipeLeft(); sleep(1) }; photo("60-icone")
        let accueil = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        accueil.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.03)).press(forDuration: 1.5); sleep(2); photo("55-ilot-ouvert")
        accueil.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.7)).tap(); sleep(2)
        accueil.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.005)).press(forDuration: 0.1, thenDragTo: accueil.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.8))); sleep(3); photo("56-verrou-telechargement")
    }
    /// Le tour de l'appli sur iPad, couché puis debout.
    /// Toutes les cartes sont là, pas seulement la première de chaque rangée.
    @MainActor private func compter(_ app: XCUIApplication, _ debut: String, _ n: Int) {
        XCTAssertGreaterThanOrEqual(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", debut)).count, n, debut)
    }
    @MainActor func test9Tablette() throws {
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .pad)
        for (sens, nom) in [(UIDeviceOrientation.landscapeLeft, "couche"), (.portrait, "debout")] {
            XCUIDevice.shared.orientation = sens
            let app = ouvrir(); XCTAssertTrue(app.buttons["une-film-100"].waitForExistence(timeout: 40)); sleep(3); photo("t-\(nom)-1-accueil")
            app.swipeUp(); sleep(2); photo("t-\(nom)-2-accueil-bas")
            app.buttons["Films"].firstMatch.tap(); sleep(2); photo("t-\(nom)-3-films")
            app.buttons["film-100"].firstMatch.tap(); sleep(3); photo("t-\(nom)-4-fiche")
            app.buttons["Séries"].firstMatch.tap(); sleep(2); app.buttons["serie-500"].firstMatch.tap(); sleep(3); photo("t-\(nom)-5-serie")
            app.buttons["Direct"].firstMatch.tap(); sleep(3); photo("t-\(nom)-6-direct"); compter(app, "chaine-", 3)
            app.buttons["vue-Guide"].firstMatch.tap(); sleep(3); photo("t-\(nom)-7-guide")
            app.buttons["vue-Sport"].firstMatch.tap(); sleep(3); photo("t-\(nom)-8-sport"); compter(app, "match-", 5)
            // Tourné sur place : les rangées se refont, rien ne se perd.
            XCUIDevice.shared.orientation = nom == "couche" ? .portrait : .landscapeLeft; sleep(3); photo("t-\(nom)-8-tourne"); compter(app, "match-", 5); XCUIDevice.shared.orientation = sens; sleep(3)
            app.buttons["vue-Chaînes"].firstMatch.tap(); sleep(2); app.buttons["chaine-9002"].firstMatch.tap(); XCTAssertTrue(app.buttons["fermer"].waitForExistence(timeout: 30)); sleep(14); photo("t-\(nom)-9-lecteur")
            app.terminate()
        }
    }
}
