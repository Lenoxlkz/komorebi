package app.komorebi.core.reader

import android.content.Context
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.web.SessionSetup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * §8.5 prerenderNext wiring (issue #18): warm decisions are honest — only a
 * plugin-defined selector plus a real link produce a warming session.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ReaderPrewarmerTest {

    private fun context(): Context = RuntimeEnvironment.getApplication()

    private fun setup(prerenderNext: String?) = SessionSetup.Config(
        matches = setOf("https://sitiox.com/*"),
        thirdPartyCookies = false,
        type = "manga",
        baseUrl = "https://sitiox.com",
        documentScript = "",
        prerenderNext = prerenderNext,
    )

    @Test
    fun noSelectorMeansNothingToWarm() {
        assertNull(
            ReaderPrewarmer.warmNextChapter(
                context = context(),
                pluginId = "sitio-x",
                setup = setup(prerenderNext = null),
                url = "https://sitiox.com/ch/2",
                scope = CoroutineScope(Dispatchers.Unconfined),
            ),
        )
    }

    @Test
    fun noNextLinkMeansNothingToWarm() {
        assertNull(
            ReaderPrewarmer.warmNextChapter(
                context = context(),
                pluginId = "sitio-x",
                setup = setup(prerenderNext = "a.next-chapter@href"),
                url = null,
                scope = CoroutineScope(Dispatchers.Unconfined),
            ),
        )
    }

    @Test
    fun aNewWarmReplacesTheCachedOne() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        ReaderPrewarmer.warmNextChapter(
            context = context(),
            pluginId = "sitio-x",
            setup = setup(prerenderNext = "a.next-chapter@href"),
            url = "https://sitiox.com/ch/2",
            scope = scope,
        )
        // launch(Dispatchers.Main) is queued — pump the looper so the
        // warm body (session creation + cache registration) actually runs.
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(ReaderPrewarmer.warmSessionActive)
        // §14: the cache holds ONE warm session — a new warm frees the old.
        ReaderPrewarmer.warmNextChapter(
            context = context(),
            pluginId = "sitio-x",
            setup = setup(prerenderNext = "a.next-chapter@href"),
            url = "https://sitiox.com/ch/3",
            scope = scope,
        )
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(ReaderPrewarmer.warmSessionActive)
        ReaderPrewarmer.destroyWarm()
        assertFalse(ReaderPrewarmer.warmSessionActive)
        ReaderPrewarmer.destroyWarm() // idempotent
        assertFalse(ReaderPrewarmer.warmSessionActive)
    }

    @Test
    fun trimMemoryFreesTheCacheUnderPressure() = runBlocking {
        ReaderPrewarmer.warmNextChapter(
            context = context(),
            pluginId = "sitio-x",
            setup = setup(prerenderNext = "a.next-chapter@href"),
            url = "https://sitiox.com/ch/2",
            scope = CoroutineScope(Dispatchers.Unconfined),
        )
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(ReaderPrewarmer.warmSessionActive)
        // §14: the active WebView survives mild trims; the cache goes first.
        ReaderPrewarmer.trimMemory(level = 4)
        assertTrue(ReaderPrewarmer.warmSessionActive)
        ReaderPrewarmer.trimMemory(level = 5) // TRIM_MEMORY_RUNNING_LOW
        assertFalse(ReaderPrewarmer.warmSessionActive)
    }

    @Test
    fun selectorAndLinkWarmASession() = runBlocking {
        val job = ReaderPrewarmer.warmNextChapter(
            context = context(),
            pluginId = "sitio-x",
            setup = setup(prerenderNext = "a.next-chapter@href"),
            url = "https://sitiox.com/ch/2",
            scope = CoroutineScope(Dispatchers.Unconfined),
        )
        assertNotNull(job)
        assertFalse(job!!.isCancelled)
    }
}
