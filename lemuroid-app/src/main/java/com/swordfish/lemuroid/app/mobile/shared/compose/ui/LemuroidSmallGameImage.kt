package com.swordfish.lemuroid.app.mobile.shared.compose.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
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

    val baseUrl = game.displayCoverUrl()
    val candidates =
        remember(baseUrl) {
            if (baseUrl != null && baseUrl.contains("/Named_Boxarts/")) {
                listOf(
                    baseUrl,
                    baseUrl.replace("/Named_Boxarts/", "/Named_Titles/"),
                    baseUrl.replace("/Named_Boxarts/", "/Named_Snaps/"),
                )
            } else {
                listOfNotNull(baseUrl)
            }
        }
    var attemptIndex by remember(baseUrl) { mutableIntStateOf(0) }
    val currentUrl = candidates.getOrNull(attemptIndex)

    val context = LocalContext.current
    val imageRequest =
        remember(context, currentUrl, game.fileName) {
            ImageRequest.Builder(context)
                .data(currentUrl)
                .setHeader(CoverFallbackInterceptor.HEADER_GAME_SYSTEM, game.systemId)
            .setHeader(CoverFallbackInterceptor.HEADER_GAME_FILENAME, Uri.encode(game.fileName))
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
        onError = {
            if (attemptIndex < candidates.lastIndex) {
                attemptIndex++
            }
        },
        contentScale = ContentScale.Crop,
    )
}
