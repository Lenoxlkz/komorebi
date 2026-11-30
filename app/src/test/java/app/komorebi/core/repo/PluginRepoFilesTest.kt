package app.komorebi.core.repo

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.data.db.AppDatabase
import app.komorebi.core.plugin.PluginInstaller
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

/**
 * #24: the official plugin repo ships INSIDE this repo — `repo/index.json`,
 * its signature and every plugin ZIP under `repo/plugins`. This test keeps it
 * self-consistent: every shipped ZIP installs through the app's own
 * installer, the index matches the ZIPs it points at (sha256 + size +
 * id/version), and the signature verifies with the key embedded in the app
 * (OfficialRepo). If a maintainer forgets to re-sign after editing, CI fails.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PluginRepoFilesTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var installer: PluginInstaller

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        installer = PluginInstaller(context, db)
    }

    @After
    fun tearDown() {
        db.close()
        File(context.filesDir, "plugins").deleteRecursively()
    }

    /** Walk up from the module dir until the repo root (the one with repo/index.json). */
    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir")!!).absoluteFile
        while (dir != null) {
            if (File(dir, "repo/index.json").isFile) return dir
            dir = dir.parentFile
        }
        error("repo root not found — run inside the gradle checkout")
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun everyShippedZipInstallsThroughTheAppsOwnInstaller() = runTest {
        val zips = File(repoRoot(), "repo/plugins").listFiles { f -> f.name.endsWith(".zip") }!!
        assertTrue("no plugin ZIPs shipped", zips.isNotEmpty())
        zips.forEach { zip ->
            val entity = installer.installFromZip(zip.readBytes())
            assertTrue("install left ${zip.name} disabled", entity.enabled)
        }
    }

    @Test
    fun indexMatchesTheShippedZips() = runTest {
        val root = repoRoot()
        val entries = JSONObject(File(root, "repo/index.json").readText()).getJSONArray("plugins")
        assertTrue("index is empty", entries.length() > 0)
        for (i in 0 until entries.length()) {
            val entry = entries.getJSONObject(i)
            val zip = File(root, "repo/plugins/" + entry.getString("url").substringAfterLast('/'))
            assertTrue("missing ZIP for ${entry.getString("id")}", zip.isFile)
            val bytes = zip.readBytes()
            assertEquals("size drift for ${zip.name}", bytes.size.toLong(), entry.getLong("size"))
            assertEquals("sha256 drift for ${zip.name}", sha256(bytes), entry.getString("sha256"))
            val entity = installer.installFromZip(bytes)
            assertEquals("id drift for ${zip.name}", entry.getString("id"), entity.id)
            assertEquals("version drift for ${zip.name}", entry.getInt("version"), entity.version)
        }
    }

    @Test
    fun indexSignatureVerifiesWithTheKeyEmbeddedInTheApp() {
        val root = repoRoot()
        val indexBytes = File(root, "repo/index.json").readBytes()
        val signature = File(root, "repo/index.json.sig").readText().trim()
        val key = RepoSignatureVerifier.publicKey(OfficialRepo.PUBLIC_KEY_PEM)
        assertTrue(RepoSignatureVerifier.verify(indexBytes, signature, key))
    }
}
