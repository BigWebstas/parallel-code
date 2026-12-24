package com.parallelcode.phone

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale
import kotlin.math.roundToInt

// Mirrors UsageState in electron/ipc/shared-types.ts and the helpers in src/components/usage-format.ts.

data class UsageWindow(val usedPercent: Double, val resetsAt: Long?) {
    val remainingPercent: Int
        get() = maxOf(0, (100 - usedPercent).roundToInt())
    val warn: Boolean
        get() = usedPercent >= USAGE_WARN_PERCENT
}

/** Pay-as-you-go spend for the billing period, in standard units of [currency] (2.12 for $2.12). */
data class CreditUsage(val used: Double, val limit: Double?, val currency: String, val usedPercent: Double?) {
    val warn: Boolean
        get() = (usedPercent ?: 0.0) >= USAGE_WARN_PERCENT
}

data class ProviderUsage(
    val label: String,
    val fiveHour: UsageWindow?,
    val sevenDay: UsageWindow?,
    /** `error` keeps the last snapshot but marks it stale. */
    val status: String,
    val error: String?,
    val creditUsage: CreditUsage? = null,
    val key: String = "",
) {
    val hasSnapshot: Boolean
        get() = fiveHour != null || sevenDay != null || creditUsage != null
}

/** Past this share of a window, the meter turns amber. */
private const val USAGE_WARN_PERCENT = 80

private val PROVIDERS = listOf(
    "claude" to "Claude",
    "codex" to "Codex",
    "antigravity" to "Antigravity",
)

/**
 * Providers the desktop status bar would show: those with a snapshot, plus those whose refresh
 * failed so the reader sees why the meter stopped moving.
 */
fun parseUsage(json: JSONObject): List<ProviderUsage> {
    val result = mutableListOf<ProviderUsage>()
    val seen = mutableSetOf<String>()

    for ((key, label) in PROVIDERS) {
        val p = json.optJSONObject(key) ?: continue
        seen.add(key)
        val usage = parseProvider(key, label, p)
        if (usage.hasSnapshot || usage.status == "error") {
            result.add(usage)
        }
    }

    for (key in json.keys()) {
        if (key in seen) continue
        val p = json.optJSONObject(key) ?: continue
        val label = when (key.lowercase(Locale.ROOT)) {
            "antigravity", "agy" -> "Antigravity"
            else -> key.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        }
        val usage = parseProvider(key, label, p)
        if (usage.hasSnapshot || usage.status == "error") {
            result.add(usage)
        }
    }

    return result
}

private fun parseProvider(key: String, label: String, p: JSONObject) = ProviderUsage(
    label = label,
    fiveHour = p.optJSONObject("fiveHour")?.let(::parseWindow),
    sevenDay = p.optJSONObject("sevenDay")?.let(::parseWindow),
    status = p.optString("status"),
    error = if (p.isNull("error")) null else p.optString("error"),
    creditUsage = p.optJSONObject("creditUsage")?.let(::parseCreditUsage),
    key = key.lowercase(Locale.ROOT),
)

/**
 * Finds the [ProviderUsage] entry that belongs to a task's AI agent (e.g. "Claude Code" -> Claude,
 * "Codex CLI" -> Codex, "Antigravity CLI" -> Antigravity). Returns null when the agent has no
 * matching usage provider.
 */
fun usageForAgent(agentName: String?, usage: List<ProviderUsage>): ProviderUsage? {
    val name = agentName?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
    if (usage.isEmpty()) return null

    val canonical = when {
        "claude" in name -> "claude"
        "codex" in name -> "codex"
        "antigravity" in name || name == "agy" || name.startsWith("agy ") || name.endsWith(" agy") -> "antigravity"
        else -> null
    }
    if (canonical != null) {
        return usage.firstOrNull { provider ->
            val key = provider.key.lowercase(Locale.ROOT)
            val label = provider.label.lowercase(Locale.ROOT)
            when (canonical) {
                "antigravity" -> key == "antigravity" || key == "agy" || label == "antigravity"
                else -> key == canonical || label == canonical
            }
        }
    }

    // Fallback for unknown future providers whose key or label matches the agent name, plus offline demo.
    return usage.firstOrNull { provider ->
        val key = provider.key.lowercase(Locale.ROOT)
        val label = provider.label.lowercase(Locale.ROOT)
        (key.isNotEmpty() && key in name) ||
            (label.isNotEmpty() && label in name) ||
            (name.startsWith("demo") && label.startsWith("demo"))
    }
}

private fun parseCreditUsage(c: JSONObject) = CreditUsage(
    used = c.optDouble("used", 0.0),
    limit = if (c.isNull("limit")) null else c.optDouble("limit").takeIf { it > 0 },
    currency = c.optString("currency").ifEmpty { "USD" },
    usedPercent = if (c.isNull("usedPercent")) null else c.optDouble("usedPercent").takeIf { !it.isNaN() },
)

