#!/usr/bin/env python3
"""Agrega la pestaña Inicio (sugerencias) al fork. Ejecutar en la raíz del repo, con tu parche M3 ya aplicado."""
import pathlib, re, sys

DIR = pathlib.Path("app/src/main/java/ibeezx/komikku/ui/discover")
HOME = pathlib.Path("app/src/main/java/eu/kanade/tachiyomi/ui/home/HomeScreen.kt")

MODEL = r'''package ibeezx.komikku.ui.discover

import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.CatalogueSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import mihon.domain.manga.model.toDomainManga
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.history.interactor.GetNextChapters
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class DiscoverScreenModel(
    private val getLibraryManga: GetLibraryManga = Injekt.get(),
    private val getHistory: GetHistory = Injekt.get(),
    private val getNextChapters: GetNextChapters = Injekt.get(),
    private val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
) : StateScreenModel<DiscoverScreenModel.State>(State()) {

    data class State(
        val loading: Boolean = true,
        val suggestions: List<Manga> = emptyList(),
        val history: List<HistoryWithRelations> = emptyList(),
    )

    private var job: Job? = null

    init {
        screenModelScope.launch {
            getHistory.subscribe("")
                .catch { emit(emptyList()) }
                .collect { list ->
                    mutableState.update { it.copy(history = list.distinctBy { h -> h.mangaId }.take(10)) }
                }
        }
        refresh()
    }

    fun refresh() {
        job?.cancel()
        job = screenModelScope.launch(Dispatchers.IO) {
            mutableState.update { it.copy(loading = true) }
            try {
                val result = load()
                mutableState.update { it.copy(suggestions = result.ifEmpty { it.suggestions }) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Se conserva lo que ya estaba en pantalla
            }
            mutableState.update { it.copy(loading = false) }
        }
    }

    /** Populares de tus fuentes, sin lo que ya está en la biblioteca, ordenado por tus géneros */
    private suspend fun load(): List<Manga> = coroutineScope {
        val library = getLibraryManga.await().map { it.manga }
        val taste = library.flatMap { it.genre.orEmpty() }
            .groupingBy { it.trim().lowercase() }
            .eachCount()
        val owned = library.mapTo(HashSet()) { it.source to it.url }
        val disabled = sourcePreferences.disabledSources.get()
        val pinned = sourcePreferences.pinnedSources.get().mapNotNull { it.toLongOrNull() }
        val frequent = library.groupingBy { it.source }.eachCount()
            .entries.sortedByDescending { it.value }.map { it.key }

        val perSource = (pinned + frequent).distinct()
            .filter { it.toString() !in disabled }
            .mapNotNull { sourceManager.get(it) as? CatalogueSource }
            .take(MAX_SOURCES)
            .map { source ->
                async {
                    try {
                        withTimeoutOrNull(TIMEOUT_MS) {
                            val remote = source.getPopularManga(1).mangas.map { it.toDomainManga(source.id) }
                            networkToLocalManga(remote)
                        }.orEmpty()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Una extensión rota no puede tumbar toda la pantalla
                        emptyList()
                    }
                }
            }
            .awaitAll()

        perSource
            .flatMap { list -> list.withIndex() }
            .filter { (_, m) -> !m.favorite && (m.source to m.url) !in owned }
            .sortedWith(
                compareByDescending<IndexedValue<Manga>> { (_, m) ->
                    m.genre.orEmpty().sumOf { taste[it.trim().lowercase()] ?: 0 }
                }.thenBy { it.index },
            )
            .map { it.value }
            .distinctBy { it.title.lowercase() }
            .take(MAX_RESULTS)
    }

    suspend fun nextChapterId(item: HistoryWithRelations): Long? =
        getNextChapters.await(item.mangaId, item.chapterId, onlyUnread = false).firstOrNull()?.id

    private companion object {
        const val MAX_SOURCES = 6
        const val MAX_RESULTS = 60
        const val TIMEOUT_MS = 20_000L
    }
}
'''

