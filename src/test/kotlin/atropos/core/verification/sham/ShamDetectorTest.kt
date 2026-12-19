package atropos.core.verification.sham

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-sham-detector-01",
    guards = ["SD12-AF-02"],
    statement = "If a function takes inputs, then it must read them and its answer must be able to change with them; a function that ignores a parameter, returns a constant, gives one value on every branch or overrides a contract with nothing must be reported, and a probed function must show the relation its charter names.",
    hit = "The planted shams are each reported with their pattern, the honest functions beside them are not, a constant function fails its probe and a monotone one passes.",
    miss = "A sham goes unreported, an honest function that uses its parameter only in a string template is reported, or a constant function passes its probe.",
    reviewBy = "2027-06-19"
)
class ShamDetectorTest
