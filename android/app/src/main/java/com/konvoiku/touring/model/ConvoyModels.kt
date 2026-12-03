package com.konvoiku.touring.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

enum class PlanTier(val id: String, val displayName: String) {
    FREE("FREE", "Layanan Gratis"),
    MONTHLY("MONTHLY", "Member Bulanan"),
    ANNUAL("ANNUAL", "Member Tahunan");

    companion object {
        fun fromId(raw: String?): PlanTier =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: FREE
    }
}

enum class SubscriptionStatus(val id: String) {
    ACTIVE("ACTIVE"),
    EXPIRED("EXPIRED"),
    CANCELLED("CANCELED");

    companion object {
        fun fromId(raw: String?): SubscriptionStatus {
            val norm = raw?.trim().orEmpty()
            if (norm.equals("CANCELLED", ignoreCase = true) || norm.equals("CANCELED", ignoreCase = true)) {
                return CANCELLED
            }
            return entries.firstOrNull { it.id.equals(norm, ignoreCase = true) } ?: ACTIVE
        }
    }
}

data class UserSubscription(
    val uid: String = "",
    val planTier: PlanTier = PlanTier.FREE,
    val status: SubscriptionStatus = SubscriptionStatus.ACTIVE,
    val startedAtMs: Long = 0L,
    val expiresAtMs: Long = 0L,
    val assignedByEmail: String = "",
    val note: String = "",
    val updatedAtMs: Long = 0L
)

data class RoomCreationUsage(
    val usageId: String = "",
    val uid: String = "",
    val monthKey: String = "",
    val roomsCreatedCount: Int = 0,
    val lastRoomId: String = "",
    val updatedAtMs: Long = 0L
)

data class PlanEntitlements(
    val tier: PlanTier,
    val name: String,
    val tagline: String,
    val priceLabel: String,
    val billingCycleLabel: String,
    val maxMembersPerRoom: Int,
    val maxRoomsPerMonth: Int?,
    val maxConcurrentActiveRooms: Int?,
    val roomDurationLimitHours: Int?,
    val maxDestinationStops: Int,
    val canUseRadioTransmitter: Boolean,
    val canUseVoiceNotes: Boolean,
    val canUsePriorityBroadcast: Boolean,
    val canUseCoLeaderFailover: Boolean,
    val canUseFamilyMonitor: Boolean,
    val aiDailyQuota: Int,
    val maxSavedTripsLocal: Int?,
    val canExportTrips: Boolean,
    val sosAlwaysFree: Boolean = true
)

data class RoomExpiryEvaluation(
    val hasExpiry: Boolean = false,
    val isExpired: Boolean = false,
    val isInUpgradeWarningWindow: Boolean = false,
    val remainingMs: Long = Long.MAX_VALUE,
    val remainingMinutes: Int = Int.MAX_VALUE,
    val remainingLabel: String = "Tanpa Batas",
    val warningSlotIndex: Int = -1
)

object SubscriptionPlanCatalog {
    const val FREE_ROOM_MAX_MEMBERS = 5 // 1 Ketua Rombongan + 4 Anggota
    const val FREE_ROOM_MONTHLY_LIMIT = 3
    const val FREE_ROOM_DURATION_MS = 12L * 60L * 60L * 1000L
    const val FREE_ROOM_WARNING_WINDOW_MS = 60L * 60L * 1000L // jam ke-11 (sisa <= 60 menit)
    const val FREE_ROOM_WARNING_INTERVAL_MS = 15L * 60L * 1000L // setiap 15 menit
    const val MONTHLY_DURATION_MS = 30L * 24L * 60L * 60L * 1000L
    const val ANNUAL_DURATION_MS = 365L * 24L * 60L * 60L * 1000L

    private val freeEntitlements = PlanEntitlements(
        tier = PlanTier.FREE,
        name = "Layanan Gratis",
        tagline = "Uji coba & rombongan keluarga kecil (1 Ketua + 4 Anggota)",
        priceLabel = "Rp 0",
        billingCycleLabel = "Gratis Selamanya",
        maxMembersPerRoom = FREE_ROOM_MAX_MEMBERS,
        maxRoomsPerMonth = FREE_ROOM_MONTHLY_LIMIT,
        maxConcurrentActiveRooms = 1,
        roomDurationLimitHours = 12,
        maxDestinationStops = 1,
        canUseRadioTransmitter = false,
        canUseVoiceNotes = false,
        canUsePriorityBroadcast = true,
        canUseCoLeaderFailover = false,
        canUseFamilyMonitor = false,
        aiDailyQuota = 5,
        maxSavedTripsLocal = 3,
        canExportTrips = false,
        sosAlwaysFree = true
    )

    private val monthlyEntitlements = PlanEntitlements(
        tier = PlanTier.MONTHLY,
        name = "Member Bulanan",
        tagline = "Ideal untuk Mutawwif aktif, komunitas touring & rombongan reguler",
        priceLabel = "Rp 79.000",
        billingCycleLabel = "/ 30 hari",
        maxMembersPerRoom = 50,
        maxRoomsPerMonth = 15,
        maxConcurrentActiveRooms = 3,
        roomDurationLimitHours = null,
        maxDestinationStops = 12,
        canUseRadioTransmitter = true,
        canUseVoiceNotes = true,
        canUsePriorityBroadcast = true,
        canUseCoLeaderFailover = true,
        canUseFamilyMonitor = true,
        aiDailyQuota = 75,
        maxSavedTripsLocal = 100,
        canExportTrips = true,
        sosAlwaysFree = true
    )

