/** Periodic alerts/DM unread polling worker (v1 replacement for web push). */
package app.tuivoz.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.tuivoz.TuiVozApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class UnreadPollWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val graph = TuiVozApp.graph
        if (!graph.settings.settings.value.pushEnabled) return@withContext Result.success()
        if (graph.api.token.isNullOrBlank()) return@withContext Result.success()
        try {
            val state = graph.appState
            state.refresh(silent = true)
            val current = state.session.value
            if (!current.loggedIn) return@withContext Result.success()
            val lastAlerts = graph.prefs.raw.getInt("last_unread_alerts", 0)
            val lastDms = graph.prefs.raw.getInt("last_unread_conversations", 0)
            if (current.unreadAlerts > lastAlerts) {
                notify("Thông báo mới", "Bạn có ${current.unreadAlerts} thông báo chưa đọc.")
            }
            if (current.unreadConversations > lastDms) {
                notify("Tin nhắn mới", "Bạn có ${current.unreadConversations} hội thoại chưa đọc.")
            }
            graph.prefs.raw.edit()
                .putInt("last_unread_alerts", current.unreadAlerts)
                .putInt("last_unread_conversations", current.unreadConversations)
                .apply()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun notify(title: String, text: String) {
        try {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(NotificationChannel(CHANNEL, "TuiVoz", NotificationManager.IMPORTANCE_DEFAULT))
            }
            val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .build()
            manager.notify((System.currentTimeMillis() % 100000).toInt(), notification)
        } catch (_: SecurityException) {
        }
    }

    companion object {
        private const val CHANNEL = "tuivoz_unread"
    }
}
