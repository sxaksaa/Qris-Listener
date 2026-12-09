package com.aksaxiterz.qrislistener

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aksaxiterz.qrislistener.data.AppPreferences
import com.aksaxiterz.qrislistener.data.UploadStatus
import com.aksaxiterz.qrislistener.listener.ListenerConnection
import com.aksaxiterz.qrislistener.service.ListenerStatus
import com.aksaxiterz.qrislistener.service.listenerStatus
import com.aksaxiterz.qrislistener.network.UploadWorker
import com.aksaxiterz.qrislistener.network.WebhookUrlPolicy
import com.aksaxiterz.qrislistener.service.ListenerForegroundService
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Purple = Color(0xFFB894FF)
private val PurpleStrong = Color(0xFF8B5CF6)
private val Background = Color(0xFF09060F)
private val GlassTop = Color(0xCC21172F)
private val GlassBottom = Color(0xB3120D1B)
private val TextPrimary = Color(0xFFF7F1FF)
private val TextSecondary = Color(0xFFBDB3CA)
private val Positive = Color(0xFF62D9A2)
private val Warning = Color(0xFFFFC86B)
private val Danger = Color(0xFFFF7E9D)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Purple,
                    onPrimary = Color(0xFF190D29),
                    background = Background,
                    onBackground = TextPrimary,
                    surface = Color(0xFF171020),
                    onSurface = TextPrimary,
                    surfaceVariant = Color(0xFF21182D),
                    onSurfaceVariant = TextSecondary,
                    outline = Color.White.copy(alpha = 0.16f),
                ),
            ) {
                ListenerScreen()
            }
        }
    }
}