    private val annualEntitlements = PlanEntitlements(
        tier = PlanTier.ANNUAL,
        name = "Member Tahunan",
        tagline = "Solusi lengkap Travel Umroh, multi-Mutawwif & rombongan besar",
        priceLabel = "Rp 699.000",
        billingCycleLabel = "/ 365 hari",
        maxMembersPerRoom = 250,
        maxRoomsPerMonth = null,
        maxConcurrentActiveRooms = null,
        roomDurationLimitHours = null,
        maxDestinationStops = 12,
        canUseRadioTransmitter = true,
        canUseVoiceNotes = true,
        canUsePriorityBroadcast = true,
        canUseCoLeaderFailover = true,
        canUseFamilyMonitor = true,
        aiDailyQuota = 500,
        maxSavedTripsLocal = 500,
        canExportTrips = true,
        sosAlwaysFree = true
    )

    fun entitlements(tier: PlanTier): PlanEntitlements = when (tier) {
        PlanTier.FREE -> freeEntitlements
        PlanTier.MONTHLY -> monthlyEntitlements
        PlanTier.ANNUAL -> annualEntitlements
    }

    fun resolveEffectivePlanTier(
        subscription: UserSubscription?,
        isVerifiedAdmin: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): PlanTier {
        if (isVerifiedAdmin) return PlanTier.ANNUAL
        if (subscription == null) return PlanTier.FREE
        if (subscription.status != SubscriptionStatus.ACTIVE) return PlanTier.FREE
        if (subscription.planTier == PlanTier.FREE) return PlanTier.FREE
        if (subscription.expiresAtMs > 0L && subscription.expiresAtMs <= nowMs) return PlanTier.FREE
        return subscription.planTier
    }

    fun currentUtcMonthKey(nowMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyy-MM", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(nowMs))
    }

    fun currentUtcDayKey(nowMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(nowMs))
    }

    fun formatRemainingDurationLabel(remainingMs: Long): String {
        if (remainingMs <= 0L) return "00:00:00"
        val totalSec = remainingMs / 1000L
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs)
    }

    fun evaluateRoomExpiry(
        expiresAtMs: Long?,
        nowMs: Long = System.currentTimeMillis()
    ): RoomExpiryEvaluation {
        if (expiresAtMs == null || expiresAtMs <= 0L) {
            return RoomExpiryEvaluation()
        }
        val remainingMs = (expiresAtMs - nowMs).coerceAtLeast(0L)
        val isExpired = remainingMs <= 0L
        val isInWarningWindow = !isExpired && remainingMs <= FREE_ROOM_WARNING_WINDOW_MS
        val elapsedPast11hMs = (FREE_ROOM_WARNING_WINDOW_MS - remainingMs).coerceAtLeast(0L)
        val slot = if (isInWarningWindow) {
            (elapsedPast11hMs / FREE_ROOM_WARNING_INTERVAL_MS).toInt().coerceIn(0, 3)
        } else {
            -1
        }
        val remMin = kotlin.math.ceil(remainingMs / 60_000.0).toInt().coerceAtLeast(1)
        return RoomExpiryEvaluation(
            hasExpiry = true,
            isExpired = isExpired,
            isInUpgradeWarningWindow = isInWarningWindow,
            remainingMs = remainingMs,
            remainingMinutes = if (isExpired) 0 else remMin,
            remainingLabel = formatRemainingDurationLabel(remainingMs),
            warningSlotIndex = slot
        )
    }
}

enum class UserRole(val label: String, val subtitle: String) {
    TOUR_LEADER(
        label = "Mutawwif / Ketua",
        subtitle = "Buat room rombongan, atur titik tujuan safar, dan kelola checklist kegiatan."
    ),
    MEMBER(
        label = "Jamaah Umroh",
        subtitle = "Gabung ke room rombongan menggunakan Room ID atau link undangan."
    )
}

enum class VehicleType(val label: String) {
    MOBIL("Bus Rombongan"),
    MOTOR("Pejalan Kaki / Mandiri")
}

enum class ConnectionStatus(val label: String) {
    CONNECTED("Terhubung"),
    WEAK_SIGNAL("Sinyal Lemah"),
    OFFLINE("Terputus")
}

enum class MemberConditionStatus(val label: String) {
    AMAN("Aman"),
    ISTIRAHAT("Istirahat / Maktab"),
    MOGOK("Butuh Bantuan / Terpisah"),
    SOS("Darurat SOS")
}

enum class ChatMessageType {
    TEXT,
    VOICE,
    SOS_ALERT,
    SYSTEM,
    BROADCAST
}

enum class AvatarPreset(val label: String) {
    HELMET_TOURING("Peci & Ihram"),
    HELMET_SPORT("Koko Emerald"),
    RIDER_CAPTAIN("Ketua Kloter"),
    PILOT_CLASSIC("Mutawwif"),
    RALLY_PRO("Muslimah"),
    STANDARD_USER("Foto Standar")
}

enum class AuthProviderType(val id: String, val label: String) {
    GOOGLE("google", "Google"),
    FACEBOOK("facebook", "Facebook"),
    INSTAGRAM("instagram", "Instagram"),
    EMAIL("email", "Email"),
    LOCAL("local", "Lokal");

    companion object {
        fun fromId(raw: String?): AuthProviderType =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: LOCAL
    }
}

