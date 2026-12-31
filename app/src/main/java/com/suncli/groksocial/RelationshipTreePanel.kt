package com.suncli.groksocial

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.suncli.groksocial.ai.RelationshipRoadmap
import com.suncli.groksocial.ai.RelationshipTree
import com.suncli.groksocial.ai.RelationshipProgressStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RelationshipTreePanel(contact: String, confirmedStage: String) {
    val context = LocalContext.current
    var selected by remember(contact, confirmedStage) { mutableStateOf(RelationshipRoadmap.phase(confirmedStage)) }
    var confirmed by remember(contact) { mutableStateOf(RelationshipProgressStore.load(context, contact)) }
    var expandedBranch by remember(contact) { mutableStateOf("") }
    var feedback by remember(contact) { mutableStateOf("") }
    val stage = RelationshipRoadmap.step(selected)
    Text("恋爱关系手册 · 进度树", style = MaterialTheme.typography.titleLarge)
    Text("总纲：先认识彼此，真实表达意图，双方愿意才进入下一阶段；修复和退出随时可以发生。讨论进度不是对方好感评分。")
    Text("当前联系人：${contact.ifBlank { "请先选择联系人" }}；当前确认阶段：${RelationshipRoadmap.step(RelationshipRoadmap.phase(confirmedStage)).label}")
    RelationshipRoadmap.Phase.entries.forEach { phase ->
        val nodes = RelationshipTree.forPhase(phase)
        val visited = nodes.count { it.id in confirmed }
        OutlinedButton(onClick = { selected = phase; expandedBranch = "" }, modifier = Modifier.fillMaxWidth()) {
            Text(RelationshipRoadmap.step(phase).label + " · 已聊清 $visited/${nodes.size}" + if (phase == selected) " · 查看中" else "")
        }
    }
    Text(stage.label + "：目标与分支", style = MaterialTheme.typography.titleMedium)
    Text(stage.goal)
    if (contact.isBlank()) Text("可以查看手册；选择联系人后才能记下讨论进度。")
    if (feedback.isNotBlank()) Text(feedback)
    RelationshipTree.forPhase(selected).forEach { branch ->
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Checkbox(checked = branch.id in confirmed, enabled = contact.isNotBlank(), onCheckedChange = {
                        runCatching { RelationshipProgressStore.mark(context, contact, branch.id, it) }
                            .onSuccess { values -> confirmed = values; feedback = "已更新本机讨论记录。不是确认对方同意。" }
                            .onFailure { feedback = "保存失败，请重试。" }
                    })
                    TextButton(onClick = { expandedBranch = if (expandedBranch == branch.id) "" else branch.id }) { Text(branch.title) }
                }
                if (expandedBranch == branch.id) {
                    Text("要了解：${branch.question}")
                    Text("表达参考：${branch.reply}")
                    Text("下一步：${branch.next}")
                    val at = RelationshipProgressStore.confirmedAt(context, contact, branch.id)
                    if (at > 0L) Text("本人确认时间：" + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(at)))
                }
            }
        }
    }
    Text("进入下一阶段：${stage.advanceWhen}")
    Text("价值：双方更清楚彼此的真实意愿和感受，减少误解、单向猜测和不必要的付出。")
}