// Matches formatCurrency in src/components/usage-format.ts: always two decimals.
private fun formatMoney(amount: Double, code: String, locale: Locale): String {
    val currency = runCatching { Currency.getInstance(code) }.getOrNull()
        ?: return String.format(locale, "$%.2f", amount)
    return NumberFormat.getCurrencyInstance(locale).apply {
        this.currency = currency
        minimumFractionDigits = 2
        maximumFractionDigits = 2
    }.format(amount)
}

/** "$12.34 / $50.00" against a cap, "$12.34 used" without one, as the desktop bar shows it. */
fun formatCredit(credit: CreditUsage, locale: Locale = Locale.getDefault()): String {
    val used = formatMoney(credit.used, credit.currency, locale)
    val limit = credit.limit ?: return "$used used"
    return "$used / ${formatMoney(limit, credit.currency, locale)}"
}

private fun parseWindow(w: JSONObject) = UsageWindow(
    usedPercent = w.optDouble("usedPercent", 0.0),
    resetsAt = if (w.isNull("resetsAt")) null else w.optLong("resetsAt").takeIf { it > 0 },
)

/** "resets 14:30" today, "resets Thu 09:00" otherwise, "reset due" once passed, "" when unknown. */
fun formatReset(
    resetsAt: Long?,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
): String {
    if (resetsAt == null) return ""
    if (resetsAt <= now) return "reset due"
    val at = Instant.ofEpochMilli(resetsAt).atZone(zone)
    val time = at.format(DateTimeFormatter.ofPattern("HH:mm", locale))
    if (at.toLocalDate() == Instant.ofEpochMilli(now).atZone(zone).toLocalDate()) return "resets $time"
    return "resets ${at.format(DateTimeFormatter.ofPattern("EEE", locale))} $time"
}

// The desktop polls the usage endpoints itself; this only re-reads its snapshot.
private const val USAGE_POLL_MS = 60_000L

/** The desktop status bar's subscription meters. Hidden until the desktop has a snapshot. */
@Composable
fun UsageStrip(client: PhoneClient, connected: Boolean) {
    // Follows the client's snapshot, so pull-to-refresh, reconnects and the background poll show
    // here too, and the card keeps its reading when scrolled away and back.
    val usage by client.usage.collectAsState()
    var refresh by remember { mutableIntStateOf(0) }
    // Reads on every (re)connect and tap, then once a minute.
    LaunchedEffect(client, connected, refresh) {
        while (connected) {
            try {
                client.fetchUsage()
            } catch (_: ApiException) {
                // Keep the last snapshot; the connection status already reports outages.
            }
            delay(USAGE_POLL_MS)
        }
    }
    if (usage.isEmpty()) return
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .semantics { contentDescription = "Agent usage, tap to refresh" }
            .clickable { refresh++ },
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, AppTheme.extra.border),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            usage.forEach { provider ->
                val stale = provider.status == "error"
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        provider.label.uppercase(),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelSmall,
                        color = AppTheme.extra.textMuted,
                    )
                    provider.fiveHour?.let { UsageMeter("5h", it, stale) }
                    provider.sevenDay?.let { UsageMeter("7d", it, stale) }
                    provider.creditUsage?.let { CreditRow(it, stale) }
                    if (!provider.hasSnapshot) {
                        Text(
                            "usage unavailable · ${provider.error.orEmpty()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppTheme.extra.textSubtle,
                        )
                    }
                }
            }
        }
    }
}

/** Pay-as-you-go spend against the period cap, for logins billed per use. */
@Composable
private fun CreditRow(credit: CreditUsage, stale: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "credits",
            Modifier.padding(end = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = AppTheme.extra.textMuted,
        )
        Text(
            formatCredit(credit),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = when {
                stale -> AppTheme.extra.textSubtle
                credit.warn -> AppTheme.extra.warningText
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

@Composable
private fun UsageMeter(label: String, window: UsageWindow, stale: Boolean) {
    val left = window.remainingPercent
    val isCritical = left <= 5 || window.usedPercent >= 95.0
    val fill = when {
        stale -> AppTheme.extra.textSubtle
        isCritical -> MaterialTheme.colorScheme.error
        window.warn -> AppTheme.extra.warningText
        else -> MaterialTheme.colorScheme.primary
    }
    // Fills from empty on first show, then eases between snapshots.
    val target = (left / 100f).coerceIn(0f, 1f)
    val progress = remember { Animatable(0f) }
    LaunchedEffect(target) { progress.animateTo(target, tween(durationMillis = 700, easing = FastOutSlowInEasing)) }
    val animatedProgress = progress.value
    val textColor = when {
        stale -> AppTheme.extra.textSubtle
        isCritical -> MaterialTheme.colorScheme.error
        window.warn -> AppTheme.extra.warningText
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            Modifier.width(28.dp),
            style = MaterialTheme.typography.bodySmall,
            color = AppTheme.extra.textMuted,
        )
        Box(
            Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(BorderStroke(1.dp, AppTheme.extra.border), RoundedCornerShape(3.dp))
                .semantics { contentDescription = "$label window $left% remaining" },
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(animatedProgress)
                    .background(fill),
            )
        }
        Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$left% left",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = textColor,
            )
            val reset = if (window.remainingPercent == 100) "" else formatReset(window.resetsAt)
            if (reset.isNotEmpty()) {
                Text(
                    " · $reset",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppTheme.extra.textMuted,
                )
            }
        }
    }
}

