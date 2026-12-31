package io.lucarne.tv.data

/**
 * Nombre décimal d'un champ du fournisseur. `toDoubleOrNull` de Kotlin passe chaque texte dans une grosse expression régulière :
 * avec cinq champs par titre et des dizaines de milliers de titres, c'était l'une des lenteurs de l'ouverture sur un petit boîtier.
 */
internal fun String.nombre(): Double? {
    if (isEmpty() || length > 15) return toDoubleOrNull()
    var i = if (this[0] == '-') 1 else 0
    if (i == length) return null
    var n = 0L; var div = 1L; var dot = false; var digits = 0
    while (i < length) {
        val c = this[i]
        if (c in '0'..'9') { n = n * 10 + (c - '0'); digits++; if (dot) div *= 10 } else if (c == '.' && !dot) dot = true else return toDoubleOrNull()
        i++
    }
    if (digits == 0) return toDoubleOrNull()
    return (if (this[0] == '-') -n.toDouble() else n.toDouble()) / div
}
