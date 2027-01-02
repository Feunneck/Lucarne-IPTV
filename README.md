<p align="center">
  <img src="docs/logo.png" width="128" alt="La fenêtre allumée d'une lucarne, un chat assis sur le rebord">
</p>

<h1 align="center">Lucarne-IPTV</h1>

<p align="center">Lecteur IPTV pour iPhone, iPad, Android TV, Galaxy Fold et Windows, compatible Xtream Codes et M3U.</p>

<p align="center">
  <a href="https://github.com/Feunneck/Lucarne-IPTV/actions/workflows/compiler.yml"><img src="https://github.com/Feunneck/Lucarne-IPTV/actions/workflows/compiler.yml/badge.svg" alt="iPhone"></a>
  <a href="https://github.com/Feunneck/Lucarne-IPTV/actions/workflows/tele.yml"><img src="https://github.com/Feunneck/Lucarne-IPTV/actions/workflows/tele.yml/badge.svg" alt="Android TV"></a>
  <a href="https://github.com/Feunneck/Lucarne-IPTV/actions/workflows/windows.yml"><img src="https://github.com/Feunneck/Lucarne-IPTV/actions/workflows/windows.yml/badge.svg" alt="Windows"></a>
</p>

<p align="center">
  <a href="#télécharger">Télécharger</a> ·
  <a href="#installation">Installation</a> ·
  <a href="NOUVEAUTES.md">Nouveautés</a> ·
  <a href="#compiler">Compiler</a> ·
  <a href="https://github.com/Feunneck/Lucarne-IPTV/issues">Signaler un bug</a>
</p>

<p align="center">
  <img src="docs/accueil.webp" width="24%" alt="Accueil">
  <img src="docs/chaine.webp" width="24%" alt="Lecture d'une chaîne">
  <img src="docs/films.webp" width="24%" alt="Films">
  <img src="docs/serie.webp" width="24%" alt="Fiche d'une série">
</p>

<p align="center">
  <img src="docs/tele-accueil.webp" width="49%" alt="Accueil sur la télé">
  <img src="docs/tele-guide.webp" width="49%" alt="Guide des programmes sur la télé">
</p>

> [!NOTE]
> Lucarne est un lecteur. Il n'y a ni chaîne, ni playlist, ni abonnement dedans : il faut le tien.

## Télécharger

