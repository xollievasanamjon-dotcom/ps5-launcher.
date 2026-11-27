package com.example.ps5launcher

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent as AKeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AppItem(
    val label: String,
    val pkg: String,
    val icon: ImageBitmap,
    val isGame: Boolean,
    val isMedia: Boolean,
    val launch: Intent,
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideBars()
        setContent { Launcher() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }

    // Pressing Home while already on the launcher
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
    }

    private fun hideBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}

@Suppress("DEPRECATION")
@SuppressLint("QueryPermissionsNeeded")
fun loadApps(context: Context): List<AppItem> {
    val pm = context.packageManager
    val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(query, 0)
        .filter { it.activityInfo.packageName != context.packageName }
        .distinctBy { it.activityInfo.packageName }
        .mapNotNull { ri ->
            try {
                val ai = ri.activityInfo.applicationInfo
                val cat = ai.category
                val game = cat == ApplicationInfo.CATEGORY_GAME ||
                    (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0
                val media = cat == ApplicationInfo.CATEGORY_VIDEO ||
                    cat == ApplicationInfo.CATEGORY_AUDIO ||
                    cat == ApplicationInfo.CATEGORY_IMAGE
                AppItem(
                    label = ri.loadLabel(pm).toString(),
                    pkg = ri.activityInfo.packageName,
                    icon = ri.loadIcon(pm).toBitmap(256, 256).asImageBitmap(),
                    isGame = game,
                    isMedia = media,
                    launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                        .setClassName(ri.activityInfo.packageName, ri.activityInfo.name)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
                )
            } catch (e: Exception) { null }
        }
}

@Composable
fun Launcher() {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf(emptyList<AppItem>()) }
    var reload by remember { mutableIntStateOf(0) }
    var tab by remember { mutableIntStateOf(0) }
    var selected by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    val focus = remember { FocusRequester() }

    // Reload when apps are installed/removed
    DisposableEffect(Unit) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { reload++ }
        }
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ctx.registerReceiver(r, f)
        onDispose { ctx.unregisterReceiver(r) }
    }
    LaunchedEffect(reload) { apps = withContext(Dispatchers.Default) { loadApps(ctx) } }

    val shown = remember(apps, tab) {
        if (tab == 0)
            apps.sortedWith(compareByDescending<AppItem> { it.isGame }.thenBy { it.label.lowercase() })
        else
            apps.filter { it.isMedia }.sortedBy { it.label.lowercase() }
    }
    val sel = selected.coerceIn(0, maxOf(0, shown.lastIndex))

    fun launch(item: AppItem?) {
        item ?: return
        try { ctx.startActivity(item.launch) } catch (_: Exception) {}
    }
    fun switchTab(t: Int) { tab = t; selected = 0 }

    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(sel, shown.size) { if (shown.isNotEmpty()) listState.animateScrollToItem(sel) }
    BackHandler(true) { /* launcher never exits */ }

    Box(
        Modifier
            .fillMaxSize()
            .animatedBackdrop()
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.nativeKeyEvent.keyCode) {
                    AKeyEvent.KEYCODE_DPAD_RIGHT -> { selected = (sel + 1).coerceAtMost(shown.lastIndex); true }
                    AKeyEvent.KEYCODE_DPAD_LEFT -> { selected = (sel - 1).coerceAtLeast(0); true }
                    AKeyEvent.KEYCODE_DPAD_CENTER, AKeyEvent.KEYCODE_ENTER,
                    AKeyEvent.KEYCODE_BUTTON_A -> { launch(shown.getOrNull(sel)); true }
                    AKeyEvent.KEYCODE_BUTTON_L1 -> { switchTab(0); true }
                    AKeyEvent.KEYCODE_BUTTON_R1 -> { switchTab(1); true }
                    else -> false
                }
            }
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 28.dp)) {
            TopBar(tab, ::switchTab)
            Spacer(Modifier.weight(1f))

            if (shown.isEmpty()) {
                Text(
                    if (apps.isEmpty()) "Loading…" else "Nothing here yet",
                    color = Color.White.copy(alpha = 0.6f), fontSize = 22.sp,
                    modifier = Modifier.padding(start = 12.dp)
                )
            } else {
                LazyRow(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    itemsIndexed(shown, key = { _, a -> a.pkg }) { i, app ->
                        Tile(app, i == sel) {
                            if (i == sel) launch(app) else selected = i
                        }
                    }
                }
                Text(
                    shown[sel].label,
                    color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, modifier = Modifier.padding(start = 16.dp)
                )
            }

            Spacer(Modifier.weight(1f))
            PlayButton(enabled = shown.isNotEmpty()) { launch(shown.getOrNull(sel)) }
        }
    }
}

