package com.matrix.launcher

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val FOCUSED_Z_INDEX = 0.5f
private const val UNFOCUSED_Z_INDEX = 0f
private const val FOCUS_IN_MS = 280
private const val FOCUS_OUT_MS = 140
private const val LONG_PRESS_MS = 380L
private val FOCUS_EASING = CubicBezierEasing(0f, 0f, 0.2f, 1f)
private val Z_INDEX_SPRING = spring<Float>(visibilityThreshold = 0.01f)

private fun isSelectKey(keyCode: Int): Boolean = when (keyCode) {
    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
    AndroidKeyEvent.KEYCODE_ENTER,
    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
    AndroidKeyEvent.KEYCODE_BUTTON_A -> true
    else -> false
}

/**
 * Lightweight card focus state shared between the unscaled focus/input node,
 * the layout scale/z-index node, and the inner artwork chrome draw node.
 * Triggers zero recompositions on focus, unfocus, or press.
 */
@Stable
internal class MatrixCardFocusBridge {
    var focused: Boolean = false
        private set
    var pressed: Boolean = false
        private set
    internal var visualNode: CardVisualNode? = null
    internal var chromeNode: ArtworkChromeNode? = null

    fun setFocused(nowFocused: Boolean) {
        if (focused == nowFocused) return
        focused = nowFocused
        if (!nowFocused && pressed) pressed = false
        visualNode?.onFocusChanged(nowFocused)
        chromeNode?.onFocusChanged(nowFocused)
    }

    fun setPressed(nowPressed: Boolean) {
        if (pressed == nowPressed) return
        pressed = nowPressed
        visualNode?.onPressChanged(nowPressed)
        chromeNode?.onPressChanged(nowPressed)
    }

    fun clear() {
        focused = false
        pressed = false
    }
}

/**
 * Drop-in lean replacement for TV Material `ClassicCard` on Home and grids:
 * keeps `.focusable()` outside the scale layer so `bringIntoView` and focus
 * rectangles always use unscaled layout bounds, elevates the focused card on
 * `zIndex`, and drives scale with a smooth decelerating curve (no extra
 * `Surface` wrappers, `MutableInteractionSource`, or `LaunchedEffect` lag).
 */
@Composable
internal fun MatrixFocusCard(
    bridge: MatrixCardFocusBridge,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val animate = LocalMatrixCapabilities.current.transitions
    Column(
        modifier = modifier
            .then(CardFocusInputElement(bridge, onClick = onClick, onLongClick = onLongClick))
            .focusable(interactionSource = null)
            .then(CardVisualElement(bridge, animate)),
        content = content,
    )
}

/** Draws the cached luminous halo + crisp concentric rim directly in the artwork's single draw pass. */
internal fun Modifier.matrixArtworkFocusChrome(
    bridge: MatrixCardFocusBridge,
    borderHolder: MatrixGlassBorderHolder,
    palette: ArtworkPalette,
): Modifier = this.then(ArtworkChromeElement(bridge, borderHolder, palette))

private data class CardFocusInputElement(
    val bridge: MatrixCardFocusBridge,
    val onClick: (() -> Unit)?,
    val onLongClick: (() -> Unit)?,
) : ModifierNodeElement<CardFocusInputNode>() {
    override fun create() = CardFocusInputNode(bridge, onClick, onLongClick)
    override fun update(node: CardFocusInputNode) = node.update(bridge, onClick, onLongClick)
    override fun InspectorInfo.inspectableProperties() { name = "matrixCardFocusInput" }
}

