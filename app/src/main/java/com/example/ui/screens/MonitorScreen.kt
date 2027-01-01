package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SpeakerPhone
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.CameraFacing
import com.example.data.LinkCodeUtils
import com.example.data.LiveRoom
import com.example.data.LiveRoomRepository
import com.example.ui.components.LiveVoiceMeter
import com.example.ui.components.NoRecordBadge
import com.example.ui.components.PulsingStatusPill
import com.example.ui.theme.LiveCrimson
import com.example.ui.theme.LiveCrimsonDark
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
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

@Composable
fun MonitorScreen(
    roomId: String,
    repository: LiveRoomRepository,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rtcManager = remember(context) { WebRtcSessionManager(context) }

    val rtcState by rtcManager.linkState.collectAsStateWithLifecycle()
    val audioLevel by rtcManager.audioLevel.collectAsStateWithLifecycle()
    val rtcError by rtcManager.errorMessage.collectAsStateWithLifecycle()

    var room by remember { mutableStateOf<LiveRoom?>(null) }
    var roomError by remember { mutableStateOf<String?>(null) }
    var activeOfferSdp by remember { mutableStateOf<String?>(null) }
    var speakerOn by remember { mutableStateOf(true) }
    var remoteAudioMuted by remember { mutableStateOf(false) }
    var currentFacing by remember { mutableStateOf(CameraFacing.BACK) }
    var showEndDialog by remember { mutableStateOf(false) }

    val shareLink = remember(roomId) { LinkCodeUtils.buildShareLink(roomId) }

    BackHandler { onExit() }

    DisposableEffect(Unit) {
        onDispose {
            rtcManager.release()
        }
    }

    // Observe the generated room link in real time (zero disk persistence)
    LaunchedEffect(roomId) {
        repository.observeRoom(roomId)
            .catch { error ->
                if (error is CancellationException) throw error
                roomError = error.message ?: "Connection lost."
            }
            .collect { updated ->
                room = updated
            }
    }

    // Automatically connect & render live video + clear voice when Camera phone opens the link!
    LaunchedEffect(room?.cameraConnected, room?.offerSdp, room?.offerCandidates) {
        val currentRoom = room ?: return@LaunchedEffect
        currentFacing = currentRoom.parsedFacing

        if (currentRoom.cameraConnected && !currentRoom.offerSdp.isNullOrBlank()) {
            val offer = currentRoom.offerSdp
            if (activeOfferSdp != offer) {
                activeOfferSdp = offer
                rtcManager.startViewerSession(
                    offerSdp = offer,
                    speakerOn = speakerOn,
                    onLocalAnswer = { answerSdp ->
                        scope.launch { repository.monitorPostAnswer(roomId, answerSdp) }
                    },
                    onLocalCandidate = { candidate ->
                        scope.launch { repository.monitorAddAnswerCandidate(roomId, candidate) }
                    }
                )
            }
            if (currentRoom.offerCandidates.isNotEmpty()) {
                rtcManager.addRemoteCandidates(currentRoom.offerCandidates)
            }
        } else if (!currentRoom.cameraConnected && activeOfferSdp != null) {
            // Camera disconnected -> tear down session and return to Waiting card
            activeOfferSdp = null
            rtcManager.stopSession()
            repository.monitorResetToWaiting(roomId)
        }
    }

    val isCameraLive = room?.cameraConnected == true && activeOfferSdp != null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        if (isCameraLive) {
            AndroidView(
                factory = { ctx ->
                    SurfaceViewRenderer(ctx).apply {
                        init(rtcManager.eglBase.eglBaseContext, null)
                        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                        setEnableHardwareScaler(true)
                        rtcManager.attachRemoteRenderer(this)
                    }
                },
                onRelease = { renderer ->
                    rtcManager.attachRemoteRenderer(null)
                    renderer.release()
                },
                modifier = Modifier.fillMaxSize()
            )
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
        } else {
            // Monitor Waiting Card — Share the generated link with Camera phone (no sign-in!)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .clip(CircleShape)
                        .background(ViewfinderCyanDark)
                        .border(1.5.dp, ViewfinderCyan.copy(alpha = 0.6f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WifiTethering,
                        contentDescription = null,
                        tint = ViewfinderCyan,
                        modifier = Modifier.size(38.dp)
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))
                PulsingStatusPill(
                    label = stringResource(R.string.status_waiting),
                    dotColor = ViewfinderCyan,
                    containerColor = ViewfinderCyanDark
                )
                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = stringResource(R.string.monitor_waiting_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = OpticalWhite,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.monitor_waiting_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 360.dp)
                )

                Spacer(modifier = Modifier.height(22.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 420.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ViewfinderCyan.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.monitor_code_label).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateSecondary
                    )
                    Text(
                        text = roomId,
                        style = MaterialTheme.typography.titleLarge,
                        color = ViewfinderCyan,
                        fontWeight = FontWeight.Bold
                    )

                    Surface(
                        color = ObsidianBg,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = shareLink,
                            style = MaterialTheme.typography.labelMedium,
                            color = OpticalWhite,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { copyText(context, shareLink, "LiveCam Link", context.getString(R.string.msg_link_copied)) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("copy_link_button")
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_copy), style = MaterialTheme.typography.labelLarge)
                        }
                        Button(
                            onClick = { shareCameraLink(context, roomId, shareLink) },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ViewfinderCyan,
                                contentColor = ObsidianBg
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("share_link_button")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_share), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                NoRecordBadge(text = stringResource(R.string.badge_live_only))

                if (roomError != null || rtcError != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = roomError ?: rtcError.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LiveCrimson,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // Top HUD bar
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
                onClick = onExit,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(ObsidianCard.copy(alpha = 0.72f))
                    .testTag("monitor_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = OpticalWhite
                )
            }

            if (isCameraLive) {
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
                        NoRecordBadge(text = stringResource(R.string.monitor_live_only_tag))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LiveVoiceMeter(audioLevel = audioLevel, muted = remoteAudioMuted)
                        Text(
                            text = if (remoteAudioMuted) stringResource(R.string.monitor_voice_muted) else stringResource(R.string.monitor_voice_active),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (remoteAudioMuted) LiveCrimson else ViewfinderCyan
                        )
                    }
                }
            } else {
                Text(
                    text = room?.label ?: stringResource(R.string.hub_default_cam_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = OpticalWhite
                )
            }

            IconButton(
                onClick = { shareCameraLink(context, roomId, shareLink) },
                modifier = Modifier
                    .clip(CircleShape)
                    .background(ObsidianCard.copy(alpha = 0.72f))
                    .testTag("monitor_share_top_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = stringResource(R.string.cd_share_link),
                    tint = ViewfinderCyan
                )
            }
        }

        // Bottom dock
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            if (isCameraLive) {
                ControlPillButton(
                    icon = if (speakerOn) Icons.Rounded.SpeakerPhone else Icons.Rounded.PhoneInTalk,
                    contentDescription = stringResource(R.string.cd_speaker_toggle),
                    containerColor = if (speakerOn) ObsidianElevated.copy(alpha = 0.9f) else ObsidianCard.copy(alpha = 0.85f),
                    iconTint = if (speakerOn) ViewfinderCyan else OpticalWhite,
                    testTag = "monitor_speaker_button",
                    onClick = {
                        speakerOn = !speakerOn
                        rtcManager.setSpeakerphone(speakerOn)
                    }
                )
                ControlPillButton(
                    icon = if (remoteAudioMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = stringResource(R.string.cd_mic_toggle),
                    containerColor = if (remoteAudioMuted) LiveCrimsonDark else ObsidianElevated.copy(alpha = 0.9f),
                    iconTint = if (remoteAudioMuted) LiveCrimson else OpticalWhite,
                    testTag = "monitor_mute_button",
                    onClick = {
                        remoteAudioMuted = !remoteAudioMuted
                        rtcManager.setRemoteAudioEnabled(!remoteAudioMuted)
                    }
                )
                ControlPillButton(
                    icon = Icons.Rounded.Cameraswitch,
                    contentDescription = stringResource(R.string.cd_flip_cam),
                    containerColor = ObsidianElevated.copy(alpha = 0.9f),
                    iconTint = ViewfinderCyan,
                    testTag = "monitor_flip_button",
                    onClick = {
                        val next = currentFacing.toggled()
                        currentFacing = next
                        scope.launch { repository.monitorUpdateControls(roomId, cameraFacing = next) }
                    }
                )
            }
            Button(
                onClick = { showEndDialog = true },
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LiveCrimson,
                    contentColor = OpticalWhite
                ),
                modifier = Modifier
                    .height(52.dp)
                    .testTag("monitor_end_link_button")
            ) {
                Icon(Icons.Rounded.CallEnd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.action_end_link), style = MaterialTheme.typography.labelLarge)
            }
        }
    }

    if (showEndDialog) {
        AlertDialog(
            onDismissRequest = { showEndDialog = false },
            containerColor = ObsidianCard,
            title = { Text(stringResource(R.string.monitor_end_confirm_title), color = OpticalWhite) },
            text = { Text(stringResource(R.string.monitor_end_confirm_body), color = SlateSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEndDialog = false
                        rtcManager.stopSession()
                        scope.launch {
                            repository.deleteRoom(roomId)
                            onExit()
                        }
                    },
                    modifier = Modifier.testTag("confirm_end_link_button")
                ) {
                    Text(stringResource(R.string.action_end_link), color = LiveCrimson)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEndDialog = false }) {
                    Text(stringResource(R.string.action_cancel), color = SlateSecondary)
                }
            }
        )
    }
}

private fun copyText(context: Context, text: String, label: String, toastMessage: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
}

private fun shareCameraLink(context: Context, roomId: String, shareLink: String) {
    val message = "Open this LiveCam link on the Camera phone (NO Sign-In needed):\n$shareLink\n\nCode: $roomId"
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, message)
    }
    context.startActivity(Intent.createChooser(intent, "Share Camera Link"))
}
