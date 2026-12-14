package com.swordfish.lemuroid.app.tv.main

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.FrontendTheme
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.GameDescriptionText
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.LemuroidGameImage
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.LocalFrontendMotion
import com.swordfish.lemuroid.app.shared.covers.CoverUtils
import com.swordfish.lemuroid.app.shared.games.GroupedGameEntry
import com.swordfish.lemuroid.app.shared.hub.HubConfigManager
import com.swordfish.lemuroid.app.shared.hub.HubThemeVisuals
import com.swordfish.lemuroid.lib.library.db.entity.Game

const val ZYPER_OS_GRID_COLUMNS = 3

private val GroupedGameEntry.zyperGame: Game
    get() =
        when (this) {
            is GroupedGameEntry.Single -> game
            is GroupedGameEntry.MultiDisc -> representative
        }

private val GroupedGameEntry.zyperVersionCount: Int
    get() =
        when (this) {
            is GroupedGameEntry.Single -> 1
            is GroupedGameEntry.MultiDisc -> discs.size
        }

/**
 * Dedicated Zyper OS (R36S) Play Layout supporting both [FrontendTheme.ZYPER_LIGHT]
 * (warm alabaster + pure white cards + #5B9908 lime) and [FrontendTheme.ZYPER_DARK]
 * (obsidian + charcoal cards + #A3E635 electric lime).
 *
 * All D-Pad / gamepad key handling is owned by the root [TVThemedFrontend] container;
 * cards and panels keep `canFocus = false` so selection state never disappears.
 */
