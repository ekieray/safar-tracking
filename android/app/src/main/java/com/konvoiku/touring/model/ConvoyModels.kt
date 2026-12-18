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
    val batteryPercent: Int? = null,
    val batterySaver: Boolean = false,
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
    val hideStore: Boolean = false,
    val hideUmrahBooking: Boolean = false,
    val hideManasikGuide: Boolean = false,
    val hidePrayerGuide: Boolean = false,
    val hideManasikAssistant: Boolean = false,
    val hideTripHistory: Boolean = false,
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

enum class StaffAccessRole(val id: String, val label: String) {
    MUTAWWIF("MUTAWWIF", "Mutawwif / Ketua Rombongan"),
    ADMIN_TRAVEL("ADMIN_TRAVEL", "Admin Travel"),
    CO_SUPER_ADMIN("CO_SUPER_ADMIN", "Co Super Admin");

    companion object {
        fun fromId(raw: String?): StaffAccessRole =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: MUTAWWIF
    }
}

enum class ResolvedStaffRole(val id: String, val label: String) {
    SUPER_ADMIN("SUPER_ADMIN", "Super Admin Utama"),
    CO_SUPER_ADMIN("CO_SUPER_ADMIN", "Co Super Admin"),
    ADMIN_TRAVEL("ADMIN_TRAVEL", "Admin Travel"),
    MUTAWWIF("MUTAWWIF", "Mutawwif / Ketua Rombongan"),
    MEMBER("MEMBER", "Jamaah")
}

data class AdminTravelPermissions(
    val umrahBookings: Boolean = false,
    val umrahPackages: Boolean = false,
    val storeOrders: Boolean = false,
    val storeCatalog: Boolean = false,
    val convoyMonitor: Boolean = false,
    val featureVisibility: Boolean = false,
    val canCreateRooms: Boolean = false
) {
    fun activeCount(): Int = listOf(
        umrahBookings,
        umrahPackages,
        storeOrders,
        storeCatalog,
        convoyMonitor,
        featureVisibility,
        canCreateRooms
    ).count { it }

    fun hasPerm(key: String): Boolean = when (key) {
        "umrahBookings" -> umrahBookings
        "umrahPackages" -> umrahPackages
        "storeOrders" -> storeOrders
        "storeCatalog" -> storeCatalog
        "convoyMonitor" -> convoyMonitor
        "featureVisibility" -> featureVisibility
        "canCreateRooms" -> canCreateRooms
        else -> false
    }

    companion object {
        val FULL = AdminTravelPermissions(
            umrahBookings = true,
            umrahPackages = true,
            storeOrders = true,
            storeCatalog = true,
            convoyMonitor = true,
            featureVisibility = true,
            canCreateRooms = true
        )
        val EMPTY = AdminTravelPermissions()
        val DEFAULT_TRAVEL = AdminTravelPermissions(
            umrahBookings = true,
            umrahPackages = true,
            storeOrders = true,
            storeCatalog = true,
            convoyMonitor = false,
            featureVisibility = false,
            canCreateRooms = false
        )
    }
}

data class StaffAccessEntry(
    val id: String = "",
    val email: String = "",
    val label: String = "",
    val role: StaffAccessRole = StaffAccessRole.MUTAWWIF,
    val permissions: AdminTravelPermissions = AdminTravelPermissions.EMPTY,
    val active: Boolean = true,
    val addedByUid: String = "",
    val createdAtLabel: String = "-",
    val createdAtMs: Long = 0L,
    val updatedAtLabel: String = "-",
    val isLegacyTourLeader: Boolean = false
)

