package atropos.core.doctor.reachability

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-reachability-01",
    guards = ["SD12-AF-03"],
    statement = "If a production file is added, then it must be reachable through real calls or imports from a real entry point; a file referenced only by another unreachable file, or only in a comment or string, must be reported unreachable, and an unreachable new file must fail the audit.",
    hit = "Files called from Main, imported by a Next.js page or imported by a Python __main__ are reachable; a file used only by an orphan, or named only in a comment or string, is unreachable; the auditor fails for an unreachable new file and only reports old ones.",
    miss = "A file named in a comment counts as called, an orphan chain passes because its members reference each other, or the auditor passes whatever the code holds.",
    reviewBy = "2027-06-19"
)
class ReachabilityGraphTest {
}
