package com.williamlebrato.superapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private val BgDark = Color(0xFF0B0F1A)
private val SurfaceCard = Color(0xFF131B2E)
private val SurfaceBorder = Color(0xFF23304D)
private val AccentIndigo = Color(0xFF6366F1)
private val AccentCyan = Color(0xFF38BDF8)
private val TextPrimary = Color(0xFFF8FAFC)
private val TextSecondary = Color(0xFF94A3B8)

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val message: String = "You're on the latest version") : UpdateUiState
    data class Updating(
        val release: ReleaseInfo,
        val progress: Float,
        val stageText: String
    ) : UpdateUiState
    data class ReadyToInstall(
        val release: ReleaseInfo,
        val apkFile: File,
        val needsPermission: Boolean
    ) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val colors = darkColorScheme(
                primary = AccentIndigo,
                secondary = AccentCyan,
                background = BgDark,
                surface = SurfaceCard,
                onPrimary = Color.White,
                onBackground = TextPrimary,
                onSurface = TextPrimary
            )
            MaterialTheme(colorScheme = colors) {
                SuperAppRoot()
            }
        }
    }
}

@Composable
private fun SuperAppRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeApp by remember { mutableStateOf<MiniApp?>(null) }
    var updateState by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    fun runUpdateCheck(showUpToDateBanner: Boolean) {
        scope.launch {
            updateState = UpdateUiState.Checking
            val checkResult = UpdateManager.checkForUpdate()
            checkResult.fold(
                onSuccess = { release ->
                    if (release == null) {
                        updateState = UpdateUiState.Idle
                        if (showUpToDateBanner) {
                            statusBanner = "Up to date (v${BuildConfig.VERSION_NAME})"
                        }
                    } else {
                        // Update detected! Show unmistakable visual loading screen with smooth stages.
                        var downloadProgress = 0f
                        updateState = UpdateUiState.Updating(
                            release = release,
                            progress = 0.08f,
                            stageText = "Update found — downloading v${release.versionName}…"
                        )

                        val downloadJob = async {
                            UpdateManager.downloadApk(context, release) { p ->
                                downloadProgress = p
                            }
                        }

                        // Guarantee a clear, smooth visual update screen (at least ~2.6s)
                        // even if the APK downloads almost instantaneously.
                        val minVisualSteps = 26
                        for (step in 1..minVisualSteps) {
                            delay(100)
                            val visualP = step.toFloat() / minVisualSteps.toFloat()
                            val combined = if (downloadJob.isCompleted) {
                                visualP
                            } else {
                                minOf(visualP, 0.15f + downloadProgress * 0.75f)
                            }
                            val stage = when {
                                combined < 0.35f -> "Downloading v${release.versionName}…"
                                combined < 0.75f -> "Unpacking update bundle…"
                                combined < 0.95f -> "Verifying SuperApp package…"
                                else -> "Launching installer…"
                            }
                            updateState = UpdateUiState.Updating(
                                release = release,
                                progress = combined.coerceIn(0.08f, 0.98f),
                                stageText = stage
                            )
                        }

                        // Wait if download is still finishing on a slower connection
                        while (!downloadJob.isCompleted) {
                            val stage = "Downloading v${release.versionName} (${(downloadProgress * 100).toInt()}%)…"
                            updateState = UpdateUiState.Updating(
                                release = release,
                                progress = (0.15f + downloadProgress * 0.80f).coerceIn(0.15f, 0.96f),
                                stageText = stage
                            )
                            delay(120)
                        }

                        val downloaded = downloadJob.await()
                        downloaded.fold(
                            onSuccess = { apkFile ->
                                updateState = UpdateUiState.Updating(
                                    release = release,
                                    progress = 1f,
                                    stageText = "Update ready!"
                                )
                                delay(350)
                                val canInstall = UpdateManager.canInstallPackages(context)
                                updateState = UpdateUiState.ReadyToInstall(
                                    release = release,
                                    apkFile = apkFile,
                                    needsPermission = !canInstall
                                )
                                if (canInstall) {
                                    UpdateManager.launchApkInstaller(context, apkFile)
                                }
                            },
                            onFailure = { err ->
                                updateState = UpdateUiState.Error(
                                    err.message ?: "Failed to download update"
                                )
                            }
                        )
                    }
                },
                onFailure = { err ->
                    updateState = UpdateUiState.Idle
                    if (showUpToDateBanner) {
                        statusBanner = "Update check failed: ${err.message ?: "offline"}"
                    }
                }
            )
        }
    }

    // Automatically check for updates every time the app launches
    LaunchedEffect(Unit) {
        runUpdateCheck(showUpToDateBanner = false)
    }

    // Auto-hide transient status banner
    LaunchedEffect(statusBanner) {
        if (statusBanner != null) {
            delay(3200)
            statusBanner = null
        }
    }

    BackHandler(enabled = activeApp != null) {
        activeApp = null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
    ) {
        val currentMiniApp = activeApp
        if (currentMiniApp != null) {
            currentMiniApp.content { activeApp = null }
        } else {
            LauncherHomeScreen(
                apps = MiniAppRegistry.apps,
                isChecking = updateState is UpdateUiState.Checking,
                statusBanner = statusBanner,
                onCheckForUpdates = { runUpdateCheck(showUpToDateBanner = true) },
                onOpenApp = { activeApp = it }
            )
        }

        // Full-screen visual update overlay whenever an update is downloading or ready
        AnimatedVisibility(
            visible = updateState is UpdateUiState.Updating ||
                updateState is UpdateUiState.ReadyToInstall ||
                updateState is UpdateUiState.Error,
            enter = fadeIn(tween(250)),
            exit = fadeOut(tween(250))
        ) {
            when (val state = updateState) {
                is UpdateUiState.Updating -> {
                    UpdateLoadingOverlay(
                        release = state.release,
                        progress = state.progress,
                        stageText = state.stageText
                    )
                }
                is UpdateUiState.ReadyToInstall -> {
                    UpdateReadyOverlay(
                        release = state.release,
                        needsPermission = state.needsPermission,
                        onGrantPermission = {
                            UpdateManager.openInstallPermissionSettings(context)
                            updateState = state.copy(needsPermission = false)
                        },
                        onInstallNow = {
                            if (UpdateManager.canInstallPackages(context)) {
                                UpdateManager.launchApkInstaller(context, state.apkFile)
                            } else {
                                updateState = state.copy(needsPermission = true)
                                UpdateManager.openInstallPermissionSettings(context)
                            }
                        },
                        onDismiss = { updateState = UpdateUiState.Idle }
                    )
                }
                is UpdateUiState.Error -> {
                    UpdateErrorOverlay(
                        message = state.message,
                        onRetry = { runUpdateCheck(showUpToDateBanner = true) },
                        onDismiss = { updateState = UpdateUiState.Idle }
                    )
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun LauncherHomeScreen(
    apps: List<MiniApp>,
    isChecking: Boolean,
    statusBanner: String?,
    onCheckForUpdates: () -> Unit,
    onOpenApp: (MiniApp) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "SuperApp",
                    color = TextPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        color = AccentCyan,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "•",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                    Text(
                        text = if (isChecking) "Checking for updates…" else "Auto-update active",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                }
            }

            IconButton(
                onClick = onCheckForUpdates,
                enabled = !isChecking,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(SurfaceCard)
                    .border(1.dp, SurfaceBorder, CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Check for updates",
                    tint = if (isChecking) AccentCyan else TextPrimary
                )
            }
        }

        if (statusBanner != null) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SurfaceCard)
                    .border(1.dp, SurfaceBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = AccentCyan,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = statusBanner,
                    color = TextPrimary,
                    fontSize = 13.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        if (apps.isEmpty()) {
            // Clean empty state when no mini-apps are installed yet
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 48.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(SurfaceCard)
                        .border(1.dp, SurfaceBorder, RoundedCornerShape(24.dp))
                        .padding(horizontal = 28.dp, vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                Brush.linearGradient(listOf(AccentIndigo, AccentCyan))
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Apps,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    Text(
                        text = "No apps installed yet",
                        color = TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Your SuperApp shell is ready. Whenever a new mini-app or update is published, this app will automatically detect and update itself on launch.",
                        color = TextSecondary,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    Button(
                        onClick = onCheckForUpdates,
                        enabled = !isChecking,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentIndigo),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isChecking) "Checking…" else "Check for Updates",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(apps, key = { it.id }) { app ->
                    MiniAppCard(app = app, onClick = { onOpenApp(app) })
                }
            }
        }
    }
}

@Composable
private fun MiniAppCard(app: MiniApp, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(SurfaceCard)
            .border(1.dp, SurfaceBorder, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(18.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(app.accentColor.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = app.icon,
                contentDescription = app.name,
                tint = app.accentColor,
                modifier = Modifier.size(26.dp)
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = app.name,
            color = TextPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = app.description,
            color = TextSecondary,
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun UpdateLoadingOverlay(
    release: ReleaseInfo,
    progress: Float,
    stageText: String
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "update_progress"
    )
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = BgDark.copy(alpha = 0.97f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .scale(pulseScale)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(AccentIndigo, AccentCyan))),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(42.dp)
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            Text(
                text = "Updating SuperApp",
                color = TextPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "v${BuildConfig.VERSION_NAME}  →  v${release.versionName}",
                color = AccentCyan,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(modifier = Modifier.height(28.dp))

            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = AccentCyan,
                trackColor = SurfaceBorder,
                strokeCap = StrokeCap.Round
            )

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stageText,
                    color = TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${(animatedProgress * 100).toInt()}%",
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (release.releaseNotes.isNotBlank()) {
                Spacer(modifier = Modifier.height(28.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(SurfaceCard)
                        .border(1.dp, SurfaceBorder, RoundedCornerShape(16.dp))
                        .padding(16.dp)
                ) {
                    Text(
                        text = "What's new",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = release.releaseNotes,
                        color = TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun UpdateReadyOverlay(
    release: ReleaseInfo,
    needsPermission: Boolean,
    onGrantPermission: () -> Unit,
    onInstallNow: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = BgDark.copy(alpha = 0.97f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(AccentIndigo.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = AccentCyan,
                    modifier = Modifier.size(40.dp)
                )
            }

            Spacer(modifier = Modifier.height(22.dp))

            Text(
                text = "v${release.versionName} Downloaded",
                color = TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = if (needsPermission) {
                    "Enable \"Allow from this source\" once so SuperApp can install updates automatically."
                } else {
                    "Tap below to apply the update right inside SuperApp."
                },
                color = TextSecondary,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                lineHeight = 20.sp
            )

            Spacer(modifier = Modifier.height(26.dp))

            Button(
                onClick = if (needsPermission) onGrantPermission else onInstallNow,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentIndigo),
                contentPadding = PaddingValues(vertical = 14.dp)
            ) {
                Text(
                    text = if (needsPermission) "Allow App Updates" else "Install Update",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Later", color = TextSecondary)
            }
        }
    }
}

@Composable
private fun UpdateErrorOverlay(
    message: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = BgDark.copy(alpha = 0.96f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Update Failed",
                color = TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = message,
                color = TextSecondary,
                fontSize = 14.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Try Again")
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Close", color = TextSecondary)
            }
        }
    }
}