@Composable
fun TopBar(tab: Int, onTab: (Int) -> Unit) {
    val ctx = LocalContext.current
    var time by remember { mutableStateOf("") }
    var battery by remember { mutableIntStateOf(-1) }
    var charging by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        while (true) { time = fmt.format(Date()); delay(1000) }
    }
    DisposableEffect(Unit) {
        fun update(i: Intent) {
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level >= 0) battery = level * 100 / scale
            val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        }
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = update(i)
        }
        ctx.registerReceiver(r, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { update(it) }
        onDispose { ctx.unregisterReceiver(r) }
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        listOf("Games", "Media").forEachIndexed { i, name ->
            val active = i == tab
            Column(
                Modifier
                    .padding(end = 36.dp)
                    .pointerInput(i) { detectTapGestures { onTab(i) } },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    name,
                    color = if (active) Color.White else Color.White.copy(alpha = 0.5f),
                    fontSize = 24.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.height(3.dp).width(if (active) 36.dp else 0.dp)
                        .clip(CircleShape).background(Color.White)
                )
            }
        }
        Spacer(Modifier.weight(1f))
        if (battery >= 0) {
            Text(
                (if (charging) "⚡ " else "") + "$battery%",
                color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.width(24.dp))
        }
        Text(time, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Tile(app: AppItem, selected: Boolean, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (selected) 1.12f else 1f, tween(180), label = "scale")
    val shape = RoundedCornerShape(40.dp)
    Box(
        Modifier
            .size(190.dp)
            .scale(scale)
            .drawBehind {
                if (selected) {
                    // soft white glow: stacked translucent strokes
                    for (k in 1..9) {
                        val w = k * 5f
                        drawRoundRect(
                            Color.White.copy(alpha = 0.22f * (1f - k / 10f)),
                            topLeft = Offset(-w / 2, -w / 2),
                            size = androidx.compose.ui.geometry.Size(size.width + w, size.height + w),
                            cornerRadius = CornerRadius(40.dp.toPx() + w / 2),
                            style = Stroke(width = w)
                        )
                    }
                }
            }
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF263148), Color(0xFF131A2B))))
            .then(if (selected) Modifier.border(4.dp, Color.White, shape)
                  else Modifier.border(1.dp, Color.White.copy(alpha = 0.12f), shape))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Image(
            bitmap = app.icon, contentDescription = app.label,
            contentScale = ContentScale.Fit, modifier = Modifier.size(118.dp)
        )
    }
}

@Composable
fun PlayButton(enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .height(68.dp).width(240.dp)
            .clip(RoundedCornerShape(34.dp))
            .background(if (enabled) Color.White else Color.White.copy(alpha = 0.25f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text("▶  Play", color = Color(0xFF0A0F1E), fontSize = 28.sp, fontWeight = FontWeight.Bold)
    }
}

/** Slowly drifting dark-blue gradient with a moving soft glow. */
@Composable
fun Modifier.animatedBackdrop(): Modifier {
    val t by rememberInfiniteTransition(label = "bg").animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Reverse),
        label = "t"
    )
    return this.drawBehind {
        val c1 = lerp(Color(0xFF03060F), Color(0xFF071533), t)
        val c2 = lerp(Color(0xFF0A1B45), Color(0xFF020510), t)
        val c3 = lerp(Color(0xFF010208), Color(0xFF0B2A6B), t)
        drawRect(
            Brush.linearGradient(
                listOf(c1, c2, c3),
                start = Offset(size.width * t, 0f),
                end = Offset(size.width * (1f - t), size.height)
            )
        )
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0x402A6BFF), Color.Transparent),
                center = Offset(size.width * (0.15f + 0.7f * t), size.height * (0.35f + 0.2f * t)),
                radius = size.width * 0.5f
            ),
            radius = size.width * 0.5f,
            center = Offset(size.width * (0.15f + 0.7f * t), size.height * (0.35f + 0.2f * t))
        )
    }
}
