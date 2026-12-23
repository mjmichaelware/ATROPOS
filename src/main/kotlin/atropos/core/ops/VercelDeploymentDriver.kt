/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.ops

import atropos.core.orchestration.CloudDeploymentAdapter
import atropos.core.orchestration.CloudDeploymentResult
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * SD7-T4-011 / SD7-R-067: publishes a folder through Vercel's REST API.
 *
 * Each file is uploaded under its SHA-1, a production deployment is made from those, and the result
 * is a success only once Vercel calls it ready and its address answers 200.
 */
class VercelDeploymentDriver(
    private val apiToken: String = System.getenv("VERCEL_TOKEN").orEmpty(),
    private val apiBase: String = "https://api.vercel.com",
    private val http: DeploymentHttp = DeploymentHttp(),
    private val watch: DeploymentWatch = DeploymentWatch(http),
    private val addressOf: (host: String) -> String = { "https://$it" }
) : CloudDeploymentAdapter {
    companion object {
        const val FILES_ENDPOINT = "https://api.vercel.com/v2/files"
        const val HEADER_VERCEL_DIGEST = "x-vercel-digest"
    }

    /** SD7-R-067: what uploading [fileBytes] sends, for checking the contract. The token is left out. */
    fun uploadFileContract(fileBytes: ByteArray): Map<String, String> = mapOf(
        "endpoint" to FILES_ENDPOINT,
        "method" to "POST",
        HEADER_VERCEL_DIGEST to sha1(fileBytes)
    )

    /** Vercel builds the project itself, so it gets the sources. */
    override fun filesToPublish(targetDir: Path): Map<String, Path> = DeployableFiles.source(targetDir)

    override fun deploy(targetDir: Path, domain: String): CloudDeploymentResult {
        if (apiToken.isBlank()) return DeploymentWatch.refused("VERCEL_TOKEN is not set")
        val project = projectName(domain) ?: return DeploymentWatch.refused("'$domain' gives no Vercel project name")
        return try {
            val files = filesToPublish(targetDir)
            if (files.isEmpty()) DeploymentWatch.refused("$targetDir holds nothing to publish") else publish(project, files)
        } catch (failure: Exception) {
            DeploymentWatch.refused("the Vercel deployment stopped: ${failure.message ?: failure.javaClass.simpleName}")
        }
    }

    private fun publish(project: String, files: Map<String, Path>): CloudDeploymentResult {
        val listed = JSONArray()
        for ((name, file) in files) {
            val bytes = Files.readAllBytes(file)
            val digest = sha1(bytes)
            val upload = http.post(
                "$apiBase/v2/files", apiToken, "application/octet-stream", bytes, mapOf(HEADER_VERCEL_DIGEST to digest)
            )
            if (!upload.ok) return DeploymentWatch.refused("Vercel refused $name (${upload.status})", status = upload.status)
            listed.put(JSONObject().put("file", name).put("sha", digest).put("size", bytes.size))
        }
        val wanted = JSONObject().put("name", project).put("target", "production").put("files", listed)
        val created = http.post(
            "$apiBase/v13/deployments?skipAutoDetectionConfirmation=1",
            apiToken, "application/json", wanted.toString().toByteArray()
        )
        val id = created.json().optString("id")
        val host = created.json().optString("url")
        if (!created.ok || id.isBlank() || host.isBlank()) {
            return DeploymentWatch.refused("Vercel made no deployment (${created.status})", status = created.status)
        }
        return watch.untilLive(addressOf(host), ready = "READY", failed = setOf("ERROR", "CANCELED")) {
            http.get("$apiBase/v13/deployments/$id", apiToken).json().optString("readyState")
        }
    }

    private fun projectName(domain: String): String? =
        domain.substringAfter("://").substringBefore("/").removeSuffix(".vercel.app").lowercase()
            .replace(Regex("[^a-z0-9]+"), "-").trim('-').take(100).ifBlank { null }

    private fun sha1(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
}
