package io.github.daisukikaffuchino.hoshimi.ai

data class AiStreamDelta(
    val content: String = "",
    val reasoning: String = "",
    val isDone: Boolean = false
)

/**
 * Pure-Kotlin OpenAI-compatible Server-Sent Events (SSE) line parser.
 * Extracts both `delta.content` and `delta.reasoning_content` / `delta.reasoning`
 * without relying on Android `org.json` runtime stubs.
 */
object AiSseParser {

    fun parseLine(rawLine: String): AiStreamDelta? {
        val trimmed = rawLine.trim()
        if (!trimmed.startsWith("data:")) return null
        val payload = trimmed.removePrefix("data:").trim()
        if (payload.isEmpty()) return null
        if (payload == "[DONE]") return AiStreamDelta(isDone = true)

        val deltaObj = extractObjectSection(payload, "delta") ?: payload
        val content = extractJsonStringField(deltaObj, "content").orEmpty()
        val reasoning = extractJsonStringField(deltaObj, "reasoning_content")
            ?: extractJsonStringField(deltaObj, "reasoning")
            ?: ""

        if (content.isEmpty() && reasoning.isEmpty()) return null
        return AiStreamDelta(content = content, reasoning = reasoning, isDone = false)
    }

    private fun extractObjectSection(json: String, fieldName: String): String? {
        val needle = "\"$fieldName\""
        val keyIdx = json.indexOf(needle)
        if (keyIdx < 0) return null
        val colonIdx = json.indexOf(':', keyIdx + needle.length)
        if (colonIdx < 0) return null
        var i = colonIdx + 1
        while (i < json.length && json[i].isWhitespace()) i++
        if (i >= json.length || json[i] != '{') return null

        val start = i
        var depth = 0
        var inString = false
        var escaped = false
        while (i < json.length) {
            val ch = json[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return json.substring(start, i + 1)
                    }
                }
            }
            i++
        }
        return null
    }

    private fun extractJsonStringField(json: String, fieldName: String): String? {
        val needle = "\"$fieldName\""
        var searchFrom = 0
        while (searchFrom < json.length) {
            val keyIdx = json.indexOf(needle, searchFrom)
            if (keyIdx < 0) return null
            var i = keyIdx + needle.length
            while (i < json.length && json[i].isWhitespace()) i++
            if (i >= json.length || json[i] != ':') {
                searchFrom = keyIdx + needle.length
                continue
            }
            i++
            while (i < json.length && json[i].isWhitespace()) i++
            if (i >= json.length) return null
            if (json.startsWith("null", i)) return null
            if (json[i] != '"') {
                searchFrom = i
                continue
            }
            // Read JSON string
            i++
            val sb = StringBuilder()
            while (i < json.length) {
                val ch = json[i++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (i >= json.length) return null
                        when (val esc = json[i++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 > json.length) return null
                                val code = json.substring(i, i + 4).toIntOrNull(16) ?: return null
                                sb.append(code.toChar())
                                i += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            return null
        }
        return null
    }
}
