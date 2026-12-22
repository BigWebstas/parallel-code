package com.parallelcode.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatQueueTest {

    private fun chatState(
        status: String = "ready",
        startedAt: Long? = null,
        error: String? = null,
        userMessages: Int = 0,
        hasRequests: Boolean = false,
    ): ChatState = ChatState(
        status = status,
        model = null,
        startedAt = startedAt,
        error = error,
        items = List(userMessages) { i -> ChatItem(id = "u$i", kind = "user", text = "hi $i", activity = null) },
        requests = if (hasRequests) {
            listOf(
                ChatRequest(
                    id = "req1",
                    kind = "approval",
                    text = "Run command",
                    action = null,
                    details = null,
                    questions = emptyList(),
                    diffs = emptyList(),
                    defaultToNo = false,
                    canAlwaysAllow = false,
                    alwaysAllowNote = null,
                ),
            )
        } else {
            emptyList()
        },
    )

    @Test
    fun validatesMessageSizeUsingUtf8JsonBytes() {
        assertNull(validateChatMessageSize("hello"))
        // Multi-byte UTF-8 characters can exceed the 60 KB byte ceiling at fewer than 60k chars.
        val oversizedEmoji = "🚀".repeat(16_000)
        assertTrue(oversizedEmoji.length < MAX_CHAT_MESSAGE_BYTES)
        assertEquals(CHAT_MESSAGE_TOO_LONG, validateChatMessageSize(oversizedEmoji))
    }

    @Test
    fun queuesWhileWorkingSendingOrOnSameReadyTurn() {
        assertTrue(shouldQueueChatMessage(chatState(status = "working"), sending = false, sentFromTurn = null))
        assertTrue(shouldQueueChatMessage(chatState(status = "ready"), sending = true, sentFromTurn = null))
        assertFalse(shouldQueueChatMessage(chatState(status = "ready"), sending = false, sentFromTurn = null))

        val sameTurn = SentChatTurn(startedAt = 100L, userMessageCount = 1)
        assertTrue(
            shouldQueueChatMessage(
                chatState(status = "ready", startedAt = 100L, userMessages = 1),
                sending = false,
                sentFromTurn = sameTurn,
            ),
        )
        // Once the sent message appears in the transcript, the turn has advanced.
        assertFalse(
            shouldQueueChatMessage(
                chatState(status = "ready", startedAt = 100L, userMessages = 2),
                sending = false,
                sentFromTurn = sameTurn,
            ),
        )
    }

    @Test
    fun drainsOnlyWhenIdleUnpausedConnectedAndClear() {
        val queue = ChatQueueState(items = listOf(ChatQueueEntry(1L, "next")), paused = false)
        assertTrue(canDrainChatQueue(chatState("ready"), queue, enabled = true, sending = false, sentFromTurn = null))
        assertTrue(canDrainChatQueue(chatState("idle"), queue, enabled = true, sending = false, sentFromTurn = null))
        assertFalse(canDrainChatQueue(chatState("working"), queue, enabled = true, sending = false, sentFromTurn = null))
        assertFalse(canDrainChatQueue(chatState("closed"), queue, enabled = true, sending = false, sentFromTurn = null))
        assertFalse(canDrainChatQueue(chatState("ready", error = "boom"), queue, enabled = true, sending = false, sentFromTurn = null))
        assertFalse(canDrainChatQueue(chatState("ready", hasRequests = true), queue, enabled = true, sending = false, sentFromTurn = null))
        assertFalse(canDrainChatQueue(chatState("ready"), queue.copy(paused = true), enabled = true, sending = false, sentFromTurn = null))
        assertFalse(canDrainChatQueue(chatState("ready"), queue, enabled = false, sending = false, sentFromTurn = null))
    }

    @Test
    fun queueStorePreservesOrderPausesOnReopenAndResetsPauseWhenFresh() {
        val store = ChatQueueStore()
        val first = store.enqueue("a", "first")
        val second = store.enqueue("a", "second")
        assertEquals(listOf("first", "second"), store.current("a").items.map { it.text })
        assertFalse(store.current("a").paused)

        store.pauseOnReopen("a")
        assertTrue(store.current("a").paused)

        store.remove("a", first.id)
        assertTrue(store.current("a").paused)
        store.remove("a", second.id)
        assertTrue(store.current("a").items.isEmpty())
        assertFalse(store.current("a").paused)

        // Starting a fresh queue after an earlier pause runs unpaused.
        store.enqueue("a", "third")
        assertFalse(store.current("a").paused)

        // Failed direct send prepends and pauses.
        val failed = store.prependPaused("a", "retry me")
        assertNotNull(failed)
        assertEquals(listOf("retry me", "third"), store.current("a").items.map { it.text })
        assertTrue(store.current("a").paused)
    }
}