| Appareil | Fichier | Réglée pour |
|---|---|---|
| iPhone et iPad | [Lucarne.ipa](https://github.com/Feunneck/Lucarne-IPTV/raw/resultats/Lucarne.ipa) | iOS 18 et iPadOS 18. Essayée sur les tailles iPhone Pro Max et iPad Pro 13 pouces |
| Google TV Streamer, Chromecast | [Lucarne-GoogleTV.apk](https://github.com/Feunneck/Lucarne-IPTV/raw/apk/Lucarne-GoogleTV.apk) | 4 Go de mémoire, 128 Mo d'avance pour les films en 4K |
| SHIELD TV, modèle tube | [Lucarne-SHIELD.apk](https://github.com/Feunneck/Lucarne-IPTV/raw/apk/Lucarne-SHIELD.apk) | 2 Go de mémoire, sans décodage AV1 |
| Freebox Pop | [Lucarne-FreeboxPop.apk](https://github.com/Feunneck/Lucarne-IPTV/raw/apk/Lucarne-FreeboxPop.apk) | 2 Go de mémoire et une puce modeste : moins d'effets, plus de fluidité |
| Galaxy Z Fold 8 Ultra | [Lucarne-Fold.apk](https://github.com/Feunneck/Lucarne-IPTV/raw/apk/Lucarne-Fold.apk) | l'écran fermé au pouce, l'écran ouvert en deux colonnes |
| PC Windows | [Lucarne-Windows.exe](https://github.com/Feunneck/Lucarne-IPTV/raw/apk/Lucarne-Windows.exe) | Windows 10 (1809) et 11, 64 bits, à la souris et au clavier |
| Menu pour la télé, facultatif | [Lucarne-Menu.apk](https://github.com/Feunneck/Lucarne-IPTV/raw/apk/Lucarne-Menu.apk) | Google TV et Android TV |

Chaque version a sa note dans les [nouveautés](NOUVEAUTES.md), avec le lien vers les anciens fichiers.

## Sur tous les appareils

* Connexion avec un compte Xtream ou un lien M3U, et son guide XMLTV
* Sur un nouvel appareil, rien à retaper : un QR code lu par l'iPhone, ou ton propre compte Google
* Un profil par personne, dont des profils enfant, et un code parental
* Chaque menu se masque : sport, Twitch, films, guide…
* Twitch avec ton compte : chaînes suivies, directs, jeux et tchat
* Suivi Trakt, facultatif

## Sur l'iPhone et l'iPad

* Une seule entrée par chaîne, même si le fournisseur la propose en SD, HD, FHD et 4K. La qualité se change dans le lecteur.
* Guide des programmes, replay, pause et enregistrement du direct
* Films et séries avec reprise de lecture, épisodes vus et « Ma liste »
* Téléchargements pour regarder hors ligne. L'épisode suivant de tes séries se prépare tout seul en Wi-Fi et s'efface une fois vu.
* Chromecast, AirPlay, image dans l'image et mini-lecteur
* AVPlayer par défaut, VLC pour les formats qu'iOS ne lit pas
* Sous-titres OpenSubtitles et saut du générique
* Calendrier foot, rugby, basket et F1 avec la chaîne de diffusion, et rappels
* Plusieurs comptes, chacun avec ses favoris et ses reprises
* Widgets pour l'écran d'accueil et l'écran verrouillé
* Télécommande de Lucarne sur la télé
* Sur l'iPad, chaînes, matchs et épisodes en colonnes, fiches avec affiche
* Siri et Raccourcis : « Mets France 2 sur la télé avec Lucarne »
* Affiches, notes et tendances via TMDB (clé gratuite à ajouter dans les réglages)

<p align="center">
  <img src="docs/ipad-accueil.webp" width="36%" alt="Accueil sur l'iPad">
  <img src="docs/ipad-serie.webp" width="36%" alt="Fiche d'une série sur l'iPad">
</p>

## Sur la télé

* Accueil avec « Reprendre » et les nouveautés, films, séries, favoris et recherche, tout à la télécommande
* Guide en grille, replay, pause et enregistrement du direct
* Sous-titres OpenSubtitles et saut du générique
* Mêmes regroupements de qualités que sur l'iPhone
* Minuterie et vitesse de lecture
* Calendrier sportif et rappels
* Plusieurs comptes
* Reprises dans « Continuer à regarder » de Google TV

Il y a trois versions, réglées pour leur boîtier :

| | Google TV | SHIELD | Freebox Pop |
|---|---|---|---|
| Pensée pour | Google TV Streamer 4K | SHIELD TV 2019, modèle tube | Player Pop |
| Avance de lecture | 128 Mo | 80 Mo | 56 Mo |
| Pause du direct | jusqu'à 4 Go | jusqu'à 1,2 Go | jusqu'à 1,8 Go |
| AV1 | si la puce le lit | ces versions passent en dernier | si la puce le lit |
| Effets | tous | tous | réduits |

Un Chromecast 4K prend la version Google TV, une SHIELD Pro la version SHIELD : l'appli s'adapte à leur mémoire.

## Sur le Galaxy Fold

<p align="center">
  <img src="docs/fold-ferme.webp" width="24%" alt="Accueil, écran fermé">
  <img src="docs/fold-ouvert.webp" width="48%" alt="Accueil, écran ouvert">
</p>

* Une appli faite pour le doigt : onglets sous le pouce écran fermé, menu sur le côté écran ouvert
* La vidéo en haut, les autres chaînes ou les épisodes dessous ; plein écran en tournant le téléphone
* Deux appuis pour avancer ou reculer de dix secondes, fenêtre flottante quand tu quittes l'appli
* Guide, replay, sport, rappels, minuterie, vitesse, langues et sous-titres
* Chromecast, avec le téléphone comme télécommande
* Téléchargements pour regarder hors ligne, et prochains épisodes préparés en Wi-Fi
* Pause et retour en arrière du direct ; l'enregistrement continue écran verrouillé ou dans une autre appli
* Mini-lecteur : la vidéo continue en bas de l'écran pendant qu'on parcourt l'appli
* Enregistrement programmé depuis le guide, son en fond, changement de chaîne en glissant
* Télécommande de Lucarne sur la télé
* Widgets, raccourcis, sauvegarde et transfert des préférences

L'appli s'installe aussi sur un autre téléphone Android récent (64 bits, Android 8 ou plus).

Le code est dans [`tele/`](tele). L'appli est en Kotlin, avec Compose pour TV et Media3.

## Sur Windows

<p align="center">
  <img src="docs/windows-accueil.webp" width="49%" alt="Accueil sur Windows">
  <img src="docs/windows-guide.webp" width="49%" alt="Guide sur Windows">
</p>

* Les mêmes écrans, faits pour la souris : survol, clic droit pour les choix, flèches sur les rangées
* Tout au clavier aussi : espace, flèches, F pour le plein écran, L pour la liste des chaînes. La liste complète est dans les options du lecteur
* La vidéo dans un coin pendant qu'on parcourt l'appli, ou dans une petite fenêtre toujours devant les autres
* Pause et retour en arrière du direct
* Enregistrement dans *Vidéos*, dossier *Lucarne*, même fenêtre fermée, et programmé depuis le guide. Après une coupure, les morceaux se recollent
* Langues, sous-titres (dont OpenSubtitles), vitesse, minuterie, génériques à passer
* Téléchargements, prochains épisodes préparés d'avance
* Favoris et reprises partagés avec l'iPhone, sur le même réseau
* Ouverture avec Windows, réduite près de l'horloge, pour les rappels et les enregistrements prévus

L'image est lue par [mpv](https://mpv.io), avec la carte graphique. Le code est dans [`windows/`](windows), en Kotlin avec Compose ; la logique est celle de l'appli Android. Pas de Chromecast ni de télécommande de la télé sur cette version, et Twitch s'ouvre dans sa propre fenêtre.

## Le menu de la télé

<p align="center">
  <img src="docs/menu-nuit.webp" width="49%" alt="Le menu, la nuit">
  <img src="docs/menu-pluie.webp" width="49%" alt="Le menu, un soir de pluie">
  <img src="docs/menu-aube.webp" width="49%" alt="Le menu, à l'aube">
  <img src="docs/menu-menage.webp" width="49%" alt="Le ménage">
</p>

Un écran d'accueil à mettre à la place de celui du boîtier, facultatif :

* Tes applis d'abord, dans l'ordre que tu veux ; les nouveautés de ton compte et tes chaînes Twitch en direct montent quand tu descends
* La lucarne change avec l'heure et la météo de ta ville : nuit, aube, jour, soir, pluie, neige
* Un volet pour l'essentiel : extinction programmée, écran de veille, réseau, réglages de la télé
* Ni pub, ni recommandations
* Un **ménage** qui coupe, sans rien supprimer, les pubs, mesures et applis inutiles qui ralentissent la télé, depuis le canapé, sans PC ni clé USB. Tout se remet d'un appui. L'accueil de Google, le Play Store, le son et les prises HDMI ne sont jamais proposés, et une coupure malheureuse se défait toute seule en une minute si la télé réagit mal. Si une mise à jour rallume des applis, le menu te le dit. La liste s'appuie sur les bases communautaires [cleanyourtv](https://github.com/gathin23/cleanyourtv) (MIT) et [Universal Android Debloater](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation) (GPL-3).

## D'un appareil à l'autre

### Avec l'iPhone

Sur la télé, le Fold, l'iPad ou le PC, choisis *Avec mon iPhone* (*Avec mon téléphone* sur la télé) : un QR code s'affiche. Dans Lucarne sur l'iPhone, *Réglages*, *Connecter un autre appareil*, lis le code et confirme. Le compte, les clés, les favoris et les reprises arrivent chiffrés par ton Wi-Fi. Si l'iPhone est relié à Google, l'autre appareil l'est aussi, et tout reste à jour ensuite.

### Avec Google

*Se connecter avec Google* garde tes comptes, tes clés, tes profils, tes favoris et tes reprises dans un fichier de ton propre Google Drive. Ce fichier est chiffré avec un **code Lucarne** de 12 caractères que l'appli te donne la première fois. Note-le : sans lui, personne ne peut ouvrir le fichier, toi compris. Le détail est dans [Confidentialité](CONFIDENTIALITE.md).

Trakt et Twitch demandent un code sur chaque appareil, et le code parental se choisit sur chacun.

### Reprises sur le même Wi-Fi

Commence un film sur la télé, finis-le dans le lit. Sans Google, une fois l'iPhone relié avec un code à quatre chiffres, les reprises, les favoris, « Ma liste » et les épisodes vus passent d'un appareil à l'autre quand Lucarne est ouvert sur les deux. Tout se fait sur ton Wi-Fi, sans serveur ni compte, et tes identifiants IPTV ne sont pas échangés.

Pour relier : sur la télé, *Réglages*, *Sauvegarde*, *Relier un iPhone*. Sur l'iPhone, *Réglages*, *Lucarne sur la télé*.

<details>
<summary>Plus de captures</summary>
<br>
<p align="center">
  <img src="docs/sport.webp" width="30%" alt="Calendrier sportif">
  <img src="docs/chromecast.webp" width="30%" alt="Télécommande Chromecast">
  <img src="docs/widgets.webp" width="30%" alt="Widgets">
</p>
<p align="center">
  <img src="docs/plein-ecran.webp" width="92%" alt="Plein écran avec la liste des chaînes">
</p>
<p align="center">
  <img src="docs/tele-films.webp" width="45%" alt="Films sur la télé">
  <img src="docs/tele-series.webp" width="45%" alt="Séries sur la télé">
</p>
</details>

Titres et chaînes inventés sur toutes les captures.

## Installation

### iPhone et iPad

iOS 18 ou iPadOS 18 minimum : iPad Pro de 2018 et suivants. L'appli n'est pas sur l'App Store, elle s'installe avec [AltStore](https://altstore.io) :

1. Télécharge [Lucarne.ipa](https://github.com/Feunneck/Lucarne-IPTV/raw/resultats/Lucarne.ipa).
2. Dans AltStore, va dans *My Apps*, touche *+* et ouvre le fichier.
3. Choisis *Keep App Extensions* si AltStore pose la question. Sans ça, pas de widgets.

Avec un compte Apple gratuit, la signature expire au bout de 7 jours et AltStore doit la renouveler.

### Android TV

Android 8 minimum, sur Google TV ou Android TV.

1. Sur la télé, installe *Downloader* et autorise-le à installer des applis inconnues.
2. Ouvre `github.com/Feunneck/Lucarne-IPTV/raw/apk/Lucarne-GoogleTV.apk` dedans, `Lucarne-SHIELD.apk` sur une SHIELD ou `Lucarne-FreeboxPop.apk` sur une Freebox Pop, puis *Installer*.

Ensuite, les mises à jour se font depuis *Réglages*, *Aide*. Si tu t'es trompé de version, la bonne y est proposée.

Sur la Freebox Pop, la version Google TV d'avant marche encore : la version Freebox Pop s'installe par-dessus et garde tes réglages.

Pour le menu, installe `Lucarne-Menu.apk` de la même façon, puis active *Menu Lucarne à l'accueil* dans les paramètres d'accessibilité de la télé. Google TV n'a pas d'autre moyen de changer d'accueil. Ce service est prévenu quand l'accueil de Google s'affiche, et c'est tout : il ne lit pas l'écran.

> [!CAUTION]
> Ne désactive jamais l'accueil de Google avec adb : le boîtier peut ne plus démarrer. Le menu passe devant, sans y toucher.

### Galaxy Fold

Ouvre `Lucarne-Fold.apk` sur le téléphone, puis autorise ton navigateur à installer des applis quand il le demande.

### Windows

Ouvre `Lucarne-Windows.exe` : il s'installe pour toi seul, sans droits d'administrateur. L'installateur n'est pas signé, Windows affiche donc « Windows a protégé votre ordinateur » : clique sur *Informations complémentaires*, puis *Exécuter quand même*. Les mises à jour se font ensuite depuis *Réglages*, *Aide*.

Pas d'abonnement sous la main ? Les applis ont un mode démo sur l'écran de connexion.

## Compiler

### iPhone

Lucarne s'appelait Aura jusqu'à la version 0.9. L'identifiant technique (`io.aura.lecteur`) n'a pas changé : la mise à jour s'installe par-dessus et garde tout.

Il faut un Mac avec Xcode et [XcodeGen](https://github.com/yonaskolb/XcodeGen).

```bash
git clone https://github.com/Feunneck/Lucarne-IPTV.git
cd Lucarne-IPTV
# décompresser MobileVLCKit.xcframework dans Vendor/ (lien dans .github/workflows/compiler.yml)
Decodeur/ffmpeg.sh
xcodegen generate
open Lucarne.xcodeproj
```

Sans Mac, fais un fork et active les Actions dessus : GitHub compile l'appli à chaque push et dépose l'IPA sur la branche `resultats`.

### Android TV

```bash
cd tele
./gradlew :app:assembleGoogletvDebug   # ou assembleShieldDebug, assembleFreeboxDebug, assembleMobileDebug
./gradlew :menu:assembleDebug
```

### Windows

Il faut un JDK 21. Sans `MPV`, l'appli s'ouvre mais ne lit pas les vidéos : la version à prendre est dans `.github/workflows/windows.yml`.

```bash
cd windows
MPV=/chemin/du/dossier/de/libmpv ./gradlew run
```

Les clés TMDB, football-data et API-Sports sont facultatives : `tmdbKey`, `footballDataKey` et `apiSportsKey` dans `~/.gradle/gradle.properties`, ou directement dans les réglages de l'appli.

## Où vont tes identifiants

Dans le trousseau de l'iPhone, chiffrés avec le Keystore d'Android sur la télé, ou avec la protection des données de Windows (DPAPI) sur un PC. L'appli les envoie à ton serveur, et c'est tout. Il n'y a pas de compte à créer, pas de pub et pas de statistiques.

Si tu choisis Google, ils vont aussi dans ton Google Drive, chiffrés avant de partir. Le projet n'a pas de serveur : personne ici ne voit ton adresse, ton fichier ni ton code. Lucarne n'a accès qu'au fichier qu'il crée, pas au reste de ton Drive. Tout est expliqué dans [Confidentialité](CONFIDENTIALITE.md).

Deux précautions :

* Installe Lucarne depuis cette page seulement. Une copie trouvée ailleurs pourrait avoir été modifiée.
* Ne valide jamais sur Google un code que quelqu'un t'envoie. Le seul bon code est celui affiché sur ton écran.

Le menu envoie à [Open-Meteo](https://open-meteo.com) la position de ta ville, à une dizaine de kilomètres près.

Twitch et Trakt ne sont contactés que si tu les relies. Tu te connectes sur leur site, ton mot de passe ne passe pas par l'appli. Lucarne lit la liste des chaînes que tu suis sur Twitch ; Trakt reçoit le numéro TMDB des titres vus et l'endroit où tu t'es arrêté. Les clés que tu crées restent chiffrées sur l'appareil.

Une fois par jour, l'appli demande à GitHub s'il existe une version plus récente. Ça se coupe dans les réglages.

Deux limites à connaître :

* Beaucoup de fournisseurs n'ont que du `http`. Dans ce cas, l'identifiant et le mot de passe passent en clair sur le réseau.
* AirPlay peut donner l'adresse du flux à la télé. Pour le Chromecast, la vidéo passe par l'iPhone, sauf si tu changes le réglage.

> [!WARNING]
> Si tu ouvres une issue, retire l'adresse de ton serveur et tes identifiants des captures et des journaux.

## Licence

Les applis Android, le menu (dossier [`tele/`](tele)) et la version Windows (dossier [`windows/`](windows)) sont sous licence [GPL 3](tele/LICENSE) : tu peux les reprendre et les modifier, à condition de publier ton code sous la même licence.

## Crédits

[mpv](https://mpv.io) (GPL 2 ou plus, dans la version Windows, [compilation de zhongfly](https://github.com/zhongfly/mpv-winbuild)), [VLCKit](https://code.videolan.org/videolan/VLCKit) (LGPL 2.1), [FFmpeg](https://ffmpeg.org) (LGPL 2.1, décodeurs de son seulement, construits par `Decodeur/ffmpeg.sh`), [Google Cast SDK](https://developers.google.com/cast), [TMDB](https://www.themoviedb.org), [OpenSubtitles](https://www.opensubtitles.com), TheIntroDB, [Open-Meteo](https://open-meteo.com) (CC BY 4.0).

Titres composés en [Young Serif](https://github.com/google/fonts/tree/main/ofl/youngserif), textes de la télé en [Inter](https://github.com/rsms/inter), toutes deux sous licence OFL 1.1.

Sur la télé : [Media3](https://github.com/androidx/media) et [Coil](https://github.com/coil-kt/coil) (Apache 2.0), décodeur FFmpeg de [Jellyfin](https://github.com/jellyfin/jellyfin-androidx-media) (GPL 3).

This product uses the TMDB API but is not endorsed or certified by TMDB.
