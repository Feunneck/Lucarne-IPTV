#ifndef LUCARNE_SON_H
#define LUCARNE_SON_H
#include <stdint.h>

/// Décode le son d'un film (Dolby, DTS, MP3, FLAC…) en stéréo 48 kHz. Repose sur FFmpeg (LGPL 2.1).
typedef struct LucarneSon LucarneSon;

/// `codec` est le nom Matroska, par exemple « A_EAC3 ». Rend NULL si ce son n'est pas connu.
LucarneSon *lucarne_son_ouvrir(const char *codec, int frequence, int canaux, const uint8_t *prive, int taille);
/// Décode un paquet ; `*sortie` pointe des échantillons gauche et droite alternés, valables jusqu'au prochain appel.
/// Rend leur nombre par canal, 0 si le paquet n'a encore rien donné, -1 s'il est illisible.
int lucarne_son_decoder(LucarneSon *s, const uint8_t *paquet, int taille, const float **sortie);
void lucarne_son_fermer(LucarneSon *s);
int lucarne_son_connu(const char *codec);

/// Encode `images` × 1024 échantillons stéréo 48 kHz en AAC. Écrit les octets à la suite dans `sortie` et la taille de chaque image dans `tailles`.
/// L'image n rend le son des échantillons (n - 1) × 1024 à n × 1024. Rend le nombre d'images écrites, ou -1.
int lucarne_aac_encoder(const float *sons, int images, uint8_t *sortie, int place, int *tailles);
#endif
