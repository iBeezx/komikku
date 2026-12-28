package ibeezx.komikku.track

import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.anilist.Anilist
import eu.kanade.tachiyomi.data.track.mdlist.MdList
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.data.track.myanimelist.MyAnimeList
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.interceptor.rateLimit
import eu.kanade.tachiyomi.network.parseAs
import exh.log.xLogW
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import tachiyomi.core.common.util.QuerySanitizer.sanitize
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.time.Duration.Companion.seconds

private const val MANGADEX_API = "https://api.mangadex.org/manga"
private const val MAX_MANGADEX_QUERIES = 3
private const val MAX_TRACKER_QUERIES = 3
private const val MAX_SIMILAR = 3
private val TIMEOUT = 15.seconds

/** Titles the trackers are likely to know, in this order: English, then romanized. */
private val PREFERRED_LANGUAGES = listOf("en", "ja-ro", "ko-ro", "zh-ro")

/**
 * Tracker search for series saved under a translated title. When the plain search has nothing that
 * looks like the title, it tries the names in the description and asks MangaDex, whose entries list
 * translated titles and link to AniList and MyAnimeList.
 */
class TrackerTitleSearch(
    networkHelper: NetworkHelper = Injekt.get(),
    private val json: Json = Injekt.get(),
) {
    private val client = networkHelper.client.newBuilder().rateLimit(3, 1.seconds).build()

    suspend fun search(tracker: Tracker, query: String, description: String?): List<TrackSearch> =
        find(tracker, query, description).results

    /** [Match.exact] is set only when there is no doubt about which entry is the series. */
    suspend fun find(tracker: Tracker, query: String, description: String?): Match {
        val isId = query.startsWith("id:")
        val title = if (isId) query else cleanTitle(query)
        // Errors of the plain search (no session, no network) reach the screen as before
        val direct = tracker.search(title.sanitize())
        val isPublicCatalog = tracker !is EnhancedTracker && tracker !is MdList
        if (!isPublicCatalog || isId || direct.any { sameTitle(it.title, title) }) {
            return Match(direct, direct.singleOrNull { exactTitle(it.title, title) })
        }

        var isIncomplete = false

        // A failed lookup must not look like a title that does not exist
        suspend fun <T> lookup(what: String, block: suspend () -> T): T? {
            val result = attempt(what, block)
            if (result == null) isIncomplete = true
            return result?.value
        }

        val fromDescription = alternativeTitles(description)
        var entry: Entry? = null
        var similar = emptyList<Entry>()
        for (name in (listOf(title) + fromDescription).take(MAX_MANGADEX_QUERIES)) {
            val found = lookup("MangaDex $name") { searchMangaDex(name) }.orEmpty()
            entry = found.firstOrNull { it.isSame }
            if (similar.isEmpty()) similar = found.take(MAX_SIMILAR)
            if (entry != null) break
        }

        // The linked entry is exact, so it goes first
        val linked = entry?.idFor(tracker)?.let { id -> lookup("id $id") { tracker.requireById(id) } }

        val others = (listOfNotNull(entry?.mainTitle) + fromDescription)
            .filterNot { sameTitle(it, title) }
            .distinct()
            .take(MAX_TRACKER_QUERIES)
            .flatMap { name -> lookup(name) { tracker.search(name.sanitize()) }.orEmpty() }

        // Nothing carries this title, often for being translated another way. What MangaDex finds
        // closest is offered for the person to judge by name and cover, never taken as exact.
        val suggestions = if (entry != null) {
            emptyList()
        } else {
            similar.mapNotNull { close ->
                close.idFor(tracker)?.let { id -> lookup("id $id") { tracker.requireById(id) } }
                    // No link to this service, or it failed: the closest entry can still go by name
                    ?: close.mainTitle?.takeIf { close === similar.first() }
                        ?.let { name -> lookup(name) { tracker.search(name.sanitize()) }?.firstOrNull() }
            }
        }

        val results = (listOfNotNull(linked) + others + direct + suggestions).distinctBy { it.remote_id }
        val exact = linked?.takeIf { entry?.isExact == true }
            ?: (others + direct).distinctBy { it.remote_id }
                .singleOrNull { result -> fromDescription.any { exactTitle(result.title, it) } }
        return Match(results, exact, isIncomplete)
    }

    // searchById answers null when it fails, which must count as a failed lookup
    private suspend fun Tracker.requireById(id: String): TrackSearch =
        checkNotNull(searchById(id)) { "No entry for id $id" }

    /** [isIncomplete]: some lookup failed, so more may exist than [results] shows. */
    class Match(val results: List<TrackSearch>, val exact: TrackSearch?, val isIncomplete: Boolean = false)

    /** Tells "the lookup found nothing" from "the lookup failed". */
    private class Found<T>(val value: T)

    private class Entry(
        val mainTitle: String?,
        val anilistId: String?,
        val malId: String?,
        val isSame: Boolean,
        val isExact: Boolean,
    ) {
        fun idFor(tracker: Tracker): String? = when (tracker) {
            is Anilist -> anilistId
            is MyAnimeList -> malId
            else -> null
        }
    }

    private suspend fun searchMangaDex(title: String): List<Entry> {
        val url = MANGADEX_API.toHttpUrl().newBuilder()
            .addQueryParameter("title", title)
            .addQueryParameter("limit", "5")
            // Without it the newest uploads come first, not the closest titles
            .addQueryParameter("order[relevance]", "desc")
            .apply {
                listOf("safe", "suggestive", "erotica", "pornographic")
                    .forEach { addQueryParameter("contentRating[]", it) }
            }
            .build()
        val response = with(json) { client.newCall(GET(url.toString())).awaitSuccess().parseAs<JsonObject>() }

        return (response["data"] as? JsonArray).orEmpty().map { manga ->
            val attributes = manga.field("attributes")
            val main = attributes.field("title") as? JsonObject
            val alternatives = (attributes.field("altTitles") as? JsonArray).orEmpty()
            val titles = (listOfNotNull(main) + alternatives.filterIsInstance<JsonObject>())
                .flatMap { it.entries }
                .mapNotNull { (language, value) -> value.text()?.let { language to it } }
            val links = attributes.field("links")
            Entry(
                mainTitle = PREFERRED_LANGUAGES.firstNotNullOfOrNull { wanted ->
                    titles.firstOrNull { it.first == wanted }?.second
                },
                anilistId = links.field("al").text(),
                malId = links.field("mal").text(),
                isSame = titles.any { sameTitle(it.second, title) },
                isExact = titles.any { exactTitle(it.second, title) },
            )
        }
    }

    private fun JsonElement?.field(name: String): JsonElement? = (this as? JsonObject)?.get(name)

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull

    /** The extra lookups are a bonus: none of them may break the search. Null when one fails. */
    private suspend fun <T> attempt(what: String, block: suspend () -> T): Found<T>? = try {
        withTimeoutOrNull(TIMEOUT) { Found(block()) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        xLogW("Title lookup failed for $what", e)
        null
    }
}
