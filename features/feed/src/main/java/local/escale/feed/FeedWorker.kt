package local.escale.feed

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Fetches the feeds every few hours. */
internal class FeedWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters), KoinComponent {
    private val feeds: FeedRepository by inject()

    override suspend fun doWork(): Result = if (feeds.refresh()) Result.success() else Result.retry()
}
