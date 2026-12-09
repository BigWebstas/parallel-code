package com.parallelcode.phone

import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/**
 * Messages this phone has sent, per agent, newest first, plus unsent chat drafts per agent.
 * Powers prompt recall and cross-visit draft persistence in the composers.
 * Bounded so it cannot grow without limit (see [MAX_PER_AGENT], [MAX_AGENTS], and [MAX_DRAFT_LENGTH]).
 */
class PromptHistoryStore(private val prefs: SharedPreferences) {

    /** Past messages sent to [agentId], newest first. */
    fun history(agentId: String): List<String> = readHistory()[agentId].orEmpty()

    /** Remember a sent message; blanks are ignored and repeats move back to the front. */
    fun record(agentId: String, message: String) {
        val text = message.trim().take(MAX_MESSAGE_LENGTH)
        if (text.isEmpty()) return
        val all = readHistory().toMutableMap()
        all[agentId] = ((listOf(text) + all[agentId].orEmpty()).distinct()).take(MAX_PER_AGENT)
        while (all.size > MAX_AGENTS) all.remove(all.keys.first())
        writeHistory(all)
    }

    /** Saved unsent draft for [agentId], or empty string when none is stored. */
    fun draft(agentId: String): String = readDrafts()[agentId].orEmpty()

    /** Persist the current unsent draft for [agentId]; blank text clears the stored draft. */
    fun saveDraft(agentId: String, text: String) {
        val all = readDrafts().toMutableMap()
        if (text.isBlank()) {
            if (all.remove(agentId) != null) writeDrafts(all)
            return
        }
        val clipped = text.take(MAX_DRAFT_LENGTH)
        if (all[agentId] == clipped) return
        // Re-insert so the most recently edited agent stays at the tail of the LRU map.
        all.remove(agentId)
        all[agentId] = clipped
        while (all.size > MAX_AGENTS) all.remove(all.keys.first())
        writeDrafts(all)
    }

    private fun readHistory(): Map<String, List<String>> {
        val root = runCatching { JSONObject(prefs.getString(KEY_HISTORY, "{}") ?: "{}") }.getOrElse { JSONObject() }
        return LinkedHashMap<String, List<String>>().also { out ->
            root.keys().forEach { id ->
                val list = root.optJSONArray(id) ?: return@forEach
                out[id] = List(list.length()) { list.optString(it) }.filter { it.isNotEmpty() }
            }
        }
    }

    private fun writeHistory(all: Map<String, List<String>>) {
        val root = JSONObject()
        all.forEach { (id, messages) -> root.put(id, JSONArray(messages)) }
        prefs.edit { putString(KEY_HISTORY, root.toString()) }
    }

    private fun readDrafts(): Map<String, String> {
        val raw = prefs.getString(KEY_DRAFTS, "[]") ?: "[]"
        val out = LinkedHashMap<String, String>()
        val array = runCatching { JSONArray(raw) }.getOrNull()
        if (array != null) {
            for (i in 0 until array.length()) {
                val entry = array.optJSONObject(i) ?: continue
                val id = entry.optString("id")
                val text = entry.optString("text")
                if (id.isNotEmpty() && text.isNotEmpty()) out[id] = text
            }
            return out
        }
        val root = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
        root.keys().forEach { id ->
            val text = root.optString(id)
            if (text.isNotEmpty()) out[id] = text
        }
        return out
    }

    private fun writeDrafts(all: Map<String, String>) {
        val array = JSONArray()
        all.forEach { (id, text) -> array.put(JSONObject().put("id", id).put("text", text)) }
        prefs.edit { putString(KEY_DRAFTS, array.toString()) }
    }

    companion object {
        const val PREFS_NAME = "promptHistory"
        const val KEY_HISTORY = "history"
        const val KEY_DRAFTS = "drafts"
        /** Past messages kept per agent. */
        const val MAX_PER_AGENT = 20
        /** Agents kept at all; the least recently recorded falls off. */
        const val MAX_AGENTS = 50
        /** Very long pastes are trimmed so one giant message cannot crowd out the rest. */
        const val MAX_MESSAGE_LENGTH = 2000
        /** Ceiling on persisted drafts so SharedPreferences stays bounded. */
        const val MAX_DRAFT_LENGTH = MAX_CHAT_MESSAGE_BYTES
    }
}
