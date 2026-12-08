package com.swordfish.lemuroid.app.mobile.shared.compose.ui

import android.net.Uri
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import com.swordfish.lemuroid.app.shared.covers.CoverFallbackInterceptor
import com.swordfish.lemuroid.app.shared.covers.CoverUtils
import com.swordfish.lemuroid.lib.library.db.entity.Game

@Composable
fun LemuroidGameImage(
    modifier: Modifier = Modifier,
    game: Game,
    contentScale: ContentScale = ContentScale.Crop,
    preserveAspect: Boolean = false,
    isHero: Boolean = false,
    maxSizePx: Int? = null,
) {
    val fallbackDrawable =
        remember(game.id, game.title, game.systemId) {
            CoverUtils.getFallbackDrawable(game)
        }

    val fallbackPainter = rememberDrawablePainter(drawable = fallbackDrawable)
    val coverUrl = game.displayCoverUrl()

    val imageModifier =
        if (preserveAspect) {
            modifier.fillMaxSize()
        } else {
            modifier
                .fillMaxWidth()
                .aspectRatio(1.0f)
        }

    val context = LocalContext.current
    val resolvedMaxPx =
        remember(context, isHero, maxSizePx) {
            maxSizePx ?: if (isHero) CoverUtils.heroMediaMaxDimensionPx(context) else CoverUtils.coverCardMaxDimensionPx(context)
        }
    val scope = if (isHero) CoverFallbackInterceptor.SCOPE_HERO else CoverFallbackInterceptor.SCOPE_GRID
    // CoverFallbackInterceptor already resolves exact mirror, index, title/snap, and optional enrichment once.
    val imageRequest =
        remember(context, coverUrl, game.systemId, game.fileName, resolvedMaxPx, scope) {
            ImageRequest.Builder(context)
                .data(coverUrl)
                .size(resolvedMaxPx, resolvedMaxPx)
                .precision(Precision.INEXACT)
                .allowRgb565(true)
                .setHeader(CoverFallbackInterceptor.HEADER_GAME_SYSTEM, game.systemId)
                .setHeader(CoverFallbackInterceptor.HEADER_GAME_FILENAME, Uri.encode(game.fileName))
                .setHeader(CoverFallbackInterceptor.HEADER_MEDIA_SCOPE, scope)
                .build()
        }

    AsyncImage(
        model = imageRequest,
        contentDescription = game.displayName(),
        modifier = imageModifier,
        fallback = fallbackPainter,
        error = fallbackPainter,
        contentScale = contentScale,
    )
}
