package io.lucarne.tv.data

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Prend la place du fichier visé, même s'il existe : Windows refuse un simple renommage dans ce cas. */
internal fun File.remplacer(vers: File): Boolean = renameTo(vers) || runCatching { Files.move(toPath(), vers.toPath(), StandardCopyOption.REPLACE_EXISTING) }.isSuccess
