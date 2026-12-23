/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.ops

import atropos.core.memory.LocalMemoryStore
import atropos.core.orchestration.AutonomousDeploymentSeam
import atropos.core.orchestration.CloudDeploymentAdapter
import atropos.core.orchestration.CloudDeploymentResult
import atropos.core.policy.BoundedAgencyGate
import atropos.core.verification.charter.Charter
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipInputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.json.JSONObject

@Charter(
    id = "CH-cloud-deploy-01",
    guards = ["SD12-AF-02"],
    statement = "If a deployment is reported as live, then the files were uploaded, the service finished it and its address answered 200.",
    hit = "The service receives every public file, and the result follows what the service and the address say.",
    miss = "An address nobody deployed to is reported as live, or a hidden file or a secret is published.",
    reviewBy = "2027-06-23"
)
class CloudDeploymentDriversTest {
    private class Call(val method: String, val path: String, val token: String?, val digest: String?, val body: ByteArray)

    /** Stands in for both services: takes what they take, and answers what the test tells it to. */
    private val calls = CopyOnWriteArrayList<Call>()
    private var states = listOf("BUILDING", "READY")
    private var siteStatus = 200
    private var uploadStatus = 200
    private var asked = 0
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val base = "http://127.0.0.1:${server.address.port}"

    init {
        server.createContext("/") { exchange ->
            val headers = exchange.requestHeaders
            val path = exchange.requestURI.path
            calls += Call(exchange.requestMethod, path, headers.getFirst("Authorization"), headers.getFirst("x-vercel-digest"), exchange.requestBody.readAllBytes())
            val (status, text) = answer(exchange.requestMethod, path)
            exchange.sendResponseHeaders(status, text.length.toLong())
            exchange.responseBody.use { it.write(text.toByteArray()) }
        }
        server.start()
    }

    private fun answer(method: String, path: String): Pair<Int, String> = when {
        path == "/site" -> siteStatus to "page"
        path == "/v2/files" -> uploadStatus to "{}"
        method == "POST" -> uploadStatus to """{"id":"d1","url":"$base/site"}"""
        else -> states[minOf(asked++, states.size - 1)].let { 200 to """{"readyState":"$it","state":"$it"}""" }
    }

    @AfterTest
    fun stop() = server.stop(0)

    @Test
    fun vercel_gets_every_public_source_file_and_only_those() {
        val project = folder(
            "index.html" to "<h1>hi</h1>", "css/site.css" to "body{}", ".well-known/security.txt" to "Contact: me",
            ".env" to "KEY=1", "private.json" to "{}", "notes.txt" to "todo", "node_modules/a/index.js" to "1",
            ".gitignore" to "private.json\n", ".vercelignore" to "notes.txt\n"
        )
        assertEquals(0, ProcessBuilder("git", "init", "-q").directory(project.toFile()).start().waitFor())
        Files.createSymbolicLink(project.resolve("linked.txt"), project.resolve(".env"))

        val result = vercel().deploy(project, "https://my-site.vercel.app")

        assertTrue(result.success, result.diagnostic.orEmpty())
        assertEquals("$base/site" to 200, result.productionUrl to result.httpStatusCode)
        val wanted = JSONObject(String(calls.single { it.path == "/v13/deployments" }.body))
        val files = wanted.getJSONArray("files").map { it as JSONObject }
        assertEquals("my-site" to "production", wanted.getString("name") to wanted.getString("target"))
        assertEquals(setOf("index.html", "css/site.css", ".well-known/security.txt"), files.map { it.getString("file") }.toSet())
        val uploads = calls.filter { it.path == "/v2/files" }
        assertEquals(files.map { it.getString("sha") }.toSet(), uploads.map { it.digest }.toSet())
        for (upload in uploads) assertEquals(sha1(upload.body), upload.digest)
        assertTrue(calls.filter { it.path != "/site" }.all { it.token == "Bearer secret-token" })
        assertNull(calls.last().token, "the token is for the service, not for the published page")
    }

    @Test
    fun netlify_gets_the_built_folder_as_one_archive() {
        states = listOf("uploading", "ready")
        val built = folder("index.html" to "<h1>hi</h1>", "app/main.js" to "run()", ".DS_Store" to "x")

        val result = netlify().deploy(built, "https://site.example")

        assertTrue(result.success, result.diagnostic.orEmpty())
        val upload = calls.first()
        assertEquals("/api/v1/sites/site-1/deploys", upload.path)
        val packed = mutableMapOf<String, String>()
        ZipInputStream(upload.body.inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.forEach { packed[it.name] = String(zip.readBytes()) }
        }
        assertEquals(mapOf("app/main.js" to "run()", "index.html" to "<h1>hi</h1>"), packed)
    }

