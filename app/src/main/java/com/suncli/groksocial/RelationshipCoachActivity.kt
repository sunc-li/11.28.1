package com.suncli.groksocial

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.suncli.groksocial.ai.RelationshipJournal
import com.suncli.groksocial.ai.RelationshipProfile

class RelationshipCoachActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RelationshipCoachScreen() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RelationshipCoachScreen() {
    val context = LocalContext.current
    var profile by remember { mutableStateOf(RelationshipProfile.load(context)) }
    var contactInput by remember { mutableStateOf(profile.contactName) }
    var activeContact by remember { mutableStateOf(profile.contactName) }
    var draft by remember { mutableStateOf("") }
    var history by remember { mutableStateOf(RelationshipJournal.messages(context, activeContact)) }
    var journalSummary by remember { mutableStateOf(RelationshipJournal.summary(context, activeContact)) }

    LaunchedEffect(Unit) {
        if (activeContact.isNotBlank()) RelationshipJournal.start(context, activeContact)
        history = RelationshipJournal.messages(context, activeContact)
        journalSummary = RelationshipJournal.summary(context, activeContact)
    }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold(topBar = {
            TopAppBar(title = { Text("军师对话 · 关系档案") },
                navigationIcon = { TextButton(onClick = { (context as? RelationshipCoachActivity)?.finish() }) { Text("返回") } })
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(contactInput, { contactInput = it }, label = { Text("联系人昵称") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        if (contactInput.isNotBlank()) {
                            profile = RelationshipProfile.switchContact(context, profile, contactInput.trim())
                            activeContact = profile.contactName
                            contactInput = activeContact
                            RelationshipJournal.start(context, activeContact)
                            history = RelationshipJournal.messages(context, activeContact)
                            journalSummary = RelationshipJournal.summary(context, activeContact)
                        }
                    }, enabled = contactInput.isNotBlank()) { Text("切换/新建档案") }
                    OutlinedButton(onClick = { journalSummary = RelationshipJournal.summary(context, activeContact) }) { Text("刷新档案") }
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("长期关系档案", style = MaterialTheme.typography.titleMedium)
                        Text(journalSummary, style = MaterialTheme.typography.bodySmall)
                        Button(onClick = {
                            RelationshipJournal.confirm(context, activeContact)
                            journalSummary = RelationshipJournal.summary(context, activeContact)
                        }, enabled = activeContact.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                            Text("我已核对以上资料，确认保存")
                        }
                    }
                }
                Text("你可以主动汇报进展。军师会逐步追问缺失资料，并将你的回答保存在本机。", style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(history) { message ->
                        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
                            containerColor = if (message.role == "user") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                        )) {
                            Column(Modifier.padding(12.dp)) {
                                Text(if (message.role == "user") "我" else "军师", style = MaterialTheme.typography.labelMedium)
                                Text(message.text)
                            }
                        }
                    }
                }
                OutlinedTextField(draft, { draft = it }, label = { Text("告诉军师你们的进展、经历或问题") },
                    modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4)
                Button(onClick = {
                    RelationshipJournal.respond(context, activeContact, draft)
                    draft = ""
                    history = RelationshipJournal.messages(context, activeContact)
                    journalSummary = RelationshipJournal.summary(context, activeContact)
                }, enabled = activeContact.isNotBlank() && draft.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                    Text("发送并保存关系进度")
                }
            }
        }
    }
}
