package atropos.core.custodian.cleanup

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-custodian-cleanup-01",
    guards = ["SD12-AF-06"],
    statement = "If an import is unused in Kotlin, TypeScript or Python, then it must be reported, and the custodian must remove it in its next quiet window as one commit under its own identity, once per window, leaving files with uncommitted work untouched.",
    hit = "Unused imports in all three languages are found and rewritten away while used, aliased, operator, KDoc-linked, template-used and re-exported names stay; the custodian commits once in its window, a restarted custodian does not repeat that window, and a dirty file is skipped.",
    miss = "An unused import survives the clean-up, a used import is removed, the custodian commits outside its window or twice in one window, or it commits a file someone was still editing.",
    reviewBy = "2027-06-20"
)
class CustodianCleanupTest
