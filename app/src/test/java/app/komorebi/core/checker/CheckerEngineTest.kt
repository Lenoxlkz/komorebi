package app.komorebi.core.checker

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.data.db.AppDatabase
import app.komorebi.core.data.db.CheckerState
import app.komorebi.core.data.db.ItemEntity
import app.komorebi.core.data.db.ItemStatus
import app.komorebi.core.data.db.ItemType
import app.komorebi.core.data.db.PluginEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * Sequential queue over an in-memory DB (spec §10.3-10.5, issue #11):
 * success → chapters/events/OK, failure → UNVERIFIED, batch cap, host delay,
 * idempotent re-runs.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class CheckerEngineTest {

    private lateinit var db: AppDatabase
    private lateinit var context: Context
    private var now = 1_000_000L
    private val delayCalls = mutableListOf<Long>()
    private val fetcherBodies = mutableMapOf<String, String>()
    private val fetchErrors = mutableMapOf<String, Exception>()
    private val fetchCalls = mutableListOf<String>()
    private val domResults = mutableMapOf<String, Map<String, List<ChapterCandidate>>>()
    private val domCalls = mutableListOf<List<String>>()

    private lateinit var engine: CheckerEngine

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        engine = CheckerEngine(
            context = context,
            db = db,
            httpFetcher = { url ->
                fetchCalls += url
                fetchErrors[url]?.let { throw it }
                fetcherBodies.getValue(url)
            },
            domFetcher = { _, pluginId, _, pageUrls, _ ->
                domCalls += pageUrls
                domResults[pluginId] ?: pageUrls.associateWith { emptyList() }
            },
            clock = { now },
            sameHostDelay = { delayCalls += it },
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun insertPlugin(id: String): PluginEntity {
        val plugin = PluginEntity(
            id = id,
            name = id,
            version = 1,
            type = "manga",
            enabled = true,
            repoUrl = null,
            settingsJson = "",
            nextCheckAt = 0L,
            checkerState = CheckerState.UNVERIFIED,
        )
        db.pluginDao().upsert(plugin)
        return plugin
    }

    private suspend fun insertItem(pluginId: String, url: String): ItemEntity {
        val item = ItemEntity(
            pluginId = pluginId,
            url = url,
            type = ItemType.MANGA,
            title = "Item $url",
            coverUrl = null,
            favorite = false,
            status = ItemStatus.NONE,
            lastUrl = null,
            lastPosition = null,
            totalPages = null,
            addedAt = 0L,
            lastReadAt = null,
        )
        return item.copy(id = db.libraryDao().insert(item))
    }

    private fun config(
        mode: CheckerConfig.Mode = CheckerConfig.Mode.JSON,
        endpoint: String? = null,
        listSelector: String? = null,
        intervalHours: Long? = null,
    ) = CheckerConfig(
        mode = mode,
        endpoint = endpoint,
        listPath = "chapters",
        numberField = "number",
        urlField = "url",
        titleField = "title",
        listSelector = listSelector,
        numberRegex = null,
        intervalHours = intervalHours,
    )

    @Test
    fun jsonSuccessCreatesChaptersEventsAndAdvancesPlugin() = runTest {
        val plugin = insertPlugin("p1")
        val item = insertItem("p1", "https://a.com/manga/x")
        val config = config(endpoint = "https://api.a.com/chapters?u={url}", intervalHours = 12)
        fetcherBodies[CheckerConfig.expand(config.endpoint!!, item.url)] =
            """{"chapters":[
                {"number":2,"url":"https://a.com/c/2","title":"Dos"},
                {"number":1,"url":"https://a.com/c/1","title":"Uno"}
            ]}"""

        val report = engine.runBatch(
            listOf(CheckerEngine.WorkUnit(item, plugin, config)),
            globalIntervalHours = 6,
        )

        assertEquals(1, report.checked)
        assertEquals(2, report.newChapters)
        assertEquals(2, report.events)
        assertTrue(report.failedPlugins.isEmpty())

        assertEquals(2, db.chapterDao().getForItem(item.id).size)
        assertEquals(2, db.updateEventDao().countAll())
        val saved = db.pluginDao().getById("p1")!!
        assertEquals(CheckerState.OK, saved.checkerState)
        assertEquals(now + 12 * 3_600_000L, saved.nextCheckAt)
    }

    @Test
    fun failureFlipsUnverifiedKeepsDataAndRetriesNextCycle() = runTest {
        val plugin = insertPlugin("p1")
        val item = insertItem("p1", "https://a.com/manga/x")
        val config = config(endpoint = "https://api.a.com/?u={url}")
        fetchErrors[CheckerConfig.expand(config.endpoint!!, item.url)] = IOException("offline")

        val report = engine.runBatch(
            listOf(CheckerEngine.WorkUnit(item, plugin, config)),
            globalIntervalHours = 6,
        )

        assertTrue(report.failedPlugins.contains("p1"))
        assertEquals(0, db.chapterDao().getForItem(item.id).size)
        assertEquals(0, db.updateEventDao().countAll())
        val saved = db.pluginDao().getById("p1")!!
        assertEquals(CheckerState.UNVERIFIED, saved.checkerState)
        // §10.5: the next cycle retries (nextCheckAt advanced regardless).
        assertEquals(now + 6 * 3_600_000L, saved.nextCheckAt)
    }

    @Test
    fun domBatchRunsOneSharedFetchPerPlugin() = runTest {
        val plugin = insertPlugin("dom")
        val itemA = insertItem("dom", "https://d.com/manga/a")
        val itemB = insertItem("dom", "https://d.com/manga/b")
        val config = config(mode = CheckerConfig.Mode.DOM, listSelector = "#list a")
        domResults["dom"] = mapOf(
            "https://d.com/manga/a" to listOf(
                ChapterCandidate(5f, "https://d.com/c/5", "Cap 5"),
            ),
            "https://d.com/manga/b" to listOf(
                ChapterCandidate(7f, "https://d.com/c/7", "Cap 7"),
            ),
        )

        val report = engine.runBatch(
            listOf(
                CheckerEngine.WorkUnit(itemA, plugin, config),
                CheckerEngine.WorkUnit(itemB, plugin, config),
            ),
            globalIntervalHours = 6,
        )

        assertEquals(2, report.checked)
        assertEquals(2, report.newChapters)
        // One hidden-WebView batch for the whole plugin (§10.3 reuse).
        assertEquals(1, domCalls.size)
        assertEquals(
            listOf("https://d.com/manga/a", "https://d.com/manga/b"),
            domCalls[0],
        )
        assertTrue(report.failedPlugins.isEmpty())
        assertEquals(CheckerState.OK, db.pluginDao().getById("dom")!!.checkerState)
    }

    @Test
    fun domMissingPageLeavesPluginUnverified() = runTest {
        val plugin = insertPlugin("dom")
        val itemA = insertItem("dom", "https://d.com/manga/a")
        val itemB = insertItem("dom", "https://d.com/manga/b")
        val config = config(mode = CheckerConfig.Mode.DOM, listSelector = "#list a")
        domResults["dom"] = mapOf(
            // Only the first page produced data; the second one timed out.
            "https://d.com/manga/a" to listOf(
                ChapterCandidate(5f, "https://d.com/c/5", "Cap 5"),
            ),
        )

        val report = engine.runBatch(
            listOf(
                CheckerEngine.WorkUnit(itemA, plugin, config),
                CheckerEngine.WorkUnit(itemB, plugin, config),
            ),
            globalIntervalHours = 6,
        )

        assertTrue(report.failedPlugins.contains("dom"))
        assertEquals(CheckerState.UNVERIFIED, db.pluginDao().getById("dom")!!.checkerState)
        // The verified page still stored its real chapters (§10 honesty).
        assertEquals(1, db.chapterDao().getForItem(itemA.id).size)
        assertEquals(0, db.chapterDao().getForItem(itemB.id).size)
    }

    @Test
    fun sameHostDelayOnlyBetweenConsecutiveSameHostRequests() = runTest {
        val pluginP1 = insertPlugin("p1")
        val pluginP2 = insertPlugin("p2")
        val itemA = insertItem("p1", "https://a.com/x")
        val itemB = insertItem("p2", "https://a.com/y")
        val itemC = insertItem("p2", "https://other.com/z")
        listOf(itemA, itemB, itemC).forEach { item ->
            val key = when (item.url) {
                "https://other.com/z" -> CheckerConfig.expand(
                    "https://api.other.com/?u={url}",
                    item.url,
                )
                else -> CheckerConfig.expand("https://api.a.com/?u={url}", item.url)
            }
            fetcherBodies[key] = """{"chapters":[]}"""
        }

        engine.runBatch(
            listOf(
                CheckerEngine.WorkUnit(
                    itemA,
                    pluginP1,
                    config(endpoint = "https://api.a.com/?u={url}"),
                ),
                CheckerEngine.WorkUnit(
                    itemB,
                    pluginP2,
                    config(endpoint = "https://api.a.com/?u={url}"),
                ),
                CheckerEngine.WorkUnit(
                    itemC,
                    pluginP2,
                    config(endpoint = "https://api.other.com/?u={url}"),
                ),
            ),
            globalIntervalHours = 6,
        )

        // a.com → a.com delayed; other.com is a new host: no delay.
        assertEquals(1, delayCalls.size)
    }

    @Test
    fun batchCapLimitsTheQueue() = runTest {
        val plugin = insertPlugin("p1")
        val units = (1..3).map { index ->
            val item = insertItem("p1", "https://a.com/manga/$index")
            CheckerEngine.WorkUnit(item, plugin, config(endpoint = "https://api.a.com/?u={url}"))
        }
        val cappedEngine = CheckerEngine(
            context = context,
            db = db,
            httpFetcher = { url ->
                fetchCalls += url
                fetcherBodies.getOrDefault(url, """{"chapters":[]}""")
            },
            domFetcher = { _, _, _, pageUrls, _ -> pageUrls.associateWith { emptyList() } },
            clock = { now },
            batchCap = 2,
        )

        val report = cappedEngine.runBatch(units, globalIntervalHours = 6)

        assertEquals(2, report.checked)
        assertEquals(2, fetchCalls.size)
    }

    @Test
    fun rerunIsIdempotentNoDuplicateChaptersOrEvents() = runTest {
        val plugin = insertPlugin("p1")
        val item = insertItem("p1", "https://a.com/manga/x")
        val config = config(endpoint = "https://api.a.com/?u={url}")
        fetcherBodies[CheckerConfig.expand(config.endpoint!!, item.url)] =
            """{"chapters":[{"number":1,"url":"https://a.com/c/1","title":"Uno"}]}"""

        val first = engine.runBatch(
            listOf(CheckerEngine.WorkUnit(item, plugin, config)),
            globalIntervalHours = 6,
        )
        val second = engine.runBatch(
            listOf(CheckerEngine.WorkUnit(item, plugin, config)),
            globalIntervalHours = 6,
        )

        assertEquals(1, first.newChapters)
        assertEquals(0, second.newChapters)
        assertEquals(1, db.chapterDao().getForItem(item.id).size)
        assertEquals(1, db.updateEventDao().countAll())
    }
}
