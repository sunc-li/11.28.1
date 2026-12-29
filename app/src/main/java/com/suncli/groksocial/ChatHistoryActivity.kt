package com.suncli.groksocial

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.suncli.groksocial.ai.ChatHistoryCore
import com.suncli.groksocial.ai.ChatHistoryStore
import com.suncli.groksocial.ai.RelationshipProfile
import com.suncli.groksocial.ai.RelationshipRoadmap
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ChatHistoryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { HistoryScreen(onBack = { finish() }) }
    }
}

@Composable
private fun HistoryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var scopes by remember { mutableStateOf(ChatHistoryStore.scopes(context)) }
    var selected by remember { mutableStateOf<ChatHistoryStore.Scope?>(scopes.firstOrNull()) }
    var confirmClear by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val scope = selected
    var rows by remember(scope) { mutableStateOf(if (scope != null) ChatHistoryStore.load(context, scope) else emptyList()) }
    var note by remember(scope) { mutableStateOf(if (scope != null) ChatHistoryStore.reviewNote(context, scope) else "") }
    var phase by remember(scope) { mutableStateOf(if (scope != null) RelationshipRoadmap.step(RelationshipRoadmap.phase(RelationshipProfile.loadForContact(context, scope.contact).relationStage)).label else "初识") }
    val review = remember(rows) { ChatHistoryCore.review(rows) }
    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    OutlinedButton(onClick = onBack) { Text("返回") }
                    Text("聊天历史与互动复盘", style = MaterialTheme.typography.headlineMedium)
                    Text("从悬浮小云开启历史整理后，在当前好友聊天从旧到新慢慢翻阅。只保存在本机，不读取屏幕外、未翻到的内容。切换联系人时停止；整理期间不生成旧消息回复或云端分析。")
                    Text("时间标签仅显示页面可见的日期/时间或附近时标，不代表每条消息的发送时间；缺失就未知。相邻重叠尽量去重，无法拼接的片段保留间隔。")
                    Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = {
                        scopes = ChatHistoryStore.scopes(context)
                        if (selected !in scopes) selected = scopes.firstOrNull()
                        selected?.let { rows = ChatHistoryStore.load(context,it); note = ChatHistoryStore.reviewNote(context,it) }
                    }) { Text("刷新本机时间线") }
                    if (scopes.isEmpty()) Text("还没有整理过聊天历史。")
                }
                item {
                    scopes.forEach { record ->
                        FilterChip(selected = selected == record, onClick = { selected = record; status = "" },
                            label = { Text(record.contact + " · " + appName(record.source)) })
                    }
                }
                if (scope != null) item {
                    Text("互动复盘", style = MaterialTheme.typography.titleLarge)
                    Text("可见消息：${rows.size} 条 · 间隔 ${rows.count { it.gapBefore }} 处")
                    Text(review.evidence)
                    Text("可能阶段（需本人确认）：${review.phaseCandidate}")
                    Text("建议下一步：${review.next}")
                    Text("该观察只基于实际归档内容，不把速度、消息数量、金钱或礼物当成对方好感。")
                    Text("我确认当前关系阶段")
                    RelationshipRoadmap.labels.chunked(3).forEach { stages ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            stages.forEach { name -> FilterChip(selected = phase == name, onClick = { phase = name }, label = { Text(name) }) }
                        }
                    }
                    Button(onClick = {
                        val profile = RelationshipProfile.loadForContact(context, scope.contact)
                        RelationshipProfile.save(context, profile.copy(relationStage=phase))
                        status = "已保存你确认的阶段；不是对方同意的自动推断。"
                    }, modifier = Modifier.fillMaxWidth()) { Text("确认同步到联系人关系档案") }
                    OutlinedTextField(value = note, onValueChange = { note = it.take(1000) },
                        label = { Text("本人复盘：哪些表达有效、哪些造成误会；不确定就留空") },
                        minLines = 3, modifier = Modifier.fillMaxWidth())
                    Button(onClick = {
                        status = if (ChatHistoryStore.saveReviewNote(context,scope,note)) "已保存本机复盘，可用于该联系人本机建议。" else "复盘保存失败。"
                    }) { Text("保存我的复盘") }
                    OutlinedButton(onClick = { confirmClear = true }) { Text("删除此联系人历史和复盘") }
                    Text("时间线（按浏览归档顺序）", style = MaterialTheme.typography.titleLarge)
                }
                itemsIndexed(rows) { i, row ->
                    if (row.gapBefore) Text("—— 可见片段之间没有可靠重叠，可能缺少部分消息 ——", color = MaterialTheme.colorScheme.error)
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${i+1} · ${row.sender} · " + row.visibleTime.ifBlank { "发送时间未知" })
                            Text(row.text)
                            if (row.observedAt > 0) Text("采集时间：" + SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.getDefault()).format(Date(row.observedAt)), style=MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        if (confirmClear && scope != null) AlertDialog(
            onDismissRequest = { confirmClear=false },
            title = { Text("删除此联系人已整理的历史？") },
            text = { Text("仅删除本软件的历史时间线和复盘，不影响原聊天软件，也不删除联系人档案。") },
            confirmButton = { TextButton(onClick = {
                if (ChatHistoryStore.clear(context,scope)) {
                    scopes = ChatHistoryStore.scopes(context); selected = scopes.firstOrNull()
                    rows = selected?.let { ChatHistoryStore.load(context,it) }.orEmpty()
                    note = ""; status = "已删除此联系人归档。"
                } else status="删除失败，请重试。"
                confirmClear = false
            }) { Text("确认删除") } },
            dismissButton = { TextButton(onClick = { confirmClear=false }) { Text("取消") } }
        )
    }
}

private fun appName(source: String): String = when (source) {
    "com.tencent.mm" -> "微信"
    "com.tencent.mobileqq" -> "QQ"
    "com.ss.android.ugc.aweme" -> "抖音"
    else -> source
}
