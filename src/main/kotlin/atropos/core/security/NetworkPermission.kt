/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.security

import atropos.core.AtroposConfig
import atropos.core.phase20.Phase20Authorization
import java.nio.file.Files
import java.nio.file.Path

/** A person at a terminal. A program that is started without one has nobody to ask. */
interface OwnerTerminal {
    /** What was typed, or null when it was broken off. */
    fun line(prompt: String): String?

    /** The same, without showing it. */
    fun hidden(prompt: String): CharArray?
}

/**
 * Whether the connected services may use the network: GitHub, Sentry, updates, builds on GitHub
 * and tool servers elsewhere. Off until the owner of this installation switches it on.
 *
 * The answer is kept with the owner's own settings and not in the project, so a project somebody
 * else wrote cannot bring it along. It is stored the way keys are, so a record that was damaged or
 * written by hand is no permission. A program running under the owner's own name could still press
 * the keys itself; an owner password, where one is set, is asked for and closes that way in.
 */
class NetworkPermission(configRoot: Path = AtroposConfig.configRoot()) {
    private val folder = configRoot.resolve("permissions")
    private val vault = TokenIsolationVault(folder)
    private val keyFolder = configRoot.resolve("secrets")
    private val keys = TokenIsolationVault(keyFolder)
    private val owner by lazy { Phase20Authorization(keys) }

    data class Change(val on: Boolean, val message: String)

    fun isOn(): Boolean = Files.isDirectory(folder) &&
        (vault.readSecretResult(NAME) as? VaultReadResult.Available)?.value == ON

    /** Makes this process follow what is stored. */
    fun enforce(): Boolean = isOn().also { SecretSinkMatrix.setPermitted(SecretSinkKind.EGRESS_URL, it) }

    fun switchOff(): Change {
        if (Files.isDirectory(folder)) vault.deleteSecret(NAME)
        return if (enforce()) Change(true, "The stored permission could not be removed: $folder")
        else Change(false, "Connected services are switched off.")
    }

    fun switchOn(terminal: OwnerTerminal?): Change {
        if (isOn()) return Change(enforce(), "Connected services are already switched on.")
        if (terminal == null) return refused("this has to be typed by you, in a terminal")
        refusalOf(terminal)?.let { return refused(it) }
        vault.writeSecret(NAME, ON)
        return if (enforce()) Change(true, "Connected services are switched on. Off again with: atropos network off")
        else refused("the permission could not be read back from $folder")
    }

    private fun refusalOf(terminal: OwnerTerminal): String? {
        if (!owner.isConfigured()) {
            // A password that is there but cannot be read is not the same as none.
            if (!hasNoPassword()) return "the owner password is there but cannot be read"
            val typed = terminal.line("$ASKS\nType yes to switch it on: ")
            return if (typed?.trim().equals("yes", ignoreCase = true)) null else "it was not confirmed"
        }
        val typed = terminal.hidden("$ASKS\nYour owner password: ") ?: return "it was not confirmed"
        return try {
            if (owner.verifyPassword(String(typed).trim())) null else "that is not the owner password"
        } finally {
            typed.fill('\u0000')
        }
    }

    private fun hasNoPassword(): Boolean = !Files.isDirectory(keyFolder) ||
        (keys.readSecretResult(OWNER_PASSWORD) as? VaultReadResult.Refused)?.reason == VaultReadRefusalReason.MISSING

    private fun refused(why: String) = Change(enforce(), "Connected services stay switched off: $why.")

    companion object {
        /** What the switch opens, for everyone who has to name it. */
        const val OPENS = "GitHub, Sentry, updates of ATROPOS, builds on GitHub and tool servers elsewhere"
        private const val ASKS = "ATROPOS wants to use the network, with your keys, for: $OPENS."
        private const val NAME = "CONNECTED_SERVICES"
        private const val ON = "on"

        /** What [Phase20Authorization] keeps the password under. */
        private const val OWNER_PASSWORD = "phase20-owner-auth"
    }
}
