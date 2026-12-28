package io.github.daisukikaffuchino.hoshimi.ai

import org.json.JSONObject

data class AiStreamDelta(
    val content: String = "",
    val reasoning: String = "",
    val isDone: Boolean = false
)

/**
 * OpenAI-compatible Server-Sent Events (SSE) line parser backed by `org.json.JSONObject`.
 * Extracts both `delta.content` and `delta.reasoning_content` / `delta.reasoning` safely.
 */
object AiSseParser {

    fun parseLine(rawLine: String): AiStreamDelta? {
        val trimmed = rawLine.trim()
        if (!trimmed.startsWith("data:")) return null
        val payload = trimmed.removePrefix("data:").trim()
        if (payload.isEmpty()) return null
        if (payload == "[DONE]") return AiStreamDelta(isDone = true)

        val root = runCatching { JSONObject(payload) }.getOrNull() ?: return null
        val deltaObj = root.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("delta")
            ?: root.optJSONObject("delta")
            ?: root

        val content = deltaObj.optNonNullString("content")
        val reasoning = deltaObj.optNonNullString("reasoning_content")
            .ifEmpty { deltaObj.optNonNullString("reasoning") }

        if (content.isEmpty() && reasoning.isEmpty()) return null
        return AiStreamDelta(content = content, reasoning = reasoning, isDone = false)
    }

    private fun JSONObject.optNonNullString(key: String): String =
        if (isNull(key)) "" else optString(key, "")
}
