package atropos.core.doctor.reachability

import atropos.core.doctor.ProductionSymbolOrphanAuditor
import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Charter(
    id = "CH-reachability-01",
    guards = ["SD12-AF-03"],
    statement = "If a production file is added, then it must be reachable through real calls or imports from a real entry point; a file referenced only by another unreachable file, or only in a comment or string, must be reported unreachable, and an unreachable new file must fail the audit.",
    hit = "Files called from Main, imported by a Next.js page or imported by a Python __main__ are reachable; a file used only by an orphan, or named only in a comment or string, is unreachable; the auditor fails for an unreachable new file and only reports old ones.",
    miss = "A file named in a comment counts as called, an orphan chain passes because its members reference each other, or the auditor passes whatever the code holds.",
    reviewBy = "2027-06-19"
)
class ReachabilityGraphTest {
    private fun write(root: Path, rel: String, text: String) {
        val f = root.resolve(rel)
        Files.createDirectories(f.parent)
        Files.writeString(f, text)
    }

    private fun repo(): Path {
        val root = Files.createTempDirectory("reach")
        write(root, "src/main/kotlin/atropos/Main.kt", "package atropos\nimport atropos.a.Alpha\nfun main() { Alpha().run() }\n")
        write(root, "src/main/kotlin/atropos/a/Alpha.kt", "package atropos.a\n// Delta is mentioned here only\nclass Alpha { fun run() = Beta.go(\"Delta\") }\n")
        write(root, "src/main/kotlin/atropos/a/Beta.kt", "package atropos.a\nobject Beta { fun go(s: String) = s }\n")
        write(root, "src/main/kotlin/atropos/b/Orphan.kt", "package atropos.b\nclass Orphan { val g = Gamma() }\n")
        write(root, "src/main/kotlin/atropos/b/Gamma.kt", "package atropos.b\nclass Gamma { val o: Orphan? = null }\n")
        write(root, "src/main/kotlin/atropos/c/Delta.kt", "package atropos.c\nclass Delta\n")
        write(root, "apps/web/src/app/page.tsx", "import { Card } from '@/components/card'\nexport default function Page() { return Card() }\n")
        write(root, "apps/web/src/components/card.tsx", "export function Card() { return null }\n")
        write(root, "apps/web/src/components/unused.tsx", "export function Unused() { return null }\n")
        write(root, "apps/specgraph-foundry/src/pkg/__main__.py", "from pkg.compiler import run\nrun()\n")
        write(root, "apps/specgraph-foundry/src/pkg/compiler.py", "def run():\n    return 1\n")
        write(root, "apps/specgraph-foundry/src/pkg/stale.py", "def stale():\n    return 2\n")
        return root
    }

    @Test
    fun `reachability follows real calls and imports only`() {
        val result = ReachabilityGraph(repo()).analyse()
        val reachable = result.reachable
        assertTrue("src/main/kotlin/atropos/a/Alpha.kt" in reachable)
        assertTrue("src/main/kotlin/atropos/a/Beta.kt" in reachable)
        assertTrue("apps/web/src/components/card.tsx" in reachable)
        assertTrue("apps/specgraph-foundry/src/pkg/compiler.py" in reachable)
        assertEquals(listOf(
            "apps/specgraph-foundry/src/pkg/stale.py",
            "apps/web/src/components/unused.tsx",
            "src/main/kotlin/atropos/b/Gamma.kt",
            "src/main/kotlin/atropos/b/Orphan.kt",
            "src/main/kotlin/atropos/c/Delta.kt"
        ), result.unreachable)
    }

    @Test
    fun `an unreachable new file fails the audit while old orphans only report`() {
        val auditor = ProductionSymbolOrphanAuditor(repo())
        assertTrue(auditor.auditSymbolCallers().auditPassed)
        assertFalse(auditor.auditSymbolCallers(newFiles = setOf("src/main/kotlin/atropos/c/Delta.kt")).auditPassed)
        assertEquals(listOf("src/main/kotlin/atropos/b/Gamma.kt"), auditor.blocking(emptySet(), setOf("src/main/kotlin/atropos/b/Gamma.kt")))
    }

    @Test
    fun `comments and string contents are masked`() {
        val masked = CodeMask.mask("val a = \"Delta\" // Delta\n/* Delta */ val b = 1")
        assertFalse("Delta" in masked)
        assertTrue("val b = 1" in masked)
    }
}
