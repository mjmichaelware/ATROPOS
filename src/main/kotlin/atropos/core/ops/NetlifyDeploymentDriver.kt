/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.ops

import atropos.core.orchestration.CloudDeploymentAdapter
import atropos.core.orchestration.CloudDeploymentResult
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * SD7-T4-012 / SD7-T-020: publishes a folder to an existing Netlify site as one ZIP file.
 *
 * It is a success only once Netlify calls the deploy ready and the site's address answers 200.
 */
class NetlifyDeploymentDriver(
    private val apiToken: String = System.getenv("NETLIFY_TOKEN").orEmpty(),
    private val siteId: String = System.getenv("NETLIFY_SITE_ID").orEmpty(),
    private val apiBase: String = "https://api.netlify.com",
    private val http: DeploymentHttp = DeploymentHttp(),
    private val watch: DeploymentWatch = DeploymentWatch(http)
) : CloudDeploymentAdapter {
    companion object {
        const val DEPLOYS_ENDPOINT_TEMPLATE = "https://api.netlify.com/api/v1/sites/%s/deploys"
        const val SUCCESS_STATE = "ready"
    }

    fun deployEndpoint(site: String = siteId): String = String.format(DEPLOYS_ENDPOINT_TEMPLATE, site)

    override fun deploy(targetDir: Path, domain: String): CloudDeploymentResult {
        if (apiToken.isBlank()) return DeploymentWatch.refused("NETLIFY_TOKEN is not set")
        if (!SITE.matches(siteId)) return DeploymentWatch.refused("NETLIFY_SITE_ID is not set to a site")
        val files = DeployableFiles.of(targetDir)
        if (files.isEmpty()) return DeploymentWatch.refused("$targetDir holds nothing to publish")
        return try {
            val created = http.post("$apiBase/api/v1/sites/$siteId/deploys", apiToken, "application/zip", zip(files))
            val id = created.json().optString("id")
            val url = created.json().optString("ssl_url").ifBlank { created.json().optString("url") }
            if (!created.ok || id.isBlank() || url.isBlank()) {
                return DeploymentWatch.refused("Netlify made no deploy (${created.status})", status = created.status)
            }
            watch.untilLive(url, ready = SUCCESS_STATE, failed = setOf("error")) {
                http.get("$apiBase/api/v1/deploys/$id", apiToken).json().optString("state")
            }
        } catch (failure: Exception) {
            DeploymentWatch.refused("Netlify could not be reached: ${failure.message ?: failure.javaClass.simpleName}")
        }
    }

    private fun zip(files: Map<String, Path>): ByteArray {
        val packed = ByteArrayOutputStream()
        ZipOutputStream(packed).use { archive ->
            for ((name, file) in files) {
                archive.putNextEntry(ZipEntry(name).apply { time = 0 })
                Files.copy(file, archive)
                archive.closeEntry()
            }
        }
        return packed.toByteArray()
    }
}

private val SITE = Regex("[A-Za-z0-9][A-Za-z0-9.-]*")