data class RoomMessage(
    val id: String,
    val senderId: String,
    val senderName: String,
    val senderVehicle: String,
    val type: ChatMessageType,
    val textContent: String,
    val timestampLabel: String,
    val voiceDurationSec: Int = 0,
    val voiceFilePath: String? = null,
    val voiceAudioDataUrl: String? = null,
    val isFromCurrentUser: Boolean = false,
    val senderAvatarPreset: AvatarPreset = AvatarPreset.HELMET_TOURING,
    val senderAvatarPhotoUri: String? = null
)

data class SosEmergencyState(
    val isActive: Boolean = false,
    val senderId: String = "",
    val senderName: String = "",
    val senderVehicle: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val locationText: String = "",
    val triggeredAtLabel: String = ""
)

enum class RoutePreference(val id: String, val label: String, val subtitle: String) {
    FASTEST("fastest", "Tercepat", "Hindari macet & rute utama"),
    SHORTEST("shortest", "Terpendek", "Jarak tempuh paling singkat"),
    NO_TOLL("no_toll", "Bebas Tol", "Cocok motor & jalur non-tol");

    companion object {
        fun fromId(raw: String?): RoutePreference =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: FASTEST
    }
}

data class RouteInstruction(
    val latitude: Double,
    val longitude: Double,
    val routeOffsetInMeters: Int,
    val maneuver: String,
    val message: String,
    val street: String = ""
)

data class NavigationGuidanceUiState(
    val instructionText: String,
    val streetName: String,
    val maneuver: String,
    val distanceToTurnLabel: String,
    val distanceToTurnMeters: Int,
    val headingDegrees: Int,
    val speedKmh: Int,
    val isOffRoute: Boolean
)

data class RoutePoint(
    val xFraction: Float,
    val yFraction: Float,
    val latitude: Double,
    val longitude: Double
)

data class RestCheckpoint(
    val id: String,
    val name: String,
    val xFraction: Float,
    val yFraction: Float,
    val latitude: Double,
    val longitude: Double
)

data class DestinationStop(
    val id: String,
    val name: String,
    val address: String,
    val latitude: Double,
    val longitude: Double
)

data class ConvoyRouteConfig(
    val originName: String = "Hotel Area Ajyad Makkah",
    val originAddress: String = "Jl. Ajyad, Makkah · 21.4180, 39.8275",
    val originLockedByLeader: Boolean = false,
    val destinationName: String = "Masjidil Haram (Ka'bah)",
    val destinationAddress: String = "Al Haram, Makkah 24231 · 21.4225, 39.8262",
    val destinationStops: List<DestinationStop> = defaultDestinationStops(),
    val estimatedDurationMillis: Long = 0L,
    val routePreference: RoutePreference = RoutePreference.FASTEST,
    val waypoints: List<RoutePoint> = defaultWaypoints(),
    val routeInstructions: List<RouteInstruction> = emptyList(),
    val checkpoints: List<RestCheckpoint> = defaultCheckpoints(),
    val totalRouteMeters: Int = 1800,
    val offRouteToleranceMeters: Int = 50,
    val maxStragglerDistanceMeters: Int = 1000,
    val soundAlertEnabled: Boolean = true
) {
    companion object {
        fun defaultDestinationStops(): List<DestinationStop> = listOf(
            DestinationStop(
                id = "stop-default-1",
                name = "Masjidil Haram (Ka'bah)",
                address = "Al Haram, Makkah 24231 · 21.4225, 39.8262",
                latitude = 21.4225,
                longitude = 39.8262
            )
        )

        fun defaultWaypoints(): List<RoutePoint> = listOf(
            RoutePoint(0.14f, 0.86f, 21.4180, 39.8275),
            RoutePoint(0.38f, 0.65f, 21.4192, 39.8271),
            RoutePoint(0.62f, 0.42f, 21.4209, 39.8266),
            RoutePoint(0.86f, 0.14f, 21.4225, 39.8262)
        )

        fun defaultCheckpoints(): List<RestCheckpoint> = emptyList()
    }
}

data class StragglerAlertState(
    val isTriggered: Boolean = false,
    val trailingMember: ConvoyMember? = null,
    val aheadMember: ConvoyMember? = null,
    val gapMeters: Int = 0,
    val maxAllowedMeters: Int = 1000
)

data class OffRouteAlertState(
    val isOffRoute: Boolean = false,
    val deviationMeters: Int = 0,
    val toleranceMeters: Int = 50
)

data class MapPosition(
    val routeProgress: Float,
    val xFraction: Float,
    val yFraction: Float,
    val latitude: Double,
    val longitude: Double,
    val speedKmh: Int,
    val heading: Int = 0,
    val accuracyMeters: Int = 20
)

enum class GpsTrackingStatus(val label: String) {
    IDLE("GPS Siaga"),
    REQUESTING("Mencari GPS..."),
    ACTIVE("GPS Aktif"),
    DENIED("Izin GPS Ditolak"),
    UNAVAILABLE("GPS Tidak Tersedia")
}

data class VehicleProfile(
    val fullName: String = "",
    val email: String = "",
    val authProvider: AuthProviderType = AuthProviderType.LOCAL,
    val clubName: String = "",
    val homeCity: String = "",
    val bio: String = "",
    val instagramHandle: String = "",
    val vehicleType: VehicleType = VehicleType.MOBIL,
    val vehicleDetail: String = "",
    val licensePlate: String = "",
    val passportNumber: String = "",
    val emergencyContact: String = "",
    val avatarPreset: AvatarPreset = AvatarPreset.HELMET_TOURING,
    val avatarPhotoUri: String? = null
) {
    val isValid: Boolean
        get() = fullName.trim().length >= 2 &&
            licensePlate.trim().length >= 3 &&
            emergencyContact.trim().length >= 8

    val displayVehicleLabel: String
        get() = vehicleDetail.trim().ifBlank { vehicleType.label }
}

