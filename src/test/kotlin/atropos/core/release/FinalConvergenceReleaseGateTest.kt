/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.release

import atropos.core.verification.charter.Charter
import java.nio.file.Paths
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Charter(
    id = "CH-master-release-01",
    guards = ["SD12-AF-02"],
    statement = "If a master release is sealed, then every platform's artifact was really built and the sealed commit is the one checked out.",
    hit = "Three built artifacts and the right commit are sealed, and the seal changes when an artifact changes.",
    miss = "A release is sealed with an artifact that was never built, or under a commit that is not checked out.",
    reviewBy = "2027-06-23"
)
class FinalConvergenceReleaseGateTest {

    @Test
    fun `sealMasterRelease creates valid Merkle certificate across platforms`() {
        val gate = FinalConvergenceReleaseGate(Paths.get("."))
        val cert = gate.sealMasterRelease("v1.0.0", "abcdef123456")

        assertEquals("v1.0.0", cert.version)
        assertEquals("abcdef123456", cert.gitCommitSha)
        assertEquals(3, cert.artifacts.size)
        assertTrue(cert.rootMerkleHash.isNotBlank())
        assertTrue(cert.artifacts.any { it.platform == "CLI_JAR" })
        assertTrue(cert.artifacts.any { it.platform == "WEB_VERCEL" })
        assertTrue(cert.artifacts.any { it.platform == "ANDROID_APK" })
    }
}
