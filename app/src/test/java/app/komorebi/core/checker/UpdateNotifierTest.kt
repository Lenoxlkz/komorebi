package app.komorebi.core.checker

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.data.db.CheckerState
import app.komorebi.core.data.db.ItemType
import app.komorebi.core.data.db.UpdateFeedRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPendingIntent

/** §9.6/§13: grouped channel notifications, per-plugin opt-in gate (issue #13). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class UpdateNotifierTest {

    private lateinit var context: android.content.Context
    private lateinit var manager: NotificationManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        manager = context.getSystemService(NotificationManager::class.java)
    }

    private fun row(eventId: Long, pluginId: String, chapterTitle: String?) = UpdateFeedRow(
        eventId = eventId,
        timestamp = 100L,
        read = false,
        itemId = 7,
        itemTitle = "Obra X",
        coverUrl = null,
        pluginId = pluginId,
        itemUrl = "https://a.com/x",
        lastUrl = null,
        itemType = ItemType.MANGA,
        chapterId = 3,
        chapterUrl = "https://a.com/c/9",
        chapterNumber = 9f,
        chapterTitle = chapterTitle,
        checkerState = CheckerState.OK,
    )

    private fun grantNotifications() {
        shadowOf(context).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun enabledPluginPostsGroupedRowsAndSummaryOnOwnChannel() {
        grantNotifications()

        UpdateNotifier.post(
            context,
            listOf(row(1, "p1", "Capítulo 9"), row(2, "p1", null)),
            enabledPluginIds = setOf("p1"),
        )

        val posted = shadowOf(manager).allNotifications
        assertEquals(3, posted.size)
        assertTrue(posted.all { it.group == UpdateNotifier.GROUP_KEY })
        assertEquals(
            1,
            posted.count {
                it.flags and android.app.Notification.FLAG_GROUP_SUMMARY != 0
            },
        )
        // Own channel (§9.6) created on first post.
        assertNotNull(manager.getNotificationChannel(UpdateNotifier.CHANNEL_ID))
        val rowNote = posted.first { it.flags and android.app.Notification.FLAG_GROUP_SUMMARY == 0 }
        assertEquals("Obra X", rowNote.extras.getString(android.app.Notification.EXTRA_TITLE))
    }

    @Test
    fun singleFreshRowHasNoSummary() {
        grantNotifications()

        UpdateNotifier.post(context, listOf(row(1, "p1", "Capítulo 9")), setOf("p1"))

        assertEquals(1, shadowOf(manager).allNotifications.size)
    }

    @Test
    fun disabledPluginsStaySilent() {
        grantNotifications()

        UpdateNotifier.post(
            context,
            listOf(row(1, "p2", "Capítulo 1")),
            enabledPluginIds = setOf("p1"),
        )

        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test
    fun mixedOptInsNotifyOnlyEnabledPlugins() {
        grantNotifications()

        UpdateNotifier.post(
            context,
            listOf(row(1, "p1", null), row(2, "p2", null), row(3, "p1", null)),
            enabledPluginIds = setOf("p1"),
        )

        // 2 rows (p1) + 1 summary; p2 silent.
        assertEquals(3, shadowOf(manager).allNotifications.size)
    }

    @Test
    fun withoutPermissionNothingIsPosted() {
        // No grant: §9.2 — the permission is requested in context, the
        // notifier never assumes it.
        UpdateNotifier.post(context, listOf(row(1, "p1", null)), setOf("p1"))

        assertEquals(0, shadowOf(manager).allNotifications.size)
        assertNull(manager.getNotificationChannel(UpdateNotifier.CHANNEL_ID))
    }

    @Test
    fun tapActionCarriesDeepLinkExtras() {
        grantNotifications()

        UpdateNotifier.post(context, listOf(row(1, "p1", "Capítulo 9")), setOf("p1"))

        val note = shadowOf(manager).allNotifications.single()
        val pending = note.contentIntent as PendingIntent
        val intent: Intent = ShadowPendingIntent.getSavedIntent(pending)
        assertEquals("p1", intent.getStringExtra(UpdateNotifier.EXTRA_PLUGIN_ID))
        assertEquals("https://a.com/c/9", intent.getStringExtra(UpdateNotifier.EXTRA_URL))
        assertEquals(7L, intent.getLongExtra(UpdateNotifier.EXTRA_ITEM_ID, -1L))
    }
}
