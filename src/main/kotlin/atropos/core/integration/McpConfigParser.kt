/* SPDX-License-Identifier: AGPL-3.0-only */
package atropos.core.integration

import java.util.ArrayDeque

/**
 * Small bounded parser for the MCP config subset owned by [McpHostManager].
 * It tracks quoted strings and balanced arrays/objects so command arguments or
 * descriptions containing braces cannot truncate the servers[] catalog.
 */
internal object McpConfigParser {
    fun requireJsonObject(raw: String): String {
        val text = raw.trim()
        require(text.isNotEmpty() && text.first() == '{' && text.last() == '}') {
            "MCP tool arguments must be a JSON object"
        }
        val delimiters = ArrayDeque<Char>()
        var quoted = false
        var escaped = false
        text.forEachIndexed { index, ch ->
            if (quoted) {
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == '"' -> quoted = false
                }
                return@forEachIndexed
            }
            when (ch) {
                '"' -> quoted = true
                '{', '[' -> delimiters.addLast(ch)
                '}', ']' -> {
                    require(delimiters.isNotEmpty()) { "MCP tool arguments have unbalanced delimiters" }
                    val expected = if (ch == '}') '{' else '['
                    require(delimiters.removeLast() == expected) {
                        "MCP tool arguments have mismatched delimiters"
                    }
                    require(index == text.lastIndex || delimiters.isNotEmpty()) {
                        "MCP tool arguments contain trailing JSON content"
                    }
                }
            }
        }
        require(!quoted && !escaped && delimiters.isEmpty()) {
            "MCP tool arguments have an incomplete JSON envelope"
        }
        return text
    }

    fun parse(text: String): List<McpServerConfig> {
        val rootStart = skipWhitespace(text, 0)
        require(rootStart < text.length && text[rootStart] == '{') { "mcp.json root must be an object" }
        val rootEnd = matchingEnd(text, rootStart, '{', '}')
        require(text.substring(rootEnd + 1).isBlank()) { "mcp.json has trailing content" }
        require(!hasTopLevelTrailingComma(text.substring(rootStart, rootEnd + 1))) {
            "mcp.json root object cannot have a trailing comma"
        }
        val servers = namedServers(text).map { (name, objectText) ->
            require(!hasTopLevelTrailingComma(objectText)) {
                "mcp.json server object cannot have a trailing comma"
            }
            val url = stringMember(objectText, "url")
            val args = rawMember(objectText, "args")?.let(::stringValues).orEmpty()
            val environment = rawMember(objectText, "env")?.let(::stringMap).orEmpty()
            environment.keys.forEach { require(ENV_NAME.matches(it)) { "mcp.json env key is not a valid environment name: $it" } }
            val headers = rawMember(objectText, "headers")?.let(::stringMap).orEmpty()
            McpServerConfig(
                name = name,
                transport = (stringMember(objectText, "transport") ?: stringMember(objectText, "type"))
                    ?.trim()
                    ?.lowercase()
                    ?.takeIf { it.isNotEmpty() }
                    ?: if (url == null) "stdio" else "http",
                command = stringMember(objectText, "command"),
                args = args,
                enabled = booleanMember(objectText, "enabled") ?: false,
                community = booleanMember(objectText, "community") ?: true,
                url = url,
                environment = environment,
                headers = headers
            )
        }
        require(servers.map { it.name }.toSet().size == servers.size) {
            "mcp.json server names must be unique"
        }
        return servers
    }

    /**
     * Every server with its name. `servers` is a list whose entries name themselves; `mcpServers`,
     * the form other MCP programs share, is an object with one member per server.
     */
    private fun namedServers(text: String): List<Pair<String, String>> {
        val listed = rawMember(text, "servers")?.trim()
        if (listed != null) {
            require(listed.startsWith("[")) { "mcp.json servers must be an array" }
            return objectValues(extractBalanced(listed, 0, '[', ']')).map { objectText ->
                val name = stringMember(objectText, "name")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: error("mcp.json server name is required")
                name to objectText
            }
        }
        val named = rawMember(text, "mcpServers") ?: return emptyList()
        return members(named, "mcpServers").map { (name, objectText) ->
            require(name.isNotBlank() && objectText.startsWith("{")) { "mcp.json mcpServers members must be named objects" }
            name.trim() to objectText
        }
    }

    private fun objectValues(arrayText: String): List<String> {
        val values = mutableListOf<String>()
        var index = 1
        while (index < arrayText.length - 1) {
            index = skipWhitespace(arrayText, index)
            if (index >= arrayText.length - 1) break
            require(arrayText[index] != ',') { "mcp.json servers has an unexpected comma" }
            require(arrayText[index] == '{') { "mcp.json servers entries must be objects" }
            val end = matchingEnd(arrayText, index, '{', '}')
            values += arrayText.substring(index, end + 1)
            index = skipWhitespace(arrayText, end + 1)
            if (index < arrayText.length - 1) {
                require(arrayText[index] == ',') { "mcp.json server entries must be comma separated" }
                index++
                val next = skipWhitespace(arrayText, index)
                require(next < arrayText.length - 1) { "mcp.json servers cannot have a trailing comma" }
                index = next
            }
        }
        return values
    }

    private fun stringValues(arrayText: String): List<String> {
        require(arrayText.trimStart().startsWith("[")) { "mcp.json args must be an array" }
        val values = mutableListOf<String>()
        var index = 1
        while (index < arrayText.length - 1) {
            val before = index
            index = skipWhitespace(arrayText, index)
            if (index >= arrayText.length - 1) break
            require(arrayText[index] != ',') { "mcp.json args has an unexpected comma" }
            require(arrayText[index] == '"') { "mcp.json args must contain strings" }
            val end = stringEnd(arrayText, index)
            values += decode(arrayText.substring(index, end + 1))
            index = skipWhitespace(arrayText, end + 1)
            if (index < arrayText.length - 1) {
                require(arrayText[index] == ',') { "mcp.json args entries must be comma separated" }
                index++
                val next = skipWhitespace(arrayText, index)
                require(next < arrayText.length - 1) { "mcp.json args cannot have a trailing comma" }
                index = next
            }
            require(index > before) { "mcp.json args parser made no progress" }
        }
        return values
    }

    private fun stringMap(objectText: String): Map<String, String> {
        val members = members(objectText, "env").associate { (key, raw) ->
            require(raw.startsWith("\"")) { "mcp.json env values must be strings" }
            val value = decode(raw)
            require(value.length <= MAX_ENV_VALUE_CHARS) { "mcp.json env value exceeds $MAX_ENV_VALUE_CHARS characters" }
            key to value
        }
        require(members.size <= MAX_ENV_ENTRIES) { "mcp.json env has too many entries" }
        return members
    }

    /** The members of the object called [name], each value still as it is written. */
    private fun members(objectText: String, name: String): List<Pair<String, String>> {
        val raw = objectText.trim()
        require(raw.startsWith("{") && raw.endsWith("}")) { "mcp.json $name must be an object" }
        val members = mutableListOf<Pair<String, String>>()
        var index = skipWhitespace(raw, 1)
        while (index < raw.length - 1) {
            require(raw[index] == '"') { "mcp.json $name keys must be strings" }
            val keyEnd = stringEnd(raw, index)
            val key = decode(raw.substring(index, keyEnd + 1))
            require(members.none { it.first == key }) { "mcp.json $name keys must be unique: $key" }
            val colon = skipWhitespace(raw, keyEnd + 1)
            require(raw[colon] == ':') { "mcp.json $name member '$key' is missing ':'" }
            val start = skipWhitespace(raw, colon + 1)
            val value = rawValue(raw, start)
            members += key to value
            index = skipWhitespace(raw, start + value.length)
            if (index < raw.length - 1) {
                require(raw[index] == ',') { "mcp.json $name members must be comma separated" }
                index = skipWhitespace(raw, index + 1)
                require(index < raw.length - 1) { "mcp.json $name cannot have a trailing comma" }
            }
        }
        return members
    }

    private fun stringMember(text: String, name: String): String? =
        rawMember(text, name)?.let(::decode)

    private fun booleanMember(text: String, name: String): Boolean? {
        val raw = rawMember(text, name)?.trim() ?: return null
        require(raw == "true" || raw == "false") {
            "mcp.json '$name' must be boolean"
        }
        return raw == "true"
    }

    private fun rawMember(text: String, name: String): String? {
        var index = skipWhitespace(text, 0)
        require(index < text.length && text[index] == '{') { "mcp.json object expected" }
        var objectDepth = 0
        var arrayDepth = 0
        while (index < text.length) {
            when (text[index]) {
                '"' -> {
                    val end = stringEnd(text, index)
                    if (objectDepth == 1 && arrayDepth == 0) {
                        val key = decode(text.substring(index, end + 1))
                        val colon = skipWhitespace(text, end + 1)
                        require(colon < text.length && text[colon] == ':') {
                            "mcp.json object member '$key' is missing ':'"
                        }
                        val valueStart = skipWhitespace(text, colon + 1)
                        if (key == name) return rawValue(text, valueStart)
                    }
                    index = end + 1
                }
                '{' -> {
                    objectDepth++
                    index++
                }
                '}' -> {
                    objectDepth--
                    index++
                }
                '[' -> {
                    arrayDepth++
                    index++
                }
                ']' -> {
                    arrayDepth--
                    index++
                }
                else -> index++
            }
        }
        return null
    }

    private fun rawValue(text: String, start: Int): String {
        var index = start
        require(index < text.length) { "mcp.json field has no value" }
        return when (text[index]) {
            '"' -> text.substring(index, stringEnd(text, index) + 1)
            '[', '{' -> {
                val close = if (text[index] == '[') ']' else '}'
                text.substring(index, matchingEnd(text, index, text[index], close) + 1)
            }
            else -> {
                val start = index
                while (index < text.length && text[index] !in ",}") index++
                text.substring(start, index).trim()
            }
        }
    }

    private fun decode(raw: String): String {
        val value = raw.trim()
        require(value.length >= 2 && value.first() == '"' && value.last() == '"') {
            "mcp.json string field is not quoted"
        }
        val result = StringBuilder()
        var index = 1
        while (index < value.length - 1) {
            val current = value[index]
            if (current != '\\') {
                result.append(current)
                index++
                continue
            }
            require(index + 1 < value.length - 1) { "mcp.json string has an incomplete escape" }
            when (val escaped = value[index + 1]) {
                '"', '\\', '/' -> result.append(escaped)
                'b' -> result.append('\b')
                'f' -> result.append('\u000C')
                'n' -> result.append('\n')
                'r' -> result.append('\r')
                't' -> result.append('\t')
                else -> require(escaped == 'u' && index + 5 < value.length) {
                    "mcp.json string has an unsupported escape"
                }.also {
                    result.append(value.substring(index + 2, index + 6).toInt(16).toChar())
                    index += 4
                }
            }
            index += 2
        }
        return result.toString()
    }

    private fun extractBalanced(text: String, start: Int, open: Char, close: Char): String =
        text.substring(start, matchingEnd(text, start, open, close) + 1)

    private fun hasTopLevelTrailingComma(text: String): Boolean {
        var quoted = false
        var escaped = false
        var objectDepth = 0
        var arrayDepth = 0
        var lastTopLevel = '\u0000'
        text.forEach { current ->
            if (quoted) {
                if (escaped) escaped = false
                else if (current == '\\') escaped = true
                else if (current == '"') quoted = false
                return@forEach
            }
            when (current) {
                '"' -> quoted = true
                '{' -> objectDepth++
                '}' -> objectDepth--
                '[' -> arrayDepth++
                ']' -> arrayDepth--
                else -> if (objectDepth == 1 && arrayDepth == 0 && !current.isWhitespace()) lastTopLevel = current
            }
        }
        return lastTopLevel == ','
    }

    private fun matchingEnd(text: String, start: Int, open: Char, close: Char): Int {
        var depth = 0
        var index = start
        var quoted = false
        var escaped = false
        while (index < text.length) {
            val current = text[index]
            if (quoted) {
                if (escaped) escaped = false
                else if (current == '\\') escaped = true
                else if (current == '"') quoted = false
            } else when (current) {
                '"' -> quoted = true
                open -> depth++
                close -> if (--depth == 0) return index
            }
            index++
        }
        error("mcp.json has an unterminated $open...$close value")
    }

    private fun stringEnd(text: String, start: Int): Int {
        var index = start + 1
        var escaped = false
        while (index < text.length) {
            when {
                escaped -> escaped = false
                text[index] == '\\' -> escaped = true
                text[index] == '"' -> return index
            }
            index++
        }
        error("mcp.json has an unterminated string")
    }

    private fun skipWhitespace(text: String, start: Int): Int {
        var index = start
        while (index < text.length && text[index].isWhitespace()) index++
        return index
    }

    private val ENV_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
    private const val MAX_ENV_ENTRIES = 32
    private const val MAX_ENV_VALUE_CHARS = 8_192
}