    @Test
    fun a_deployment_that_is_not_live_is_never_a_success() {
        val site = folder("index.html" to "hi")
        fun outcome(described: String) {
            for (driver in listOf(vercel(), netlify())) {
                asked = 0
                val result = driver.deploy(site, "https://site.example")
                assertFalse(result.success, "$described: ${driver.javaClass.simpleName}")
                assertTrue(result.diagnostic.orEmpty().isNotBlank())
            }
        }
        states = listOf("BUILDING", "building")
        outcome("it never finished")
        states = listOf("ERROR")
        outcome("vercel failed it, netlify never finished it")
        states = listOf("error")
        outcome("netlify failed it, vercel never finished it")
        uploadStatus = 403
        outcome("the token was refused")
        uploadStatus = 200
        siteStatus = 404
        states = listOf("READY")
        assertFalse(vercel().deploy(site, "https://site.example").success, "the address does not answer")
        states = listOf("ready")
        assertFalse(netlify().deploy(site, "https://site.example").success, "the address does not answer")
        val nobody = "http://127.0.0.1:1"
        assertFalse(VercelDeploymentDriver("t", nobody, http, watch).deploy(site, "https://site.example").success, "no service")
        assertFalse(NetlifyDeploymentDriver("t", "site-1", nobody, http, watch).deploy(site, "https://site.example").success, "no service")
    }

    @Test
    fun without_a_token_or_files_nothing_is_sent() {
        val site = folder("index.html" to "hi")

        assertFalse(VercelDeploymentDriver("", base).deploy(site, "https://site.example").success)
        assertFalse(NetlifyDeploymentDriver("", "site-1", base).deploy(site, "https://site.example").success)
        assertFalse(NetlifyDeploymentDriver("t", "../other", base).deploy(site, "https://site.example").success)
        assertFalse(vercel().deploy(folder(".env" to "KEY=1"), "https://site.example").success)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun a_key_is_found_in_any_published_file_and_stops_it() {
        val key = "ghp_" + "a1B2".repeat(9)
        val edge = (1 shl 20) - 10
        val leaking = folder("a.txt" to "fine", "big.bin" to "\u0000" + "x".repeat(edge - 2) + " " + key + " tail")
        val recorded = mutableListOf<String>()

        val leak = CloudDeploySanitizer.leakIn(DeployableFiles.built(leaking)) { recorded += it }

        assertEquals("big.bin holds a GitHub token", leak)
        assertEquals(listOf(leak), recorded)
        assertNull(CloudDeploySanitizer.leakIn(DeployableFiles.built(folder("a.txt" to "fine", ".env" to key))) { recorded += it })
        assertEquals(1, recorded.size)
    }

    @Test
    fun nothing_is_uploaded_before_the_owner_approved_it() {
        var uploads = 0
        val adapter = object : CloudDeploymentAdapter {
            override fun deploy(targetDir: Path, domain: String): CloudDeploymentResult {
                uploads++
                return CloudDeploymentResult(true, domain, 200)
            }
        }
        val seam = AutonomousDeploymentSeam(BoundedAgencyGate(), LocalMemoryStore(Files.createTempDirectory("atropos-memory-").toFile()))

        val result = seam.deployCloud(adapter, folder("index.html" to "hi"), "https://site.example")

        assertFalse(result.success)
        assertEquals(0, uploads)
    }

    private val http = DeploymentHttp()
    private val watch = DeploymentWatch(http, pauseMillis = 1, attempts = 3)

    private fun vercel() = VercelDeploymentDriver("secret-token", base, http, watch, addressOf = { it })

    private fun netlify() = NetlifyDeploymentDriver("secret-token", "site-1", base, http, watch)

    private fun folder(vararg files: Pair<String, String>): Path {
        val root = Files.createTempDirectory("atropos-site-")
        for ((name, text) in files) {
            val file = root.resolve(name)
            Files.createDirectories(file.parent)
            Files.writeString(file, text)
        }
        return root
    }

    private fun sha1(bytes: ByteArray) = MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
}
