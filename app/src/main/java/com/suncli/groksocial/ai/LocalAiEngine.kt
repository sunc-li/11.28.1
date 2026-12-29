package com.suncli.groksocial.ai

import android.content.Context
import kotlinx.coroutines.CancellationException

/**
 * Offline-first social reasoning. This is a deterministic on-device analyzer,
 * not a bundled generative LLM. It never uses the network or DeepSeek.
 */
object LocalAiEngine {
    fun isOfflineAnalyzerReady(): Boolean = true
    suspend fun ensureModel(context: Context, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        onProgress(1L, 1L)
    }

    private data class Message(val sender: String, val text: String)
    private enum class Intent {
        BOUNDARY, DISTRESSED, BUSY, INVITATION, COMPLIMENT, TEASING,
        QUESTION, PERSONAL_SHARE, DRY, NEUTRAL
    }

    private fun parse(raw: String): List<Message> = raw.lines().mapNotNull { line ->
        val value = line.trim()
        val pair = when {
            value.startsWith("对方：") -> "对方：" to "对方"
            value.startsWith("对方:") -> "对方:" to "对方"
            value.startsWith("我：") -> "我：" to "我"
            value.startsWith("我:") -> "我:" to "我"
            value.startsWith("未知：") -> "未知：" to "未知"
            value.startsWith("未知:") -> "未知:" to "未知"
            else -> return@mapNotNull null
        }
        value.removePrefix(pair.first).trim().takeIf { it.isNotBlank() }?.let { Message(pair.second, it) }
    }.takeLast(60)

    private fun has(text: String, words: List<String>) = words.any { text.contains(it, true) }

    private fun intent(text: String): Intent = when {
        has(text, listOf("别联系", "不要联系", "不想聊", "不舒服", "拒绝", "停止", "别这样", "不喜欢这样", "别烦我", "不用再找我")) -> Intent.BOUNDARY
        has(text, listOf("难过", "崩溃", "委屈", "压力好大", "好累", "心情不好", "想哭", "烦死了", "受不了了")) -> Intent.DISTRESSED
        has(text, listOf("对不起", "不好意思", "抱歉", "刚才在忙", "刚下班", "刚看到", "最近太忙", "没来得及回")) -> Intent.BUSY
        has(text, listOf("一起去", "约吗", "有空吗", "出来吗", "哪天见", "要不要去", "请你吃", "一起吃饭")) -> Intent.INVITATION
        has(text, listOf("你好看", "帅", "可爱", "喜欢你", "想你", "有魅力", "你真好", "好喜欢")) -> Intent.COMPLIMENT
        has(text, listOf("哈哈", "笑死", "逗你", "开玩笑", "真能贫", "嘴真甜", "😂", "🤣")) -> Intent.TEASING
        text.endsWith("?") || text.endsWith("？") || has(text, listOf(
            "吗", "怎么", "为什么", "哪儿", "哪里", "什么", "几点", "谁呀", "干嘛呢",
            "还是", "是否", "是不是", "回不回", "去不去", "来不来", "要不要",
            "能不能", "会不会", "有没有", "想不想", "在不在", "几号", "多少", "哪一个"
        )) -> Intent.QUESTION
        text.length >= 12 && has(text, listOf("今天", "刚刚", "后来", "因为", "我觉得", "我以前", "我最近", "跟朋友", "工作上", "家里")) -> Intent.PERSONAL_SHARE
        text.length <= 3 || has(text, listOf("哦", "嗯", "好吧", "随便", "还行", "知道了")) -> Intent.DRY
        else -> Intent.NEUTRAL
    }

    private fun topic(text: String) = text.replace(Regex("\\s+"), " ")
        .trim().trim('，', '。', '！', '？', '?', '!', '…').take(36)

