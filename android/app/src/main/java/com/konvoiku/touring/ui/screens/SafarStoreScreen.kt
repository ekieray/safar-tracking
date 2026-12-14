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
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Mosque
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konvoiku.touring.model.StoreCartItem
import com.konvoiku.touring.model.StoreCategory
import com.konvoiku.touring.model.StoreDiscount
import com.konvoiku.touring.model.StoreOrder
import com.konvoiku.touring.model.StoreOrderStatus
import com.konvoiku.touring.model.StoreProduct
import com.konvoiku.touring.model.StoreProductType
import com.konvoiku.touring.model.StoreSettings
import com.konvoiku.touring.model.StoreShippingCourier
import com.konvoiku.touring.model.StoreStarterCatalog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SafarStoreScreen(
    products: List<StoreProduct>,
    productsLoaded: Boolean,
    discounts: List<StoreDiscount>,
    settings: StoreSettings,
    myOrders: List<StoreOrder>,
    cartItems: List<StoreCartItem>,
    appliedPromoCode: String,
    defaultBuyerName: String,
    defaultBuyerPhone: String,
    isBusy: Boolean,
    feedbackMessage: String?,
    errorMessage: String?,
    onClearMessages: () -> Unit,
    onAddToCart: (product: StoreProduct, variant: String, quantity: Int) -> Unit,
    onUpdateCartQty: (productId: String, variant: String, delta: Int) -> Unit,
    onRemoveFromCart: (productId: String, variant: String) -> Unit,
    onApplyPromoCode: (String) -> Unit,
    onSubmitOrder: (
        buyerName: String,
        buyerPhone: String,
        shippingCourier: StoreShippingCourier,
        shippingAddress: String,
        roamingTargetNumber: String,
        paymentMethod: String,
        buyerNote: String,
        onSuccess: () -> Unit
    ) -> Unit,
    onSubmitPaymentProof: (orderId: String, paymentMethod: String, paymentProofNote: String) -> Unit,
    onCancelOrder: (orderId: String, reason: String) -> Unit,
    onConfirmOrderCompleted: (orderId: String) -> Unit,
    onBack: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var activeTab by remember { mutableStateOf(0) } // 0 = Katalog, 1 = Pesanan Saya
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<StoreCategory?>(null) }
    var selectedCountry by remember { mutableStateOf("ALL") }
    var detailProduct by remember { mutableStateOf<StoreProduct?>(null) }
    var showCartModal by remember { mutableStateOf(false) }
    var paymentOrderDialog by remember { mutableStateOf<StoreOrder?>(null) }

    val catalogProducts = remember(products, productsLoaded) {
        val source = if (products.isNotEmpty()) products else StoreStarterCatalog.starterProducts()
        source.filter { it.active }
    }
    val activePromos = remember(discounts) {
        val source = if (discounts.isNotEmpty()) discounts else StoreStarterCatalog.starterDiscounts()
        val now = System.currentTimeMillis()
        source.filter { it.active && (it.validUntilMs == 0L || it.validUntilMs >= now) }
    }

    val filteredProducts = remember(catalogProducts, searchQuery, selectedCategory, selectedCountry) {
        val q = searchQuery.trim().lowercase()
        catalogProducts.filter { p ->
            val matchCat = selectedCategory == null || p.category == selectedCategory
            val matchCountry = selectedCountry == "ALL" ||
                (p.category == StoreCategory.ROAMING && p.countryCode.equals(selectedCountry, ignoreCase = true))
            val matchQuery = q.isEmpty() ||
                p.title.lowercase().contains(q) ||
                p.subtitle.lowercase().contains(q) ||
                p.countryName.lowercase().contains(q) ||
                p.operatorNames.lowercase().contains(q) ||
                p.sku.lowercase().contains(q)
            matchCat && matchCountry && matchQuery
        }
    }

    val totalCartCount = cartItems.sumOf { it.quantity }
    val cartSubtotal = cartItems.sumOf { it.product.priceIdr * it.quantity }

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
                            text = "Toko Safar & Roaming",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Oleh-oleh, Perlengkapan Ibadah & Kuota Luar Negeri",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showCartModal = true }) {
                        BadgedBox(
                            badge = {
                                if (totalCartCount > 0) {
                                    Badge(
                                        containerColor = Color(0xFFD97706),
                                        contentColor = Color.White
                                    ) {
                                        Text("$totalCartCount", fontSize = 10.sp)
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ShoppingCart,
                                contentDescription = "Keranjang Belanja",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            if (activeTab == 0 && totalCartCount > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 4.dp,
                    shadowElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "$totalCartCount item di keranjang",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = StoreStarterCatalog.formatIdr(cartSubtotal),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF047857)
                            )
                        }
                        Button(
                            onClick = { showCartModal = true },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF047857),
                                contentColor = Color.White
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ShoppingBag,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Checkout", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                ) {
                    Text("Belanja Katalog", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                SegmentedButton(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                ) {
                    Text("Pesanan Saya (${myOrders.size})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            if (!settings.storeOpen) {
                Surface(
                    color = Color(0xFFFEF3C7),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = Color(0xFFB45309),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Toko sedang tutup sementara untuk pembaruan stok. Katalog tetap dapat dilihat.",
                            fontSize = 12.sp,
                            color = Color(0xFF92400E)
                        )
                    }
                }
            }

            if (!feedbackMessage.isNullOrBlank()) {
                Surface(
                    color = Color(0xFFECFDF5),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = Color(0xFF047857),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(feedbackMessage, fontSize = 12.sp, color = Color(0xFF065F46))
                        }
                        IconButton(onClick = onClearMessages, modifier = Modifier.size(24.dp)) {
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
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = Color(0xFFDC2626),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(errorMessage, fontSize = 12.sp, color = Color(0xFF991B1B))
                        }
                        IconButton(onClick = onClearMessages, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Tutup", modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }

            if (activeTab == 0) {
                // Hero Store Banner
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            brush = Brush.linearGradient(
                                colors = listOf(Color(0xFF064E3B), Color(0xFF047857), Color(0xFF0D9488))
                            ),
                            shape = RoundedCornerShape(20.dp)
                        )
                        .padding(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                color = Color(0xFFF59E0B),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "TOKO SAFAR RESMI",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color(0xFF451A03),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            if (settings.freeShippingThresholdIdr > 0L) {
                                Surface(
                                    color = Color.White.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "Gratis Ongkir >= ${StoreStarterCatalog.formatIdr(settings.freeShippingThresholdIdr)}",
                                        fontSize = 10.sp,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = settings.storeHeadline,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${catalogProducts.size} produk tersedia · Kuota Roaming Arab Saudi, Turki, UEA, Mesir & Global aktif instan.",
                            color = Color(0xFFD1FAE5),
                            fontSize = 11.sp
                        )
                    }
                }

                // Promo Strip
                if (activePromos.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        activePromos.forEach { promo ->
                            val isApplied = appliedPromoCode.equals(promo.code, ignoreCase = true)
                            Surface(
                                onClick = {
                                    clipboard.setText(AnnotatedString(promo.code))
                                    if (cartItems.isNotEmpty()) {
                                        onApplyPromoCode(promo.code)
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isApplied) Color(0xFFECFDF5) else Color(0xFFFFFBEB),
                                border = BorderStroke(
                                    1.dp,
                                    if (isApplied) Color(0xFF10B981) else Color(0xFFF59E0B)
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ConfirmationNumber,
                                        contentDescription = null,
                                        tint = if (isApplied) Color(0xFF047857) else Color(0xFFB45309),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Column {
                                        Text(
                                            text = promo.code,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (isApplied) Color(0xFF065F46) else Color(0xFF92400E)
                                        )
                                        Text(
                                            text = promo.title,
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Search Bar
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Cari kain ihram, kurma ajwa, eSIM Arab Saudi, Turki...", fontSize = 12.sp) },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Hapus", modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )

                // Category Filters
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StoreFilterTab(
                        label = "Semua (${catalogProducts.size})",
                        selected = selectedCategory == null,
                        onClick = {
                            selectedCategory = null
                            selectedCountry = "ALL"
                        }
                    )
                    StoreCategory.entries.forEach { cat ->
                        val count = catalogProducts.count { it.category == cat }
                        StoreFilterTab(
                            label = "${cat.label} ($count)",
                            selected = selectedCategory == cat,
                            onClick = {
                                selectedCategory = cat
                                if (cat != StoreCategory.ROAMING) selectedCountry = "ALL"
                            }
                        )
                    }
                }

                // Country Sub-filter for Roaming
                if (selectedCategory == StoreCategory.ROAMING) {
                    val countries = listOf(
                        "ALL" to "Semua Negara",
                        "SA" to "Arab Saudi",
                        "AE" to "UEA & Qatar",
                        "TR" to "Turki + Saudi",
                        "MY" to "Malaysia & SG",
                        "EG" to "Mesir",
                        "GL" to "Global 120+"
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        countries.forEach { (code, name) ->
                            StoreFilterTab(
                                label = name,
                                selected = selectedCountry == code,
                                onClick = { selectedCountry = code },
                                isSecondary = true
                            )
                        }
                    }
                }

                // Product List
                if (filteredProducts.isEmpty()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Storefront,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(32.dp)
                            )
                            Text("Produk tidak ditemukan", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(
                                "Ubah kata kunci pencarian atau pilih kategori lain.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    filteredProducts.forEach { product ->
                        StoreProductCard(
                            product = product,
                            storeOpen = settings.storeOpen,
                            onOpenDetail = { detailProduct = product },
                            onQuickAdd = {
                                val defVar = product.variantOptions.firstOrNull() ?: "Standar"
                                onAddToCart(product, defVar, 1)
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(72.dp))
            } else {
                // Tab 1: Pesanan Saya
                if (myOrders.isEmpty()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ReceiptLong,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "Belum Ada Pesanan",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Pesan perlengkapan ihram, oleh-oleh kurma Ajwa, atau kuota roaming Arab Saudi untuk perjalanan Anda.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = { activeTab = 0 },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Belanja Sekarang", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                } else {
                    myOrders.forEach { order ->
                        BuyerOrderCard(
                            order = order,
                            settings = settings,
                            isBusy = isBusy,
                            onCopyText = { text -> clipboard.setText(AnnotatedString(text)) },
                            onOpenPaymentDialog = { paymentOrderDialog = order },
                            onCancelOrder = { onCancelOrder(order.id, "Dibatalkan oleh pembeli") },
                            onConfirmCompleted = { onConfirmOrderCompleted(order.id) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }

    // Product Detail Dialog
    val activeDetail = detailProduct
    if (activeDetail != null) {
        var selectedVariant by remember(activeDetail.id) {
            mutableStateOf(activeDetail.variantOptions.firstOrNull() ?: "Standar")
        }
        var qty by remember(activeDetail.id) { mutableStateOf(1) }
        AlertDialog(
            onDismissRequest = { detailProduct = null },
            title = {
                Text(
                    text = activeDetail.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "${activeDetail.category.label} · SKU ${activeDetail.sku}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = activeDetail.description.ifBlank { activeDetail.subtitle },
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                    if (activeDetail.productType == StoreProductType.DIGITAL_ROAMING) {
                        Surface(
                            color = Color(0xFFECFDF5),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Spesifikasi Roaming: ${activeDetail.countryName}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF065F46)
                                )
                                Text(
                                    text = "Kuota: ${activeDetail.quotaLabel} · Masa Aktif: ${activeDetail.validityDays} Hari",
                                    fontSize = 11.sp,
                                    color = Color(0xFF047857)
                                )
                                if (activeDetail.operatorNames.isNotBlank()) {
                                    Text(
                                        text = "Jaringan: ${activeDetail.operatorNames}",
                                        fontSize = 11.sp,
                                        color = Color(0xFF047857)
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = StoreStarterCatalog.formatIdr(activeDetail.priceIdr),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF047857)
                        )
                        if (activeDetail.compareAtPriceIdr > activeDetail.priceIdr) {
                            Text(
                                text = StoreStarterCatalog.formatIdr(activeDetail.compareAtPriceIdr),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textDecoration = TextDecoration.LineThrough
                            )
                        }
                    }

                    if (activeDetail.variantOptions.isNotEmpty()) {
                        Text("Pilih Varian:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            activeDetail.variantOptions.forEach { variant ->
                                StoreFilterTab(
                                    label = variant,
                                    selected = selectedVariant == variant,
                                    onClick = { selectedVariant = variant }
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Jumlah (Stok ${activeDetail.stock}):", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { if (qty > 1) qty -= 1 },
                                enabled = qty > 1
                            ) {
                                Icon(Icons.Rounded.Remove, contentDescription = "Kurang")
                            }
                            Text("$qty", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            IconButton(
                                onClick = { if (qty < activeDetail.stock.coerceAtLeast(1)) qty += 1 },
                                enabled = qty < activeDetail.stock
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Tambah")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddToCart(activeDetail, selectedVariant, qty)
                        detailProduct = null
                    },
                    enabled = settings.storeOpen && activeDetail.stock > 0
                ) {
                    Text("+ Keranjang")
                }
            },
            dismissButton = {
                TextButton(onClick = { detailProduct = null }) {
                    Text("Tutup")
                }
            }
        )
    }

    // Cart & Checkout Modal Dialog
    if (showCartModal) {
        CartCheckoutDialog(
            cartItems = cartItems,
            discounts = activePromos,
            appliedPromoCode = appliedPromoCode,
            settings = settings,
            defaultBuyerName = defaultBuyerName,
            defaultBuyerPhone = defaultBuyerPhone,
            isBusy = isBusy,
            errorMessage = errorMessage,
            onUpdateQty = onUpdateCartQty,
            onRemoveItem = onRemoveFromCart,
            onApplyPromo = onApplyPromoCode,
            onSubmitOrder = { bName, bPhone, courier, addr, roamTarget, payMethod, note ->
                onSubmitOrder(bName, bPhone, courier, addr, roamTarget, payMethod, note) {
                    showCartModal = false
                    activeTab = 1
                }
            },
            onDismiss = { showCartModal = false }
        )
    }

    // Payment Proof Dialog
    val payOrder = paymentOrderDialog
    if (payOrder != null) {
        var payMethod by remember(payOrder.id) {
            mutableStateOf(payOrder.paymentMethod.ifBlank { "Transfer Bank BSI" })
        }
        var proofNote by remember(payOrder.id) {
            mutableStateOf(payOrder.paymentProofNote)
        }
        AlertDialog(
            onDismissRequest = { paymentOrderDialog = null },
            title = {
                Text("Konfirmasi Pembayaran ${payOrder.orderCode}", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = Color(0xFFECFDF5),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Total Tagihan: ${StoreStarterCatalog.formatIdr(payOrder.totalIdr)}",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp,
                                color = Color(0xFF065F46)
                            )
                            Text(
                                text = settings.paymentInstructions,
                                fontSize = 11.sp,
                                color = Color(0xFF047857),
                                lineHeight = 15.sp
                            )
                        }
                    }
                    OutlinedTextField(
                        value = payMethod,
                        onValueChange = { payMethod = it.take(60) },
                        label = { Text("Metode Pembayaran") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = proofNote,
                        onValueChange = { proofNote = it.take(240) },
                        label = { Text("Bukti / Nama Pengirim / Ref Transfer") },
                        placeholder = { Text("Contoh: Transfer BSI a.n Ahmad Fauzi Rp 245.000 jam 14:10") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSubmitPaymentProof(payOrder.id, payMethod, proofNote)
                        paymentOrderDialog = null
                    },
                    enabled = !isBusy && proofNote.trim().isNotEmpty()
                ) {
                    Text("Kirim Konfirmasi")
                }
            },
            dismissButton = {
                TextButton(onClick = { paymentOrderDialog = null }) {
                    Text("Batal")
                }
            }
        )
    }
}

@Composable
private fun StoreFilterTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    isSecondary: Boolean = false
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = when {
            selected && isSecondary -> Color(0xFFD97706)
            selected -> Color(0xFF047857)
            else -> MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            1.dp,
            if (selected) Color.Transparent else MaterialTheme.colorScheme.outline
        )
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun StoreProductCard(
    product: StoreProduct,
    storeOpen: Boolean,
    onOpenDetail: () -> Unit,
    onQuickAdd: () -> Unit
) {
    val isRoaming = product.productType == StoreProductType.DIGITAL_ROAMING
    val categoryIcon: ImageVector = when (product.category) {
        StoreCategory.ROAMING -> Icons.Rounded.Wifi
        StoreCategory.OLEH_OLEH -> Icons.Rounded.CardGiftcard
        StoreCategory.PERLENGKAPAN -> Icons.Rounded.Mosque
    }
    val accentBg = when (product.category) {
        StoreCategory.ROAMING -> Color(0xFF0F766E)
        StoreCategory.OLEH_OLEH -> Color(0xFFB45309)
        StoreCategory.PERLENGKAPAN -> Color(0xFF047857)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetail),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .background(accentBg.copy(alpha = 0.12f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = categoryIcon,
                        contentDescription = null,
                        tint = accentBg,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = accentBg.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = product.category.label,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = accentBg,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        if (product.discountPercent > 0) {
                            Surface(
                                color = Color(0xFFFEE2E2),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "-${product.discountPercent}%",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color(0xFFDC2626),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (isRoaming && product.countryCode.isNotBlank()) {
                            Surface(
                                color = Color(0xFFE0F2FE),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "${product.countryCode} · ${product.validityDays}h",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF0369A1),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = product.title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (product.subtitle.isNotBlank()) {
                        Text(
                            text = product.subtitle,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (isRoaming && (product.quotaLabel.isNotBlank() || product.operatorNames.isNotBlank())) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Public,
                                contentDescription = null,
                                tint = Color(0xFF0F766E),
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = listOf(product.quotaLabel, product.operatorNames)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" · "),
                                fontSize = 11.sp,
                                color = Color(0xFF0F766E),
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = StoreStarterCatalog.formatIdr(product.priceIdr),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF047857)
                        )
                        if (product.compareAtPriceIdr > product.priceIdr) {
                            Text(
                                text = StoreStarterCatalog.formatIdr(product.compareAtPriceIdr),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textDecoration = TextDecoration.LineThrough
                            )
                        }
                    }
                    Text(
                        text = if (product.stock > 0) "Stok tersedia: ${product.stock}" else "Stok Habis",
                        fontSize = 10.sp,
                        color = if (product.stock > 0) MaterialTheme.colorScheme.onSurfaceVariant else Color(0xFFDC2626)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = onOpenDetail,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Detail", fontSize = 11.sp)
                    }
                    Button(
                        onClick = onQuickAdd,
                        enabled = storeOpen && product.stock > 0,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF047857),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Beli", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun CartCheckoutDialog(
    cartItems: List<StoreCartItem>,
    discounts: List<StoreDiscount>,
    appliedPromoCode: String,
    settings: StoreSettings,
    defaultBuyerName: String,
    defaultBuyerPhone: String,
    isBusy: Boolean,
    errorMessage: String?,
    onUpdateQty: (productId: String, variant: String, delta: Int) -> Unit,
    onRemoveItem: (productId: String, variant: String) -> Unit,
    onApplyPromo: (String) -> Unit,
    onSubmitOrder: (
        buyerName: String,
        buyerPhone: String,
        shippingCourier: StoreShippingCourier,
        shippingAddress: String,
        roamingTargetNumber: String,
        paymentMethod: String,
        buyerNote: String
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var buyerName by remember(defaultBuyerName) { mutableStateOf(defaultBuyerName) }
    var buyerPhone by remember(defaultBuyerPhone) { mutableStateOf(defaultBuyerPhone) }
    var selectedCourier by remember { mutableStateOf(StoreShippingCourier.JNE) }
    var shippingAddress by remember { mutableStateOf("") }
    var roamingTargetNumber by remember(defaultBuyerPhone) { mutableStateOf(defaultBuyerPhone) }
    var paymentMethod by remember { mutableStateOf("Transfer Bank BSI") }
    var buyerNote by remember { mutableStateOf("") }
    var promoInput by remember(appliedPromoCode) { mutableStateOf(appliedPromoCode) }

    val hasPhysical = cartItems.any { it.product.productType == StoreProductType.PHYSICAL }
    val hasRoaming = cartItems.any { it.product.productType == StoreProductType.DIGITAL_ROAMING }
    val subtotalIdr = cartItems.sumOf { it.product.priceIdr * it.quantity }
    val appliedDiscountObj = if (appliedPromoCode.isNotBlank()) {
        discounts.firstOrNull { it.code.equals(appliedPromoCode, ignoreCase = true) }
    } else null
    val promoEval = if (appliedDiscountObj != null) {
        StoreStarterCatalog.evaluatePromoDiscount(cartItems, appliedDiscountObj)
    } else null
    val discountAmountIdr = if (promoEval?.valid == true) promoEval.discountAmountIdr else 0L
    val isFreeShipping = hasPhysical && settings.freeShippingThresholdIdr > 0L && subtotalIdr >= settings.freeShippingThresholdIdr
    val shippingCostIdr = when {
        hasPhysical && isFreeShipping -> 0L
        hasPhysical -> selectedCourier.rateFrom(settings)
        else -> settings.roamingInstantFeeIdr
    }
    val totalIdr = (subtotalIdr - discountAmountIdr + shippingCostIdr).coerceAtLeast(0L)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.ShoppingCart, contentDescription = null, tint = Color(0xFF047857))
                Text("Keranjang & Checkout", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (cartItems.isEmpty()) {
                    Text(
                        text = "Keranjang belanja Anda masih kosong.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    cartItems.forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.product.title,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${item.selectedVariant} · ${StoreStarterCatalog.formatIdr(item.product.priceIdr)}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { onUpdateQty(item.product.id, item.selectedVariant, -1) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Rounded.Remove, contentDescription = "Kurang", modifier = Modifier.size(16.dp))
                                    }
                                    Text("${item.quantity}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    IconButton(
                                        onClick = { onUpdateQty(item.product.id, item.selectedVariant, 1) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Rounded.Add, contentDescription = "Tambah", modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(
                                        onClick = { onRemoveItem(item.product.id, item.selectedVariant) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Delete,
                                            contentDescription = "Hapus",
                                            tint = Color(0xFFDC2626),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Promo Code Section
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = promoInput,
                            onValueChange = { promoInput = it.uppercase().take(32) },
                            label = { Text("Kode Promo / Voucher", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        )
                        Button(
                            onClick = { onApplyPromo(promoInput) },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Pakai", fontSize = 12.sp)
                        }
                    }

                    HorizontalDivider()

                    OutlinedTextField(
                        value = buyerName,
                        onValueChange = { buyerName = it.take(80) },
                        label = { Text("Nama Penerima / Pemesan") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = buyerPhone,
                        onValueChange = { buyerPhone = it.take(32) },
                        label = { Text("No. WhatsApp / HP Aktif") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (hasRoaming) {
                        OutlinedTextField(
                            value = roamingTargetNumber,
                            onValueChange = { roamingTargetNumber = it.take(40) },
                            label = { Text("Nomor HP Inject / WA Kirim QR eSIM") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (hasPhysical) {
                        Text("Pilih Kurir Pengiriman:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StoreShippingCourier.entries.forEach { courier ->
                                val rate = if (isFreeShipping) 0L else courier.rateFrom(settings)
                                StoreFilterTab(
                                    label = "${courier.name} (${if (rate == 0L) "GRATIS" else StoreStarterCatalog.formatIdr(rate)})",
                                    selected = selectedCourier == courier,
                                    onClick = { selectedCourier = courier }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = shippingAddress,
                            onValueChange = { shippingAddress = it.take(300) },
                            label = { Text("Alamat Lengkap Pengiriman / Hotel") },
                            minLines = 2,
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Text("Metode Pembayaran:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("Transfer Bank BSI", "QRIS SafarPay", "Koordinator Rombongan").forEach { method ->
                            StoreFilterTab(
                                label = method,
                                selected = paymentMethod == method,
                                onClick = { paymentMethod = method },
                                isSecondary = true
                            )
                        }
                    }

                    OutlinedTextField(
                        value = buyerNote,
                        onValueChange = { buyerNote = it.take(240) },
                        label = { Text("Catatan Pesanan (opsional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Surface(
                        color = Color(0xFFECFDF5),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            SummaryLine("Subtotal", StoreStarterCatalog.formatIdr(subtotalIdr))
                            if (discountAmountIdr > 0L) {
                                SummaryLine("Diskon ($appliedPromoCode)", "-${StoreStarterCatalog.formatIdr(discountAmountIdr)}", Color(0xFFDC2626))
                            }
                            SummaryLine(
                                label = if (hasPhysical) "Ongkos Kirim (${selectedCourier.name})" else "Biaya Layanan Digital",
                                value = if (shippingCostIdr == 0L) "GRATIS" else StoreStarterCatalog.formatIdr(shippingCostIdr)
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            SummaryLine(
                                label = "Total Pembayaran",
                                value = StoreStarterCatalog.formatIdr(totalIdr),
                                valueColor = Color(0xFF065F46),
                                isBold = true
                            )
                        }
                    }

                    if (!errorMessage.isNullOrBlank()) {
                        Text(errorMessage, fontSize = 11.sp, color = Color(0xFFDC2626))
                    }
                }
            }
        },
        confirmButton = {
            if (cartItems.isNotEmpty()) {
                Button(
                    onClick = {
                        onSubmitOrder(
                            buyerName,
                            buyerPhone,
                            selectedCourier,
                            shippingAddress,
                            roamingTargetNumber,
                            paymentMethod,
                            buyerNote
                        )
                    },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF047857),
                        contentColor = Color.White
                    )
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text("Buat Pesanan", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Tutup")
            }
        }
    )
}

@Composable
private fun SummaryLine(
    label: String,
    value: String,
    valueColor: Color = Color(0xFF1F2937),
    isBold: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            fontSize = if (isBold) 13.sp else 11.sp,
            fontWeight = if (isBold) FontWeight.Bold else FontWeight.Medium,
            color = if (isBold) Color(0xFF065F46) else Color(0xFF475569)
        )
        Text(
            text = value,
            fontSize = if (isBold) 14.sp else 11.sp,
            fontWeight = if (isBold) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = valueColor
        )
    }
}

@Composable
private fun BuyerOrderCard(
    order: StoreOrder,
    settings: StoreSettings,
    isBusy: Boolean,
    onCopyText: (String) -> Unit,
    onOpenPaymentDialog: () -> Unit,
    onCancelOrder: () -> Unit,
    onConfirmCompleted: () -> Unit
) {
    val statusColor = when (order.orderStatus) {
        StoreOrderStatus.PENDING_PAYMENT -> Color(0xFFD97706)
        StoreOrderStatus.PAID -> Color(0xFF0284C7)
        StoreOrderStatus.PROCESSING -> Color(0xFF4F46E5)
        StoreOrderStatus.SHIPPED, StoreOrderStatus.ACTIVATED -> Color(0xFF0D9488)
        StoreOrderStatus.COMPLETED -> Color(0xFF15803D)
        StoreOrderStatus.CANCELED -> Color(0xFFDC2626)
    }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(order.orderCode, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                    Text(order.createdAtLabel, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(
                    color = statusColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = order.orderStatus.label,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

            order.items.forEach { item ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${item.quantity}x ${item.title} (${item.selectedVariant})",
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = StoreStarterCatalog.formatIdr(item.lineTotalIdr),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (order.trackingNumber.isNotBlank()) {
                Surface(
                    color = Color(0xFFF0FDF4),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Resi Pengiriman (${order.shippingCourier})",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF065F46)
                            )
                            Text(
                                text = order.trackingNumber,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF047857)
                            )
                        }
                        IconButton(onClick = { onCopyText(order.trackingNumber) }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Salin Resi", tint = Color(0xFF047857), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            if (order.roamingActivationCode.isNotBlank()) {
                Surface(
                    color = Color(0xFFECFDF5),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color(0xFF6EE7B7)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Kode Aktivasi eSIM / Roaming",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF065F46)
                            )
                            Text(
                                text = order.roamingActivationCode,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF047857)
                            )
                            if (order.roamingActivationNote.isNotBlank()) {
                                Text(order.roamingActivationNote, fontSize = 10.sp, color = Color(0xFF047857))
                            }
                        }
                        IconButton(onClick = { onCopyText(order.roamingActivationCode) }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Salin Kode Roaming", tint = Color(0xFF047857), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Total Bayar", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = StoreStarterCatalog.formatIdr(order.totalIdr),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF047857)
                )
            }

            if (order.orderStatus == StoreOrderStatus.PENDING_PAYMENT) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancelOrder,
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Batalkan", fontSize = 11.sp, color = Color(0xFFDC2626))
                    }
                    Button(
                        onClick = onOpenPaymentDialog,
                        enabled = !isBusy,
                        modifier = Modifier.weight(1.6f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857))
                    ) {
                        Icon(Icons.Rounded.Payments, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (order.paymentProofNote.isBlank()) "Kirim Bukti Bayar" else "Perbarui Bukti",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else if (order.orderStatus == StoreOrderStatus.SHIPPED || order.orderStatus == StoreOrderStatus.ACTIVATED) {
                Button(
                    onClick = onConfirmCompleted,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D))
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Konfirmasi Pesanan Diterima / Selesai", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
