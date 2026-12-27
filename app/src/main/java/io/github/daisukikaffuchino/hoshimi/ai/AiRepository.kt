package io.github.daisukikaffuchino.hoshimi.ai

import io.github.daisukikaffuchino.hoshimi.data.db.dao.AiDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiBackendEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiMessageEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiSuggestionEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiThreadEntity
import io.github.daisukikaffuchino.hoshimi.security.FieldCrypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages AI assistant backends (Keystore AES-GCM encrypted API keys), conversation threads,
 * messages (including reasoning chains), quick suggestions, and OpenAI-compatible SSE streaming
 * over Hoshimi's proxy-synchronized [OkHttpClient].
 */
@Singleton
class AiRepository @Inject constructor(
    private val aiDao: AiDao,
    private val fieldCrypto: FieldCrypto,
    private val okHttpClient: OkHttpClient
) {
    private val activeCallRef = AtomicReference<Call?>(null)

    fun observeBackends(): Flow<List<AiBackendEntity>> = aiDao.observeBackends()

    fun observeThreads(): Flow<List<AiThreadEntity>> = aiDao.observeThreads()

    fun observeMessages(threadId: String): Flow<List<AiMessageEntity>> = aiDao.observeMessages(threadId)

    fun observeSuggestions(): Flow<List<AiSuggestionEntity>> = aiDao.observeSuggestions()

    suspend fun ensureDefaultSuggestions() = withContext(Dispatchers.IO) {
        val current = aiDao.observeSuggestions().first()
        if (current.isNotEmpty()) return@withContext
        val now = System.currentTimeMillis()
        val defaults = listOf(
            "sug_summary" to ("总结要点" to "请用简洁的中文分条总结以下网页核心内容："),
            "sug_translate" to ("精译中文" to "请将以下网页内容自然、准确地翻译成中文："),
            "sug_explain" to ("解释概念" to "请通俗易懂地解释以下内容中的关键技术或术语："),
            "sug_actions" to ("提取清单" to "请从以下内容中提炼可执行的步骤或注意事项清单：")
        )
        defaults.forEachIndexed { idx, (id, pair) ->
            aiDao.upsertSuggestion(
                AiSuggestionEntity(
                    id = id,
                    name = pair.first,
                    content = pair.second,
                    updatedAt = now + idx,
                    createdAt = now + idx
                )
            )
        }
    }

    suspend fun saveBackend(
        name: String,
        baseUrl: String,
        plaintextApiKey: String,
        modelId: String
    ): AiBackendEntity = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val normalizedUrl = normalizeChatEndpoint(baseUrl)
        val encryptedToken = if (plaintextApiKey.isNotEmpty()) fieldCrypto.encrypt(plaintextApiKey) else ""
        val entity = AiBackendEntity(
            id = "ai_be_${UUID.randomUUID()}",
            name = name.trim().ifBlank { modelId.trim().ifBlank { "OpenAI Compatible" } },
            url = normalizedUrl,
            tokenEnc = encryptedToken,
            models = modelId.trim().ifBlank { "gpt-4o-mini" },
            createdAt = now,
            updatedAt = now
        )
        aiDao.upsertBackend(entity)
        entity
    }

    suspend fun deleteBackend(id: String) = withContext(Dispatchers.IO) {
        aiDao.deleteBackend(id)
    }

    suspend fun createThread(title: String): AiThreadEntity = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val thread = AiThreadEntity(
            id = "ai_th_${UUID.randomUUID()}",
            name = title.trim().ifBlank { "新对话" }.take(48),
            preview = "",
            createdAt = now,
            updatedAt = now
        )
        aiDao.upsertThread(thread)
        thread
    }

    suspend fun deleteThread(id: String) = withContext(Dispatchers.IO) {
        aiDao.deleteThread(id)
    }

    fun cancelActiveStream() {
        activeCallRef.getAndSet(null)?.cancel()
    }

    suspend fun sendAndStreamReply(
        backend: AiBackendEntity,
        threadId: String,
        userPrompt: String,
        pageContext: String? = null,
        onError: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val userMsg = AiMessageEntity(
            id = "ai_msg_${UUID.randomUUID()}",
            threadId = threadId,
            content = userPrompt.trim(),
            role = "user",
            updatedAt = now
        )
        aiDao.upsertMessage(userMsg)
        aiDao.upsertThread(
            AiThreadEntity(
                id = threadId,
                name = userPrompt.trim().take(36),
                preview = userPrompt.trim().take(80),
                updatedAt = now,
                createdAt = now
            )
        )

        val assistantId = "ai_msg_${UUID.randomUUID()}"
        val assistantCreated = now + 1L
        aiDao.upsertMessage(
            AiMessageEntity(
                id = assistantId,
                threadId = threadId,
                content = "",
                reasoning = null,
                role = "assistant",
                updatedAt = assistantCreated
            )
        )

        val history = aiDao.getMessages(threadId).filter { it.id != assistantId }
        val messagesJson = JSONArray()
        if (!pageContext.isNullOrBlank()) {
            messagesJson.put(
                JSONObject().apply {
                    put("role", "system")
                    put("content", "你是星见浏览器内置的轻量 AI 助手。以下是用户当前浏览网页的上下文信息，请据此准确回答：\n\n${pageContext.take(6000)}")
                }
            )
        }
        history.takeLast(14).forEach { msg ->
            messagesJson.put(
                JSONObject().apply {
                    put("role", msg.role)
                    put("content", msg.content)
                }
            )
        }

        val model = backend.models?.split(',')?.firstOrNull()?.trim().orEmpty().ifBlank { "gpt-4o-mini" }
        val payload = JSONObject().apply {
            put("model", model)
            put("stream", true)
            put("messages", messagesJson)
        }.toString()

        val apiKey = if (backend.tokenEnc.isNotBlank()) {
            runCatching { fieldCrypto.decrypt(backend.tokenEnc) }.getOrDefault("")
        } else {
            ""
        }

        val streamClient = okHttpClient.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .build()

        val call = try {
            val endpoint = normalizeChatEndpoint(backend.url)
            val reqBuilder = Request.Builder()
                .url(endpoint)
                .header("Accept", "text/event-stream")
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            if (apiKey.isNotEmpty()) {
                reqBuilder.header("Authorization", "Bearer $apiKey")
            }
            streamClient.newCall(reqBuilder.build())
        } catch (t: Throwable) {
            val msg = t.message ?: "无效的接口地址或请求头"
            aiDao.upsertMessage(
                AiMessageEntity(
                    id = assistantId,
                    threadId = threadId,
                    content = "请求失败：$msg",
                    role = "assistant",
                    updatedAt = assistantCreated
                )
            )
            onError(msg)
            return@withContext
        }
        activeCallRef.getAndSet(call)?.cancel()

        val contentBuf = StringBuilder()
        val reasoningBuf = StringBuilder()
        var lastFlushMs = 0L

        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val errBody = runCatching { response.body.string().take(300) }.getOrDefault("")
                    val msg = "HTTP ${response.code}: ${errBody.ifBlank { response.message }}"
                    aiDao.upsertMessage(
                        AiMessageEntity(
                            id = assistantId,
                            threadId = threadId,
                            content = "请求失败：$msg",
                            role = "assistant",
                            updatedAt = assistantCreated
                        )
                    )
                    onError(msg)
                    return@withContext
                }

                val source = response.body.source()
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    val delta = AiSseParser.parseLine(line) ?: continue
                    if (delta.isDone) break
                    if (delta.reasoning.isNotEmpty()) reasoningBuf.append(delta.reasoning)
                    if (delta.content.isNotEmpty()) contentBuf.append(delta.content)

                    val nowTick = System.currentTimeMillis()
                    if (nowTick - lastFlushMs >= 90L) {
                        lastFlushMs = nowTick
                        aiDao.upsertMessage(
                            AiMessageEntity(
                                id = assistantId,
                                threadId = threadId,
                                content = contentBuf.toString(),
                                reasoning = reasoningBuf.toString().takeIf { it.isNotEmpty() },
                                role = "assistant",
                                updatedAt = assistantCreated
                            )
                        )
                    }
                }

                val finalContent = contentBuf.toString().ifBlank { "(空回复)" }
                val finalReasoning = reasoningBuf.toString().takeIf { it.isNotEmpty() }
                aiDao.upsertMessage(
                    AiMessageEntity(
                        id = assistantId,
                        threadId = threadId,
                        content = finalContent,
                        reasoning = finalReasoning,
                        role = "assistant",
                        updatedAt = assistantCreated
                    )
                )
            }
        } catch (t: Throwable) {
            if (!call.isCanceled()) {
                val errMsg = t.message ?: t.javaClass.simpleName
                val partial = contentBuf.toString()
                aiDao.upsertMessage(
                    AiMessageEntity(
                        id = assistantId,
                        threadId = threadId,
                        content = if (partial.isNotEmpty()) "$partial\n\n[中断: $errMsg]" else "连接失败：$errMsg",
                        reasoning = reasoningBuf.toString().takeIf { it.isNotEmpty() },
                        role = "assistant",
                        updatedAt = assistantCreated
                    )
                )
                onError(errMsg)
            }
        } finally {
            activeCallRef.compareAndSet(call, null)
        }
    }

    companion object {
        fun normalizeChatEndpoint(rawUrl: String): String {
            val trimmed = rawUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) return "https://api.openai.com/v1/chat/completions"
            if (trimmed.endsWith("/chat/completions")) return trimmed
            if (trimmed.endsWith("/v1")) return "$trimmed/chat/completions"
            return "$trimmed/v1/chat/completions"
        }
    }
}
