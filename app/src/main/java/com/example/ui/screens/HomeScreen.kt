package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Monitor
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.LiveRoom
import com.example.data.RoomStatus
import com.example.ui.components.NoRecordBadge
import com.example.ui.components.PulsingStatusPill
import com.example.ui.theme.LiveCrimson
import com.example.ui.theme.LiveCrimsonDark
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.SlateSecondary
import com.example.ui.theme.ViewfinderCyan
import com.example.ui.theme.ViewfinderCyanDark

@Composable
fun HomeScreen(
    rooms: List<LiveRoom>,
    isCreatingRoom: Boolean,
    errorMessage: String?,
    onBack: () -> Unit,
    onCreateLink: (String) -> Unit,
    onOpenMonitor: (String) -> Unit,
    onDeleteRoom: (String) -> Unit,
    onSignOut: () -> Unit
) {
    val defaultCamLabel = stringResource(R.string.hub_default_cam_label)
    var camLabelInput by remember { mutableStateOf(defaultCamLabel) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("hub_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                                tint = OpticalWhite
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.welcome_monitor_title),
                                style = MaterialTheme.typography.titleLarge,
                                color = OpticalWhite
                            )
                            Text(
                                text = stringResource(R.string.badge_live_only),
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalEmerald
                            )
                        }
                    }

                    IconButton(
                        onClick = onSignOut,
                        modifier = Modifier.testTag("sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Logout,
                            contentDescription = stringResource(R.string.action_sign_out),
                            tint = SlateSecondary
                        )
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.hub_headline),
                        style = MaterialTheme.typography.displaySmall,
                        color = OpticalWhite
                    )
                    Text(
                        text = stringResource(R.string.hub_subheadline),
                        style = MaterialTheme.typography.bodyLarge,
                        color = SlateSecondary
                    )
                }
            }

            // Generate Live Camera Link card (Monitor phone ONLY)
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ViewfinderCyan.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(ViewfinderCyanDark),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.AddLink, contentDescription = null, tint = ViewfinderCyan)
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.hub_generate_button),
                                style = MaterialTheme.typography.titleMedium,
                                color = OpticalWhite
                            )
                            Text(
                                text = "Camera phone needs NO sign-in",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SignalEmerald
                            )
                        }
                    }

                    OutlinedTextField(
                        value = camLabelInput,
                        onValueChange = { if (it.length <= 40) camLabelInput = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.hub_label_hint)) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ViewfinderCyan,
                            unfocusedBorderColor = ObsidianOutline,
                            focusedLabelColor = ViewfinderCyan,
                            cursorColor = ViewfinderCyan
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("camera_label_input")
                    )

                    Button(
                        onClick = { onCreateLink(camLabelInput) },
                        enabled = !isCreatingRoom,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ViewfinderCyan,
                            contentColor = ObsidianBg
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("generate_link_button")
                    ) {
                        if (isCreatingRoom) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = ObsidianBg,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Rounded.AddLink, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.hub_generate_button),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }

            if (errorMessage != null) {
                item {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = LiveCrimson
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.hub_your_links_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = OpticalWhite
                    )
                    NoRecordBadge(text = "EPHEMERAL")
                }
            }

            if (rooms.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(ObsidianCard)
                            .border(1.dp, ObsidianOutline, RoundedCornerShape(18.dp))
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.hub_no_links),
                            style = MaterialTheme.typography.bodyMedium,
                            color = SlateMuted
                        )
                    }
                }
            } else {
                items(rooms, key = { it.id }) { room ->
                    MonitorLinkCard(
                        room = room,
                        onOpen = { onOpenMonitor(room.id) },
                        onDelete = { onDeleteRoom(room.id) }
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianCard.copy(alpha = 0.6f))
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(18.dp))
                    Text(
                        text = stringResource(R.string.welcome_privacy_footer),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateSecondary
                    )
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun MonitorLinkCard(
    room: LiveRoom,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    val isLive = room.cameraConnected || room.parsedStatus == RoomStatus.LIVE
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(ObsidianCard)
            .border(
                1.dp,
                if (isLive) LiveCrimson.copy(alpha = 0.55f) else ObsidianOutline,
                RoundedCornerShape(18.dp)
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = room.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = OpticalWhite
                )
                Text(
                    text = room.id,
                    style = MaterialTheme.typography.labelMedium,
                    color = ViewfinderCyan,
                    fontWeight = FontWeight.Bold
                )
            }
            PulsingStatusPill(
                label = if (isLive) stringResource(R.string.status_live) else stringResource(R.string.status_waiting),
                dotColor = if (isLive) LiveCrimson else ViewfinderCyan,
                containerColor = if (isLive) LiveCrimsonDark else ViewfinderCyanDark,
                pulse = isLive
            )
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("delete_room_${room.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.cd_delete_link),
                    tint = SlateSecondary
                )
            }
        }

        Button(
            onClick = onOpen,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isLive) LiveCrimson else ViewfinderCyanDark,
                contentColor = if (isLive) OpticalWhite else ViewfinderCyan
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("open_monitor_${room.id}")
        ) {
            Icon(Icons.Rounded.Monitor, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.hub_open_viewer), style = MaterialTheme.typography.labelLarge)
        }
    }
}
