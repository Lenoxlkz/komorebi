package app.komorebi.core.web

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** §7.2 manifest blocklist matching (§9.7 adblock, issue #16). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BlocklistMatcherTest {

    @Test
    fun literalHostMatches() {
        assertTrue(
            BlocklistMatcher.matches(
                setOf("ads.example.com"),
                Uri.parse("https://ads.example.com/banner.js"),
            ),
        )
    }

    @Test
    fun wildcardPatternMatchesApexAndSubdomains() {
        val patterns = setOf("*.tracker.net")
        assertTrue(BlocklistMatcher.matches(patterns, Uri.parse("https://tracker.net/pixel.gif")))
        assertTrue(BlocklistMatcher.matches(patterns, Uri.parse("https://cdn.tracker.net/x")))
        assertFalse(BlocklistMatcher.matches(patterns, Uri.parse("https://nottracker.net/x")))
        // "ends with .base" guard: subdomain trickery does not match.
        assertFalse(BlocklistMatcher.matches(patterns, Uri.parse("https://eviltracker.net/x")))
    }

    @Test
    fun unrelatedHostsPassThrough() {
        assertFalse(
            BlocklistMatcher.matches(
                setOf("ads.example.com", "*.tracker.net"),
                Uri.parse("https://sitiox.com/reader"),
            ),
        )
    }

    @Test
    fun emptyPatternsNeverBlock() {
        assertFalse(BlocklistMatcher.matches(emptySet(), Uri.parse("https://ads.example.com/x")))
    }

    @Test
    fun blankPatternsIgnored() {
        assertFalse(BlocklistMatcher.matches(setOf("  "), Uri.parse("https://anything.com/x")))
    }
}
