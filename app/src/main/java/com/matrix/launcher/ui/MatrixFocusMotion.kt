package com.matrix.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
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
