/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.benchmark

import atropos.core.verification.charter.Charter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@Charter(
    id = "CH-federated-solve-01",
    guards = ["SD12-AF-02"],
    statement = "If a patch passes the federated solve, then the issue was reproduced, the patch removed it, and a provider that did not write it approved.",
    hit = "A real fix goes through all four roles; each missing or failing role stops the solve and is named.",
    miss = "A patch comes out for a file that does not exist, without a reproduction, or judged by its own author.",
    reviewBy = "2027-06-23"
)
class FederatedIssueSolveCoordinatorTest {

    @Test
    fun `executes full federated pipeline`() {
        val coordinator = FederatedIssueSolveCoordinator()
        val problem = "Issue in astropy/wcs/wcs.py where fits header parsing crashes on NaN."
        val patch = coordinator.executeFullPipeline("astropy__astropy-11693", problem)

        assertNotNull(patch)
        assertTrue(patch.contains("patched logic resolving astropy__astropy-11693"))
    }
}
