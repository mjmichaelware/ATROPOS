/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core

import atropos.core.security.SecretSinkMatrix
import atropos.core.verification.charter.Charter
import java.net.URI
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

@Charter(
    id = "CH-release-download-01",
    guards = ["SD12-AF-02"],
    statement = "If an update is downloaded, then it comes from the repository that built this copy, over GitHub's own addresses and encrypted all the way.",
    hit = "GitHub's redirect to its file store is followed, and a copy built elsewhere asks the repository that built it.",
    miss = "The redirect ends the update, another address or an unencrypted one is followed, or the update asks a repository that does not exist.",
    reviewBy = "2027-06-23"
)
class ReleaseDownloadTest {
    private val asked = mutableListOf<String>()

    private fun published(vararg answers: ReleaseDownload.Answer): ReleaseDownload {
        val left = ArrayDeque(answers.toList())
        return ReleaseDownload { address -> asked += address.toString(); left.removeFirst() }
    }

    private fun sentTo(location: String?) = ReleaseDownload.Answer(302, location, ByteArray(0))
    private fun file(text: String) = ReleaseDownload.Answer(200, null, text.toByteArray())

    @Test
    fun the_way_to_the_file_store_is_followed_to_the_file() {
        val store = "https://release-assets.githubusercontent.com/one/ATROPOS.jar?sig=a"
        assertEquals("jar", String(published(sentTo("/moved/ATROPOS.jar"), sentTo(store), file("jar")).fetch(RELEASE)))
        assertEquals(listOf(RELEASE, "https://github.com/moved/ATROPOS.jar", store), asked)
    }

    @Test
    fun nothing_is_asked_outside_github_or_without_encryption() {
        for (elsewhere in listOf("https://example.org/ATROPOS.jar", "http://github.com/a", "https://evilgithubusercontent.com/a", "https://github.com.example.org/a")) {
            asked.clear()
            assertFailsWith<IllegalArgumentException>(elsewhere) { published(sentTo(elsewhere)).fetch(RELEASE) }
            assertEquals(listOf(RELEASE), asked)
        }
        assertFailsWith<IllegalArgumentException> { published(sentTo(null)).fetch(RELEASE) }
    }

    @Test
    fun a_missing_file_and_a_circle_end_in_a_refusal() {
        assertContains(assertFailsWith<IllegalArgumentException> { published(ReleaseDownload.Answer(404, null, ByteArray(0))).fetch(RELEASE) }.message.orEmpty(), "404")
        assertFailsWith<IllegalStateException> { published(*Array(9) { sentTo(RELEASE) }).fetch(RELEASE) }
    }

    @Test
    fun a_copy_asks_the_repository_that_built_it() {
        assertEquals("someone/their-atropos", BuildStamp.repositoryIn(mapOf("repository" to "someone/their-atropos")))
        for (unusable in listOf("", "someone", "someone/a/b", "../x", "a b/c")) {
            assertNull(BuildStamp.repositoryIn(mapOf("repository" to unusable)), unusable)
        }
        val jar = Files.createTempFile("ATROPOS", ".jar")
        SelfUpdate("someone/their-atropos", download = { asked += it; error("stop here") }, installedJar = { jar }).update()
        assertEquals("/someone/their-atropos/releases/download/latest/ATROPOS.jar.sha256", URI.create(asked.single()).path)
    }

    @Test
    fun an_update_that_may_not_use_the_network_says_how_to_allow_it() {
        SecretSinkMatrix.resetDefaults()
        val refused = SelfUpdate(installedJar = { Files.createTempFile("ATROPOS", ".jar") }).update()
        assertContains(assertIs<SelfUpdate.Outcome.Refused>(refused).remedy, "atropos network on")
    }

    private companion object {
        const val RELEASE = "https://github.com/owner/repo/releases/download/latest/ATROPOS.jar"
    }
}
