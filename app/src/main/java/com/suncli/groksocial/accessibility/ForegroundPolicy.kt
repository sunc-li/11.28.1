package com.suncli.groksocial.accessibility

/** Only the front application can be a candidate. Never scan down the application stack. */
object ForegroundPolicy {
    enum class Active { SAME, IME, OWN_OVERLAY, SYSTEM_BAR, NONE, CONFLICT }
    data class Evidence(
        val appCount:Int, val visible:Boolean, val focused:Boolean, val active:Boolean,
        val owner:Active, val hasRoot:Boolean, val sameRoot:Boolean, val blocked:Boolean,
        val conflict:Boolean=false
    )
    fun decide(e:Evidence):String=when {
        e.appCount==0 -> "no-app"
        e.blocked -> "panel"
        !e.visible -> "bounds"
        e.conflict || e.owner==Active.CONFLICT -> "conflict"
        !e.focused && !(e.active && e.owner==Active.SAME) -> "no-focus"
        e.sameRoot && e.owner==Active.SAME -> "active"
        e.hasRoot -> "top"
        else -> "no-root"
    }
    fun permitted(pkg:String,own:String,manual:Boolean):Boolean =
        pkg.isNotBlank() && pkg!=own && pkg!="android" && pkg!="com.android.systemui" &&
        !pkg.contains("permissioncontroller",true) && !pkg.contains("inputmethod",true) &&
        !pkg.contains("keyboard",true) && (ChatAppAdapter.resolve(pkg)!=null || manual)
}

/** All entries are structural codes only. Preserve the last meaningful attempt when opening diagnostics. */
object CaptureTrace {
    @Volatile var panelId=-1
    @Volatile var current="尚未检测"
    @Volatile var attempt="无"
    @Volatile var frame="未请求"
    @Volatile var page="未判断"
    @Volatile var keyboard=false
    @Volatile var nodes=0
    fun record(code:String,remember:Boolean){
        current=code
        if(remember)attempt=code
    }
    fun summary()="当前 $current\n最近前台 $attempt\n页面 $page · 检查节点 $nodes · 输入法窗口 $keyboard\n单帧 $frame"
}
