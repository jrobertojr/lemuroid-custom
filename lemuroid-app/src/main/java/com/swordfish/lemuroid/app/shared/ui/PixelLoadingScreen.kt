package com.swordfish.lemuroid.app.shared.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swordfish.lemuroid.R

/** Shown only while actual work is pending; there is no artificial minimum duration. */
@Composable
fun PixelLoadingScreen(
    message: String,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize().background(Color(0xFF0A1022))) {
        Image(
            bitmap = ImageBitmap.imageResource(R.drawable.loading_16bit),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.None,
            modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
        val compact = maxHeight < 260.dp
        Column(
            modifier = Modifier.align(Alignment.Center).padding(24.dp).widthIn(max = 360.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 20.dp),
        ) {
            Image(
                bitmap = ImageBitmap.imageResource(R.drawable.brand_portal),
                contentDescription = null,
                filterQuality = FilterQuality.None,
                modifier = Modifier.size(if (compact) 56.dp else 96.dp),
            )
            Text(
                message,
                color = Color.White,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 14.sp else 18.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            LinearProgressIndicator(
                color = Color(0xFFFFD46A),
                trackColor = Color(0xFF293653),
                modifier = Modifier.fillMaxWidth().height(6.dp),
            )
        }
    }
}
