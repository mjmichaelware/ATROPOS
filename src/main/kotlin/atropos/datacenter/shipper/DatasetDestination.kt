/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.datacenter.shipper

/**
 * The dataset this installation sends its records to. There is no default: whoever runs ATROPOS
 * names a dataset of their own, or nothing leaves the machine.
 */
object DatasetDestination {
    private val NAMES = listOf("ATROPOS_HF_DATASET_REPO", "ATROPOS_DATASET_REPO")

    /** The named dataset, or an empty text when none was named. */
    fun named(environment: Map<String, String> = System.getenv()): String =
        NAMES.firstNotNullOfOrNull { environment[it]?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
}
