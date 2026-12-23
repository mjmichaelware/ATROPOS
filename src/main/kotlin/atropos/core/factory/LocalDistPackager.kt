/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/**
 * SD7-R-031: seals a built file in `dist/` with its SHA-256.
 *
 * It packages what a build produced and never makes the file itself: a missing or empty artifact, or
 * one that is not the kind of file its platform needs, is refused.
 */
class LocalDistPackager {
    fun seal(project: Path, artifactName: String, platform: TargetPlatform = TargetPlatform.LOCAL_DIST): Path {
        val dist = project.resolve("dist").normalize()
        val artifact = dist.resolve(artifactName).normalize()
        require(artifact.parent == dist) { "not a file name: $artifactName" }
        check(Files.isRegularFile(artifact) && Files.size(artifact) > 0) { "dist/$artifactName was not built" }
        val magic = MAGIC[platform]
        if (magic != null) {
            val start = Files.newInputStream(artifact).use { it.readNBytes(magic.size) }
            check(start.contentEquals(magic)) { "dist/$artifactName is no $platform file" }
        }
        val sha256 = Files.newInputStream(artifact).use(::sha256)
        Files.writeString(dist.resolve("$artifactName.sha256"), "$sha256  $artifactName\n")
        return artifact
    }

    private fun sha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65_536)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        val ZIP = byteArrayOf(0x50, 0x4b, 0x03, 0x04)
        val MAGIC = mapOf(
            TargetPlatform.ANDROID_APK to ZIP,
            TargetPlatform.JVM_JAR to ZIP,
            TargetPlatform.NATIVE_ELF to byteArrayOf(0x7f, 0x45, 0x4c, 0x46)
        )
    }
}
