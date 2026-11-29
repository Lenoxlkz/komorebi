package app.komorebi.core.repo

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.data.db.AppDatabase
import app.komorebi.core.data.db.ItemEntity
import app.komorebi.core.data.db.ItemStatus
import app.komorebi.core.data.db.ItemType
import app.komorebi.core.plugin.PluginInstaller
import app.komorebi.core.plugin.TestWebp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The §7.4 verification chain end to end (issue #15 acceptance): signed
 * index → per-ZIP SHA-256 → size cap, against a real HTTP server, with the
 * install landing in Room through PluginInstaller. A tampered ZIP dies, an
 * update replaces files + version++ and preserves user data.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PluginRepoClientTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var installer: PluginInstaller
    private lateinit var server: MockWebServer

    /** Fresh per-test key: the "official" repo key for this scenario. */
    private lateinit var keys: KeyPair

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        installer = PluginInstaller(context, db)
        server = MockWebServer()
        server.start()
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        keys = generator.generateKeyPair()
    }

    @After
    fun tearDown() {
        db.close()
        server.shutdown()
        File(context.filesDir, "plugins").deleteRecursively()
    }

    private fun sign(bytes: ByteArray): String {
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(keys.private)
        signer.update(bytes)
        return Base64.getEncoder().encodeToString(signer.sign())
    }

    private fun client(allowInsecure: Boolean = true) = PluginRepoClient(
        publicKeyPem = pemOf(keys.public),
        allowInsecureBaseUrl = allowInsecure,
    )

    private fun pemOf(key: java.security.PublicKey): String = "-----BEGIN PUBLIC KEY-----\n" +
        Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(key.encoded) +
        "\n-----END PUBLIC KEY-----\n"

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

    private fun sampleZip(id: String, version: Int) = zipOf(
        "manifest.json" to manifestJson(id, version).toByteArray(),
        "inject.js" to "console.log('v$version')".toByteArray(),
        "icon.webp" to TestWebp.vp8x(128, 128),
    )

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun entryJson(zip: ByteArray, url: String, version: Int, size: Long? = null) =
        """{"id": "sitio-x", "name": "Sitio X", "version": $version, "type": "manga",
           "url": "$url",
           "sha256": "${sha256Hex(zip)}",
           "size": ${size ?: zip.size}}"""

    private fun indexJson(zip: ByteArray, url: String, version: Int, size: Long? = null) =
        """{"plugins": [${entryJson(zip, url, version, size)}]}"""

    private fun enqueueIndex(json: String, signature: String) {
        server.enqueue(MockResponse().setBody(json))
        server.enqueue(MockResponse().setBody(signature + "\n"))
    }

    private fun enqueueZip(zip: ByteArray) {
        server.enqueue(MockResponse().setBody(Buffer().write(zip)))
    }

    @Test
    fun installFromSignedRepoEndToEnd() = runBlocking {
        val zip = sampleZip("sitio-x", 1)
        val json = indexJson(zip, "${server.url("/plugins/x.zip")}", 1)
        enqueueIndex(json, sign(json.toByteArray()))
        enqueueZip(zip)

        val client = client()
        val index = client.fetchIndex(server.url("/").toString())
        assertTrue(index.official)
        val plugin = installer.installFromZip(
            client.downloadEntryZip(index.entries[0]),
            index.baseUrl,
        )

        assertEquals("sitio-x", plugin.id)
        assertEquals(1, plugin.version)
        assertEquals(index.baseUrl, plugin.repoUrl)
        assertEquals(1, db.pluginDao().getDue(Long.MAX_VALUE).size)
        assertNotNull(installer.pluginDir("sitio-x").listFiles())
    }

    @Test
    fun tamperedZipIsRejected() = runBlocking {
        val zip = sampleZip("sitio-x", 1)
        val tampered = zipOf(
            "manifest.json" to manifestJson("sitio-x", 99).toByteArray(),
            "icon.webp" to TestWebp.vp8x(128, 128),
        )
        val json = indexJson(zip, "${server.url("/plugins/x.zip")}", 1)
        enqueueIndex(json, sign(json.toByteArray()))
        // The served bytes are NOT what the signed index hashed.
        enqueueZip(tampered)

        val index = client().fetchIndex(server.url("/").toString())
        val result = runCatching { client().downloadEntryZip(index.entries[0]) }
        assertTrue(result.exceptionOrNull() is RepoException)
        // Nothing registered: the chain stopped before the installer.
        assertEquals(0, db.pluginDao().getDue(Long.MAX_VALUE).size)
    }

    @Test
    fun sizeMismatchIsRejected() = runBlocking {
        val zip = sampleZip("sitio-x", 1)
        val json = indexJson(zip, "${server.url("/plugins/x.zip")}", 1, size = zip.size - 1L)
        enqueueIndex(json, sign(json.toByteArray()))
        enqueueZip(zip)

        val index = client().fetchIndex(server.url("/").toString())
        val result = runCatching { client().downloadEntryZip(index.entries[0]) }
        assertTrue(result.exceptionOrNull() is RepoException)
    }

    @Test
    fun oversizedDownloadIsRejected() = runBlocking {
        val big = ByteArray((PluginRepoLimits.MAX_ZIP_BYTES + 1024).toInt()) { 0x41 }
        val json = indexJson(big, "${server.url("/plugins/big.zip")}", 1)
        enqueueIndex(json, sign(json.toByteArray()))
        enqueueZip(big)

        val index = client().fetchIndex(server.url("/").toString())
        val result = runCatching { client().downloadEntryZip(index.entries[0]) }
        assertTrue(result.exceptionOrNull() is RepoException)
    }

    @Test
    fun foreignSignedIndexIsMarkedUnofficial() = runBlocking {
        // §7.4: a third-party repo is NOT signed by the official key — it is
        // accepted with the explicit warning (official=false), never rejected
        // for that; ZIP hash + size still come from its own index.
        val zip = sampleZip("sitio-x", 1)
        val json = indexJson(zip, "${server.url("/plugins/x.zip")}", 1)
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val rogue = generator.generateKeyPair()
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(rogue.private)
        signer.update(json.toByteArray())
        enqueueIndex(json, Base64.getEncoder().encodeToString(signer.sign()))
        enqueueZip(zip)

        val client = client()
        val index = client.fetchIndex(server.url("/").toString())
        assertTrue(!index.official)
        installer.installFromZip(client.downloadEntryZip(index.entries[0]), index.baseUrl)
        assertEquals(1, db.pluginDao().getDue(Long.MAX_VALUE).size)
    }

    @Test
    fun insecureBaseUrlBlockedOutsideTests() = runBlocking {
        val result = runCatching { PluginRepoClient().fetchIndex(server.url("/").toString()) }
        assertTrue(result.exceptionOrNull() is RepoException)
        // Rejected before any bytes flew over plain http.
        assertEquals(0, server.requestCount)
    }

    @Test
    fun updateFromRepoReplacesVersionAndKeepsUserData() = runBlocking {
        val client = client()
        val base = server.url("/").toString()

        // v1 install, then user data lands on top of it (§7.3 preservation).
        val v1 = sampleZip("sitio-x", 1)
        val json1 = indexJson(v1, "${server.url("/x.zip")}", 1)
        enqueueIndex(json1, sign(json1.toByteArray()))
        enqueueZip(v1)
        val first = client.fetchIndex(base)
        installer.installFromZip(client.downloadEntryZip(first.entries[0]), base)
        db.libraryDao().insert(
            ItemEntity(
                pluginId = "sitio-x",
                url = "https://sitiox.com/manga/obra",
                type = ItemType.MANGA,
                title = "Obra",
                coverUrl = null,
                favorite = false,
                status = ItemStatus.IN_PROGRESS,
                lastUrl = null,
                lastPosition = null,
                totalPages = null,
                addedAt = 0L,
                lastReadAt = null,
            ),
        )

        // v2 arrives in the signed index → replace files + version++.
        val v2 = sampleZip("sitio-x", 2)
        val json2 = indexJson(v2, "${server.url("/x.zip")}", 2)
        enqueueIndex(json2, sign(json2.toByteArray()))
        enqueueZip(v2)
        val second = client.fetchIndex(base)
        installer.installFromZip(client.downloadEntryZip(second.entries[0]), base)

        val plugin = db.pluginDao().getDue(Long.MAX_VALUE).first { it.id == "sitio-x" }
        assertEquals(2, plugin.version)
        assertEquals(
            "Obra",
            db.libraryDao().getByUrl("sitio-x", "https://sitiox.com/manga/obra")?.title,
        )
    }
}
