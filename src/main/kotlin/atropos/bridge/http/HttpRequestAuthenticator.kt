/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge.http

/** Asks for the bridge password. Without one configured, only programs and pages on this device get in. */
class HttpRequestAuthenticator(password: String?) {
    private val configuredPassword = password?.trim()?.takeIf { it.isNotEmpty() }

    fun authorize(request: HttpRequest): HttpResponse? {
        val expected = configuredPassword ?: return refuseForeign(request)
        if (request.header("authorization") == "Bearer $expected") return null
        return HttpResponse.refusal(
            status = 401,
            reason = "bridge-authentication-required",
            detail = "The local bridge requires a bearer password.",
            remedy = "Send Authorization: Bearer <configured bridge password>."
        )
    }

    private fun refuseForeign(request: HttpRequest): HttpResponse? {
        if (LocalCaller.originIsLocal(request.header("origin")) && LocalCaller.hostIsLocal(request.header("host"))) return null
        return HttpResponse.refusal(
            status = 403,
            reason = "bridge-foreign-caller",
            detail = "The local bridge answers programs and pages on this device only.",
            remedy = "Open the page from localhost, or set ATROPOS_BRIDGE_PASSWORD and send it as a bearer password."
        )
    }
}
