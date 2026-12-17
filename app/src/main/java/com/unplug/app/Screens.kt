package com.unplug.app

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

// ---------------------------------------------------------------- Focus

@Composable
fun FocusScreen(
    state: AppState,
    now: Long,
    serviceOn: Boolean,
    batteryOk: Boolean,
    onChooseApps: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!serviceOn) {
            SetupCard()
            Spacer(Modifier.height(16.dp))
        }
        if (!batteryOk) {
            BatteryCard()
            Spacer(Modifier.height(16.dp))
        }
        val schedule = state.activeSchedule(now)
        if (schedule != null && !state.sessionActive(now) && state.blocked.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "\"${schedule.name}\" is blocking your apps until ${formatTime(schedule.endAfter(now))}.",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(16.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        if (state.sessionActive(now)) ActiveSession(state, now) else IdleSession(state, onChooseApps)
    }
}

@Composable
private fun BatteryCard() {
    val context = LocalContext.current
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Keep Unplug running", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Your phone may close Unplug in the background to save battery, which stops the blocking. " +
                    "Let it run without battery restrictions.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = {
                @Suppress("BatteryLife")
                val intent = Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }.onFailure {
                    context.startActivity(
                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }) { Text("Allow background running") }
        }
    }
}

@Composable
private fun SetupCard() {
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "Turn on blocking",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Unplug needs Accessibility access to notice when a blocked app opens. " +
                    "It only sees the app's name, never your screen or what you type.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }) { Text("Open Accessibility settings") }
            Spacer(Modifier.height(8.dp))
            Text(
                "Switch greyed out? Open App info, tap the ⋮ menu, choose \"Allow restricted settings\", then try again.",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }) { Text("Open App info") }
        }
    }
}

@Composable
private fun IdleSession(state: AppState, onChooseApps: () -> Unit) {
    val context = LocalContext.current
    var minutes by rememberSaveable { mutableIntStateOf(25) }
    var strict by rememberSaveable { mutableStateOf(false) }

    Spacer(Modifier.height(12.dp))
    Text("Ready to focus?", style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(24.dp))
    Text(
        "$minutes min",
        style = MaterialTheme.typography.displayMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
    )
    Slider(
        value = minutes.toFloat(),
        onValueChange = { minutes = ((it / 5f).roundToInt() * 5).coerceIn(5, 180) },
        valueRange = 5f..180f,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf(15, 25, 45, 60, 90, 120).forEach { m ->
            FilterChip(
                selected = minutes == m,
                onClick = { minutes = m },
                label = { Text(if (m < 60) "$m min" else "${m / 60}h" + if (m % 60 != 0) " ${m % 60}m" else "") },
            )
        }
    }
    Spacer(Modifier.height(20.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Strict mode", style = MaterialTheme.typography.titleMedium)
            Text(
                "No ending early and no unblocking apps until the timer runs out.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = strict, onCheckedChange = { strict = it })
    }
    Spacer(Modifier.height(24.dp))
    Button(
        onClick = {
            val end = Store.startSession(minutes * 60_000L, strict)
            Notifier.showOngoing(context, end, strict)
            Notifier.scheduleEnd(context, end)
        },
        enabled = state.blocked.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) { Text("Start focus session", style = MaterialTheme.typography.titleMedium) }
    Spacer(Modifier.height(8.dp))
    if (state.blocked.isEmpty()) {
        TextButton(onClick = onChooseApps) { Text("Choose apps to block first") }
    } else {
        Text(
            "${state.blocked.size} app${if (state.blocked.size == 1) "" else "s"} will be blocked",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onChooseApps) { Text("Change apps") }
    }
}

@Composable
private fun ActiveSession(state: AppState, now: Long) {
    val context = LocalContext.current
    var confirmEnd by remember { mutableStateOf(false) }
    val total = (state.sessionEnd - state.sessionStart).coerceAtLeast(1L)
    val left = (state.sessionEnd - now).coerceAtLeast(0L)

    Spacer(Modifier.height(24.dp))
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(260.dp)) {
        CircularProgressIndicator(
            progress = { left.toFloat() / total },
            modifier = Modifier.fillMaxSize(),
            strokeWidth = 12.dp,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            strokeCap = StrokeCap.Round,
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(formatClock(left), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.SemiBold)
            Text(
                if (state.strict) "Strict focus" else "Focusing",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
    Spacer(Modifier.height(24.dp))
    Text(
        "${state.blocked.size} app${if (state.blocked.size == 1) "" else "s"} blocked until ${formatTime(state.sessionEnd)}",
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(24.dp))
    if (state.strict) {
        Text(
            "Strict mode is on, so this session can't be ended early. You've got this.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    } else {
        OutlinedButton(onClick = { confirmEnd = true }) { Text("End session early") }
    }

    if (confirmEnd) {
        AlertDialog(
            onDismissRequest = { confirmEnd = false },
            title = { Text("End this session?") },
            text = { Text("Your blocked apps will unlock now. The session is saved as ended early.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmEnd = false
                    if (Store.endSessionEarly()) {
                        Notifier.cancelOngoing(context)
                        Notifier.cancelEnd(context)
                    }
                }) { Text("End session") }
            },
            dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("Keep focusing") } },
        )
    }
}

// ---------------------------------------------------------------- Apps

@Composable
fun AppsScreen(state: AppState, now: Long) {
    val context = LocalContext.current
    val apps by produceState<List<InstalledApp>?>(null) {
        value = withContext(Dispatchers.Default) { loadApps(context) }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val locked = state.strictLocked(now)
    val loaded = apps
    val shown = remember(loaded, query) {
        when {
            loaded == null -> emptyList()
            query.isBlank() -> loaded
            else -> loaded.filter { it.label.contains(query.trim(), ignoreCase = true) }
        }
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "short-form") { ShortFormCard(state, locked) }
        item(key = "pause") { PauseCard(state) }
        item(key = "header") {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("Apps to block", style = MaterialTheme.typography.headlineSmall)
            Text(
                "${state.blocked.size} selected",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Block all the time", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Keep these apps blocked even when no session is running.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.alwaysBlock,
                    onCheckedChange = { Store.setAlwaysBlock(it) },
                    enabled = !(locked && state.alwaysBlock),
                )
            }
            if (locked) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Strict session running: you can add apps, but not remove them.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search apps") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        HorizontalDivider()
        }

        if (loaded == null) {
            item(key = "loading") {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else {
                items(shown, key = { it.pkg }) { app ->
                    val checked = app.pkg in state.blocked
                    val canToggle = !(locked && checked)
                    ListItem(
                        headlineContent = { Text(app.label) },
                        leadingContent = {
                            Image(app.icon, contentDescription = null, modifier = Modifier.size(40.dp))
                        },
                        trailingContent = {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { Store.setBlocked(app.pkg, it) },
                                enabled = canToggle,
                            )
                        },
                        modifier = Modifier.clickable(enabled = canToggle) { Store.setBlocked(app.pkg, !checked) },
                    )
                }
        }
    }
}

@Composable
private fun ShortFormCard(state: AppState, locked: Boolean) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Short videos", style = MaterialTheme.typography.titleLarge)
            Text(
                "Keep YouTube and Instagram, but skip the endless short-video feeds.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            SwitchRow(
                title = "Block YouTube Shorts",
                checked = state.blockShorts,
                enabled = !(locked && state.blockShorts),
                onChange = { Store.setBlockShortForm(ShortFormKind.SHORTS, it) },
            )
            SwitchRow(
                title = "Block Instagram Reels",
                checked = state.blockReels,
                enabled = !(locked && state.blockReels),
                onChange = { Store.setBlockShortForm(ShortFormKind.REELS, it) },
            )
            SwitchRow(
                title = "Only during focus sessions",
                subtitle = if (state.shortFormSessionsOnly) "Shorts and Reels work normally outside sessions."
                else "Blocked all the time.",
                checked = state.shortFormSessionsOnly,
                enabled = !(locked && !state.shortFormSessionsOnly),
                onChange = { Store.setShortFormSessionsOnly(it) },
            )
        }
    }
}

