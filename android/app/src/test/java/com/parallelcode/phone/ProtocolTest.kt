package com.parallelcode.phone

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProtocolTest {
    @Test
    fun parsesTheDesktopAddresses() {
        assertEquals(
            ServerMessage.Addresses("http://192.168.1.20:7777", "http://100.101.102.103:7777", emptyList()),
            parseServerMessage(
                """{"type":"addresses","wifi":"http://192.168.1.20:7777","tailscale":"http://100.101.102.103:7777"}""",
            ),
        )
        assertEquals(
            ServerMessage.Addresses(null, null, emptyList()),
            parseServerMessage("""{"type":"addresses","wifi":null,"tailscale":null}"""),
        )
    }

    @Test
    fun parsesEveryLocalAddressOfADesktopOnWifiAndEthernet() {
        assertEquals(
            ServerMessage.Addresses(
                "http://192.168.178.37:7777",
                null,
                listOf("http://192.168.178.37:7777", "http://192.168.178.29:7777"),
            ),
            parseServerMessage(
                """{"type":"addresses","wifi":"http://192.168.178.37:7777","tailscale":null,""" +
                    """"lan":["http://192.168.178.37:7777","http://192.168.178.29:7777"]}""",
            ),
        )
    }

    @Test
    fun parsesTheAgentList() {
        val msg = parseServerMessage(
            """{"type":"agents","list":[{"agentId":"a1","taskId":"t1","taskName":"Fix login",
            "status":"running","exitCode":null,"lastLine":"thinking","projectName":"web",
            "attention":"needs_input"},{"agentId":"c1","taskId":"t2","taskName":"Chat",
            "status":"exited","exitCode":0,"lastLine":"","attention":"idle","kind":"chat"}]}""",
        ) as ServerMessage.Agents
        val (terminal, chat) = msg.list
        assertEquals("Fix login", terminal.taskName)
        assertEquals(true, terminal.running)
        assertNull(terminal.exitCode)
        assertEquals("web", terminal.projectName)
        assertNull(terminal.agentName)
        assertEquals("needs_input", terminal.attention)
        assertEquals(false, terminal.isChat)
        assertEquals(false, terminal.collapsed)
        assertEquals(0, chat.exitCode)
        assertEquals(true, chat.isChat)
        assertEquals(false, chat.collapsed)
    }

    @Test
    fun parsesCollapsedSuspendedAndProjectChatAgents() {
        val msg = parseServerMessage(
            """{"type":"agents","list":[
            {"agentId":"collapsed:t3","taskId":"t3","taskName":"Old Task",
            "status":"exited","exitCode":null,"lastLine":"Done","attention":"idle","collapsed":true},
            {"agentId":"suspended:t4","taskId":"t4","taskName":"Paused Task",
            "status":"exited","exitCode":null,"lastLine":"","attention":"idle","suspended":true},
            {"agentId":"pc:p1","taskId":"project-chat:p1","taskName":"Project chat",
            "status":"exited","exitCode":null,"lastLine":"","attention":"idle","projectName":"Web","projectChat":"p1","waiting":2}]}""",
        ) as ServerMessage.Agents
        val (collapsed, suspended, projectChat) = msg.list
        assertEquals("Old Task", collapsed.taskName)
        assertEquals(true, collapsed.collapsed)
        assertEquals(false, collapsed.suspended)
        assertEquals(false, collapsed.running)
        assertEquals("Paused Task", suspended.taskName)
        assertEquals(true, suspended.suspended)
        assertEquals(false, suspended.collapsed)
        assertEquals("p1", projectChat.projectChat)
        assertEquals(2, projectChat.waiting)
    }

    @Test
    fun parsesPrCheckStatusWhenPresent() {
        val msg = parseServerMessage(
            """{"type":"agents","list":[
            {"agentId":"a1","taskId":"t1","taskName":"A","status":"running","exitCode":null,"lastLine":"","attention":"idle","ci":"failure"},
            {"agentId":"a2","taskId":"t2","taskName":"B","status":"running","exitCode":null,"lastLine":"","attention":"ready"}]}""",
        ) as ServerMessage.Agents
        assertEquals("failure", msg.list[0].ci)
        assertNull(msg.list[1].ci)
    }

    @Test
    fun parsesTheBoardCardFields() {
        val msg = parseServerMessage(
            """{"type":"agents","list":[
            {"agentId":"a1","taskId":"t1","taskName":"A","status":"running","exitCode":null,"lastLine":"","attention":"idle",
            "lane":"pr","projectColor":"hsl(220, 70%, 62%)","projectIcon":"rocket",
            "pr":{"url":"https://github.com/o/r/pull/42","label":"CI failed","kind":"failed","babysit":true}},
            {"agentId":"a2","taskId":"t2","taskName":"B","status":"running","exitCode":null,"lastLine":"","attention":"idle",
            "projectColor":""}]}""",
        ) as ServerMessage.Agents
        val (card, plain) = msg.list
        assertEquals("pr", card.lane)
        assertEquals("hsl(220, 70%, 62%)", card.projectColor)
        assertEquals("rocket", card.projectIcon)
        assertEquals(RemotePr("https://github.com/o/r/pull/42", "CI failed", "failed", babysit = true), card.pr)
        assertEquals("42", card.pr?.number)
        assertNull(plain.lane)
        assertNull(plain.projectColor)
        assertNull(plain.projectIcon)
        assertNull(plain.pr)
    }

    @Test
    fun decodesTerminalData() {
        val scrollback = parseServerMessage(
            """{"type":"scrollback","agentId":"a1","data":"aGk=","cols":100}""",
        ) as ServerMessage.Scrollback
        assertArrayEquals("hi".toByteArray(), scrollback.data)
        assertEquals(100, scrollback.cols)
        assertEquals(24, scrollback.rows)
    }

    @Test
    fun parsesInputResults() {
        assertEquals(
            ServerMessage.InputResult("7", false, "busy"),
            parseServerMessage("""{"type":"input-result","requestId":"7","ok":false,"error":"busy"}"""),
        )
    }

    @Test
    fun ignoresUnknownAndMalformedMessages() {
        assertNull(parseServerMessage("""{"type":"mystery","agentId":"a"}"""))
        assertNull(parseServerMessage("""{"type":"chat-state","agentId":"a"}"""))
        assertNull(parseServerMessage("""{"type":"output","agentId":"a"}"""))
        assertNull(parseServerMessage("nope"))
    }

    @Test
    fun parsesChatStateWithRequestsModelsPlanAndRichActivities() {
        val msg = parseServerMessage(
            """{"type":"chat-state","agentId":"a","state":{"status":"ready","model":"opus",
            "reasoningEffort":"high","startedAt":1700000000000,"interrupted":true,
            "permissionMode":"acceptEdits","permissionNote":"session",
            "contextUsage":{"usedTokens":45000,"maxTokens":200000},
            "plan":[{"step":"Check tests","status":"completed"},{"step":"Ship","status":"in_progress"}],
            "models":[{"model":"opus","displayName":"Claude Opus","defaultReasoningEffort":"medium",
              "supportedReasoningEfforts":[{"reasoningEffort":"high","description":"Deep"}]}],
            "items":[{"id":"1","kind":"user","text":"hi"},
              {"id":"2","kind":"tool","text":"out","activity":{"type":"files","label":"Edit","status":"failed","command":"ls","exitCode":2,
                "files":["src/a.ts"],"diffs":[{"path":"src/a.ts","diff":"@@ -1 +1 @@\n-a\n+b","added":1,"removed":1}]}},
              {"id":"3","kind":"shell","text":"ok","activity":{"type":"command","label":"npm test","status":"completed","command":"npm test","exitCode":0}}],
            "requests":[{"id":7,"since":0,"kind":"question","text":"","questions":[
              {"id":"q","question":"Which?","isSecret":false,"multiSelect":true,
               "options":[{"label":"A","description":""}]}]}]}}""",
        ) as ServerMessage.Chat
        assertEquals("a", msg.agentId)
        assertEquals(listOf("user", "tool", "shell"), msg.state.items.map { it.kind })
        val tool = msg.state.items[1].activity!!
        assertEquals("ls", tool.command)
        assertEquals(2, tool.exitCode)
        assertEquals(listOf("src/a.ts"), tool.files)
        assertEquals(1, tool.diffs.single().added)
        assertEquals("npm test", msg.state.items[2].activity?.command)
        assertEquals("high", effectiveReasoningEffort(msg.state))
        assertEquals("Claude Opus", selectedChatModel(msg.state)?.displayName)
        assertEquals("High", reasoningEffortLabel("high"))
        assertEquals("Accept edits", permissionModeLabel(msg.state.permissionMode!!))
        assertEquals(23, msg.state.contextUsage?.percent)
        assertEquals(2, msg.state.plan.size)
        assertEquals(true, msg.state.interrupted)
        assertEquals(1700000000000L, msg.state.startedAt)
        val request = msg.state.requests.single()
        assertEquals(7, request.id)
        assertEquals(true, request.questions.single().multiSelect)
        assertEquals("A", request.questions.single().options.single().label)
    }

    @Test
    fun preparesRepliesLikeThePhoneWebUi() {
        assertEquals("one two", messageForTerminal(" one\r\ntwo\u0003 ", bracketedPaste = false))
        assertEquals("\u001b[200~one\ntwo\u001b[201~", messageForTerminal("one\rtwo", bracketedPaste = true))
        assertEquals("", messageForTerminal(" \u001b ", bracketedPaste = true))
    }
}
