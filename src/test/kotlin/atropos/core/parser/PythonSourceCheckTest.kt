/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.parser

import atropos.core.verification.charter.Charter

@Charter(
    id = "CH-python-names-01",
    guards = ["SD12-AF-02"],
    statement = "If a Python file uses a name nobody defines, or a part of the standard library that does not exist, then that is said before the file is run.",
    hit = "The missing import is named with its line, and a file that works is left alone.",
    miss = "Code that must fail on its first call passes for finished, or working code is sent back.",
    reviewBy = "2027-06-23"
)
class PythonSourceCheckTest
