package com.konvoiku.touring.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.konvoiku.touring.data.FirestoreConvoyRepository
import com.konvoiku.touring.model.PlanTier
import com.konvoiku.touring.model.SubscriptionPlanCatalog
import com.konvoiku.touring.model.UserSubscription
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SubscriptionPlansDialog(
    currentTier: PlanTier,
    subscription: UserSubscription?,
    monthlyRoomsCreated: Int,
    authUserEmail: String,
    triggerReason: String?,
    onDismiss: () -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    var copiedMessage by remember { mutableStateOf<String?>(null) }

    val currentEntitlements = remember(currentTier) {
        SubscriptionPlanCatalog.entitlements(currentTier)
    }
    val expiryLabel = remember(subscription?.expiresAtMs, currentTier) {
        val exp = subscription?.expiresAtMs ?: 0L
        if (currentTier != PlanTier.FREE && exp > 0L) {
            SimpleDateFormat("dd MMM yyyy", Locale("id", "ID")).format(Date(exp))
        } else null
    }
    val monthlyQuotaLabel = currentEntitlements.maxRoomsPerMonth?.let {
        "$monthlyRoomsCreated / $it room bulan ini"
    } ?: "$monthlyRoomsCreated / Tanpa batas bulan ini"

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = "Paket Layanan Safar Tracking",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${currentEntitlements.name} · $monthlyQuotaLabel",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Tutup")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!triggerReason.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFFFFFBEB),
                            border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Warning,
                                    contentDescription = null,
                                    tint = Color(0xFFD97706),
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = triggerReason,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color(0xFF92400E)
                                )
                            }
                        }
                    }

                    if (expiryLabel != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFECFDF5),
                            border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Verified,
                                    contentDescription = null,
                                    tint = Color(0xFF047857),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "${currentEntitlements.name} aktif hingga $expiryLabel",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF065F46)
                                )
                            }
                        }
                    }

                    PlanTier.entries.forEach { tier ->
                        val spec = SubscriptionPlanCatalog.entitlements(tier)
                        val isCurrent = tier == currentTier
                        val isRecommended = tier == PlanTier.MONTHLY

                        val borderColor = when {
                            isCurrent -> MaterialTheme.colorScheme.primary
                            isRecommended -> Color(0xFFD97706)
                            else -> MaterialTheme.colorScheme.outline
                        }
                        val cardBg = when {
                            isCurrent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                            else -> MaterialTheme.colorScheme.background
                        }

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = cardBg),
                            border = BorderStroke(if (isCurrent || isRecommended) 1.5.dp else 1.dp, borderColor)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = spec.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            if (isCurrent) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = MaterialTheme.colorScheme.primary
                                                ) {
                                                    Text(
                                                        text = "AKTIF",
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color.White,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            } else if (isRecommended) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = Color(0xFFFEF3C7)
                                                ) {
                                                    Text(
                                                        text = "POPULER",
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color(0xFFB45309),
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = spec.tagline,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = spec.priceLabel,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 16.sp,
                                            color = if (tier == PlanTier.ANNUAL) Color(0xFFB45309) else MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = spec.billingCycleLabel,
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

                                val memberLimitText = if (tier == PlanTier.FREE) {
                                    "Maks. ${spec.maxMembersPerRoom} peserta / room (1 Ketua + 4 Anggota)"
                                } else {
                                    "Maks. ${spec.maxMembersPerRoom} peserta / room"
                                }
                                val monthlyLimitText = spec.maxRoomsPerMonth?.let {
                                    "Maks. $it room dibuat per bulan (email ketua tetap terdaftar Admin)"
                                } ?: "Buat room tanpa batas per bulan (email ketua terdaftar Admin)"
                                val concurrentText = spec.maxConcurrentActiveRooms?.let {
                                    "Maks. $it room ACTIVE bersamaan"
                                } ?: "Room ACTIVE bersamaan tanpa batas"
                                val durationText = spec.roomDurationLimitHours?.let {
                                    "Durasi aktif room maks. $it jam (pengingat tiap 15 mnt sejak jam ke-11)"
                                } ?: "Durasi aktif room tanpa batas waktu (non-stop)"
                                val stopsText = if (spec.maxDestinationStops <= 1) {
                                    "1 titik tujuan safar"
                                } else {
                                    "Rute multi-tujuan hingga ${spec.maxDestinationStops} titik"
                                }
                                val radioText = if (spec.canUseRadioTransmitter) {
                                    "Live Radio Audio penuh (Transmitter & Receiver)"
                                } else {
                                    "Live Radio hanya dengar (Receiver saja)"
                                }
                                val exportText = if (spec.canExportTrips) {
                                    "Riwayat perjalanan Cloud & ekspor GPX / JSON / Kartu PNG"
                                } else {
                                    "Riwayat lokal maks. ${spec.maxSavedTripsLocal ?: 3} safar (tanpa ekspor GPX/PNG)"
                                }

                                PlanFeatureRow(unlocked = true, text = memberLimitText)
                                PlanFeatureRow(unlocked = true, text = monthlyLimitText)
                                PlanFeatureRow(unlocked = true, text = concurrentText)
                                PlanFeatureRow(unlocked = spec.roomDurationLimitHours == null, text = durationText)
                                PlanFeatureRow(unlocked = spec.maxDestinationStops > 1, text = stopsText)
                                PlanFeatureRow(unlocked = spec.canUseRadioTransmitter, text = radioText)
                                PlanFeatureRow(
                                    unlocked = spec.canUseVoiceNotes && spec.canUsePriorityBroadcast,
                                    text = if (spec.canUseVoiceNotes) {
                                        "Pesan Suara (Voice Note) & Broadcast Prioritas aktif"
                                    } else {
                                        "Chat teks saja (Voice Note & Broadcast terkunci)"
                                    }
                                )
                                PlanFeatureRow(
                                    unlocked = spec.canUseCoLeaderFailover && spec.canUseFamilyMonitor,
                                    text = if (spec.canUseCoLeaderFailover) {
                                        "Co-Leader Failover & Link Pantauan Keluarga aktif"
                                    } else {
                                        "Co-Leader Failover & Pantauan Keluarga terkunci"
                                    }
                                )
                                PlanFeatureRow(
                                    unlocked = true,
                                    text = "Tanya Mutawwif AI: ${spec.aiDailyQuota} pertanyaan / hari"
                                )
                                PlanFeatureRow(unlocked = spec.canExportTrips, text = exportText)

                                if (!isCurrent && tier != PlanTier.FREE) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Button(
                                        onClick = {
                                            val userEmailInfo = authUserEmail.ifBlank { "(isi email akun)" }
                                            val requestText = "Assalamu'alaikum Admin (${FirestoreConvoyRepository.ADMIN_EMAIL}), saya ingin upgrade akun Safar Tracking ($userEmailInfo) ke paket ${spec.name} (${spec.priceLabel} ${spec.billingCycleLabel})."
                                            clipboardManager.setText(AnnotatedString(requestText))
                                            copiedMessage = "Pesan aktivasi ${spec.name} disalin ke clipboard."
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (tier == PlanTier.ANNUAL) Color(0xFFB45309) else MaterialTheme.colorScheme.primary,
                                            contentColor = Color.White
                                        )
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Salin Pesan Aktivasi ${spec.name}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // SOS always free guarantee
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFFECFDF5),
                        border = BorderStroke(1.dp, Color(0xFF6EE7B7)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = Color(0xFF047857),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Keselamatan jamaah prioritas utama: Tombol Darurat SOS tetap 100% GRATIS & aktif penuh di semua paket.",
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF065F46)
                            )
                        }
                    }

                    if (!copiedMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "$copiedMessage Kirim ke Admin ${FirestoreConvoyRepository.ADMIN_EMAIL} untuk aktivasi instan.",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Tutup")
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanFeatureRow(
    unlocked: Boolean,
    text: String
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Icon(
            imageVector = if (unlocked) Icons.Rounded.CheckCircle else Icons.Rounded.Lock,
            contentDescription = null,
            tint = if (unlocked) Color(0xFF047857) else Color(0xFF94A3B8),
            modifier = Modifier
                .padding(top = 1.dp)
                .size(14.dp)
        )
        Text(
            text = text,
            fontSize = 11.5.sp,
            lineHeight = 16.sp,
            color = if (unlocked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
