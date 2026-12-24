package com.parallelcode.phone

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.LocalDensity
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.launch
import java.io.IOException

private const val NOT_A_LINK = "That isn't a Parallel Code link. Open Connect phone on your computer and try again."
private const val SCANNER_UNAVAILABLE = "The scanner isn't available. Paste the link instead."

@Composable
fun ConnectScreen(
    expired: Boolean,
    onLink: (ConnectionLink) -> Unit,
    saved: List<SavedComputer> = emptyList(),
    onSelectSaved: (String) -> Unit = {},
    onCancel: (() -> Unit)? = null,
    onDemo: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var pasted by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun accept(raw: String) {
        val link = ConnectionLink.parse(raw)
        if (link == null) error = NOT_A_LINK else onLink(link)
    }

    SetupPage(title = "Connect to your computer") {
        if (expired) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.errorContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "This link no longer works. Your computer restarted Remote Access or disconnected this phone.",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Text(
            "On your computer, open Connect phone and scan the QR code.",
            color = AppTheme.extra.textMuted,
            style = MaterialTheme.typography.bodyMedium,
        )
        Button(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            onClick = {
                error = null
                // Client creation and startup can throw before a Task exists for the failure listener.
                val scan = try {
                    val options = GmsBarcodeScannerOptions.Builder()
                        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                        .build()
                    GmsBarcodeScanning.getClient(context, options).startScan()
                } catch (_: RuntimeException) {
                    error = SCANNER_UNAVAILABLE
                    return@Button
                }
                scan
                    .addOnSuccessListener { accept(it.rawValue.orEmpty()) }
                    .addOnFailureListener { error = SCANNER_UNAVAILABLE }
            },
        ) { Text("Scan QR code", fontWeight = FontWeight.SemiBold) }
        Text(
            "Or paste the link shown under the QR code:",
            style = MaterialTheme.typography.bodySmall,
            color = AppTheme.extra.textMuted,
        )
        OutlinedTextField(
            value = pasted,
            onValueChange = { pasted = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("http://192.168.1.20:7777/?token=…") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            shape = MaterialTheme.shapes.large,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = AppTheme.extra.inputBg,
                unfocusedContainerColor = AppTheme.extra.inputBg,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = AppTheme.extra.border,
            ),
        )
        TextButton(onClick = { accept(pasted) }, enabled = pasted.isNotBlank()) {
            Text("Connect", fontWeight = FontWeight.SemiBold)
        }
        onDemo?.let {
            OutlinedButton(onClick = it, modifier = Modifier.fillMaxWidth()) {
                Text("Try demo — no computer needed")
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (saved.isNotEmpty()) {
            Text(
                "Or use a computer you've linked before:",
                style = MaterialTheme.typography.bodySmall,
                color = AppTheme.extra.textMuted,
            )
            saved.forEach { computer ->
                OutlinedButton(onClick = { onSelectSaved(computer.baseUrl) }, modifier = Modifier.fillMaxWidth()) {
                    Text(computer.label, fontFamily = AppFonts.mono)
                }
            }
        }
        if (onCancel == null) {
            Text(
                "Set up this phone before? Restore its backup:",
                style = MaterialTheme.typography.bodySmall,
                color = AppTheme.extra.textMuted,
            )
            RestoreBackupButton(Modifier.fillMaxWidth())
        }
        PrivacyPolicyButton()
        onCancel?.let { TextButton(onClick = it) { Text("Cancel") } }
    }
}

@Composable
fun PairScreen(pair: suspend (pin: String, remember: Boolean) -> Unit, onDone: () -> Unit, instructions: String? = null) {
    val scope = rememberCoroutineScope()
    var pin by rememberSaveable { mutableStateOf("") }
    var remember by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    SetupPage(title = "Enable replies") {
        Text(
            instructions ?: "Enter the six-digit code from Connect phone on your computer to send messages to agents.",
            color = AppTheme.extra.textMuted,
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedTextField(
            value = pin,
            onValueChange = { pin = it.filter(Char::isDigit).take(6) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Code from your computer") },
            singleLine = true,
            enabled = !busy,
            textStyle = MaterialTheme.typography.headlineSmall.copy(fontFamily = AppFonts.mono),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            shape = MaterialTheme.shapes.large,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = AppTheme.extra.inputBg,
                unfocusedContainerColor = AppTheme.extra.inputBg,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = AppTheme.extra.border,
            ),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Keep this phone authorized", fontWeight = FontWeight.Medium)
                Text(
                    "Stay paired after your computer restarts. Use only on a phone you trust.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppTheme.extra.textMuted,
                )
            }
            Switch(
                checked = remember,
                onCheckedChange = { remember = it },
                enabled = !busy,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            modifier = Modifier.fillMaxWidth(),
            enabled = pin.length == 6 && !busy,
            shape = MaterialTheme.shapes.large,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            onClick = {
                busy = true
                error = null
                scope.launch {
                    try {
                        pair(pin, remember)
                        onDone()
                    } catch (e: ApiException) {
                        error = e.message
                    } finally {
                        busy = false
                    }
                }
            },
        ) { Text(if (busy) "Authorizing…" else "Enable replies", fontWeight = FontWeight.SemiBold) }
        TextButton(modifier = Modifier.fillMaxWidth(), onClick = onDone, enabled = !busy) {
            Text("Continue viewing only")
        }
    }
}

@Composable
private fun SetupPage(title: String, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentsScreen(
    client: PhoneClient,
    host: String,
    state: ConnectionState,
    agents: List<RemoteAgent>,
    showMinimizedTasks: Boolean,
    onOpen: (RemoteAgent) -> Unit,
    onPair: () -> Unit,
    onNewTask: () -> Unit,
    onSettings: () -> Unit,
    computers: List<SavedComputer> = emptyList(),
    onSwitchComputer: (String) -> Unit = {},
    onSwitchNetwork: () -> Unit = {},
    /** Set while Android keeps the app from this computer's address (see [LOCAL_NETWORK_PERMISSION]). */
    onAllowLocalNetwork: (() -> Unit)? = null,
    search: String = "",
    onSearch: (String) -> Unit = {},
    filter: TaskFilter = TaskFilter.ALL,
    onFilter: (TaskFilter) -> Unit = {},
    showUpdates: Boolean = true,
) {
    var refreshing by remember { mutableStateOf(false) }
    var showSwitchMenu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Each project's Project chat is pinned above the tasks, outside the lanes and filters.
    val projectChats = remember(agents) { agents.filter { it.projectChat != null } }
    // As on the desktop board, a minimized task still shows under Needs you; the setting only
    // decides whether the rest of them join the Snoozed & minimized lane.
    val activeAgents = remember(agents, showMinimizedTasks) {
        agents.filter { it.projectChat == null && (!it.collapsed || showMinimizedTasks || taskLane(it) != TaskLane.SNOOZED) }
    }
    val matchingSearch = remember(activeAgents, search) { activeAgents.filter { matchesSearch(it, search) } }
    val groups = remember(matchingSearch, filter) { groupTasks(matchingSearch.filter(filter::matches)) }
    val showHostSwitch = computers.size > 1
    val activeComputer = computers.firstOrNull { it.baseUrl == host }
    val hostLabel = (activeComputer?.label ?: host.substringAfter("://")) +
        if (activeComputer?.onTailscale == true) " · Tailscale" else ""
    val latencyMs by client.latencyMs.collectAsState()
    val latencySegment =
        if (state.status == ConnectionStatus.CONNECTED && latencyMs != null) " · $latencyMs ms" else ""

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        actionIconContentColor = MaterialTheme.colorScheme.primary,
                    ),
                    title = {
                        Column {
                            Text(
                                "Agents",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                val statusDotColor = when (state.status) {
                                    ConnectionStatus.CONNECTED -> AppTheme.extra.success
                                    ConnectionStatus.CONNECTING, ConnectionStatus.WAITING_FOR_VPN -> AppTheme.extra.warningText
                                    ConnectionStatus.DISCONNECTED -> MaterialTheme.colorScheme.error
                                }
                                val infiniteTransition = rememberInfiniteTransition(label = "connPulse")
                                val pulseAlpha by if (state.status == ConnectionStatus.CONNECTED) {
                                    infiniteTransition.animateFloat(
                                        initialValue = 0.45f,
                                        targetValue = 1f,
                                        animationSpec = infiniteRepeatable(
                                            animation = tween(1200, easing = FastOutSlowInEasing),
                                            repeatMode = RepeatMode.Reverse,
                                        ),
                                        label = "connDotAlpha",
                                    )
                                } else {
                                    remember { mutableFloatStateOf(1f) }
                                }
                                Box(
                                    Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(statusDotColor.copy(alpha = pulseAlpha)),
                                )
                                Text(
                                    "${statusLabel(state)}$latencySegment · $hostLabel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AppTheme.extra.textMuted,
                                    // A wrapped status line would make the bar jump in height.
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                    actions = {
                        // One tap to reach the desktop over Tailscale when leaving home Wi-Fi, and back.
                        if (activeComputer?.otherNetworkUrl != null) {
                            TextButton(onClick = onSwitchNetwork) {
                                Text(
                                    if (activeComputer.onTailscale) "Use Wi-Fi" else "Use Tailscale",
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                        if (showHostSwitch) {
                            Box {
                                TextButton(onClick = { showSwitchMenu = true }) {
                                    Text("Switch", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                                }
                                DropdownMenu(
                                    expanded = showSwitchMenu,
                                    onDismissRequest = { showSwitchMenu = false },
                                ) {
                                    computers.forEach { computer ->
                                        val inUse = computer.baseUrl == host
                                        DropdownMenuItem(
                                            text = {
                                                Column {
                                                    Text(
                                                        computer.label,
                                                        fontFamily = AppFonts.mono,
                                                        fontWeight = if (inUse) FontWeight.SemiBold else FontWeight.Normal,
                                                    )
                                                    Text(
                                                        (if (inUse) "In use · " else "") + if (computer.pairedToken != null) "Paired" else "View only",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = AppTheme.extra.textMuted,
                                                    )
                                                }
                                            },
                                            onClick = {
                                                showSwitchMenu = false
                                                if (!inUse) onSwitchComputer(computer.baseUrl)
                                            },
                                            trailingIcon = if (inUse) {
                                                {
                                                    Text(
                                                        "✓",
                                                        color = MaterialTheme.colorScheme.primary,
                                                        fontWeight = FontWeight.Bold,
                                                    )
                                                }
                                            } else null,
                                        )
                                    }
                                }
                            }
                        }
                        if (state.canControl) {
                            Button(
                                onClick = onNewTask,
                                shape = MaterialTheme.shapes.small,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                modifier = Modifier.padding(end = 4.dp),
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("New task", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        IconButton(onClick = onSettings) {
                            Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                )
                HorizontalDivider(thickness = 1.dp, color = AppTheme.extra.border)
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                scope.launch {
                    client.reconnect()
                    // The connection status already reports an outage; the strip keeps its last reading.
                    runCatching { client.fetchUsage() }
                    delay(600)
                    refreshing = false
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
            ) {
                item { UsageStrip(client, connected = state.status == ConnectionStatus.CONNECTED) }
                if (showUpdates) item { UpdateBanner() }
                if (state.status == ConnectionStatus.CONNECTED && !state.canControl) {
                    item { PairBanner(onPair) }
                }
                if (projectChats.isNotEmpty()) {
                    item(key = "section:project-chat") {
                        TaskSectionHeader("Project chat", modifier = Modifier.animateItem())
                    }
                    items(projectChats, key = { it.agentId }) { chat ->
                        // Under its heading, a project's chat is named by its project.
                        val card = chat.copy(
                            taskName = chat.projectName?.takeIf { it.isNotBlank() } ?: chat.taskName,
                            projectName = null,
                        )
                        AgentCard(card, onOpen = { onOpen(chat) }, modifier = Modifier.animateItem())
                    }
                }
                if (state.status == ConnectionStatus.CONNECTED && activeAgents.isEmpty()) {
                    item {
                        Text(
                            if (projectChats.isNotEmpty()) "No tasks are running." else "No agents are running.",
                            Modifier.padding(24.dp),
                            color = AppTheme.extra.textMuted,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
                if (state.status != ConnectionStatus.CONNECTED && activeAgents.isEmpty() && projectChats.isEmpty()) {
                    item {
                        Row(
                            Modifier.padding(24.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.primary,
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                if (state.status == ConnectionStatus.WAITING_FOR_VPN) "Waiting for VPN connection…" else "Reaching your computer…",
                                color = AppTheme.extra.textMuted,
                            )
                        }
                    }
                    // Where a user away from home Wi-Fi is looking; the top-bar button is easy to miss.
                    if (activeComputer?.otherNetworkUrl != null && !activeComputer.onTailscale) {
                        item {
                            Column(Modifier.padding(horizontal = 24.dp)) {
                                Text(
                                    "Away from home Wi-Fi? Turn on Tailscale on this phone, then:",
                                    color = AppTheme.extra.textMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                OutlinedButton(onClick = onSwitchNetwork, modifier = Modifier.padding(top = 8.dp)) {
                                    Text("Use Tailscale", color = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                    }
                }
                // Without it every connection over Wi-Fi times out, which looks like an unreachable computer.
                // Shown above tasks kept from an earlier connection too.
                if (onAllowLocalNetwork != null && state.status != ConnectionStatus.CONNECTED && state.status != ConnectionStatus.WAITING_FOR_VPN) {
                    item {
                        Column(Modifier.padding(horizontal = 24.dp)) {
                            Text(
                                "Android blocks this app from your Wi-Fi network until you allow it to reach nearby devices.",
                                color = AppTheme.extra.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            OutlinedButton(onClick = onAllowLocalNetwork, modifier = Modifier.padding(top = 8.dp)) {
                                Text("Allow access", color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
                if (activeAgents.isNotEmpty()) {
                    item(key = "task-filters") {
                        TaskSearchAndFilters(
                            search = search,
                            onSearch = onSearch,
                            filter = filter,
                            onFilter = onFilter,
                            countFor = { option -> matchingSearch.count(option::matches) },
                        )
                    }
                    if (groups.isEmpty()) {
                        item(key = "no-matching-tasks") {
                            NoMatchingTasks(search, filter) {
                                onSearch("")
                                onFilter(TaskFilter.ALL)
                            }
                        }
                    }
                }
                groups.forEach { (lane, laneAgents) ->
                    item(key = "lane:${lane.name}") {
                        TaskLaneHeader(lane, laneAgents.size, Modifier.animateItem())
                    }
                    items(laneAgents, key = { it.agentId }) { agent ->
                        AgentCard(agent, onOpen, modifier = Modifier.animateItem())
                    }
                }
            }
        }
    }
}

@Composable
internal fun PairBanner(onPair: () -> Unit) {
    Card(
        modifier = Modifier.padding(horizontal = 16.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = AppTheme.extra.warningBannerBg),
        border = BorderStroke(1.dp, AppTheme.extra.attentionBorder),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "View only. Pair to send replies.",
                Modifier.weight(1f),
                color = AppTheme.extra.warningText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Button(
                onClick = onPair,
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppTheme.extra.attentionBorder,
                    contentColor = AppTheme.extra.warningText,
                ),
            ) { Text("Pair", fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
internal fun AgentCard(
    agent: RemoteAgent,
    onOpen: (RemoteAgent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isAttention = agent.needsYou()
    val isError = agent.attention == "error" ||
        (agent.lane == null && agent.ciFailed()) ||
        (agent.lane == "needs" && (agent.ciFailed() || agent.pr?.kind == "failed"))
    val attentionTransition = rememberInfiniteTransition(label = "attentionPulse")
    val attentionGlow by if (isAttention) {
        attentionTransition.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "attentionGlow",
        )
    } else {
        remember { mutableFloatStateOf(1f) }
    }

    val cardBorderColor = if (isAttention) {
        if (isError) MaterialTheme.colorScheme.error.copy(alpha = attentionGlow)
        else AppTheme.extra.attentionBorder.copy(alpha = attentionGlow)
    } else {
        AppTheme.extra.border
    }
    val cardBg by animateColorAsState(
        if (isAttention) AppTheme.extra.cardBgAttention else AppTheme.extra.cardBg,
        animationSpec = tween(300),
        label = "cardBg",
    )
    // A card that just started needing you bumps once, so the change catches the eye.
    val bump = remember { Animatable(1f) }
    LaunchedEffect(isAttention) {
        if (!isAttention) return@LaunchedEffect
        bump.animateTo(1.03f, tween(140))
        bump.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
    }

    // The PR row already spells out what the checks say, so the pill does not repeat it.
    val prSaysChecks = agent.pr?.label != null
    val (statusColor, baseStatusText) = when {
        agent.ciFailed() && !prSaysChecks -> Pair(MaterialTheme.colorScheme.error, "CI failed")
        agent.running && agent.attention == "needs_input" -> Pair(AppTheme.extra.warningText, "Needs input")
        agent.running && agent.attention == "error" -> Pair(MaterialTheme.colorScheme.error, "Error")
        agent.collapsed -> Pair(AppTheme.extra.textMuted, "Minimized")
        agent.suspended -> Pair(AppTheme.extra.textMuted, "Suspended")
        agent.projectChat != null && !agent.running && agent.attention != "error" -> Pair(AppTheme.extra.textMuted, "Not running")
        !agent.running -> Pair(AppTheme.extra.textMuted, agent.exitCode?.let { "Exited ($it)" } ?: "Exited")
        agent.attention == "active" -> Pair(MaterialTheme.colorScheme.primary, "Working")
        agent.attention == "shell_busy" -> Pair(MaterialTheme.colorScheme.primary, "Running command")
        agent.attention == "ready" -> Pair(AppTheme.extra.success, readyLabel(if (prSaysChecks) null else agent.ci))
        agent.attention == "review" -> Pair(AppTheme.extra.review, "Review")
        else -> Pair(AppTheme.extra.textMuted, "Idle")
    }
    val statusText = baseStatusText + waitingSuffix(agent.waiting)

    val isWorking = !agent.collapsed && agent.running && (agent.attention == "active" || agent.attention == "shell_busy")
    val infiniteTransition = rememberInfiniteTransition(label = "agentWorkingPulse")
    val dotAlpha by if (isWorking) {
        infiniteTransition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "workingDotAlpha",
        )
    } else {
        remember { mutableFloatStateOf(1f) }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .graphicsLayer {
                scaleX = bump.value
                scaleY = bump.value
            }
            .clickable { onOpen(agent) },
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = BorderStroke(1.dp, cardBorderColor),
    ) {
        Column(
            Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    agent.taskName,
                    Modifier.weight(1f),
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleMedium,
                    color = AppTheme.extra.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Surface(
                    // Capped so a long project name cannot squeeze the task name off the card.
                    modifier = Modifier.widthIn(max = 200.dp),
                    shape = MaterialTheme.shapes.large,
                    color = statusColor.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.35f)),
                ) {
                    Row(
                        Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(statusColor.copy(alpha = dotAlpha)),
                        )
                        // "Project – Working": the project gives way before the status does.
                        agent.projectName?.takeIf { it.isNotBlank() }?.let { project ->
                            Text(
                                "$project –",
                                Modifier.weight(1f, fill = false),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = statusColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            statusText,
                            maxLines = 1,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor,
                        )
                    }
                }
            }
            TaskCardMeta(agent)
            val detail = agent.lastLine.ifBlank { if (agent.isChat) "Built-in chat" else "" }
            if (detail.isNotBlank()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.background)
                        .border(BorderStroke(1.dp, AppTheme.extra.borderSubtle), MaterialTheme.shapes.small)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                        fontFamily = AppFonts.mono,
                        color = AppTheme.extra.textMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            agent.pr?.let { TaskCardPr(it) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentScreen(
    agent: RemoteAgent?,
    agentId: String,
    state: ConnectionState,
    client: PhoneClient,
    alwaysFollowOutput: Boolean,
    fitTerminalToPhone: Boolean,
    showTaskUsageGauge: Boolean = false,
    quickReplies: List<String> = emptyList(),
    sendQuickReplies: Boolean = false,
    promptHistory: PromptHistoryStore? = null,
    pageLabel: String? = null,
    nextNeedingYou: RemoteAgent? = null,
    onOpenTask: (agentId: String) -> Unit = {},
    onPagerLockedChange: (Boolean) -> Unit = {},
    onBack: () -> Unit,
    onPair: () -> Unit,
) {
    val buffer = remember(agentId) { client.getTerminalBuffer(agentId) }
    val version by buffer.version.collectAsState()
    // Recomposition is batched per frame, so a burst of output renders the text once.
    val snapshot = remember(version) { buffer.screen.snapshot() }
    var tab by rememberSaveable { mutableStateOf(AgentTab.TERMINAL) }
    var closing by remember { mutableStateOf(false) }
    var merging by remember { mutableStateOf(false) }
    // The task id, held from the click: a reconnect blanking `agent` must not drop the user's edits.
    var fixingCiTask by rememberSaveable { mutableStateOf<String?>(null) }
    // Held from the click like fixingCiTask, so a reconnect keeps the dialog and its edits.
    var cloudTask by rememberSaveable { mutableStateOf<String?>(null) }
    var viewSize by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var terminalExpanded by rememberSaveable { mutableStateOf(false) }
    var selection by remember(agentId) { mutableStateOf<TerminalSelection?>(null) }
    var selectVisibleTick by remember(agentId) { mutableIntStateOf(0) }
    BackHandler(enabled = terminalExpanded) { terminalExpanded = false }
    // Clear an active highlight first before leaving expanded mode or backing out of the task.
    BackHandler(enabled = selection != null) { selection = null }
    LaunchedEffect(snapshot.epoch) { selection = null }
    LaunchedEffect(snapshot) {
        selection?.let { selection = clampSelection(it, snapshot) }
    }
    val projectChatId = agent?.projectChat
    val projectChatOffline = projectChatId != null && !agent.running
    val noTerminal = agent?.collapsed == true || agent?.suspended == true
    var projectChatQueued by remember(agentId) { mutableStateOf<String?>(null) }
    // A task minimized or suspended on the desktop shows no terminal, so nothing would offer the way back.
    LaunchedEffect(noTerminal, projectChatOffline) {
        if (noTerminal || projectChatOffline) {
            terminalExpanded = false
            selection = null
        }
    }

    // With "Fit the terminal to this phone" on and paired, the PTY takes this screen's size so
    // full-screen TUIs fill the phone; leaving
    // the screen hands it back to the desktop. Settle first: the keyboard animates the height.
    val sizeTerminal = fitTerminalToPhone && state.canControl && agent != null && agent.running && !noTerminal
    LaunchedEffect(sizeTerminal, viewSize) {
        val (cols, rows) = viewSize ?: return@LaunchedEffect
        if (!sizeTerminal) {
            client.releaseViewSize(agentId)
            return@LaunchedEffect
        }
        delay(300)
        client.setViewSize(agentId, cols, rows)
    }
    DisposableEffect(agentId) {
        onDispose {
            client.releaseTerminal(agentId)
            client.releaseViewSize(agentId)
        }
    }

    if (merging && agent != null) {
        MergeTaskDialog(
            taskId = agent.taskId,
            client = client,
            onDismiss = { merging = false },
            onMerged = {
                merging = false
                onBack()
            },
        )
    }

    fixingCiTask?.let { taskId ->
        FixCiDialog(
            taskId = taskId,
            client = client,
            onDismiss = { fixingCiTask = null },
            onSent = { fixingCiTask = null },
        )
    }

    cloudTask?.let { taskId ->
        CloudHandoffDialog(taskId = taskId, client = client, onDismiss = { cloudTask = null })
    }

    if (closing && agent != null) {
        CloseTaskDialog(
            taskName = agent.taskName,
            close = { force -> client.closeTask(agent.taskId, force) },
            onDismiss = { closing = false },
            onClosed = {
                closing = false
                onBack()
            },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (!terminalExpanded) Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        navigationIconContentColor = MaterialTheme.colorScheme.primary,
                    ),
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                agent?.taskName ?: "Agent",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            TaskHeaderSubtitle(
                                agent,
                                (agent?.let(::agentStatusLabel) ?: statusLabel(state)) + (pageLabel?.let { " · $it" } ?: ""),
                            )
                        }
                    },
                    actions = {
                        if (tab == AgentTab.TERMINAL && !noTerminal && !projectChatOffline) {
                            IconToggleButton(
                                checked = selection != null,
                                enabled = selection != null || snapshot.rows.isNotEmpty(),
                                onCheckedChange = { on ->
                                    if (on) selectVisibleTick++ else selection = null
                                },
                            ) {
                                Icon(
                                    Icons.Filled.ContentCopy,
                                    contentDescription = if (selection != null) "Clear selection" else "Select terminal text",
                                )
                            }
                            IconButton(onClick = { terminalExpanded = true }) {
                                Icon(Icons.Filled.Fullscreen, contentDescription = "Expand terminal")
                            }
                        }
                        if (agent != null && projectChatId == null && state.canControl) {
                            TaskActionsMenu(
                                onFixCi = if (agent.ci == "failure") ({ fixingCiTask = agent.taskId }) else null,
                                onMerge = { merging = true },
                                onContinueInCloud = { cloudTask = agent.taskId },
                                onClose = { closing = true },
                            )
                        }
                    },
                )
                if (showTaskUsageGauge) {
                    TaskUsageGauge(
                        agentName = agent?.agentName,
                        client = client,
                        connected = state.status == ConnectionStatus.CONNECTED,
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = AppTheme.extra.border)
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
        ) {
            if (!terminalExpanded && projectChatId == null) PrimaryTabRow(
                selectedTabIndex = tab.ordinal,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                divider = { HorizontalDivider(thickness = 1.dp, color = AppTheme.extra.border) },
            ) {
                AgentTab.entries.forEach {
                    Tab(
                        selected = tab == it,
                        onClick = {
                            tab = it
                            selection = null
                        },
                        text = {
                            Text(
                                it.label,
                                fontWeight = if (tab == it) FontWeight.Bold else FontWeight.Normal,
                            )
                        },
                    )
                }
            }
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    if (targetState.ordinal > initialState.ordinal) {
                        (slideInHorizontally(animationSpec = tween(220)) { width -> width / 4 } + fadeIn(tween(180)))
                            .togetherWith(slideOutHorizontally(animationSpec = tween(200)) { width -> -width / 4 } + fadeOut(tween(160)))
                    } else {
                        (slideInHorizontally(animationSpec = tween(220)) { width -> -width / 4 } + fadeIn(tween(180)))
                            .togetherWith(slideOutHorizontally(animationSpec = tween(200)) { width -> width / 4 } + fadeOut(tween(160)))
                    }
                },
                modifier = Modifier.weight(1f),
                label = "agentTabTransition",
            ) { currentTab ->
                when (currentTab) {
                    AgentTab.TERMINAL -> if (noTerminal || projectChatOffline) {
                        val isSuspended = agent.suspended && !agent.collapsed
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    when {
                                        projectChatOffline -> "Project chat is not running"
                                        isSuspended -> "This agent is suspended on your computer."
                                        else -> "This task is minimized on your computer."
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    when {
                                        projectChatOffline ->
                                            "Messages you send wait on your computer and go to Project chat once it runs. With Keep Project chat running on there, it runs whenever Parallel Code is open."
                                        isSuspended -> "Resume it on desktop to continue terminal interaction."
                                        else -> "Expand it on desktop to resume terminal interaction."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AppTheme.extra.textMuted,
                                )
                            }
                        }
                    } else {
                        Box(Modifier.fillMaxSize()) {
                            TerminalText(
                                snapshot = snapshot,
                                selection = selection,
                                onSelectionChange = { selection = it },
                                selectVisibleTick = selectVisibleTick,
                                modifier = Modifier.fillMaxSize(),
                                alwaysFollow = alwaysFollowOutput,
                                fitToView = sizeTerminal,
                                onViewSize = { cols, rows -> viewSize = cols to rows },
                                onPagerLockedChange = onPagerLockedChange,
                                onWheel = if (snapshot.alternateScreen && state.canControl && selection == null) {
                                    { wheelLines: Int -> client.scrollTerminal(agentId, wheelLines) }
                                } else {
                                    null
                                },
                                // Keeps an agent's prompt clear of the Next task pill below it.
                                bottomInset = if (nextNeedingYou != null) 44.dp else 0.dp,
                            )
                            // Jump straight to the next task waiting on you, as the phone web UI does.
                            nextNeedingYou?.let { next ->
                                TerminalPill(
                                    "Next task →",
                                    onClick = { onOpenTask(next.agentId) },
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(start = 16.dp, bottom = 12.dp)
                                        .semantics { contentDescription = "Next task needing you: ${next.taskName}" },
                                )
                            }
                            if (terminalExpanded) {
                                IconButton(
                                    onClick = { terminalExpanded = false },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp),
                                ) {
                                    Icon(
                                        Icons.Filled.FullscreenExit,
                                        contentDescription = "Restore terminal layout",
                                        tint = AppTheme.extra.textMuted,
                                    )
                                }
                            }
                        }
                    }
                    AgentTab.NOTES -> if (agent != null) {
                        NotesPane(agent.taskId, state.canControl, client, Modifier.fillMaxSize())
                    } else {
                        Text(
                            "This agent is no longer running.",
                            Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            color = AppTheme.extra.textMuted,
                        )
                    }
                    AgentTab.CHANGES -> if (agent != null) {
                        DiffPane(agent.taskId, client, Modifier.fillMaxSize())
                    } else {
                        Text(
                            "This agent is no longer running.",
                            Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            color = AppTheme.extra.textMuted,
                        )
                    }
                }
            }
            if (!state.canControl) {
                Spacer(Modifier.height(8.dp))
                PairBanner(onPair)
                Spacer(Modifier.height(8.dp))
            } else if (tab == AgentTab.TERMINAL && !noTerminal) {
                ReplyBox(
                    agentId = projectChatId?.let { "project-chat:$it" } ?: agentId,
                    compact = terminalExpanded,
                    quickReplies = quickReplies,
                    sendQuickReplies = sendQuickReplies,
                    working = agent?.running == true &&
                        (agent.attention == "active" || agent.attention == "shell_busy"),
                    promptHistory = promptHistory,
                    needsInput = agent?.attention == "needs_input",
                    sendsLineBreaksAsSpaces = projectChatId == null && !buffer.screen.bracketedPaste,
                    keysEnabled = !projectChatOffline,
                    queuedNotice = projectChatQueued,
                    allowShellMode = projectChatId == null,
                    send = { draft, shell ->
                        if (projectChatId != null) {
                            val result = client.sendProjectChatMessage(projectChatId, draft.trim())
                            projectChatQueued = if (result.status == "waiting") {
                                result.reason?.takeIf { it.isNotBlank() }?.let { "Your message waits. $it" }
                                    ?: "Your message waits for Project chat on your computer."
                            } else {
                                null
                            }
                        } else {
                            val data = messageForTerminal(draft, buffer.screen.bracketedPaste)
                            if (data.isNotEmpty()) {
                                client.sendInput(agentId, data, submit = true, prefixKey = if (shell) "!" else null)
                            }
                        }
                    },
                    sendKey = { client.sendInput(agentId, it, submit = false) },
                )
            }
        }
    }
}

/**
 * Confirms closing a task, as the desktop's Close task dialog does. The first confirm asks the
 * desktop to close only if no work would be lost; if it answers with warnings, they are shown and
 * a second confirm forces the close.
 */
@Composable
internal fun CloseTaskDialog(
    taskName: String,
    close: suspend (force: Boolean) -> List<String>,
    onDismiss: () -> Unit,
    onClosed: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var warnings by remember { mutableStateOf<List<String>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val force = warnings.isNotEmpty()
        busy = true
        error = null
        scope.launch {
            try {
                val refused = close(force)
                if (refused.isEmpty()) onClosed() else warnings = refused
            } catch (e: ApiException) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        title = { Text("Close task?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "“$taskName” closes on your computer: its agents and shells stop, and its worktree, if any, is removed.",
                    color = AppTheme.extra.textMuted,
                )
                warnings.forEach {
                    Text(
                        it,
                        Modifier
                            .fillMaxWidth()
                            .background(AppTheme.extra.warningBannerBg)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        color = AppTheme.extra.warningText,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = ::submit, enabled = !busy) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(
                        if (warnings.isEmpty()) "Close" else "Close anyway",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
        },
    )
}

private enum class AgentTab(val label: String) { TERMINAL("Terminal"), CHANGES("Changes"), NOTES("Notes") }

/** Keys agent TUIs ask for that a phone keyboard can't type, as in the phone web UI. */
private val QUICK_KEYS = listOf(
    "Enter" to "\r",
    "Esc" to "\u001b",
    "→" to "\u001b[C",
    "↑" to "\u001b[A",
    "↓" to "\u001b[B",
    "/" to "/",
    "Ctrl+C" to "\u0003",
    "Ctrl+D" to "\u0004",
    "Clear" to "\u000c",
    // Last, so the keys users already know keep their place in the scrolling row.
    // Claude Code switches modes on Shift+Tab; ← switches tabs in its dialogs.
    "⇧Tab" to "\u001b[Z",
    "←" to "\u001b[D",
)

private data class CellGeometry(
    val leftScreenX: Float,
    val rightScreenX: Float,
    val topScreenY: Float,
    val bottomScreenY: Float,
)

private data class ActiveSelectionDrag(
    val kind: SelectionDragKind,
    val pointerScreen: Offset,
    val grabOffset: Offset,
)

private sealed interface SelectionDragKind {
    data class LongPress(val initialWord: TerminalSelection) : SelectionDragKind
    data class Handle(val fixedAnchor: TerminalCell) : SelectionDragKind
}

private sealed interface TerminalTouchOutcome {
    data class Tapped(val position: Offset, val uptimeMillis: Long) : TerminalTouchOutcome
    data object Cancelled : TerminalTouchOutcome
}

@Composable
private fun TerminalText(
    snapshot: TerminalSnapshot,
    selection: TerminalSelection?,
    onSelectionChange: (TerminalSelection?) -> Unit,
    selectVisibleTick: Int,
    modifier: Modifier,
    alwaysFollow: Boolean,
    fitToView: Boolean,
    onViewSize: (cols: Int, rows: Int) -> Unit,
    onPagerLockedChange: (Boolean) -> Unit = {},
    /** Takes the drag the terminal cannot follow, as mouse-wheel lines for a full-screen agent. */
    onWheel: ((lines: Int) -> Unit)? = null,
    /** Room kept under the newest line for a pill floating over the terminal's bottom. */
    bottomInset: Dp = 0.dp,
) {
    // The terminal follows the active look, as it does on the desktop: its own ANSI
    // set over the look's panel background.
    val look = AppTheme.palette
    val palette = remember(look) { TerminalPalette.forLook(look) }
    val selectionAccent = MaterialTheme.colorScheme.primary
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val uriHandler = LocalUriHandler.current
    // A lazy list lays out only the lines on screen; history lines keep their style runs between
    // frames, so a spinner repainting one row no longer rebuilds thousands of lines.
    val list = rememberLazyListState()
    val visibleLayouts = remember { mutableStateMapOf<Int, TextLayoutResult>() }
    val scope = rememberCoroutineScope()
    var follow by remember { mutableStateOf(true) }
    val isNearBottom by remember { derivedStateOf { !list.canScrollForward } }
    var hasNewOutputWhileScrolled by remember { mutableStateOf(false) }
    // Pinching magnifies the whole terminal, as a picture would, rather than reflowing its text.
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var activeDrag by remember { mutableStateOf<ActiveSelectionDrag?>(null) }
    var copiedTick by remember { mutableIntStateOf(0) }
    var showCopied by remember { mutableStateOf(false) }
    LaunchedEffect(copiedTick) {
        if (copiedTick > 0) {
            showCopied = true
            delay(1_400)
            showCopied = false
        }
    }
    // A zoomed terminal pans sideways under one finger, and an active selection drags handles
    // horizontally; lock the task pager in both states so sideways drags don't switch tasks.
    val pagerLocked by remember(selection) { derivedStateOf { zoom > 1f || selection != null } }
    val zoomed by remember { derivedStateOf { zoom > 1f } }
    val currentOnPagerLockedChange by rememberUpdatedState(onPagerLockedChange)
    LaunchedEffect(pagerLocked) { currentOnPagerLockedChange(pagerLocked) }
    DisposableEffect(Unit) { onDispose { currentOnPagerLockedChange(false) } }
    val wheel = remember { AgentWheel() }
    SideEffect { wheel.onWheel = onWheel }

    val currentSnapshot by rememberUpdatedState(snapshot)
    val currentSelection by rememberUpdatedState(selection)
    val currentOnSelectionChange by rememberUpdatedState(onSelectionChange)
    val currentActiveDrag by rememberUpdatedState(activeDrag)

    LaunchedEffect(selectVisibleTick) {
        if (selectVisibleTick > 0) {
            val visible = list.layoutInfo.visibleItemsInfo
            val first = visible.firstOrNull()?.index ?: 0
            val last = visible.lastOrNull()?.index ?: currentSnapshot.rows.lastIndex
            currentOnSelectionChange(selectVisible(currentSnapshot, first, last))
        }
    }

    // Follow output only while parked at the bottom, decided where each scroll ends. Deciding at
    // the start instead kept follow on for a scroll that began at the bottom (the usual case), so
    // an agent that redraws constantly (Claude's spinner) snapped the view back on its next frame.
    // With "Always scroll to latest output" on, a scroll only holds the view while the finger is down.
    LaunchedEffect(list.isScrollInProgress, alwaysFollow) {
        if (!list.isScrollInProgress) {
            follow = alwaysFollow || isNearBottom
            if (follow) hasNewOutputWhileScrolled = false
        }
    }

    LaunchedEffect(snapshot, selection == null) {
        if (selection != null) return@LaunchedEffect
        if (follow && !list.isScrollInProgress) {
            withFrameNanos {}
            // A scroll or selection may have started during that frame.
            if (currentSelection == null && follow && !list.isScrollInProgress && snapshot.rows.isNotEmpty()) {
                list.scrollToItem(snapshot.rows.lastIndex)
            }
        } else if (!isNearBottom) {
            hasNewOutputWhileScrolled = true
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color(palette.background))
            .clipToBounds(),
    ) {
        // The PTY keeps the desktop's size, which rarely matches the phone. Size the font so its
        // columns span the screen width, and anchor a screen shorter than the view to the bottom,
        // next to the reply box, as a terminal window would. Rows never wrap: a wrapped row breaks
        // the agent's layout mid-line, so a wide terminal shrinks instead and pinching reads it.
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val paddingStartPx = with(density) { TERMINAL_PADDING_H.toPx() }
        val paddingPx = with(density) { (TERMINAL_PADDING_H * 2).roundToPx() }
        val textWidthPx = constraints.maxWidth - paddingPx
        val charPxAt10 = remember(measurer) {
            measurer.measure("0".repeat(10), terminalTextStyle(10.sp)).size.width / 10f
        }
        val autoFont = fittedTerminalFont(textWidthPx, snapshot.cols, charPxAt10).sp
        val phoneFont = TERMINAL_FONT
        val fontSize = if (fitToView) phoneFont else autoFont
        val charWidthPx = remember(measurer, fontSize, density) {
            measurer.measure("0".repeat(10), terminalTextStyle(fontSize)).size.width / 10f
        }
        val currentCharWidthPx by rememberUpdatedState(charWidthPx)
        // Full-screen agents scroll about three lines per wheel notch, so a notch per three rows
        // keeps the transcript roughly under the finger (matches src/remote/AgentDetail.tsx).
        SideEffect { wheel.linePx = with(density) { (fontSize * 1.27f).toPx() } * ROWS_PER_WHEEL_NOTCH }

        val viewPaddingPx = with(density) { 16.dp.roundToPx() }
        val viewWidthPx = constraints.maxWidth
        val viewHeightPx = constraints.maxHeight
        val handleRadiusPx = with(density) { SELECTION_HANDLE_RADIUS.toPx() }
        val handleHitHalfPx = with(density) { SELECTION_HANDLE_HIT_HALF.toPx() }
        val autoScrollEdgePx = with(density) { 44.dp.toPx() }
        val autoScrollMaxSpeedPx = with(density) { 18.dp.toPx() }

        // A smaller view (the keyboard opening, leaving expanded mode) must not reveal an empty band.
        LaunchedEffect(viewWidthPx, viewHeightPx) {
            pan = clampPan(pan, zoom, viewWidthPx.toFloat(), viewHeightPx.toFloat())
        }
        LaunchedEffect(textWidthPx, viewHeightPx, phoneFont, density) {
            val probe = measurer.measure("0".repeat(10), terminalTextStyle(phoneFont))
            val viewCols = (textWidthPx / (probe.size.width / 10f)).toInt()
            val viewRows = ((viewHeightPx - viewPaddingPx) / probe.size.height.toFloat()).toInt()
            if (viewCols > 0 && viewRows > 0) onViewSize(viewCols.coerceAtMost(500), viewRows.coerceAtMost(500))
        }

        fun hitTestCell(screenPos: Offset, clampPastLineEnd: Boolean = true): TerminalCell? {
            val snap = currentSnapshot
            val layoutInfo = list.layoutInfo
            val items = layoutInfo.visibleItemsInfo
            if (items.isEmpty() || snap.rows.isEmpty()) return null
            val contentPos = screenToContent(screenPos, pan, zoom)
            val startOff = layoutInfo.viewportStartOffset
            val item = items.firstOrNull { info ->
                val top = info.offset - startOff
                contentPos.y >= top && contentPos.y < top + info.size
            } ?: if (clampPastLineEnd) {
                if (contentPos.y < items.first().offset - startOff) items.first() else items.last()
            } else {
                return null
            }
            val rowIndex = item.index.coerceIn(0, snap.rows.lastIndex)
            val rowLen = selectableRowLength(snap.rows, rowIndex)
            val rawLocalX = contentPos.x - paddingStartPx
            if (!clampPastLineEnd && (rawLocalX < 0f || rowLen == 0)) return null
            val localX = rawLocalX.coerceAtLeast(0f)
            val col = if (rowLen == 0) {
                0
            } else {
                val layout = visibleLayouts[rowIndex]
                val raw = if (layout != null && layout.layoutInput.text.isNotEmpty() && localX <= layout.getLineRight(0)) {
                    val textLen = layout.layoutInput.text.length
                    val localY = (contentPos.y - (item.offset - startOff))
                        .coerceIn(0f, (item.size - 1).coerceAtLeast(0).toFloat())
                    val cand = layout.getOffsetForPosition(Offset(localX, localY))
                    when {
                        cand >= textLen -> textLen - 1
                        cand > 0 && localX < layout.getBoundingBox(cand).left -> cand - 1
                        else -> cand
                    }
                } else if (!clampPastLineEnd) {
                    return null
                } else if (currentCharWidthPx > 0f) {
                    (localX / currentCharWidthPx).toInt()
                } else {
                    0
                }
                if (!clampPastLineEnd && raw !in 0 until rowLen) return null
                val clamped = raw.coerceIn(0, rowLen - 1)
                val text = snap.rows[rowIndex].plainText()
                if (clamped in 1 until text.length && text[clamped].isLowSurrogate() && text[clamped - 1].isHighSurrogate()) {
                    clamped - 1
                } else {
                    clamped
                }
            }
            return TerminalCell(snap.baseLine + rowIndex, col)
        }

        fun cellGeometry(cell: TerminalCell): CellGeometry? {
            val snap = currentSnapshot
            val rowIndex = (cell.line - snap.baseLine).toInt()
            if (rowIndex !in snap.rows.indices) return null
            val layoutInfo = list.layoutInfo
            val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == rowIndex } ?: return null
            val rowTopY = (item.offset - layoutInfo.viewportStartOffset).toFloat()
            val rowBottomY = rowTopY + item.size
            val rowLen = selectableRowLength(snap.rows, rowIndex)
            val layout = visibleLayouts[rowIndex]
            val (leftX, rightX) = if (rowLen == 0) {
                0f to currentCharWidthPx
            } else {
                val col = cell.col.coerceIn(0, rowLen - 1)
                if (layout != null && col < layout.layoutInput.text.length) {
                    val box = layout.getBoundingBox(col)
                    val text = layout.layoutInput.text.text
                    val right = if (col + 1 < text.length && text[col].isHighSurrogate() && text[col + 1].isLowSurrogate()) {
                        maxOf(box.right, layout.getBoundingBox(col + 1).right)
                    } else {
                        box.right
                    }
                    box.left to right
                } else {
                    (col * currentCharWidthPx) to ((col + 1) * currentCharWidthPx)
                }
            }
            val topLeft = contentToScreen(Offset(paddingStartPx + leftX, rowTopY), pan, zoom)
            val bottomRight = contentToScreen(Offset(paddingStartPx + rightX, rowBottomY), pan, zoom)
            return CellGeometry(
                leftScreenX = topLeft.x,
                rightScreenX = bottomRight.x,
                topScreenY = topLeft.y,
                bottomScreenY = bottomRight.y,
            )
        }

        fun updateSelectionForDrag(drag: ActiveSelectionDrag) {
            val cell = hitTestCell(drag.pointerScreen + drag.grabOffset) ?: return
            val next = when (val kind = drag.kind) {
                is SelectionDragKind.LongPress -> extendFromWord(kind.initialWord, cell)
                is SelectionDragKind.Handle -> TerminalSelection(anchor = kind.fixedAnchor, focus = cell)
            }
            if (next != currentSelection) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                currentOnSelectionChange(next)
            }
        }

        // Auto-scroll when a handle or long-press drag approaches the top or bottom edge.
        LaunchedEffect(activeDrag != null) {
            if (activeDrag == null) return@LaunchedEffect
            while (true) {
                withFrameNanos {}
                val drag = currentActiveDrag ?: break
                val speed = autoScrollSpeedPx(
                    pointerY = drag.pointerScreen.y,
                    viewportHeight = viewHeightPx.toFloat(),
                    edgePx = autoScrollEdgePx,
                    maxSpeedPx = autoScrollMaxSpeedPx,
                )
                if (speed != 0f) {
                    val scrolled = list.scrollBy(speed / zoom)
                    if (scrolled != 0f) updateSelectionForDrag(drag)
                }
            }
        }

        val startGeom = selection?.let { cellGeometry(it.start) }
        val endGeom = selection?.let { cellGeometry(it.end) }
        val currentStartGeom by rememberUpdatedState(startGeom)
        val currentEndGeom by rememberUpdatedState(endGeom)
        val maxHandleTipY = (viewHeightPx - handleRadiusPx * 2f).coerceAtLeast(0f)

        // Interactive terminal surface: handle drag, pinch-zoom, and unified tap/double-tap/long-press
        // all live on this ancestor so nothing consumes down before long-press can trigger.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(wheel)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val sel = currentSelection ?: return@awaitEachGesture
                        val sGeom = currentStartGeom
                        val eGeom = currentEndGeom
                        val startCenter = sGeom?.let {
                            val tipY = it.bottomScreenY.coerceAtMost(maxHandleTipY)
                            Offset(it.leftScreenX - handleRadiusPx, tipY + handleRadiusPx)
                        }
                        val endCenter = eGeom?.let {
                            val tipY = it.bottomScreenY.coerceAtMost(maxHandleTipY)
                            Offset(it.rightScreenX + handleRadiusPx, tipY + handleRadiusPx)
                        }

                        fun hitDistanceSq(center: Offset?): Float? {
                            if (center == null) return null
                            val dx = down.position.x - center.x
                            val dy = down.position.y - center.y
                            return if (kotlin.math.abs(dx) <= handleHitHalfPx && kotlin.math.abs(dy) <= handleHitHalfPx) {
                                dx * dx + dy * dy
                            } else {
                                null
                            }
                        }

                        val startDist = hitDistanceSq(startCenter)
                        val endDist = hitDistanceSq(endCenter)
                        val (picked, targetGeom) = when {
                            startDist != null && sGeom != null && (endDist == null || startDist <= endDist) ->
                                SelectionHandle.START to sGeom
                            endDist != null && eGeom != null ->
                                SelectionHandle.END to eGeom
                            else -> return@awaitEachGesture
                        }

                        down.consume()
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val cellCenter = Offset(
                            (targetGeom.leftScreenX + targetGeom.rightScreenX) / 2f,
                            (targetGeom.topScreenY + targetGeom.bottomScreenY) / 2f,
                        )
                        val fixedAnchor = if (picked == SelectionHandle.START) sel.end else sel.start
                        var drag = ActiveSelectionDrag(
                            kind = SelectionDragKind.Handle(fixedAnchor),
                            pointerScreen = down.position,
                            grabOffset = cellCenter - down.position,
                        )
                        activeDrag = drag
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                if (event.changes.count { it.pressed } >= 2) break
                                if (change.positionChanged()) {
                                    change.consume()
                                    drag = drag.copy(pointerScreen = change.position)
                                    activeDrag = drag
                                    updateSelectionForDrag(drag)
                                }
                            }
                        } finally {
                            activeDrag = null
                        }
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        do {
                            // The Initial pass runs before the list's own scrolling, so two fingers
                            // zoom and pan here while one finger still scrolls the history.
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size >= 2) {
                                activeDrag = null
                                val next = (zoom * event.calculateZoom()).coerceIn(1f, MAX_TERMINAL_ZOOM)
                                val centroid = event.calculateCentroid(useCurrent = true)
                                pan = clampPan(
                                    centroid - (centroid - pan) * (next / zoom) + event.calculatePan(),
                                    next,
                                    size.width.toFloat(),
                                    size.height.toFloat(),
                                )
                                zoom = next
                                event.changes.forEach { it.consume() }
                            } else if (pressed.size == 1 && zoom > 1f && !pressed[0].isConsumed && currentActiveDrag == null) {
                                // The list only scrolls vertically: one finger pans sideways too.
                                val dx = pressed[0].positionChange().x
                                pan = clampPan(pan + Offset(dx, 0f), zoom, size.width.toFloat(), size.height.toFloat())
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .pointerInput(Unit) {
                    var lastTapUptime = 0L
                    var lastTapPos = Offset.Zero
                    val doubleTapSlopPx = 48.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Main)
                        val downPos = down.position
                        val touchSlop = viewConfiguration.touchSlop
                        var latestPos = downPos
                        var outcome: TerminalTouchOutcome? = null

                        val completedBeforeTimeout = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || change.isConsumed || event.changes.count { it.pressed } >= 2) {
                                    outcome = TerminalTouchOutcome.Cancelled
                                    return@withTimeoutOrNull Unit
                                }
                                latestPos = change.position
                                if (!change.pressed) {
                                    outcome = TerminalTouchOutcome.Tapped(change.position, change.uptimeMillis)
                                    return@withTimeoutOrNull Unit
                                }
                                if ((change.position - downPos).getDistance() > touchSlop) {
                                    outcome = TerminalTouchOutcome.Cancelled
                                    return@withTimeoutOrNull Unit
                                }
                            }
                        }

                        if (completedBeforeTimeout != null) {
                            val tapped = outcome as? TerminalTouchOutcome.Tapped ?: return@awaitEachGesture
                            if (currentSelection != null) {
                                currentOnSelectionChange(null)
                                lastTapUptime = 0L
                            } else {
                                val dt = tapped.uptimeMillis - lastTapUptime
                                val withinDoubleTap = dt in 1..viewConfiguration.doubleTapTimeoutMillis &&
                                    (tapped.position - lastTapPos).getDistance() <= doubleTapSlopPx
                                if (withinDoubleTap && zoom > 1f) {
                                    zoom = 1f
                                    pan = Offset.Zero
                                    lastTapUptime = 0L
                                } else {
                                    val url = hitTestCell(tapped.position, clampPastLineEnd = false)
                                        ?.let { webUrlAt(currentSnapshot, it) }
                                    if (url != null) {
                                        lastTapUptime = 0L
                                        openWebUrl(uriHandler, url)
                                    } else {
                                        lastTapUptime = tapped.uptimeMillis
                                        lastTapPos = tapped.position
                                    }
                                }
                            }
                            return@awaitEachGesture
                        }

                        // Long-press fired: highlight the token under the finger and capture drag on
                        // Initial pass so LazyColumn and HorizontalPager cannot steal vertical or
                        // horizontal drags while extending the highlight.
                        val cell = hitTestCell(latestPos) ?: return@awaitEachGesture
                        val word = wordSelectionAt(currentSnapshot, cell) ?: return@awaitEachGesture
                        lastTapUptime = 0L
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnSelectionChange(word)
                        var drag = ActiveSelectionDrag(
                            kind = SelectionDragKind.LongPress(word),
                            pointerScreen = latestPos,
                            grabOffset = Offset.Zero,
                        )
                        activeDrag = drag
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                if (event.changes.count { it.pressed } >= 2) break
                                if (change.positionChanged()) {
                                    change.consume()
                                    drag = drag.copy(pointerScreen = change.position)
                                    activeDrag = drag
                                    updateSelectionForDrag(drag)
                                }
                            }
                        } finally {
                            activeDrag = null
                        }
                    }
                },
        ) {
            LazyColumn(
                state = list,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = zoom
                        scaleY = zoom
                        translationX = pan.x
                        translationY = pan.y
                    },
                contentPadding = PaddingValues(
                    start = TERMINAL_PADDING_H,
                    end = TERMINAL_PADDING_H,
                    top = 8.dp,
                    bottom = 8.dp + bottomInset,
                ),
                verticalArrangement = Arrangement.Bottom,
            ) {
                items(snapshot.rows.size) { i ->
                    val row = snapshot.rows[i]
                    val highlight = rowHighlight(snapshot, selection, i)
                    val linkRanges = remember(snapshot, i) { webUrlRangesOnRow(snapshot, i) }
                    val text = remember(row.spans, palette, highlight, linkRanges, selectionAccent, look.dark) {
                        terminalLine(row.spans, palette, highlight, linkRanges, selectionAccent, look.dark)
                    }
                    DisposableEffect(i) {
                        onDispose { visibleLayouts.remove(i) }
                    }
                    Text(
                        text = text,
                        color = Color(palette.foreground),
                        style = terminalTextStyle(fontSize),
                        softWrap = false,
                        onTextLayout = { visibleLayouts[i] = it },
                    )
                }
            }

            // Pure visual teardrop handles in screen space: never scale with zoom and never block touches.
            if (selection != null) {
                val handleFill = MaterialTheme.colorScheme.primary
                val handleOutline = Color(palette.background)
                Canvas(Modifier.fillMaxSize()) {
                    startGeom?.let { g ->
                        drawTeardropHandle(
                            tip = Offset(g.leftScreenX, g.bottomScreenY.coerceAtMost(maxHandleTipY)),
                            radius = handleRadiusPx,
                            isStart = true,
                            fill = handleFill,
                            outline = handleOutline,
                        )
                    }
                    endGeom?.let { g ->
                        drawTeardropHandle(
                            tip = Offset(g.rightScreenX, g.bottomScreenY.coerceAtMost(maxHandleTipY)),
                            radius = handleRadiusPx,
                            isStart = false,
                            fill = handleFill,
                            outline = handleOutline,
                        )
                    }
                }
            }
        }

        // Vertical scrollbar indicator along the right edge
        TerminalVerticalScrollbar(
            list = list,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .padding(end = 2.dp, top = 4.dp, bottom = 4.dp),
        )

        if (zoomed && selection == null && !showCopied) {
            ZoomResetPill(
                zoom = { zoom },
                onClick = {
                    zoom = 1f
                    pan = Offset.Zero
                },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
                    .semantics { contentDescription = "Reset terminal zoom" },
            )
        }

        if (showCopied) {
            TerminalPill(
                "Copied",
                onClick = { showCopied = false },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
                    .semantics { contentDescription = "Copied to clipboard" },
            )
        }

        if (selection != null && activeDrag == null) {
            var barSize by remember { mutableStateOf(IntSize.Zero) }
            val marginPx = with(density) { 8.dp.roundToPx() }
            val anchorCenterX = when {
                startGeom != null && endGeom != null -> (startGeom.leftScreenX + endGeom.rightScreenX) / 2f
                startGeom != null -> startGeom.leftScreenX
                endGeom != null -> endGeom.rightScreenX
                else -> null
            }
            val (barX, barY) = toolbarOffsetPx(
                boxWidth = viewWidthPx,
                boxHeight = viewHeightPx,
                barWidth = barSize.width,
                barHeight = barSize.height,
                marginPx = marginPx,
                startTopY = startGeom?.topScreenY,
                endBottomY = endGeom?.bottomScreenY,
                anchorCenterX = anchorCenterX,
                handleHeightPx = handleRadiusPx * 2f,
            )
            val selectedUrl = remember(snapshot, selection) {
                singleWebUrlOrNull(extractSelectedText(snapshot, selection))
            }
            SelectionActionBar(
                onCopy = {
                    val text = extractSelectedText(snapshot, selection)
                    if (text.isNotEmpty()) {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("Terminal output", text))
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        copiedTick++
                    }
                    onSelectionChange(null)
                },
                onOpenUrl = selectedUrl?.let { url ->
                    {
                        openWebUrl(uriHandler, url)
                        onSelectionChange(null)
                    }
                },
                onSelectAll = {
                    onSelectionChange(selectAll(snapshot))
                },
                onDismiss = { onSelectionChange(null) },
                modifier = Modifier
                    .offset { IntOffset(barX, barY) }
                    .onSizeChanged { barSize = it },
            )
        }

        // Floating jump-to-bottom / new-output pill button
        AnimatedVisibility(
            visible = !isNearBottom && selection == null,
            enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 2 },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(180)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 12.dp),
        ) {
            val jumpInteractionSource = remember { MutableInteractionSource() }
            val isPressed by jumpInteractionSource.collectIsPressedAsState()
            val scale by animateFloatAsState(
                targetValue = if (isPressed) 0.94f else 1f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
                label = "jumpToBottomScale",
            )
            Surface(
                onClick = {
                    follow = true
                    hasNewOutputWhileScrolled = false
                    scope.launch { if (snapshot.rows.isNotEmpty()) list.animateScrollToItem(snapshot.rows.lastIndex) }
                },
                interactionSource = jumpInteractionSource,
                shape = RoundedCornerShape(20.dp),
                color = if (hasNewOutputWhileScrolled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, if (hasNewOutputWhileScrolled) MaterialTheme.colorScheme.primary else AppTheme.extra.border),
                shadowElevation = 6.dp,
                modifier = Modifier.graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (hasNewOutputWhileScrolled) "↓ New output" else "↓ Latest",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (hasNewOutputWhileScrolled) MaterialTheme.colorScheme.onPrimaryContainer else AppTheme.extra.textPrimary,
                    )
                }
            }
        }
    }
}

private val SELECTION_HANDLE_RADIUS = 10.dp
private val SELECTION_HANDLE_HIT_HALF = 24.dp

/** Draws a Material-style teardrop handle whose sharp corner touches [tip]. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTeardropHandle(
    tip: Offset,
    radius: Float,
    isStart: Boolean,
    fill: Color,
    outline: Color,
) {
    val cx = if (isStart) tip.x - radius else tip.x + radius
    val cy = tip.y + radius
    val oval = Rect(cx - radius, cy - radius, cx + radius, cy + radius)
    val path = Path().apply {
        moveTo(tip.x, tip.y)
        if (isStart) {
            lineTo(cx + radius, cy)
            arcTo(oval, startAngleDegrees = 0f, sweepAngleDegrees = 270f, forceMoveTo = false)
        } else {
            lineTo(cx, cy - radius)
            arcTo(oval, startAngleDegrees = -90f, sweepAngleDegrees = 270f, forceMoveTo = false)
        }
        close()
    }
    drawPath(path, color = fill)
    drawPath(path, color = outline, style = Stroke(width = 1.5.dp.toPx()))
}

/** Floating Copy / All / Clear bar anchored near the live terminal selection. */
@Composable
private fun SelectionActionBar(
    onCopy: () -> Unit,
    onOpenUrl: (() -> Unit)? = null,
    onSelectAll: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, AppTheme.extra.border),
        shadowElevation = 6.dp,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.height(38.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxHeight()
                    .clickable(onClick = onCopy)
                    .padding(horizontal = 14.dp),
            ) {
                Icon(
                    Icons.Filled.ContentCopy,
                    contentDescription = null,
                    tint = AppTheme.extra.textPrimary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    "Copy",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = AppTheme.extra.textPrimary,
                )
            }
            if (onOpenUrl != null) {
                Box(Modifier.width(1.dp).height(18.dp).background(AppTheme.extra.border))
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxHeight()
                        .clickable(onClick = onOpenUrl)
                        .padding(horizontal = 12.dp),
                ) {
                    Text(
                        "Open",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = AppTheme.extra.link,
                    )
                }
            }
            Box(Modifier.width(1.dp).height(18.dp).background(AppTheme.extra.border))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxHeight()
                    .clickable(onClick = onSelectAll)
                    .padding(horizontal = 12.dp),
            ) {
                Text(
                    "All",
                    style = MaterialTheme.typography.labelLarge,
                    color = AppTheme.extra.textPrimary,
                )
            }
            Box(Modifier.width(1.dp).height(18.dp).background(AppTheme.extra.border))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxHeight()
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 10.dp)
                    .semantics { contentDescription = "Clear selection" },
            ) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = null,
                    tint = AppTheme.extra.textMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/**
 * Turns the drag or fling a full-screen agent's terminal cannot follow into mouse-wheel lines for the agent,
 * as scrolling over the desktop pane does: the agent keeps its transcript out of the history.
 */
internal class AgentWheel : NestedScrollConnection {
    var onWheel: ((lines: Int) -> Unit)? = null
    var linePx = 0f
    private var pending = 0f

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        val turn = onWheel
        if (turn == null || linePx <= 0f) return Offset.Zero
        // Compose sends fling frames as SideEffect. Consume them too so the list's
        // existing fling decelerates naturally instead of stopping at the first frame.
        // Dragging down reveals what came before, so the wheel turns up (negative lines).
        pending -= available.y
        val lines = (pending / linePx).toInt()
        if (lines != 0) {
            pending -= lines * linePx
            turn(lines)
        }
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        pending = 0f
        return Velocity.Zero
    }
}

private const val ROWS_PER_WHEEL_NOTCH = 3
private val TERMINAL_PADDING_H = 12.dp
private val TERMINAL_FONT = 11.sp

/**
 * The terminal's whole text style, measured and drawn alike. A Text left to inherit the theme's
 * body style picks up its 0.5sp letter spacing, which the font fit never measured, so wide rows ran
 * past the right edge.
 */
private fun terminalTextStyle(fontSize: TextUnit) =
    TextStyle(fontFamily = AppFonts.mono, fontSize = fontSize, lineHeight = fontSize * 1.27f)

private const val MAX_TERMINAL_ZOOM = 4f

/** The font size, in sp, at which [cols] monospace columns fill [textWidthPx], at most 14sp. */
internal fun fittedTerminalFont(textWidthPx: Int, cols: Int, charPxAt10: Float): Float =
    (10f * textWidthPx / (cols.coerceAtLeast(1) * charPxAt10)).coerceIn(1f, 14f)

/**
 * Keeps a terminal magnified by [zoom] (from its top-left corner) covering its whole view, so a pan
 * never reveals empty space past an edge.
 */
internal fun clampPan(pan: Offset, zoom: Float, width: Float, height: Float): Offset = Offset(
    pan.x.coerceIn(width * (1f - zoom), 0f),
    pan.y.coerceIn(height * (1f - zoom), 0f),
)

/** Shows the pinch zoom and resets it; reads [zoom] here, so a pinch recomposes only this pill. */
@Composable
private fun ZoomResetPill(zoom: () -> Float, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TerminalPill("${(zoom() * 100).roundToInt()}% · Reset", onClick, modifier)
}

/** A small floating button over the terminal, quiet like the rest of the routine controls. */
@Composable
private fun TerminalPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, AppTheme.extra.border),
        shadowElevation = 6.dp,
        modifier = modifier,
    ) {
        Text(
            text,
            Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = AppTheme.extra.textPrimary,
        )
    }
}

@Composable
private fun TerminalVerticalScrollbar(
    list: LazyListState,
    modifier: Modifier = Modifier,
) {
    val info = list.layoutInfo
    val total = info.totalItemsCount
    val visible = info.visibleItemsInfo.size
    if (total == 0 || visible >= total) return
    BoxWithConstraints(modifier.width(4.dp)) {
        val totalHeight = maxHeight
        val thumbHeightDp = totalHeight * (visible.toFloat() / total).coerceIn(0.08f, 0.9f)
        val scrollRatio = (list.firstVisibleItemIndex.toFloat() / (total - visible)).coerceIn(0f, 1f)
        Box(
            Modifier
                .offset(y = (totalHeight - thumbHeightDp) * scrollRatio)
                .fillMaxWidth()
                .height(thumbHeightDp)
                .clip(RoundedCornerShape(2.dp))
                .background(
                    if (list.isScrollInProgress) AppTheme.extra.textPrimary.copy(alpha = 0.55f)
                    else AppTheme.extra.textMuted.copy(alpha = 0.28f)
                ),
        )
    }
}

private fun terminalLine(
    line: List<StyledSpan>,
    palette: TerminalPalette,
    highlight: RowHighlight? = null,
    linkRanges: List<IntRange> = emptyList(),
    selectionAccent: Color = Color.Unspecified,
    dark: Boolean = true,
) = buildAnnotatedString {
    val baseBg = Color(palette.background)
    val selectionAlpha = if (dark) 0.42f else 0.30f

    fun appendStyled(text: String, style: Long, selected: Boolean) {
        if (text.isEmpty()) return
        if (style == CellStyle.DEFAULT && !selected) {
            append(text)
            return
        }
        val s = palette.resolve(style)
        val rawBg = s.background?.let(::Color)
        val bg = if (selected) {
            blendOver(rawBg ?: baseBg, selectionAccent, selectionAlpha)
        } else {
            rawBg ?: Color.Unspecified
        }
        withStyle(
            SpanStyle(
                color = Color(s.foreground),
                background = bg,
                fontWeight = if (s.bold) FontWeight.Bold else null,
                fontStyle = if (s.italic) FontStyle.Italic else null,
                textDecoration = when {
                    s.underline && s.strike -> TextDecoration.combine(
                        listOf(TextDecoration.Underline, TextDecoration.LineThrough),
                    )
                    s.underline -> TextDecoration.Underline
                    s.strike -> TextDecoration.LineThrough
                    else -> null
                },
            ),
        ) { append(text) }
    }

    if (highlight == null) {
        line.forEach { span -> appendStyled(span.text, span.style, selected = false) }
    } else {
        var charPos = 0
        val hlStart = highlight.startCol
        val hlEnd = highlight.endColExclusive
        line.forEach { span ->
            val spanStart = charPos
            val spanEnd = charPos + span.text.length
            charPos = spanEnd
            if (spanEnd <= hlStart || spanStart >= hlEnd) {
                appendStyled(span.text, span.style, selected = false)
            } else {
                val selFrom = maxOf(spanStart, hlStart) - spanStart
                val selTo = minOf(spanEnd, hlEnd) - spanStart
                if (selFrom > 0) appendStyled(span.text.substring(0, selFrom), span.style, selected = false)
                appendStyled(span.text.substring(selFrom, selTo), span.style, selected = true)
                if (selTo < span.text.length) appendStyled(span.text.substring(selTo), span.style, selected = false)
            }
        }
        if (charPos < hlEnd) {
            if (charPos < hlStart) append(" ".repeat(hlStart - charPos))
            val padLen = hlEnd - maxOf(charPos, hlStart)
            if (padLen > 0) {
                withStyle(SpanStyle(background = blendOver(baseBg, selectionAccent, selectionAlpha))) {
                    append(" ".repeat(padLen))
                }
            }
        }
    }

    if (linkRanges.isNotEmpty()) {
        val len = length
        linkRanges.forEach { range ->
            val start = range.first.coerceIn(0, len)
            val end = (range.last + 1).coerceIn(start, len)
            if (end > start) {
                addStyle(SpanStyle(textDecoration = TextDecoration.Underline), start, end)
            }
        }
    }
}

@Composable
private fun QuickKeyButton(
    busy: Boolean,
    onSend: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "quickKeyScale",
    )
    OutlinedButton(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onSend()
        },
        enabled = !busy,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, AppTheme.extra.border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = AppTheme.extra.textPrimary,
        ),
        interactionSource = interactionSource,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        modifier = Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        content = content,
    )
}

