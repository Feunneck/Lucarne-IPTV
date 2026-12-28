<p align="center">
  <img src="docs/logo.png" width="128" alt="La fenêtre allumée d'une lucarne, un chat assis sur le rebord">
</p>

<h1 align="center">Lucarne-IPTV</h1>

<p align="center">Lecteur IPTV pour iPhone et Android TV, compatible Xtream Codes.</p>

<p align="center">
  <a href="https://github.com/Feunneck/Lucarne-IPTV/actions/workflows/compiler.yml"><img src="https://github.com/Feunneck/Lucarne-IPTV/actions/workflows/compiler.yml/badge.svg" alt="iPhone"></a>
  <a href="https://github.com/Feunneck/Lucarne-IPTV/actions/workflows/tele.yml"><img src="https://github.com/Feunneck/Lucarne-IPTV/actions/workflows/tele.yml/badge.svg" alt="Android TV"></a>
</p>

<p align="center">
  <a href="https://github.com/Feunneck/Lucarne-IPTV/raw/resultats/Lucarne.ipa">iPhone (IPA)</a> ·
  <a href="https://github.com/Feunneck/Lucarne-IPTV/raw/apk/Lucarne-TV.apk">Android TV (APK)</a> ·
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

## Sur l'iPhone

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
* Siri et Raccourcis : « Mets France 2 sur la télé avec Lucarne »
* Affiches, notes et tendances via TMDB (clé gratuite à ajouter dans les réglages)

## Sur la télé

* Accueil avec « Reprendre » et les nouveautés, films, séries, favoris et recherche, tout à la télécommande
* Guide en grille, replay, pause et enregistrement du direct
* Sous-titres OpenSubtitles et saut du générique
* Mêmes regroupements de qualités que sur l'iPhone
* Calendrier sportif et rappels
* Plusieurs comptes
* Reprises dans « Continuer à regarder » de Google TV

Le code est dans [`tele/`](tele). L'appli est en Kotlin, avec Compose pour TV et Media3.

## Entre les deux

Commence un film sur la télé, finis-le dans le lit. Une fois l'iPhone relié avec un code à quatre chiffres, les reprises, les favoris, « Ma liste » et les épisodes vus passent d'un appareil à l'autre quand Lucarne est ouvert sur les deux. Tout se fait sur ton Wi-Fi, sans serveur ni compte, et tes identifiants IPTV ne sont pas échangés.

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

### iPhone

iOS 18 minimum. L'appli n'est pas sur l'App Store, elle s'installe avec [AltStore](https://altstore.io) :

1. Télécharge [Lucarne.ipa](https://github.com/Feunneck/Lucarne-IPTV/raw/resultats/Lucarne.ipa).
2. Dans AltStore, va dans *My Apps*, touche *+* et ouvre le fichier.
3. Choisis *Keep App Extensions* si AltStore pose la question. Sans ça, pas de widgets.

Avec un compte Apple gratuit, la signature expire au bout de 7 jours et AltStore doit la renouveler.

### Android TV

Android 8 minimum, sur Google TV ou Android TV (Chromecast avec Google TV, SHIELD…).

1. Sur la télé, installe *Downloader* et autorise-le à installer des applis inconnues.
2. Ouvre `github.com/Feunneck/Lucarne-IPTV/raw/apk/Lucarne-TV.apk` dedans, puis *Installer*.

Ensuite, les mises à jour se font depuis *Réglages*, *Aide*.

Pas d'abonnement sous la main ? Les deux applis ont un mode démo sur l'écran de connexion.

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
./gradlew :app:assembleGoogletvDebug
```

Les clés TMDB, football-data et API-Sports sont facultatives : `tmdbKey`, `footballDataKey` et `apiSportsKey` dans `~/.gradle/gradle.properties`, ou directement dans les réglages de l'appli.

## Où vont tes identifiants

Dans le trousseau de l'iPhone, ou chiffrés avec le Keystore d'Android sur la télé. L'appli les envoie à ton serveur, et c'est tout. Il n'y a pas de compte à créer, pas de pub et pas de statistiques.

Une fois par jour, l'appli demande à GitHub s'il existe une version plus récente. Ça se coupe dans les réglages.

Deux limites à connaître :

* Beaucoup de fournisseurs n'ont que du `http`. Dans ce cas, l'identifiant et le mot de passe passent en clair sur le réseau.
* AirPlay peut donner l'adresse du flux à la télé. Pour le Chromecast, la vidéo passe par l'iPhone, sauf si tu changes le réglage.

> [!WARNING]
> Si tu ouvres une issue, retire l'adresse de ton serveur et tes identifiants des captures et des journaux.

## Licence

L'appli Android TV (dossier [`tele/`](tele)) est sous licence [GPL 3](tele/LICENSE) : tu peux la reprendre et la modifier, à condition de publier ton code sous la même licence.

## Crédits

[VLCKit](https://code.videolan.org/videolan/VLCKit) (LGPL 2.1), [FFmpeg](https://ffmpeg.org) (LGPL 2.1, décodeurs de son seulement, construits par `Decodeur/ffmpeg.sh`), [Google Cast SDK](https://developers.google.com/cast), [TMDB](https://www.themoviedb.org), [OpenSubtitles](https://www.opensubtitles.com), TheIntroDB.

Titres composés en [Young Serif](https://github.com/google/fonts/tree/main/ofl/youngserif), textes de la télé en [Inter](https://github.com/rsms/inter), toutes deux sous licence OFL 1.1.

Sur la télé : [Media3](https://github.com/androidx/media) et [Coil](https://github.com/coil-kt/coil) (Apache 2.0), décodeur FFmpeg de [Jellyfin](https://github.com/jellyfin/jellyfin-androidx-media) (GPL 3).

This product uses the TMDB API but is not endorsed or certified by TMDB.
