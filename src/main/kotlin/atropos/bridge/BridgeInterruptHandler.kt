/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge

import atropos.bridge.http.HttpRequest
import atropos.bridge.http.HttpResponse
import atropos.bridge.http.HttpRoute
import atropos.bridge.http.JsonWriter
import atropos.bridge.queue.ConversationWorkRunner
import atropos.core.queue.QueueFreezeState
import atropos.core.security.RedactionFilter

/** Stopping an entry at once and holding the queue, for a client surface (`ADD-W-003`). */
internal class BridgeInterruptHandler(
    private val runner: ConversationWorkRunner,
    private val redactionFilter: RedactionFilter = RedactionFilter()
) {
    fun stopNow(request: HttpRequest): HttpResponse {
        val id = request.value("id") ?: return HttpResponse.badRequest(
            "Stopping needs an 'id'.", "POST /v1/queue/hard-interrupt with {\"id\": \"<queue-id>\"}"
        )
        val before = runner.find(id) ?: return HttpResponse.refusal(
            404, "queue-entry-unknown", "No queue entry matches '$id'.", "List the queue with GET /v1/queue to see current identifiers."
        )
        val stopped = !before.terminal && runner.stopNow(before.id, actor(request))
        val after = runner.find(before.id) ?: before
        if (!stopped && !after.terminal) return HttpResponse.refusal(
            409, "queue-entry-not-stopped", "'${before.id}' is ${after.state} and could not be stopped.", "Read the entry again with GET /v1/queue?id=${before.id}."
        )
        return HttpResponse.json(
            JsonWriter.obj(
                "ok" to JsonWriter.bool(true),
                "id" to JsonWriter.str(after.id),
                "state" to JsonWriter.str(after.state),
                "terminal" to JsonWriter.bool(after.terminal),
                "changed" to JsonWriter.bool(stopped)
            )
        )
    }

    fun freezeState(): HttpResponse = runner.freeze()?.let { answer(it) } ?: unsupported()

    fun hold(request: HttpRequest): HttpResponse =
        change(true, request.value("reason") ?: "held by ${actor(request)}", actor(request))

    fun release(request: HttpRequest): HttpResponse = change(false, null, actor(request))

    private fun change(frozen: Boolean, reason: String?, actor: String): HttpResponse {
        val before = runner.freeze() ?: return unsupported()
        val after = runner.setFreeze(frozen, reason, actor) ?: return unsupported()
        return answer(after, changed = before.isFrozen != after.isFrozen)
    }

    private fun answer(state: QueueFreezeState, changed: Boolean = false): HttpResponse = HttpResponse.json(
        JsonWriter.obj(
            "ok" to JsonWriter.bool(true),
            "frozen" to JsonWriter.bool(state.isFrozen),
            "changed" to JsonWriter.bool(changed),
            "reason" to JsonWriter.nullable(state.frozenReason?.let(redactionFilter::redact))
        )
    )

    private fun actor(request: HttpRequest): String = request.value("decidedBy") ?: "a client surface"

    private fun unsupported() = HttpResponse.refusal(
        503, "queue-cannot-freeze", "This engine build has no durable queue to hold.", "Start the engine from a checkout; it brings its queue with it."
    )

    companion object {
        fun routes(withHandler: ((BridgeInterruptHandler) -> HttpResponse) -> HttpResponse): List<HttpRoute> = listOf(
            HttpRoute("POST", "/v1/queue/hard-interrupt", "stop a queue entry at once and end what it started") { request ->
                withHandler { it.stopNow(request) }
            },
            HttpRoute("GET", "/v1/queue/freeze", "whether the queue is held, and why") { withHandler { it.freezeState() } },
            HttpRoute("POST", "/v1/queue/freeze", "hold the queue; lasts across restarts") { request -> withHandler { it.hold(request) } },
            HttpRoute("POST", "/v1/queue/resume", "let a held queue go on") { request -> withHandler { it.release(request) } }
        )
    }
}

/** A value a client sent with its address or in the body of its request. */
internal fun HttpRequest.value(name: String): String? =
    (query[name] ?: bodyJsonOrNull()?.optString(name))?.trim()?.takeIf { it.isNotEmpty() }
