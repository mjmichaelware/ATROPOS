/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.ops.DeployableFiles
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.DigestOutputStream
import java.security.MessageDigest

/** An image on disk; [digest] is the SHA-256 of its manifest, the name registries know it by. */
data class OciImage(val directory: Path, val digest: String)

/**
 * SD7-R-030: packs a built folder as an OCI image layout, readable by podman, skopeo and docker.
 *
 * The files go under `/app` in one layer. The same files give the same digest on every machine.
 */
class OciImageWriter(private val architecture: String = machineArchitecture()) {
    fun write(built: Path, output: Path, imageName: String): OciImage {
        require(NAME.matches(imageName)) { "not an image name: $imageName" }
        val files = DeployableFiles.built(built)
        check(files.isNotEmpty()) { "$built holds nothing to pack" }
        val blobs = Files.createDirectories(output.resolve("blobs/sha256"))
        val layer = blob(blobs) { target ->
            val tar = TarWriter(target)
            files.forEach { (name, file) -> tar.file("app/$name", file) }
            tar.end()
        }
        val config = text(
            blobs,
            """{"architecture":"$architecture","os":"linux","config":{"WorkingDir":"/app"},""" +
                """"rootfs":{"type":"layers","diff_ids":["sha256:${layer.first}"]}}"""
        )
        val manifest = text(
            blobs,
            """{"schemaVersion":2,"mediaType":"$MANIFEST",""" +
                """"config":${descriptor("application/vnd.oci.image.config.v1+json", config)},""" +
                """"layers":[${descriptor("application/vnd.oci.image.layer.v1.tar", layer)}]}"""
        )
        val named = descriptor(MANIFEST, manifest).dropLast(1) + ""","annotations":{"org.opencontainers.image.ref.name":"$imageName"}}"""
        Files.writeString(output.resolve("index.json"), """{"schemaVersion":2,"manifests":[$named]}""")
        Files.writeString(output.resolve("oci-layout"), """{"imageLayoutVersion":"1.0.0"}""")
        return OciImage(output, manifest.first)
    }

    private fun descriptor(type: String, blob: Pair<String, Long>) =
        """{"mediaType":"$type","digest":"sha256:${blob.first}","size":${blob.second}}"""

    private fun text(blobs: Path, content: String) = blob(blobs) { it.write(content.toByteArray()) }

    /** Stores what [write] produces under its own hash. Returns the hash and the size. */
    private fun blob(blobs: Path, write: (java.io.OutputStream) -> Unit): Pair<String, Long> {
        val digest = MessageDigest.getInstance("SHA-256")
        val unnamed = Files.createTempFile(blobs, "blob", ".part")
        DigestOutputStream(Files.newOutputStream(unnamed), digest).buffered().use(write)
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        val size = Files.size(unnamed)
        Files.move(unnamed, blobs.resolve(hash), StandardCopyOption.REPLACE_EXISTING)
        return hash to size
    }

    private companion object {
        const val MANIFEST = "application/vnd.oci.image.manifest.v1+json"
        val NAME = Regex("[a-z0-9]+(?:[._/:-][a-z0-9]+)*")

        fun machineArchitecture(): String = when (val name = System.getProperty("os.arch")) {
            "aarch64" -> "arm64"
            "x86_64" -> "amd64"
            else -> name
        }
    }
}