@Composable
private fun ListenerScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val preferences = remember { AppPreferences(context) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(preferences.settings()) }
    var refresh by remember { mutableIntStateOf(0) }
    var showToken by remember { mutableStateOf(false) }
    var showSecret by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, preferences, scope) {
        var stopObserving: (() -> Unit)? = null
        fun startObserving() {
            if (stopObserving == null) {
                stopObserving = preferences.observeStatusChanges { scope.launch { refresh++ } }
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> startObserving()
                Lifecycle.Event.ON_RESUME -> refresh++
                Lifecycle.Event.ON_STOP -> {
                    stopObserving?.invoke()
                    stopObserving = null
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) startObserving()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            stopObserving?.invoke()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { refresh++ }
    val lastEvent = remember(refresh) { preferences.lastEvent() }
    val queued = remember(refresh) { preferences.queue().size }
    val failed = remember(refresh) { preferences.failedQueue().size }
    val recentIssues = remember(refresh) { preferences.failedQueue().takeLast(3).asReversed() }
    val blockedCode = remember(refresh) { preferences.configurationBlockedCode() }
    val listenerConnected by ListenerConnection.connected.collectAsStateWithLifecycle()
    val uploadStatus = remember(refresh) { preferences.uploadStatus() }
    val retryNotBefore = remember(refresh) { preferences.retryNotBefore() }
    val savedSettings = remember(refresh) { preferences.settings() }
    val connectionConfigured = WebhookUrlPolicy.isAllowed(savedSettings.webhookUrl) &&
        savedSettings.webhookToken.isNotBlank() &&
        savedSettings.webhookSecret.isNotBlank() &&
        savedSettings.allowedPackage.isNotBlank() &&
        savedSettings.deviceId.isNotBlank()
    var connectionExpanded by remember { mutableStateOf(!connectionConfigured) }
    val listenerEnabled = remember(refresh) {
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }
    val notificationPermissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    val overview = listenerStatus(savedSettings.enabled, listenerEnabled, listenerConnected, connectionConfigured,
        queued, failed, blockedCode, uploadStatus, retryNotBefore)
    val badge = when {
        blockedCode != null -> "PAUSED"
        overview.healthy -> "ARMED"
        !savedSettings.enabled -> "OFF"
        listenerEnabled && connectionConfigured -> "WAITING"
        else -> "SETUP"
    }

    GlassBackground {
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = TextPrimary,
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 24.dp)
                        .imePadding(),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    DashboardHeader(overview.healthy, badge)
                    StatusCard(
                        status = overview,
                        access = listenerEnabled,
                        configured = connectionConfigured,
                        queued = queued,
                        failed = failed,
                        blocked = blockedCode != null,
                        onFixConfiguration = { connectionExpanded = true },
                    )
                    GlassPanel {
                        ExpandableSectionHeader(
                            title = "Secure connection",
                            subtitle = if (connectionConfigured) {
                                "Configured securely with Android Keystore."
                            } else {
                                "Complete the encrypted webhook credentials."
                            },
                            expanded = connectionExpanded,
                            onToggle = { connectionExpanded = !connectionExpanded },
                        )
                        AnimatedVisibility(visible = connectionExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Input(
                                    if (BuildConfig.STAGING_LOOPBACK_ONLY) "Webhook USB loopback URL" else "Pinned webhook endpoint",
                                    settings.webhookUrl,
                                    readOnly = true,
                                ) {
                                    // Production and staging endpoints are pinned at build time.
                                }
                                SecretInput(
                                    label = "Bearer webhook token",
                                    value = settings.webhookToken,
                                    visible = showToken,
                                    onVisibilityChange = { showToken = !showToken },
                                ) { settings = settings.copy(webhookToken = it) }
                                SecretInput(
                                    label = "HMAC signing secret",
                                    value = settings.webhookSecret,
                                    visible = showSecret,
                                    onVisibilityChange = { showSecret = !showSecret },
                                ) { settings = settings.copy(webhookSecret = it) }
                                Input("GoPay Merchant package", settings.allowedPackage) {
                                    settings = settings.copy(allowedPackage = it)
                                }
                                Input("Device ID (must match server)", settings.deviceId) {
                                    settings = settings.copy(deviceId = it)
                                }
                                Surface(
                                    color = Color.White.copy(alpha = 0.035f),
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.07f)),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text("Forward payments", fontWeight = FontWeight.SemiBold)
                                            Text(
                                                "Keeps the listener and retry queue active.",
                                                color = TextSecondary,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                        Switch(
                                            checked = settings.enabled,
                                            onCheckedChange = { settings = settings.copy(enabled = it) },
                                        )
                                    }
                                }
                                Button(
                                    onClick = {
                                        val trimmedSettings = settings.copy(
                                            webhookUrl = settings.webhookUrl.trim(),
                                            webhookToken = settings.webhookToken.trim(),
                                            webhookSecret = settings.webhookSecret.trim(),
                                            allowedPackage = settings.allowedPackage.trim(),
                                            deviceId = settings.deviceId.trim(),
                                        )
                                        val cleanConnectionConfigured =
                                            WebhookUrlPolicy.isAllowed(trimmedSettings.webhookUrl) &&
                                                trimmedSettings.webhookToken.isNotBlank() &&
                                                trimmedSettings.webhookSecret.isNotBlank() &&
                                                trimmedSettings.allowedPackage.isNotBlank() &&
                                                trimmedSettings.deviceId.isNotBlank()
                                        val cleanSettings = trimmedSettings.copy(
                                            enabled = trimmedSettings.enabled && cleanConnectionConfigured,
                                        )
                                        settings = cleanSettings
                                        preferences.save(cleanSettings)
                                        if (cleanSettings.enabled) preferences.retryConfigurationFailures()

                                        if (cleanSettings.enabled) {
                                            UploadWorker.enqueue(context)
                                            UploadWorker.scheduleSafetyNet(context)
                                            runCatching { ListenerForegroundService.start(context) }
                                            if (!notificationPermissionGranted &&
                                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                                            ) {
                                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                        } else {
                                            UploadWorker.cancelScheduledWork(context)
                                            ListenerForegroundService.stop(context)
                                        }

                                        if (cleanConnectionConfigured) {
                                            connectionExpanded = false
                                        }
                                        refresh++
                                        scope.launch {
                                            snackbar.showSnackbar(
                                                if (cleanSettings.enabled && cleanConnectionConfigured) {
                                                    "Configuration saved. Pending uploads will retry."
                                                } else if (!cleanSettings.enabled && cleanConnectionConfigured) {
                                                    "Configuration saved. Forwarding is off; pending payments are retained."
                                                } else {
                                                    "Configuration saved. Complete all fields before forwarding."
                                                },
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Purple,
                                        contentColor = Color(0xFF190D29),
                                    ),
                                ) {
                                    Icon(Icons.Rounded.Lock, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(if (blockedCode != null) "Save & retry uploads" else "Save configuration", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    AccessActions(
                        listenerEnabled = listenerEnabled,
                        notificationPermissionGranted = notificationPermissionGranted,
                        onGrantListener = {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        },
                        onGrantNotification = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onBatterySettings = {
                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        },
                    )

                    if (recentIssues.isNotEmpty()) {
                        GlassPanel {
                            SectionHeader(Icons.Rounded.ErrorOutline, "Device issues", "Saved on this phone for review. Latest ${recentIssues.size} of $failed.")
                            recentIssues.forEach { issue ->
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("HTTP ${issue.responseCode} · ${issue.event.amount?.let(::formatIdr) ?: "Unknown amount"}", fontWeight = FontWeight.SemiBold, color = Warning)
                                    Text(SimpleDateFormat("dd MMM, HH:mm:ss", Locale.getDefault()).format(Date(issue.failedAt)), color = TextSecondary)
                                    Text(if (issue.responseCode in AppPreferences.CONFIGURATION_ERRORS) "Correct the secure configuration, then Save & retry uploads." else "The server rejected this event. Check the website admin before retrying it.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    LastEventCard(lastEvent = lastEvent, onRefresh = { refresh++ })

                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = Positive, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (BuildConfig.STAGING_LOOPBACK_ONLY) {
                                "AES-256 encrypted • USB-only staging • Bearer + HMAC"
                            } else {
                                "AES-256 encrypted • HTTPS • Bearer + HMAC"
                            },
                            color = TextSecondary,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassBackground(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                listOf(Color(0xFF09060F), Color(0xFF130A20), Color(0xFF09060F)),
            ),
        ),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val topGlowCenter = Offset(size.width * 0.92f, size.height * 0.06f)
            val topGlowRadius = size.width * 0.72f
            drawRect(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0f to PurpleStrong.copy(alpha = 0.28f),
                        0.55f to PurpleStrong.copy(alpha = 0.09f),
                        1f to Color.Transparent,
                    ),
                    center = topGlowCenter,
                    radius = topGlowRadius,
                ),
            )

            val sideGlowCenter = Offset(size.width * 0.02f, size.height * 0.57f)
            val sideGlowRadius = size.width * 0.68f
            drawRect(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0f to Color(0xFF5B21B6).copy(alpha = 0.2f),
                        0.62f to Color(0xFF5B21B6).copy(alpha = 0.06f),
                        1f to Color.Transparent,
                    ),
                    center = sideGlowCenter,
                    radius = sideGlowRadius,
                ),
            )
        }
        content()
    }
}

@Composable
private fun DashboardHeader(armed: Boolean, badge: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Purple.copy(alpha = 0.28f), PurpleStrong.copy(alpha = 0.1f)),
                    ),
                )
                .border(1.dp, Purple.copy(alpha = 0.45f), RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.aksa_logo),
                contentDescription = "Aksa Xiterz logo",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(2.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Aksa QRIS Listener", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Secure payment notification bridge", color = TextSecondary)
        }
        StatusBadge(armed, badge)
    }
}

