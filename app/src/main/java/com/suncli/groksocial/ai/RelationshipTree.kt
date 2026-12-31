package com.suncli.groksocial.ai

import com.suncli.groksocial.ai.RelationshipRoadmap.Phase

/**
 * 2.0 Redesign – High-tension romantic progression tree.
 *
 * Design goals:
 * - Early stages default toward romantic / sexual tension, not pure friendship.
 * - Explicit support for emotional pull (拉扯), persona, deep talk, sexual topics
 *   (orientation, preferences, SM, bed talk) once rapport exists.
 * - Clear rejection still stops advancement (bottom line only).
 * - Prevents rapid friend-zoning by keeping romantic framing active.
 */
object RelationshipTree {
    data class Branch(
        val id: String,
        val phase: Phase,
        val title: String,
        val question: String,
        val reply: String,
        val next: String,
        val cues: List<String>,
        /** 0=safe, 1=light flirt, 2=direct tension, 3=explicit/sexual */
        val tension: Int = 1
    )

    private fun b(
        id: String, phase: Phase, title: String, q: String, r: String, next: String,
        tension: Int = 1, vararg cues: String
    ) = Branch(id, phase, title, q, r, next, cues.toList(), tension)

    val branches = listOf(
        // ── INTRODUCTION : open with romantic possibility ────────────────
        b("intro-spark", Phase.INTRODUCTION, "带态度的开场",
            "用真实细节+一点态度开场，而不是纯礼貌问候。",
            "刚看到你发的，挺有意思的。你平时就这样直接？",
            "对方有回应就延续态度，没回应不追着刷存在感。", 1,
            "你好", "嗨", "哈喽", "在吗"),
        b("intro-common", Phase.INTRODUCTION, "共同兴趣升温",
            "从对方真实兴趣切入，顺便展示自己的品味或态度。",
            "原来你也喜欢这个。我之前觉得能聊这个的人不多。",
            "根据真实兴趣延续，同时埋一点个人魅力。", 1,
            "兴趣", "爱好", "喜欢看", "追", "粉"),
        b("intro-self", Phase.INTRODUCTION, "有人设的自我介绍",
            "只说真实的自己，但挑有吸引力的部分，带一点锋芒或松弛。",
            "我平时工作挺忙，但会给自己留时间做真正想做的事。你呢？",
            "不编造财富身份，但也不把自己说得平庸无趣。", 1,
            "你是做什么", "介绍一下", "在哪里工作", "你呢"),
        b("intro-tease", Phase.INTRODUCTION, "轻度调侃试探",
            "用轻松调侃制造第一层张力，观察对方是否接得住。",
            "你回消息倒挺准时，是本来就闲，还是对我比较上心？",
            "对方接梗或反击就继续；明显不适就立刻降级。", 2,
            "哈哈", "好笑", "贫", "贫嘴"),
        b("intro-space", Phase.INTRODUCTION, "对方暂时没空",
            "给空间，但不表现得卑微或过度热情。",
            "你先忙。有空了再来找我，我不一定马上回。",
            "把主动权握在自己手里，避免单方面付出感。", 1,
            "上班", "没空", "在忙", "晚点"),

        // ── GETTING_TO_KNOW : build attraction + prevent friend zone ─────
        b("know-life", Phase.GETTING_TO_KNOW, "生活细节+吸引力",
            "聊真实生活，同时展示自己的节奏、标准和态度。",
            "你周末一般怎么过？我自己比较挑，没意思的局很少去。",
            "有来有往才继续深入，单向输出就降温。", 1,
            "平时", "周末", "喜欢", "一般"),
        b("know-values", Phase.GETTING_TO_KNOW, "价值观试探",
            "自然引出对关系、吸引力、相处方式的看法。",
            "我挺在意跟一个人相处时有没有感觉。你觉得最重要的是什么？",
            "表达真实观点，不迎合，保留一点锋芒。", 1,
            "价值观", "重要", "相处", "感觉"),
        b("know-direction", Phase.GETTING_TO_KNOW, "方向确认（关键）",
            "尽早确认对方是在随便认识，还是愿意往恋爱方向走。",
            "我跟你聊挺开心的，但我不太想一直停在普通朋友。你呢？",
            "对方明确只想做朋友就记录并降级；模糊或正向就继续加张力。", 2,
            "朋友", "认识你", "了解你", "想认识"),
        b("know-pull", Phase.GETTING_TO_KNOW, "制造一点拉扯",
            "在对方投入时适当拉开一点距离，制造期待。",
            "今天聊得挺开心，不过我还有点事，先这样。你想我的时候再来找我。",
            "拉扯是为了保持张力，不是冷暴力惩罚。", 2,
            "一直聊", "还想聊", "不睡", "再聊会儿"),
        b("know-deep", Phase.GETTING_TO_KNOW, "深聊入口",
            "从日常升到更私密或有情绪浓度的话题。",
            "有些事我不太跟很多人说。你呢，有没有只愿意跟特定人说的东西？",
            "对方愿意打开就接住；不愿意就换轻松话题。", 2,
            "秘密", "私密", "只跟你说", "不想让别人知道"),

        // ── COMPATIBILITY : intentional romantic filter ──────────────────
        b("fit-purpose", Phase.COMPATIBILITY, "交往意图对齐",
            "直接确认双方是不是都往恋爱方向看。",
            "我是奔着认真认识一个人来的。你现在更想找什么？",
            "意图不一致就早说清楚，避免长期消耗。", 2,
            "交往", "恋爱", "认真", "关系", "找对象"),
        b("fit-lifestyle", Phase.COMPATIBILITY, "现实节奏",
            "聊真实生活节奏，同时展示自己的标准。",
            "我工作强度不低，所以更珍惜真正想投入的关系。你呢？",
            "具体谈如何相处，不把忙碌脑补成拒绝。", 1,
            "距离", "工作", "作息", "时间"),
        b("fit-chemistry", Phase.COMPATIBILITY, "感觉与化学反应",
            "主动谈“感觉”本身，而不是只谈条件。",
            "条件合适的人不少，但我更在意见面后有没有那种对的感觉。",
            "把吸引力本身变成可讨论的话题。", 2,
            "感觉", "化学反应", "吸引", "对味"),
        b("fit-different", Phase.COMPATIBILITY, "发现不合适",
            "有重要不合就坦诚，不硬耗。",
            "我们有些地方可能不太一样。我更想直接说清楚，也不勉强谁。",
            "允许双方体面退出。", 1,
            "不合适", "不同", "分歧", "合不来"),

        // ── INTEREST : clear romantic signal + tension ───────────────────
        b("interest-say", Phase.INTEREST, "明确表达好感",
            "直接说出好感，带态度而不是试探性暗示。",
            "跟你聊的时候我会比较期待。我想再靠近一点了解你。",
            "只表达自己的意愿，不把对方的回应当成必须。", 2,
            "喜欢", "好感", "聊得来", "想见"),
        b("interest-tease", Phase.INTEREST, "暧昧调侃",
            "用带性张力的调侃升温，观察对方反应。",
            "你这样回我，是想让我多想，还是单纯嘴贫？",
            "对方接得住就继续加码；明显尴尬就降回轻松。", 2,
            "哈哈", "你真", "贫", "坏"),
        b("interest-check", Phase.INTEREST, "确认对方意愿",
            "把方向说清楚，避免单方面投入。",
            "我想往更近的方向走。你呢，是也想，还是只想维持现在这样？",
            "明确正向才升级；模糊就保持张力但不强推。", 2,
            "怎么想", "进一步", "认真了解", "想怎样"),
        b("interest-friends", Phase.INTEREST, "被划为朋友",
            "对方明确只想做朋友时，记录并停止浪漫推进。",
            "知道了。那我就按朋友的方式跟你相处，不再往其他方向想。",
            "不把“做朋友”当继续追求的掩护。", 0,
            "只想做朋友", "当朋友", "朋友就好", "不谈恋爱"),
        b("interest-pace", Phase.INTEREST, "节奏与频率",
            "主动管理聊天密度，避免变成无张力的高频闲聊。",
            "我喜欢跟你聊，但不想变成每天固定打卡。有感觉的时候再来。",
            "用节奏保持吸引力，而不是用数量证明在乎。", 2,
            "回复", "聊天频率", "每天", "一直聊"),

        // ── DATE : invitation with tension ───────────────────────────────
        b("date-plan", Phase.DATE, "带意图的邀约",
            "邀请时带一点态度和期待，而不是纯低压力社交。",
            "这周找个时间见面。我想亲眼看看你是不是也像聊天时这样有意思。",
            "给具体提议，同时保留对方拒绝的空间。", 2,
            "见面", "约", "出来", "咖啡", "吃饭"),
        b("date-schedule", Phase.DATE, "协调时间",
            "对方推时间时保持从容，不卑微追问。",
            "你定个你方便的时间就行。我这边可以协调。",
            "不连续追问，保持自己的时间价值感。", 1,
            "时间", "周末", "改天", "没空"),
        b("date-after", Phase.DATE, "见面后升温",
            "见面后用具体感受+轻微暧昧延续。",
            "今天见到你比我预想的还要顺眼一点。到家了吗？",
            "听真实反馈；愿意就安排下一次。", 2,
            "今天见面", "刚到家", "到家", "今天开心"),
        b("date-no", Phase.DATE, "拒绝或取消",
            "明确拒绝就停止，不纠缠。",
            "好。那这次就先这样，以后有没有下次看双方意愿。",
            "明确拒绝后不再继续邀约施压。", 0,
            "不去了", "不见", "取消", "改约", "不想见"),

        // ── DEFINE : relationship + intimacy ─────────────────────────────
        b("define-intent", Phase.DEFINE, "确认恋爱关系",
            "直接问清是否确定关系。",
            "我想认真跟你在一起。你呢，是也想，还是还需要时间？",
            "只有双方明确同意才确认；不确定就继续保持张力但不强推。", 2,
            "在一起", "确定关系", "男女朋友", "正式"),
        b("define-exclusive", Phase.DEFINE, "排他与信任",
            "谈清楚专一与边界。",
            "如果确定关系，我希望双方都是认真的。你怎么看排他这件事？",
            "双方达成约定前不假设，也不查手机。", 1,
            "专一", "排他", "其他人", "信任"),
        b("define-intimacy", Phase.DEFINE, "亲密与身体",
            "自然引入身体亲密与舒适度讨论。",
            "靠近的时候我会很在意你的感受。有任何不舒服直接说，我停。",
            "亲密需要双方明确意愿，可随时撤回。", 2,
            "亲密", "接吻", "身体", "靠近", "抱抱"),
        b("define-sex-talk", Phase.DEFINE, "性话题入口",
            "在关系确认或高度暧昧后，自然打开性偏好交流。",
            "有些事我更想跟真正近的人说。关于喜欢和尺度，你愿意聊吗？",
            "对方愿意就深入；不愿意就立刻换话题，不施压。", 3,
            "喜欢怎样", "尺度", "床上", "性", "爱好"),

        // ── PARTNERSHIP : deepen including sexual intimacy ───────────────
        b("partner-daily", Phase.PARTNERSHIP, "日常+情绪价值",
            "稳定关系中保持情绪连接与轻度张力。",
            "今天有没有什么想跟我说的？我也有点事想让你知道。",
            "避免只有单向付出或完全变成生活播报。", 1,
            "今天", "下班", "累", "想你"),
        b("partner-desire", Phase.PARTNERSHIP, "欲望与吸引",
            "在稳定关系中持续表达吸引与欲望。",
            "有时候看到你发的东西，我会突然很想你。",
            "保持性张力，避免关系完全生活化后失去吸引力。", 2,
            "想你", "喜欢你", "有感觉", "想靠近"),
        b("partner-sex-pref", Phase.PARTNERSHIP, "性偏好与爱好",
            "坦诚交流性取向、具体喜好、幻想、节奏。",
            "我想更懂你喜欢的方式。关于床上，有没有你特别想被怎样对待的？",
            "双方自愿、可随时停止；不把对方的分享当把柄。", 3,
            "喜欢怎样", "偏好", "幻想", "怎么做", "受不了"),
        b("partner-sm", Phase.PARTNERSHIP, "主导/服从与SM探索",
            "在双方有基础信任后，探索主导、服从、轻度SM或角色。",
            "有时候我会想更主导一点，也想知道你能不能接住，或者你更想反过来。",
            "必须双方明确兴趣才继续；任何不适立刻停。", 3,
            "主导", "听话", "绑", "命令", "SM", "调教", "角色"),
        b("partner-orientation", Phase.PARTNERSHIP, "性取向与边界探索",
            "开放讨论性取向、双性、幻想对象等，建立更深层信任。",
            "关于性取向或一些更私密的想法，你有没有想过跟亲近的人说？",
            "仅在双方都愿意的前提下深入，绝不对外分享。", 3,
            "取向", "双", "幻想", "只对你", "秘密"),
        b("partner-growth", Phase.PARTNERSHIP, "未来与共同",
            "谈未来时保持真实，不空头承诺。",
            "我们可以找时间认真聊聊以后各自想要的生活。",
            "只承诺自己真正能做到的事。", 1,
            "未来", "规划", "以后", "一起"),

        // ── REPAIR ───────────────────────────────────────────────────────
        b("repair-listen", Phase.REPAIR, "先听清楚",
            "冲突时先接住对方的具体感受。",
            "我想先听懂你为什么不舒服，再说我的部分。",
            "听完整再回应，不急着辩解。", 0,
            "难过", "委屈", "生气", "失望"),
        b("repair-own", Phase.REPAIR, "承担责任",
            "为自己真实做过的事负责。",
            "这件事我有做得不好的地方，我想改。",
            "只为真实行为负责，不空头保证。", 0,
            "道歉", "对不起", "伤害", "错了"),
        b("repair-check", Phase.REPAIR, "是否继续",
            "确认双方是否还想修复。",
            "你还愿意再试试把这件事处理好吗？不愿意我也尊重。",
            "双方自愿才继续；明确拒绝就进入暂停。", 0,
            "和好", "修复", "冷静", "不想再"),

        // ── PAUSE / EXIT ─────────────────────────────────────────────────
        b("pause-space", Phase.PAUSE, "停止推进",
            "对方明确要空间或拒绝时，立刻停止浪漫推进。",
            "明白，我尊重你的意思，不继续打扰。",
            "暂停后不冷暴力、不跟踪、不反复试探。", 0,
            "不联系", "别联系", "不要", "别再发"),
        b("pause-friend", Phase.PAUSE, "只接受友情",
            "对方明确只想做朋友，停止所有浪漫与性相关推进。",
            "知道了。那我按朋友方式相处，不再往恋爱或更近的方向想。",
            "不把友情当作秘密继续追求的途径。", 0,
            "只想做朋友", "朋友就好", "不谈恋爱"),
        b("pause-exit", Phase.PAUSE, "体面退出",
            "意愿不一致时干净退出。",
            "谢谢你告诉我真实想法。我尊重你的选择，也到此为止。",
            "结束时不贬低、不威胁、不要求反复解释。", 0,
            "结束", "不愿意", "拒绝", "没感觉")
    )

