package com.parallelcode.phone

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

// Mirrors AgentChatState in electron/shared/agent-chat-types.ts and helpers in
// electron/shared/chat-messages.ts.

data class ChatDiff(val path: String, val diff: String, val added: Int, val removed: Int)

data class ChatActivity(
    val type: String,
    val label: String,
    val status: String,
    val command: String?,
    val exitCode: Int? = null,
    val files: List<String> = emptyList(),
    val diffs: List<ChatDiff> = emptyList(),
)

data class ChatItem(val id: String, val kind: String, val text: String, val activity: ChatActivity?)

data class ChatOption(val label: String, val description: String)

data class ChatQuestion(
    val id: String,
    val question: String,
    val isSecret: Boolean,
    val multiSelect: Boolean,
    val options: List<ChatOption>,
)

/** One file's proposed change: unified-diff lines, and the counts for the whole change. */
data class ChatDiff(val path: String, val diff: String, val added: Int, val removed: Int)

/** [id] keeps the desktop's type (string or number): the respond action must send it back as is. */
data class ChatRequest(
    val id: Any,
    val kind: String,
    val text: String,
    val action: String?,
    val details: String?,
    val questions: List<ChatQuestion>,
    val defaultToNo: Boolean,
    val canAlwaysAllow: Boolean,
    val alwaysAllowNote: String?,
    val diffs: List<ChatDiff>,
)

/** A model the running chat can switch to, with the reasoning levels it accepts (none for some). */
data class ChatModel(
    val model: String,
    val displayName: String,
    val defaultReasoningEffort: String?,
    val reasoningEfforts: List<String>,
)

data class ChatPlanStep(val step: String, val status: String)

data class ChatContextUsage(val usedTokens: Int, val maxTokens: Int) {
    /** Share of the context window currently filled (0f..1f+). */
    val share: Float get() = usedTokens.toFloat() / maxTokens.toFloat()
    val percent: Int get() = (share * 100f).roundToInt()
}

/** [models] is empty when the chat or an older desktop reports no choices. */
data class ChatState(
    val status: String,
    val model: String?,
    val reasoningEffort: String? = null,
    val models: List<ChatModel> = emptyList(),
    val items: List<ChatItem>,
    val requests: List<ChatRequest>,
    val error: String?,
    val modelsError: String? = null,
    val startedAt: Long? = null,
    val interrupted: Boolean = false,
    val contextUsage: ChatContextUsage? = null,
    val plan: List<ChatPlanStep> = emptyList(),
    val permissionMode: String? = null,
    val permissionNote: String? = null,
) {
    /** The entry for the model the next message would use, if the desktop lists it. */
    val selectedModel: ChatModel? get() = models.find { it.model == model }

    /** The level the next message would use: the explicit choice, else the model's own default. */
    val effectiveReasoningEffort: String? get() = reasoningEffort ?: selectedModel?.defaultReasoningEffort
}

/** The catalog entry for the model the next message would use, if known. */
fun selectedChatModel(state: ChatState): ChatModel? = state.selectedModel

/** Effort the next message would use: the explicit choice, else the model's default. */
fun effectiveReasoningEffort(state: ChatState): String? = state.effectiveReasoningEffort

/** Display form of a reasoning effort, which the agents report lowercase. */
fun reasoningEffortLabel(effort: String): String =
    effort.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

/** Human label for the agent's reported permission mode. */
fun permissionModeLabel(mode: String): String = when (mode) {
    "default" -> "Ask each time"
    "auto" -> "Auto"
    "acceptEdits" -> "Accept edits"
    "plan" -> "Plan only"
    "bypassPermissions" -> "Skipping permissions"
    else -> mode
}

private fun JSONObject.stringOrNull(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotEmpty() } else null

private fun JSONObject.intOrNull(key: String): Int? =
    if (has(key) && !isNull(key)) runCatching { getInt(key) }.getOrNull() else null

private fun JSONObject.longOrNull(key: String): Long? =
    if (has(key) && !isNull(key)) runCatching { getLong(key) }.getOrNull() else null

private inline fun <T> JSONArray?.mapObjects(transform: (JSONObject) -> T): List<T> =
    if (this == null) emptyList() else List(length()) { transform(getJSONObject(it)) }

private fun JSONArray?.stringList(): List<String> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { i ->
        if (isNull(i)) null else optString(i).takeIf { it.isNotEmpty() }
    }

