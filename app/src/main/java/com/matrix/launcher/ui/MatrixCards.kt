package com.matrix.launcher

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.runtime.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.key.onPreviewKeyEvent
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlin.math.roundToInt
import androidx.tv.material3.Border
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ColorScheme
import androidx.tv.material3.ClassicCard
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest

/** Geometry only: reused decoded posters should not restart with an incorrect fitted rim. */
private val artworkAspects by lazy { android.util.LruCache<String, Float>(128) }

/** Seed from the same bounded memory cache; only a miss schedules the shared IO loader. */
@Composable
private fun rememberMatrixBanner(pkg: String?, repository: ComposeHomeRepository): State<Pair<android.graphics.Bitmap, Int>?> {
    val cached = remember(repository, pkg) { repository.cachedBanner(pkg) }
    return produceState(cached, repository, pkg) {
        value = cached
        if (value == null && pkg != null) value = repository.banner(pkg)
    }
}

@Composable
internal fun Modifier.tvCardClickable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?
): Modifier {
    if (onLongClick == null) return this
    val scope = rememberCoroutineScope()
    var pressJob by remember { mutableStateOf<Job?>(null) }
    var isLongPressTriggered by remember { mutableStateOf(false) }
    // An UP only counts if this row saw its DOWN: a press that started on
    // another row (focus moved mid-hold) must never act on this row.
    var sawDown by remember { mutableStateOf(false) }
    return this
        .onFocusChanged {
            if (!it.isFocused) {
                pressJob?.cancel()
                pressJob = null
                isLongPressTriggered = false
                sawDown = false
            }
        }
        .onPreviewKeyEvent { event ->
            val native = event.nativeKeyEvent
            val isSelect = native.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER ||
                native.keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
                native.keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER ||
                native.keyCode == android.view.KeyEvent.KEYCODE_BUTTON_A
            if (isSelect) {
                when (native.action) {
                    android.view.KeyEvent.ACTION_DOWN -> {
                        if (native.repeatCount == 0 && pressJob == null) {
                            isLongPressTriggered = false
                            sawDown = true
                            pressJob = scope.launch {
                                delay(380L)
                                isLongPressTriggered = true
                                pressJob = null
                                onLongClick()
                            }
                        }
                        true
                    }
                    android.view.KeyEvent.ACTION_UP -> {
                        if (!sawDown) {
                            // Orphan UP: its DOWN went to another row. Swallow it
                            // so the Button's own handling cannot act on it either.
                            true
                        } else {
                            sawDown = false
                            pressJob?.cancel()
                            pressJob = null
                            if (isLongPressTriggered) {
                                isLongPressTriggered = false
                            } else {
                                onClick()
                            }
                            true
                        }
                    }
                    else -> false
                }
            } else false
        }
}

/** Keep TV Material's outer ClassicCard border off so only [MatrixArtwork]'s glow rim frames focus. */
internal fun focusedCardBorder(): Border = Border.None

internal fun cardTitleColor(focused: Boolean, onSurface: Color, onSurfaceVariant: Color): Color =
    if (focused) onSurface else onSurfaceVariant

internal fun cardTitleWeight(focused: Boolean): FontWeight =
    if (focused) FontWeight.Medium else FontWeight.Normal

internal enum class PosterState { NoImage, Loading, Loaded, Error }

internal enum class PosterOutcome { Loading, Loaded, Failed }

internal fun posterStateFor(hasImageUrl: Boolean, outcome: PosterOutcome?): PosterState {
    if (!hasImageUrl) return PosterState.NoImage
    return when (outcome) {
        null, PosterOutcome.Loading -> PosterState.Loading
        PosterOutcome.Loaded -> PosterState.Loaded
        PosterOutcome.Failed -> PosterState.Error
    }
}

