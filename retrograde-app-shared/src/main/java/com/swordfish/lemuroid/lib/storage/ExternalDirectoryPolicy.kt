package com.swordfish.lemuroid.lib.storage

import java.io.File
import java.io.IOException

internal fun requireExternalAppDirectory(root: File?, child: String): File {
    if (root == null) throw IOException("Armazenamento externo do aplicativo indisponível ($child)")
    val directory = File(root, child)
    if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
        throw IOException("Não foi possível acessar o diretório $child")
    }
    return directory
}
