// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.registry

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-requirements-registry-01",
    guards = ["SD12-RP-01"],
    statement = "If the engine needs a requirement, then it must read it from the registry shipped in the build, where every entry has a fixed schema and one plain-language sentence.",
    hit = "The shipped registry loads from the classpath, every atom a charter guards resolves from it, multi-sentence and duplicate entries are refused, and a proposal citing an unknown requirement is rejected.",
    miss = "The engine resolves an atom from a spec document, accepts a two-sentence statement or a duplicate id, or lets a proposal argue from a requirement the registry does not hold.",
    reviewBy = "2027-06-20"
)
class RequirementsRegistryTest
