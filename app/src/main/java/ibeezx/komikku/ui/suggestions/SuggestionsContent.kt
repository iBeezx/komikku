package ibeezx.komikku.ui.suggestions

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.tachiyomi.ui.browse.suggestions.SuggestionsScreenModel
import ibeezx.komikku.ui.aboveSharedCover
import ibeezx.komikku.ui.core.ForkShapes
import ibeezx.komikku.ui.pressScale
import ibeezx.komikku.ui.sharedCover
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen

/** Scrim and text over artwork stay dark and white in every theme, for contrast on any cover. */
private val artworkScrim = Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f))

@Composable
fun SuggestionsContent(
    state: SuggestionsScreenModel.State,
    contentPadding: PaddingValues,
    onRefresh: () -> Unit,
    onClickManga: (Manga) -> Unit,
    onResume: (HistoryWithRelations) -> Unit,
    onHide: (Manga) -> Unit,
) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    // Hoisted so that both lists keep their position when switching or coming back from a manga
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()

    if (state.isLoading && state.isEmpty) {
        LoadingScreen(Modifier.padding(contentPadding))
        return
    }

    val bottomPadding = contentPadding.calculateBottomPadding() + 16.dp

    // Part of this screen, not a sheet: a sheet is another window and the cover can't fly out of it
    if (showAll) {
        BackHandler { showAll = false }
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(104.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, contentType = "title") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    IconButton(onClick = { showAll = false }) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(MR.strings.action_bar_up_description),
                        )
                    }
                    Text(
                        text = stringResource(KMR.strings.suggestions_all),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            items(state.forYou, key = { it.id }, contentType = { "poster" }) { manga ->
                Poster(manga, { onClickManga(manga) }, { onHide(manga) }, Modifier.fillMaxWidth())
            }
        }
        return
    }

    PullRefresh(refreshing = state.isLoading, enabled = true, onRefresh = onRefresh) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (state.isEmpty) {
                item {
                    Text(
                        text = stringResource(KMR.strings.suggestions_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(32.dp),
                    )
                }
            }
            if (state.hero.isNotEmpty()) {
                item(key = "hero", contentType = "hero") {
                    Column {
                        SectionTitle(stringResource(KMR.strings.suggestions_all)) {
                            TextButton(onClick = { showAll = true }) {
                                Text(stringResource(KMR.strings.suggestions_view_all))
                            }
                        }
                        Hero(state.hero, onClickManga, onHide)
                    }
                }
            }
            if (state.continueReading.isNotEmpty()) {
                item(key = "continue", contentType = "continue") {
                    Column {
                        SectionTitle(stringResource(KMR.strings.suggestions_continue))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(state.continueReading, key = { it.mangaId }) { ContinueCard(it, onResume) }
                        }
                    }
                }
            }
            items(state.shelves, key = { "shelf-${it.seedTitle}" }, contentType = { "shelf" }) { shelf ->
                Shelf(stringResource(KMR.strings.suggestions_because, shelf.seedTitle), shelf.mangas, onClickManga, onHide)
            }
            if (state.latest.isNotEmpty()) {
                item(key = "latest", contentType = "shelf") {
                    Shelf(stringResource(KMR.strings.suggestions_latest), state.latest, onClickManga, onHide)
                }
            }
            if (state.popular.isNotEmpty()) {
                item(key = "popular", contentType = "shelf") {
                    Shelf(stringResource(KMR.strings.suggestions_popular), state.popular, onClickManga, onHide)
                }
            }
        }
    }
}

/** One large featured cover with two smaller ones beside it. */
@Composable
private fun Hero(mangas: List<Manga>, onClick: (Manga) -> Unit, onHide: (Manga) -> Unit) {
    val featured = mangas.first()
    Row(
        modifier = Modifier.padding(horizontal = 16.dp).height(340.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ArtCard(
            manga = featured,
            onClick = { onClick(featured) },
            onHide = { onHide(featured) },
            shape = ForkShapes.card,
            modifier = Modifier.weight(1.5f).fillMaxHeight(),
        ) {
            // Stays above the flying cover, so the title doesn't vanish and pop back when it lands.
            // The overlay ignores the card's clip, so this layer has its own.
            Box(
                Modifier.matchParentSize()
                    .aboveSharedCover()
                    .clip(ForkShapes.card)
                    .background(artworkScrim),
            ) {
                Text(
                    text = featured.title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                )
            }
        }
        if (mangas.size > 1) {
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                mangas.drop(1).forEach { manga ->
                    ArtCard(
                        manga = manga,
                        onClick = { onClick(manga) },
                        onHide = { onHide(manga) },
                        shape = ForkShapes.card,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** Clickable cover. It flies to the manga page like the covers of the library. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ArtCard(
    manga: Manga,
    onClick: () -> Unit,
    onHide: () -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    var showMenu by remember { mutableStateOf(false) }
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.pressScale(interaction, MaterialTheme.motionScheme.fastSpatialSpec()),
    ) {
        Box(
            Modifier.fillMaxSize().combinedClickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick,
                onLongClick = { showMenu = true },
            ),
        ) {
            AsyncImage(
                model = manga.asMangaCover(),
                contentDescription = manga.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().sharedCover(manga.id),
            )
            overlay()
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(KMR.strings.suggestions_hide)) },
                    onClick = {
                        showMenu = false
                        onHide()
                    },
                )
            }
        }
    }
}

@Composable
private fun ContinueCard(history: HistoryWithRelations, onClick: (HistoryWithRelations) -> Unit) {
    Surface(
        onClick = { onClick(history) },
        shape = ForkShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.width(280.dp).height(128.dp),
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AsyncImage(
                model = history.coverData,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxHeight().aspectRatio(2f / 3f).clip(ForkShapes.small),
            )
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Text(
                    text = history.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (history.chapterNumber >= 0) {
                    Text(
                        text = stringResource(
                            KMR.strings.suggestions_chapter,
                            history.chapterNumber.toString().removeSuffix(".0"),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (history.totalCountCalculated > 0) {
                    val progress = history.readCountCalculated.toFloat() / history.totalCountCalculated
                    // Not the wavy one: that animates all the time and costs a redraw on every frame
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, action: @Composable () -> Unit = {}) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        action()
    }
}

@Composable
private fun Shelf(title: String, mangas: List<Manga>, onClick: (Manga) -> Unit, onHide: (Manga) -> Unit) {
    Column {
        SectionTitle(title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(mangas, key = { it.id }) {
                Poster(it, { onClick(it) }, { onHide(it) }, Modifier.width(120.dp))
            }
        }
    }
}

@Composable
private fun Poster(manga: Manga, onClick: () -> Unit, onHide: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        ArtCard(manga, onClick, onHide, ForkShapes.card, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
        Text(
            text = manga.title,
            style = MaterialTheme.typography.labelLarge,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