@Composable
fun ZyperOSTVLayout(
    theme: FrontendTheme,
    games: List<GroupedGameEntry>,
    selectedIndex: Int,
    systemTitle: String,
    screenshots: List<String>,
    screenshotIndex: Int,
    description: String?,
    onSelectIndex: (Int) -> Unit,
    onConfirmGame: (GroupedGameEntry) -> Unit,
    onConfigureGame: ((Game) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val visuals = remember(theme) { HubConfigManager.visualsFor(theme) }
    val motion = LocalFrontendMotion.current
    val safeIndex = if (games.isEmpty()) 0 else selectedIndex.coerceIn(0, games.lastIndex)
    val selectedEntry = games.getOrNull(safeIndex)
    val gridState = rememberLazyGridState()

    LaunchedEffect(safeIndex, games.size) {
        if (games.isNotEmpty() && safeIndex in games.indices) {
            if (motion.animatedScroll) {
                gridState.animateScrollToItem(safeIndex)
            } else {
                gridState.scrollToItem(safeIndex)
            }
        }
    }

    val backdropBrush =
        remember(visuals.isLight) {
            if (visuals.isLight) {
                Brush.verticalGradient(
                    listOf(Color(0xFFF8F6F1), Color(0xFFF5F3EE), Color(0xFFEBE7DE)),
                )
            } else {
                Brush.verticalGradient(
                    listOf(Color(0xFF0C0E14), Color(0xFF090A0D), Color(0xFF06070A)),
                )
            }
        }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(backdropBrush),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 22.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // LEFT PANE (~60%): Clean 3-column ZyperOS rounded box-art grid
            Column(
                modifier =
                    Modifier
                        .weight(0.60f)
                        .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // ZyperOS collection header strip
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .width(4.dp)
                                    .height(18.dp)
                                    .clip(CircleShape)
                                    .background(visuals.accent),
                        )
                        Text(
                            text = systemTitle,
                            color = visuals.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (visuals.isLight) Color(0xFFEBE7DE) else Color(0xFF171B24),
                        border =
                            BorderStroke(
                                1.dp,
                                if (visuals.isLight) Color(0x1A18181B) else Color.White.copy(alpha = 0.08f),
                            ),
                    ) {
                        Text(
                            text = "${if (games.isEmpty()) 0 else safeIndex + 1} / ${games.size}",
                            color = visuals.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                LazyVerticalGrid(
                    columns = GridCells.Fixed(ZYPER_OS_GRID_COLUMNS),
                    state = gridState,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .focusProperties { canFocus = false },
                    contentPadding = PaddingValues(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(
                        items = games,
                        key = { index, item -> "${item.zyperGame.id}_$index" },
                    ) { index, entry ->
                        ZyperOSGridCard(
                            entry = entry,
                            visuals = visuals,
                            isSelected = index == safeIndex,
                            onClick = {
                                if (index == safeIndex) {
                                    onConfirmGame(entry)
                                } else {
                                    onSelectIndex(index)
                                }
                            },
                        )
                    }
                }
            }

            // RIGHT PANE (~40%): ZyperOS Spotlight panel
            ZyperOSSpotlightPanel(
                entry = selectedEntry,
                visuals = visuals,
                systemTitle = systemTitle,
                screenshots = screenshots,
                screenshotIndex = screenshotIndex,
                description = description,
                onConfirmGame = { selectedEntry?.let(onConfirmGame) },
                onConfigureGame =
                    if (onConfigureGame != null && selectedEntry is GroupedGameEntry.Single) {
                        { onConfigureGame(selectedEntry.game) }
                    } else {
                        null
                    },
                modifier =
                    Modifier
                        .weight(0.40f)
                        .fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun ZyperOSGridCard(
    entry: GroupedGameEntry,
    visuals: HubThemeVisuals,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val motion = LocalFrontendMotion.current
    val game = entry.zyperGame
    val versionCount = entry.zyperVersionCount
    val cardShape = RoundedCornerShape(18.dp)
    val cardBg = if (visuals.isLight) Color(0xFFFFFFFF) else Color(0xFF141820)
    val artWellBg = if (visuals.isLight) Color(0xFFF5F3EE) else Color(0xFF0C0F16)
    val unfocusedBorder = if (visuals.isLight) Color(0x1C18181B) else Color.White.copy(alpha = 0.09f)

    val scale by animateFloatAsState(
        targetValue = if (isSelected) 1.035f else 1f,
        animationSpec = tween(motion.focusMillis),
        label = "zyper_card_scale",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) visuals.accent else unfocusedBorder,
        animationSpec = tween(motion.focusMillis),
        label = "zyper_card_border",
    )

    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .shadow(
                    elevation = if (isSelected) 12.dp else if (visuals.isLight) 3.dp else 1.dp,
                    shape = cardShape,
                    ambientColor = if (isSelected) visuals.accent else Color.Black,
                    spotColor = if (isSelected) visuals.accent else Color.Black,
                )
                .focusProperties { canFocus = false }
                .clickable(onClick = onClick),
        shape = cardShape,
        color = cardBg,
        border = BorderStroke(if (isSelected) 2.5.dp else 1.dp, borderColor),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Crisp cover art container
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.18f)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(artWellBg),
                contentAlignment = Alignment.Center,
            ) {
                LemuroidGameImage(
                    game = game,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(3.dp),
                )

                // Multi-disc badge (top-left)
                if (versionCount > 1) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = visuals.accent,
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                    ) {
                        Text(
                            text = "${versionCount}x",
                            color = visuals.accentContrast,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }

                // Favorite star badge (top-right)
                if (game.isFavorite) {
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(
                                    if (visuals.isLight) {
                                        Color(0xE6FFFFFF)
                                    } else {
                                        Color(0xCC090A0D)
                                    },
                                )
                                .border(1.dp, visuals.accent.copy(alpha = 0.65f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = visuals.accent,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }

            // Title row
            Text(
                text = game.displayName(),
                color = if (isSelected) visuals.accent else visuals.textPrimary,
                fontSize = 11.5.sp,
                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            )

            // Signature ZyperOS lime lift bar at the bottom of the focused card
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .background(if (isSelected) visuals.accent else Color.Transparent),
            )
        }
    }
}

@Composable
private fun ZyperOSSpotlightPanel(
    entry: GroupedGameEntry?,
    visuals: HubThemeVisuals,
    systemTitle: String,
    screenshots: List<String>,
    screenshotIndex: Int,
    description: String?,
    onConfirmGame: () -> Unit,
    onConfigureGame: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val motion = LocalFrontendMotion.current
    val context = LocalContext.current
    val game = entry?.zyperGame
    val versionCount = entry?.zyperVersionCount ?: 1
    val panelShape = RoundedCornerShape(20.dp)
    val panelBg = if (visuals.isLight) Color(0xFFFFFFFF) else Color(0xFF141820)
    val panelBorder = if (visuals.isLight) Color(0x1E18181B) else Color.White.copy(alpha = 0.10f)
    val mediaWellBg = if (visuals.isLight) Color(0xFFF1EEE8) else Color(0xFF0A0C12)

    Surface(
        modifier =
            modifier
                .shadow(
                    elevation = if (visuals.isLight) 6.dp else 10.dp,
                    shape = panelShape,
                    ambientColor = Color.Black.copy(alpha = 0.18f),
                    spotColor = Color.Black.copy(alpha = 0.18f),
                )
                .focusProperties { canFocus = false },
        shape = panelShape,
        color = panelBg,
        border = BorderStroke(1.dp, panelBorder),
    ) {
        if (game == null) {
            Box(Modifier.fillMaxSize())
            return@Surface
        }

        val activeUrl = screenshots.getOrNull(screenshotIndex % screenshots.size.coerceAtLeast(1))
        var mediaFailed by remember(activeUrl) { mutableStateOf(false) }
        val fallbackDesc =
            remember(game.id, systemTitle, game.developer) {
                buildString {
                    append(systemTitle)
                    game.developer?.takeIf { it.isNotBlank() }?.let {
                        append(" • ")
                        append(it)
                    }
                }
            }

        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Crisp Box-Art / Screenshot Preview Stage
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(mediaWellBg)
                        .border(1.dp, visuals.accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (activeUrl != null && !mediaFailed) {
                    val renderShot: @Composable (String) -> Unit = { url ->
                        val imageRequest =
                            remember(context, url, game.systemId, game.fileName) {
                                CoverUtils.buildHeroMediaRequest(context, url, game)
                            }
                        AsyncImage(
                            model = imageRequest,
                            onError = { mediaFailed = true },
                            contentDescription = game.displayName(),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().padding(8.dp),
                        )
                    }
                    if (motion.mediaMillis > 0) {
                        Crossfade(
                            targetState = activeUrl,
                            animationSpec = tween(motion.mediaMillis),
                            label = "zyper_spotlight_media",
                            modifier = Modifier.fillMaxSize(),
                        ) { url -> renderShot(url) }
                    } else {
                        renderShot(activeUrl)
                    }
                } else {
                    LemuroidGameImage(
                        game = game,
                        isHero = true,
                        contentScale = ContentScale.Fit,
                        preserveAspect = true,
                        modifier = Modifier.fillMaxSize().padding(10.dp),
                    )
                }

                // Gallery dots when multiple screenshots exist
                if (screenshots.size > 1) {
                    Row(
                        modifier =
                            Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 8.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (visuals.isLight) Color(0xCCFFFFFF) else Color(0xB8090A0D),
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val activeDot = screenshotIndex % screenshots.size
                        screenshots.indices.forEach { idx ->
                            val active = idx == activeDot
                            Box(
                                modifier =
                                    Modifier
                                        .height(5.dp)
                                        .width(if (active) 14.dp else 5.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (active) visuals.accent else visuals.textMuted.copy(alpha = 0.45f),
                                        ),
                            )
                        }
                    }
                }
            }

            // System pill + multi-disc + favorite badges
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = visuals.accent.copy(alpha = if (visuals.isLight) 0.14f else 0.18f),
                    border = BorderStroke(1.dp, visuals.accent.copy(alpha = 0.55f)),
                ) {
                    Text(
                        text = systemTitle.uppercase(),
                        color = visuals.accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }

                if (versionCount > 1) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (visuals.isLight) Color(0xFFEBE7DE) else Color(0xFF1F2430),
                    ) {
                        Text(
                            text = "$versionCount VERSÕES",
                            color = visuals.textSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }

                if (game.isFavorite) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = visuals.accent.copy(alpha = 0.15f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = null,
                                tint = visuals.accent,
                                modifier = Modifier.size(11.dp),
                            )
                            Text(
                                text = "FAV",
                                color = visuals.accent,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Black,
                            )
                        }
                    }
                }
            }

            // Canonical Game Title
            Text(
                text = game.displayName(),
                color = visuals.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Black,
                lineHeight = 22.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            // Full scrollable synopsis (right-stick RZ/RY enabled; NO truncation or maxLines!)
            GameDescriptionText(
                text = description?.takeIf { it.isNotBlank() } ?: fallbackDesc,
                color = visuals.textSecondary,
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                visibleLines = 5,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            // Fixed Bottom CTA Row (outside flexible text viewport!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Crisp Lime "Jogar" CTA
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = visuals.accent,
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(40.dp)
                            .focusProperties { canFocus = false }
                            .clickable(onClick = onConfirmGame),
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = visuals.accentContrast,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (versionCount > 1) "Versões" else "Jogar",
                            color = visuals.accentContrast,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                }

                // "X Opções" badge (interactive for concrete games; hint badge for multi-disc)
                val optionsBg = if (visuals.isLight) Color(0xFFF1EEE8) else Color(0xFF1D222E)
                val optionsBorder = if (visuals.isLight) Color(0x2418181B) else Color.White.copy(alpha = 0.14f)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = optionsBg,
                    border = BorderStroke(1.dp, optionsBorder),
                    modifier =
                        Modifier
                            .height(40.dp)
                            .focusProperties { canFocus = false }
                            .then(
                                if (onConfigureGame != null) {
                                    Modifier.clickable(onClick = onConfigureGame)
                                } else {
                                    Modifier
                                },
                            ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(visuals.accent.copy(alpha = if (visuals.isLight) 0.18f else 0.22f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "X",
                                color = visuals.accent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        Text(
                            text = "Opções",
                            color = visuals.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}
