package ibeezx.komikku.linking

import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import eu.kanade.domain.track.interactor.AddTracks
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.notify
import eu.kanade.tachiyomi.util.system.setForegroundSafely
import eu.kanade.tachiyomi.util.system.workManager
import exh.log.xLogE
import ibeezx.komikku.track.TrackerTitleSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.i18n.kmk.KMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

private const val WORK_NAME = "LibraryLinkJob"
private const val KEY_LINK = "link"
private const val NOTIFICATION_PROGRESS = -1801
private const val NOTIFICATION_DONE = -1802
private const val MAX_OPTIONS = 8
private const val MAX_FAILURES_IN_A_ROW = 5

// Trackers limit requests per minute
private val PAUSE = 2.seconds
private val RETRY_WAIT = 60.seconds

/** Searches the tracker for every title of the session, or links the ticked ones. */
class LibraryLinkJob(private val context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val link = inputData.getBoolean(KEY_LINK, false)

    override suspend fun doWork(): Result {
        val session = LinkStore.session.value ?: return Result.success()
        val tracker = Injekt.get<TrackerManager>().get(session.trackerId)
        if (tracker == null || !tracker.isLoggedIn) return Result.failure()

        setForegroundSafely()

        // Linked meanwhile, from here or from the manga page: nothing to search, and a choice
        // made by hand must not be overwritten
        val tracked = Injekt.get<GetTracks>().await(session.items.map { it.mangaId })
        val queue = session.items.filter {
            if (tracked[it.mangaId].orEmpty().any { track -> track.trackerId == session.trackerId }) {
                false
            } else if (link) {
                it.status == LinkStatus.READY && it.selected
            } else {
                it.status == LinkStatus.PENDING || it.status == LinkStatus.ERROR
            }
        }
        val titleSearch = TrackerTitleSearch()
        var failures = 0
        for ((index, item) in queue.withIndex()) {
            context.notify(NOTIFICATION_PROGRESS, progressNotification(index, queue.size))
            val done = retrying(item) {
                if (link) linkOne(tracker, item) else scanOne(titleSearch, tracker, item)
            }
            if (!done && !link) LinkStore.updateItem(item.mangaId) { it.copy(status = LinkStatus.ERROR) }
            failures = if (done) 0 else failures + 1
            // No session or no service: the rest would fail the same way
            if (failures >= MAX_FAILURES_IN_A_ROW) break
            delay(PAUSE)
        }

        val message = if (failures >= MAX_FAILURES_IN_A_ROW) {
            KMR.strings.link_stopped
        } else {
            KMR.strings.link_finished
        }
        context.notify(
            NOTIFICATION_DONE,
            baseNotification().setContentText(context.stringResource(message)).setAutoCancel(true).build(),
        )
        return Result.success()
    }

    private suspend fun scanOne(titleSearch: TrackerTitleSearch, tracker: Tracker, item: LinkItem) {
        val description = Injekt.get<GetManga>().await(item.mangaId)?.description
        val match = titleSearch.find(tracker, item.title, description)
        // Thrown so it is retried after a pause, and shows as an error if it fails again
        if (match.results.isEmpty() && match.isIncomplete) throw IOException("Title lookups failed")
        val exact = match.exact?.toCandidate()
        LinkStore.updateItem(item.mangaId) {
            it.copy(
                status = when {
                    exact != null -> LinkStatus.READY
                    match.results.isEmpty() -> LinkStatus.NOT_FOUND
                    else -> LinkStatus.REVIEW
                },
                candidate = exact,
                options = match.results.take(MAX_OPTIONS).map { result -> result.toCandidate() },
                selected = exact != null,
            )
        }
    }

    private suspend fun linkOne(tracker: Tracker, item: LinkItem) {
        val candidate = item.candidate ?: return
        // Not Tracker.register: that one hides failures behind a toast
        // bind() takes the id of the manga from the track itself, Tracker.register is what fills it in
        val track = candidate.toTrack(tracker.id).apply { manga_id = item.mangaId }
        Injekt.get<AddTracks>().bind(tracker, track, item.mangaId)
        val isSaved = Injekt.get<GetTracks>().await(item.mangaId).any { it.trackerId == tracker.id }
        check(isSaved) { "The link was not saved in the app" }
        LinkStore.updateItem(item.mangaId) { it.copy(status = LinkStatus.LINKED, options = emptyList()) }
    }

    /** One more try after a pause, which is what a rate limit asks for. */
    private suspend fun retrying(item: LinkItem, block: suspend () -> Unit): Boolean {
        repeat(2) { attempt ->
            try {
                block()
                return true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                xLogE("Library link failed for ${item.title}", e)
                if (attempt == 0) delay(RETRY_WAIT)
            }
        }
        return false
    }

    private fun baseNotification() = context.notificationBuilder(Notifications.CHANNEL_LIBRARY_PROGRESS) {
        setSmallIcon(R.drawable.ic_komikku)
        setContentTitle(context.stringResource(KMR.strings.link_title))
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            setContentIntent(PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE))
        }
    }

    private fun progressNotification(done: Int, total: Int) = baseNotification()
        .setContentText("$done / $total")
        .setProgress(total, done, false)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .build()

    override suspend fun getForegroundInfo() = ForegroundInfo(
        NOTIFICATION_PROGRESS,
        progressNotification(0, 0),
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
    )

    companion object {
        fun start(context: Context, link: Boolean) {
            val request = OneTimeWorkRequestBuilder<LibraryLinkJob>()
                .setInputData(workDataOf(KEY_LINK to link))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            context.workManager.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
        }

        fun stop(context: Context) {
            context.workManager.cancelUniqueWork(WORK_NAME)
        }

        fun isRunning(context: Context): Flow<Boolean> = context.workManager
            .getWorkInfosForUniqueWorkFlow(WORK_NAME)
            .map { infos -> infos.any { !it.state.isFinished } }
    }
}
