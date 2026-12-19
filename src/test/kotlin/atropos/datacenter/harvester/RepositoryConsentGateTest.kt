/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.datacenter.harvester

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Adversarial coverage for the Zero Spam / Explicit Consent law. */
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
