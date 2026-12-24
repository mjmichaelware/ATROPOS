/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.specgraph

import atropos.core.dag.RequirementType
import atropos.core.planning.AtomDimension

/**
 * The reader's kinds in the engine's two older vocabularies. A model sorted the atom by its meaning;
 * this only translates the name of the drawer. An atom nobody sorted is ordinary work.
 */
object ReadingKinds {
    private val DRAWERS: Map<String, Pair<AtomDimension, RequirementType>> = mapOf(
        "FUNCTIONAL_BEHAVIOR" to (AtomDimension.FUNCTIONAL_CONTRACT to RequirementType.FEATURE),
        "UI_UX" to (AtomDimension.ACCESSIBILITY_UX to RequirementType.INTERFACE),
        "ACCESSIBILITY" to (AtomDimension.ACCESSIBILITY_UX to RequirementType.INTERFACE),
        "DATA" to (AtomDimension.DATA_LIFECYCLE to RequirementType.STORE),
        "API" to (AtomDimension.INTERFACE to RequirementType.ENDPOINT),
        "INTEGRATION" to (AtomDimension.INTEGRATION_CALL_SITES to RequirementType.ADAPTER),
        "SECURITY" to (AtomDimension.SECURITY_SECRETS to RequirementType.SECURITY_RULE),
        "PRIVACY" to (AtomDimension.SECURITY_SECRETS to RequirementType.SECURITY_RULE),
        "PERFORMANCE" to (AtomDimension.PERFORMANCE_RESOURCES to RequirementType.CONSTRAINT),
        "RELIABILITY" to (AtomDimension.ERROR_MODEL to RequirementType.FALLBACK),
        "RECOVERY" to (AtomDimension.RESTART_RECOVERY to RequirementType.RECOVERY),
        "OBSERVABILITY" to (AtomDimension.OBSERVABILITY_PROVENANCE to RequirementType.EVENT),
        "PLATFORM" to (AtomDimension.PLATFORM_ENVIRONMENT to RequirementType.PLATFORM_REQUIREMENT),
        "DEPLOYMENT" to (AtomDimension.PLATFORM_ENVIRONMENT to RequirementType.DEPLOYMENT_TARGET),
        "GOVERNANCE" to (AtomDimension.TERRITORY_CAPABILITIES to RequirementType.PERMISSION_RULE),
        "ARCHITECTURE" to (AtomDimension.DEPENDENCY_CONTRACT to RequirementType.COMPONENT),
        "TESTABILITY" to (AtomDimension.TESTS_ACCEPTANCE to RequirementType.TEST),
        "DOCUMENTATION" to (AtomDimension.IMPLEMENTATION to RequirementType.DOCUMENTATION),
        "COMPLIANCE" to (AtomDimension.FUNCTIONAL_CONTRACT to RequirementType.INVARIANT),
        "SAFETY" to (AtomDimension.FUNCTIONAL_CONTRACT to RequirementType.INVARIANT)
    )

    fun dimension(kinds: List<String>): AtomDimension = drawer(kinds)?.first ?: AtomDimension.FUNCTIONAL_CONTRACT

    fun type(kinds: List<String>): RequirementType = drawer(kinds)?.second ?: RequirementType.FEATURE

    private fun drawer(kinds: List<String>) = kinds.firstNotNullOfOrNull(DRAWERS::get)
}