data class ConvoyMember(
    val id: String,
    val fullName: String,
    val vehicleType: VehicleType,
    val vehicleDetail: String,
    val licensePlate: String,
    val emergencyContact: String,
    val role: UserRole,
    val joinedAtLabel: String,
    val isCurrentUser: Boolean = false,
    val isSweeper: Boolean = false,
    val isAutoSweeper: Boolean = false,
    val isCoLeader: Boolean = false,
    val isActingLeader: Boolean = false,
    val isCoMutawwif: Boolean = false,
    val distanceToLeaderMeters: Int? = null,
    val lastUpdatedEpochMs: Long = 0L,
    val avatarPreset: AvatarPreset = AvatarPreset.HELMET_TOURING,
    val avatarPhotoUri: String? = null,
    val conditionStatus: MemberConditionStatus = MemberConditionStatus.AMAN,
    val connectionStatus: ConnectionStatus = ConnectionStatus.CONNECTED,
    val lastLocationText: String = "Pelataran Masjidil Haram",
    val lastUpdatedLabel: String = "Baru saja",
    val routeDistanceMeters: Int = 1200,
    val offRouteMeters: Int = 0,
    val convoyOrderRank: Int = 1,
    val mapPosition: MapPosition = MapPosition(
        routeProgress = 0.5f,
        xFraction = 0.5f,
        yFraction = 0.5f,
        latitude = 21.4225,
        longitude = 39.8262,
        speedKmh = 6
    )
) {
    val markerTitle: String
        get() = "$fullName - ${vehicleDetail.ifBlank { vehicleType.label }}"
}

data class DestinationEtaInfo(
    val remainingMeters: Int,
    val speedKmh: Int,
    val etaMinutes: Int?,
    val isStopped: Boolean,
    val isArrived: Boolean,
    val durationLabel: String,
    val arrivalClockLabel: String,
    val distanceLabel: String
)

fun calculateDestinationEta(
    member: ConvoyMember?,
    routeConfig: ConvoyRouteConfig,
    nowMillis: Long = System.currentTimeMillis()
): DestinationEtaInfo {
    val progress = (member?.mapPosition?.routeProgress ?: 0f).coerceIn(0f, 1f)
    val traveledMeters = (progress * routeConfig.totalRouteMeters).roundToInt()
    val remainingMeters = (routeConfig.totalRouteMeters - traveledMeters).coerceAtLeast(0)
    val speedKmh = (member?.mapPosition?.speedKmh ?: 0).coerceAtLeast(0)
    val distanceLabel = if (remainingMeters >= 1000) {
        String.format(Locale.US, "%.1f km", remainingMeters / 1000.0)
    } else {
        "$remainingMeters m"
    }
    val formatter = SimpleDateFormat("HH:mm", Locale.getDefault())

    if (remainingMeters <= 50) {
        return DestinationEtaInfo(
            remainingMeters = 0,
            speedKmh = speedKmh,
            etaMinutes = 0,
            isStopped = false,
            isArrived = true,
            durationLabel = "Tiba",
            arrivalClockLabel = formatter.format(Date(nowMillis)),
            distanceLabel = "0 m"
        )
    }

    fun formatDuration(mins: Int): String = if (mins >= 60) {
        val hours = mins / 60
        val rem = mins % 60
        if (rem > 0) "${hours}j ${rem}m" else "$hours jam"
    } else {
        "$mins mnt"
    }

    if (speedKmh <= 0) {
        val estMinutes = ((remainingMeters / 1000.0 / 45.0) * 60.0)
            .roundToInt()
            .coerceAtLeast(1)
        val estClock = "~${formatter.format(Date(nowMillis + estMinutes * 60_000L))}"
        return DestinationEtaInfo(
            remainingMeters = remainingMeters,
            speedKmh = 0,
            etaMinutes = estMinutes,
            isStopped = true,
            isArrived = false,
            durationLabel = "Est. ${formatDuration(estMinutes)} · Diam",
            arrivalClockLabel = estClock,
            distanceLabel = distanceLabel
        )
    }

    val etaMinutes = ((remainingMeters / 1000.0 / speedKmh.toDouble()) * 60.0)
        .roundToInt()
        .coerceAtLeast(1)

    val durationLabel = formatDuration(etaMinutes)

    val arrivalClockLabel = formatter.format(Date(nowMillis + etaMinutes * 60_000L))

    return DestinationEtaInfo(
        remainingMeters = remainingMeters,
        speedKmh = speedKmh,
        etaMinutes = etaMinutes,
        isStopped = false,
        isArrived = false,
        durationLabel = durationLabel,
        arrivalClockLabel = arrivalClockLabel,
        distanceLabel = distanceLabel
    )
}

data class TripParticipantSummary(
    val id: String,
    val fullName: String,
    val vehicleType: VehicleType,
    val vehicleDetail: String,
    val licensePlate: String,
    val role: UserRole,
    val isSweeper: Boolean = false,
    val avatarPreset: AvatarPreset = AvatarPreset.HELMET_TOURING,
    val avatarPhotoUri: String? = null
)

data class VisitedCheckpointLog(
    val id: String,
    val name: String,
    val arrivedAtLabel: String,
    val xFraction: Float,
    val yFraction: Float,
    val latitude: Double,
    val longitude: Double
)

