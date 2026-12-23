/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.verification

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-generated-tests-01",
    guards = ["SD12-AF-05"],
    statement = "If generated tests are reported as proven, then they reach the code they are about and were seen to fail on empty stubs.",
    hit = "A written test that fails on stubs is kept; without an author, without a run, or when it passes on stubs, nothing is proven.",
    miss = "Tests about their own stand-in or about nothing are written to disk and reported as failing on stubs.",
    reviewBy = "2027-06-23"
)
class Wave1TestSuiteGeneratorTest