UI = r'''package ibeezx.komikku.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import ibeezx.komikku.ui.core.ForkShapes
import ibeezx.komikku.ui.pressScale
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource

/** Portada que se encoge al tocarla y lleva un degradado para que el texto se lea */
@Composable
fun CoverCard(
    data: Any?,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .pressScale(interaction, MaterialTheme.motionScheme.fastSpatialSpec())
            .clip(ForkShapes.cardLarge)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(interaction, indication = null, onClickLabel = title, onClick = onClick),
    ) {
        AsyncImage(data, title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (showTitle) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f)),
                ),
            )
            Text(
                text = title,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(14.dp),
            )
        }
        overlay()
    }
}

/** Mosaico de Yugen: una portada grande y dos apiladas */
@Composable
fun Bento(items: List<Manga>, onClick: (Manga) -> Unit) {
    val main = items.firstOrNull() ?: return
    Row(
        Modifier.fillMaxWidth().height(380.dp).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CoverCard(main.asMangaCover(), main.title, { onClick(main) }, Modifier.weight(1.45f).fillMaxSize()) {
            Surface(shape = ForkShapes.small, modifier = Modifier.padding(12.dp)) {
                Text(
                    stringResource(KMR.strings.discover_for_you),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        if (items.size > 1) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items.drop(1).take(2).forEach { manga ->
                    CoverCard(
                        data = manga.asMangaCover(),
                        title = manga.title,
                        onClick = { onClick(manga) },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        showTitle = false,
                    )
                }
            }
        }
    }
}

@Composable
fun QuickButton(icon: ImageVector, label: String, cover: Manga?, onClick: () -> Unit, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .height(64.dp)
            .pressScale(interaction, MaterialTheme.motionScheme.fastSpatialSpec())
            .clip(ForkShapes.group)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(cover?.asMangaCover(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.65f)))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text(label, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        }
    }
}

@Composable
fun QuickRow(items: List<Manga>, onSuggestions: () -> Unit, onSurprise: () -> Unit) {
    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        QuickButton(
            Icons.Outlined.Lightbulb,
            stringResource(KMR.strings.discover_suggestions),
            items.getOrNull(3),
            onSuggestions,
            Modifier.weight(1f),
        )
        QuickButton(
            Icons.Outlined.Casino,
            stringResource(KMR.strings.discover_surprise),
            items.getOrNull(4),
            onSurprise,
            Modifier.weight(1f),
        )
    }
}

@Composable
fun SectionHeader(title: String, onSeeAll: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        TextButton(onClick = onSeeAll) { Text(stringResource(KMR.strings.discover_see_all)) }
    }
}

@Composable
fun ContinueRow(
    items: List<HistoryWithRelations>,
    onOpen: (HistoryWithRelations) -> Unit,
    onResume: (HistoryWithRelations) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(items, key = { it.mangaId }) { item ->
            Surface(
                onClick = { onOpen(item) },
                shape = ForkShapes.cardLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.width(300.dp),
            ) {
                Row(Modifier.padding(12.dp).height(132.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AsyncImage(
                        item.coverData,
                        null,
                        Modifier.aspectRatio(2f / 3f).clip(ForkShapes.small),
                        contentScale = ContentScale.Crop,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.weight(1f))
                        FilledIconButton(onClick = { onResume(item) }, modifier = Modifier.align(Alignment.End)) {
                            Icon(Icons.Outlined.PlayArrow, stringResource(KMR.strings.discover_read))
                        }
                    }
                }
            }
        }
    }
}
'''

