/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.datacenter.harvester

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertFalse

/** Adversarial coverage for the Zero Spam / Explicit Consent law. */
@Charter(
    id = "CH-repository-consent-01",
    guards = ["SD12-HV-05"],
    statement = "If a repository may be sent proposals, then this installation's owner named it or the repository itself asked for them.",
    hit = "A named repository and one with an opt-in label are allowed, whatever the case of the letters.",
    miss = "A stranger's repository, a lookalike, or one that was only built into the program is allowed.",
    reviewBy = "2027-06-23"
)
class RepositoryConsentGateTest {
    private val gate = RepositoryConsentGate()

    @Test
    fun `allowlisted owner repositories are authorized case-insensitively`() {
        assertTrue(gate.checkConsent("GitHub", "mjmichaelware/ATROPOS").isAuthorized)
        assertTrue(gate.checkConsent("GitHub", "MJMICHAELWARE/atropos").isAuthorized)
        assertTrue(gate.checkConsent("GitHub", "MichaelAPWare/atropos-engine").isAuthorized)
    }

    @Test
    fun `public stranger repositories are denied by default`() {
        for (repo in listOf("pallets/flask", "NodeBB/NodeBB", "spring-projects/spring-boot", "ktorio/ktor", "expressjs/express")) {
            assertFalse(gate.checkConsent("GitHub", repo).isAuthorized, repo)
        }
    }

    @Test
    fun `explicit opt-in tags authorize a stranger repository`() {
        assertTrue(gate.checkConsent("GitHub", "someone/project", listOf("atropos-opt-in")).isAuthorized)
        assertTrue(gate.checkConsent("GitHub", "someone/project", listOf(" AI-Contributions-Welcome ")).isAuthorized)
    }

    @Test
    fun `generic contribution labels are not consent`() {
        val generic = listOf("help wanted", "good first issue", "hacktoberfest", "open-source")
        assertFalse(gate.checkConsent("GitHub", "someone/project", generic).isAuthorized)
    }

    @Test
    fun `lookalike and prefix-extended identifiers are denied`() {
        for (repo in listOf("mjmichaelware/ATROPOS-fork", "mjmichaelware/ATROPOS/extra", "evil/mjmichaelware/ATROPOS", "mjmichaelware/ATROPO")) {
            assertFalse(gate.checkConsent("GitHub", repo).isAuthorized, repo)
        }
    }

    @Test
    fun `malformed identifiers are denied before any lookup`() {
        val malformed = listOf("", " ", "/", "owner/", "/repo", "../ATROPOS", "mjmichaelware/..", " mjmichaelware/ATROPOS", "mjmichaelware/ATROPOS\n", "owner repo/x")
        for (repo in malformed) {
            assertFalse(gate.checkConsent("GitHub", repo, listOf("atropos-opt-in")).isAuthorized, "'$repo'")
        }
    }
}