/** An arrow quick key ([Icons.Filled.KeyboardArrowUp] and friends), drawn larger than key text. */
private fun arrowKeyFor(label: String): Pair<ImageVector, String>? = when (label) {
    "↑" -> Icons.Filled.KeyboardArrowUp to "Arrow up"
    "↓" -> Icons.Filled.KeyboardArrowDown to "Arrow down"
    "←" -> Icons.AutoMirrored.Filled.KeyboardArrowLeft to "Arrow left"
    "→" -> Icons.AutoMirrored.Filled.KeyboardArrowRight to "Arrow right"
    else -> null
}

@Composable
private fun ReplyBox(
    agentId: String,
    compact: Boolean = false,
    quickReplies: List<String> = emptyList(),
    sendQuickReplies: Boolean = false,
    working: Boolean = false,
    promptHistory: PromptHistoryStore? = null,
    needsInput: Boolean = false,
    sendsLineBreaksAsSpaces: Boolean = false,
    keysEnabled: Boolean = true,
    queuedNotice: String? = null,
    allowShellMode: Boolean = true,
    send: suspend (text: String, shell: Boolean) -> Unit,
    sendKey: suspend (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    // The TextFieldValue overload: the String one skips an edit that repeats one it was refused,
    // so a second `!` (re-entering shell mode, or `!!`) would be dropped.
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val draft = field.text
    fun setDraft(text: String) {
        field = TextFieldValue(text, TextRange(text.length))
    }
    // As in the desktop TUI and the phone web UI, a `!` typed into an empty reply switches to the
    // agent's shell: the desktop types the `!` as its own keystroke before the command.
    var shellMode by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showHistory by remember { mutableStateOf(false) }
    fun run(action: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            try {
                action()
            } catch (e: IOException) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }
    // A quick reply is for the agent, sent straight away or not: one that starts the draft leaves
    // shell mode, so Send cannot run it as a shell command.
    fun pickQuickReply(reply: String) {
        if (sendQuickReplies) {
            run { send(reply, false) }
        } else {
            if (draft.isBlank()) shellMode = false
            setDraft(appendToDraft(draft, reply))
        }
    }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, AppTheme.extra.border),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!compact) Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Saved replies sit with the keys: both put canned input into the terminal.
                QuickRepliesButton(quickReplies, enabled = !busy, onPick = ::pickQuickReply)
                QUICK_KEYS.forEach { (label, data) ->
                    val arrow = arrowKeyFor(label)
                    QuickKeyButton(busy = busy || !keysEnabled, onSend = { run { sendKey(data) } }) {
                        if (arrow != null) {
                            Icon(arrow.first, contentDescription = arrow.second, modifier = Modifier.size(20.dp))
                        } else {
                            Text(label, fontFamily = AppFonts.mono, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = error != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
            queuedNotice?.let {
                Text(it, color = AppTheme.extra.textMuted, style = MaterialTheme.typography.bodySmall)
            }
            if (sendsLineBreaksAsSpaces && '\n' in draft) {
                Text(
                    "This terminal sends line breaks as spaces.",
                    color = AppTheme.extra.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                OutlinedTextField(
                    value = field,
                    onValueChange = {
                        // Only a typed bang switches; a pasted or dictated draft stays text.
                        if (allowShellMode && it.text == "!" && field.text.isEmpty() && !shellMode) {
                            shellMode = true
                            field = TextFieldValue()
                        } else {
                            field = it
                        }
                    },
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            when {
                                shellMode -> "Shell command"
                                needsInput -> "Reply to agent"
                                else -> "Message agent"
                            },
                            color = AppTheme.extra.textSubtle,
                        )
                    },
                    leadingIcon = if (shellMode) {
                        {
                            TextButton(
                                onClick = { shellMode = false },
                                enabled = !busy,
                                modifier = Modifier.semantics { contentDescription = "Shell command mode. Tap to message the agent instead." },
                            ) { Text("!", fontFamily = AppFonts.mono, fontWeight = FontWeight.Bold) }
                        }
                    } else null,
                    trailingIcon = {
                        Row {
                            // The key row holding it is hidden in the expanded terminal.
                            if (compact) QuickRepliesButton(quickReplies, enabled = !busy, onPick = ::pickQuickReply)
                            if (promptHistory != null) {
                                PromptHistoryButton(
                                    enabled = !busy && promptHistory.history(agentId).isNotEmpty(),
                                ) { showHistory = true }
                            }
                            VoiceInputButton(enabled = !busy) { setDraft(appendToDraft(draft, it)) }
                        }
                    },
                    maxLines = if (compact) 3 else 6,
                    enabled = !busy,
                    shape = MaterialTheme.shapes.large,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = AppTheme.extra.inputBg,
                        unfocusedContainerColor = AppTheme.extra.inputBg,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = AppTheme.extra.border,
                    ),
                )
                ComposerSendButton(
                    stop = working && draft.isBlank(),
                    enabled = !busy && (draft.isNotBlank() || working),
                    // Stop interrupts the running command, like the Ctrl+C quick key.
                    onStop = { run { sendKey(3.toChar().toString()) } },
                    onSend = {
                        val text = draft
                        val shell = shellMode
                        run {
                            send(text, shell)
                            promptHistory?.record(agentId, text)
                            setDraft("")
                            shellMode = false
                        }
                    },
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            if (showHistory) {
                val history = remember(showHistory) { promptHistory?.history(agentId).orEmpty() }
                PromptHistoryDialog(
                    history = history,
                    onPick = {
                        setDraft(appendToDraft(draft, it))
                        showHistory = false
                    },
                    onDismiss = { showHistory = false },
                )
            }
        }
    }
}

fun statusLabel(state: ConnectionState) = when (state.status) {
    ConnectionStatus.CONNECTED -> if (state.canControl) "Connected" else "Connected, view only"
    ConnectionStatus.CONNECTING -> "Connecting…"
    ConnectionStatus.WAITING_FOR_VPN -> "Waiting for VPN…"
    ConnectionStatus.DISCONNECTED -> "Offline"
}

internal fun waitingSuffix(waiting: Int): String = when {
    waiting <= 0 -> ""
    waiting == 1 -> " · 1 message waits"
    else -> " · $waiting messages wait"
}

internal fun agentStatusLabel(agent: RemoteAgent): String {
    val base = when {
        agent.collapsed -> "Minimized"
        agent.ciFailed() -> "CI failed"
        agent.suspended -> "Suspended"
        agent.projectChat != null && !agent.running && agent.attention != "error" -> "Not running"
        !agent.running -> agent.exitCode?.let { "Exited ($it)" } ?: "Exited"
        else -> when (agent.attention) {
            "needs_input" -> "Needs input"
            "active" -> "Working"
            "shell_busy" -> "Running command"
            "error" -> "Error"
            "ready" -> readyLabel(agent.ci)
            "review" -> "Review"
            else -> "Idle"
        }
    }
    return base + waitingSuffix(agent.waiting)
}
