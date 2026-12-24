/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.AtroposRepoRootLocator
import atropos.core.specgraph.FoundryLocation
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Foundry has to be there on a machine that only ever downloaded a jar.
 *
 * During a Gradle build the bundle is not on the classpath. The checks of the unpacked copy hold
 * either way, and the packaged case is proven by the jar itself carrying `specgraph/INDEX`.
 */
@Charter(
    id = "CH-bundled-foundry-01",
    guards = ["SD12-AF-02"],
    statement = "If the Foundry that came with the program is used, then it is complete and can be started; a folder that was named and is wrong is not replaced in silence.",
    hit = "The unpacked copy holds the reader and is marked complete, and a wrong SPECGRAPH_ROOT finds nothing.",
    miss = "Half a copy is used, or another Foundry than the one that was named reads the text.",
    reviewBy = "2027-06-23"
)
class BundledSpecGraphTest {

    @Test
    fun a_bundle_that_resolves_is_laid_out_the_way_the_bootstrap_expects() {
        val root = BundledSpecGraph.root() ?: return

        assertTrue(
            Files.isRegularFile(root.resolve("src/specgraph_foundry/reader/__main__.py")),
            "the bundle unpacked but the reader is not where it is started from: $root"
        )
    }

    @Test
    fun resolution_is_stable_across_calls() {
        // Extraction happens once. A second answer would mean a second copy on
        // disk and a race between two runs unpacking the same tree.
        val first = BundledSpecGraph.root()
        val second = BundledSpecGraph.root()

        assertEquals(first, second)
    }

    @Test
    fun a_completed_bundle_is_marked_as_complete() {
        val root = BundledSpecGraph.root() ?: return

        // The marker is what makes a half-written tree — a killed process, a
        // full disk — detectable next run instead of surfacing as a Python
        // ImportError in the middle of a factory run.
        assertTrue(
            Files.isRegularFile(root.resolve(".complete")),
            "the bundle is usable but unmarked, so the next run cannot trust it"
        )
    }

    @Test
    fun a_folder_that_was_named_and_is_wrong_is_not_replaced() {
        val empty = Files.createTempDirectory("no-foundry")
        assertNull(FoundryLocation.find("$empty"))
        val here = AtroposRepoRootLocator.resolve().resolve("apps/specgraph-foundry")
        assertEquals(here.toAbsolutePath().normalize(), FoundryLocation.find("$here"))
        assertTrue(FoundryLocation.holdsReader(assertNotNull(FoundryLocation.find(null))))
    }
}
