/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.policy

import atropos.core.dag.DagNode
import atropos.core.dag.DagNodeAction
import atropos.core.dag.DagStore
import atropos.core.dag.DagWorktreeCommandRunner
import atropos.core.factory.AppProjectMutationGate
import atropos.core.factory.AppVerificationHelper
import atropos.core.verification.charter.Charter
import atropos.core.worktree.IsolatedWorktreeService
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@Charter(
    id = "CH-secret-environment-01",
    guards = ["SD12-AF-08"],
    statement = "If ATROPOS runs a program that a model wrote, then that program finds no key, token or password of the owner in its environment.",
    hit = "A generated program and its check see the ordinary variables and none of the secret ones.",
    miss = "A generated program can read an API key and send it away.",
    reviewBy = "2027-06-23"
)
class SecretEnvironmentTest {
    @Test
    fun `names that hold a secret are told from names that do not`() {
        val secret = setOf("GROQ_API_KEY", "github_token", "DB_PASSWORD", "GOOGLE_APPLICATION_CREDENTIALS", "SSH_AUTH_SOCK", "DATABASE_URL", "GH_PAT")
        assertEquals(secret, SecretEnvironment.keys(secret + setOf("PATH", "HOME", "LANG", "JAVA_HOME", "PATIENCE", "AUTHOR")))
    }

    @Test
    fun `a generated program and its check see no key`() {
        val root = Files.createTempDirectory("secret-environment-")
        val java = Path.of(System.getProperty("java.home"), "bin", "java").toString()
        val builder = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), GeneratedProgramRun::class.java.name, root.toString())
            .redirectErrorStream(true).redirectOutput(root.resolve("run.log").toFile())
        builder.environment() += mapOf("GROQ_API_KEY" to SECRET, "ORDINARY" to "ordinary-value")
        val run = builder.start()
        assertEquals(true, run.waitFor(60, TimeUnit.SECONDS), "the run did not end")
        assertEquals(0, run.exitValue(), Files.readString(root.resolve("run.log")))
        listOf("step.txt", "check.txt").forEach { seen ->
            val environment = Files.readString(root.resolve(seen))
            assertContains(environment, "ordinary-value")
            assertFalse(SECRET in environment, "$seen shows the key")
            assertEquals(emptySet(), SecretEnvironment.keys(environment.lines().map { it.substringBefore('=') }.toSet()))
        }
    }

    private companion object {
        const val SECRET = "value-of-the-key"
    }
}

/** Runs a generated project's step and its check in a process of its own, whose environment holds a key. */
object GeneratedProgramRun {
    @JvmStatic
    fun main(args: Array<String>) {
        val root = Path.of(args.single())
        val project = root.resolve(".atropos/generated-projects/shown")
        AppProjectMutationGate(root).requireAllowed(root, project)
        Files.createDirectories(project)

        Files.writeString(project.resolve("verify.sh"), "env > '${root.resolve("step.txt")}'\n")
        val step = DagNode(id = "show", label = "show", action = DagNodeAction.RUN_COMMAND, actionPayload = "sh verify.sh", metaFile = root.resolve("show.json"))
        val agency = BoundedAgencyGate(ExecutionPolicyEngine(root))
        val ran = DagWorktreeCommandRunner(root, DagStore(root), IsolatedWorktreeService(root), agency).runIn(step, project)
        check(ran.ok) { ran.message }

        Files.writeString(project.resolve("verify.sh"), "env > '${root.resolve("check.txt")}'\necho APP_FACTORY_VERIFY_OK\n")
        AppVerificationHelper(root, AppProjectMutationGate.localAgency(root)).runVerify(project)
    }
}
