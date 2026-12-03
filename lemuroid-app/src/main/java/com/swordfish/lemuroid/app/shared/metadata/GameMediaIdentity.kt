package com.swordfish.lemuroid.app.shared.metadata

import java.text.Normalizer
import java.util.Locale

/** Matching identity for presentation only; never used to identify saves or ROM authenticity. */
object GameMediaIdentity {
    private val extension = Regex("\\.(?:zip|7z|rar|chd|iso|cso|pbp|cue|bin|rom|nes|sfc|smc|gb|gbc|gba|nds|3ds|z64|n64|v64|md|gen|sms|gg|pce|a26|a78|lnx|ngp|ngc|ws|wsc|dosz|png|jpg|webp)$", RegexOption.IGNORE_CASE)
    private val tags = Regex("\\([^)]*\\)|\\[[^]]*]")
    private val disc = Regex("\\s*[-_ ]*(?:disc|disk|cd)\\s*\\d+(?:\\s+of\\s+\\d+)?$", RegexOption.IGNORE_CASE)
    private val version = Regex("\\s+v\\d+(?:\\.\\d+)*$", RegexOption.IGNORE_CASE)
    private val spaces = Regex("\\s+")
    // Single letters are also names (Mega Man X, V, I); never equate them with numbers.
    private val roman = mapOf("ii" to "2", "iii" to "3", "iv" to "4", "vi" to "6", "vii" to "7", "viii" to "8", "ix" to "9")
    private val articleQualifier = Regex("\\s*\\((?:\\d{4}\\s+)?(?:video game|computer game|arcade game|jogo eletr[oô]nico|jogo de videogame|jogo de v[ií]deo)(?:\\s+de\\s+\\d{4})?\\)\\s*$", RegexOption.IGNORE_CASE)

    fun canonicalSystem(systemId: String): String = when (val id = systemId.trim().lowercase(Locale.ROOT)) {
        "md", "genesis", "megadrive" -> "megadrive"
        "sms", "mastersystem" -> "mastersystem"
        "scd", "segacd" -> "segacd"
        "ps1", "psx" -> "psx"
        else -> id
    }

    fun cleanTitle(raw: String): String {
        // A slash can be part of a compilation title. Only infer a filesystem path for
        // an explicit recognized filename, never for a plain encyclopedia/search title.
        var title = if (extension.containsMatchIn(raw)) {
            raw.substringAfterLast('/').substringAfterLast('\\').replace(extension, "")
        } else raw
        title = title.replace(tags, " ").replace('_', ' ').replace(spaces, " ").trim()
        // Version and disc can occur in either order; only explicit suffixes are removed.
        repeat(2) { title = title.replace(version, "").replace(disc, "").trim(' ', '-') }
        return title
    }

    fun titleKey(raw: String): String = words(cleanTitle(raw)).joinToString(" ")

    /** Exact ordered title after a narrowly allowed article qualifier, preserving sequel numbers. */
    fun matchesTitle(expected: String, article: String): Boolean {
        // Never strip arbitrary parentheticals from encyclopedia titles (series, film, list...).
        val candidate = article.replace(articleQualifier, "").trim()
        if (candidate.contains('(') || candidate.contains('[')) return false
        val query = words(cleanTitle(expected))
        val result = words(candidate)
        return query.isNotEmpty() && query == result
    }

    private fun words(raw: String): List<String> {
        var title = Normalizer.normalize(raw, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT).trim()
        title = title.replace(Regex(",\\s*(the|an|a)$"), "")
            .replace(Regex("^(the|an|a)\\s+"), "")
        return title.split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotBlank() }.map { roman[it] ?: it }
    }
}
