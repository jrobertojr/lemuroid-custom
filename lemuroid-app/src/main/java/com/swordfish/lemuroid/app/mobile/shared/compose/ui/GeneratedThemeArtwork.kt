package com.swordfish.lemuroid.app.mobile.shared.compose.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.paint
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import coil.size.Precision
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.shared.covers.CoverUtils

/** Stable keys stay independent from the original, generated artwork bundled with each theme. */
@DrawableRes
fun FrontendTheme.artworkResource(): Int =
    when (this) {
        FrontendTheme.DEFAULT -> R.drawable.theme_art_essential
        FrontendTheme.LOCADORA -> R.drawable.theme_art_locadora
        FrontendTheme.NETFLIX -> R.drawable.theme_art_cinema
        FrontendTheme.CONSOLE -> R.drawable.theme_art_console
        FrontendTheme.TV -> R.drawable.theme_art_crt
        FrontendTheme.RETRO_80_90 -> R.drawable.theme_art_synthwave
        FrontendTheme.ROCKSTAR -> R.drawable.hard_rock_backstage
        FrontendTheme.THRASH_METAL -> R.drawable.theme_art_thrash
        FrontendTheme.THREE_D -> R.drawable.theme_art_showcase
        FrontendTheme.ZYPER_LIGHT -> R.drawable.theme_art_zyper_light
        FrontendTheme.ZYPER_DARK -> R.drawable.theme_art_zyper_dark
    }

/** Static, decoded asynchronously via Coil at a bounded resolution; no per-frame bitmap work. */
@Composable
fun Modifier.themeArtwork(theme: FrontendTheme): Modifier {
    val context = LocalContext.current
    val resId = theme.artworkResource()
    val request =
        remember(context, resId) {
            val (maxW, maxH) = CoverUtils.backdropMaxDimensionsPx(context)
            ImageRequest.Builder(context)
                .data(resId)
                .size(maxW, maxH)
                .precision(Precision.INEXACT)
                .allowRgb565(true)
                .allowHardware(true)
                .crossfade(false)
                .build()
        }
    val painter = rememberAsyncImagePainter(model = request, contentScale = ContentScale.Crop)
    val baseBg = if (theme.isLightTheme) Color(0xFFF5F3EE) else Color(0xFF08090E)
    val artAlpha = if (theme.isLightTheme) 0.92f else 0.78f
    return clipToBounds().background(baseBg).paint(
        painter = painter,
        sizeToIntrinsics = false,
        contentScale = ContentScale.Crop,
        alpha = artAlpha,
    )
}

@Composable
fun GeneratedThemeBackdrop(
    theme: FrontendTheme,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resId = theme.artworkResource()
    val request =
        remember(context, resId) {
            val (maxW, maxH) = CoverUtils.backdropMaxDimensionsPx(context)
            ImageRequest.Builder(context)
                .data(resId)
                .size(maxW, maxH)
                .precision(Precision.INEXACT)
                .allowRgb565(true)
                .allowHardware(true)
                .crossfade(false)
                .build()
        }
    val baseBg = if (theme.isLightTheme) Color(0xFFF5F3EE) else Color(0xFF08090E)
    val artAlpha = if (theme.isLightTheme) 0.92f else 0.78f
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        alpha = artAlpha,
        modifier = modifier.clipToBounds().background(baseBg),
    )
}
