package io.github.daisukikaffuchino.hoshimi.ai

import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiMessageEntity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiPromptTemplatesTest {

    @Test
    fun protocolsCoverOnlyOpenAiCompatAndAnthropicWithLatestModels() {
        assertEquals(listOf(AiApiProtocol.OPENAI_COMPAT, AiApiProtocol.ANTHROPIC), AiApiProtocol.entries)
        assertEquals("gpt-6.3-astra", AiApiProtocol.OPENAI_COMPAT.defaultModelId)
        assertEquals("claude-sonnet-5-6", AiApiProtocol.ANTHROPIC.defaultModelId)
        assertEquals(AiApiProtocol.OPENAI_COMPAT, AiApiProtocol.fromFlags(0))
        assertEquals(AiApiProtocol.ANTHROPIC, AiApiProtocol.fromFlags(1))

        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiRepository.normalizeEndpoint("https://api.openai.com/v1", AiApiProtocol.OPENAI_COMPAT)
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            AiRepository.normalizeEndpoint("https://generativelanguage.googleapis.com/v1beta/openai", AiApiProtocol.OPENAI_COMPAT)
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            AiRepository.normalizeEndpoint("https://api.anthropic.com/v1", AiApiProtocol.ANTHROPIC)
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            AiRepository.normalizeEndpoint("https://api.anthropic.com", AiApiProtocol.ANTHROPIC)
        )
        assertEquals(
            "https://api.anthropic.com/v1",
            AiRepository.stripEndpointSuffix("https://api.anthropic.com/v1/messages", AiApiProtocol.ANTHROPIC)
        )
    }

    @Test
    fun anthropicPayloadAndSseParserHandleThinkingTextAndStopEvents() {
        val messages = listOf(
            AiMessageEntity(id = "1", threadId = "t", role = "user", content = "Hello", updatedAt = 1L),
            AiMessageEntity(id = "2", threadId = "t", role = "assistant", content = "Hi!", updatedAt = 2L),
            AiMessageEntity(id = "3", threadId = "t", role = "user", content = "Explain", updatedAt = 3L)
        )
        val payload = JSONObject(
            AiRepository.buildRequestPayload(
                protocol = AiApiProtocol.ANTHROPIC,
                model = "claude-sonnet-5-6",
                systemPrompt = "Be concise",
                history = messages
            )
        )
        assertEquals("claude-sonnet-5-6", payload.getString("model"))
        assertEquals("Be concise", payload.getString("system"))
        assertTrue(payload.getBoolean("stream"))
        assertTrue(payload.getInt("max_tokens") >= 1024)
        assertEquals(3, payload.getJSONArray("messages").length())

        val thinking = AiSseParser.parseLine(
            """data: {"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"Step 1"}}"""
        )
        assertNotNull(thinking)
        assertEquals("Step 1", thinking!!.reasoning)
        assertEquals("", thinking.content)

        val text = AiSseParser.parseLine(
            """data: {"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"Answer"}}"""
        )
        assertNotNull(text)
        assertEquals("Answer", text!!.content)
        assertEquals("", text.reasoning)

        val stop = AiSseParser.parseLine("""data: {"type":"message_stop"}""")
        assertNotNull(stop)
        assertTrue(stop!!.isDone)
    }

    @Test
    fun templateExpansionSupportsAllVariablesWithoutDoubleExpansion() {
        val ctx = AiTemplateContext(
            title = "示例标题 {{url}}",
            url = "https://example.com/post",
            content = "正文摘要内容",
            input = "额外问题",
            date = "2027-01-01"
        )
        val expanded = AiPromptTemplates.expand(
            template = "[{{date}}] 请分析《{{title}}》({{url}})：\n{{content}}\n问题：{{input}}",
            context = ctx
        )
        assertEquals(
            "[2027-01-01] 请分析《示例标题 {{url}}》(https://example.com/post)：\n正文摘要内容\n问题：额外问题",
            expanded
        )

        val appended = AiPromptTemplates.expand("请翻译以下内容：", ctx)
        assertEquals("请翻译以下内容：\n额外问题", appended)
    }

    @Test
    fun systemMessageComposesGlobalPromptAndPageContextCleanly() {
        assertNull(AiPromptTemplates.buildSystemMessage("  ", null))
        assertEquals("请简洁作答", AiPromptTemplates.buildSystemMessage("请简洁作答", null))
        val both = AiPromptTemplates.buildSystemMessage("请使用列表回答", "标题：Test")!!
        assertTrue(both.startsWith("请使用列表回答"))
        assertTrue(both.contains("标题：Test"))
    }

    @Test
    fun conversationExporterFormatsMarkdownAndPlainTextWithReasoning() {
        val messages = listOf(
            AiMessageEntity(id = "1", threadId = "t1", role = "user", content = "你好", updatedAt = 1L),
            AiMessageEntity(
                id = "2",
                threadId = "t1",
                role = "assistant",
                reasoning = "先理解问候意图",
                content = "你好，有什么可以帮你的？",
                updatedAt = 2L
            )
        )
        val md = AiConversationExporter.format("测试会话", messages, AiExportFormat.MARKDOWN, exportedAtMs = 1_700_000_000_000L)
        assertTrue(md.startsWith("# 测试会话"))
        assertTrue(md.contains("## 我"))
        assertTrue(md.contains("## 星见 AI"))
        assertTrue(md.contains("<summary>思考过程</summary>"))
        assertTrue(md.contains("先理解问候意图"))

        val txt = AiConversationExporter.format("测试会话", messages, AiExportFormat.PLAIN_TEXT, exportedAtMs = 1_700_000_000_000L)
        assertTrue(txt.contains("[我]"))
        assertTrue(txt.contains("[星见 AI]"))
        assertTrue(txt.contains("思考过程："))
        assertFalse(txt.contains("<details>"))

        val fileName = AiConversationExporter.buildSuggestedFileName("测试/对话:1?", AiExportFormat.MARKDOWN)
        assertTrue(fileName.endsWith(".md"))
        assertFalse(fileName.contains("/"))
        assertFalse(fileName.contains("?"))
    }
}
