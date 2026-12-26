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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme

// Reserve room for the focus halo, title, metadata and the two-line synopsis.
internal fun gridArtworkLimit(height: androidx.compose.ui.unit.Dp, portrait: Boolean, fontScale: Float): androidx.compose.ui.unit.Dp {
    val available = (height - 40.dp - 110.dp * fontScale).coerceAtLeast(72.dp)
    return available * if (portrait) (2f / 3f) else (16f / 9f)
}

/** Caption block measured from the same text styles the card draws. */
internal fun gridCaptionHeight(
    titleLine: androidx.compose.ui.unit.Dp,
    captionLine: androidx.compose.ui.unit.Dp,
    titleLines: Int,
    metadata: Boolean,
    summary: Boolean,
    compact: Boolean,
): androidx.compose.ui.unit.Dp {
    val padding = MatrixLayout.posterCaptionVerticalPadding * 2
    if (compact) return titleLine + padding
    var height = titleLine * titleLines.coerceAtLeast(1) + padding
    if (metadata) height += captionLine + 3.dp
    if (summary) height += captionLine
    return height
}

/**
 * Poster width follows the Card size and the column slot.
 * A short grid keeps that poster and scrolls. It does not shrink the artwork to fit.
 */
internal fun gridPortraitPosterWidth(
    preferredWidth: androidx.compose.ui.unit.Dp,
    slotWidth: androidx.compose.ui.unit.Dp,
): androidx.compose.ui.unit.Dp = gridPosterWidth(slotWidth, preferredWidth)

/** Card size chooses the column count. The shared portrait width then fits inside that column. */
internal fun gridMediaColumns(columns: Int): Int = columns.coerceIn(3, 6)

internal fun gridPosterWidth(
    slotWidth: androidx.compose.ui.unit.Dp,
    preferredWidth: androidx.compose.ui.unit.Dp,
): androidx.compose.ui.unit.Dp = preferredWidth.coerceAtMost(slotWidth.coerceAtLeast(1.dp)).coerceAtLeast(1.dp)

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
    val cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = .5f, behindFraction = .35f) }
    val colors = MaterialTheme.colorScheme
    // Local theme-derived palette so secondary grids get the same luminous glow rhythm as Home
    // without inheriting or mutating Home's global MatrixAppearance.palette.
    val gridPalette = remember(colors.primary, colors.secondary) {
        ArtworkPalette(colors.primary.toArgb(), colors.secondary.toArgb())
    }
    BoxWithConstraints(modifier) {
        val portraitOnly = remember(cards) { cards.isNotEmpty() && cards.all { it.portrait } }
        val isWallpaperGrid = remember(cards) { cards.isNotEmpty() && cards.all { it.source == "matrix.wallpaper" } }
        val density = LocalDensity.current
        val scale = density.fontScale
        val landscapeLimit = gridArtworkLimit(maxHeight, false, scale)
        val hasMetadata = remember(cards) { cards.any { it.metadata.isNotBlank() } }
        val hasSummary = remember(cards) { cards.any { it.summary.isNotBlank() } }
        // Wallpaper galleries keep their own three-column landscape layout. Every media
        // grid, including AI Discovery, Catalog, lists, and combined search, uses Card size.
        val count = if (isWallpaperGrid) 3 else gridMediaColumns(columns)
        val slotWidth = MatrixLayout.cardWidth(maxWidth, count, 12.dp)
        val titleLine = with(density) { MaterialTheme.typography.bodyMedium.lineHeight.toDp() }
        val captionLine = with(density) { MaterialTheme.typography.bodySmall.lineHeight.toDp() }
        val captionHeight = gridCaptionHeight(
            titleLine, captionLine, titleLines = 1, hasMetadata, hasSummary, isWallpaperGrid,
        )
        val gridPad = if (isWallpaperGrid) 16.dp else 8.dp
        val preferredPortrait = MatrixLayout.preferredPortraitWidth(windowWidth, count)
        val portraitPoster = gridPortraitPosterWidth(preferredPortrait, slotWidth)
        val rowFits = portraitPoster * 1.5f + captionHeight + gridPad <= maxHeight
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
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = if (isWallpaperGrid) 16.dp else 4.dp),
                horizontalArrangement = Arrangement.spacedBy(MatrixLayout.gap),
                verticalArrangement = Arrangement.spacedBy(if (rowFits) 20.dp else 12.dp)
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
                            reserveSummaryLine = hasSummary && !isWallpaperGrid,
                            compactCaption = isWallpaperGrid,
                            titleLines = 1,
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
