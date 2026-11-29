package app.komorebi.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * §11 pre-install verification (issue #17): the digest must match the
 * release and the APK's signing certificate must equal the installed app's.
 */
class AppUpdateVerifierTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun fileWith(content: String): File =
        File(tmp.newFolder(), "a.bin").apply { writeText(content) }

    @Test
    fun sha256KnownVector() {
        val file = fileWith("hello")
        assertEquals(
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            AppUpdateVerifier.sha256Hex(file),
        )
    }

    @Test
    fun sha256MatchesAcceptsNullExpectedAndCase() {
        val file = fileWith("hello")
        assertTrue(AppUpdateVerifier.sha256Matches(file, null))
        assertTrue(
            AppUpdateVerifier.sha256Matches(
                file,
                "2CF24DBA5FB0A30E26E83B2AC5B9E29E1B161E5C1FA7425E73043362938B9824",
            ),
        )
        assertFalse(AppUpdateVerifier.sha256Matches(file, "deadbeef"))
    }

    @Test
    fun certificatesMatchExactSets() {
        val certA = byteArrayOf(1, 2, 3)
        val certB = byteArrayOf(4, 5, 6)
        assertTrue(AppUpdateVerifier.certificatesMatch(listOf(certA), listOf(certA)))
        assertTrue(
            AppUpdateVerifier.certificatesMatch(
                listOf(certA, certB),
                listOf(certB, certA),
            ),
        )
        assertFalse(AppUpdateVerifier.certificatesMatch(listOf(certA), listOf(certB)))
        assertFalse(AppUpdateVerifier.certificatesMatch(listOf(certA), emptyList()))
        assertFalse(AppUpdateVerifier.certificatesMatch(emptyList(), listOf(certA)))
    }

    @Test
    fun sameContentDifferentBytesFail() {
        val certA = byteArrayOf(1, 2, 3)
        val certACopy = byteArrayOf(1, 2, 3)
        assertTrue(AppUpdateVerifier.certificatesMatch(listOf(certA), listOf(certACopy)))
        assertFalse(
            AppUpdateVerifier.certificatesMatch(
                listOf(byteArrayOf(1, 2, 4)),
                listOf(certA),
            ),
        )
    }
}