internal object MatrixCardDefaults {
    val artworkShape get() = RoundedCornerShape(MatrixLayout.cardCorner)
    @Composable
    fun shape() = CardDefaults.shape(RectangleShape)
    @Composable
    fun border() = CardDefaults.border(
        border = Border.None,
        focusedBorder = focusedCardBorder(),
        pressedBorder = Border.None
    )
    @Composable
    fun scale() = CardDefaults.scale(scale = 1f, focusedScale = 1f, pressedScale = 1f)
    @Composable
    fun colors() = CardDefaults.colors(
        containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface,
        focusedContainerColor = Color.Transparent, focusedContentColor = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
internal fun MatrixAppCard(app: LaunchApp, repository: ComposeHomeRepository, width: Dp,
                           onFocus: (String, Int) -> Unit, modifier: Modifier = Modifier,
                           onLongClick: (() -> Unit)? = null, showTitle: Boolean = true,
                           artworkBounds: ((LayoutCoordinates) -> Unit)? = null, onClick: () -> Unit) {
    val art by rememberMatrixBanner(app.id, repository)
    val artBitmap = remember(art) { art?.first?.asImageBitmap() }
    val fallback = MaterialTheme.colorScheme.surfaceVariant.toArgb()
    val palette = remember(art?.second, fallback) { ArtworkPalette.app(art?.second ?: fallback) }
    val focused = remember { mutableStateOf(false) }
    val focusState = rememberCardFocusState()
    val focusProgress = remember(focusState) { focusState.asState() }
    val rowTracker = LocalRowFocusTracker.current
    val artworkCoords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    LaunchedEffect(art) {
        if (focused.value) {
            rowTracker?.focus(artworkCoords[0], palette.primary, palette.secondary)
            onFocus(app.title, art?.second ?: fallback)
        }
    }
    val interaction = remember { MutableInteractionSource() }
    ClassicCard(
        interactionSource = interaction,
        onClick = onClick, onLongClick = null,
        modifier = modifier.cardFocusMotion(interaction, focusState).tvCardClickable(onClick, onLongClick).width(width).then(if (!showTitle) Modifier.semantics { contentDescription = app.title } else Modifier).onFocusChanged {
            focused.value = it.isFocused
            if (it.isFocused) {
                rowTracker?.focus(artworkCoords[0], palette.primary, palette.secondary)
                onFocus(app.title, art?.second ?: fallback)
            }
        },
        colors = MatrixCardDefaults.colors(), shape = MatrixCardDefaults.shape(), border = MatrixCardDefaults.border(),
        scale = MatrixCardDefaults.scale(),
        image = {
            MatrixArtwork(16f / 9f, focusProgress, palette = palette, artworkBounds = artworkBounds,
                showFocusBorder = rowTracker == null, artworkCoords = artworkCoords,
                onCoordsUpdate = if (rowTracker != null) { coords ->
                    if (focused.value) rowTracker.focus(coords, palette.primary, palette.secondary)
                } else null) {
                if (artBitmap != null) Image(artBitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                else Image(painterResource(R.drawable.ic_apps), null, Modifier.size(32.dp))
            }
        },
        title = {
            if (showTitle) FocusAwareAppTitle(app.title, focused)
        }
    )
}

@Composable
private fun FocusAwareAppTitle(title: String, focused: State<Boolean>) {
    val isFocused = focused.value
    Text(
        title,
        Modifier.fillMaxWidth().padding(top = 6.dp, start = 8.dp, end = 8.dp),
        color = cardTitleColor(isFocused, MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.onSurfaceVariant),
        fontWeight = cardTitleWeight(isFocused),
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

internal fun matrixActionCardTone(focused: Boolean, colors: ColorScheme): HomeGlassPolicy.SolidTone =
    HomeGlassPolicy.badge(cardTitleColor(focused, colors.onSurface, colors.onSurfaceVariant).toArgb(),
        colors.surfaceVariant.toArgb(), colors.background.toArgb())

@Composable
internal fun MatrixActionCard(title: String, icon: Int, width: Dp, click: () -> Unit, modifier: Modifier = Modifier, onFocus: () -> Unit = {}) {
    val focused = remember { mutableStateOf(false) }
    val focusState = rememberCardFocusState()
    val focusProgress = remember(focusState) { focusState.asState() }
    val rowTracker = LocalRowFocusTracker.current
    val artworkCoords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val onSurface = MaterialTheme.colorScheme.onSurface
    val actionPalette = remember(onSurface) { ArtworkPalette.app(onSurface.toArgb()) }
    val interaction = remember { MutableInteractionSource() }
    val surfaceColor = MaterialTheme.colorScheme.surfaceVariant
    ClassicCard(onClick = click, interactionSource = interaction, modifier = modifier.cardFocusMotion(interaction, focusState).width(width).onFocusChanged {
        focused.value = it.isFocused
        if (it.isFocused) {
            rowTracker?.focus(artworkCoords[0], actionPalette.primary, actionPalette.secondary)
            onFocus()
        }
    }, scale = MatrixCardDefaults.scale(),
        image = { MatrixArtwork(16f / 9f, focusProgress, fill = surfaceColor,
            showFocusBorder = rowTracker == null, artworkCoords = artworkCoords,
            onCoordsUpdate = if (rowTracker != null) { coords ->
                if (focused.value) rowTracker.focus(coords, actionPalette.primary, actionPalette.secondary)
            } else null) {
            FocusAwareActionContent(title, icon, focused)
        } }, title = {}, colors = MatrixCardDefaults.colors(), shape = MatrixCardDefaults.shape(), border = MatrixCardDefaults.border())
}

@Composable
private fun FocusAwareActionContent(title: String, icon: Int, focused: State<Boolean>) {
    val isFocused = focused.value
    val tone = matrixActionCardTone(isFocused, MaterialTheme.colorScheme)
    val foreground = Color(tone.foreground)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Image(painterResource(icon), null, Modifier.size(40.dp), colorFilter = ColorFilter.tint(foreground))
        Text(title, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp),
            color = foreground, fontWeight = cardTitleWeight(isFocused))
    }
}

@Composable
internal fun MatrixMiniArtwork(app: LaunchApp?, card: MediaCard?, repository: ComposeHomeRepository, icon: Int? = null) {
    val banner by rememberMatrixBanner(app?.id, repository)
    val bannerBitmap = remember(banner) { banner?.first?.asImageBitmap() }
    val context = LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val miniRequest = remember(context, density, card?.image) {
        val image = card?.image
        if (image.isNullOrBlank()) null
        else with(density) {
            ImageRequest.Builder(context)
                .data(image)
                .size(64.dp.roundToPx(), 40.dp.roundToPx())
                .crossfade(false)
                .allowRgb565(true)
                .build()
        }
    }
    val miniCorner = (MatrixLayout.cardCorner * 0.72f).coerceAtLeast(6.dp)
    Box(Modifier.size(64.dp, 40.dp).clip(RoundedCornerShape(miniCorner)), contentAlignment = Alignment.Center) {
        when {
            icon != null -> androidx.tv.material3.Icon(painterResource(icon), null, Modifier.size(28.dp))
            bannerBitmap != null -> Image(bannerBitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            miniRequest != null -> AsyncImage(miniRequest, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            else -> Image(painterResource(R.drawable.ic_apps), null, Modifier.size(28.dp))
        }
    }
}

/** True when [MediaCard] represents a SIMKL "See all" / Show More action tile. */
internal fun MediaCard.isSeeAllCard(): Boolean =
    link.startsWith("simkl-list:") || link.startsWith("simkl-library:")

/** Home rows keep one caption height so Down cannot land on a taller neighbor. */
internal fun homeRowCaptionReserve(cards: List<MediaCard>): Pair<Boolean, Boolean> {
    val media = cards.filterNot { it.isSeeAllCard() }
    val meta = media.any { it.metadata.replace("\n", " · ").isNotBlank() }
    val summary = media.any { it.summary.isNotBlank() }
    return meta to summary
}

/**
 * Primary TV Material 3 media card for Home channels, lists, and search grids.
 *
 * Artwork features:
 * - Proportional aspect ratio fitting (portrait 2:3 or landscape 16:9).
 * - Focused outward glass glow shader.
 * - Top-start media type badge ("Movie", "Series").
 * - Top-end rating overlay badge ("★ 8.7", "★ 7.6") or "UPCOMING" indicator.
 * - Bottom-center quiet translucent playback progress bar.
 * - Dual-line title, clean formatted metadata, and optional AI recommendation reason.
 */
@Composable
internal fun MatrixMediaCard(card: MediaCard, width: Dp, onFocus: (String) -> Unit,
                             modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, artworkWidth: Dp = width,
                             home: HomeMediaCardLayout? = null, palette: ArtworkPalette? = null,
                             reserveMetaLine: Boolean = false, reserveSummaryLine: Boolean = false,
                             compactCaption: Boolean = false, titleLines: Int = if (compactCaption) 1 else 2,
                             onClick: () -> Unit) {
    val isSeeAll = card.isSeeAllCard()
    val effectiveLongClick = if (isSeeAll) null else onLongClick
    val progress = if (!isSeeAll && card.duration > 0 && card.position > 0)
        (card.position.toDouble() / card.duration).coerceIn(0.0, 1.0).toFloat() else null
    val density = androidx.compose.ui.platform.LocalDensity.current
    val (imageWidth, imageHeight) = remember(density, artworkWidth, card.portrait) {
        with(density) {
            val w = artworkWidth.roundToPx().coerceAtLeast(1)
            val h = (w * if (card.portrait) 1.5f else 9f / 16f).toInt().coerceAtLeast(1)
            w to h
        }
    }
    val focused = remember { mutableStateOf(false) }
    val focusState = rememberCardFocusState()
    val focusProgress = remember(focusState) { focusState.asState() }
    val rowTracker = LocalRowFocusTracker.current
    val artworkCoords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val frameAspect = if (card.portrait) 2f / 3f else 16f / 9f
    val isLiveTvLogo = card.source == "matrix-iptv"
    var sourceAspect by remember(card.image, isSeeAll, isLiveTvLogo) {
        mutableFloatStateOf(if (isSeeAll || isLiveTvLogo) frameAspect else artworkAspects.get(card.image) ?: frameAspect)
    }
    var posterOutcome by remember(card.image) { mutableStateOf<PosterOutcome?>(null) }
    val posterState = posterStateFor(card.image.isNotBlank(), posterOutcome)
    val context = LocalContext.current
    val request = remember(context, card.image, imageWidth, imageHeight, isSeeAll) {
        if (isSeeAll || card.image.isBlank()) null
        else ImageRequest.Builder(context).data(card.image).size(imageWidth, imageHeight).crossfade(false).allowRgb565(true).build()
    }
    val colors = MaterialTheme.colorScheme
    val fallbackPalette = remember(colors.onSurface) { ArtworkPalette.app(colors.onSurface.toArgb()) }
    val resolvedPalette = palette ?: fallbackPalette
    val captions = home?.captions
    val tones = rememberCardBadgeTones(colors)
    val badgeText = tones.badgeText
    val badgeSurface = tones.badgeSurface
    val ratingTone = tones.ratingTone
    val upcomingTone = tones.upcomingTone
    val actionTone = if (isSeeAll) matrixActionCardTone(focused.value, colors) else null
    val interaction = remember { MutableInteractionSource() }
    val artwork: @Composable (Modifier) -> Unit = { frame ->
        MatrixArtwork(
            ratio = frameAspect,
            focusProgress = focusProgress,
            modifier = frame,
            sourceAspect = sourceAspect,
            palette = palette,
            artworkBounds = home?.bounds?.let { bounds -> { bounds.artwork = it } },
            fill = actionTone?.let { Color(it.fill) } ?: colors.surfaceVariant,
            showFocusBorder = rowTracker == null,
            artworkCoords = artworkCoords,
            onCoordsUpdate = if (rowTracker != null) { coords ->
                if (focused.value) rowTracker.focus(coords, resolvedPalette.primary, resolvedPalette.secondary)
            } else null,
        ) {
            if (isSeeAll) {
                FocusAwareActionContent(
                    title = card.title.ifBlank { "See all" },
                    icon = R.drawable.ic_matrix_list,
                    focused = focused,
                )
            } else {
                if (request != null) {
                    AsyncImage(
                        model = request,
                        contentDescription = null, contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().then(if (isLiveTvLogo) Modifier.padding(horizontal = 20.dp, vertical = 18.dp) else Modifier),
                        onLoading = { posterOutcome = PosterOutcome.Loading },
                        onSuccess = {
                            if (!isLiveTvLogo) {
                                val aspect = ArtworkFit.aspect(it.result.drawable.intrinsicWidth, it.result.drawable.intrinsicHeight, frameAspect)
                                artworkAspects.put(card.image, aspect)
                                sourceAspect = aspect
                            }
                            posterOutcome = PosterOutcome.Loaded
                        },
                        onError = { posterOutcome = PosterOutcome.Failed }
                    )
                    if (posterState == PosterState.Loading) {
                        ShimmerPlaceholder(
                            modifier = Modifier.fillMaxSize(),
                            shape = MatrixCardDefaults.artworkShape,
                            minAlpha = 0.20f,
                            maxAlpha = 0.44f,
                        )
                    } else if (posterState == PosterState.Error && !isLiveTvLogo) {
                        PosterStateMark(posterState, Modifier.fillMaxSize())
                    }
                    if (posterState == PosterState.Error && isLiveTvLogo) {
                        Text(
                            card.title.filter { it.isLetterOrDigit() }.take(2).uppercase().ifEmpty { "TV" },
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.onSurface.copy(alpha = 0.72f),
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                } else if (isLiveTvLogo) {
                    Text(
                        card.title.filter { it.isLetterOrDigit() }.take(2).uppercase().ifEmpty { "TV" },
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.onSurface.copy(alpha = 0.72f),
                        modifier = Modifier.align(Alignment.Center),
                    )
                } else {
                    PosterStateMark(PosterState.Error, Modifier.fillMaxSize())
                }
                val ratingBadge = remember(card.metadata) { extractRatingBadge(card.metadata) }
                val secondaryBadge = ratingBadge ?: remember(card.metadata, card.summary) {
                    if (isUpcomingCard(card.metadata, card.summary)) "UPCOMING" else null
                }
                if (card.mediaType.isNotBlank() || secondaryBadge != null) {
                    val hasPrimary = card.mediaType.isNotBlank()
                    // "Movie" plus a rating needs more width than a Compact poster. A squeezed
                    // badge becomes "Mo…". Keep the rating, and show the type only when both fit.
                    val showPrimary = hasPrimary && artworkWidth >= if (secondaryBadge != null) 156.dp else 72.dp
                    val showSecondary = secondaryBadge != null && (!showPrimary || artworkWidth >= 110.dp)
                    Row(
                        modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showPrimary) {
                            Text(
                                text = card.mediaType,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .background(badgeSurface, MatrixControlStyle.shape)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Spacer(Modifier.width(0.dp))
                        }
                        if (showSecondary) {
                            val tone = if (ratingBadge != null) ratingTone else upcomingTone
                            Text(
                                text = secondaryBadge,
                                modifier = Modifier
                                    .padding(start = 6.dp)
                                    .background(Color(tone.fill), MatrixControlStyle.shape)
                                    .border(0.8.dp, Color(tone.foreground).copy(alpha = 0.55f), MatrixControlStyle.shape)
                                    .padding(horizontal = 7.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(tone.foreground),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (progress != null) {
                    MatrixPlaybackProgress(progress, Modifier.align(Alignment.BottomCenter)
                        .padding(horizontal = 10.dp, vertical = 7.dp).fillMaxWidth())
                }
            }
        }
    }
    val title: @Composable () -> Unit = {
        val resolvedStyle = captions?.title ?: MaterialTheme.typography.bodyMedium
        val resolvedColor = captions?.color
        // Keep the 2-line caption height on Home so "See all" artwork matches sibling posters.
        FocusAwareMediaTitle(if (isSeeAll) "" else card.title, focused, resolvedStyle, resolvedColor, colors,
            lines = titleLines)
    }
    val details: @Composable () -> Unit = {
        val captionStyle = captions?.details ?: MaterialTheme.typography.bodySmall
        val captionColor = captions?.color ?: colors.onSurfaceVariant
        if (!isSeeAll) {
            val metaText = remember(card.metadata) { card.metadata.replace("\n", " · ").trim() }
            if (metaText.isNotBlank() || reserveMetaLine) Text(metaText, Modifier.fillMaxWidth().padding(top = 3.dp),
                style = captionStyle, color = captionColor,
                textAlign = TextAlign.Center, minLines = 1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (card.summary.isNotBlank() || reserveSummaryLine) Text(card.summary, Modifier.fillMaxWidth(),
                style = captionStyle, color = captionColor,
                textAlign = TextAlign.Center, minLines = 1, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            // A shorter See all card lets Down land on the taller card beside it.
            if (reserveMetaLine) Text("", Modifier.fillMaxWidth().padding(top = 3.dp),
                style = captionStyle, color = captionColor,
                textAlign = TextAlign.Center, minLines = 1, maxLines = 1)
            if (reserveSummaryLine) Text("", Modifier.fillMaxWidth(),
                style = captionStyle, color = captionColor,
                textAlign = TextAlign.Center, minLines = 1, maxLines = 1)
        }
    }
    ClassicCard(
        interactionSource = interaction,
        onClick = onClick, onLongClick = null,
        modifier = modifier.cardFocusMotion(interaction, focusState).tvCardClickable(onClick, effectiveLongClick).width(width).semantics {
            if (isSeeAll) contentDescription = card.title.ifBlank { "See all" }
            if (progress != null) stateDescription = "${(progress * 100).roundToInt()}% watched"
        }.onFocusChanged {
            focused.value = it.isFocused
            if (it.isFocused) {
                rowTracker?.focus(artworkCoords[0], resolvedPalette.primary, resolvedPalette.secondary)
                onFocus(card.id)
            }
        },
        colors = MatrixCardDefaults.colors(), shape = MatrixCardDefaults.shape(), border = MatrixCardDefaults.border(),
        scale = MatrixCardDefaults.scale(),
        image = {
            if (home == null) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    artwork(Modifier.width(artworkWidth).testTag("media-poster"))
                }
            } else {
                HomeMediaCardContent(home, artworkWidth, frameAspect, artwork, title, details)
            }
        },
        title = {
            if (home == null) Column(
                Modifier.fillMaxWidth().padding(
                    horizontal = MatrixLayout.posterCaptionHorizontalPadding,
                    vertical = MatrixLayout.posterCaptionVerticalPadding,
                )
            ) {
                title()
                details()
            }
        }
    )
}

internal data class HomeCaptionStyles(
    val title: androidx.compose.ui.text.TextStyle,
    val details: androidx.compose.ui.text.TextStyle,
    val color: Color,
)

@Composable
internal fun rememberHomeCaptionStyles(): HomeCaptionStyles {
    val section = rememberHomeTextSection(MaterialTheme.colorScheme.onSurfaceVariant)
    val typography = MaterialTheme.typography
    return remember(section, typography.bodyMedium, typography.bodySmall) {
        HomeCaptionStyles(section.style(typography.bodyMedium), section.style(typography.bodySmall), section.color)
    }
}

internal data class HomeMediaCardLayout(
    val viewportHeight: Dp,
    val previewBudget: () -> Dp?,
    val scrolling: () -> Boolean,
    val captions: HomeCaptionStyles,
    val bounds: MatrixHomeCardBounds? = null,
)

@Composable
private fun FocusAwareMediaTitle(
    title: String,
    focused: State<Boolean>,
    style: androidx.compose.ui.text.TextStyle,
    fixedColor: Color?,
    colors: ColorScheme,
    lines: Int = 2,
) {
    val isFocused = focused.value
    Text(
        title,
        Modifier.fillMaxWidth(),
        style = style,
        color = if (isFocused) colors.onSurface else (fixedColor ?: cardTitleColor(false, colors.onSurface, colors.onSurfaceVariant)),
        fontWeight = cardTitleWeight(isFocused),
        textAlign = TextAlign.Center,
        minLines = lines,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun HomeMediaCardContent(
    home: HomeMediaCardLayout,
    preferredWidth: Dp,
    aspect: Float,
    artwork: @Composable (Modifier) -> Unit,
    title: @Composable () -> Unit,
    details: @Composable () -> Unit,
) {
    // Measure the text first so viewport fitting never changes its normal width or line count.
    val inspect = home.bounds?.let { bounds -> Modifier.onGloballyPositioned { bounds.card = it } } ?: Modifier
    Layout(modifier = inspect, content = {
        Box { artwork(Modifier.fillMaxWidth()) }
        Box(Modifier.onGloballyPositioned { home.bounds?.title = it }
            .padding(horizontal = MatrixLayout.posterCaptionHorizontalPadding)
            .padding(top = MatrixLayout.posterCaptionVerticalPadding)) { title() }
        Column(Modifier.padding(horizontal = MatrixLayout.posterCaptionHorizontalPadding)
            .padding(bottom = MatrixLayout.posterCaptionVerticalPadding)) { details() }
    }) { measurables, constraints ->
        val width = constraints.maxWidth
        val textConstraints = Constraints.fixedWidth(width)
        val captionTitle = measurables[1].measure(textConstraints)
        val captionDetails = measurables[2].measure(textConstraints)
        val captionHeight = captionTitle.height + captionDetails.height
        val minimumFrame = ((MatrixLayout.artworkInset * 2 + 1.dp).toPx() / aspect.coerceAtMost(1f)).roundToInt()
        val targetWidth = preferredWidth.roundToPx().coerceIn(1, width)
        val minPreviewFrame = maxOf(minimumFrame, (targetWidth * 0.70f / aspect).roundToInt())
        val inset = MatrixLayout.focusInset.roundToPx()
        val scale = MatrixLayout.cardFocusScale
        val preview = home.previewBudget()?.let {
            HomePosterLayout.previewHeight(it.roundToPx(), inset, captionHeight, minPreviewFrame, scale)
        }
        val safeHeight = HomePosterLayout.safeHeight(preview ?: home.viewportHeight.roundToPx(), inset, scale)
        val imageWidth = HomePosterLayout.artworkWidth(targetWidth,
            aspect, safeHeight, captionTitle.height, captionHeight, minimumFrame)
        val image = measurables[0].measure(Constraints.fixedWidth(imageWidth))
        layout(width, image.height + captionHeight) {
            image.placeRelative((width - image.width) / 2, 0)
            captionTitle.placeRelative(0, image.height)
            captionDetails.placeRelative(0, image.height + captionTitle.height)
        }
    }
}

@Composable
private fun PosterStateMark(state: PosterState, modifier: Modifier = Modifier) {
    val isError = state == PosterState.Error
    val colorScheme = MaterialTheme.colorScheme
    val surfaceColor = colorScheme.surface
    val glyphColor = colorScheme.onSurface.copy(alpha = if (isError) 0.60f else 0.30f)
    Spacer(modifier.drawWithCache {
        val extent = size.minDimension
        val frame = Size(extent * 0.46f, extent * 0.36f)
        val origin = Offset((size.width - frame.width) / 2f, (size.height - frame.height) / 2f)
        val stroke = 2.dp.toPx()
        val errorStroke = 2.5.dp.toPx()
        fun framePoint(x: Float, y: Float) = origin + Offset(frame.width * x, frame.height * y)
        val corner = CornerRadius(extent * 0.035f)
        val dotCenter = framePoint(0.24f, 0.26f)
        val dotRadius = extent * 0.035f
        val rectStroke = Stroke(stroke)
        val mountainStroke = Stroke(stroke, cap = StrokeCap.Round)
        val slashStart = framePoint(-0.10f, 1.10f)
        val slashEnd = framePoint(1.10f, -0.10f)
        val mountain = Path().apply {
            val start = framePoint(0.12f, 0.88f)
            val peak = framePoint(0.58f, 0.43f)
            val end = framePoint(0.88f, 0.88f)
            moveTo(start.x, start.y)
            lineTo(peak.x, peak.y)
            lineTo(end.x, end.y)
        }
        onDrawBehind {
            if (!isError) drawRect(surfaceColor)
            drawRoundRect(
                color = glyphColor,
                topLeft = origin,
                size = frame,
                cornerRadius = corner,
                style = rectStroke
            )
            drawCircle(glyphColor, radius = dotRadius, center = dotCenter)
            drawPath(mountain, glyphColor, style = mountainStroke)
            if (isError) {
                drawLine(
                    glyphColor,
                    start = slashStart,
                    end = slashEnd,
                    strokeWidth = errorStroke,
                    cap = StrokeCap.Round
                )
            }
        }
    })
}

/** The neutral track and marker stay distinct over both bright and dark artwork. */
@Composable
private fun MatrixPlaybackProgress(progress: Float, modifier: Modifier = Modifier) {
    val track = Color.Black.copy(alpha = 0.78f)
    Canvas(modifier.height(MatrixLayout.playbackTrackHeight).progressSemantics(progress)) {
        val radius = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = radius)
        if (progress > 0f) drawRoundRect(Color.White,
            size = Size((size.width * progress).coerceIn(size.height.coerceAtMost(size.width), size.width), size.height),
            cornerRadius = radius)
    }
}

private class CardBadgeTones(
    val key: List<Int>,
    val badgeText: Color,
    val badgeSurface: Color,
    val ratingTone: HomeGlassPolicy.SolidTone,
    val upcomingTone: HomeGlassPolicy.SolidTone,
)

@Volatile private var cachedCardBadgeTones: CardBadgeTones? = null

@Composable
private fun rememberCardBadgeTones(colors: ColorScheme): CardBadgeTones {
    val surface = colors.surface.toArgb()
    val onSurface = colors.onSurface.toArgb()
    val primary = colors.primary.toArgb()
    val secondary = colors.secondary.toArgb()
    val background = colors.background.toArgb()
    val existing = cachedCardBadgeTones
    if (existing != null &&
        existing.key[0] == surface &&
        existing.key[1] == onSurface &&
        existing.key[2] == primary &&
        existing.key[3] == secondary &&
        existing.key[4] == background
    ) return existing
    val badge = HomeGlassPolicy.badge(onSurface, surface, background)
    val rating = HomeGlassPolicy.badge(primary, surface, background)
    val upcoming = HomeGlassPolicy.badge(secondary, surface, background)
    return CardBadgeTones(
        key = listOf(surface, onSurface, primary, secondary, background),
        badgeText = Color(badge.foreground),
        badgeSurface = Color(badge.fill),
        ratingTone = rating,
        upcomingTone = upcoming,
    ).also { cachedCardBadgeTones = it }
}

/** Keep layout stable, but fit the decorated surface to the decoded image itself. */
@Composable
private fun MatrixArtwork(ratio: Float, focusProgress: State<Float>,
                          modifier: Modifier = Modifier, sourceAspect: Float = ratio,
                          palette: ArtworkPalette? = null, artworkBounds: ((LayoutCoordinates) -> Unit)? = null,
                          fill: Color = MaterialTheme.colorScheme.surfaceVariant,
                          showFocusBorder: Boolean = true,
                          artworkCoords: Array<LayoutCoordinates?>? = null,
                          onCoordsUpdate: ((LayoutCoordinates) -> Unit)? = null,
                          content: @Composable BoxScope.() -> Unit) {
    val shape = MatrixCardDefaults.artworkShape
    val onSurface = MaterialTheme.colorScheme.onSurface
    val fallbackPalette = remember(onSurface) { ArtworkPalette.app(onSurface.toArgb()) }
    val borderHolder = remember { MatrixGlassBorderHolder() }
    val trackArtwork: ((LayoutCoordinates) -> Unit)? = if (artworkCoords != null || artworkBounds != null || onCoordsUpdate != null) {
        { coords ->
            if (artworkCoords != null) artworkCoords[0] = coords
            artworkBounds?.invoke(coords)
            onCoordsUpdate?.invoke(coords)
        }
    } else null
    // Fit during measurement, not subcomposition: every recycled card uses this hot path.
    // Focus outline/rotation stay inside ArtworkFocusPair so AsyncImage and badges never recompose on focus.
    Box(modifier.fillMaxWidth().aspectRatio(ratio)
            .layout { measurable, constraints ->
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val inset = MatrixLayout.artworkInset.toPx() * 2
                val bounds = ArtworkFit.bounds(width - inset, height - inset, sourceAspect)
                val artwork = measurable.measure(Constraints.fixed(
                    bounds.width.roundToInt().coerceIn(0, width), bounds.height.roundToInt().coerceIn(0, height)))
                layout(width, height) { artwork.placeRelative((width - artwork.width) / 2, (height - artwork.height) / 2) }
            }, contentAlignment = Alignment.Center) {
        if (showFocusBorder) {
            ArtworkFocusPair(focusProgress, borderHolder, palette, fallbackPalette) {
                Box(Modifier.fillMaxSize()
                    .then(if (trackArtwork != null) Modifier.onGloballyPositioned(trackArtwork) else Modifier)
                    .clip(shape).background(fill),
                    contentAlignment = Alignment.Center, content = content)
            }
        } else {
            Box(Modifier.fillMaxSize()
                .then(if (trackArtwork != null) Modifier.onGloballyPositioned(trackArtwork) else Modifier)
                .clip(shape).background(fill),
                contentAlignment = Alignment.Center, content = content)
        }
    }
}

@Composable
private fun BoxScope.ArtworkFocusPair(
    outline: State<Float>,
    borderHolder: MatrixGlassBorderHolder,
    palette: ArtworkPalette?,
    fallbackPalette: ArtworkPalette,
    content: @Composable () -> Unit,
) {
    // Keep one stable palette from frame 0 so the border never flashes hue 90ms after landing.
    // Keep both layers mounted so D-pad moves trigger zero Compose node churn or DisplayList rebuilds;
    // HWUI skips drawing RenderNodes whose graphicsLayer alpha is 0f.
    val resolvedPalette = palette ?: fallbackPalette
    ArtworkFocusLayer(outline, borderHolder, resolvedPalette, glow = true)
    content()
    ArtworkFocusLayer(outline, borderHolder, resolvedPalette, glow = false)
}

@Composable
private fun BoxScope.ArtworkFocusLayer(
    outline: State<Float>,
    borderHolder: MatrixGlassBorderHolder,
    palette: ArtworkPalette,
    glow: Boolean,
) {
    // Drive focus fade strictly via compositor alpha (graphicsLayer) so HWUI records the static
    // halo/rim once instead of re-rasterizing SweepGradient strokes on every spring tick.
    Spacer(
        Modifier
            .matchParentSize()
            .graphicsLayer { alpha = outline.value.coerceIn(0f, 1f) }
            .drawWithCache {
                val stroke = MatrixLayout.focusOutlineWidth.toPx()
                val offset = MatrixLayout.focusOutlineOffset.toPx() + stroke * 0.5f
                val reflection = borderHolder.resolve(
                    size.width, size.height, offset, MatrixLayout.cardCorner.toPx() + offset,
                    stroke, MatrixLayout.focusHaloSpread.toPx(), palette,
                )
                onDrawBehind {
                    if (reflection != null) {
                        drawIntoCanvas {
                            if (glow) reflection.drawGlow(it.nativeCanvas, 0f, 1f, useAgslGlow = false)
                            else reflection.draw(it.nativeCanvas, 0f, 1f)
                        }
                    }
                }
            }
    )
}

private val ISO_DATE_REGEX = Regex("""\b(\d{4}-\d{2}-\d{2})\b""")
private val YEAR_REGEX = Regex("""\b(\d{4})\b""")

/** Called only after the rating check, for titles without a score. */
private fun isUpcomingCard(
    metadata: String,
    summary: String = "",
    today: java.time.LocalDate = java.time.LocalDate.now(),
): Boolean {
    if (metadata.contains("Upcoming", ignoreCase = true) ||
        summary.contains("Upcoming", ignoreCase = true) ||
        metadata.contains("TBA", ignoreCase = true) ||
        summary.contains("TBA", ignoreCase = true)
    ) return true
    ISO_DATE_REGEX.find(metadata)?.let { match ->
        runCatching { java.time.LocalDate.parse(match.groupValues[1]) }.getOrNull()?.let { date ->
            return date.isAfter(today)
        }
    }
    val year = YEAR_REGEX.find(metadata)?.groupValues?.get(1)?.toIntOrNull()
    return year != null && year > today.year
}

private val RATING_IMDB_REGEX = Regex("""IMDb[:\s]+([\d.]+)""", RegexOption.IGNORE_CASE)
private val RATING_TMDB_REGEX = Regex("""TMDB[:\s]+([\d.]+)""", RegexOption.IGNORE_CASE)
private val RATING_SIMKL_REGEX = Regex("""SIMKL[:\s]+([\d.]+)""", RegexOption.IGNORE_CASE)
private val RATING_STAR_REGEX = Regex("""[★*]\s*([\d.]+)""")
private val RATING_SLASH_REGEX = Regex("""\b(10(?:\.0)?|[1-9](?:\.\d)?)\s*/\s*10\b""")

/**
 * Extracts IMDb, TMDB, or SIMKL ratings formatted as a star badge (e.g. "★ 8.7").
 *
 * Checks in priority order:
 * 1. IMDb score (e.g. "IMDb 8.7", "1999 · IMDb 8.7") -> "★ 8.7"
 * 2. TMDB score (e.g. "TMDB 7.6", "2022\nTMDB 7.6") -> "★ 7.6"
 * 3. SIMKL score (e.g. "SIMKL 8.1", "2022 · SIMKL 8.1") -> "★ 8.1"
 * 4. Generic star glyph (e.g. "★ 8.4") -> "★ 8.4"
 * 5. Fractional score (e.g. "8.5/10") -> "★ 8.5"
 *
 * @param metadata Raw card metadata string.
 * @return Formatted badge string with unicode star glyph, or null if no valid rating is found.
 */
internal fun extractRatingBadge(metadata: String): String? {
    if (metadata.isBlank()) return null
    val imdbMatch = RATING_IMDB_REGEX.find(metadata)
    if (imdbMatch != null) return "★ " + imdbMatch.groupValues[1]
    val tmdbMatch = RATING_TMDB_REGEX.find(metadata)
    if (tmdbMatch != null) return "★ " + tmdbMatch.groupValues[1]
    val simklMatch = RATING_SIMKL_REGEX.find(metadata)
    if (simklMatch != null) return "★ " + simklMatch.groupValues[1]
    val starMatch = RATING_STAR_REGEX.find(metadata)
    if (starMatch != null) return "★ " + starMatch.groupValues[1]
    val slashMatch = RATING_SLASH_REGEX.find(metadata)
    if (slashMatch != null) return "★ " + slashMatch.groupValues[1]
    return null
}
