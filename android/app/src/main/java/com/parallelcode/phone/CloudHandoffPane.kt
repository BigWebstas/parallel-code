package com.parallelcode.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * "Continue in cloud" from the phone, as the desktop dialog runs it: the desktop's default prompt
 * in an editable field, the push-first option, optional commit of uncommitted changes, and a link
 * to the task's last cloud session. The desktop pushes, then runs the cloud session in a terminal
 * of the task that this app cannot show, so it says where to follow it.
 */
@Composable
internal fun CloudHandoffDialog(taskId: String, client: PhoneClient, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    var handoff by remember { mutableStateOf<CloudHandoff?>(null) }
    // Saved across rotation: null until the user edits, so toggling commit updates the default prompt.
    var editedPrompt by rememberSaveable { mutableStateOf<String?>(null) }
    var push by rememberSaveable { mutableStateOf(true) }
    // Null until the user picks: uses the desktop default, which leaves new files out.
    var commitChoice by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var started by rememberSaveable { mutableStateOf(false) }
    // Set while a start is sent. Still set but no longer busy means a rotation dropped the reply:
    // the desktop may already be starting the session, so Start is not offered again.
    var requested by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun load(isRefresh: Boolean) {
        if (isRefresh) refreshing = true else loading = true
        try {
            handoff = client.fetchCloudHandoff(taskId)
        } catch (e: ApiException) {
            // A reload after a failed start keeps the form built from the previous facts.
            if (!isRefresh || handoff == null) {
                error =
                    if (e.status == 403 || e.status == 404) {
                        "Update Parallel Code on your computer to continue in the cloud from here."
                    } else {
                        e.message
                    }
            }
        } finally {
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(taskId) { load(isRefresh = false) }

    val interrupted = requested && !busy && !started
    val ready = handoff?.takeIf { it.available && !started && !interrupted }
    val uncommitted = ready?.takeIf { it.canPush && push }?.uncommitted?.takeIf { it.count > 0 }
    val commit = commitChoice ?: defaultCloudCommit(ready?.uncommitted)
    val prompt = editedPrompt ?: ready?.let { defaultCloudPrompt(it, push, commit) }.orEmpty()

    fun start() {
        val info = ready ?: return
        busy = true
        requested = true
        error = null
        scope.launch {
            try {
                client.startCloudHandoff(
                    taskId = taskId,
                    prompt = prompt,
                    push = info.canPush && push,
                    commit = uncommitted != null && commit,
                )
                started = true
            } catch (e: ApiException) {
                requested = false
                error = e.message
                // The desktop may have found new files or committed after all: refresh facts and
                // reset commit back to its safe default.
                commitChoice = null
                load(isRefresh = true)
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        title = { Text("Continue in cloud") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val current = handoff
                when {
                    loading -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                    interrupted -> Text(
                        "Your computer may already be starting this cloud session. Check the Claude app " +
                            "or claude.ai/code before starting another.",
                    )
                    started -> Text(
                        "The cloud session is starting on your computer. Follow it in the Claude app " +
                            "or on claude.ai/code. The local agent keeps running.",
                    )
                    current != null && !current.available -> Text(current.reason)
                    current != null -> {
                        Text(
                            "Starts a Claude Code session on claude.ai from ${current.branchName}. When it " +
                                "clones from GitHub, only pushed commits reach it. Without a remote or the " +
                                "Claude GitHub App, Claude Code uploads the local repository instead, including " +
                                "uncommitted changes to tracked files. The local agent keeps running.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppTheme.extra.textMuted,
                        )
                        OutlinedTextField(
                            value = prompt,
                            onValueChange = { editedPrompt = it.take(MAX_CLOUD_PROMPT_LENGTH) },
                            enabled = !busy,
                            label = { Text("Prompt for the cloud session") },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 280.dp),
                            textStyle = MaterialTheme.typography.bodySmall,
                        )
                        if (current.canPush) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !busy) { push = !push },
                            ) {
                                Checkbox(checked = push, onCheckedChange = { push = it }, enabled = !busy)
                                Text(
                                    "Push ${current.branchName} to origin first",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        uncommitted?.let { changes ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !busy) { commitChoice = !commit },
                            ) {
                                Checkbox(checked = commit, onCheckedChange = { commitChoice = it }, enabled = !busy)
                                Text(
                                    "Commit ${uncommittedLabel(changes)} first",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        current.sessionUrl?.let { url ->
                            Text(
                                "Open the last cloud session",
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.bodySmall,
                                textDecoration = TextDecoration.Underline,
                                modifier = Modifier
                                    .clickable { runCatching { uriHandler.openUri(url) } }
                                    .padding(vertical = 2.dp),
                            )
                        }
                    }
                }
                error?.let {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(AppTheme.extra.warningBannerBg)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(it, color = AppTheme.extra.warningText)
                    }
                }
            }
        },
        confirmButton = {
            if (ready != null) {
                TextButton(onClick = ::start, enabled = !busy && !refreshing && prompt.isNotBlank()) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Start cloud session", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(if (ready != null) "Cancel" else if (started) "Done" else "Close")
            }
        },
    )
}
