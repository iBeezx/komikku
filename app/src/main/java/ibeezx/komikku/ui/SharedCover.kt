@file:OptIn(ExperimentalSharedTransitionApi::class, ExperimentalAnimationApi::class)

package ibeezx.komikku.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import ibeezx.komikku.ui.core.ForkShapes

val LocalSharedScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalScreenScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** False for library pages that are not visible: a manga in two categories must not repeat its key */
val LocalSharedCoverEnabled = compositionLocalOf { true }

/** The cover with the same manga id flies and grows between two screens */
@Composable
fun Modifier.sharedCover(mangaId: Long): Modifier {
    val shared = LocalSharedScope.current ?: return this
    val screen = LocalScreenScope.current ?: return this
    if (!LocalSharedCoverEnabled.current) return this
    val boundsSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Rect>().settlingAt(Rect.VisibilityThreshold)
    return with(shared) {
        this@sharedCover.sharedElement(
            rememberSharedContentState("cover-$mangaId"),
            animatedVisibilityScope = screen,
            boundsTransform = { _, _ -> boundsSpec },
            clipInOverlayDuringTransition = OverlayClip(ForkShapes.card),
        )
    }
}

/** For what is drawn on top of a shared cover: it stays on top during the transition and fades with its screen */
@Composable
fun Modifier.aboveSharedCover(): Modifier {
    val shared = LocalSharedScope.current ?: return this
    val screen = LocalScreenScope.current ?: return this
    if (!LocalSharedCoverEnabled.current) return this
    val fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    return with(shared) {
        with(screen) {
            this@aboveSharedCover
                .renderInSharedTransitionScopeOverlay(zIndexInOverlay = 1f)
                .animateEnterExit(enter = fadeIn(fadeInSpec), exit = fadeOut(fadeOutSpec))
        }
    }
}

/** A spring stops once it is within half a pixel, so the cover leaves the overlay as soon as it lands */
private fun FiniteAnimationSpec<Rect>.settlingAt(threshold: Rect): FiniteAnimationSpec<Rect> =
    if (this is SpringSpec<Rect>) spring(dampingRatio, stiffness, threshold) else this
