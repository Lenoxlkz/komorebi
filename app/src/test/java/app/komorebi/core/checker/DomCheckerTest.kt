package app.komorebi.core.checker

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * #24: real-world plugin testing found that sites (achymanga) list chapters
 * with RELATIVE hrefs (`/manga/x/capitulo-37`). The DOM checker now resolves
 * them against the visited page — otherwise the notification opens a dead
 * URL. Junk data keeps its raw value: the checker never crashes on data.
 */
class DomCheckerTest {
    @Test
    fun absoluteUrlStaysUntouched() {
        assertEquals(
            "https://mangakatana.com/manga/x.1/c201",
            DomChecker.resolveUrl(
                "https://mangakatana.com/manga/x.1",
                "https://mangakatana.com/manga/x.1/c201",
            ),
        )
    }

    @Test
    fun relativeChapterHrefResolvesAgainstThePage() {
        assertEquals(
            "https://achymanga.online/manga/66870c7efd/x/capitulo-37",
            DomChecker.resolveUrl(
                "https://achymanga.online/manga/66870c7efd/x",
                "/manga/66870c7efd/x/capitulo-37",
            ),
        )
    }

    @Test
    fun protocolRelativeHrefResolvesAgainstTheOrigin() {
        assertEquals(
            "https://cdn.example.com/c1/001.webp",
            DomChecker.resolveUrl("https://example.com/manga/x", "//cdn.example.com/c1/001.webp"),
        )
    }

    @Test
    fun unresolvableJunkKeepsItsRawValue() {
        assertEquals(
            "not a url",
            DomChecker.resolveUrl("https://example.com/some page", "not a url"),
        )
    }
}
