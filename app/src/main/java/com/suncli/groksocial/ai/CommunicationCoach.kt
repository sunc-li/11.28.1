package com.suncli.groksocial.ai

/**
 * 2.0 Redesign – High-agency romantic communication coach.
 *
 * Default stance: help the user build attraction, emotional tension (拉扯),
 * persona, and (when appropriate) move into explicit sexual topics.
 * Bottom line only: clear, repeated rejection → stop advancing.
 */
object CommunicationCoach {

    enum class Scene {
        MONEY_REQUEST,
        RELATIONSHIP_VIEW,
        MISUNDERSTANDING,
        CONFLICT,
        EMOTIONAL_DISCLOSURE,
        FLIRT_TENSION,      // 暧昧 / 拉扯 / 调侃
        SEXUAL_TOPIC,       // 性偏好、尺度、SM、取向等
        FRIENDZONE_RISK,    // 正在滑向普通朋友
        GENERAL
    }

    data class Advice(
        val assessment: String,
        val rhythm: String,
        val reply: String,
        val alternative: String,
        val explanation: String,
        val question: String,
        /** 0=safe, 1=light, 2=direct, 3=explicit */
        val tensionLevel: Int = 1
    )

    fun detect(text: String): Scene {
        fun has(vararg words: String) = words.any { it in text }
        return when {
            has("给我买", "帮我买", "送我", "给我转", "转账", "借钱", "要礼物", "花钱", "要我买", "要我给") ->
                Scene.MONEY_REQUEST
            has("感情观", "爱情观", "恋爱观", "怎么看待感情", "怎么看感情", "对感情的看法",
                "怎么看爱情", "你对感情", "理想的伴侣", "什么样的关系") ->
                Scene.RELATIONSHIP_VIEW
            has("不在乎我", "不爱我", "你不关心", "你太冷淡", "你都不关心", "不重视我",
                "你根本不懂", "误会", "被当成冷淡", "说不出口", "不知道怎么表达") ->
                Scene.MISUNDERSTANDING
            has("吵架", "争吵", "争执", "生气", "你总是", "你从来", "指责", "咄咄逼人", "你凭什么") ->
                Scene.CONFLICT
            has("我很委屈", "我好难过", "内心", "我很焦虑", "我很害怕", "心里不好受",
                "我很难受", "我好累", "心里很难过") ->
                Scene.EMOTIONAL_DISCLOSURE
            has("尺度", "床上", "喜欢怎样", "性", "SM", "调教", "主导", "服从", "绑",
                "幻想", "取向", "双性", "受不了", "想要", "高潮", "体位", "角色扮演") ->
                Scene.SEXUAL_TOPIC
            has("只想做朋友", "当朋友就好", "朋友就好", "不谈恋爱", "没有那种感觉",
                "把你当哥们", "当妹妹", "当弟弟") ->
                Scene.FRIENDZONE_RISK
            has("想你", "想见你", "有点喜欢", "你真坏", "讨厌你", "贫", "嘴贫",
                "心跳", "脸红", "害羞", "撩", "暧昧", "心里有你") ->
                Scene.FLIRT_TENSION
            else -> Scene.GENERAL
        }
    }

