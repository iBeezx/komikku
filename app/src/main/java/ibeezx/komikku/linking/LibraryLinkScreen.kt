package ibeezx.komikku.linking

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.category.visualName
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import ibeezx.komikku.ui.core.ForkShapes
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen

private enum class LinkFilter { READY, CHOOSE, NOT_FOUND, LINKED }

/** Links many library titles to a tracker: scan, check the matches, confirm. */
class LibraryLinkScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { LibraryLinkScreenModel() }
        val state by screenModel.state.collectAsState()

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(KMR.strings.link_title),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            val session = state.session
            when {
                state.isLoading -> LoadingScreen(Modifier.padding(contentPadding))
                session == null -> Setup(state, screenModel, contentPadding)
                else -> Review(state, session, screenModel, contentPadding)
            }
        }

        state.picker?.let { Picker(it, screenModel) }
    }
}

@Composable
private fun Setup(
    state: LibraryLinkScreenModel.State,
    model: LibraryLinkScreenModel,
    contentPadding: PaddingValues,
) {
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(
                text = stringResource(KMR.strings.link_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
            if (state.trackers.isEmpty()) {
                Text(stringResource(KMR.strings.link_no_tracker), Modifier.padding(16.dp))
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.trackers.take(3).forEach { TrackerChip(it.id, it.name, state.trackerId, model) }
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.trackers.drop(3).forEach { TrackerChip(it.id, it.name, state.trackerId, model) }
            }
            state.categories.forEach { (category, count) ->
                ListItem(
                    headlineContent = { Text(category.visualName) },
                    supportingContent = { Text(stringResource(KMR.strings.link_titles, count)) },
                    trailingContent = {
                        Checkbox(checked = category.id in state.checkedCategories, onCheckedChange = null)
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { model.toggleCategory(category.id) },
                )
            }
        }
        BottomButton(
            text = stringResource(KMR.strings.link_scan),
            enabled = state.trackerId != null && state.checkedCategories.isNotEmpty() && !state.isRunning,
            onClick = model::scan,
        )
    }
}

@Composable
private fun TrackerChip(id: Long, name: String, selected: Long?, model: LibraryLinkScreenModel) {
    FilterChip(selected = id == selected, onClick = { model.selectTracker(id) }, label = { Text(name) })
}

@Composable
private fun Review(
    state: LibraryLinkScreenModel.State,
    session: LinkSession,
    model: LibraryLinkScreenModel,
    contentPadding: PaddingValues,
) {
    var filter by rememberSaveable { mutableStateOf(LinkFilter.READY) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    // A title linked from its own page in the meantime no longer needs anything here
    val linkedIds = remember(state.linked) { state.linked.map { it.mangaId }.toSet() }
    val groups = remember(session, linkedIds) {
        session.items
            .filter {
                it.status != LinkStatus.PENDING && it.status != LinkStatus.LINKED && it.mangaId !in linkedIds
            }
            .groupBy {
                when (it.status) {
                    LinkStatus.READY -> LinkFilter.READY
                    LinkStatus.REVIEW -> LinkFilter.CHOOSE
                    else -> LinkFilter.NOT_FOUND
                }
            }
    }
    val pending = session.items.count { it.status == LinkStatus.PENDING }
    val selected = groups[LinkFilter.READY].orEmpty().count { it.selected }

    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        if (state.isRunning) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(
                    KMR.strings.link_progress,
                    session.items.size - pending,
                    session.items.size,
                ),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            when {
                state.isRunning -> TextButton(onClick = model::stop) {
                    Text(stringResource(KMR.strings.link_stop))
                }
                pending > 0 -> TextButton(onClick = model::resume) {
                    Text(stringResource(KMR.strings.link_resume))
                }
            }
            TextButton(onClick = model::reset) { Text(stringResource(KMR.strings.link_restart)) }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LinkFilter.entries.forEach { entry ->
                val label = when (entry) {
                    LinkFilter.READY -> KMR.strings.link_ready
                    LinkFilter.CHOOSE -> KMR.strings.link_to_choose
                    LinkFilter.NOT_FOUND -> KMR.strings.link_no_results
                    LinkFilter.LINKED -> KMR.strings.link_linked
                }
                val count = if (entry == LinkFilter.LINKED) state.linked.size else groups[entry].orEmpty().size
                FilterChip(
                    selected = filter == entry,
                    onClick = { filter = entry },
                    label = { Text("${stringResource(label)} ($count)") },
                )
            }
        }
        if (filter == LinkFilter.NOT_FOUND && !state.isRunning && groups[filter].orEmpty().isNotEmpty()) {
            TextButton(onClick = model::retryNotFound, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(stringResource(KMR.strings.link_retry))
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (filter == LinkFilter.LINKED) {
                items(state.linked, key = { it.mangaId }) { linked ->
                    TitleRow(state.mangas[linked.mangaId], linked.title, linked.trackTitle)
                }
            } else {
                items(groups[filter].orEmpty(), key = { it.mangaId }) { item ->
                    val match = item.candidate?.title ?: when (item.status) {
                        LinkStatus.NOT_FOUND -> stringResource(KMR.strings.link_not_found)
                        LinkStatus.ERROR -> stringResource(KMR.strings.link_error)
                        else -> stringResource(KMR.strings.link_options, item.options.size)
                    }
                    TitleRow(
                        manga = state.mangas[item.mangaId],
                        title = item.title,
                        match = match,
                        modifier = Modifier.clickable(enabled = !state.isRunning) { model.openPicker(item) },
                        trailing = if (item.status == LinkStatus.READY) {
                            { Checkbox(checked = item.selected, onCheckedChange = { model.toggle(item) }) }
                        } else {
                            null
                        },
                    )
                }
            }
        }
        BottomButton(
            text = stringResource(KMR.strings.link_selected, selected),
            enabled = selected > 0 && !state.isRunning,
            onClick = { confirm = true },
        )
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(KMR.strings.link_selected, selected)) },
            text = { Text(stringResource(KMR.strings.link_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirm = false
                        model.link()
                    },
                ) { Text(stringResource(MR.strings.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text(stringResource(MR.strings.action_cancel)) }
            },
        )
    }
}

