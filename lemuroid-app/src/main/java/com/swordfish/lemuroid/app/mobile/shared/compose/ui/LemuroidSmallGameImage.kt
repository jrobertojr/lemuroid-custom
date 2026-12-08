package com.swordfish.lemuroid.app.mobile.shared.compose.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import com.swordfish.lemuroid.app.shared.covers.CoverFallbackInterceptor
import com.swordfish.lemuroid.app.shared.covers.CoverUtils
import com.swordfish.lemuroid.lib.library.db.entity.Game

@Composable
fun LemuroidSmallGameImage(
    modifier: Modifier = Modifier,
    game: Game,
) {
    val fallbackDrawable =
        remember(game.id, game.title, game.systemId) {
            CoverUtils.getFallbackDrawable(game)
        }

    val fallbackPainter = rememberDrawablePainter(fallbackDrawable)
    val coverUrl = game.displayCoverUrl()

    val context = LocalContext.current
    val maxPx = remember(context) { CoverUtils.smallCoverMaxDimensionPx(context) }
    val imageRequest =
        remember(context, coverUrl, game.systemId, game.fileName, maxPx) {
            ImageRequest.Builder(context)
                .data(coverUrl)
                .size(maxPx, maxPx)
                .precision(Precision.INEXACT)
                .allowRgb565(true)
                .setHeader(CoverFallbackInterceptor.HEADER_GAME_SYSTEM, game.systemId)
                .setHeader(CoverFallbackInterceptor.HEADER_GAME_FILENAME, Uri.encode(game.fileName))
                .setHeader(CoverFallbackInterceptor.HEADER_MEDIA_SCOPE, CoverFallbackInterceptor.SCOPE_GRID)
                .build()
        }

    AsyncImage(
        model = imageRequest,
        contentDescription = game.displayName(),
        modifier =
            modifier
                .fillMaxWidth()
                .aspectRatio(1.0f)
                .background(MaterialTheme.colorScheme.surfaceColorAtElevation(2.dp)),
        fallback = fallbackPainter,
        error = fallbackPainter,
        contentScale = ContentScale.Crop,
    )
}
