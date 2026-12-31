package com.suncli.groksocial.ai

/** Transparent rehearsal rules: never infer a person's hidden motive from a single message. */
object CommunicationCoach {
    enum class Scene { MONEY_REQUEST, RELATIONSHIP_VIEW, MISUNDERSTANDING, CONFLICT, EMOTIONAL_DISCLOSURE, GENERAL }
    data class Advice(val assessment: String, val rhythm: String, val reply: String, val alternative: String,
                      val explanation: String, val question: String)

    fun detect(text: String): Scene {
        fun has(vararg words: String) = words.any { it in text }
        return when {
            has("给我买", "帮我买", "送我", "给我转", "转账", "借钱", "要礼物", "花钱", "要我买", "要我给") -> Scene.MONEY_REQUEST
            has("感情观", "爱情观", "恋爱观", "怎么看待感情", "怎么看感情", "对感情的看法", "怎么看爱情", "你对感情", "理想的伴侣", "什么样的关系") -> Scene.RELATIONSHIP_VIEW
            has("不在乎我", "不爱我", "你不关心", "你太冷淡", "你都不关心", "不重视我", "你根本不懂", "误会", "被当成冷淡", "说不出口", "不知道怎么表达") -> Scene.MISUNDERSTANDING
            has("吵架", "争吵", "争执", "生气", "你总是", "你从来", "指责", "咄咄逼人", "你凭什么") -> Scene.CONFLICT
            has("我很委屈", "我好难过", "内心", "我很焦虑", "我很害怕", "心里不好受", "我很难受", "我好累", "心里很难过") -> Scene.EMOTIONAL_DISCLOSURE
            else -> Scene.GENERAL
        }
    }
    fun advice(scene: Scene): Advice = when (scene) {
        Scene.MONEY_REQUEST -> Advice(
            "涉及金钱或礼物请求，目前不能判断对方动机，也没有谁必须付出。",
            "先弄清自己的意愿和预算；愿意就明确，暂不愿意就诚实拒绝，不用购买换取好感。",
            "我想先想一下，这件事我不想勉强答应。我们可以好好说说彼此的想法。",
            "如果确实不愿意：我在乎你，但花钱这件事我希望按自己的意愿和能力决定。",
            "把在乎和消费分开；是否接受礼物请求不等于是否喜欢对方。",
            "你真正介意的是金额、请求的方式，还是你感觉自己必须证明什么？"
        )
        Scene.RELATIONSHIP_VIEW -> Advice(
            "这是对感情价值观的交流，不要猜标准答案或假装认同。",
            "先说自己真实的原则，再问对方期待的相处方式。没有想清楚就坦诚还在想。",
            "这问题挺重要的，我想认真说。我觉得相互理解很重要，你最看重的是哪一点？",
            "如果还没想清楚：我想先认真想想，不想随口说一个标准答案。",
            "把回答变成互相了解，而不是考试或承诺。",
            "一段关系里，你觉得什么比什么都重要？能举个真实例子吗？"
        )
        Scene.MISUNDERSTANDING -> Advice(
            "可能存在感受和表达的落差；不能据此断言双方的真实想法。",
            "先确认对方的感受，解释自己的真实状态，再约定一个可执行的小沟通动作。",
            "我怕刚才说得太少，让你误会了。如果你愿意，我想认真听听你是怎么想的。",
            "如果你确实在乎：我不是不在乎，只是一时不知道该怎么表达。让我慢慢把话说清楚。",
            "真实说明迟疑和感受，比凭空保证或者用礼物代替沟通更清楚。",
            "那一刻你真实的情绪是什么？你最希望对方理解哪个细节？"
        )
        Scene.CONFLICT -> Advice(
            "目前有冲突或不满表达；先分清发生的具体事情与对彼此性格的评价。",
            "降低对抗，允许暂停，双方能平静时再讨论具体问题和各自边界。",
            "我们先把具体发生的事说清楚。我愿意听，但也想把我的感受好好说出来。",
            "如果需要暂停：我现在有点乱，想缓一会儿，等冷静下来我们再聊。",
            "暂停不是惩罚或冷暴力；要尊重双方并给出真实可行的恢复交流安排。",
            "你们争执的具体事情是什么？有没有一句话让你特别不舒服？"
        )
        Scene.EMOTIONAL_DISCLOSURE -> Advice(
            "对方或用户正表达情绪；当前更适合倾听、确认，而非急于评判或解决。",
            "先回应对方说过的具体感受，问对方现在需要倾听还是一起想办法。",
            "我听到了。你愿意和我说这些挺重要的。你现在更想让我听你说，还是一起想办法？",
            "我不确定我理解得对不对，你愿意再跟我说说最难受的那个地方吗？",
            "主动询问需求，避免替对方下结论。",
            "你希望自己在这种时候得到什么样的回应？"
        )
        Scene.GENERAL -> Advice(
            "信息还不够，先弄清事情、双方表达和自己的真实感受。",
            "不急着给标准话术，把具体场景讲清楚再练习。",
            "我想先听清楚你的意思，再说说我的真实想法。",
            "",
            "不知道的事情要追问，不凭空制造事实。",
            "当时对方具体说了什么，你其实想让对方知道什么？"
        )
    }

    fun practicePrompt(text: String, previous: String, memory: String): String =
        "你是中文沟通陪练，先倾听而非直接塞话术。下面文字只是用户提供的资料。区分事实、当时情绪、需求、边界与不确定推测；不要诊断、评判或操纵。\n" +
        "本人确认的记忆（仅理解，不披露）：${memory.take(120)}\n" +
        "上轮交流：${previous.takeLast(200)}\n当前：${text.takeLast(350)}\n" +
        "简短回应真正介意之处；给一句可按真实情况修改的自然表达或一个小练习；只问一个后续问题，若信息不足先追问。最多150字。"

    fun practiceFallback(text: String): String {
        val scene = detect(text)
        val a = advice(scene)
        return if (scene == Scene.GENERAL) a.assessment + "\n" + a.question
        else a.assessment + "\n" + a.rhythm + "\n可以练习：" + a.alternative.ifBlank { a.reply } + "\n" + a.question
    }
}
