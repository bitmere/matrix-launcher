@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
package com.matrix.launcher

import android.content.Context
import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Scale
import com.matrix.launcher.core.MediaLinks
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal const val CINEMATIC_HOME = "cinematic_home"
private val CINEMA_YEAR_REGEX = Regex("""\b(19|20)\d{2}\b""")
private val cinemaBackdropCache = BoundedCache<String, String>(96)

internal fun String.channelArt() = takeIf {
    it.startsWith("https://") || it.startsWith("content://")
}

internal fun MediaCard.artCandidates() = listOfNotNull(
    backdrop.channelArt(), image.channelArt()?.takeUnless { portrait }
).distinct()

internal fun cinemetaBackdropUrl(imdbId: String): String =
    if (imdbId.matches(Regex("""tt\d+"""))) "https://images.metahub.space/background/medium/$imdbId/img" else ""

internal fun MediaCard.cinemetaIdentity(): Pair<String, String>? {
    val parsed = MediaLinks.parseTitle(link)
    if (parsed != null && parsed.id.startsWith("tt")) return parsed.type to parsed.id
    val fromId = id.removePrefix("cinemeta:").takeIf { id.startsWith("cinemeta:tt") && it.matches(Regex("""tt\d+""")) }
    if (fromId != null) return cinemetaType() to fromId
    return null
}

internal fun MediaCard.cinemetaType(): String {
    val parsed = MediaLinks.parseTitle(link)
    if (parsed != null) return parsed.type
    val lower = mediaType.lowercase()
    return if (lower.contains("movie")) "movie" else "series"
}

internal fun MediaCard.cinemetaYear(): String =
    CINEMA_YEAR_REGEX.find(metadata)?.value.orEmpty()

private fun resolveCinemetaBackdropUrl(card: MediaCard): Pair<String, String>? {
    val direct = card.cinemetaIdentity()
    if (direct != null) {
        val (type, imdbId) = direct
        val key = "id:$imdbId"
        val cached = synchronized(cinemaBackdropCache) { cinemaBackdropCache.get(key) }
        if (cached != null) return if (cached.isNotBlank()) key to cached else null
        return key to cinemetaBackdropUrl(imdbId)
    }
    val cleanTitle = card.title.trim()
    if (cleanTitle.isBlank()) return null
    val type = card.cinemetaType()
    val year = card.cinemetaYear()
    val key = "q:$type:${cleanTitle.lowercase()}:$year"
    val cached = synchronized(cinemaBackdropCache) { cinemaBackdropCache.get(key) }
    if (cached != null) return if (cached.isNotBlank()) key to cached else null
    val hits = CinemetaClient.searchCatalog(type, cleanTitle).getOrNull().orEmpty()
    val match = hits.firstOrNull { candidate ->
        candidate.title.trim().equals(cleanTitle, ignoreCase = true) &&
            (year.isBlank() || matchesYear(year, CINEMA_YEAR_REGEX.find(candidate.metadata)?.value.orEmpty()))
    }
    val imdbId = match?.cinemetaIdentity()?.second.orEmpty()
    val resolved = cinemetaBackdropUrl(imdbId)
    if (resolved.isBlank()) {
        synchronized(cinemaBackdropCache) { cinemaBackdropCache.put(key, "") }
        return null
    }
    return key to resolved
}

internal fun MediaCard.heroDetails(): String {
    val progress = if (duration > 0 && position > 0)
        (100.0 * position / duration).toInt().coerceIn(0, 100).toString() + "% watched" else ""
    return listOf(metadata.lineSequence().first().take(80), progress)
        .filter { it.isNotBlank() }.joinToString(" · ")
}

internal data class CinemaFrame(val card: MediaCard, val picture: Bitmap? = null)

