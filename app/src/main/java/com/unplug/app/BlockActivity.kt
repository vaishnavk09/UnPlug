package com.unplug.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Full-screen cover shown on top of a blocked app. */
class BlockActivity : ComponentActivity() {

    private var blockedPkg by mutableStateOf<String?>(null)
    private var shownAt by mutableStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        blockedPkg = intent.getStringExtra(EXTRA_PKG)
        shownAt = System.currentTimeMillis()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goHome()
        })
        enableEdgeToEdge()
        setContent {
            UnplugTheme {
                BlockScreen(
                    pkg = blockedPkg,
                    shownAt = shownAt,
                    onHome = ::goHome,
                    onOpen = ::openApp,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Every new attempt to open a blocked app restarts the pause.
        shownAt = System.currentTimeMillis()
        blockedPkg = intent.getStringExtra(EXTRA_PKG)
    }

    private fun openApp(pkg: String) {
        packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
        finish()
    }

    private fun goHome() {
        startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }

    companion object {
        const val EXTRA_PKG = "pkg"
    }
}

private val nudges = listOf(
    "Whatever you were about to scroll can wait.",
    "Take a breath, then get back to what matters.",
    "Future you will thank you for this.",
    "Small stretches of focus add up.",
    "You opened this out of habit. You can close it on purpose.",
)

@Composable
private fun BlockScreen(pkg: String?, shownAt: Long, onHome: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val state by Store.state.collectAsState()
    val now = rememberNow()
    LaunchedEffect(now) { Store.finalizeIfEnded() }

    val label = remember(pkg) { pkg?.let { appLabel(context, it) } ?: "This app" }
    val nudge = remember(pkg) { nudges.random() }
    val block = pkg?.let { state.blockFor(it, now) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (block == null) {
                FreeContent(label, pkg, onHome, onOpen)
                return@Column
            }

            val pausing = state.canPause(block)
            if (pausing) {
                val waitLeft = state.pauseSeconds * 1000L - (now - shownAt)
                BreathingCircle(waitLeft)
            } else {
                Icon(
                    Icons.Filled.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(72.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(24.dp))
            Text(
                if (pausing) "Pause before $label" else "$label is blocked",
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                reasonText(block, now),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                nudge,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(40.dp))
            Button(onClick = onHome, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(if (pausing) "Never mind" else "Back to home screen")
            }
            if (pausing && pkg != null) {
                val waitLeft = state.pauseSeconds * 1000L - (now - shownAt)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { if (Store.grantUnlock(pkg)) onOpen(pkg) },
                    enabled = waitLeft <= 0,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Text(
                        if (waitLeft > 0) "Wait ${(waitLeft + 999) / 1000} s…"
                        else "Open $label for ${state.unlockMinutes} min"
                    )
                }
            }
        }
    }
}

private fun reasonText(block: BlockInfo, now: Long): String = when (block.reason) {
    BlockReason.STRICT_SESSION -> "Strict focus session: ${formatClock((block.until ?: now) - now)} left"
    BlockReason.SESSION -> "Focus session: ${formatClock((block.until ?: now) - now)} left"
    BlockReason.SCHEDULE -> "Blocked by \"${block.scheduleName}\" until ${formatTime(block.until ?: now)}"
    BlockReason.ALWAYS -> "You've blocked this app all the time"
}

@Composable
private fun BreathingCircle(waitLeft: Long) {
    val transition = rememberInfiniteTransition(label = "breathe")
    val scale by transition.animateFloat(
        initialValue = 0.6f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breathe-scale",
    )
    Box(Modifier.size(180.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(180.dp)
                .scale(scale)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer)
        )
        Text(
            if (waitLeft > 0) "Breathe" else "Ready",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
private fun FreeContent(label: String, pkg: String?, onHome: () -> Unit, onOpen: (String) -> Unit) {
    Icon(
        Icons.Filled.Lock,
        contentDescription = null,
        modifier = Modifier.size(72.dp),
        tint = MaterialTheme.colorScheme.primary,
    )
    Spacer(Modifier.height(24.dp))
    Text("You're free", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
    Spacer(Modifier.height(12.dp))
    Text("$label isn't blocked right now.", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    Spacer(Modifier.height(40.dp))
    Button(onClick = { pkg?.let(onOpen) }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Open $label") }
    TextButton(onClick = onHome) { Text("Back to home screen") }
}
