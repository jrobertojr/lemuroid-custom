package com.swordfish.lemuroid.app.shared.hub

import java.io.IOException

/** Downloads start at byte zero: a range body or login page is never a complete ROM. */
internal fun requireCompleteDownloadResponse(statusCode: Int, contentRange: String?, contentType: String?) {
    if (statusCode !in 200..299) throw IOException("Erro HTTP $statusCode ao baixar ROM.")
    if (statusCode == 206 || !contentRange.isNullOrBlank()) {
        throw IOException("O servidor enviou apenas parte do arquivo. Tente outra fonte ou baixe novamente.")
    }
    val mediaType = contentType?.substringBefore(';')?.trim()
    if (mediaType.equals("text/html", ignoreCase = true) || mediaType.equals("application/xhtml+xml", ignoreCase = true)) {
        throw IOException("O servidor retornou uma página de acesso em vez do jogo. Verifique se a fonte exige login.")
    }
}

/** A provider receives one filename, never a path or an embedded control character. */
internal fun requireDownloadFilename(filename: String) {
    if (filename.isBlank() || filename == "." || filename == ".." || filename.any { it == '/' || it == '\\' || it < ' ' || it == '\u007f' }) {
        throw IOException("Nome de arquivo inválido para o download.")
    }
}
