@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.matrix.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.launch

internal data class SettingAction(val title: String, val detail: String = "", val role: MatrixControlRole = MatrixControlRole.Option, val checked: Boolean? = null, val selected: Boolean? = null, val id: String = title, val isStatus: Boolean = false, val run: () -> Unit = {})

/** One row shape, typography and focus treatment for every feature's settings. Status rows (SettingAction.isStatus) are information only: MatrixMenu renders them as plain text — a title with a fully wrapped subheader, no container — never focusable or clickable, so they need no run handler. */
@Composable
internal fun SettingsPage(title: String, description: String, actions: List<SettingAction>, back: () -> Unit) {
    MatrixMenu(title, actions.map { MatrixMenuItem(it.title, it.detail, it.role, it.checked, it.selected, it.id, it.isStatus) }, back, description) { if (!actions[it].isStatus) actions[it].run() }
}

internal data class FormField(val key: String, val label: String, val initial: String = "", val secret: Boolean = false)

/** Shared field for setup and inline search; keyboard Back stays inside the field. */
@Composable
internal fun MatrixTextEntry(label: String, value: String, changed: (String) -> Unit, focus: FocusRequester,
    modifier: Modifier = Modifier, secret: Boolean = false, imeAction: ImeAction = ImeAction.Done,
    showLabel: Boolean = true, compact: Boolean = false, placeholder: String = "",
    maxLength: Int? = null,
    next: () -> Unit, submit: () -> Unit = next, down: () -> Unit = next) {
    val textFocus = remember { FocusRequester() }
    val colors = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val normalizedValue = if (maxLength != null) value.take(maxLength) else value
    val textState = rememberTextFieldState(normalizedValue)
    val latestValue by rememberUpdatedState(normalizedValue)
    val latestChanged by rememberUpdatedState(changed)
    LaunchedEffect(normalizedValue) {
        if (textState.text.toString() != normalizedValue) textState.setTextAndPlaceCursorAtEnd(normalizedValue)
    }
    LaunchedEffect(textState, maxLength) {
        snapshotFlow { textState.text.toString() }.collect { current ->
            val clamped = if (maxLength != null) current.take(maxLength) else current
            if (clamped != current) textState.setTextAndPlaceCursorAtEnd(clamped)
            if (clamped != latestValue) latestChanged(clamped)
        }
    }
    var editing by remember { mutableStateOf(false) }
    fun finish(action: () -> Unit) { keyboard?.hide(); editing = false; action() }
    fun stopEditing() { finish { scope.launch { withFrameNanos { }; focus.requestFocus() } } }
    BackHandler(editing) { stopEditing() }
    val fieldStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface)
    val cursor = SolidColor(colors.onSurface)
    val inputFilter = remember(maxLength) { maxLength?.let { InputTransformation.maxLengthTrim(it) } }
    val actionHandler = KeyboardActionHandler {
        when (imeAction) {
            ImeAction.Done, ImeAction.Search -> finish(submit)
            else -> finish(next)
        }
    }
    val decorator = TextFieldDecorator { inner ->
        Box(contentAlignment = Alignment.CenterStart) {
            if (textState.text.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
            inner()
        }
    }
    val fieldModifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (compact) 12.dp else 16.dp)
        .focusRequester(textFocus)
        .semantics { contentDescription = label }.onFocusChanged {
            editing = it.isFocused
            if (!it.isFocused) keyboard?.hide()
        }
        .onPreviewKeyEvent { event ->
            when (event.key) {
                Key.Back, Key.Escape -> { if (event.type == KeyEventType.KeyUp) stopEditing(); true }
                Key.DirectionDown -> { if (event.type == KeyEventType.KeyDown) finish(down); true }
                Key.DirectionRight -> {
                    if (textState.selection.collapsed && textState.selection.end == textState.text.length) {
                        if (event.type == KeyEventType.KeyDown) finish(next)
                        true
                    } else false
                }
                else -> false
            }
        }
    Column(modifier) {
        if (showLabel) Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = 8.dp))
        val surfaceInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        Surface(onClick = { editing = true; textFocus.requestFocus(); keyboard?.show() },
            interactionSource = surfaceInteraction,
            modifier = Modifier.fillMaxWidth().heightIn(min = if (compact) MatrixControlStyle.headerButtonSize else MatrixControlStyle.fieldHeight)
                .matrixFocusScale(surfaceInteraction).focusRequester(focus),
            shape = ClickableSurfaceDefaults.shape(MatrixControlStyle.shape),
            scale = ClickableSurfaceDefaults.scale(scale = 1f, focusedScale = 1f, pressedScale = 1f),
            colors = ClickableSurfaceDefaults.colors(containerColor = MatrixControlStyle.fill(colors), contentColor = colors.onSurface,
                focusedContainerColor = MatrixControlStyle.fill(colors), focusedContentColor = colors.onSurface),
            border = ClickableSurfaceDefaults.border(border = Border(MatrixControlStyle.stroke(colors)), focusedBorder = Border(BorderStroke(1.5.dp, colors.onSurface)))) {
            if (secret) {
                BasicSecureTextField(
                    state = textState,
                    inputTransformation = inputFilter,
                    textStyle = fieldStyle,
                    cursorBrush = cursor,
                    textObfuscationMode = TextObfuscationMode.Hidden,
                    keyboardOptions = KeyboardOptions(imeAction = imeAction),
                    onKeyboardAction = actionHandler,
                    decorator = decorator,
                    modifier = fieldModifier,
                )
            } else {
                BasicTextField(
                    state = textState,
                    inputTransformation = inputFilter,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = fieldStyle,
                    cursorBrush = cursor,
                    keyboardOptions = KeyboardOptions(imeAction = imeAction),
                    onKeyboardAction = actionHandler,
                    decorator = decorator,
                    modifier = fieldModifier,
                )
            }
        }
    }
}

