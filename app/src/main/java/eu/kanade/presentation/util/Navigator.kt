package eu.kanade.presentation.util

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.ScreenModelStore
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.core.screen.ScreenKey
import cafe.adriel.voyager.core.screen.uniqueScreenKey
import cafe.adriel.voyager.core.stack.StackEvent
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.transitions.ScreenTransitionContent
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import ibeezx.komikku.ui.LocalScreenScope
import ibeezx.komikku.ui.LocalSharedScope
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.plus
import soup.compose.material.motion.animation.materialSharedAxisX
import soup.compose.material.motion.animation.rememberSlideDistance

/**
 * For invoking back press to the parent activity
 */
val LocalBackPress: ProvidableCompositionLocal<(() -> Unit)?> = staticCompositionLocalOf { null }

interface Tab : cafe.adriel.voyager.navigator.tab.Tab {
    suspend fun onReselect(navigator: Navigator) {}

    // SY -->
    @Composable
    fun isEnabled(): Boolean = true
    // SY <--
}

abstract class Screen : Screen {

    override val key: ScreenKey = uniqueScreenKey
}

/**
 * A variant of ScreenModel.coroutineScope except with the IO dispatcher instead of the
 * main dispatcher.
 */
val ScreenModel.ioCoroutineScope: CoroutineScope
    get() = ScreenModelStore.getOrPutDependency(
        screenModel = this,
        name = "ScreenModelIoCoroutineScope",
        factory = { key -> CoroutineScope(Dispatchers.IO + SupervisorJob()) + CoroutineName(key) },
        onDispose = { scope -> scope.cancel() },
    )

interface AssistContentScreen {
    fun onProvideAssistUrl(): String?
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun DefaultNavigatorScreenTransition(
    navigator: Navigator,
    modifier: Modifier = Modifier,
) {
    val slideDistance = rememberSlideDistance()
    val fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    SharedTransitionLayout(modifier = modifier) {
        CompositionLocalProvider(LocalSharedScope provides this) {
            ScreenTransition(
                navigator = navigator,
                transition = {
                    // With a manga, only fade so that the cover is what moves
                    if (initialState is MangaScreen || targetState is MangaScreen) {
                        fadeIn(fadeInSpec) togetherWith fadeOut(fadeOutSpec)
                    } else {
                        materialSharedAxisX(
                            forward = navigator.lastEvent != StackEvent.Pop,
                            slideDistance = slideDistance,
                        )
                    }
                },
            )
        }
    }
}

@Composable
fun ScreenTransition(
    navigator: Navigator,
    transition: AnimatedContentTransitionScope<Screen>.() -> ContentTransform,
    modifier: Modifier = Modifier,
    content: ScreenTransitionContent = { it.Content() },
) {
    // KMK -->
    // Registered before the content so back handlers inside screens (and nested navigators) keep priority even
    // when everything is composed at once, e.g. after the activity is recreated.
    BackHandler(enabled = navigator.canPop, onBack = navigator::pop)
    // KMK <--

    AnimatedContent(
        targetState = navigator.lastItem,
        transitionSpec = transition,
        modifier = modifier,
        label = "transition",
        // KMK -->
        // Key children by the same key saveableState uses, like Voyager's ScreenTransition. Keying by equality
        // lets two screens sharing a key be composed at once (e.g. a restored copy of an object screen and the
        // object itself), crashing with "Key <screen.key>:transition was used multiple times".
        contentKey = { it.key },
        // KMK <--
    ) { screen ->
        val screenScope = this
        navigator.saveableState("transition", screen) {
            CompositionLocalProvider(LocalScreenScope provides screenScope) {
                content(screen)
            }
        }
    }
    // KMK: BackHandler moved above AnimatedContent
}
