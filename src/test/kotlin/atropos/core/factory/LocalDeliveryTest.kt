/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.factory

import atropos.core.verification.charter.Charter
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.json.JSONObject

@Charter(
    id = "CH-local-delivery-01",
    guards = ["SD12-AF-02"],
    statement = "If an image or a package is delivered, then it holds the files the build produced, sealed with their real hash.",
    hit = "The image can be unpacked by other tools and gives the same digest for the same files.",
    miss = "A placeholder is made for a build that never happened, or a digest covers only a name.",
    reviewBy = "2027-06-23"
)
class LocalDeliveryTest {
    private val deep = "lib/" + "a-long-folder-name/".repeat(7) + "module.txt"

    @Test
    fun an_image_unpacks_to_the_files_that_were_built() {
        val project = built("bin/run" to "#!/bin/sh\necho hi\n", deep to "deep", "empty" to "")
        project.resolve("dist/bin/run").toFile().setExecutable(true)

        val image = DeploymentService().produceOciImage(project, "my-app:1.0")

        val manifest = read(image, image.digest)
        val layer = manifest.getJSONArray("layers").getJSONObject(0)
        val config = read(image, hashIn(manifest.getJSONObject("config")))
        assertEquals("[\"${layer.getString("digest")}\"]", config.getJSONObject("rootfs").getJSONArray("diff_ids").toString())
        val named = JSONObject(Files.readString(image.directory.resolve("index.json"))).getJSONArray("manifests").getJSONObject(0)
        assertEquals(image.digest, hashIn(named))
        assertEquals("my-app:1.0", named.getJSONObject("annotations").getString("org.opencontainers.image.ref.name"))

        val out = Files.createTempDirectory("atropos-unpacked-")
        val tar = ProcessBuilder("tar", "-xf", blob(image, hashIn(layer)).toString(), "-C", out.toString()).redirectErrorStream(true).start()
        val said = tar.inputStream.bufferedReader().readText()
        assertEquals(0, tar.waitFor(), said)
        assertEquals("", said)
        assertEquals("deep", Files.readString(out.resolve("app/$deep")))
        assertEquals(0L, Files.size(out.resolve("app/empty")))
        assertTrue(Files.isExecutable(out.resolve("app/bin/run")))
        assertFalse(Files.isExecutable(out.resolve("app/empty")))
    }

    @Test
    fun the_digest_follows_the_content_and_nothing_else() {
        val first = built("a.txt" to "one", "b.txt" to "two")
        val same = built("b.txt" to "two", "a.txt" to "one")
        Files.setLastModifiedTime(same.resolve("dist/a.txt"), FileTime.fromMillis(0))
        val other = built("a.txt" to "one", "b.txt" to "TWO")
        fun digest(project: Path) = DeploymentService().produceOciImage(project, "app").digest

        assertEquals(digest(first), digest(same))
        assertNotEquals(digest(first), digest(other))
        assertEquals(digest(first), digest(first), "packing again over the old image")
    }

    @Test
    fun a_package_is_sealed_with_its_real_hash() {
        val project = built("tool" to "ELF")
        Files.write(project.resolve("dist/tool"), byteArrayOf(0x7f, 0x45, 0x4c, 0x46, 1, 2))

        DeploymentService().packageLocalDist(project, "tool", TargetPlatform.NATIVE_ELF)

        val check = ProcessBuilder("sha256sum", "-c", "tool.sha256").directory(project.resolve("dist").toFile()).start()
        assertEquals(0, check.waitFor())
    }

    @Test
    fun nothing_is_delivered_that_no_build_produced() {
        val project = built("app.apk" to "a text file", "empty.jar" to "")
        val service = DeploymentService()

        assertFailsWith<IllegalStateException> { service.packageLocalDist(project, "missing") }
        assertFalse(Files.exists(project.resolve("dist/missing")))
        assertFailsWith<IllegalStateException> { service.packageLocalDist(project, "app.apk", TargetPlatform.ANDROID_APK) }
        assertFailsWith<IllegalStateException> { service.packageLocalDist(project, "empty.jar", TargetPlatform.JVM_JAR) }
        assertFailsWith<IllegalArgumentException> { service.packageLocalDist(project, "../outside") }
        assertFailsWith<IllegalStateException> { service.produceOciImage(Files.createTempDirectory("atropos-unbuilt-"), "app") }
        assertFailsWith<IllegalArgumentException> { service.produceOciImage(project, "../../elsewhere") }
    }

    private fun built(vararg files: Pair<String, String>): Path {
        val project = Files.createTempDirectory("atropos-built-")
        for ((name, text) in files) {
            val file = project.resolve("dist").resolve(name)
            Files.createDirectories(file.parent)
            Files.writeString(file, text)
        }
        return project
    }

    private fun hashIn(descriptor: JSONObject) = descriptor.getString("digest").removePrefix("sha256:")

    private fun read(image: OciImage, hash: String) = JSONObject(Files.readString(blob(image, hash)))

    private fun blob(image: OciImage, hash: String): Path {
        val blob = image.directory.resolve("blobs/sha256").resolve(hash)
        val real = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(blob)).joinToString("") { "%02x".format(it) }
        assertEquals(hash, real, "every part is stored under its own hash")
        return blob
    }
}
