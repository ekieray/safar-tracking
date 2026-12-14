package com.konvoiku.touring.viewmodel

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.google.firebase.auth.FirebaseUser
import com.konvoiku.touring.MainActivity
import com.konvoiku.touring.R
import com.konvoiku.touring.data.FirestoreConvoyRepository
import com.konvoiku.touring.data.LiveRadioClient
import com.konvoiku.touring.data.LocalBrowserGoogleAuthServer
import com.konvoiku.touring.data.ManasikGuideData
import com.konvoiku.touring.location.BackgroundKeepAliveBridge
import com.konvoiku.touring.location.BatteryOptimizationHelper
import com.konvoiku.touring.location.GpsLocationTracker
import com.konvoiku.touring.location.SafarBackgroundService
import com.konvoiku.touring.model.AlertNotificationType
import com.konvoiku.touring.model.AssistantChatMessage
import com.konvoiku.touring.model.AssistantRoleId
import com.konvoiku.touring.model.AdminTravelPermissions
import com.konvoiku.touring.model.AuthProviderType
import com.konvoiku.touring.model.AvatarPreset
import com.konvoiku.touring.model.ChatMessageType
import com.konvoiku.touring.model.ConnectionStatus
import com.konvoiku.touring.model.ConvoyMember
import com.konvoiku.touring.model.ConvoyRouteConfig
import com.konvoiku.touring.model.ConvoyUiState
import com.konvoiku.touring.model.DestinationStop
import com.konvoiku.touring.model.FamilyGrantInfo
import com.konvoiku.touring.model.GlobalAppConfig
import com.konvoiku.touring.model.GpsTrackingStatus
import com.konvoiku.touring.model.InAppAlertNotification
import com.konvoiku.touring.model.ManasikCheckInRecord
import com.konvoiku.touring.model.ManasikGuideProgress
import com.konvoiku.touring.model.ManasikGuideType
import com.konvoiku.touring.model.ManasikProgressState
import com.konvoiku.touring.model.ManasikStepItem
import com.konvoiku.touring.model.MapPosition
import com.konvoiku.touring.model.MemberConditionStatus
import com.konvoiku.touring.model.MissingPilgrimAlertState
import com.konvoiku.touring.model.MyStaffAccessState
import com.konvoiku.touring.model.OffRouteAlertState
import com.konvoiku.touring.model.PlanTier
import com.konvoiku.touring.model.PriorityBroadcast
import com.konvoiku.touring.model.ResolvedStaffRole
import com.konvoiku.touring.model.RestCheckpoint
import com.konvoiku.touring.model.RoomActivityItem
import com.konvoiku.touring.model.RoomActivityMemberProgress
import com.konvoiku.touring.model.RoomExpiryEvaluation
import com.konvoiku.touring.model.RoomMessage
import com.konvoiku.touring.model.RouteInstruction
import com.konvoiku.touring.model.RoutePoint
import com.konvoiku.touring.model.RoutePreference
import com.konvoiku.touring.model.SosEmergencyState
import com.konvoiku.touring.model.StaffAccessRole
import com.konvoiku.touring.model.StoreCartItem
import com.konvoiku.touring.model.StoreDiscount
import com.konvoiku.touring.model.StoreOrder
import com.konvoiku.touring.model.StoreOrderItem
import com.konvoiku.touring.model.StoreOrderStatus
import com.konvoiku.touring.model.StoreProduct
import com.konvoiku.touring.model.StoreProductType
import com.konvoiku.touring.model.StoreSettings
import com.konvoiku.touring.model.StoreShippingCourier
import com.konvoiku.touring.model.StoreStarterCatalog
import com.konvoiku.touring.model.StragglerAlertState
import com.konvoiku.touring.model.SubscriptionPlanCatalog
import com.konvoiku.touring.model.TourRoom
import com.konvoiku.touring.model.TripHistoryRecord
import com.konvoiku.touring.model.TripParticipantSummary
import com.konvoiku.touring.model.UmrahBooking
import com.konvoiku.touring.model.UmrahDocItemStatus
import com.konvoiku.touring.model.UmrahInstallmentPlanType
import com.konvoiku.touring.model.UmrahPackage
import com.konvoiku.touring.model.UmrahRoomType
import com.konvoiku.touring.model.UserRole
import com.konvoiku.touring.model.VehicleProfile
import com.konvoiku.touring.model.VehicleType
import com.konvoiku.touring.model.VisitedCheckpointLog
import com.konvoiku.touring.util.GeoUtils
import com.konvoiku.touring.util.LatLngGeo
import com.konvoiku.touring.util.RouteEvaluationResult
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

class ConvoyViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(ConvoyUiState())
    val uiState: StateFlow<ConvoyUiState> = _uiState.asStateFlow()

    private val gpsTracker = GpsLocationTracker(application.applicationContext)
    private val syncRepo = FirestoreConvoyRepository()
    private val localBrowserAuthServer = LocalBrowserGoogleAuthServer()
    private val liveRadioClient = LiveRadioClient(application.applicationContext) { radio ->
        _uiState.update { it.copy(radioState = radio) }
    }
    private val profilePrefs = application.applicationContext
        .getSharedPreferences("konvoiku_profiles", Context.MODE_PRIVATE)

    private data class RadioSessionKey(
        val roomId: String = "",
        val webBaseUrl: String = "",
        val clientId: String = "",
        val userName: String = "",
        val isTransmitter: Boolean = false
    )

    private var voiceTimerJob: Job? = null
    private var voiceStatusClearJob: Job? = null
    private var voiceRecorder: MediaRecorder? = null
    private var voiceOutputFile: File? = null
    private var voiceRecordingStartMs: Long = 0L
    private var voicePlayer: MediaPlayer? = null
    private var gpsJob: Job? = null
    private var presenceJob: Job? = null
    private var liveMapTickerJob: Job? = null
    private var roomUnsubscribe: (() -> Unit)? = null
    private var familyLinkUnsubscribe: (() -> Unit)? = null
    private var familyMonitorUnsubscribe: (() -> Unit)? = null
    private var configUnsubscribe: (() -> Unit)? = null
    private var adminMonitorUnsubscribe: (() -> Unit)? = null
    private var adminTourLeadersUnsubscribe: (() -> Unit)? = null
    private var adminStaffUnsubscribe: (() -> Unit)? = null
    private var tourLeaderEligibilityUnsubscribe: (() -> Unit)? = null
    private var staffAccessUnsubscribe: (() -> Unit)? = null
    private var subscriptionUnsubscribe: (() -> Unit)? = null
    private var monthlyUsageUnsubscribe: (() -> Unit)? = null
    private var storeProductsUnsubscribe: (() -> Unit)? = null
    private var storeDiscountsUnsubscribe: (() -> Unit)? = null
    private var storeSettingsUnsubscribe: (() -> Unit)? = null
    private var myStoreOrdersUnsubscribe: (() -> Unit)? = null
    private var adminStoreOrdersUnsubscribe: (() -> Unit)? = null
    private var umrahPackagesUnsubscribe: (() -> Unit)? = null
    private var myUmrahBookingsUnsubscribe: (() -> Unit)? = null
    private var adminUmrahBookingsUnsubscribe: (() -> Unit)? = null
    private var authUnsubscribe: (() -> Unit)? = null
    private var expiryTickerJob: Job? = null
    private var expiredHandledRoomId = ""
    private var lastTelemetrySentMs = 0L
    private var lastTelemetryLat = Double.NaN
    private var lastTelemetryLng = Double.NaN
    private var lastSentSpeedKmh = -1
    private var lastSentOffRoute = false
    private var isGpsStationaryMode = false
    private var stationaryCandidateSinceMs = 0L
    private var lastPresenceSentMs = 0L
    private var lastPresenceSig = ""
    private data class MemberRouteCacheKey(
        val memberId: String,
        val latRounded5: Int,
        val lngRounded5: Int,
        val waypointsHash: Int
    )
    private val memberRouteEvalCache = HashMap<String, Pair<MemberRouteCacheKey, RouteEvaluationResult>>()
    private val recordedTrackPoints = mutableListOf<LatLngGeo>()
    private var lastComputedRouteSig = ""
    private var lastSyncedCoLeaderUid = ""
    private var lastFailoverAttemptMs = 0L
    private var lastNotifiedBroadcastId = ""
    private var lastNotifiedMissingSig = ""
    private var lastNotifiedAdminAnnouncementSig = ""
    private var seededChatRoomId = ""
    private val seenChatMessageIds = mutableSetOf<String>()
    private var pendingFamilyRedemptionCode: String? = null
    private var pendingFamilyRedemptionName: String? = null
    @Volatile
    private var isHandlingFamilyEmailFlow = false
    @Volatile
    private var isHandlingEmailAuthFlow = false
    @Volatile
    private var inFlightGoogleIdToken: String = ""
    @Volatile
    private var lastCompletedGoogleIdToken: String = ""
    private val authSyncMutex = Mutex()
    private var isFlushingOfflineQueue = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val offlineQueueLock = Any()

    companion object {
        private const val KEY_BATTERY_SAVER = "safar_battery_saver_v1"
        private const val KEY_OFFLINE_QUEUE = "safar_offline_sync_queue_v1"
        private const val KEY_GEMINI_CHAT_HISTORY = "safar_gemini_chat_history_v1"
        private const val KEY_AI_QUOTA_PREFIX = "safar_ai_quota_v1"
        private const val KEY_UPGRADE_SLOT_PREFIX = "safar_upgrade_slot_v1"
        private const val KEY_ACTIVE_SYNCED_ROOM_ID = "safar_active_synced_room_id_v1"
        private const val KEY_ACTIVE_SYNCED_ROOM_UID = "safar_active_synced_room_uid_v1"
        private const val CHAT_CHANNEL_ID = "safar_chat_heads_up_v1"
        private const val BROADCAST_CHANNEL_ID = "safar_priority_broadcast_v2"
        private const val ADMIN_ANNOUNCEMENT_CHANNEL_ID = "safar_admin_announcement_v1"
        private const val MISSING_CHANNEL_ID = "safar_missing_pilgrim"
        private const val UPGRADE_CHANNEL_ID = "safar_plan_upgrade"
        const val EXTRA_ALERT_ACTION = "safar_alert_action"
        const val ALERT_ACTION_OPEN_CHAT = "OPEN_CHAT"
        const val ALERT_ACTION_OPEN_MAP = "OPEN_MAP"
        const val ALERT_ACTION_OPEN_DASHBOARD = "OPEN_DASHBOARD"
        const val MISSING_PILGRIM_THRESHOLD_MS = 120_000L
    }

    private data class SimTemplate(
        val name: String,
        val vehicleType: VehicleType,
        val vehicleDetail: String,
        val plate: String,
        val phone: String,
        val status: ConnectionStatus,
        val condition: MemberConditionStatus,
        val locationText: String,
        val baseProgress: Float,
        val baseSpeed: Int,
        val avatarPreset: AvatarPreset
    )

    data class DestinationPreset(
        val name: String,
        val endPoint: RoutePoint,
        val totalMeters: Int
    )

    val destinationPresets = listOf(
        DestinationPreset("Masjidil Haram (Ka'bah)", RoutePoint(0.86f, 0.14f, 21.4225, 39.8262), 1800),
        DestinationPreset("Jabal Rahmah · Arafah", RoutePoint(0.78f, 0.22f, 21.3549, 39.9841), 22400),
        DestinationPreset("Jabal Nur · Gua Hira", RoutePoint(0.66f, 0.20f, 21.4575, 39.8594), 6200),
        DestinationPreset("Masjid Nabawi · Madinah", RoutePoint(0.82f, 0.16f, 24.4672, 39.6111), 450000)
    )

    private val defaultConvoyTemplates = listOf(
        SimTemplate(
            name = "Ust. Ahmad Fauzi",
            vehicleType = VehicleType.MOBIL,
            vehicleDetail = "Bus Rombongan #1",
            plate = "KLOTER-01",
            phone = "0812-3301-7712",
            status = ConnectionStatus.CONNECTED,
            condition = MemberConditionStatus.AMAN,
            locationText = "Pelataran King Abdulaziz",
            baseProgress = 0.68f,
            baseSpeed = 8,
            avatarPreset = AvatarPreset.PILOT_CLASSIC
        ),
        SimTemplate(
            name = "Hj. Siti Aminah",
            vehicleType = VehicleType.MOTOR,
            vehicleDetail = "Jamaah Kloter A",
            plate = "JAMAAH-02",
            phone = "0813-9012-4411",
            status = ConnectionStatus.CONNECTED,
            condition = MemberConditionStatus.AMAN,
            locationText = "Koridor Mataf Masjidil Haram",
            baseProgress = 0.60f,
            baseSpeed = 5,
            avatarPreset = AvatarPreset.RALLY_PRO
        ),
        SimTemplate(
            name = "H. Rahmatullah",
            vehicleType = VehicleType.MOTOR,
            vehicleDetail = "Jamaah Kloter A",
            plate = "JAMAAH-03",
            phone = "0857-2201-8834",
            status = ConnectionStatus.WEAK_SIGNAL,
            condition = MemberConditionStatus.ISTIRAHAT,
            locationText = "Area Zamzam & Maqam Ibrahim",
            baseProgress = 0.54f,
            baseSpeed = 4,
            avatarPreset = AvatarPreset.HELMET_TOURING
        ),
        SimTemplate(
            name = "Ibu Nadia Kusuma",
            vehicleType = VehicleType.MOBIL,
            vehicleDetail = "Pendamping Lansia",
            plate = "JAMAAH-04",
            phone = "0811-3349-7720",
            status = ConnectionStatus.CONNECTED,
            condition = MemberConditionStatus.AMAN,
            locationText = "Area Ajyad Makkah",
            baseProgress = 0.46f,
            baseSpeed = 6,
            avatarPreset = AvatarPreset.HELMET_SPORT
        )
    )

    private var extraMemberCounter = 0

    init {
        FirestoreConvoyRepository.init(application.applicationContext)
        val savedBatterySaver = profilePrefs.getBoolean(KEY_BATTERY_SAVER, false)
        val initialQueueSize = readOfflineQueue().length()
        val initialChatHistory = loadManasikChatHistory()
        val initialOnline = checkCurrentNetworkOnline()
        val verifiedAdminInit = syncRepo.isVerifiedAdminSession()
        val initUid = syncRepo.currentUid()
        _uiState.update { state ->
            val seeded = defaultTripHistory()
            val tier = SubscriptionPlanCatalog.resolveEffectivePlanTier(null, verifiedAdminInit)
            state.copy(
                tripHistory = seeded,
                selectedTripId = seeded.firstOrNull()?.id,
                isCloudSyncConnected = syncRepo.isAvailable(),
                isVerifiedAdmin = verifiedAdminInit,
                effectivePlanTier = tier,
                aiQuestionsUsedToday = readAiUsageCounter(initUid),
                batterySaverMode = savedBatterySaver,
                offlineQueueCount = initialQueueSize,
                isNetworkOnline = initialOnline,
                manasikChatMessages = initialChatHistory
            )
        }
        restoreSessionAndProfile()
        attachAuthStateObserver()
        subscribeToGlobalConfig()
        registerNetworkObserver()
        startPresenceHeartbeatLoop()
        startLiveMapTicker()
        startRoomExpiryTicker()
        viewModelScope.launch {
            val savedCustomUrl = profilePrefs.getString("custom_web_base_url", null)
                ?.trim()
                ?.takeIf { it.isNotEmpty() && !it.contains("ais-dev-", true) && !it.contains("ais-pre-", true) }
            val configuredPublicUrl = _uiState.value.globalConfig.publicWebBaseUrl
            val activeBase = syncRepo.resolveActiveWebBaseUrl(savedCustomUrl, configuredPublicUrl)
            _uiState.update { it.copy(activeWebBaseUrl = activeBase) }
        }
        if (gpsTracker.hasLocationPermission()) {
            viewModelScope.launch {
                val sample = gpsTracker.fetchQuickLocationOnce()
                if (sample != null && _uiState.value.userGpsLat == null) {
                    _uiState.update { cur ->
                        cur.copy(
                            gpsAccuracyMeters = sample.accuracyMeters,
                            userGpsLat = sample.latitude,
                            userGpsLng = sample.longitude
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            _uiState
                .map { state ->
                    val room = state.activeRoom
                    if (room == null) {
                        RadioSessionKey()
                    } else {
                        val isTx = isRadioTransmitterForState(state)
                        val selfName = state.vehicleProfile.fullName.trim()
                            .ifBlank { state.authUserName.trim() }
                            .ifBlank { if (isTx) "Ketua Rombongan" else "Anggota" }
                        RadioSessionKey(
                            roomId = room.roomId,
                            webBaseUrl = state.activeWebBaseUrl,
                            clientId = currentUserUid(),
                            userName = selfName,
                            isTransmitter = isTx
                        )
                    }
                }
                .distinctUntilChanged()
                .collect { session ->
                    liveRadioClient.updateSession(
                        roomId = session.roomId,
                        webBaseUrl = session.webBaseUrl,
                        clientId = session.clientId,
                        userName = session.userName,
                        isTransmitter = session.isTransmitter
                    )
                }
        }

        val appCtx = application.applicationContext
        _uiState.update {
            it.copy(
                isBackgroundServiceActive = BackgroundKeepAliveBridge.isRunning,
                isBatteryOptimizationIgnored = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(appCtx)
            )
        }
        BackgroundKeepAliveBridge.batterySaverMode = savedBatterySaver
        BackgroundKeepAliveBridge.onServiceStateChanged = { running ->
            _uiState.update { it.copy(isBackgroundServiceActive = running) }
        }
        BackgroundKeepAliveBridge.onServiceKeepAliveTick = null
        viewModelScope.launch {
            _uiState
                .map { state ->
                    Triple(
                        state.activeRoom?.roomId.orEmpty(),
                        state.activeRoom?.roomTitle.orEmpty(),
                        state.isFamilyAccount
                    )
                }
                .distinctUntilChanged()
                .collect { (roomId, roomTitle, isFamily) ->
                    val state = _uiState.value
                    if (roomId.isNotBlank() && !isFamily) {
                        BackgroundKeepAliveBridge.uid = currentUserUid()
                        BackgroundKeepAliveBridge.fullName = state.vehicleProfile.fullName
                            .ifBlank { state.authUserName }
                            .ifBlank { "Jamaah Safar Tracking" }
                        BackgroundKeepAliveBridge.email = state.vehicleProfile.email
                            .ifBlank { state.authUserEmail }
                        BackgroundKeepAliveBridge.batterySaverMode = state.batterySaverMode
                        BackgroundKeepAliveBridge.isSyncedRoom = state.activeRoom?.isSyncedRoom == true
                        BackgroundKeepAliveBridge.roomId = roomId
                        BackgroundKeepAliveBridge.roomTitle = roomTitle
                        BackgroundKeepAliveBridge.isTrackingActive = true
                        SafarBackgroundService.start(appCtx, roomId, roomTitle)
                        if (gpsTracker.hasLocationPermission()) {
                            startGpsTracking()
                        }
                    } else {
                        SafarBackgroundService.stop(appCtx)
                        stopGpsTracking()
                    }
                }
        }
    }

    fun toggleLiveRadio() {
        val state = _uiState.value
        val isTx = isRadioTransmitterForState(state)
        if (!state.radioState.isRadioOn && isTx && !state.planEntitlements.canUseRadioTransmitter) {
            openUpgradePlansModal(
                "Siaran Live Radio Pemancar (Transmitter) khusus untuk Member Bulanan dan Member Tahunan. Paket Gratis tetap bisa mendengarkan (Receiver)."
            )
            return
        }
        val curBase = state.activeWebBaseUrl
        val isCurPreview = curBase.contains("ais-dev-", true) || curBase.contains("ais-pre-", true)
        if (!state.radioState.isRadioOn && isCurPreview) {
            val configuredClean = syncRepo.normalizeHttpBaseUrl(state.globalConfig.publicWebBaseUrl)
            if (configuredClean != null &&
                !configuredClean.contains("ais-dev-", true) &&
                !configuredClean.contains("ais-pre-", true)
            ) {
                _uiState.update { it.copy(activeWebBaseUrl = configuredClean) }
                viewModelScope.launch {
                    val selfName = state.vehicleProfile.fullName.trim()
                        .ifBlank { state.authUserName.trim() }
                        .ifBlank { "Anggota" }
                    state.activeRoom?.let { room ->
                        liveRadioClient.updateSession(
                            roomId = room.roomId,
                            webBaseUrl = configuredClean,
                            clientId = currentUserUid(),
                            userName = selfName,
                            isTransmitter = isTx
                        )
                    }
                    liveRadioClient.toggleRadio()
                }
                return
            }
            viewModelScope.launch {
                val savedCustom = profilePrefs.getString("custom_web_base_url", null)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() && !it.contains("ais-dev-", true) && !it.contains("ais-pre-", true) }
                val resolved = syncRepo.resolveActiveWebBaseUrl(savedCustom, state.globalConfig.publicWebBaseUrl)
                if (resolved != curBase) {
                    _uiState.update { it.copy(activeWebBaseUrl = resolved) }
                }
            }
        }
        liveRadioClient.toggleRadio()
    }

    fun turnOffLiveRadio() {
        liveRadioClient.turnOffRadio()
    }

    fun openUpgradePlansModal(reason: String? = null) {
        _uiState.update {
            it.copy(
                showUpgradePlansModal = true,
                upgradeModalReason = reason
            )
        }
    }

    fun dismissUpgradePlansModal() {
        _uiState.update {
            it.copy(
                showUpgradePlansModal = false,
                upgradeModalReason = null
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        BackgroundKeepAliveBridge.onServiceKeepAliveTick = null
        BackgroundKeepAliveBridge.onServiceStateChanged = null
        liveRadioClient.release()
        unregisterNetworkObserver()
        localBrowserAuthServer.stop()
        authUnsubscribe?.invoke()
        subscriptionUnsubscribe?.invoke()
        monthlyUsageUnsubscribe?.invoke()
        roomUnsubscribe?.invoke()
        familyLinkUnsubscribe?.invoke()
        familyMonitorUnsubscribe?.invoke()
        configUnsubscribe?.invoke()
        adminMonitorUnsubscribe?.invoke()
        adminTourLeadersUnsubscribe?.invoke()
        tourLeaderEligibilityUnsubscribe?.invoke()
        storeProductsUnsubscribe?.invoke()
        storeDiscountsUnsubscribe?.invoke()
        storeSettingsUnsubscribe?.invoke()
        myStoreOrdersUnsubscribe?.invoke()
        adminStoreOrdersUnsubscribe?.invoke()
        umrahPackagesUnsubscribe?.invoke()
        myUmrahBookingsUnsubscribe?.invoke()
        adminUmrahBookingsUnsubscribe?.invoke()
        expiryTickerJob?.cancel()
        liveMapTickerJob?.cancel()
        presenceJob?.cancel()
        gpsJob?.cancel()
        voiceTimerJob?.cancel()
        voiceStatusClearJob?.cancel()
        releaseVoiceRecorder(deleteFile = true)
        stopVoicePlayback()
    }

    fun onLocationPermissionResult(granted: Boolean) {
        if (granted) {
            val state = _uiState.value
            val room = state.activeRoom
            if (room != null && !state.isFamilyAccount) {
                startGpsTracking()
                SafarBackgroundService.start(
                    getApplication<Application>().applicationContext,
                    room.roomId,
                    room.roomTitle
                )
            } else {
                viewModelScope.launch {
                    val sample = gpsTracker.fetchQuickLocationOnce()
                    if (sample != null) {
                        _uiState.update { cur ->
                            cur.copy(
                                gpsStatus = GpsTrackingStatus.IDLE,
                                gpsAccuracyMeters = sample.accuracyMeters,
                                userGpsLat = sample.latitude,
                                userGpsLng = sample.longitude
                            )
                        }
                    }
                }
            }
        } else {
            _uiState.update { it.copy(gpsStatus = GpsTrackingStatus.DENIED) }
        }
    }

    fun onAppForegrounded() {
        BackgroundKeepAliveBridge.isAppInForeground = true
        val ctx = getApplication<Application>().applicationContext
        val ignoringBatteryOpt = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(ctx)
        _uiState.update {
            it.copy(
                isBatteryOptimizationIgnored = ignoringBatteryOpt,
                isBackgroundServiceActive = BackgroundKeepAliveBridge.isRunning
            )
        }
        startPresenceHeartbeatLoop()
        val state = _uiState.value
        val room = state.activeRoom
        if (gpsTracker.hasLocationPermission()) {
            if (room != null && !state.isFamilyAccount) {
                startGpsTracking()
                SafarBackgroundService.start(ctx, room.roomId, room.roomTitle)
            } else {
                viewModelScope.launch {
                    val sample = gpsTracker.fetchQuickLocationOnce()
                    if (sample != null) {
                        _uiState.update { cur ->
                            cur.copy(
                                gpsAccuracyMeters = sample.accuracyMeters,
                                userGpsLat = sample.latitude,
                                userGpsLng = sample.longitude
                            )
                        }
                    }
                }
            }
        }
        pushPresenceSnapshotNow()
        if (_uiState.value.offlineQueueCount > 0 && _uiState.value.isNetworkOnline) {
            flushOfflineQueueNow()
        }
        val uid = syncRepo.currentUid()
        if (_uiState.value.activeRoom == null && !_uiState.value.isFamilyAccount && uid != null) {
            viewModelScope.launch {
                tryRestorePersistedSyncedRoom(uid)
            }
        }
    }

    fun onAppBackgrounded() {
        BackgroundKeepAliveBridge.isAppInForeground = false
        presenceJob?.cancel()
        presenceJob = null
        val state = _uiState.value
        if (state.activeRoom == null || state.isFamilyAccount) {
            stopGpsTracking()
        }
    }

    fun requestUnrestrictedBackgroundBattery(context: Context) {
        BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(context)
    }

    private fun savePersistedActiveRoom(roomId: String, uid: String) {
        if (roomId.isBlank() || uid.isBlank()) return
        profilePrefs.edit()
            .putString(KEY_ACTIVE_SYNCED_ROOM_ID, roomId)
            .putString(KEY_ACTIVE_SYNCED_ROOM_UID, uid)
            .apply()
    }

    private fun clearPersistedActiveRoom() {
        profilePrefs.edit()
            .remove(KEY_ACTIVE_SYNCED_ROOM_ID)
            .remove(KEY_ACTIVE_SYNCED_ROOM_UID)
            .apply()
    }

    private suspend fun tryRestorePersistedSyncedRoom(uid: String) {
        if (_uiState.value.activeRoom != null || _uiState.value.isFamilyAccount) return
        val savedRoomId = profilePrefs.getString(KEY_ACTIVE_SYNCED_ROOM_ID, null)?.trim().orEmpty()
        val savedUid = profilePrefs.getString(KEY_ACTIVE_SYNCED_ROOM_UID, null)?.trim().orEmpty()
        if (savedRoomId.length < 4 || savedUid != uid) return
        if (!syncRepo.isAvailable()) return

        val state = _uiState.value
        val startLat = state.userGpsLat ?: 21.4180
        val startLng = state.userGpsLng ?: 39.8275
        val res = syncRepo.joinSyncedRoom(
            roomId = savedRoomId,
            uid = uid,
            profile = state.vehicleProfile,
            initialLat = startLat,
            initialLng = startLng
        )
        if (res.isSuccess) {
            val role = res.getOrDefault(UserRole.MEMBER)
            _uiState.update { cur ->
                cur.copy(
                    selectedRole = role,
                    selectedMemberId = uid,
                    lastCompletedTrip = null,
                    pendingOpenLiveMapFromAlert = true,
                    activeRoom = TourRoom(
                        roomId = savedRoomId,
                        roomTitle = "Room $savedRoomId",
                        inviteLink = "https://safartracking.id/join/$savedRoomId",
                        createdAtLabel = "Terhubung Kembali",
                        members = emptyList(),
                        isSyncedRoom = true
                    )
                )
            }
            attachRoomSubscription(savedRoomId, uid)
            pushPresenceSnapshotNow()
        } else {
            clearPersistedActiveRoom()
        }
    }

    fun toggleBatterySaverMode() {
        val next = !_uiState.value.batterySaverMode
        profilePrefs.edit().putBoolean(KEY_BATTERY_SAVER, next).apply()
        BackgroundKeepAliveBridge.batterySaverMode = next
        _uiState.update { it.copy(batterySaverMode = next) }
        if (gpsTracker.hasLocationPermission() && _uiState.value.activeRoom != null) {
            gpsJob?.cancel()
            gpsJob = null
            startGpsTracking()
        }
    }

    fun stopGpsTracking() {
        gpsJob?.cancel()
        gpsJob = null
        isGpsStationaryMode = false
        stationaryCandidateSinceMs = 0L
        _uiState.update { cur ->
            if (cur.gpsStatus == GpsTrackingStatus.ACTIVE || cur.gpsStatus == GpsTrackingStatus.REQUESTING) {
                cur.copy(gpsStatus = GpsTrackingStatus.IDLE)
            } else cur
        }
    }

    fun startGpsTracking() {
        if (!gpsTracker.hasLocationPermission()) {
            _uiState.update { it.copy(gpsStatus = GpsTrackingStatus.DENIED) }
            return
        }
        if (gpsJob?.isActive == true) return

        val saver = _uiState.value.batterySaverMode
        val stationary = isGpsStationaryMode
        _uiState.update { it.copy(gpsStatus = GpsTrackingStatus.REQUESTING) }
        gpsJob = viewModelScope.launch {
            gpsTracker.locationUpdates(
                intervalMs = when {
                    saver -> 15_000L
                    stationary -> 15_000L
                    else -> 3_000L
                },
                minDistanceMeters = when {
                    saver -> 18f
                    stationary -> 12f
                    else -> 5f
                },
                batterySaver = saver,
                stationaryMode = stationary
            ).collect { sample ->
                val now = System.currentTimeMillis()
                val state = _uiState.value

                // Adaptive stationary/moving mode detection (switch to balanced power if resting >= 45s)
                if (!saver) {
                    val movedSinceSent = if (lastTelemetryLat.isFinite() && lastTelemetryLng.isFinite()) {
                        GeoUtils.haversineMeters(
                            LatLngGeo(lastTelemetryLat, lastTelemetryLng),
                            LatLngGeo(sample.latitude, sample.longitude)
                        )
                    } else 999.0

                    if (!isGpsStationaryMode) {
                        if (sample.speedKmh < 2 && movedSinceSent < 8.0) {
                            if (stationaryCandidateSinceMs == 0L) {
                                stationaryCandidateSinceMs = now
                            } else if (now - stationaryCandidateSinceMs >= 45_000L) {
                                isGpsStationaryMode = true
                                gpsJob?.cancel()
                                gpsJob = null
                                startGpsTracking()
                                return@collect
                            }
                        } else {
                            stationaryCandidateSinceMs = 0L
                        }
                    } else if (sample.speedKmh >= 3 || movedSinceSent >= 12.0) {
                        isGpsStationaryMode = false
                        stationaryCandidateSinceMs = 0L
                        gpsJob?.cancel()
                        gpsJob = null
                        startGpsTracking()
                        return@collect
                    }
                }

                val isPoorIndoorJitter = sample.accuracyMeters > 80 &&
                    lastTelemetrySentMs > 0L &&
                    (now - lastTelemetrySentMs < 25_000L)
                if (isPoorIndoorJitter) {
                    _uiState.update { cur ->
                        cur.copy(
                            gpsStatus = GpsTrackingStatus.ACTIVE,
                            gpsAccuracyMeters = sample.accuracyMeters
                        )
                    }
                    return@collect
                }

                val eval = GeoUtils.evaluatePositionAlongRoute(
                    pos = LatLngGeo(sample.latitude, sample.longitude),
                    waypoints = state.routeConfig.waypoints,
                    totalRouteMetersFallback = state.routeConfig.totalRouteMeters
                )
                BackgroundKeepAliveBridge.lastRouteProgress = eval.routeProgress

                _uiState.update { cur ->
                    cur.copy(
                        gpsStatus = GpsTrackingStatus.ACTIVE,
                        gpsAccuracyMeters = sample.accuracyMeters,
                        userGpsLat = sample.latitude,
                        userGpsLng = sample.longitude
                    )
                }

                val room = state.activeRoom ?: return@collect
                recordGpsPoint(sample.latitude, sample.longitude, sample.accuracyMeters)
                val updatedMembers = room.members.map { m ->
                    if (m.isCurrentUser) {
                        m.copy(
                            connectionStatus = when {
                                !state.isNetworkOnline -> ConnectionStatus.OFFLINE
                                sample.accuracyMeters > 65 -> ConnectionStatus.WEAK_SIGNAL
                                else -> ConnectionStatus.CONNECTED
                            },
                            lastUpdatedEpochMs = now,
                            lastLocationText = String.format(
                                Locale.US,
                                "GPS (%.4f, %.4f)",
                                sample.latitude,
                                sample.longitude
                            ),
                            lastUpdatedLabel = if (sample.accuracyMeters > 65) "Sinyal Lemah" else "GPS Live",
                            mapPosition = m.mapPosition.copy(
                                routeProgress = eval.routeProgress,
                                latitude = sample.latitude,
                                longitude = sample.longitude,
                                speedKmh = sample.speedKmh,
                                heading = sample.headingDegrees,
                                accuracyMeters = sample.accuracyMeters
                            )
                        )
                    } else m
                }
                recomputeAndCommitRoom(updatedMembers)

                if (room.isSyncedRoom) {
                    val uid = syncRepo.currentUid()
                    val movedMeters = if (lastTelemetryLat.isFinite() && lastTelemetryLng.isFinite()) {
                        GeoUtils.haversineMeters(
                            LatLngGeo(lastTelemetryLat, lastTelemetryLng),
                            LatLngGeo(sample.latitude, sample.longitude)
                        )
                    } else 999.0

                    val distanceThresholdMeters = if (state.batterySaverMode) 25.0 else 15.0
                    val heartbeatThresholdMs = when {
                        state.batterySaverMode -> 40_000L
                        isGpsStationaryMode -> 30_000L
                        sample.speedKmh < 2 -> 25_000L
                        else -> 6_000L
                    }
                    val movingStateChanged = (lastSentSpeedKmh < 0) ||
                        ((sample.speedKmh >= 3) != (lastSentSpeedKmh >= 3)) ||
                        (abs(sample.speedKmh - lastSentSpeedKmh) >= 8)
                    val isOffRouteNow = eval.offRouteMeters > state.routeConfig.offRouteToleranceMeters
                    val offRouteFlipped = (lastTelemetrySentMs > 0L) && (isOffRouteNow != lastSentOffRoute)

                    val shouldPublishCloud = (now - lastTelemetrySentMs >= heartbeatThresholdMs) ||
                        (movedMeters >= distanceThresholdMeters) ||
                        movingStateChanged ||
                        offRouteFlipped

                    if (uid != null && shouldPublishCloud) {
                        lastTelemetrySentMs = now
                        lastTelemetryLat = sample.latitude
                        lastTelemetryLng = sample.longitude
                        lastSentSpeedKmh = sample.speedKmh
                        lastSentOffRoute = isOffRouteNow
                        if (!state.isNetworkOnline) {
                            enqueueTelemetry(
                                roomId = room.roomId,
                                uid = uid,
                                latitude = sample.latitude,
                                longitude = sample.longitude,
                                speedKmh = sample.speedKmh,
                                heading = sample.headingDegrees,
                                accuracyMeters = sample.accuracyMeters,
                                routeProgress = eval.routeProgress
                            )
                        } else {
                            viewModelScope.launch {
                                val res = syncRepo.publishTelemetryAwait(
                                    roomId = room.roomId,
                                    uid = uid,
                                    latitude = sample.latitude,
                                    longitude = sample.longitude,
                                    speedKmh = sample.speedKmh,
                                    heading = sample.headingDegrees,
                                    accuracyMeters = sample.accuracyMeters,
                                    routeProgress = eval.routeProgress
                                )
                                if (res.isSuccess) {
                                    val pushedAt = System.currentTimeMillis()
                                    BackgroundKeepAliveBridge.lastTelemetryPushMs = pushedAt
                                    BackgroundKeepAliveBridge.lastSentLat = sample.latitude
                                    BackgroundKeepAliveBridge.lastSentLng = sample.longitude
                                    if (_uiState.value.offlineQueueCount > 0) {
                                        flushOfflineQueue()
                                    }
                                } else {
                                    enqueueTelemetry(
                                        roomId = room.roomId,
                                        uid = uid,
                                        latitude = sample.latitude,
                                        longitude = sample.longitude,
                                        speedKmh = sample.speedKmh,
                                        heading = sample.headingDegrees,
                                        accuracyMeters = sample.accuracyMeters,
                                        routeProgress = eval.routeProgress
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun startLiveMapTicker() {
        liveMapTickerJob?.cancel()
        liveMapTickerJob = viewModelScope.launch {
            var missingCheckTick = 0
            while (isActive) {
                val curRoom = _uiState.value.activeRoom
                if (curRoom == null) {
                    delay(10_000L)
                    continue
                }
                delay(if (curRoom.isSyncedRoom) 5_000L else 2_000L)
                val state = _uiState.value
                val room = state.activeRoom ?: continue
                if (state.isSimulationRunning && room != null && !room.isSyncedRoom) {
                    val orderedByProgress = room.members.sortedByDescending { it.mapPosition.routeProgress }
                    val lastMemberId = orderedByProgress.lastOrNull()?.id
                    val useRealSelfGps = state.gpsStatus == GpsTrackingStatus.ACTIVE && !state.isOffRouteSimActive

                    val movedMembers = room.members.mapIndexed { idx, member ->
                        if (member.isCurrentUser && useRealSelfGps) {
                            return@mapIndexed member
                        }
                        val isStopped = member.conditionStatus == MemberConditionStatus.MOGOK ||
                            member.conditionStatus == MemberConditionStatus.SOS
                        val isTail = member.id == lastMemberId && state.isStragglerSimActive
                        val step = when {
                            isStopped -> 0f
                            isTail -> 0.002f
                            else -> 0.010f + (idx % 2) * 0.002f
                        }
                        val nextProgress = (member.mapPosition.routeProgress + step).let {
                            if (it > 0.90f) 0.16f else it
                        }
                        val offRouteShift = if (member.isCurrentUser && state.isOffRouteSimActive) 0.12f else 0f
                        val nextPos = interpolateAlongPolyline(
                            progress = nextProgress,
                            waypoints = state.routeConfig.waypoints,
                            lateralOffset = offRouteShift,
                            speedKmh = when {
                                isStopped -> 0
                                isTail -> 28
                                else -> (48..65).random()
                            }
                        )
                        member.copy(
                            mapPosition = nextPos,
                            lastLocationText = landmarkForProgress(nextProgress),
                            lastUpdatedLabel = if (member.connectionStatus == ConnectionStatus.WEAK_SIGNAL) {
                                "5 dtk lalu"
                            } else {
                                "Baru saja"
                            }
                        )
                    }
                    recomputeAndCommitRoom(movedMembers)
                } else if (room != null && room.isSyncedRoom) {
                    val nowMs = System.currentTimeMillis()
                    val currentUid = syncRepo.currentUid()
                    val leaderMember = room.members.firstOrNull {
                        (room.leaderUid.isNotBlank() && it.id == room.leaderUid) ||
                            it.role == UserRole.TOUR_LEADER
                    }
                    val isManualSim = room.leaderTroubleReason.contains("Simulasi", ignoreCase = true)
                    if (room.leaderTroubleActive &&
                        !isManualSim &&
                        leaderMember != null &&
                        currentUid == leaderMember.id &&
                        leaderMember.connectionStatus == ConnectionStatus.CONNECTED &&
                        leaderMember.conditionStatus == MemberConditionStatus.AMAN &&
                        leaderMember.lastUpdatedEpochMs > 0L &&
                        (nowMs - leaderMember.lastUpdatedEpochMs in 1L..20_000L)
                    ) {
                        syncRepo.reclaimOriginalLeader(room.roomId, leaderMember.id)
                    } else if (!room.leaderTroubleActive && room.ownerPlanTier != PlanTier.FREE) {
                        val staleLeader = leaderMember != null &&
                            leaderMember.lastUpdatedEpochMs > 0L &&
                            (nowMs - leaderMember.lastUpdatedEpochMs > 120_000L)
                        val leaderHasTrouble = leaderMember != null && (
                            leaderMember.connectionStatus == ConnectionStatus.OFFLINE ||
                                leaderMember.conditionStatus == MemberConditionStatus.MOGOK ||
                                staleLeader
                            )
                        val designatedCoLeader = room.coLeaderUid.trim()
                        if (leaderHasTrouble && designatedCoLeader.isNotBlank() && nowMs - lastFailoverAttemptMs > 8_000L) {
                            if (currentUid != null && currentUid != leaderMember?.id && currentUid == designatedCoLeader) {
                                lastFailoverAttemptMs = nowMs
                                val reason = when {
                                    leaderMember?.conditionStatus == MemberConditionStatus.MOGOK ->
                                        "Kendaraan Leader mengalami kendala"
                                    else ->
                                        "HP Mutawwif tidak mengirim pembaruan lokasi (>2 mnt)"
                                }
                                val ok = syncRepo.triggerLeaderFailover(room.roomId, designatedCoLeader, reason)
                                if (ok) {
                                    val promotedName = room.members.firstOrNull { it.id == designatedCoLeader }?.fullName ?: "Co-Leader"
                                    val sysMsg = RoomMessage(
                                        id = "failover-${UUID.randomUUID()}",
                                        senderId = "system",
                                        senderName = "Sistem Failover",
                                        senderVehicle = "",
                                        type = ChatMessageType.SYSTEM,
                                        textContent = "Mutawwif gangguan ($reason). Wakil $promotedName otomatis menjadi Plt. Pembimbing navigasi.",
                                        timestampLabel = currentClockLabel()
                                    )
                                    syncRepo.sendMessage(room.roomId, currentUid, sysMsg)
                                }
                            }
                        }
                    }
                }
                val latestState = _uiState.value
                val latestRoom = latestState.activeRoom
                val tickNowMs = System.currentTimeMillis()
                if (latestRoom != null &&
                    latestRoom.isSyncedRoom &&
                    latestState.isNetworkOnline &&
                    !latestState.isFamilyAccount &&
                    gpsTracker.hasLocationPermission() &&
                    (lastTelemetrySentMs == 0L || tickNowMs - lastTelemetrySentMs >= 45_000L)
                ) {
                    val uid = syncRepo.currentUid()
                    val quickSample = if (lastTelemetryLat.isFinite() && lastTelemetryLng.isFinite()) {
                        null
                    } else {
                        gpsTracker.fetchQuickLocationOnce()
                    }
                    val lat = quickSample?.latitude
                        ?: lastTelemetryLat.takeIf { it.isFinite() }
                        ?: latestState.userGpsLat
                    val lng = quickSample?.longitude
                        ?: lastTelemetryLng.takeIf { it.isFinite() }
                        ?: latestState.userGpsLng
                    if (uid != null && lat != null && lng != null) {
                        lastTelemetrySentMs = tickNowMs
                        lastTelemetryLat = lat
                        lastTelemetryLng = lng
                        val hbRes = syncRepo.publishTelemetryAwait(
                            roomId = latestRoom.roomId,
                            uid = uid,
                            latitude = lat,
                            longitude = lng,
                            speedKmh = quickSample?.speedKmh ?: 0,
                            heading = quickSample?.headingDegrees ?: 0,
                            accuracyMeters = quickSample?.accuracyMeters ?: latestState.gpsAccuracyMeters,
                            routeProgress = BackgroundKeepAliveBridge.lastRouteProgress
                        )
                        if (hbRes.isSuccess) {
                            BackgroundKeepAliveBridge.lastTelemetryPushMs = tickNowMs
                            BackgroundKeepAliveBridge.lastSentLat = lat
                            BackgroundKeepAliveBridge.lastSentLng = lng
                        }
                    }
                }
                missingCheckTick++
                if (latestRoom != null && latestRoom.isSyncedRoom && missingCheckTick >= 2) {
                    missingCheckTick = 0
                    val missingAlert = evaluateMissingPilgrimAlert(latestRoom, System.currentTimeMillis())
                    if (missingAlert != _uiState.value.missingPilgrimAlert) {
                        _uiState.update { it.copy(missingPilgrimAlert = missingAlert) }
                    }
                }
            }
        }
    }

    private fun startRoomExpiryTicker() {
        expiryTickerJob?.cancel()
        expiryTickerJob = viewModelScope.launch {
            while (isActive) {
                val state = _uiState.value
                val room = state.activeRoom
                if (room == null || room.expiresAtMs <= 0L) {
                    if (state.activeRoomExpiryEval.hasExpiry || state.activeUpgradeWarningMsg != null) {
                        _uiState.update {
                            it.copy(
                                activeRoomExpiryEval = RoomExpiryEvaluation(),
                                activeUpgradeWarningMsg = null
                            )
                        }
                    }
                    delay(20_000L)
                    continue
                }
                val eval = SubscriptionPlanCatalog.evaluateRoomExpiry(room.expiresAtMs)
                if (eval.isExpired) {
                    _uiState.update {
                        it.copy(
                            activeRoomExpiryEval = eval,
                            activeUpgradeWarningMsg = null
                        )
                    }
                    if (expiredHandledRoomId != room.roomId) {
                        expiredHandledRoomId = room.roomId
                        val currentUid = syncRepo.currentUid()
                        if (room.isSyncedRoom && currentUid != null && currentUid == room.leaderUid) {
                            launch { syncRepo.finishRoomIfLeader(room.roomId, currentUid) }
                        }
                        finishAndSaveCurrentTrip(
                            autoEndedByLeader = true,
                            autoEndReason = "Batas waktu aktif room Layanan Gratis (12 jam) telah berakhir. Upgrade ke Member Bulanan atau Member Tahunan untuk room tanpa batas durasi."
                        )
                    }
                    continue
                }
                val warningMsg = if (eval.isInUpgradeWarningWindow && eval.warningSlotIndex >= 0) {
                    val slotKey = "${KEY_UPGRADE_SLOT_PREFIX}:${room.roomId}"
                    val lastSlot = profilePrefs.getInt(slotKey, -1)
                    if (eval.warningSlotIndex > lastSlot) {
                        profilePrefs.edit().putInt(slotKey, eval.warningSlotIndex).apply()
                        postUpgradeReminderNotification(
                            roomId = room.roomId,
                            roomTitle = room.roomTitle,
                            remainingMinutes = eval.remainingMinutes
                        )
                    }
                    "Waktu aktif room gratis tersisa ~${eval.remainingMinutes} menit (${eval.remainingLabel} dari 12 jam). Upgrade ke Member Bulanan/Tahunan agar perjalanan tetap aktif tanpa batas waktu."
                } else {
                    null
                }
                if (eval != state.activeRoomExpiryEval || warningMsg != state.activeUpgradeWarningMsg) {
                    _uiState.update {
                        it.copy(
                            activeRoomExpiryEval = eval,
                            activeUpgradeWarningMsg = warningMsg
                        )
                    }
                }
                val nextTickMs = when {
                    eval.remainingMs <= 180_000L -> 1_000L
                    else -> 15_000L
                }
                delay(nextTickMs)
            }
        }
    }

    private fun aiQuotaStorageKey(uid: String?): String {
        val cleanUid = uid?.trim()?.ifBlank { "guest" } ?: "guest"
        return "$KEY_AI_QUOTA_PREFIX:$cleanUid:${SubscriptionPlanCatalog.currentUtcDayKey()}"
    }

    private fun readAiUsageCounter(uid: String?): Int {
        return profilePrefs.getInt(aiQuotaStorageKey(uid), 0).coerceAtLeast(0)
    }

    private fun incrementAiUsageCounter(uid: String?) {
        val next = readAiUsageCounter(uid) + 1
        profilePrefs.edit().putInt(aiQuotaStorageKey(uid), next).apply()
        _uiState.update { it.copy(aiQuestionsUsedToday = next) }
    }

    private fun attachSubscriptionObservers(uid: String?, isVerifiedAdmin: Boolean) {
        subscriptionUnsubscribe?.invoke()
        subscriptionUnsubscribe = null
        monthlyUsageUnsubscribe?.invoke()
        monthlyUsageUnsubscribe = null

        val cleanUid = uid?.trim().orEmpty()
        val usageCount = readAiUsageCounter(cleanUid.ifBlank { null })
        if (cleanUid.isBlank()) {
            _uiState.update {
                it.copy(
                    mySubscription = null,
                    monthlyRoomUsage = null,
                    effectivePlanTier = SubscriptionPlanCatalog.resolveEffectivePlanTier(null, isVerifiedAdmin),
                    aiQuestionsUsedToday = usageCount
                )
            }
            return
        }
        _uiState.update { it.copy(aiQuestionsUsedToday = usageCount) }

        subscriptionUnsubscribe = syncRepo.observeMySubscription(cleanUid) { sub ->
            _uiState.update { state ->
                val resolved = SubscriptionPlanCatalog.resolveEffectivePlanTier(
                    sub,
                    state.isVerifiedAdmin || syncRepo.isVerifiedAdminSession()
                )
                state.copy(
                    mySubscription = sub,
                    effectivePlanTier = resolved
                )
            }
        }
        monthlyUsageUnsubscribe = syncRepo.observeMonthlyRoomUsage(cleanUid) { usage ->
            _uiState.update { it.copy(monthlyRoomUsage = usage) }
        }
    }

    private fun normalizeEmail(raw: String): String = raw.trim().lowercase(Locale.ROOT)

    private fun saveProfileByEmail(profile: VehicleProfile) {
        val emailKey = normalizeEmail(profile.email)
        if (emailKey.isBlank()) return
        val json = JSONObject().apply {
            put("fullName", profile.fullName)
            put("email", emailKey)
            put("authProvider", profile.authProvider.id)
            put("clubName", profile.clubName)
            put("homeCity", profile.homeCity)
            put("bio", profile.bio)
            put("instagramHandle", profile.instagramHandle)
            put("vehicleType", profile.vehicleType.name)
            put("vehicleDetail", profile.vehicleDetail)
            put("licensePlate", profile.licensePlate)
            put("passportNumber", profile.passportNumber)
            put("emergencyContact", profile.emergencyContact)
            put("avatarPreset", profile.avatarPreset.name)
            put("avatarPhotoUri", profile.avatarPhotoUri.orEmpty())
        }
        profilePrefs.edit().putString("profile_$emailKey", json.toString()).apply()
    }

    private fun loadProfileByEmail(email: String): VehicleProfile? {
        val emailKey = normalizeEmail(email)
        if (emailKey.isBlank()) return null
        val raw = profilePrefs.getString("profile_$emailKey", null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            VehicleProfile(
                fullName = json.optString("fullName"),
                email = json.optString("email", emailKey),
                authProvider = AuthProviderType.fromId(json.optString("authProvider")),
                clubName = json.optString("clubName"),
                homeCity = json.optString("homeCity"),
                bio = json.optString("bio"),
                instagramHandle = json.optString("instagramHandle"),
                vehicleType = runCatching {
                    VehicleType.valueOf(json.optString("vehicleType", "MOBIL"))
                }.getOrDefault(VehicleType.MOBIL),
                vehicleDetail = json.optString("vehicleDetail"),
                licensePlate = json.optString("licensePlate"),
                passportNumber = json.optString("passportNumber"),
                emergencyContact = json.optString("emergencyContact"),
                avatarPreset = runCatching {
                    AvatarPreset.valueOf(json.optString("avatarPreset", "HELMET_TOURING"))
                }.getOrDefault(AvatarPreset.HELMET_TOURING),
                avatarPhotoUri = json.optString("avatarPhotoUri").takeIf { it.isNotBlank() }
            )
        }.getOrNull()
    }

    private fun saveActiveSession(
        fullName: String,
        email: String,
        provider: AuthProviderType,
        isGuest: Boolean
    ) {
        val json = JSONObject().apply {
            put("fullName", fullName)
            put("email", normalizeEmail(email))
            put("authProvider", provider.id)
            put("isGuest", isGuest)
        }
        profilePrefs.edit().putString("active_session", json.toString()).apply()
    }

    private fun clearActiveSession() {
        profilePrefs.edit().remove("active_session").apply()
    }

    private fun detectProvider(user: FirebaseUser): AuthProviderType {
        val providerIds = user.providerData.map { it.providerId }
        return when {
            providerIds.any { it.contains("google", ignoreCase = true) } -> AuthProviderType.GOOGLE
            providerIds.any { it.contains("facebook", ignoreCase = true) } -> AuthProviderType.FACEBOOK
            providerIds.any { it.contains("password", ignoreCase = true) } -> AuthProviderType.EMAIL
            else -> _uiState.value.authProvider.takeIf { it != AuthProviderType.LOCAL }
                ?: AuthProviderType.GOOGLE
        }
    }

    private fun attachAuthStateObserver() {
        authUnsubscribe?.invoke()
        authUnsubscribe = syncRepo.observeAuthState { user ->
            val available = syncRepo.isAvailable()
            val verifiedAdmin = syncRepo.isVerifiedAdminSession()
            if (user != null && !user.isAnonymous && !syncRepo.isDeviceCloudGuestUser(user)) {
                val detectedProvider = detectProvider(user)
                viewModelScope.launch {
                    syncFirebaseUserProfile(user, detectedProvider)
                }
            } else {
                _uiState.update {
                    it.copy(
                        isCloudSyncConnected = available,
                        isVerifiedAdmin = verifiedAdmin
                    )
                }
            }
        }
    }

    private suspend fun syncFirebaseUserProfile(
        user: FirebaseUser,
        fallbackProvider: AuthProviderType
    ) {
        if (isHandlingFamilyEmailFlow || isHandlingEmailAuthFlow) return
        authSyncMutex.withLock {
            if (isHandlingFamilyEmailFlow || isHandlingEmailAuthFlow) return@withLock
            if (syncRepo.currentUid() != user.uid) return@withLock

            val uid = user.uid
            val detectedProvider = detectProvider(user).let { detected ->
                if (detected == AuthProviderType.LOCAL) fallbackProvider else detected
            }
            val cleanEmail = normalizeEmail(
                user.email?.takeIf { it.isNotBlank() }
                    ?: user.providerData.firstNotNullOfOrNull { info ->
                        info.email?.takeIf { it.isNotBlank() }
                    }
                    ?: ""
            )
            val displayName = user.displayName.orEmpty().trim()
            val photoUrl = user.photoUrl?.toString()?.takeIf { it.isNotBlank() }

            val pendingCode = pendingFamilyRedemptionCode?.takeIf { it.isNotBlank() }
            if (pendingCode != null) {
                val redeemedName = pendingFamilyRedemptionName?.takeIf { it.isNotBlank() }
                    ?: displayName.ifBlank { cleanEmail.substringBefore("@") }.ifBlank { "Keluarga Jamaah" }
                pendingFamilyRedemptionCode = null
                pendingFamilyRedemptionName = null
                val grantResult = syncRepo.redeemFamilyInviteLink(pendingCode, uid, redeemedName)
                if (grantResult.isSuccess) {
                    val grant = grantResult.getOrThrow()
                    saveActiveSession(redeemedName, cleanEmail, detectedProvider, isGuest = false)
                    _uiState.update { state ->
                        state.copy(
                            isCloudSyncConnected = syncRepo.isAvailable(),
                            isLoggedIn = true,
                            authUserName = redeemedName,
                            authUserEmail = cleanEmail,
                            authProvider = detectedProvider,
                            isGuestMode = false,
                            isAuthLoading = false,
                            authError = null,
                            showGoogleBrowserFallback = false,
                            showOwnerDevPreviewFallback = false,
                            pendingFamilyInviteCode = "",
                            familyGrant = grant,
                            familyMonitorError = null
                        )
                    }
                    attachFamilyMonitorSubscription(grant)
                } else {
                    syncRepo.signOutAuth()
                    clearActiveSession()
                    _uiState.update { state ->
                        state.copy(
                            isLoggedIn = false,
                            isAuthLoading = false,
                            familyGrant = null,
                            familyMonitorSnapshot = null,
                            authError = grantResult.exceptionOrNull()?.message
                                ?: "Gagal mengaktifkan tautan pantauan keluarga."
                        )
                    }
                }
                return@withLock
            }

            val existingFamilyGrant = syncRepo.loadActiveFamilyGrant(uid)
            if (existingFamilyGrant != null) {
                val famName = displayName.ifBlank { cleanEmail.substringBefore("@") }.ifBlank { "Keluarga Jamaah" }
                saveActiveSession(famName, cleanEmail, detectedProvider, isGuest = false)
                _uiState.update { state ->
                    state.copy(
                        isCloudSyncConnected = syncRepo.isAvailable(),
                        isLoggedIn = true,
                        authUserName = famName,
                        authUserEmail = cleanEmail,
                        authProvider = detectedProvider,
                        isGuestMode = false,
                        isAuthLoading = false,
                        authError = null,
                        showGoogleBrowserFallback = false,
                        showOwnerDevPreviewFallback = false,
                        familyGrant = existingFamilyGrant,
                        familyMonitorError = null
                    )
                }
                attachFamilyMonitorSubscription(existingFamilyGrant)
                return@withLock
            }

            familyMonitorUnsubscribe?.invoke()
            familyMonitorUnsubscribe = null

            val rawCloudProfile = syncRepo.loadUserPrivateProfile(uid)
            val cloudEmailNorm = normalizeEmail(rawCloudProfile?.email.orEmpty())
            val isCloudEmailMismatched = rawCloudProfile != null &&
                cleanEmail.isNotBlank() &&
                cloudEmailNorm.isNotBlank() &&
                cloudEmailNorm != cleanEmail
            val cloudProfile = if (isCloudEmailMismatched) null else rawCloudProfile

            val localLookupEmail = cleanEmail.ifBlank { cloudEmailNorm }
            val localProfile = loadProfileByEmail(localLookupEmail)
            val inMemoryMatchesAccount = cleanEmail.isNotBlank() &&
                normalizeEmail(_uiState.value.vehicleProfile.email) == cleanEmail
            val baseProfile = when {
                cloudProfile != null -> mergeProfiles(cloudProfile, localProfile)
                localProfile != null -> localProfile
                inMemoryMatchesAccount -> _uiState.value.vehicleProfile
                else -> VehicleProfile()
            }
            val resolvedEmail = cleanEmail.ifBlank { normalizeEmail(baseProfile.email) }
            val resolvedName = baseProfile.fullName.ifBlank { displayName }
                .ifBlank { resolvedEmail.substringBefore("@") }
                .ifBlank { "Jamaah Safar Tracking" }
            val resolvedProvider = if (
                baseProfile.authProvider != AuthProviderType.LOCAL &&
                baseProfile.authProvider != AuthProviderType.EMAIL
            ) {
                baseProfile.authProvider
            } else {
                detectedProvider
            }
            val merged = baseProfile.copy(
                fullName = resolvedName,
                email = resolvedEmail,
                authProvider = resolvedProvider,
                avatarPhotoUri = baseProfile.avatarPhotoUri ?: photoUrl
            )

            saveProfileByEmail(merged)
            saveActiveSession(resolvedName, resolvedEmail, resolvedProvider, isGuest = false)
            if (cloudProfile == null || cloudEmailNorm != resolvedEmail) {
                syncRepo.saveUserPrivateProfile(uid, merged)
            }

            val isVerifiedAdmin = syncRepo.isVerifiedAdminSession()
            val localManasik = loadLocalManasikProgress(resolvedEmail)
            val cloudManasik = syncRepo.loadManasikProgress(uid)
            val mergedManasik = if (cloudManasik != null) {
                mergeManasikProgress(localManasik, cloudManasik)
            } else {
                localManasik
            }
            saveLocalManasikProgress(resolvedEmail, mergedManasik)
            _uiState.update { state ->
                state.copy(
                    isCloudSyncConnected = syncRepo.isAvailable(),
                    isLoggedIn = true,
                    authUserName = resolvedName,
                    authUserEmail = resolvedEmail,
                    authProvider = resolvedProvider,
                    isGuestMode = false,
                    isVerifiedAdmin = isVerifiedAdmin,
                    authError = null,
                    showGoogleBrowserFallback = false,
                    showOwnerDevPreviewFallback = false,
                    familyGrant = null,
                    familyMonitorSnapshot = null,
                    vehicleProfile = merged,
                    manasikProgress = mergedManasik
                )
            }
            pushPresenceSnapshotNow()
            refreshTourLeaderEligibility(resolvedEmail)
            attachSubscriptionObservers(uid, isVerifiedAdmin)
            startStoreSubscriptions(uid)
            startUmrahSubscriptions(uid)
            val cloudTrips = syncRepo.loadUserTrips(uid)
            mergeCloudTrips(cloudTrips)
            tryRestorePersistedSyncedRoom(uid)
        }
    }

    private fun restoreSessionAndProfile() {
        val sessionRaw = profilePrefs.getString("active_session", null)
        val firebaseUser = syncRepo.currentUser()
        val firebaseEmail = normalizeEmail(syncRepo.currentUserEmail())
        val firebaseUid = syncRepo.currentUid()
        val isVerifiedAdmin = syncRepo.isVerifiedAdminSession()

        if (firebaseUser != null && !firebaseUser.isAnonymous && !syncRepo.isDeviceCloudGuestUser(firebaseUser) && firebaseEmail.isNotBlank()) {
            val provider = detectProvider(firebaseUser)
            val savedProfile = loadProfileByEmail(firebaseEmail)
            val inMemorySameEmail = normalizeEmail(_uiState.value.vehicleProfile.email) == firebaseEmail
            val displayName = firebaseUser.displayName.orEmpty().trim()
            val baseRestoreProfile = savedProfile ?: if (inMemorySameEmail) {
                _uiState.value.vehicleProfile
            } else {
                VehicleProfile()
            }
            val mergedProfile = baseRestoreProfile.copy(
                fullName = baseRestoreProfile.fullName.ifBlank { displayName }
                    .ifBlank { firebaseEmail.substringBefore("@") },
                email = firebaseEmail,
                authProvider = provider,
                avatarPhotoUri = baseRestoreProfile.avatarPhotoUri ?: firebaseUser.photoUrl?.toString()
            )
            saveActiveSession(mergedProfile.fullName, firebaseEmail, provider, isGuest = false)
            val savedManasik = loadLocalManasikProgress(firebaseEmail)
            _uiState.update { state ->
                state.copy(
                    isLoggedIn = true,
                    authUserName = mergedProfile.fullName,
                    authUserEmail = firebaseEmail,
                    authProvider = provider,
                    isGuestMode = false,
                    isVerifiedAdmin = isVerifiedAdmin,
                    vehicleProfile = mergedProfile,
                    manasikProgress = savedManasik
                )
            }
            refreshTourLeaderEligibility(firebaseEmail)
            attachSubscriptionObservers(firebaseUid, isVerifiedAdmin)
            startStoreSubscriptions(firebaseUid)
            startUmrahSubscriptions(firebaseUid)
        } else if (sessionRaw != null) {
            runCatching {
                val json = JSONObject(sessionRaw)
                val email = normalizeEmail(json.optString("email")).ifBlank { firebaseEmail }
                val name = json.optString("fullName").ifBlank { "Jamaah Safar Tracking" }
                val provider = AuthProviderType.fromId(json.optString("authProvider"))
                val isGuest = json.optBoolean("isGuest", false)
                val savedProfile = loadProfileByEmail(email)
                val savedManasik = loadLocalManasikProgress(email)
                _uiState.update { state ->
                    val inMemorySameEmail = email.isNotBlank() &&
                        normalizeEmail(state.vehicleProfile.email) == email
                    val baseRestore = savedProfile ?: if (inMemorySameEmail) {
                        state.vehicleProfile
                    } else {
                        VehicleProfile()
                    }
                    val mergedProfile = baseRestore.copy(
                        fullName = baseRestore.fullName.ifBlank { name },
                        email = email,
                        authProvider = provider
                    )
                    state.copy(
                        isLoggedIn = true,
                        authUserName = mergedProfile.fullName.ifBlank { name },
                        authUserEmail = email,
                        authProvider = provider,
                        isGuestMode = isGuest,
                        isVerifiedAdmin = isVerifiedAdmin,
                        vehicleProfile = mergedProfile,
                        manasikProgress = savedManasik
                    )
                }
            }
        } else {
            val defaultManasik = loadLocalManasikProgress("")
            _uiState.update { it.copy(manasikProgress = defaultManasik) }
        }

        if (firebaseUid != null && firebaseUser != null && !firebaseUser.isAnonymous && !syncRepo.isDeviceCloudGuestUser(firebaseUser)) {
            viewModelScope.launch {
                syncFirebaseUserProfile(firebaseUser, detectProvider(firebaseUser))
            }
        }
    }

    private fun mergeProfiles(primary: VehicleProfile, fallback: VehicleProfile?): VehicleProfile {
        if (fallback == null) return primary
        return primary.copy(
            fullName = primary.fullName.ifBlank { fallback.fullName },
            email = primary.email.ifBlank { fallback.email },
            authProvider = if (primary.authProvider != AuthProviderType.LOCAL) primary.authProvider else fallback.authProvider,
            clubName = primary.clubName.ifBlank { fallback.clubName },
            homeCity = primary.homeCity.ifBlank { fallback.homeCity },
            bio = primary.bio.ifBlank { fallback.bio },
            instagramHandle = primary.instagramHandle.ifBlank { fallback.instagramHandle },
            vehicleDetail = primary.vehicleDetail.ifBlank { fallback.vehicleDetail },
            licensePlate = primary.licensePlate.ifBlank { fallback.licensePlate },
            passportNumber = primary.passportNumber.ifBlank { fallback.passportNumber },
            emergencyContact = primary.emergencyContact.ifBlank { fallback.emergencyContact },
            avatarPhotoUri = primary.avatarPhotoUri ?: fallback.avatarPhotoUri
        )
    }

    fun clearAuthError() {
        _uiState.update {
            it.copy(
                authError = null,
                authInfoMessage = null,
                showOwnerDevPreviewFallback = false
            )
        }
    }

    fun clearProfileSyncMessage() {
        _uiState.update { it.copy(profileSyncMessage = null) }
    }

    fun signInWithGoogle(activity: Activity?, onSuccess: () -> Unit = {}) {
        if (activity == null) {
            _uiState.update {
                it.copy(
                    authError = "Jendela aplikasi tidak siap. Gunakan tombol Sinkronkan via Browser di bawah.",
                    showGoogleBrowserFallback = true
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAuthLoading = true,
                    authError = null,
                    authInfoMessage = null,
                    showGoogleBrowserFallback = false
                )
            }
            val result = syncRepo.signInWithGoogleProvider(activity)
            if (result.isSuccess) {
                val user = result.getOrThrow()
                syncFirebaseUserProfile(user, AuthProviderType.GOOGLE)
                _uiState.update {
                    it.copy(
                        isAuthLoading = false,
                        authInfoMessage = "Akun Google (${user.email.orEmpty()}) berhasil disinkronkan!",
                        showGoogleBrowserFallback = false
                    )
                }
                onSuccess()
            } else {
                val err = result.exceptionOrNull()
                val raw = err?.message.orEmpty().lowercase(Locale.ROOT)
                val cancelled = raw.contains("cancel") || raw.contains("closed")
                val reasonHint = err?.localizedMessage?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                _uiState.update {
                    it.copy(
                        isAuthLoading = false,
                        showGoogleBrowserFallback = !cancelled,
                        authError = if (cancelled) {
                            "Login Google dibatalkan. Silakan coba lagi."
                        } else {
                            "Login Google langsung di APK membutuhkan registrasi SHA-1 di Firebase$reasonHint. Gunakan tombol 'Sinkronkan Google via Browser' atau Email/Kata Sandi."
                        }
                    )
                }
            }
        }
    }

    fun completeGoogleIdTokenSignIn(idToken: String, onSuccess: () -> Unit = {}) {
        val cleanToken = idToken.trim()
        if (cleanToken.isBlank()) return
        if (cleanToken == inFlightGoogleIdToken || cleanToken == lastCompletedGoogleIdToken) {
            return
        }
        inFlightGoogleIdToken = cleanToken
        viewModelScope.launch {
            try {
                _uiState.update {
                    it.copy(
                        isAuthLoading = true,
                        authError = null,
                        authInfoMessage = null,
                        showGoogleBrowserFallback = false
                    )
                }
                val result = syncRepo.signInWithGoogleIdToken(cleanToken)
                if (result.isSuccess) {
                    val user = result.getOrThrow()
                    lastCompletedGoogleIdToken = cleanToken
                    syncFirebaseUserProfile(user, AuthProviderType.GOOGLE)
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            authInfoMessage = "Sinkronisasi Google (${user.email.orEmpty()}) berhasil!",
                            showGoogleBrowserFallback = false
                        )
                    }
                    onSuccess()
                } else {
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            showGoogleBrowserFallback = true,
                            authError = mapAuthError(result.exceptionOrNull())
                        )
                    }
                }
            } finally {
                if (inFlightGoogleIdToken == cleanToken) {
                    inFlightGoogleIdToken = ""
                }
            }
        }
    }

    fun openGoogleBrowserSync(
        context: Context,
        customBaseUrl: String? = null,
        allowDevProxyFallback: Boolean = false
    ) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    authError = null,
                    showOwnerDevPreviewFallback = false,
                    authInfoMessage = "Menyiapkan halaman login Google di browser..."
                )
            }
            val savedCustomUrl = profilePrefs.getString("custom_web_base_url", null)
                ?.trim()
                ?.takeIf {
                    it.isNotEmpty() &&
                        (allowDevProxyFallback ||
                            (!it.contains("ais-dev-", ignoreCase = true) &&
                                !it.contains("ais-pre-", ignoreCase = true)))
                }
            val explicitCustom = customBaseUrl?.trim()?.takeIf { it.isNotEmpty() }

            var targetUrl: String? = null
            var isDevProxy = false
            var isSharedUnpublished = false
            var isLocalLoopback = false
            var resolvedBase = ""

            if (explicitCustom != null || savedCustomUrl != null || allowDevProxyFallback) {
                val resolution = syncRepo.resolveWebBridgeUrl(
                    customBaseUrl = explicitCustom ?: savedCustomUrl,
                    allowDevProxyFallback = allowDevProxyFallback,
                    configuredPublicUrl = _uiState.value.globalConfig.publicWebBaseUrl
                )
                if (resolution.baseUrl.isNotBlank()) {
                    resolvedBase = resolution.baseUrl
                    isDevProxy = resolution.isDevProxy
                    isSharedUnpublished = resolution.isSharedUnpublished
                    targetUrl = "${resolution.baseUrl}/?mobile_auth=google"
                    if (explicitCustom != null && !resolution.isDevProxy) {
                        profilePrefs.edit().putString("custom_web_base_url", resolution.baseUrl).apply()
                    }
                    _uiState.update { it.copy(activeWebBaseUrl = resolution.baseUrl) }
                } else if (explicitCustom != null) {
                    _uiState.update {
                        it.copy(
                            authInfoMessage = null,
                            showGoogleBrowserFallback = true,
                            showOwnerDevPreviewFallback = resolution.isDevProxy && !allowDevProxyFallback,
                            authError = resolution.errorMessage
                                ?: "URL web kustom tidak dapat digunakan untuk login Google."
                        )
                    }
                    return@launch
                }
            }

            if (targetUrl == null) {
                val portResult = withContext(Dispatchers.IO) {
                    runCatching {
                        localBrowserAuthServer.start(
                            onIdTokenReceived = { idToken ->
                                viewModelScope.launch(Dispatchers.Main) {
                                    completeGoogleIdTokenSignIn(idToken)
                                }
                            },
                            onErrorReceived = { errMsg ->
                                viewModelScope.launch(Dispatchers.Main) {
                                    _uiState.update {
                                        it.copy(
                                            isAuthLoading = false,
                                            showGoogleBrowserFallback = true,
                                            authError = errMsg
                                        )
                                    }
                                }
                            }
                        )
                    }
                }
                val port = portResult.getOrNull()
                if (port == null) {
                    _uiState.update {
                        it.copy(
                            authInfoMessage = null,
                            showGoogleBrowserFallback = true,
                            authError = "Gagal menyiapkan server login browser lokal di perangkat."
                        )
                    }
                    return@launch
                }
                isLocalLoopback = true
                resolvedBase = "http://localhost:$port"
                targetUrl = "$resolvedBase/auth"
            }

            val finalUrl = targetUrl
            runCatching {
                withContext(Dispatchers.Main) {
                    val targetUri = Uri.parse(finalUrl)
                    val baseIntent = Intent(Intent.ACTION_VIEW, targetUri).apply {
                        addCategory(Intent.CATEGORY_BROWSABLE)
                        if (context !is Activity) {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    }
                    val browserProbe = Intent(Intent.ACTION_VIEW, Uri.parse("https://accounts.google.com")).apply {
                        addCategory(Intent.CATEGORY_BROWSABLE)
                    }
                    @Suppress("DEPRECATION")
                    val externalBrowsers = runCatching {
                        context.packageManager.queryIntentActivities(
                            browserProbe,
                            PackageManager.MATCH_DEFAULT_ONLY
                        ).mapNotNull { info ->
                            info.activityInfo?.packageName?.takeIf { it != context.packageName }
                        }.distinct()
                    }.getOrDefault(emptyList())

                    val preferredPackage = externalBrowsers.firstOrNull { pkg ->
                        pkg.contains("chrome", ignoreCase = true)
                    } ?: externalBrowsers.firstOrNull()

                    if (preferredPackage != null) {
                        baseIntent.setPackage(preferredPackage)
                    }
                    context.startActivity(baseIntent)
                }
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        showGoogleBrowserFallback = true,
                        showOwnerDevPreviewFallback = false,
                        authInfoMessage = when {
                            isLocalLoopback ->
                                "Browser dibuka ke halaman login Google ($resolvedBase). Ketuk 'Pilih Akun Google' di browser, lalu tunggu otomatis kembali ke Safar Tracking."
                            isDevProxy && isSharedUnpublished ->
                                "Dev Preview ($resolvedBase) dibuka khusus pemilik. Pastikan Chrome memakai akun Google pemilik (${FirestoreConvoyRepository.ADMIN_EMAIL}), lalu salin link/tokennya setelah login."
                            isDevProxy ->
                                "Browser dibuka ke Dev Preview ($resolvedBase). Pastikan Chrome memakai akun Google pemilik AI Studio, lalu selesaikan login & ketuk 'Buka Aplikasi Safar Tracking' atau salin link/tokennya."
                            else ->
                                "Browser dibuka ($resolvedBase). Setelah login Google selesai, ketuk 'Buka Aplikasi Safar Tracking' atau salin link/tokennya ke kolom di bawah."
                        }
                    )
                }
            }.onFailure {
                if (isLocalLoopback) {
                    localBrowserAuthServer.stop()
                }
                _uiState.update {
                    it.copy(
                        authInfoMessage = null,
                        authError = "Tidak dapat membuka browser untuk sinkronisasi Google."
                    )
                }
            }
        }
    }

    fun importGoogleSyncInput(rawInput: String, onSuccess: () -> Unit = {}) {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) {
            _uiState.update {
                it.copy(authError = "Tempel link safartracking://auth atau kode id_token dari browser terlebih dahulu.")
            }
            return
        }
        val extractedToken = if (
            trimmed.startsWith("safartracking://", ignoreCase = true) ||
            trimmed.startsWith("konvoiku://", ignoreCase = true) ||
            trimmed.contains("id_token=")
        ) {
            val uriString = if (trimmed.contains("://")) trimmed else "safartracking://auth?$trimmed"
            Uri.parse(uriString).getQueryParameter("id_token")?.trim().orEmpty()
        } else {
            trimmed
        }
        if (extractedToken.isBlank()) {
            _uiState.update {
                it.copy(authError = "Token Google tidak ditemukan pada teks yang ditempel. Pastikan menyalin seluruh link sinkronisasi.")
            }
            return
        }
        completeGoogleIdTokenSignIn(extractedToken, onSuccess)
    }

    fun handleIncomingIntent(intent: Intent?) {
        val alertAction = intent?.getStringExtra(EXTRA_ALERT_ACTION)
        if (!alertAction.isNullOrBlank()) {
            intent.removeExtra(EXTRA_ALERT_ACTION)
            when (alertAction) {
                ALERT_ACTION_OPEN_CHAT -> {
                    _uiState.update {
                        it.copy(
                            pendingOpenLiveMapFromAlert = it.activeRoom != null,
                            pendingOpenChatFromAlert = it.activeRoom != null
                        )
                    }
                }
                ALERT_ACTION_OPEN_MAP -> {
                    _uiState.update {
                        it.copy(pendingOpenLiveMapFromAlert = it.activeRoom != null)
                    }
                }
            }
        }
        val dataUri = intent?.data ?: return
        intent.data = null
        if ((dataUri.scheme == "safartracking" || dataUri.scheme == "konvoiku") && dataUri.host == "auth") {
            val idToken = dataUri.getQueryParameter("id_token")?.trim().orEmpty()
            val errorMsg = dataUri.getQueryParameter("error")?.trim()
            if (idToken.isNotBlank()) {
                completeGoogleIdTokenSignIn(idToken)
            } else if (!errorMsg.isNullOrBlank()) {
                _uiState.update {
                    it.copy(
                        isAuthLoading = false,
                        authError = errorMsg
                    )
                }
            }
        } else {
            val familyCode = syncRepo.extractFamilyInviteCode(dataUri.toString())
            val isFamilyInvite = !familyCode.isNullOrBlank() && (
                ((dataUri.scheme == "safartracking" || dataUri.scheme == "konvoiku") && dataUri.host == "family") ||
                    (dataUri.scheme == "https" && !dataUri.getQueryParameter("family").isNullOrBlank())
                )
            if (isFamilyInvite) {
                _uiState.update {
                    it.copy(
                        pendingFamilyInviteCode = familyCode.orEmpty(),
                        authError = null
                    )
                }
                return
            }

            val roomCode = extractRoomId(dataUri.toString())
            val isRoomInvite = roomCode.length >= 4 && (
                ((dataUri.scheme == "safartracking" || dataUri.scheme == "konvoiku") && dataUri.host == "join") ||
                    (dataUri.scheme == "https" && (
                        dataUri.host == "safartracking.id" ||
                            dataUri.host == "konvoiku.id" ||
                            dataUri.host?.endsWith(".run.app") == true ||
                            !dataUri.getQueryParameter("room").isNullOrBlank()
                        ))
                )
            if (isRoomInvite) {
                _uiState.update {
                    it.copy(
                        joinInput = roomCode,
                        joinError = null,
                        pendingInviteRoomId = roomCode,
                        selectedRole = UserRole.MEMBER
                    )
                }
            }
        }
    }

    fun consumePendingInviteNavigation(): String? {
        val pending = _uiState.value.pendingInviteRoomId ?: return null
        _uiState.update { it.copy(pendingInviteRoomId = null) }
        return pending
    }

    // --- Family Monitoring Actions ---

    private fun attachFamilyMonitorSubscription(grant: FamilyGrantInfo) {
        familyMonitorUnsubscribe?.invoke()
        familyMonitorUnsubscribe = syncRepo.subscribeToFamilyMonitor(
            grant = grant,
            onSnapshotUpdate = { snap ->
                _uiState.update { it.copy(familyMonitorSnapshot = snap, familyMonitorError = null) }
            },
            onError = { errMsg ->
                _uiState.update { it.copy(familyMonitorError = errMsg) }
            }
        )
    }

    fun signInWithGoogleForFamily(
        activity: Activity?,
        inviteInput: String,
        onSuccess: () -> Unit = {}
    ) {
        val cleanCode = syncRepo.extractFamilyInviteCode(inviteInput)
        if (cleanCode.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    authError = "Masukkan kode atau link pantauan keluarga yang valid (contoh: FAM-XXXXXX)."
                )
            }
            return
        }
        pendingFamilyRedemptionCode = cleanCode
        pendingFamilyRedemptionName = null
        signInWithGoogle(activity) {
            if (_uiState.value.isFamilyAccount) {
                onSuccess()
            }
        }
    }

    fun openGoogleBrowserSyncForFamily(
        context: Context,
        inviteInput: String,
        customBaseUrl: String? = null,
        allowDevProxyFallback: Boolean = false
    ) {
        val cleanCode = syncRepo.extractFamilyInviteCode(inviteInput)
        if (cleanCode.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    authError = "Masukkan kode atau link pantauan keluarga yang valid (contoh: FAM-XXXXXX) sebelum masuk Google."
                )
            }
            return
        }
        pendingFamilyRedemptionCode = cleanCode
        pendingFamilyRedemptionName = null
        openGoogleBrowserSync(context, customBaseUrl, allowDevProxyFallback)
    }

    fun signInOrUpEmailForFamily(
        isSignUp: Boolean,
        fullName: String,
        email: String,
        password: String,
        inviteInput: String,
        onSuccess: () -> Unit = {}
    ) {
        val cleanCode = syncRepo.extractFamilyInviteCode(inviteInput)
        if (cleanCode.isNullOrBlank()) {
            _uiState.update {
                it.copy(authError = "Masukkan kode atau link pantauan keluarga yang valid (contoh: FAM-XXXXXX).")
            }
            return
        }
        val cleanName = fullName.trim()
        val cleanEmail = normalizeEmail(email)
        if (isSignUp && cleanName.length < 2) {
            _uiState.update { it.copy(authError = "Nama lengkap keluarga minimal 2 karakter.") }
            return
        }
        if (!cleanEmail.contains("@") || !cleanEmail.contains(".")) {
            _uiState.update { it.copy(authError = "Format email tidak valid.") }
            return
        }
        if (password.length < 6) {
            _uiState.update { it.copy(authError = "Kata sandi minimal 6 karakter.") }
            return
        }

        viewModelScope.launch {
            isHandlingFamilyEmailFlow = true
            _uiState.update {
                it.copy(
                    isAuthLoading = true,
                    authError = null,
                    authInfoMessage = null
                )
            }
            try {
                val authRes = if (isSignUp) {
                    syncRepo.signUpWithEmail(cleanName, cleanEmail, password)
                } else {
                    syncRepo.signInWithEmail(cleanEmail, password)
                }
                if (authRes.isFailure) {
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            authError = mapAuthError(authRes.exceptionOrNull())
                        )
                    }
                    return@launch
                }
                val uid = authRes.getOrThrow()
                val displayName = cleanName.ifBlank {
                    syncRepo.currentUser()?.displayName?.trim().orEmpty()
                }.ifBlank { cleanEmail.substringBefore("@") }.ifBlank { "Keluarga Jamaah" }

                val grantRes = syncRepo.redeemFamilyInviteLink(cleanCode, uid, displayName)
                if (grantRes.isSuccess) {
                    val grant = grantRes.getOrThrow()
                    pendingFamilyRedemptionCode = null
                    pendingFamilyRedemptionName = null
                    saveActiveSession(displayName, cleanEmail, AuthProviderType.EMAIL, isGuest = false)
                    _uiState.update { state ->
                        state.copy(
                            isCloudSyncConnected = syncRepo.isAvailable(),
                            isLoggedIn = true,
                            authUserName = displayName,
                            authUserEmail = cleanEmail,
                            authProvider = AuthProviderType.EMAIL,
                            isGuestMode = false,
                            isAuthLoading = false,
                            authError = null,
                            pendingFamilyInviteCode = "",
                            familyGrant = grant,
                            familyMonitorError = null
                        )
                    }
                    attachFamilyMonitorSubscription(grant)
                    withContext(Dispatchers.Main) {
                        onSuccess()
                    }
                } else {
                    syncRepo.signOutAuth()
                    clearActiveSession()
                    _uiState.update { state ->
                        state.copy(
                            isLoggedIn = false,
                            isAuthLoading = false,
                            familyGrant = null,
                            familyMonitorSnapshot = null,
                            authError = grantRes.exceptionOrNull()?.message
                                ?: "Kode atau link pantauan keluarga tidak valid."
                        )
                    }
                }
            } finally {
                isHandlingFamilyEmailFlow = false
            }
        }
    }

    fun logoutFamilyMonitor() {
        logoutUser()
    }

    private fun attachFamilyLinkSubscription(roomId: String, uid: String) {
        familyLinkUnsubscribe?.invoke()
        familyLinkUnsubscribe = syncRepo.subscribeToMyFamilyLink(roomId, uid) { link ->
            _uiState.update { it.copy(myFamilyLink = link) }
        }
    }

    fun generateMyFamilyLink() {
        val state = _uiState.value
        val room = state.activeRoom ?: return
        if (!state.planEntitlements.canUseFamilyMonitor) {
            openUpgradePlansModal(
                "Pantauan Keluarga (Live Family Monitor) khusus untuk Member Bulanan dan Member Tahunan."
            )
            return
        }
        if (!room.isSyncedRoom) {
            _uiState.update {
                it.copy(
                    familyLinkError = "Link pantauan keluarga hanya tersedia pada Room Cloud (terkoneksi Firebase)."
                )
            }
            return
        }
        val uid = syncRepo.currentUid()
        if (uid.isNullOrBlank()) {
            _uiState.update {
                it.copy(familyLinkError = "Sesi akun cloud tidak ditemukan. Masuk terlebih dahulu.")
            }
            return
        }
        val self = room.members.firstOrNull { it.id == uid || it.isCurrentUser }
        val targetName = self?.fullName?.ifBlank { state.vehicleProfile.fullName }
            ?: state.vehicleProfile.fullName.ifBlank { state.authUserName }.ifBlank { "Jamaah" }
        val targetVehicle = self?.vehicleDetail?.ifBlank { state.vehicleProfile.displayVehicleLabel }
            ?: state.vehicleProfile.displayVehicleLabel
        val preset = self?.avatarPreset ?: state.vehicleProfile.avatarPreset

        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingFamilyLink = true, familyLinkError = null) }
            val res = syncRepo.createOrGetFamilyInviteLink(
                roomId = room.roomId,
                roomTitle = room.roomTitle,
                targetUid = uid,
                targetName = targetName,
                targetVehicleDetail = targetVehicle,
                targetAvatarPreset = preset,
                destinationName = state.routeConfig.destinationName
            )
            _uiState.update { cur ->
                if (res.isSuccess) {
                    cur.copy(
                        isGeneratingFamilyLink = false,
                        myFamilyLink = res.getOrThrow(),
                        familyLinkError = null
                    )
                } else {
                    cur.copy(
                        isGeneratingFamilyLink = false,
                        familyLinkError = res.exceptionOrNull()?.message
                            ?: "Gagal membuat link pantauan keluarga."
                    )
                }
            }
        }
    }

    fun regenerateMyFamilyLink() {
        val state = _uiState.value
        val room = state.activeRoom ?: return
        if (!room.isSyncedRoom) return
        val uid = syncRepo.currentUid() ?: return
        val self = room.members.firstOrNull { it.id == uid || it.isCurrentUser }
        val targetName = self?.fullName?.ifBlank { state.vehicleProfile.fullName }
            ?: state.vehicleProfile.fullName.ifBlank { state.authUserName }.ifBlank { "Jamaah" }
        val targetVehicle = self?.vehicleDetail?.ifBlank { state.vehicleProfile.displayVehicleLabel }
            ?: state.vehicleProfile.displayVehicleLabel
        val preset = self?.avatarPreset ?: state.vehicleProfile.avatarPreset
        val previousCode = state.myFamilyLink?.inviteCode

        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingFamilyLink = true, familyLinkError = null) }
            val res = syncRepo.regenerateFamilyInviteLink(
                previousInviteCode = previousCode,
                roomId = room.roomId,
                roomTitle = room.roomTitle,
                targetUid = uid,
                targetName = targetName,
                targetVehicleDetail = targetVehicle,
                targetAvatarPreset = preset,
                destinationName = state.routeConfig.destinationName
            )
            _uiState.update { cur ->
                if (res.isSuccess) {
                    cur.copy(
                        isGeneratingFamilyLink = false,
                        myFamilyLink = res.getOrThrow(),
                        familyLinkError = null
                    )
                } else {
                    cur.copy(
                        isGeneratingFamilyLink = false,
                        familyLinkError = res.exceptionOrNull()?.message
                            ?: "Gagal memperbarui kode pantauan keluarga."
                    )
                }
            }
        }
    }

    fun revokeMyFamilyLink() {
        val link = _uiState.value.myFamilyLink ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingFamilyLink = true, familyLinkError = null) }
            val res = syncRepo.revokeFamilyInviteLink(link.inviteCode)
            _uiState.update { cur ->
                if (res.isSuccess) {
                    cur.copy(
                        isGeneratingFamilyLink = false,
                        myFamilyLink = null,
                        familyLinkError = null
                    )
                } else {
                    cur.copy(
                        isGeneratingFamilyLink = false,
                        familyLinkError = res.exceptionOrNull()?.message
                            ?: "Gagal menonaktifkan link keluarga."
                    )
                }
            }
        }
    }

    fun signInWithFacebook(activity: Activity?, onSuccess: () -> Unit = {}) {
        if (activity == null) {
            _uiState.update { it.copy(authError = "Tidak dapat membuka login Facebook.") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAuthLoading = true,
                    authError = null,
                    authInfoMessage = null
                )
            }
            val result = syncRepo.signInWithFacebookProvider(activity)
            if (result.isSuccess) {
                val user = result.getOrThrow()
                syncFirebaseUserProfile(user, AuthProviderType.FACEBOOK)
                _uiState.update {
                    it.copy(
                        isAuthLoading = false,
                        authInfoMessage = "Akun Facebook berhasil disinkronkan!"
                    )
                }
                onSuccess()
            } else {
                _uiState.update {
                    it.copy(
                        isAuthLoading = false,
                        authError = mapAuthError(result.exceptionOrNull())
                    )
                }
            }
        }
    }

    fun sendPasswordReset(email: String) {
        val cleanEmail = normalizeEmail(email)
        if (!cleanEmail.contains("@") || !cleanEmail.contains(".")) {
            _uiState.update {
                it.copy(authError = "Masukkan alamat email terlebih dahulu untuk reset kata sandi.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthLoading = true, authError = null, authInfoMessage = null) }
            val result = syncRepo.sendPasswordReset(cleanEmail)
            _uiState.update {
                if (result.isSuccess) {
                    it.copy(
                        isAuthLoading = false,
                        authInfoMessage = "Email reset kata sandi telah dikirim ke $cleanEmail."
                    )
                } else {
                    it.copy(
                        isAuthLoading = false,
                        authError = mapAuthError(result.exceptionOrNull())
                    )
                }
            }
        }
    }

    fun signUpWithEmail(
        fullName: String,
        email: String,
        password: String,
        onSuccess: () -> Unit = {}
    ) {
        val cleanName = fullName.trim()
        val cleanEmail = normalizeEmail(email)
        if (cleanName.length < 2) {
            _uiState.update { it.copy(authError = "Nama lengkap minimal 2 karakter.") }
            return
        }
        if (!cleanEmail.contains("@") || !cleanEmail.contains(".")) {
            _uiState.update { it.copy(authError = "Format email tidak valid.") }
            return
        }
        if (password.length < 6) {
            _uiState.update { it.copy(authError = "Kata sandi minimal 6 karakter.") }
            return
        }

        viewModelScope.launch {
            isHandlingEmailAuthFlow = true
            _uiState.update { it.copy(isAuthLoading = true, authError = null) }
            try {
                val result = syncRepo.signUpWithEmail(cleanName, cleanEmail, password)
                if (result.isSuccess) {
                    val uid = result.getOrThrow()
                    val existing = loadProfileByEmail(cleanEmail)
                    val merged = (existing ?: VehicleProfile()).copy(
                        fullName = cleanName,
                        email = cleanEmail,
                        authProvider = AuthProviderType.EMAIL
                    )
                    saveProfileByEmail(merged)
                    saveActiveSession(cleanName, cleanEmail, AuthProviderType.EMAIL, isGuest = false)
                    syncRepo.saveUserPrivateProfile(uid, merged)
                    val isVerifiedAdmin = syncRepo.isVerifiedAdminSession()
                    _uiState.update { state ->
                        state.copy(
                            isLoggedIn = true,
                            authUserName = cleanName,
                            authUserEmail = cleanEmail,
                            authProvider = AuthProviderType.EMAIL,
                            isGuestMode = false,
                            isVerifiedAdmin = isVerifiedAdmin,
                            isAuthLoading = false,
                            authError = null,
                            familyGrant = null,
                            familyMonitorSnapshot = null,
                            vehicleProfile = merged
                        )
                    }
                    pushPresenceSnapshotNow()
                    refreshTourLeaderEligibility(cleanEmail)
                    attachSubscriptionObservers(uid, isVerifiedAdmin)
                    onSuccess()
                } else {
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            authError = mapAuthError(result.exceptionOrNull())
                        )
                    }
                }
            } finally {
                isHandlingEmailAuthFlow = false
            }
        }
    }

    fun signInWithEmail(
        email: String,
        password: String,
        onSuccess: () -> Unit = {}
    ) {
        val cleanEmail = normalizeEmail(email)
        if (!cleanEmail.contains("@") || !cleanEmail.contains(".")) {
            _uiState.update { it.copy(authError = "Format email tidak valid.") }
            return
        }
        if (password.isBlank()) {
            _uiState.update { it.copy(authError = "Masukkan kata sandi akun Anda.") }
            return
        }

        viewModelScope.launch {
            isHandlingEmailAuthFlow = true
            _uiState.update { it.copy(isAuthLoading = true, authError = null) }
            try {
                val result = syncRepo.signInWithEmail(cleanEmail, password)
                if (result.isSuccess) {
                    val uid = result.getOrThrow()
                    val existingFamilyGrant = syncRepo.loadActiveFamilyGrant(uid)
                    if (existingFamilyGrant != null) {
                        val famName = syncRepo.currentUser()?.displayName?.trim()
                            ?.ifBlank { cleanEmail.substringBefore("@") }
                            ?: cleanEmail.substringBefore("@").ifBlank { "Keluarga Jamaah" }
                        saveActiveSession(famName, cleanEmail, AuthProviderType.EMAIL, isGuest = false)
                        _uiState.update { state ->
                            state.copy(
                                isLoggedIn = true,
                                authUserName = famName,
                                authUserEmail = cleanEmail,
                                authProvider = AuthProviderType.EMAIL,
                                isGuestMode = false,
                                isAuthLoading = false,
                                authError = null,
                                familyGrant = existingFamilyGrant,
                                familyMonitorError = null
                            )
                        }
                        attachFamilyMonitorSubscription(existingFamilyGrant)
                        onSuccess()
                        return@launch
                    }

                    val rawCloudProfile = syncRepo.loadUserPrivateProfile(uid)
                    val cloudEmailNorm = normalizeEmail(rawCloudProfile?.email.orEmpty())
                    val isCloudEmailMismatched = rawCloudProfile != null &&
                        cloudEmailNorm.isNotBlank() &&
                        cloudEmailNorm != cleanEmail
                    val cloudProfile = if (isCloudEmailMismatched) null else rawCloudProfile
                    val localProfile = loadProfileByEmail(cleanEmail)
                    val baseProfile = when {
                        cloudProfile != null -> mergeProfiles(cloudProfile, localProfile)
                        localProfile != null -> localProfile
                        else -> VehicleProfile()
                    }
                    val firebaseDisplayName = syncRepo.currentUser()?.displayName?.trim().orEmpty()
                    val resolvedName = baseProfile.fullName.ifBlank { firebaseDisplayName }
                        .ifBlank { cleanEmail.substringBefore("@") }
                    val syncedProfile = baseProfile.copy(
                        fullName = resolvedName,
                        email = cleanEmail,
                        authProvider = AuthProviderType.EMAIL
                    )
                    saveProfileByEmail(syncedProfile)
                    saveActiveSession(resolvedName, cleanEmail, AuthProviderType.EMAIL, isGuest = false)
                    if (cloudProfile == null || cloudEmailNorm != cleanEmail) {
                        syncRepo.saveUserPrivateProfile(uid, syncedProfile)
                    }
                    val isVerifiedAdmin = syncRepo.isVerifiedAdminSession()
                    _uiState.update { state ->
                        state.copy(
                            isLoggedIn = true,
                            authUserName = resolvedName,
                            authUserEmail = cleanEmail,
                            authProvider = AuthProviderType.EMAIL,
                            isGuestMode = false,
                            isVerifiedAdmin = isVerifiedAdmin,
                            isAuthLoading = false,
                            authError = null,
                            familyGrant = null,
                            familyMonitorSnapshot = null,
                            vehicleProfile = syncedProfile
                        )
                    }
                    pushPresenceSnapshotNow()
                    refreshTourLeaderEligibility(cleanEmail)
                    attachSubscriptionObservers(uid, isVerifiedAdmin)
                    val cloudTrips = syncRepo.loadUserTrips(uid)
                    mergeCloudTrips(cloudTrips)
                    tryRestorePersistedSyncedRoom(uid)
                    onSuccess()
                } else {
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            authError = mapAuthError(result.exceptionOrNull())
                        )
                    }
                }
            } finally {
                isHandlingEmailAuthFlow = false
            }
        }
    }

    fun loginWithSocialProvider(
        provider: AuthProviderType,
        fullName: String,
        email: String,
        instagramHandle: String = "",
        onSuccess: () -> Unit = {}
    ) {
        val cleanHandle = instagramHandle.trim().removePrefix("@")
        val resolvedEmail = normalizeEmail(email).ifBlank {
            if (provider == AuthProviderType.INSTAGRAM && cleanHandle.isNotBlank()) {
                "${cleanHandle.lowercase(Locale.ROOT)}@instagram.konvoiku.id"
            } else {
                "pengendara.${provider.id}@konvoiku.id"
            }
        }
        val existing = loadProfileByEmail(resolvedEmail)
        val resolvedName = fullName.trim().ifBlank {
            existing?.fullName?.ifBlank {
                if (cleanHandle.isNotBlank()) "@$cleanHandle" else "Rider ${provider.label}"
            } ?: "Rider ${provider.label}"
        }
        val merged = (existing ?: VehicleProfile()).copy(
            fullName = resolvedName,
            email = resolvedEmail,
            authProvider = provider,
            instagramHandle = cleanHandle.ifBlank { existing?.instagramHandle.orEmpty() }
        )
        saveProfileByEmail(merged)
        saveActiveSession(resolvedName, resolvedEmail, provider, isGuest = false)

        _uiState.update { state ->
            state.copy(
                isLoggedIn = true,
                authUserName = resolvedName,
                authUserEmail = resolvedEmail,
                authProvider = provider,
                isGuestMode = false,
                authError = null,
                vehicleProfile = merged
            )
        }

        if (syncRepo.isAvailable()) {
            viewModelScope.launch {
                val uid = syncRepo.ensureSignedInUid()
                if (uid != null) {
                    syncRepo.saveUserPrivateProfile(uid, merged)
                    pushPresenceSnapshotNow()
                }
            }
        }
        onSuccess()
    }

    fun saveAndSyncCustomizedProfile(profile: VehicleProfile) {
        val cleanEmail = normalizeEmail(profile.email).ifBlank {
            normalizeEmail(_uiState.value.authUserEmail)
        }
        val cleanName = profile.fullName.trim().ifBlank { "Jamaah Safar Tracking" }
        val resolvedProvider = if (profile.authProvider == AuthProviderType.LOCAL) {
            _uiState.value.authProvider
        } else {
            profile.authProvider
        }
        val cleaned = profile.copy(
            fullName = cleanName,
            email = cleanEmail,
            authProvider = resolvedProvider,
            licensePlate = profile.licensePlate.trim().uppercase(),
            passportNumber = profile.passportNumber.trim().uppercase().take(32)
        )
        saveProfileByEmail(cleaned)
        saveActiveSession(cleanName, cleanEmail, resolvedProvider, _uiState.value.isGuestMode)

        _uiState.update { state ->
            val updatedRoom = state.activeRoom?.let { room ->
                room.copy(
                    members = room.members.map { m ->
                        if (m.isCurrentUser) {
                            m.copy(
                                fullName = cleanName,
                                vehicleType = cleaned.vehicleType,
                                vehicleDetail = cleaned.displayVehicleLabel,
                                licensePlate = cleaned.licensePlate.ifBlank { m.licensePlate },
                                emergencyContact = cleaned.emergencyContact.ifBlank { m.emergencyContact },
                                avatarPreset = cleaned.avatarPreset,
                                avatarPhotoUri = cleaned.avatarPhotoUri
                            )
                        } else m
                    }
                )
            }
            state.copy(
                isSavingProfile = syncRepo.isAvailable(),
                authUserName = cleanName,
                authUserEmail = cleanEmail,
                authProvider = resolvedProvider,
                vehicleProfile = cleaned,
                activeRoom = updatedRoom,
                profileSyncMessage = if (!syncRepo.isAvailable()) {
                    "Profil tersimpan & disinkronkan ke $cleanEmail (penyimpanan lokal)."
                } else null
            )
        }

        if (syncRepo.isAvailable()) {
            viewModelScope.launch {
                val uid = syncRepo.ensureSignedInUid()
                val syncedCloud = if (uid != null) {
                    syncRepo.saveUserPrivateProfile(uid, cleaned)
                } else false
                val targetLabel = cleanEmail.ifBlank { "akun Anda" }
                _uiState.update {
                    it.copy(
                        isSavingProfile = false,
                        profileSyncMessage = if (syncedCloud) {
                            "Profil berhasil disimpan & disinkronkan ke cloud ($targetLabel)."
                        } else {
                            "Profil tersimpan untuk $targetLabel (perangkat)."
                        }
                    )
                }
            }
        }
    }

    private fun mapAuthError(err: Throwable?): String {
        val msg = err?.message.orEmpty().lowercase(Locale.ROOT)
        return when {
            syncRepo.isOperationNotAllowedError(err) ->
                "Metode Email/Tamu Cloud belum diaktifkan di Firebase Console (Authentication → Sign-in method). Saat ini hanya Google Sign-In yang aktif."
            msg.contains("already in use") || msg.contains("email_exists") ->
                "Email sudah terdaftar. Silakan pindah ke tab Masuk."
            msg.contains("wrong password") || msg.contains("invalid_login_credentials") || msg.contains("invalid credential") ->
                "Email atau kata sandi tidak sesuai."
            msg.contains("user not found") || msg.contains("no user record") ->
                "Akun email belum terdaftar. Silakan pilih Daftar terlebih dahulu."
            msg.contains("weak-password") || msg.contains("at least 6") ->
                "Kata sandi terlalu lemah (minimal 6 karakter)."
            msg.contains("network") ->
                "Koneksi internet bermasalah. Periksa jaringan Anda."
            else -> err?.message ?: "Autentikasi gagal. Periksa kembali data Anda."
        }
    }

    fun loginUser(fullName: String, email: String, isGuest: Boolean = false) {
        val cleanName = fullName.trim().ifBlank { "Jamaah Safar Tracking" }
        val cleanEmail = normalizeEmail(email)
        val savedProfile = loadProfileByEmail(cleanEmail)
        val merged = (savedProfile ?: VehicleProfile()).copy(
            fullName = savedProfile?.fullName?.ifBlank { cleanName } ?: cleanName,
            email = cleanEmail,
            authProvider = AuthProviderType.LOCAL
        )
        saveProfileByEmail(merged)
        saveActiveSession(merged.fullName, cleanEmail, AuthProviderType.LOCAL, isGuest)
        _uiState.update { state ->
            state.copy(
                isLoggedIn = true,
                authUserName = merged.fullName,
                authUserEmail = cleanEmail,
                authProvider = AuthProviderType.LOCAL,
                isGuestMode = isGuest,
                authError = null,
                vehicleProfile = merged
            )
        }
        if (syncRepo.isAvailable()) {
            viewModelScope.launch {
                val uid = syncRepo.ensureSignedInUid()
                if (uid != null) {
                    syncRepo.saveUserPrivateProfile(uid, merged)
                    pushPresenceSnapshotNow()
                }
            }
        }
    }

    fun logoutUser() {
        val activeGrantUid = if (_uiState.value.familyGrant?.active == true) {
            syncRepo.currentUid()
        } else null
        roomUnsubscribe?.invoke()
        roomUnsubscribe = null
        familyLinkUnsubscribe?.invoke()
        familyLinkUnsubscribe = null
        familyMonitorUnsubscribe?.invoke()
        familyMonitorUnsubscribe = null
        pendingFamilyRedemptionCode = null
        pendingFamilyRedemptionName = null
        isHandlingFamilyEmailFlow = false
        isHandlingEmailAuthFlow = false
        inFlightGoogleIdToken = ""
        lastCompletedGoogleIdToken = ""
        localBrowserAuthServer.stop()
        lastNotifiedMissingSig = ""
        recordedTrackPoints.clear()
        lastComputedRouteSig = ""
        voiceTimerJob?.cancel()
        releaseVoiceRecorder(deleteFile = true)
        stopVoicePlayback()
        stopAdminMonitoring()
        if (activeGrantUid != null) {
            viewModelScope.launch {
                syncRepo.clearFamilyGrant(activeGrantUid)
                syncRepo.signOutAuth()
            }
        } else {
            syncRepo.signOutAuth()
        }
        clearPersistedActiveRoom()
        SafarBackgroundService.stop(getApplication<Application>().applicationContext)
        BackgroundKeepAliveBridge.fullName = ""
        BackgroundKeepAliveBridge.email = ""
        clearActiveSession()
        _uiState.update { state ->
            state.copy(
                isLoggedIn = false,
                authUserName = "",
                authUserEmail = "",
                authProvider = AuthProviderType.LOCAL,
                isGuestMode = false,
                isVerifiedAdmin = false,
                isPrimarySuperAdmin = false,
                myStaffAccess = MyStaffAccessState(),
                adminStaffList = emptyList(),
                authError = null,
                authInfoMessage = null,
                showGoogleBrowserFallback = false,
                showOwnerDevPreviewFallback = false,
                pendingFamilyInviteCode = "",
                pendingInviteRoomId = null,
                profileSyncMessage = null,
                vehicleProfile = VehicleProfile(),
                adminPresenceList = emptyList(),
                adminRooms = emptyList(),
                adminUsers = emptyList(),
                adminTourLeaders = emptyList(),
                isRegisteredTourLeader = false,
                tourLeaderFeedback = null,
                isAdminMonitoringLoading = false,
                adminMonitorError = null,
                activeRoom = null,
                selectedRole = null,
                lastCompletedTrip = null,
                sosState = SosEmergencyState(),
                missingPilgrimAlert = MissingPilgrimAlertState(),
                isMissingPilgrimSimActive = false,
                myFamilyLink = null,
                isGeneratingFamilyLink = false,
                familyLinkError = null,
                familyGrant = null,
                familyMonitorSnapshot = null,
                familyMonitorError = null,
                messages = emptyList(),
                roomActivities = emptyList(),
                roomActivityProgress = emptyMap(),
                manasikProgress = loadLocalManasikProgress(""),
                mySubscription = null,
                monthlyRoomUsage = null,
                effectivePlanTier = PlanTier.FREE,
                activeRoomExpiryEval = RoomExpiryEvaluation(),
                activeUpgradeWarningMsg = null,
                aiQuestionsUsedToday = readAiUsageCounter(null),
                showUpgradePlansModal = false,
                upgradeModalReason = null,
                adminSubscriptionsByUid = emptyMap(),
                isSavingAdminSubscriptionUid = null,
                activeFloatingNotification = null,
                activePopupNotification = null,
                isChatSheetOpen = false,
                pendingOpenChatFromAlert = false,
                pendingOpenLiveMapFromAlert = false,
                myStoreOrders = emptyList(),
                adminStoreOrders = emptyList(),
                storeCart = emptyList(),
                storeAppliedPromoCode = "",
                isStoreBusy = false,
                storeFeedback = null,
                storeError = null,
                myUmrahBookings = emptyList(),
                adminUmrahBookings = emptyList(),
                isUmrahBusy = false,
                umrahFeedback = null,
                umrahError = null
            )
        }
        stopStoreSubscriptions()
        stopUmrahSubscriptions()
        lastNotifiedAdminAnnouncementSig = ""
        seededChatRoomId = ""
        seenChatMessageIds.clear()
        lastNotifiedBroadcastId = ""
        tourLeaderEligibilityUnsubscribe?.invoke()
        tourLeaderEligibilityUnsubscribe = null
        staffAccessUnsubscribe?.invoke()
        staffAccessUnsubscribe = null
        subscriptionUnsubscribe?.invoke()
        subscriptionUnsubscribe = null
        monthlyUsageUnsubscribe?.invoke()
        monthlyUsageUnsubscribe = null
    }

    fun isFullAdminSession(): Boolean {
        val state = _uiState.value
        if (syncRepo.isVerifiedAdminSession()) return true
        val firebaseUser = syncRepo.currentUser()
        val verified = firebaseUser != null &&
            !firebaseUser.isAnonymous &&
            !syncRepo.isDeviceCloudGuestUser(firebaseUser) &&
            firebaseUser.isEmailVerified
        return verified && state.myStaffAccess.active && state.myStaffAccess.role == ResolvedStaffRole.CO_SUPER_ADMIN
    }

    fun isTravelAdminSession(): Boolean {
        val state = _uiState.value
        if (isFullAdminSession()) return false
        val firebaseUser = syncRepo.currentUser()
        val verified = firebaseUser != null &&
            !firebaseUser.isAnonymous &&
            !syncRepo.isDeviceCloudGuestUser(firebaseUser) &&
            firebaseUser.isEmailVerified
        return verified && state.myStaffAccess.active && state.myStaffAccess.role == ResolvedStaffRole.ADMIN_TRAVEL
    }

    fun canCreateRoom(): Boolean {
        val state = _uiState.value
        if (isFullAdminSession()) return true
        val firebaseUser = syncRepo.currentUser()
        val hasCloudAccount = firebaseUser != null &&
            !firebaseUser.isAnonymous &&
            !syncRepo.isDeviceCloudGuestUser(firebaseUser) &&
            !state.isGuestMode
        if (!hasCloudAccount) return false
        val access = state.myStaffAccess
        val staffCanCreate = firebaseUser!!.isEmailVerified && access.active && (
            access.role == ResolvedStaffRole.MUTAWWIF ||
                access.role == ResolvedStaffRole.CO_SUPER_ADMIN ||
                (access.role == ResolvedStaffRole.ADMIN_TRAVEL && access.permissions.canCreateRooms)
            )
        return syncRepo.isAdminEmail(state.authUserEmail) || state.isRegisteredTourLeader || staffCanCreate
    }

    private fun refreshTourLeaderEligibility(email: String?) {
        tourLeaderEligibilityUnsubscribe?.invoke()
        tourLeaderEligibilityUnsubscribe = null
        staffAccessUnsubscribe?.invoke()
        staffAccessUnsubscribe = null
        val firebaseUser = syncRepo.currentUser()
        val hasCloudAccount = firebaseUser != null &&
            !firebaseUser.isAnonymous &&
            !syncRepo.isDeviceCloudGuestUser(firebaseUser)
        val clean = normalizeEmail(email.orEmpty())
        val isPrimary = syncRepo.isVerifiedAdminSession()
        if (!hasCloudAccount || clean.isBlank()) {
            _uiState.update {
                it.copy(
                    isRegisteredTourLeader = false,
                    isPrimarySuperAdmin = isPrimary,
                    myStaffAccess = MyStaffAccessState()
                )
            }
            return
        }
        tourLeaderEligibilityUnsubscribe = syncRepo.subscribeToTourLeaderEligibility(clean) { eligible ->
            _uiState.update { it.copy(isRegisteredTourLeader = eligible) }
        }
        staffAccessUnsubscribe = syncRepo.subscribeToMyStaffAccess(
            rawEmail = clean,
            emailVerified = firebaseUser!!.isEmailVerified
        ) { access ->
            _uiState.update { state ->
                val isFullAdmin = isPrimary || (
                    firebaseUser.isEmailVerified &&
                        access.active &&
                        access.role == ResolvedStaffRole.CO_SUPER_ADMIN
                    )
                state.copy(
                    myStaffAccess = access,
                    isPrimarySuperAdmin = isPrimary,
                    isVerifiedAdmin = isFullAdmin,
                    effectivePlanTier = SubscriptionPlanCatalog.resolveEffectivePlanTier(
                        state.mySubscription,
                        isFullAdmin
                    )
                )
            }
        }
    }

    fun selectRole(role: UserRole) {
        if (role == UserRole.TOUR_LEADER && !canCreateRoom()) {
            _uiState.update {
                it.copy(
                    selectedRole = UserRole.MEMBER,
                    authError = "Menu Buat Rombongan Baru hanya tersedia untuk Ketua Rombongan yang emailnya terdaftar oleh Admin."
                )
            }
            return
        }
        _uiState.update { it.copy(selectedRole = role) }
    }

    fun updateVehicleProfile(
        fullName: String? = null,
        vehicleType: VehicleType? = null,
        vehicleDetail: String? = null,
        licensePlate: String? = null,
        passportNumber: String? = null,
        emergencyContact: String? = null,
        avatarPreset: AvatarPreset? = null,
        avatarPhotoUri: String? = null,
        clearPhoto: Boolean = false
    ) {
        _uiState.update { state ->
            val current = state.vehicleProfile
            state.copy(
                vehicleProfile = current.copy(
                    fullName = fullName ?: current.fullName,
                    vehicleType = vehicleType ?: current.vehicleType,
                    vehicleDetail = vehicleDetail ?: current.vehicleDetail,
                    licensePlate = (licensePlate ?: current.licensePlate).uppercase(),
                    passportNumber = (passportNumber ?: current.passportNumber).uppercase().take(32),
                    emergencyContact = emergencyContact ?: current.emergencyContact,
                    avatarPreset = avatarPreset ?: current.avatarPreset,
                    avatarPhotoUri = if (clearPhoto) null else (avatarPhotoUri ?: current.avatarPhotoUri)
                )
            )
        }
    }

    fun createNewTourRoom(
        customTitle: String = "Safar Rombongan Umroh",
        onSuccess: () -> Unit = {}
    ) {
        val state = _uiState.value
        if (!canCreateRoom()) {
            val msg = "Hanya Ketua Rombongan yang emailnya terdaftar oleh Admin yang dapat membuat rombongan baru."
            _uiState.update {
                it.copy(authError = msg, roomSetupError = msg)
            }
            return
        }
        if (!state.globalConfig.allowNewRooms && !isFullAdminSession()) {
            val msg = "Pembuatan room baru sedang dijeda sementara oleh Admin Backend."
            _uiState.update {
                it.copy(authError = msg, roomSetupError = msg)
            }
            return
        }
        val entitlements = state.planEntitlements
        val monthlyCap = entitlements.maxRoomsPerMonth
        if (monthlyCap != null && state.monthlyRoomsCreated >= monthlyCap && !isFullAdminSession()) {
            val msg = "Kuota pembuatan room bulan ini (${state.monthlyRoomsCreated}/$monthlyCap room untuk ${entitlements.name}) telah tercapai."
            _uiState.update { it.copy(roomSetupError = msg) }
            openUpgradePlansModal(msg)
            return
        }
        val profile = state.vehicleProfile
        val routeConfig = state.routeConfig
        val roomCode = generateUniqueRoomId()
        val roomPassword = generateRandomRoomPassword()
        val inviteUrl = "https://safartracking.id/join/$roomCode"
        val firstWp = routeConfig.waypoints.firstOrNull()
        val startLat = if (routeConfig.originLockedByLeader && firstWp != null) {
            firstWp.latitude
        } else {
            state.userGpsLat ?: firstWp?.latitude ?: 21.4180
        }
        val startLng = if (routeConfig.originLockedByLeader && firstWp != null) {
            firstWp.longitude
        } else {
            state.userGpsLng ?: firstWp?.longitude ?: 39.8275
        }
        lastComputedRouteSig = ""
        seedRecordedTrackFromStart(startLat, startLng)

        if (syncRepo.isAvailable()) {
            viewModelScope.launch {
                _uiState.update { it.copy(isCreatingRoom = true, roomSetupError = null) }
                val authResult = syncRepo.ensureSignedInUidResult()
                val uid = authResult.getOrNull()
                val currentAuthUser = syncRepo.currentUser()
                if (uid == null || currentAuthUser == null || currentAuthUser.isAnonymous || syncRepo.isDeviceCloudGuestUser(currentAuthUser)) {
                    val authErr = authResult.exceptionOrNull()
                    val reason = authErr?.localizedMessage
                        ?.takeIf { it.isNotBlank() }
                        ?.let { " ($it)" }
                        .orEmpty()
                    val friendlyError = when {
                        uid != null && (currentAuthUser?.isAnonymous == true || syncRepo.isDeviceCloudGuestUser(currentAuthUser)) ->
                            "Sesi Google Anda belum aktif (terdeteksi akun tamu perangkat). Silakan Logout lalu masuk kembali dengan akun Google yang terdaftar sebagai Ketua Rombongan."
                        syncRepo.isOperationNotAllowedError(authErr) ->
                            "Mode Tamu Cloud belum diaktifkan di Firebase Console. Masuk Google di halaman Login untuk Room Cloud Live, aktifkan Anonymous/Email Auth di Firebase Console, atau ketuk 'Atau Buat Room Lokal (Offline)' di bawah."
                        else ->
                            "Autentikasi cloud belum terhubung$reason. Pastikan internet aktif atau ketuk 'Atau Buat Room Lokal (Offline)' di bawah."
                    }
                    _uiState.update {
                        it.copy(
                            isCreatingRoom = false,
                            roomSetupError = friendlyError
                        )
                    }
                    return@launch
                }
                syncRepo.saveUserPrivateProfile(uid, profile)
                val createResult = syncRepo.createSyncedRoomResult(
                    roomId = roomCode,
                    roomTitle = customTitle,
                    roomPassword = roomPassword,
                    leaderUid = uid,
                    profile = profile,
                    routeConfig = routeConfig,
                    initialLat = startLat,
                    initialLng = startLng
                )
                if (createResult.isSuccess) {
                    val draftActivities = _uiState.value.draftRoomActivities
                    draftActivities.forEachIndexed { idx, item ->
                        syncRepo.addSyncedRoomActivity(
                            roomId = roomCode,
                            createdByUid = uid,
                            activity = item.copy(orderIndex = idx, createdByUid = uid)
                        )
                    }
                    val syncedExpiresAtMs = _uiState.value.planEntitlements.roomDurationLimitHours?.let { hrs ->
                        System.currentTimeMillis() + hrs.toLong() * 3_600_000L
                    } ?: 0L
                    val syncedRoom = TourRoom(
                        roomId = roomCode,
                        roomTitle = customTitle,
                        roomPassword = roomPassword,
                        inviteLink = inviteUrl,
                        createdAtLabel = "Sinkronisasi Cloud",
                        members = emptyList(),
                        isSyncedRoom = true,
                        leaderUid = uid,
                        actingLeaderUid = uid,
                        ownerPlanTier = _uiState.value.effectivePlanTier,
                        maxMembersAllowed = _uiState.value.planEntitlements.maxMembersPerRoom,
                        memberCount = 1,
                        expiresAtMs = syncedExpiresAtMs
                    )
                    _uiState.update {
                        it.copy(
                            activeRoom = syncedRoom,
                            selectedRole = UserRole.TOUR_LEADER,
                            selectedMemberId = uid,
                            lastCompletedTrip = null,
                            isCloudSyncConnected = true,
                            isCreatingRoom = false,
                            roomSetupError = null,
                            roomActivities = draftActivities,
                            roomActivityProgress = emptyMap()
                        )
                    }
                    savePersistedActiveRoom(roomCode, uid)
                    attachRoomSubscription(roomCode, uid)
                    pushPresenceSnapshotNow()
                    withContext(Dispatchers.Main) {
                        onSuccess()
                    }
                } else {
                    val rawReason = createResult.exceptionOrNull()?.localizedMessage.orEmpty()
                    val upperReason = rawReason.uppercase()
                    val isPermDenied = upperReason.contains("PERMISSION_DENIED") ||
                        upperReason.contains("PERMISSION-DENIED") ||
                        upperReason.contains("MISSING OR INSUFFICIENT PERMISSIONS")
                    val activeUser = syncRepo.currentUser()
                    val diagEmail = activeUser?.email?.ifBlank { _uiState.value.authUserEmail } ?: _uiState.value.authUserEmail
                    val diagSuffix = if (rawReason.isNotBlank()) {
                        "\nDetail: $rawReason (akun=${diagEmail.ifBlank { "-" }}, verified=${activeUser?.isEmailVerified == true})"
                    } else ""
                    val friendlyError = when {
                        isPermDenied && !syncRepo.isVerifiedAdminSession() && _uiState.value.authUserEmail.isNotBlank() && !syncRepo.isRegisteredEmailVerified() ->
                            "Gagal membuat room (Izin Ditolak): Email Anda belum terverifikasi. Masuk dengan Google agar akun terverifikasi.$diagSuffix"
                        isPermDenied ->
                            "Gagal membuat room (Izin Ditolak oleh Firestore). Pastikan Anda masuk dengan akun Google yang terdaftar sebagai Ketua Rombongan dan jam perangkat sesuai waktu aktual.$diagSuffix"
                        rawReason.isNotBlank() ->
                            "Gagal membuat room di server cloud ($rawReason). Periksa koneksi internet Anda lalu coba lagi."
                        else ->
                            "Gagal membuat room di server cloud. Periksa koneksi internet Anda lalu coba lagi."
                    }
                    _uiState.update {
                        it.copy(
                            isCreatingRoom = false,
                            roomSetupError = friendlyError
                        )
                    }
                }
            }
        } else {
            createLocalDemoRoom(roomCode, customTitle, inviteUrl, startLat, startLng, roomPassword)
            pushPresenceSnapshotNow()
            onSuccess()
        }
    }

    fun createLocalTourRoom(
        customTitle: String = "Safar Rombongan Umroh",
        onSuccess: () -> Unit = {}
    ) {
        val state = _uiState.value
        if (!canCreateRoom()) {
            val msg = "Hanya Ketua Rombongan yang emailnya terdaftar oleh Admin yang dapat membuat rombongan baru."
            _uiState.update {
                it.copy(authError = msg, roomSetupError = msg)
            }
            return
        }
        val routeConfig = state.routeConfig
        val roomCode = generateUniqueRoomId()
        val roomPassword = generateRandomRoomPassword()
        val inviteUrl = "https://safartracking.id/join/$roomCode"
        val firstWp = routeConfig.waypoints.firstOrNull()
        val startLat = if (routeConfig.originLockedByLeader && firstWp != null) {
            firstWp.latitude
        } else {
            state.userGpsLat ?: firstWp?.latitude ?: 21.4180
        }
        val startLng = if (routeConfig.originLockedByLeader && firstWp != null) {
            firstWp.longitude
        } else {
            state.userGpsLng ?: firstWp?.longitude ?: 39.8275
        }
        lastComputedRouteSig = ""
        seedRecordedTrackFromStart(startLat, startLng)
        _uiState.update { it.copy(isCreatingRoom = false, roomSetupError = null) }
        createLocalDemoRoom(roomCode, customTitle, inviteUrl, startLat, startLng, roomPassword)
        onSuccess()
    }

    private fun createLocalDemoRoom(
        roomCode: String,
        customTitle: String,
        mockLink: String,
        startLat: Double,
        startLng: Double,
        roomPassword: String = generateRandomRoomPassword()
    ) {
        val profile = _uiState.value.vehicleProfile
        val routeConfig = _uiState.value.routeConfig
        val hasGps = _uiState.value.gpsStatus == GpsTrackingStatus.ACTIVE
        val leaderMember = ConvoyMember(
            id = "self-${UUID.randomUUID()}",
            fullName = profile.fullName.trim().ifBlank { "Anda (Ketua)" },
            vehicleType = profile.vehicleType,
            vehicleDetail = profile.displayVehicleLabel,
            licensePlate = profile.licensePlate.ifBlank { "KLOTER-01" },
            emergencyContact = profile.emergencyContact.ifBlank { "0812-0000-0001" },
            role = UserRole.TOUR_LEADER,
            joinedAtLabel = "Baru saja",
            isCurrentUser = true,
            isSweeper = false,
            avatarPreset = profile.avatarPreset,
            avatarPhotoUri = profile.avatarPhotoUri,
            conditionStatus = MemberConditionStatus.AMAN,
            connectionStatus = ConnectionStatus.CONNECTED,
            lastLocationText = if (hasGps) "GPS Live" else "Area Ajyad Makkah",
            lastUpdatedLabel = "Baru saja",
            mapPosition = if (hasGps) {
                MapPosition(0.2f, 0.25f, 0.75f, startLat, startLng, 0)
            } else {
                interpolateAlongPolyline(0.74f, routeConfig.waypoints, 0f, 8)
            }
        )

        val entitlements = _uiState.value.planEntitlements
        val simPeerLimit = (entitlements.maxMembersPerRoom - 1).coerceIn(1, 3)
        val simulatedMembers = defaultConvoyTemplates.take(simPeerLimit).mapIndexed { index, tpl ->
            ConvoyMember(
                id = "sim-$index-${UUID.randomUUID()}",
                fullName = tpl.name,
                vehicleType = tpl.vehicleType,
                vehicleDetail = tpl.vehicleDetail,
                licensePlate = tpl.plate,
                emergencyContact = tpl.phone,
                role = UserRole.MEMBER,
                joinedAtLabel = "Aktif di room",
                isCurrentUser = false,
                isSweeper = index == 1,
                avatarPreset = tpl.avatarPreset,
                conditionStatus = tpl.condition,
                connectionStatus = tpl.status,
                lastLocationText = tpl.locationText,
                lastUpdatedLabel = if (tpl.status == ConnectionStatus.WEAK_SIGNAL) "4 dtk lalu" else "Baru saja",
                mapPosition = interpolateAlongPolyline(tpl.baseProgress, routeConfig.waypoints, 0f, tpl.baseSpeed)
            )
        }

        val seededActivities = _uiState.value.draftRoomActivities
            .ifEmpty { ManasikGuideData.createStarterRoomUmrahActivities(leaderMember.id) }
            .mapIndexed { idx, item -> item.copy(orderIndex = idx, createdByUid = leaderMember.id) }

        val firstActId = seededActivities.firstOrNull()?.id
        val initialProgress = if (firstActId != null) {
            simulatedMembers.take(2).associate { m ->
                m.id to RoomActivityMemberProgress(
                    uid = m.id,
                    memberName = m.fullName,
                    completedActivityIds = listOf(firstActId),
                    completedAtByActivity = mapOf(firstActId to currentClockLabel()),
                    updatedAtMs = System.currentTimeMillis()
                )
            }
        } else {
            emptyMap()
        }

        val allMembers = listOf(leaderMember) + simulatedMembers
        extraMemberCounter = 0
        lastSyncedCoLeaderUid = ""
        val localExpiresAtMs = entitlements.roomDurationLimitHours?.let { hrs ->
            System.currentTimeMillis() + hrs.toLong() * 3_600_000L
        } ?: 0L
        _uiState.update {
            it.copy(
                activeRoom = TourRoom(
                    roomId = roomCode,
                    roomTitle = customTitle,
                    roomPassword = roomPassword,
                    inviteLink = mockLink,
                    createdAtLabel = "Aktif sekarang",
                    members = allMembers,
                    isSyncedRoom = false,
                    leaderUid = leaderMember.id,
                    actingLeaderUid = leaderMember.id,
                    ownerPlanTier = _uiState.value.effectivePlanTier,
                    maxMembersAllowed = entitlements.maxMembersPerRoom,
                    memberCount = allMembers.size,
                    expiresAtMs = localExpiresAtMs
                ),
                selectedMemberId = leaderMember.id,
                lastCompletedTrip = null,
                sosState = SosEmergencyState(),
                messages = initialRoomMessages(roomCode),
                roomActivities = seededActivities,
                roomActivityProgress = initialProgress,
                isOffRouteSimActive = false,
                isStragglerSimActive = false,
                isLeaderTroubleSimActive = false
            )
        }
        recomputeAndCommitRoom(allMembers)
    }

    private fun attachRoomSubscription(roomId: String, uid: String) {
        roomUnsubscribe?.invoke()
        lastSyncedCoLeaderUid = ""
        roomUnsubscribe = syncRepo.subscribeToRoom(
            roomId = roomId,
            currentUid = uid,
            onRoomHeader = { header ->
                if (header.status == "FINISHED") {
                    if (_uiState.value.activeRoom?.roomId == header.roomId) {
                        finishAndSaveCurrentTrip(autoEndedByLeader = true)
                    }
                    return@subscribeToRoom
                }
                _uiState.update { state ->
                    val mergedConfig = header.routeConfig.copy(checkpoints = state.routeConfig.checkpoints)
                    val curRoom = state.activeRoom
                    val incomingBroadcast = header.priorityBroadcast
                    val nextDismissed = if (
                        incomingBroadcast?.isActive == true &&
                        incomingBroadcast.id.isNotBlank() &&
                        incomingBroadcast.id != curRoom?.priorityBroadcast?.id
                    ) {
                        null
                    } else {
                        state.dismissedBroadcastId
                    }
                    state.copy(
                        routeConfig = mergedConfig,
                        sosState = header.sosState,
                        dismissedBroadcastId = nextDismissed,
                        activeRoom = curRoom?.copy(
                            roomTitle = header.roomTitle,
                            roomPassword = header.roomPassword,
                            leaderUid = header.leaderUid,
                            coLeaderUid = header.coLeaderUid,
                            actingLeaderUid = header.actingLeaderUid,
                            coMutawwifUids = header.coMutawwifUids,
                            leaderTroubleActive = header.leaderTroubleActive,
                            leaderTroubleReason = header.leaderTroubleReason,
                            ownerPlanTier = header.ownerPlanTier,
                            maxMembersAllowed = header.maxMembersAllowed,
                            memberCount = header.memberCount,
                            expiresAtMs = header.expiresAtMs,
                            priorityBroadcast = incomingBroadcast,
                            isSyncedRoom = true
                        ) ?: TourRoom(
                            roomId = header.roomId,
                            roomTitle = header.roomTitle,
                            roomPassword = header.roomPassword,
                            inviteLink = "https://safartracking.id/join/${header.roomId}",
                            createdAtLabel = "Cloud Live",
                            members = emptyList(),
                            isSyncedRoom = true,
                            leaderUid = header.leaderUid,
                            coLeaderUid = header.coLeaderUid,
                            actingLeaderUid = header.actingLeaderUid,
                            coMutawwifUids = header.coMutawwifUids,
                            leaderTroubleActive = header.leaderTroubleActive,
                            leaderTroubleReason = header.leaderTroubleReason,
                            ownerPlanTier = header.ownerPlanTier,
                            maxMembersAllowed = header.maxMembersAllowed,
                            memberCount = header.memberCount,
                            expiresAtMs = header.expiresAtMs,
                            priorityBroadcast = incomingBroadcast
                        )
                    )
                }
                val b = header.priorityBroadcast
                if (b?.isActive == true && b.id.isNotBlank() && b.id != lastNotifiedBroadcastId) {
                    lastNotifiedBroadcastId = b.id
                    dispatchIncomingAlert(
                        alert = InAppAlertNotification(
                            id = "broadcast-${b.id}",
                            type = AlertNotificationType.BROADCAST,
                            title = b.title.ifBlank { "Pengumuman Prioritas" },
                            senderLabel = b.senderName.ifBlank { "Mutawwif / Ketua" },
                            body = b.message,
                            timeLabel = b.atLabel.ifBlank { currentClockLabel() },
                            roomId = header.roomId,
                            broadcastId = b.id
                        ),
                        showPopup = true
                    )
                }
                _uiState.value.activeRoom?.members?.let { existing ->
                    if (existing.isNotEmpty()) recomputeAndCommitRoom(existing)
                }
            },
            onMembers = { members ->
                recomputeAndCommitRoom(members)
            },
            onCheckpoints = { cps ->
                _uiState.update { state ->
                    state.copy(routeConfig = state.routeConfig.copy(checkpoints = cps))
                }
            },
            onMessages = { msgs ->
                val curUid = currentUserUid()
                if (seededChatRoomId != roomId) {
                    seededChatRoomId = roomId
                    seenChatMessageIds.clear()
                    msgs.forEach { seenChatMessageIds.add(it.id) }
                } else {
                    val freshIncoming = msgs.filter { msg ->
                        val isNew = seenChatMessageIds.add(msg.id)
                        val isChatKind = msg.type == ChatMessageType.TEXT || msg.type == ChatMessageType.VOICE
                        val isOtherSender = !msg.isFromCurrentUser && msg.senderId != curUid
                        isNew && isChatKind && isOtherSender
                    }
                    val latest = freshIncoming.lastOrNull()
                    if (latest != null) {
                        val chatBody = if (latest.type == ChatMessageType.VOICE) {
                            "Mengirim pesan suara (${latest.voiceDurationSec.coerceAtLeast(1)} dtk)"
                        } else {
                            latest.textContent
                        }
                        val isChatOpenNow = _uiState.value.isChatSheetOpen
                        dispatchIncomingAlert(
                            alert = InAppAlertNotification(
                                id = "chat-${latest.id}",
                                type = AlertNotificationType.CHAT,
                                title = "Pesan dari ${latest.senderName}",
                                senderLabel = latest.senderName,
                                body = chatBody,
                                timeLabel = latest.timestampLabel.ifBlank { currentClockLabel() },
                                roomId = roomId
                            ),
                            showPopup = !isChatOpenNow,
                            showFloating = !isChatOpenNow
                        )
                    }
                }
                _uiState.update { it.copy(messages = msgs) }
            },
            onActivities = { acts ->
                _uiState.update { it.copy(roomActivities = acts) }
            },
            onActivityProgress = { progressMap ->
                _uiState.update { it.copy(roomActivityProgress = progressMap) }
            },
            onRemovedFromRoom = {
                roomUnsubscribe?.invoke()
                roomUnsubscribe = null
                turnOffLiveRadio()
                clearPersistedActiveRoom()
                _uiState.update {
                    it.copy(
                        activeRoom = null,
                        selectedMemberId = null,
                        joinError = "Anda telah dikeluarkan dari rombongan oleh pembuat room."
                    )
                }
            }
        )
        attachFamilyLinkSubscription(roomId, uid)
    }

    fun simulateMemberJoin() {
        val state = _uiState.value
        val room = state.activeRoom ?: return
        if (room.isSyncedRoom) return
        if (room.members.size >= room.maxMembersAllowed) {
            openUpgradePlansModal(
                "Kapasitas maksimal room ini adalah ${room.maxMembersAllowed} peserta (1 Ketua + ${room.maxMembersAllowed - 1} Anggota). Upgrade ke Member Bulanan atau Member Tahunan untuk menampung lebih banyak jamaah."
            )
            return
        }
        val waypoints = state.routeConfig.waypoints
        val tpl = defaultConvoyTemplates[extraMemberCounter % defaultConvoyTemplates.size]
        extraMemberCounter++

        val newMember = ConvoyMember(
            id = UUID.randomUUID().toString(),
            fullName = "${tpl.name} #${extraMemberCounter + 1}",
            vehicleType = tpl.vehicleType,
            vehicleDetail = tpl.vehicleDetail,
            licensePlate = tpl.plate,
            emergencyContact = tpl.phone,
            role = UserRole.MEMBER,
            joinedAtLabel = "Baru bergabung",
            isCurrentUser = false,
            avatarPreset = tpl.avatarPreset,
            conditionStatus = MemberConditionStatus.AMAN,
            connectionStatus = ConnectionStatus.CONNECTED,
            lastLocationText = tpl.locationText,
            lastUpdatedLabel = "Baru saja",
            mapPosition = interpolateAlongPolyline(0.50f, waypoints, 0f, tpl.baseSpeed)
        )

        recomputeAndCommitRoom(room.members + newMember)
    }

    fun removeMember(memberId: String) {
        val room = _uiState.value.activeRoom ?: return
        if (!isCurrentUserRoomCreator()) return
        if (room.leaderUid == memberId) return
        if (room.isSyncedRoom) {
            if (_uiState.value.selectedMemberId == memberId) {
                _uiState.update { it.copy(selectedMemberId = currentUserUid().ifBlank { room.leaderUid }) }
            }
            viewModelScope.launch {
                syncRepo.adminRemoveMember(room.roomId, memberId)
            }
            return
        }
        recomputeAndCommitRoom(room.members.filterNot { it.id == memberId && !it.isCurrentUser })
    }

    fun leaveCurrentSyncedRoom(onComplete: (Boolean, String?) -> Unit = { _, _ -> }) {
        val state = _uiState.value
        val room = state.activeRoom ?: run {
            onComplete(true, null)
            return
        }
        val uid = syncRepo.currentUid().orEmpty()
        if (!room.isSyncedRoom || uid.isBlank()) {
            roomUnsubscribe?.invoke()
            roomUnsubscribe = null
            turnOffLiveRadio()
            clearPersistedActiveRoom()
            SafarBackgroundService.stop(getApplication<Application>().applicationContext)
            _uiState.update {
                it.copy(
                    activeRoom = null,
                    selectedMemberId = null,
                    roomActivities = emptyList(),
                    roomActivityProgress = emptyMap(),
                    sosState = SosEmergencyState(),
                    missingPilgrimAlert = MissingPilgrimAlertState(),
                    joinError = null
                )
            }
            onComplete(true, null)
            return
        }
        if (room.leaderUid == uid) {
            onComplete(false, "Pembuat room tidak dapat keluar sebagai anggota. Gunakan tombol Selesai.")
            return
        }
        viewModelScope.launch {
            roomUnsubscribe?.invoke()
            roomUnsubscribe = null
            val res = syncRepo.leaveSyncedRoom(room.roomId, uid)
            if (res.isSuccess) {
                turnOffLiveRadio()
                voiceTimerJob?.cancel()
                releaseVoiceRecorder(deleteFile = true)
                stopVoicePlayback()
                familyLinkUnsubscribe?.invoke()
                familyLinkUnsubscribe = null
                recordedTrackPoints.clear()
                lastComputedRouteSig = ""
                lastNotifiedMissingSig = ""
                expiredHandledRoomId = ""
                clearPersistedActiveRoom()
                SafarBackgroundService.stop(getApplication<Application>().applicationContext)
                _uiState.update {
                    it.copy(
                        activeRoom = null,
                        selectedMemberId = null,
                        activeRoomExpiryEval = RoomExpiryEvaluation(),
                        activeUpgradeWarningMsg = null,
                        roomActivities = emptyList(),
                        roomActivityProgress = emptyMap(),
                        sosState = SosEmergencyState(),
                        missingPilgrimAlert = MissingPilgrimAlertState(),
                        myFamilyLink = null,
                        familyLinkError = null,
                        isOffRouteSimActive = false,
                        isStragglerSimActive = false,
                        isLeaderTroubleSimActive = false,
                        isMissingPilgrimSimActive = false,
                        joinError = null
                    )
                }
                pushPresenceSnapshotNow()
                withContext(Dispatchers.Main) {
                    onComplete(true, null)
                }
            } else {
                attachRoomSubscription(room.roomId, uid)
                val errMsg = res.exceptionOrNull()?.localizedMessage ?: "Gagal keluar dari room."
                withContext(Dispatchers.Main) {
                    onComplete(false, errMsg)
                }
            }
        }
    }

    fun updateRoomPassword(
        newPassword: String,
        onComplete: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        val room = _uiState.value.activeRoom ?: run {
            onComplete(false, "Room tidak aktif.")
            return
        }
        if (!isCurrentUserRoomCreator()) {
            onComplete(false, "Hanya pembuat room yang dapat mengganti password room.")
            return
        }
        val clean = newPassword.trim().take(32)
        if (clean.length < 4) {
            onComplete(false, "Password room minimal 4 karakter.")
            return
        }
        if (!room.isSyncedRoom) {
            _uiState.update { state ->
                val cur = state.activeRoom ?: return@update state
                if (cur.roomId != room.roomId) return@update state
                state.copy(activeRoom = cur.copy(roomPassword = clean))
            }
            onComplete(true, null)
            return
        }
        viewModelScope.launch {
            val res = syncRepo.updateRoomPassword(room.roomId, clean)
            if (res.isSuccess) {
                val saved = res.getOrDefault(clean)
                _uiState.update { state ->
                    val cur = state.activeRoom ?: return@update state
                    if (cur.roomId != room.roomId) return@update state
                    state.copy(activeRoom = cur.copy(roomPassword = saved))
                }
                withContext(Dispatchers.Main) {
                    onComplete(true, null)
                }
            } else {
                withContext(Dispatchers.Main) {
                    onComplete(
                        false,
                        res.exceptionOrNull()?.localizedMessage ?: "Gagal mengganti password room."
                    )
                }
            }
        }
    }

    fun regenerateRoomPassword(onComplete: (Boolean, String?) -> Unit = { _, _ -> }) {
        updateRoomPassword(generateRandomRoomPassword(), onComplete)
    }

    fun updateJoinInput(value: String) {
        _uiState.update { it.copy(joinInput = value, joinError = null) }
    }

    fun updateJoinPasswordInput(value: String) {
        _uiState.update { it.copy(joinPasswordInput = value, joinError = null) }
    }

    fun extractRoomId(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ""
        Regex("[?&]room=([A-Za-z0-9_-]{4,32})", RegexOption.IGNORE_CASE)
            .find(trimmed)
            ?.groupValues
            ?.getOrNull(1)
            ?.let { return it.uppercase(Locale.ROOT) }
        Regex("/join/([A-Za-z0-9_-]{4,32})", RegexOption.IGNORE_CASE)
            .find(trimmed)
            ?.groupValues
            ?.getOrNull(1)
            ?.let { return it.uppercase(Locale.ROOT) }
        val candidate = trimmed.substringAfterLast("/", missingDelimiterValue = trimmed)
            .substringBefore("?")
            .substringBefore("#")
            .trim()
            .uppercase(Locale.ROOT)
        return if (Regex("^[A-Z0-9_-]{4,32}$").matches(candidate)) candidate else ""
    }

    fun joinConvoyRoom(onSuccess: () -> Unit = {}): Boolean {
        val extractedId = extractRoomId(_uiState.value.joinInput)
        if (extractedId.length < 4) {
            _uiState.update {
                it.copy(joinError = "Masukkan Room ID yang valid (contoh: UMR-8492) atau tempel link undangan.")
            }
            return false
        }

        if (syncRepo.isAvailable()) {
            val state = _uiState.value
            val startLat = state.userGpsLat ?: 21.4180
            val startLng = state.userGpsLng ?: 39.8275
            viewModelScope.launch {
                _uiState.update { it.copy(isJoiningRoom = true, joinError = null) }
                val authResult = syncRepo.ensureSignedInUidResult()
                val uid = authResult.getOrNull()
                if (uid == null) {
                    val authErr = authResult.exceptionOrNull()
                    val reason = authErr?.localizedMessage
                        ?.takeIf { it.isNotBlank() }
                        ?.let { " ($it)" }
                        .orEmpty()
                    val friendlyError = if (syncRepo.isOperationNotAllowedError(authErr)) {
                        "Mode Tamu Cloud belum aktif di Firebase Console. Masuk Google terlebih dahulu untuk bergabung ke Room Cloud, atau gunakan Demo Offline."
                    } else {
                        "Gagal menghubungkan autentikasi cloud$reason. Periksa koneksi internet Anda."
                    }
                    _uiState.update {
                        it.copy(
                            isJoiningRoom = false,
                            joinError = friendlyError
                        )
                    }
                    return@launch
                }
                syncRepo.saveUserPrivateProfile(uid, state.vehicleProfile)
                val result = syncRepo.joinSyncedRoom(
                    roomId = extractedId,
                    uid = uid,
                    profile = state.vehicleProfile,
                    initialLat = startLat,
                    initialLng = startLng,
                    roomPassword = state.joinPasswordInput
                )
                if (result.isSuccess) {
                    val role = result.getOrDefault(UserRole.MEMBER)
                    lastComputedRouteSig = ""
                    seedRecordedTrackFromStart(startLat, startLng)
                    _uiState.update {
                        it.copy(
                            selectedRole = role,
                            joinPasswordInput = "",
                            joinError = null,
                            isJoiningRoom = false,
                            pendingInviteRoomId = null,
                            selectedMemberId = uid,
                            lastCompletedTrip = null,
                            roomActivities = emptyList(),
                            roomActivityProgress = emptyMap(),
                            activeRoom = TourRoom(
                                roomId = extractedId,
                                roomTitle = "Room $extractedId",
                                inviteLink = "https://safartracking.id/join/$extractedId",
                                createdAtLabel = "Terhubung Cloud",
                                members = emptyList(),
                                isSyncedRoom = true
                            )
                        )
                    }
                    savePersistedActiveRoom(extractedId, uid)
                    attachRoomSubscription(extractedId, uid)
                    pushPresenceSnapshotNow()
                    withContext(Dispatchers.Main) {
                        onSuccess()
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isJoiningRoom = false,
                            joinError = result.exceptionOrNull()?.message ?: "Room $extractedId tidak ditemukan atau sudah berakhir."
                        )
                    }
                }
            }
            return true
        }

        joinLocalDemoRoom(extractedId)
        onSuccess()
        return true
    }

    fun joinOfflineDemoRoom(roomIdRaw: String = _uiState.value.joinInput) {
        val roomId = extractRoomId(roomIdRaw).takeIf { it.length >= 4 } ?: "UMR-8492"
        joinLocalDemoRoom(roomId)
    }

    private fun joinLocalDemoRoom(extractedId: String) {
        val profile = _uiState.value.vehicleProfile
        val waypoints = _uiState.value.routeConfig.waypoints
        lastComputedRouteSig = ""
        seedRecordedTrackFromStart(
            _uiState.value.userGpsLat ?: waypoints.firstOrNull()?.latitude ?: 21.4180,
            _uiState.value.userGpsLng ?: waypoints.firstOrNull()?.longitude ?: 39.8275
        )
        val leaderTpl = defaultConvoyTemplates[0]
        val peerTpl1 = defaultConvoyTemplates[1]
        val peerTpl2 = defaultConvoyTemplates[2]
        val hasGps = _uiState.value.gpsStatus == GpsTrackingStatus.ACTIVE

        val leaderMember = ConvoyMember(
            id = "leader-host",
            fullName = leaderTpl.name,
            vehicleType = leaderTpl.vehicleType,
            vehicleDetail = leaderTpl.vehicleDetail,
            licensePlate = leaderTpl.plate,
            emergencyContact = leaderTpl.phone,
            role = UserRole.TOUR_LEADER,
            joinedAtLabel = "Ketua Rombongan",
            isCurrentUser = false,
            avatarPreset = leaderTpl.avatarPreset,
            conditionStatus = MemberConditionStatus.AMAN,
            connectionStatus = ConnectionStatus.CONNECTED,
            lastLocationText = "Pelataran Masjidil Haram",
            lastUpdatedLabel = "Baru saja",
            mapPosition = interpolateAlongPolyline(0.74f, waypoints, 0f, 8)
        )

        val selfMember = ConvoyMember(
            id = "self-${UUID.randomUUID()}",
            fullName = profile.fullName.trim().ifBlank { "Anda" },
            vehicleType = profile.vehicleType,
            vehicleDetail = profile.displayVehicleLabel,
            licensePlate = profile.licensePlate.ifBlank { "JAMAAH" },
            emergencyContact = profile.emergencyContact.ifBlank { "0812-9999-8888" },
            role = UserRole.MEMBER,
            joinedAtLabel = "Baru bergabung",
            isCurrentUser = true,
            avatarPreset = profile.avatarPreset,
            avatarPhotoUri = profile.avatarPhotoUri,
            conditionStatus = MemberConditionStatus.AMAN,
            connectionStatus = ConnectionStatus.CONNECTED,
            lastLocationText = if (hasGps) "GPS Live" else "Area Ajyad Makkah",
            lastUpdatedLabel = "Baru saja",
            mapPosition = if (hasGps) {
                MapPosition(
                    0.45f,
                    0.45f,
                    0.55f,
                    _uiState.value.userGpsLat ?: 21.4210,
                    _uiState.value.userGpsLng ?: 39.8268,
                    0
                )
            } else {
                interpolateAlongPolyline(0.58f, waypoints, 0f, 5)
            }
        )

        val peer1 = ConvoyMember(
            id = "peer-1",
            fullName = peerTpl1.name,
            vehicleType = peerTpl1.vehicleType,
            vehicleDetail = peerTpl1.vehicleDetail,
            licensePlate = peerTpl1.plate,
            emergencyContact = peerTpl1.phone,
            role = UserRole.MEMBER,
            joinedAtLabel = "Aktif",
            isCurrentUser = false,
            isSweeper = true,
            avatarPreset = peerTpl1.avatarPreset,
            conditionStatus = peerTpl1.condition,
            connectionStatus = peerTpl1.status,
            lastLocationText = peerTpl1.locationText,
            lastUpdatedLabel = "1 dtk lalu",
            mapPosition = interpolateAlongPolyline(0.66f, waypoints, 0f, 5)
        )

        val peer2 = ConvoyMember(
            id = "peer-2",
            fullName = peerTpl2.name,
            vehicleType = peerTpl2.vehicleType,
            vehicleDetail = peerTpl2.vehicleDetail,
            licensePlate = peerTpl2.plate,
            emergencyContact = peerTpl2.phone,
            role = UserRole.MEMBER,
            joinedAtLabel = "Aktif",
            isCurrentUser = false,
            avatarPreset = peerTpl2.avatarPreset,
            conditionStatus = peerTpl2.condition,
            connectionStatus = peerTpl2.status,
            lastLocationText = peerTpl2.locationText,
            lastUpdatedLabel = "5 dtk lalu",
            mapPosition = interpolateAlongPolyline(0.51f, waypoints, 0f, 4)
        )

        val members = listOf(leaderMember, selfMember, peer1, peer2)
        val joinedRoom = TourRoom(
            roomId = extractedId,
            roomTitle = "Rombongan Safar $extractedId",
            inviteLink = "https://safartracking.id/join/$extractedId",
            createdAtLabel = "Terhubung",
            members = members,
            isSyncedRoom = false,
            leaderUid = leaderMember.id,
            actingLeaderUid = leaderMember.id
        )
        val starterActs = ManasikGuideData.createStarterRoomUmrahActivities(leaderMember.id)
        val firstActId = starterActs.firstOrNull()?.id
        val initialProg = if (firstActId != null) {
            mapOf(
                peer1.id to RoomActivityMemberProgress(
                    uid = peer1.id,
                    memberName = peer1.fullName,
                    completedActivityIds = listOf(firstActId),
                    completedAtByActivity = mapOf(firstActId to currentClockLabel()),
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        } else {
            emptyMap()
        }

        _uiState.update {
            it.copy(
                activeRoom = joinedRoom,
                joinError = null,
                selectedMemberId = selfMember.id,
                sosState = SosEmergencyState(),
                messages = initialRoomMessages(extractedId),
                roomActivities = starterActs,
                roomActivityProgress = initialProg,
                isOffRouteSimActive = false,
                isStragglerSimActive = false,
                isLeaderTroubleSimActive = false
            )
        }
        recomputeAndCommitRoom(members)
    }

    fun currentUserUid(): String {
        val room = _uiState.value.activeRoom
        if (room != null && !room.isSyncedRoom) {
            return room.members.find { it.isCurrentUser }?.id ?: "self"
        }
        return syncRepo.currentUid()
            ?: room?.members?.find { it.isCurrentUser }?.id
            ?: "self"
    }

    private fun isEffectiveLeaderForState(state: ConvoyUiState): Boolean {
        val room = state.activeRoom ?: return state.selectedRole == UserRole.TOUR_LEADER
        val self = room.members.find { it.isCurrentUser }
        if (self?.isCoMutawwif == true || self?.isActingLeader == true) return true
        val uid = if (room.isSyncedRoom) syncRepo.currentUid() else self?.id
        if (uid != null && uid in room.coMutawwifUids) return true
        val effectiveUid = room.actingLeaderUid.ifBlank { room.leaderUid }
        if (room.isSyncedRoom) {
            if (uid != null && effectiveUid.isNotBlank()) return uid == effectiveUid
            return self?.role == UserRole.TOUR_LEADER && !room.leaderTroubleActive
        }
        if (room.leaderTroubleActive && room.actingLeaderUid.isNotBlank()) {
            return self?.id == room.actingLeaderUid
        }
        return state.selectedRole == UserRole.TOUR_LEADER || self?.role == UserRole.TOUR_LEADER
    }

    fun isCurrentUserEffectiveLeader(): Boolean = isEffectiveLeaderForState(_uiState.value)

    private fun isRadioTransmitterForState(state: ConvoyUiState): Boolean {
        if (state.isFamilyAccount) return false
        val room = state.activeRoom ?: return state.selectedRole == UserRole.TOUR_LEADER
        val self = room.members.find { it.isCurrentUser }
        if (room.isSyncedRoom) {
            val uid = syncRepo.currentUid()
            if (uid != null && (uid == room.leaderUid || uid in room.coMutawwifUids)) return true
            return self?.role == UserRole.TOUR_LEADER || self?.isCoMutawwif == true
        }
        return isEffectiveLeaderForState(state)
    }

    fun isCurrentUserRoomCreator(): Boolean {
        val state = _uiState.value
        if (state.isFamilyAccount) return false
        val room = state.activeRoom ?: return false
        val self = room.members.find { it.isCurrentUser }
        if (room.isSyncedRoom) {
            val uid = syncRepo.currentUid()
            return uid != null && room.leaderUid.isNotBlank() && uid == room.leaderUid
        }
        if (room.leaderUid.isNotBlank() && self != null) {
            return self.id == room.leaderUid
        }
        if (self != null) {
            return self.role == UserRole.TOUR_LEADER && state.selectedRole != UserRole.MEMBER
        }
        return state.selectedRole == UserRole.TOUR_LEADER
    }

    fun toggleLeaderTroubleSimulation() {
        val state = _uiState.value
        val room = state.activeRoom ?: return
        if (room.ownerPlanTier == PlanTier.FREE && !state.planEntitlements.canUseCoLeaderFailover) {
            openUpgradePlansModal(
                "Co-Leader & Auto-Failover Mutawwif khusus untuk Member Bulanan dan Member Tahunan."
            )
            return
        }
        if (room.isSyncedRoom) {
            val uid = syncRepo.currentUid() ?: return
            val canToggleFailover = uid == room.leaderUid || uid == room.coLeaderUid || syncRepo.isVerifiedAdminSession()
            if (!canToggleFailover) return
            if (room.leaderTroubleActive) {
                reclaimLeaderAuthority()
            } else {
                val targetCoLeader = room.coLeaderUid.ifBlank {
                    GeoUtils.selectClosestCoLeader(room.members, room.leaderUid).coLeaderUid.orEmpty()
                }
                if (targetCoLeader.isBlank()) return
                if (uid != room.coLeaderUid && uid != room.leaderUid && !syncRepo.isVerifiedAdminSession()) return
                viewModelScope.launch {
                    val reason = "Simulasi HP Leader kehilangan sinyal / baterai habis"
                    if (room.coLeaderUid != targetCoLeader) {
                        if (uid != room.leaderUid && !syncRepo.isVerifiedAdminSession()) return@launch
                        val coSaved = syncRepo.updateCoLeaderUid(room.roomId, targetCoLeader)
                        if (!coSaved) return@launch
                    }
                    if (syncRepo.triggerLeaderFailover(room.roomId, targetCoLeader, reason)) {
                        val promotedName = room.members.firstOrNull { it.id == targetCoLeader }?.fullName ?: "Co-Leader"
                        syncRepo.sendMessage(
                            room.roomId,
                            uid,
                            RoomMessage(
                                id = "failover-sim-${UUID.randomUUID()}",
                                senderId = "system",
                                senderName = "Sistem Failover",
                                senderVehicle = "",
                                type = ChatMessageType.SYSTEM,
                                textContent = "Leader trouble ($reason). $promotedName otomatis menjadi Plt. Leader & mengambil alih ping TomTom API.",
                                timestampLabel = currentClockLabel()
                            )
                        )
                    }
                }
            }
            return
        }

        val nextActive = !state.isLeaderTroubleSimActive
        val leaderId = room.leaderUid.ifBlank {
            room.members.firstOrNull { it.role == UserRole.TOUR_LEADER }?.id.orEmpty()
        }
        if (nextActive) {
            val coResult = GeoUtils.selectClosestCoLeader(room.members, leaderId)
            val coLeaderId = coResult.coLeaderUid ?: room.coLeaderUid.ifBlank {
                room.members.firstOrNull { it.id != leaderId }?.id.orEmpty()
            }
            if (coLeaderId.isBlank()) return
            val promotedName = room.members.firstOrNull { it.id == coLeaderId }?.fullName ?: "Co-Leader"
            val updatedMembers = room.members.map { m ->
                if (m.id == leaderId) {
                    m.copy(
                        connectionStatus = ConnectionStatus.OFFLINE,
                        lastLocationText = "Sinyal HP Hilang / Baterai Habis",
                        mapPosition = m.mapPosition.copy(speedKmh = 0)
                    )
                } else m
            }
            val sysMsg = RoomMessage(
                id = "failover-sim-${UUID.randomUUID()}",
                senderId = "system",
                senderName = "Sistem Failover",
                senderVehicle = "",
                type = ChatMessageType.SYSTEM,
                textContent = "Leader trouble (sinyal hilang/baterai habis). Co-Leader terdekat $promotedName otomatis menggantikan posisi Leader & ping TomTom API.",
                timestampLabel = currentClockLabel()
            )
            _uiState.update {
                it.copy(
                    isLeaderTroubleSimActive = true,
                    activeRoom = room.copy(
                        leaderUid = leaderId,
                        coLeaderUid = coLeaderId,
                        actingLeaderUid = coLeaderId,
                        leaderTroubleActive = true,
                        leaderTroubleReason = "HP Leader kehilangan sinyal / baterai habis"
                    ),
                    messages = it.messages + sysMsg
                )
            }
            recomputeAndCommitRoom(updatedMembers)
        } else {
            reclaimLeaderAuthority()
        }
    }

    fun reclaimLeaderAuthority() {
        val state = _uiState.value
        val room = state.activeRoom ?: return
        val leaderId = room.leaderUid.ifBlank {
            room.members.firstOrNull { it.role == UserRole.TOUR_LEADER }?.id.orEmpty()
        }
        val leaderName = room.members.firstOrNull { it.id == leaderId }?.fullName ?: "Tour Leader"
        val sysMsg = RoomMessage(
            id = "reclaim-${UUID.randomUUID()}",
            senderId = "system",
            senderName = "Sistem Konvoi",
            senderVehicle = "",
            type = ChatMessageType.SYSTEM,
            textContent = "$leaderName kembali terhubung dan mengambil alih posisi Tour Leader & ping TomTom API.",
            timestampLabel = currentClockLabel()
        )

        if (room.isSyncedRoom) {
            val uid = syncRepo.currentUid() ?: return
            viewModelScope.launch {
                if (syncRepo.reclaimOriginalLeader(room.roomId, leaderId.ifBlank { uid })) {
                    syncRepo.sendMessage(room.roomId, uid, sysMsg)
                }
            }
            _uiState.update { it.copy(isLeaderTroubleSimActive = false) }
            return
        }

        val updatedMembers = room.members.map { m ->
            if (m.id == leaderId) {
                m.copy(
                    connectionStatus = ConnectionStatus.CONNECTED,
                    lastUpdatedLabel = "Baru saja"
                )
            } else m
        }
        _uiState.update {
            it.copy(
                isLeaderTroubleSimActive = false,
                activeRoom = room.copy(
                    leaderUid = leaderId,
                    actingLeaderUid = leaderId,
                    leaderTroubleActive = false,
                    leaderTroubleReason = ""
                ),
                messages = it.messages + sysMsg
            )
        }
        recomputeAndCommitRoom(updatedMembers)
    }

    fun selectMapMember(memberId: String) {
        _uiState.update { it.copy(selectedMemberId = memberId) }
    }

    fun toggleSimulation() {
        _uiState.update { it.copy(isSimulationRunning = !it.isSimulationRunning) }
    }

    // --- Checkpoints / Titik Istirahat ---

    fun startPickingCheckpointOnMap(checkpointName: String) {
        _uiState.update {
            it.copy(
                isPickingCheckpointOnMap = true,
                isPickingDestinationOnMap = false,
                pendingCheckpointName = checkpointName.trim()
            )
        }
    }

    fun cancelPickingCheckpoint() {
        _uiState.update {
            it.copy(
                isPickingCheckpointOnMap = false,
                pendingCheckpointName = ""
            )
        }
    }

    fun addRestCheckpointAtLatLng(name: String, latitude: Double, longitude: Double) {
        val cleanName = name.trim().ifBlank { "Titik Istirahat" }
        val checkpoint = RestCheckpoint(
            id = "cp-${UUID.randomUUID()}",
            name = cleanName,
            xFraction = 0.5f,
            yFraction = 0.5f,
            latitude = latitude,
            longitude = longitude
        )

        val broadcastMsg = RoomMessage(
            id = "cp-msg-${UUID.randomUUID()}",
            senderId = "system",
            senderName = "Tour Leader",
            senderVehicle = "",
            type = ChatMessageType.SYSTEM,
            textContent = "Titik istirahat baru dibagikan ke seluruh rombongan: $cleanName",
            timestampLabel = currentClockLabel()
        )

        val room = _uiState.value.activeRoom
        val uid = syncRepo.currentUid()
        if (room != null && room.isSyncedRoom && uid != null) {
            syncRepo.addCheckpoint(room.roomId, uid, checkpoint)
            syncRepo.sendMessage(room.roomId, uid, broadcastMsg)
            _uiState.update {
                it.copy(isPickingCheckpointOnMap = false, pendingCheckpointName = "")
            }
            return
        }

        _uiState.update { state ->
            state.copy(
                routeConfig = state.routeConfig.copy(
                    checkpoints = state.routeConfig.checkpoints + checkpoint
                ),
                isPickingCheckpointOnMap = false,
                pendingCheckpointName = "",
                messages = state.messages + broadcastMsg
            )
        }
    }

    fun addRestCheckpointAtPoint(name: String, xFraction: Float, yFraction: Float) {
        val wps = _uiState.value.routeConfig.waypoints
        val start = wps.firstOrNull()
        val end = wps.lastOrNull()
        val factor = xFraction.coerceIn(0.1f, 0.9f).toDouble()
        val lat = if (start != null && end != null) {
            start.latitude + (end.latitude - start.latitude) * factor
        } else {
            -6.7100 + (1f - yFraction) * 0.08
        }
        val lng = if (start != null && end != null) {
            start.longitude + (end.longitude - start.longitude) * factor
        } else {
            106.8500 + xFraction * 0.16
        }
        addRestCheckpointAtLatLng(name, lat, lng)
    }

    fun removeRestCheckpoint(checkpointId: String) {
        val room = _uiState.value.activeRoom
        if (room != null && room.isSyncedRoom) {
            syncRepo.removeCheckpoint(room.roomId, checkpointId)
        }
        _uiState.update { state ->
            state.copy(
                routeConfig = state.routeConfig.copy(
                    checkpoints = state.routeConfig.checkpoints.filterNot { it.id == checkpointId }
                )
            )
        }
    }

    // --- Stage 4: SOS Emergency, Walkie-Talkie Voice, Chat, Condition & Sweeper ---

    fun triggerSosEmergency() {
        val room = _uiState.value.activeRoom ?: return
        val self = room.members.find { it.isCurrentUser } ?: room.members.firstOrNull() ?: return
        val now = currentClockLabel()
        val lat = _uiState.value.userGpsLat ?: self.mapPosition.latitude
        val lng = _uiState.value.userGpsLng ?: self.mapPosition.longitude

        val sos = SosEmergencyState(
            isActive = true,
            senderId = self.id,
            senderName = self.fullName,
            senderVehicle = self.vehicleDetail,
            latitude = lat,
            longitude = lng,
            locationText = self.lastLocationText,
            triggeredAtLabel = now
        )

        val sosMessage = RoomMessage(
            id = "msg-${UUID.randomUUID()}",
            senderId = self.id,
            senderName = self.fullName,
            senderVehicle = self.vehicleDetail,
            type = ChatMessageType.SOS_ALERT,
            textContent = "SINYAL DARURAT SOS di ${self.lastLocationText} (${String.format(Locale.US, "%.4f, %.4f", lat, lng)}). Butuh bantuan segera!",
            timestampLabel = now,
            isFromCurrentUser = self.isCurrentUser
        )

        val uid = syncRepo.currentUid()
        if (room.isSyncedRoom && uid != null) {
            syncRepo.triggerSos(room.roomId, sos, uid)
            syncRepo.sendMessage(room.roomId, uid, sosMessage)
            return
        }

        val updatedMembers = room.members.map { member ->
            if (member.id == self.id) member.copy(conditionStatus = MemberConditionStatus.SOS) else member
        }
        _uiState.update {
            it.copy(
                sosState = sos,
                selectedMemberId = self.id,
                messages = it.messages + sosMessage
            )
        }
        recomputeAndCommitRoom(updatedMembers)
    }

    fun resolveSosEmergency() {
        val room = _uiState.value.activeRoom ?: return
        val sosSenderId = _uiState.value.sosState.senderId
        val sysMsg = RoomMessage(
            id = "msg-${UUID.randomUUID()}",
            senderId = "system",
            senderName = "Sistem Konvoi",
            senderVehicle = "",
            type = ChatMessageType.SYSTEM,
            textContent = "Sinyal darurat SOS telah diselesaikan.",
            timestampLabel = currentClockLabel()
        )
        val uid = syncRepo.currentUid()
        if (room.isSyncedRoom && uid != null) {
            syncRepo.resolveSos(room.roomId, uid)
            syncRepo.sendMessage(room.roomId, uid, sysMsg)
            return
        }

        val updatedMembers = room.members.map { member ->
            if (member.id == sosSenderId && member.conditionStatus == MemberConditionStatus.SOS) {
                member.copy(conditionStatus = MemberConditionStatus.AMAN)
            } else member
        }
        _uiState.update {
            it.copy(
                sosState = SosEmergencyState(),
                messages = it.messages + sysMsg
            )
        }
        recomputeAndCommitRoom(updatedMembers)
    }

    fun sendTextMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val room = _uiState.value.activeRoom ?: return
        val self = room.members.find { it.isCurrentUser }
        val profile = _uiState.value.vehicleProfile
        val message = RoomMessage(
            id = "msg-${UUID.randomUUID()}",
            senderId = self?.id ?: "self",
            senderName = self?.fullName ?: "Anda",
            senderVehicle = self?.vehicleDetail ?: "Kendaraan",
            type = ChatMessageType.TEXT,
            textContent = trimmed,
            timestampLabel = currentClockLabel(),
            isFromCurrentUser = true,
            senderAvatarPreset = self?.avatarPreset ?: profile.avatarPreset,
            senderAvatarPhotoUri = self?.avatarPhotoUri ?: profile.avatarPhotoUri
        )
        val uid = syncRepo.currentUid()
        if (room.isSyncedRoom && uid != null) {
            if (!_uiState.value.isNetworkOnline) {
                enqueueMessage(room.roomId, uid, message)
                _uiState.update {
                    it.copy(messages = it.messages + message.copy(textContent = "$trimmed (menunggu sinyal)"))
                }
                return
            }
            viewModelScope.launch {
                val res = syncRepo.sendMessageAwait(room.roomId, uid, message)
                if (res.isFailure) {
                    enqueueMessage(room.roomId, uid, message)
                    _uiState.update {
                        it.copy(messages = it.messages + message.copy(textContent = "$trimmed (antrean sinyal)"))
                    }
                }
            }
            return
        }
        _uiState.update { it.copy(messages = it.messages + message) }
    }

    fun sendPriorityBroadcast(title: String, message: String) {
        val cleanTitle = title.trim().take(120)
        val cleanMsg = message.trim().take(500)
        if (cleanTitle.isEmpty() || cleanMsg.isEmpty()) return
        val state = _uiState.value
        val room = state.activeRoom ?: return
        if (!state.planEntitlements.canUsePriorityBroadcast) {
            openUpgradePlansModal(
                "Pengumuman Prioritas dengan suara peringatan khusus untuk Member Bulanan dan Member Tahunan."
            )
            return
        }
        val self = room.members.find { it.isCurrentUser }
        val profile = state.vehicleProfile
        val senderName = self?.fullName?.ifBlank { profile.fullName }
            ?: profile.fullName.ifBlank { state.authUserName }.ifBlank { "Mutawwif" }
        val senderVehicle = self?.vehicleDetail?.ifBlank { profile.vehicleDetail }
            ?: profile.vehicleDetail.ifBlank { "Pembimbing Rombongan" }
        val senderPreset = self?.avatarPreset ?: profile.avatarPreset
        val broadcastId = "brd-${UUID.randomUUID().toString().take(12)}"
        val atLabel = currentClockLabel()

        val broadcastObj = PriorityBroadcast(
            isActive = true,
            id = broadcastId,
            title = cleanTitle,
            message = cleanMsg,
            senderName = senderName,
            atLabel = atLabel
        )
        lastNotifiedBroadcastId = broadcastId

        _uiState.update { cur ->
            cur.copy(
                dismissedBroadcastId = null,
                activeRoom = cur.activeRoom?.copy(priorityBroadcast = broadcastObj)
            )
        }

        val uid = syncRepo.currentUid()
        if (room.isSyncedRoom && uid != null) {
            if (!state.isNetworkOnline) {
                enqueueBroadcast(
                    roomId = room.roomId,
                    senderUid = uid,
                    senderName = senderName,
                    senderVehicle = senderVehicle,
                    senderAvatarPreset = senderPreset,
                    broadcastId = broadcastId,
                    title = cleanTitle,
                    message = cleanMsg,
                    atLabel = atLabel
                )
                return
            }
            viewModelScope.launch {
                val res = syncRepo.sendPriorityBroadcast(
                    roomId = room.roomId,
                    senderUid = uid,
                    senderName = senderName,
                    senderVehicle = senderVehicle,
                    senderAvatarPreset = senderPreset,
                    broadcastId = broadcastId,
                    title = cleanTitle,
                    message = cleanMsg,
                    atLabel = atLabel
                )
                if (res.isFailure) {
                    enqueueBroadcast(
                        roomId = room.roomId,
                        senderUid = uid,
                        senderName = senderName,
                        senderVehicle = senderVehicle,
                        senderAvatarPreset = senderPreset,
                        broadcastId = broadcastId,
                        title = cleanTitle,
                        message = cleanMsg,
                        atLabel = atLabel
                    )
                }
            }
            return
        }

        val localMsg = RoomMessage(
            id = broadcastId,
            senderId = self?.id ?: "leader",
            senderName = senderName,
            senderVehicle = senderVehicle,
            type = ChatMessageType.BROADCAST,
            textContent = "[PENGUMUMAN] $cleanTitle: $cleanMsg",
            timestampLabel = atLabel,
            isFromCurrentUser = true,
            senderAvatarPreset = senderPreset,
            senderAvatarPhotoUri = self?.avatarPhotoUri ?: profile.avatarPhotoUri
        )
        _uiState.update { it.copy(messages = it.messages + localMsg) }
    }

    fun clearPriorityBroadcast() {
        val room = _uiState.value.activeRoom ?: return
        _uiState.update { cur ->
            cur.copy(
                activeRoom = cur.activeRoom?.copy(
                    priorityBroadcast = cur.activeRoom.priorityBroadcast?.copy(
                        isActive = false,
                        title = "",
                        message = ""
                    )
                )
            )
        }
        if (room.isSyncedRoom) {
            viewModelScope.launch {
                syncRepo.clearPriorityBroadcast(room.roomId)
            }
        }
    }

    fun dismissPriorityBroadcast(broadcastId: String) {
        _uiState.update { it.copy(dismissedBroadcastId = broadcastId) }
    }

    private fun showVoiceStatus(message: String) {
        _uiState.update { it.copy(voiceStatusMessage = message) }
        voiceStatusClearJob?.cancel()
        voiceStatusClearJob = viewModelScope.launch {
            delay(4500L)
            _uiState.update { cur ->
                if (cur.voiceStatusMessage == message) cur.copy(voiceStatusMessage = null) else cur
            }
        }
    }

    private fun releaseVoiceRecorder(deleteFile: Boolean) {
        val recorder = voiceRecorder
        voiceRecorder = null
        if (recorder != null) {
            runCatching { recorder.stop() }
            runCatching { recorder.reset() }
            runCatching { recorder.release() }
        }
        if (deleteFile) {
            voiceOutputFile?.let { runCatching { it.delete() } }
            voiceOutputFile = null
        }
    }

    private fun stopVoicePlayback() {
        val player = voicePlayer
        voicePlayer = null
        if (player != null) {
            runCatching {
                if (player.isPlaying) player.stop()
            }
            runCatching { player.release() }
        }
        _uiState.update { it.copy(playingMessageId = null) }
    }

    fun startVoiceRecording() {
        if (_uiState.value.isRecordingVoice) return
        if (!_uiState.value.planEntitlements.canUseVoiceNotes) {
            openUpgradePlansModal(
                "Voice Note Walkie-Talkie khusus untuk Member Bulanan dan Member Tahunan. Pesan teks tetap tersedia gratis."
            )
            return
        }
        val appContext = getApplication<Application>().applicationContext
        val hasPermission = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) {
            showVoiceStatus("Izin mikrofon diperlukan untuk mengirim pesan Walkie-Talkie.")
            return
        }

        stopVoicePlayback()
        releaseVoiceRecorder(deleteFile = true)
        _uiState.update { it.copy(voiceStatusMessage = null) }

        val folder = File(appContext.cacheDir, "voice_ptt").apply { mkdirs() }
        val outFile = File(folder, "voice_rec_${UUID.randomUUID()}.m4a")
        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(appContext)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        val started = runCatching {
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioChannels(1)
            recorder.setAudioSamplingRate(16_000)
            recorder.setAudioEncodingBitRate(16_000)
            recorder.setMaxDuration(20_000)
            recorder.setMaxFileSize(65_000L)
            recorder.setOutputFile(outFile.absolutePath)
            recorder.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED ||
                    what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED
                ) {
                    viewModelScope.launch(Dispatchers.Main) {
                        stopAndSendVoiceRecording()
                    }
                }
            }
            recorder.prepare()
            recorder.start()
        }

        if (started.isFailure) {
            runCatching { recorder.reset() }
            runCatching { recorder.release() }
            runCatching { outFile.delete() }
            showVoiceStatus("Gagal mengaktifkan mikrofon perangkat.")
            return
        }

        voiceRecorder = recorder
        voiceOutputFile = outFile
        voiceRecordingStartMs = System.currentTimeMillis()
        _uiState.update { it.copy(isRecordingVoice = true, recordingSeconds = 0) }
        voiceTimerJob?.cancel()
        voiceTimerJob = viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                val nextSec = ((System.currentTimeMillis() - voiceRecordingStartMs) / 1000L)
                    .toInt()
                    .coerceAtLeast(1)
                _uiState.update { it.copy(recordingSeconds = nextSec) }
                if (nextSec >= 20) {
                    stopAndSendVoiceRecording()
                    break
                }
            }
        }
    }

    fun stopAndSendVoiceRecording(filePath: String? = null) {
        if (!_uiState.value.isRecordingVoice) return
        voiceTimerJob?.cancel()
        val elapsedSec = ((System.currentTimeMillis() - voiceRecordingStartMs) / 1000.0)
            .roundToInt()
            .coerceAtLeast(_uiState.value.recordingSeconds)
            .coerceAtLeast(1)

        val recorder = voiceRecorder
        voiceRecorder = null
        val stopOk = if (recorder != null) {
            val res = runCatching { recorder.stop() }
            runCatching { recorder.reset() }
            runCatching { recorder.release() }
            res.isSuccess
        } else {
            !filePath.isNullOrBlank()
        }

        val capturedFile = filePath?.let { File(it) } ?: voiceOutputFile
        voiceOutputFile = null

        _uiState.update { it.copy(isRecordingVoice = false, recordingSeconds = 0) }

        if (!stopOk || capturedFile == null || !capturedFile.exists() || capturedFile.length() < 512L) {
            capturedFile?.let { runCatching { it.delete() } }
            showVoiceStatus("Rekaman terlalu singkat. Tahan tombol minimal 1 detik.")
            return
        }

        val room = _uiState.value.activeRoom
        val self = room?.members?.find { it.isCurrentUser }
        val profile = _uiState.value.vehicleProfile
        val messageId = "voice-${UUID.randomUUID()}"

        viewModelScope.launch(Dispatchers.IO) {
            val bytes = runCatching { capturedFile.readBytes() }.getOrNull()
            if (bytes == null || bytes.size < 512) {
                withContext(Dispatchers.Main) {
                    showVoiceStatus("File audio rekaman tidak terbaca.")
                }
                return@launch
            }
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            val dataUrl = "data:audio/mp4;base64,$b64"
            if (dataUrl.length > 95_000) {
                runCatching { capturedFile.delete() }
                withContext(Dispatchers.Main) {
                    showVoiceStatus("Rekaman terlalu panjang (maks 20 detik). Coba lebih singkat.")
                }
                return@launch
            }

            val voiceMsg = RoomMessage(
                id = messageId,
                senderId = self?.id ?: "self",
                senderName = self?.fullName ?: profile.fullName.ifBlank { "Anda" },
                senderVehicle = self?.vehicleDetail ?: profile.displayVehicleLabel,
                type = ChatMessageType.VOICE,
                textContent = "Pesan Suara PTT ($elapsedSec detik)",
                timestampLabel = currentClockLabel(),
                voiceDurationSec = elapsedSec,
                voiceFilePath = capturedFile.absolutePath,
                voiceAudioDataUrl = dataUrl,
                isFromCurrentUser = true,
                senderAvatarPreset = self?.avatarPreset ?: profile.avatarPreset,
                senderAvatarPhotoUri = self?.avatarPhotoUri ?: profile.avatarPhotoUri
            )

            withContext(Dispatchers.Main) {
                val currentRoom = _uiState.value.activeRoom
                val uid = syncRepo.currentUid()
                if (currentRoom != null && currentRoom.isSyncedRoom && uid != null) {
                    syncRepo.sendMessage(currentRoom.roomId, uid, voiceMsg)
                } else {
                    _uiState.update { it.copy(messages = it.messages + voiceMsg) }
                }
            }
        }
    }

    fun toggleVoicePlayback(messageId: String) {
        if (_uiState.value.playingMessageId == messageId) {
            stopVoicePlayback()
            return
        }
        val msg = _uiState.value.messages.firstOrNull { it.id == messageId } ?: return
        stopVoicePlayback()

        viewModelScope.launch(Dispatchers.IO) {
            val appContext = getApplication<Application>().applicationContext
            val localFile = msg.voiceFilePath?.let { File(it) }?.takeIf { it.exists() && it.length() >= 256L }
            val playableFile = localFile ?: run {
                val dataUrl = msg.voiceAudioDataUrl ?: return@run null
                val commaIdx = dataUrl.indexOf(',')
                if (!dataUrl.startsWith("data:audio/") || commaIdx <= 0) return@run null
                val header = dataUrl.substring(0, commaIdx).lowercase(Locale.ROOT)
                val ext = when {
                    header.contains("webm") -> "webm"
                    header.contains("ogg") -> "ogg"
                    header.contains("mpeg") || header.contains("mp3") -> "mp3"
                    else -> "m4a"
                }
                val safeId = msg.id.replace(Regex("[^a-zA-Z0-9_-]"), "").take(48)
                    .ifBlank { "clip" }
                val folder = File(appContext.cacheDir, "voice_ptt").apply { mkdirs() }
                val cached = File(folder, "voice_play_$safeId.$ext")
                if (!cached.exists() || cached.length() < 256L) {
                    val b64 = dataUrl.substring(commaIdx + 1)
                    val decoded = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                        ?: return@run null
                    if (decoded.size < 256) return@run null
                    runCatching {
                        FileOutputStream(cached).use { it.write(decoded) }
                    }.onFailure {
                        return@run null
                    }
                }
                cached
            }

            if (playableFile == null || !playableFile.exists()) {
                withContext(Dispatchers.Main) {
                    showVoiceStatus("Rekaman audio tidak tersedia untuk pesan suara ini.")
                }
                return@launch
            }

            withContext(Dispatchers.Main) {
                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .build()
                    )
                    setOnCompletionListener { mp ->
                        runCatching { mp.release() }
                        if (voicePlayer === mp) voicePlayer = null
                        _uiState.update {
                            if (it.playingMessageId == messageId) it.copy(playingMessageId = null) else it
                        }
                    }
                    setOnErrorListener { mp, _, _ ->
                        runCatching { mp.release() }
                        if (voicePlayer === mp) voicePlayer = null
                        _uiState.update {
                            if (it.playingMessageId == messageId) it.copy(playingMessageId = null) else it
                        }
                        showVoiceStatus("Gagal memutar audio Walkie-Talkie di perangkat.")
                        true
                    }
                }

                val started = runCatching {
                    player.setDataSource(playableFile.absolutePath)
                    player.prepare()
                    player.start()
                }

                if (started.isSuccess) {
                    voicePlayer = player
                    _uiState.update { it.copy(playingMessageId = messageId, voiceStatusMessage = null) }
                } else {
                    runCatching { player.release() }
                    showVoiceStatus("Format audio tidak dapat diputar oleh perangkat.")
                }
            }
        }
    }

    fun updateOwnConditionStatus(newStatus: MemberConditionStatus) {
        val room = _uiState.value.activeRoom ?: return
        val self = room.members.find { it.isCurrentUser } ?: return
        val statusMsg = RoomMessage(
            id = "status-${UUID.randomUUID()}",
            senderId = self.id,
            senderName = self.fullName,
            senderVehicle = self.vehicleDetail,
            type = ChatMessageType.SYSTEM,
            textContent = "${self.fullName} memperbarui status: ${newStatus.label}",
            timestampLabel = currentClockLabel()
        )
        val uid = syncRepo.currentUid()
        if (room.isSyncedRoom && uid != null) {
            syncRepo.updateMemberCondition(room.roomId, uid, newStatus)
            syncRepo.sendMessage(room.roomId, uid, statusMsg)
            return
        }

        val updatedMembers = room.members.map { member ->
            if (member.isCurrentUser) member.copy(conditionStatus = newStatus) else member
        }
        _uiState.update { it.copy(messages = it.messages + statusMsg) }
        recomputeAndCommitRoom(updatedMembers)
    }

    fun assignSweeper(memberId: String) {
        val room = _uiState.value.activeRoom ?: return
        val target = room.members.find { it.id == memberId } ?: return
        val sysMsg = RoomMessage(
            id = "sweeper-${UUID.randomUUID()}",
            senderId = "system",
            senderName = "Tour Leader",
            senderVehicle = "",
            type = ChatMessageType.SYSTEM,
            textContent = "${target.fullName} (${target.vehicleDetail}) ditetapkan sebagai Sweeper penutup barisan.",
            timestampLabel = currentClockLabel()
        )
        val uid = syncRepo.currentUid()
        if (room.isSyncedRoom && uid != null) {
            syncRepo.assignSweeper(room.roomId, memberId, room.members.map { it.id })
            syncRepo.sendMessage(room.roomId, uid, sysMsg)
            return
        }
        val updatedMembers = room.members.map { member ->
            member.copy(
                isSweeper = member.id == memberId,
                isAutoSweeper = false
            )
        }
        _uiState.update { it.copy(messages = it.messages + sysMsg) }
        recomputeAndCommitRoom(updatedMembers)
    }

    fun toggleMemberCoMutawwif(memberId: String) {
        val room = _uiState.value.activeRoom ?: return
        if (!isCurrentUserRoomCreator()) return
        val target = room.members.find { it.id == memberId } ?: return
        if (target.id == room.leaderUid || target.role == UserRole.TOUR_LEADER) return

        val existingUids = room.coMutawwifUids
        val currentlyCoMutawwif = memberId in existingUids || target.isCoMutawwif
        val grant = !currentlyCoMutawwif
        if (grant && existingUids.size >= 5) {
            _uiState.update { it.copy(authError = "Maksimal 5 Co-Mutawwif dalam satu rombongan.") }
            return
        }

        val sysMsg = RoomMessage(
            id = "comtw-${UUID.randomUUID()}",
            senderId = "system",
            senderName = "Mutawwif",
            senderVehicle = "",
            type = ChatMessageType.SYSTEM,
            textContent = if (grant) {
                "${target.fullName} ditunjuk sebagai Co-Mutawwif rombongan (dapat mengatur rute, aktivitas, broadcast & Live Radio)."
            } else {
                "Peran Co-Mutawwif untuk ${target.fullName} telah dicabut."
            },
            timestampLabel = currentClockLabel()
        )

        if (room.isSyncedRoom) {
            val uid = syncRepo.currentUid() ?: return
            viewModelScope.launch {
                val res = syncRepo.toggleRoomCoMutawwif(room.roomId, memberId, grant)
                if (res.isSuccess) {
                    val updatedList = res.getOrDefault(existingUids)
                    _uiState.update { st ->
                        val cur = st.activeRoom ?: return@update st
                        if (cur.roomId != room.roomId) return@update st
                        st.copy(activeRoom = cur.copy(coMutawwifUids = updatedList))
                    }
                    _uiState.value.activeRoom?.members?.let { recomputeAndCommitRoom(it) }
                    syncRepo.sendMessage(room.roomId, uid, sysMsg)
                } else {
                    val msg = res.exceptionOrNull()?.message ?: "Gagal memperbarui peran Co-Mutawwif."
                    _uiState.update { it.copy(authError = msg) }
                }
            }
            return
        }

        val nextList = if (grant) {
            (existingUids + memberId).distinct().take(5)
        } else {
            existingUids.filterNot { it == memberId }
        }
        _uiState.update { st ->
            val cur = st.activeRoom ?: return@update st
            st.copy(
                activeRoom = cur.copy(coMutawwifUids = nextList),
                messages = st.messages + sysMsg
            )
        }
        _uiState.value.activeRoom?.members?.let { recomputeAndCommitRoom(it) }
    }

    // --- Stage 3: Leader Route, Destination, Off-Route & Straggler Config ---

    fun setCustomOriginLatLng(
        latitude: Double,
        longitude: Double,
        placeName: String? = null,
        addressLabel: String? = null
    ) {
        val state = _uiState.value
        val startPoint = RoutePoint(0.14f, 0.86f, latitude, longitude)
        val existing = state.routeConfig.waypoints
        val destPoint = existing.lastOrNull()
            ?: RoutePoint(0.86f, 0.14f, 21.4225, 39.8262)
        val waypoints = if (existing.size >= 3) {
            listOf(startPoint) + existing.drop(1)
        } else {
            buildPolylineToDestination(startPoint, destPoint)
        }
        val estimatedMeters = (GeoUtils.haversineMeters(
            LatLngGeo(latitude, longitude),
            LatLngGeo(destPoint.latitude, destPoint.longitude)
        ) * 1.25).roundToInt().coerceAtLeast(500)

        val resolvedName = placeName?.trim()?.takeIf { it.isNotEmpty() }
            ?: String.format(Locale.US, "Titik Start (%.4f, %.4f)", latitude, longitude)
        val resolvedAddress = addressLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: String.format(Locale.US, "%s · %.4f, %.4f", resolvedName, latitude, longitude)

        lastComputedRouteSig = ""
        val nextConfig = state.routeConfig.copy(
            originName = resolvedName,
            originAddress = resolvedAddress,
            originLockedByLeader = true,
            waypoints = waypoints,
            routeInstructions = emptyList(),
            totalRouteMeters = estimatedMeters
        )
        _uiState.update { it.copy(routeConfig = nextConfig) }
        if (state.activeRoom?.isSyncedRoom == true) {
            syncRepo.updateRouteConfig(state.activeRoom.roomId, nextConfig)
        }
        syncMembersToUpdatedRoute()
    }

    fun useCurrentGpsAsOrigin(): Boolean {
        val state = _uiState.value
        val lat = state.userGpsLat
        val lng = state.userGpsLng
        if (lat == null || lng == null || !GeoUtils.hasValidGeoCoord(lat, lng)) {
            return false
        }
        setCustomOriginLatLng(
            latitude = lat,
            longitude = lng,
            placeName = "Lokasi GPS Saya Sekarang",
            addressLabel = String.format(Locale.US, "GPS Perangkat · %.5f, %.5f", lat, lng)
        )
        return true
    }

    fun selectRoutePreference(preference: RoutePreference) {
        val state = _uiState.value
        if (state.routeConfig.routePreference == preference) return
        lastComputedRouteSig = ""
        val nextConfig = state.routeConfig.copy(
            routePreference = preference,
            routeInstructions = emptyList()
        )
        _uiState.update { it.copy(routeConfig = nextConfig) }
        if (state.activeRoom?.isSyncedRoom == true) {
            syncRepo.updateRouteConfig(state.activeRoom.roomId, nextConfig)
        }
    }

    fun selectDestinationPreset(preset: DestinationPreset) {
        val state = _uiState.value
        val existingStart = state.routeConfig.waypoints.firstOrNull()
        val start = if (state.routeConfig.originLockedByLeader && existingStart != null) {
            existingStart
        } else if (existingStart != null) {
            existingStart
        } else {
            state.userGpsLat?.let { lat ->
                state.userGpsLng?.let { lng -> RoutePoint(0.14f, 0.86f, lat, lng) }
            } ?: RoutePoint(0.14f, 0.86f, 21.4180, 39.8275)
        }

        val waypoints = buildPolylineToDestination(start, preset.endPoint)
        val estimatedMeters = if (state.routeConfig.originLockedByLeader) {
            (GeoUtils.haversineMeters(
                LatLngGeo(start.latitude, start.longitude),
                LatLngGeo(preset.endPoint.latitude, preset.endPoint.longitude)
            ) * 1.25).roundToInt().coerceAtLeast(500)
        } else {
            preset.totalMeters
        }
        val coordText = String.format(
            Locale.US,
            "%.4f, %.4f",
            preset.endPoint.latitude,
            preset.endPoint.longitude
        )
        val addressText = "${preset.name} · $coordText"
        lastComputedRouteSig = ""
        val nextConfig = state.routeConfig.copy(
            destinationName = preset.name,
            destinationAddress = addressText,
            destinationStops = listOf(
                DestinationStop(
                    id = "stop-1",
                    name = preset.name,
                    address = addressText,
                    latitude = preset.endPoint.latitude,
                    longitude = preset.endPoint.longitude
                )
            ),
            waypoints = waypoints,
            routeInstructions = emptyList(),
            totalRouteMeters = estimatedMeters
        )
        _uiState.update {
            it.copy(routeConfig = nextConfig, isPickingDestinationOnMap = false)
        }
        if (state.activeRoom?.isSyncedRoom == true) {
            syncRepo.updateRouteConfig(state.activeRoom.roomId, nextConfig)
        }
        syncMembersToUpdatedRoute()
    }

    fun setCustomDestinationLatLng(
        latitude: Double,
        longitude: Double,
        placeName: String? = null,
        addressLabel: String? = null
    ) {
        val state = _uiState.value
        val existingStart = state.routeConfig.waypoints.firstOrNull()
        val start = if (state.routeConfig.originLockedByLeader && existingStart != null) {
            existingStart
        } else if (existingStart != null) {
            existingStart
        } else {
            state.userGpsLat?.let { lat ->
                state.userGpsLng?.let { lng -> RoutePoint(0.14f, 0.86f, lat, lng) }
            } ?: RoutePoint(0.14f, 0.86f, 21.4180, 39.8275)
        }

        val endPoint = RoutePoint(0.86f, 0.14f, latitude, longitude)
        val waypoints = buildPolylineToDestination(start, endPoint)
        val estimatedMeters = (GeoUtils.haversineMeters(
            LatLngGeo(start.latitude, start.longitude),
            LatLngGeo(latitude, longitude)
        ) * 1.25).roundToInt().coerceAtLeast(500)

        val resolvedName = placeName?.trim()?.takeIf { it.isNotEmpty() }
            ?: String.format(Locale.US, "Titik Tujuan (%.4f, %.4f)", latitude, longitude)
        val resolvedAddress = addressLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: String.format(Locale.US, "%s · %.4f, %.4f", resolvedName, latitude, longitude)

        lastComputedRouteSig = ""
        val nextConfig = state.routeConfig.copy(
            destinationName = resolvedName,
            destinationAddress = resolvedAddress,
            destinationStops = listOf(
                DestinationStop(
                    id = "stop-1",
                    name = resolvedName,
                    address = resolvedAddress,
                    latitude = latitude,
                    longitude = longitude
                )
            ),
            waypoints = waypoints,
            routeInstructions = emptyList(),
            totalRouteMeters = estimatedMeters
        )
        _uiState.update {
            it.copy(routeConfig = nextConfig, isPickingDestinationOnMap = false)
        }
        if (state.activeRoom?.isSyncedRoom == true) {
            syncRepo.updateRouteConfig(state.activeRoom.roomId, nextConfig)
        }
        syncMembersToUpdatedRoute()
    }

    fun addDestinationPoint(
        latitude: Double,
        longitude: Double,
        placeName: String? = null,
        addressLabel: String? = null
    ) {
        val state = _uiState.value
        val existingStops = state.routeConfig.destinationStops
        val maxStops = state.planEntitlements.maxDestinationStops.coerceIn(1, 12)
        if (existingStops.size >= maxStops) {
            if (maxStops < 12) {
                openUpgradePlansModal(
                    "Paket ${state.planEntitlements.name} hanya mendukung $maxStops tujuan utama. Upgrade ke Member Bulanan atau Tahunan untuk rute Multi-Titik hingga 12 pemberhentian."
                )
            }
            return
        }
        val resolvedName = placeName?.trim()?.takeIf { it.isNotEmpty() }
            ?: String.format(Locale.US, "Titik Tujuan #%d", existingStops.size + 1)
        val resolvedAddress = addressLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: String.format(Locale.US, "%s · %.4f, %.4f", resolvedName, latitude, longitude)
        val newStop = DestinationStop(
            id = "stop-${System.currentTimeMillis()}-${existingStops.size + 1}",
            name = resolvedName,
            address = resolvedAddress,
            latitude = latitude,
            longitude = longitude
        )
        applyDestinationStops(existingStops + newStop)
    }

    fun removeDestinationPoint(stopId: String) {
        val existingStops = _uiState.value.routeConfig.destinationStops
        if (existingStops.size <= 1) return
        val remaining = existingStops.filterNot { it.id == stopId }
        if (remaining.isEmpty()) return
        applyDestinationStops(remaining)
    }

    fun moveDestinationPoint(stopId: String, direction: Int) {
        val existingStops = _uiState.value.routeConfig.destinationStops.toMutableList()
        val idx = existingStops.indexOfFirst { it.id == stopId }
        if (idx < 0) return
        val target = idx + direction
        if (target !in existingStops.indices) return
        val item = existingStops.removeAt(idx)
        existingStops.add(target, item)
        applyDestinationStops(existingStops)
    }

    private fun applyDestinationStops(stops: List<DestinationStop>) {
        if (stops.isEmpty()) return
        val state = _uiState.value
        val currentConfig = state.routeConfig
        val maxStops = state.planEntitlements.maxDestinationStops.coerceIn(1, 12)
        val originWp = currentConfig.waypoints.firstOrNull()
            ?: RoutePoint(
                0.14f,
                0.86f,
                state.userGpsLat ?: 21.4180,
                state.userGpsLng ?: 39.8275
            )
        val trimmedStops = stops.take(maxStops)
        val allGeo = listOf(LatLngGeo(originWp.latitude, originWp.longitude)) +
            trimmedStops.map { LatLngGeo(it.latitude, it.longitude) }
        val newWaypoints = if (trimmedStops.size == 1) {
            buildPolylineToDestination(
                originWp,
                RoutePoint(0.86f, 0.14f, trimmedStops.first().latitude, trimmedStops.first().longitude)
            )
        } else {
            GeoUtils.toRoutePoints(allGeo)
        }
        val estimatedMeters = (GeoUtils.computePolylineLengthMeters(allGeo) * 1.25)
            .roundToInt()
            .coerceAtLeast(500)
        val finalStop = trimmedStops.last()
        lastComputedRouteSig = ""
        val nextConfig = currentConfig.copy(
            destinationName = finalStop.name,
            destinationAddress = finalStop.address,
            destinationStops = trimmedStops,
            waypoints = newWaypoints,
            routeInstructions = emptyList(),
            totalRouteMeters = estimatedMeters
        )
        _uiState.update {
            it.copy(routeConfig = nextConfig, isPickingDestinationOnMap = false)
        }
        if (state.activeRoom?.isSyncedRoom == true) {
            syncRepo.updateRouteConfig(state.activeRoom.roomId, nextConfig)
        }
        syncMembersToUpdatedRoute()
    }

    fun setPickingDestinationMode(enabled: Boolean) {
        _uiState.update {
            it.copy(
                isPickingDestinationOnMap = enabled,
                isPickingCheckpointOnMap = false
            )
        }
    }

    fun updateCustomWaypoints(waypoints: List<RoutePoint>, destinationName: String? = null) {
        if (waypoints.size < 2) return
        val state = _uiState.value
        lastComputedRouteSig = ""
        val nextConfig = state.routeConfig.copy(
            destinationName = destinationName?.takeIf { it.isNotBlank() }
                ?: state.routeConfig.destinationName,
            waypoints = waypoints,
            routeInstructions = emptyList()
        )
        _uiState.update { it.copy(routeConfig = nextConfig) }
        if (state.activeRoom?.isSyncedRoom == true) {
            syncRepo.updateRouteConfig(state.activeRoom.roomId, nextConfig)
        }
        syncMembersToUpdatedRoute()
    }

    fun updateComputedTomTomRoute(
        distanceMeters: Int,
        roadWaypoints: List<RoutePoint>,
        instructions: List<RouteInstruction> = emptyList()
    ) {
        if (roadWaypoints.size < 2) return
        val state = _uiState.value
        val first = roadWaypoints.first()
        val last = roadWaypoints.last()
        val sig = String.format(
            Locale.US,
            "%s|%.4f,%.4f->%.4f,%.4f|%d|%d",
            state.routeConfig.routePreference.id,
            first.latitude,
            first.longitude,
            last.latitude,
            last.longitude,
            roadWaypoints.size,
            instructions.size
        )
        if (sig == lastComputedRouteSig) return
        lastComputedRouteSig = sig

        val nextConfig = state.routeConfig.copy(
            waypoints = roadWaypoints,
            routeInstructions = instructions,
            totalRouteMeters = distanceMeters.coerceAtLeast(100)
        )
        _uiState.update { it.copy(routeConfig = nextConfig) }
        if (state.activeRoom?.isSyncedRoom == true && isCurrentUserEffectiveLeader()) {
            syncRepo.updateRouteConfig(state.activeRoom.roomId, nextConfig)
        }
    }

    private fun recordGpsPoint(lat: Double, lng: Double, accuracyMeters: Int) {
        if (!GeoUtils.hasValidGeoCoord(lat, lng)) return
        val isFirst = recordedTrackPoints.isEmpty()
        if (!isFirst && accuracyMeters > 80) return
        val nextPt = LatLngGeo(lat, lng)
        val prev = recordedTrackPoints.lastOrNull()
        if (prev == null || GeoUtils.haversineMeters(prev, nextPt) >= 15.0) {
            recordedTrackPoints.add(nextPt)
            if (recordedTrackPoints.size > 1800) {
                val compact = GeoUtils.downsampleTrackPoints(recordedTrackPoints, 15.0, 300)
                recordedTrackPoints.clear()
                recordedTrackPoints.addAll(compact)
            }
        }
    }

    private fun seedRecordedTrackFromStart(lat: Double, lng: Double) {
        recordedTrackPoints.clear()
        if (GeoUtils.hasValidGeoCoord(lat, lng)) {
            recordedTrackPoints.add(LatLngGeo(lat, lng))
        }
    }

    private fun mergeCloudTrips(cloudTrips: List<TripHistoryRecord>) {
        if (cloudTrips.isEmpty()) return
        _uiState.update { state ->
            val existingById = state.tripHistory.associateBy { it.id }
            val mergedCloud = cloudTrips.map { cloud ->
                val existing = existingById[cloud.id]
                if (existing != null) {
                    existing.copy(
                        waypoints = if (cloud.waypoints.size >= 2) cloud.waypoints else existing.waypoints
                    )
                } else {
                    cloud
                }
            }
            val cloudIds = mergedCloud.map { it.id }.toSet()
            val remainingLocal = state.tripHistory.filterNot { it.id in cloudIds }
            val combined = mergedCloud + remainingLocal
            state.copy(
                tripHistory = combined,
                selectedTripId = state.selectedTripId ?: combined.firstOrNull()?.id
            )
        }
    }

    fun resetDefaultWaypoints() {
        val state = _uiState.value
        val first = state.routeConfig.waypoints.firstOrNull()
        val last = state.routeConfig.waypoints.lastOrNull()
        val resetWaypoints = if (first != null && last != null &&
            (state.routeConfig.originLockedByLeader || state.routeConfig.waypoints.size >= 2)
        ) {
            listOf(first, last)
        } else {
            ConvoyRouteConfig.defaultWaypoints()
        }
        lastComputedRouteSig = ""
        val nextConfig = state.routeConfig.copy(
            waypoints = resetWaypoints,
            routeInstructions = emptyList()
        )
        _uiState.update { it.copy(routeConfig = nextConfig) }
        if (state.activeRoom?.isSyncedRoom == true) {
            syncRepo.updateRouteConfig(state.activeRoom.roomId, nextConfig)
        }
        syncMembersToUpdatedRoute()
    }

    fun updateMaxStragglerDistance(meters: Int) {
        val state = _uiState.value
        val nextConfig = state.routeConfig.copy(maxStragglerDistanceMeters = meters)
        _uiState.update { it.copy(routeConfig = nextConfig) }
        if (state.activeRoom?.isSyncedRoom == true) {
            syncRepo.updateRouteSettings(
                roomId = state.activeRoom.roomId,
                maxStragglerDistanceMeters = meters
            )
        }
        _uiState.value.activeRoom?.members?.let { recomputeAndCommitRoom(it) }
    }

    fun updateOffRouteTolerance(meters: Int) {
        val state = _uiState.value
        val nextConfig = state.routeConfig.copy(offRouteToleranceMeters = meters)
        _uiState.update { it.copy(routeConfig = nextConfig) }
        if (state.activeRoom?.isSyncedRoom == true) {
            syncRepo.updateRouteSettings(
                roomId = state.activeRoom.roomId,
                offRouteToleranceMeters = meters
            )
        }
        _uiState.value.activeRoom?.members?.let { recomputeAndCommitRoom(it) }
    }

    fun toggleSoundAlert() {
        val state = _uiState.value
        val nextEnabled = !state.routeConfig.soundAlertEnabled
        val nextConfig = state.routeConfig.copy(soundAlertEnabled = nextEnabled)
        _uiState.update { it.copy(routeConfig = nextConfig) }
        if (state.activeRoom?.isSyncedRoom == true) {
            syncRepo.updateRouteSettings(
                roomId = state.activeRoom.roomId,
                soundAlertEnabled = nextEnabled
            )
        }
    }

    fun toggleOffRouteSimulation() {
        val state = _uiState.value
        val room = state.activeRoom ?: return
        if (room.isSyncedRoom) return
        val nextActive = !state.isOffRouteSimActive
        _uiState.update { it.copy(isOffRouteSimActive = nextActive) }
        val waypoints = state.routeConfig.waypoints
        val updated = room.members.map { member ->
            if (member.isCurrentUser) {
                val nextPos = interpolateAlongPolyline(
                    progress = member.mapPosition.routeProgress,
                    waypoints = waypoints,
                    lateralOffset = if (nextActive) 0.12f else 0f,
                    speedKmh = member.mapPosition.speedKmh
                )
                member.copy(mapPosition = nextPos)
            } else member
        }
        recomputeAndCommitRoom(updated)
    }

    fun toggleStragglerSimulation() {
        val state = _uiState.value
        val room = state.activeRoom ?: return
        if (room.isSyncedRoom) return
        val nextActive = !state.isStragglerSimActive
        _uiState.update { it.copy(isStragglerSimActive = nextActive) }
        val waypoints = state.routeConfig.waypoints
        val ordered = room.members.sortedByDescending { it.mapPosition.routeProgress }
        val tailId = ordered.lastOrNull()?.id ?: return

        val updated = room.members.map { member ->
            if (member.id == tailId) {
                val targetProgress = if (nextActive) 0.18f else 0.56f
                val nextPos = interpolateAlongPolyline(
                    progress = targetProgress,
                    waypoints = waypoints,
                    lateralOffset = 0f,
                    speedKmh = if (nextActive) 28 else 52
                )
                member.copy(
                    mapPosition = nextPos,
                    lastLocationText = landmarkForProgress(targetProgress)
                )
            } else member
        }
        recomputeAndCommitRoom(updated)
    }

    fun toggleMissingPilgrimSimulation() {
        val state = _uiState.value
        val room = state.activeRoom ?: return
        if (room.isSyncedRoom) return
        val nextActive = !state.isMissingPilgrimSimActive
        val targetId = room.members.firstOrNull { !it.isCurrentUser && it.id.contains("peer-2") }?.id
            ?: room.members.firstOrNull { !it.isCurrentUser && it.id.contains("sim-1") }?.id
            ?: room.members.lastOrNull { !it.isCurrentUser }?.id
            ?: return

        val updated = room.members.map { member ->
            if (member.id == targetId) {
                if (nextActive) {
                    member.copy(
                        connectionStatus = ConnectionStatus.OFFLINE,
                        lastLocationText = "Terakhir: Area Ajyad (Sinyal terputus >75 dtk)",
                        lastUpdatedLabel = "2 mnt lalu",
                        mapPosition = member.mapPosition.copy(speedKmh = 0)
                    )
                } else {
                    member.copy(
                        connectionStatus = ConnectionStatus.CONNECTED,
                        lastLocationText = landmarkForProgress(member.mapPosition.routeProgress),
                        lastUpdatedLabel = "Baru saja",
                        mapPosition = member.mapPosition.copy(speedKmh = 5)
                    )
                }
            } else member
        }
        _uiState.update { it.copy(isMissingPilgrimSimActive = nextActive) }
        recomputeAndCommitRoom(updated)
    }

    private fun evaluateMissingPilgrimAlert(
        room: TourRoom,
        nowMs: Long = System.currentTimeMillis()
    ): MissingPilgrimAlertState {
        val curState = _uiState.value
        val selfActivelyTracking = curState.isNetworkOnline && curState.gpsStatus == GpsTrackingStatus.ACTIVE
        val affected = room.members.filter { member ->
            if (member.isCurrentUser && selfActivelyTracking) {
                return@filter false
            }
            val isOffline = member.connectionStatus == ConnectionStatus.OFFLINE
            val isStale = room.isSyncedRoom &&
                member.lastUpdatedEpochMs > 0L &&
                (nowMs - member.lastUpdatedEpochMs >= MISSING_PILGRIM_THRESHOLD_MS)
            isOffline || isStale
        }
        if (affected.isEmpty()) {
            lastNotifiedMissingSig = ""
            return MissingPilgrimAlertState()
        }
        val sig = affected.map { it.id }.sorted().joinToString(",")
        if (sig != lastNotifiedMissingSig) {
            lastNotifiedMissingSig = sig
            postMissingPilgrimNotification(affected)
        }
        val oldestStaleLabel = affected.firstNotNullOfOrNull { m ->
            m.lastUpdatedLabel.takeIf { it.isNotBlank() }
        }.orEmpty()
        return MissingPilgrimAlertState(
            isTriggered = true,
            affectedMembers = affected,
            thresholdSeconds = (MISSING_PILGRIM_THRESHOLD_MS / 1000L).toInt(),
            staleSinceLabel = oldestStaleLabel
        )
    }

    private fun syncMembersToUpdatedRoute() {
        val state = _uiState.value
        val room = state.activeRoom ?: return
        if (room.isSyncedRoom) {
            recomputeAndCommitRoom(room.members)
            return
        }
        val synced = room.members.map { member ->
            if (member.isCurrentUser && state.gpsStatus == GpsTrackingStatus.ACTIVE) {
                return@map member
            }
            val offset = if (member.isCurrentUser && state.isOffRouteSimActive) 0.12f else 0f
            member.copy(
                mapPosition = interpolateAlongPolyline(
                    progress = member.mapPosition.routeProgress,
                    waypoints = state.routeConfig.waypoints,
                    lateralOffset = offset,
                    speedKmh = member.mapPosition.speedKmh
                )
            )
        }
        recomputeAndCommitRoom(synced)
    }

    private fun recomputeAndCommitRoom(rawMembers: List<ConvoyMember>) {
        val state = _uiState.value
        val route = state.routeConfig
        val room = state.activeRoom ?: return
        val wpHash = route.waypoints.hashCode()

        val enriched = rawMembers.map { member ->
            val lat = member.mapPosition.latitude
            val lng = member.mapPosition.longitude
            val hasValidGeo = abs(lat) > 0.001 || abs(lng) > 0.001
            if (hasValidGeo && route.waypoints.size >= 2) {
                val cacheKey = MemberRouteCacheKey(
                    memberId = member.id,
                    latRounded5 = (lat * 100_000.0).roundToInt(),
                    lngRounded5 = (lng * 100_000.0).roundToInt(),
                    waypointsHash = wpHash
                )
                val cached = memberRouteEvalCache[member.id]
                val eval = if (cached != null && cached.first == cacheKey) {
                    cached.second
                } else {
                    GeoUtils.evaluatePositionAlongRoute(
                        pos = LatLngGeo(lat, lng),
                        waypoints = route.waypoints,
                        totalRouteMetersFallback = route.totalRouteMeters
                    ).also { computed ->
                        memberRouteEvalCache[member.id] = cacheKey to computed
                    }
                }
                member.copy(
                    routeDistanceMeters = eval.distanceTraveledMeters,
                    offRouteMeters = eval.offRouteMeters,
                    mapPosition = member.mapPosition.copy(routeProgress = eval.routeProgress)
                )
            } else {
                val routeMeters = (member.mapPosition.routeProgress * route.totalRouteMeters).roundToInt()
                member.copy(routeDistanceMeters = routeMeters, offRouteMeters = 0)
            }
        }

        val leaderMember = enriched.firstOrNull {
            room.leaderUid.isNotBlank() && it.id == room.leaderUid
        } ?: enriched.firstOrNull { it.role == UserRole.TOUR_LEADER }
        val resolvedLeaderId = leaderMember?.id ?: room.leaderUid
        val coLeaderResult = GeoUtils.selectClosestCoLeader(enriched, resolvedLeaderId)

        val effectiveCoLeaderUid = coLeaderResult.coLeaderUid ?: room.coLeaderUid
        val isTroubleActive = room.leaderTroubleActive || (!room.isSyncedRoom && state.isLeaderTroubleSimActive)
        val effectiveActingUid = if (isTroubleActive) {
            room.actingLeaderUid.takeIf { id -> id.isNotBlank() && enriched.any { it.id == id } }
                ?: effectiveCoLeaderUid.ifBlank { resolvedLeaderId }
        } else {
            resolvedLeaderId
        }

        val sortedByRoute = enriched.sortedByDescending { it.routeDistanceMeters }
        val rankMap = sortedByRoute.mapIndexed { idx, m -> m.id to (idx + 1) }.toMap()
        val hasManualSweeper = enriched.any { it.isSweeper && !it.isAutoSweeper }
        val autoSweeperId = if (!hasManualSweeper && sortedByRoute.size >= 2) {
            val nonLeaderRearmost = sortedByRoute.asReversed().firstOrNull {
                it.id != resolvedLeaderId &&
                    it.id != effectiveActingUid &&
                    it.role != UserRole.TOUR_LEADER
            }
            (nonLeaderRearmost ?: sortedByRoute.last()).id
        } else {
            ""
        }

        val rankedMembers = enriched.map {
            val isManualSweeper = it.isSweeper && !it.isAutoSweeper
            val isAutoSweeper = !hasManualSweeper && autoSweeperId.isNotBlank() && it.id == autoSweeperId
            it.copy(
                convoyOrderRank = rankMap[it.id] ?: 1,
                isCoLeader = effectiveCoLeaderUid.isNotBlank() && it.id == effectiveCoLeaderUid,
                isActingLeader = effectiveActingUid.isNotBlank() && it.id == effectiveActingUid,
                isCoMutawwif = it.id in room.coMutawwifUids,
                isSweeper = isManualSweeper || isAutoSweeper,
                isAutoSweeper = isAutoSweeper,
                distanceToLeaderMeters = coLeaderResult.distanceByMemberId[it.id]
            )
        }
        val sortedRanked = rankedMembers.sortedByDescending { it.routeDistanceMeters }

        if (room.isSyncedRoom &&
            !coLeaderResult.coLeaderUid.isNullOrBlank() &&
            coLeaderResult.coLeaderUid != room.coLeaderUid &&
            coLeaderResult.coLeaderUid != lastSyncedCoLeaderUid
        ) {
            val uid = syncRepo.currentUid()
            if (uid != null && (uid == resolvedLeaderId || uid == effectiveActingUid)) {
                val targetCoLeaderUid = coLeaderResult.coLeaderUid
                lastSyncedCoLeaderUid = targetCoLeaderUid
                viewModelScope.launch {
                    val ok = syncRepo.updateCoLeaderUid(room.roomId, targetCoLeaderUid)
                    if (!ok && lastSyncedCoLeaderUid == targetCoLeaderUid) {
                        lastSyncedCoLeaderUid = ""
                    }
                }
            }
        }

        val self = rankedMembers.find { it.isCurrentUser }
        val selfDeviation = self?.offRouteMeters ?: 0
        val offRouteAlert = OffRouteAlertState(
            isOffRoute = selfDeviation > route.offRouteToleranceMeters,
            deviationMeters = selfDeviation,
            toleranceMeters = route.offRouteToleranceMeters
        )

        val stragglerAlert = if (sortedRanked.size >= 2) {
            val designatedSweeper = sortedRanked.find { it.isSweeper && it.id != sortedRanked.last().id }
            val aheadVehicle = designatedSweeper ?: sortedRanked[sortedRanked.size - 2]
            val trailingVehicle = sortedRanked[sortedRanked.size - 1]
            val gapMeters = (aheadVehicle.routeDistanceMeters - trailingVehicle.routeDistanceMeters)
                .coerceAtLeast(0)
            StragglerAlertState(
                isTriggered = gapMeters > route.maxStragglerDistanceMeters,
                trailingMember = trailingVehicle,
                aheadMember = aheadVehicle,
                gapMeters = gapMeters,
                maxAllowedMeters = route.maxStragglerDistanceMeters
            )
        } else {
            StragglerAlertState(maxAllowedMeters = route.maxStragglerDistanceMeters)
        }

        val nextRoom = room.copy(
            members = rankedMembers,
            leaderUid = resolvedLeaderId,
            coLeaderUid = effectiveCoLeaderUid,
            actingLeaderUid = effectiveActingUid,
            leaderTroubleActive = isTroubleActive
        )
        val missingAlert = evaluateMissingPilgrimAlert(nextRoom)

        _uiState.update {
            it.copy(
                activeRoom = nextRoom,
                offRouteAlert = offRouteAlert,
                stragglerAlert = stragglerAlert,
                missingPilgrimAlert = missingAlert
            )
        }
    }

    private fun initialRoomMessages(roomCode: String): List<RoomMessage> = listOf(
        RoomMessage(
            id = "init-sys",
            senderId = "system",
            senderName = "Sistem Safar",
            senderVehicle = "",
            type = ChatMessageType.SYSTEM,
            textContent = "Room $roomCode aktif. Jaga kekompakan rombongan dan pantau titik kumpul di peta.",
            timestampLabel = currentClockLabel()
        ),
        RoomMessage(
            id = "init-1",
            senderId = "leader",
            senderName = "Ust. Ahmad Fauzi",
            senderVehicle = "Bus Rombongan #1",
            type = ChatMessageType.TEXT,
            textContent = "Jamaah siap, rute Masjidil Haram telah ditetapkan.",
            timestampLabel = currentClockLabel(),
            senderAvatarPreset = AvatarPreset.PILOT_CLASSIC
        )
    )

    private fun currentClockLabel(): String {
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
    }

    private fun buildPolylineToDestination(start: RoutePoint, end: RoutePoint): List<RoutePoint> {
        val mid1 = RoutePoint(
            xFraction = start.xFraction + (end.xFraction - start.xFraction) * 0.33f,
            yFraction = start.yFraction + (end.yFraction - start.yFraction) * 0.33f,
            latitude = start.latitude + (end.latitude - start.latitude) * 0.33,
            longitude = start.longitude + (end.longitude - start.longitude) * 0.33
        )
        val mid2 = RoutePoint(
            xFraction = start.xFraction + (end.xFraction - start.xFraction) * 0.66f,
            yFraction = start.yFraction + (end.yFraction - start.yFraction) * 0.66f,
            latitude = start.latitude + (end.latitude - start.latitude) * 0.66,
            longitude = start.longitude + (end.longitude - start.longitude) * 0.66
        )
        return listOf(start, mid1, mid2, end)
    }

    private fun interpolateAlongPolyline(
        progress: Float,
        waypoints: List<RoutePoint>,
        lateralOffset: Float,
        speedKmh: Int
    ): MapPosition {
        val p = progress.coerceIn(0.05f, 0.95f)
        if (waypoints.size < 2) {
            return MapPosition(p, 0.5f, 0.5f, 21.4225, 39.8262, speedKmh)
        }
        val segmentCount = waypoints.size - 1
        val scaled = p * segmentCount
        val idx = scaled.toInt().coerceIn(0, segmentCount - 1)
        val localT = scaled - idx
        val a = waypoints[idx]
        val b = waypoints[idx + 1]

        val dx = b.xFraction - a.xFraction
        val dy = b.yFraction - a.yFraction
        val len = hypot(dx, dy).coerceAtLeast(0.001f)
        val perpX = -dy / len
        val perpY = dx / len

        val dLat = b.latitude - a.latitude
        val dLng = b.longitude - a.longitude
        val geoLen = hypot(dLat, dLng).coerceAtLeast(0.0001)
        val latShift = (-dLng / geoLen) * lateralOffset * 0.03
        val lngShift = (dLat / geoLen) * lateralOffset * 0.03

        val x = (a.xFraction + dx * localT + perpX * lateralOffset).coerceIn(0.06f, 0.94f)
        val y = (a.yFraction + dy * localT + perpY * lateralOffset).coerceIn(0.06f, 0.94f)
        val lat = a.latitude + dLat * localT + latShift
        val lng = a.longitude + dLng * localT + lngShift

        return MapPosition(p, x, y, lat, lng, speedKmh)
    }

    private fun landmarkForProgress(progress: Float): String {
        return when {
            progress < 0.30f -> "Area Ajyad Makkah"
            progress < 0.50f -> "Pelataran King Abdulaziz"
            progress < 0.70f -> "Koridor Mataf Masjidil Haram"
            else -> "Area Ka'bah · Masjidil Haram"
        }
    }

    fun selectTripHistory(tripId: String) {
        _uiState.update { it.copy(selectedTripId = tripId) }
    }

    fun consumePendingAutoFinishNavigation(): String? {
        val pending = _uiState.value.pendingAutoFinishTripId ?: return null
        _uiState.update { it.copy(pendingAutoFinishTripId = null) }
        return pending
    }

    fun clearAutoFinishNotice() {
        _uiState.update { it.copy(autoFinishedTripNotice = null) }
    }

    fun finishAndSaveCurrentTrip(
        autoEndedByLeader: Boolean = false,
        autoEndReason: String? = null
    ): TripHistoryRecord? {
        val state = _uiState.value
        val room = state.activeRoom ?: return null
        if (!autoEndedByLeader && !isCurrentUserRoomCreator()) {
            return null
        }
        roomUnsubscribe?.invoke()
        roomUnsubscribe = null
        seededChatRoomId = ""
        seenChatMessageIds.clear()
        voiceTimerJob?.cancel()
        releaseVoiceRecorder(deleteFile = true)
        stopVoicePlayback()
        val route = state.routeConfig
        val role = state.selectedRole ?: UserRole.MEMBER

        val activeSpeeds = room.members.map { it.mapPosition.speedKmh }.filter { it > 0 }
        val avgSpeed = if (activeSpeeds.isNotEmpty()) activeSpeeds.average().roundToInt() else 52
        val maxSpeed = (activeSpeeds.maxOrNull() ?: 64) + 12

        val snapshotTrack = recordedTrackPoints.toList()
        recordedTrackPoints.clear()
        lastComputedRouteSig = ""
        val compactedTrack = if (snapshotTrack.size >= 2) {
            GeoUtils.downsampleTrackPoints(snapshotTrack, 15.0, 140)
        } else {
            emptyList()
        }
        val recordedLengthMeters = if (compactedTrack.size >= 2) {
            GeoUtils.computePolylineLengthMeters(compactedTrack)
        } else {
            0
        }
        val useRecordedTrack = compactedTrack.size >= 2 && recordedLengthMeters >= 50
        val savedWaypoints = if (useRecordedTrack) {
            GeoUtils.toRoutePoints(compactedTrack)
        } else {
            route.waypoints
        }

        val distanceKm = if (useRecordedTrack) {
            (recordedLengthMeters / 1000.0).coerceAtLeast(0.1)
        } else {
            val polyMeters = GeoUtils.computePolylineLengthMeters(
                route.waypoints.map { LatLngGeo(it.latitude, it.longitude) }
            )
            ((polyMeters.takeIf { it >= 100 } ?: route.totalRouteMeters) / 1000.0).coerceAtLeast(0.5)
        }

        val estMinutes = ((distanceKm / avgSpeed.coerceAtLeast(25)) * 60.0)
            .roundToInt()
            .coerceAtLeast(15)
        val hours = estMinutes / 60
        val mins = estMinutes % 60
        val durationLabel = if (hours > 0) "${hours}j ${mins}m" else "$mins mnt"

        val nowLabel = currentClockLabel()
        val dateLabel = SimpleDateFormat("dd MMM yyyy", Locale("id", "ID")).format(Date())

        val checkpointLogs = route.checkpoints.mapIndexed { idx, cp ->
            VisitedCheckpointLog(
                id = cp.id,
                name = cp.name,
                arrivedAtLabel = "Check #${idx + 1}",
                xFraction = cp.xFraction,
                yFraction = cp.yFraction,
                latitude = cp.latitude,
                longitude = cp.longitude
            )
        }

        val participants = room.members.map { m ->
            TripParticipantSummary(
                id = m.id,
                fullName = m.fullName,
                vehicleType = m.vehicleType,
                vehicleDetail = m.vehicleDetail,
                licensePlate = m.licensePlate,
                role = m.role,
                isSweeper = m.isSweeper,
                avatarPreset = m.avatarPreset,
                avatarPhotoUri = m.avatarPhotoUri
            )
        }

        val record = TripHistoryRecord(
            id = "trip-${UUID.randomUUID()}",
            roomId = room.roomId,
            tourTitle = room.roomTitle,
            dateLabel = dateLabel,
            timeRangeLabel = "Selesai $nowLabel",
            durationLabel = durationLabel,
            durationMinutes = estMinutes,
            distanceKm = distanceKm,
            avgSpeedKmh = avgSpeed,
            maxSpeedKmh = maxSpeed,
            userRole = role,
            destinationName = route.destinationName,
            destinationAddress = route.destinationAddress,
            waypoints = savedWaypoints,
            visitedCheckpoints = checkpointLogs,
            participants = participants
        )

        familyLinkUnsubscribe?.invoke()
        familyLinkUnsubscribe = null
        lastNotifiedMissingSig = ""
        expiredHandledRoomId = ""
        clearPersistedActiveRoom()
        SafarBackgroundService.stop(getApplication<Application>().applicationContext)

        _uiState.update { cur ->
            val maxLocalTrips = cur.planEntitlements.maxSavedTripsLocal
            val mergedTrips = listOf(record) + cur.tripHistory
            val cappedTrips = if (maxLocalTrips != null) mergedTrips.take(maxLocalTrips) else mergedTrips
            cur.copy(
                tripHistory = cappedTrips,
                selectedTripId = record.id,
                lastCompletedTrip = record,
                activeRoom = null,
                activeRoomExpiryEval = RoomExpiryEvaluation(),
                activeUpgradeWarningMsg = null,
                roomActivities = emptyList(),
                roomActivityProgress = emptyMap(),
                sosState = SosEmergencyState(),
                missingPilgrimAlert = MissingPilgrimAlertState(),
                isOffRouteSimActive = false,
                isStragglerSimActive = false,
                isLeaderTroubleSimActive = false,
                isMissingPilgrimSimActive = false,
                myFamilyLink = null,
                familyLinkError = null,
                pendingAutoFinishTripId = if (autoEndedByLeader) record.id else null,
                autoFinishedTripNotice = if (autoEndedByLeader) {
                    autoEndReason ?: "Ketua Rombongan telah mengakhiri perjalanan. Catatan safar Anda otomatis tersimpan ke riwayat."
                } else {
                    null
                }
            )
        }
        if (syncRepo.isAvailable()) {
            viewModelScope.launch {
                val uid = syncRepo.currentUid()
                if (uid != null) {
                    val isCreator = room.leaderUid == uid
                    if (!autoEndedByLeader && room.isSyncedRoom && isCreator) {
                        syncRepo.finishRoomIfLeader(room.roomId, uid)
                    }
                    syncRepo.saveTripRecord(uid, record)
                }
            }
        }
        pushPresenceSnapshotNow()
        return record
    }

    fun repeatCompletedTrip(trip: TripHistoryRecord, onReady: () -> Unit = {}) {
        val state = _uiState.value
        if (!canCreateRoom()) {
            _uiState.update {
                it.copy(authError = "Hanya Ketua Rombongan yang emailnya terdaftar oleh Admin yang dapat membuat rombongan baru.")
            }
            return
        }
        if (!state.globalConfig.allowNewRooms && !isFullAdminSession()) {
            _uiState.update {
                it.copy(authError = "Pembuatan room baru sedang dijeda sementara oleh Admin Backend.")
            }
            return
        }
        val restoredWaypoints = if (trip.waypoints.size >= 2) {
            trip.waypoints
        } else {
            state.routeConfig.waypoints
        }
        val restoredCheckpoints = trip.visitedCheckpoints.map { cp ->
            RestCheckpoint(
                id = cp.id.ifBlank { "cp-${UUID.randomUUID()}" },
                name = cp.name,
                xFraction = cp.xFraction,
                yFraction = cp.yFraction,
                latitude = cp.latitude,
                longitude = cp.longitude
            )
        }
        val destWp = restoredWaypoints.lastOrNull()
        val restoredDestName = trip.destinationName.ifBlank { state.routeConfig.destinationName }
        val restoredDestAddr = trip.destinationAddress.ifBlank { state.routeConfig.destinationAddress }
        val restoredStops = if (destWp != null) {
            listOf(
                DestinationStop(
                    id = "stop-1",
                    name = restoredDestName,
                    address = restoredDestAddr,
                    latitude = destWp.latitude,
                    longitude = destWp.longitude
                )
            )
        } else {
            state.routeConfig.destinationStops
        }
        val restoredConfig = state.routeConfig.copy(
            destinationName = restoredDestName,
            destinationAddress = restoredDestAddr,
            destinationStops = restoredStops,
            waypoints = restoredWaypoints,
            checkpoints = restoredCheckpoints,
            totalRouteMeters = (trip.distanceKm * 1000.0).roundToInt().coerceAtLeast(1000)
        )
        _uiState.update {
            it.copy(
                selectedRole = UserRole.TOUR_LEADER,
                routeConfig = restoredConfig,
                lastCompletedTrip = null,
                sosState = SosEmergencyState(),
                isOffRouteSimActive = false,
                isStragglerSimActive = false
            )
        }
        createNewTourRoom(customTitle = trip.tourTitle.ifBlank { "Safar Rombongan Umroh" })
        onReady()
    }

    private fun defaultTripHistory(): List<TripHistoryRecord> = listOf(
        TripHistoryRecord(
            id = "trip-seed-1",
            roomId = "UMR-7391",
            tourTitle = "Safar Ziarah Makkah & Arafah",
            dateLabel = "08 Nov 2026",
            timeRangeLabel = "06:30 - 11:15",
            durationLabel = "4j 45m",
            durationMinutes = 285,
            distanceKm = 46.8,
            avgSpeedKmh = 42,
            maxSpeedKmh = 76,
            userRole = UserRole.TOUR_LEADER,
            destinationName = "Jabal Rahmah · Arafah",
            destinationAddress = "Padang Arafah, Makkah · 21.3549, 39.9841",
            waypoints = GeoUtils.toRoutePoints(
                listOf(
                    LatLngGeo(21.4180, 39.8275),
                    LatLngGeo(21.4225, 39.8262),
                    LatLngGeo(21.4209, 39.8732),
                    LatLngGeo(21.4133, 39.8933),
                    LatLngGeo(21.3889, 39.9144),
                    LatLngGeo(21.3549, 39.9841)
                )
            ),
            visitedCheckpoints = listOf(
                VisitedCheckpointLog("cp-s1", "Masjid Namirah · Arafah", "08:20", 0.65f, 0.35f, 21.3532, 39.9665),
                VisitedCheckpointLog("cp-s2", "Titik Kumpul Bus Mina", "09:45", 0.38f, 0.58f, 21.4133, 39.8933)
            ),
            participants = listOf(
                TripParticipantSummary("p1", "Anda (Mutawwif)", VehicleType.MOBIL, "Bus Rombongan #1", "KLOTER-01", UserRole.TOUR_LEADER, avatarPreset = AvatarPreset.PILOT_CLASSIC),
                TripParticipantSummary("p2", "Hj. Siti Aminah", VehicleType.MOTOR, "Jamaah Kloter A", "JAMAAH-02", UserRole.MEMBER, isSweeper = true, avatarPreset = AvatarPreset.RALLY_PRO),
                TripParticipantSummary("p3", "H. Rahmatullah", VehicleType.MOTOR, "Jamaah Kloter A", "JAMAAH-03", UserRole.MEMBER, avatarPreset = AvatarPreset.HELMET_TOURING),
                TripParticipantSummary("p4", "Ibu Nadia Kusuma", VehicleType.MOBIL, "Pendamping Lansia", "JAMAAH-04", UserRole.MEMBER, avatarPreset = AvatarPreset.HELMET_SPORT)
            )
        ),
        TripHistoryRecord(
            id = "trip-seed-2",
            roomId = "UMR-4120",
            tourTitle = "Perjalanan Madinah – Masjid Nabawi",
            dateLabel = "01 Nov 2026",
            timeRangeLabel = "07:00 - 11:30",
            durationLabel = "4j 30m",
            durationMinutes = 270,
            distanceKm = 448.5,
            avgSpeedKmh = 95,
            maxSpeedKmh = 110,
            userRole = UserRole.MEMBER,
            destinationName = "Masjid Nabawi · Madinah",
            destinationAddress = "Al Haram, Madinah 42311 · 24.4672, 39.6111",
            waypoints = GeoUtils.toRoutePoints(
                listOf(
                    LatLngGeo(21.4225, 39.8262),
                    LatLngGeo(22.1420, 39.1850),
                    LatLngGeo(23.1850, 39.3920),
                    LatLngGeo(24.4136, 39.5431),
                    LatLngGeo(24.4672, 39.6111)
                )
            ),
            visitedCheckpoints = listOf(
                VisitedCheckpointLog("cp-s3", "Miqat Dzulhulaifah (Bir Ali)", "10:15", 0.72f, 0.28f, 24.4136, 39.5431),
                VisitedCheckpointLog("cp-s4", "Area Parkir Masjid Nabawi", "11:25", 0.92f, 0.14f, 24.4672, 39.6111)
            ),
            participants = listOf(
                TripParticipantSummary("p5", "Ust. Ahmad Fauzi", VehicleType.MOBIL, "Bus Rombongan #1", "KLOTER-01", UserRole.TOUR_LEADER, avatarPreset = AvatarPreset.PILOT_CLASSIC),
                TripParticipantSummary("p6", "Anda", VehicleType.MOTOR, "Jamaah Kloter B", "JAMAAH-05", UserRole.MEMBER, avatarPreset = AvatarPreset.HELMET_TOURING),
                TripParticipantSummary("p7", "Hj. Siti Aminah", VehicleType.MOTOR, "Jamaah Kloter B", "JAMAAH-02", UserRole.MEMBER, isSweeper = true, avatarPreset = AvatarPreset.RALLY_PRO)
            )
        )
    )

    private fun subscribeToGlobalConfig() {
        configUnsubscribe?.invoke()
        configUnsubscribe = syncRepo.subscribeToGlobalAppConfig { cfg ->
            val previousPublicUrl = _uiState.value.globalConfig.publicWebBaseUrl
            _uiState.update { state ->
                val updatedRoute = if (state.activeRoom == null) {
                    state.routeConfig.copy(
                        offRouteToleranceMeters = cfg.defaultOffRouteToleranceMeters,
                        maxStragglerDistanceMeters = cfg.defaultMaxStragglerDistanceMeters,
                        soundAlertEnabled = cfg.defaultSoundAlertEnabled
                    )
                } else {
                    state.routeConfig
                }
                state.copy(
                    globalConfig = cfg,
                    routeConfig = updatedRoute
                )
            }
            val savedCustom = profilePrefs.getString("custom_web_base_url", null)
                ?.trim()
                ?.takeIf { it.isNotEmpty() && !it.contains("ais-dev-", true) && !it.contains("ais-pre-", true) }
            val currentBase = _uiState.value.activeWebBaseUrl
            val isCurrentPreview = currentBase.contains("ais-dev-", true) || currentBase.contains("ais-pre-", true)
            val configuredClean = syncRepo.normalizeHttpBaseUrl(cfg.publicWebBaseUrl)
            val hasValidConfiguredPublic = configuredClean != null &&
                !configuredClean.contains("ais-dev-", true) &&
                !configuredClean.contains("ais-pre-", true)
            if (savedCustom == null &&
                (cfg.publicWebBaseUrl != previousPublicUrl || (isCurrentPreview && hasValidConfiguredPublic))
            ) {
                viewModelScope.launch {
                    val activeBase = syncRepo.resolveActiveWebBaseUrl(null, cfg.publicWebBaseUrl)
                    _uiState.update { it.copy(activeWebBaseUrl = activeBase) }
                }
            }
            maybeNotifyGlobalAnnouncement(cfg)
        }
    }

    private fun maybeNotifyGlobalAnnouncement(cfg: GlobalAppConfig) {
        if (!cfg.announcementActive || cfg.announcementMessage.isBlank()) {
            lastNotifiedAdminAnnouncementSig = ""
            return
        }
        if (!_uiState.value.isLoggedIn) return
        val sig = "${cfg.announcementTitle.trim()}|${cfg.announcementMessage.trim()}"
        if (sig == lastNotifiedAdminAnnouncementSig) return
        lastNotifiedAdminAnnouncementSig = sig
        dispatchIncomingAlert(
            alert = InAppAlertNotification(
                id = "admin-${sig.hashCode()}",
                type = AlertNotificationType.ADMIN_ANNOUNCEMENT,
                title = cfg.announcementTitle.trim().ifBlank { "Info Safar Tracking" },
                senderLabel = "Admin Safar Tracking",
                body = cfg.announcementMessage.trim(),
                timeLabel = currentClockLabel()
            ),
            showPopup = true,
            showFloating = true
        )
    }

    fun setChatSheetOpen(isOpen: Boolean) {
        _uiState.update { it.copy(isChatSheetOpen = isOpen) }
    }

    fun dismissFloatingNotification() {
        _uiState.update { it.copy(activeFloatingNotification = null) }
    }

    fun dismissPopupNotification() {
        _uiState.update { it.copy(activePopupNotification = null) }
    }

    fun openPopupFromFloatingNotification() {
        _uiState.update { state ->
            val floating = state.activeFloatingNotification
            if (floating == null) state else state.copy(
                activeFloatingNotification = null,
                activePopupNotification = floating
            )
        }
    }

    fun handleAlertPrimaryAction(notification: InAppAlertNotification) {
        when (notification.type) {
            AlertNotificationType.CHAT -> {
                _uiState.update {
                    it.copy(
                        activePopupNotification = null,
                        activeFloatingNotification = null,
                        pendingOpenLiveMapFromAlert = it.activeRoom != null,
                        pendingOpenChatFromAlert = it.activeRoom != null
                    )
                }
            }
            AlertNotificationType.BROADCAST -> {
                _uiState.update {
                    it.copy(
                        activePopupNotification = null,
                        activeFloatingNotification = null,
                        dismissedBroadcastId = notification.broadcastId.ifBlank { it.dismissedBroadcastId },
                        pendingOpenLiveMapFromAlert = it.activeRoom != null
                    )
                }
            }
            AlertNotificationType.ADMIN_ANNOUNCEMENT -> {
                _uiState.update {
                    it.copy(
                        activePopupNotification = null,
                        activeFloatingNotification = null
                    )
                }
            }
        }
    }

    fun consumePendingOpenChatFromAlert() {
        _uiState.update { it.copy(pendingOpenChatFromAlert = false) }
    }

    fun consumePendingOpenLiveMapFromAlert() {
        _uiState.update { it.copy(pendingOpenLiveMapFromAlert = false) }
    }

    fun notifyPendingAdminAnnouncementAfterLogin() {
        maybeNotifyGlobalAnnouncement(_uiState.value.globalConfig)
    }

    private fun dispatchIncomingAlert(
        alert: InAppAlertNotification,
        showPopup: Boolean = true,
        showFloating: Boolean = true
    ) {
        _uiState.update { state ->
            state.copy(
                activeFloatingNotification = if (showFloating) alert else state.activeFloatingNotification,
                activePopupNotification = if (showPopup) alert else state.activePopupNotification
            )
        }
        if (showFloating && _uiState.value.routeConfig.soundAlertEnabled) {
            runCatching {
                val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
                val toneType = when (alert.type) {
                    AlertNotificationType.CHAT -> ToneGenerator.TONE_PROP_ACK
                    AlertNotificationType.BROADCAST -> ToneGenerator.TONE_PROP_BEEP2
                    AlertNotificationType.ADMIN_ANNOUNCEMENT -> ToneGenerator.TONE_PROP_PROMPT
                }
                tone.startTone(toneType, 220)
            }
        }
        postHeadsUpNotification(alert)
    }

    private fun startPresenceHeartbeatLoop() {
        presenceJob?.cancel()
        presenceJob = viewModelScope.launch {
            while (isActive) {
                pushPresenceSnapshotNow()
                delay(90_000L)
            }
        }
    }

    private fun pushPresenceSnapshotNow(force: Boolean = false) {
        if (!syncRepo.isAvailable()) return
        val state = _uiState.value
        if (!state.isNetworkOnline) return
        val uid = syncRepo.currentUid() ?: return
        if (!state.isLoggedIn && state.activeRoom == null) return
        val selfMember = state.activeRoom?.members?.firstOrNull { it.isCurrentUser }
        val speed = selfMember?.mapPosition?.speedKmh ?: 0
        val activeRoomId = state.activeRoom?.roomId.orEmpty()
        val isTraveling = state.activeRoom != null
        val speedBand = if (speed >= 3) (speed / 10) else 0
        val sig = "$uid|$activeRoomId|$isTraveling|$speedBand"
        val now = System.currentTimeMillis()
        if (!force && sig == lastPresenceSig && (now - lastPresenceSentMs < 85_000L)) {
            return
        }
        lastPresenceSig = sig
        lastPresenceSentMs = now
        BackgroundKeepAliveBridge.lastPresencePushMs = now
        val name = state.vehicleProfile.fullName.ifBlank { state.authUserName }.ifBlank { "Jamaah Safar Tracking" }
        val email = state.vehicleProfile.email.ifBlank { state.authUserEmail }
        syncRepo.publishUserPresence(
            uid = uid,
            fullName = name,
            email = email,
            isTraveling = isTraveling,
            activeRoomId = activeRoomId,
            speedKmh = speed
        )
    }

    fun isAdminEmailSession(): Boolean {
        val state = _uiState.value
        if (isFullAdminSession()) return true
        val activeEmail = state.authUserEmail
            .ifBlank { state.vehicleProfile.email }
            .ifBlank { syncRepo.currentUserEmail() }
        return syncRepo.isAdminEmail(activeEmail)
    }

    fun isVerifiedAdminSession(): Boolean = isFullAdminSession()

    fun startAdminMonitoring() {
        if (!syncRepo.isAvailable()) {
            _uiState.update {
                it.copy(
                    isAdminMonitoringLoading = false,
                    adminMonitorError = "Koneksi Firestore belum siap di perangkat. Periksa jaringan internet."
                )
            }
            return
        }
        val fullAdmin = isFullAdminSession()
        val travelAdmin = isTravelAdminSession()
        if (!fullAdmin && !travelAdmin) {
            _uiState.update {
                it.copy(
                    isAdminMonitoringLoading = false,
                    isVerifiedAdmin = false,
                    adminMonitorError = "Masuk dengan akun Google terverifikasi Super Admin / Co Super Admin / Admin Travel untuk membuka backend."
                )
            }
            return
        }
        val perms = if (fullAdmin) AdminTravelPermissions.FULL else _uiState.value.myStaffAccess.permissions

        stopAdminMonitoring()
        _uiState.update {
            it.copy(
                isVerifiedAdmin = fullAdmin,
                isPrimarySuperAdmin = syncRepo.isVerifiedAdminSession(),
                isAdminMonitoringLoading = fullAdmin || perms.convoyMonitor,
                adminMonitorError = null
            )
        }

        if (fullAdmin || perms.convoyMonitor) {
            adminMonitorUnsubscribe = syncRepo.subscribeToAdminMonitoring(
                onPresence = { list ->
                    _uiState.update {
                        it.copy(
                            adminPresenceList = list,
                            isAdminMonitoringLoading = false
                        )
                    }
                },
                onRooms = { rooms ->
                    _uiState.update {
                        it.copy(
                            adminRooms = rooms,
                            isAdminMonitoringLoading = false
                        )
                    }
                },
                onUsers = { users ->
                    _uiState.update {
                        it.copy(
                            adminUsers = users,
                            isAdminMonitoringLoading = false
                        )
                    }
                },
                onSubscriptions = { subsMap ->
                    _uiState.update {
                        it.copy(adminSubscriptionsByUid = subsMap)
                    }
                },
                onError = { msg ->
                    _uiState.update {
                        it.copy(
                            isAdminMonitoringLoading = false,
                            adminMonitorError = msg
                        )
                    }
                }
            )
        }

        if (fullAdmin) {
            adminStaffUnsubscribe = syncRepo.subscribeToStaffAccessList(
                onUpdate = { list ->
                    _uiState.update { it.copy(adminStaffList = list) }
                },
                onError = { msg ->
                    _uiState.update { it.copy(tourLeaderFeedback = msg) }
                }
            )
            adminTourLeadersUnsubscribe = syncRepo.subscribeToRegisteredTourLeaders(
                onUpdate = { list ->
                    _uiState.update { it.copy(adminTourLeaders = list) }
                },
                onError = { msg ->
                    _uiState.update { it.copy(tourLeaderFeedback = msg) }
                }
            )
        }

        if (fullAdmin || perms.storeOrders) {
            adminStoreOrdersUnsubscribe = syncRepo.subscribeToAdminStoreOrders(
                allowVerifiedStaff = true,
                onUpdate = { orders ->
                    _uiState.update { it.copy(adminStoreOrders = orders) }
                },
                onError = { msg ->
                    _uiState.update { it.copy(storeError = msg) }
                }
            )
        }

        if (fullAdmin || perms.umrahBookings) {
            adminUmrahBookingsUnsubscribe = syncRepo.subscribeToAllUmrahBookings(
                allowVerifiedStaff = true,
                onUpdate = { list ->
                    _uiState.update { it.copy(adminUmrahBookings = list) }
                },
                onError = { msg ->
                    _uiState.update { it.copy(umrahError = msg) }
                }
            )
        }
    }

    fun adminAssignUserSubscription(targetUid: String, planTier: PlanTier, durationDays: Int) {
        if (!isFullAdminSession() && !(isTravelAdminSession() && _uiState.value.myStaffAccess.permissions.convoyMonitor)) return
        val adminUid = syncRepo.currentUid().orEmpty()
        val adminEmail = syncRepo.currentUserEmail().ifBlank { FirestoreConvoyRepository.ADMIN_EMAIL }
        val targetEmail = _uiState.value.adminUsers.firstOrNull { it.uid == targetUid }?.email
            ?: _uiState.value.adminPresenceList.firstOrNull { it.uid == targetUid }?.email
            ?: ""
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingAdminSubscriptionUid = targetUid, adminMonitorError = null) }
            val result = syncRepo.adminSaveUserSubscription(
                targetUid = targetUid,
                planTier = planTier,
                durationDays = durationDays,
                adminEmail = adminEmail,
                targetEmail = targetEmail,
                adminUid = adminUid
            )
            _uiState.update { state ->
                state.copy(
                    isSavingAdminSubscriptionUid = null,
                    adminMonitorError = result.exceptionOrNull()?.let { err ->
                        "Gagal mengatur paket langganan: ${err.localizedMessage ?: err.message ?: "Coba lagi"}"
                    }
                )
            }
        }
    }

    fun stopAdminMonitoring() {
        adminMonitorUnsubscribe?.invoke()
        adminMonitorUnsubscribe = null
        adminTourLeadersUnsubscribe?.invoke()
        adminTourLeadersUnsubscribe = null
        adminStaffUnsubscribe?.invoke()
        adminStaffUnsubscribe = null
        adminStoreOrdersUnsubscribe?.invoke()
        adminStoreOrdersUnsubscribe = null
        adminUmrahBookingsUnsubscribe?.invoke()
        adminUmrahBookingsUnsubscribe = null
        _uiState.update { it.copy(isAdminMonitoringLoading = false) }
    }

    fun clearGlobalConfigFeedback() {
        _uiState.update { it.copy(globalConfigFeedback = null, tourLeaderFeedback = null) }
    }

    fun saveStaffAccessEntry(
        rawEmail: String,
        rawLabel: String,
        role: StaffAccessRole,
        permissions: AdminTravelPermissions,
        active: Boolean = true
    ) {
        val uid = syncRepo.currentUid()
        if (uid == null || !isFullAdminSession()) {
            _uiState.update {
                it.copy(tourLeaderFeedback = "Akses ditolak: perlu akun Super Admin atau Co Super Admin terverifikasi.")
            }
            return
        }
        val cleanEmail = normalizeEmail(rawEmail)
        if (!syncRepo.isValidTourLeaderEmail(cleanEmail)) {
            _uiState.update {
                it.copy(tourLeaderFeedback = "Masukkan format email yang valid.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingTourLeader = true, tourLeaderFeedback = null) }
            val result = syncRepo.saveStaffAccessEntry(
                adminUid = uid,
                rawEmail = cleanEmail,
                rawLabel = rawLabel,
                role = role,
                permissions = permissions,
                active = active
            )
            _uiState.update { state ->
                state.copy(
                    isSavingTourLeader = false,
                    tourLeaderFeedback = if (result.isSuccess) {
                        "Akses $cleanEmail (${role.label}) berhasil disimpan."
                    } else {
                        "Gagal menyimpan akses staff: ${result.exceptionOrNull()?.message ?: "Coba lagi"}"
                    }
                )
            }
        }
    }

    fun removeStaffAccessEntry(accessId: String, email: String) {
        if (!isFullAdminSession()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingTourLeader = true, tourLeaderFeedback = null) }
            val result = syncRepo.removeStaffAccessEntry(accessId)
            _uiState.update { state ->
                state.copy(
                    isSavingTourLeader = false,
                    tourLeaderFeedback = if (result.isSuccess) {
                        "Akses staff untuk $email telah dicabut."
                    } else {
                        "Gagal menghapus akses: ${result.exceptionOrNull()?.message ?: "Coba lagi"}"
                    }
                )
            }
        }
    }

    fun addRegisteredTourLeader(rawEmail: String, rawLabel: String) {
        saveStaffAccessEntry(
            rawEmail = rawEmail,
            rawLabel = rawLabel,
            role = StaffAccessRole.MUTAWWIF,
            permissions = AdminTravelPermissions(canCreateRooms = true),
            active = true
        )
    }

    fun removeRegisteredTourLeader(leaderId: String, email: String) {
        removeStaffAccessEntry(leaderId, email)
    }

    fun saveGlobalConfig(config: GlobalAppConfig) {
        val uid = syncRepo.currentUid()
        val canSave = isFullAdminSession() || (isTravelAdminSession() && _uiState.value.myStaffAccess.permissions.featureVisibility)
        if (uid == null || !canSave) {
            _uiState.update {
                it.copy(globalConfigFeedback = "Akses ditolak: perlu akun Super Admin / Co Super Admin atau izin Fitur & Info.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingGlobalConfig = true, globalConfigFeedback = null) }
            val result = syncRepo.saveGlobalAppConfig(uid, config)
            _uiState.update { state ->
                state.copy(
                    isSavingGlobalConfig = false,
                    globalConfigFeedback = if (result.isSuccess) {
                        "Pengaturan global berhasil disimpan ke backend & langsung diterapkan."
                    } else {
                        "Gagal menyimpan pengaturan: ${result.exceptionOrNull()?.message ?: "Coba lagi"}"
                    }
                )
            }
        }
    }

    fun adminToggleRoomStatus(roomId: String, currentStatus: String) {
        viewModelScope.launch {
            val nextStatus = if (currentStatus == "ACTIVE") "FINISHED" else "ACTIVE"
            val result = syncRepo.adminSetRoomStatus(roomId, nextStatus)
            if (result.isFailure) {
                _uiState.update {
                    it.copy(adminMonitorError = "Gagal ubah status room $roomId: ${result.exceptionOrNull()?.message}")
                }
            }
        }
    }

    fun adminResolveSos(roomId: String) {
        viewModelScope.launch {
            val result = syncRepo.adminResolveRoomSos(roomId)
            if (result.isFailure) {
                _uiState.update {
                    it.copy(adminMonitorError = "Gagal reset SOS room $roomId: ${result.exceptionOrNull()?.message}")
                }
            }
        }
    }

    fun adminRemoveRoomMember(roomId: String, memberUid: String) {
        viewModelScope.launch {
            val result = syncRepo.adminRemoveMember(roomId, memberUid)
            if (result.isFailure) {
                _uiState.update {
                    it.copy(adminMonitorError = "Gagal mengeluarkan anggota: ${result.exceptionOrNull()?.message}")
                }
            }
        }
    }

    fun adminDeleteRoom(roomId: String) {
        viewModelScope.launch {
            val result = syncRepo.adminDeleteRoom(roomId)
            if (result.isFailure) {
                _uiState.update {
                    it.copy(adminMonitorError = "Gagal menghapus room $roomId: ${result.exceptionOrNull()?.message}")
                }
            }
        }
    }

    // --- Panduan Manasik & GPS Landmark Check-in ---

    private fun manasikStorageKey(email: String): String {
        val clean = normalizeEmail(email).ifBlank { "default" }
        return "manasik_progress_$clean"
    }

    private fun serializeGuideProgressJson(progress: ManasikGuideProgress): JSONObject {
        val completedArr = JSONArray().apply {
            progress.completedStepIds.forEach { put(it) }
        }
        val checkInsObj = JSONObject()
        progress.checkInRecords.forEach { (stepId, rec) ->
            checkInsObj.put(
                stepId,
                JSONObject().apply {
                    put("stepId", rec.stepId)
                    put("landmarkName", rec.landmarkName)
                    put("checkedInAtLabel", rec.checkedInAtLabel)
                    put("distanceMeters", rec.distanceMeters)
                    put("latitude", rec.latitude)
                    put("longitude", rec.longitude)
                }
            )
        }
        return JSONObject().apply {
            put("completedStepIds", completedArr)
            put("checkInRecords", checkInsObj)
            put("updatedAtMs", progress.updatedAtMs)
        }
    }

    private fun parseGuideProgressJson(obj: JSONObject?): ManasikGuideProgress {
        if (obj == null) return ManasikGuideProgress()
        val idsArr = obj.optJSONArray("completedStepIds")
        val ids = mutableListOf<String>()
        if (idsArr != null) {
            for (i in 0 until idsArr.length()) {
                val s = idsArr.optString(i).trim()
                if (s.isNotEmpty()) ids += s
            }
        }
        val checkIns = linkedMapOf<String, ManasikCheckInRecord>()
        val cObj = obj.optJSONObject("checkInRecords")
        if (cObj != null) {
            val keys = cObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val r = cObj.optJSONObject(key) ?: continue
                checkIns[key] = ManasikCheckInRecord(
                    stepId = r.optString("stepId", key),
                    landmarkName = r.optString("landmarkName"),
                    checkedInAtLabel = r.optString("checkedInAtLabel"),
                    distanceMeters = r.optInt("distanceMeters", 0),
                    latitude = r.optDouble("latitude", 21.4225),
                    longitude = r.optDouble("longitude", 39.8262)
                )
            }
        }
        return ManasikGuideProgress(
            completedStepIds = ids.distinct(),
            checkInRecords = checkIns,
            updatedAtMs = obj.optLong("updatedAtMs", 0L)
        )
    }

    private fun saveLocalManasikProgress(email: String, state: ManasikProgressState) {
        val root = JSONObject().apply {
            put("umrah", serializeGuideProgressJson(state.umrah))
            put("haji", serializeGuideProgressJson(state.haji))
        }
        profilePrefs.edit().putString(manasikStorageKey(email), root.toString()).apply()
    }

    private fun loadLocalManasikProgress(email: String): ManasikProgressState {
        val raw = profilePrefs.getString(manasikStorageKey(email), null)
            ?: profilePrefs.getString("manasik_progress_default", null)
            ?: return ManasikProgressState()
        return runCatching {
            val root = JSONObject(raw)
            ManasikProgressState(
                umrah = parseGuideProgressJson(root.optJSONObject("umrah")),
                haji = parseGuideProgressJson(root.optJSONObject("haji"))
            )
        }.getOrDefault(ManasikProgressState())
    }

    private fun mergeGuideProgress(
        local: ManasikGuideProgress,
        cloud: ManasikGuideProgress
    ): ManasikGuideProgress {
        val useCloudFirst = cloud.updatedAtMs >= local.updatedAtMs
        val primaryIds = if (useCloudFirst) cloud.completedStepIds else local.completedStepIds
        val secondaryIds = if (useCloudFirst) local.completedStepIds else cloud.completedStepIds
        val mergedCheckIns = linkedMapOf<String, ManasikCheckInRecord>().apply {
            putAll(local.checkInRecords)
            putAll(cloud.checkInRecords)
        }
        return ManasikGuideProgress(
            completedStepIds = if (primaryIds.isNotEmpty() || !useCloudFirst) {
                (primaryIds + secondaryIds).distinct()
            } else {
                emptyList()
            },
            checkInRecords = mergedCheckIns,
            updatedAtMs = maxOf(local.updatedAtMs, cloud.updatedAtMs)
        )
    }

    private fun mergeManasikProgress(
        local: ManasikProgressState,
        cloud: ManasikProgressState
    ): ManasikProgressState {
        return ManasikProgressState(
            umrah = mergeGuideProgress(local.umrah, cloud.umrah),
            haji = mergeGuideProgress(local.haji, cloud.haji)
        )
    }

    private fun commitManasikGuideProgress(
        guideType: ManasikGuideType,
        updatedGuide: ManasikGuideProgress
    ) {
        val state = _uiState.value
        val nextAll = if (guideType == ManasikGuideType.UMRAH) {
            state.manasikProgress.copy(umrah = updatedGuide)
        } else {
            state.manasikProgress.copy(haji = updatedGuide)
        }
        _uiState.update { it.copy(manasikProgress = nextAll) }
        val email = state.authUserEmail.ifBlank { state.vehicleProfile.email }
        saveLocalManasikProgress(email, nextAll)
        val uid = syncRepo.currentUid()
        if (uid != null && syncRepo.isAvailable()) {
            viewModelScope.launch {
                syncRepo.saveManasikProgress(uid, guideType, updatedGuide)
            }
        }
    }

    fun toggleManasikStep(guideType: ManasikGuideType, stepId: String) {
        val currentAll = _uiState.value.manasikProgress
        val guide = if (guideType == ManasikGuideType.UMRAH) currentAll.umrah else currentAll.haji
        val already = stepId in guide.completedStepIds
        val nextIds = if (already) {
            guide.completedStepIds.filterNot { it == stepId }
        } else {
            (guide.completedStepIds + stepId).distinct()
        }
        val nextCheckIns = if (already) {
            guide.checkInRecords - stepId
        } else {
            guide.checkInRecords
        }
        commitManasikGuideProgress(
            guideType,
            guide.copy(
                completedStepIds = nextIds,
                checkInRecords = nextCheckIns,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    fun checkInManasikStep(
        guideType: ManasikGuideType,
        step: ManasikStepItem,
        userLat: Double,
        userLng: Double
    ): Boolean {
        val proximity = ManasikGuideData.evaluateLandmarkProximity(step, userLat, userLng)
        if (!proximity.isWithinRadius) return false
        val currentAll = _uiState.value.manasikProgress
        val guide = if (guideType == ManasikGuideType.UMRAH) currentAll.umrah else currentAll.haji
        val record = ManasikCheckInRecord(
            stepId = step.id,
            landmarkName = proximity.landmark.name,
            checkedInAtLabel = currentClockLabel(),
            distanceMeters = proximity.distanceMeters,
            latitude = userLat,
            longitude = userLng
        )
        commitManasikGuideProgress(
            guideType,
            guide.copy(
                completedStepIds = (guide.completedStepIds + step.id).distinct(),
                checkInRecords = guide.checkInRecords + (step.id to record),
                updatedAtMs = System.currentTimeMillis()
            )
        )
        return true
    }

    fun resetManasikGuide(guideType: ManasikGuideType) {
        commitManasikGuideProgress(
            guideType,
            ManasikGuideProgress(
                completedStepIds = emptyList(),
                checkInRecords = emptyMap(),
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    // --- Checklist Kegiatan Umroh Rombongan (Draft & Live Room) ---

    fun addDraftRoomActivity(title: String, timeLabel: String = "", locationNote: String = "") {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        _uiState.update { state ->
            if (state.draftRoomActivities.size >= 30) return@update state
            val now = System.currentTimeMillis()
            val newItem = RoomActivityItem(
                id = "act-${now}-${state.draftRoomActivities.size + 1}",
                title = cleanTitle.take(100),
                timeLabel = timeLabel.trim().take(32),
                locationNote = locationNote.trim().take(120),
                orderIndex = state.draftRoomActivities.size,
                createdByUid = syncRepo.currentUid() ?: "leader",
                createdAtMs = now,
                updatedAtMs = now
            )
            state.copy(draftRoomActivities = state.draftRoomActivities + newItem)
        }
    }

    fun removeDraftRoomActivity(activityId: String) {
        _uiState.update { state ->
            val updated = state.draftRoomActivities
                .filterNot { it.id == activityId }
                .mapIndexed { idx, item -> item.copy(orderIndex = idx) }
            state.copy(draftRoomActivities = updated)
        }
    }

    fun moveDraftRoomActivity(activityId: String, direction: Int) {
        _uiState.update { state ->
            val list = state.draftRoomActivities.toMutableList()
            val idx = list.indexOfFirst { it.id == activityId }
            val target = idx + direction
            if (idx < 0 || target !in list.indices) return@update state
            val moved = list.removeAt(idx)
            list.add(target, moved)
            state.copy(draftRoomActivities = list.mapIndexed { i, item -> item.copy(orderIndex = i) })
        }
    }

    fun applyStarterDraftActivities() {
        val uid = syncRepo.currentUid() ?: "leader"
        _uiState.update { state ->
            val existingTitles = state.draftRoomActivities.map { it.title.lowercase(Locale.ROOT) }.toSet()
            val toAdd = ManasikGuideData.createStarterRoomUmrahActivities(uid)
                .filterNot { it.title.lowercase(Locale.ROOT) in existingTitles }
            val combined = (state.draftRoomActivities + toAdd)
                .take(30)
                .mapIndexed { idx, item -> item.copy(orderIndex = idx) }
            state.copy(draftRoomActivities = combined)
        }
    }

    fun addRoomActivity(title: String, timeLabel: String = "", locationNote: String = "") {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        val state = _uiState.value
        val room = state.activeRoom ?: run {
            addDraftRoomActivity(cleanTitle, timeLabel, locationNote)
            return
        }
        if (state.roomActivities.size >= 40) return
        val now = System.currentTimeMillis()
        val uid = syncRepo.currentUid() ?: room.leaderUid.ifBlank { "leader" }
        val newItem = RoomActivityItem(
            id = "act-${now}-${state.roomActivities.size + 1}",
            title = cleanTitle.take(100),
            timeLabel = timeLabel.trim().take(32),
            locationNote = locationNote.trim().take(120),
            orderIndex = state.roomActivities.size,
            createdByUid = uid,
            createdAtMs = now,
            updatedAtMs = now
        )
        if (room.isSyncedRoom && syncRepo.isAvailable()) {
            val currentUid = syncRepo.currentUid() ?: return
            viewModelScope.launch {
                syncRepo.addSyncedRoomActivity(
                    roomId = room.roomId,
                    createdByUid = currentUid,
                    activity = newItem.copy(createdByUid = currentUid)
                )
            }
        } else {
            _uiState.update { it.copy(roomActivities = it.roomActivities + newItem) }
        }
    }

    fun removeRoomActivity(activityId: String) {
        val state = _uiState.value
        val room = state.activeRoom ?: run {
            removeDraftRoomActivity(activityId)
            return
        }
        if (room.isSyncedRoom && syncRepo.isAvailable()) {
            viewModelScope.launch {
                syncRepo.removeSyncedRoomActivity(room.roomId, activityId)
            }
        } else {
            _uiState.update { cur ->
                val remaining = cur.roomActivities
                    .filterNot { it.id == activityId }
                    .mapIndexed { idx, item -> item.copy(orderIndex = idx) }
                cur.copy(roomActivities = remaining)
            }
        }
    }

    fun moveRoomActivity(activityId: String, direction: Int) {
        val state = _uiState.value
        val room = state.activeRoom ?: run {
            moveDraftRoomActivity(activityId, direction)
            return
        }
        val list = state.roomActivities.toMutableList()
        val idx = list.indexOfFirst { it.id == activityId }
        val target = idx + direction
        if (idx < 0 || target !in list.indices) return
        val itemA = list[idx]
        val itemB = list[target]
        list[idx] = itemB.copy(orderIndex = idx)
        list[target] = itemA.copy(orderIndex = target)
        _uiState.update { it.copy(roomActivities = list) }
        if (room.isSyncedRoom && syncRepo.isAvailable()) {
            viewModelScope.launch {
                syncRepo.updateSyncedRoomActivityOrder(room.roomId, itemA.id, target)
                syncRepo.updateSyncedRoomActivityOrder(room.roomId, itemB.id, idx)
            }
        }
    }

    fun applyStarterRoomActivities() {
        val state = _uiState.value
        val room = state.activeRoom ?: run {
            applyStarterDraftActivities()
            return
        }
        val uid = syncRepo.currentUid() ?: room.leaderUid.ifBlank { "leader" }
        val existingTitles = state.roomActivities.map { it.title.lowercase(Locale.ROOT) }.toSet()
        val startIndex = state.roomActivities.size
        val toAdd = ManasikGuideData.createStarterRoomUmrahActivities(uid)
            .filterNot { it.title.lowercase(Locale.ROOT) in existingTitles }
            .mapIndexed { idx, item -> item.copy(orderIndex = startIndex + idx) }
        if (toAdd.isEmpty()) return

        if (room.isSyncedRoom && syncRepo.isAvailable()) {
            val currentUid = syncRepo.currentUid() ?: return
            viewModelScope.launch {
                toAdd.forEach { act ->
                    syncRepo.addSyncedRoomActivity(
                        roomId = room.roomId,
                        createdByUid = currentUid,
                        activity = act.copy(createdByUid = currentUid)
                    )
                }
            }
        } else {
            _uiState.update { cur ->
                cur.copy(roomActivities = (cur.roomActivities + toAdd).take(40))
            }
        }
    }

    fun toggleRoomActivity(activityId: String) {
        val state = _uiState.value
        val room = state.activeRoom ?: return
        val self = room.members.find { it.isCurrentUser }
        val uid = if (room.isSyncedRoom) {
            syncRepo.currentUid() ?: self?.id ?: "self"
        } else {
            self?.id ?: "self"
        }
        val memberName = self?.fullName?.ifBlank { state.vehicleProfile.fullName }
            ?: state.vehicleProfile.fullName.ifBlank { state.authUserName }.ifBlank { "Jamaah" }

        val existing = state.roomActivityProgress[uid] ?: RoomActivityMemberProgress(
            uid = uid,
            memberName = memberName
        )
        val alreadyDone = activityId in existing.completedActivityIds
        val nextIds = if (alreadyDone) {
            existing.completedActivityIds.filterNot { it == activityId }
        } else {
            (existing.completedActivityIds + activityId).distinct()
        }
        val nextTimes = if (alreadyDone) {
            existing.completedAtByActivity - activityId
        } else {
            existing.completedAtByActivity + (activityId to currentClockLabel())
        }
        val updatedEntry = existing.copy(
            uid = uid,
            memberName = memberName,
            completedActivityIds = nextIds,
            completedAtByActivity = nextTimes,
            updatedAtMs = System.currentTimeMillis()
        )
        _uiState.update { cur ->
            cur.copy(roomActivityProgress = cur.roomActivityProgress + (uid to updatedEntry))
        }
        if (room.isSyncedRoom && syncRepo.isAvailable()) {
            val firebaseUid = syncRepo.currentUid() ?: return
            viewModelScope.launch {
                syncRepo.saveMemberRoomActivityProgress(
                    roomId = room.roomId,
                    uid = firebaseUid,
                    memberName = memberName,
                    completedIds = nextIds,
                    completedAtByActivity = nextTimes
                )
            }
        }
    }

    fun flushOfflineQueueNow() {
        viewModelScope.launch {
            flushOfflineQueue()
        }
    }

    fun setManasikChatRole(roleId: AssistantRoleId) {
        _uiState.update { it.copy(manasikChatRole = roleId, manasikChatError = null) }
    }

    fun clearManasikChatHistory() {
        profilePrefs.edit().remove(KEY_GEMINI_CHAT_HISTORY).apply()
        _uiState.update { it.copy(manasikChatMessages = emptyList(), manasikChatError = null) }
    }

    fun updateCustomWebBaseUrl(rawUrl: String) {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            profilePrefs.edit().remove("custom_web_base_url").apply()
            viewModelScope.launch {
                val configuredPublicUrl = _uiState.value.globalConfig.publicWebBaseUrl
                val resolved = syncRepo.resolveActiveWebBaseUrl(null, configuredPublicUrl)
                _uiState.update {
                    it.copy(activeWebBaseUrl = resolved, manasikChatError = null)
                }
            }
            return
        }
        val clean = syncRepo.normalizeHttpBaseUrl(trimmed)
        if (clean == null) {
            _uiState.update {
                it.copy(
                    manasikChatError = "Format URL server tidak valid. Awali dengan https:// (contoh: https://...run.app)."
                )
            }
            return
        }
        profilePrefs.edit().putString("custom_web_base_url", clean).apply()
        _uiState.update {
            it.copy(activeWebBaseUrl = clean, manasikChatError = null)
        }
        if (syncRepo.isVerifiedAdminSession() &&
            !clean.contains("ais-dev-", true) &&
            !clean.contains("ais-pre-", true)
        ) {
            val uid = syncRepo.currentUid()
            if (uid != null) {
                val updatedCfg = _uiState.value.globalConfig.copy(publicWebBaseUrl = clean)
                viewModelScope.launch {
                    syncRepo.saveGlobalAppConfig(uid, updatedCfg)
                }
            }
        }
    }

    fun sendManasikChatMessage(rawText: String) {
        val trimmed = rawText.trim()
        val state = _uiState.value
        if (trimmed.isEmpty() || state.isSendingManasikChat) return

        val aiQuota = state.planEntitlements.aiDailyQuota
        val usedToday = readAiUsageCounter(syncRepo.currentUid())
        if (usedToday >= aiQuota && !state.isVerifiedAdmin) {
            val msg = "Kuota Tanya Mutawwif AI hari ini ($usedToday/$aiQuota) untuk ${state.planEntitlements.name} telah habis. Upgrade paket untuk kuota hingga 75–500 pertanyaan/hari."
            _uiState.update { it.copy(manasikChatError = msg) }
            openUpgradePlansModal(msg)
            return
        }

        val roleId = state.manasikChatRole
        val userMsg = AssistantChatMessage(
            id = "usr-${System.currentTimeMillis()}",
            role = "user",
            text = trimmed,
            timestampLabel = currentClockLabel(),
            roleId = roleId
        )
        val historySnapshot = state.manasikChatMessages.takeLast(20)
        val updatedBeforeSend = (state.manasikChatMessages + userMsg).takeLast(40)
        saveManasikChatHistory(updatedBeforeSend)
        _uiState.update {
            it.copy(
                manasikChatMessages = updatedBeforeSend,
                isSendingManasikChat = true,
                manasikChatError = null
            )
        }

        val guideType = if (state.manasikProgress.haji.completedStepIds.size > state.manasikProgress.umrah.completedStepIds.size) {
            "haji"
        } else {
            "umrah"
        }
        val completedCount = if (guideType == "haji") {
            state.manasikProgress.haji.completedStepIds.size
        } else {
            state.manasikProgress.umrah.completedStepIds.size
        }
        val totalCount = if (guideType == "haji") {
            ManasikGuideData.hajjSteps.size
        } else {
            ManasikGuideData.umrahSteps.size
        }
        val currentLoc = state.activeRoom?.members?.firstOrNull { it.isCurrentUser }?.lastLocationText
            ?: state.userGpsLat?.let { lat ->
                state.userGpsLng?.let { lng ->
                    String.format(Locale.US, "GPS %.4f, %.4f", lat, lng)
                }
            }.orEmpty()

        viewModelScope.launch {
            val savedCustomUrl = profilePrefs.getString("custom_web_base_url", null)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val configuredPublicUrl = _uiState.value.globalConfig.publicWebBaseUrl
            val configuredClean = syncRepo.normalizeHttpBaseUrl(configuredPublicUrl)
            val resolvedBase = when {
                savedCustomUrl != null -> syncRepo.normalizeHttpBaseUrl(savedCustomUrl) ?: state.activeWebBaseUrl
                configuredClean != null -> configuredClean
                else -> syncRepo.resolveActiveWebBaseUrl(null, configuredPublicUrl)
            }
            if (resolvedBase != _uiState.value.activeWebBaseUrl) {
                _uiState.update { it.copy(activeWebBaseUrl = resolvedBase) }
            }
            val result = syncRepo.sendManasikChatMessage(
                webBaseUrl = resolvedBase,
                message = trimmed,
                history = historySnapshot,
                roleId = roleId,
                guideType = guideType,
                completedCount = completedCount,
                totalCount = totalCount,
                currentLocationText = currentLoc,
                configuredPublicUrl = configuredPublicUrl
            )
            result.onSuccess { (reply, modelName) ->
                incrementAiUsageCounter(syncRepo.currentUid())
                val aiMsg = AssistantChatMessage(
                    id = "ai-${System.currentTimeMillis()}",
                    role = "model",
                    text = reply,
                    timestampLabel = currentClockLabel(),
                    roleId = roleId,
                    modelName = modelName
                )
                val nextList = (_uiState.value.manasikChatMessages + aiMsg).takeLast(40)
                saveManasikChatHistory(nextList)
                _uiState.update {
                    it.copy(
                        manasikChatMessages = nextList,
                        isSendingManasikChat = false,
                        manasikChatError = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSendingManasikChat = false,
                        manasikChatError = err.message ?: "Terjadi gangguan jaringan saat menghubungi Mutawwif AI."
                    )
                }
            }
        }
    }

    private fun loadManasikChatHistory(): List<AssistantChatMessage> {
        val raw = profilePrefs.getString(KEY_GEMINI_CHAT_HISTORY, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                val text = obj.optString("text", "")
                if (text.isBlank()) return@mapNotNull null
                AssistantChatMessage(
                    id = obj.optString("id", "msg-$idx"),
                    role = obj.optString("role", "user"),
                    text = text,
                    timestampLabel = obj.optString("timestampLabel", ""),
                    roleId = AssistantRoleId.fromId(obj.optString("roleId")),
                    modelName = obj.optString("modelName").takeIf { it.isNotBlank() }
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveManasikChatHistory(items: List<AssistantChatMessage>) {
        val arr = JSONArray()
        items.takeLast(40).forEach { msg ->
            arr.put(
                JSONObject().apply {
                    put("id", msg.id)
                    put("role", msg.role)
                    put("text", msg.text)
                    put("timestampLabel", msg.timestampLabel)
                    put("roleId", msg.roleId.id)
                    if (!msg.modelName.isNullOrBlank()) {
                        put("modelName", msg.modelName)
                    }
                }
            )
        }
        profilePrefs.edit().putString(KEY_GEMINI_CHAT_HISTORY, arr.toString()).apply()
    }

    private fun checkCurrentNetworkOnline(): Boolean {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun registerNetworkObserver() {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                _uiState.update { it.copy(isNetworkOnline = true) }
                viewModelScope.launch { flushOfflineQueue() }
            }

            override fun onLost(network: Network) {
                val stillOnline = checkCurrentNetworkOnline()
                _uiState.update { it.copy(isNetworkOnline = stillOnline) }
            }
        }
        networkCallback = callback
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, callback)
        }
    }

    private fun unregisterNetworkObserver() {
        val cb = networkCallback ?: return
        networkCallback = null
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    private fun readOfflineQueue(): JSONArray {
        val raw = profilePrefs.getString(KEY_OFFLINE_QUEUE, null).orEmpty()
        if (raw.isBlank()) return JSONArray()
        return runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
    }

    private fun writeOfflineQueue(arr: JSONArray): Int {
        val trimmed = JSONArray()
        val startIdx = (arr.length() - 40).coerceAtLeast(0)
        for (i in startIdx until arr.length()) {
            trimmed.put(arr.get(i))
        }
        profilePrefs.edit().putString(KEY_OFFLINE_QUEUE, trimmed.toString()).apply()
        val count = trimmed.length()
        _uiState.update { it.copy(offlineQueueCount = count) }
        return count
    }

    private fun enqueueTelemetry(
        roomId: String,
        uid: String,
        latitude: Double,
        longitude: Double,
        speedKmh: Int,
        heading: Int,
        accuracyMeters: Int,
        routeProgress: Float
    ) {
        synchronized(offlineQueueLock) {
            val current = readOfflineQueue()
            val next = JSONArray()
            for (i in 0 until current.length()) {
                val item = current.optJSONObject(i) ?: continue
                val sameTelemetry = item.optString("kind") == "telemetry" &&
                    item.optString("roomId") == roomId &&
                    item.optString("uid") == uid
                if (!sameTelemetry) next.put(item)
            }
            next.put(
                JSONObject().apply {
                    put("kind", "telemetry")
                    put("roomId", roomId)
                    put("uid", uid)
                    put("latitude", latitude)
                    put("longitude", longitude)
                    put("speedKmh", speedKmh)
                    put("heading", heading)
                    put("accuracyMeters", accuracyMeters)
                    put("routeProgress", routeProgress.toDouble())
                }
            )
            writeOfflineQueue(next)
        }
    }

    private fun enqueueMessage(roomId: String, senderUid: String, msg: RoomMessage) {
        synchronized(offlineQueueLock) {
            val current = readOfflineQueue()
            for (i in 0 until current.length()) {
                val item = current.optJSONObject(i) ?: continue
                if (item.optString("kind") == "message" &&
                    item.optString("roomId") == roomId &&
                    item.optString("id") == msg.id
                ) {
                    return
                }
            }
            current.put(
                JSONObject().apply {
                    put("kind", "message")
                    put("roomId", roomId)
                    put("senderUid", senderUid)
                    put("id", msg.id)
                    put("senderName", msg.senderName)
                    put("senderVehicle", msg.senderVehicle)
                    put("senderAvatarPreset", msg.senderAvatarPreset.name)
                    put("type", msg.type.name)
                    put("textContent", msg.textContent)
                    put("voiceDurationSec", msg.voiceDurationSec)
                    put("timestampLabel", msg.timestampLabel)
                }
            )
            writeOfflineQueue(current)
        }
    }

    private fun enqueueBroadcast(
        roomId: String,
        senderUid: String,
        senderName: String,
        senderVehicle: String,
        senderAvatarPreset: AvatarPreset,
        broadcastId: String,
        title: String,
        message: String,
        atLabel: String
    ) {
        synchronized(offlineQueueLock) {
            val current = readOfflineQueue()
            current.put(
                JSONObject().apply {
                    put("kind", "broadcast")
                    put("roomId", roomId)
                    put("senderUid", senderUid)
                    put("senderName", senderName)
                    put("senderVehicle", senderVehicle)
                    put("senderAvatarPreset", senderAvatarPreset.name)
                    put("broadcastId", broadcastId)
                    put("title", title)
                    put("message", message)
                    put("atLabel", atLabel)
                }
            )
            writeOfflineQueue(current)
        }
    }

    private suspend fun flushOfflineQueue() {
        if (isFlushingOfflineQueue) return
        if (!checkCurrentNetworkOnline()) return
        val snapshot: List<JSONObject> = synchronized(offlineQueueLock) {
            val arr = readOfflineQueue()
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        }
        if (snapshot.isEmpty()) return
        isFlushingOfflineQueue = true
        val remaining = JSONArray()
        try {
            var stopFlush = false
            for (idx in snapshot.indices) {
                val item = snapshot[idx]
                if (stopFlush) {
                    remaining.put(item)
                    continue
                }
                val kind = item.optString("kind")
                val res: Result<Unit> = when (kind) {
                    "telemetry" -> syncRepo.publishTelemetryAwait(
                        roomId = item.optString("roomId"),
                        uid = item.optString("uid"),
                        latitude = item.optDouble("latitude", 21.4225),
                        longitude = item.optDouble("longitude", 39.8262),
                        speedKmh = item.optInt("speedKmh", 0),
                        heading = item.optInt("heading", 0),
                        accuracyMeters = item.optInt("accuracyMeters", 20),
                        routeProgress = item.optDouble("routeProgress", 0.05).toFloat()
                    )
                    "message" -> syncRepo.sendMessageAwait(
                        roomId = item.optString("roomId"),
                        senderUid = item.optString("senderUid"),
                        msg = RoomMessage(
                            id = item.optString("id"),
                            senderId = item.optString("senderUid"),
                            senderName = item.optString("senderName"),
                            senderVehicle = item.optString("senderVehicle"),
                            type = runCatching {
                                ChatMessageType.valueOf(item.optString("type", "TEXT"))
                            }.getOrDefault(ChatMessageType.TEXT),
                            textContent = item.optString("textContent"),
                            timestampLabel = item.optString("timestampLabel"),
                            voiceDurationSec = item.optInt("voiceDurationSec", 0),
                            senderAvatarPreset = runCatching {
                                AvatarPreset.valueOf(item.optString("senderAvatarPreset", "HELMET_TOURING"))
                            }.getOrDefault(AvatarPreset.HELMET_TOURING)
                        )
                    )
                    "broadcast" -> syncRepo.sendPriorityBroadcast(
                        roomId = item.optString("roomId"),
                        senderUid = item.optString("senderUid"),
                        senderName = item.optString("senderName"),
                        senderVehicle = item.optString("senderVehicle"),
                        senderAvatarPreset = runCatching {
                            AvatarPreset.valueOf(item.optString("senderAvatarPreset", "PILOT_CLASSIC"))
                        }.getOrDefault(AvatarPreset.PILOT_CLASSIC),
                        broadcastId = item.optString("broadcastId"),
                        title = item.optString("title"),
                        message = item.optString("message"),
                        atLabel = item.optString("atLabel")
                    )
                    else -> Result.success(Unit)
                }

                if (res.isFailure) {
                    val msg = res.exceptionOrNull()?.message.orEmpty().lowercase(Locale.ROOT)
                    val isPermDenied = msg.contains("permission") || msg.contains("permission_denied")
                    if (!isPermDenied) {
                        remaining.put(item)
                        stopFlush = true
                    }
                }
            }
            synchronized(offlineQueueLock) {
                writeOfflineQueue(remaining)
            }
        } finally {
            isFlushingOfflineQueue = false
        }
    }

    private fun postHeadsUpNotification(alert: InAppAlertNotification) {
        val ctx = getApplication<Application>().applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                ctx,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channelId = when (alert.type) {
            AlertNotificationType.CHAT -> CHAT_CHANNEL_ID
            AlertNotificationType.BROADCAST -> BROADCAST_CHANNEL_ID
            AlertNotificationType.ADMIN_ANNOUNCEMENT -> ADMIN_ANNOUNCEMENT_CHANNEL_ID
        }
        val channelName = when (alert.type) {
            AlertNotificationType.CHAT -> "Chat Grup Rombongan"
            AlertNotificationType.BROADCAST -> "Broadcast Prioritas Rombongan"
            AlertNotificationType.ADMIN_ANNOUNCEMENT -> "Pengumuman Global Admin"
        }
        val channelDesc = when (alert.type) {
            AlertNotificationType.CHAT -> "Notifikasi floating saat ada chat baru dari jamaah atau mutawwif."
            AlertNotificationType.BROADCAST -> "Notifikasi instruksi penting dari Mutawwif / Ketua Rombongan."
            AlertNotificationType.ADMIN_ANNOUNCEMENT -> "Pengumuman resmi dari Admin Safar Tracking untuk seluruh pengguna."
        }
        val actionExtra = when (alert.type) {
            AlertNotificationType.CHAT -> ALERT_ACTION_OPEN_CHAT
            AlertNotificationType.BROADCAST -> ALERT_ACTION_OPEN_MAP
            AlertNotificationType.ADMIN_ANNOUNCEMENT -> ALERT_ACTION_OPEN_DASHBOARD
        }

        runCatching {
            val existing = nm.getNotificationChannel(channelId)
            if (existing == null) {
                val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val channel = NotificationChannel(
                    channelId,
                    channelName,
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = channelDesc
                    enableVibration(true)
                    enableLights(true)
                    setSound(defaultSoundUri, audioAttrs)
                }
                nm.createNotificationChannel(channel)
            }

            val launchIntent = Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_ALERT_ACTION, actionExtra)
            }
            val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val pendingIntent = PendingIntent.getActivity(
                ctx,
                alert.id.hashCode(),
                launchIntent,
                pendingFlags
            )

            val category = when (alert.type) {
                AlertNotificationType.CHAT -> NotificationCompat.CATEGORY_MESSAGE
                AlertNotificationType.BROADCAST -> NotificationCompat.CATEGORY_ALARM
                AlertNotificationType.ADMIN_ANNOUNCEMENT -> NotificationCompat.CATEGORY_STATUS
            }

            val contentLine = if (alert.senderLabel.isNotBlank()) {
                "${alert.senderLabel}: ${alert.body}"
            } else {
                alert.body
            }
            val bigText = buildString {
                append(alert.body)
                if (alert.senderLabel.isNotBlank() || alert.timeLabel.isNotBlank()) {
                    append("\n")
                    append(
                        listOfNotNull(
                            alert.senderLabel.takeIf { it.isNotBlank() },
                            alert.timeLabel.takeIf { it.isNotBlank() },
                            alert.roomId.takeIf { it.isNotBlank() }?.let { "Room $it" }
                        ).joinToString(" · ")
                    )
                }
            }

            val notif = NotificationCompat.Builder(ctx, channelId)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(alert.title)
                .setContentText(contentLine)
                .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(category)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()

            nm.notify(alert.id.hashCode(), notif)
        }
    }

    private fun postMissingPilgrimNotification(affected: List<ConvoyMember>) {
        if (affected.isEmpty()) return
        val ctx = getApplication<Application>().applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                ctx,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            val existing = nm.getNotificationChannel(MISSING_CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    MISSING_CHANNEL_ID,
                    "Peringatan Jamaah Tidak Terdeteksi",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Peringatan saat sinyal atau lokasi jamaah tidak terdeteksi melebihi batas waktu."
                    enableVibration(true)
                }
                nm.createNotificationChannel(channel)
            }
            val names = affected.joinToString(", ") { it.fullName }
            val notif = NotificationCompat.Builder(ctx, MISSING_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Peringatan: Jamaah Tidak Terdeteksi")
                .setContentText("$names tidak mengirim pembaruan lokasi.")
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText("${affected.size} jamaah tidak terdeteksi (>${MISSING_PILGRIM_THRESHOLD_MS / 1000L} detik / offline): $names. Segera cek posisi terakhir di peta.")
                )
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(true)
                .build()
            nm.notify(91042, notif)
        }
    }

    private fun postUpgradeReminderNotification(
        roomId: String,
        roomTitle: String,
        remainingMinutes: Int
    ) {
        val ctx = getApplication<Application>().applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                ctx,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            val existing = nm.getNotificationChannel(UPGRADE_CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    UPGRADE_CHANNEL_ID,
                    "Pengingat Masa Aktif Room Gratis",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Notifikasi setiap 15 menit saat durasi room gratis memasuki jam ke-11."
                    enableVibration(true)
                }
                nm.createNotificationChannel(channel)
            }
            val title = "Room Gratis Tersisa ~${remainingMinutes} Menit"
            val body = "Room $roomTitle ($roomId) akan selesai otomatis pada batas 12 jam. Upgrade ke Member Bulanan atau Member Tahunan untuk lanjut tanpa batas durasi."
            val notif = NotificationCompat.Builder(ctx, UPGRADE_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
            nm.notify(("upgrade-$roomId").hashCode(), notif)
        }
    }

    private val secureRandom = SecureRandom()

    private fun generateUniqueRoomId(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val suffix = (1..4).map { chars[secureRandom.nextInt(chars.length)] }.joinToString("")
        return "UMR-$suffix"
    }

    private fun generateRandomRoomPassword(length: Int = 6): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val safeLen = length.coerceIn(4, 16)
        return (1..safeLen).map { chars[secureRandom.nextInt(chars.length)] }.joinToString("")
    }

    // ==================== TOKO SAFAR & ADMIN STORE BACKEND ====================

    private fun stopStoreSubscriptions() {
        storeProductsUnsubscribe?.invoke()
        storeProductsUnsubscribe = null
        storeDiscountsUnsubscribe?.invoke()
        storeDiscountsUnsubscribe = null
        storeSettingsUnsubscribe?.invoke()
        storeSettingsUnsubscribe = null
        myStoreOrdersUnsubscribe?.invoke()
        myStoreOrdersUnsubscribe = null
    }

    fun startStoreSubscriptions(uidOverride: String? = null) {
        stopStoreSubscriptions()
        val uid = uidOverride ?: syncRepo.currentUid()
        if (uid.isNullOrBlank() || !syncRepo.isAvailable()) return
        storeProductsUnsubscribe = syncRepo.subscribeToStoreProducts(
            onUpdate = { products ->
                _uiState.update { it.copy(storeProducts = products, storeProductsLoaded = true) }
            },
            onError = { msg ->
                _uiState.update { it.copy(storeError = msg, storeProductsLoaded = true) }
            }
        )
        storeDiscountsUnsubscribe = syncRepo.subscribeToStoreDiscounts(
            onUpdate = { discounts ->
                _uiState.update { it.copy(storeDiscounts = discounts) }
            },
            onError = { msg ->
                _uiState.update { it.copy(storeError = msg) }
            }
        )
        storeSettingsUnsubscribe = syncRepo.subscribeToStoreSettings { settings ->
            _uiState.update { it.copy(storeSettings = settings) }
        }
        myStoreOrdersUnsubscribe = syncRepo.subscribeToMyStoreOrders(
            uid = uid,
            onUpdate = { orders ->
                _uiState.update { it.copy(myStoreOrders = orders) }
            },
            onError = { msg ->
                _uiState.update { it.copy(storeError = msg) }
            }
        )
    }

    fun clearStoreMessages() {
        _uiState.update { it.copy(storeFeedback = null, storeError = null) }
    }

    fun addToStoreCart(product: StoreProduct, selectedVariant: String, quantity: Int = 1) {
        val cleanVariant = selectedVariant.ifBlank { product.variantOptions.firstOrNull() ?: "Standar" }
        val qtyToAdd = quantity.coerceAtLeast(1)
        _uiState.update { state ->
            val current = state.storeCart.toMutableList()
            val idx = current.indexOfFirst {
                it.product.id == product.id && it.selectedVariant == cleanVariant
            }
            if (idx >= 0) {
                val existing = current[idx]
                val nextQty = (existing.quantity + qtyToAdd).coerceAtMost(product.stock.coerceAtLeast(1))
                current[idx] = existing.copy(quantity = nextQty, product = product)
            } else {
                current += StoreCartItem(
                    product = product,
                    selectedVariant = cleanVariant,
                    quantity = qtyToAdd.coerceAtMost(product.stock.coerceAtLeast(1))
                )
            }
            state.copy(
                storeCart = current,
                storeFeedback = "${product.title} ditambahkan ke keranjang.",
                storeError = null
            )
        }
    }

    fun updateStoreCartQty(productId: String, variant: String, delta: Int) {
        _uiState.update { state ->
            val updated = state.storeCart.mapNotNull { item ->
                if (item.product.id == productId && item.selectedVariant == variant) {
                    val next = item.quantity + delta
                    if (next <= 0) null
                    else item.copy(quantity = next.coerceAtMost(item.product.stock.coerceAtLeast(1)))
                } else {
                    item
                }
            }
            state.copy(storeCart = updated)
        }
    }

    fun removeFromStoreCart(productId: String, variant: String) {
        _uiState.update { state ->
            state.copy(
                storeCart = state.storeCart.filterNot {
                    it.product.id == productId && it.selectedVariant == variant
                }
            )
        }
    }

    fun applyStorePromoCode(rawCode: String) {
        val clean = rawCode.trim().uppercase(Locale.ROOT)
        if (clean.isEmpty()) {
            _uiState.update { it.copy(storeAppliedPromoCode = "", storeFeedback = "Kode promo dihapus.", storeError = null) }
            return
        }
        val state = _uiState.value
        val activeDiscounts = state.storeDiscounts.ifEmpty { StoreStarterCatalog.starterDiscounts() }
        val discount = activeDiscounts.firstOrNull { it.code.equals(clean, ignoreCase = true) }
        val eval = StoreStarterCatalog.evaluatePromoDiscount(state.storeCart, discount)
        if (eval.valid) {
            _uiState.update {
                it.copy(
                    storeAppliedPromoCode = clean,
                    storeFeedback = eval.message,
                    storeError = null
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    storeAppliedPromoCode = "",
                    storeError = eval.message
                )
            }
        }
    }

    fun submitStoreOrder(
        buyerName: String,
        buyerPhone: String,
        shippingCourier: StoreShippingCourier,
        shippingAddress: String,
        roamingTargetNumber: String,
        paymentMethod: String,
        buyerNote: String,
        onSuccess: (StoreOrder) -> Unit = {}
    ) {
        val state = _uiState.value
        val cart = state.storeCart
        if (cart.isEmpty()) {
            _uiState.update { it.copy(storeError = "Keranjang belanja masih kosong.") }
            return
        }
        if (!state.storeSettings.storeOpen) {
            _uiState.update { it.copy(storeError = "Toko sedang ditutup sementara oleh admin.") }
            return
        }
        val hasPhysical = cart.any { it.product.productType == StoreProductType.PHYSICAL }
        val hasRoaming = cart.any { it.product.productType == StoreProductType.DIGITAL_ROAMING }
        if (buyerName.trim().length < 2) {
            _uiState.update { it.copy(storeError = "Isi nama lengkap penerima terlebih dahulu.") }
            return
        }
        if (buyerPhone.trim().length < 8) {
            _uiState.update { it.copy(storeError = "Isi nomor WhatsApp/HP aktif minimal 8 digit.") }
            return
        }
        if (hasPhysical && shippingAddress.trim().length < 8) {
            _uiState.update { it.copy(storeError = "Isi alamat pengiriman lengkap (jalan, kota, kode pos).") }
            return
        }
        if (hasRoaming && roamingTargetNumber.trim().length < 8) {
            _uiState.update { it.copy(storeError = "Isi nomor tujuan inject / WA pengiriman QR eSIM roaming.") }
            return
        }

        val subtotalIdr = cart.sumOf { it.product.priceIdr * it.quantity }
        val activeDiscounts = state.storeDiscounts.ifEmpty { StoreStarterCatalog.starterDiscounts() }
        val appliedDiscount = if (state.storeAppliedPromoCode.isNotBlank()) {
            activeDiscounts.firstOrNull { it.code.equals(state.storeAppliedPromoCode, ignoreCase = true) }
        } else null
        val promoEval = if (appliedDiscount != null) {
            StoreStarterCatalog.evaluatePromoDiscount(cart, appliedDiscount)
        } else null
        val discountAmountIdr = if (promoEval?.valid == true) promoEval.discountAmountIdr else 0L
        val freeShipReached = subtotalIdr >= state.storeSettings.freeShippingThresholdIdr && state.storeSettings.freeShippingThresholdIdr > 0L
        val shippingCostIdr = when {
            hasPhysical && freeShipReached -> 0L
            hasPhysical -> shippingCourier.rateFrom(state.storeSettings)
            else -> state.storeSettings.roamingInstantFeeIdr
        }
        val orderItems = cart.map { item ->
            StoreOrderItem(
                productId = item.product.id,
                sku = item.product.sku,
                title = item.product.title,
                category = item.product.category,
                productType = item.product.productType,
                selectedVariant = item.selectedVariant,
                quantity = item.quantity,
                unitPriceIdr = item.product.priceIdr,
                lineTotalIdr = item.product.priceIdr * item.quantity,
                countryName = item.product.countryName,
                quotaLabel = item.product.quotaLabel,
                validityDays = item.product.validityDays
            )
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isStoreBusy = true, storeError = null, storeFeedback = null) }
            val result = syncRepo.createStoreOrder(
                buyerName = buyerName,
                buyerEmail = state.authUserEmail.ifBlank { state.vehicleProfile.email },
                buyerPhone = buyerPhone,
                items = orderItems,
                subtotalIdr = subtotalIdr,
                discountCode = if (discountAmountIdr > 0L) (appliedDiscount?.code.orEmpty()) else "",
                discountAmountIdr = discountAmountIdr,
                shippingCostIdr = shippingCostIdr,
                shippingCourier = if (hasPhysical) shippingCourier.label else "Aktivasi Digital / eSIM",
                shippingAddress = if (hasPhysical) shippingAddress else "Produk Digital (Dikirim ke WA/Akun)",
                roamingTargetNumber = if (hasRoaming) roamingTargetNumber else "",
                paymentMethod = paymentMethod,
                buyerNote = buyerNote
            )
            result.onSuccess { createdOrder ->
                _uiState.update {
                    it.copy(
                        isStoreBusy = false,
                        storeCart = emptyList(),
                        storeAppliedPromoCode = "",
                        storeFeedback = "Pesanan ${createdOrder.orderCode} berhasil dibuat! Silakan unggah bukti pembayaran.",
                        storeError = null
                    )
                }
                onSuccess(createdOrder)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isStoreBusy = false,
                        storeError = err.localizedMessage ?: "Gagal membuat pesanan toko."
                    )
                }
            }
        }
    }

    fun submitStorePaymentProof(orderId: String, paymentMethod: String, paymentProofNote: String) {
        if (paymentProofNote.trim().isEmpty()) {
            _uiState.update { it.copy(storeError = "Tulis nama pengirim / nomor referensi transfer.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isStoreBusy = true, storeError = null) }
            val res = syncRepo.buyerSubmitStorePaymentProof(orderId, paymentMethod, paymentProofNote)
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Bukti pembayaran dikirim untuk verifikasi admin.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal mengirim konfirmasi pembayaran.")
                }
            }
        }
    }

    fun cancelStoreOrder(orderId: String, reason: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isStoreBusy = true, storeError = null) }
            val res = syncRepo.buyerCancelStoreOrder(orderId, reason)
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Pesanan dibatalkan.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal membatalkan pesanan.")
                }
            }
        }
    }

    fun confirmStoreOrderCompleted(orderId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isStoreBusy = true, storeError = null) }
            val res = syncRepo.buyerConfirmStoreOrderCompleted(orderId)
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Pesanan selesai diterima. Jazakumullahu khairan.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal menyelesaikan pesanan.")
                }
            }
        }
    }

    fun adminSaveStoreProduct(product: StoreProduct, isNew: Boolean, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isStoreBusy = true, storeError = null, storeFeedback = null) }
            val res = syncRepo.adminSaveStoreProduct(product, isNew)
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Produk ${product.title} tersimpan ke Cloud.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal menyimpan produk.")
                }
            }
            if (res.isSuccess) onDone()
        }
    }

    fun adminDeleteStoreProduct(productId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isStoreBusy = true, storeError = null) }
            val res = syncRepo.adminDeleteStoreProduct(productId)
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Produk dihapus.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal menghapus produk.")
                }
            }
        }
    }

    fun adminSaveStoreDiscount(discount: StoreDiscount, isNew: Boolean, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isStoreBusy = true, storeError = null, storeFeedback = null) }
            val res = syncRepo.adminSaveStoreDiscount(discount, isNew)
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Kode promo ${discount.code.uppercase(Locale.ROOT)} tersimpan.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal menyimpan diskon.")
                }
            }
            if (res.isSuccess) onDone()
        }
    }

    fun adminDeleteStoreDiscount(code: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isStoreBusy = true, storeError = null) }
            val res = syncRepo.adminDeleteStoreDiscount(code)
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Kode promo $code dihapus.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal menghapus diskon.")
                }
            }
        }
    }

    fun adminSaveStoreSettings(settings: StoreSettings) {
        viewModelScope.launch {
            _uiState.update { it.copy(isStoreBusy = true, storeError = null, storeFeedback = null) }
            val res = syncRepo.adminSaveStoreSettings(settings)
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Pengaturan toko & tarif ongkir diperbarui.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal menyimpan pengaturan toko.")
                }
            }
        }
    }

    fun adminUpdateStoreOrderFulfillment(
        orderId: String,
        orderStatus: StoreOrderStatus,
        shippingCourier: String?,
        trackingNumber: String?,
        roamingActivationCode: String?,
        roamingActivationNote: String?,
        adminNotes: String?
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isStoreBusy = true, storeError = null, storeFeedback = null) }
            val res = syncRepo.adminUpdateStoreOrderFulfillment(
                orderId = orderId,
                orderStatus = orderStatus,
                shippingCourier = shippingCourier,
                trackingNumber = trackingNumber,
                roamingActivationCode = roamingActivationCode,
                roamingActivationNote = roamingActivationNote,
                adminNotes = adminNotes
            )
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Status pesanan & pengiriman/aktivasi diperbarui.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal memperbarui pesanan.")
                }
            }
        }
    }

    fun adminSeedInitialStoreCatalog() {
        viewModelScope.launch {
            _uiState.update { it.copy(isStoreBusy = true, storeError = null, storeFeedback = null) }
            val res = syncRepo.adminSeedInitialStoreCatalog()
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "14 produk, 3 promo & tarif ongkir awal berhasil dimuat ke Cloud.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal memuat katalog awal.")
                }
            }
        }
    }

    // ==================== PEMESANAN PAKET & KESIAPAN UMROH ====================

    private fun stopUmrahSubscriptions() {
        umrahPackagesUnsubscribe?.invoke()
        umrahPackagesUnsubscribe = null
        myUmrahBookingsUnsubscribe?.invoke()
        myUmrahBookingsUnsubscribe = null
    }

    fun startUmrahSubscriptions(uidOverride: String? = null) {
        stopUmrahSubscriptions()
        val uid = uidOverride ?: syncRepo.currentUid()
        if (uid.isNullOrBlank() || !syncRepo.isAvailable()) return
        umrahPackagesUnsubscribe = syncRepo.subscribeToUmrahPackages(
            onUpdate = { list ->
                _uiState.update { it.copy(umrahPackages = list, umrahPackagesLoaded = true) }
            },
            onError = { msg ->
                _uiState.update { it.copy(umrahError = msg, umrahPackagesLoaded = true) }
            }
        )
        myUmrahBookingsUnsubscribe = syncRepo.subscribeToMyUmrahBookings(
            uid = uid,
            onUpdate = { bookings ->
                _uiState.update { it.copy(myUmrahBookings = bookings) }
            },
            onError = { msg ->
                _uiState.update { it.copy(umrahError = msg) }
            }
        )
    }

    fun clearUmrahMessages() {
        _uiState.update { it.copy(umrahFeedback = null, umrahError = null) }
    }

    fun createUmrahBooking(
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
        onSuccess: (UmrahBooking) -> Unit = {}
    ) {
        if (pilgrimName.trim().length < 2) {
            _uiState.update { it.copy(umrahError = "Isi nama lengkap jamaah sesuai paspor/KTP.") }
            return
        }
        if (pilgrimPhone.trim().length < 8) {
            _uiState.update { it.copy(umrahError = "Isi nomor WhatsApp/HP aktif minimal 8 digit.") }
            return
        }
        val state = _uiState.value
        val email = state.authUserEmail.ifBlank { state.vehicleProfile.email }
        viewModelScope.launch {
            _uiState.update { it.copy(isUmrahBusy = true, umrahError = null, umrahFeedback = null) }
            val res = syncRepo.createUmrahBooking(
                pilgrimName = pilgrimName,
                pilgrimEmail = email,
                pilgrimPhone = pilgrimPhone,
                selectedPackage = selectedPackage,
                roomType = roomType,
                paxCount = paxCount,
                installmentPlanType = installmentPlanType,
                installmentTargetCount = installmentTargetCount,
                paymentMethod = paymentMethod,
                reportedPaymentAmountIdr = reportedPaymentAmountIdr,
                paymentProofNote = paymentProofNote,
                passportNumber = passportNumber,
                passportExpiryLabel = passportExpiryLabel,
                vaccineTypeNote = vaccineTypeNote,
                pilgrimNote = pilgrimNote
            )
            res.onSuccess { created ->
                _uiState.update {
                    it.copy(
                        isUmrahBusy = false,
                        umrahFeedback = "Booking ${created.bookingCode} berhasil didaftarkan! Silakan konfirmasi pembayaran atau lengkapi syarat.",
                        umrahError = null
                    )
                }
                onSuccess(created)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isUmrahBusy = false,
                        umrahError = err.localizedMessage ?: "Gagal menyimpan pemesanan paket umroh."
                    )
                }
            }
        }
    }

    fun submitUmrahPaymentConfirmation(
        bookingId: String,
        paymentMethod: String,
        reportedAmountIdr: Long,
        paymentProofNote: String,
        pilgrimNote: String? = null
    ) {
        if (reportedAmountIdr <= 0L) {
            _uiState.update { it.copy(umrahError = "Masukkan nominal transfer lebih dari Rp 0.") }
            return
        }
        if (paymentProofNote.trim().length < 3) {
            _uiState.update { it.copy(umrahError = "Tuliskan nama pengirim / referensi transfer pembayaran (minimal 3 karakter).") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isUmrahBusy = true, umrahError = null, umrahFeedback = null) }
            val res = syncRepo.pilgrimSubmitUmrahPaymentConfirmation(
                bookingId = bookingId,
                paymentMethod = paymentMethod,
                reportedAmountIdr = reportedAmountIdr,
                paymentProofNote = paymentProofNote,
                pilgrimNote = pilgrimNote
            )
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(
                        isUmrahBusy = false,
                        umrahFeedback = "Laporan transfer ${StoreStarterCatalog.formatIdr(reportedAmountIdr)} dikirim! Status kini Menunggu Verifikasi Admin."
                    )
                } else {
                    state.copy(
                        isUmrahBusy = false,
                        umrahError = res.exceptionOrNull()?.localizedMessage ?: "Gagal mengirim laporan pembayaran."
                    )
                }
            }
        }
    }

    fun updateUmrahDocuments(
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
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isUmrahBusy = true, umrahError = null, umrahFeedback = null) }
            val res = syncRepo.pilgrimUpdateUmrahDocuments(
                bookingId = bookingId,
                pilgrimPhone = pilgrimPhone,
                passportStatus = passportStatus,
                passportNumber = passportNumber,
                passportExpiryLabel = passportExpiryLabel,
                vaccineStatus = vaccineStatus,
                vaccineTypeNote = vaccineTypeNote,
                ktpKkStatus = ktpKkStatus,
                photoStatus = photoStatus,
                manasikEquipmentReady = manasikEquipmentReady,
                pilgrimNote = pilgrimNote
            )
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(
                        isUmrahBusy = false,
                        umrahFeedback = "Data dokumen, paspor & syarat keberangkatan berhasil diperbarui."
                    )
                } else {
                    state.copy(
                        isUmrahBusy = false,
                        umrahError = res.exceptionOrNull()?.localizedMessage ?: "Gagal memperbarui dokumen."
                    )
                }
            }
        }
    }

    fun cancelUmrahBooking(bookingId: String, reason: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isUmrahBusy = true, umrahError = null, umrahFeedback = null) }
            val res = syncRepo.pilgrimCancelUmrahBooking(bookingId, reason)
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isUmrahBusy = false, umrahFeedback = "Pemesanan paket umroh dibatalkan.")
                } else {
                    state.copy(
                        isUmrahBusy = false,
                        umrahError = res.exceptionOrNull()?.localizedMessage ?: "Gagal membatalkan pemesanan."
                    )
                }
            }
        }
    }

    fun adminSeedInitialUmrahPackages() {
        viewModelScope.launch {
            _uiState.update { it.copy(isUmrahBusy = true, umrahError = null, umrahFeedback = null) }
            val res = syncRepo.adminSeedInitialUmrahPackages()
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isUmrahBusy = false, umrahFeedback = "4 paket umroh awal berhasil dimuat ke Firestore.")
                } else {
                    state.copy(
                        isUmrahBusy = false,
                        umrahError = res.exceptionOrNull()?.localizedMessage ?: "Gagal memuat paket umroh awal."
                    )
                }
            }
        }
    }

    fun adminSaveUmrahPackage(pkg: UmrahPackage, isNew: Boolean, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isUmrahBusy = true, umrahError = null, umrahFeedback = null) }
            val res = syncRepo.adminSaveUmrahPackage(pkg, isNew)
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isUmrahBusy = false, umrahFeedback = "Paket ${pkg.title} tersimpan.")
                } else {
                    state.copy(
                        isUmrahBusy = false,
                        umrahError = res.exceptionOrNull()?.localizedMessage ?: "Gagal menyimpan paket umroh."
                    )
                }
            }
            if (res.isSuccess) onDone()
        }
    }

    fun adminDeleteUmrahPackage(packageId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isUmrahBusy = true, umrahError = null, umrahFeedback = null) }
            val res = syncRepo.adminDeleteUmrahPackage(packageId)
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isUmrahBusy = false, umrahFeedback = "Paket umroh dihapus.")
                } else {
                    state.copy(
                        isUmrahBusy = false,
                        umrahError = res.exceptionOrNull()?.localizedMessage ?: "Gagal menghapus paket."
                    )
                }
            }
        }
    }

    fun adminUpdateUmrahBooking(booking: UmrahBooking, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isUmrahBusy = true, umrahError = null, umrahFeedback = null) }
            val res = syncRepo.adminUpdateUmrahBooking(booking)
            _uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(
                        isUmrahBusy = false,
                        umrahFeedback = "Booking ${booking.bookingCode} (${booking.pilgrimName}) diperbarui."
                    )
                } else {
                    state.copy(
                        isUmrahBusy = false,
                        umrahError = res.exceptionOrNull()?.localizedMessage ?: "Gagal memperbarui booking umroh."
                    )
                }
            }
            if (res.isSuccess) onDone()
        }
    }
}