TAB = r'''package ibeezx.komikku.ui.discover

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.ui.history.HistoryTab
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.ui.more.MoreTab
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.updates.UpdatesTab
import kotlinx.coroutines.launch
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

data object DiscoverTab : Tab {
    private fun readResolve(): Any = DiscoverTab

    override val options: TabOptions
        @Composable
        get() = TabOptions(
            index = 5u,
            title = stringResource(KMR.strings.discover_title),
            icon = rememberVectorPainter(Icons.Outlined.Home),
        )

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val tabs = LocalTabNavigator.current
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val model = rememberScreenModel { DiscoverScreenModel() }
        val state by model.state.collectAsState()
        var showAll by rememberSaveable { mutableStateOf(false) }
        val open: (Long) -> Unit = { navigator.push(MangaScreen(it, true)) }

        BackHandler(enabled = showAll) { showAll = false }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            stringResource(
                                if (showAll) KMR.strings.discover_suggestions else KMR.strings.discover_title,
                            ),
                        )
                    },
                    actions = {
                        IconButton(onClick = { navigator.push(GlobalSearchScreen()) }) {
                            Icon(Icons.Outlined.Search, stringResource(KMR.strings.discover_search))
                        }
                        IconButton(onClick = { tabs.current = UpdatesTab }) {
                            Icon(Icons.Outlined.Notifications, stringResource(KMR.strings.discover_updates))
                        }
                        IconButton(onClick = { tabs.current = MoreTab }) {
                            Icon(Icons.Outlined.Settings, stringResource(KMR.strings.discover_more))
                        }
                    },
                )
            },
        ) { padding ->
            PullToRefreshBox(
                isRefreshing = state.loading && state.suggestions.isNotEmpty(),
                onRefresh = model::refresh,
                modifier = Modifier.padding(padding).fillMaxSize(),
            ) {
                if (showAll) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(110.dp),
                        contentPadding = PaddingValues(12.dp),
                    ) {
                        items(state.suggestions, key = { it.id }) { manga ->
                            CoverCard(
                                manga.asMangaCover(),
                                manga.title,
                                { open(manga.id) },
                                Modifier.padding(4.dp).aspectRatioCover(),
                            )
                        }
                    }
                } else {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                        item {
                            when {
                                state.suggestions.isNotEmpty() -> {
                                    Bento(state.suggestions.take(3)) { open(it.id) }
                                }
                                state.loading -> Box(Modifier.fillMaxWidth().padding(64.dp), Alignment.Center) {
                                    LoadingIndicator()
                                }
                                else -> Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) {
                                    TextButton(onClick = model::refresh) {
                                        Text(stringResource(KMR.strings.discover_empty))
                                    }
                                }
                            }
                        }
                        if (state.suggestions.isNotEmpty()) {
                            item {
                                QuickRow(
                                    items = state.suggestions,
                                    onSuggestions = { showAll = true },
                                    onSurprise = { open(state.suggestions.random().id) },
                                )
                            }
                        }
                        if (state.history.isNotEmpty()) {
                            item {
                                SectionHeader(stringResource(KMR.strings.discover_continue)) {
                                    tabs.current = HistoryTab
                                }
                                ContinueRow(
                                    items = state.history,
                                    onOpen = { open(it.mangaId) },
                                    onResume = { item ->
                                        scope.launch {
                                            val chapterId = model.nextChapterId(item)
                                            if (chapterId != null) {
                                                context.startActivity(
                                                    ReaderActivity.newIntent(context, item.mangaId, chapterId),
                                                )
                                            } else {
                                                open(item.mangaId)
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun Modifier.aspectRatioCover() = then(Modifier.aspectRatio(2f / 3f))
}
'''.replace("import androidx.compose.foundation.layout.PaddingValues\n",
            "import androidx.compose.foundation.layout.PaddingValues\nimport androidx.compose.foundation.layout.aspectRatio\n")

STRINGS = {  # clave: (inglés, español)
    "title": ("Home", "Inicio"), "for_you": ("For you", "Para vos"),
    "suggestions": ("Suggestions", "Sugerencias"), "surprise": ("Surprise me", "Sorprendeme"),
    "continue": ("Continue reading", "Seguir leyendo"), "see_all": ("See all", "Ver todo"),
    "read": ("Continue", "Continuar"), "search": ("Search", "Buscar"),
    "updates": ("Updates", "Novedades"), "more": ("More", "Más"),
    "empty": ("No suggestions yet. Pin a source and tap to retry", "Sin sugerencias. Fijá una fuente y tocá para reintentar"),
}

