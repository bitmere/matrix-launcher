package com.matrix.launcher

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Holds the latest focused card/item id without triggering parent recomposition on D-pad moves. */
internal class FocusedCardRef(var id: String?)

internal val focusedCardRefSaver: Saver<FocusedCardRef, Any> = Saver(
    save = { it.id ?: "" },
    restore = { FocusedCardRef((it as? String)?.ifEmpty { null }) },
)

/** Requests focus without throwing if a lazy item detached or disposed mid-frame. */
internal fun FocusRequester.requestFocusSafely(): Boolean =
    runCatching { requestFocus() }.isSuccess

/**
 * Throttles held D-pad directional repeats without recompositions so rapid key
 * repeats do not flood focus traversal and HWUI on constrained TV GPUs.
 * First presses (`repeatCount == 0`) always pass straight through.
 */
internal fun Modifier.dpadRepeatThrottle(
    horizontalGateMs: Long = 80L,
    verticalGateMs: Long = 112L,
): Modifier = this.then(DpadRepeatThrottleElement(horizontalGateMs, verticalGateMs))

private data class DpadRepeatThrottleElement(
    val horizontalGateMs: Long,
    val verticalGateMs: Long,
) : ModifierNodeElement<DpadRepeatThrottleNode>() {
    override fun create() = DpadRepeatThrottleNode(horizontalGateMs, verticalGateMs)
    override fun update(node: DpadRepeatThrottleNode) = node.update(horizontalGateMs, verticalGateMs)
    override fun InspectorInfo.inspectableProperties() {
        name = "dpadRepeatThrottle"
        properties["horizontalGateMs"] = horizontalGateMs
        properties["verticalGateMs"] = verticalGateMs
    }
}

private class DpadRepeatThrottleNode(
    private var horizontalGateMs: Long,
    private var verticalGateMs: Long,
) : KeyInputModifierNode, CompositionLocalConsumerModifierNode, Modifier.Node() {
    override val shouldAutoInvalidate: Boolean = false
    private var hasRepeat = false
    private var lastRepeatMs = 0L

    fun update(nextHorizontal: Long, nextVertical: Long) {
        horizontalGateMs = nextHorizontal
        verticalGateMs = nextVertical
    }

    override fun onPreKeyEvent(event: KeyEvent): Boolean {
        val native = event.nativeKeyEvent
        if (native.action != AndroidKeyEvent.ACTION_DOWN) return false
        val direction = when (native.keyCode) {
            AndroidKeyEvent.KEYCODE_DPAD_UP -> FocusDirection.Up
            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> FocusDirection.Down
            AndroidKeyEvent.KEYCODE_DPAD_LEFT -> FocusDirection.Left
            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> FocusDirection.Right
            else -> return false
        }
        if (native.repeatCount == 0) {
            hasRepeat = false
            return false
        }
        val isVertical = direction == FocusDirection.Up || direction == FocusDirection.Down
        val gateMs = if (isVertical) verticalGateMs else horizontalGateMs
        val now = native.eventTime
        if (hasRepeat && now >= lastRepeatMs && now - lastRepeatMs < gateMs) return true
        hasRepeat = true
        lastRepeatMs = now
        currentValueOf(LocalFocusManager).moveFocus(direction)
        return true
    }

    override fun onKeyEvent(event: KeyEvent): Boolean = false
}

/**
 * Library scale targets must all be 1: this is the sole changing scale, not a multiplier.
 * Uses a Modifier.Node + placeWithLayer so focus/press moves trigger ZERO recompositions or relayouts.
 */
@Composable
internal fun Modifier.matrixFocusScale(interaction: MutableInteractionSource): Modifier =
    this.then(FocusScaleElement(interaction, LocalMatrixCapabilities.current.transitions))

private data class FocusScaleElement(
    val interaction: MutableInteractionSource,
    val animate: Boolean,
) : ModifierNodeElement<FocusScaleNode>() {
    override fun create() = FocusScaleNode(interaction, animate)
    override fun update(node: FocusScaleNode) = node.update(interaction, animate)
    override fun InspectorInfo.inspectableProperties() {
        name = "matrixFocusScale"
        properties["animate"] = animate
    }
}

private class FocusScaleNode(
    private var interaction: MutableInteractionSource,
    private var animate: Boolean,
) : Modifier.Node(), LayoutModifierNode {
    private val scale = Animatable(1f)
    private var observerJob: Job? = null
    private var animJob: Job? = null
    private var isFocused = false
    private var isPressed = false

    override fun onAttach() {
        observe()
    }

    override fun onDetach() {
        animJob?.cancel()
        animJob = null
        observerJob?.cancel()
        observerJob = null
    }

    fun update(nextInteraction: MutableInteractionSource, nextAnimate: Boolean) {
        val changed = interaction !== nextInteraction
        interaction = nextInteraction
        animate = nextAnimate
        if (changed && isAttached) {
            isFocused = false
            isPressed = false
            observe()
            applyTarget()
        }
    }

    private fun observe() {
        observerJob?.cancel()
        observerJob = coroutineScope.launch {
            interaction.interactions.collect { event ->
                when (event) {
                    is FocusInteraction.Focus -> isFocused = true
                    is FocusInteraction.Unfocus -> isFocused = false
                    is PressInteraction.Press -> isPressed = true
                    is PressInteraction.Release, is PressInteraction.Cancel -> isPressed = false
                }
                applyTarget()
            }
        }
    }

    private fun applyTarget() {
        val target = MatrixFocusMotion.target(isFocused, isPressed, MatrixLayout.cardFocusScale)
        animJob?.cancel()
        animJob = coroutineScope.launch {
            if (animate) {
                scale.animateTo(
                    target,
                    spring(
                        stiffness = MatrixFocusMotion.stiffness,
                        dampingRatio = MatrixFocusMotion.damping,
                        visibilityThreshold = MatrixFocusMotion.threshold,
                    ),
                )
            } else {
                scale.snapTo(target)
            }
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val s = scale.value
                scaleX = s
                scaleY = s
            }
        }
    }
}
