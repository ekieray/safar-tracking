package com.konvoiku.touring.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import com.konvoiku.touring.model.StoreCategory
import com.konvoiku.touring.model.StoreDiscount
import com.konvoiku.touring.model.StoreDiscountType
import com.konvoiku.touring.model.StoreOrder
import com.konvoiku.touring.model.StoreOrderStatus
import com.konvoiku.touring.model.StoreProduct
import com.konvoiku.touring.model.StoreProductType
import com.konvoiku.touring.model.StoreSettings
import com.konvoiku.touring.model.StoreStarterCatalog

@Composable
fun AdminStoreBackendSection(
    storeProducts: List<StoreProduct>,
    storeDiscounts: List<StoreDiscount>,
    storeOrders: List<StoreOrder>,
    storeSettings: StoreSettings,
    isStoreBusy: Boolean,
    storeFeedback: String?,
    storeError: String?,
    onClearStoreMessages: () -> Unit,
    onSeedStarterCatalog: () -> Unit,
    onSaveStoreProduct: (product: StoreProduct, isNew: Boolean) -> Unit,
    onDeleteStoreProduct: (productId: String) -> Unit,
    onSaveStoreDiscount: (discount: StoreDiscount, isNew: Boolean) -> Unit,
    onDeleteStoreDiscount: (code: String) -> Unit,
    onSaveStoreSettings: (settings: StoreSettings) -> Unit,
    onUpdateOrderFulfillment: (
        orderId: String,
        orderStatus: StoreOrderStatus,
        shippingCourier: String?,
        trackingNumber: String?,
        roamingActivationCode: String?,
        roamingActivationNote: String?,
        adminNotes: String?
    ) -> Unit,
    canManageOrders: Boolean = true,
    canManageCatalog: Boolean = true
) {
    var subTab by remember {
        mutableStateOf(if (canManageOrders) 0 else 1)
    } // 0=Penjualan, 1=Produk, 2=Diskon, 3=Ongkir
    LaunchedEffect(canManageOrders, canManageCatalog) {
        if (!canManageOrders && canManageCatalog && subTab == 0) {
            subTab = 1
        } else if (!canManageCatalog && canManageOrders && subTab != 0) {
            subTab = 0
        }
    }
    var orderStatusFilter by remember { mutableStateOf<StoreOrderStatus?>(null) }
    var editingOrder by remember { mutableStateOf<StoreOrder?>(null) }
    var editingProductPair by remember { mutableStateOf<Pair<StoreProduct, Boolean>?>(null) }
    var editingDiscountPair by remember { mutableStateOf<Pair<StoreDiscount, Boolean>?>(null) }

    val totalRevenueIdr = remember(storeOrders) {
        storeOrders.filter { it.orderStatus != StoreOrderStatus.CANCELED && it.orderStatus != StoreOrderStatus.PENDING_PAYMENT }
            .sumOf { it.totalIdr }
    }
    val pendingPayCount = storeOrders.count { it.orderStatus == StoreOrderStatus.PENDING_PAYMENT }
    val needActionCount = storeOrders.count {
        it.orderStatus == StoreOrderStatus.PAID || it.orderStatus == StoreOrderStatus.PROCESSING
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Store Feedback / Error
        if (!storeFeedback.isNullOrBlank()) {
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
                        Text(storeFeedback, fontSize = 11.sp, color = Color(0xFF065F46))
                    }
                    IconButton(onClick = onClearStoreMessages, modifier = Modifier.size(22.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Tutup", modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
        if (!storeError.isNullOrBlank()) {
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
                        Text(storeError, fontSize = 11.sp, color = Color(0xFF991B1B))
                    }
                    IconButton(onClick = onClearStoreMessages, modifier = Modifier.size(22.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Tutup", modifier = Modifier.size(14.dp))
                    }
                }
            }
        }

        // Store Maintenance Sub-Tabs
        val storeTabItems = buildList {
            if (canManageOrders) add(0 to "Penjualan (${storeOrders.size})")
            if (canManageCatalog) {
                add(1 to "Produk (${storeProducts.size})")
                add(2 to "Diskon (${storeDiscounts.size})")
                add(3 to "Ongkir & Toko")
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            storeTabItems.forEach { (idx, label) ->
                val selected = subTab == idx
                Surface(
                    onClick = { subTab = idx },
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) Color(0xFF047857) else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, if (selected) Color.Transparent else MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }

        when {
            subTab == 0 && canManageOrders -> {
                // Penjualan & Fulfillment
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StoreKpiMiniCard(
                        modifier = Modifier.weight(1f),
                        title = "Omzet Terbayar",
                        value = StoreStarterCatalog.formatIdr(totalRevenueIdr),
                        accent = Color(0xFF047857)
                    )
                    StoreKpiMiniCard(
                        modifier = Modifier.weight(1f),
                        title = "Perlu Proses",
                        value = "$needActionCount order",
                        accent = Color(0xFFB45309)
                    )
                    StoreKpiMiniCard(
                        modifier = Modifier.weight(1f),
                        title = "Pending Bayar",
                        value = "$pendingPayCount",
                        accent = Color(0xFF0284C7)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        onClick = { orderStatusFilter = null },
                        shape = RoundedCornerShape(8.dp),
                        color = if (orderStatusFilter == null) Color(0xFF0F172A) else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text(
                            text = "Semua",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (orderStatusFilter == null) Color.White else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    StoreOrderStatus.entries.forEach { st ->
                        val active = orderStatusFilter == st
                        Surface(
                            onClick = { orderStatusFilter = st },
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) Color(0xFF0F172A) else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Text(
                                text = st.label,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                val shownOrders = remember(storeOrders, orderStatusFilter) {
                    if (orderStatusFilter == null) storeOrders
                    else storeOrders.filter { it.orderStatus == orderStatusFilter }
                }

                if (shownOrders.isEmpty()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.ReceiptLong, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Belum ada pesanan pada filter ini", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    shownOrders.forEach { order ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${order.orderCode} · ${order.buyerName}",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${order.buyerPhone} · ${order.createdAtLabel}",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Surface(
                                        color = Color(0xFFECFDF5),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = order.orderStatus.label,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF047857),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                Text(
                                    text = order.items.joinToString(", ") { "${it.quantity}x ${it.title}" },
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                if (order.paymentProofNote.isNotBlank()) {
                                    Text(
                                        text = "Bukti Bayar: ${order.paymentProofNote}",
                                        fontSize = 11.sp,
                                        color = Color(0xFF0369A1),
                                        fontWeight = FontWeight.Medium
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = StoreStarterCatalog.formatIdr(order.totalIdr),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color(0xFF047857)
                                    )
                                    Button(
                                        onClick = { editingOrder = order },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Icon(Icons.Rounded.LocalShipping, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Proses / Resi / eSIM", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            subTab == 1 && canManageCatalog -> {
                // Produk & Kuota Roaming Maintenance
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onSeedStarterCatalog,
                        enabled = !isStoreBusy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Muat 14 Katalog Awal", fontSize = 11.sp, maxLines = 1)
                    }
                    Button(
                        onClick = {
                            editingProductPair = StoreProduct(
                                id = "prod-${System.currentTimeMillis().toString(36)}",
                                sku = "SFR-NEW-${(storeProducts.size + 1).toString().padStart(2, '0')}",
                                category = StoreCategory.PERLENGKAPAN,
                                productType = StoreProductType.PHYSICAL,
                                priceIdr = 150_000L,
                                stock = 50,
                                variantOptions = listOf("Standar"),
                                active = true
                            ) to true
                        },
                        enabled = !isStoreBusy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857))
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Tambah Produk", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                if (storeProducts.isEmpty()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Database Produk Cloud Masih Kosong", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(
                                "Klik 'Muat 14 Katalog Awal' untuk mengisi produk oleh-oleh, perlengkapan umroh & kuota roaming ke Cloud Firestore.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    storeProducts.forEach { prod ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Inventory2,
                                    contentDescription = null,
                                    tint = if (prod.active) Color(0xFF047857) else Color(0xFF94A3B8)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(prod.title, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${prod.sku} · ${prod.category.label} · Stok ${prod.stock}",
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = StoreStarterCatalog.formatIdr(prod.priceIdr) + if (!prod.active) " (NONAKTIF)" else "",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color(0xFF047857)
                                    )
                                }
                                IconButton(onClick = { editingProductPair = prod to false }) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Edit Produk", tint = Color(0xFF047857), modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onDeleteStoreProduct(prod.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Hapus Produk", tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            subTab == 2 && canManageCatalog -> {
                // Diskon & Promo Codes Maintenance
                Button(
                    onClick = {
                        editingDiscountPair = StoreDiscount(
                            id = "",
                            code = "",
                            title = "Diskon Spesial Jamaah",
                            discountType = StoreDiscountType.PERCENT,
                            discountValue = 10L,
                            minSubtotalIdr = 100_000L,
                            maxDiscountIdr = 50_000L,
                            appliesToCategory = "ALL",
                            validUntilMs = System.currentTimeMillis() + 90L * 24L * 3_600_000L,
                            usageLimit = 500,
                            active = true
                        ) to true
                    },
                    enabled = !isStoreBusy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857))
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Tambah Kode Promo / Diskon", fontWeight = FontWeight.Bold)
                }

                storeDiscounts.forEach { disc ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ConfirmationNumber,
                                contentDescription = null,
                                tint = if (disc.active) Color(0xFFB45309) else Color(0xFF94A3B8)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${disc.code} · " + if (disc.discountType == StoreDiscountType.PERCENT) "${disc.discountValue}%" else StoreStarterCatalog.formatIdr(disc.discountValue),
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp
                                )
                                Text(disc.title, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = "Kategori: ${disc.appliesToCategory} · Min: ${StoreStarterCatalog.formatIdr(disc.minSubtotalIdr)}",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { editingDiscountPair = disc to false }) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Edit Diskon", tint = Color(0xFF047857), modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { onDeleteStoreDiscount(disc.code) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Hapus Diskon", tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            subTab == 3 && canManageCatalog -> {
                // Ongkir & Pengaturan Toko
                StoreSettingsEditorCard(
                    settings = storeSettings,
                    isBusy = isStoreBusy,
                    onSave = onSaveStoreSettings
                )
            }
        }
    }

    // Order Fulfillment Dialog
    val ord = editingOrder
    if (ord != null) {
        var nextStatus by remember(ord.id) { mutableStateOf(ord.orderStatus) }
        var courierInput by remember(ord.id) { mutableStateOf(ord.shippingCourier) }
        var trackingInput by remember(ord.id) { mutableStateOf(ord.trackingNumber) }
        var roamingCodeInput by remember(ord.id) { mutableStateOf(ord.roamingActivationCode) }
        var roamingNoteInput by remember(ord.id) { mutableStateOf(ord.roamingActivationNote) }
        var adminNotesInput by remember(ord.id) { mutableStateOf(ord.adminNotes) }

        AlertDialog(
            onDismissRequest = { editingOrder = null },
            title = { Text("Kelola ${ord.orderCode}", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .imePadding()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Status Pesanan:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StoreOrderStatus.entries.forEach { st ->
                            val selected = nextStatus == st
                            Surface(
                                onClick = { nextStatus = st },
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) Color(0xFF047857) else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, if (selected) Color.Transparent else MaterialTheme.colorScheme.outline)
                            ) {
                                Text(
                                    text = st.label,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    if (ord.orderType != "ROAMING") {
                        OutlinedTextField(
                            value = courierInput,
                            onValueChange = { courierInput = it.take(60) },
                            label = { Text("Kurir Pengiriman") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = trackingInput,
                            onValueChange = { trackingInput = it.take(64) },
                            label = { Text("Nomor Resi / AWB") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (ord.orderType != "PHYSICAL") {
                        OutlinedTextField(
                            value = roamingCodeInput,
                            onValueChange = { roamingCodeInput = it.take(240) },
                            label = { Text("Kode eSIM / LPA / ID Inject Roaming") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = roamingNoteInput,
                            onValueChange = { roamingNoteInput = it.take(300) },
                            label = { Text("Panduan Aktivasi Roaming") },
                            minLines = 2,
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    OutlinedTextField(
                        value = adminNotesInput,
                        onValueChange = { adminNotesInput = it.take(300) },
                        label = { Text("Catatan Admin") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateOrderFulfillment(
                            ord.id,
                            nextStatus,
                            courierInput,
                            trackingInput,
                            roamingCodeInput,
                            roamingNoteInput,
                            adminNotesInput
                        )
                        editingOrder = null
                    },
                    enabled = !isStoreBusy
                ) {
                    Text("Simpan Update")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingOrder = null }) { Text("Batal") }
            }
        )
    }

    // Add / Edit Product Dialog
    val prodPair = editingProductPair
    if (prodPair != null) {
        val (baseProd, isNewProd) = prodPair
        ProductEditorDialog(
            initial = baseProd,
            isNew = isNewProd,
            isBusy = isStoreBusy,
            onSave = { updated ->
                onSaveStoreProduct(updated, isNewProd)
                editingProductPair = null
            },
            onDismiss = { editingProductPair = null }
        )
    }

    // Add / Edit Discount Dialog
    val discPair = editingDiscountPair
    if (discPair != null) {
        val (baseDisc, isNewDisc) = discPair
        DiscountEditorDialog(
            initial = baseDisc,
            isNew = isNewDisc,
            isBusy = isStoreBusy,
            onSave = { updated ->
                onSaveStoreDiscount(updated, isNewDisc)
                editingDiscountPair = null
            },
            onDismiss = { editingDiscountPair = null }
        )
    }
}

@Composable
private fun StoreKpiMiniCard(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    accent: Color
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun StoreSettingsEditorCard(
    settings: StoreSettings,
    isBusy: Boolean,
    onSave: (StoreSettings) -> Unit
) {
    var storeOpen by remember(settings) { mutableStateOf(settings.storeOpen) }
    var headline by remember(settings) { mutableStateOf(settings.storeHeadline) }
    var waContact by remember(settings) { mutableStateOf(settings.whatsappContact) }
    var paymentInstr by remember(settings) { mutableStateOf(settings.paymentInstructions) }
    var freeShip by remember(settings) { mutableStateOf(settings.freeShippingThresholdIdr.toString()) }
    var jneRate by remember(settings) { mutableStateOf(settings.jneRateIdr.toString()) }
    var jntRate by remember(settings) { mutableStateOf(settings.jntRateIdr.toString()) }
    var sicepatRate by remember(settings) { mutableStateOf(settings.sicepatRateIdr.toString()) }
    var haramainRate by remember(settings) { mutableStateOf(settings.haramainCargoRateIdr.toString()) }
    var roamingFee by remember(settings) { mutableStateOf(settings.roamingInstantFeeIdr.toString()) }

    LaunchedEffect(settings) {
        storeOpen = settings.storeOpen
        headline = settings.storeHeadline
        waContact = settings.whatsappContact
        paymentInstr = settings.paymentInstructions
        freeShip = settings.freeShippingThresholdIdr.toString()
        jneRate = settings.jneRateIdr.toString()
        jntRate = settings.jntRateIdr.toString()
        sicepatRate = settings.sicepatRateIdr.toString()
        haramainRate = settings.haramainCargoRateIdr.toString()
        roamingFee = settings.roamingInstantFeeIdr.toString()
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Storefront, contentDescription = null, tint = Color(0xFF047857))
                Text("Pengaturan Toko & Tarif Ongkir", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Status Toko Buka", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text("Matikan jika ingin menjeda checkout sementara", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = storeOpen, onCheckedChange = { storeOpen = it })
            }
            OutlinedTextField(
                value = headline,
                onValueChange = { headline = it.take(160) },
                label = { Text("Headline Banner Toko") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = waContact,
                onValueChange = { waContact = it.take(40) },
                label = { Text("Nomor WhatsApp Admin Toko") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = paymentInstr,
                onValueChange = { paymentInstr = it.take(400) },
                label = { Text("Instruksi Rekening / QRIS Pembayaran") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = freeShip,
                onValueChange = { freeShip = it.filter { ch -> ch.isDigit() } },
                label = { Text("Minimum Gratis Ongkir (Rp)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = jneRate,
                    onValueChange = { jneRate = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Ongkir JNE") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = jntRate,
                    onValueChange = { jntRate = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Ongkir J&T") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = sicepatRate,
                    onValueChange = { sicepatRate = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Ongkir SiCepat") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = haramainRate,
                    onValueChange = { haramainRate = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Kargo Haramain") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = roamingFee,
                onValueChange = { roamingFee = it.filter { ch -> ch.isDigit() } },
                label = { Text("Biaya Aktivasi Roaming Instan (Rp)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    onSave(
                        StoreSettings(
                            settingId = "config",
                            storeOpen = storeOpen,
                            storeHeadline = headline,
                            whatsappContact = waContact,
                            paymentInstructions = paymentInstr,
                            freeShippingThresholdIdr = freeShip.toLongOrNull() ?: 500_000L,
                            jneRateIdr = jneRate.toLongOrNull() ?: 22_000L,
                            jntRateIdr = jntRate.toLongOrNull() ?: 20_000L,
                            sicepatRateIdr = sicepatRate.toLongOrNull() ?: 19_000L,
                            haramainCargoRateIdr = haramainRate.toLongOrNull() ?: 85_000L,
                            roamingInstantFeeIdr = roamingFee.toLongOrNull() ?: 0L
                        )
                    )
                },
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857))
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                } else {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text("Simpan Pengaturan Toko", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ProductEditorDialog(
    initial: StoreProduct,
    isNew: Boolean,
    isBusy: Boolean,
    onSave: (StoreProduct) -> Unit,
    onDismiss: () -> Unit
) {
    var sku by remember { mutableStateOf(initial.sku) }
    var title by remember { mutableStateOf(initial.title) }
    var subtitle by remember { mutableStateOf(initial.subtitle) }
    var description by remember { mutableStateOf(initial.description) }
    var category by remember { mutableStateOf(initial.category) }
    var priceStr by remember { mutableStateOf(initial.priceIdr.toString()) }
    var compareStr by remember { mutableStateOf(initial.compareAtPriceIdr.toString()) }
    var stockStr by remember { mutableStateOf(initial.stock.toString()) }
    var variantsStr by remember { mutableStateOf(initial.variantOptions.joinToString(", ")) }
    var countryCode by remember { mutableStateOf(initial.countryCode.ifBlank { "SA" }) }
    var countryName by remember { mutableStateOf(initial.countryName.ifBlank { "Arab Saudi" }) }
    var quotaLabel by remember { mutableStateOf(initial.quotaLabel) }
    var validityDaysStr by remember { mutableStateOf(initial.validityDays.toString()) }
    var operatorNames by remember { mutableStateOf(initial.operatorNames) }
    var isFeatured by remember { mutableStateOf(initial.isFeatured) }
    var active by remember { mutableStateOf(initial.active) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (isNew) "Tambah Produk Baru" else "Edit ${initial.title}",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StoreCategory.entries.forEach { cat ->
                        val sel = category == cat
                        Surface(
                            onClick = { category = cat },
                            shape = RoundedCornerShape(8.dp),
                            color = if (sel) Color(0xFF047857) else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, if (sel) Color.Transparent else MaterialTheme.colorScheme.outline)
                        ) {
                            Text(
                                text = cat.label,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (sel) Color.White else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
                OutlinedTextField(value = sku, onValueChange = { sku = it.take(40) }, label = { Text("SKU") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = title, onValueChange = { title = it.take(120) }, label = { Text("Nama Produk") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = subtitle, onValueChange = { subtitle = it.take(160) }, label = { Text("Subjudul Singkat") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = description, onValueChange = { description = it.take(1000) }, label = { Text("Deskripsi Lengkap") }, minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = priceStr,
                        onValueChange = { priceStr = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Harga (Rp)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = compareStr,
                        onValueChange = { compareStr = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Harga Coret") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = stockStr,
                    onValueChange = { stockStr = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Stok Tersedia") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = variantsStr,
                    onValueChange = { variantsStr = it },
                    label = { Text("Varian (pisahkan koma)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (category == StoreCategory.ROAMING) {
                    HorizontalDivider()
                    Text("Detail Kuota Roaming:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFF047857))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = countryCode, onValueChange = { countryCode = it.uppercase().take(8) }, label = { Text("Kode (SA/TR)") }, singleLine = true, modifier = Modifier.weight(0.8f))
                        OutlinedTextField(value = countryName, onValueChange = { countryName = it.take(60) }, label = { Text("Negara") }, singleLine = true, modifier = Modifier.weight(1.4f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = quotaLabel, onValueChange = { quotaLabel = it.take(40) }, label = { Text("Kuota (20 GB)") }, singleLine = true, modifier = Modifier.weight(1.2f))
                        OutlinedTextField(
                            value = validityDaysStr,
                            onValueChange = { validityDaysStr = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Hari Aktif") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(0.8f)
                        )
                    }
                    OutlinedTextField(value = operatorNames, onValueChange = { operatorNames = it.take(80) }, label = { Text("Operator Jaringan") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Tampilkan di Unggulan", fontSize = 12.sp)
                    Switch(checked = isFeatured, onCheckedChange = { isFeatured = it })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Produk Aktif Dijual", fontSize = 12.sp)
                    Switch(checked = active, onCheckedChange = { active = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val price = priceStr.toLongOrNull() ?: 0L
                    val compare = compareStr.toLongOrNull() ?: 0L
                    val discPct = if (compare > price && compare > 0L) {
                        (((compare - price).toDouble() / compare.toDouble()) * 100.0).toInt().coerceIn(0, 95)
                    } else 0
                    val prodType = if (category == StoreCategory.ROAMING) StoreProductType.DIGITAL_ROAMING else StoreProductType.PHYSICAL
                    onSave(
                        initial.copy(
                            sku = sku.ifBlank { initial.id.uppercase() },
                            title = title.ifBlank { "Produk Safar" },
                            subtitle = subtitle,
                            description = description,
                            category = category,
                            productType = prodType,
                            priceIdr = price,
                            compareAtPriceIdr = compare,
                            discountPercent = discPct,
                            stock = stockStr.toIntOrNull() ?: 0,
                            imageKey = when (category) {
                                StoreCategory.ROAMING -> "roaming"
                                StoreCategory.OLEH_OLEH -> "ajwa"
                                StoreCategory.PERLENGKAPAN -> "ihram"
                            },
                            countryCode = if (category == StoreCategory.ROAMING) countryCode else "",
                            countryName = if (category == StoreCategory.ROAMING) countryName else "",
                            quotaLabel = if (category == StoreCategory.ROAMING) quotaLabel else "",
                            validityDays = if (category == StoreCategory.ROAMING) (validityDaysStr.toIntOrNull() ?: 0) else 0,
                            operatorNames = if (category == StoreCategory.ROAMING) operatorNames else "",
                            roamingType = if (category == StoreCategory.ROAMING) "ESIM" else "",
                            variantOptions = variantsStr.split(",").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("Standar") },
                            isFeatured = isFeatured,
                            active = active
                        )
                    )
                },
                enabled = !isBusy && title.isNotBlank()
            ) {
                Text("Simpan Produk")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        }
    )
}

@Composable
private fun DiscountEditorDialog(
    initial: StoreDiscount,
    isNew: Boolean,
    isBusy: Boolean,
    onSave: (StoreDiscount) -> Unit,
    onDismiss: () -> Unit
) {
    var code by remember { mutableStateOf(initial.code) }
    var title by remember { mutableStateOf(initial.title) }
    var discountType by remember { mutableStateOf(initial.discountType) }
    var valueStr by remember { mutableStateOf(initial.discountValue.toString()) }
    var minSubtotalStr by remember { mutableStateOf(initial.minSubtotalIdr.toString()) }
    var maxDiscStr by remember { mutableStateOf(initial.maxDiscountIdr.toString()) }
    var categoryScope by remember { mutableStateOf(initial.appliesToCategory) }
    var active by remember { mutableStateOf(initial.active) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (isNew) "Buat Kode Promo Baru" else "Edit Promo ${initial.code}",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase().replace(Regex("[^A-Z0-9_-]"), "").take(32) },
                    enabled = isNew,
                    label = { Text("Kode Promo (A-Z, 0-9)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(value = title, onValueChange = { title = it.take(100) }, label = { Text("Judul Promo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StoreDiscountType.entries.forEach { t ->
                        val sel = discountType == t
                        Surface(
                            onClick = { discountType = t },
                            shape = RoundedCornerShape(8.dp),
                            color = if (sel) Color(0xFF047857) else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, if (sel) Color.Transparent else MaterialTheme.colorScheme.outline)
                        ) {
                            Text(
                                text = if (t == StoreDiscountType.PERCENT) "Persen (%)" else "Nominal (Rp)",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (sel) Color.White else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = valueStr,
                    onValueChange = { valueStr = it.filter { ch -> ch.isDigit() } },
                    label = { Text(if (discountType == StoreDiscountType.PERCENT) "Nilai Diskon (%)" else "Nominal Diskon (Rp)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = minSubtotalStr,
                        onValueChange = { minSubtotalStr = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Min. Belanja") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxDiscStr,
                        onValueChange = { maxDiscStr = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Maks. Potongan") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text("Kategori Berlaku:", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("ALL", "PERLENGKAPAN", "OLEH_OLEH", "ROAMING").forEach { sc ->
                        val sel = categoryScope == sc
                        Surface(
                            onClick = { categoryScope = sc },
                            shape = RoundedCornerShape(8.dp),
                            color = if (sel) Color(0xFFD97706) else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, if (sel) Color.Transparent else MaterialTheme.colorScheme.outline)
                        ) {
                            Text(
                                text = sc,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (sel) Color.White else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Kode Promo Aktif", fontSize = 12.sp)
                    Switch(checked = active, onCheckedChange = { active = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            id = code,
                            code = code,
                            title = title.ifBlank { "Promo $code" },
                            discountType = discountType,
                            discountValue = (valueStr.toLongOrNull() ?: 10L).coerceAtLeast(1L),
                            minSubtotalIdr = minSubtotalStr.toLongOrNull() ?: 0L,
                            maxDiscountIdr = maxDiscStr.toLongOrNull() ?: 0L,
                            appliesToCategory = categoryScope,
                            active = active
                        )
                    )
                },
                enabled = !isBusy && code.length >= 3
            ) {
                Text("Simpan Diskon")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        }
    )
}
