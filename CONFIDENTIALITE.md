# Confidentialité

Lucarne n'a ni serveur, ni compte maison, ni pub, ni statistiques. Les auteurs ne reçoivent aucune donnée.

## Sur l'appareil

Tes comptes IPTV et tes clés sont dans le trousseau de l'iPhone, chiffrés avec le Keystore sur Android et avec DPAPI sur Windows.

## Si tu te connectes avec Google

La connexion est facultative. Elle se fait sur la page de Google : ton mot de passe ne passe pas par Lucarne.

**Ce que Lucarne demande**

* Ton adresse, pour l'afficher dans les réglages de l'appli. Elle reste sur tes appareils.
* L'accès aux fichiers que Lucarne crée dans ton Drive (`drive.file`). Le reste de ton Drive lui est fermé.

**Ce que Lucarne garde**

Un seul fichier, *Lucarne - ne pas supprimer.json*, dans ton Drive : comptes IPTV, clés TMDB, OpenSubtitles, Twitch et Trakt, profils, favoris, reprises et réglages d'affichage.

**Comment il est protégé**

Le fichier est chiffré sur l'appareil avant d'être envoyé (AES-256-GCM). La clé vient de ton code Lucarne, 12 caractères tirés au hasard, par PBKDF2-SHA256 avec 300 000 tours. Google reçoit un fichier illisible. Le code n'est envoyé à personne ; il passe d'un appareil à l'autre par le QR code, ou parce que tu le tapes. Si tu le perds et qu'aucun appareil connecté ne l'affiche, le fichier ne peut plus être ouvert.

**Ce que les auteurs voient**

Google montre au projet un nombre de connexions, comme à toute appli. Ni ton adresse, ni ton fichier, ni ce que tu regardes.

**Arrêter**

* *Réglages*, *Compte Google* : se déconnecter, et effacer le fichier si tu veux.
* Ou depuis [ton compte Google](https://myaccount.google.com/connections), en retirant Lucarne. Le fichier se supprime comme n'importe quel autre dans Drive.

L'usage des données reçues des API Google respecte les [règles d'utilisation des données des services d'API Google](https://developers.google.com/terms/api-services-user-data-policy), dont les exigences d'usage limité.

## Copie par QR code

Les deux appareils se parlent sur ton Wi-Fi, sans passer par internet. Le QR code contient une clé à usage unique : sans l'avoir lu, on ne peut ni lire ce qui passe, ni envoyer quoi que ce soit. Montre-le seulement à ton propre téléphone.

## Les autres services

Ton serveur IPTV reçoit tes identifiants, comme avec tout lecteur. TMDB, OpenSubtitles, Twitch, Trakt, les calendriers sportifs et Open-Meteo ne sont contactés que pour la fonction qui s'en sert. GitHub est interrogé une fois par jour pour les mises à jour ; ça se coupe dans les réglages.

## Une question

Ouvre une [issue](https://github.com/Feunneck/Lucarne-IPTV/issues), sans y mettre d'identifiants.
