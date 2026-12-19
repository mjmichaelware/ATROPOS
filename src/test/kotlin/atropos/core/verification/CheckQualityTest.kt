package atropos.core.verification

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-check-quality-01",
    guards = ["SD12-TT-07"],
    statement = "If a check is measured, then its sensitivity must count only compiling mutants it rejects, its specificity must count correct rewrites it accepts, and it may judge code only when both reach 90 percent.",
    hit = "Charter-targeted mutants touch only the charter's subject lines, correct variants preserve behaviour, non-compiling mutants are excluded, and the 90 percent bar is enforced on both scores.",
    miss = "A non-compiling mutant counts as caught, a mutant changes a line outside the subject, or a check below 90 percent on either score may judge.",
    reviewBy = "2027-06-19"
)
class CheckQualityTest {
}
