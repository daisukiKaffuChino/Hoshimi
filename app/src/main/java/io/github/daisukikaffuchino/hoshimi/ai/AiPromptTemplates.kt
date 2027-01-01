package io.github.daisukikaffuchino.hoshimi.ai

import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiMessageEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class AiApiProtocol(
    val flagValue: Int,
    val defaultName: String,
    val defaultBaseUrl: String,
    val defaultModelId: String
) {
    OPENAI_COMPAT(
        flagValue = 0,
        defaultName = "OpenAI 兼容",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModelId = "gpt-6.3-astra"
    ),
    ANTHROPIC(
        flagValue = 1,
        defaultName = "Anthropic",
        defaultBaseUrl = "https://api.anthropic.com/v1",
        defaultModelId = "claude-sonnet-5-6"
    );

    companion object {
        fun fromFlags(flags: Int): AiApiProtocol =
            if (flags == ANTHROPIC.flagValue) ANTHROPIC else OPENAI_COMPAT
    }
}

data class AiTemplateContext(
    val title: String = "",
    val url: String = "",
    val content: String = "",
    val input: String = "",
    val date: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
)

/**
 * Pure prompt template variable expansion and system prompt composition.
 * Supports `{{title}}`, `{{url}}`, `{{content}}`, `{{date}}`, and `{{input}}`.
 */
object AiPromptTemplates {
    private val VARIABLE_REGEX = Regex("\\{\\{\\s*(title|url|content|date|input)\\s*\\}\\}", RegexOption.IGNORE_CASE)
    private val INPUT_VAR_REGEX = Regex("\\{\\{\\s*input\\s*\\}\\}", RegexOption.IGNORE_CASE)
    const val MAX_CONTENT_VAR_CHARS = 4_000
    const val MAX_PAGE_CONTEXT_CHARS = 6_000

    fun expand(template: String, context: AiTemplateContext): String {
        val hadInputPlaceholder = INPUT_VAR_REGEX.containsMatchIn(template)
        val replaced = VARIABLE_REGEX.replace(template) { match ->
            when (match.groupValues[1].lowercase(Locale.ROOT)) {
                "title" -> context.title.trim()
                "url" -> context.url.trim()
                "content" -> context.content.trim().take(MAX_CONTENT_VAR_CHARS)
                "date" -> context.date.trim()
                "input" -> context.input.trim()
                else -> match.value
            }
        }
        val extraInput = context.input.trim()
        return if (!hadInputPlaceholder && extraInput.isNotEmpty()) {
            if (replaced.isBlank()) extraInput else "$replaced\n$extraInput"
        } else {
            replaced
        }
    }

    fun buildSystemMessage(customSystemPrompt: String, pageContext: String?): String? {
        val custom = customSystemPrompt.trim()
        val page = pageContext?.trim()?.take(MAX_PAGE_CONTEXT_CHARS).orEmpty()
        return when {
            custom.isNotEmpty() && page.isNotEmpty() -> "$custom\n\n当前网页上下文：\n$page"
            custom.isNotEmpty() -> custom
            page.isNotEmpty() -> "你是星见浏览器内置的 AI 助手。以下是当前网页上下文，请据此回答：\n\n$page"
            else -> null
        }
    }
}

enum class AiExportFormat(
    val extension: String,
    val mimeType: String
) {
    MARKDOWN("md", "text/markdown"),
    PLAIN_TEXT("txt", "text/plain")
}

object AiConversationExporter {

    fun buildSuggestedFileName(
        threadTitle: String,
        format: AiExportFormat,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(nowMs))
        val safeTitle = threadTitle
            .trim()
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
            .trim('_', '.')
            .take(32)
            .ifBlank { "hoshimi_ai" }
        return "${safeTitle}_$stamp.${format.extension}"
    }

    fun format(
        threadTitle: String,
        messages: List<AiMessageEntity>,
        format: AiExportFormat,
        exportedAtMs: Long = System.currentTimeMillis()
    ): String {
        val title = threadTitle.trim().ifBlank { "AI 对话" }
        val exportedAt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(exportedAtMs))
        return when (format) {
            AiExportFormat.MARKDOWN -> buildString {
                append("# ").append(title).append("\n\n")
                append("> 导出时间：").append(exportedAt).append("\n\n")
                messages.forEach { msg ->
                    val roleHeading = if (msg.role == "user") "我" else "星见 AI"
                    append("## ").append(roleHeading).append("\n\n")
                    val reasoning = msg.reasoning?.trim().orEmpty()
                    if (reasoning.isNotEmpty()) {
                        append("<details>\n<summary>思考过程</summary>\n\n")
                        append(reasoning).append("\n\n</details>\n\n")
                    }
                    append(msg.content.trim()).append("\n\n")
                }
            }.trimEnd() + "\n"

            AiExportFormat.PLAIN_TEXT -> buildString {
                append(title).append('\n')
                append("导出时间：").append(exportedAt).append('\n')
                append("----------------------------------------\n\n")
                messages.forEach { msg ->
                    val roleLabel = if (msg.role == "user") "我" else "星见 AI"
                    append('[').append(roleLabel).append("]\n")
                    val reasoning = msg.reasoning?.trim().orEmpty()
                    if (reasoning.isNotEmpty()) {
                        append("思考过程：\n").append(reasoning).append("\n\n")
                    }
                    append(msg.content.trim()).append("\n\n")
                }
            }.trimEnd() + "\n"
        }
    }
}