data class MyStaffAccessState(
    val role: ResolvedStaffRole = ResolvedStaffRole.MEMBER,
    val active: Boolean = false,
    val label: String = "",
    val permissions: AdminTravelPermissions = AdminTravelPermissions.EMPTY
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
    val isPrimarySuperAdmin: Boolean = false,
    val myStaffAccess: MyStaffAccessState = MyStaffAccessState(),
    val adminStaffList: List<StaffAccessEntry> = emptyList(),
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
    val isBatteryOptimizationIgnored: Boolean = false,
    val storeProducts: List<StoreProduct> = emptyList(),
    val storeProductsLoaded: Boolean = false,
    val storeDiscounts: List<StoreDiscount> = emptyList(),
    val storeSettings: StoreSettings = StoreSettings(),
    val myStoreOrders: List<StoreOrder> = emptyList(),
    val adminStoreOrders: List<StoreOrder> = emptyList(),
    val storeCart: List<StoreCartItem> = emptyList(),
    val storeAppliedPromoCode: String = "",
    val isStoreBusy: Boolean = false,
    val storeFeedback: String? = null,
    val storeError: String? = null,
    val umrahPackages: List<UmrahPackage> = emptyList(),
    val umrahPackagesLoaded: Boolean = false,
    val myUmrahBookings: List<UmrahBooking> = emptyList(),
    val adminUmrahBookings: List<UmrahBooking> = emptyList(),
    val isUmrahBusy: Boolean = false,
    val umrahFeedback: String? = null,
    val umrahError: String? = null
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

enum class StoreCategory(val id: String, val label: String) {
    PERLENGKAPAN("PERLENGKAPAN", "Perlengkapan"),
    OLEH_OLEH("OLEH_OLEH", "Oleh-Oleh"),
    ROAMING("ROAMING", "Kuota Roaming");

    companion object {
        fun fromId(raw: String?): StoreCategory =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: PERLENGKAPAN
    }
}

enum class StoreProductType(val id: String) {
    PHYSICAL("PHYSICAL"),
    DIGITAL_ROAMING("DIGITAL_ROAMING");

    companion object {
        fun fromId(raw: String?): StoreProductType =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: PHYSICAL
    }
}

enum class StoreDiscountType(val id: String) {
    PERCENT("PERCENT"),
    FIXED("FIXED");

    companion object {
        fun fromId(raw: String?): StoreDiscountType =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: PERCENT
    }
}

enum class StoreOrderStatus(val id: String, val label: String) {
    PENDING_PAYMENT("PENDING_PAYMENT", "Menunggu Pembayaran"),
    PAID("PAID", "Sudah Dibayar"),
    PROCESSING("PROCESSING", "Sedang Diproses"),
    SHIPPED("SHIPPED", "Dalam Pengiriman"),
    ACTIVATED("ACTIVATED", "Roaming Aktif"),
    COMPLETED("COMPLETED", "Selesai"),
    CANCELED("CANCELED", "Dibatalkan");

    companion object {
        fun fromId(raw: String?): StoreOrderStatus =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: PENDING_PAYMENT
    }
}

enum class StoreShippingCourier(val id: String, val label: String) {
    JNE("JNE", "JNE Reguler / YES"),
    JNT("JNT", "J&T Express"),
    SICEPAT("SICEPAT", "SiCepat HALU"),
    HARAMAIN_CARGO("HARAMAIN_CARGO", "Kargo Hotel Haramain");

    fun rateFrom(settings: StoreSettings): Long = when (this) {
        JNE -> settings.jneRateIdr
        JNT -> settings.jntRateIdr
        SICEPAT -> settings.sicepatRateIdr
        HARAMAIN_CARGO -> settings.haramainCargoRateIdr
    }
}

data class StoreProduct(
    val id: String = "",
    val sku: String = "",
    val title: String = "",
    val subtitle: String = "",
    val description: String = "",
    val category: StoreCategory = StoreCategory.PERLENGKAPAN,
    val productType: StoreProductType = StoreProductType.PHYSICAL,
    val priceIdr: Long = 0L,
    val compareAtPriceIdr: Long = 0L,
    val discountPercent: Int = 0,
    val stock: Int = 0,
    val weightGrams: Int = 0,
    val imageKey: String = "ihram",
    val imageUrl: String = "",
    val countryCode: String = "",
    val countryName: String = "",
    val quotaLabel: String = "",
    val validityDays: Int = 0,
    val operatorNames: String = "",
    val roamingType: String = "",
    val variantOptions: List<String> = emptyList(),
    val isFeatured: Boolean = false,
    val active: Boolean = true,
    val updatedAtMs: Long = 0L
)

data class StoreDiscount(
    val id: String = "",
    val code: String = "",
    val title: String = "",
    val discountType: StoreDiscountType = StoreDiscountType.PERCENT,
    val discountValue: Long = 10L,
    val minSubtotalIdr: Long = 0L,
    val maxDiscountIdr: Long = 0L,
    val appliesToCategory: String = "ALL",
    val validUntilMs: Long = 0L,
    val usageLimit: Int = 500,
    val active: Boolean = true
)

data class StoreOrderItem(
    val productId: String = "",
    val sku: String = "",
    val title: String = "",
    val category: StoreCategory = StoreCategory.PERLENGKAPAN,
    val productType: StoreProductType = StoreProductType.PHYSICAL,
    val selectedVariant: String = "",
    val quantity: Int = 1,
    val unitPriceIdr: Long = 0L,
    val lineTotalIdr: Long = 0L,
    val countryName: String = "",
    val quotaLabel: String = "",
    val validityDays: Int = 0
)

data class StoreOrder(
    val id: String = "",
    val orderCode: String = "",
    val buyerUid: String = "",
    val buyerName: String = "",
    val buyerEmail: String = "",
    val buyerPhone: String = "",
    val orderType: String = "PHYSICAL",
    val items: List<StoreOrderItem> = emptyList(),
    val subtotalIdr: Long = 0L,
    val discountCode: String = "",
    val discountAmountIdr: Long = 0L,
    val shippingCostIdr: Long = 0L,
    val totalIdr: Long = 0L,
    val shippingCourier: String = "",
    val shippingAddress: String = "",
    val trackingNumber: String = "",
    val roamingTargetNumber: String = "",
    val roamingActivationCode: String = "",
    val roamingActivationNote: String = "",
    val paymentMethod: String = "",
    val paymentProofNote: String = "",
    val buyerNote: String = "",
    val adminNotes: String = "",
    val orderStatus: StoreOrderStatus = StoreOrderStatus.PENDING_PAYMENT,
    val createdAtMs: Long = 0L,
    val createdAtLabel: String = "Baru saja"
)

data class StoreSettings(
    val settingId: String = "config",
    val storeOpen: Boolean = true,
    val storeHeadline: String = "Perlengkapan Ibadah, Oleh-Oleh Tanah Suci & Kuota Roaming 5G",
    val whatsappContact: String = "6281234567890",
    val paymentInstructions: String = "Transfer BSI 7123456789 a.n. Safar Tracking Nusantara atau QRIS SafarPay. Cantumkan Kode Pesanan pada berita transfer.",
    val freeShippingThresholdIdr: Long = 500_000L,
    val jneRateIdr: Long = 22_000L,
    val jntRateIdr: Long = 20_000L,
    val sicepatRateIdr: Long = 19_000L,
    val haramainCargoRateIdr: Long = 85_000L,
    val roamingInstantFeeIdr: Long = 0L
)

data class StoreCartItem(
    val product: StoreProduct,
    val selectedVariant: String,
    val quantity: Int
)

data class PromoEvaluationResult(
    val valid: Boolean = false,
    val discountAmountIdr: Long = 0L,
    val message: String = ""
)

object StoreStarterCatalog {
    fun formatIdr(amount: Long): String {
        val safe = amount.coerceAtLeast(0L)
        val formatted = java.text.NumberFormat.getInstance(Locale("id", "ID")).format(safe)
        return "Rp $formatted"
    }

    fun evaluatePromoDiscount(
        cartItems: List<StoreCartItem>,
        discount: StoreDiscount?,
        nowMs: Long = System.currentTimeMillis()
    ): PromoEvaluationResult {
        if (discount == null) return PromoEvaluationResult(false, 0L, "Kode promo tidak ditemukan.")
        if (!discount.active) return PromoEvaluationResult(false, 0L, "Kode promo sedang nonaktif.")
        if (discount.validUntilMs > 0L && nowMs > discount.validUntilMs) {
            return PromoEvaluationResult(false, 0L, "Masa berlaku kode promo sudah habis.")
        }
        val eligibleSubtotal = cartItems.sumOf { item ->
            if (discount.appliesToCategory == "ALL" || item.product.category.id == discount.appliesToCategory) {
                item.product.priceIdr * item.quantity
            } else {
                0L
            }
        }
        if (eligibleSubtotal <= 0L) {
            return PromoEvaluationResult(
                false,
                0L,
                "Promo ${discount.code} khusus kategori ${discount.appliesToCategory}."
            )
        }
        if (eligibleSubtotal < discount.minSubtotalIdr) {
            return PromoEvaluationResult(
                false,
                0L,
                "Minimal belanja promo ${formatIdr(discount.minSubtotalIdr)}."
            )
        }
        val rawAmount = if (discount.discountType == StoreDiscountType.PERCENT) {
            val pct = ((eligibleSubtotal * discount.discountValue) / 100.0).roundToInt().toLong()
            if (discount.maxDiscountIdr > 0L) pct.coerceAtMost(discount.maxDiscountIdr) else pct
        } else {
            discount.discountValue.coerceAtMost(eligibleSubtotal)
        }
        return PromoEvaluationResult(
            valid = rawAmount > 0L,
            discountAmountIdr = rawAmount.coerceAtLeast(0L),
            message = "Promo ${discount.code} diterapkan (-${formatIdr(rawAmount)})."
        )
    }

    fun starterProducts(): List<StoreProduct> = listOf(
        StoreProduct(
            id = "prod-ihram-katun",
            sku = "SFR-IHR-01",
            title = "Kain Ihram Katun Premium + Sabuk Taktis",
            subtitle = "Katun tenun 100% breathable untuk Makkah & Madinah",
            description = "Set lengkap 2 helai kain ihram katun tenun adem (115x225 cm) tidak menerawang, dilengkapi sabuk berkantong paspor.",
            category = StoreCategory.PERLENGKAPAN,
            productType = StoreProductType.PHYSICAL,
            priceIdr = 245_000L,
            compareAtPriceIdr = 295_000L,
            discountPercent = 17,
            stock = 48,
            weightGrams = 1150,
            imageKey = "ihram",
            variantOptions = listOf("Standar M-L", "Jumbo XL-XXL", "Paket + Pouch Sandal"),
            isFeatured = true,
            active = true
        ),
        StoreProduct(
            id = "prod-mukena-sajadah",
            sku = "SFR-MKN-02",
            title = "Set Mukena Travel Silk & Sajadah Haramain",
            subtitle = "Ringkas masuk tas kabin · Motif tenun zamrud",
            description = "Mukena parasut silk lembut anti-kusut dalam pouch mini plus sajadah beludru Turki alas anti-slip.",
            category = StoreCategory.PERLENGKAPAN,
            productType = StoreProductType.PHYSICAL,
            priceIdr = 185_000L,
            compareAtPriceIdr = 225_000L,
            discountPercent = 18,
            stock = 65,
            weightGrams = 520,
            imageKey = "sajadah",
            variantOptions = listOf("Emerald Sage", "Putih Gading", "Mocca Sand"),
            isFeatured = true,
            active = true
        ),
        StoreProduct(
            id = "prod-tas-paspor",
            sku = "SFR-TAS-03",
            title = "Tas Paspor Anti-RFID & Kantong Sandal",
            subtitle = "Pelindung paspor, kartu nusuk & sandal masjid",
            description = "Dompet leher anti-RFID untuk paspor, riyal & HP plus kantong serut anti-air untuk sandal di Masjidil Haram.",
            category = StoreCategory.PERLENGKAPAN,
            productType = StoreProductType.PHYSICAL,
            priceIdr = 125_000L,
            compareAtPriceIdr = 150_000L,
            discountPercent = 17,
            stock = 90,
            weightGrams = 260,
            imageKey = "roaming",
            variantOptions = listOf("Hijau Zamrud", "Hitam Matte"),
            isFeatured = false,
            active = true
        ),
        StoreProduct(
            id = "prod-kit-manasik",
            sku = "SFR-MNK-04",
            title = "Paket Perlengkapan Manasik Hemat (6-in-1)",
            subtitle = "Botol spray wudhu, buku doa gantung, kacamata & kaoskaki",
            description = "Perlengkapan harian jamaah umroh & haji siap pakai selama di Tanah Suci.",
            category = StoreCategory.PERLENGKAPAN,
            productType = StoreProductType.PHYSICAL,
            priceIdr = 95_000L,
            compareAtPriceIdr = 120_000L,
            discountPercent = 21,
            stock = 120,
            weightGrams = 350,
            imageKey = "ihram",
            variantOptions = listOf("Paket Pria", "Paket Wanita"),
            isFeatured = false,
            active = true
        ),
        StoreProduct(
            id = "prod-ajwa-aliyah",
            sku = "SFR-AJW-01",
            title = "Kurma Ajwa Aliyah Madinah Box VIP 1 Kg",
            subtitle = "Panen segar Aliyah Madinah · Kemasan kaleng eksklusif",
            description = "Kurma Ajwa Aliyah Grade VIP dari kebun Madinah, daging buah lembut manis alami dalam kotak hadiah mewah.",
            category = StoreCategory.OLEH_OLEH,
            productType = StoreProductType.PHYSICAL,
            priceIdr = 285_000L,
            compareAtPriceIdr = 340_000L,
            discountPercent = 16,
            stock = 55,
            weightGrams = 1100,
            imageKey = "ajwa",
            variantOptions = listOf("Box 1 Kg VIP", "Box 500 Gram"),
            isFeatured = true,
            active = true
        ),
        StoreProduct(
            id = "prod-paket-oleh-barokah",
            sku = "SFR-OLH-02",
            title = "Paket Oleh-Oleh Haji & Umroh Barokah (10 Box)",
            subtitle = "Zamzam 80ml, kurma, kismis, kacang arab & tasbih",
            description = "Paket siap bagikan untuk kerabat dan tetangga sepulang dari Tanah Suci dengan air Zamzam bersegel resmi.",
            category = StoreCategory.OLEH_OLEH,
            productType = StoreProductType.PHYSICAL,
            priceIdr = 175_000L,
            compareAtPriceIdr = 210_000L,
            discountPercent = 17,
            stock = 80,
            weightGrams = 1800,
            imageKey = "ajwa",
            variantOptions = listOf("Isi 10 Box", "Isi 20 Box"),
            isFeatured = true,
            active = true
        ),
        StoreProduct(
            id = "prod-parfum-raudhah",
            sku = "SFR-PRF-03",
            title = "Parfum Non-Alkohol Kiswah & Raudhah (2x12ml)",
            subtitle = "Wangi murni tahan lama · Aman dibawa ibadah",
            description = "Aroma karpet Raudhah Masjid Nabawi dan Kiswah Ka'bah dalam botol roll-on bebas alkohol 100%.",
            category = StoreCategory.OLEH_OLEH,
            productType = StoreProductType.PHYSICAL,
            priceIdr = 110_000L,
            compareAtPriceIdr = 135_000L,
            discountPercent = 19,
            stock = 72,
            weightGrams = 180,
            imageKey = "sajadah",
            variantOptions = listOf("Kiswah + Raudhah", "Oud Makkah + Kasturi"),
            isFeatured = false,
            active = true
        ),
        StoreProduct(
            id = "prod-roam-saudi-15d",
            sku = "SFR-RM-SA15",
            title = "Kuota Roaming Arab Saudi Umroh 15 Hari · 20 GB",
            subtitle = "5G STC / Mobily / Zain · Aktif instan di Makkah & Madinah",
            description = "Paket internet khusus jamaah umroh tanpa perlu ganti kartu (eSIM QR instan atau Inject nomor RI).",
            category = StoreCategory.ROAMING,
            productType = StoreProductType.DIGITAL_ROAMING,
            priceIdr = 249_000L,
            compareAtPriceIdr = 299_000L,
            discountPercent = 17,
            stock = 500,
            imageKey = "roaming",
            countryCode = "SA",
            countryName = "Arab Saudi (Makkah & Madinah)",
            quotaLabel = "20 GB 5G",
            validityDays = 15,
            operatorNames = "STC · Mobily · Zain KSA",
            roamingType = "ESIM",
            variantOptions = listOf("eSIM QR Instan", "Inject Telkomsel/XL/Indosat"),
            isFeatured = true,
            active = true
        ),
        StoreProduct(
            id = "prod-roam-saudi-30d",
            sku = "SFR-RM-SA30",
            title = "Kuota Roaming Arab Saudi Haji 30 Hari · 45 GB",
            subtitle = "Prioritas 5G Makkah, Madinah, Mina & Arafah",
            description = "Dirancang untuk musim haji & umroh panjang 30 hari penuh kapasitas 45 GB berkecepatan tinggi.",
            category = StoreCategory.ROAMING,
            productType = StoreProductType.DIGITAL_ROAMING,
            priceIdr = 459_000L,
            compareAtPriceIdr = 520_000L,
            discountPercent = 12,
            stock = 300,
            imageKey = "roaming",
            countryCode = "SA",
            countryName = "Arab Saudi (Haji & Ziarah)",
            quotaLabel = "45 GB + Bonus Call",
            validityDays = 30,
            operatorNames = "STC 5G · Mobily · Zain",
            roamingType = "ESIM",
            variantOptions = listOf("eSIM QR Instan", "Inject Roaming Nomor Asal"),
            isFeatured = true,
            active = true
        ),
        StoreProduct(
            id = "prod-roam-uae-qatar",
            sku = "SFR-RM-AE10",
            title = "Kuota Roaming UEA & Qatar Transit 10 Hari · 12 GB",
            subtitle = "Liputan Dubai, Abu Dhabi & Doha tanpa biaya mahal",
            description = "Paket ideal untuk penerbangan transit Emirates, Etihad, atau Qatar Airways.",
            category = StoreCategory.ROAMING,
            productType = StoreProductType.DIGITAL_ROAMING,
            priceIdr = 195_000L,
            compareAtPriceIdr = 235_000L,
            discountPercent = 17,
            stock = 250,
            imageKey = "roaming",
            countryCode = "AE",
            countryName = "UEA, Qatar & Oman",
            quotaLabel = "12 GB 5G",
            validityDays = 10,
            operatorNames = "Etisalat · du · Ooredoo",
            roamingType = "ESIM",
            variantOptions = listOf("eSIM QR Instan", "Inject Paket Roaming"),
            isFeatured = false,
            active = true
        ),
        StoreProduct(
            id = "prod-roam-turki-saudi",
            sku = "SFR-RM-TR15",
            title = "Kuota Roaming Umroh Plus Turki 15 Hari · 25 GB",
            subtitle = "Aktif di Arab Saudi + Istanbul, Cappadocia & Bursa",
            description = "1 eSIM dual-region khusus paket Umroh Plus Turki tanpa perlu ganti kartu di bandara.",
            category = StoreCategory.ROAMING,
            productType = StoreProductType.DIGITAL_ROAMING,
            priceIdr = 349_000L,
            compareAtPriceIdr = 410_000L,
            discountPercent = 15,
            stock = 200,
            imageKey = "roaming",
            countryCode = "TR",
            countryName = "Turki & Arab Saudi",
            quotaLabel = "25 GB Dual Region",
            validityDays = 15,
            operatorNames = "Turkcell · Vodafone TR · STC",
            roamingType = "ESIM",
            variantOptions = listOf("eSIM QR Instan", "SIM Fisik Kirim Rumah"),
            isFeatured = true,
            active = true
        ),
        StoreProduct(
            id = "prod-roam-my-sg",
            sku = "SFR-RM-MY07",
            title = "Kuota Roaming Malaysia & Singapura 7 Hari · 10 GB",
            subtitle = "Paket hemat transit KLIA / Changi & perjalanan Asia",
            description = "Koneksi 4G/5G stabil di Malaysia dan Singapura selama 7 hari penuh.",
            category = StoreCategory.ROAMING,
            productType = StoreProductType.DIGITAL_ROAMING,
            priceIdr = 115_000L,
            compareAtPriceIdr = 145_000L,
            discountPercent = 21,
            stock = 400,
            imageKey = "roaming",
            countryCode = "MY",
            countryName = "Malaysia & Singapura",
            quotaLabel = "10 GB 5G",
            validityDays = 7,
            operatorNames = "CelcomDigi · Maxis · Singtel",
            roamingType = "ESIM",
            variantOptions = listOf("eSIM QR Instan", "Inject Paket Roaming"),
            isFeatured = false,
            active = true
        ),
        StoreProduct(
            id = "prod-roam-mesir",
            sku = "SFR-RM-EG10",
            title = "Kuota Roaming Mesir & Ziarah 10 Hari · 15 GB",
            subtitle = "Liputan Kairo, Alexandria & Sinai",
            description = "Paket internet khusus rombongan Umroh Plus Mesir dan ziarah sejarah Islam.",
            category = StoreCategory.ROAMING,
            productType = StoreProductType.DIGITAL_ROAMING,
            priceIdr = 225_000L,
            compareAtPriceIdr = 270_000L,
            discountPercent = 17,
            stock = 180,
            imageKey = "roaming",
            countryCode = "EG",
            countryName = "Mesir (Kairo & Sinai)",
            quotaLabel = "15 GB 4G/5G",
            validityDays = 10,
            operatorNames = "Orange Egypt · Vodafone EG",
            roamingType = "ESIM",
            variantOptions = listOf("eSIM QR Instan", "Inject Paket Roaming"),
            isFeatured = false,
            active = true
        ),
        StoreProduct(
            id = "prod-roam-global",
            sku = "SFR-RM-GL30",
            title = "Global Roaming Pass 120+ Negara 30 Hari · 20 GB",
            subtitle = "Timur Tengah, Eropa, Asia, Amerika & Australia",
            description = "Satu eSIM untuk seluruh rute perjalanan internasional dalam 1 paket aktif 30 hari.",
            category = StoreCategory.ROAMING,
            productType = StoreProductType.DIGITAL_ROAMING,
            priceIdr = 549_000L,
            compareAtPriceIdr = 650_000L,
            discountPercent = 16,
            stock = 150,
            imageKey = "roaming",
            countryCode = "GL",
            countryName = "Global 120+ Negara",
            quotaLabel = "20 GB Worldwide",
            validityDays = 30,
            operatorNames = "Multi-Carrier Tier-1 Global",
            roamingType = "ESIM",
            variantOptions = listOf("eSIM QR Instan", "SIM Fisik Global"),
            isFeatured = true,
            active = true
        )
    )

    fun starterDiscounts(nowMs: Long = System.currentTimeMillis()): List<StoreDiscount> = listOf(
        StoreDiscount(
            id = "UMROH10",
            code = "UMROH10",
            title = "Diskon 10% Semua Perlengkapan & Oleh-Oleh",
            discountType = StoreDiscountType.PERCENT,
            discountValue = 10L,
            minSubtotalIdr = 150_000L,
            maxDiscountIdr = 60_000L,
            appliesToCategory = "ALL",
            validUntilMs = nowMs + 180L * 24L * 3_600_000L,
            usageLimit = 1000,
            active = true
        ),
        StoreDiscount(
            id = "ROAMING25",
            code = "ROAMING25",
            title = "Potongan Rp 25.000 Paket Kuota Roaming",
            discountType = StoreDiscountType.FIXED,
            discountValue = 25_000L,
            minSubtotalIdr = 150_000L,
            maxDiscountIdr = 25_000L,
            appliesToCategory = "ROAMING",
            validUntilMs = nowMs + 180L * 24L * 3_600_000L,
            usageLimit = 1000,
            active = true
        ),
        StoreDiscount(
            id = "SAFARMABRUR",
            code = "SAFARMABRUR",
            title = "Voucher Hemat Rp 35.000 Min. Belanja 300rb",
            discountType = StoreDiscountType.FIXED,
            discountValue = 35_000L,
            minSubtotalIdr = 300_000L,
            maxDiscountIdr = 35_000L,
            appliesToCategory = "ALL",
            validUntilMs = nowMs + 180L * 24L * 3_600_000L,
            usageLimit = 500,
            active = true
        )
    )
}

enum class UmrahPackageType(val id: String, val label: String) {
    REGULER("REGULER", "Umroh Reguler"),
    PLUS_WISATA("PLUS_WISATA", "Umroh Plus Wisata"),
    VIP_RAMADHAN("VIP_RAMADHAN", "Umroh VIP"),
    PRIVATE_KELUARGA("PRIVATE_KELUARGA", "Private Keluarga"),
    HAJI_KHUSUS("HAJI_KHUSUS", "Haji Khusus");

    companion object {
        fun fromId(raw: String?): UmrahPackageType =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: REGULER
    }
}

enum class UmrahRoomType(val id: String, val label: String) {
    QUAD("QUAD", "Sekamar Ber-4 (Quad)"),
    TRIPLE("TRIPLE", "Sekamar Ber-3 (Triple)"),
    DOUBLE("DOUBLE", "Sekamar Ber-2 (Double)");

    companion object {
        fun fromId(raw: String?): UmrahRoomType =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: QUAD
    }
}

enum class UmrahInstallmentPlanType(val id: String, val label: String) {
    FULL("FULL", "Bayar Lunas"),
    DP_CICILAN("DP_CICILAN", "DP + Cicilan");

    companion object {
        fun fromId(raw: String?): UmrahInstallmentPlanType =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: DP_CICILAN
    }
}

enum class UmrahPaymentStatus(val id: String, val label: String) {
    UNPAID("UNPAID", "Belum Bayar"),
    PENDING_VERIFICATION("PENDING_VERIFICATION", "Menunggu Verifikasi"),
    DP_PAID("DP_PAID", "DP Terverifikasi"),
    INSTALLMENT("INSTALLMENT", "Cicilan Berjalan"),
    PAID_FULL("PAID_FULL", "Lunas 100%"),
    CANCELED("CANCELED", "Dibatalkan");

    companion object {
        fun fromId(raw: String?): UmrahPaymentStatus =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: UNPAID
    }
}

enum class UmrahBookingStatus(val id: String, val label: String) {
    BOOKED("BOOKED", "Terdaftar"),
    WAITING_DOCS("WAITING_DOCS", "Kelengkapan Syarat"),
    READY_TO_DEPART("READY_TO_DEPART", "Siap Berangkat"),
    DEPARTED("DEPARTED", "Sedang Beribadah"),
    COMPLETED("COMPLETED", "Selesai"),
    CANCELED("CANCELED", "Dibatalkan");

    companion object {
        fun fromId(raw: String?): UmrahBookingStatus =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: BOOKED
    }
}

enum class UmrahDocItemStatus(val id: String, val label: String) {
    MISSING("MISSING", "Belum Lengkap"),
    SUBMITTED("SUBMITTED", "Menunggu Cek"),
    VERIFIED("VERIFIED", "Terverifikasi"),
    ISSUE("ISSUE", "Perlu Perbaikan");

    companion object {
        fun fromId(raw: String?): UmrahDocItemStatus =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: MISSING
    }
}

enum class UmrahVisaStatus(val id: String, val label: String) {
    NOT_APPLIED("NOT_APPLIED", "Belum Diajukan"),
    PROCESSING("PROCESSING", "Proses Kedutaan"),
    ISSUED("ISSUED", "Visa Terbit"),
    REJECTED("REJECTED", "Perlu Revisi");

    companion object {
        fun fromId(raw: String?): UmrahVisaStatus =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: NOT_APPLIED
    }
}

enum class UmrahTicketStatus(val id: String, val label: String) {
    NOT_ISSUED("NOT_ISSUED", "Belum Terbit"),
    BOOKED_PNR("BOOKED_PNR", "Booking PNR"),
    ISSUED("ISSUED", "Tiket Terbit");

    companion object {
        fun fromId(raw: String?): UmrahTicketStatus =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: NOT_ISSUED
    }
}

data class UmrahPackage(
    val id: String = "",
    val code: String = "",
    val title: String = "",
    val packageType: UmrahPackageType = UmrahPackageType.REGULER,
    val durationDays: Int = 9,
    val airlineName: String = "",
    val departureCity: String = "",
    val departureAirport: String = "",
    val departureDateLabel: String = "",
    val returnDateLabel: String = "",
    val gatheringTimeLabel: String = "",
    val kloterCode: String = "",
    val linkedRoomId: String = "",
    val hotelMakkah: String = "",
    val hotelMadinah: String = "",
    val mutawwifName: String = "",
    val priceQuadIdr: Long = 0L,
    val priceTripleIdr: Long = 0L,
    val priceDoubleIdr: Long = 0L,
    val minDpIdr: Long = 5_000_000L,
    val installmentMonthsMax: Int = 6,
    val quotaTotal: Int = 45,
    val quotaRemaining: Int = 18,
    val highlights: List<String> = emptyList(),
    val isFeatured: Boolean = false,
    val active: Boolean = true
)

data class UmrahBooking(
    val id: String = "",
    val bookingCode: String = "",
    val pilgrimUid: String = "",
    val pilgrimName: String = "",
    val pilgrimEmail: String = "",
    val pilgrimPhone: String = "",
    val packageId: String = "",
    val packageCode: String = "",
    val packageTitle: String = "",
    val packageType: UmrahPackageType = UmrahPackageType.REGULER,
    val roomType: UmrahRoomType = UmrahRoomType.QUAD,
    val paxCount: Int = 1,
    val totalPriceIdr: Long = 0L,
    val dpAmountIdr: Long = 0L,
    val paidAmountIdr: Long = 0L,
    val remainingAmountIdr: Long = 0L,
    val installmentPlanType: UmrahInstallmentPlanType = UmrahInstallmentPlanType.DP_CICILAN,
    val installmentTargetCount: Int = 6,
    val paidInstallmentCount: Int = 0,
    val nextDueDateLabel: String = "",
    val paymentStatus: UmrahPaymentStatus = UmrahPaymentStatus.UNPAID,
    val paymentMethod: String = "",
    val reportedPaymentAmountIdr: Long = 0L,
    val paymentProofNote: String = "",
    val paymentVerifiedNote: String = "",
    val bookingStatus: UmrahBookingStatus = UmrahBookingStatus.BOOKED,
    val passportStatus: UmrahDocItemStatus = UmrahDocItemStatus.MISSING,
    val passportNumber: String = "",
    val passportExpiryLabel: String = "",
    val visaStatus: UmrahVisaStatus = UmrahVisaStatus.NOT_APPLIED,
    val visaNumber: String = "",
    val vaccineStatus: UmrahDocItemStatus = UmrahDocItemStatus.MISSING,
    val vaccineTypeNote: String = "",
    val ktpKkStatus: UmrahDocItemStatus = UmrahDocItemStatus.MISSING,
    val photoStatus: UmrahDocItemStatus = UmrahDocItemStatus.MISSING,
    val manasikEquipmentReady: Boolean = false,
    val documentAdminNote: String = "",
    val kloterCode: String = "",
    val linkedRoomId: String = "",
    val departureDateLabel: String = "",
    val returnDateLabel: String = "",
    val departureAirport: String = "",
    val gatheringTimeLabel: String = "",
    val hotelMakkah: String = "",
    val hotelMadinah: String = "",
    val mutawwifName: String = "",
    val ticketStatus: UmrahTicketStatus = UmrahTicketStatus.NOT_ISSUED,
    val airlineName: String = "",
    val bookingPnrCode: String = "",
    val flightNumberOut: String = "",
    val flightNumberReturn: String = "",
    val ticketNumber: String = "",
    val seatNumber: String = "",
    val pilgrimNote: String = "",
    val adminNotes: String = "",
    val createdAtMs: Long = 0L,
    val createdAtLabel: String = "Baru saja"
)

data class UmrahReadinessSummary(
    val remainingBalanceIdr: Long = 0L,
    val paymentPercent: Int = 0,
    val projectedPaymentPercent: Int = 0,
    val hasPendingPaymentProof: Boolean = false,
    val pendingPaymentAmountIdr: Long = 0L,
    val estimatedRemainingAfterPendingIdr: Long = 0L,
    val docsReadyCount: Int = 0,
    val docsTotalCount: Int = 6,
    val isReadyToFly: Boolean = false
)

object UmrahStarterCatalog {
    fun resolvePackageUnitPrice(pkg: UmrahPackage, roomType: UmrahRoomType): Long = when (roomType) {
        UmrahRoomType.TRIPLE -> if (pkg.priceTripleIdr > 0L) pkg.priceTripleIdr else pkg.priceQuadIdr
        UmrahRoomType.DOUBLE -> if (pkg.priceDoubleIdr > 0L) pkg.priceDoubleIdr else pkg.priceQuadIdr
        UmrahRoomType.QUAD -> pkg.priceQuadIdr
    }.coerceAtLeast(0L)

    fun computeReadiness(booking: UmrahBooking): UmrahReadinessSummary {
        val total = booking.totalPriceIdr.coerceAtLeast(0L)
        val paid = booking.paidAmountIdr.coerceAtLeast(0L)
        val remaining = (total - paid).coerceAtLeast(0L)
        val pct = if (total > 0L) ((paid.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100) else 0
        val hasPendingProof =
            booking.reportedPaymentAmountIdr > 0L &&
                booking.paymentProofNote.isNotBlank() &&
                booking.paymentStatus != UmrahPaymentStatus.PAID_FULL &&
                booking.paymentStatus != UmrahPaymentStatus.CANCELED
        val pendingAmount = if (hasPendingProof) {
            booking.reportedPaymentAmountIdr.coerceIn(0L, remaining)
        } else {
            0L
        }
        val estimatedRemaining = (remaining - pendingAmount).coerceAtLeast(0L)
        val projectedPct = if (total > 0L) {
            (((paid + pendingAmount).toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        } else {
            0
        }
        var docsDone = 0
        if (booking.passportStatus == UmrahDocItemStatus.VERIFIED) docsDone++
        if (booking.visaStatus == UmrahVisaStatus.ISSUED) docsDone++
        if (booking.vaccineStatus == UmrahDocItemStatus.VERIFIED) docsDone++
        if (booking.ktpKkStatus == UmrahDocItemStatus.VERIFIED) docsDone++
        if (booking.photoStatus == UmrahDocItemStatus.VERIFIED) docsDone++
        if (booking.manasikEquipmentReady) docsDone++
        val readyToFly = remaining == 0L && docsDone >= 6 && booking.ticketStatus == UmrahTicketStatus.ISSUED
        return UmrahReadinessSummary(
            remainingBalanceIdr = remaining,
            paymentPercent = pct,
            projectedPaymentPercent = projectedPct,
            hasPendingPaymentProof = hasPendingProof,
            pendingPaymentAmountIdr = pendingAmount,
            estimatedRemainingAfterPendingIdr = estimatedRemaining,
            docsReadyCount = docsDone,
            docsTotalCount = 6,
            isReadyToFly = readyToFly
        )
    }

    fun starterPackages(): List<UmrahPackage> = listOf(
        UmrahPackage(
            id = "pkg-reguler-9h",
            code = "UMR-REG-09",
            title = "Umroh Reguler Barokah 9 Hari (Direct Saudia)",
            packageType = UmrahPackageType.REGULER,
            durationDays = 9,
            airlineName = "Saudia Airlines (SV Direct)",
            departureCity = "Jakarta (CGK)",
            departureAirport = "Bandara Soekarno-Hatta Terminal 3",
            departureDateLabel = "18 Des 2026 · 09:40 WIB",
            returnDateLabel = "26 Des 2026 · 21:15 WIB",
            gatheringTimeLabel = "05:30 WIB · Gate 2 Terminal 3",
            kloterCode = "KLT-CGK-18D",
            linkedRoomId = "UMR-8492",
            hotelMakkah = "Snood Ajyad / Emaar Grand Makkah (250m)",
            hotelMadinah = "Dallah Taibah / Odst Madinah (150m)",
            mutawwifName = "Ust. Ahmad Fauzi, Lc.",
            priceQuadIdr = 28_900_000L,
            priceTripleIdr = 30_900_000L,
            priceDoubleIdr = 33_500_000L,
            minDpIdr = 5_000_000L,
            installmentMonthsMax = 6,
            quotaTotal = 45,
            quotaRemaining = 14,
            highlights = listOf("Tiket PP Direct", "Hotel Bintang 4", "Visa & Asuransi", "Makan 3x Menu Nusantara", "Kereta Cepat Haramain"),
            isFeatured = true,
            active = true
        ),
        UmrahPackage(
            id = "pkg-plus-turki-12h",
            code = "UMR-TRK-12",
            title = "Umroh Plus Turki Cappadocia 12 Hari",
            packageType = UmrahPackageType.PLUS_WISATA,
            durationDays = 12,
            airlineName = "Turkish Airlines (TK)",
            departureCity = "Jakarta (CGK)",
            departureAirport = "Soekarno-Hatta T3 / Juanda T2",
            departureDateLabel = "08 Jan 2027 · 22:30 WIB",
            returnDateLabel = "19 Jan 2027 · 17:40 WIB",
            gatheringTimeLabel = "18:30 WIB · Counter Turkish T3",
            kloterCode = "KLT-TRK-08J",
            linkedRoomId = "UMR-TRK-12",
            hotelMakkah = "Swissotel Al Maqam / Hilton Convention",
            hotelMadinah = "Pullman Zamzam Madinah",
            mutawwifName = "Ust. H. Muhammad Ridwan",
            priceQuadIdr = 39_500_000L,
            priceTripleIdr = 42_000_000L,
            priceDoubleIdr = 45_500_000L,
            minDpIdr = 7_500_000L,
            installmentMonthsMax = 8,
            quotaTotal = 40,
            quotaRemaining = 9,
            highlights = listOf("Hotel Pelataran Masjid", "3 Malam Istanbul & Cappadocia", "City Tour Bursa", "Visa Umroh + Turki"),
            isFeatured = true,
            active = true
        ),
        UmrahPackage(
            id = "pkg-vip-ramadhan-10h",
            code = "UMR-VIP-10",
            title = "Umroh VIP Awal Ramadhan Tower Zamzam 10 Hari",
            packageType = UmrahPackageType.VIP_RAMADHAN,
            durationDays = 10,
            airlineName = "Garuda Indonesia (GA Direct)",
            departureCity = "Jakarta (CGK)",
            departureAirport = "Soekarno-Hatta T3 VIP Lounge",
            departureDateLabel = "12 Feb 2027 · 11:20 WIB",
            returnDateLabel = "21 Feb 2027 · 19:50 WIB",
            gatheringTimeLabel = "07:30 WIB · Lounge Eksekutif T3",
            kloterCode = "KLT-VIP-12F",
            linkedRoomId = "UMR-VIP-10",
            hotelMakkah = "Fairmont Makkah Clock Royal Tower (0m)",
            hotelMadinah = "Anwar Al Madinah Movenpick (50m)",
            mutawwifName = "KH. Dr. Syarif Hidayatullah",
            priceQuadIdr = 48_900_000L,
            priceTripleIdr = 52_500_000L,
            priceDoubleIdr = 57_900_000L,
            minDpIdr = 10_000_000L,
            installmentMonthsMax = 10,
            quotaTotal = 30,
            quotaRemaining = 6,
            highlights = listOf("Hotel Tower Zamzam 0 Meter", "Buka Puasa & Sahur VIP", "Lounge Bandara Eksekutif", "Handling Khusus Lansia"),
            isFeatured = true,
            active = true
        ),
        UmrahPackage(
            id = "pkg-keluarga-private-9h",
            code = "UMR-FAM-09",
            title = "Umroh Private Keluarga & Lansia 9 Hari",
            packageType = UmrahPackageType.PRIVATE_KELUARGA,
            durationDays = 9,
            airlineName = "Saudia Airlines / Qatar Airways",
            departureCity = "Jakarta / Bandung / Medan",
            departureAirport = "Sesuai Kota Asal Keluarga",
            departureDateLabel = "25 Jan 2027 · Fleksibel",
            returnDateLabel = "02 Feb 2027 · 18:10 WIB",
            gatheringTimeLabel = "3.5 Jam Sebelum Jadwal Terbang",
            kloterCode = "KLT-FAM-25J",
            linkedRoomId = "UMR-FAM-09",
            hotelMakkah = "Makkah Towers / Conrad Jabal Omar",
            hotelMadinah = "Crowne Plaza Madinah",
            mutawwifName = "Ust. Rahmat & Tim Pendamping Keluarga",
            priceQuadIdr = 35_800_000L,
            priceTripleIdr = 37_900_000L,
            priceDoubleIdr = 41_200_000L,
            minDpIdr = 6_000_000L,
            installmentMonthsMax = 6,
            quotaTotal = 24,
            quotaRemaining = 12,
            highlights = listOf("Bus Privat GMC/Hiace", "Kursi Roda & Pendamping Lansia", "Kamar Keluarga Bersebelahan", "Fleksibel Jadwal Ziarah"),
            isFeatured = false,
            active = true
        )
    )
}



