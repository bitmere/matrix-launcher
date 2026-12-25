package com.matrix.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.launch

internal data class ReleaseNoteSpan(val text: String, val bold: Boolean)

internal data class ReleaseNoteBlock(val spans: List<ReleaseNoteSpan>, val bullet: Boolean)

/** Changelog notes use `- **Title**: body`. Show that as a list, without the markdown markers. */
internal fun parseReleaseNotes(notes: String): List<ReleaseNoteBlock> {
    val blocks = mutableListOf<ReleaseNoteBlock>()
    for (raw in notes.lines()) {
        val line = raw.trim()
        if (line.isEmpty()) continue
        if (line.startsWith("SHA-256:") || line.startsWith("Android-Version-Code:", ignoreCase = true)) continue
        val bullet = line.startsWith("- ") || line.startsWith("* ")
        val body = if (bullet) line.drop(2).trim() else line
        if (body.isEmpty()) continue
        blocks += ReleaseNoteBlock(parseReleaseNoteSpans(body), bullet)
    }
    return blocks
}

internal fun parseReleaseNoteSpans(line: String): List<ReleaseNoteSpan> {
    val spans = mutableListOf<ReleaseNoteSpan>()
    var index = 0
    while (index < line.length) {
        val start = line.indexOf("**", index)
        if (start < 0) {
            spans += ReleaseNoteSpan(line.substring(index), bold = false)
            break
        }
        val end = line.indexOf("**", start + 2)
        if (end < 0) {
            spans += ReleaseNoteSpan(line.substring(index), bold = false)
            break
        }
        if (start > index) spans += ReleaseNoteSpan(line.substring(index, start), bold = false)
        val bold = line.substring(start + 2, end)
        if (bold.isNotEmpty()) spans += ReleaseNoteSpan(bold, bold = true)
        index = end + 2
    }
    return spans.filter { it.text.isNotEmpty() }
}

/** A bounded viewport, rather than an oversized item in a focus-driven menu. */
@Composable
internal fun MatrixReleaseNotesScreen(title: String, notes: String, back: () -> Unit) {
    BackHandler(onBack = back)
    val scroll = rememberScrollState()
    val initial = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val blocks = remember(notes) { parseReleaseNotes(notes) }
    val colors = MaterialTheme.colorScheme
    Column {
        MatrixPageHeader(title, back)
        MatrixScrollViewport(Modifier.weight(1f)) {
            Column(
                Modifier.fillMaxSize()
                    .onPreviewKeyEvent { event ->
                        val direction = when (event.key) {
                            Key.DirectionDown -> 1
                            Key.DirectionUp -> -1
                            else -> return@onPreviewKeyEvent false
                        }
                        // At the top, Up can reach the header. Consume Down at
                        // the end so focus cannot escape into the underlying page.
                        if (direction < 0 && !scroll.canScrollBackward) false
                        else {
                            if (event.type == KeyEventType.KeyDown) scope.launch {
                                scroll.scrollTo((scroll.value + direction * (scroll.viewportSize / 4).coerceAtLeast(1))
                                    .coerceIn(0, scroll.maxValue))
                            }
                            true
                        }
                    }
                    .matrixScrollEdges({ scroll.canScrollBackward }, { scroll.canScrollForward })
                    .verticalScroll(scroll).focusRequester(initial).focusable()
                    .padding(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (blocks.isEmpty()) {
                    Text(notes, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                } else blocks.forEach { block ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (block.bullet) {
                            Text("•", style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                        }
                        Text(
                            buildAnnotatedString {
                                block.spans.forEach { span ->
                                    if (span.bold) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(span.text) }
                                    else append(span.text)
                                }
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurface,
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { withFrameNanos { }; initial.requestFocus() }
}
