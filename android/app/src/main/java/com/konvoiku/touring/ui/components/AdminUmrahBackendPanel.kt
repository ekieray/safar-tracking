package com.konvoiku.touring.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.konvoiku.touring.model.UmrahPackage
import com.konvoiku.touring.model.UmrahPackageType
import com.konvoiku.touring.model.UmrahPaymentStatus
import com.konvoiku.touring.model.UmrahStarterCatalog
import com.konvoiku.touring.model.UmrahTicketStatus
import com.konvoiku.touring.model.UmrahVisaStatus

@Composable
fun AdminUmrahBackendPanel(
    packages: List<UmrahPackage>,
    bookings: List<UmrahBooking>,
    isBusy: Boolean,
    feedbackMessage: String?,
    errorMessage: String?,
    onClearMessages: () -> Unit,
    onSeedPackages: () -> Unit,
    onSavePackage: (pkg: UmrahPackage, isNew: Boolean) -> Unit,
    onDeletePackage: (packageId: String) -> Unit,
    onUpdateBooking: (booking: UmrahBooking) -> Unit,
    canManageBookings: Boolean = true,
    canManagePackages: Boolean = true
) {
    var subTab by remember {
        mutableStateOf(if (canManageBookings) 0 else 1)
    } // 0 = Booking Jamaah, 1 = Paket Umroh
    LaunchedEffect(canManageBookings, canManagePackages) {
        if (!canManageBookings && canManagePackages && subTab == 0) {
            subTab = 1
        } else if (!canManagePackages && canManageBookings && subTab == 1) {
            subTab = 0
        }
    }
    var searchQuery by remember { mutableStateOf("") }
    var editingBooking by remember { mutableStateOf<UmrahBooking?>(null) }
    var editingPackagePair by remember { mutableStateOf<Pair<UmrahPackage, Boolean>?>(null) }

    val filteredBookings = remember(bookings, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) bookings
        else bookings.filter {
            it.bookingCode.lowercase().contains(q) ||
                it.pilgrimName.lowercase().contains(q) ||
                it.pilgrimEmail.lowercase().contains(q) ||
                it.packageTitle.lowercase().contains(q) ||
                it.kloterCode.lowercase().contains(q)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!feedbackMessage.isNullOrBlank()) {
            Surface(
                color = Color(0xFFECFDF5),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color(0xFF047857), modifier = Modifier.size(16.dp))
                        Text(feedbackMessage, fontSize = 11.sp, color = Color(0xFF065F46))
                    }
                    IconButton(onClick = onClearMessages, modifier = Modifier.size(22.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Tutup", modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
        if (!errorMessage.isNullOrBlank()) {
            Surface(
                color = Color(0xFFFEF2F2),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Color(0xFFFECACA)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = Color(0xFFDC2626), modifier = Modifier.size(16.dp))
                        Text(errorMessage, fontSize = 11.sp, color = Color(0xFF991B1B))
                    }
                    IconButton(onClick = onClearMessages, modifier = Modifier.size(22.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Tutup", modifier = Modifier.size(14.dp))
                    }
                }
            }
        }

        // Sub-tabs
        val umrahTabItems = buildList {
            if (canManageBookings) add(0 to "Booking Jamaah (${bookings.size})")
            if (canManagePackages) add(1 to "Paket Umroh (${packages.size})")
        }
        if (umrahTabItems.size > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                umrahTabItems.forEach { (idx, label) ->
                    val sel = subTab == idx
                    Surface(
                        onClick = { subTab = idx },
                        shape = RoundedCornerShape(10.dp),
                        color = if (sel) Color(0xFF047857) else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, if (sel) Color.Transparent else MaterialTheme.colorScheme.outline)
                    ) {
                        Text(
                            text = label,
                            fontSize = 11.5.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            color = if (sel) Color.White else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        if (canManageBookings && subTab == 0) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Cari booking, nama jamaah, kloter...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )

            if (filteredBookings.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        text = "Belum ada pemesanan paket umroh yang cocok.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                filteredBookings.forEach { b ->
                    val readiness = UmrahStarterCatalog.computeReadiness(b)
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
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
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${b.bookingCode} · ${b.pilgrimName}",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${b.packageTitle} (${b.roomType.name}, ${b.paxCount} pax)",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Surface(
                                    color = Color(0xFFECFDF5),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = b.bookingStatus.label,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF047857),
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Text(
                                text = "Bayar (${b.paymentStatus.label}): ${StoreStarterCatalog.formatIdr(b.paidAmountIdr)} / ${StoreStarterCatalog.formatIdr(b.totalPriceIdr)} · Sisa: ${StoreStarterCatalog.formatIdr(readiness.remainingBalanceIdr)}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Syarat: ${readiness.docsReadyCount}/6 · Visa: ${b.visaStatus.label} · Tiket: ${b.ticketStatus.label} ${b.bookingPnrCode}",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (b.reportedPaymentAmountIdr > 0L && b.paymentProofNote.isNotBlank()) {
                                Surface(
                                    color = Color(0xFFFEF3C7),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Laporan Bayar Jamaah: ${StoreStarterCatalog.formatIdr(b.reportedPaymentAmountIdr)} · ${b.paymentProofNote}",
                                        fontSize = 10.5.sp,
                                        color = Color(0xFF92400E),
                                        modifier = Modifier.padding(8.dp)
                                    )
                                }
                            }
                            Button(
                                onClick = { editingBooking = b },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF047857),
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Verifikasi Bayar, Dokumen & Terbitkan Tiket", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        } else if (canManagePackages) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { editingPackagePair = UmrahPackage() to true },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857), contentColor = Color.White)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Tambah Paket", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onSeedPackages,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Isi 4 Paket Awal", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            packages.forEach { pkg ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${pkg.code} · ${pkg.title}", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                Text(
                                    text = "${pkg.packageType.label} · ${pkg.durationDays} hari · Seat ${pkg.quotaRemaining}/${pkg.quotaTotal}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row {
                                IconButton(onClick = { editingPackagePair = pkg to false }) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Edit Paket", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onDeletePackage(pkg.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Hapus Paket", tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        Text(
                            text = "Quad ${StoreStarterCatalog.formatIdr(pkg.priceQuadIdr)} · Triple ${StoreStarterCatalog.formatIdr(pkg.priceTripleIdr)} · Double ${StoreStarterCatalog.formatIdr(pkg.priceDoubleIdr)}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF047857)
                        )
                        Text(
                            text = "Berangkat ${pkg.departureDateLabel} · Room GPS: ${pkg.linkedRoomId.ifBlank { "-" }}",
                            fontSize = 10.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    editingBooking?.let { target ->
        AdminEditBookingDialog(
            booking = target,
            isBusy = isBusy,
            onDismiss = { editingBooking = null },
            onSave = { updated ->
                onUpdateBooking(updated)
                editingBooking = null
            }
        )
    }

    editingPackagePair?.let { (pkg, isNew) ->
        AdminEditPackageDialog(
            pkg = pkg,
            isNew = isNew,
            isBusy = isBusy,
            onDismiss = { editingPackagePair = null },
            onSave = { saved ->
                onSavePackage(saved, isNew)
                editingPackagePair = null
            }
        )
    }
}

@Composable
private fun AdminEditBookingDialog(
    booking: UmrahBooking,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (UmrahBooking) -> Unit
) {
    var totalStr by remember { mutableStateOf(booking.totalPriceIdr.toString()) }
    var paidStr by remember { mutableStateOf(booking.paidAmountIdr.toString()) }
    var paidInstStr by remember { mutableStateOf(booking.paidInstallmentCount.toString()) }
    var targetInstStr by remember { mutableStateOf(booking.installmentTargetCount.toString()) }
    var nextDue by remember { mutableStateOf(booking.nextDueDateLabel) }
    var paymentStatus by remember { mutableStateOf(booking.paymentStatus) }
    var paymentVerifiedNote by remember { mutableStateOf(booking.paymentVerifiedNote) }
    var bookingStatus by remember { mutableStateOf(booking.bookingStatus) }

    var passportStatus by remember { mutableStateOf(booking.passportStatus) }
    var visaStatus by remember { mutableStateOf(booking.visaStatus) }
    var visaNumber by remember { mutableStateOf(booking.visaNumber) }
    var vaccineStatus by remember { mutableStateOf(booking.vaccineStatus) }
    var ktpKkStatus by remember { mutableStateOf(booking.ktpKkStatus) }
    var photoStatus by remember { mutableStateOf(booking.photoStatus) }
    var manasikReady by remember { mutableStateOf(booking.manasikEquipmentReady) }
    var docAdminNote by remember { mutableStateOf(booking.documentAdminNote) }

    var kloterCode by remember { mutableStateOf(booking.kloterCode) }
    var linkedRoomId by remember { mutableStateOf(booking.linkedRoomId) }
    var depDate by remember { mutableStateOf(booking.departureDateLabel) }
    var retDate by remember { mutableStateOf(booking.returnDateLabel) }
    var depAirport by remember { mutableStateOf(booking.departureAirport) }
    var gatheringTime by remember { mutableStateOf(booking.gatheringTimeLabel) }
    var hotelMakkah by remember { mutableStateOf(booking.hotelMakkah) }
    var hotelMadinah by remember { mutableStateOf(booking.hotelMadinah) }
    var mutawwif by remember { mutableStateOf(booking.mutawwifName) }

    var ticketStatus by remember { mutableStateOf(booking.ticketStatus) }
    var airlineName by remember { mutableStateOf(booking.airlineName) }
    var pnrCode by remember { mutableStateOf(booking.bookingPnrCode) }
    var flightOut by remember { mutableStateOf(booking.flightNumberOut) }
    var flightRet by remember { mutableStateOf(booking.flightNumberReturn) }
    var ticketNum by remember { mutableStateOf(booking.ticketNumber) }
    var seatNum by remember { mutableStateOf(booking.seatNumber) }
    var adminNotes by remember { mutableStateOf(booking.adminNotes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Kelola ${booking.bookingCode} · ${booking.pilgrimName}",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (booking.reportedPaymentAmountIdr > 0L && booking.paymentProofNote.isNotBlank()) {
                    Surface(
                        color = Color(0xFFE0F2FE),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFF7DD3FC)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Laporan Transfer Menunggu Verifikasi:",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF0C4A6E)
                            )
                            Text(
                                text = "${StoreStarterCatalog.formatIdr(booking.reportedPaymentAmountIdr)} via ${booking.paymentMethod.ifBlank { "-" }} · Ref: ${booking.paymentProofNote}",
                                fontSize = 11.sp,
                                color = Color(0xFF0369A1)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    enabled = !isBusy,
                                    onClick = {
                                        val total = totalStr.toLongOrNull() ?: booking.totalPriceIdr
                                        val prevPaid = paidStr.toLongOrNull() ?: booking.paidAmountIdr
                                        val reported = booking.reportedPaymentAmountIdr.coerceAtLeast(0L)
                                        val newPaid = if (total > 0L) (prevPaid + reported).coerceAtMost(total) else prevPaid + reported
                                        val newRem = (total - newPaid).coerceAtLeast(0L)
                                        val targetCnt = (targetInstStr.toIntOrNull() ?: booking.installmentTargetCount).coerceAtLeast(1)
                                        val newInstCnt = ((paidInstStr.toIntOrNull() ?: booking.paidInstallmentCount) + 1).coerceIn(1, targetCnt)
                                        val newPayStatus = when {
                                            newRem == 0L -> UmrahPaymentStatus.PAID_FULL
                                            prevPaid == 0L -> UmrahPaymentStatus.DP_PAID
                                            else -> UmrahPaymentStatus.INSTALLMENT
                                        }
                                        val newBookStatus = if (bookingStatus == UmrahBookingStatus.BOOKED) UmrahBookingStatus.WAITING_DOCS else bookingStatus
                                        onSave(
                                            booking.copy(
                                                totalPriceIdr = total,
                                                paidAmountIdr = newPaid,
                                                remainingAmountIdr = newRem,
                                                paidInstallmentCount = newInstCnt,
                                                installmentTargetCount = targetCnt,
                                                nextDueDateLabel = if (newRem == 0L) "Lunas" else nextDue.trim(),
                                                paymentStatus = newPayStatus,
                                                reportedPaymentAmountIdr = 0L,
                                                paymentProofNote = "",
                                                paymentVerifiedNote = "Terverifikasi ${StoreStarterCatalog.formatIdr(reported)} (${booking.paymentMethod} · ${booking.paymentProofNote})".take(240),
                                                bookingStatus = newBookStatus,
                                                passportStatus = passportStatus,
                                                visaStatus = visaStatus,
                                                visaNumber = visaNumber.trim(),
                                                vaccineStatus = vaccineStatus,
                                                ktpKkStatus = ktpKkStatus,
                                                photoStatus = photoStatus,
                                                manasikEquipmentReady = manasikReady,
                                                documentAdminNote = docAdminNote.trim(),
                                                kloterCode = kloterCode.trim(),
                                                linkedRoomId = linkedRoomId.trim(),
                                                departureDateLabel = depDate.trim(),
                                                returnDateLabel = retDate.trim(),
                                                departureAirport = depAirport.trim(),
                                                gatheringTimeLabel = gatheringTime.trim(),
                                                hotelMakkah = hotelMakkah.trim(),
                                                hotelMadinah = hotelMadinah.trim(),
                                                mutawwifName = mutawwif.trim(),
                                                ticketStatus = ticketStatus,
                                                airlineName = airlineName.trim(),
                                                bookingPnrCode = pnrCode.trim(),
                                                flightNumberOut = flightOut.trim(),
                                                flightNumberReturn = flightRet.trim(),
                                                ticketNumber = ticketNum.trim(),
                                                seatNumber = seatNum.trim(),
                                                adminNotes = adminNotes.trim()
                                            )
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857))
                                ) {
                                    Text("Terima & Potong Sisa", fontSize = 11.sp, color = Color.White)
                                }
                                OutlinedButton(
                                    enabled = !isBusy,
                                    onClick = {
                                        val total = totalStr.toLongOrNull() ?: booking.totalPriceIdr
                                        val prevPaid = paidStr.toLongOrNull() ?: booking.paidAmountIdr
                                        val prevCnt = paidInstStr.toIntOrNull() ?: booking.paidInstallmentCount
                                        val restoredStatus = when {
                                            prevPaid <= 0L -> UmrahPaymentStatus.UNPAID
                                            prevCnt <= 1 -> UmrahPaymentStatus.DP_PAID
                                            else -> UmrahPaymentStatus.INSTALLMENT
                                        }
                                        onSave(
                                            booking.copy(
                                                totalPriceIdr = total,
                                                paidAmountIdr = prevPaid,
                                                remainingAmountIdr = (total - prevPaid).coerceAtLeast(0L),
                                                paidInstallmentCount = prevCnt,
                                                installmentTargetCount = (targetInstStr.toIntOrNull() ?: booking.installmentTargetCount).coerceAtLeast(1),
                                                nextDueDateLabel = nextDue.trim(),
                                                paymentStatus = restoredStatus,
                                                reportedPaymentAmountIdr = 0L,
                                                paymentProofNote = "",
                                                paymentVerifiedNote = paymentVerifiedNote.trim().ifBlank { "Mutasi transfer belum ditemukan. Mohon kirim ulang bukti valid." },
                                                bookingStatus = bookingStatus,
                                                passportStatus = passportStatus,
                                                visaStatus = visaStatus,
                                                visaNumber = visaNumber.trim(),
                                                vaccineStatus = vaccineStatus,
                                                ktpKkStatus = ktpKkStatus,
                                                photoStatus = photoStatus,
                                                manasikEquipmentReady = manasikReady,
                                                documentAdminNote = docAdminNote.trim(),
                                                kloterCode = kloterCode.trim(),
                                                linkedRoomId = linkedRoomId.trim(),
                                                departureDateLabel = depDate.trim(),
                                                returnDateLabel = retDate.trim(),
                                                departureAirport = depAirport.trim(),
                                                gatheringTimeLabel = gatheringTime.trim(),
                                                hotelMakkah = hotelMakkah.trim(),
                                                hotelMadinah = hotelMadinah.trim(),
                                                mutawwifName = mutawwif.trim(),
                                                ticketStatus = ticketStatus,
                                                airlineName = airlineName.trim(),
                                                bookingPnrCode = pnrCode.trim(),
                                                flightNumberOut = flightOut.trim(),
                                                flightNumberReturn = flightRet.trim(),
                                                ticketNumber = ticketNum.trim(),
                                                seatNumber = seatNum.trim(),
                                                adminNotes = adminNotes.trim()
                                            )
                                        )
                                    }
                                ) {
                                    Text("Tolak", fontSize = 11.sp, color = Color(0xFFDC2626))
                                }
                            }
                        }
                    }
                }
                Text("1. Status Booking & Pembayaran", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                EnumChipRow("Status Booking", UmrahBookingStatus.entries, bookingStatus, { it.label }) { bookingStatus = it }
                EnumChipRow("Status Bayar", UmrahPaymentStatus.entries, paymentStatus, { it.label }) { paymentStatus = it }
                OutlinedTextField(
                    value = totalStr,
                    onValueChange = { totalStr = it.filter { c -> c.isDigit() } },
                    label = { Text("Total Harga (Rp)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = paidStr,
                    onValueChange = { paidStr = it.filter { c -> c.isDigit() } },
                    label = { Text("Sudah Dibayar Terverifikasi (Rp)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                val totalLong = totalStr.toLongOrNull() ?: 0L
                val paidLong = paidStr.toLongOrNull() ?: 0L
                val remLong = (totalLong - paidLong).coerceAtLeast(0L)
                Text(
                    text = "Sisa Cicilan Otomatis: ${StoreStarterCatalog.formatIdr(remLong)}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF047857)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = paidInstStr,
                        onValueChange = { paidInstStr = it.filter { c -> c.isDigit() } },
                        label = { Text("Cicilan Ke") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = targetInstStr,
                        onValueChange = { targetInstStr = it.filter { c -> c.isDigit() } },
                        label = { Text("Target Termin") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = nextDue,
                    onValueChange = { nextDue = it },
                    label = { Text("Jatuh Tempo Cicilan Berikutnya") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = paymentVerifiedNote,
                    onValueChange = { paymentVerifiedNote = it },
                    label = { Text("Catatan Verifikasi Pembayaran") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider()
                Text("2. Verifikasi Dokumen, Visa & Vaksin", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                EnumChipRow("Paspor", UmrahDocItemStatus.entries, passportStatus, { it.label }) { passportStatus = it }
                EnumChipRow("Visa Umroh", UmrahVisaStatus.entries, visaStatus, { it.label }) { visaStatus = it }
                OutlinedTextField(
                    value = visaNumber,
                    onValueChange = { visaNumber = it },
                    label = { Text("Nomor Visa Umroh") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                EnumChipRow("Vaksin Meningitis/Polio", UmrahDocItemStatus.entries, vaccineStatus, { it.label }) { vaccineStatus = it }
                EnumChipRow("KTP / KK / Buku Nikah", UmrahDocItemStatus.entries, ktpKkStatus, { it.label }) { ktpKkStatus = it }
                EnumChipRow("Pas Foto 4x6", UmrahDocItemStatus.entries, photoStatus, { it.label }) { photoStatus = it }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Perlengkapan Manasik Diserahkan", fontSize = 12.sp)
                    Switch(checked = manasikReady, onCheckedChange = { manasikReady = it })
                }
                OutlinedTextField(
                    value = docAdminNote,
                    onValueChange = { docAdminNote = it },
                    label = { Text("Catatan Dokumen Admin") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider()
                Text("3. Jadwal Keberangkatan & Tiket Pesawat", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                OutlinedTextField(value = kloterCode, onValueChange = { kloterCode = it }, label = { Text("Kode Kloter") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = linkedRoomId, onValueChange = { linkedRoomId = it }, label = { Text("ID Room GPS Rombongan") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = depDate, onValueChange = { depDate = it }, label = { Text("Jadwal Berangkat") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = retDate, onValueChange = { retDate = it }, label = { Text("Jadwal Pulang") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = depAirport, onValueChange = { depAirport = it }, label = { Text("Bandara") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = gatheringTime, onValueChange = { gatheringTime = it }, label = { Text("Waktu Kumpul") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = hotelMakkah, onValueChange = { hotelMakkah = it }, label = { Text("Hotel Makkah") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = hotelMadinah, onValueChange = { hotelMadinah = it }, label = { Text("Hotel Madinah") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = mutawwif, onValueChange = { mutawwif = it }, label = { Text("Mutawwif") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                EnumChipRow("Status Tiket Pesawat", UmrahTicketStatus.entries, ticketStatus, { it.label }) { ticketStatus = it }
                OutlinedTextField(value = airlineName, onValueChange = { airlineName = it }, label = { Text("Maskapai") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = pnrCode, onValueChange = { pnrCode = it }, label = { Text("Kode Booking (PNR)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = flightOut, onValueChange = { flightOut = it }, label = { Text("No. Flight Pergi") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = flightRet, onValueChange = { flightRet = it }, label = { Text("No. Flight Pulang") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = ticketNum, onValueChange = { ticketNum = it }, label = { Text("Nomor E-Ticket") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = seatNum, onValueChange = { seatNum = it }, label = { Text("Nomor Kursi") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = adminNotes, onValueChange = { adminNotes = it }, label = { Text("Catatan Admin untuk Jamaah") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                enabled = !isBusy,
                onClick = {
                    val tPrice = totalStr.toLongOrNull() ?: booking.totalPriceIdr
                    val pPaid = paidStr.toLongOrNull() ?: booking.paidAmountIdr
                    val rem = (tPrice - pPaid).coerceAtLeast(0L)
                    val clearPending = paymentStatus != UmrahPaymentStatus.PENDING_VERIFICATION && pPaid > booking.paidAmountIdr
                    onSave(
                        booking.copy(
                            totalPriceIdr = tPrice,
                            paidAmountIdr = pPaid,
                            remainingAmountIdr = rem,
                            paidInstallmentCount = paidInstStr.toIntOrNull() ?: booking.paidInstallmentCount,
                            installmentTargetCount = (targetInstStr.toIntOrNull() ?: booking.installmentTargetCount).coerceAtLeast(1),
                            nextDueDateLabel = nextDue.trim(),
                            paymentStatus = paymentStatus,
                            reportedPaymentAmountIdr = if (clearPending) 0L else booking.reportedPaymentAmountIdr,
                            paymentProofNote = if (clearPending) "" else booking.paymentProofNote,
                            paymentVerifiedNote = paymentVerifiedNote.trim(),
                            bookingStatus = bookingStatus,
                            passportStatus = passportStatus,
                            visaStatus = visaStatus,
                            visaNumber = visaNumber.trim(),
                            vaccineStatus = vaccineStatus,
                            ktpKkStatus = ktpKkStatus,
                            photoStatus = photoStatus,
                            manasikEquipmentReady = manasikReady,
                            documentAdminNote = docAdminNote.trim(),
                            kloterCode = kloterCode.trim(),
                            linkedRoomId = linkedRoomId.trim(),
                            departureDateLabel = depDate.trim(),
                            returnDateLabel = retDate.trim(),
                            departureAirport = depAirport.trim(),
                            gatheringTimeLabel = gatheringTime.trim(),
                            hotelMakkah = hotelMakkah.trim(),
                            hotelMadinah = hotelMadinah.trim(),
                            mutawwifName = mutawwif.trim(),
                            ticketStatus = ticketStatus,
                            airlineName = airlineName.trim(),
                            bookingPnrCode = pnrCode.trim(),
                            flightNumberOut = flightOut.trim(),
                            flightNumberReturn = flightRet.trim(),
                            ticketNumber = ticketNum.trim(),
                            seatNumber = seatNum.trim(),
                            adminNotes = adminNotes.trim()
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857))
            ) {
                Text("Simpan Perubahan", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        }
    )
}

@Composable
private fun AdminEditPackageDialog(
    pkg: UmrahPackage,
    isNew: Boolean,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (UmrahPackage) -> Unit
) {
    var code by remember { mutableStateOf(pkg.code.ifBlank { "UMR-NEW-01" }) }
    var title by remember { mutableStateOf(pkg.title) }
    var packageType by remember { mutableStateOf(pkg.packageType) }
    var durationStr by remember { mutableStateOf(pkg.durationDays.toString()) }
    var airline by remember { mutableStateOf(pkg.airlineName) }
    var depAirport by remember { mutableStateOf(pkg.departureAirport) }
    var depDate by remember { mutableStateOf(pkg.departureDateLabel) }
    var retDate by remember { mutableStateOf(pkg.returnDateLabel) }
    var gatheringTime by remember { mutableStateOf(pkg.gatheringTimeLabel) }
    var kloterCode by remember { mutableStateOf(pkg.kloterCode) }
    var linkedRoomId by remember { mutableStateOf(pkg.linkedRoomId) }
    var hotelMakkah by remember { mutableStateOf(pkg.hotelMakkah) }
    var hotelMadinah by remember { mutableStateOf(pkg.hotelMadinah) }
    var mutawwif by remember { mutableStateOf(pkg.mutawwifName) }
    var priceQuad by remember { mutableStateOf(pkg.priceQuadIdr.takeIf { it > 0L }?.toString() ?: "28900000") }
    var priceTriple by remember { mutableStateOf(pkg.priceTripleIdr.takeIf { it > 0L }?.toString() ?: "30900000") }
    var priceDouble by remember { mutableStateOf(pkg.priceDoubleIdr.takeIf { it > 0L }?.toString() ?: "33500000") }
    var minDp by remember { mutableStateOf(pkg.minDpIdr.toString()) }
    var maxInst by remember { mutableStateOf(pkg.installmentMonthsMax.toString()) }
    var quotaTotal by remember { mutableStateOf(pkg.quotaTotal.toString()) }
    var quotaRemaining by remember { mutableStateOf(pkg.quotaRemaining.toString()) }
    var active by remember { mutableStateOf(pkg.active) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (isNew) "Tambah Paket Umroh" else "Edit Paket ${pkg.code}", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Kode Paket") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Nama Paket Umroh") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                EnumChipRow("Jenis Paket", UmrahPackageType.entries, packageType, { it.label }) { packageType = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = durationStr,
                        onValueChange = { durationStr = it.filter { c -> c.isDigit() } },
                        label = { Text("Durasi (hari)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxInst,
                        onValueChange = { maxInst = it.filter { c -> c.isDigit() } },
                        label = { Text("Maks. Cicilan (bln)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(value = priceQuad, onValueChange = { priceQuad = it.filter { c -> c.isDigit() } }, label = { Text("Harga Quad (Rp)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = priceTriple, onValueChange = { priceTriple = it.filter { c -> c.isDigit() } }, label = { Text("Harga Triple (Rp)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = priceDouble, onValueChange = { priceDouble = it.filter { c -> c.isDigit() } }, label = { Text("Harga Double (Rp)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = minDp, onValueChange = { minDp = it.filter { c -> c.isDigit() } }, label = { Text("Minimum DP (Rp)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = quotaRemaining, onValueChange = { quotaRemaining = it.filter { c -> c.isDigit() } }, label = { Text("Sisa Seat") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = quotaTotal, onValueChange = { quotaTotal = it.filter { c -> c.isDigit() } }, label = { Text("Total Seat") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = airline, onValueChange = { airline = it }, label = { Text("Maskapai") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = depAirport, onValueChange = { depAirport = it }, label = { Text("Bandara Keberangkatan") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = depDate, onValueChange = { depDate = it }, label = { Text("Tanggal Berangkat") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = retDate, onValueChange = { retDate = it }, label = { Text("Tanggal Pulang") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = gatheringTime, onValueChange = { gatheringTime = it }, label = { Text("Waktu & Titik Kumpul") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = kloterCode, onValueChange = { kloterCode = it }, label = { Text("Kode Kloter") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = linkedRoomId, onValueChange = { linkedRoomId = it }, label = { Text("ID Room GPS Rombongan") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = hotelMakkah, onValueChange = { hotelMakkah = it }, label = { Text("Hotel Makkah") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = hotelMadinah, onValueChange = { hotelMadinah = it }, label = { Text("Hotel Madinah") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = mutawwif, onValueChange = { mutawwif = it }, label = { Text("Mutawwif / Pembimbing") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Paket Aktif & Tampil", fontSize = 12.sp)
                    Switch(checked = active, onCheckedChange = { active = it })
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isBusy && title.isNotBlank() && code.isNotBlank(),
                onClick = {
                    onSave(
                        pkg.copy(
                            id = if (isNew) code.trim().lowercase().replace(Regex("[^a-z0-9-]+"), "-") else pkg.id,
                            code = code.trim(),
                            title = title.trim(),
                            packageType = packageType,
                            durationDays = durationStr.toIntOrNull() ?: 9,
                            airlineName = airline.trim(),
                            departureAirport = depAirport.trim(),
                            departureDateLabel = depDate.trim(),
                            returnDateLabel = retDate.trim(),
                            gatheringTimeLabel = gatheringTime.trim(),
                            kloterCode = kloterCode.trim(),
                            linkedRoomId = linkedRoomId.trim(),
                            hotelMakkah = hotelMakkah.trim(),
                            hotelMadinah = hotelMadinah.trim(),
                            mutawwifName = mutawwif.trim(),
                            priceQuadIdr = priceQuad.toLongOrNull() ?: 28_900_000L,
                            priceTripleIdr = priceTriple.toLongOrNull() ?: 30_900_000L,
                            priceDoubleIdr = priceDouble.toLongOrNull() ?: 33_500_000L,
                            minDpIdr = minDp.toLongOrNull() ?: 5_000_000L,
                            installmentMonthsMax = maxInst.toIntOrNull()?.coerceIn(1, 24) ?: 6,
                            quotaTotal = quotaTotal.toIntOrNull() ?: 45,
                            quotaRemaining = quotaRemaining.toIntOrNull() ?: 15,
                            active = active
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857))
            ) {
                Text("Simpan Paket", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        }
    )
}

@Composable
private fun <T> EnumChipRow(
    title: String,
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = title, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { opt ->
                val isSel = opt == selected
                Surface(
                    onClick = { onSelect(opt) },
                    shape = RoundedCornerShape(8.dp),
                    color = if (isSel) Color(0xFF047857) else MaterialTheme.colorScheme.background,
                    border = BorderStroke(1.dp, if (isSel) Color.Transparent else MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        text = labelOf(opt),
                        fontSize = 10.5.sp,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSel) Color.White else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}
