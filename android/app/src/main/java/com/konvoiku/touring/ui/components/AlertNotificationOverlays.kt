package com.konvoiku.touring.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.konvoiku.touring.model.AlertNotificationType
import com.konvoiku.touring.model.InAppAlertNotification
import kotlinx.coroutines.delay

private data class AlertThemeStyle(
    val accentBg: Color,
    val accentFg: Color,
    val containerBg: Color,
    val borderColor: Color,
    val icon: ImageVector,
    val primaryActionLabel: String
)

private fun styleForAlertType(type: AlertNotificationType): AlertThemeStyle {
    return when (type) {
        AlertNotificationType.CHAT -> AlertThemeStyle(
            accentBg = Color(0xFF047857),
            accentFg = Color.White,
            containerBg = Color(0xFF062C1E),
            borderColor = Color(0xFF10B981),
            icon = Icons.Rounded.ChatBubble,
            primaryActionLabel = "Buka Chat"
        )
        AlertNotificationType.BROADCAST -> AlertThemeStyle(
            accentBg = Color(0xFFD97706),
            accentFg = Color.White,
            containerBg = Color(0xFF3A1E05),
            borderColor = Color(0xFFF59E0B),
            icon = Icons.Rounded.Campaign,
            primaryActionLabel = "Buka Peta"
        )
        AlertNotificationType.ADMIN_ANNOUNCEMENT -> AlertThemeStyle(
            accentBg = Color(0xFFB45309),
            accentFg = Color.White,
            containerBg = Color(0xFF0A2A1E),
            borderColor = Color(0xFFFCD34D),
            icon = Icons.Rounded.NotificationsActive,
            primaryActionLabel = "Mengerti"
        )
    }
}

@Composable
fun FloatingTopNotificationBanner(
    notification: InAppAlertNotification?,
    onTapBanner: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(notification?.id) {
        if (notification != null) {
            delay(8_000L)
            onDismiss()
        }
    }

    AnimatedVisibility(
        visible = notification != null,
        enter = slideInVertically(
            initialOffsetY = { -it - 40 },
            animationSpec = tween(durationMillis = 240)
        ) + fadeIn(animationSpec = tween(durationMillis = 200)),
        exit = slideOutVertically(
            targetOffsetY = { -it - 40 },
            animationSpec = tween(durationMillis = 200)
        ) + fadeOut(animationSpec = tween(durationMillis = 160)),
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        val item = notification ?: return@AnimatedVisibility
        val style = styleForAlertType(item.type)

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = style.containerBg,
            contentColor = Color.White,
            shadowElevation = 10.dp,
            border = BorderStroke(1.dp, style.borderColor.copy(alpha = 0.7f)),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .clickable(onClick = onTapBanner)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(style.accentBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = style.icon,
                        contentDescription = item.type.label,
                        tint = style.accentFg,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "${item.type.label} · ${item.timeLabel}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = style.borderColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.title,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (item.senderLabel.isNotBlank()) {
                            "${item.senderLabel}: ${item.body}"
                        } else {
                            item.body
                        },
                        fontSize = 12.sp,
                        color = Color(0xFFE5F2EB),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 16.sp
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Tutup Notifikasi",
                        tint = Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun AlertPopupNotificationDialog(
    notification: InAppAlertNotification?,
    isAlreadyOnLiveMap: Boolean,
    onPrimaryAction: (InAppAlertNotification) -> Unit,
    onDismiss: () -> Unit
) {
    val item = notification ?: return
    val style = styleForAlertType(item.type)

    val primaryLabel = when (item.type) {
        AlertNotificationType.CHAT -> "Buka Chat"
        AlertNotificationType.BROADCAST -> if (isAlreadyOnLiveMap) "Sudah Dibaca" else "Buka Peta"
        AlertNotificationType.ADMIN_ANNOUNCEMENT -> "Mengerti"
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            shadowElevation = 16.dp,
            border = BorderStroke(1.dp, style.borderColor.copy(alpha = 0.55f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(style.accentBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = style.icon,
                            contentDescription = item.type.label,
                            tint = style.accentFg,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.type.label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = style.accentBg
                        )
                        Text(
                            text = item.title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Tutup"
                        )
                    }
                }

                if (item.senderLabel.isNotBlank() || item.timeLabel.isNotBlank()) {
                    val metaText = listOfNotNull(
                        item.senderLabel.takeIf { it.isNotBlank() },
                        item.timeLabel.takeIf { it.isNotBlank() },
                        item.roomId.takeIf { it.isNotBlank() }?.let { "Room $it" }
                    ).joinToString(" · ")
                    Text(
                        text = metaText,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp)
                    ) {
                        Text(
                            text = item.body,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (item.type != AlertNotificationType.ADMIN_ANNOUNCEMENT) {
                        OutlinedButton(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                        ) {
                            Text("Tutup", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Button(
                        onClick = { onPrimaryAction(item) },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = style.accentBg),
                        modifier = Modifier
                            .weight(1.2f)
                            .height(46.dp)
                    ) {
                        Text(
                            text = primaryLabel,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}