@Composable
private fun PauseCard(state: AppState) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            SwitchRow(
                title = "Pause instead of block",
                subtitle = "Opening a blocked app makes you wait and breathe first, then lets you in for a few minutes. " +
                    "Strict sessions always block.",
                checked = state.pauseEnabled,
                enabled = true,
                onChange = { Store.setPauseEnabled(it) },
            )
            if (state.pauseEnabled) {
                Spacer(Modifier.height(8.dp))
                Text("Wait", style = MaterialTheme.typography.labelLarge)
                ChipRow(listOf(5, 10, 20, 30), state.pauseSeconds, { "$it sec" }) { Store.setPauseSeconds(it) }
                Spacer(Modifier.height(8.dp))
                Text("Then let me in for", style = MaterialTheme.typography.labelLarge)
                ChipRow(listOf(1, 5, 10, 15), state.unlockMinutes, { "$it min" }) { Store.setUnlockMinutes(it) }
            }
        }
    }
}

@Composable
private fun ChipRow(options: List<Int>, selected: Int, label: (Int) -> String, onPick: (Int) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { v ->
            FilterChip(selected = v == selected, onClick = { onPick(v) }, label = { Text(label(v)) })
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

// ---------------------------------------------------------------- Stats

@Composable
fun StatsScreen(state: AppState) {
    val todayStart = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val weekStart = todayStart - 6 * 24 * 60 * 60 * 1000L
    val todayMin = state.history.filter { it.startedAt >= todayStart }.sumOf { it.actualMs } / 60_000
    val weekMin = state.history.filter { it.startedAt >= weekStart }.sumOf { it.actualMs } / 60_000
    val completed = state.history.count { it.completed }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text("Your focus", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard("Focused today", formatMinutes(todayMin), Modifier.weight(1f))
            StatCard("Last 7 days", formatMinutes(weekMin), Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard("Completed", "$completed of ${state.history.size}", Modifier.weight(1f))
            StatCard("Blocks today", "${state.attemptsToday()}", Modifier.weight(1f))
        }
        Spacer(Modifier.height(24.dp))
        Text("Recent sessions", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        if (state.history.isEmpty()) {
            Text(
                "No sessions yet. Start one from the Focus tab.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.history.take(30).forEach { s ->
            ListItem(
                headlineContent = {
                    Text("${formatMinutes(s.actualMs / 60_000)} of ${formatMinutes(s.plannedMs / 60_000)}")
                },
                supportingContent = { Text(formatDateTime(s.startedAt)) },
                trailingContent = {
                    Text(
                        if (s.completed) "Completed" else "Ended early",
                        color = if (s.completed) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun formatMinutes(min: Long): String =
    if (min < 60) "$min min" else "${min / 60}h ${min % 60}m"
