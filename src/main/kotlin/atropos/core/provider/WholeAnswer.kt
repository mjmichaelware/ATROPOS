/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.provider

import atropos.core.thinking.Thinking

/**
 * Asks one provider until its answer is whole. An answer that ran out of room is asked for again
 * with more of it. Without more to give it is a failure, because half a file is not a file.
 */
internal class WholeAnswer(
    private val send: (NativeProviderRequest) -> UniversalExecutionResult = { UniversalRequestAdapter.execute(it) }
) {
    fun ask(provider: String, compose: (room: Int) -> NativeProviderRequest): UniversalExecutionResult {
        var room = ProviderTokenBudgeter.budgetFor(provider)
        while (true) {
            val result = send(compose(room))
            if (result !is UniversalExecutionResult.Success || !result.cutOff) return result
            val more = ProviderTokenBudgeter.moreThan(room, provider) ?: return UniversalExecutionResult.Failure(
                providerId = provider,
                statusCode = result.statusCode,
                message = "$provider reached the token limit of $room before its answer was finished",
                headers = result.headers
            )
            Thinking.step("provider", "$provider needed more than $room tokens for its answer; asking again with $more")
            room = more
        }
    }
}
