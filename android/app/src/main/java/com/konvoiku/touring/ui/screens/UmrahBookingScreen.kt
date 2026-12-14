package com.konvoiku.touring.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AirplaneTicket
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Hotel
import androidx.compose.material.icons.rounded.Mosque
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konvoiku.touring.model.StoreStarterCatalog
import com.konvoiku.touring.model.UmrahBooking
import com.konvoiku.touring.model.UmrahBookingStatus
import com.konvoiku.touring.model.UmrahDocItemStatus
import com.konvoiku.touring.model.UmrahInstallmentPlanType
import com.konvoiku.touring.model.UmrahPackage
import com.konvoiku.touring.model.UmrahPackageType
import com.konvoiku.touring.model.UmrahPaymentStatus
import com.konvoiku.touring.model.UmrahRoomType
import com.konvoiku.touring.model.UmrahStarterCatalog
import com.konvoiku.touring.model.UmrahTicketStatus
import com.konvoiku.touring.model.UmrahVisaStatus
import com.konvoiku.touring.ui.components.TouringDashboardCanvasBackdrop

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UmrahBookingScreen(
    initialTab: String = "overview",
    packages: List<UmrahPackage>,
    packagesLoaded: Boolean,
    myBookings: List<UmrahBooking>,
    defaultPilgrimName: String,
    defaultPilgrimPhone: String,
    defaultPassportNumber: String,
    isBusy: Boolean,
    feedbackMessage: String?,
    errorMessage: String?,
    onClearMessages: () -> Unit,
    onCreateBooking: (
        pilgrimName: String,
        pilgrimPhone: String,
        selectedPackage: UmrahPackage,
        roomType: UmrahRoomType,
        paxCount: Int,
        installmentPlanType: UmrahInstallmentPlanType,
        installmentTargetCount: Int,
        paymentMethod: String,
        reportedPaymentAmountIdr: Long,
        paymentProofNote: String,
        passportNumber: String,
        passportExpiryLabel: String,
        vaccineTypeNote: String,
        pilgrimNote: String,
        onSuccess: (UmrahBooking) -> Unit
    ) -> Unit,
    onSubmitPaymentConfirmation: (
        bookingId: String,
        paymentMethod: String,
        reportedAmountIdr: Long,
        paymentProofNote: String,
        pilgrimNote: String?
    ) -> Unit,
    onUpdateDocuments: (
        bookingId: String,
        pilgrimPhone: String,
        passportStatus: UmrahDocItemStatus,
        passportNumber: String,
        passportExpiryLabel: String,
        vaccineStatus: UmrahDocItemStatus,
        vaccineTypeNote: String,
        ktpKkStatus: UmrahDocItemStatus,
        photoStatus: UmrahDocItemStatus,
        manasikEquipmentReady: Boolean,
        pilgrimNote: String
    ) -> Unit,
    onCancelBooking: (bookingId: String, reason: String) -> Unit,
    onJoinLinkedRoom: (roomId: String) -> Unit,
    onBack: () -> Unit
) {
    val activePackages = remember(packages, packagesLoaded) {
        val src = if (packages.isNotEmpty()) packages else UmrahStarterCatalog.starterPackages()
        src.filter { it.active }
    }

    var selectedBookingId by remember { mutableStateOf<String?>(null) }
    val selectedBooking = remember(myBookings, selectedBookingId) {
        myBookings.firstOrNull { it.id == selectedBookingId }
            ?: myBookings.firstOrNull { it.bookingStatus != UmrahBookingStatus.CANCELED }
            ?: myBookings.firstOrNull()
    }

    var activeTab by remember {
        mutableStateOf(
            when (initialTab) {
                "payment" -> 1
                "documents" -> 2
                "schedule" -> 3
                else -> 0 // 0=Paket, 1=Bayar, 2=Syarat, 3=Tiket
            }
        )
    }
    var showNewBookingForm by remember { mutableStateOf(myBookings.isEmpty()) }
    var packageFilter by remember { mutableStateOf<UmrahPackageType?>(null) }
    var chosenPackage by remember { mutableStateOf<UmrahPackage?>(null) }

    LaunchedEffect(myBookings.size) {
        if (myBookings.isEmpty()) {
            showNewBookingForm = true
        }
    }

    // New booking wizard state
    var formName by remember(defaultPilgrimName) { mutableStateOf(defaultPilgrimName) }
    var formPhone by remember(defaultPilgrimPhone) { mutableStateOf(defaultPilgrimPhone) }
    var formRoomType by remember { mutableStateOf(UmrahRoomType.QUAD) }
    var formPaxCount by remember { mutableStateOf(1) }
    var formPlanType by remember { mutableStateOf(UmrahInstallmentPlanType.DP_CICILAN) }
    var formInstallmentMonths by remember { mutableStateOf(4) }
    var formPaymentMethod by remember { mutableStateOf("Transfer Bank BSI") }
    var formReportedAmount by remember { mutableStateOf("") }
    var formProofNote by remember { mutableStateOf("") }
    var formPassportNumber by remember(defaultPassportNumber) { mutableStateOf(defaultPassportNumber) }
    var formPassportExpiry by remember { mutableStateOf("") }
    var formVaccineNote by remember { mutableStateOf("") }
    var formPilgrimNote by remember { mutableStateOf("") }

    // Payment confirmation form state (for selected booking)
    var payMethodInput by remember(selectedBooking?.id) {
        mutableStateOf(selectedBooking?.paymentMethod?.ifBlank { "Transfer Bank BSI" } ?: "Transfer Bank BSI")
    }
    var payAmountInput by remember(
        selectedBooking?.id,
        selectedBooking?.paidAmountIdr,
        selectedBooking?.remainingAmountIdr,
        selectedBooking?.reportedPaymentAmountIdr,
        selectedBooking?.paymentStatus
    ) {
        mutableStateOf(
            selectedBooking?.let { b ->
                val r = UmrahStarterCatalog.computeReadiness(b)
                if (b.paidAmountIdr == 0L && !r.hasPendingPaymentProof && b.dpAmountIdr > 0L) {
                    b.dpAmountIdr.toString()
                } else if (r.hasPendingPaymentProof) {
                    r.estimatedRemainingAfterPendingIdr.toString()
                } else {
                    b.remainingAmountIdr.coerceAtLeast(0L).toString()
                }
            }.orEmpty()
        )
    }
    var payProofInput by remember(selectedBooking?.id) { mutableStateOf("") }
    var payNoteInput by remember(selectedBooking?.id) { mutableStateOf(selectedBooking?.pilgrimNote.orEmpty()) }

    // Documents readiness form state (for selected booking)
    var docPhone by remember(selectedBooking?.id) { mutableStateOf(selectedBooking?.pilgrimPhone.orEmpty()) }
    var docPassportStatus by remember(selectedBooking?.id) {
        mutableStateOf(selectedBooking?.passportStatus ?: UmrahDocItemStatus.MISSING)
    }
    var docPassportNumber by remember(selectedBooking?.id) { mutableStateOf(selectedBooking?.passportNumber.orEmpty()) }
    var docPassportExpiry by remember(selectedBooking?.id) { mutableStateOf(selectedBooking?.passportExpiryLabel.orEmpty()) }
    var docVaccineStatus by remember(selectedBooking?.id) {
        mutableStateOf(selectedBooking?.vaccineStatus ?: UmrahDocItemStatus.MISSING)
    }
    var docVaccineNote by remember(selectedBooking?.id) { mutableStateOf(selectedBooking?.vaccineTypeNote.orEmpty()) }
    var docKtpKkStatus by remember(selectedBooking?.id) {
        mutableStateOf(selectedBooking?.ktpKkStatus ?: UmrahDocItemStatus.MISSING)
    }
    var docPhotoStatus by remember(selectedBooking?.id) {
        mutableStateOf(selectedBooking?.photoStatus ?: UmrahDocItemStatus.MISSING)
    }
    var docManasikReady by remember(selectedBooking?.id) {
        mutableStateOf(selectedBooking?.manasikEquipmentReady ?: false)
    }
    var docPilgrimNote by remember(selectedBooking?.id) { mutableStateOf(selectedBooking?.pilgrimNote.orEmpty()) }

    var showCancelConfirmDialog by remember { mutableStateOf(false) }

    val effectiveTargetPackage = chosenPackage ?: activePackages.firstOrNull()

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Kembali"
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = "Paket & Kesiapan Umroh",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Pemesanan · Cicilan · Syarat & Tiket",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    if (myBookings.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                showNewBookingForm = !showNewBookingForm
                                activeTab = 0
                            }
                        ) {
                            Icon(
                                imageVector = if (showNewBookingForm) Icons.Rounded.Close else Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (showNewBookingForm) "Tutup Form" else "Pesan Baru",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TouringDashboardCanvasBackdrop()

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (!feedbackMessage.isNullOrBlank()) {
                    Surface(
                        color = Color(0xFFECFDF5),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color(0xFF047857), modifier = Modifier.size(18.dp))
                                Text(feedbackMessage, fontSize = 12.sp, color = Color(0xFF065F46))
                            }
                            IconButton(onClick = onClearMessages, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Tutup", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                if (!errorMessage.isNullOrBlank()) {
                    Surface(
                        color = Color(0xFFFEF2F2),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Color(0xFFFECACA)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Warning, contentDescription = null, tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                                Text(errorMessage, fontSize = 12.sp, color = Color(0xFF991B1B))
                            }
                            IconButton(onClick = onClearMessages, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Tutup", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                // Selector when user has multiple bookings
                if (myBookings.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        myBookings.forEach { b ->
                            val isSelected = selectedBooking?.id == b.id
                            Surface(
                                onClick = { selectedBookingId = b.id },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) Color(0xFF047857) else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, if (isSelected) Color.Transparent else MaterialTheme.colorScheme.outline)
                            ) {
                                Text(
                                    text = "${b.bookingCode} · ${b.packageType.label}",
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }

                // Active booking hero summary + 4 navigation tabs
                if (selectedBooking != null) {
                    val readiness = remember(selectedBooking) {
                        UmrahStarterCatalog.computeReadiness(selectedBooking)
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF064E3B)),
                        border = BorderStroke(1.dp, Color(0xFF10B981))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = selectedBooking.bookingCode,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFFFCD34D)
                                    )
                                    Text(
                                        text = selectedBooking.packageTitle,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${selectedBooking.packageType.label} · ${selectedBooking.roomType.label} · ${selectedBooking.paxCount} Jamaah",
                                        fontSize = 11.sp,
                                        color = Color(0xFFD1FAE5)
                                    )
                                }
                                Surface(
                                    color = if (selectedBooking.bookingStatus == UmrahBookingStatus.CANCELED) {
                                        Color(0xFF7F1D1D)
                                    } else {
                                        Color(0xFF047857)
                                    },
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = selectedBooking.bookingStatus.label,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (readiness.hasPendingPaymentProof) {
                                            "Pembayaran (${selectedBooking.paymentStatus.label} · Est. ${readiness.projectedPaymentPercent}%)"
                                        } else {
                                            "Pembayaran (${readiness.paymentPercent}%)"
                                        },
                                        fontSize = 11.sp,
                                        color = Color(0xFFD1FAE5)
                                    )
                                    Text(
                                        text = when {
                                            readiness.remainingBalanceIdr == 0L -> "Lunas 100%"
                                            readiness.hasPendingPaymentProof && readiness.estimatedRemainingAfterPendingIdr == 0L ->
                                                "Est. Lunas (Menunggu Cek)"
                                            readiness.hasPendingPaymentProof ->
                                                "Est. Sisa ${StoreStarterCatalog.formatIdr(readiness.estimatedRemainingAfterPendingIdr)}"
                                            else -> "Sisa ${StoreStarterCatalog.formatIdr(readiness.remainingBalanceIdr)}"
                                        },
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (readiness.hasPendingPaymentProof) Color(0xFF7DD3FC) else Color(0xFFFCD34D)
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = {
                                        val pct = if (readiness.hasPendingPaymentProof) {
                                            readiness.projectedPaymentPercent
                                        } else {
                                            readiness.paymentPercent
                                        }
                                        (pct / 100f).coerceIn(0f, 1f)
                                    },
                                    color = if (readiness.hasPendingPaymentProof) Color(0xFF38BDF8) else Color(0xFFFCD34D),
                                    trackColor = Color(0xFF065F46),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MiniStatusPill(
                                    modifier = Modifier.weight(1f),
                                    label = "Dokumen",
                                    value = "${readiness.docsReadyCount}/6 Siap"
                                )
                                MiniStatusPill(
                                    modifier = Modifier.weight(1f),
                                    label = "Visa",
                                    value = selectedBooking.visaStatus.label
                                )
                                MiniStatusPill(
                                    modifier = Modifier.weight(1f),
                                    label = "Tiket",
                                    value = selectedBooking.ticketStatus.label
                                )
                            }
                        }
                    }

                    // 4-tab bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            0 to "Paket",
                            1 to "Bayar",
                            2 to "Syarat",
                            3 to "Tiket"
                        ).forEach { (idx, label) ->
                            val selected = activeTab == idx
                            Surface(
                                onClick = {
                                    activeTab = idx
                                    if (idx != 0) showNewBookingForm = false
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) Color(0xFF047857) else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) Color.Transparent else MaterialTheme.colorScheme.outline
                                )
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                                )
                            }
                        }
                    }
                }

                // TAB 0: Paket Umroh & Form Pemesanan Baru
                if (activeTab == 0 || selectedBooking == null) {
                    if (selectedBooking != null && !showNewBookingForm) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Detail Paket Terdaftar",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                InfoRow("Nama Jamaah", selectedBooking.pilgrimName)
                                InfoRow("WhatsApp / HP", selectedBooking.pilgrimPhone.ifBlank { "-" })
                                InfoRow("Paket & Kode", "${selectedBooking.packageTitle} (${selectedBooking.packageCode})")
                                InfoRow("Jenis Paket", selectedBooking.packageType.label)
                                InfoRow("Kamar & Jamaah", "${selectedBooking.roomType.label} · ${selectedBooking.paxCount} org")
                                InfoRow("Skema Bayar", "${selectedBooking.installmentPlanType.label} (${selectedBooking.installmentTargetCount}x)")
                                InfoRow("Total Tagihan", StoreStarterCatalog.formatIdr(selectedBooking.totalPriceIdr))
                                if (!selectedBooking.adminNotes.isBlank()) {
                                    Surface(
                                        color = Color(0xFFFEF3C7),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "Catatan Travel/Admin: ${selectedBooking.adminNotes}",
                                            fontSize = 11.sp,
                                            color = Color(0xFF92400E),
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = { showNewBookingForm = true },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Pesan Paket Umroh Lainnya", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }

                    if (showNewBookingForm || selectedBooking == null) {
                        Text(
                            text = "Pilih Paket Umroh Tersedia",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                onClick = { packageFilter = null },
                                shape = RoundedCornerShape(8.dp),
                                color = if (packageFilter == null) Color(0xFF047857) else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Text(
                                    text = "Semua",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (packageFilter == null) Color.White else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                            UmrahPackageType.entries.forEach { t ->
                                val active = packageFilter == t
                                Surface(
                                    onClick = { packageFilter = t },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (active) Color(0xFF047857) else MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                ) {
                                    Text(
                                        text = t.label,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        if (!packagesLoaded && packages.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            }
                        }

                        val shownPackages = activePackages.filter { packageFilter == null || it.packageType == packageFilter }
                        shownPackages.forEach { pkg ->
                            val isSelected = effectiveTargetPackage?.id == pkg.id
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        chosenPackage = pkg
                                        if (formInstallmentMonths > pkg.installmentMonthsMax.coerceAtLeast(2)) {
                                            formInstallmentMonths = pkg.installmentMonthsMax.coerceAtLeast(2)
                                        }
                                    },
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSelected) Color(0xFFECFDF5) else MaterialTheme.colorScheme.surface
                                ),
                                border = BorderStroke(
                                    if (isSelected) 2.dp else 1.dp,
                                    if (isSelected) Color(0xFF047857) else MaterialTheme.colorScheme.outline
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            color = Color(0xFF064E3B),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = pkg.packageType.label,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFFFCD34D),
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                            )
                                        }
                                        Text(
                                            text = "Sisa ${pkg.quotaRemaining} seat",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFF047857)
                                        )
                                    }
                                    Text(
                                        text = pkg.title,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                    Text(
                                        text = "${pkg.durationDays} Hari · ${pkg.airlineName} · Berangkat ${pkg.departureDateLabel}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Makkah: ${pkg.hotelMakkah} · Madinah: ${pkg.hotelMadinah}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(
                                                text = "Mulai ${StoreStarterCatalog.formatIdr(pkg.priceQuadIdr)}/pax",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = Color(0xFF047857)
                                            )
                                            Text(
                                                text = "Min. DP ${StoreStarterCatalog.formatIdr(pkg.minDpIdr)} · Cicilan s/d ${pkg.installmentMonthsMax}x",
                                                fontSize = 10.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (isSelected) {
                                            Surface(
                                                color = Color(0xFF047857),
                                                shape = RoundedCornerShape(8.dp)
                                            ) {
                                                Text(
                                                    text = "Dipilih",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (effectiveTargetPackage != null) {
                            val unitPrice = UmrahStarterCatalog.resolvePackageUnitPrice(effectiveTargetPackage, formRoomType)
                            val estTotal = unitPrice * formPaxCount.coerceIn(1, 12)
                            val minDpTotal = effectiveTargetPackage.minDpIdr * formPaxCount.coerceIn(1, 12)
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, Color(0xFF047857))
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Formulir Pemesanan: ${effectiveTargetPackage.code}",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp
                                    )
                                    OutlinedTextField(
                                        value = formName,
                                        onValueChange = { formName = it.take(80) },
                                        label = { Text("Nama Lengkap Jamaah (sesuai KTP/Paspor)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    OutlinedTextField(
                                        value = formPhone,
                                        onValueChange = { formPhone = it.take(30) },
                                        label = { Text("Nomor WhatsApp / HP Aktif") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    )

                                    Text("Pilih Tipe Kamar:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        UmrahRoomType.entries.forEach { rt ->
                                            val sel = formRoomType == rt
                                            val rtPrice = UmrahStarterCatalog.resolvePackageUnitPrice(effectiveTargetPackage, rt)
                                            Surface(
                                                onClick = { formRoomType = rt },
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (sel) Color(0xFF047857) else MaterialTheme.colorScheme.background,
                                                border = BorderStroke(1.dp, if (sel) Color.Transparent else MaterialTheme.colorScheme.outline)
                                            ) {
                                                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                                                    Text(
                                                        text = rt.name,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (sel) Color.White else MaterialTheme.colorScheme.onSurface
                                                    )
                                                    Text(
                                                        text = StoreStarterCatalog.formatIdr(rtPrice),
                                                        fontSize = 10.sp,
                                                        color = if (sel) Color(0xFFD1FAE5) else MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Jumlah Jamaah (Pax):", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedButton(
                                                onClick = { if (formPaxCount > 1) formPaxCount-- },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                            ) { Text("-") }
                                            Text("$formPaxCount org", fontWeight = FontWeight.Bold)
                                            OutlinedButton(
                                                onClick = { if (formPaxCount < 12) formPaxCount++ },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                            ) { Text("+") }
                                        }
                                    }

                                    Text("Skema Pembayaran:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        UmrahInstallmentPlanType.entries.forEach { pt ->
                                            val sel = formPlanType == pt
                                            Surface(
                                                onClick = { formPlanType = pt },
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (sel) Color(0xFF047857) else MaterialTheme.colorScheme.background,
                                                border = BorderStroke(1.dp, if (sel) Color.Transparent else MaterialTheme.colorScheme.outline),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text(
                                                    text = pt.label,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (sel) Color.White else MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
                                                )
                                            }
                                        }
                                    }

                                    if (formPlanType == UmrahInstallmentPlanType.DP_CICILAN) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("Tenor Cicilan (Termin):", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                OutlinedButton(
                                                    onClick = { if (formInstallmentMonths > 2) formInstallmentMonths-- },
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                                ) { Text("-") }
                                                Text("${formInstallmentMonths}x", fontWeight = FontWeight.Bold)
                                                OutlinedButton(
                                                    onClick = {
                                                        val maxM = effectiveTargetPackage.installmentMonthsMax.coerceAtLeast(2)
                                                        if (formInstallmentMonths < maxM) formInstallmentMonths++
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                                ) { Text("+") }
                                            }
                                        }
                                    }

                                    Surface(
                                        color = Color(0xFFECFDF5),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = "Estimasi Total: ${StoreStarterCatalog.formatIdr(estTotal)}",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp,
                                                color = Color(0xFF065F46)
                                            )
                                            Text(
                                                text = if (formPlanType == UmrahInstallmentPlanType.DP_CICILAN) {
                                                    "Minimum DP: ${StoreStarterCatalog.formatIdr(minDpTotal)} · Sisa dicicil ${formInstallmentMonths}x"
                                                } else {
                                                    "Pelunasan 100% langsung di awal"
                                                },
                                                fontSize = 11.sp,
                                                color = Color(0xFF047857)
                                            )
                                        }
                                    }

                                    OutlinedTextField(
                                        value = formPaymentMethod,
                                        onValueChange = { formPaymentMethod = it.take(60) },
                                        label = { Text("Metode Bayar (BSI / Mandiri / Virtual Account)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    OutlinedTextField(
                                        value = formReportedAmount,
                                        onValueChange = { formReportedAmount = it.filter { ch -> ch.isDigit() } },
                                        label = { Text("Nominal DP / Transfer Awal (opsional, Rp)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    OutlinedTextField(
                                        value = formProofNote,
                                        onValueChange = { formProofNote = it.take(160) },
                                        label = { Text("Ref Transfer / Atas Nama Pengirim (opsional)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    OutlinedTextField(
                                        value = formPassportNumber,
                                        onValueChange = { formPassportNumber = it.take(30) },
                                        label = { Text("Nomor Paspor (jika sudah ada)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    OutlinedTextField(
                                        value = formPassportExpiry,
                                        onValueChange = { formPassportExpiry = it.take(30) },
                                        label = { Text("Masa Berlaku Paspor (contoh: Agu 2029)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    OutlinedTextField(
                                        value = formVaccineNote,
                                        onValueChange = { formVaccineNote = it.take(100) },
                                        label = { Text("Status Vaksin Meningitis & Polio (opsional)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    OutlinedTextField(
                                        value = formPilgrimNote,
                                        onValueChange = { formPilgrimNote = it.take(200) },
                                        label = { Text("Catatan Khusus (Lansia/Kursi Roda/Sekamar)") },
                                        minLines = 2,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    )

                                    Button(
                                        onClick = {
                                            onCreateBooking(
                                                formName,
                                                formPhone,
                                                effectiveTargetPackage,
                                                formRoomType,
                                                formPaxCount,
                                                formPlanType,
                                                if (formPlanType == UmrahInstallmentPlanType.FULL) 1 else formInstallmentMonths,
                                                formPaymentMethod,
                                                formReportedAmount.toLongOrNull() ?: 0L,
                                                formProofNote,
                                                formPassportNumber,
                                                formPassportExpiry,
                                                formVaccineNote,
                                                formPilgrimNote
                                            ) { created ->
                                                selectedBookingId = created.id
                                                showNewBookingForm = false
                                                activeTab = 1
                                            }
                                        },
                                        enabled = !isBusy,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFF047857),
                                            contentColor = Color.White
                                        )
                                    ) {
                                        if (isBusy) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Mendaftarkan...")
                                        } else {
                                            Icon(Icons.Rounded.Mosque, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Konfirmasi Pemesanan Paket", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // TAB 1: Pembayaran & Sisa Cicilan
                if (activeTab == 1 && selectedBooking != null) {
                    val readiness = UmrahStarterCatalog.computeReadiness(selectedBooking)
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.Payments, contentDescription = null, tint = Color(0xFF047857))
                                    Text("Status Pembayaran & Cicilan", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                }
                                Surface(
                                    color = when (selectedBooking.paymentStatus) {
                                        UmrahPaymentStatus.PAID_FULL -> Color(0xFFDCFCE7)
                                        UmrahPaymentStatus.CANCELED -> Color(0xFFFEE2E2)
                                        UmrahPaymentStatus.PENDING_VERIFICATION -> Color(0xFFDBEAFE)
                                        UmrahPaymentStatus.UNPAID -> Color(0xFFFEF3C7)
                                        else -> Color(0xFFE0F2FE)
                                    },
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = selectedBooking.paymentStatus.label,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF0F172A),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            InfoRow("Total Biaya Paket", StoreStarterCatalog.formatIdr(selectedBooking.totalPriceIdr))
                            InfoRow(
                                "Sudah Dibayar (Sah)",
                                if (readiness.hasPendingPaymentProof) {
                                    "${StoreStarterCatalog.formatIdr(selectedBooking.paidAmountIdr)} (+${StoreStarterCatalog.formatIdr(readiness.pendingPaymentAmountIdr)} menunggu cek)"
                                } else {
                                    StoreStarterCatalog.formatIdr(selectedBooking.paidAmountIdr)
                                }
                            )
                            InfoRow(
                                if (readiness.hasPendingPaymentProof) "Estimasi Sisa Tagihan" else "Sisa Cicilan / Tagihan",
                                if (readiness.hasPendingPaymentProof) {
                                    val estText = if (readiness.estimatedRemainingAfterPendingIdr == 0L) {
                                        "Rp 0 (Est. Lunas)"
                                    } else {
                                        StoreStarterCatalog.formatIdr(readiness.estimatedRemainingAfterPendingIdr)
                                    }
                                    "$estText · Terverifikasi: ${StoreStarterCatalog.formatIdr(readiness.remainingBalanceIdr)}"
                                } else {
                                    StoreStarterCatalog.formatIdr(readiness.remainingBalanceIdr)
                                }
                            )
                            InfoRow(
                                "Progres Termin Cicilan",
                                "${selectedBooking.paidInstallmentCount} / ${selectedBooking.installmentTargetCount} termin"
                            )
                            if (selectedBooking.nextDueDateLabel.isNotBlank()) {
                                InfoRow("Jatuh Tempo Berikutnya", selectedBooking.nextDueDateLabel)
                            }
                            if (selectedBooking.paymentVerifiedNote.isNotBlank()) {
                                Surface(
                                    color = Color(0xFFECFDF5),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Catatan Verifikasi Admin: ${selectedBooking.paymentVerifiedNote}",
                                        fontSize = 11.sp,
                                        color = Color(0xFF065F46),
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                            if (selectedBooking.reportedPaymentAmountIdr > 0L && selectedBooking.paymentProofNote.isNotBlank()) {
                                Surface(
                                    color = Color(0xFFFEF3C7),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Laporan Terakhir Anda: ${StoreStarterCatalog.formatIdr(selectedBooking.reportedPaymentAmountIdr)} (${selectedBooking.paymentMethod}) · Ref: ${selectedBooking.paymentProofNote}",
                                        fontSize = 11.sp,
                                        color = Color(0xFF92400E),
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (readiness.remainingBalanceIdr > 0L && selectedBooking.bookingStatus != UmrahBookingStatus.CANCELED) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("Kirim Konfirmasi Transfer DP / Cicilan", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                OutlinedTextField(
                                    value = payMethodInput,
                                    onValueChange = { payMethodInput = it.take(60) },
                                    label = { Text("Bank / Metode Transfer") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = payAmountInput,
                                    onValueChange = { payAmountInput = it.filter { ch -> ch.isDigit() } },
                                    label = { Text("Nominal Transfer (Rp)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = payProofInput,
                                    onValueChange = { payProofInput = it.take(180) },
                                    label = { Text("Nama Pengirim / No. Referensi Transfer") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = payNoteInput,
                                    onValueChange = { payNoteInput = it.take(200) },
                                    label = { Text("Catatan Tambahan (opsional)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                Button(
                                    onClick = {
                                        onSubmitPaymentConfirmation(
                                            selectedBooking.id,
                                            payMethodInput,
                                            payAmountInput.toLongOrNull() ?: 0L,
                                            payProofInput,
                                            payNoteInput
                                        )
                                    },
                                    enabled = !isBusy,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF047857),
                                        contentColor = Color.White
                                    )
                                ) {
                                    Text("Kirim Konfirmasi Pembayaran", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    if (selectedBooking.paidAmountIdr == 0L && selectedBooking.bookingStatus != UmrahBookingStatus.CANCELED) {
                        OutlinedButton(
                            onClick = { showCancelConfirmDialog = true },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Color(0xFFEF4444))
                        ) {
                            Text("Batalkan Pemesanan Ini", color = Color(0xFFDC2626), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // TAB 2: Kelengkapan Dokumen & Syarat (Paspor, Visa, Vaksin, KTP/KK, Pas Foto, Perlengkapan)
                if (activeTab == 2 && selectedBooking != null) {
                    val readiness = UmrahStarterCatalog.computeReadiness(selectedBooking)
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.Description, contentDescription = null, tint = Color(0xFF047857))
                                    Text("Checklist Syarat (${readiness.docsReadyCount}/6 Siap)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                }
                            }

                            if (!selectedBooking.documentAdminNote.isBlank()) {
                                Surface(
                                    color = Color(0xFFFEF3C7),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Catatan Verifikasi Dokumen Admin: ${selectedBooking.documentAdminNote}",
                                        fontSize = 11.sp,
                                        color = Color(0xFF92400E),
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }

                            // Visa Status (Admin managed)
                            Surface(
                                color = if (selectedBooking.visaStatus == UmrahVisaStatus.ISSUED) Color(0xFFECFDF5) else MaterialTheme.colorScheme.background,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Visa Umroh (Proses Travel)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text(
                                            text = if (selectedBooking.visaNumber.isNotBlank()) "No. Visa: ${selectedBooking.visaNumber}" else "Diproses otomatis setelah paspor & vaksin terverifikasi",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Surface(
                                        color = if (selectedBooking.visaStatus == UmrahVisaStatus.ISSUED) Color(0xFFDCFCE7) else Color(0xFFE2E8F0),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = selectedBooking.visaStatus.label,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = docPhone,
                                onValueChange = { docPhone = it.take(30) },
                                label = { Text("No. WhatsApp Koordinasi Berkas") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )

                            HorizontalDivider()
                            DocCheckToggleRow(
                                title = "1. Paspor Asli (Min. 2 Suku Kata & Berlaku >7 Bln)",
                                currentStatus = docPassportStatus,
                                onToggleSubmitted = { submitted ->
                                    docPassportStatus = if (submitted) UmrahDocItemStatus.SUBMITTED else UmrahDocItemStatus.MISSING
                                }
                            )
                            OutlinedTextField(
                                value = docPassportNumber,
                                onValueChange = { docPassportNumber = it.take(30) },
                                label = { Text("Nomor Paspor") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )
                            OutlinedTextField(
                                value = docPassportExpiry,
                                onValueChange = { docPassportExpiry = it.take(30) },
                                label = { Text("Tanggal Kedaluwarsa Paspor") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )

                            HorizontalDivider()
                            DocCheckToggleRow(
                                title = "2. Kartu Kuning Vaksin Meningitis & Polio",
                                currentStatus = docVaccineStatus,
                                onToggleSubmitted = { submitted ->
                                    docVaccineStatus = if (submitted) UmrahDocItemStatus.SUBMITTED else UmrahDocItemStatus.MISSING
                                }
                            )
                            OutlinedTextField(
                                value = docVaccineNote,
                                onValueChange = { docVaccineNote = it.take(120) },
                                label = { Text("Keterangan Vaksin / Lokasi KKP / Tanggal") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )

                            HorizontalDivider()
                            DocCheckToggleRow(
                                title = "3. Fotokopi KTP, KK & Buku Nikah / Akta Lahir",
                                currentStatus = docKtpKkStatus,
                                onToggleSubmitted = { submitted ->
                                    docKtpKkStatus = if (submitted) UmrahDocItemStatus.SUBMITTED else UmrahDocItemStatus.MISSING
                                }
                            )

                            HorizontalDivider()
                            DocCheckToggleRow(
                                title = "4. Pas Foto 4x6 Latar Putih (Fokus Wajah 80%)",
                                currentStatus = docPhotoStatus,
                                onToggleSubmitted = { submitted ->
                                    docPhotoStatus = if (submitted) UmrahDocItemStatus.SUBMITTED else UmrahDocItemStatus.MISSING
                                }
                            )

                            HorizontalDivider()
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text("5. Perlengkapan Koper, Ihram & Manasik", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text(
                                        text = if (docManasikReady) "Sudah diterima / siap" else "Belum diterima",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = docManasikReady,
                                    onCheckedChange = { docManasikReady = it }
                                )
                            }

                            OutlinedTextField(
                                value = docPilgrimNote,
                                onValueChange = { docPilgrimNote = it.take(200) },
                                label = { Text("Catatan Berkas untuk Admin Travel") },
                                minLines = 2,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )

                            Button(
                                onClick = {
                                    onUpdateDocuments(
                                        selectedBooking.id,
                                        docPhone,
                                        docPassportStatus,
                                        docPassportNumber,
                                        docPassportExpiry,
                                        docVaccineStatus,
                                        docVaccineNote,
                                        docKtpKkStatus,
                                        docPhotoStatus,
                                        docManasikReady,
                                        docPilgrimNote
                                    )
                                },
                                enabled = !isBusy && selectedBooking.bookingStatus != UmrahBookingStatus.CANCELED,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF047857),
                                    contentColor = Color.White
                                )
                            ) {
                                Text("Simpan Status Dokumen & Syarat", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // TAB 3: Jadwal Keberangkatan & Tiket Pesawat
                if (activeTab == 3 && selectedBooking != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.CalendarMonth, contentDescription = null, tint = Color(0xFF047857))
                                Text("Jadwal Keberangkatan & Akomodasi", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                            InfoRow("Kode Kloter", selectedBooking.kloterCode.ifBlank { "Menunggu Penjadwalan" })
                            InfoRow("Tanggal Berangkat", selectedBooking.departureDateLabel.ifBlank { "-" })
                            InfoRow("Tanggal Kepulangan", selectedBooking.returnDateLabel.ifBlank { "-" })
                            InfoRow("Bandara Keberangkatan", selectedBooking.departureAirport.ifBlank { "-" })
                            InfoRow("Waktu & Titik Kumpul", selectedBooking.gatheringTimeLabel.ifBlank { "-" })
                            InfoRow("Hotel Makkah", selectedBooking.hotelMakkah.ifBlank { "-" })
                            InfoRow("Hotel Madinah", selectedBooking.hotelMadinah.ifBlank { "-" })
                            InfoRow("Mutawwif / Pembimbing", selectedBooking.mutawwifName.ifBlank { "-" })
                            if (selectedBooking.linkedRoomId.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Button(
                                    onClick = { onJoinLinkedRoom(selectedBooking.linkedRoomId) },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.secondary,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(Icons.Rounded.Group, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Gabung Room GPS Rombongan (${selectedBooking.linkedRoomId})",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(
                            1.dp,
                            if (selectedBooking.ticketStatus == UmrahTicketStatus.ISSUED) Color(0xFF10B981) else MaterialTheme.colorScheme.outline
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.AirplaneTicket, contentDescription = null, tint = Color(0xFF047857))
                                    Text("Status Tiket Pesawat", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                }
                                Surface(
                                    color = when (selectedBooking.ticketStatus) {
                                        UmrahTicketStatus.ISSUED -> Color(0xFFDCFCE7)
                                        UmrahTicketStatus.BOOKED_PNR -> Color(0xFFFEF3C7)
                                        UmrahTicketStatus.NOT_ISSUED -> Color(0xFFE2E8F0)
                                    },
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = selectedBooking.ticketStatus.label,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF0F172A),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            InfoRow("Maskapai", selectedBooking.airlineName.ifBlank { "-" })
                            InfoRow("Kode Booking (PNR)", selectedBooking.bookingPnrCode.ifBlank { "Belum diterbitkan" })
                            InfoRow("Nomor Penerbangan Pergi", selectedBooking.flightNumberOut.ifBlank { "-" })
                            InfoRow("Nomor Penerbangan Pulang", selectedBooking.flightNumberReturn.ifBlank { "-" })
                            InfoRow("Nomor E-Ticket", selectedBooking.ticketNumber.ifBlank { "-" })
                            InfoRow("Nomor Kursi (Seat)", selectedBooking.seatNumber.ifBlank { "Dibagikan saat check-in" })
                        }
                    }
                }
            }
        }
    }

    if (showCancelConfirmDialog && selectedBooking != null) {
        AlertDialog(
            onDismissRequest = { showCancelConfirmDialog = false },
            title = { Text("Batalkan Pemesanan?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Anda yakin ingin membatalkan booking ${selectedBooking.bookingCode}? Pembatalan hanya dapat dilakukan sebelum ada pembayaran terverifikasi.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelConfirmDialog = false
                        onCancelBooking(selectedBooking.id, "Dibatalkan oleh jamaah dari aplikasi")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Ya, Batalkan", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelConfirmDialog = false }) {
                    Text("Kembali")
                }
            }
        )
    }
}

@Composable
private fun MiniStatusPill(
    modifier: Modifier = Modifier,
    label: String,
    value: String
) {
    Surface(
        modifier = modifier,
        color = Color(0xFF065F46),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(text = label, fontSize = 9.5.sp, color = Color(0xFFA7F3D0))
            Text(
                text = value,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.45f)
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.55f)
        )
    }
}

@Composable
private fun DocCheckToggleRow(
    title: String,
    currentStatus: UmrahDocItemStatus,
    onToggleSubmitted: (Boolean) -> Unit
) {
    val isVerified = currentStatus == UmrahDocItemStatus.VERIFIED
    val isChecked = currentStatus == UmrahDocItemStatus.SUBMITTED || isVerified
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(text = title, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
            Text(
                text = "Status: ${currentStatus.label}",
                fontSize = 11.sp,
                color = when (currentStatus) {
                    UmrahDocItemStatus.VERIFIED -> Color(0xFF047857)
                    UmrahDocItemStatus.ISSUE -> Color(0xFFDC2626)
                    UmrahDocItemStatus.SUBMITTED -> Color(0xFFB45309)
                    UmrahDocItemStatus.MISSING -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
        Switch(
            checked = isChecked,
            enabled = !isVerified,
            onCheckedChange = onToggleSubmitted
        )
    }
}