data class TripHistoryRecord(
    val id: String,
    val roomId: String,
    val tourTitle: String,
    val dateLabel: String,
    val timeRangeLabel: String,
    val durationLabel: String,
    val durationMinutes: Int,
    val distanceKm: Double,
    val avgSpeedKmh: Int,
    val maxSpeedKmh: Int,
    val userRole: UserRole,
    val destinationName: String,
    val destinationAddress: String,
    val waypoints: List<RoutePoint>,
    val visitedCheckpoints: List<VisitedCheckpointLog>,
    val participants: List<TripParticipantSummary>
)

enum class TripCardTheme(val label: String, val subtitle: String) {
    DARK_CARBON("Malam Makkah", "Zamrud gelap & emas"),
    SATELLITE("Peta Satelit", "Topografi & citra satelit"),
    MINIMAL_LIGHT("Minimalis", "Putih bersih editorial"),
    CUSTOM_PHOTO("Foto Galeri", "Latar foto safar")
}

fun buildTripGpxXml(trip: TripHistoryRecord): String {
    val sb = StringBuilder()
    sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
    sb.appendLine("""<gpx version="1.1" creator="Safar Tracking App" xmlns="http://www.topografix.com/GPX/1/1">""")
    sb.appendLine("  <metadata>")
    sb.appendLine("    <name>${escapeXml(trip.tourTitle)} (${trip.roomId})</name>")
    sb.appendLine("    <desc>Safar Rombongan menuju ${escapeXml(trip.destinationName)} · ${trip.distanceKm} km · Rata-rata ${trip.avgSpeedKmh} km/j</desc>")
    sb.appendLine("  </metadata>")

    trip.waypoints.firstOrNull()?.let { start ->
        sb.appendLine("""  <wpt lat="${String.format(Locale.US, "%.6f", start.latitude)}" lon="${String.format(Locale.US, "%.6f", start.longitude)}">""")
        sb.appendLine("    <name>Titik Mulai Safar</name>")
        sb.appendLine("    <type>Start</type>")
        sb.appendLine("  </wpt>")
    }

    trip.visitedCheckpoints.forEach { cp ->
        sb.appendLine("""  <wpt lat="${String.format(Locale.US, "%.6f", cp.latitude)}" lon="${String.format(Locale.US, "%.6f", cp.longitude)}">""")
        sb.appendLine("    <name>${escapeXml(cp.name)}</name>")
        sb.appendLine("    <desc>Titik Istirahat · Tiba ${cp.arrivedAtLabel}</desc>")
        sb.appendLine("    <type>Rest Area</type>")
        sb.appendLine("  </wpt>")
    }

    trip.waypoints.lastOrNull()?.let { end ->
        sb.appendLine("""  <wpt lat="${String.format(Locale.US, "%.6f", end.latitude)}" lon="${String.format(Locale.US, "%.6f", end.longitude)}">""")
        sb.appendLine("    <name>Tujuan: ${escapeXml(trip.destinationName)}</name>")
        sb.appendLine("    <desc>${escapeXml(trip.destinationAddress)}</desc>")
        sb.appendLine("    <type>Destination</type>")
        sb.appendLine("  </wpt>")
    }

    sb.appendLine("  <trk>")
    sb.appendLine("    <name>${escapeXml(trip.tourTitle)}</name>")
    sb.appendLine("    <trkseg>")
    trip.waypoints.forEach { pt ->
        sb.appendLine("""      <trkpt lat="${String.format(Locale.US, "%.6f", pt.latitude)}" lon="${String.format(Locale.US, "%.6f", pt.longitude)}"/>""")
    }
    sb.appendLine("    </trkseg>")
    sb.appendLine("  </trk>")
    sb.appendLine("</gpx>")
    return sb.toString()
}

fun buildTripJsonLog(trip: TripHistoryRecord): String {
    val participantsJson = trip.participants.joinToString(",\n    ") { p ->
        """{"name":"${escapeJson(p.fullName)}","role":"${p.role.label}","vehicle":"${escapeJson(p.vehicleDetail)}","plate":"${escapeJson(p.licensePlate)}","sweeper":${p.isSweeper}}"""
    }
    val checkpointsJson = trip.visitedCheckpoints.joinToString(",\n    ") { cp ->
        """{"name":"${escapeJson(cp.name)}","arrivedAt":"${escapeJson(cp.arrivedAtLabel)}","lat":${String.format(Locale.US, "%.6f", cp.latitude)},"lng":${String.format(Locale.US, "%.6f", cp.longitude)}}"""
    }
    val trackJson = trip.waypoints.joinToString(",\n    ") { pt ->
        """{"lat":${String.format(Locale.US, "%.6f", pt.latitude)},"lng":${String.format(Locale.US, "%.6f", pt.longitude)}}"""
    }
    return """
{
  "app": "Safar Tracking",
  "roomId": "${escapeJson(trip.roomId)}",
  "tourTitle": "${escapeJson(trip.tourTitle)}",
  "date": "${escapeJson(trip.dateLabel)}",
  "timeRange": "${escapeJson(trip.timeRangeLabel)}",
  "duration": "${escapeJson(trip.durationLabel)}",
  "distanceKm": ${String.format(Locale.US, "%.1f", trip.distanceKm)},
  "avgSpeedKmh": ${trip.avgSpeedKmh},
  "maxSpeedKmh": ${trip.maxSpeedKmh},
  "destination": "${escapeJson(trip.destinationName)}",
  "userRole": "${trip.userRole.label}",
  "participants": [
    $participantsJson
  ],
  "checkpoints": [
    $checkpointsJson
  ],
  "trackPoints": [
    $trackJson
  ]
}
""".trimIndent()
}

