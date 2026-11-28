package app.komorebi.core.web

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** §8.3: origin whitelist re-check for bridge messages (plugin `matches`). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class OriginMatcherTest {

    private val rules = setOf("https://sitiox.com/*", "https://*.sitiox.com/*")

    @Test
    fun literalHostMatchesAnyPath() {
        assertTrue(OriginMatcher.matches(rules, Uri.parse("https://sitiox.com/manga/a")))
        assertTrue(OriginMatcher.matches(rules, Uri.parse("https://sitiox.com/")))
    }

    @Test
    fun wildcardMatchesApexAndSubdomains() {
        assertTrue(OriginMatcher.matches(rules, Uri.parse("https://cdn.sitiox.com/player")))
        assertTrue(OriginMatcher.matches(rules, Uri.parse("https://a.b.sitiox.com/x")))
    }

    @Test
    fun foreignDomainsAndSchemesAreRejected() {
        assertFalse(OriginMatcher.matches(rules, Uri.parse("https://evil.com/manga")))
        assertFalse(OriginMatcher.matches(rules, Uri.parse("https://notsitiox.com/x")))
        assertFalse(OriginMatcher.matches(rules, Uri.parse("https://sitiox.com.evil.com/x")))
        assertFalse(OriginMatcher.matches(rules, Uri.parse("http://sitiox.com/x")))
    }

    @Test
    fun pathRulesArePrefixSensitive() {
        val scoped = setOf("https://sitiox.com/reader/*")
        assertTrue(OriginMatcher.matches(scoped, Uri.parse("https://sitiox.com/reader/ch-1")))
        assertFalse(OriginMatcher.matches(scoped, Uri.parse("https://sitiox.com/readerX")))
        assertFalse(OriginMatcher.matches(scoped, Uri.parse("https://sitiox.com/manga/a")))
    }

    @Test
    fun bareHostRuleMatchesAnyPathOnThatOrigin() {
        val rule = setOf("https://sitiox.com")
        assertTrue(OriginMatcher.matches(rule, Uri.parse("https://sitiox.com")))
        assertTrue(OriginMatcher.matches(rule, Uri.parse("https://sitiox.com/manga/a")))
        // A literal host rule never matches subdomains — that needs the wildcard.
        assertFalse(OriginMatcher.matches(rule, Uri.parse("https://sub.sitiox.com/x")))
    }

    @Test
    fun starRuleMatchesEverything() {
        assertTrue(OriginMatcher.matches(setOf("*"), Uri.parse("https://anything.example/x")))
        assertFalse(OriginMatcher.matches(emptySet(), Uri.parse("https://anything.example/x")))
    }
}
