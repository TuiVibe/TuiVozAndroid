/** Application entry: boots graph and notification worker. */
package app.tuivoz

import android.app.Application
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import app.tuivoz.core.AppGraph
import app.tuivoz.work.UnreadPollWorker
import java.util.concurrent.TimeUnit

class TuiVozApp : Application() {
    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val request = PeriodicWorkRequestBuilder<UnreadPollWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("tuivoz-unread-poll", ExistingPeriodicWorkPolicy.KEEP, request)
    }

    companion object {
        lateinit var graph: AppGraph
            private set
    }
}
