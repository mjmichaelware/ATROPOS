/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.ast

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-import-check-01",
    guards = ["SD12-TT-07"],
    statement = "If an import is refused, then the project really has no such name or has two types with it.",
    hit = "An import of an enum, an annotation, an extension, an overload or an enum entry is accepted, and so are the imports of this project's own files.",
    miss = "Correct code is refused because the reader counted one declaration twice, or a missing name is accepted.",
    reviewBy = "2027-06-23"
)
class AstImportReconcilerTest
