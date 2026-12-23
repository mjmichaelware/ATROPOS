/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.policy

/**
 * The environment variables that a program started by ATROPOS has no business seeing. Whatever runs
 * code that a model wrote, or a build of it, takes these away first.
 */
object SecretEnvironment {
    private val NAME = Regex(
        "KEY|TOKEN|SECRET|PASSWORD|PASSWD|PASSPHRASE|CREDENTIAL|DATABASE_URL|CONNECTION_STRING|(^|_)(PAT|AUTH)(_|$)",
        RegexOption.IGNORE_CASE
    )

    fun keys(names: Set<String> = System.getenv().keys): Set<String> = names.filter { NAME.containsMatchIn(it) }.toSet()
}
