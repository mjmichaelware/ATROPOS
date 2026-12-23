/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.bridge.projection

import atropos.bridge.http.JsonWriter
import atropos.core.auth.CascadeResolution
import atropos.core.phase20.ImprovementProposal
import atropos.core.phase20.ObservationPeriod
import atropos.core.phase20.ProposalState
import atropos.core.security.RedactionFilter

/** Quarantined proposals, and the precedence between the authority documents (`F-WEB-018`). */
class GovernanceRecordProjection(private val redactionFilter: RedactionFilter = RedactionFilter()) {

    fun quarantine(proposals: List<ImprovementProposal>, periods: List<ObservationPeriod>): String {
        val held = proposals.filter { it.state == ProposalState.QUARANTINED }
        return JsonWriter.obj(
            "ok" to JsonWriter.bool(true),
            "count" to JsonWriter.num(held.size),
            "observationCount" to JsonWriter.num(periods.size),
            "items" to JsonWriter.arr(held.map {
                JsonWriter.obj(
                    "id" to JsonWriter.str(it.id),
                    "title" to JsonWriter.str(redactionFilter.redact(it.metric.name)),
                    "summary" to JsonWriter.str(redactionFilter.redact(it.summary)),
                    "state" to JsonWriter.str(it.state.name),
                    "createdAt" to JsonWriter.str(it.createdAt.toString())
                )
            }),
            "observation" to JsonWriter.arr(periods.map {
                JsonWriter.obj(
                    "subsystem" to JsonWriter.str(it.subsystem),
                    "startedAt" to JsonWriter.str(it.startedAt.toString()),
                    "durationSeconds" to JsonWriter.num(it.durationSeconds)
                )
            })
        )
    }

    fun cascade(resolutions: List<CascadeResolution>): String = JsonWriter.obj(
        "ok" to JsonWriter.bool(true),
        "keys" to JsonWriter.arr(resolutions.map {
            when (it) {
                is CascadeResolution.Resolved -> key(it.key, it.value, it.source, it.final, "resolved")
                is CascadeResolution.Violation -> key(it.key, it.reason, it.heldBy, true, "violation")
                is CascadeResolution.Undefined -> key(it.key, "", "", false, "undefined")
            }
        })
    )

    private fun key(name: String, value: String, heldBy: String, final: Boolean, state: String): String = JsonWriter.obj(
        "key" to JsonWriter.str(redactionFilter.redact(name)),
        "value" to JsonWriter.str(redactionFilter.redact(value)),
        "heldBy" to JsonWriter.str(redactionFilter.redact(heldBy)),
        "final" to JsonWriter.bool(final),
        "state" to JsonWriter.str(state)
    )
}
