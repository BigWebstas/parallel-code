package com.parallelcode.phone

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/** UTF-8 byte ceiling for a chat action payload (the server drops sockets past 64 KiB). */
internal const val MAX_CHAT_MESSAGE_BYTES = 60_000

internal const val CHAT_MESSAGE_TOO_LONG = "This message is too long to send from a phone."

/** UTF-8 size of the JSON params object sent for a chat `send` action. */
internal fun chatMessagePayloadBytes(text: String): Int =
    JSONObject().put("text", text).toString().toByteArray(Charsets.UTF_8).size

/** Returns an error message when [text] exceeds the WebSocket frame limit, or null when safe. */
internal fun validateChatMessageSize(text: String): String? =
    if (chatMessagePayloadBytes(text) > MAX_CHAT_MESSAGE_BYTES) CHAT_MESSAGE_TOO_LONG else null

/** A follow-up message waiting to be sent when the chat agent finishes its current turn. */
data class ChatQueueEntry(
    val id: Long,
    val text: String,
)

/** Per-agent queued follow-up state. */
data class ChatQueueState(
    val items: List<ChatQueueEntry> = emptyList(),
    val paused: Boolean = false,
)

/**
 * Snapshot of the ready turn a direct send was submitted from, so a second send before the
 * desktop publishes the next turn's frame queues instead of racing the first message.
 */
internal data class SentChatTurn(
    val startedAt: Long?,
    val userMessageCount: Int,
)

internal fun chatUserMessageCount(chat: ChatState?): Int =
    chat?.items?.count { it.kind == "user" } ?: 0

internal fun isSameSentTurn(chat: ChatState?, sentFromTurn: SentChatTurn?): Boolean {
    if (chat == null || sentFromTurn == null) return false
    if (chat.status != "ready" && chat.status != "idle") return false
    return chat.startedAt == sentFromTurn.startedAt &&
        chatUserMessageCount(chat) <= sentFromTurn.userMessageCount
}

/**
 * Whether submitting a message now should queue it rather than send immediately.
 * Matches `composer-state.ts`: queues while working, while another send is in flight, or while
 * the same ready turn was already used and hasn't echoed or transitioned yet.
 */
internal fun shouldQueueChatMessage(
    chat: ChatState?,
    sending: Boolean,
    sentFromTurn: SentChatTurn?,
): Boolean {
    val status = chat?.status ?: return false
    if (status == "working") return true
    if (status == "ready" || status == "idle") {
        return sending || isSameSentTurn(chat, sentFromTurn)
    }
    return false
}

/**
 * Whether the first queued follow-up can be sent automatically now.
 * Waits until the agent is ready/idle, connected, has no pending interactive requests or error,
 * and the queue is not paused.
 */
internal fun canDrainChatQueue(
    chat: ChatState?,
    queue: ChatQueueState,
    enabled: Boolean,
    sending: Boolean,
    sentFromTurn: SentChatTurn?,
): Boolean {
    if (!enabled || sending || queue.paused || queue.items.isEmpty()) return false
    val current = chat ?: return false
    if (current.status != "ready" && current.status != "idle") return false
    if (current.requests.isNotEmpty() || current.error != null) return false
    if (isSameSentTurn(current, sentFromTurn)) return false
    return true
}

/**
 * In-memory follow-up queue per chat agent, kept for the ViewModel's lifetime so navigating
 * between tasks preserves queued follow-ups (mirroring `composerMemories` in the phone web UI).
 */
class ChatQueueStore {
    private val nextId = AtomicLong(1L)
    private val states = mutableMapOf<String, MutableStateFlow<ChatQueueState>>()

    private fun mutable(agentId: String): MutableStateFlow<ChatQueueState> = synchronized(states) {
        states.getOrPut(agentId) { MutableStateFlow(ChatQueueState()) }
    }

    fun flow(agentId: String): StateFlow<ChatQueueState> = mutable(agentId).asStateFlow()

    fun current(agentId: String): ChatQueueState = mutable(agentId).value

    /**
     * Append a message to the agent's queue. Starting a fresh queue clears any previous pause
     * from an earlier stop or failed send so the new message drains when the turn finishes.
     */
    fun enqueue(agentId: String, text: String): ChatQueueEntry {
        val entry = ChatQueueEntry(id = nextId.getAndIncrement(), text = text)
        val flow = mutable(agentId)
        val prev = flow.value
        val paused = if (prev.items.isEmpty()) false else prev.paused
        flow.value = ChatQueueState(items = prev.items + entry, paused = paused)
        return entry
    }

    /** Put a failed direct send at the front of the queue and pause auto-drain until retried. */
    fun prependPaused(agentId: String, text: String): ChatQueueEntry {
        val entry = ChatQueueEntry(id = nextId.getAndIncrement(), text = text)
        val flow = mutable(agentId)
        flow.value = ChatQueueState(items = listOf(entry) + flow.value.items, paused = true)
        return entry
    }

    /** Remove one queued entry by id; emptying the queue clears any pause state. */
    fun remove(agentId: String, id: Long) {
        val flow = mutable(agentId)
        val remaining = flow.value.items.filterNot { it.id == id }
        flow.value = ChatQueueState(
            items = remaining,
            paused = if (remaining.isEmpty()) false else flow.value.paused,
        )
    }

    fun setPaused(agentId: String, paused: Boolean) {
        val flow = mutable(agentId)
        val prev = flow.value
        if (prev.items.isEmpty()) return
        if (prev.paused != paused) flow.value = prev.copy(paused = paused)
    }

    /** Reopening a conversation with waiting messages pauses auto-drain for an explicit retry. */
    fun pauseOnReopen(agentId: String) {
        setPaused(agentId, true)
    }
}
