@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.matrix.launcher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme

// Reserve room for the focus halo, title, metadata and the two-line synopsis.
internal fun gridArtworkLimit(height: androidx.compose.ui.unit.Dp, portrait: Boolean, fontScale: Float): androidx.compose.ui.unit.Dp {
    val available = (height - 40.dp - 110.dp * fontScale).coerceAtLeast(72.dp)
    return available * if (portrait) (2f / 3f) else (16f / 9f)
}

/**
 * Portrait posters keep the shared card-size width even when a short grid would
 * shrink them. Extra height may grow the poster up to the size ceiling and the
 * column slot. The card uses this same width, so the caption stays as wide as the image.
 */
internal fun gridPosterWidth(
    slotWidth: androidx.compose.ui.unit.Dp,
    preferredWidth: androidx.compose.ui.unit.Dp,
    heightLimit: androidx.compose.ui.unit.Dp,
    ceiling: androidx.compose.ui.unit.Dp,
): androidx.compose.ui.unit.Dp {
    val slot = slotWidth.coerceAtLeast(1.dp)
    val floor = preferredWidth.coerceAtMost(slot).coerceAtLeast(1.dp)
    val grown = minOf(heightLimit, ceiling, slot)
    return maxOf(floor, grown)
}

/** Shared results/list geometry and focus observation; neither surface owns a duplicate grid. */
@Composable
internal fun MatrixMediaGrid(
    cards: List<MediaCard>,
    windowWidth: androidx.compose.ui.unit.Dp,
    columns: Int,
    state: LazyGridState,
    restoreId: String?,
    initial: FocusRequester,
    focused: (Int, MediaCard) -> Unit,
    open: (MediaCard) -> Unit,
    modifier: Modifier = Modifier,
    footer: LazyGridScope.() -> Unit = {},
) {
    val inspection = LocalMatrixUiInspection.current
    val cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = .5f, behindFraction = 1f) }
    val colors = MaterialTheme.colorScheme
    // Local theme-derived palette so secondary grids get the same luminous glow rhythm as Home
    // without inheriting or mutating Home's global MatrixAppearance.palette.
    val gridPalette = remember(colors.primary, colors.secondary) {
        ArtworkPalette(colors.primary.toArgb(), colors.secondary.toArgb())
    }
    BoxWithConstraints(modifier) {
        val portraitOnly = remember(cards) { cards.isNotEmpty() && cards.all { it.portrait } }
        val isWallpaperGrid = remember(cards) { cards.isNotEmpty() && cards.all { it.source == "matrix.wallpaper" } }
        val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
        val portraitLimit = gridArtworkLimit(maxHeight, true, scale)
        val landscapeLimit = gridArtworkLimit(maxHeight, false, scale)
        val explanations = remember(cards) { cards.any { it.summary.startsWith("Why:") } }
        val hasMetadata = remember(cards) { cards.any { it.metadata.isNotBlank() } }
        val userPosterWidth = MatrixLayout.preferredPortraitWidth(windowWidth, columns)
        val count = if (explanations) columns.coerceIn(3, 4) else if (portraitOnly) MatrixLayout.fittingColumns(maxWidth, userPosterWidth, 12.dp) else columns.coerceIn(3, 6)
        val slotWidth = MatrixLayout.cardWidth(maxWidth, count, 12.dp)
        // AI explanations use 3–4 columns, so size those posters from the columns actually shown.
        val sizeColumns = if (explanations) count else columns.coerceIn(3, 6)
        val preferredPoster = if (explanations) MatrixLayout.preferredPortraitWidth(windowWidth, sizeColumns) else userPosterWidth
        val portraitPoster = gridPosterWidth(
            slotWidth,
            preferredPoster,
            portraitLimit,
            MatrixLayout.portraitCeiling(sizeColumns, windowWidth),
        )
        MatrixScrollViewport {
            LazyVerticalGrid(
                columns = GridCells.Fixed(count),
                state = state,
                cacheWindow = cacheWindow,
                modifier = Modifier
                    .fillMaxSize()
                    .matrixScrollEdges({ state.canScrollBackward }, { state.canScrollForward })
                    .onPreviewKeyEvent { event ->
                        val isNav = event.key == Key.DirectionDown || event.key == Key.DirectionUp ||
                                    event.key == Key.DirectionLeft || event.key == Key.DirectionRight
                        isNav && event.type == KeyEventType.KeyDown &&
                            ComposeRevealPolicy.deferRepeat(event.nativeKeyEvent.repeatCount, state.isScrollInProgress)
                    },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(MatrixLayout.gap),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                itemsIndexed(cards, key = { _, card -> card.id }, contentType = { _, _ -> "media" }) { index, card ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        val cardWidth = if (card.portrait) portraitPoster else slotWidth
                        val artworkWidth = if (card.portrait) portraitPoster
                            else minOf(landscapeLimit, cardWidth)
                        MatrixMediaCard(
                            card = card,
                            width = cardWidth,
                            onFocus = {
                                // Grid card focus: do not mutate global Home backdrop palette during secondary grid navigation
                            },
                            modifier = (if (card.id == restoreId) Modifier.focusRequester(initial) else Modifier).onFocusChanged {
                                if (it.isFocused) {
                                    focused(index, card); inspection?.focusedOption = index; inspection?.focusedState = "card"
                                } else if (inspection?.focusedOption == index) { inspection.focusedOption = -1; inspection.focusedState = "none" }
                            },
                            artworkWidth = artworkWidth,
                            palette = gridPalette,
                            reserveMetaLine = hasMetadata && !isWallpaperGrid,
                            compactCaption = isWallpaperGrid,
                        ) { open(card) }
                    }
                }
                footer()
            }
        }
    }
}

/** Resolve once per result set. Moving focus should not rescan or rebind the grid. */
internal fun List<MediaCard>.restoreCardIndex(id: String?): Int =
    if (id.isNullOrEmpty()) 0 else indexOfFirst { it.id == id }.coerceAtLeast(0)

internal suspend fun LazyGridState.revealCard(index: Int, id: String) {
    if (index == 0 && firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0) return
    val info = layoutInfo
    val visible = info.visibleItemsInfo.any {
        it.key == id && it.offset.y >= info.viewportStartOffset &&
            it.offset.y + it.size.height <= info.viewportEndOffset
    }
    if (!visible) scrollToItem(index)
}
