package eu.kanade.tachiyomi.ui.browse.suggestions

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import exh.log.xLogE
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import mihon.domain.manga.model.toDomainManga
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.history.interactor.GetNextChapters
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.LocalSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private const val MAX_SOURCES = 4
private const val MAX_SEEDS = 3
private const val ROW_SIZE = 20
private const val HERO_SIZE = 3

// How many titles of each row count as seen, about what fits on screen with a little scrolling
private const val SEEN_PER_ROW = 6
private const val SEEN_LIMIT = 300
private val SOURCE_TIMEOUT = 20.seconds
private val CACHE_TTL = 15.minutes

/**
 * Discovery feed built only from the installed sources and the local history and library.
 * Titles already read or saved are never suggested.
 */
class SuggestionsScreenModel(
    private val basePreferences: BasePreferences = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val getHistory: GetHistory = Injekt.get(),
    private val getNextChapters: GetNextChapters = Injekt.get(),
    private val getFavorites: GetFavorites = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    preferenceStore: PreferenceStore = Injekt.get(),
) : StateScreenModel<SuggestionsScreenModel.State>(State(isLoading = false)) {

    private var loadJob: Job? = null
    private var lastLoadedAtMillis: Long = 0L
    private var page = 1
    private val hiddenMutex = Mutex()

    // Titles, not ids: the same series must not come back from another source
    private val hiddenTitles = preferenceStore.getStringSet("suggestions_hidden_titles", emptySet())

    // Oldest first, one per line
    private val seenTitles = preferenceStore.getString(Preference.appStateKey("suggestions_seen"), "")

    init {
        screenModelScope.launchIO {
            hiddenTitles.changes().collectLatest { hidden -> mutableState.update { it.copy(hidden = hidden) } }
        }
        screenModelScope.launchIO {
            // Every listing saved to the database makes the history query emit again
            history().catch { emit(emptyList()) }.distinctUntilChanged().collectLatest { list ->
                mutableState.update { it.copy(continueReading = list.distinctBy { h -> h.mangaId }.take(10)) }
            }
        }
    }

    private fun history() = getHistory.subscribe("", null, null, null)

    /** Lazy load when the Suggestions tab is opened, skipping network work while cache is fresh. */
    fun loadIfNeeded() {
        val now = System.currentTimeMillis()
        val hasContent = !state.value.isEmpty
        if (loadJob?.isActive == true) return
        if (hasContent && now - lastLoadedAtMillis < CACHE_TTL.inWholeMilliseconds) return
        load()
    }

    fun refresh() {
        page = page % 3 + 1
        load()
    }

    fun hide(manga: Manga) {
        val key = manga.suggestionKey()
        screenModelScope.launchIO {
            hiddenMutex.withLock {
                hiddenTitles.set(hiddenTitles.get() + key)
            }
        }
    }

    fun unhide(manga: Manga) {
        val key = manga.suggestionKey()
        screenModelScope.launchIO {
            hiddenMutex.withLock {
                hiddenTitles.set(hiddenTitles.get() - key)
            }
        }
    }

    fun restoreHidden() {
        screenModelScope.launchIO {
            hiddenMutex.withLock {
                hiddenTitles.delete()
            }
        }
    }

    private fun load() {
        loadJob?.cancel()
        loadJob = screenModelScope.launchIO {
            // Avoid automatic network requests in offline/downloaded-only or incognito mode
            if (basePreferences.downloadedOnly.get()) {
                mutableState.update { it.copy(isLoading = false) }
                return@launchIO
            }

            mutableState.update { it.copy(isLoading = true) }

            val incognito = basePreferences.incognitoMode.get()
            val history = safe("load history") { history().first() }.orEmpty().distinctBy { it.mangaId }
            val favorites = safe("load favorites") { getFavorites.await() }.orEmpty()
            val read = if (incognito) {
                emptyList()
            } else {
                history.take(30).mapNotNull { safe("load manga ${it.mangaId}") { getManga.await(it.mangaId) } }
            }
            val known = (favorites + read).mapTo(HashSet()) { it.source to it.url }

            // Recently read titles weigh more than the rest of the library
            val taste = HashMap<String, Int>()
            favorites.forEach { m -> m.genre.orEmpty().forEach { taste.merge(it.lowercase(), 1, Int::plus) } }
            read.forEach { m -> m.genre.orEmpty().forEach { taste.merge(it.lowercase(), 3, Int::plus) } }

            fun List<Manga>.clean() = distinctBy { it.source to it.url }
                .filterNot { it.favorite || (it.source to it.url) in known }

            coroutineScope {
                val sources = discoverySources()
                val popular = async { fetch(sources) { it.getPopularManga(page).mangas } }
                val latest = async {
                    fetch(sources.filter { it.supportsLatest }) { it.getLatestUpdates(1).mangas }
                }
                val popularList = popular.await().clean()
                val latestList = latest.await().clean()

                // Never shown first, then the ones shown longest ago. Within each, the best genre match.
                // Many sources send no genres in listings, ties keep their own ranking.
                val seen = seenTitles.get().lines().filter { it.isNotEmpty() }
                val seenAt = seen.withIndex().associate { (index, key) -> key to index }
                val freshFirst = compareBy<Manga> { seenAt[it.suggestionKey()] ?: -1 }

                val ranked = (popularList + latestList).clean().sortedWith(
                    freshFirst.thenByDescending { m -> m.genre.orEmpty().sumOf { taste[it.lowercase()] ?: 0 } },
                )

                lastLoadedAtMillis = System.currentTimeMillis()
                mutableState.update {
                    it.copy(
                        // The listings are on screen, the related rows arrive without a spinner
                        isLoading = false,
                        allForYou = ranked,
                        allPopular = popularList.sortedWith(freshFirst),
                        allLatest = latestList.sortedWith(freshFirst),
                        allShelves = emptyList(),
                    )
                }
                // Named explicitly: `latest` and `popular` are also the pending requests above
                val current = state.value
                val onScreen = current.hero +
                    current.latest.take(SEEN_PER_ROW) +
                    current.popular.take(SEEN_PER_ROW)
                val shown = onScreen.mapTo(LinkedHashSet()) { it.suggestionKey() }
                seenTitles.set((seen.filterNot { it in shown } + shown).takeLast(SEEN_LIMIT).joinToString("\n"))

                // Respect incognito and related-mangas preference before sending read titles to external sources
                if (incognito || !sourcePreferences.relatedMangas.get()) return@coroutineScope

                // Slower than the listings, so these rows fill in afterwards
                val shelves = read.distinctBy { it.title }.take(MAX_SEEDS)
                    .map { seed -> async { Shelf(seed.title, related(seed).clean().sortedWith(freshFirst)) } }
                    .awaitAll()
                mutableState.update { it.copy(allShelves = shelves) }
            }
        }
    }

    /** Last used and pinned sources first. */
    private fun discoverySources(): List<Source> {
        val languages = sourcePreferences.enabledLanguages.get()
        val disabled = sourcePreferences.disabledSources.get()
        val pinned = sourcePreferences.pinnedSources.get()
        val lastUsed = sourcePreferences.lastUsedSource.get()
        return sourceManager.getVisibleSources()
            .filter { it.id != LocalSource.ID && it.lang in languages && it.id.toString() !in disabled }
            .sortedWith(compareBy<Source>({ it.id != lastUsed }, { it.id.toString() !in pinned }, { it.name }))
            .take(MAX_SOURCES)
    }

    /** Asks every source in parallel and interleaves the answers, so no source takes over a row. */
    private suspend fun fetch(
        sources: List<Source>,
        request: suspend (Source) -> List<eu.kanade.tachiyomi.source.model.SManga>,
    ): List<Manga> = coroutineScope {
        val results = sources.map { source ->
            async {
                safe("fetch ${source.name}") {
                    withTimeoutOrNull(SOURCE_TIMEOUT) {
                        val found = request(source).map { it.toDomainManga(source.id) }.distinctBy { it.url }
                        // Keep stored details of titles already in the database
                        networkToLocalManga(found, updateInfo = false)
                    }
                }.orEmpty()
            }
        }.awaitAll()
        val longest = results.maxOfOrNull { it.size } ?: 0
        (0 until longest).flatMap { i -> results.mapNotNull { it.getOrNull(i) } }
    }

    private suspend fun related(seed: Manga): List<Manga> {
        val source = sourceManager.get(seed.source) ?: return emptyList()
        if (!source.supportsRelatedMangas) return emptyList()
        val found = mutableListOf<eu.kanade.tachiyomi.source.model.SManga>()
        val mutex = Mutex()
        safe("related ${source.name} (${seed.title})") {
            withTimeoutOrNull(SOURCE_TIMEOUT) {
                source.getRelatedMangaList(seed.toSManga(), exceptionHandler = { e ->
                    xLogE("Suggestions related error for ${source.name}", e)
                }) { (_, mangas), _ ->
                    mutex.withLock { found += mangas }
                }
            }
        }
        val domain = mutex.withLock { found.map { it.toDomainManga(source.id) } }
            .distinctBy { it.url }
            .filterNot { it.url == seed.url }
        // Keep the stored details of titles already in the database
        return safe("save related ${source.name}") { networkToLocalManga(domain, updateInfo = false) }.orEmpty()
    }

    /** Extensions can fail in unexpected ways, and one broken source must not empty the screen. */
    private suspend fun <T> safe(tag: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        xLogE("Suggestions: $tag failed", e)
        null
    }

    fun resume(
        history: HistoryWithRelations,
        onOpenReader: (mangaId: Long, chapterId: Long) -> Unit,
    ) {
        screenModelScope.launchIO {
            val next = safe("next chapter ${history.mangaId}") {
                getNextChapters.await(history.mangaId, history.chapterId, onlyUnread = false).firstOrNull()
            }
            val chapterId = next?.id ?: history.chapterId
            withUIContext {
                onOpenReader(history.mangaId, chapterId)
            }
        }
    }

    @Immutable
    data class Shelf(val seedTitle: String, val mangas: List<Manga>)

    /** The lists as loaded. What is shown is derived from them, so hiding and undoing apply at once. */
    @Immutable
    data class State(
        val isLoading: Boolean = true,
        val continueReading: List<HistoryWithRelations> = emptyList(),
        val hidden: Set<String> = emptySet(),
        val allForYou: List<Manga> = emptyList(),
        val allShelves: List<Shelf> = emptyList(),
        val allPopular: List<Manga> = emptyList(),
        val allLatest: List<Manga> = emptyList(),
    ) {
        private fun List<Manga>.visible() = filterNot { it.suggestionKey() in hidden }

        private val ranked by lazy { allForYou.visible().distinctBy { it.suggestionKey() } }
        val forYou by lazy { ranked.take(60) }
        val hero by lazy { ranked.filter { !it.thumbnailUrl.isNullOrBlank() }.take(HERO_SIZE) }
        private val heroIds by lazy { hero.mapTo(HashSet()) { it.id } }

        // One place per title on the screen: two covers of a manga can't share the transition
        val latest by lazy {
            allLatest.visible()
                .distinctBy { it.suggestionKey() }
                .filterNot { it.id in heroIds }
                .take(ROW_SIZE)
        }
        val popular by lazy {
            val latestIds = latest.mapTo(HashSet()) { it.id }
            allPopular.visible()
                .distinctBy { it.suggestionKey() }
                .filterNot { it.id in heroIds || it.id in latestIds }
                .take(ROW_SIZE)
        }
        val shelves by lazy {
            val shown = (hero + latest + popular).mapTo(HashSet()) { it.id }
            allShelves
                .map { shelf ->
                    Shelf(
                        shelf.seedTitle,
                        shelf.mangas.visible()
                            .distinctBy { it.suggestionKey() }
                            .filter { shown.add(it.id) }
                            .take(ROW_SIZE),
                    )
                }
                .filter { it.mangas.isNotEmpty() }
        }

        val isEmpty get() = forYou.isEmpty() && continueReading.isEmpty() && shelves.isEmpty()
    }
}

private fun Manga.suggestionKey(): String =
    title.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { title.replace('\n', ' ').trim() }