    suspend fun analyze(context: Context, chatContext: String): String {
        val detectedContact = chatContext.lineSequence()
            .firstOrNull { it.startsWith("[当前聊天对象] ") }
            ?.removePrefix("[当前聊天对象] ")?.trim().orEmpty()
        val sourcePackage = chatContext.lineSequence()
            .firstOrNull { it.startsWith("[聊天应用包名] ") }
            ?.removePrefix("[聊天应用包名] ")?.trim().orEmpty()
        val conversationKey = when {
            detectedContact.isNotBlank() -> "$sourcePackage:$detectedContact"
            else -> "unknown-$sourcePackage-${System.nanoTime()}"
        }

        // When a user-imported on-device LLM is ready, prefer its contextual
        // reasoning. If it fails, continue into the deterministic offline analyzer.
        var modelFallbackReason: String? = null
        if (LocalModelRuntime.isReady) {
            val prompt = buildString {
                appendLine(RelationshipProfile.buildPromptContext(context, detectedContact))
                appendLine(KnowledgeLibrary.promptContext(context))
                appendLine("[当前聊天窗口内容]")
                appendLine(chatContext.takeLast(12000))
                appendLine()
                appendLine("你要像资深但有伦理边界的社交沟通教练一样工作：理解当前消息、完整上下文、联系人档案和用户真实人设。")
                appendLine("分析维度包括：对方意图/情绪、关系阶段、双方投入、话题承接、个人表达风格、情绪价值、共情、自然引导、文案润色、聊天节奏。")
                appendLine("立人设不是编造身份：帮助用户稳定呈现真实优点、兴趣、价值观和边界；不得虚构职业、财富、经历、照片或承诺。")
                appendLine("推拉仅指有分寸的表达张力、适度幽默和自然留白；禁止故意冷落、忽冷忽热惩罚、制造嫉妒/焦虑、PUA、欺骗或情绪操控。")
                appendLine("情绪价值要先准确理解对方，再回应具体感受；共情不能套模板，必须关联对方原话。")
                appendLine("引导要用开放但不盘问的问题，给对方选择空间；文案要像真人，不要油腻、套路化或每次都用反问。")
                appendLine("回答对方的直接问题时，先给直接答案；涉及用户个人事实但档案未提供时，列出不同真实情况的可选版本或明确占位符，绝不替用户编造。")
                appendLine("每次回复必须针对最新一条对方消息，引用其中具体词句或事实，不能重复通用话术。")
                appendLine("你要完成四项分析：T021 对方当前意图与情绪；T022 双方互动投入和暂定关系阶段；")
                appendLine("T023 给出自然、符合用户人设的可执行回复；T024 严格区分事实、推测和未知。")
                appendLine("输出必须使用以下简体中文结构：")
                appendLine("【局势判断】用1-3句话概括，不夸大信号。")
                appendLine("【对方意图与情绪】列出可能意图、情绪、支持证据和置信度；证据不足就写未知。")
                appendLine("【互动与关系阶段】分别说明双方主动性、回应质量、关系阶段及判断依据；阶段只能是暂定判断。")
                appendLine("【事实】只列聊天原文明确表达的内容，并引用对应短句。")
                appendLine("【推测】列出合理解释、依据和置信度，不得伪装成事实。")
                appendLine("【未知】列出当前材料无法确定的事项，不要自行补全。")
                appendLine("【下一步行动】给出低压力、尊重边界且具体可执行的建议。")
                appendLine("【首选回复】给出一条自然、像真人说话的简体中文回复。")
                appendLine("【备选回复】给出轻松版和直接版各一条；如果不适合回复，明确建议暂不回复。")
                appendLine("只把明确标记为「对方」的消息用于判断对方态度；「我」是用户，「未知」不得用于推断对方情绪。")
                appendLine("不要编造用户经历、承诺、兴趣或双方关系事实；需要个人事实时使用占位提示。")
                appendLine("若对方明确拒绝、要求停止联系或表达不适，建议尊重边界并停止推进。")
                appendLine("不使用操控、PUA、羞辱、嫉妒诱导、骚扰或施压策略；不自动发送消息。")
                appendLine("保持简洁，总体建议控制在约1000个汉字内。")
            }
            try {
                val generated = LocalModelRuntime.generate(prompt, conversationKey)
                if (generated.isNotBlank()) return generated
                modelFallbackReason = "模型返回空内容"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                modelFallbackReason = error.message ?: error.javaClass.simpleName
            }
        }
        val messages = parse(chatContext)
        val chronologicalLatest = messages.lastOrNull()
        // Never silently analyze an older incoming message when the newest visible
        // message has ambiguous sender attribution. This was producing stale,
        // generic suggestions for a previous chat turn.
        if (chronologicalLatest?.sender == "未知") {
            return buildString {
                appendLine("【Grok Social · 本地识别待确认】")
                appendLine("最新识别到的消息：${chronologicalLatest.text.take(120)}")
                appendLine("这条消息的发送者暂时无法可靠判断，因此不会拿上一条旧消息冒充最新问题来生成回复。")
                appendLine("请使用「纠正归属」将这条消息标记为对方或我发送，再重新分析。")
            }
        }
        if (chronologicalLatest?.sender == "我") {
            return buildString {
                appendLine("【Grok Social · 等待对方回应】")
                appendLine("最新一条可见消息是你发出的：「${chronologicalLatest.text.take(120)}」")
                appendLine("目前没有更新的对方消息，因此不会拿上面更早的提问冒充最新问题来生成回复。")
                appendLine("建议：先给对方正常回应的时间；如果后续有新消息，再根据新消息和完整上下文分析。")
            }
        }
        val others = messages.filter { it.sender == "对方" }
        val mine = messages.filter { it.sender == "我" }
        val unknown = messages.filter { it.sender == "未知" }
        val profile = if (detectedContact.isNotBlank()) {
            RelationshipProfile.loadForContact(context, detectedContact)
        } else RelationshipProfile.load(context)
        val latest = others.lastOrNull()?.text.orEmpty()

        if (latest.isBlank()) {
            val uncertain = unknown.lastOrNull()?.text.orEmpty()
            return buildString {
                appendLine("【Grok Social · 本地军师】")
                appendLine("分析模式：本地运行 · 未调用 DeepSeek · 不产生云端 Token 费用")
                appendLine("识别结果：聊天区域有文字，但最新发言暂时无法可靠归属。")
                if (uncertain.isNotBlank()) {
                    appendLine("待确认原文：${uncertain.take(120)}")
                    appendLine("临时建议：先核对是不是对方发的；如果是，可以回：「你这句话我有点好奇，具体怎么回事？」")
                } else {
                    appendLine("建议：请确认无障碍读取或截图识别是否开启。")
                }
                appendLine("不会把你自己的话误判成对方发言；归属不确定时明确提示。")
            }
        }

        val recent = others.takeLast(5)
        val kind = intent(latest)
        val boundary = recent.any { intent(it.text) == Intent.BOUNDARY }
        val dryCount = recent.count { intent(it.text) == Intent.DRY }
        val early = profile.warmthScore < 30 ||
            profile.relationStage.contains("初识") || profile.relationStage.contains("刚认识")
        val reciprocity = when {
            others.isEmpty() -> "对方消息样本不足"
            mine.isEmpty() -> "目前只看到对方发言，暂不能判断投入是否对等"
            others.size >= mine.size + 3 -> "对方近期发言较多，观察对方是否也主动提问和延展"
            mine.size >= others.size + 3 -> "你近期投入明显更多，建议放慢一点，给对方主动回应的空间"
            else -> "双方近期都有发言，互动投入暂时相对均衡"
        }

        val assessment: String
        val rhythm: String
        val best: String
        val playful: String
        val direct: String
        val reason: String

        when {
            boundary -> {
                assessment = "对方近期明确表达边界或不适，不应把它当成欲擒故纵。"
                rhythm = "暂停推进，简短尊重对方意思，不再追问。"
                best = "明白，我尊重你的意思，先不打扰了。"
                playful = ""; direct = ""
                reason = "及时收住比任何话术都重要。"
            }
            // A concrete question always outranks stale short-reply statistics.
            // Do not show the canned "you go get busy" trio when the latest text
            // contains a question cue, even if older messages were short.
            kind == Intent.DRY && dryCount >= 3 &&
                latest.length <= 6 &&
                !has(latest, listOf("怎么", "为什么", "哪里", "哪儿", "什么", "吗", "还是", "是否", "是不是", "几点", "谁")) &&
                !latest.endsWith("?") && !latest.endsWith("？") -> {
                assessment = "最近连续出现简短回应，互动热度偏低；原因不能仅凭文字确定。"
                rhythm = "放松一点，不连环提问，把主动权交还给对方。"
                best = "哈哈，行，那你先忙你的。等你有空、有想聊的再来找我。"
                playful = "好，那我先撤，不霸占你的消息列表了。"
                direct = "感觉你现在可能不太方便聊，咱们改天再说。"
                reason = "不抱怨、不追问，也不靠冷暴力换关注。"
            }
            kind == Intent.DISTRESSED -> {
                assessment = "对方正在表达负面情绪，当前更需要被听见，而不是被调情或说教。"
                rhythm = "先接住情绪，给对方讲下去的空间。"
                best = "听起来你今天真挺不容易的。想吐槽就跟我说说，我先听着。"
                playful = ""; direct = "如果你愿意，可以跟我讲讲最让你烦的那一件事。"
                reason = "先理解情绪，再看对方是否需要建议。"
            }
            kind == Intent.BUSY -> {
                assessment = "对方在解释迟回或表达忙碌，没必要把它升级成关系考验。"
                rhythm = "轻松接住，之后看对方是否主动把话题接回来。"
                best = "没事，你先忙。等你喘口气了再聊，别一边赶事情一边回我。"
                playful = "准你先去忙，忙完记得回来交代一下今天的故事。"
                direct = "理解，等你方便的时候我们再好好聊。"
                reason = "给空间但不卑微，不用阴阳怪气惩罚对方。"
            }
            kind == Intent.INVITATION -> {
                assessment = "对方提到了共同活动或见面，是可以具体化的互动机会。"
                rhythm = "顺势推进，把模糊邀约落到时间和活动。"
                best = "可以啊，我愿意。你比较想哪天？我们挑个都舒服的时间。"
                playful = if (early) "听起来不错，选地方这件事我可是有要求的。" else "可以，看来这次得认真安排一下了。"
                direct = "我想见你。你这周哪天比较方便？"
                reason = "表达兴趣，再给出可执行的下一步。"
            }
            kind == Intent.COMPLIMENT -> {
                assessment = "对方给出了正向评价或亲近表达，可以自然接住，不必自贬或急着加码。"
                rhythm = "回应一点自己的态度，保持轻松。"
                best = "你这么说我还挺开心的，看来今天这聊天没白聊。"
                playful = "你这夸法有点熟练啊，我先收下，回头再验验真假。"
                direct = "我也挺喜欢跟你相处的，跟你聊天很舒服。"
                reason = "自然接纳好意，同时表达自己的感受。"
            }
            kind == Intent.TEASING -> {
                assessment = "对方的表达带有玩笑或调侃色彩，可以轻轻接梗。"
                rhythm = "顺势聊，保持同等强度，不突然升级成油腻情话。"
                best = if (early) "你还挺会接话的，差点让我不知道怎么反击了。" else "你先别得意，我这是让着你，不然你更接不住。"
                playful = "行，今天算你赢一回，下次我可要认真了。"
                direct = "跟你这样聊天还挺有意思的，我喜欢这种轻松劲儿。"
                reason = "用轻微反差延续气氛，让互动像接球而不是背台词。"
            }
            kind == Intent.QUESTION -> {
                assessment = "对方在向你索取具体信息或开启一个话题。先识别问题的对象和真实信息需求，不能把所有问句都当成暧昧试探。"
                rhythm = "先回应问题本身，再根据关系阶段补充一小段真实信息；最后只留一个自然的延展入口。"
                val holidayHomeQuestion = has(latest, listOf("过年", "春节", "新年")) &&
                    has(latest, listOf("回家", "回不回", "回去", "老家"))
                if (holidayHomeQuestion) {
                    best = "如果确定回家：‘我过年会回家，打算待到[时间]。你呢？’\n如果不回家：‘今年我应该不回家，准备[真实安排]。你过年怎么安排？’\n如果还没确定：‘还没完全定下来，要看[真实原因]。你已经安排好了吗？’"
                    playful = "你这是提前打听我的春节行程呀？我先交代：具体安排还得看实际情况。你呢？"
                    direct = "你问这个是想了解我的过年安排，还是你自己有春节计划想聊？"
                    reason = "这是关于春节行程的具体问题，不足以单独证明对方在邀约或试探关系。回复必须按真实行程选择，不能照抄不符合事实的版本。"
                } else {
                    val subject = topic(latest)
                    best = "先直接回答「$subject」里问到的内容；如果信息还没确定，就坦诚说目前不确定，再补充一个真实细节。"
                    playful = "这个问题问得挺具体，我认真答你：先说我的真实情况——[补充事实]。"
                    direct = "关于你问的这件事，我的真实想法是[补充真实想法]。你怎么会想到问这个？"
                    reason = "问句的核心是获取信息；先回答，再决定是否延展，不要用反问逃避问题。"
                }
            }
            kind == Intent.PERSONAL_SHARE -> {
                val subject = topic(latest)
                assessment = "对方分享了自己的经历或日常细节，这是比泛泛寒暄更好的连接点。"
                rhythm = "回应具体细节，再问一个有内容的问题，不连续盘问。"
                best = "你刚说「$subject」这段我还挺想听细一点，后来怎么样了？"
                playful = "等等，你这个故事感觉还有隐藏剧情，后续呢？"
                direct = "谢谢你愿意跟我分享这些，我想多了解你真实的生活。"
                reason = "抓住对方自己提供的细节，让对方感觉你真的在听。"
            }
            kind == Intent.DRY -> {
                assessment = "对方最新一句比较简短；单凭“嗯、哦、好”等短句，无法判断对方忙碌、冷淡或想结束聊天。"
                rhythm = "不要自动把对话推向结束，也不要为了填满空白而硬发消息；结合前文判断这条短回复是否需要回应。"
                best = "这条短回复不一定需要单独接话。可以先停一下，等对方补充；如果你确实还有想说的内容，再围绕刚才的话题自然补充真实细节。"
                playful = ""
                direct = ""
                reason = "移除固定的“你先忙/不占用时间”结束话术，避免把短消息误判成拒绝或不方便。"
            }
            else -> {
                val subject = topic(latest)
                assessment = "对方最近在聊「$subject」。目前证据不足以判断强烈好感或拒绝。"
                rhythm = "顺势聊，接住细节，加入一点自己的态度，再给对方容易回答的入口。"
                best = "你这句我有点好奇，具体是怎么回事？我想听听后面的版本。"
                playful = "你先别只说一半啊，我这好奇心已经被你勾起来了。"
                direct = "我对你说的这个挺感兴趣，愿意再多听你讲讲。"
                reason = "用具体好奇代替查户口式提问，给聊天自然延展空间。"
            }
        }

        val stageAdvice = when {
            boundary -> "停止推进，尊重明确边界。"
            profile.warmthScore < 25 -> "初识阶段：避免过度亲密称呼，优先建立舒适感。"
            profile.warmthScore < 50 -> "熟悉建立阶段：观察双方是否都会主动分享和发起话题。"
            profile.warmthScore < 75 -> "互动升温阶段：可以提出低压力的共同活动。"
            else -> "关系较熟阶段：可以更直接表达兴趣，但不替对方做决定。"
        }

        return buildString {
            appendLine("【Grok Social · 本地军师】")
            appendLine("分析模式：完全本地运行 · 未调用 DeepSeek · 不产生云端 Token 费用")
            modelFallbackReason?.let { appendLine("大模型状态：本次调用失败，已自动切换到本地备用分析（$it）") }
            appendLine("局势判断：$assessment")
            appendLine("节奏建议：$rhythm")
            appendLine("首选回复：$best")
            if (playful.isNotBlank()) appendLine("轻松备选：$playful")
            if (direct.isNotBlank()) appendLine("直接备选：$direct")
            appendLine("一句话拆解：$reason")
            appendLine("表达策略：先回应对方实际内容，再加入真实态度；有空间时使用轻松幽默、适度留白和开放式引导，不刻意制造情绪波动。")
            appendLine("情绪价值：回应对方原话中的具体感受或需求，不使用脱离语境的安慰模板。")
            appendLine("人设一致性：优先采用档案中的真实风格；档案没有提供的个人经历、行程和观点必须留空让用户补充。")
            appendLine()
            appendLine("互动投入：$reciprocity")
            appendLine("关系阶段：${profile.relationStage}；$stageAdvice")
            appendLine("联系人：${profile.contactName.ifBlank { "未命名联系人" }}；人设：${profile.personaName} · ${profile.personaStyle}")
            appendLine("识别统计：对方 ${others.size} 条 · 我 ${mine.size} 条 · 未知 ${unknown.size} 条")
            appendLine("归属原则：仅将明确标注为「对方」的消息用于对方态度判断；未知消息不猜测。")
            appendLine("本地能力：文字识别后进行意图、情绪、互动投入、关系阶段和回复策略分析。复杂隐喻和深层多轮推理仍弱于云端大模型。")
        }
    }

    fun suggestIdle(context: Context, chatContext: String): String {
        val chronologicalLatest = parse(chatContext).lastOrNull()
        val latest = chronologicalLatest?.takeIf { it.sender == "对方" }?.text.orEmpty()
        if (latest.isBlank()) return "分析：当前最新一条消息不是可确认的对方发言，或发送者归属不明确；不生成基于旧消息的延续话题。\n建议：等待对方新消息，或先核对最新消息归属。"
        if (intent(latest) == Intent.BOUNDARY) return "分析：对方最近表达了明确边界或不适。\n建议：停止主动联系，给对方空间。"
        return "分析：对方最近提到「${topic(latest)}」。\n建议：如果你有真实相关经历，可以分享一件具体小事；不必为了刷存在感而硬发消息。"
    }

    fun close() = Unit
}
