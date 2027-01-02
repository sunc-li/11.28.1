package com.suncli.groksocial.ai

import android.content.Context
import android.app.ActivityManager
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Process-wide LiteRT-LM runtime.
 *
 * Model weights are deliberately stored outside the APK. The user must import
 * a compatible .litertlm file before this runtime can become ready.
 * Every Engine/Conversation operation is serialized on one dedicated thread.
 */
object LocalModelRuntime {
    enum class Status { NOT_INSTALLED, LOADING, READY, GENERATING, ERROR }

    data class Snapshot(
        val status: Status = Status.NOT_INSTALLED,
        val modelPath: String = "",
        val backend: String = "CPU",
        val message: String = "尚未导入本地大模型",
        val availableMemoryMb: Long = 0L,
        val totalMemoryMb: Long = 0L,
        val lastLoadDurationMs: Long = 0L,
        val lastGenerationDurationMs: Long = 0L,
        val firstTokenLatencyMs: Long = 0L,
        val generatedChunks: Int = 0
    )

    private val lock = Mutex()
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "GrokSocial-LiteRT-LM").apply { isDaemon = true }
    }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val mutableState = MutableStateFlow(Snapshot())
    val state: StateFlow<Snapshot> = mutableState.asStateFlow()

    // Accessed only while holding lock and on dispatcher.
    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var loadedPath: String = ""
    private var loadedBackend: String = ""
    private var activeConversationKey: String = ""
    private var conversationTurns: Int = 0
    private val maxConversationTurns = 8

    val isReady: Boolean
        get() = mutableState.value.status == Status.READY ||
            mutableState.value.status == Status.GENERATING

    /**
     * Initializes a user-provided model. This may take several seconds and
     * therefore must only be called from a coroutine, never the main thread.
     */
    suspend fun load(context: Context, modelFile: File, useGpu: Boolean = false) {
        val file = runCatching { modelFile.canonicalFile }.getOrElse {
            mutableState.value = Snapshot(
                status = Status.ERROR,
                message = "模型路径无效：${it.message ?: "未知错误"}"
            )
            return
        }
        if (!file.isFile || !file.canRead() || file.length() <= 0L ||
            !file.name.endsWith(".litertlm", ignoreCase = true)
        ) {
            mutableState.value = Snapshot(
                status = Status.NOT_INSTALLED,
                modelPath = file.absolutePath,
                backend = if (useGpu) "GPU" else "CPU",
                message = "未找到可读取的 .litertlm 模型文件；请先由你自行导入模型"
            )
            return
        }

        val memoryInfo = ActivityManager.MemoryInfo()
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        activityManager.getMemoryInfo(memoryInfo)
        val availableMb = memoryInfo.availMem / (1024L * 1024L)
        val totalMb = memoryInfo.totalMem / (1024L * 1024L)
        val minMemory = maxOf(1536L * 1024L * 1024L, file.length() * 2L + 512L * 1024L * 1024L)
        if (memoryInfo.lowMemory || memoryInfo.availMem < minMemory) {
            mutableState.value = Snapshot(
                status = Status.ERROR,
                modelPath = file.absolutePath,
                backend = if (useGpu) "GPU" else "CPU",
                message = "设备可用内存不足（当前约 ${availableMb} MB）。为避免系统被杀进程，已阻止加载；可关闭后台应用后重试。",
                availableMemoryMb = availableMb,
                totalMemoryMb = totalMb
            )
            return
        }

        val backendName = if (useGpu) "GPU" else "CPU"
        lock.withLock {
            withContext(dispatcher) {
                if (loadedPath == file.absolutePath && loadedBackend == backendName &&
                    engine != null
                ) {
                    mutableState.value = Snapshot(
                        Status.READY, loadedPath, loadedBackend, "本地大模型已就绪"
                    )
                    return@withContext
                }

                mutableState.value = Snapshot(
                    Status.LOADING, file.absolutePath, backendName,
                    "正在本机初始化模型，请稍候；首次加载可能需要较长时间",
                    availableMemoryMb = availableMb,
                    totalMemoryMb = totalMb
                )
                releaseInternal()
                val loadStartedAt = System.nanoTime()

                try {
                    val config = EngineConfig(
                        modelPath = file.absolutePath,
                        backend = if (useGpu) Backend.GPU() else Backend.CPU(),
                        cacheDir = context.cacheDir.absolutePath
                    )
                    val candidate = Engine(config)
                    // Only retain the Engine after initialize() has succeeded.
                    candidate.initialize()
                    engine = candidate

                    // Conversation is created lazily per contact to prevent cross-contact history leaks.
                    loadedPath = file.absolutePath
                    loadedBackend = backendName
                    activeConversationKey = ""
                    conversationTurns = 0
                    val loadDurationMs = (System.nanoTime() - loadStartedAt) / 1_000_000L
                    val memoryNote = if (totalMb < 6144L || availableMb < 2200L) {
                        "；设备内存余量偏紧，建议关闭其他应用并观察稳定性"
                    } else ""
                    mutableState.value = Snapshot(
                        Status.READY, loadedPath, loadedBackend,
                        "本地大模型已加载（耗时 ${loadDurationMs} ms）${memoryNote}",
                        availableMemoryMb = availableMb,
                        totalMemoryMb = totalMb,
                        lastLoadDurationMs = loadDurationMs
                    )
                } catch (error: Exception) {
                    // If initialization itself failed, candidate was never assigned.
                    // If conversation creation failed, release the initialized engine.
                    releaseInternal()
                    mutableState.value = Snapshot(
                        Status.ERROR, file.absolutePath, backendName,
                        "本地模型初始化失败：${error.message ?: error.javaClass.simpleName}"
                    )
                }
            }
        }
    }

    /**
     * Streams generated text. onChunk is invoked on the dedicated model thread;
     * callers that update UI should switch to Dispatchers.Main themselves.
     */
    suspend fun generate(prompt: String, conversationKey: String = "default", onChunk: (String) -> Unit = {}): String =
        runModel(prompt, conversationKey, null, onChunk)

    suspend fun agent(prompt:String):String =
        runModel(prompt, "agent-"+java.util.UUID.randomUUID(), com.suncli.groksocial.AgentPolicy.instruction) {}

    private suspend fun runModel(prompt:String, conversationKey:String, agentInstruction:String?, onChunk:(String)->Unit):String {
        require(prompt.isNotBlank()) { "输入内容不能为空" }
        return lock.withLock {
            withContext(dispatcher) {
                val activeEngine = engine ?: error("本地大模型尚未加载")
                val safeKey = conversationKey.ifBlank { "unknown-contact" }
                if (conversation == null || activeConversationKey != safeKey ||
                    conversationTurns >= maxConversationTurns
                ) {
                    val oldConversation = conversation
                    conversation = null
                    runCatching { oldConversation?.close() }
                    val instruction = Contents.of(agentInstruction ?:
                        """
                        你是 Grok Social「狗头军师」，负责帮助用户理解聊天语境并提出真诚、自然、
                        尊重边界的回复建议。只依据用户提供的聊天内容和联系人档案，不编造事实，
                        不把猜测说成事实，不推断对方必然喜欢或讨厌用户。严格区分我、对方和未知发言者；
                        未知归属不得用于判断对方态度。先识别局势，再给行动建议、首选回复和备选回复。
                        不鼓励操控、骚扰、施压或违反明确拒绝。所有回复使用简体中文。
                        """.trimIndent()
                    )
                    conversation = activeEngine.createConversation(
                        ConversationConfig(systemInstruction = instruction)
                    )
                    activeConversationKey = safeKey
                    conversationTurns = 0
                }
                val active = requireNotNull(conversation)
                mutableState.value = mutableState.value.copy(
                    status = Status.GENERATING,
                    message = "本地模型正在分析"
                )
                val output = StringBuilder()
                val generationStartedAt = System.nanoTime()
                var firstChunkLatencyMs = 0L
                var chunkCount = 0
                try {
                    active.sendMessageAsync(prompt).collect { message ->
                        val chunk = message.toString()
                        if (chunkCount == 0) {
                            firstChunkLatencyMs = (System.nanoTime() - generationStartedAt) / 1_000_000L
                        }
                        chunkCount += 1
                        output.append(chunk)
                        onChunk(chunk)
                    }
                    val generationDurationMs = (System.nanoTime() - generationStartedAt) / 1_000_000L
                    mutableState.value = mutableState.value.copy(
                        status = Status.READY,
                        message = "本地大模型已就绪",
                        lastGenerationDurationMs = generationDurationMs,
                        firstTokenLatencyMs = firstChunkLatencyMs,
                        generatedChunks = chunkCount
                    )
                    conversationTurns += 1
                    output.toString()
                } catch (cancelled: CancellationException) {
                    runCatching { conversation?.close() }
                    conversation = null
                    activeConversationKey = ""
                    conversationTurns = 0
                    mutableState.value = mutableState.value.copy(
                        status = Status.READY,
                        message = "本地模型生成已取消"
                    )
                    throw cancelled
                } catch (error: Exception) {
                    runCatching { conversation?.close() }
                    conversation = null
                    activeConversationKey = ""
                    conversationTurns = 0
                    mutableState.value = mutableState.value.copy(
                        status = Status.ERROR,
                        message = "本地模型生成失败：${error.message ?: error.javaClass.simpleName}"
                    )
                    throw error
                }
            }
        }
    }

    /** Closes Conversation first and Engine second, exactly once per instance. */
    suspend fun unload() {
        lock.withLock {
            withContext(dispatcher) {
                releaseInternal()
                mutableState.value = Snapshot(
                    status = Status.NOT_INSTALLED,
                    message = "本地大模型已卸载；离线规则分析仍可使用"
                )
            }
        }
    }

    private fun releaseInternal() {
        val activeConversation = conversation
        conversation = null
        runCatching { activeConversation?.close() }

        val activeEngine = engine
        engine = null
        runCatching { activeEngine?.close() }

        loadedPath = ""
        loadedBackend = ""
        activeConversationKey = ""
        conversationTurns = 0
    }
}
