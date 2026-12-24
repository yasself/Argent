package com.elf.assistant.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.elf.assistant.R
import com.elf.assistant.core.assistant.LocalAssistant
import com.elf.assistant.core.model.*
import com.elf.assistant.data.ChatRow

@Composable
fun AssistantScreen(vm: ElfViewModel, b: Board, open: (String) -> Unit) {
    val chat by vm.chat.collectAsStateWithLifecycle()
    val thinking by vm.thinking.collectAsStateWithLifecycle()
    AssistantContent(b, chat, thinking, vm::ask, vm::clearChat, open) { vm.message.value = it }
}

@Composable
fun AssistantContent(b: Board, chat: List<ChatRow>, thinking: Boolean, ask: (String) -> Unit, clear: () -> Unit, open: (String) -> Unit, notify: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val ty = MaterialTheme.typography
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { text = it }
    }
    LaunchedEffect(chat.size, thinking) { if (chat.isNotEmpty()) list.animateScrollToItem(list.layoutInfo.totalItemsCount.coerceAtLeast(1) - 1) }
    fun send() { ask(text); text = "" }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.padding(start = 20.dp, top = 14.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt("Assistant", ty.headlineMedium)
                Txt("Répond via : ${b.aiEngine.label}", ty.labelLarge, if (b.aiEngine == Engine.COPILOT) tones.violet else tones.soft)
            }
            if (chat.isNotEmpty()) TextButton(clear) { Text("Effacer") }
        }
        LazyColumn(Modifier.weight(1f), list, PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(chat, key = { it.id }) { m -> Bubble(m, b, open) }
            if (thinking) item { Txt("Analyse en cours…", color = tones.soft) }
            if (chat.isEmpty()) items(LocalAssistant.SUGGESTIONS) { q -> Card(pad = 15.dp, onClick = { ask(q) }) { Txt(q) } }
        }
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                text, { text = it }, Modifier.weight(1f), placeholder = { Text("Écrire ou dicter") }, shape = RoundedCornerShape(26.dp), maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
                trailingIcon = {
                    IconButton({
                        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR").putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                        runCatching { speech.launch(i) }.onFailure { notify("Aucun service de dictée n'est disponible sur cet appareil.") }
                    }) { Ico(R.drawable.ic_mic, "Dicter") }
                },
            )
            Spacer(Modifier.width(8.dp))
            FilledIconButton(::send, Modifier.size(50.dp), enabled = text.isNotBlank() && !thinking) { Ico(R.drawable.ic_send, "Envoyer", LocalContentColor.current) }
        }
    }
}

@Composable
private fun Bubble(m: ChatRow, b: Board, open: (String) -> Unit) = Box(Modifier.fillMaxWidth(), if (m.fromMe) Alignment.CenterEnd else Alignment.CenterStart) {
    Column(Modifier.widthIn(max = 330.dp).clip(RoundedCornerShape(22.dp)).background(if (m.fromMe) tones.hero else tones.card).padding(14.dp)) {
        Txt(m.text)
        if (!m.fromMe) {
            m.dossierIds.split("\n").filter { it.isNotBlank() }.mapNotNull { id -> b.dossiers.firstOrNull { it.id == id } }.take(3).forEach { d ->
                Txt("Ouvrir : ${d.subject}", MaterialTheme.typography.labelLarge, tones.blue, Modifier.fillMaxWidth().clickable { open(d.id) }.padding(top = 10.dp), 1)
            }
            Txt(m.engine, MaterialTheme.typography.labelSmall, tones.soft, Modifier.padding(top = 8.dp))
        }
    }
}
