package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.CameraFacing
import com.example.data.LiveRoom
import com.example.data.LiveRoomRepository
import com.example.data.RoomStatus
import com.example.ui.components.LiveVoiceMeter
import com.example.ui.components.NoRecordBadge
import com.example.ui.components.PulsingStatusPill
import com.example.ui.theme.LiveCrimson
import com.example.ui.theme.LiveCrimsonDark
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.SlateSecondary
import com.example.ui.theme.ViewfinderCyan
import com.example.ui.theme.ViewfinderCyanDark
import com.example.webrtc.RtcLinkState
import com.example.webrtc.WebRtcSessionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

/**
 * Camera Phone screen — requires ZERO sign-in!
 * Opens straight from the Monitor's generated 12-char link/code and streams
 * live Camera + clear Mic over peer-to-peer WebRTC (zero recording/saving).
 */
@Composable
fun HostCameraScreen(
    roomId: String,
    repository: LiveRoomRepository,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasPermissions by remember { mutableStateOf(hasCameraAndMicPermission(context)) }
    var permissionDeniedOnce by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val camOk = grants[Manifest.permission.CAMERA] == true
        val micOk = grants[Manifest.permission.RECORD_AUDIO] == true
        hasPermissions = camOk && micOk
        if (!hasPermissions) permissionDeniedOnce = true
    }

    LaunchedEffect(Unit) {
        if (!hasPermissions) {
            permissionLauncher.launch(
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            )
        }
    }

    val rtcManager = remember(context) { WebRtcSessionManager(context) }
    val rtcState by rtcManager.linkState.collectAsStateWithLifecycle()
    val audioLevel by rtcManager.audioLevel.collectAsStateWithLifecycle()
    val rtcError by rtcManager.errorMessage.collectAsStateWithLifecycle()

    var room by remember { mutableStateOf<LiveRoom?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var startedOffer by remember { mutableStateOf(false) }
    var roomReady by remember { mutableStateOf(false) }
    var localAudioEnabled by remember { mutableStateOf(true) }
    var localVideoEnabled by remember { mutableStateOf(true) }
    var localFacing by remember { mutableStateOf(CameraFacing.BACK) }

    fun stopAndExit() {
        rtcManager.stopSession()
        scope.launch {
            if (roomReady) repository.cameraDisconnect(roomId)
            onExit()
        }
    }

    BackHandler { stopAndExit() }

    DisposableEffect(Unit) {
        onDispose {
            rtcManager.release()
            if (roomReady) {
                scope.launch { repository.cameraDisconnect(roomId) }
            }
        }
    }

    // Step 1: Verify Monitor's secret 12-char link exists (NO sign-in needed!)
    LaunchedEffect(roomId, hasPermissions) {
        if (!hasPermissions) return@LaunchedEffect
        errorMsg = null
        val fetched = repository.cameraFetchRoom(roomId)
        fetched.onSuccess { initial ->
            room = initial
            roomReady = true
            localFacing = initial.parsedFacing
            localAudioEnabled = initial.audioEnabled
            localVideoEnabled = initial.videoEnabled

            if (!startedOffer) {
                startedOffer = true
                rtcManager.startHostSession(
                    facing = localFacing,
                    audioEnabled = localAudioEnabled,
                    videoEnabled = localVideoEnabled,
                    onLocalOffer = { sdp ->
                        scope.launch { repository.cameraPostOffer(roomId, sdp) }
                    },
                    onLocalCandidate = { candidate ->
                        scope.launch { repository.cameraAddOfferCandidate(roomId, candidate) }
                    }
                )
            }
        }.onFailure { err ->
            errorMsg = err.message ?: "Could not open live link."
        }
    }

    // Step 2: Observe Monitor's SDP answer, ICE candidates, lens flip & end-link
    LaunchedEffect(roomReady, roomId) {
        if (!roomReady) return@LaunchedEffect
        repository.observeRoom(roomId)
            .catch { error ->
                if (error is CancellationException) throw error
                errorMsg = error.message ?: "Connection lost."
            }
            .collect { updated ->
                if (updated == null || updated.parsedStatus == RoomStatus.CLOSED) {
                    rtcManager.stopSession()
                    roomReady = false
                    errorMsg = context.getString(R.string.camera_ended_msg)
                    return@collect
                }
                room = updated
                updated.answerSdp?.let { rtcManager.applyHostRemoteAnswer(it) }
                if (updated.answerCandidates.isNotEmpty()) {
                    rtcManager.addRemoteCandidates(updated.answerCandidates)
                }
                if (updated.parsedFacing != localFacing) {
                    localFacing = updated.parsedFacing
                    rtcManager.switchCamera(localFacing)
                }
                if (updated.audioEnabled != localAudioEnabled) {
                    localAudioEnabled = updated.audioEnabled
                    rtcManager.setLocalAudioEnabled(localAudioEnabled)
                }
                if (updated.videoEnabled != localVideoEnabled) {
                    localVideoEnabled = updated.videoEnabled
                    rtcManager.setLocalVideoEnabled(localVideoEnabled)
                }
            }
    }

    if (!hasPermissions) {
        CameraPermissionCard(
            deniedOnce = permissionDeniedOnce,
            onRequest = {
                permissionLauncher.launch(
                    arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                )
            },
            onOpenSettings = {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                }
                context.startActivity(intent)
            },
            onBack = onExit
        )
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        AndroidView(
            factory = { ctx ->
                SurfaceViewRenderer(ctx).apply {
                    init(rtcManager.eglBase.eglBaseContext, null)
                    setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                    setEnableHardwareScaler(true)
                    setMirror(localFacing == CameraFacing.FRONT)
                    rtcManager.attachLocalRenderer(this)
                }
            },
            update = { renderer ->
                renderer.setMirror(localFacing == CameraFacing.FRONT)
            },
            onRelease = { renderer ->
                rtcManager.attachLocalRenderer(null)
                renderer.release()
            },
            modifier = Modifier.fillMaxSize()
        )

        // Contrast scrims
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(ObsidianBg.copy(alpha = 0.85f), ObsidianBg.copy(alpha = 0f))
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(ObsidianBg.copy(alpha = 0f), ObsidianBg.copy(alpha = 0.9f))
                    )
                )
        )

        // Overlay when connecting or ended
        if (errorMsg != null || rtcError != null || (rtcState != RtcLinkState.LIVE && !startedOffer)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianBg.copy(alpha = 0.78f))
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 380.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianOutline, RoundedCornerShape(22.dp))
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (errorMsg != null || rtcError != null) {
                        Text(
                            text = errorMsg ?: rtcError.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            color = LiveCrimson,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = { stopAndExit() },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ObsidianElevated,
                                contentColor = OpticalWhite
                            ),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text(stringResource(R.string.action_close), style = MaterialTheme.typography.labelLarge)
                        }
                    } else {
                        CircularProgressIndicator(color = ViewfinderCyan, strokeWidth = 3.dp)
                        Text(
                            text = stringResource(R.string.camera_connecting_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = OpticalWhite
                        )
                        Text(
                            text = stringResource(R.string.camera_connecting_sub),
                            style = MaterialTheme.typography.bodyMedium,
                            color = SlateSecondary
                        )
                    }
                }
            }
        }

        // Top floating HUD
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = { stopAndExit() },
                modifier = Modifier
                    .clip(CircleShape)
                    .background(ObsidianCard.copy(alpha = 0.72f))
                    .testTag("camera_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = OpticalWhite
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PulsingStatusPill(
                        label = if (rtcState == RtcLinkState.LIVE) stringResource(R.string.status_live) else stringResource(R.string.status_connecting),
                        dotColor = LiveCrimson,
                        containerColor = LiveCrimsonDark
                    )
                    NoRecordBadge(text = stringResource(R.string.camera_live_pill))
                }
                LiveVoiceMeter(audioLevel = audioLevel, muted = !localAudioEnabled)
            }

            Spacer(modifier = Modifier.size(48.dp))
        }

        // Bottom controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            ControlPillButton(
                icon = if (localAudioEnabled) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                contentDescription = stringResource(R.string.cd_mic_toggle),
                containerColor = if (localAudioEnabled) ObsidianElevated.copy(alpha = 0.85f) else LiveCrimsonDark,
                iconTint = if (localAudioEnabled) OpticalWhite else LiveCrimson,
                testTag = "camera_mic_button",
                onClick = {
                    localAudioEnabled = !localAudioEnabled
                    rtcManager.setLocalAudioEnabled(localAudioEnabled)
                    scope.launch { repository.cameraUpdateControls(roomId, audioEnabled = localAudioEnabled) }
                }
            )
            ControlPillButton(
                icon = if (localVideoEnabled) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                contentDescription = stringResource(R.string.cd_cam_toggle),
                containerColor = if (localVideoEnabled) ObsidianElevated.copy(alpha = 0.85f) else LiveCrimsonDark,
                iconTint = if (localVideoEnabled) OpticalWhite else LiveCrimson,
                testTag = "camera_video_button",
                onClick = {
                    localVideoEnabled = !localVideoEnabled
                    rtcManager.setLocalVideoEnabled(localVideoEnabled)
                    scope.launch { repository.cameraUpdateControls(roomId, videoEnabled = localVideoEnabled) }
                }
            )
            ControlPillButton(
                icon = Icons.Rounded.Cameraswitch,
                contentDescription = stringResource(R.string.cd_flip_cam),
                containerColor = ObsidianElevated.copy(alpha = 0.85f),
                iconTint = ViewfinderCyan,
                testTag = "camera_flip_button",
                onClick = {
                    val next = localFacing.toggled()
                    localFacing = next
                    rtcManager.switchCamera(next)
                    scope.launch { repository.cameraUpdateControls(roomId, cameraFacing = next) }
                }
            )
            Button(
                onClick = { stopAndExit() },
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LiveCrimson,
                    contentColor = OpticalWhite
                ),
                modifier = Modifier
                    .height(52.dp)
                    .testTag("camera_stop_button")
            ) {
                Icon(Icons.Rounded.CallEnd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.camera_stop_button), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun CameraPermissionCard(
    deniedOnce: Boolean,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(ObsidianCard)
                .border(1.dp, ObsidianOutline, RoundedCornerShape(24.dp))
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(ViewfinderCyanDark),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Videocam, contentDescription = null, tint = ViewfinderCyan, modifier = Modifier.size(30.dp))
            }
            Text(
                text = stringResource(R.string.camera_perm_title),
                style = MaterialTheme.typography.headlineMedium,
                color = OpticalWhite,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.camera_perm_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = SlateSecondary,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = if (deniedOnce) onOpenSettings else onRequest,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ViewfinderCyan, contentColor = ObsidianBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("grant_camera_mic_button")
            ) {
                Text(
                    text = if (deniedOnce) stringResource(R.string.camera_perm_settings) else stringResource(R.string.camera_perm_button),
                    style = MaterialTheme.typography.labelLarge
                )
            }
            TextButton(onClick = onBack, modifier = Modifier.height(48.dp)) {
                Text(stringResource(R.string.action_cancel), color = SlateSecondary)
            }
        }
    }
}

@Composable
internal fun ControlPillButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    containerColor: androidx.compose.ui.graphics.Color,
    iconTint: androidx.compose.ui.graphics.Color,
    testTag: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(containerColor)
            .border(1.dp, ObsidianOutline.copy(alpha = 0.7f), CircleShape)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size(22.dp)
        )
    }
}

private fun hasCameraAndMicPermission(context: Context): Boolean {
    val cam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    return cam && mic
}
