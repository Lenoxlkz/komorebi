package app.komorebi.core.plugin

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.data.db.AppDatabase
import app.komorebi.core.data.db.ChapterEntity
import app.komorebi.core.data.db.CheckerState
import app.komorebi.core.data.db.ItemEntity
import app.komorebi.core.data.db.ItemStatus
import app.komorebi.core.data.db.ItemType
import app.komorebi.core.data.db.UpdateEventEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Acceptance for issue #5: a sample KB-sized ZIP installs, lists in Plugins
 * and can be disabled/deleted with the exact inventory (§7.1-7.3, §9.4).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PluginInstallerTest {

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

    private fun manifestJson(id: String = "sitio-x", version: Int = 1) =
        """
        {"id": "$id", "name": "Sitio X", "version": $version, "type": "manga",
         "baseUrl": "https://sitiox.com",
         "matches": ["https://sitiox.com/*", "https://*.sitiox.com/*"],
         "icon": "icon.webp"}
        """.trimIndent()

    private fun zipOf(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun sampleZip(
        id: String = "sitio-x",
        version: Int = 1,
        withIcon: Boolean = true,
        iconBytes: ByteArray = TestWebp.vp8x(128, 128),
        manifest: ByteArray = manifestJson(id, version).toByteArray(),
    ): ByteArray {
        val entries = mutableListOf(
            "manifest.json" to manifest,
            "inject.js" to "console.log('injected')".toByteArray(),
            "style.css" to "body { color: red }".toByteArray(),
        )
        if (withIcon) entries.add("icon.webp" to iconBytes)
        return zipOf(*entries.toTypedArray())
    }

    private fun savedItem() = ItemEntity(
        pluginId = "sitio-x",
        url = "https://sitiox.com/manga/obra-a",
        type = ItemType.MANGA,
        title = "Obra A",
        coverUrl = null,
        favorite = false,
        status = ItemStatus.NONE,
        lastUrl = null,
        lastPosition = null,
        totalPages = null,
        addedAt = 0L,
        lastReadAt = null,
    )

    private fun expectReject(reason: InstallRejectReason, bytes: ByteArray) {
        val thrown = assertThrows(PluginInstallException::class.java) {
            runBlocking { installer.installFromZip(bytes) }
        }
        assertEquals(reason, thrown.reason)
    }

    @Test
    fun installsSampleZipAndListsInPlugins() = runTest {
        val entity = installer.installFromZip(sampleZip())

        assertEquals("sitio-x", entity.id)
        assertTrue(entity.enabled)
        assertEquals(CheckerState.UNVERIFIED, entity.checkerState)
        assertEquals(entity, db.pluginDao().getById("sitio-x"))
        assertEquals(1, db.pluginDao().observeAll().first().size)

        val dir = installer.pluginDir("sitio-x")
        assertTrue(File(dir, "manifest.json").exists())
        assertTrue(File(dir, "inject.js").exists())
        assertTrue(File(dir, "style.css").exists())
        assertTrue(File(dir, "icon.webp").readBytes().contentEquals(TestWebp.vp8x(128, 128)))
    }

    @Test
    fun rejectsOversizeZip() {
        expectReject(InstallRejectReason.ZIP_TOO_LARGE, ByteArray(512 * 1024 + 1))
    }

    @Test
    fun rejectsCorruptZip() {
        expectReject(InstallRejectReason.BAD_ZIP, ByteArray(64) { it.toByte() })
    }

    @Test
    fun rejectsMissingManifest() {
        expectReject(
            InstallRejectReason.BAD_MANIFEST,
            zipOf("inject.js" to "console.log()".toByteArray()),
        )
    }

    @Test
    fun rejectsNonHttpsMatches() = runTest {
        val manifest = manifestJson().replace(
            "https://*.sitiox.com/*",
            "http://legacy.sitiox.com/*",
        )
        expectReject(
            InstallRejectReason.MATCHES_NOT_HTTPS,
            sampleZip(manifest = manifest.toByteArray()),
        )
        assertFalse(installer.pluginDir("sitio-x").exists())
    }

    @Test
    fun rejectsMissingOversizeAndInvalidIcon() {
        expectReject(InstallRejectReason.ICON_MISSING, sampleZip(withIcon = false))
        expectReject(
            InstallRejectReason.ICON_TOO_LARGE,
            sampleZip(iconBytes = TestWebp.vp8x(513, 100)),
        )
        expectReject(
            InstallRejectReason.ICON_INVALID,
            sampleZip(iconBytes = "definitely not webp".toByteArray()),
        )
    }

    @Test
    fun updateReplacesFilesAndKeepsData() = runTest {
        installer.installFromZip(sampleZip())
        val itemId = db.libraryDao().insert(savedItem())

        val newIcon = TestWebp.vp8x(256, 256)
        val updated = installer.installFromZip(sampleZip(version = 2, iconBytes = newIcon))

        assertEquals(2, updated.version)
        assertTrue(
            installer.pluginDir("sitio-x").resolve("icon.webp").readBytes().contentEquals(newIcon),
        )
        assertEquals(itemId, db.libraryDao().getById(itemId)?.id)
        assertEquals(1, db.libraryDao().countAll())
    }

    @Test
    fun uninstallCascadesRoomFilesAndProfile() = runTest {
        installer.installFromZip(sampleZip())
        val itemId = db.libraryDao().insert(savedItem())
        val chapterId = db.chapterDao().insertAll(
            listOf(
                ChapterEntity(
                    itemId = itemId,
                    url = "https://sitiox.com/manga/obra-a/1",
                    number = 1f,
                    title = null,
                    seen = false,
                    discoveredAt = 0L,
                ),
            ),
        )
        db.updateEventDao().insert(
            UpdateEventEntity(
                itemId = itemId,
                chapterId = chapterId[0],
                timestamp = 1L,
                read = false,
            ),
        )
        assertEquals(1, db.pluginDao().inventoryFor("sitio-x").items)
        assertEquals(1, db.pluginDao().inventoryFor("sitio-x").chapters)
        assertEquals(1, db.pluginDao().inventoryFor("sitio-x").events)

        val deletedProfiles = mutableListOf<String>()
        installer.uninstall("sitio-x") { deletedProfiles.add(it) }

        assertNull(db.pluginDao().getById("sitio-x"))
        assertEquals(0, db.libraryDao().countAll())
        assertEquals(0, db.chapterDao().countAll())
        assertEquals(0, db.updateEventDao().countAll())
        assertFalse(installer.pluginDir("sitio-x").exists())
        assertEquals(listOf("sitio-x"), deletedProfiles)
    }

    @Test
    fun disableKeepsDataAndFiles() = runTest {
        installer.installFromZip(sampleZip())
        db.libraryDao().insert(savedItem())

        db.pluginDao().setEnabled("sitio-x", false)

        assertFalse(db.pluginDao().getById("sitio-x")!!.enabled)
        assertTrue(installer.pluginDir("sitio-x").resolve("manifest.json").exists())
        assertEquals(1, db.libraryDao().countAll())
    }
}