@Composable
private fun TitleRow(
    manga: Manga?,
    title: String,
    match: String,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    ListItem(
        leadingContent = { Cover(manga?.asMangaCover()) },
        headlineContent = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text("→ $match", maxLines = 2, overflow = TextOverflow.Ellipsis) },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = modifier,
    )
}

/** Where a doubtful title is settled. Picking only ticks it, nothing is sent yet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Picker(picker: LibraryLinkScreenModel.Picker, model: LibraryLinkScreenModel) {
    var query by rememberSaveable(picker.item.mangaId) { mutableStateOf(picker.item.title) }
    ModalBottomSheet(onDismissRequest = model::closePicker) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            trailingIcon = {
                TextButton(onClick = { model.search(query) }) { Text(stringResource(MR.strings.action_search)) }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (picker.isSearching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
        LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
            items(picker.options, key = { it.remoteId }) { option ->
                ListItem(
                    leadingContent = { Cover(option.coverUrl) },
                    headlineContent = { Text(option.title) },
                    supportingContent = {
                        Text(listOf(option.type, option.startDate).filter { it.isNotBlank() }.joinToString(" · "))
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { model.pick(option) },
                )
            }
        }
    }
}

@Composable
private fun Cover(data: Any?) {
    AsyncImage(
        model = data,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.width(48.dp).height(68.dp).clip(ForkShapes.small),
    )
}

@Composable
private fun BottomButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().padding(16.dp).height(56.dp),
        ) {
            Text(text, style = MaterialTheme.typography.titleMedium)
        }
    }
}
