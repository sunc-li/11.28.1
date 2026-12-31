package com.suncli.groksocial.v2

import android.app.*
import android.os.Bundle
import android.content.*
import android.graphics.Color
import android.widget.*
import android.view.View
import kotlinx.coroutines.*
import org.json.JSONObject
import com.suncli.groksocial.ai.*

class StudioActivity:Activity() {
    private val work=CoroutineScope(SupervisorJob()+Dispatchers.Main)
    private var inference: Job? = null
    private lateinit var body:LinearLayout
    private val db get()=Cards.db(this)
    private val green=Color.rgb(20,83,70)
    private fun dp(n:Int)=(resources.displayMetrics.density*n).toInt()
    private fun add(v:View){body.addView(v,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(7)})}
    private fun label(s:String,size:Int=15){add(TextView(this).apply{text=s;textSize=size.toFloat();setTextColor(green);setPadding(0,dp(6),0,dp(3))})}
    private fun btn(s:String,run:()->Unit){add(Button(this).apply{text=s;isAllCaps=false;setTextColor(Color.WHITE);backgroundTintList=android.content.res.ColorStateList.valueOf(green);setOnClickListener{run()}})}
    private fun field(title:String,value:String=""):EditText {
        label(title)
        return EditText(this).apply {setText(value);setTextColor(Color.BLACK);textSize=16f;maxLines=6;add(this)}
    }
    private fun choice(title:String,items:List<String>,idx:Int):Spinner{
        label(title)
        return Spinner(this).apply{adapter=ArrayAdapter(this@StudioActivity,android.R.layout.simple_spinner_dropdown_item,items);setSelection(idx.coerceIn(items.indices));add(this)}
    }
    private fun toggle(title:String,on:Boolean)=CheckBox(this).apply{text=title;isChecked=on;setTextColor(green);add(this)}
    private fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_SHORT).show()
    private fun copy(s:String){(getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("恋语",s));toast("已复制")}
    private fun page(title:String){
        inference?.cancel()
        body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(19),dp(42),dp(19),dp(50))}
        setContentView(ScrollView(this).apply{setBackgroundColor(Color.rgb(245,248,244));addView(body)})
        label(title,24)
        if(title!="恋语工作台")btn("返回工作台"){home()}
    }
    override fun onCreate(b:Bundle?){super.onCreate(b);window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        if(intent.hasExtra("single"))practice() else if(intent.getBooleanExtra("new",false)) edit(JSONObject().put("name",intent.getStringExtra("name")).put("platform",intent.getStringExtra("platform"))) else home()
    }
    private fun home(){
        Cards.prune(this)
        page("恋语工作台")
        label("今日 · "+Cards.mood(this)+"　/　"+Guidance.levels[db.getInt("scale",1)]+"　/　"+Cards.all(this).size+" 位联系人")
        btn("粘贴聊天 · 离线回复 / 练习"){practice()}
        btn("今日心态 · 尺度 · 隐私"){settings()}
        btn("读屏诊断与报告"){diagnostic()}
        btn("新建独立资料卡"){edit(JSONObject())}
        label("对象与复盘",19)
        label("同名对象请加备注。回到聊天后，在小云中点「绑定」选择资料卡。未选择时只用临时上下文。")
        Cards.all(this).forEach{a->btn(a.optString("name")+" · "+a.optString("alias")+"  /  "+Guidance.stages[a.optInt("stage")]){edit(a)}}
        btn("返回首页"){finish()}
    }
    private fun diagnostic(){
        page("读屏诊断")
        label(Cards.diagnostic(this));label(livePrefs().getString("capture_state","等待开启").orEmpty())
        val report=TextView(this).apply { setTextColor(green); textSize=16f }
        btn("本地模型自检 · 使用模拟消息") {
            if(inference?.isActive==true)return@btn
            if(!LocalModelRuntime.isReady){report.text=LocalModelRuntime.state.value.message;return@btn}
            report.text="正在离线生成，测试问题为「晚饭想吃火锅吗？」"
            inference=work.launch {
                try {
                    val start=android.os.SystemClock.elapsedRealtime()
                    val output=withTimeoutOrNull(45000L){
                        LocalModelRuntime.generate("对方：晚饭想吃火锅吗？请用中文给一句简短回复。","test-"+start)
                    }
                    ensureActive()
                    report.text=if(output.isNullOrBlank()) "本次推理没有返回文字或超时" else
                        "本机模型实际输出（"+(android.os.SystemClock.elapsedRealtime()-start)+" 毫秒）\n"+output.take(350)
                }catch(e:CancellationException){throw e}
                catch(e:Exception){report.text="推理失败 · "+e.javaClass.simpleName}
            }
        }
        add(report)
        btn("刷新"){diagnostic()};btn("复制无原文诊断报告"){copy(Cards.diagnostic(this))}
    }
    private fun settings(){
        page("辅助偏好")
        val moods=listOf("自然","简短","轻松","认真")
        val mood=choice("今天想怎么聊",moods,moods.indexOf(Cards.mood(this)))
        val scale=choice("表达尺度",Guidance.levels,db.getInt("scale",1))
        val intimacy=toggle("允许非露骨亲密建议（仍需资料卡确认）",db.getBoolean("intimacy",true))
        val risk=toggle("消费与诈骗风险提醒",db.getBoolean("risk",true))
        val compact=toggle("极简悬浮窗 · 只看首选",db.getBoolean("compact",false))
        val cloud=toggle("允许 DeepSeek 附带关系阶段和风格摘要",db.getBoolean("share",false))
        label("云端另需首页开启。默认仅发送最近 12 条消息，不含标题。风险、拒绝与亲密专用建议留在本机。")
        val cacheDays=choice("已绑定对象的最近 12 条消息缓存",listOf("不缓存","7 天","30 天"),listOf(0,7,30).indexOf(db.getInt("days",0)))
        val cap=choice("每天最多自动请求次数",listOf("0","5","10","20","50"),listOf(0,5,10,20,50).indexOf(db.getInt("cap",10)))
        btn("保存偏好"){
            db.edit().putInt("days",listOf(0,7,30)[cacheDays.selectedItemPosition]).putString("mood"+Cards.day(),moods[mood.selectedItemPosition]).putInt("scale",scale.selectedItemPosition)
                .putBoolean("intimacy",intimacy.isChecked).putBoolean("risk",risk.isChecked).putBoolean("compact",compact.isChecked)
                .putBoolean("share",cloud.isChecked).putInt("cap",listOf(0,5,10,20,50)[cap.selectedItemPosition]).apply()
            home()
        }
        label("实时文本默认只在内存使用，开启缓存后按对象保存最近窗口，打开工作台清理过期项。你主动整理的历史与资料另存。清除应用数据不会删除已导出的外部文件。")
        btn("清空全部应用数据…"){
            AlertDialog.Builder(this).setMessage("将删除全部资料、密钥、设置和已导入的模型，并退出应用。无法撤销。")
                .setNegativeButton("取消",null).setPositiveButton("删除全部"){_,_->(getSystemService(ACTIVITY_SERVICE) as ActivityManager).clearApplicationUserData()}.show()
        }
    }
    private val packages=listOf("com.tencent.mm","com.tencent.mobileqq","com.ss.android.ugc.aweme","com.tencent.tim")
    private fun edit(a:JSONObject) {
        page("关系资料卡")
        val platforms=packages+listOf(a.optString("platform")).filter{it.isNotBlank() && it !in packages}
        val platform=choice("平台",listOf("微信","QQ","抖音","TIM")+platforms.drop(4),platforms.indexOf(a.optString("platform")))
        val name=field("会话标题 · 与聊天页一致",a.optString("name"))
        val alias=field("备注 · 用于区分同名对象",a.optString("alias"))
        val stage=choice("关系阶段",Guidance.stages,a.optInt("stage"))
        val limit=choice("这个对象的尺度上限",Guidance.levels,a.optInt("limit",2))
        val adult=toggle("我确认双方均已成年",a.optBoolean("adult"))
        val single=toggle("这是双方单聊",a.optBoolean("private"))
        val paused=toggle("暂停升温 · 对方回避后保持开启",a.optBoolean("paused"))
        val interests=field("兴趣 / 下次可聊的话题",a.optString("interests"))
        val style=field("表达习惯和边界",a.optString("style"))
        val summary=field("最近进展 / 待续话题",a.optString("summary"))
        val note=field("添加时间线备注")
        val types=listOf("未记录","已尝试升温","对方接受","对方回避","消费提醒","普通互动")
        val event=choice("本次互动结果 · 手动确认",types,0)
        btn("保存资料卡"){
            val title=name.text.toString().trim()
            if(title.isBlank()){toast("请填写聊天标题");return@btn}
            val old=a.optInt("stage")
            a.put("name",title).put("alias",alias.text.toString()).put("platform",platforms[platform.selectedItemPosition])
                .put("stage",stage.selectedItemPosition).put("limit",limit.selectedItemPosition).put("private",single.isChecked)
                .put("adult",adult.isChecked).put("paused",paused.isChecked||event.selectedItemPosition==3)
                .put("interests",interests.text.toString()).put("style",style.text.toString()).put("summary",summary.text.toString())
            val log=listOfNotNull(if(old!=a.optInt("stage")) "阶段："+Guidance.stages[a.optInt("stage")] else null,
                types[event.selectedItemPosition].takeUnless{it=="未记录"},note.text.toString().takeIf{it.isNotBlank()}).joinToString(" · ")
            if(log.isBlank()) Cards.save(this,a) else Cards.event(this,a,log)
            toast("已保存");home()
        }
        label("复盘 · 复制 "+a.optInt("复制")+" 次 / 标记有帮助 "+a.optInt("有帮助")+" 次。复制不代表已发送。")
        label(a.optString("timeline").ifBlank{"暂无时间线"})
        if(a.has("id")){
            Cards.prune(this)
            val cached=Cards.cache(this).getString(a.getString("id"),"").orEmpty()
            if(cached.isNotEmpty())label("上次缓存（仅复盘）\n"+cached)

            btn("复制资料摘要"){copy(listOf(a.optString("name"),Guidance.stages[a.optInt("stage")],a.optString("interests"),a.optString("style"),a.optString("summary"),a.optString("timeline")).joinToString("\n"))}
            btn("删除此卡和时间线…"){AlertDialog.Builder(this).setMessage("删除此资料卡、反馈和时间线？旧版手动整理的历史需在历史页另删。").setNegativeButton("取消",null).setPositiveButton("删除"){_,_->
                val id=a.getString("id")
                Cards.cache(this).edit().remove(id).remove("time."+id).apply()
                ChatHistoryStore.clear(this,ChatHistoryStore.Scope(a.optString("platform"),id))
                db.edit().remove("card."+a.getString("id")).apply();Cards.bind("");home()
            }.show()}
        }
    }
    private fun practice(){
        page("离线回复与复盘")
        val cards=Cards.all(this)
        val selected=choice("选择对象",listOf("临时会话")+cards.map{it.optString("name")+" · "+it.optString("alias")},0)
        val input=field("每行写「我：」或「对方：」。无前缀的单句视作对方发言。")
        val captured=intent.getStringExtra("single")
        if(captured!=null){input.setText("对方："+captured.replace("\n"," "));intent.removeExtra("single")}
        val draft=field("我的草稿（可选）")
        val result=TextView(this).apply{setTextColor(green);textSize=17f}
        var option=""
        val analyzeIndex=body.childCount
        btn("本地分析"){
            inference?.cancel()
            val index=selected.selectedItemPosition
            val a=cards.getOrNull(index-1)?:JSONObject()
            val lines=input.text.toString().trim().lines().filter{it.isNotBlank()}.takeLast(40).map{line->
                val v=line.replaceFirst(Regex("^(我|对方|未知):"),"$1：")
                if(v.startsWith("我：")||v.startsWith("对方：")||v.startsWith("未知："))v else "对方："+v
            }
            if(lines.isEmpty()){result.text="先粘贴一条消息";option="";return@btn}
            val transcript=(if(a.has("id")) "[当前聊天对象] "+a.getString("id")+"\n" else "")+lines.joinToString("\n")
            val special=Guidance.decide(lines,Cards.options(this@StudioActivity,a))
            inference=work.launch {
                val raw=special?.display() ?:LocalAiEngine.analyze(this@StudioActivity,transcript,false)
                option=CoachReplyContract.replyOptions(raw).firstOrNull().orEmpty()
                val own=draft.text.toString()
                result.text=raw+when{own.isBlank()->"";own.length>60->"\n草稿偏长，可以只留最重要的一件事。";own.count{it=='？'||it=='?'}>1->"\n有多个问题，留一个更容易接。";else->"\n草稿简短，再核对是否回应了对方最后一句。"}
                if(special==null && lines.last().startsWith("对方：") && LocalModelRuntime.isReady){
                    val improved=withTimeoutOrNull(25000L){LocalAiEngine.analyze(this@StudioActivity,transcript,true)}
                    ensureActive()
                    if(index==selected.selectedItemPosition && improved!=null && improved.startsWith("【本地大模型")){
                        option=CoachReplyContract.replyOptions(improved).firstOrNull().orEmpty()
                        result.text=improved+result.text.toString().removePrefix(raw)
                    }
                }
            }
        }
        selected.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{
            var last=0
            override fun onItemSelected(parent:AdapterView<*>?,v:View?,pos:Int,id:Long){
                if(pos!=last){inference?.cancel();option="";result.text="";last=pos}
            }
            override fun onNothingSelected(parent:AdapterView<*>?) {}
        }
        input.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){inference?.cancel();option="";result.text=""}
            override fun afterTextChanged(s:android.text.Editable?){}
        })
        btn("复制首选"){if(option.isNotBlank())copy(option) else toast("暂无可复制建议")}
        add(result)
        if(captured!=null)body.getChildAt(analyzeIndex).performClick()
    }
    override fun onDestroy(){work.cancel();super.onDestroy()}
}
