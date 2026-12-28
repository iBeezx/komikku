package ibeezx.komikku.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Shrinks slightly while pressed and returns without bouncing. Quick taps still show the whole animation. */
fun Modifier.pressScale(
    interactionSource: InteractionSource,
    animationSpec: AnimationSpec<Float>,
    pressedScale: Float = 0.96f,
): Modifier = this then PressScaleElement(interactionSource, animationSpec, pressedScale)

private data class PressScaleElement(
    val interactionSource: InteractionSource,
    val animationSpec: AnimationSpec<Float>,
    val pressedScale: Float,
) : ModifierNodeElement<PressScaleNode>() {
    override fun create() = PressScaleNode(interactionSource, animationSpec, pressedScale)

    override fun update(node: PressScaleNode) = node.update(interactionSource, animationSpec, pressedScale)

    override fun InspectorInfo.inspectableProperties() {
        name = "pressScale"
        properties["pressedScale"] = pressedScale
    }
}

private class PressScaleNode(
    private var interactionSource: InteractionSource,
    private var animationSpec: AnimationSpec<Float>,
    private var pressedScale: Float,
) : Modifier.Node(), LayoutModifierNode {
    private val scale = Animatable(1f)
    private var job: Job? = null

    override fun onAttach() = observe()

    fun update(source: InteractionSource, spec: AnimationSpec<Float>, pressed: Float) {
        animationSpec = spec
        pressedScale = pressed
        if (source != interactionSource) {
            interactionSource = source
            observe()
        }
    }

    private fun observe() {
        job?.cancel()
        job = coroutineScope.launch {
            scale.snapTo(1f)
            // Events are handled in order, so the shrink finishes before the return starts
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> scale.animateTo(pressedScale, animationSpec)
                    is PressInteraction.Release, is PressInteraction.Cancel ->
                        scale.animateTo(1f, animationSpec)
                }
            }
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            // The value is read in the layer block, so each frame only updates the layer
            placeable.placeWithLayer(0, 0) {
                scaleX = scale.value
                scaleY = scale.value
            }
        }
    }
}
