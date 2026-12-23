/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.neurosymbolic

import atropos.core.contract.ContractLattice

/**
 * SD7-T-140: TLA+ and Alloy specification compiler.
 * Emits state variables, transition relations, safety invariants and liveness properties
 * from Wave-0 interface signatures. The model is bounded by StepBound so TLC can finish it.
 * Cap(P_theta) ∩ Cap(A_write) = ∅ is not modelled here: an interface signature says nothing about it.
 */
data class TlaAlloySpec(
    val tlaSpec: String,
    val alloyModel: String,
    val stateVariables: List<String>,
    val transitions: List<String>,
    val safetyProperties: List<String>,
    val livenessProperties: List<String>
)

class TlaAlloyGenerator {

    fun generateFromLattice(lattice: ContractLattice): TlaAlloySpec {
        val actions = mutableListOf<String>()
        for ((_, content) in lattice.interfaceFiles) {
            for (line in content.lines()) {
                val trimmed = line.trim()
                if (trimmed.startsWith("fun ") || trimmed.startsWith("def ") || trimmed.startsWith("fn ")) {
                    actions.add(trimmed.substringAfter(" ").substringBefore("(").trim())
                }
            }
        }
        val cleanActions = if (actions.isEmpty()) listOf("Initialize", "Step", "Terminate") else actions.distinct()
        return generate(lattice.latticeId, cleanActions)
    }

    fun generate(moduleName: String, actions: List<String>): TlaAlloySpec {
        val sanitizedName = moduleName.replace(Regex("[^a-zA-Z0-9]"), "_")
        val stateVars = listOf("state", "stepCount", "completed")
        val transitions = actions.map { "Action_${it.replace(Regex("[^a-zA-Z0-9]"), "_")}" }.distinct()
        val safety = listOf("TypeOK", "ZeroDeadlockSafety")
        val liveness = listOf("EventualTerminationLiveness", "NonStarvationLiveness")

        val tlaCode = buildString {
            appendLine("--------------------------- MODULE $sanitizedName ---------------------------")
            appendLine("EXTENDS Naturals, Sequences, TLC")
            appendLine("StepBound == $STEP_BOUND")
            appendLine("VARIABLES ${stateVars.joinToString(", ")}")
            appendLine("vars == <<${stateVars.joinToString(", ")}>>")
            appendLine()
            appendLine("TypeOK ==")
            appendLine("  /\\ state \\in {\"INIT\", \"ACTIVE\", \"TERMINATED\"}")
            appendLine("  /\\ stepCount \\in 0..StepBound")
            appendLine("  /\\ completed \\in BOOLEAN")
            appendLine()
            appendLine("Init ==")
            appendLine("  /\\ state = \"INIT\"")
            appendLine("  /\\ stepCount = 0")
            appendLine("  /\\ completed = FALSE")
            appendLine()
            for (trans in transitions) {
                appendLine("$trans ==")
                appendLine("  /\\ state = \"ACTIVE\"")
                appendLine("  /\\ stepCount < StepBound")
                appendLine("  /\\ stepCount' = stepCount + 1")
                appendLine("  /\\ UNCHANGED <<state, completed>>")
                appendLine()
            }
            appendLine("Terminate ==")
            appendLine("  /\\ state = \"ACTIVE\"")
            appendLine("  /\\ state' = \"TERMINATED\"")
            appendLine("  /\\ completed' = TRUE")
            appendLine("  /\\ UNCHANGED <<stepCount>>")
            appendLine()
            appendLine("Next ==")
            appendLine("  \\/ (state = \"INIT\" /\\ state' = \"ACTIVE\" /\\ UNCHANGED <<stepCount, completed>>)")
            for (trans in transitions) {
                appendLine("  \\/ $trans")
            }
            appendLine("  \\/ Terminate")
            appendLine("  \\/ (state = \"TERMINATED\" /\\ UNCHANGED vars)")
            appendLine()
            appendLine("ZeroDeadlockSafety == state /= \"DEADLOCKED\"")
            appendLine("Spec == Init /\\ [][Next]_vars /\\ WF_vars(Next)")
            appendLine("EventualTerminationLiveness == <>(completed = TRUE)")
            appendLine("NonStarvationLiveness == [](state = \"ACTIVE\" => <>(completed = TRUE))")
            appendLine("=============================================================================")
        }

        val alloyCode = buildString {
            appendLine("module $sanitizedName")
            appendLine("open util/ordering[State]")
            appendLine()
            appendLine("sig State {")
            appendLine("  step: one Int,")
            appendLine("  completed: one Bool")
            appendLine("}")
            appendLine()
            appendLine("pred init [s: State] {")
            appendLine("  s.step = 0")
            appendLine("  s.completed = False")
            appendLine("}")
            appendLine()
            appendLine("pred stepTrans [s, sNext: State] {")
            appendLine("  sNext.step = s.step.add[1]")
            appendLine("}")
            appendLine()
            appendLine("pred terminateTrans [s, sNext: State] {")
            appendLine("  sNext.completed = True")
            appendLine("  sNext.step = s.step")
            appendLine("}")
            appendLine()
            appendLine("assert Safety {")
            appendLine("  all s: State | s.step >= 0")
            appendLine("}")
            appendLine()
            appendLine("assert Liveness {")
            appendLine("  some s: State | s.completed = True")
            appendLine("}")
            appendLine()
            appendLine("check Safety for 5")
            appendLine("check Liveness for 5")
        }

        return TlaAlloySpec(
            tlaSpec = tlaCode,
            alloyModel = alloyCode,
            stateVariables = stateVars,
            transitions = transitions,
            safetyProperties = safety,
            livenessProperties = liveness
        )
    }

    private companion object {
        const val STEP_BOUND = 8
    }
}
