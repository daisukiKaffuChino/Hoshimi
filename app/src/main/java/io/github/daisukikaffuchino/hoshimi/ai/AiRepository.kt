package io.github.daisukikaffuchino.hoshimi.ai

import io.github.daisukikaffuchino.hoshimi.data.db.dao.AiDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiBackendEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiMessageEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiSuggestionEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiThreadEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.security.FieldCrypto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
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
 * messages (including reasoning chains), quick prompt templates, global system prompt,
 * and SSE streaming for both OpenAI-compatible and Anthropic Messages endpoints.
 */
@Singleton
class AiRepository @Inject constructor(
    private val aiDao: AiDao,
    private val fieldCrypto: FieldCrypto,
    private val okHttpClient: OkHttpClient,
    private val preferences: BrowserPreferences
) {
    private val activeCallRef = AtomicReference<Call?>(null)

    fun observeBackends(): Flow<List<AiBackendEntity>> = aiDao.observeBackends()

    fun observeThreads(): Flow<List<AiThreadEntity>> = aiDao.observeThreads()

    fun observeMessages(threadId: String): Flow<List<AiMessageEntity>> = aiDao.observeMessages(threadId)

    fun observeSuggestions(): Flow<List<AiSuggestionEntity>> = aiDao.observeSuggestions()

    suspend fun getMessagesSnapshot(threadId: String): List<AiMessageEntity> = withContext(Dispatchers.IO) {
        aiDao.getMessages(threadId)
    }

    suspend fun getSystemPrompt(): String = preferences.settingsFlow.first().aiSystemPrompt

    suspend fun setSystemPrompt(prompt: String) = preferences.setAiSystemPrompt(prompt)

    suspend fun saveSuggestion(
        existingId: String? = null,
        name: String,
        content: String
    ): AiSuggestionEntity = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val id = existingId?.takeIf { it.isNotBlank() } ?: "sug_${UUID.randomUUID()}"
        val entity = AiSuggestionEntity(
            id = id,
            name = name.trim(),
            content = content.trim(),
            updatedAt = now,
            createdAt = now
        )
        aiDao.upsertSuggestion(entity)
        entity
    }

    suspend fun deleteSuggestion(id: String) = withContext(Dispatchers.IO) {
        aiDao.deleteSuggestion(id)
    }

    suspend fun ensureDefaultSuggestions() = withContext(Dispatchers.IO) {
        val current = aiDao.observeSuggestions().first()
        if (current.isNotEmpty()) return@withContext
        val now = System.currentTimeMillis()
        val defaults = listOf(
            "sug_summary" to ("总结要点" to "请用简洁的中文分条总结以下内容的核心要点："),
            "sug_translate" to ("精译中文" to "请将以下网页内容自然、准确地翻译成中文："),
            "sug_explain" to ("解释概念" to "请通俗地解释以下内容中的关键概念或术语："),
            "sug_actions" to ("提取清单" to "请从以下内容中提炼可执行的步骤或注意事项：")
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
        modelId: String,
        protocol: AiApiProtocol,
        existing: AiBackendEntity? = null
    ): AiBackendEntity = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val normalizedUrl = normalizeEndpoint(baseUrl, protocol)
        val encryptedToken = when {
            plaintextApiKey.isNotEmpty() -> fieldCrypto.encrypt(plaintextApiKey)
            existing != null -> existing.tokenEnc
            else -> ""
        }
        val resolvedModel = modelId.trim().ifBlank { protocol.defaultModelId }
        val entity = AiBackendEntity(
            id = existing?.id ?: "ai_be_${UUID.randomUUID()}",
            name = name.trim().ifBlank { protocol.defaultName },
            url = normalizedUrl,
            tokenEnc = encryptedToken,
            models = resolvedModel,
            flags = protocol.flagValue,
            createdAt = existing?.createdAt ?: now,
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

    suspend fun pruneEmptyThreads() = withContext(Dispatchers.IO) {
        aiDao.deleteEmptyThreads()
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
        val trimmedPrompt = userPrompt.trim()
        val userMsg = AiMessageEntity(
            id = "ai_msg_${UUID.randomUUID()}",
            threadId = threadId,
            content = trimmedPrompt,
            role = "user",
            updatedAt = now
        )
        aiDao.upsertMessage(userMsg)
        val existingThread = aiDao.getThread(threadId)
        val resolvedTitle = existingThread?.name
            ?.takeIf { it.isNotBlank() && it != "新对话" }
            ?: trimmedPrompt.take(36)
        aiDao.upsertThread(
            AiThreadEntity(
                id = threadId,
                name = resolvedTitle,
                preview = trimmedPrompt.take(80),
                updatedAt = now,
                createdAt = existingThread?.createdAt ?: now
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

        val protocol = AiApiProtocol.fromFlags(backend.flags)
        val history = aiDao.getMessages(threadId).filter { it.id != assistantId }
        val customSystemPrompt = preferences.settingsFlow.first().aiSystemPrompt
        val composedSystem = AiPromptTemplates.buildSystemMessage(customSystemPrompt, pageContext)
        val model = backend.models?.split(',')?.firstOrNull()?.trim().orEmpty()
            .ifBlank { protocol.defaultModelId }

        val payload = buildRequestPayload(
            protocol = protocol,
            model = model,
            systemPrompt = composedSystem,
            history = history.takeLast(14)
        )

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
            val endpoint = normalizeEndpoint(backend.url, protocol)
            val reqBuilder = Request.Builder()
                .url(endpoint)
                .header("Accept", "text/event-stream")
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            when (protocol) {
                AiApiProtocol.OPENAI_COMPAT -> {
                    if (apiKey.isNotEmpty()) {
                        reqBuilder.header("Authorization", "Bearer $apiKey")
                    }
                }
                AiApiProtocol.ANTHROPIC -> {
                    reqBuilder.header("anthropic-version", ANTHROPIC_API_VERSION)
                    if (apiKey.isNotEmpty()) {
                        reqBuilder.header("x-api-key", apiKey)
                    }
                }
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
        val cancellationHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                call.cancel()
            }
        }

        val contentBuf = StringBuilder()
        val reasoningBuf = StringBuilder()
        var lastFlushMs = 0L

        suspend fun persistPartialIfPresent(contentOverride: String? = null) {
            val contentText = contentOverride ?: contentBuf.toString()
            if (contentText.isEmpty()) return
            withContext(NonCancellable) {
                runCatching {
                    aiDao.upsertMessage(
                        AiMessageEntity(
                            id = assistantId,
                            threadId = threadId,
                            content = contentText,
                            reasoning = reasoningBuf.toString().takeIf { it.isNotEmpty() },
                            role = "assistant",
                            updatedAt = assistantCreated
                        )
                    )
                }
            }
        }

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
        } catch (ce: CancellationException) {
            call.cancel()
            persistPartialIfPresent()
            throw ce
        } catch (t: Throwable) {
            if (!currentCoroutineContext().isActive) {
                call.cancel()
                persistPartialIfPresent()
                throw CancellationException("AI stream cancelled").apply { initCause(t) }
            }
            if (call.isCanceled()) {
                persistPartialIfPresent()
            } else {
                val errMsg = t.message ?: t.javaClass.simpleName
                val partial = contentBuf.toString()
                persistPartialIfPresent(
                    if (partial.isNotEmpty()) "$partial\n\n[中断: $errMsg]" else "连接失败：$errMsg"
                )
                onError(errMsg)
            }
        } finally {
            cancellationHandle?.dispose()
            activeCallRef.compareAndSet(call, null)
        }
    }

    companion object {
        const val ANTHROPIC_API_VERSION = "2023-06-01"
        private const val ANTHROPIC_MAX_TOKENS = 4096
        private val VERSIONED_PATH_REGEX = Regex(".*/v\\d+(?:beta\\d*|alpha\\d*)?$", RegexOption.IGNORE_CASE)

        fun normalizeEndpoint(rawUrl: String, protocol: AiApiProtocol): String = when (protocol) {
            AiApiProtocol.OPENAI_COMPAT -> normalizeChatEndpoint(rawUrl)
            AiApiProtocol.ANTHROPIC -> normalizeAnthropicEndpoint(rawUrl)
        }

        fun normalizeChatEndpoint(rawUrl: String): String {
            val trimmed = rawUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) return "${AiApiProtocol.OPENAI_COMPAT.defaultBaseUrl}/chat/completions"
            if (trimmed.endsWith("/chat/completions", ignoreCase = true)) return trimmed
            if (trimmed.endsWith("/openai", ignoreCase = true) || VERSIONED_PATH_REGEX.matches(trimmed)) {
                return "$trimmed/chat/completions"
            }
            return "$trimmed/v1/chat/completions"
        }

        fun normalizeAnthropicEndpoint(rawUrl: String): String {
            val trimmed = rawUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) return "${AiApiProtocol.ANTHROPIC.defaultBaseUrl}/messages"
            if (trimmed.endsWith("/messages", ignoreCase = true)) return trimmed
            if (VERSIONED_PATH_REGEX.matches(trimmed)) {
                return "$trimmed/messages"
            }
            return "$trimmed/v1/messages"
        }

        fun stripEndpointSuffix(endpointUrl: String, protocol: AiApiProtocol): String {
            val trimmed = endpointUrl.trim().trimEnd('/')
            val suffix = when (protocol) {
                AiApiProtocol.OPENAI_COMPAT -> "/chat/completions"
                AiApiProtocol.ANTHROPIC -> "/messages"
            }
            return if (trimmed.endsWith(suffix, ignoreCase = true)) {
                trimmed.dropLast(suffix.length)
            } else {
                trimmed
            }
        }

        internal fun buildRequestPayload(
            protocol: AiApiProtocol,
            model: String,
            systemPrompt: String?,
            history: List<AiMessageEntity>
        ): String = when (protocol) {
            AiApiProtocol.OPENAI_COMPAT -> {
                val messagesJson = JSONArray()
                if (!systemPrompt.isNullOrBlank()) {
                    messagesJson.put(
                        JSONObject().apply {
                            put("role", "system")
                            put("content", systemPrompt)
                        }
                    )
                }
                history.forEach { msg ->
                    messagesJson.put(
                        JSONObject().apply {
                            put("role", msg.role)
                            put("content", msg.content)
                        }
                    )
                }
                JSONObject().apply {
                    put("model", model)
                    put("stream", true)
                    put("messages", messagesJson)
                }.toString()
            }

            AiApiProtocol.ANTHROPIC -> {
                val messagesJson = JSONArray()
                // Anthropic Messages API requires alternating roles starting with "user".
                val normalized = ArrayList<Pair<String, String>>()
                for (msg in history) {
                    val role = if (msg.role == "assistant") "assistant" else "user"
                    val content = msg.content.trim()
                    if (content.isEmpty()) continue
                    if (normalized.isEmpty() && role != "user") continue
                    if (normalized.isNotEmpty() && normalized.last().first == role) {
                        val prev = normalized.removeAt(normalized.lastIndex)
                        normalized += role to "${prev.second}\n\n$content"
                    } else {
                        normalized += role to content
                    }
                }
                normalized.forEach { (role, content) ->
                    messagesJson.put(
                        JSONObject().apply {
                            put("role", role)
                            put("content", content)
                        }
                    )
                }
                JSONObject().apply {
                    put("model", model)
                    put("max_tokens", ANTHROPIC_MAX_TOKENS)
                    put("stream", true)
                    if (!systemPrompt.isNullOrBlank()) {
                        put("system", systemPrompt)
                    }
                    put("messages", messagesJson)
                }.toString()
            }
        }
    }
}
