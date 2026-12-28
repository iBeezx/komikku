package ibeezx.komikku.linking

import android.app.Application
import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.mdlist.MdList
import exh.log.xLogE
import ibeezx.komikku.track.TrackerTitleSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.track.interactor.GetTracks
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class LibraryLinkScreenModel(
    private val application: Application = Injekt.get(),
    private val trackerManager: TrackerManager = Injekt.get(),
    private val getLibraryManga: GetLibraryManga = Injekt.get(),
    private val getCategories: GetCategories = Injekt.get(),
    private val getTracks: GetTracks = Injekt.get(),
) : StateScreenModel<LibraryLinkScreenModel.State>(State()) {

    private var library: List<LibraryManga> = emptyList()
    private var searchJob: Job? = null
    private val titleSearch = TrackerTitleSearch()

    init {
        screenModelScope.launchIO {
            library = getLibraryManga.await()
            val categories = getCategories.await()
                .map { category -> category to library.count { category.id in it.categories } }
                .filter { it.second > 0 }
            val trackers = trackerManager.loggedInTrackers().filter { it !is EnhancedTracker && it !is MdList }
            mutableState.update {
                it.copy(
                    isLoading = false,
                    trackers = trackers,
                    trackerId = trackers.firstOrNull()?.id,
                    categories = categories,
                    checkedCategories = categories.map { pair -> pair.first.id }.toSet(),
                    mangas = library.associate { entry -> entry.manga.id to entry.manga },
                )
            }
            // In the same coroutine: the links can only be looked up once the library is loaded
            var lookedUp: Pair<Long, Int>? = null
            LinkStore.session.collectLatest { session ->
                mutableState.update { it.copy(session = session) }
                if (session == null) {
                    lookedUp = null
                    return@collectLatest
                }
                // The session changes with every title searched, the links only when one is added
                val key = session.trackerId to session.items.count { it.status == LinkStatus.LINKED }
                if (key == lookedUp) return@collectLatest
                val linked = linkedTitles(session.trackerId)
                mutableState.update { it.copy(linked = linked) }
                lookedUp = key
            }
        }
        screenModelScope.launchIO {
            LibraryLinkJob.isRunning(application).collectLatest { running ->
                mutableState.update { it.copy(isRunning = running) }
            }
        }
    }

    /** Every library title linked to the tracker, whether it was linked here or before. */
    private suspend fun linkedTitles(trackerId: Long): List<Linked> {
        val tracks = getTracks.await(library.map { it.manga.id })
        return library.distinctBy { it.manga.id }
            .mapNotNull { entry ->
                tracks[entry.manga.id]?.firstOrNull { it.trackerId == trackerId }
                    ?.let { Linked(entry.manga.id, entry.manga.title, it.title) }
            }
            .sortedBy { it.title.lowercase() }
    }

    fun selectTracker(id: Long) = mutableState.update { it.copy(trackerId = id) }

    fun toggleCategory(id: Long) = mutableState.update {
        val checked = it.checkedCategories
        it.copy(checkedCategories = if (id in checked) checked - id else checked + id)
    }

    fun scan() {
        val trackerId = state.value.trackerId ?: return
        val checked = state.value.checkedCategories
        screenModelScope.launchIO {
            val wanted = library.filter { entry -> entry.categories.any { it in checked } }
                .distinctBy { it.manga.id }
            val tracked = getTracks.await(wanted.map { it.manga.id })
            val items = wanted
                .filterNot { entry -> tracked[entry.manga.id].orEmpty().any { it.trackerId == trackerId } }
                .map { LinkItem(mangaId = it.manga.id, title = it.manga.title) }
            LinkStore.replace(LinkSession(trackerId, items))
            LibraryLinkJob.start(application, link = false)
        }
    }

    fun resume() = LibraryLinkJob.start(application, link = false)

    /** Sends the titles without results through the search again. */
    fun retryNotFound() {
        val session = state.value.session ?: return
        val items = session.items.map {
            if (it.status == LinkStatus.NOT_FOUND || it.status == LinkStatus.ERROR) {
                it.copy(status = LinkStatus.PENDING)
            } else {
                it
            }
        }
        LinkStore.replace(session.copy(items = items))
        LibraryLinkJob.start(application, link = false)
    }

    fun link() = LibraryLinkJob.start(application, link = true)

    fun stop() = LibraryLinkJob.stop(application)

    fun reset() {
        stop()
        LinkStore.replace(null)
    }

    fun toggle(item: LinkItem) = LinkStore.updateItem(item.mangaId) { it.copy(selected = !it.selected) }

    fun openPicker(item: LinkItem) {
        mutableState.update { it.copy(picker = Picker(item, item.options)) }
    }

    fun closePicker() {
        searchJob?.cancel()
        mutableState.update { it.copy(picker = null) }
    }

    fun search(query: String) {
        val tracker = state.value.session?.let { trackerManager.get(it.trackerId) } ?: return
        val item = state.value.picker?.item ?: return
        searchJob?.cancel()
        mutableState.update { it.copy(picker = Picker(item, emptyList(), isSearching = true)) }
        searchJob = screenModelScope.launchIO {
            val results = try {
                titleSearch.search(tracker, query, null).map { it.toCandidate() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                xLogE("Library link search failed", e)
                emptyList()
            }
            mutableState.update { it.copy(picker = it.picker?.copy(options = results, isSearching = false)) }
        }
    }

    fun pick(candidate: LinkCandidate) {
        val item = state.value.picker?.item ?: return
        LinkStore.updateItem(item.mangaId) {
            it.copy(status = LinkStatus.READY, candidate = candidate, selected = true)
        }
        closePicker()
    }

    @Immutable
    data class Picker(val item: LinkItem, val options: List<LinkCandidate>, val isSearching: Boolean = false)

    @Immutable
    data class Linked(val mangaId: Long, val title: String, val trackTitle: String)

    @Immutable
    data class State(
        val isLoading: Boolean = true,
        val isRunning: Boolean = false,
        val trackers: List<Tracker> = emptyList(),
        val trackerId: Long? = null,
        val categories: List<Pair<Category, Int>> = emptyList(),
        val checkedCategories: Set<Long> = emptySet(),
        val mangas: Map<Long, Manga> = emptyMap(),
        val session: LinkSession? = null,
        val picker: Picker? = null,
        val linked: List<Linked> = emptyList(),
    )
}