private fun parseContextUsage(json: JSONObject?): ChatContextUsage? {
    if (json == null) return null
    val used = json.intOrNull("usedTokens") ?: return null
    val max = json.intOrNull("maxTokens") ?: return null
    return if (used >= 0 && max > 0) ChatContextUsage(used, max) else null
}

fun parseChatState(json: JSONObject) = ChatState(
    status = json.optString("status", "starting"),
    model = json.stringOrNull("model"),
    reasoningEffort = json.stringOrNull("reasoningEffort"),
    items = json.optJSONArray("items").mapObjects { item ->
        ChatItem(
            id = item.optString("id"),
            kind = item.optString("kind"),
            text = item.optString("text"),
            activity = item.optJSONObject("activity")?.let { act ->
                ChatActivity(
                    type = act.optString("type"),
                    label = act.optString("label"),
                    status = act.optString("status"),
                    command = act.stringOrNull("command"),
                    exitCode = act.intOrNull("exitCode"),
                    files = act.optJSONArray("files").stringList(),
                    diffs = act.optJSONArray("diffs").mapObjects { d ->
                        ChatDiff(
                            path = d.optString("path"),
                            diff = d.optString("diff"),
                            added = d.optInt("added", 0),
                            removed = d.optInt("removed", 0),
                        )
                    },
                )
            },
        )
    },
    requests = json.optJSONArray("requests").mapObjects { request ->
        ChatRequest(
            id = request.get("id"),
            kind = request.optString("kind"),
            text = request.optString("text"),
            action = request.stringOrNull("action"),
            details = request.stringOrNull("details"),
            questions = request.optJSONArray("questions").mapObjects { q ->
                ChatQuestion(
                    id = q.optString("id"),
                    question = q.optString("question"),
                    isSecret = q.optBoolean("isSecret"),
                    multiSelect = q.optBoolean("multiSelect"),
                    options = q.optJSONArray("options").mapObjects { ChatOption(it.optString("label"), it.optString("description")) },
                )
            },
            defaultToNo = request.optBoolean("defaultToNo"),
            canAlwaysAllow = request.optBoolean("canAlwaysAllow"),
            alwaysAllowNote = request.stringOrNull("alwaysAllowNote"),
            diffs = request.optJSONArray("diffs").mapObjects {
                ChatDiff(it.optString("path"), it.optString("diff"), it.optInt("added"), it.optInt("removed"))
            },
        )
    },
    error = json.stringOrNull("error"),
    models = json.optJSONArray("models").mapObjects { m ->
        ChatModel(
            model = m.optString("model"),
            displayName = m.optString("displayName").ifEmpty { m.optString("model") },
            defaultReasoningEffort = m.stringOrNull("defaultReasoningEffort"),
            reasoningEfforts = m.optJSONArray("supportedReasoningEfforts")
                .mapObjects { e -> e.optString("reasoningEffort") }
                .filter { it.isNotEmpty() },
        )
    }.filter { it.model.isNotEmpty() },
    modelsError = json.stringOrNull("modelsError"),
    startedAt = json.longOrNull("startedAt")?.takeIf { it > 0 },
    interrupted = json.optBoolean("interrupted", false),
    contextUsage = parseContextUsage(json.optJSONObject("contextUsage")),
    plan = json.optJSONArray("plan").mapObjects { step ->
        ChatPlanStep(step = step.optString("step"), status = step.optString("status", "pending"))
    }.filter { it.step.isNotEmpty() },
    permissionMode = json.stringOrNull("permissionMode"),
    permissionNote = json.stringOrNull("permissionNote"),
)

/** The message for one of the desktop's chat actions; the sender adds its requestId. */
internal fun chatActionMessage(agentId: String, action: String, params: JSONObject): JSONObject = JSONObject()
    .put("type", "chat-action")
    .put("agentId", agentId)
    .put("action", action)
    .put("params", params)

/** Changes what the chat's next message uses. Without [reasoningEffort] the desktop picks the model's default. */
internal suspend fun PhoneClient.selectChatModel(agentId: String, model: String, reasoningEffort: String?) =
    // JSONObject.put drops the key for a null value, which is how the desktop expects "no choice".
    sendChatAction(agentId, "selectModel", JSONObject().put("model", model).put("reasoningEffort", reasoningEffort))
