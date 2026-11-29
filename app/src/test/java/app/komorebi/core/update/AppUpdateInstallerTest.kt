package app.komorebi.core.update

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * §11 (issue #17): the hand-off to the system installer — FileProvider
 * content URI, ACTION_VIEW with read grant, unknown-sources guidance and
 * temp cleanup.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class AppUpdateInstallerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Before
    fun setUp() {
        RuntimeEnvironment.getApplication()
    }

    private fun context() = RuntimeEnvironment.getApplication()

    @Test
    fun installIntentCarriesContentUriTypeAndGrant() {
        // The FileProvider maps getExternalFilesDir(null)/updates — the
        // download target, not an arbitrary tmp folder.
        val updatesDir = File(context().getExternalFilesDir(null), "updates")
        val apk = File(updatesDir, "komorebi-update.apk")
        apk.parentFile.mkdirs()
        apk.writeText("apk")

        val intent = AppUpdateInstaller.installIntent(context(), apk)

        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(
            "content://app.komorebi.fileprovider/updates/komorebi-update.apk",
            intent.data.toString(),
        )
        assertEquals("application/vnd.android.package-archive", intent.type)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun unknownSourcesGuidanceTriggersOnFreshContext() {
        // Robolectric defaults to no grant — the §11 one-tap path must ask.
        assertTrue(AppUpdateInstaller.unknownSourcesRequired(context()))
        val intent = AppUpdateInstaller.unknownSourcesIntent(context())
        assertEquals(
            android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            intent.action,
        )
        assertEquals("package:app.komorebi", intent.data.toString())
    }

    @Test
    fun deleteTempRemovesAndReportsMissing() {
        val apk = File(tmp.root, "update.apk")
        apk.writeText("x")
        assertTrue(AppUpdateInstaller.deleteTemp(apk))
        assertFalse(apk.exists())
        assertFalse(AppUpdateInstaller.deleteTemp(apk))
    }
}