fun buildTripShareSummaryText(trip: TripHistoryRecord): String {
    val cpList = if (trip.visitedCheckpoints.isEmpty()) {
        "Tidak ada perhentian khusus"
    } else {
        trip.visitedCheckpoints.joinToString(", ") { "${it.name} (${it.arrivedAtLabel})" }
    }
    val memberList = trip.participants.joinToString(", ") { it.fullName }
    return buildString {
        appendLine("🕌 REKAP SAFAR TRACKING")
        appendLine("Tour: ${trip.tourTitle} (${trip.roomId})")
        appendLine("Tanggal: ${trip.dateLabel} (${trip.timeRangeLabel})")
        appendLine("Tujuan: ${trip.destinationName}")
        appendLine("Jarak Tempuh: ${String.format(Locale.US, "%.1f", trip.distanceKm)} km · Durasi: ${trip.durationLabel}")
        appendLine("Kecepatan Rata-rata: ${trip.avgSpeedKmh} km/j (Maks ${trip.maxSpeedKmh} km/j)")
        appendLine("Titik Istirahat: $cpList")
        appendLine("Peserta (${trip.participants.size}): $memberList")
    }.trim()
}

private fun escapeXml(input: String): String =
    input.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

private fun escapeJson(input: String): String =
    input.replace("\\", "\\\\").replace("\"", "\\\"")

data class GlobalAppConfig(
    val configId: String = "global",
    val defaultOffRouteToleranceMeters: Int = 75,
    val defaultMaxStragglerDistanceMeters: Int = 1000,
    val defaultSoundAlertEnabled: Boolean = true,
    val maintenanceMode: Boolean = false,
    val maintenanceMessage: String = "Aplikasi sedang dalam pemeliharaan berkala. Mohon tunggu beberapa saat.",
    val announcementActive: Boolean = false,
    val announcementTitle: String = "Info Safar Tracking",
    val announcementMessage: String = "",
    val allowGuestMode: Boolean = true,
    val allowNewRooms: Boolean = true,
    val publicWebBaseUrl: String = "",
    val updatedAtLabel: String = ""
)

data class UserPresenceInfo(
    val uid: String,
    val fullName: String,
    val email: String,
    val platform: String,
    val isTraveling: Boolean,
    val activeRoomId: String,
    val speedKmh: Int,
    val lastSeenMs: Long,
    val lastSeenLabel: String
)

data class AdminUserSummary(
    val uid: String,
    val fullName: String,
    val email: String,
    val authProvider: AuthProviderType,
    val clubName: String,
    val homeCity: String,
    val vehicleType: VehicleType,
    val vehicleDetail: String,
    val licensePlate: String,
    val passportNumber: String = "",
    val avatarPreset: AvatarPreset,
    val avatarPhotoUri: String? = null,
    val updatedAtLabel: String = "-"
)

data class AdminRoomOverview(
    val roomId: String,
    val roomTitle: String,
    val leaderUid: String,
    val destinationName: String,
    val status: String,
    val sosActive: Boolean,
    val sosSenderName: String,
    val offRouteToleranceMeters: Int,
    val maxStragglerDistanceMeters: Int,
    val createdAtLabel: String,
    val updatedAtMs: Long,
    val updatedAtLabel: String,
    val ownerPlanTier: PlanTier = PlanTier.FREE,
    val maxMembersAllowed: Int = SubscriptionPlanCatalog.FREE_ROOM_MAX_MEMBERS,
    val expiresAtMs: Long = 0L,
    val members: List<ConvoyMember> = emptyList()
)

data class RegisteredTourLeader(
    val id: String = "",
    val email: String = "",
    val label: String = "",
    val addedByUid: String = "",
    val createdAtLabel: String = "-",
    val createdAtMs: Long = 0L
)

enum class ManasikGuideType(val id: String, val label: String) {
    UMRAH("umrah", "Manasik Umroh"),
    HAJI("haji", "Manasik Haji")
}

enum class ManasikStepCategory(val label: String) {
    RUKUN("Rukun"),
    WAJIB("Wajib"),
    SUNNAH("Sunnah")
}

data class ManasikLandmark(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Int
)

data class ManasikStepItem(
    val id: String,
    val guideType: ManasikGuideType,
    val order: Int,
    val title: String,
    val category: ManasikStepCategory,
    val locationHint: String,
    val landmark: ManasikLandmark,
    val alternateLandmarks: List<ManasikLandmark> = emptyList(),
    val summary: String,
    val details: List<String>,
    val arabicText: String? = null,
    val transliteration: String? = null,
    val translation: String? = null
)

data class ManasikSimulationLocation(
    val id: String,
    val label: String,
    val latitude: Double,
    val longitude: Double
)

data class ManasikCheckInRecord(
    val stepId: String,
    val landmarkName: String,
    val checkedInAtLabel: String,
    val distanceMeters: Int,
    val latitude: Double,
    val longitude: Double
)

data class ManasikGuideProgress(
    val completedStepIds: List<String> = emptyList(),
    val checkInRecords: Map<String, ManasikCheckInRecord> = emptyMap(),
    val updatedAtMs: Long = 0L
)

data class ManasikProgressState(
    val umrah: ManasikGuideProgress = ManasikGuideProgress(),
    val haji: ManasikGuideProgress = ManasikGuideProgress()
)

