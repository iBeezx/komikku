package eu.kanade.tachiyomi.ui.browse.suggestions

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabContent
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import ibeezx.komikku.ui.suggestions.SuggestionsContent
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun Screen.suggestionsTab(screenModel: SuggestionsScreenModel): TabContent {
    val navigator = LocalNavigator.currentOrThrow
    val context = LocalContext.current
    val state by screenModel.state.collectAsState()
    val scope = rememberCoroutineScope()
    val hiddenMessage = stringResource(KMR.strings.suggestions_hidden)
    val undoLabel = stringResource(KMR.strings.suggestions_undo)

    return TabContent(
        titleRes = KMR.strings.suggestions_tab,
        actions = listOfNotNull<AppBar.AppBarAction>(
            AppBar.Action(
                title = stringResource(MR.strings.action_global_search),
                icon = Icons.Outlined.TravelExplore,
                onClick = { navigator.push(GlobalSearchScreen()) },
            ),
            AppBar.Action(
                title = stringResource(KMR.strings.suggestions_refresh),
                icon = Icons.Outlined.Refresh,
                onClick = screenModel::refresh,
            ),
            AppBar.OverflowAction(
                title = stringResource(KMR.strings.suggestions_restore, state.hidden.size),
                onClick = screenModel::restoreHidden,
            ).takeIf { state.hidden.isNotEmpty() },
        ).toImmutableList(),
        content = { contentPadding, snackbarHostState ->
            LaunchedEffect(Unit) {
                screenModel.loadIfNeeded()
            }
            SuggestionsContent(
                state = state,
                contentPadding = contentPadding,
                onRefresh = screenModel::refresh,
                onClickManga = { navigator.push(MangaScreen(it.id, true)) },
                onResume = { history ->
                    screenModel.resume(history) { mangaId, chapterId ->
                        context.startActivity(ReaderActivity.newIntent(context, mangaId, chapterId))
                    }
                },
                onHide = { manga ->
                    screenModel.hide(manga)
                    scope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        val result = snackbarHostState.showSnackbar(
                            message = hiddenMessage,
                            actionLabel = undoLabel,
                            duration = SnackbarDuration.Long,
                        )
                        if (result == SnackbarResult.ActionPerformed) screenModel.unhide(manga)
                    }
                },
            )
        },
    )
}
