package com.suncli.groksocial.accessibility

/**
 * Explicit allow-list for chat applications whose accessibility trees are adapted.
 * Keep package matching separate from message parsing so platform support can be
 * tested and extended without broadening capture to unrelated apps.
 */
enum class ChatAppAdapter(
    val displayName: String,
    val packageNames: Set<String>
) {
    WECHAT("微信", setOf("com.tencent.mm")),
    QQ("QQ", setOf("com.tencent.mobileqq", "com.tencent.tim")),
    DOUYIN("抖音", setOf("com.ss.android.ugc.aweme", "com.ss.android.ugc.aweme.lite"));

    companion object {
        fun resolve(packageName: String): ChatAppAdapter? =
            values().firstOrNull { packageName in it.packageNames }
    }
}