data class RoomActivityItem(
    val id: String,
    val title: String,
    val timeLabel: String = "",
    val locationNote: String = "",
    val orderIndex: Int = 0,
    val createdByUid: String = "",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

data class RoomActivityMemberProgress(
    val uid: String,
    val memberName: String,
    val completedActivityIds: List<String> = emptyList(),
    val completedAtByActivity: Map<String, String> = emptyMap(),
    val updatedAtMs: Long = 0L
)

data class PriorityBroadcast(
    val isActive: Boolean = false,
    val id: String = "",
    val title: String = "",
    val message: String = "",
    val senderName: String = "",
    val atLabel: String = ""
)

enum class AssistantRoleId(val id: String, val label: String, val subtitle: String) {
    MUTAWWIF("mutawwif", "Mutawwif", "Bimbingan lengkap tata cara Umroh & Haji"),
    DOA_FAST("doa_fast", "Doa Cepat", "Bacaan niat, talbiyah, dan doa ringkas"),
    KOORDINATOR("koordinator", "Koordinator", "Titik kumpul, lansia & koordinasi rombongan");

    companion object {
        fun fromId(raw: String?): AssistantRoleId =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: MUTAWWIF
    }
}

data class AssistantChatMessage(
    val id: String,
    val role: String, // "user" | "model"
    val text: String,
    val timestampLabel: String,
    val roleId: AssistantRoleId = AssistantRoleId.MUTAWWIF,
    val modelName: String? = null
)

data class TourRoom(
    val roomId: String,
    val roomTitle: String,
    val roomPassword: String = "",
    val inviteLink: String,
    val createdAtLabel: String,
    val members: List<ConvoyMember>,
    val isSyncedRoom: Boolean = false,
    val leaderUid: String = "",
    val coLeaderUid: String = "",
    val actingLeaderUid: String = "",
    val coMutawwifUids: List<String> = emptyList(),
    val leaderTroubleActive: Boolean = false,
    val leaderTroubleReason: String = "",
    val ownerPlanTier: PlanTier = PlanTier.FREE,
    val maxMembersAllowed: Int = SubscriptionPlanCatalog.FREE_ROOM_MAX_MEMBERS,
    val memberCount: Int = members.size,
    val expiresAtMs: Long = 0L,
    val priorityBroadcast: PriorityBroadcast? = null
)

data class MissingPilgrimAlertState(
    val isTriggered: Boolean = false,
    val affectedMembers: List<ConvoyMember> = emptyList(),
    val thresholdSeconds: Int = 75,
    val staleSinceLabel: String = ""
)

data class FamilyLinkInfo(
    val inviteCode: String,
    val roomId: String,
    val roomTitle: String,
    val targetUid: String,
    val targetName: String,
    val targetVehicleDetail: String = "",
    val targetAvatarPreset: AvatarPreset = AvatarPreset.HELMET_TOURING,
    val destinationName: String = "",
    val active: Boolean = true,
    val claimedByUid: String = "",
    val claimedByName: String = "",
    val createdAtLabel: String = "Baru saja",
    val updatedAtLabel: String = "Baru saja"
)

data class FamilyGrantInfo(
    val familyUid: String,
    val inviteCode: String,
    val roomId: String,
    val targetUid: String,
    val targetName: String,
    val active: Boolean = true
)

data class FamilyMonitorSnapshot(
    val linkActive: Boolean = true,
    val roomStatus: String = "ACTIVE",
    val roomTitle: String = "Rombongan Umroh",
    val destinationName: String = "Tujuan Ziarah",
    val destinationAddress: String = "",
    val targetMember: ConvoyMember? = null,
    val routeConfig: ConvoyRouteConfig? = null,
    val activities: List<RoomActivityItem> = emptyList(),
    val completedActivityIds: List<String> = emptyList(),
    val completedTimes: Map<String, String> = emptyMap(),
    val lastSyncLabel: String = "Menghubungkan..."
)

data class RadioUiState(
    val isRadioOn: Boolean = false,
    val isTransmitter: Boolean = false,
    val isConnected: Boolean = false,
    val isTransmitterSpeaking: Boolean = false,
    val isRemoteTransmitting: Boolean = false,
    val isRemoteSpeaking: Boolean = false,
    val remoteTransmitterName: String = "",
    val listenerCount: Int = 0,
    val isReceivingAudio: Boolean = false,
    val statusMessage: String? = null
)

data class ConvoyUiState(
    val selectedRole: UserRole? = null,
    val vehicleProfile: VehicleProfile = VehicleProfile(),
    val activeRoom: TourRoom? = null,
    val joinInput: String = "",
    val joinPasswordInput: String = "",
    val joinError: String? = null,
    val selectedMemberId: String? = null,
    val isSimulationRunning: Boolean = true,
    val routeConfig: ConvoyRouteConfig = ConvoyRouteConfig(),
    val stragglerAlert: StragglerAlertState = StragglerAlertState(),
    val offRouteAlert: OffRouteAlertState = OffRouteAlertState(),
    val missingPilgrimAlert: MissingPilgrimAlertState = MissingPilgrimAlertState(),
    val sosState: SosEmergencyState = SosEmergencyState(),
    val messages: List<RoomMessage> = emptyList(),
    val isRecordingVoice: Boolean = false,
    val recordingSeconds: Int = 0,
    val playingMessageId: String? = null,
    val voiceStatusMessage: String? = null,
    val radioState: RadioUiState = RadioUiState(),
    val isPickingDestinationOnMap: Boolean = false,
    val isPickingCheckpointOnMap: Boolean = false,
    val pendingCheckpointName: String = "",
    val isOffRouteSimActive: Boolean = false,
    val isStragglerSimActive: Boolean = false,
    val isLeaderTroubleSimActive: Boolean = false,
    val isMissingPilgrimSimActive: Boolean = false,
    val tripHistory: List<TripHistoryRecord> = emptyList(),
    val selectedTripId: String? = null,
    val lastCompletedTrip: TripHistoryRecord? = null,
    val gpsStatus: GpsTrackingStatus = GpsTrackingStatus.IDLE,
    val gpsAccuracyMeters: Int = 20,
    val userGpsLat: Double? = null,
    val userGpsLng: Double? = null,
    val batterySaverMode: Boolean = false,
    val isNetworkOnline: Boolean = true,
    val offlineQueueCount: Int = 0,
    val dismissedBroadcastId: String? = null,
    val manasikChatRole: AssistantRoleId = AssistantRoleId.MUTAWWIF,
    val manasikChatMessages: List<AssistantChatMessage> = emptyList(),
    val isSendingManasikChat: Boolean = false,
    val manasikChatError: String? = null,
    val isCloudSyncConnected: Boolean = false,
    val isLoggedIn: Boolean = false,
    val authUserName: String = "",
    val authUserEmail: String = "",
    val authProvider: AuthProviderType = AuthProviderType.LOCAL,
    val isGuestMode: Boolean = false,
    val isAuthLoading: Boolean = false,
    val authError: String? = null,
    val authInfoMessage: String? = null,
    val showGoogleBrowserFallback: Boolean = false,
    val showOwnerDevPreviewFallback: Boolean = false,
    val isVerifiedAdmin: Boolean = false,
    val isSavingProfile: Boolean = false,
    val profileSyncMessage: String? = null,
    val globalConfig: GlobalAppConfig = GlobalAppConfig(),
    val adminPresenceList: List<UserPresenceInfo> = emptyList(),
    val adminRooms: List<AdminRoomOverview> = emptyList(),
    val adminUsers: List<AdminUserSummary> = emptyList(),
    val isAdminMonitoringLoading: Boolean = false,
    val adminMonitorError: String? = null,
    val isSavingGlobalConfig: Boolean = false,
    val globalConfigFeedback: String? = null,
    val isRegisteredTourLeader: Boolean = false,
    val adminTourLeaders: List<RegisteredTourLeader> = emptyList(),
    val isSavingTourLeader: Boolean = false,
    val tourLeaderFeedback: String? = null,
    val pendingInviteRoomId: String? = null,
    val pendingFamilyInviteCode: String = "",
    val myFamilyLink: FamilyLinkInfo? = null,
    val isGeneratingFamilyLink: Boolean = false,
    val familyLinkError: String? = null,
    val familyGrant: FamilyGrantInfo? = null,
    val familyMonitorSnapshot: FamilyMonitorSnapshot? = null,
    val familyMonitorError: String? = null,
    val roomSetupError: String? = null,
    val isCreatingRoom: Boolean = false,
    val isJoiningRoom: Boolean = false,
    val pendingAutoFinishTripId: String? = null,
    val autoFinishedTripNotice: String? = null,
    val manasikProgress: ManasikProgressState = ManasikProgressState(),
    val draftRoomActivities: List<RoomActivityItem> = emptyList(),
    val roomActivities: List<RoomActivityItem> = emptyList(),
    val roomActivityProgress: Map<String, RoomActivityMemberProgress> = emptyMap(),
    val activeWebBaseUrl: String = "https://safar-tracking.ai.studio",
    val mySubscription: UserSubscription? = null,
    val monthlyRoomUsage: RoomCreationUsage? = null,
    val effectivePlanTier: PlanTier = PlanTier.FREE,
    val activeRoomExpiryEval: RoomExpiryEvaluation = RoomExpiryEvaluation(),
    val activeUpgradeWarningMsg: String? = null,
    val aiQuestionsUsedToday: Int = 0,
    val showUpgradePlansModal: Boolean = false,
    val upgradeModalReason: String? = null,
    val adminSubscriptionsByUid: Map<String, UserSubscription> = emptyMap(),
    val isSavingAdminSubscriptionUid: String? = null,
    val activeFloatingNotification: InAppAlertNotification? = null,
    val activePopupNotification: InAppAlertNotification? = null,
    val isChatSheetOpen: Boolean = false,
    val pendingOpenChatFromAlert: Boolean = false,
    val pendingOpenLiveMapFromAlert: Boolean = false,
    val isBackgroundServiceActive: Boolean = false,
    val isBatteryOptimizationIgnored: Boolean = false
) {
    val isFamilyAccount: Boolean
        get() = familyGrant?.active == true

    val planEntitlements: PlanEntitlements
        get() = SubscriptionPlanCatalog.entitlements(effectivePlanTier)

    val monthlyRoomsCreated: Int
        get() = monthlyRoomUsage?.roomsCreatedCount ?: 0
}

enum class AlertNotificationType(val label: String) {
    CHAT("Chat Grup Rombongan"),
    BROADCAST("Broadcast Mutawwif"),
    ADMIN_ANNOUNCEMENT("Pengumuman Global Admin")
}

data class InAppAlertNotification(
    val id: String,
    val type: AlertNotificationType,
    val title: String,
    val senderLabel: String,
    val body: String,
    val timeLabel: String,
    val roomId: String = "",
    val broadcastId: String = ""
)


