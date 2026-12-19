package atropos.core.verification

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-loc-ratchet-01",
    guards = ["SD12-AF-01"],
    statement = "If a file is judged by the file-size law, then over 350 lines must warn, a new file over 500 or a file crossing 500 or a file over 500 that grew must fail, and a legacy file over 500 that did not grow must only warn, exactly as the CI gate rules; and each confirmed fakery finding must lower its author's reputation by one fixed step.",
    hit = "All five ratchet cases give the CI verdict, line counts match newline counts, a git-tracked legacy file does not block the compile gate, and one failure costs the author exactly one point.",
    miss = "A legacy file blocks unrelated work, a grown file passes, the engine and CI disagree on a count, or a fakery finding leaves reputation unchanged or costs a variable amount.",
    reviewBy = "2027-06-19"
)
class LocRatchetTest {
}
