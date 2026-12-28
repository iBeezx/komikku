package ibeezx.komikku.linking

import android.app.Application
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import exh.log.xLogE
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

/** What is kept of a tracker entry to show it and to link it later. */
@Serializable
data class LinkCandidate(
    val remoteId: Long,
    val libraryId: Long? = null,
    val title: String,
    val url: String,
    val coverUrl: String = "",
    val totalChapters: Long = 0,
    val type: String = "",
    val startDate: String = "",
) {
    fun toTrack(trackerId: Long): TrackSearch = TrackSearch.create(trackerId).also {
        it.remote_id = remoteId
        it.library_id = libraryId
        it.title = title
        it.tracking_url = url
        it.total_chapters = totalChapters
    }
}

fun TrackSearch.toCandidate() = LinkCandidate(
    remoteId = remote_id,
    libraryId = library_id,
    title = title,
    url = tracking_url,
    coverUrl = cover_url,
    totalChapters = total_chapters,
    type = publishing_type,
    startDate = start_date,
)

enum class LinkStatus { PENDING, READY, REVIEW, NOT_FOUND, ERROR, LINKED }

@Serializable
data class LinkItem(
    val mangaId: Long,
    val title: String,
    val status: LinkStatus = LinkStatus.PENDING,
    val candidate: LinkCandidate? = null,
    val options: List<LinkCandidate> = emptyList(),
    val selected: Boolean = false,
)

@Serializable
data class LinkSession(val trackerId: Long, val items: List<LinkItem>)

/** The running job and the screen share this. It is written to disk so a scan survives closing the app. */
object LinkStore {
    private val json: Json by lazy { Injekt.get<Json>() }
    private val file: File by lazy { File(Injekt.get<Application>().filesDir, "library_link.json") }
    private val state by lazy { MutableStateFlow(read()) }

    val session: StateFlow<LinkSession?> get() = state.asStateFlow()

    @Synchronized
    fun replace(session: LinkSession?) {
        state.value = session
        write(session)
    }

    @Synchronized
    fun updateItem(mangaId: Long, transform: (LinkItem) -> LinkItem) {
        val current = state.value ?: return
        replace(current.copy(items = current.items.map { if (it.mangaId == mangaId) transform(it) else it }))
    }

    private fun read(): LinkSession? = try {
        if (file.exists()) json.decodeFromString<LinkSession>(file.readText()) else null
    } catch (e: Exception) {
        xLogE("Could not read the library link session", e)
        null
    }

    private fun write(session: LinkSession?) {
        try {
            if (session == null) {
                file.delete()
                return
            }
            // Written aside first: the process can die half way through
            val temporary = File(file.path + ".tmp")
            temporary.writeText(json.encodeToString(session))
            temporary.renameTo(file)
        } catch (e: Exception) {
            xLogE("Could not save the library link session", e)
        }
    }
}
