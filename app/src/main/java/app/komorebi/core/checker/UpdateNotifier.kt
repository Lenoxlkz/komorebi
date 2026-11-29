package app.komorebi.core.checker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import app.komorebi.MainActivity
import app.komorebi.R
import app.komorebi.core.data.db.UpdateFeedRow

/**
 * §9.6 grouped notifications on the own "updates" channel: one entry per
 * fresh chapter plus a group summary. **Opt-in per plugin** (DataStore) is
 * enforced here by [post]'s `enabledPluginIds`; §9.2 keeps `POST_NOTIFICATIONS`
 * out of the tour — the permission is requested in context (Plugins toggle)
 * and this gate stays silent without it. §13: POST_NOTIFICATIONS is opt-in
 * in context, never requested anywhere else.
 */
object UpdateNotifier {

    const val CHANNEL_ID = "updates"
    const val GROUP_KEY = "komorebi_updates"

    /** Tap action deep-links to the item's web session (MainActivity extras). */
    const val EXTRA_PLUGIN_ID = "komorebi.plugin_id"
    const val EXTRA_URL = "komorebi.url"
    const val EXTRA_ITEM_ID = "komorebi.item_id"

    /** Cap per run so a re-added site cannot flood the shade. */
    const val MAX_NOTES = 5

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager?.getNotificationChannel(CHANNEL_ID) == null) {
            manager?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Novedades de tus obras",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
    }

    /**
     * Posts fresh events, filtered by per-plugin opt-in. Rows already carry
     * the plugin state (feed query); the caller passes the opt-in set from
     * DataStore so this stays a plain function — Robolectric-testable.
     */
    fun post(context: Context, rows: List<UpdateFeedRow>, enabledPluginIds: Set<String>) {
        val fresh = rows.filter { !it.read && it.pluginId in enabledPluginIds }
        if (fresh.isEmpty()) return
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel(context)

        fresh.take(MAX_NOTES).forEach { row ->
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.notify(
                row.eventId.toInt(),
                buildRowNotification(context, row),
            )
        }
        if (fresh.size > 1) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.notify(
                SUMMARY_ID,
                NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("Nuevos capítulos")
                    .setContentText("${fresh.size} novedades en tus obras")
                    .setGroup(GROUP_KEY)
                    .setGroupSummary(true)
                    .setAutoCancel(true)
                    .build(),
            )
        }
    }

    private fun buildRowNotification(context: Context, row: UpdateFeedRow) =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(row.itemTitle)
            .setContentText(
                row.chapterTitle?.takeIf { it.isNotBlank() }
                    ?: "Capítulo ${row.chapterNumber}",
            )
            .setGroup(GROUP_KEY)
            .setContentIntent(contentIntent(context, row))
            .setAutoCancel(true)
            .build()

    private fun contentIntent(context: Context, row: UpdateFeedRow): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_PLUGIN_ID, row.pluginId)
            putExtra(EXTRA_URL, row.chapterUrl.ifBlank { row.itemUrl })
            putExtra(EXTRA_ITEM_ID, row.itemId)
        }
        return PendingIntent.getActivity(
            context,
            row.eventId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private const val SUMMARY_ID = Int.MAX_VALUE
}