@Composable
private fun StatusBadge(armed: Boolean, label: String) {
    val color = if (armed) Positive else Warning
    Surface(
        color = color.copy(alpha = 0.1f),
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).background(color, CircleShape))
            Spacer(Modifier.width(6.dp))
            Text(label, color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun StatusCard(
    status: ListenerStatus,
    access: Boolean,
    configured: Boolean,
    queued: Int,
    failed: Int,
    blocked: Boolean,
    onFixConfiguration: () -> Unit,
) {
    GlassPanel(accent = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    status.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    status.detail,
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Icon(
                if (status.healthy) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (status.healthy) Positive else Warning,
                modifier = Modifier.size(28.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            StatusTile("Access", if (access) "Granted" else "Missing", access, Modifier.weight(1f))
            StatusTile("Configuration", if (configured) "Saved" else "Incomplete", configured, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            QueueTile(Icons.Rounded.CloudQueue, "Queued", queued, Warning, Modifier.weight(1f))
            QueueTile(Icons.Rounded.ErrorOutline, "Device issues", failed, Danger, Modifier.weight(1f))
        }
        Text(status.lastUpload, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        if (blocked) {
            OutlinedButton(onClick = onFixConfiguration, modifier = Modifier.fillMaxWidth()) {
                Text("Review secure configuration")
            }
        }
    }
}

@Composable
private fun StatusTile(label: String, value: String, good: Boolean, modifier: Modifier = Modifier) {
    val color = if (good) Positive else Warning
    Surface(
        modifier = modifier,
        color = Color.White.copy(alpha = 0.035f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.07f)),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(label, color = TextSecondary, style = MaterialTheme.typography.labelSmall)
            Text(value, color = color, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun QueueTile(icon: ImageVector, label: String, count: Int, color: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = Color.White.copy(alpha = 0.035f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.07f)),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(9.dp))
            Column {
                Text(label, color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                Text(count.toString(), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun AccessActions(
    listenerEnabled: Boolean,
    notificationPermissionGranted: Boolean,
    onGrantListener: () -> Unit,
    onGrantNotification: () -> Unit,
    onBatterySettings: () -> Unit,
) {
    GlassPanel {
        SectionHeader(
            icon = Icons.Rounded.NotificationsActive,
            title = "Device access",
            subtitle = "Android permissions required for reliable monitoring.",
        )
        OutlinedButton(
            onClick = onGrantListener,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(15.dp),
            border = BorderStroke(1.dp, if (listenerEnabled) Positive.copy(alpha = 0.45f) else Purple.copy(alpha = 0.6f)),
        ) {
            Text(if (listenerEnabled) "Notification access granted" else "Grant notification access")
        }
        if (!notificationPermissionGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            OutlinedButton(
                onClick = onGrantNotification,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(15.dp),
                border = BorderStroke(1.dp, Warning.copy(alpha = 0.55f)),
            ) {
                Text("Allow persistent service notification")
            }
        }
        OutlinedButton(
            onClick = onBatterySettings,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(15.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        ) {
            Text("Open battery optimization settings", color = TextSecondary)
        }
    }
}

@Composable
private fun LastEventCard(lastEvent: com.aksaxiterz.qrislistener.data.NotificationEvent?, onRefresh: () -> Unit) {
    GlassPanel {
        SectionHeader(
            icon = Icons.Rounded.Security,
            title = "Last observed event",
            subtitle = "Raw notification details stay encrypted on this device.",
        )
        if (lastEvent == null) {
            Text("No matching notification observed yet.", color = TextSecondary)
        } else {
            Text(lastEvent.packageName, color = Purple, style = MaterialTheme.typography.labelMedium)
            Text(lastEvent.title.ifBlank { "(no title)" }, fontWeight = FontWeight.SemiBold)
            Text(lastEvent.text.ifBlank { "(no text)" }, color = TextSecondary)
            lastEvent.amount?.let {
                Text(
                    formatIdr(it),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Positive,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoChip("Class: ${lastEvent.classification}")
                InfoChip(SimpleDateFormat("dd MMM, HH:mm:ss", Locale("id", "ID")).format(Date(lastEvent.postedAt)))
            }
        }
        OutlinedButton(
            onClick = onRefresh,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(15.dp),
            border = BorderStroke(1.dp, Purple.copy(alpha = 0.35f)),
        ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(7.dp))
            Text("Refresh status")
        }
    }
}

@Composable
private fun InfoChip(text: String) {
    Surface(color = Color.White.copy(alpha = 0.05f), shape = RoundedCornerShape(50)) {
        Text(text, modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp), color = TextSecondary, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun ExpandableSectionHeader(
    title: String,
    subtitle: String,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).background(Purple.copy(alpha = 0.12f), RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Security, contentDescription = null, tint = Purple, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
        Icon(
            if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = if (expanded) "Hide connection settings" else "Show connection settings",
            tint = TextSecondary,
        )
    }
}

@Composable
private fun SectionHeader(icon: ImageVector, title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(40.dp).background(Purple.copy(alpha = 0.12f), RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Purple, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(11.dp))
        Column {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun GlassPanel(
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    val top = if (accent) Purple.copy(alpha = 0.19f) else GlassTop

    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 18.dp,
                shape = shape,
                clip = false,
                ambientColor = Purple.copy(alpha = 0.1f),
                spotColor = Purple.copy(alpha = 0.16f),
            )
            .clip(shape)
            .background(Brush.linearGradient(listOf(top, GlassBottom)))
            .border(
                BorderStroke(
                    1.dp,
                    Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = 0.16f),
                            Purple.copy(alpha = if (accent) 0.46f else 0.28f),
                            Color.White.copy(alpha = 0.05f),
                        ),
                    ),
                ),
                shape,
            )
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun Input(
    label: String,
    value: String,
    readOnly: Boolean = false,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        readOnly = readOnly,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(15.dp),
        colors = glassTextFieldColors(),
    )
}

@Composable
private fun SecretInput(
    label: String,
    value: String,
    visible: Boolean,
    onVisibilityChange: () -> Unit,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = onVisibilityChange) {
                Icon(
                    if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = if (visible) "Hide $label" else "Show $label",
                )
            }
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(15.dp),
        colors = glassTextFieldColors(),
    )
}

@Composable
private fun glassTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Purple,
    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
    focusedContainerColor = Color.White.copy(alpha = 0.045f),
    unfocusedContainerColor = Color.White.copy(alpha = 0.025f),
    focusedLabelColor = Purple,
    unfocusedLabelColor = TextSecondary,
    cursorColor = Purple,
)

private fun formatIdr(amount: Long): String =
    NumberFormat.getCurrencyInstance(Locale("id", "ID")).format(amount)