private class CardFocusInputNode(
    private var bridge: MatrixCardFocusBridge,
    private var onClick: (() -> Unit)?,
    private var onLongClick: (() -> Unit)?,
) : FocusEventModifierNode, KeyInputModifierNode, SemanticsModifierNode, Modifier.Node() {
    override val shouldAutoInvalidate: Boolean = false
    override val shouldMergeDescendantSemantics: Boolean = true
    private var holdJob: Job? = null
    private var sawDown = false
    private var longPressed = false

    fun update(nextBridge: MatrixCardFocusBridge, nextClick: (() -> Unit)?, nextLongClick: (() -> Unit)?) {
        if (bridge !== nextBridge) {
            cancelHold()
            bridge.clear()
            bridge = nextBridge
        }
        onClick = nextClick
        onLongClick = nextLongClick
    }

    override fun onDetach() {
        cancelHold()
        bridge.clear()
    }

    override fun onReset() {
        cancelHold()
        bridge.clear()
    }

    private fun cancelHold() {
        holdJob?.cancel()
        holdJob = null
        sawDown = false
        longPressed = false
    }

    override fun onFocusEvent(focusState: FocusState) {
        if (!focusState.isFocused) cancelHold()
        bridge.setFocused(focusState.isFocused)
    }

    override fun onPreKeyEvent(event: KeyEvent): Boolean = false

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (onClick == null && onLongClick == null) return false
        val native = event.nativeKeyEvent
        if (!isSelectKey(native.keyCode)) return false
        when (native.action) {
            AndroidKeyEvent.ACTION_DOWN -> if (native.repeatCount == 0 && !sawDown) {
                sawDown = true
                longPressed = false
                bridge.setPressed(true)
                val hold = onLongClick
                if (hold != null && isAttached) {
                    holdJob?.cancel()
                    holdJob = coroutineScope.launch {
                        delay(LONG_PRESS_MS)
                        holdJob = null
                        longPressed = true
                        bridge.setPressed(false)
                        hold()
                    }
                }
            }
            AndroidKeyEvent.ACTION_UP -> {
                // Swallow orphan UPs whose DOWN belonged to another card/row.
                if (!sawDown) return true
                val didLongPress = longPressed
                cancelHold()
                bridge.setPressed(false)
                if (!didLongPress) onClick?.invoke()
            }
        }
        return true
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        onClick?.let { click -> onClick { click(); true } }
        onLongClick?.let { hold -> onLongClick { hold(); true } }
    }
}

private data class CardVisualElement(
    val bridge: MatrixCardFocusBridge,
    val animate: Boolean,
) : ModifierNodeElement<CardVisualNode>() {
    override fun create() = CardVisualNode(bridge, animate)
    override fun update(node: CardVisualNode) = node.update(bridge, animate)
    override fun InspectorInfo.inspectableProperties() { name = "matrixCardVisual" }
}

internal class CardVisualNode(
    private var bridge: MatrixCardFocusBridge,
    private var animate: Boolean,
) : LayoutModifierNode, Modifier.Node() {
    override val shouldAutoInvalidate: Boolean = false
    private var focused = false
    private var pressed = false
    private var directZ = UNFOCUSED_Z_INDEX
    private var zAnim: Animatable<Float, AnimationVector1D>? = null
    private var zJob: Job? = null
    private var scaleAnim: Animatable<Float, AnimationVector1D>? = null
    private var scaleJob: Job? = null

    fun update(nextBridge: MatrixCardFocusBridge, nextAnimate: Boolean) {
        val changed = bridge !== nextBridge
        if (changed) {
            if (bridge.visualNode === this) bridge.visualNode = null
            bridge = nextBridge
            if (isAttached) bridge.visualNode = this
        }
        animate = nextAnimate
        if (changed && isAttached) syncFromBridge()
    }

    override fun onAttach() {
        bridge.visualNode = this
        if (bridge.focused || bridge.pressed) syncFromBridge()
    }

    override fun onDetach() {
        if (bridge.visualNode === this) bridge.visualNode = null
        clearState()
    }

    override fun onReset() {
        clearState()
        if (isAttached) invalidatePlacement()
    }

    private fun clearState() {
        zJob?.cancel(); zJob = null
        scaleJob?.cancel(); scaleJob = null
        focused = false
        pressed = false
        directZ = UNFOCUSED_Z_INDEX
        zAnim = null
        scaleAnim = null
    }

    private fun syncFromBridge() {
        val nowFocused = bridge.focused
        val nowPressed = bridge.pressed
        if (focused != nowFocused || pressed != nowPressed) {
            focused = nowFocused
            pressed = nowPressed
            applyTargets()
        }
    }

    fun onFocusChanged(nowFocused: Boolean) {
        if (focused == nowFocused) return
        focused = nowFocused
        if (!nowFocused && pressed) pressed = false
        applyTargets()
    }

    fun onPressChanged(nowPressed: Boolean) {
        if (pressed == nowPressed) return
        pressed = nowPressed
        applyTargets()
    }

    private fun applyTargets() {
        val zTarget = if (focused) FOCUSED_Z_INDEX else UNFOCUSED_Z_INDEX
        val targetScale = if (focused && !pressed) MatrixLayout.cardFocusScale else 1f
        if (!isAttached) {
            directZ = zTarget
            return
        }
        if (animate) {
            val zA = zAnim ?: Animatable(directZ).also { zAnim = it; invalidatePlacement() }
            zJob?.cancel()
            zJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                zA.animateTo(zTarget, Z_INDEX_SPRING)
            }
            if (targetScale != 1f || scaleAnim != null) {
                val sA = scaleAnim ?: Animatable(1f).also { scaleAnim = it; invalidatePlacement() }
                if (sA.targetValue != targetScale || scaleJob?.isActive != true) {
                    val ms = if (targetScale > 1f) FOCUS_IN_MS else FOCUS_OUT_MS
                    scaleJob?.cancel()
                    scaleJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                        sA.animateTo(targetScale, tween(durationMillis = ms, easing = FOCUS_EASING))
                    }
                }
            }
        } else {
            directZ = zTarget
            zAnim = null
            scaleAnim = null
            invalidatePlacement()
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            val z = zAnim?.value ?: directZ
            val sA = scaleAnim
            if (sA != null) {
                placeable.placeWithLayer(0, 0, zIndex = z) {
                    val s = sA.value
                    scaleX = s
                    scaleY = s
                }
            } else {
                placeable.place(0, 0, zIndex = z)
            }
        }
    }
}