/**
 * Compact single-row usage gauge for a task's AI agent, shown under the task title bar when
 * enabled in Settings. Hidden when the agent has no matching usage provider.
 */
@Composable
fun TaskUsageGauge(
    agentName: String?,
    client: PhoneClient,
    connected: Boolean,
    modifier: Modifier = Modifier,
) {
    val usage by client.usage.collectAsState()
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(client, connected, refresh) {
        while (connected) {
            try {
                client.fetchUsage()
            } catch (_: ApiException) {
                // Keep the last snapshot; connection status reports outages separately.
            }
            delay(USAGE_POLL_MS)
        }
    }
    val provider = remember(agentName, usage) { usageForAgent(agentName, usage) } ?: return
    val stale = provider.status == "error"
    val windows = remember(provider) {
        buildList {
            provider.fiveHour?.let { add("5h" to it) }
            provider.sevenDay?.let { add("7d" to it) }
        }
    }
    val description = buildString {
        append("${provider.label} usage")
        windows.forEach { (name, w) ->
            append(", $name ${w.remainingPercent}% remaining")
            val reset = if (w.remainingPercent == 100) "" else formatReset(w.resetsAt)
            if (reset.isNotEmpty()) append(" ($reset)")
        }
        provider.creditUsage?.let { append(", credits ${formatCredit(it)}") }
        if (!provider.hasSnapshot) append(", unavailable")
        append(", tap to refresh")
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .clickable { refresh++ },
    ) {
        HorizontalDivider(thickness = 1.dp, color = AppTheme.extra.borderSubtle)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                provider.label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = AppTheme.extra.textMuted,
                maxLines = 1,
            )
            when {
                windows.isNotEmpty() -> {
                    val showReset = windows.size == 1 && provider.creditUsage == null
                    windows.forEach { (label, window) ->
                        CompactUsageMeter(
                            label = label,
                            window = window,
                            stale = stale,
                            showReset = showReset,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    provider.creditUsage?.let { credit ->
                        Text(
                            formatCredit(credit),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = when {
                                stale -> AppTheme.extra.textSubtle
                                credit.warn -> AppTheme.extra.warningText
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                        )
                    }
                }
                provider.creditUsage != null -> {
                    CreditRow(provider.creditUsage, stale)
                }
                else -> {
                    Text(
                        "Usage unavailable" + (provider.error?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = AppTheme.extra.textSubtle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactUsageMeter(
    label: String,
    window: UsageWindow,
    stale: Boolean,
    showReset: Boolean,
    modifier: Modifier = Modifier,
) {
    val left = window.remainingPercent
    val isCritical = left <= 5 || window.usedPercent >= 95.0
    val accent = when {
        stale -> AppTheme.extra.textSubtle
        isCritical -> MaterialTheme.colorScheme.error
        window.warn -> AppTheme.extra.warningText
        else -> MaterialTheme.colorScheme.primary
    }
    val textColor = when {
        stale -> AppTheme.extra.textSubtle
        isCritical -> MaterialTheme.colorScheme.error
        window.warn -> AppTheme.extra.warningText
        else -> MaterialTheme.colorScheme.onSurface
    }
    val target = (left / 100f).coerceIn(0f, 1f)
    val progress = remember { Animatable(target) }
    LaunchedEffect(target) {
        progress.animateTo(target, tween(durationMillis = 200, easing = FastOutSlowInEasing))
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = AppTheme.extra.textMuted,
            maxLines = 1,
        )
        Box(
            Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(BorderStroke(1.dp, AppTheme.extra.border), RoundedCornerShape(3.dp)),
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(progress.value)
                    .background(accent),
            )
        }
        Text(
            "$left%",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = textColor,
            maxLines = 1,
        )
        if (showReset) {
            val reset = if (left == 100) "" else formatReset(window.resetsAt)
            if (reset.isNotEmpty()) {
                Text(
                    "· $reset",
                    style = MaterialTheme.typography.labelSmall,
                    color = AppTheme.extra.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
