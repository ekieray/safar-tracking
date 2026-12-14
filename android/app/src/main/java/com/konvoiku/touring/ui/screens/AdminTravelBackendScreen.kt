package com.konvoiku.touring.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Work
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konvoiku.touring.data.FirestoreConvoyRepository
import com.konvoiku.touring.model.AdminRoomOverview
import com.konvoiku.touring.model.AdminUserSummary
import com.konvoiku.touring.model.GlobalAppConfig
import com.konvoiku.touring.model.MyStaffAccessState
import com.konvoiku.touring.model.PlanTier
import com.konvoiku.touring.model.ResolvedStaffRole
import com.konvoiku.touring.model.StoreDiscount
import com.konvoiku.touring.model.StoreOrder
import com.konvoiku.touring.model.StoreOrderStatus
import com.konvoiku.touring.model.StoreProduct
import com.konvoiku.touring.model.StoreSettings
import com.konvoiku.touring.model.SubscriptionPlanCatalog
import com.konvoiku.touring.model.UmrahBooking
import com.konvoiku.touring.model.UmrahPackage
import com.konvoiku.touring.model.UserPresenceInfo
import com.konvoiku.touring.model.UserSubscription
import com.konvoiku.touring.ui.components.AdminStoreBackendSection
import com.konvoiku.touring.ui.components.AdminUmrahBackendPanel
import com.konvoiku.touring.ui.components.ConvoyAvatar
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private tailrec fun Context.findTravelActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findTravelActivity()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AdminTravelBackendScreen(
    isTravelAdminActive: Boolean,
    staffAccess: MyStaffAccessState,
    authUserEmail: String,
    isCloudConnected: Boolean = true,
    isAuthLoading: Boolean = false,
    authError: String? = null,
    authInfoMessage: String? = null,
    isMonitoringLoading: Boolean = false,
    globalConfig: GlobalAppConfig,
    presenceList: List<UserPresenceInfo>,
    rooms: List<AdminRoomOverview>,
    users: List<AdminUserSummary>,
    monitorError: String?,
    isSavingConfig: Boolean,
    configFeedback: String?,
    subscriptionsByUid: Map<String, UserSubscription> = emptyMap(),
    savingSubscriptionUid: String? = null,
    onAssignSubscription: (targetUid: String, planTier: PlanTier, durationDays: Int) -> Unit = { _, _, _ -> },
    onGoogleSignIn: (Activity?) -> Unit = {},
    onOpenGoogleBrowserSync: () -> Unit = {},
    onStartMonitoring: () -> Unit,
    onStopMonitoring: () -> Unit,
    onSaveGlobalConfig: (GlobalAppConfig) -> Unit,
    onToggleRoomStatus: (roomId: String, currentStatus: String) -> Unit,
    onResolveRoomSos: (roomId: String) -> Unit,
    onRemoveRoomMember: (roomId: String, memberUid: String) -> Unit,
    storeProducts: List<StoreProduct> = emptyList(),
    storeDiscounts: List<StoreDiscount> = emptyList(),
    storeOrders: List<StoreOrder> = emptyList(),
    storeSettings: StoreSettings = StoreSettings(),
    isStoreBusy: Boolean = false,
    storeFeedback: String? = null,
    storeError: String? = null,
    onClearStoreMessages: () -> Unit = {},
    onSeedStarterCatalog: () -> Unit = {},
    onSaveStoreProduct: (product: StoreProduct, isNew: Boolean) -> Unit = { _, _ -> },
    onDeleteStoreProduct: (productId: String) -> Unit = {},
    onSaveStoreDiscount: (discount: StoreDiscount, isNew: Boolean) -> Unit = { _, _ -> },
    onDeleteStoreDiscount: (code: String) -> Unit = {},
    onSaveStoreSettings: (settings: StoreSettings) -> Unit = {},
    onUpdateStoreOrderFulfillment: (
        orderId: String,
        orderStatus: StoreOrderStatus,
        shippingCourier: String?,
        trackingNumber: String?,
        roamingActivationCode: String?,
        roamingActivationNote: String?,
        adminNotes: String?
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    umrahPackages: List<UmrahPackage> = emptyList(),
    adminUmrahBookings: List<UmrahBooking> = emptyList(),
    isUmrahBusy: Boolean = false,
    umrahFeedback: String? = null,
    umrahError: String? = null,
    onClearUmrahMessages: () -> Unit = {},
    onSeedUmrahPackages: () -> Unit = {},
    onSaveUmrahPackage: (pkg: UmrahPackage, isNew: Boolean) -> Unit = { _, _ -> },
    onDeleteUmrahPackage: (packageId: String) -> Unit = {},
    onAdminUpdateUmrahBooking: (booking: UmrahBooking) -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val perms = staffAccess.permissions
    val canAccess = isTravelAdminActive &&
        (staffAccess.role == ResolvedStaffRole.ADMIN_TRAVEL ||
            staffAccess.role == ResolvedStaffRole.CO_SUPER_ADMIN ||
            staffAccess.role == ResolvedStaffRole.SUPER_ADMIN)

    DisposableEffect(canAccess, perms) {
        if (canAccess) {
            onStartMonitoring()
        }
        onDispose {
            onStopMonitoring()
        }
    }

    val availableTabs = remember(perms) {
        buildList {
            if (perms.convoyMonitor) add("monitoring" to "Pantau")
            if (perms.umrahBookings || perms.umrahPackages) {
                add("umrah" to "Umroh (${adminUmrahBookings.size})")
            }
            if (perms.storeOrders || perms.storeCatalog) {
                add("store" to "Toko (${storeOrders.size})")
            }
            if (perms.featureVisibility) add("settings" to "Fitur & Info")
        }
    }

    var activeTabId by remember {
        mutableStateOf(availableTabs.firstOrNull()?.first ?: "umrah")
    }
    LaunchedEffect(availableTabs) {
        val ids = availableTabs.map { it.first }
        if (ids.isNotEmpty() && activeTabId !in ids) {
            activeTabId = ids.first()
        }
    }

    val grantedLabels = remember(perms) {
        buildList {
            if (perms.umrahBookings) add("Booking Umroh")
            if (perms.umrahPackages) add("Paket Umroh")
            if (perms.storeOrders) add("Order Toko")
            if (perms.storeCatalog) add("Katalog Toko")
            if (perms.convoyMonitor) add("Pantau Room")
            if (perms.featureVisibility) add("Hide Fitur & Info")
            if (perms.canCreateRooms) add("Buat Room")
        }
    }

    var expandedRoomId by remember { mutableStateOf<String?>(null) }
    var userQuery by remember { mutableStateOf("") }

    var draftOffRoute by remember(globalConfig) {
        mutableStateOf(globalConfig.defaultOffRouteToleranceMeters.toString())
    }
    var draftStraggler by remember(globalConfig) {
        mutableStateOf(globalConfig.defaultMaxStragglerDistanceMeters.toString())
    }
    var draftSoundAlert by remember(globalConfig) {
        mutableStateOf(globalConfig.defaultSoundAlertEnabled)
    }
    var draftMaintenanceMode by remember(globalConfig) {
        mutableStateOf(globalConfig.maintenanceMode)
    }
    var draftMaintenanceMsg by remember(globalConfig) {
        mutableStateOf(globalConfig.maintenanceMessage)
    }
    var draftAnnouncementActive by remember(globalConfig) {
        mutableStateOf(globalConfig.announcementActive)
    }
    var draftAnnouncementTitle by remember(globalConfig) {
        mutableStateOf(globalConfig.announcementTitle)
    }
    var draftAnnouncementMsg by remember(globalConfig) {
        mutableStateOf(globalConfig.announcementMessage)
    }
    var draftAllowGuest by remember(globalConfig) {
        mutableStateOf(globalConfig.allowGuestMode)
    }
    var draftAllowNewRooms by remember(globalConfig) {
        mutableStateOf(globalConfig.allowNewRooms)
    }
    var draftPublicWebUrl by remember(globalConfig) {
        mutableStateOf(globalConfig.publicWebBaseUrl)
    }
    var draftHideStore by remember(globalConfig) {
        mutableStateOf(globalConfig.hideStore)
    }
    var draftHideUmrahBooking by remember(globalConfig) {
        mutableStateOf(globalConfig.hideUmrahBooking)
    }
    var draftHideManasikGuide by remember(globalConfig) {
        mutableStateOf(globalConfig.hideManasikGuide)
    }
    var draftHidePrayerGuide by remember(globalConfig) {
        mutableStateOf(globalConfig.hidePrayerGuide)
    }
    var draftHideManasikAssistant by remember(globalConfig) {
        mutableStateOf(globalConfig.hideManasikAssistant)
    }
    var draftHideTripHistory by remember(globalConfig) {
        mutableStateOf(globalConfig.hideTripHistory)
    }

    LaunchedEffect(globalConfig) {
        draftOffRoute = globalConfig.defaultOffRouteToleranceMeters.toString()
        draftStraggler = globalConfig.defaultMaxStragglerDistanceMeters.toString()
        draftSoundAlert = globalConfig.defaultSoundAlertEnabled
        draftMaintenanceMode = globalConfig.maintenanceMode
        draftMaintenanceMsg = globalConfig.maintenanceMessage
        draftAnnouncementActive = globalConfig.announcementActive
        draftAnnouncementTitle = globalConfig.announcementTitle
        draftAnnouncementMsg = globalConfig.announcementMessage
        draftAllowGuest = globalConfig.allowGuestMode
        draftAllowNewRooms = globalConfig.allowNewRooms
        draftPublicWebUrl = globalConfig.publicWebBaseUrl
        draftHideStore = globalConfig.hideStore
        draftHideUmrahBooking = globalConfig.hideUmrahBooking
        draftHideManasikGuide = globalConfig.hideManasikGuide
        draftHidePrayerGuide = globalConfig.hidePrayerGuide
        draftHideManasikAssistant = globalConfig.hideManasikAssistant
        draftHideTripHistory = globalConfig.hideTripHistory
    }

    val nowMs = System.currentTimeMillis()
    val onlineUsers = presenceList.filter { nowMs - it.lastSeenMs <= 180_000L }
    val travelingOnline = onlineUsers.filter { it.isTraveling }
    val activeRooms = rooms.filter { it.status == "ACTIVE" }
    val activeSosCount = activeRooms.count { it.sosActive }
    val webCount = onlineUsers.count { it.platform == "web" }
    val androidCount = onlineUsers.count { it.platform == "android" }

    val filteredUsers = users.filter { u ->
        val q = userQuery.trim().lowercase()
        q.isEmpty() ||
            u.fullName.lowercase().contains(q) ||
            u.email.lowercase().contains(q) ||
            u.clubName.lowercase().contains(q) ||
            u.licensePlate.lowercase().contains(q) ||
            u.passportNumber.lowercase().contains(q)
    }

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
                            text = "Backend Admin Travel",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Operasional Travel Terkelola · Izin oleh Super Admin",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            if (canAccess && activeTabId == "settings" && perms.featureVisibility) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 3.dp,
                    shadowElevation = 6.dp
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .imePadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Button(
                            onClick = {
                                val offRoute = draftOffRoute.toIntOrNull()?.coerceIn(10, 5000) ?: 75
                                val straggler = draftStraggler.toIntOrNull()?.coerceIn(100, 50000) ?: 1000
                                onSaveGlobalConfig(
                                    globalConfig.copy(
                                        defaultOffRouteToleranceMeters = offRoute,
                                        defaultMaxStragglerDistanceMeters = straggler,
                                        defaultSoundAlertEnabled = draftSoundAlert,
                                        maintenanceMode = draftMaintenanceMode,
                                        maintenanceMessage = draftMaintenanceMsg,
                                        announcementActive = draftAnnouncementActive,
                                        announcementTitle = draftAnnouncementTitle,
                                        announcementMessage = draftAnnouncementMsg,
                                        allowGuestMode = draftAllowGuest,
                                        allowNewRooms = draftAllowNewRooms,
                                        publicWebBaseUrl = draftPublicWebUrl.trim().trimEnd('/').take(200),
                                        hideStore = draftHideStore,
                                        hideUmrahBooking = draftHideUmrahBooking,
                                        hideManasikGuide = draftHideManasikGuide,
                                        hidePrayerGuide = draftHidePrayerGuide,
                                        hideManasikAssistant = draftHideManasikAssistant,
                                        hideTripHistory = draftHideTripHistory
                                    )
                                )
                            },
                            enabled = !isSavingConfig,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF047857),
                                contentColor = Color.White
                            )
                        ) {
                            if (isSavingConfig) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Menyimpan...")
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Save,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Simpan Pengaturan Fitur & Global",
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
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
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!canAccess) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, Color(0xFFF59E0B))
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = Color(0xFFD97706)
                            )
                            Text(
                                text = "Akses Admin Travel Belum Aktif / Terverifikasi",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Surface(
                            color = if (isCloudConnected) Color(0xFFECFDF5) else Color(0xFFFEF2F2),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isCloudConnected) Color(0xFFA7F3D0) else Color(0xFFFECACA)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (isCloudConnected) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                                    contentDescription = null,
                                    tint = if (isCloudConnected) Color(0xFF047857) else Color(0xFFB91C1C),
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (isCloudConnected) {
                                        "Firebase Cloud & Firestore siap."
                                    } else {
                                        "Firebase Cloud belum terhubung. Periksa koneksi internet."
                                    },
                                    fontSize = 11.sp,
                                    color = if (isCloudConnected) Color(0xFF065F46) else Color(0xFF991B1B),
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        Text(
                            text = "Pastikan email Google Anda (${authUserEmail.ifBlank { "belum login" }}) telah didaftarkan sebagai Admin Travel yang aktif oleh Super Admin (${FirestoreConvoyRepository.ADMIN_EMAIL}) dan sudah terverifikasi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (!authInfoMessage.isNullOrBlank()) {
                            Surface(
                                color = Color(0xFFECFDF5),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = authInfoMessage,
                                    fontSize = 11.sp,
                                    color = Color(0xFF065F46),
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        val diagnostic = authError ?: monitorError
                        if (!diagnostic.isNullOrBlank()) {
                            Surface(
                                color = Color(0xFFFEF2F2),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color(0xFFFECACA)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = diagnostic,
                                    fontSize = 11.sp,
                                    color = Color(0xFF991B1B),
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        Button(
                            onClick = { onGoogleSignIn(context.findTravelActivity()) },
                            enabled = !isAuthLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF047857),
                                contentColor = Color.White
                            )
                        ) {
                            if (isAuthLoading) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Menyinkronkan...", fontWeight = FontWeight.SemiBold)
                            } else {
                                Text("Verifikasi / Masuk dengan Google", fontWeight = FontWeight.SemiBold)
                            }
                        }

                        OutlinedButton(
                            onClick = onOpenGoogleBrowserSync,
                            enabled = !isAuthLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 46.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Color(0xFF047857))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInBrowser,
                                contentDescription = null,
                                tint = Color(0xFF047857),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Verifikasi Google via Browser",
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF047857),
                                textAlign = TextAlign.Center
                            )
                        }

                        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                            Text("Kembali ke Beranda")
                        }
                    }
                }
                return@Column
            }

            // Operator Identity & Active Permission Strip
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF064E3B)),
                border = BorderStroke(1.dp, Color(0xFF34D399))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = Color(0xFF047857),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Work,
                                        contentDescription = null,
                                        tint = Color(0xFFFCD34D),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = staffAccess.label.ifBlank { "Operator Admin Travel" },
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Surface(
                                        color = Color(0xFF34D399).copy(alpha = 0.22f),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = "${grantedLabels.size} IZIN",
                                            color = Color(0xFFA7F3D0),
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = authUserEmail,
                                    color = Color(0xFFA7F3D0),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        IconButton(onClick = onStartMonitoring) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Muat ulang data",
                                tint = Color(0xFFA7F3D0)
                            )
                        }
                    }

                    if (grantedLabels.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            grantedLabels.forEach { badge ->
                                Surface(
                                    color = Color.White.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = badge,
                                        color = Color(0xFFECFDF5),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (isMonitoringLoading) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xFF047857)
                )
            }

            if (availableTabs.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = Color(0xFFD97706),
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = "Belum Ada Modul Backend yang Diaktifkan",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Super Admin belum mencentang hak akses modul backend untuk akun Admin Travel ini. Hubungi Super Admin untuk membuka modul Umroh, Toko, atau Pantau Rombongan.",
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                return@Column
            }

            // Dynamic Navigation Tabs strictly matching granted permissions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                availableTabs.forEach { (tabId, tabLabel) ->
                    val selected = activeTabId == tabId
                    Surface(
                        onClick = { activeTabId = tabId },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            if (tabId == "settings") Color(0xFFB45309) else Color(0xFF047857)
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            1.dp,
                            if (selected) Color.Transparent else MaterialTheme.colorScheme.outline
                        )
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tabLabel,
                                fontSize = 10.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (monitorError != null) {
                Surface(
                    color = Color(0xFFFEF2F2),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color(0xFFFECACA)),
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
                            tint = Color(0xFFB91C1C),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(text = monitorError, fontSize = 12.sp, color = Color(0xFF991B1B))
                    }
                }
            }

            when (activeTabId) {
                "monitoring" -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TravelKpiCard(
                            modifier = Modifier.weight(1f),
                            title = "Online Sekarang",
                            value = onlineUsers.size.toString(),
                            subtitle = "Web $webCount · Android $androidCount",
                            accent = MaterialTheme.colorScheme.primary
                        )
                        TravelKpiCard(
                            modifier = Modifier.weight(1f),
                            title = "Sedang Jalan",
                            value = travelingOnline.size.toString(),
                            subtitle = if (activeSosCount > 0) "$activeSosCount SOS Aktif!" else "Dalam perjalanan",
                            accent = if (activeSosCount > 0) Color(0xFFDC2626) else Color(0xFF15803D)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TravelKpiCard(
                            modifier = Modifier.weight(1f),
                            title = "Room Aktif",
                            value = activeRooms.size.toString(),
                            subtitle = "Total ${rooms.size} room",
                            accent = MaterialTheme.colorScheme.secondary
                        )
                        TravelKpiCard(
                            modifier = Modifier.weight(1f),
                            title = "Akun Terdaftar",
                            value = users.size.toString(),
                            subtitle = "Tersimpan di Cloud",
                            accent = Color(0xFF475569)
                        )
                    }

                    TravelSectionCard(
                        title = "Pengguna Aktif Realtime (${onlineUsers.size})",
                        icon = Icons.Rounded.Person
                    ) {
                        if (onlineUsers.isEmpty()) {
                            Text(
                                text = "Belum ada heartbeat perangkat yang aktif dalam 3 menit terakhir.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            onlineUsers.take(15).forEach { p ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.background,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (p.platform == "android") {
                                                Icons.Rounded.Smartphone
                                            } else {
                                                Icons.Rounded.Computer
                                            },
                                            contentDescription = null,
                                            tint = if (p.isTraveling) Color(0xFFB45309) else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = p.fullName,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = p.email.ifBlank { p.uid.take(12) },
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = if (p.isTraveling) "Jalan · ${p.speedKmh} km/j" else "Siaga",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (p.isTraveling) Color(0xFFB45309) else Color(0xFF047857)
                                            )
                                            Text(
                                                text = p.lastSeenLabel,
                                                fontSize = 10.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    TravelSectionCard(
                        title = "Kontrol Room Safar (${rooms.size})",
                        icon = Icons.Rounded.Navigation
                    ) {
                        if (rooms.isEmpty()) {
                            Text(
                                text = "Belum ada room safar tercatat.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            rooms.forEach { room ->
                                val isExpanded = expandedRoomId == room.roomId
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (room.sosActive) Color(0xFFEF4444) else MaterialTheme.colorScheme.outline
                                    ),
                                    color = MaterialTheme.colorScheme.background,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = room.roomId,
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 13.sp,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                    Surface(
                                                        color = if (room.status == "ACTIVE") Color(0xFFDCFCE7) else Color(0xFFE2E8F0),
                                                        shape = RoundedCornerShape(6.dp)
                                                    ) {
                                                        Text(
                                                            text = room.status,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = if (room.status == "ACTIVE") Color(0xFF15803D) else Color(0xFF475569),
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                    if (room.sosActive) {
                                                        Surface(
                                                            color = Color(0xFFFEE2E2),
                                                            shape = RoundedCornerShape(6.dp)
                                                        ) {
                                                            Text(
                                                                text = "SOS",
                                                                fontSize = 10.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = Color(0xFFB91C1C),
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                                Text(
                                                    text = room.roomTitle,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 13.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "Tujuan: ${room.destinationName} · ${room.members.size}/${room.maxMembersAllowed} anggota · ${room.ownerPlanTier.displayName}",
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(
                                                onClick = { expandedRoomId = if (isExpanded) null else room.roomId }
                                            ) {
                                                Icon(
                                                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                                    contentDescription = "Rincian Room"
                                                )
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedButton(
                                                onClick = { onToggleRoomStatus(room.roomId, room.status) },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.PowerSettingsNew,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(
                                                    text = if (room.status == "ACTIVE") "Akhiri" else "Aktifkan",
                                                    fontSize = 11.sp
                                                )
                                            }
                                            if (room.sosActive) {
                                                Button(
                                                    onClick = { onResolveRoomSos(room.roomId) },
                                                    shape = RoundedCornerShape(10.dp),
                                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                                                ) {
                                                    Text("Reset SOS", fontSize = 11.sp)
                                                }
                                            }
                                        }

                                        if (isExpanded) {
                                            HorizontalDivider()
                                            if (room.members.isEmpty()) {
                                                Text(
                                                    text = "Tidak ada anggota aktif di room ini.",
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            } else {
                                                room.members.forEach { m ->
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween
                                                    ) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                            modifier = Modifier.weight(1f)
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Rounded.DirectionsBus,
                                                                contentDescription = null,
                                                                modifier = Modifier.size(15.dp),
                                                                tint = MaterialTheme.colorScheme.primary
                                                            )
                                                            Column {
                                                                Text(
                                                                    text = "${m.fullName} (${m.role.label})",
                                                                    fontSize = 12.sp,
                                                                    fontWeight = FontWeight.Medium
                                                                )
                                                                Text(
                                                                    text = "${m.vehicleDetail} · ${m.mapPosition.speedKmh} km/j · ${m.conditionStatus.label}",
                                                                    fontSize = 10.sp,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                                )
                                                            }
                                                        }
                                                        IconButton(
                                                            onClick = { onRemoveRoomMember(room.roomId, m.id) }
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Rounded.Delete,
                                                                contentDescription = "Keluarkan",
                                                                tint = Color(0xFFDC2626),
                                                                modifier = Modifier.size(16.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    TravelSectionCard(
                        title = "Direktori Pengguna (${users.size})",
                        icon = Icons.Rounded.Group
                    ) {
                        OutlinedTextField(
                            value = userQuery,
                            onValueChange = { userQuery = it },
                            placeholder = { Text("Cari nama, email, klub, plat...", fontSize = 12.sp) },
                            leadingIcon = {
                                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        )

                        filteredUsers.take(25).forEach { u ->
                            val sub = subscriptionsByUid[u.uid]
                            val isTargetAdmin = u.email.equals(FirestoreConvoyRepository.ADMIN_EMAIL, ignoreCase = true)
                            val resolvedTier = SubscriptionPlanCatalog.resolveEffectivePlanTier(sub, isTargetAdmin)
                            val expLabel = if (resolvedTier != PlanTier.FREE && !isTargetAdmin && (sub?.expiresAtMs ?: 0L) > 0L) {
                                "s.d. ${SimpleDateFormat("dd MMM yyyy", Locale("id", "ID")).format(Date(sub!!.expiresAtMs))}"
                            } else null
                            val isSavingThis = savingSubscriptionUid == u.uid

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.background,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        ConvoyAvatar(
                                            preset = u.avatarPreset,
                                            photoUri = u.avatarPhotoUri,
                                            displayName = u.fullName,
                                            size = 38.dp
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = u.fullName,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 13.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = when (resolvedTier) {
                                                        PlanTier.ANNUAL -> Color(0xFFFEF3C7)
                                                        PlanTier.MONTHLY -> Color(0xFFDCFCE7)
                                                        PlanTier.FREE -> Color(0xFFE2E8F0)
                                                    }
                                                ) {
                                                    Text(
                                                        text = resolvedTier.displayName,
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = when (resolvedTier) {
                                                            PlanTier.ANNUAL -> Color(0xFFB45309)
                                                            PlanTier.MONTHLY -> Color(0xFF15803D)
                                                            PlanTier.FREE -> Color(0xFF475569)
                                                        },
                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "${u.email.ifBlank { "-" }} · ${u.authProvider.label}${expLabel?.let { " · $it" }.orEmpty()}",
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    if (!isTargetAdmin) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            OutlinedButton(
                                                onClick = { onAssignSubscription(u.uid, PlanTier.FREE, 0) },
                                                enabled = !isSavingThis,
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(8.dp)
                                            ) {
                                                Text("Gratis", fontSize = 10.sp, maxLines = 1)
                                            }
                                            OutlinedButton(
                                                onClick = { onAssignSubscription(u.uid, PlanTier.MONTHLY, 30) },
                                                enabled = !isSavingThis,
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(8.dp)
                                            ) {
                                                Text("Bulanan +30h", fontSize = 10.sp, maxLines = 1)
                                            }
                                            Button(
                                                onClick = { onAssignSubscription(u.uid, PlanTier.ANNUAL, 365) },
                                                enabled = !isSavingThis,
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(8.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB45309))
                                            ) {
                                                Text("Tahunan +365h", fontSize = 10.sp, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                "umrah" -> {
                    if (perms.featureVisibility) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (globalConfig.hideUmrahBooking) Color(0xFFFFFBEB) else Color(0xFFECFDF5),
                            border = BorderStroke(
                                1.dp,
                                if (globalConfig.hideUmrahBooking) Color(0xFFF59E0B) else Color(0xFFA7F3D0)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (globalConfig.hideUmrahBooking) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = null,
                                    tint = if (globalConfig.hideUmrahBooking) Color(0xFFB45309) else Color(0xFF047857),
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (globalConfig.hideUmrahBooking) {
                                            "Menu Paket Umroh Disembunyikan (Hide)"
                                        } else {
                                            "Menu Paket Umroh Tampil untuk Jamaah"
                                        },
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (globalConfig.hideUmrahBooking) Color(0xFF92400E) else Color(0xFF065F46)
                                    )
                                }
                                Button(
                                    onClick = {
                                        val nextHide = !globalConfig.hideUmrahBooking
                                        draftHideUmrahBooking = nextHide
                                        onSaveGlobalConfig(globalConfig.copy(hideUmrahBooking = nextHide))
                                    },
                                    enabled = !isSavingConfig,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (globalConfig.hideUmrahBooking) Color(0xFF047857) else Color(0xFFB45309),
                                        contentColor = Color.White
                                    )
                                ) {
                                    Text(
                                        text = if (globalConfig.hideUmrahBooking) "Unhide" else "Hide",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    AdminUmrahBackendPanel(
                        packages = umrahPackages,
                        bookings = adminUmrahBookings,
                        isBusy = isUmrahBusy,
                        feedbackMessage = umrahFeedback,
                        errorMessage = umrahError,
                        onClearMessages = onClearUmrahMessages,
                        onSeedPackages = onSeedUmrahPackages,
                        onSavePackage = onSaveUmrahPackage,
                        onDeletePackage = onDeleteUmrahPackage,
                        onUpdateBooking = onAdminUpdateUmrahBooking,
                        canManageBookings = perms.umrahBookings,
                        canManagePackages = perms.umrahPackages
                    )
                }

                "store" -> {
                    if (perms.featureVisibility) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (globalConfig.hideStore) Color(0xFFFFFBEB) else Color(0xFFECFDF5),
                            border = BorderStroke(
                                1.dp,
                                if (globalConfig.hideStore) Color(0xFFF59E0B) else Color(0xFFA7F3D0)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (globalConfig.hideStore) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = null,
                                    tint = if (globalConfig.hideStore) Color(0xFFB45309) else Color(0xFF047857),
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (globalConfig.hideStore) {
                                            "Etalase Toko Disembunyikan (Hide)"
                                        } else {
                                            "Etalase Toko Tampil untuk Jamaah"
                                        },
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (globalConfig.hideStore) Color(0xFF92400E) else Color(0xFF065F46)
                                    )
                                }
                                Button(
                                    onClick = {
                                        val nextHide = !globalConfig.hideStore
                                        draftHideStore = nextHide
                                        onSaveGlobalConfig(globalConfig.copy(hideStore = nextHide))
                                    },
                                    enabled = !isSavingConfig,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (globalConfig.hideStore) Color(0xFF047857) else Color(0xFFB45309),
                                        contentColor = Color.White
                                    )
                                ) {
                                    Text(
                                        text = if (globalConfig.hideStore) "Unhide" else "Hide",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    AdminStoreBackendSection(
                        storeProducts = storeProducts,
                        storeDiscounts = storeDiscounts,
                        storeOrders = storeOrders,
                        storeSettings = storeSettings,
                        isStoreBusy = isStoreBusy,
                        storeFeedback = storeFeedback,
                        storeError = storeError,
                        onClearStoreMessages = onClearStoreMessages,
                        onSeedStarterCatalog = onSeedStarterCatalog,
                        onSaveStoreProduct = onSaveStoreProduct,
                        onDeleteStoreProduct = onDeleteStoreProduct,
                        onSaveStoreDiscount = onSaveStoreDiscount,
                        onDeleteStoreDiscount = onDeleteStoreDiscount,
                        onSaveStoreSettings = onSaveStoreSettings,
                        onUpdateOrderFulfillment = onUpdateStoreOrderFulfillment,
                        canManageOrders = perms.storeOrders,
                        canManageCatalog = perms.storeCatalog
                    )
                }

                "settings" -> {
                    if (configFeedback != null) {
                        Surface(
                            color = Color(0xFFECFDF5),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF047857),
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(text = configFeedback, fontSize = 12.sp, color = Color(0xFF065F46))
                            }
                        }
                    }

                    TravelSectionCard(
                        title = "Sembunyikan Fitur Sementara (Hide / Unhide)",
                        icon = Icons.Rounded.VisibilityOff
                    ) {
                        Text(
                            text = "Aktifkan Hide untuk menyembunyikan fitur pilihan sementara waktu dari menu pengguna Web & Android sampai di-Unhide kembali.",
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TravelSwitchRow(
                            label = "Sembunyikan Paket & Kesiapan Umroh",
                            subtitle = if (draftHideUmrahBooking) "Status: HIDDEN (Tersembunyi sementara)" else "Status: TAMPIL di Dashboard",
                            checked = draftHideUmrahBooking,
                            onCheckedChange = { draftHideUmrahBooking = it }
                        )
                        TravelSwitchRow(
                            label = "Sembunyikan Toko Safar & Kuota Roaming",
                            subtitle = if (draftHideStore) "Status: HIDDEN (Tersembunyi sementara)" else "Status: TAMPIL untuk pengguna",
                            checked = draftHideStore,
                            onCheckedChange = { draftHideStore = it }
                        )
                        TravelSwitchRow(
                            label = "Sembunyikan Panduan Manasik Umroh & Haji",
                            subtitle = if (draftHideManasikGuide) "Status: HIDDEN (Tersembunyi sementara)" else "Status: TAMPIL untuk pengguna",
                            checked = draftHideManasikGuide,
                            onCheckedChange = { draftHideManasikGuide = it }
                        )
                        TravelSwitchRow(
                            label = "Sembunyikan Kumpulan Doa Travel & Harian",
                            subtitle = if (draftHidePrayerGuide) "Status: HIDDEN (Tersembunyi sementara)" else "Status: TAMPIL untuk pengguna",
                            checked = draftHidePrayerGuide,
                            onCheckedChange = { draftHidePrayerGuide = it }
                        )
                        TravelSwitchRow(
                            label = "Sembunyikan Tanya Mutawwif AI",
                            subtitle = if (draftHideManasikAssistant) "Status: HIDDEN (Tersembunyi sementara)" else "Status: TAMPIL untuk pengguna",
                            checked = draftHideManasikAssistant,
                            onCheckedChange = { draftHideManasikAssistant = it }
                        )
                        TravelSwitchRow(
                            label = "Sembunyikan Riwayat Safar & Ekspor Log",
                            subtitle = if (draftHideTripHistory) "Status: HIDDEN (Tersembunyi sementara)" else "Status: TAMPIL untuk pengguna",
                            checked = draftHideTripHistory,
                            onCheckedChange = { draftHideTripHistory = it }
                        )
                    }

                    TravelSectionCard(
                        title = "Pengumuman Global (Banner)",
                        icon = Icons.Rounded.Campaign
                    ) {
                        TravelSwitchRow(
                            label = "Tampilkan Pengumuman Global",
                            subtitle = "Muncul di Login & Dashboard Web/Android",
                            checked = draftAnnouncementActive,
                            onCheckedChange = { draftAnnouncementActive = it }
                        )
                        OutlinedTextField(
                            value = draftAnnouncementTitle,
                            onValueChange = { draftAnnouncementTitle = it },
                            label = { Text("Judul Pengumuman") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        )
                        OutlinedTextField(
                            value = draftAnnouncementMsg,
                            onValueChange = { draftAnnouncementMsg = it },
                            label = { Text("Isi Pesan Pengumuman") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }

                    TravelSectionCard(
                        title = "Parameter Default & Pemeliharaan",
                        icon = Icons.Rounded.Settings
                    ) {
                        OutlinedTextField(
                            value = draftOffRoute,
                            onValueChange = { draftOffRoute = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Toleransi Keluar Jalur Default (meter)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        )
                        OutlinedTextField(
                            value = draftStraggler,
                            onValueChange = { draftStraggler = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Batas Jarak Tertinggal Default (meter)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        )
                        TravelSwitchRow(
                            label = "Aktifkan Peringatan Suara Default",
                            subtitle = "Berlaku otomatis untuk room baru",
                            checked = draftSoundAlert,
                            onCheckedChange = { draftSoundAlert = it }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        TravelSwitchRow(
                            label = "Izinkan Pembuatan Room Baru",
                            subtitle = "Matikan untuk menjeda pembuatan room baru sementara",
                            checked = draftAllowNewRooms,
                            onCheckedChange = { draftAllowNewRooms = it }
                        )
                        TravelSwitchRow(
                            label = "Izinkan Mode Tamu / Lokal",
                            subtitle = "Kontrol opsi masuk tanpa akun cloud",
                            checked = draftAllowGuest,
                            onCheckedChange = { draftAllowGuest = it }
                        )
                        TravelSwitchRow(
                            label = "Mode Pemeliharaan (Maintenance)",
                            subtitle = "Tampilkan banner pemeliharaan di seluruh aplikasi",
                            checked = draftMaintenanceMode,
                            onCheckedChange = { draftMaintenanceMode = it }
                        )
                        if (draftMaintenanceMode) {
                            OutlinedTextField(
                                value = draftMaintenanceMsg,
                                onValueChange = { draftMaintenanceMsg = it },
                                label = { Text("Pesan Mode Pemeliharaan") },
                                minLines = 2,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun TravelKpiCard(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    subtitle: String,
    accent: Color
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                color = accent
            )
            Text(
                text = subtitle,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TravelSectionCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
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
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color(0xFF047857),
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            content()
        }
    }
}

@Composable
private fun TravelSwitchRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(text = label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