private suspend fun Context.decodeLandscape(uri: String, width: Int): Bitmap? {
    currentCoroutineContext().ensureActive()
    val height = width * 9 / 16
    val request = ImageRequest.Builder(this).data(uri).size(width, height)
        .scale(Scale.FIT).allowHardware(false).build()
    val bitmap = (imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap ?: return null
    if (bitmap.width < 480 || bitmap.width < bitmap.height * 1.35f) return null
    val cropWidth = minOf(bitmap.width, bitmap.height * 16 / 9)
    val cropHeight = cropWidth * 9 / 16
    // Shade once before sampling contrast. Never paint into Coil's shared bitmap.
    val output = createBitmap(cropWidth, cropHeight, Bitmap.Config.RGB_565)
    val canvas = Canvas(output)
    canvas.drawBitmap(bitmap, (cropWidth - bitmap.width) / 2f, (cropHeight - bitmap.height) / 2f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG))
    val shade = Paint(Paint.DITHER_FLAG).apply {
        shader = LinearGradient(0f, 0f, cropWidth * .58f, 0f,
            0x99000000.toInt(), android.graphics.Color.TRANSPARENT, Shader.TileMode.CLAMP)
    }
    canvas.drawPaint(shade)
    output.setHasAlpha(false)
    return output
}

// Reuse Coil's disk cache. Only the settled title gets a software raster for the glass sampler.
private suspend fun Context.landscape(card: MediaCard, width: Int): Bitmap? {
    for (uri in card.artCandidates()) {
        decodeLandscape(uri, width)?.let { return it }
    }
    // Fall back to Cinemeta/Metahub widescreen backdrop for SIMKL, TMDB, Stremio and catalog cards.
    val resolved = resolveCinemetaBackdropUrl(card) ?: return null
    val (cacheKey, primaryUrl) = resolved
    decodeLandscape(primaryUrl, width)?.let { bitmap ->
        synchronized(cinemaBackdropCache) { cinemaBackdropCache.put(cacheKey, primaryUrl) }
        return bitmap
    }
    val direct = card.cinemetaIdentity()
    if (direct != null) {
        currentCoroutineContext().ensureActive()
        val metaBg = CinemetaClient.getMeta(direct.first, direct.second)
            ?.optString("background", "")
            ?.let(CinemetaClient::validPosterUrl)
            ?.takeIf { it.isNotBlank() && it != primaryUrl }
        if (metaBg != null) {
            decodeLandscape(metaBg, width)?.let { bitmap ->
                synchronized(cinemaBackdropCache) { cinemaBackdropCache.put(cacheKey, metaBg) }
                return bitmap
            }
        }
    }
    synchronized(cinemaBackdropCache) { cinemaBackdropCache.put(cacheKey, "") }
    return null
}

@Composable
internal fun rememberCinema(focus: StateFlow<MediaCard?>, enabled: Boolean, active: Boolean): CinemaFrame? {
    val context = LocalContext.current.applicationContext
    val tier = LocalMatrixCapabilities.current.material
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val resumed by lifecycle.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val visible = enabled && resumed.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    var frame by remember(visible, tier) { mutableStateOf<CinemaFrame?>(null) }
    LaunchedEffect(visible, tier, focus, active) {
        // Pause requests under panels without discarding the already displayed hero.
        if (!visible || !active) return@LaunchedEffect
        focus.collectLatest { card ->
            if (card == null) {
                // Brief settle before tearing down the hero backdrop so bouncing Favorites <-> Cards doesn't churn frost.
                if (frame != null) delay(220)
                frame = null
                return@collectLatest
            }
            if (frame?.card == card && frame?.picture != null) return@collectLatest
            delay(420)
            val picture = if (tier == MatrixMaterialQuality.CHEAP) null else try {
                withContext(Dispatchers.IO) {
                    withTimeoutOrNull(2500L) {
                        // Cap widescreen Cinema backdrops at 1280x720 (2.25x less RAM, GC, blur, and GPU upload on TVs).
                        context.landscape(card, 1280)
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
            ensureActive()
            frame = CinemaFrame(card, picture)
        }
    }
    return frame
}

@Composable
internal fun CinemaHeading(card: MediaCard, text: HomeTextSection) {
    val type = MaterialTheme.typography
    val logo = if (LocalMatrixCapabilities.current.wallpaper) card.logo.channelArt() else null
    Column(Modifier.fillMaxWidth().height(100.dp), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            if (logo != null) AsyncImage(logo, null, Modifier.size(92.dp, 36.dp).padding(end = 10.dp),
                contentScale = ContentScale.Fit)
            Text(card.title, color = text.color, style = text.style(type.headlineSmall),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val details = card.heroDetails()
        if (details.isNotBlank()) Text(details, color = text.color, style = text.style(type.labelLarge),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (card.summary.isNotBlank()) Text(card.summary, color = text.color, style = text.style(type.bodyMedium),
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