def history_call():
    """Arma la llamada al historial según la firma real de GetHistory, sin filtrar nada"""
    for path in pathlib.Path("domain/src").rglob("GetHistory.kt"):
        sig = re.search(r"fun subscribe\(\s*(query\s*:[^)]*)\)", path.read_text(encoding="utf-8"))
        if not sig:
            continue
        print("Firma de GetHistory.subscribe:", " ".join(sig[1].split()))
        args = ['""']
        for name, kind in re.findall(r"(\w+)\s*:\s*([\w.]+\??)", sig[1])[1:]:
            if kind.endswith("?"):
                value = "null"
            elif kind == "Boolean":
                value = "false"
            elif kind.endswith("TriState"):
                value = "tachiyomi.core.common.preference.TriState.DISABLED"
            else:
                sys.exit(f"Tipo no contemplado ({name}: {kind}). Pasame esta línea.")
            args.append(f"{name} = {value}")
        return "getHistory.subscribe(" + ", ".join(args) + ")"
    sys.exit("No encontré GetHistory.subscribe. No modifiqué nada.")

def main():
    if not HOME.exists():
        sys.exit("Ejecutá este script en la raíz del repo.")
    home = HOME.read_text(encoding="utf-8")
    if "DiscoverTab" in home:
        sys.exit("Ya está instalado.")
    tabs = re.search(r"(val TABS\s*=\s*\w+\(\s*\n)(.*?\n)([ \t]*\))", home, re.S)
    package = re.search(r"^import ", home, re.M)
    if not tabs or not package or not re.search(r"^\s*MoreTab,?.*\n", tabs[2], re.M):
        sys.exit("No encontré la lista TABS esperada; no modifiqué nada. Pasame tu HomeScreen.kt.")
    body = re.sub(r"^[ \t]*MoreTab,?.*\n", "", tabs[2], flags=re.M)
    home = home[:tabs.start()] + tabs[1] + "        DiscoverTab,\n" + body + tabs[3] + home[tabs.end():]
    # Inicio es la pestaña con la que abre la app y a la que vuelve "atrás"
    start = re.search(r"TabNavigator\(\s*tab = LibraryTab", home)
    if start:
        home = home.replace(start[0], start[0].replace("LibraryTab", "DiscoverTab"))
    home = re.sub(r"(current\s*(?:!=|=)\s*)LibraryTab\b", r"\1DiscoverTab", home)
    if not start:
        print("Aviso: cambiá a mano la pestaña inicial a DiscoverTab en HomeScreen.kt.")
    home = home[:package.start()] + "import ibeezx.komikku.ui.discover.DiscoverTab\n" + home[package.start():]

    assert 'getHistory.subscribe("")' in MODEL
    model = MODEL.replace('getHistory.subscribe("")', history_call())
    xml = []
    for i, lang in enumerate(("base", "es")):
        path = pathlib.Path(f"i18n-kmk/src/commonMain/moko-resources/{lang}/strings.xml")
        lines = "".join(f'    <string name="discover_{k}">{v[i]}</string>\n' for k, v in STRINGS.items())
        text = path.read_text(encoding="utf-8")
        xml.append((path, text.replace("</resources>", lines + "</resources>")))

    DIR.mkdir(parents=True, exist_ok=True)
    for name, code in (("DiscoverScreenModel", model), ("DiscoverComponents", UI), ("DiscoverTab", TAB)):
        (DIR / f"{name}.kt").write_text(code, encoding="utf-8")
    HOME.write_text(home, encoding="utf-8")
    for path, text in xml:
        path.write_text(text, encoding="utf-8")
    print("Listo. Revisá con git diff y compilá: ./gradlew :app:assembleDebug")

main()
