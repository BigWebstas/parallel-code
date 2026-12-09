package com.parallelcode.phone

import org.json.JSONObject

/** The longest prompt the desktop's cloud route accepts: it becomes one command-line argument. */
internal const val MAX_CLOUD_PROMPT_LENGTH = 8_000

/** Uncommitted changes in the task worktree that a push would leave behind unless committed first. */
data class CloudUncommitted(
    val count: Int,
    val untracked: Int = 0,
    val paths: List<String> = emptyList(),
)

/** Prompts tailored for whether uncommitted changes will be committed or left behind. */
data class CloudPrompts(
    val committing: String,
    val leavingBehind: String,
)

/**
 * Whether a task can continue in a claude.ai cloud session. When it can, [prompt] is the
 * desktop's default, [canPush] says whether its branch can be pushed first, [uncommitted] lists
 * changes the push would leave behind, [prompts] switches the default prompt with the commit
 * choice, and [sessionUrl] points to the task's last cloud session; otherwise [reason] says why not.
 */
data class CloudHandoff(
    val available: Boolean,
    val prompt: String = "",
    val branchName: String = "",
    val canPush: Boolean = false,
    val uncommitted: CloudUncommitted? = null,
    val prompts: CloudPrompts? = null,
    val sessionUrl: String? = null,
    val reason: String = "",
)

/**
 * "3 uncommitted changed files (a.ts, b.ts, …), 1 of them new": what a WIP commit would
 * take along. New files are called out because the push publishes them too.
 */
internal fun uncommittedLabel(changes: CloudUncommitted): String {
    val noun = if (changes.count == 1) "changed file" else "changed files"
    val more = if (changes.count > changes.paths.size) ", …" else ""
    val fileList = if (changes.paths.isNotEmpty()) " (${changes.paths.joinToString(", ")}$more)" else ""
    val fresh = when {
        changes.untracked <= 0 -> ""
        changes.untracked == changes.count -> if (changes.count == 1) ", a new file" else ", all new"
        else -> ", ${changes.untracked} of them new"
    }
    return "${changes.count} uncommitted $noun$fileList$fresh"
}

/** Desktop default for the commit checkbox: checked only when no new (untracked) files would be published. */
internal fun defaultCloudCommit(uncommitted: CloudUncommitted?): Boolean =
    (uncommitted?.untracked ?: 0) == 0

/** Default prompt matching the current push + commit selection until the user edits the field. */
internal fun defaultCloudPrompt(handoff: CloudHandoff, push: Boolean, commit: Boolean): String {
    val prompts = handoff.prompts ?: return handoff.prompt
    val hasUncommitted = (handoff.uncommitted?.count ?: 0) > 0
    if (!hasUncommitted) return handoff.prompt
    return if (handoff.canPush && push && commit) prompts.committing else prompts.leavingBehind
}

/** The desktop's cloud route answer; anything unrecognised reads as unavailable. */
internal fun parseCloudHandoff(json: JSONObject): CloudHandoff =
    if (json.optBoolean("available", false)) {
        val uncommittedJson = json.optJSONObject("uncommitted")
        val uncommitted = uncommittedJson?.let { obj ->
            val count = obj.optInt("count", 0)
            if (count > 0) {
                val pathsJson = obj.optJSONArray("paths")
                val paths = if (pathsJson != null) {
                    List(pathsJson.length()) { pathsJson.optString(it) }.filter { it.isNotEmpty() }
                } else {
                    emptyList()
                }
                CloudUncommitted(
                    count = count,
                    untracked = obj.optInt("untracked", 0).coerceAtLeast(0),
                    paths = paths,
                )
            } else {
                null
            }
        }
        val promptsJson = json.optJSONObject("prompts")
        val prompts = promptsJson?.let { obj ->
            val committing = obj.optString("committing").take(MAX_CLOUD_PROMPT_LENGTH)
            val leavingBehind = obj.optString("leavingBehind").take(MAX_CLOUD_PROMPT_LENGTH)
            if (committing.isNotBlank() && leavingBehind.isNotBlank()) {
                CloudPrompts(committing = committing, leavingBehind = leavingBehind)
            } else {
                null
            }
        }
        val sessionUrl = json.optString("sessionUrl").trim().takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        }
        CloudHandoff(
            available = true,
            prompt = json.optString("prompt").take(MAX_CLOUD_PROMPT_LENGTH),
            branchName = json.optString("branchName"),
            canPush = json.optBoolean("canPush", false),
            uncommitted = uncommitted,
            prompts = prompts,
            sessionUrl = sessionUrl,
        )
    } else {
        CloudHandoff(
            available = false,
            reason = json.optString("reason").ifBlank { "This task cannot continue in the cloud." },
        )
    }
