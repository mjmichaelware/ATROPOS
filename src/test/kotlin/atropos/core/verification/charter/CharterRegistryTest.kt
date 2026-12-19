package atropos.core.verification.charter

@Charter(
    id = "CH-charter-registry-01",
    guards = ["SD12-TT-02"],
    statement = "If a test file is parsed, then every test function must be reported as charted or uncharted, and a charter that is blank, guards nothing, or is not an if-then sentence must be reported as defective.",
    hit = "Charted tests are recognised, uncharted ones are listed by name, and defective charters are flagged.",
    miss = "An uncharted test is reported as charted, or a defective charter passes as usable."
)
class CharterRegistryTest {
}