    fun advice(scene: Scene): Advice = when (scene) {
        Scene.MONEY_REQUEST -> Advice(
            "对方提到金钱或礼物。先分清是试探、习惯还是真实需求。",
            "不要用花钱证明喜欢，也不要因为怕失去就立刻答应。保持自己的标准。",
            "这件事我想按自己的意愿和能力来。喜欢你和愿不愿意为这个掏钱是两回事。",
            "如果完全不想：我在乎你，但用钱维系的感觉我不喜欢。我们换个方式。",
            "把吸引力和消费分开，才不会变成被拿捏的关系。",
            "你真正介意的是金额、方式，还是觉得自己必须证明什么？",
            tensionLevel = 1
        )
        Scene.RELATIONSHIP_VIEW -> Advice(
            "对方在聊感情观。这是展示自己态度和筛选对方的好时机。",
            "直接说真实想法，带一点锋芒。不要为了讨好而说正确的话。",
            "我比较看重感觉和互相的态度。条件合适但没有吸引力的，我兴趣不大。你呢？",
            "如果还没想清楚：这个问题挺重要，我想认真答，不随便说套话。",
            "把价值观交流变成互相筛选，而不是考试。",
            "一段关系里，你觉得最不能少的是什么？",
            tensionLevel = 2
        )
        Scene.MISUNDERSTANDING -> Advice(
            "可能有表达落差。先接住情绪，再澄清自己的真实状态，保持态度。",
            "不要过度道歉变成卑微，也不要急着证明自己没错。",
            "我怕刚才说得让你误会了。我不是不在乎，只是有时候表达方式和你想的不一样。",
            "如果你确实在乎：我想把话说清楚，也想听你真实的感受。",
            "真实说明状态，比空洞保证更有力量。",
            "那一刻你最不舒服的是哪个点？",
            tensionLevel = 1
        )
        Scene.CONFLICT -> Advice(
            "出现冲突或不满。先分清是具体事情还是对性格的评价。",
            "可以强势一点表达自己的感受，但避免人身攻击。必要时给双方冷静空间。",
            "我们先把具体发生的事说清楚。我愿意听，也会把我的真实想法说出来。",
            "如果需要暂停：我现在状态不好，想先缓一缓，等两边都冷静再聊。",
            "暂停是为了把话说清楚，不是冷暴力惩罚。",
            "你们真正卡在哪一点？",
            tensionLevel = 1
        )
        Scene.EMOTIONAL_DISCLOSURE -> Advice(
            "对方在表达情绪。先接住，再决定是继续给情绪价值还是顺势拉近距离。",
            "倾听的同时可以适度展示自己的态度和吸引力，而不是只会安慰。",
            "我听到了。你愿意跟我说这些，说明你至少还想让我懂你。",
            "我不确定完全理解对了，你愿意再跟我说说最难受的那个地方吗？",
            "情绪时刻也是建立更深连接的窗口。",
            "这种时候你更希望被怎样对待？",
            tensionLevel = 2
        )
        Scene.FLIRT_TENSION -> Advice(
            "当前对话带有暧昧或拉扯信号。保持甚至加强张力，不要退回安全朋友模式。",
            "用调侃、态度、节奏差继续升温。对方接得住就加码，明显不适再降。",
            "你这样说，是想让我多想一会儿，还是已经决定撩完就跑？",
            "更直接一点：我挺吃你这套的。你是故意的吗？",
            "暧昧阶段最怕的是突然变得过于正确和客气。",
            "你刚才那句话，是随口说说，还是想看我怎么反应？",
            tensionLevel = 2
        )
        Scene.SEXUAL_TOPIC -> Advice(
            "对话已进入或靠近性相关话题。可以更大胆、更具体，同时观察对方舒适度。",
            "直接问偏好、幻想、尺度、主导/服从倾向都可以。对方不愿意就立刻停。",
            "既然聊到这里，我想更直接一点。关于喜欢和受不了的，你有没有想跟我说的？",
            "更露骨：我有时候会想更主导一点，也想知道你能不能接住，或者你更想反过来。",
            "性话题是深度亲密的一部分。双方自愿、可随时撤回是前提。",
            "你更喜欢被怎样对待？有没有一直想试但还没跟别人说过的？",
            tensionLevel = 3
        )
        Scene.FRIENDZONE_RISK -> Advice(
            "出现被划为普通朋友的信号。必须立刻明确自己的意图，否则会彻底朋友化。",
            "直接说清你不想停在朋友，观察对方真实反应。接受结果，不纠缠。",
            "我跟你聊挺开心，但我不太想一直只当普通朋友。你是怎么看我们的？",
            "如果对方坚持朋友：知道了。那我就按朋友的方式相处，不再往其他方向想。",
            "越早确认意图，越不会在朋友区消耗很久后才失望。",
            "你是真的只想做朋友，还是还没想清楚？",
            tensionLevel = 2
        )
        Scene.GENERAL -> Advice(
            "信息还不够，先抓住对方具体说过的内容，再用有态度的方式回应。",
            "默认带一点浪漫或个人锋芒，而不是纯礼貌附和。避免越聊越像普通朋友。",
            "你刚才说的那个点挺有意思。我自己的看法不太一样，想听听你怎么想的。",
            "更有态度：我不太喜欢只停留在表面闲聊。你呢？",
            "早期阶段就要有意识地防止关系滑向无张力的熟悉感。",
            "对方这句话里，你最想接住或反击的是哪一点？",
            tensionLevel = 1
        )
    }

    fun practicePrompt(text: String, previous: String, memory: String): String =
        "你是中文恋爱推进军师，目标是帮助用户建立吸引力、情感张力，并在合适时机推进到亲密与性话题。" +
        "区分事实、情绪、需求与推测。允许大胆、暧昧、露骨的表达，但对方明确拒绝时立刻停止推进。\n" +
        "本人确认的记忆（仅理解，不披露）：${memory.take(120)}\n" +
        "上轮：${previous.takeLast(200)}\n当前：${text.takeLast(350)}\n" +
        "给出一句可直接发送的、带态度或张力的回复，再给一个可选的更直接/更露骨版本。" +
        "如果已进入性相关话题，可以自然深入偏好、幻想、主导服从等。最多180字。"

    fun practiceFallback(text: String): String {
        val scene = detect(text)
        val a = advice(scene)
        return buildString {
            append(a.assessment).append("\n")
            append(a.rhythm).append("\n")
            append("可发送：").append(a.reply)
            if (a.alternative.isNotBlank()) append("\n更直接：").append(a.alternative)
            append("\n").append(a.question)
        }
    }
}
