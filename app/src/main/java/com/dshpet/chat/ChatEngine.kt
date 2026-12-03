package com.dshpet.chat

import android.content.Context
import com.dshpet.PetApp
import com.dshpet.tools.AgentCost

/**
 * Glue between the settings store and [ChatClient]: builds the message list with
 * the persona prompt, sends it, and records both sides into [ChatStore].
 *
 * The desktop equivalent is `pet.chat.lifecycle` + `pet.chat.prompt`.
 */
class ChatEngine(ctx: Context) {

    private val app = ctx.applicationContext as PetApp
    private val config = app.config
    private val store = ChatStore(ctx) { config.chatHistoryMax }

    private val client = ChatClient(
        baseUrl = { config.chatBaseUrl },
        path = { config.chatPath },
        model = { config.chatModel },
        apiKey = { config.chatApiKey },
        temperature = { config.chatTemperature },
        maxTokens = { config.chatMaxTokens },
    )

    fun isConfigured(): Boolean = config.chatApiKey.isNotBlank() || config.chatBaseUrl.isNotBlank()

    fun isBusy() = client.isBusy()

    fun history(): List<ChatClient.Message> = store.messages()

    fun clear() = store.clear()

    /**
     * Sends [text] to the model. [onDelta] receives incremental text so the bubble
     * can grow while the answer streams in.
     */
    fun ask(
        text: String,
        onDelta: (String) -> Unit,
        onDone: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (text.isBlank()) { onError("说点什么吧"); return }
        val messages = ArrayList<ChatClient.Message>()
        messages.add(ChatClient.system(buildSystemPrompt()))
        messages.addAll(store.messages())
        messages.add(ChatClient.user(text))

        store.append(ChatClient.user(text))

        // 本轮消费：DeepSeek 没有按次计费的接口，只能拿账户余额做差。
        // 基线必须在发请求「前一刻」取，且绕过桌面那份 30 s 缓存 ——
        // 一轮对话常在 30 秒内结束，读缓存会让差值恒为 0。
        val measureCost = config.agentCostEnabled && isDeepSeek()
        if (measureCost) AgentCost.begin(config.chatBaseUrl, config.chatApiKey)

        client.send(
            history = messages,
            onDelta = onDelta,
            onDone = { full ->
                store.append(ChatClient.assistant(full))
                reportCost(measureCost)
                onDone(full)
            },
            onError = { err ->
                store.replaceLast(text)
                reportCost(measureCost)
                onError(err)
            },
        )
    }

    /** 桌面 `_deepseek_provider()`：只有 DeepSeek 有余额接口，别的 provider 直接不启用。 */
    fun isDeepSeek(): Boolean = config.chatBaseUrl.contains("deepseek.com", ignoreCase = true)

    /**
     * 结算本轮消费。运行在 chat-io 线程上（[ChatClient.send] 的回调都在那里），
     * 所以这里的同步 HTTP 请求不会卡 UI；回调方负责切回自己的线程。
     */
    private fun reportCost(measured: Boolean) {
        if (!measured) return
        val text = AgentCost.finish(AgentCost.fetchBalance(config.chatBaseUrl, config.chatApiKey))
        costListener?.invoke(text)
    }

    companion object {
        /**
         * 气泡由 [com.dshpet.service.PetService] 弹 —— 它是唯一持有悬浮窗的服务。
         * Activity 自己不能可靠地弹 overlay，所以走这个单点回调。
         */
        @Volatile
        var costListener: ((String) -> Unit)? = null
    }

    private fun buildSystemPrompt(): String {
        val base = com.dshpet.core.PersonaProfiles.renderSystemPrompt(
            template = config.chatSystemPrompt,
            profile = config.characterProfile,
            configuredName = config.characterDisplayName,
        )
        val mem = store.memory()
        if (mem.isEmpty()) return base
        return base + "\n\n你还记得这些事：\n" + mem.joinToString("\n") { "- $it" }
    }

    fun remember(line: String) = store.addMemory(line)
    fun memory(): List<String> = store.memory()
    fun forgetAll() = store.clearMemory()
}
