/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.cli.input

/** Which commands end in the person's own words. What follows them is one text, not a list of arguments. */
object OwnWords {
    /** `*` stands for any one word. */
    private val COMMANDS = listOf(
        "/factory run", "/factory plan", "/app run", "/app plan", "/app factory run", "/app factory plan",
        "/self-host run", "/self run", "/agent self-host run", "/goal", "/ps",
        "/artifact plan", "/artifact build", "/project new *", "/project objective *", "/mcp call * *"
    ).map { it.split(' ') }
    private val LONGEST = COMMANDS.maxOf { it.size }

    /** @param words the words of a line so far. */
    fun follow(words: List<String>): Boolean {
        if (words.size > LONGEST) return false
        val typed = CommandWords.command(words)
        return COMMANDS.any { command ->
            command.size == typed.size && command.zip(typed).all { (wanted, word) -> wanted == "*" || wanted == word.lowercase() }
        }
    }
}
