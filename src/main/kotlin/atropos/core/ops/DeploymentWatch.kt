/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.ops

import atropos.core.orchestration.CloudDeploymentResult

/** Waits for a started deployment to finish and then asks the published address itself. */
class DeploymentWatch(
    private val http: DeploymentHttp,
    private val pauseMillis: Long = 2_000,
    private val attempts: Int = 150
) {
    /**
     * [state] reads the service's own word for where the deployment stands. It is live only when the
     * service calls it [ready] and [url] then answers 200.
     */
    fun untilLive(url: String, ready: String, failed: Set<String>, state: () -> String): CloudDeploymentResult {
        var last = ""
        repeat(attempts) { attempt ->
            last = state()
            if (last in failed) return refused("the service ended the deployment as $last", url)
            if (last == ready) return health(url)
            if (attempt < attempts - 1) Thread.sleep(pauseMillis)
        }
        return refused("the deployment was still ${last.ifBlank { "unknown" }} after $attempts checks", url)
    }

    private fun health(url: String): CloudDeploymentResult {
        val status = http.get(url).status
        return CloudDeploymentResult(status == 200, url, status, if (status == 200) "live" else "$url answers $status")
    }

    companion object {
        fun refused(reason: String, url: String? = null, status: Int? = null) =
            CloudDeploymentResult(success = false, productionUrl = url, httpStatusCode = status, diagnostic = reason)
    }
}