/** TV keyboard stays local to the field; Back closes editing before leaving the page. */
@Composable
internal fun SettingsForm(title: String, help: String, fields: List<FormField>, back: () -> Unit, save: (Map<String, String>) -> Unit) {
    val values = remember(title) { mutableStateMapOf<String, String>().apply { fields.forEach { put(it.key, it.initial) } } }
    val fieldKeys = remember(fields) { fields.map { it.key } }
    val fieldFocus = remember(title, fieldKeys) { fields.map { FocusRequester() } }
    val saveFocus = remember { FocusRequester() }
    val list = rememberLazyListState()
    val cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = .5f, behindFraction = .5f) }
    val scope = rememberCoroutineScope()
    var showSecrets by remember(title) { mutableStateOf(false) }
    val hasSecrets = fields.any { it.secret }
    fun finishEditing(target: FocusRequester) {
        scope.launch {
            val index = if (target === saveFocus) fields.size else fieldFocus.indexOf(target).coerceAtLeast(0)
            list.scrollToItem(index); withFrameNanos { }; target.requestFocus()
        }
    }
    Column {
        MatrixPageHeader(title, back)
        Text(help, Modifier.padding(start = MatrixLayout.focusInset, end = MatrixLayout.focusInset, bottom = 16.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        MatrixScrollViewport(Modifier.weight(1f)) {
        LazyColumn(Modifier.fillMaxSize().matrixScrollEdges({ list.canScrollBackward }, { list.canScrollForward }),
            state = list, cacheWindow = cacheWindow,
            verticalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(MatrixLayout.focusInset)) {
            itemsIndexed(fields, key = { _, field -> field.key }) { index, field ->
                MatrixTextEntry(field.label, values[field.key].orEmpty(), { values[field.key] = it }, fieldFocus[index],
                    secret = field.secret && !showSecrets, imeAction = if (index == fields.lastIndex) ImeAction.Done else ImeAction.Next,
                    next = { finishEditing(fieldFocus.getOrNull(index + 1) ?: saveFocus) })
            }

            item(key = "actions") {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp, androidx.compose.ui.Alignment.End)) {
                    if (hasSecrets) {
                        MatrixIconButton(icon = if (showSecrets) R.drawable.ic_visibility_off else R.drawable.ic_visibility,
                            label = if (showSecrets) "Hide key" else "Show key", onClick = { showSecrets = !showSecrets })
                    }
                    MatrixButton(onClick = back, role = MatrixControlRole.Secondary) { Text("Cancel") }
                    MatrixButton(onClick = { save(values.toMap()) }, modifier = Modifier.focusRequester(saveFocus), role = MatrixControlRole.Commit) { Text("Save") }
                }
            }
        }
        }
    }
    LaunchedEffect(title) { withFrameNanos { }; (fieldFocus.firstOrNull() ?: saveFocus).requestFocus() }
}

/** Loading/error states use the same card surfaces as the content that replaces them. */
@Composable
internal fun MatrixLoadState(message: String, loading: Boolean = false) {
    val pulse: State<Float>? = if (loading && LocalMatrixCapabilities.current.transitions) {
        val transition = rememberInfiniteTransition(label = "loadPulse")
        transition.animateFloat(
            initialValue = 0.42f,
            targetValue = 0.80f,
            animationSpec = infiniteRepeatable(
                tween(950, easing = FastOutSlowInEasing),
                RepeatMode.Reverse,
            ),
            label = "loadPulseAlpha",
        )
    } else null
    val barColor = MaterialTheme.colorScheme.surfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp)) {
        Text(message, style = MaterialTheme.typography.bodyMedium)
        if (loading) repeat(3) {
            Box(Modifier.fillMaxWidth(if (it == 2) .65f else 1f).height(56.dp)
                .graphicsLayer { alpha = pulse?.value ?: 0.72f }
                .background(barColor, MatrixCardDefaults.artworkShape))
        }
    }
}
