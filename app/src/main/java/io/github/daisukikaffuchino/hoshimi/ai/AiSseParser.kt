package io.github.daisukikaffuchino.hoshimi.ai

import org.json.JSONObject

data class AiStreamDelta(
    val content: String = "",
    val reasoning: String = "",
    val isDone: Boolean = false
)

/**
 * Server-Sent Events (SSE) line parser supporting both:
 * - OpenAI Chat Completions (`choices[0].delta.content`, `reasoning_content`, `reasoning`, `[DONE]`)
 * - Anthropic Messages (`content_block_delta` with `text_delta` / `thinking_delta`, `message_stop`)
 */
object AiSseParser {

    fun parseLine(rawLine: String): AiStreamDelta? {
        val trimmed = rawLine.trim()
        if (!trimmed.startsWith("data:")) return null
        val payload = trimmed.removePrefix("data:").trim()
        if (payload.isEmpty()) return null
        if (payload == "[DONE]") return AiStreamDelta(isDone = true)

        val root = runCatching { JSONObject(payload) }.getOrNull() ?: return null

        // Anthropic Messages SSE events
        when (root.optNonNullString("type")) {
            "message_stop" -> return AiStreamDelta(isDone = true)
            "content_block_delta" -> {
                val delta = root.optJSONObject("delta") ?: return null
                return when (delta.optNonNullString("type")) {
                    "text_delta" -> delta.optNonNullString("text")
                        .takeIf { it.isNotEmpty() }
                        ?.let { AiStreamDelta(content = it) }
                    "thinking_delta" -> delta.optNonNullString("thinking")
                        .takeIf { it.isNotEmpty() }
                        ?.let { AiStreamDelta(reasoning = it) }
                    else -> null
                }
            }
        }

        // OpenAI-compatible Chat Completions SSE events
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