    fun forPhase(phase: Phase): List<Branch> = branches.filter { it.phase == phase }

    data class Plan(val currentTopic: Branch?, val nextTopic: Branch?, val confirmedCount: Int, val totalCount: Int)

    fun plan(phase: Phase, chat: String, confirmed: Set<String>): Plan {
        val options = forPhase(phase)
        val current = choose(phase, chat, confirmed)
        val next = if (phase == Phase.PAUSE) null
        else current?.takeUnless { it.id in confirmed } ?: options.firstOrNull { it.id !in confirmed }
        return Plan(current, next, options.count { it.id in confirmed }, options.size)
    }

    /** Select only by latest known incoming message; never invent a score. */
    fun choose(phase: Phase, chat: String, confirmed: Set<String> = emptySet()): Branch? {
        val lastMessage = chat.lineSequence().map { it.trim() }.filter {
            it.startsWith("对方：") || it.startsWith("对方:") ||
                it.startsWith("我：") || it.startsWith("我:") ||
                it.startsWith("未知：") || it.startsWith("未知:")
        }.lastOrNull().orEmpty()
        val latest = if (lastMessage.startsWith("对方：") || lastMessage.startsWith("对方:"))
            lastMessage.substring(3) else ""
        if (latest.isBlank()) return null
        val candidates = forPhase(phase)
        val matches = candidates.map { branch ->
            branch to branch.cues.filter { cue ->
                if (cue.length <= 1) latest == cue else cue in latest
            }.sumOf { it.length }
        }.filter { it.second > 0 }
        return matches.sortedWith(
            compareByDescending<Pair<Branch, Int>> { it.second }
                .thenBy { it.first.id in confirmed }
        ).firstOrNull()?.first
    }
}
