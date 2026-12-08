package com.swordfish.lemuroid.app.tv.shared

import android.content.Context
import com.swordfish.lemuroid.app.shared.metadata.GamePresentationRepository
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.db.entity.Game
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Provides artwork URLs and descriptions through the same metadata repository as other frontends.
 */
object TVGameMetadataHelper {
    private const val NAMED_BOXARTS = "/Named_Boxarts/"
    private const val NAMED_SNAPS = "/Named_Snaps/"
    private const val NAMED_TITLES = "/Named_Titles/"
    private val TAG_REGEX = Regex("""\(([^)]+)\)|\[([^\]]+)]""")

    /** Returns the Libretro screenshot URL derived from [Game.coverFrontUrl], or `null` if unavailable. */
    fun screenshotUrlFor(game: Game): String? =
        replaceBoxartPath(game.coverFrontUrl, NAMED_SNAPS)

    /** Returns the Libretro title-screen URL derived from [Game.coverFrontUrl], or `null` if unavailable. */
    fun titleScreenUrlFor(game: Game): String? =
        replaceBoxartPath(game.coverFrontUrl, NAMED_TITLES)

    /**
     * Builds a deduplicated list of available image URLs in priority order for the TV screenshot
     * slideshow: gameplay snapshot, title screen, and finally the game's display cover fallback.
     */
    fun screenshotGalleryUrlsFor(game: Game): List<String> =
        buildList {
            screenshotUrlFor(game)?.takeIf { it.isNotBlank() }?.let(::add)
            titleScreenUrlFor(game)?.takeIf { it.isNotBlank() }?.let(::add)
            game.displayCoverUrl()?.takeIf { it.isNotBlank() }?.let(::add)
        }.distinct()

    data class GamePresentation(
        val description: String,
        val galleryUrls: List<String>,
    )

    /**
     * Fetches both the formatted description and gallery URLs from a single repository metadata
     * lookup so browsing screens never duplicate seed/enrichment/policy hashing work.
     */
    suspend fun fetchPresentation(
        context: Context,
        game: Game,
    ): GamePresentation {
        val baseHeader = buildBaseHeader(context, game)
        val metadata = GamePresentationRepository.metadata(context, game.systemId, game.title, game.fileName, docUri = game.fileUri)
        currentCoroutineContext().ensureActive()
        val description = formatDescription(baseHeader, metadata.optString("synopsis", ""), game)
        val gallery = GamePresentationRepository.galleryFromMetadata(metadata)
        return GamePresentation(description = description, galleryUrls = gallery)
    }

    /**
     * Combines the existing system/developer/region header with the shared repository's synopsis.
     * Cache ownership belongs to that repository; database row IDs are not metadata identities.
     */
    suspend fun fetchGameDescription(
        context: Context,
        game: Game,
    ): String = fetchPresentation(context, game).description

    internal fun formatDescription(
        baseHeader: String,
        rawSynopsis: String,
        game: Game,
    ): String {
        val extract = rawSynopsis.trim().takeIf { it.isNotEmpty() }
        return when {
            extract != null && baseHeader.isNotEmpty() -> "$baseHeader\n$extract"
            extract != null -> extract
            baseHeader.isNotEmpty() -> baseHeader
            else -> game.displayName()
        }
    }

    private fun replaceBoxartPath(
        url: String?,
        replacement: String,
    ): String? {
        if (url == null || !url.contains(NAMED_BOXARTS)) return null
        return url.replace(NAMED_BOXARTS, replacement)
    }

    private fun buildBaseHeader(
        context: Context,
        game: Game,
    ): String {
        val parts = mutableListOf<String>()

        val system =
            try {
                GameSystem.findById(game.systemId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

        system?.let {
            val systemLabel =
                context.getString(it.titleResId)
                    .ifBlank { context.getString(it.shortTitleResId) }
                    .trim()
            if (systemLabel.isNotEmpty()) {
                parts.add(systemLabel)
            }
        }

        game.developer?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add(it) }

        val tags = extractTitleTags(game.title).take(3)
        if (tags.isNotEmpty()) {
            parts.add(tags.joinToString(", "))
        }

        return parts.joinToString(" • ")
    }

    private fun extractTitleTags(title: String): List<String> =
        TAG_REGEX.findAll(title)
            .mapNotNull { match ->
                (match.groupValues[1].ifEmpty { match.groupValues[2] })
                    .trim()
                    .takeIf { it.isNotEmpty() }
            }
            .distinct()
            .toList()

}