private data class ArtworkChromeElement(
    val bridge: MatrixCardFocusBridge,
    val borderHolder: MatrixGlassBorderHolder,
    val palette: ArtworkPalette,
) : ModifierNodeElement<ArtworkChromeNode>() {
    override fun create() = ArtworkChromeNode(bridge, borderHolder, palette)
    override fun update(node: ArtworkChromeNode) = node.update(bridge, borderHolder, palette)
    override fun InspectorInfo.inspectableProperties() { name = "matrixArtworkFocusChrome" }
}

internal class ArtworkChromeNode(
    private var bridge: MatrixCardFocusBridge,
    private var borderHolder: MatrixGlassBorderHolder,
    private var palette: ArtworkPalette,
) : DrawModifierNode, Modifier.Node() {
    override val shouldAutoInvalidate: Boolean = false
    private var focused = false
    private var pressed = false
    private var epoch = 0
    private val version = mutableIntStateOf(0)

    fun update(nextBridge: MatrixCardFocusBridge, nextHolder: MatrixGlassBorderHolder, nextPalette: ArtworkPalette) {
        val bridgeChanged = bridge !== nextBridge
        val paletteChanged = palette != nextPalette || borderHolder !== nextHolder
        if (bridgeChanged) {
            if (bridge.chromeNode === this) bridge.chromeNode = null
            bridge = nextBridge
            if (isAttached) bridge.chromeNode = this
        }
        borderHolder = nextHolder
        palette = nextPalette
        if (bridgeChanged) {
            focused = bridge.focused
            pressed = bridge.pressed
            bump()
        } else if (paletteChanged && (focused || pressed)) {
            bump()
        }
    }

    override fun onAttach() {
        bridge.chromeNode = this
        if (bridge.focused != focused || bridge.pressed != pressed) {
            focused = bridge.focused
            pressed = bridge.pressed
            bump()
        }
    }

    override fun onDetach() {
        if (bridge.chromeNode === this) bridge.chromeNode = null
        focused = false
        pressed = false
    }

    override fun onReset() {
        val had = focused || pressed
        focused = false
        pressed = false
        if (had && isAttached) bump()
    }

    fun onFocusChanged(nowFocused: Boolean) {
        if (focused == nowFocused) return
        focused = nowFocused
        if (!nowFocused && pressed) pressed = false
        bump()
    }

    fun onPressChanged(nowPressed: Boolean) {
        if (pressed == nowPressed) return
        pressed = nowPressed
        bump()
    }

    private fun bump() {
        if (!isAttached) return
        version.intValue = ++epoch
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        // Subscribe the enclosing placeWithLayer DisplayList so focus/palette flips re-record cleanly.
        version.intValue
        val showBorder = focused || pressed
        val showGlow = focused && !pressed
        if (!showBorder && !showGlow) {
            drawContent()
            return
        }
        val stroke = MatrixLayout.focusOutlineWidth.toPx()
        val offset = MatrixLayout.focusOutlineOffset.toPx() + stroke * 0.5f
        val reflection = borderHolder.resolve(
            size.width, size.height, offset, MatrixLayout.cardCorner.toPx() + offset,
            stroke, MatrixLayout.focusHaloSpread.toPx(), palette,
        )
        if (showGlow && reflection != null) {
            drawIntoCanvas { reflection.drawGlow(it.nativeCanvas, 0f, 1f, useAgslGlow = false) }
        }
        drawContent()
        if (showBorder && reflection != null) {
            drawIntoCanvas { reflection.draw(it.nativeCanvas, 0f, 1f) }
        }
    }
}
