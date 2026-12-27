package pw.digga.relevance.install

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import pw.digga.relevance.MainActivity
import pw.digga.relevance.R
import pw.digga.relevance.data.Prefs

object Notes {
    const val PROGRESS_ID = 1
    private const val UPDATES_ID = 2

    fun channels(c: Context) {
        c.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel("updates", "Updates", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel("attention", "Needs attention", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel("progress", "Downloads", NotificationManager.IMPORTANCE_LOW),
            ),
        )
    }

    private fun builder(c: Context, channel: String, app: String? = null): NotificationCompat.Builder {
        val open = Intent(c, MainActivity::class.java).putExtra("app", app).setAction("open:${app.orEmpty()}")
        return NotificationCompat.Builder(c, channel).setSmallIcon(R.drawable.ic_sprout).setColor(0xFF6B7028.toInt()).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    private fun show(c: Context, tag: String?, id: Int, n: Notification) {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        NotificationManagerCompat.from(c).notify(tag, id, n)
    }

    private fun name(c: Context, id: String) = if (id == Installs.SELF) "Relevance" else Prefs(c).snapshot?.config?.apps?.find { it.id == id }?.title ?: id

    fun progress(c: Context): Notification = builder(c, "progress").setContentTitle("Getting your apps").setProgress(0, 0, true).setOngoing(true).build()

    fun updates(c: Context, names: List<String>) =
        show(c, null, UPDATES_ID, builder(c, "updates").setContentTitle(if (names.size == 1) "${names[0]} can be updated" else "${names.size} apps can be updated").setContentText(names.joinToString(", ")).build())

    fun attention(c: Context, id: String, title: String, text: String) =
        show(c, id, 3, builder(c, "attention", id).setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).build())

    fun problem(c: Context, id: String, why: String) = if (!Prefs(c).notify) Unit else attention(c, id, "${name(c, id)} was not updated", why)

    fun confirm(c: Context, id: String, question: Intent) = show(
        c, id, 4,
        builder(c, "updates", id).setContentTitle("${name(c, id)} is ready to install").setContentText("Tap to confirm")
            .setContentIntent(PendingIntent.getActivity(c, id.hashCode(), question, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build(),
    )

    fun done(c: Context, id: String) {
        val m = NotificationManagerCompat.from(c)
        m.cancel(id, 3)
        m.cancel(id, 4)
        m.cancel(null, UPDATES_ID)
    }
}
