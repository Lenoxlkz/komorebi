package app.komorebi.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** §11 never-downgrade semantics (issue #17): strictly newer or nothing. */
class ReleaseVersionsTest {

    @Test
    fun stripsVPrefix() {
        assertEquals("0.2.0", ReleaseVersions.normalized("v0.2.0"))
        assertEquals("1.2.3", ReleaseVersions.normalized("1.2.3"))
    }

    @Test
    fun strictlyNewerReleases() {
        assertTrue(ReleaseVersions.isNewer("v0.2.0", "0.1.0"))
        assertTrue(ReleaseVersions.isNewer("1.10.0", "1.9.9"))
        assertTrue(ReleaseVersions.isNewer("2.0", "1.9.9")) // 2.0.0 > 1.9.9
    }

    @Test
    fun equalAndOlderNeverUpdate() {
        assertFalse(ReleaseVersions.isNewer("v0.1.0", "0.1.0"))
        assertFalse(ReleaseVersions.isNewer("0.0.9", "0.1.0"))
    }

    @Test
    fun malformedTagsAreIgnored() {
        assertFalse(ReleaseVersions.isNewer("", "0.1.0"))
        assertFalse(ReleaseVersions.isNewer("nightly", "0.1.0"))
        assertFalse(ReleaseVersions.isNewer("1.2.x", "0.1.0"))
        assertNull(ReleaseVersions.parse("abc"))
    }
}
