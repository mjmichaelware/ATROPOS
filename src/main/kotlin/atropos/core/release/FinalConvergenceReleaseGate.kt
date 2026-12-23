/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.release

import atropos.core.certificate.CheckedOutCommit
import atropos.core.supremacy.MerkleLeaf
import atropos.core.supremacy.ReproducibilityCertificateEngine
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import org.json.JSONArray
import org.json.JSONObject

/**
 * CONV-001: Multi-Surface Final Convergence & Merkle Release Certification
 * Capstone certification atom: seals CLI JAR, Vercel Web, and Android APK into
 * an immutable Merkle MasterReleaseCertificate recorded in the sovereign ledger.
 */

data class PlatformArtifactDescriptor(
    val platform: String, // "CLI_JAR", "WEB_VERCEL", "ANDROID_APK"
    val artifactPath: String,
    val sha256Hex: String,
    val sizeBytes: Long
)

data class MasterReleaseCertificate(
    val version: String,
    val gitCommitSha: String,
    val artifacts: List<PlatformArtifactDescriptor>,
    val rootMerkleHash: String,
    val certifiedAtTimestamp: Long
)

class FinalConvergenceReleaseGate(
    val repoRoot: Path,
    val certificateEngine: ReproducibilityCertificateEngine = ReproducibilityCertificateEngine(),
    private val artifactPaths: Map<String, String> = RELEASE_ARTIFACTS,
    private val commits: CheckedOutCommit = CheckedOutCommit()
) {
    /** What is really on disk for each platform. A platform whose artifact was not built is absent. */
    fun auditAllPlatformArtifacts(): List<PlatformArtifactDescriptor> =
        artifactPaths.mapNotNull { (platform, relative) -> describe(platform, relative) }

    private fun describe(platform: String, relative: String): PlatformArtifactDescriptor? {
        val path = repoRoot.resolve(relative)
        val files = when {
            Files.isRegularFile(path) -> listOf(path)
            Files.isDirectory(path) -> Files.walk(path).use { walk -> walk.filter { Files.isRegularFile(it) }.toList() }
            else -> emptyList()
        }
        val leaves = files.map { certificateEngine.computeLeaf(repoRoot, it) }
        val size = leaves.sumOf { it.sizeBytes }
        if (size == 0L) return null
        val hash = if (Files.isRegularFile(path)) leaves.single().sha256Hex else certificateEngine.buildMerkleTree(leaves).rootHashHex
        return PlatformArtifactDescriptor(platform, relative, hash, size)
    }

    /** Seals a release only when every platform was built and [commitSha] is the commit checked out here. */
    fun sealMasterRelease(version: String, commitSha: String): MasterReleaseCertificate {
        val artifacts = auditAllPlatformArtifacts()
        val missing = artifactPaths.filterKeys { platform -> artifacts.none { it.platform == platform } }
        check(missing.isEmpty()) {
            "release not sealed, nothing built for: ${missing.entries.joinToString(", ") { "${it.key} (${it.value})" }}"
        }
        val commit = commits.of(repoRoot)
        check(commitSha == commit) { "release not sealed: asked for $commitSha but $commit is checked out" }
        val leaves = artifacts.map {
            MerkleLeaf(
                relativePath = it.artifactPath,
                sha256Hex = it.sha256Hex,
                sizeBytes = it.sizeBytes
            )
        }

        val merkleTree = certificateEngine.buildMerkleTree(leaves)

        val cert = MasterReleaseCertificate(
            version = version,
            gitCommitSha = commitSha,
            artifacts = artifacts,
            rootMerkleHash = merkleTree.rootHashHex,
            certifiedAtTimestamp = System.currentTimeMillis()
        )

        // Record event into sovereign ledger
        val ledgerPath = repoRoot.resolve(".atropos/ledger/events.jsonl")
        if (Files.exists(ledgerPath.parent)) {
            val eventJson = JSONObject().apply {
                put("type", "MASTER_RELEASE_CERTIFIED")
                put("version", version)
                put("commitSha", commitSha)
                put("rootMerkleHash", cert.rootMerkleHash)
                put("timestamp", cert.certifiedAtTimestamp)
            }
            Files.writeString(
                ledgerPath,
                eventJson.toString() + "\n",
                StandardCharsets.UTF_8,
                java.nio.file.StandardOpenOption.CREATE,
                java.nio.file.StandardOpenOption.APPEND
            )
        }

        return cert
    }

    fun exportReleaseManifest(certificate: MasterReleaseCertificate): Path {
        val outDir = repoRoot.resolve(".atropos/release")
        Files.createDirectories(outDir)
        val manifestFile = outDir.resolve("release-manifest-${certificate.version}.json")

        val root = JSONObject().apply {
            put("version", certificate.version)
            put("gitCommitSha", certificate.gitCommitSha)
            put("rootMerkleHash", certificate.rootMerkleHash)
            put("certifiedAtTimestamp", certificate.certifiedAtTimestamp)

            val artArr = JSONArray()
            certificate.artifacts.forEach { art ->
                val artObj = JSONObject().apply {
                    put("platform", art.platform)
                    put("artifactPath", art.artifactPath)
                    put("sha256Hex", art.sha256Hex)
                    put("sizeBytes", art.sizeBytes)
                }
                artArr.put(artObj)
            }
            put("artifacts", artArr)
        }

        Files.writeString(manifestFile, root.toString(2), StandardCharsets.UTF_8)
        return manifestFile
    }

    companion object {
        /** Where the build and the release workflow leave each platform's artifact. */
        val RELEASE_ARTIFACTS = mapOf(
            "CLI_JAR" to "build/libs/ATROPOS.jar",
            "WEB_VERCEL" to "apps/web/.next",
            "ANDROID_APK" to "build/apk/ATROPOS.apk"
        )
    }
}
