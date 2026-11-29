package app.komorebi.core.reader

import app.komorebi.core.web.PagesPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §12 decision core (issue #18): pagination chaining, caps and the
 * broken-selector fallback.
 */
class ReaderPipelineTest {

    private fun payload(
        vararg urls: String,
        nextUrl: String? = null,
        nextChapter: String? = null,
    ) = PagesPayload(
        url = "https://sitiox.com/ch/1",
        urls = urls.toList(),
        nextUrl = nextUrl,
        nextChapterUrl = nextChapter,
    )

    @Test
    fun singlePageCompletesImmediately() {
        val pipeline = ReaderPipeline()
        val decision = pipeline.onPages(payload("p1.jpg", "p2.jpg"))
        val complete = decision as ReaderPipeline.Decision.Complete
        assertEquals(listOf("p1.jpg", "p2.jpg"), complete.pages)
        assertEquals(null, complete.nextChapterUrl)
    }

    @Test
    fun paginationChainsAndAccumulates() {
        val pipeline = ReaderPipeline()
        val first = pipeline.onPages(payload("p1.jpg", nextUrl = "https://sitiox.com/ch/1?pa=2"))
        val continueUrl = (first as ReaderPipeline.Decision.Continue).url
        assertEquals("https://sitiox.com/ch/1?pa=2", continueUrl)

        val second = pipeline.onPages(
            payload("p2.jpg", nextUrl = null, nextChapter = "https://sitiox.com/ch/2"),
        )
        val complete = second as ReaderPipeline.Decision.Complete
        assertEquals(listOf("p1.jpg", "p2.jpg"), complete.pages)
        assertEquals("https://sitiox.com/ch/2", complete.nextChapterUrl)
    }

    @Test
    fun emptyFirstPageIsBrokenSelectors() {
        val pipeline = ReaderPipeline()
        assertEquals(
            ReaderPipeline.Decision.Failed,
            pipeline.onPages(payload()),
        )
    }

    @Test
    fun emptyLaterPageKeepsExtractedSoFar() {
        val pipeline = ReaderPipeline()
        pipeline.onPages(payload("p1.jpg", nextUrl = "https://x/2"))
        val decision = pipeline.onPages(payload())
        val complete = decision as ReaderPipeline.Decision.Complete
        assertEquals(listOf("p1.jpg"), complete.pages)
    }

    @Test
    fun imageUrlsAreDeduplicated() {
        val pipeline = ReaderPipeline()
        pipeline.onPages(payload("p1.jpg", "p1.jpg", "p2.jpg"))
        assertEquals(2, pipeline.images.size)
    }

    @Test
    fun paginationCapStopsTheChain() {
        val pipeline = ReaderPipeline(maxPageLoads = 2)
        pipeline.onPages(payload("p1.jpg", nextUrl = "https://x/2"))
        val decision = pipeline.onPages(payload("p2.jpg", nextUrl = "https://x/3"))
        assertTrue(decision is ReaderPipeline.Decision.Complete)
    }

    @Test
    fun imageCapIsHonored() {
        val pipeline = ReaderPipeline(maxImages = 3)
        pipeline.onPages(payload("a", "b", "c", "d", "e"))
        assertEquals(3, pipeline.images.size)
    }
}
