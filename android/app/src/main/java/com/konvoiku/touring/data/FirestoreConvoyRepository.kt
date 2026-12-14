package com.konvoiku.touring.data

import android.app.Activity
import android.content.Context
import android.net.Uri
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Source
import com.konvoiku.touring.model.AdminRoomOverview
import com.konvoiku.touring.model.AdminTravelPermissions
import com.konvoiku.touring.model.AdminUserSummary
import com.konvoiku.touring.model.AssistantChatMessage
import com.konvoiku.touring.model.AssistantRoleId
import com.konvoiku.touring.model.AuthProviderType
import com.konvoiku.touring.model.AvatarPreset
import com.konvoiku.touring.model.ChatMessageType
import com.konvoiku.touring.model.ConnectionStatus
import com.konvoiku.touring.model.ConvoyMember
import com.konvoiku.touring.model.ConvoyRouteConfig
import com.konvoiku.touring.model.DestinationStop
import com.konvoiku.touring.model.FamilyGrantInfo
import com.konvoiku.touring.model.FamilyLinkInfo
import com.konvoiku.touring.model.FamilyMonitorSnapshot
import com.konvoiku.touring.model.GlobalAppConfig
import com.konvoiku.touring.model.ManasikCheckInRecord
import com.konvoiku.touring.model.ManasikGuideProgress
import com.konvoiku.touring.model.ManasikGuideType
import com.konvoiku.touring.model.ManasikProgressState
import com.konvoiku.touring.model.MapPosition
import com.konvoiku.touring.model.MemberConditionStatus
import com.konvoiku.touring.model.MyStaffAccessState
import com.konvoiku.touring.model.PlanTier
import com.konvoiku.touring.model.PriorityBroadcast
import com.konvoiku.touring.model.RegisteredTourLeader
import com.konvoiku.touring.model.ResolvedStaffRole
import com.konvoiku.touring.model.RestCheckpoint
import com.konvoiku.touring.model.RoomActivityItem
import com.konvoiku.touring.model.RoomActivityMemberProgress
import com.konvoiku.touring.model.RoomCreationUsage
import com.konvoiku.touring.model.RoomMessage
import com.konvoiku.touring.model.RouteInstruction
import com.konvoiku.touring.model.RoutePoint
import com.konvoiku.touring.model.RoutePreference
import com.konvoiku.touring.model.SosEmergencyState
import com.konvoiku.touring.model.StaffAccessEntry
import com.konvoiku.touring.model.StaffAccessRole
import com.konvoiku.touring.model.StoreCategory
import com.konvoiku.touring.model.StoreDiscount
import com.konvoiku.touring.model.StoreDiscountType
import com.konvoiku.touring.model.StoreOrder
import com.konvoiku.touring.model.StoreOrderItem
import com.konvoiku.touring.model.StoreOrderStatus
import com.konvoiku.touring.model.StoreProduct
import com.konvoiku.touring.model.StoreProductType
import com.konvoiku.touring.model.StoreSettings
import com.konvoiku.touring.model.StoreStarterCatalog
import com.konvoiku.touring.model.SubscriptionPlanCatalog
import com.konvoiku.touring.model.SubscriptionStatus
import com.konvoiku.touring.model.TripHistoryRecord
import com.konvoiku.touring.model.TripParticipantSummary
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
import com.konvoiku.touring.model.UserPresenceInfo
import com.konvoiku.touring.model.UserRole
import com.konvoiku.touring.model.UserSubscription
import com.konvoiku.touring.model.VehicleProfile
import com.konvoiku.touring.model.VehicleType
import com.konvoiku.touring.util.GeoUtils
import com.konvoiku.touring.util.LatLngGeo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class SyncedRoomHeader(
    val roomId: String,
    val roomTitle: String,
    val roomPassword: String = "",
    val leaderUid: String,
    val coLeaderUid: String = "",
    val actingLeaderUid: String = "",
    val coMutawwifUids: List<String> = emptyList(),
    val leaderTroubleActive: Boolean = false,
    val leaderTroubleReason: String = "",
    val status: String = "ACTIVE",
    val ownerPlanTier: PlanTier = PlanTier.FREE,
    val maxMembersAllowed: Int = SubscriptionPlanCatalog.FREE_ROOM_MAX_MEMBERS,
    val memberCount: Int = 1,
    val expiresAtMs: Long = 0L,
    val routeConfig: ConvoyRouteConfig,
    val sosState: SosEmergencyState,
    val priorityBroadcast: PriorityBroadcast? = null
)

enum class WebEndpointStatus {
    LIVE_DIRECT,
    OUTDATED_BUILD,
    DEV_PROXY_AUTH,
    NOT_FOUND,
    UNREACHABLE
}

data class WebBridgeResolution(
    val baseUrl: String,
    val isPublishedLive: Boolean,
    val isDevProxy: Boolean,
    val isSharedUnpublished: Boolean = false,
    val errorMessage: String? = null
)

class FirestoreConvoyRepository {

    companion object {
        // Named Firestore database provisioned on excellent-victor-7v0ns for Safar Tracking Web & Android sync
        private const val FIRESTORE_DB_ID =
            "ai-studio-safartracking-e69c0149-e70e-44e4-892e-bdaae64e8754"
        const val FIREBASE_PROJECT_ID_PUBLIC = "excellent-victor-7v0ns"
        private const val FIREBASE_PROJECT_ID = FIREBASE_PROJECT_ID_PUBLIC
        private const val FIREBASE_APP_ID = "1:886997766185:web:749a3335a7991519350c38"
        const val FIREBASE_WEB_APP_ID = "1:886997766185:web:749a3335a7991519350c38"
        const val FIREBASE_AUTH_DOMAIN = "excellent-victor-7v0ns.firebaseapp.com"
        private val FIREBASE_API_KEY = listOf(
            "AIzaSyAjMt",
            "4190SzciFuy",
            "VrkGunLf-mPmHQ9rxk"
        ).joinToString("")
        val FIREBASE_WEB_API_KEY: String = FIREBASE_API_KEY
        private const val FIREBASE_STORAGE_BUCKET = "excellent-victor-7v0ns.firebasestorage.app"
        private const val FIREBASE_SENDER_ID = "886997766185"
        private const val PUBLIC_BASE_URL =
            "https://safar-tracking.ai.studio"
        private const val SHARED_BASE_URL =
            "https://ais-pre-3puhws3li7lokxfmbtgyz4-588877716211.asia-southeast1.run.app"
        private const val DEV_BASE_URL =
            "https://ais-dev-3puhws3li7lokxfmbtgyz4-588877716211.asia-southeast1.run.app"
        const val SHARED_GOOGLE_BRIDGE_URL = "$SHARED_BASE_URL/?mobile_auth=google"
        const val DEV_GOOGLE_BRIDGE_URL = "$DEV_BASE_URL/?mobile_auth=google"
        const val GOOGLE_BRIDGE_URL = DEV_GOOGLE_BRIDGE_URL
        const val ADMIN_EMAIL = "ekie.ray@gmail.com"

        @Volatile
        private var appContext: Context? = null

        fun init(context: Context) {
            appContext = context.applicationContext
            ensureFirebaseApp()
        }

        private fun ensureFirebaseApp(): FirebaseApp? = runCatching {
            val existing = appContext?.let { ctx -> FirebaseApp.getApps(ctx) }.orEmpty()
            if (existing.isNotEmpty()) {
                return@runCatching FirebaseApp.getInstance()
            }
            val ctx = appContext ?: return@runCatching FirebaseApp.getInstance()
            val options = FirebaseOptions.Builder()
                .setProjectId(FIREBASE_PROJECT_ID)
                .setApplicationId(FIREBASE_APP_ID)
                .setApiKey(FIREBASE_API_KEY)
                .setStorageBucket(FIREBASE_STORAGE_BUCKET)
                .setGcmSenderId(FIREBASE_SENDER_ID)
                .build()
            FirebaseApp.initializeApp(ctx, options) ?: FirebaseApp.getInstance()
        }.getOrNull()
    }

    private fun getAuth(): FirebaseAuth? = runCatching {
        val app = ensureFirebaseApp() ?: return@runCatching null
        FirebaseAuth.getInstance(app)
    }.getOrNull()

    private fun getFirestore(): FirebaseFirestore? = runCatching {
        val app = ensureFirebaseApp() ?: return@runCatching null
        FirebaseFirestore.getInstance(app, FIRESTORE_DB_ID)
    }.getOrElse {
        runCatching {
            val app = ensureFirebaseApp() ?: return@runCatching null
            FirebaseFirestore.getInstance(app)
        }.getOrNull()
    }

    fun isAvailable(): Boolean = getFirestore() != null && getAuth() != null

    fun currentUser(): FirebaseUser? = getAuth()?.currentUser

    fun currentUid(): String? = getAuth()?.currentUser?.uid

    fun currentUserEmail(): String = getAuth()?.currentUser?.email.orEmpty()

    private fun normalizeRoomId(raw: String): String =
        raw.trim().uppercase(Locale.ROOT)

    fun normalizeHttpBaseUrl(raw: String): String? {
        val clean = raw.trim().trimEnd('/')
        if (clean.isEmpty()) return null
        if (!clean.startsWith("https://", ignoreCase = true) &&
            !clean.startsWith("http://", ignoreCase = true)
        ) {
            return null
        }
        return runCatching {
            val parsed = Uri.parse(clean)
            val scheme = parsed.scheme?.lowercase(Locale.ROOT) ?: return@runCatching null
            val authority = parsed.encodedAuthority?.takeIf { it.isNotBlank() } ?: return@runCatching null
            "$scheme://$authority"
        }.getOrNull()
    }

    private fun probeWebEndpoint(baseUrl: String): WebEndpointStatus = runCatching {
        val conn = (URL("$baseUrl/api/health").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = 6000
            readTimeout = 8000
        }
        try {
            val code = conn.responseCode
            val location = conn.getHeaderField("Location").orEmpty().lowercase(Locale.ROOT)
            if (code in 300..399) {
                return@runCatching if (
                    location.contains("__cookie_check") ||
                    location.contains("accounts.google.com") ||
                    location.contains("aistudio") ||
                    location.contains("login")
                ) {
                    WebEndpointStatus.DEV_PROXY_AUTH
                } else {
                    WebEndpointStatus.UNREACHABLE
                }
            }
            if (code == 404) {
                return@runCatching WebEndpointStatus.NOT_FOUND
            }
            if (code in 200..299) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                if (body.contains("\"service\"") && body.contains("safar-tracking")) {
                    return@runCatching WebEndpointStatus.LIVE_DIRECT
                }
                if (body.contains("mobile_auth_v1")) {
                    return@runCatching WebEndpointStatus.LIVE_DIRECT
                }
                if (body.contains("__cookie_check") ||
                    body.contains("_aistudio-iframe") ||
                    body.contains("Cookie check")
                ) {
                    return@runCatching WebEndpointStatus.DEV_PROXY_AUTH
                }
                if (body.contains("Safar Tracking", ignoreCase = true)) {
                    return@runCatching WebEndpointStatus.OUTDATED_BUILD
                }
            }
            WebEndpointStatus.UNREACHABLE
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(WebEndpointStatus.UNREACHABLE)

    suspend fun resolveWebBridgeUrl(
        customBaseUrl: String? = null,
        allowDevProxyFallback: Boolean = false,
        configuredPublicUrl: String? = null
    ): WebBridgeResolution = withContext(Dispatchers.IO) {
        val customClean = customBaseUrl?.let { normalizeHttpBaseUrl(it) }
        if (!customBaseUrl.isNullOrBlank() && customClean == null) {
            return@withContext WebBridgeResolution(
                baseUrl = "",
                isPublishedLive = false,
                isDevProxy = false,
                errorMessage = "Format URL web kustom tidak valid. Awali dengan https:// (contoh: https://...run.app)."
            )
        }
        if (customClean != null) {
            return@withContext when (probeWebEndpoint(customClean)) {
                WebEndpointStatus.NOT_FOUND -> WebBridgeResolution(
                    baseUrl = "",
                    isPublishedLive = false,
                    isDevProxy = false,
                    errorMessage = "URL kustom ($customClean) mengembalikan 404 Page Not Found. Pastikan URL Web Safar Tracking sudah aktif/dipublikasikan."
                )
                WebEndpointStatus.DEV_PROXY_AUTH -> if (allowDevProxyFallback) {
                    WebBridgeResolution(
                        baseUrl = customClean,
                        isPublishedLive = false,
                        isDevProxy = true
                    )
                } else {
                    WebBridgeResolution(
                        baseUrl = "",
                        isPublishedLive = false,
                        isDevProxy = true,
                        errorMessage = "URL ($customClean) masih dilindungi proxy login AI Studio (applet-auth-bridge). Gunakan URL deploy Cloud Run publik (non-ais-pre/ais-dev)."
                    )
                }
                WebEndpointStatus.OUTDATED_BUILD -> WebBridgeResolution(
                    baseUrl = "",
                    isPublishedLive = false,
                    isDevProxy = false,
                    errorMessage = "Web di $customClean masih versi lama (belum mendukung sinkronisasi API/APK). Deploy ulang versi terbaru."
                )
                WebEndpointStatus.LIVE_DIRECT -> WebBridgeResolution(
                    baseUrl = customClean,
                    isPublishedLive = true,
                    isDevProxy = false
                )
                WebEndpointStatus.UNREACHABLE -> WebBridgeResolution(
                    baseUrl = "",
                    isPublishedLive = false,
                    isDevProxy = false,
                    errorMessage = "URL kustom ($customClean) tidak dapat dijangkau. Periksa alamat URL dan koneksi internet Anda."
                )
            }
        }

        val configuredClean = configuredPublicUrl?.let { normalizeHttpBaseUrl(it) }
        if (configuredClean != null && probeWebEndpoint(configuredClean) == WebEndpointStatus.LIVE_DIRECT) {
            return@withContext WebBridgeResolution(
                baseUrl = configuredClean,
                isPublishedLive = true,
                isDevProxy = false,
                isSharedUnpublished = false
            )
        }

        if (configuredClean != PUBLIC_BASE_URL && probeWebEndpoint(PUBLIC_BASE_URL) == WebEndpointStatus.LIVE_DIRECT) {
            return@withContext WebBridgeResolution(
                baseUrl = PUBLIC_BASE_URL,
                isPublishedLive = true,
                isDevProxy = false,
                isSharedUnpublished = false
            )
        }

        val sharedStatus = probeWebEndpoint(SHARED_BASE_URL)
        if (sharedStatus == WebEndpointStatus.LIVE_DIRECT) {
            return@withContext WebBridgeResolution(
                baseUrl = SHARED_BASE_URL,
                isPublishedLive = true,
                isDevProxy = false,
                isSharedUnpublished = false
            )
        }

        val devStatus = probeWebEndpoint(DEV_BASE_URL)
        if (devStatus == WebEndpointStatus.LIVE_DIRECT) {
            return@withContext WebBridgeResolution(
                baseUrl = DEV_BASE_URL,
                isPublishedLive = true,
                isDevProxy = false,
                isSharedUnpublished = sharedStatus == WebEndpointStatus.NOT_FOUND
            )
        }

        if (devStatus == WebEndpointStatus.DEV_PROXY_AUTH || sharedStatus == WebEndpointStatus.DEV_PROXY_AUTH) {
            val targetProxyBase = if (devStatus == WebEndpointStatus.DEV_PROXY_AUTH) DEV_BASE_URL else SHARED_BASE_URL
            val sharedUnpublished = sharedStatus == WebEndpointStatus.NOT_FOUND
            if (allowDevProxyFallback) {
                return@withContext WebBridgeResolution(
                    baseUrl = targetProxyBase,
                    isPublishedLive = false,
                    isDevProxy = true,
                    isSharedUnpublished = sharedUnpublished
                )
            }
            val webStatusText =
                "Link Share/Preview AI Studio (ais-pre/ais-dev) dilindungi proxy login Google (applet-auth-bridge)."
            return@withContext WebBridgeResolution(
                baseUrl = "",
                isPublishedLive = false,
                isDevProxy = true,
                isSharedUnpublished = sharedUnpublished,
                errorMessage = "Endpoint web publik belum dapat diakses langsung dari APK. $webStatusText\n\nSolusi:\n• Deploy web ke Cloud Run (izinkan unauthenticated/akses publik), lalu buka web Cloud Run sebagai Admin agar URL tersinkron otomatis ke APK."
            )
        }

        WebBridgeResolution(
            baseUrl = "",
            isPublishedLive = false,
            isDevProxy = false,
            isSharedUnpublished = sharedStatus == WebEndpointStatus.NOT_FOUND,
            errorMessage = "Server web publik belum aktif. Deploy web ke Cloud Run (akses publik) dan buka sekali sebagai Admin agar URL backend tersinkron otomatis."
        )
    }

    suspend fun resolveActiveWebBaseUrl(
        customBaseUrl: String? = null,
        configuredPublicUrl: String? = null
    ): String {
        val resolution = resolveWebBridgeUrl(
            customBaseUrl = customBaseUrl,
            allowDevProxyFallback = false,
            configuredPublicUrl = configuredPublicUrl
        )
        val configuredClean = configuredPublicUrl?.let { normalizeHttpBaseUrl(it) }
        return resolution.baseUrl.ifBlank { configuredClean ?: PUBLIC_BASE_URL }
    }

    fun observeAuthState(onChanged: (FirebaseUser?) -> Unit): () -> Unit {
        val auth = getAuth() ?: return {}
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            onChanged(firebaseAuth.currentUser)
        }
        auth.addAuthStateListener(listener)
        return { auth.removeAuthStateListener(listener) }
    }

    fun isDeviceCloudGuestEmail(email: String?): Boolean {
        val norm = email?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return norm.endsWith("@guest.safartracking.id") || norm.endsWith("@guest.konvoiku.id")
    }

    fun isDeviceCloudGuestUser(user: FirebaseUser?): Boolean =
        isDeviceCloudGuestEmail(user?.email)

    fun isOperationNotAllowedError(err: Throwable?): Boolean {
        val raw = err?.message.orEmpty().uppercase(Locale.ROOT)
        return raw.contains("OPERATION_NOT_ALLOWED") ||
            raw.contains("OPERATION-NOT-ALLOWED") ||
            raw.contains("ADMIN_ONLY_OPERATION") ||
            raw.contains("ADMIN-RESTRICTED-OPERATION") ||
            raw.contains("PASSWORD_LOGIN_DISABLED")
    }

    suspend fun ensureSignedInUidResult(): Result<String> {
        val auth = getAuth()
            ?: return Result.failure(IllegalStateException("Firebase Auth tidak tersedia."))
        auth.currentUser?.uid?.let { return Result.success(it) }

        val prefs = appContext?.getSharedPreferences("safartracking_cloud_device_auth", Context.MODE_PRIVATE)
        val savedEmail = prefs?.getString("cloud_device_email", null)?.trim().orEmpty()
        val savedPassword = prefs?.getString("cloud_device_password", null)?.trim().orEmpty()
        if (savedEmail.isNotEmpty() && savedPassword.isNotEmpty()) {
            val reuseResult = runCatching {
                auth.signInWithEmailAndPassword(savedEmail, savedPassword).await().user?.uid
                    ?: throw IllegalStateException("Sesi perangkat cloud kosong.")
            }
            if (reuseResult.isSuccess) {
                return reuseResult
            }
        }

        val anonResult = runCatching {
            auth.signInAnonymously().await().user?.uid
                ?: throw IllegalStateException("UID autentikasi anonim kosong.")
        }
        if (anonResult.isSuccess) {
            return anonResult
        }

        // Fallback when Anonymous Auth is disabled in Firebase Console (ADMIN_ONLY_OPERATION):
        // provision an isolated per-device Email/Password cloud session.
        val deviceEmail = "jamaah.${UUID.randomUUID().toString().replace("-", "").take(16)}@guest.safartracking.id"
        val devicePassword = "Sfr#${UUID.randomUUID().toString().replace("-", "")}"
        return runCatching {
            val created = auth.createUserWithEmailAndPassword(deviceEmail, devicePassword).await()
            val uid = created.user?.uid
                ?: throw IllegalStateException("Gagal membuat sesi cloud perangkat.")
            prefs?.edit()
                ?.putString("cloud_device_email", deviceEmail)
                ?.putString("cloud_device_password", devicePassword)
                ?.apply()
            uid
        }
    }

    suspend fun ensureSignedInUid(): String? = ensureSignedInUidResult().getOrNull()

    suspend fun signInWithGoogleProvider(activity: Activity): Result<FirebaseUser> {
        val auth = getAuth()
            ?: return Result.failure(IllegalStateException("Firebase Auth tidak tersedia."))
        return runCatching {
            val provider = OAuthProvider.newBuilder("google.com")
                .addCustomParameter("prompt", "select_account")
                .build()
            val pending = auth.pendingAuthResult
            val result = if (pending != null) {
                pending.await()
            } else {
                if (auth.currentUser != null) {
                    runCatching { auth.signOut() }
                }
                auth.startActivityForSignInWithProvider(activity, provider).await()
            }
            result.user ?: throw IllegalStateException("Login Google dibatalkan atau gagal.")
        }
    }

    suspend fun signInWithGoogleIdToken(idToken: String): Result<FirebaseUser> {
        val auth = getAuth()
            ?: return Result.failure(IllegalStateException("Firebase Auth tidak tersedia."))
        return runCatching {
            if (auth.currentUser != null) {
                runCatching { auth.signOut() }
            }
            val credential = GoogleAuthProvider.getCredential(idToken, null)
            val result = auth.signInWithCredential(credential).await()
            result.user ?: throw IllegalStateException("Gagal memverifikasi token Google.")
        }
    }

    suspend fun signInWithFacebookProvider(activity: Activity): Result<FirebaseUser> {
        val auth = getAuth()
            ?: return Result.failure(IllegalStateException("Firebase Auth tidak tersedia."))
        return runCatching {
            val provider = OAuthProvider.newBuilder("facebook.com")
                .setScopes(listOf("email", "public_profile"))
                .build()
            val pending = auth.pendingAuthResult
            val result = if (pending != null) {
                pending.await()
            } else {
                if (auth.currentUser != null) {
                    runCatching { auth.signOut() }
                }
                auth.startActivityForSignInWithProvider(activity, provider).await()
            }
            result.user ?: throw IllegalStateException("Login Facebook dibatalkan atau gagal.")
        }
    }

    suspend fun sendPasswordReset(email: String): Result<Unit> {
        val auth = getAuth()
            ?: return Result.failure(IllegalStateException("Firebase Auth tidak tersedia."))
        return runCatching {
            auth.sendPasswordResetEmail(email.trim()).await()
            Unit
        }
    }

    suspend fun signUpWithEmail(
        fullName: String,
        email: String,
        password: String
    ): Result<String> {
        val auth = getAuth() ?: return Result.failure(IllegalStateException("Firebase Auth tidak tersedia."))
        return runCatching {
            if (auth.currentUser != null) {
                runCatching { auth.signOut() }
            }
            val result = auth.createUserWithEmailAndPassword(email.trim(), password).await()
            val user = result.user ?: throw IllegalStateException("Gagal membuat akun Firebase.")
            val cleanName = fullName.trim()
            if (cleanName.isNotEmpty()) {
                val req = UserProfileChangeRequest.Builder()
                    .setDisplayName(cleanName)
                    .build()
                runCatching { user.updateProfile(req).await() }
            }
            user.uid
        }
    }

    suspend fun signInWithEmail(
        email: String,
        password: String
    ): Result<String> {
        val auth = getAuth() ?: return Result.failure(IllegalStateException("Firebase Auth tidak tersedia."))
        return runCatching {
            if (auth.currentUser != null) {
                runCatching { auth.signOut() }
            }
            val result = auth.signInWithEmailAndPassword(email.trim(), password).await()
            result.user?.uid ?: throw IllegalStateException("Gagal masuk dengan email.")
        }
    }

    fun signOutAuth() {
        runCatching { getAuth()?.signOut() }
    }

    suspend fun saveUserPrivateProfile(uid: String, profile: VehicleProfile): Boolean {
        val db = getFirestore() ?: return false
        return runCatching {
            val docRef = db.collection("users").document(uid)
            val snap = docRef.get().await()
            val safePhoto = profile.avatarPhotoUri
                ?.takeIf { it.startsWith("http") && it.length <= 120_000 }
                ?: ""

            if (!snap.exists()) {
                val createData = hashMapOf(
                    "uid" to uid,
                    "email" to profile.email.trim().lowercase().take(160),
                    "authProvider" to profile.authProvider.id,
                    "fullName" to profile.fullName.trim().ifBlank { "Jamaah Safar Tracking" }.take(80),
                    "clubName" to profile.clubName.trim().take(80),
                    "homeCity" to profile.homeCity.trim().take(80),
                    "bio" to profile.bio.trim().take(240),
                    "instagramHandle" to profile.instagramHandle.trim().take(60),
                    "avatarPhotoUrl" to safePhoto,
                    "vehicleType" to profile.vehicleType.name,
                    "vehicleDetail" to profile.vehicleDetail.trim().take(80),
                    "licensePlate" to profile.licensePlate.trim().take(24),
                    "passportNumber" to profile.passportNumber.trim().uppercase().take(32),
                    "emergencyContact" to profile.emergencyContact.trim().take(40),
                    "avatarPreset" to profile.avatarPreset.name,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(createData).await()
            } else {
                val updateData = hashMapOf<String, Any>(
                    "email" to profile.email.trim().lowercase().take(160),
                    "authProvider" to profile.authProvider.id,
                    "fullName" to profile.fullName.trim().ifBlank { "Jamaah Safar Tracking" }.take(80),
                    "clubName" to profile.clubName.trim().take(80),
                    "homeCity" to profile.homeCity.trim().take(80),
                    "bio" to profile.bio.trim().take(240),
                    "instagramHandle" to profile.instagramHandle.trim().take(60),
                    "avatarPhotoUrl" to safePhoto,
                    "vehicleType" to profile.vehicleType.name,
                    "vehicleDetail" to profile.vehicleDetail.trim().take(80),
                    "licensePlate" to profile.licensePlate.trim().take(24),
                    "passportNumber" to profile.passportNumber.trim().uppercase().take(32),
                    "emergencyContact" to profile.emergencyContact.trim().take(40),
                    "avatarPreset" to profile.avatarPreset.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updateData).await()
            }
            true
        }.getOrDefault(false)
    }

    suspend fun loadUserPrivateProfile(uid: String): VehicleProfile? {
        val db = getFirestore() ?: return null
        return runCatching {
            val snap = db.collection("users").document(uid).get().await()
            if (!snap.exists()) return@runCatching null
            VehicleProfile(
                fullName = snap.getString("fullName").orEmpty(),
                email = snap.getString("email").orEmpty().trim().lowercase(),
                authProvider = AuthProviderType.fromId(snap.getString("authProvider")),
                clubName = snap.getString("clubName").orEmpty(),
                homeCity = snap.getString("homeCity").orEmpty(),
                bio = snap.getString("bio").orEmpty(),
                instagramHandle = snap.getString("instagramHandle").orEmpty(),
                vehicleType = runCatching {
                    VehicleType.valueOf(snap.getString("vehicleType") ?: "MOBIL")
                }.getOrDefault(VehicleType.MOBIL),
                vehicleDetail = snap.getString("vehicleDetail").orEmpty(),
                licensePlate = snap.getString("licensePlate").orEmpty(),
                passportNumber = snap.getString("passportNumber").orEmpty(),
                emergencyContact = snap.getString("emergencyContact").orEmpty(),
                avatarPreset = runCatching {
                    AvatarPreset.valueOf(snap.getString("avatarPreset") ?: "HELMET_TOURING")
                }.getOrDefault(AvatarPreset.HELMET_TOURING),
                avatarPhotoUri = snap.getString("avatarPhotoUrl")?.takeIf { it.isNotBlank() }
            )
        }.getOrNull()
    }

    suspend fun createSyncedRoomResult(
        roomId: String,
        roomTitle: String,
        roomPassword: String = "",
        leaderUid: String,
        profile: VehicleProfile,
        routeConfig: ConvoyRouteConfig,
        initialLat: Double,
        initialLng: Double
    ): Result<Unit> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val cleanRoomId = normalizeRoomId(roomId)
        val origin = routeConfig.waypoints.firstOrNull()
        val dest = routeConfig.waypoints.lastOrNull()
        val encoded = GeoUtils.encodePolyline(
            routeConfig.waypoints.map { LatLngGeo(it.latitude, it.longitude) }
        ).take(16000)

        return runCatching {
            val authUser = getAuth()?.currentUser
                ?: throw IllegalStateException("Sesi Firebase tidak aktif. Silakan masuk ulang dengan akun Google Anda.")
            if (authUser.isAnonymous || isDeviceCloudGuestUser(authUser)) {
                throw IllegalStateException("Akun tamu tidak dapat membuat room. Masuk dengan akun Google yang terdaftar.")
            }
            runCatching { authUser.reload().await() }
            runCatching { authUser.getIdToken(true).await() }
            val refreshedUser = getAuth()?.currentUser ?: authUser
            val effectiveLeaderUid = refreshedUser.uid.ifBlank { leaderUid }
            val leaderEmail = refreshedUser.email.orEmpty().trim().lowercase(Locale.ROOT)
            val isAdmin = checkCallerHasFullAdminPrivilege()

            val nowMs = System.currentTimeMillis()
            val subSnap = if (isAdmin) null else runCatching {
                db.collection("subscriptions").document(effectiveLeaderUid).get().await()
            }.getOrNull()
            val mySub = if (subSnap != null && subSnap.exists()) {
                UserSubscription(
                    uid = subSnap.getString("uid") ?: subSnap.id,
                    planTier = PlanTier.fromId(subSnap.getString("planTier")),
                    status = SubscriptionStatus.fromId(subSnap.getString("status")),
                    startedAtMs = subSnap.getLong("startedAtMs") ?: 0L,
                    expiresAtMs = subSnap.getLong("expiresAtMs") ?: 0L,
                    assignedByEmail = subSnap.getString("assignedByEmail") ?: subSnap.getString("email").orEmpty(),
                    note = subSnap.getString("note").orEmpty(),
                    updatedAtMs = subSnap.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                )
            } else null

            val effectiveTier = SubscriptionPlanCatalog.resolveEffectivePlanTier(mySub, isAdmin, nowMs)
            val entitlements = SubscriptionPlanCatalog.entitlements(effectiveTier)

            val monthKey = SubscriptionPlanCatalog.currentUtcMonthKey(nowMs)
            val usageId = "${effectiveLeaderUid}_$monthKey"
            val usageRef = db.collection("room_creation_usage").document(usageId)
            val usageSnap = try {
                usageRef.get(Source.SERVER).await()
            } catch (serverErr: Throwable) {
                val msgUpper = serverErr.message.orEmpty().uppercase(Locale.ROOT)
                if (msgUpper.contains("PERMISSION_DENIED") || msgUpper.contains("PERMISSION-DENIED")) {
                    throw IllegalStateException(
                        "[Step: usageGet($usageId) | email=$leaderEmail | verified=${refreshedUser.isEmailVerified} | admin=$isAdmin] ${serverErr.localizedMessage ?: serverErr.message}",
                        serverErr
                    )
                }
                runCatching { usageRef.get().await() }.getOrNull()
            }
            val currentMonthCount = (usageSnap?.getLong("roomsCreatedCount") ?: 0L).toInt().coerceAtLeast(0)

            val maxPerMonth = entitlements.maxRoomsPerMonth
            if (maxPerMonth != null && currentMonthCount >= maxPerMonth) {
                throw IllegalStateException(
                    "Batas pembuatan room bulan ini ($maxPerMonth room/bulan untuk paket ${entitlements.name}) sudah tercapai. Upgrade ke Member Bulanan atau Member Tahunan untuk membuat lebih banyak room."
                )
            }

            val maxConcurrent = entitlements.maxConcurrentActiveRooms
            if (maxConcurrent != null) {
                val activeOwnedSnap = runCatching {
                    db.collection("rooms")
                        .whereEqualTo("leaderUid", effectiveLeaderUid)
                        .whereEqualTo("status", "ACTIVE")
                        .get()
                        .await()
                }.getOrNull()
                if (activeOwnedSnap != null) {
                    val activeNonExpiredCount = activeOwnedSnap.documents.count { doc ->
                        val exp = doc.getLong("expiresAtMs") ?: 0L
                        exp <= 0L || exp > nowMs
                    }
                    if (activeNonExpiredCount >= maxConcurrent) {
                        throw IllegalStateException(
                            "Paket ${entitlements.name} hanya mendukung maksimal $maxConcurrent room aktif bersamaan. Akhiri room lama terlebih dahulu atau upgrade paket."
                        )
                    }
                }
            }

            val maxStops = entitlements.maxDestinationStops
            val safeOriginLat = (origin?.latitude ?: initialLat).let { if (it.isFinite()) it.coerceIn(-90.0, 90.0) else 21.4180 }
            val safeOriginLng = (origin?.longitude ?: initialLng).let { if (it.isFinite()) it.coerceIn(-180.0, 180.0) else 39.8275 }
            val safeDestLat = (dest?.latitude ?: 21.4225).let { if (it.isFinite()) it.coerceIn(-90.0, 90.0) else 21.4225 }
            val safeDestLng = (dest?.longitude ?: 39.8262).let { if (it.isFinite()) it.coerceIn(-180.0, 180.0) else 39.8262 }
            val safeInitLat = if (initialLat.isFinite()) initialLat.coerceIn(-90.0, 90.0) else safeOriginLat
            val safeInitLng = if (initialLng.isFinite()) initialLng.coerceIn(-180.0, 180.0) else safeOriginLng

            val safeOriginName = routeConfig.originName.trim().ifBlank { "Titik Keberangkatan" }.take(120)
            val safeOriginAddress = routeConfig.originAddress.trim().ifBlank {
                String.format(Locale.US, "%.4f, %.4f", safeOriginLat, safeOriginLng)
            }.take(240)
            val safeDestName = routeConfig.destinationName.trim().ifBlank { "Masjidil Haram (Ka'bah)" }.take(120)
            val safeDestAddress = routeConfig.destinationAddress.trim().ifBlank {
                String.format(Locale.US, "%.4f, %.4f", safeDestLat, safeDestLng)
            }.take(240)

            val stopsPayload = routeConfig.destinationStops
                .filter { it.latitude.isFinite() && it.longitude.isFinite() }
                .take(maxStops)
                .mapIndexed { idx, s ->
                    val sLat = s.latitude.coerceIn(-90.0, 90.0)
                    val sLng = s.longitude.coerceIn(-180.0, 180.0)
                    val sName = s.name.trim().ifBlank { "Tujuan ${idx + 1}" }.take(120)
                    val sAddr = s.address.trim().ifBlank {
                        String.format(Locale.US, "%s · %.4f, %.4f", sName, sLat, sLng)
                    }.take(240)
                    hashMapOf<String, Any>(
                        "id" to s.id.trim().ifBlank { "stop-${idx + 1}" }.take(64),
                        "name" to sName,
                        "address" to sAddr,
                        "latitude" to sLat,
                        "longitude" to sLng
                    )
                }

            val expiresAtMs = entitlements.roomDurationLimitHours?.let { hrs ->
                nowMs + hrs.toLong() * 3_600_000L
            } ?: 0L
            val compactInstructions = GeoUtils.compactInstructionsForSync(routeConfig.routeInstructions)

            val cleanPassword = roomPassword.trim().take(32)
            val roomData = hashMapOf<String, Any>(
                "roomId" to cleanRoomId,
                "roomTitle" to roomTitle.trim().ifBlank { "Rombongan Safar" }.take(100),
                "roomPassword" to cleanPassword,
                "leaderUid" to effectiveLeaderUid,
                "coMutawwifUids" to emptyList<String>(),
                "coLeaderUid" to "",
                "actingLeaderUid" to effectiveLeaderUid,
                "leaderTroubleActive" to false,
                "leaderTroubleReason" to "",
                "ownerPlanTier" to effectiveTier.id,
                "maxMembersAllowed" to entitlements.maxMembersPerRoom,
                "memberCount" to 1,
                "expiresAtMs" to expiresAtMs,
                "originName" to safeOriginName,
                "originAddress" to safeOriginAddress,
                "destinationName" to safeDestName,
                "destinationAddress" to safeDestAddress,
                "destinationStops" to stopsPayload,
                "destLat" to safeDestLat,
                "destLng" to safeDestLng,
                "originLat" to safeOriginLat,
                "originLng" to safeOriginLng,
                "encodedPolyline" to encoded,
                "routePreference" to routeConfig.routePreference.id,
                "routeInstructions" to compactInstructions,
                "totalRouteMeters" to routeConfig.totalRouteMeters.coerceIn(100, 5_000_000),
                "estimatedDurationMillis" to routeConfig.estimatedDurationMillis.coerceIn(0L, 604_800_000L),
                "offRouteToleranceMeters" to routeConfig.offRouteToleranceMeters.coerceIn(10, 5000),
                "maxStragglerDistanceMeters" to routeConfig.maxStragglerDistanceMeters.coerceIn(100, 50000),
                "soundAlertEnabled" to routeConfig.soundAlertEnabled,
                "status" to "ACTIVE",
                "sosActive" to false,
                "sosSenderUid" to "",
                "sosSenderName" to "",
                "sosSenderVehicle" to "",
                "sosLat" to 0.0,
                "sosLng" to 0.0,
                "sosLocationText" to "",
                "sosTriggeredAtLabel" to "",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val usageData = mapOf(
                "uid" to effectiveLeaderUid,
                "monthKey" to monthKey,
                "roomsCreatedCount" to (currentMonthCount + 1),
                "lastRoomId" to cleanRoomId,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val passwordHash = computeRoomPasswordHash(cleanPassword)
            val joinMetaRef = db.collection("room_join_meta").document(cleanRoomId)
            val joinMetaData = hashMapOf<String, Any>(
                "roomId" to cleanRoomId,
                "leaderUid" to effectiveLeaderUid,
                "status" to "ACTIVE",
                "ownerPlanTier" to effectiveTier.id,
                "maxMembersAllowed" to entitlements.maxMembersPerRoom,
                "expiresAtMs" to expiresAtMs,
                "requiresPassword" to passwordHash.isNotEmpty(),
                "passwordHash" to passwordHash,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val diagMeta =
                "roomId=$cleanRoomId | uid=$effectiveLeaderUid | email=$leaderEmail | verified=${refreshedUser.isEmailVerified} | admin=$isAdmin | tier=${effectiveTier.id} | usageExists=${usageSnap?.exists() == true} | usageCount=$currentMonthCount | stops=${stopsPayload.size} | instr=${compactInstructions.size} | poly=${encoded.length} | pref=${routeConfig.routePreference.id} | keys=${roomData.keys.size}"
            if (isAdmin) {
                val adminBatch = db.batch()
                adminBatch.set(db.collection("rooms").document(cleanRoomId), roomData)
                adminBatch.set(joinMetaRef, joinMetaData)
                try {
                    adminBatch.commit().await()
                } catch (roomErr: Throwable) {
                    throw IllegalStateException(
                        "[Step: rooms+joinMeta batch | $diagMeta] ${roomErr.localizedMessage ?: roomErr.message}",
                        roomErr
                    )
                }
                runCatching {
                    usageRef.set(usageData).await()
                }
            } else {
                val batch = db.batch()
                batch.set(db.collection("rooms").document(cleanRoomId), roomData)
                batch.set(joinMetaRef, joinMetaData)
                batch.set(usageRef, usageData)
                try {
                    batch.commit().await()
                } catch (batchErr: Throwable) {
                    throw IllegalStateException(
                        "[Step: rooms+joinMeta+usage batch | $diagMeta] ${batchErr.localizedMessage ?: batchErr.message}",
                        batchErr
                    )
                }
            }

            val memberData = hashMapOf(
                "uid" to leaderUid,
                "roomId" to cleanRoomId,
                "fullName" to profile.fullName.trim().ifBlank { "Mutawwif / Ketua" }.take(80),
                "vehicleType" to profile.vehicleType.name,
                "vehicleDetail" to profile.displayVehicleLabel.take(80),
                "licensePlate" to profile.licensePlate.ifBlank { "KLOTER-01" }.take(24),
                "role" to UserRole.TOUR_LEADER.name,
                "isSweeper" to false,
                "avatarPreset" to profile.avatarPreset.name,
                "conditionStatus" to MemberConditionStatus.AMAN.name,
                "connectionStatus" to ConnectionStatus.CONNECTED.name,
                "lastLocationText" to "GPS Aktif",
                "latitude" to safeInitLat,
                "longitude" to safeInitLng,
                "speedKmh" to 0,
                "heading" to 0,
                "accuracyMeters" to 15,
                "routeProgress" to 0.05,
                "xFraction" to 0.14,
                "yFraction" to 0.86,
                "joinedAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            try {
                db.collection("rooms").document(cleanRoomId)
                    .collection("members").document(leaderUid)
                    .set(memberData).await()
            } catch (memberErr: Throwable) {
                val ctxInfo =
                    "[Step: members/$leaderUid | roomId=$cleanRoomId | email=$leaderEmail | verified=${refreshedUser.isEmailVerified} | admin=$isAdmin]"
                throw IllegalStateException("$ctxInfo ${memberErr.localizedMessage ?: memberErr.message}", memberErr)
            }

            routeConfig.checkpoints.forEach { cp ->
                addCheckpoint(cleanRoomId, leaderUid, cp)
            }
            Unit
        }
    }

    suspend fun joinSyncedRoom(
        roomId: String,
        uid: String,
        profile: VehicleProfile,
        initialLat: Double,
        initialLng: Double,
        roomPassword: String = ""
    ): Result<UserRole> {
        val db = getFirestore() ?: return Result.failure(IllegalStateException("Firestore unavailable"))
        val cleanRoomId = normalizeRoomId(roomId)
        return runCatching {
            val roomRef = db.collection("rooms").document(cleanRoomId)
            val memberRef = roomRef.collection("members").document(uid)
            val joinMetaRef = db.collection("room_join_meta").document(cleanRoomId)

            val existingMember = runCatching {
                memberRef.get(Source.SERVER).await()
            }.getOrElse { memberRef.get().await() }

            if (existingMember.exists()) {
                val snap = runCatching {
                    roomRef.get(Source.SERVER).await()
                }.getOrElse { roomRef.get().await() }
                if (!snap.exists()) {
                    throw IllegalArgumentException("Room $cleanRoomId tidak ditemukan di server.")
                }
                if (snap.getString("status") == "FINISHED") {
                    throw IllegalStateException("Perjalanan pada Room $cleanRoomId sudah berakhir.")
                }
                val expiresAtMs = snap.getLong("expiresAtMs") ?: 0L
                val nowMs = System.currentTimeMillis()
                if (expiresAtMs > 0L && nowMs >= expiresAtMs) {
                    throw IllegalStateException("Masa aktif Room $cleanRoomId (12 jam Layanan Gratis) sudah berakhir.")
                }
                val leaderUid = snap.getString("leaderUid").orEmpty()
                val defaultRole = if (leaderUid == uid) UserRole.TOUR_LEADER else UserRole.MEMBER
                val existingRole = runCatching {
                    UserRole.valueOf(existingMember.getString("role") ?: defaultRole.name)
                }.getOrDefault(defaultRole)
                memberRef.update(
                    mapOf(
                        "fullName" to profile.fullName.trim().ifBlank { "Jamaah" }.take(80),
                        "vehicleType" to profile.vehicleType.name,
                        "vehicleDetail" to profile.displayVehicleLabel.take(80),
                        "licensePlate" to profile.licensePlate.ifBlank { "JAMAAH" }.take(24),
                        "avatarPreset" to profile.avatarPreset.name,
                        "conditionStatus" to MemberConditionStatus.AMAN.name,
                        "connectionStatus" to ConnectionStatus.CONNECTED.name,
                        "lastLocationText" to "GPS Aktif",
                        "latitude" to initialLat,
                        "longitude" to initialLng,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                return@runCatching existingRole
            }

            // Non-member: do NOT read /rooms/{roomId} before joining; inspect non-PII room_join_meta instead.
            val metaSnap = runCatching {
                joinMetaRef.get(Source.SERVER).await()
            }.getOrElse {
                runCatching { joinMetaRef.get().await() }.getOrNull()
            }

            val metaLeaderUid = if (metaSnap != null && metaSnap.exists()) {
                if (metaSnap.getString("status") == "FINISHED") {
                    throw IllegalStateException("Perjalanan pada Room $cleanRoomId sudah berakhir.")
                }
                val expiresAtMs = metaSnap.getLong("expiresAtMs") ?: 0L
                val nowMs = System.currentTimeMillis()
                if (expiresAtMs > 0L && nowMs >= expiresAtMs) {
                    throw IllegalStateException("Masa aktif Room $cleanRoomId (12 jam Layanan Gratis) sudah berakhir.")
                }
                val leaderFromMeta = metaSnap.getString("leaderUid").orEmpty()
                val requiresPassword = metaSnap.getBoolean("requiresPassword") ?: false
                val expectedHash = metaSnap.getString("passwordHash").orEmpty().trim()
                if (leaderFromMeta != uid && requiresPassword && expectedHash.isNotEmpty()) {
                    val providedPassword = roomPassword.trim()
                    if (providedPassword.isEmpty()) {
                        throw IllegalArgumentException(
                            "Room $cleanRoomId dilindungi password. Masukkan password room dari pembuat room."
                        )
                    }
                    if (computeRoomPasswordHash(providedPassword) != expectedHash) {
                        throw IllegalArgumentException(
                            "Password room tidak sesuai. Periksa kembali atau minta password terbaru dari pembuat room."
                        )
                    }
                }
                leaderFromMeta
            } else {
                ""
            }

            val role = if (metaLeaderUid == uid) UserRole.TOUR_LEADER else UserRole.MEMBER
            val memberData = hashMapOf(
                "uid" to uid,
                "roomId" to cleanRoomId,
                "fullName" to profile.fullName.trim().ifBlank { "Jamaah" }.take(80),
                "vehicleType" to profile.vehicleType.name,
                "vehicleDetail" to profile.displayVehicleLabel.take(80),
                "licensePlate" to profile.licensePlate.ifBlank { "JAMAAH" }.take(24),
                "role" to role.name,
                "isSweeper" to false,
                "avatarPreset" to profile.avatarPreset.name,
                "conditionStatus" to MemberConditionStatus.AMAN.name,
                "connectionStatus" to ConnectionStatus.CONNECTED.name,
                "lastLocationText" to "GPS Aktif",
                "latitude" to initialLat,
                "longitude" to initialLng,
                "speedKmh" to 0,
                "heading" to 0,
                "accuracyMeters" to 20,
                "routeProgress" to 0.05,
                "xFraction" to 0.2,
                "yFraction" to 0.8,
                "joinedAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val batch = db.batch()
            batch.set(memberRef, memberData)
            batch.update(
                roomRef,
                mapOf(
                    "memberCount" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            try {
                batch.commit().await()
            } catch (e: Throwable) {
                val ffe = e as? FirebaseFirestoreException ?: (e.cause as? FirebaseFirestoreException)
                if (ffe != null) {
                    when (ffe.code) {
                        FirebaseFirestoreException.Code.NOT_FOUND ->
                            throw IllegalArgumentException("Room $cleanRoomId tidak ditemukan di server.")
                        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                            throw IllegalStateException(
                                "Tidak dapat bergabung ke Room $cleanRoomId. Pastikan ID room, password, kapasitas peserta, atau masa aktif room masih berlaku."
                            )
                        else -> {}
                    }
                }
                throw e
            }
            role
        }
    }

    suspend fun leaveSyncedRoom(roomId: String, uid: String): Result<Unit> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val cleanRoomId = normalizeRoomId(roomId)
        val cleanUid = uid.trim()
        if (cleanRoomId.isBlank() || cleanUid.isBlank()) {
            return Result.failure(IllegalArgumentException("ID Room atau UID tidak valid."))
        }
        return runCatching {
            val roomRef = db.collection("rooms").document(cleanRoomId)
            val memberRef = roomRef.collection("members").document(cleanUid)
            db.runTransaction { tx ->
                val rSnap = tx.get(roomRef)
                val mSnap = tx.get(memberRef)
                if (!rSnap.exists()) {
                    throw IllegalArgumentException("Room $cleanRoomId tidak ditemukan.")
                }
                if (rSnap.getString("leaderUid") == cleanUid) {
                    throw IllegalStateException(
                        "Pembuat room tidak dapat keluar sebagai anggota. Gunakan tombol Selesai untuk mengakhiri safar."
                    )
                }
                if (mSnap.exists()) {
                    tx.delete(memberRef)
                    val currentCount = (rSnap.getLong("memberCount") ?: 1L).toInt()
                    if (rSnap.getString("status") == "ACTIVE" && currentCount > 1) {
                        tx.update(
                            roomRef,
                            mapOf(
                                "memberCount" to (currentCount - 1),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }
                Unit
            }.await()
        }
    }

    fun subscribeToRoom(
        roomId: String,
        currentUid: String,
        onRoomHeader: (SyncedRoomHeader) -> Unit,
        onMembers: (List<ConvoyMember>) -> Unit,
        onCheckpoints: (List<RestCheckpoint>) -> Unit,
        onMessages: (List<RoomMessage>) -> Unit,
        onActivities: (List<RoomActivityItem>) -> Unit = {},
        onActivityProgress: (Map<String, RoomActivityMemberProgress>) -> Unit = {},
        onRemovedFromRoom: () -> Unit = {}
    ): () -> Unit {
        val db = getFirestore() ?: return {}
        val cleanRoomId = normalizeRoomId(roomId)
        val regs = mutableListOf<ListenerRegistration>()
        var hasSeenSelfInMembers = false
        var notifiedRemoved = false
        var knownLeaderUid = ""

        fun notifyRemovedOnce() {
            if (notifiedRemoved) return
            notifiedRemoved = true
            onRemovedFromRoom()
        }

        var lastEncodedPolyline: String? = null
        var lastOriginLat = Double.NaN
        var lastOriginLng = Double.NaN
        var lastDestLat = Double.NaN
        var lastDestLng = Double.NaN
        var lastWaypoints: List<com.konvoiku.touring.model.RoutePoint> = emptyList()
        var lastRawInstructions: List<*>? = null
        var lastParsedInstructions: List<RouteInstruction> = emptyList()

        regs += db.collection("rooms").document(cleanRoomId)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    if (hasSeenSelfInMembers && err.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        notifyRemovedOnce()
                    }
                    return@addSnapshotListener
                }
                if (snap == null || !snap.exists()) return@addSnapshotListener
                knownLeaderUid = snap.getString("leaderUid") ?: knownLeaderUid
                val rawEncoded = snap.getString("encodedPolyline").orEmpty()
                val originLat = snap.getDouble("originLat") ?: 21.4180
                val originLng = snap.getDouble("originLng") ?: 39.8275
                val destLat = snap.getDouble("destLat") ?: 21.4225
                val destLng = snap.getDouble("destLng") ?: 39.8262
                val waypoints = if (rawEncoded == lastEncodedPolyline &&
                    originLat == lastOriginLat &&
                    originLng == lastOriginLng &&
                    destLat == lastDestLat &&
                    destLng == lastDestLng &&
                    lastWaypoints.isNotEmpty()
                ) {
                    lastWaypoints
                } else {
                    val decoded = GeoUtils.decodePolyline(rawEncoded)
                    val nextWp = if (decoded.size >= 2) {
                        GeoUtils.toRoutePoints(decoded)
                    } else {
                        listOf(
                            com.konvoiku.touring.model.RoutePoint(0.14f, 0.86f, originLat, originLng),
                            com.konvoiku.touring.model.RoutePoint(0.86f, 0.14f, destLat, destLng)
                        )
                    }
                    lastEncodedPolyline = rawEncoded
                    lastOriginLat = originLat
                    lastOriginLng = originLng
                    lastDestLat = destLat
                    lastDestLng = destLng
                    lastWaypoints = nextWp
                    nextWp
                }
                val rawInstList = snap.get("routeInstructions") as? List<*>
                val parsedInstructions = if (rawInstList == lastRawInstructions) {
                    lastParsedInstructions
                } else {
                    val parsed = rawInstList.orEmpty().mapNotNull { item ->
                        val map = item as? Map<*, *> ?: return@mapNotNull null
                        val lat = ((map["lat"] as? Number) ?: (map["latitude"] as? Number))
                            ?.toDouble()?.takeIf { it.isFinite() } ?: return@mapNotNull null
                        val lng = ((map["lng"] as? Number) ?: (map["longitude"] as? Number))
                            ?.toDouble()?.takeIf { it.isFinite() } ?: return@mapNotNull null
                        val offsetMeters = ((map["offsetMeters"] as? Number) ?: (map["routeOffsetInMeters"] as? Number))
                            ?.toInt() ?: 0
                        RouteInstruction(
                            latitude = lat,
                            longitude = lng,
                            routeOffsetInMeters = offsetMeters,
                            maneuver = (map["maneuver"] as? String)?.ifBlank { "STRAIGHT" } ?: "STRAIGHT",
                            message = (map["message"] as? String).orEmpty(),
                            street = (map["street"] as? String).orEmpty()
                        )
                    }
                    lastRawInstructions = rawInstList
                    lastParsedInstructions = parsed
                    parsed
                }
                val parsedDestName = snap.getString("destinationName") ?: "Masjidil Haram (Ka'bah)"
                val parsedDestAddr = snap.getString("destinationAddress") ?: ""
                val rawStops = snap.get("destinationStops") as? List<*>
                val parsedStops = rawStops.orEmpty().mapIndexedNotNull { idx, item ->
                    val m = item as? Map<*, *> ?: return@mapIndexedNotNull null
                    val lat = (m["latitude"] as? Number)?.toDouble()?.takeIf { it.isFinite() }
                        ?: return@mapIndexedNotNull null
                    val lng = (m["longitude"] as? Number)?.toDouble()?.takeIf { it.isFinite() }
                        ?: return@mapIndexedNotNull null
                    val name = (m["name"] as? String)?.trim().orEmpty()
                    if (name.isEmpty()) return@mapIndexedNotNull null
                    DestinationStop(
                        id = (m["id"] as? String)?.trim().orEmpty().ifBlank { "stop-${idx + 1}" },
                        name = name,
                        address = (m["address"] as? String).orEmpty(),
                        latitude = lat,
                        longitude = lng
                    )
                }.ifEmpty {
                    listOf(
                        DestinationStop(
                            id = "stop-default-1",
                            name = parsedDestName,
                            address = parsedDestAddr,
                            latitude = destLat,
                            longitude = destLng
                        )
                    )
                }
                val leaderUid = snap.getString("leaderUid") ?: ""
                val cfg = ConvoyRouteConfig(
                    originName = snap.getString("originName")?.takeIf { it.isNotBlank() } ?: "Hotel Area Ajyad Makkah",
                    originAddress = snap.getString("originAddress") ?: "",
                    originLockedByLeader = true,
                    destinationName = parsedDestName,
                    destinationAddress = parsedDestAddr,
                    destinationStops = parsedStops,
                    estimatedDurationMillis = (snap.getLong("estimatedDurationMillis") ?: 0L).coerceAtLeast(0L),
                    routePreference = RoutePreference.fromId(snap.getString("routePreference")),
                    waypoints = waypoints,
                    routeInstructions = parsedInstructions,
                    checkpoints = emptyList(),
                    totalRouteMeters = (snap.getLong("totalRouteMeters") ?: 1800L).toInt(),
                    offRouteToleranceMeters = (snap.getLong("offRouteToleranceMeters") ?: 50L).toInt(),
                    maxStragglerDistanceMeters = (snap.getLong("maxStragglerDistanceMeters") ?: 1000L).toInt(),
                    soundAlertEnabled = snap.getBoolean("soundAlertEnabled") ?: true
                )
                val sos = SosEmergencyState(
                    isActive = snap.getBoolean("sosActive") ?: false,
                    senderId = snap.getString("sosSenderUid") ?: "",
                    senderName = snap.getString("sosSenderName") ?: "",
                    senderVehicle = snap.getString("sosSenderVehicle") ?: "",
                    latitude = snap.getDouble("sosLat") ?: 0.0,
                    longitude = snap.getDouble("sosLng") ?: 0.0,
                    locationText = snap.getString("sosLocationText") ?: "",
                    triggeredAtLabel = snap.getString("sosTriggeredAtLabel") ?: ""
                )
                val broadcastId = snap.getString("priorityBroadcastId") ?: ""
                val broadcastActive = snap.getBoolean("priorityBroadcastActive") ?: false
                val broadcast = if (broadcastActive || broadcastId.isNotBlank()) {
                    PriorityBroadcast(
                        isActive = broadcastActive,
                        id = broadcastId,
                        title = snap.getString("priorityBroadcastTitle") ?: "",
                        message = snap.getString("priorityBroadcastMessage") ?: "",
                        senderName = snap.getString("priorityBroadcastSenderName") ?: "",
                        atLabel = snap.getString("priorityBroadcastAtLabel") ?: ""
                    )
                } else null
                val ownerTier = PlanTier.fromId(snap.getString("ownerPlanTier"))
                val maxMembersAllowed = (snap.getLong("maxMembersAllowed")
                    ?: SubscriptionPlanCatalog.entitlements(ownerTier).maxMembersPerRoom.toLong()).toInt()
                val memberCount = (snap.getLong("memberCount") ?: 1L).toInt().coerceAtLeast(1)
                val expiresAtMs = (snap.getLong("expiresAtMs") ?: 0L).coerceAtLeast(0L)
                val coMutawwifUids = (snap.get("coMutawwifUids") as? List<*>)
                    ?.mapNotNull { it as? String }
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() && it.length <= 128 && it != leaderUid }
                    ?.distinct()
                    ?.take(5)
                    .orEmpty()
                onRoomHeader(
                    SyncedRoomHeader(
                        roomId = snap.getString("roomId") ?: cleanRoomId,
                        roomTitle = snap.getString("roomTitle") ?: "Rombongan Safar Live",
                        roomPassword = snap.getString("roomPassword") ?: "",
                        leaderUid = leaderUid,
                        coLeaderUid = snap.getString("coLeaderUid") ?: "",
                        actingLeaderUid = snap.getString("actingLeaderUid")?.ifBlank { leaderUid } ?: leaderUid,
                        coMutawwifUids = coMutawwifUids,
                        leaderTroubleActive = snap.getBoolean("leaderTroubleActive") ?: false,
                        leaderTroubleReason = snap.getString("leaderTroubleReason") ?: "",
                        status = if (snap.getString("status") == "FINISHED") "FINISHED" else "ACTIVE",
                        ownerPlanTier = ownerTier,
                        maxMembersAllowed = maxMembersAllowed,
                        memberCount = memberCount,
                        expiresAtMs = expiresAtMs,
                        routeConfig = cfg,
                        sosState = sos,
                        priorityBroadcast = broadcast
                    )
                )
            }

        regs += db.collection("rooms").document(cleanRoomId)
            .collection("members")
            .whereEqualTo("roomId", cleanRoomId)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    if (hasSeenSelfInMembers) {
                        notifyRemovedOnce()
                    }
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val members = snap.documents.mapIndexed { idx, doc ->
                    val uid = doc.getString("uid") ?: doc.id
                    val updatedTs = doc.getTimestamp("updatedAt")
                    ConvoyMember(
                        id = uid,
                        fullName = doc.getString("fullName") ?: "Jamaah",
                        vehicleType = runCatching {
                            VehicleType.valueOf(doc.getString("vehicleType") ?: "MOBIL")
                        }.getOrDefault(VehicleType.MOBIL),
                        vehicleDetail = doc.getString("vehicleDetail") ?: "",
                        licensePlate = doc.getString("licensePlate") ?: "",
                        emergencyContact = "",
                        role = runCatching {
                            UserRole.valueOf(doc.getString("role") ?: "MEMBER")
                        }.getOrDefault(UserRole.MEMBER),
                        joinedAtLabel = formatTimestamp(doc.getTimestamp("joinedAt"), "Aktif"),
                        isCurrentUser = uid == currentUid,
                        isSweeper = doc.getBoolean("isSweeper") ?: false,
                        lastUpdatedEpochMs = updatedTs?.toDate()?.time ?: 0L,
                        avatarPreset = runCatching {
                            AvatarPreset.valueOf(doc.getString("avatarPreset") ?: "HELMET_TOURING")
                        }.getOrDefault(AvatarPreset.HELMET_TOURING),
                        conditionStatus = runCatching {
                            MemberConditionStatus.valueOf(doc.getString("conditionStatus") ?: "AMAN")
                        }.getOrDefault(MemberConditionStatus.AMAN),
                        connectionStatus = runCatching {
                            ConnectionStatus.valueOf(doc.getString("connectionStatus") ?: "CONNECTED")
                        }.getOrDefault(ConnectionStatus.CONNECTED),
                        lastLocationText = doc.getString("lastLocationText") ?: "GPS Live",
                        lastUpdatedLabel = formatTimestamp(updatedTs, "Baru saja"),
                        convoyOrderRank = idx + 1,
                        mapPosition = MapPosition(
                            routeProgress = (doc.getDouble("routeProgress") ?: 0.05).toFloat(),
                            xFraction = (doc.getDouble("xFraction") ?: 0.5).toFloat(),
                            yFraction = (doc.getDouble("yFraction") ?: 0.5).toFloat(),
                            latitude = doc.getDouble("latitude") ?: 21.4225,
                            longitude = doc.getDouble("longitude") ?: 39.8262,
                            speedKmh = (doc.getLong("speedKmh") ?: 0L).toInt(),
                            heading = (doc.getLong("heading") ?: 0L).toInt(),
                            accuracyMeters = (doc.getLong("accuracyMeters") ?: 20L).toInt()
                        )
                    )
                }
                val hasSelf = currentUid.isNotBlank() && members.any { it.isCurrentUser }
                if (hasSelf) {
                    hasSeenSelfInMembers = true
                } else if (hasSeenSelfInMembers && currentUid.isNotBlank() && (knownLeaderUid.isBlank() || currentUid != knownLeaderUid)) {
                    notifyRemovedOnce()
                    return@addSnapshotListener
                }
                onMembers(members)
            }

        regs += db.collection("rooms").document(cleanRoomId)
            .collection("checkpoints")
            .whereEqualTo("roomId", cleanRoomId)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    if (hasSeenSelfInMembers && err.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        notifyRemovedOnce()
                    }
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val cps = snap.documents.map { doc ->
                    RestCheckpoint(
                        id = doc.getString("id") ?: doc.id,
                        name = doc.getString("name") ?: "Titik Kumpul",
                        xFraction = (doc.getDouble("xFraction") ?: 0.5).toFloat(),
                        yFraction = (doc.getDouble("yFraction") ?: 0.5).toFloat(),
                        latitude = doc.getDouble("latitude") ?: 21.4225,
                        longitude = doc.getDouble("longitude") ?: 39.8262
                    )
                }
                onCheckpoints(cps)
            }

        regs += db.collection("rooms").document(cleanRoomId)
            .collection("messages")
            .whereEqualTo("roomId", cleanRoomId)
            .addSnapshotListener { snap, _ ->
                if (snap == null) return@addSnapshotListener
                val msgs = snap.documents.sortedBy {
                    it.getTimestamp("createdAt")?.toDate()?.time ?: 0L
                }.takeLast(80).map { doc ->
                    val senderUid = doc.getString("senderUid") ?: ""
                    RoomMessage(
                        id = doc.getString("id") ?: doc.id,
                        senderId = senderUid,
                        senderName = doc.getString("senderName") ?: "Jamaah",
                        senderVehicle = doc.getString("senderVehicle") ?: "",
                        type = runCatching {
                            ChatMessageType.valueOf(doc.getString("type") ?: "TEXT")
                        }.getOrDefault(ChatMessageType.TEXT),
                        textContent = doc.getString("textContent") ?: "",
                        timestampLabel = doc.getString("timestampLabel") ?: "Baru saja",
                        voiceDurationSec = (doc.getLong("voiceDurationSec") ?: 0L).toInt(),
                        voiceAudioDataUrl = doc.getString("voiceAudioDataUrl")
                            ?.takeIf { it.startsWith("data:audio/") && it.length <= 350_000 },
                        isFromCurrentUser = senderUid == currentUid,
                        senderAvatarPreset = runCatching {
                            AvatarPreset.valueOf(doc.getString("senderAvatarPreset") ?: "HELMET_TOURING")
                        }.getOrDefault(AvatarPreset.HELMET_TOURING)
                    )
                }
                onMessages(msgs)
            }

        regs += db.collection("rooms").document(cleanRoomId)
            .collection("activities")
            .whereEqualTo("roomId", cleanRoomId)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    if (hasSeenSelfInMembers && err.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        notifyRemovedOnce()
                    }
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val items = snap.documents.map { doc ->
                    RoomActivityItem(
                        id = doc.getString("id") ?: doc.id,
                        title = doc.getString("title") ?: "Kegiatan Umroh",
                        timeLabel = doc.getString("timeLabel") ?: "",
                        locationNote = doc.getString("locationNote") ?: "",
                        orderIndex = (doc.getLong("orderIndex") ?: 0L).toInt(),
                        createdByUid = doc.getString("createdByUid") ?: "",
                        createdAtMs = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
                        updatedAtMs = doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                    )
                }.sortedWith(compareBy<RoomActivityItem> { it.orderIndex }.thenBy { it.createdAtMs })
                onActivities(items)
            }

        regs += db.collection("rooms").document(cleanRoomId)
            .collection("activityProgress")
            .whereEqualTo("roomId", cleanRoomId)
            .addSnapshotListener { snap, _ ->
                if (snap == null) return@addSnapshotListener
                val progressMap = linkedMapOf<String, RoomActivityMemberProgress>()
                snap.documents.forEach { doc ->
                    val uid = doc.getString("uid") ?: doc.id
                    val completedIds = (doc.get("completedActivityIds") as? List<*>)
                        ?.mapNotNull { it as? String }
                        ?.filter { it.isNotBlank() }
                        .orEmpty()
                    val recordMap = linkedMapOf<String, String>()
                    val rawRecords = (doc.get("completedRecords") as? List<*>)
                        ?.mapNotNull { it as? String }
                        .orEmpty()
                    rawRecords.forEach { rec ->
                        val parts = rec.split("|", limit = 2)
                        val actId = parts.getOrNull(0)?.trim().orEmpty()
                        val time = parts.getOrNull(1)?.trim().orEmpty()
                        if (actId.isNotEmpty() && time.isNotEmpty()) {
                            recordMap[actId] = time
                        }
                    }
                    progressMap[uid] = RoomActivityMemberProgress(
                        uid = uid,
                        memberName = doc.getString("memberName") ?: "Jamaah",
                        completedActivityIds = completedIds,
                        completedAtByActivity = recordMap,
                        updatedAtMs = doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                    )
                }
                onActivityProgress(progressMap)
            }

        return { regs.forEach { it.remove() } }
    }

    fun updateRouteConfig(roomId: String, config: ConvoyRouteConfig) {
        val db = getFirestore() ?: return
        val cleanRoomId = normalizeRoomId(roomId)
        val origin = config.waypoints.firstOrNull()
        val dest = config.waypoints.lastOrNull()
        val encoded = GeoUtils.encodePolyline(
            config.waypoints.map { LatLngGeo(it.latitude, it.longitude) }
        ).take(16000)
        val stopsPayload = config.destinationStops
            .take(12)
            .mapIndexed { idx, s ->
                val sName = s.name.trim().ifBlank { "Tujuan ${idx + 1}" }.take(120)
                val sAddr = s.address.trim().ifBlank {
                    String.format(Locale.US, "%s · %.4f, %.4f", sName, s.latitude, s.longitude)
                }.take(240)
                hashMapOf<String, Any>(
                    "id" to s.id.trim().ifBlank { "stop-${idx + 1}" }.take(64),
                    "name" to sName,
                    "address" to sAddr,
                    "latitude" to s.latitude,
                    "longitude" to s.longitude
                )
            }
        val safeDestName = config.destinationName.trim().ifBlank { "Masjidil Haram (Ka'bah)" }.take(120)
        val safeDestAddr = config.destinationAddress.trim().ifBlank {
            String.format(Locale.US, "%s · %.4f, %.4f", safeDestName, dest?.latitude ?: 21.4225, dest?.longitude ?: 39.8262)
        }.take(240)
        val updates = hashMapOf<String, Any>(
            "originName" to config.originName.take(120),
            "originAddress" to config.originAddress.take(240),
            "destinationName" to safeDestName,
            "destinationAddress" to safeDestAddr,
            "destinationStops" to stopsPayload,
            "encodedPolyline" to encoded,
            "routePreference" to config.routePreference.id,
            "routeInstructions" to GeoUtils.compactInstructionsForSync(config.routeInstructions),
            "totalRouteMeters" to config.totalRouteMeters.coerceIn(100, 5_000_000),
            "estimatedDurationMillis" to config.estimatedDurationMillis.coerceIn(0L, 604_800_000L),
            "offRouteToleranceMeters" to config.offRouteToleranceMeters.coerceIn(10, 5000),
            "maxStragglerDistanceMeters" to config.maxStragglerDistanceMeters.coerceIn(100, 50000),
            "soundAlertEnabled" to config.soundAlertEnabled,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (origin != null) {
            updates["originLat"] = origin.latitude
            updates["originLng"] = origin.longitude
        }
        if (dest != null) {
            updates["destLat"] = dest.latitude
            updates["destLng"] = dest.longitude
        }
        db.collection("rooms").document(cleanRoomId).update(updates)
    }

    fun updateRouteSettings(
        roomId: String,
        offRouteToleranceMeters: Int? = null,
        maxStragglerDistanceMeters: Int? = null,
        soundAlertEnabled: Boolean? = null
    ) {
        val db = getFirestore() ?: return
        val cleanRoomId = normalizeRoomId(roomId)
        val updates = hashMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
        if (offRouteToleranceMeters != null) {
            updates["offRouteToleranceMeters"] = offRouteToleranceMeters.coerceIn(10, 5000)
        }
        if (maxStragglerDistanceMeters != null) {
            updates["maxStragglerDistanceMeters"] = maxStragglerDistanceMeters.coerceIn(100, 50000)
        }
        if (soundAlertEnabled != null) {
            updates["soundAlertEnabled"] = soundAlertEnabled
        }
        if (updates.size > 1) {
            db.collection("rooms").document(cleanRoomId).update(updates)
        }
    }

    fun addCheckpoint(roomId: String, uid: String, cp: RestCheckpoint) {
        val db = getFirestore() ?: return
        val cleanRoomId = normalizeRoomId(roomId)
        db.collection("rooms").document(cleanRoomId)
            .collection("checkpoints").document(cp.id)
            .set(
                mapOf(
                    "id" to cp.id,
                    "roomId" to cleanRoomId,
                    "createdByUid" to uid,
                    "name" to cp.name.take(100),
                    "latitude" to cp.latitude,
                    "longitude" to cp.longitude,
                    "xFraction" to cp.xFraction.toDouble().coerceIn(0.0, 1.0),
                    "yFraction" to cp.yFraction.toDouble().coerceIn(0.0, 1.0),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
    }

    fun removeCheckpoint(roomId: String, checkpointId: String) {
        val db = getFirestore() ?: return
        val cleanRoomId = normalizeRoomId(roomId)
        db.collection("rooms").document(cleanRoomId)
            .collection("checkpoints").document(checkpointId)
            .delete()
    }

    fun sendMessage(roomId: String, senderUid: String, msg: RoomMessage) {
        val db = getFirestore() ?: return
        val payload = hashMapOf<String, Any>(
            "id" to msg.id,
            "roomId" to roomId,
            "senderUid" to senderUid,
            "senderName" to msg.senderName.take(80),
            "senderVehicle" to msg.senderVehicle.take(80),
            "senderAvatarPreset" to msg.senderAvatarPreset.name,
            "type" to msg.type.name,
            "textContent" to msg.textContent.take(500),
            "voiceDurationSec" to msg.voiceDurationSec.coerceIn(0, 600),
            "timestampLabel" to msg.timestampLabel.take(32),
            "createdAt" to FieldValue.serverTimestamp()
        )
        val audioData = msg.voiceAudioDataUrl
        if (!audioData.isNullOrBlank() && audioData.startsWith("data:audio/") && audioData.length <= 345_000) {
            payload["voiceAudioDataUrl"] = audioData
        }
        db.collection("rooms").document(roomId)
            .collection("messages").document(msg.id)
            .set(payload)
    }

    fun triggerSos(roomId: String, sos: SosEmergencyState, uid: String) {
        val db = getFirestore() ?: return
        db.collection("rooms").document(roomId).update(
            mapOf(
                "sosActive" to true,
                "sosSenderUid" to uid,
                "sosSenderName" to sos.senderName.take(80),
                "sosSenderVehicle" to sos.senderVehicle.take(80),
                "sosLat" to sos.latitude,
                "sosLng" to sos.longitude,
                "sosLocationText" to sos.locationText.take(160),
                "sosTriggeredAtLabel" to sos.triggeredAtLabel.take(32),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        updateMemberCondition(roomId, uid, MemberConditionStatus.SOS)
    }

    fun resolveSos(roomId: String, uid: String) {
        val db = getFirestore() ?: return
        db.collection("rooms").document(roomId).update(
            mapOf(
                "sosActive" to false,
                "sosSenderUid" to "",
                "sosSenderName" to "",
                "sosSenderVehicle" to "",
                "sosLat" to 0.0,
                "sosLng" to 0.0,
                "sosLocationText" to "",
                "sosTriggeredAtLabel" to "",
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        updateMemberCondition(roomId, uid, MemberConditionStatus.AMAN)
    }

    fun updateMemberCondition(roomId: String, uid: String, status: MemberConditionStatus) {
        val db = getFirestore() ?: return
        db.collection("rooms").document(roomId)
            .collection("members").document(uid)
            .update(
                mapOf(
                    "conditionStatus" to status.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
    }

    fun assignSweeper(roomId: String, targetMemberUid: String, allMemberUids: List<String>) {
        val db = getFirestore() ?: return
        allMemberUids.forEach { memberUid ->
            db.collection("rooms").document(roomId)
                .collection("members").document(memberUid)
                .update(
                    mapOf(
                        "isSweeper" to (memberUid == targetMemberUid),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
        }
    }

    suspend fun finishRoomIfLeader(roomId: String, uid: String) {
        val db = getFirestore() ?: return
        val cleanRoomId = normalizeRoomId(roomId)
        runCatching {
            val roomRef = db.collection("rooms").document(cleanRoomId)
            val snap = roomRef.get().await()
            val isCreator = snap.exists() && snap.getString("leaderUid") == uid
            if (isCreator && snap.getString("status") != "FINISHED") {
                roomRef.update(
                    mapOf(
                        "status" to "FINISHED",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                runCatching {
                    val metaRef = db.collection("room_join_meta").document(cleanRoomId)
                    val metaSnap = metaRef.get().await()
                    if (metaSnap.exists()) {
                        metaRef.update(
                            mapOf(
                                "status" to "FINISHED",
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                }
            }
        }
    }

    suspend fun updateCoLeaderUid(roomId: String, coLeaderUid: String): Boolean {
        val db = getFirestore() ?: return false
        return runCatching {
            db.collection("rooms").document(normalizeRoomId(roomId)).update(
                mapOf(
                    "coLeaderUid" to coLeaderUid.take(128),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            true
        }.getOrDefault(false)
    }

    suspend fun toggleRoomCoMutawwif(
        roomId: String,
        targetUid: String,
        grant: Boolean
    ): Result<List<String>> {
        val db = getFirestore() ?: return Result.failure(IllegalStateException("Firestore unavailable"))
        val cleanRoomId = normalizeRoomId(roomId)
        val cleanTarget = targetUid.trim().take(128)
        if (cleanRoomId.isBlank() || cleanTarget.isBlank()) {
            return Result.failure(IllegalArgumentException("ID Room atau UID anggota tidak valid."))
        }
        return runCatching {
            val roomRef = db.collection("rooms").document(cleanRoomId)
            db.runTransaction { tx ->
                val snap = tx.get(roomRef)
                if (!snap.exists()) {
                    throw IllegalArgumentException("Room $cleanRoomId tidak ditemukan.")
                }
                val leaderUid = snap.getString("leaderUid").orEmpty()
                val existing = (snap.get("coMutawwifUids") as? List<*>)
                    ?.mapNotNull { it as? String }
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() && it.length <= 128 && it != leaderUid }
                    ?.distinct()
                    ?.take(5)
                    .orEmpty()

                if (cleanTarget == leaderUid) {
                    return@runTransaction existing
                }

                val updated = if (grant) {
                    if (existing.contains(cleanTarget)) {
                        existing
                    } else {
                        if (existing.size >= 5) {
                            throw IllegalStateException("Maksimal 5 Co-Mutawwif dalam satu rombongan.")
                        }
                        existing + cleanTarget
                    }
                } else {
                    existing.filter { it != cleanTarget }
                }

                tx.update(
                    roomRef,
                    mapOf(
                        "coMutawwifUids" to updated,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                updated
            }.await()
        }
    }

    suspend fun triggerLeaderFailover(
        roomId: String,
        actingLeaderUid: String,
        reason: String
    ): Boolean {
        val db = getFirestore() ?: return false
        return runCatching {
            db.collection("rooms").document(roomId).update(
                mapOf(
                    "actingLeaderUid" to actingLeaderUid.take(128),
                    "leaderTroubleActive" to true,
                    "leaderTroubleReason" to reason.take(200),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            true
        }.getOrDefault(false)
    }

    suspend fun reclaimOriginalLeader(
        roomId: String,
        originalLeaderUid: String
    ): Boolean {
        val db = getFirestore() ?: return false
        return runCatching {
            db.collection("rooms").document(roomId).update(
                mapOf(
                    "actingLeaderUid" to originalLeaderUid.take(128),
                    "leaderTroubleActive" to false,
                    "leaderTroubleReason" to "",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            true
        }.getOrDefault(false)
    }

    suspend fun saveTripRecord(uid: String, record: TripHistoryRecord) {
        val db = getFirestore() ?: return
        val safeId = record.id.replace(Regex("[^a-zA-Z0-9_-]"), "").take(64)
            .ifBlank { "trip-${System.currentTimeMillis()}" }
        val roomCode = record.roomId.trim().uppercase(Locale.ROOT).take(24)
            .ifBlank { "UMR-0000" }
        val validWaypoints = record.waypoints
            .filter { GeoUtils.hasValidGeoCoord(it.latitude, it.longitude) }
            .map { LatLngGeo(it.latitude, it.longitude) }
        val compactWaypoints = GeoUtils.downsampleLatLng(validWaypoints, 140)
        val encodedPolyline = if (compactWaypoints.size >= 2) {
            GeoUtils.encodePolyline(compactWaypoints).take(16384)
        } else {
            ""
        }

        val compactParticipants = record.participants.take(40).map { p ->
            hashMapOf<String, Any>(
                "id" to p.id.take(128),
                "fullName" to p.fullName.trim().ifBlank { "Jamaah" }.take(80),
                "vehicleType" to p.vehicleType.name,
                "vehicleDetail" to p.vehicleDetail.take(80),
                "licensePlate" to p.licensePlate.take(32),
                "role" to p.role.name,
                "isSweeper" to p.isSweeper,
                "avatarPreset" to p.avatarPreset.name
            )
        }

        runCatching {
            val data = hashMapOf<String, Any>(
                "id" to safeId,
                "ownerUid" to uid,
                "roomId" to roomCode,
                "tourTitle" to record.tourTitle.trim().ifBlank { "Safar Rombongan Umroh" }.take(100),
                "dateLabel" to record.dateLabel.take(32),
                "timeRangeLabel" to record.timeRangeLabel.take(32),
                "durationLabel" to record.durationLabel.take(32),
                "durationMinutes" to record.durationMinutes.coerceIn(0, 10080),
                "distanceKm" to record.distanceKm.coerceIn(0.0, 20000.0),
                "avgSpeedKmh" to record.avgSpeedKmh.coerceIn(0, 350),
                "maxSpeedKmh" to record.maxSpeedKmh.coerceIn(0, 350),
                "userRole" to record.userRole.name,
                "destinationName" to record.destinationName.take(120),
                "destinationAddress" to record.destinationAddress.take(240),
                "encodedPolyline" to encodedPolyline,
                "participants" to compactParticipants,
                "createdAt" to FieldValue.serverTimestamp()
            )
            db.collection("users").document(uid)
                .collection("trips").document(safeId)
                .set(data)
                .await()
        }
    }

    suspend fun loadUserTrips(uid: String): List<TripHistoryRecord> {
        val db = getFirestore() ?: return emptyList()
        return runCatching {
            val snap = db.collection("users").document(uid)
                .collection("trips")
                .whereEqualTo("ownerUid", uid)
                .get()
                .await()

            snap.documents
                .map { doc ->
                    val createdMs = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L
                    val encoded = doc.getString("encodedPolyline").orEmpty()
                    val decoded = GeoUtils.downsampleLatLng(GeoUtils.decodePolyline(encoded), 120)
                    val waypoints = if (decoded.size >= 2) {
                        GeoUtils.toRoutePoints(decoded)
                    } else {
                        emptyList()
                    }
                    val rawParticipants = doc.get("participants") as? List<*>
                    val restoredParticipants = rawParticipants.orEmpty().mapIndexedNotNull { idx, item ->
                        val m = item as? Map<*, *> ?: return@mapIndexedNotNull null
                        val name = (m["fullName"] as? String)?.trim().orEmpty()
                        if (name.isEmpty()) return@mapIndexedNotNull null
                        TripParticipantSummary(
                            id = (m["id"] as? String).orEmpty().ifBlank { "p-$idx" },
                            fullName = name,
                            vehicleType = runCatching {
                                VehicleType.valueOf((m["vehicleType"] as? String) ?: "MOBIL")
                            }.getOrDefault(VehicleType.MOBIL),
                            vehicleDetail = (m["vehicleDetail"] as? String).orEmpty(),
                            licensePlate = (m["licensePlate"] as? String).orEmpty(),
                            role = runCatching {
                                UserRole.valueOf((m["role"] as? String) ?: "MEMBER")
                            }.getOrDefault(UserRole.MEMBER),
                            isSweeper = (m["isSweeper"] as? Boolean) == true,
                            avatarPreset = runCatching {
                                AvatarPreset.valueOf((m["avatarPreset"] as? String) ?: "HELMET_TOURING")
                            }.getOrDefault(AvatarPreset.HELMET_TOURING)
                        )
                    }
                    val record = TripHistoryRecord(
                        id = doc.getString("id") ?: doc.id,
                        roomId = doc.getString("roomId") ?: "UMR-0000",
                        tourTitle = doc.getString("tourTitle") ?: "Safar Rombongan",
                        dateLabel = doc.getString("dateLabel") ?: "-",
                        timeRangeLabel = doc.getString("timeRangeLabel") ?: "-",
                        durationLabel = doc.getString("durationLabel") ?: "-",
                        durationMinutes = (doc.getLong("durationMinutes") ?: 0L).toInt(),
                        distanceKm = doc.getDouble("distanceKm") ?: 0.0,
                        avgSpeedKmh = (doc.getLong("avgSpeedKmh") ?: 0L).toInt(),
                        maxSpeedKmh = (doc.getLong("maxSpeedKmh") ?: 0L).toInt(),
                        userRole = runCatching {
                            UserRole.valueOf(doc.getString("userRole") ?: "MEMBER")
                        }.getOrDefault(UserRole.MEMBER),
                        destinationName = doc.getString("destinationName") ?: "Masjidil Haram (Ka'bah)",
                        destinationAddress = doc.getString("destinationAddress") ?: "",
                        waypoints = waypoints,
                        visitedCheckpoints = emptyList(),
                        participants = restoredParticipants
                    )
                    createdMs to record
                }
                .sortedByDescending { it.first }
                .take(40)
                .map { it.second }
        }.getOrDefault(emptyList())
    }

    suspend fun loadManasikProgress(uid: String): ManasikProgressState? {
        val db = getFirestore() ?: return null
        return runCatching {
            val snap = db.collection("users").document(uid)
                .collection("manasik")
                .whereEqualTo("ownerUid", uid)
                .get()
                .await()
            var umrah = ManasikGuideProgress()
            var haji = ManasikGuideProgress()
            snap.documents.forEach { doc ->
                val guideId = doc.getString("guideId") ?: doc.id
                val completed = (doc.get("completedStepIds") as? List<*>)
                    ?.mapNotNull { it as? String }
                    ?.filter { it.isNotBlank() }
                    .orEmpty()
                val checkIns = linkedMapOf<String, ManasikCheckInRecord>()
                val rawCheckIns = (doc.get("checkInRecords") as? List<*>)
                    ?.mapNotNull { it as? String }
                    .orEmpty()
                rawCheckIns.forEach { line ->
                    val parts = line.split("|")
                    if (parts.size >= 6) {
                        val stepId = parts[0].trim()
                        if (stepId.isNotEmpty()) {
                            checkIns[stepId] = ManasikCheckInRecord(
                                stepId = stepId,
                                landmarkName = parts[1].trim(),
                                checkedInAtLabel = parts[2].trim(),
                                distanceMeters = parts[3].trim().toIntOrNull() ?: 0,
                                latitude = parts[4].trim().toDoubleOrNull() ?: 21.4225,
                                longitude = parts[5].trim().toDoubleOrNull() ?: 39.8262
                            )
                        }
                    }
                }
                val guideProgress = ManasikGuideProgress(
                    completedStepIds = completed,
                    checkInRecords = checkIns,
                    updatedAtMs = doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                )
                if (guideId == ManasikGuideType.UMRAH.id) {
                    umrah = guideProgress
                } else if (guideId == ManasikGuideType.HAJI.id) {
                    haji = guideProgress
                }
            }
            ManasikProgressState(umrah = umrah, haji = haji)
        }.getOrNull()
    }

    suspend fun saveManasikProgress(
        uid: String,
        guideType: ManasikGuideType,
        progress: ManasikGuideProgress
    ) {
        val db = getFirestore() ?: return
        val guideId = guideType.id
        val docRef = db.collection("users").document(uid)
            .collection("manasik").document(guideId)
        val completedList = progress.completedStepIds
            .map { it.trim().take(64) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(24)
        val checkInLines = progress.checkInRecords.values.take(24).map { r ->
            String.format(
                Locale.US,
                "%s|%s|%s|%d|%.5f|%.5f",
                r.stepId.take(40),
                r.landmarkName.replace("|", " ").take(80),
                r.checkedInAtLabel.take(24),
                r.distanceMeters.coerceAtLeast(0),
                r.latitude,
                r.longitude
            ).take(240)
        }
        runCatching {
            val exists = runCatching { docRef.get().await().exists() }.getOrDefault(false)
            if (exists) {
                docRef.update(
                    mapOf(
                        "completedStepIds" to completedList,
                        "checkInRecords" to checkInLines,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "guideId" to guideId,
                        "ownerUid" to uid,
                        "completedStepIds" to completedList,
                        "checkInRecords" to checkInLines,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }
    }

    suspend fun addSyncedRoomActivity(
        roomId: String,
        createdByUid: String,
        activity: RoomActivityItem
    ) {
        val db = getFirestore() ?: return
        val cleanRoomId = normalizeRoomId(roomId)
        val safeId = activity.id.replace(Regex("[^a-zA-Z0-9_-]"), "").take(64)
            .ifBlank { "act-${System.currentTimeMillis()}" }
        runCatching {
            db.collection("rooms").document(cleanRoomId)
                .collection("activities").document(safeId)
                .set(
                    mapOf(
                        "id" to safeId,
                        "roomId" to cleanRoomId,
                        "createdByUid" to createdByUid.take(128),
                        "title" to activity.title.trim().ifBlank { "Kegiatan Umroh" }.take(100),
                        "timeLabel" to activity.timeLabel.trim().take(32),
                        "locationNote" to activity.locationNote.trim().take(120),
                        "orderIndex" to activity.orderIndex.coerceIn(0, 200),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
        }
    }

    suspend fun updateSyncedRoomActivityOrder(
        roomId: String,
        activityId: String,
        orderIndex: Int
    ) {
        val db = getFirestore() ?: return
        val cleanRoomId = normalizeRoomId(roomId)
        val safeId = activityId.replace(Regex("[^a-zA-Z0-9_-]"), "").take(64)
        if (safeId.isBlank()) return
        runCatching {
            db.collection("rooms").document(cleanRoomId)
                .collection("activities").document(safeId)
                .update(
                    mapOf(
                        "orderIndex" to orderIndex.coerceIn(0, 200),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
        }
    }

    suspend fun removeSyncedRoomActivity(roomId: String, activityId: String) {
        val db = getFirestore() ?: return
        val cleanRoomId = normalizeRoomId(roomId)
        val safeId = activityId.replace(Regex("[^a-zA-Z0-9_-]"), "").take(64)
        if (safeId.isBlank()) return
        runCatching {
            db.collection("rooms").document(cleanRoomId)
                .collection("activities").document(safeId)
                .delete().await()
        }
    }

    suspend fun saveMemberRoomActivityProgress(
        roomId: String,
        uid: String,
        memberName: String,
        completedIds: List<String>,
        completedAtByActivity: Map<String, String>
    ) {
        val db = getFirestore() ?: return
        val cleanRoomId = normalizeRoomId(roomId)
        val docRef = db.collection("rooms").document(cleanRoomId)
            .collection("activityProgress").document(uid)
        val cleanIds = completedIds
            .map { it.trim().take(64) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(40)
        val cleanRecords = cleanIds.map { actId ->
            val clock = completedAtByActivity[actId]?.trim().orEmpty().ifBlank { "Selesai" }
            "$actId|${clock.replace("|", " ")}".take(96)
        }
        val cleanName = memberName.trim().ifBlank { "Jamaah" }.take(80)
        runCatching {
            val exists = runCatching { docRef.get().await().exists() }.getOrDefault(false)
            if (exists) {
                docRef.update(
                    mapOf(
                        "memberName" to cleanName,
                        "completedActivityIds" to cleanIds,
                        "completedRecords" to cleanRecords,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "uid" to uid,
                        "roomId" to cleanRoomId,
                        "memberName" to cleanName,
                        "completedActivityIds" to cleanIds,
                        "completedRecords" to cleanRecords,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }
    }

    fun isAdminEmail(email: String?): Boolean =
        email?.trim()?.lowercase(Locale.ROOT) == ADMIN_EMAIL

    fun isVerifiedAdminSession(): Boolean {
        val user = getAuth()?.currentUser ?: return false
        return isAdminEmail(user.email) && user.isEmailVerified
    }

    fun isRegisteredEmailVerified(): Boolean =
        getAuth()?.currentUser?.isEmailVerified == true

    private fun normalizePermissionsMap(raw: Any?): AdminTravelPermissions {
        val map = raw as? Map<*, *> ?: return AdminTravelPermissions.EMPTY
        return AdminTravelPermissions(
            umrahBookings = map["umrahBookings"] == true,
            umrahPackages = map["umrahPackages"] == true,
            storeOrders = map["storeOrders"] == true,
            storeCatalog = map["storeCatalog"] == true,
            convoyMonitor = map["convoyMonitor"] == true,
            featureVisibility = map["featureVisibility"] == true,
            canCreateRooms = map["canCreateRooms"] == true
        )
    }

    private fun resolveDefaultPermissions(
        role: StaffAccessRole,
        raw: Any?
    ): AdminTravelPermissions = when (role) {
        StaffAccessRole.CO_SUPER_ADMIN -> AdminTravelPermissions.FULL
        StaffAccessRole.MUTAWWIF -> AdminTravelPermissions(canCreateRooms = true)
        StaffAccessRole.ADMIN_TRAVEL -> normalizePermissionsMap(raw)
    }

    private fun permissionsToFirestoreMap(perms: AdminTravelPermissions): Map<String, Boolean> = mapOf(
        "umrahBookings" to perms.umrahBookings,
        "umrahPackages" to perms.umrahPackages,
        "storeOrders" to perms.storeOrders,
        "storeCatalog" to perms.storeCatalog,
        "convoyMonitor" to perms.convoyMonitor,
        "featureVisibility" to perms.featureVisibility,
        "canCreateRooms" to perms.canCreateRooms
    )

    suspend fun checkCallerHasFullAdminPrivilege(): Boolean {
        val user = getAuth()?.currentUser ?: return false
        if (isAdminEmail(user.email) && user.isEmailVerified) return true
        val email = user.email?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (!user.isEmailVerified || email.isBlank()) return false
        val db = getFirestore() ?: return false
        return runCatching {
            val hash = computeEmailSha256Hex(email)
            val snap = db.collection("staff_access_hashes").document(hash).get().await()
            snap.exists() &&
                snap.getBoolean("active") == true &&
                snap.getString("role") == StaffAccessRole.CO_SUPER_ADMIN.id
        }.getOrDefault(false)
    }

    suspend fun checkCallerHasTravelPermission(permKey: String): Boolean {
        if (checkCallerHasFullAdminPrivilege()) return true
        val user = getAuth()?.currentUser ?: return false
        val email = user.email?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (!user.isEmailVerified || email.isBlank()) return false
        val db = getFirestore() ?: return false
        return runCatching {
            val hash = computeEmailSha256Hex(email)
            val snap = db.collection("staff_access_hashes").document(hash).get().await()
            if (!snap.exists() || snap.getBoolean("active") != true) return@runCatching false
            val role = StaffAccessRole.fromId(snap.getString("role"))
            if (role == StaffAccessRole.CO_SUPER_ADMIN) return@runCatching true
            if (role != StaffAccessRole.ADMIN_TRAVEL) return@runCatching false
            normalizePermissionsMap(snap.get("permissions")).hasPerm(permKey)
        }.getOrDefault(false)
    }

    suspend fun checkCallerHasConvoyMonitorPrivilege(): Boolean =
        checkCallerHasTravelPermission("convoyMonitor")

    fun subscribeToGlobalAppConfig(onUpdate: (GlobalAppConfig) -> Unit): () -> Unit {
        val db = getFirestore() ?: return {}
        val reg = db.collection("app_config").document("global")
            .addSnapshotListener { snap, _ ->
                if (snap == null || !snap.exists()) {
                    onUpdate(GlobalAppConfig())
                    return@addSnapshotListener
                }
                onUpdate(
                    GlobalAppConfig(
                        configId = "global",
                        defaultOffRouteToleranceMeters = (snap.getLong("defaultOffRouteToleranceMeters") ?: 75L)
                            .toInt().coerceIn(10, 5000),
                        defaultMaxStragglerDistanceMeters = (snap.getLong("defaultMaxStragglerDistanceMeters") ?: 1000L)
                            .toInt().coerceIn(100, 50000),
                        defaultSoundAlertEnabled = snap.getBoolean("defaultSoundAlertEnabled") ?: true,
                        maintenanceMode = snap.getBoolean("maintenanceMode") ?: false,
                        maintenanceMessage = snap.getString("maintenanceMessage")
                            ?: "Aplikasi sedang dalam pemeliharaan berkala. Mohon tunggu beberapa saat.",
                        announcementActive = snap.getBoolean("announcementActive") ?: false,
                        announcementTitle = snap.getString("announcementTitle") ?: "Info Safar Tracking",
                        announcementMessage = snap.getString("announcementMessage") ?: "",
                        allowGuestMode = snap.getBoolean("allowGuestMode") ?: true,
                        allowNewRooms = snap.getBoolean("allowNewRooms") ?: true,
                        publicWebBaseUrl = snap.getString("publicWebBaseUrl")?.trim().orEmpty(),
                        hideStore = snap.getBoolean("hideStore") ?: false,
                        hideUmrahBooking = snap.getBoolean("hideUmrahBooking") ?: false,
                        hideManasikGuide = snap.getBoolean("hideManasikGuide") ?: false,
                        hidePrayerGuide = snap.getBoolean("hidePrayerGuide") ?: false,
                        hideManasikAssistant = snap.getBoolean("hideManasikAssistant") ?: false,
                        hideTripHistory = snap.getBoolean("hideTripHistory") ?: false,
                        updatedAtLabel = formatTimestamp(snap.getTimestamp("updatedAt"), "Baru saja")
                    )
                )
            }
        return { reg.remove() }
    }

    suspend fun saveGlobalAppConfig(uid: String, config: GlobalAppConfig): Result<Unit> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        return runCatching {
            val cleanPublicUrl = normalizeHttpBaseUrl(config.publicWebBaseUrl)?.take(200) ?: ""
            val payload = hashMapOf(
                "configId" to "global",
                "defaultOffRouteToleranceMeters" to config.defaultOffRouteToleranceMeters.coerceIn(10, 5000),
                "defaultMaxStragglerDistanceMeters" to config.defaultMaxStragglerDistanceMeters.coerceIn(100, 50000),
                "defaultSoundAlertEnabled" to config.defaultSoundAlertEnabled,
                "maintenanceMode" to config.maintenanceMode,
                "maintenanceMessage" to config.maintenanceMessage.trim().take(240),
                "announcementActive" to config.announcementActive,
                "announcementTitle" to config.announcementTitle.trim().take(80),
                "announcementMessage" to config.announcementMessage.trim().take(240),
                "allowGuestMode" to config.allowGuestMode,
                "allowNewRooms" to config.allowNewRooms,
                "publicWebBaseUrl" to cleanPublicUrl,
                "hideStore" to config.hideStore,
                "hideUmrahBooking" to config.hideUmrahBooking,
                "hideManasikGuide" to config.hideManasikGuide,
                "hidePrayerGuide" to config.hidePrayerGuide,
                "hideManasikAssistant" to config.hideManasikAssistant,
                "hideTripHistory" to config.hideTripHistory,
                "updatedByUid" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("app_config").document("global").set(payload).await()
            Unit
        }
    }

    fun publishUserPresence(
        uid: String,
        fullName: String,
        email: String,
        isTraveling: Boolean,
        activeRoomId: String,
        speedKmh: Int
    ) {
        val db = getFirestore() ?: return
        db.collection("presence").document(uid).set(
            mapOf(
                "uid" to uid,
                "fullName" to fullName.trim().ifBlank { "Jamaah Safar Tracking" }.take(80),
                "email" to email.trim().lowercase(Locale.ROOT).take(160),
                "platform" to "android",
                "isTraveling" to isTraveling,
                "activeRoomId" to activeRoomId.trim().take(32),
                "speedKmh" to speedKmh.coerceIn(0, 350),
                "lastSeenAt" to FieldValue.serverTimestamp()
            )
        )
    }

    fun observeMySubscription(
        uid: String,
        onChange: (UserSubscription?) -> Unit
    ): () -> Unit {
        val cleanUid = uid.trim()
        val db = getFirestore()
        if (db == null || cleanUid.isBlank()) {
            onChange(null)
            return {}
        }
        val reg = db.collection("subscriptions").document(cleanUid)
            .addSnapshotListener { snap, _ ->
                if (snap == null || !snap.exists()) {
                    onChange(null)
                    return@addSnapshotListener
                }
                onChange(
                    UserSubscription(
                        uid = snap.getString("uid") ?: snap.id,
                        planTier = PlanTier.fromId(snap.getString("planTier")),
                        status = SubscriptionStatus.fromId(snap.getString("status")),
                        startedAtMs = snap.getLong("startedAtMs") ?: 0L,
                        expiresAtMs = snap.getLong("expiresAtMs") ?: 0L,
                        assignedByEmail = snap.getString("assignedByEmail") ?: snap.getString("email").orEmpty(),
                        note = snap.getString("note").orEmpty(),
                        updatedAtMs = snap.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                    )
                )
            }
        return { reg.remove() }
    }

    fun observeMonthlyRoomUsage(
        uid: String,
        onChange: (RoomCreationUsage?) -> Unit
    ): () -> Unit {
        val cleanUid = uid.trim()
        val db = getFirestore()
        if (db == null || cleanUid.isBlank()) {
            onChange(null)
            return {}
        }
        val monthKey = SubscriptionPlanCatalog.currentUtcMonthKey()
        val usageId = "${cleanUid}_$monthKey"
        val reg = db.collection("room_creation_usage").document(usageId)
            .addSnapshotListener { snap, _ ->
                if (snap == null || !snap.exists()) {
                    onChange(
                        RoomCreationUsage(
                            usageId = usageId,
                            uid = cleanUid,
                            monthKey = monthKey,
                            roomsCreatedCount = 0
                        )
                    )
                    return@addSnapshotListener
                }
                onChange(
                    RoomCreationUsage(
                        usageId = snap.getString("usageId") ?: usageId,
                        uid = snap.getString("uid") ?: cleanUid,
                        monthKey = snap.getString("monthKey") ?: monthKey,
                        roomsCreatedCount = (snap.getLong("roomsCreatedCount") ?: 0L).toInt().coerceAtLeast(0),
                        lastRoomId = snap.getString("lastRoomId").orEmpty(),
                        updatedAtMs = snap.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                    )
                )
            }
        return { reg.remove() }
    }

    suspend fun adminSaveUserSubscription(
        targetUid: String,
        planTier: PlanTier,
        durationDays: Int,
        adminEmail: String,
        note: String = "",
        targetEmail: String = "",
        adminUid: String = ""
    ): Result<Unit> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val cleanUid = targetUid.trim()
        if (cleanUid.isBlank()) {
            return Result.failure(IllegalArgumentException("UID pengguna tidak valid."))
        }
        return runCatching {
            val authUser = getAuth()?.currentUser
            if (authUser != null) {
                runCatching { authUser.getIdToken(true).await() }
            }
            val cleanAdminUid = adminUid.trim().ifBlank { authUser?.uid.orEmpty() }
            if (cleanAdminUid.isBlank()) {
                throw IllegalStateException("Sesi admin belum aktif. Silakan masuk ulang sebagai Admin.")
            }
            val nowMs = System.currentTimeMillis()
            val expiresAtMs = when (planTier) {
                PlanTier.FREE -> 0L
                PlanTier.MONTHLY, PlanTier.ANNUAL -> {
                    val safeDays = durationDays.coerceIn(1, 3650)
                    nowMs + safeDays.toLong() * 24L * 60L * 60L * 1000L
                }
            }
            val safeNote = note.trim().ifBlank {
                "Diatur oleh ${adminEmail.trim().lowercase(Locale.ROOT).ifBlank { ADMIN_EMAIL }}"
            }.take(200)
            val payload = hashMapOf<String, Any>(
                "uid" to cleanUid,
                "email" to targetEmail.trim().lowercase(Locale.ROOT).take(160),
                "planTier" to planTier.id,
                "status" to SubscriptionStatus.ACTIVE.id,
                "startedAtMs" to nowMs,
                "expiresAtMs" to expiresAtMs,
                "autoRenew" to false,
                "paymentSource" to "ADMIN_MANUAL",
                "note" to safeNote,
                "updatedByUid" to cleanAdminUid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("subscriptions").document(cleanUid).set(payload).await()
            Unit
        }
    }

    fun subscribeToAdminMonitoring(
        onPresence: (List<UserPresenceInfo>) -> Unit,
        onRooms: (List<AdminRoomOverview>) -> Unit,
        onUsers: (List<AdminUserSummary>) -> Unit,
        onSubscriptions: (Map<String, UserSubscription>) -> Unit = {},
        onError: (String) -> Unit
    ): () -> Unit {
        val db = getFirestore() ?: return {}
        val regs = mutableListOf<ListenerRegistration>()
        val memberRegs = mutableMapOf<String, ListenerRegistration>()
        var latestRoomsBase = emptyList<AdminRoomOverview>()
        val membersByRoom = mutableMapOf<String, List<ConvoyMember>>()

        fun emitRooms() {
            val combined = latestRoomsBase.map { r ->
                r.copy(members = membersByRoom[r.roomId].orEmpty())
            }.sortedWith(
                compareBy<AdminRoomOverview> { if (it.status == "ACTIVE") 0 else 1 }
                    .thenByDescending { it.updatedAtMs }
            )
            onRooms(combined)
        }

        regs += db.collection("presence").addSnapshotListener { snap, err ->
            if (err != null) {
                onError("Gagal memuat presence aktif: ${err.message}")
                return@addSnapshotListener
            }
            if (snap == null) return@addSnapshotListener
            val items = snap.documents.map { doc ->
                val ts = doc.getTimestamp("lastSeenAt")
                UserPresenceInfo(
                    uid = doc.getString("uid") ?: doc.id,
                    fullName = doc.getString("fullName") ?: "Rider",
                    email = doc.getString("email").orEmpty(),
                    platform = if (doc.getString("platform") == "android") "android" else "web",
                    isTraveling = doc.getBoolean("isTraveling") ?: false,
                    activeRoomId = doc.getString("activeRoomId").orEmpty(),
                    speedKmh = (doc.getLong("speedKmh") ?: 0L).toInt(),
                    lastSeenMs = ts?.toDate()?.time ?: 0L,
                    lastSeenLabel = formatTimestamp(ts, "Baru saja")
                )
            }.sortedByDescending { it.lastSeenMs }
            onPresence(items)
        }

        regs += db.collection("users").addSnapshotListener { snap, err ->
            if (err != null) {
                onError("Gagal memuat daftar pengguna: ${err.message}")
                return@addSnapshotListener
            }
            if (snap == null) return@addSnapshotListener
            val list = snap.documents.map { doc ->
                AdminUserSummary(
                    uid = doc.getString("uid") ?: doc.id,
                    fullName = doc.getString("fullName") ?: "Jamaah Safar Tracking",
                    email = doc.getString("email").orEmpty(),
                    authProvider = AuthProviderType.fromId(doc.getString("authProvider")),
                    clubName = doc.getString("clubName").orEmpty(),
                    homeCity = doc.getString("homeCity").orEmpty(),
                    vehicleType = runCatching {
                        VehicleType.valueOf(doc.getString("vehicleType") ?: "MOBIL")
                    }.getOrDefault(VehicleType.MOBIL),
                    vehicleDetail = doc.getString("vehicleDetail").orEmpty(),
                    licensePlate = doc.getString("licensePlate").orEmpty(),
                    passportNumber = doc.getString("passportNumber").orEmpty(),
                    avatarPreset = runCatching {
                        AvatarPreset.valueOf(doc.getString("avatarPreset") ?: "HELMET_TOURING")
                    }.getOrDefault(AvatarPreset.HELMET_TOURING),
                    avatarPhotoUri = doc.getString("avatarPhotoUrl")?.takeIf { it.isNotBlank() },
                    updatedAtLabel = formatTimestamp(doc.getTimestamp("updatedAt"), "-")
                )
            }
            onUsers(list)
        }

        regs += db.collection("subscriptions").addSnapshotListener { snap, _ ->
            if (snap == null) return@addSnapshotListener
            val subsMap = linkedMapOf<String, UserSubscription>()
            snap.documents.forEach { doc ->
                val subUid = doc.getString("uid") ?: doc.id
                subsMap[subUid] = UserSubscription(
                    uid = subUid,
                    planTier = PlanTier.fromId(doc.getString("planTier")),
                    status = SubscriptionStatus.fromId(doc.getString("status")),
                    startedAtMs = doc.getLong("startedAtMs") ?: 0L,
                    expiresAtMs = doc.getLong("expiresAtMs") ?: 0L,
                    assignedByEmail = doc.getString("assignedByEmail") ?: doc.getString("email").orEmpty(),
                    note = doc.getString("note").orEmpty(),
                    updatedAtMs = doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                )
            }
            onSubscriptions(subsMap)
        }

        regs += db.collection("rooms").addSnapshotListener { snap, err ->
            if (err != null) {
                onError("Gagal memuat daftar room konvoi: ${err.message}")
                return@addSnapshotListener
            }
            if (snap == null) return@addSnapshotListener
            val activeIds = mutableSetOf<String>()
            latestRoomsBase = snap.documents.map { doc ->
                val roomId = doc.getString("roomId") ?: doc.id
                activeIds += roomId
                if (!memberRegs.containsKey(roomId)) {
                    memberRegs[roomId] = db.collection("rooms").document(roomId)
                        .collection("members")
                        .addSnapshotListener { mSnap, _ ->
                            if (mSnap == null) return@addSnapshotListener
                            val mList = mSnap.documents.mapIndexed { idx, mDoc ->
                                val uid = mDoc.getString("uid") ?: mDoc.id
                                ConvoyMember(
                                    id = uid,
                                    fullName = mDoc.getString("fullName") ?: "Jamaah",
                                    vehicleType = runCatching {
                                        VehicleType.valueOf(mDoc.getString("vehicleType") ?: "MOBIL")
                                    }.getOrDefault(VehicleType.MOBIL),
                                    vehicleDetail = mDoc.getString("vehicleDetail").orEmpty(),
                                    licensePlate = mDoc.getString("licensePlate").orEmpty(),
                                    emergencyContact = "",
                                    role = runCatching {
                                        UserRole.valueOf(mDoc.getString("role") ?: "MEMBER")
                                    }.getOrDefault(UserRole.MEMBER),
                                    joinedAtLabel = formatTimestamp(mDoc.getTimestamp("joinedAt"), "Aktif"),
                                    isCurrentUser = false,
                                    isSweeper = mDoc.getBoolean("isSweeper") ?: false,
                                    avatarPreset = runCatching {
                                        AvatarPreset.valueOf(mDoc.getString("avatarPreset") ?: "HELMET_TOURING")
                                    }.getOrDefault(AvatarPreset.HELMET_TOURING),
                                    conditionStatus = runCatching {
                                        MemberConditionStatus.valueOf(mDoc.getString("conditionStatus") ?: "AMAN")
                                    }.getOrDefault(MemberConditionStatus.AMAN),
                                    connectionStatus = runCatching {
                                        ConnectionStatus.valueOf(mDoc.getString("connectionStatus") ?: "CONNECTED")
                                    }.getOrDefault(ConnectionStatus.CONNECTED),
                                    lastLocationText = mDoc.getString("lastLocationText") ?: "GPS Live",
                                    lastUpdatedLabel = formatTimestamp(mDoc.getTimestamp("updatedAt"), "Baru saja"),
                                    convoyOrderRank = idx + 1,
                                    mapPosition = MapPosition(
                                        routeProgress = (mDoc.getDouble("routeProgress") ?: 0.0).toFloat(),
                                        xFraction = (mDoc.getDouble("xFraction") ?: 0.5).toFloat(),
                                        yFraction = (mDoc.getDouble("yFraction") ?: 0.5).toFloat(),
                                        latitude = mDoc.getDouble("latitude") ?: 0.0,
                                        longitude = mDoc.getDouble("longitude") ?: 0.0,
                                        speedKmh = (mDoc.getLong("speedKmh") ?: 0L).toInt(),
                                        heading = (mDoc.getLong("heading") ?: 0L).toInt(),
                                        accuracyMeters = (mDoc.getLong("accuracyMeters") ?: 20L).toInt()
                                    )
                                )
                            }
                            membersByRoom[roomId] = mList
                            emitRooms()
                        }
                }
                val updatedTs = doc.getTimestamp("updatedAt")
                val ownerTier = PlanTier.fromId(doc.getString("ownerPlanTier"))
                val maxAllowed = (doc.getLong("maxMembersAllowed")
                    ?: SubscriptionPlanCatalog.entitlements(ownerTier).maxMembersPerRoom.toLong()).toInt()
                AdminRoomOverview(
                    roomId = roomId,
                    roomTitle = doc.getString("roomTitle") ?: "Rombongan Safar Live",
                    leaderUid = doc.getString("leaderUid").orEmpty(),
                    destinationName = doc.getString("destinationName") ?: "-",
                    status = if (doc.getString("status") == "FINISHED") "FINISHED" else "ACTIVE",
                    sosActive = doc.getBoolean("sosActive") ?: false,
                    sosSenderName = doc.getString("sosSenderName").orEmpty(),
                    offRouteToleranceMeters = (doc.getLong("offRouteToleranceMeters") ?: 75L).toInt(),
                    maxStragglerDistanceMeters = (doc.getLong("maxStragglerDistanceMeters") ?: 1000L).toInt(),
                    createdAtLabel = formatTimestamp(doc.getTimestamp("createdAt"), "-"),
                    updatedAtMs = updatedTs?.toDate()?.time ?: 0L,
                    updatedAtLabel = formatTimestamp(updatedTs, "-"),
                    ownerPlanTier = ownerTier,
                    maxMembersAllowed = maxAllowed,
                    expiresAtMs = (doc.getLong("expiresAtMs") ?: 0L).coerceAtLeast(0L)
                )
            }
            val staleIds = memberRegs.keys.filterNot { it in activeIds }
            staleIds.forEach { staleId ->
                memberRegs.remove(staleId)?.remove()
                membersByRoom.remove(staleId)
            }
            emitRooms()
        }

        return {
            regs.forEach { it.remove() }
            memberRegs.values.forEach { it.remove() }
            memberRegs.clear()
        }
    }

    suspend fun adminSetRoomStatus(roomId: String, status: String): Result<Unit> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val cleanRoomId = normalizeRoomId(roomId)
        return runCatching {
            db.collection("rooms").document(cleanRoomId).update(
                mapOf(
                    "status" to status,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            runCatching {
                val metaRef = db.collection("room_join_meta").document(cleanRoomId)
                if (metaRef.get().await().exists()) {
                    metaRef.update(
                        mapOf(
                            "status" to status,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            Unit
        }
    }

    suspend fun adminResolveRoomSos(roomId: String): Result<Unit> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        return runCatching {
            db.collection("rooms").document(roomId).update(
                mapOf(
                    "sosActive" to false,
                    "sosSenderUid" to "",
                    "sosSenderName" to "",
                    "sosSenderVehicle" to "",
                    "sosLat" to 0.0,
                    "sosLng" to 0.0,
                    "sosLocationText" to "",
                    "sosTriggeredAtLabel" to "",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Unit
        }
    }

    suspend fun updateRoomPassword(roomId: String, newPassword: String): Result<String> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val cleanRoomId = normalizeRoomId(roomId)
        val cleanPassword = newPassword.trim().take(32)
        if (cleanPassword.length < 4) {
            return Result.failure(IllegalArgumentException("Password room minimal 4 karakter."))
        }
        val passwordHash = computeRoomPasswordHash(cleanPassword)
        return runCatching {
            val roomRef = db.collection("rooms").document(cleanRoomId)
            val metaRef = db.collection("room_join_meta").document(cleanRoomId)
            val metaSnap = runCatching { metaRef.get().await() }.getOrNull()
            if (metaSnap != null && metaSnap.exists()) {
                val batch = db.batch()
                batch.update(
                    roomRef,
                    mapOf(
                        "roomPassword" to cleanPassword,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.update(
                    metaRef,
                    mapOf(
                        "requiresPassword" to passwordHash.isNotEmpty(),
                        "passwordHash" to passwordHash,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.commit().await()
            } else {
                roomRef.update(
                    mapOf(
                        "roomPassword" to cleanPassword,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            cleanPassword
        }
    }

    suspend fun adminRemoveMember(roomId: String, memberUid: String): Result<Unit> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val cleanRoomId = normalizeRoomId(roomId)
        val callerUid = getAuth()?.currentUser?.uid.orEmpty()
        val callerIsAdmin = checkCallerHasConvoyMonitorPrivilege()
        return runCatching {
            val roomRef = db.collection("rooms").document(cleanRoomId)
            val memberRef = roomRef.collection("members").document(memberUid)
            db.runTransaction { tx ->
                val rSnap = tx.get(roomRef)
                val mSnap = tx.get(memberRef)
                val leaderUid = rSnap.getString("leaderUid").orEmpty()
                if (rSnap.exists() && leaderUid == memberUid) {
                    throw IllegalStateException("Pembuat room tidak dapat dikeluarkan.")
                }
                if (mSnap.exists()) {
                    tx.delete(memberRef)
                    if (rSnap.exists() && rSnap.getString("status") == "ACTIVE") {
                        val updates = mutableMapOf<String, Any>(
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        var hasPatch = false
                        val currentCount = (rSnap.getLong("memberCount") ?: 1L).toInt()
                        if (currentCount > 1) {
                            updates["memberCount"] = currentCount - 1
                            hasPatch = true
                        }
                        if (callerIsAdmin || (callerUid.isNotBlank() && leaderUid == callerUid)) {
                            val coMuts = (rSnap.get("coMutawwifUids") as? List<*>)
                                ?.mapNotNull { it as? String }
                                .orEmpty()
                            if (memberUid in coMuts) {
                                updates["coMutawwifUids"] = coMuts.filter { it != memberUid }
                                hasPatch = true
                            }
                            if (rSnap.getString("coLeaderUid") == memberUid) {
                                updates["coLeaderUid"] = ""
                                hasPatch = true
                            }
                            if (rSnap.getString("actingLeaderUid") == memberUid) {
                                updates["actingLeaderUid"] = ""
                                hasPatch = true
                            }
                        }
                        if (hasPatch) {
                            tx.update(roomRef, updates)
                        }
                    }
                }
                Unit
            }.await()
        }
    }

    suspend fun adminDeleteRoom(roomId: String): Result<Unit> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val cleanRoomId = normalizeRoomId(roomId)
        return runCatching {
            db.collection("rooms").document(cleanRoomId).delete().await()
            runCatching {
                db.collection("room_join_meta").document(cleanRoomId).delete().await()
            }
            Unit
        }
    }

    private fun computeRoomPasswordHash(rawPassword: String): String {
        val clean = rawPassword.trim().take(32)
        if (clean.isEmpty()) return ""
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(clean.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { b -> "%02x".format(b) }
    }

    fun isValidTourLeaderEmail(rawEmail: String): Boolean {
        val clean = rawEmail.trim().lowercase(Locale.ROOT)
        return clean.length in 3..160 &&
            Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$").matches(clean)
    }

    fun computeEmailSha256Hex(rawEmail: String): String {
        val clean = rawEmail.trim().lowercase(Locale.ROOT)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(clean.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { b -> "%02x".format(b) }
    }

    fun subscribeToTourLeaderEligibility(
        rawEmail: String?,
        onUpdate: (Boolean) -> Unit
    ): () -> Unit {
        val clean = rawEmail?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (clean.isBlank()) {
            onUpdate(false)
            return {}
        }
        if (isAdminEmail(clean)) {
            onUpdate(true)
            return {}
        }
        val db = getFirestore() ?: run {
            onUpdate(false)
            return {}
        }
        val hash = computeEmailSha256Hex(clean)
        val reg = db.collection("tour_leader_hashes").document(hash)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onUpdate(false)
                    return@addSnapshotListener
                }
                val eligible = snap != null && snap.exists() && (snap.getBoolean("active") != false)
                onUpdate(eligible)
            }
        return { reg.remove() }
    }

    fun subscribeToRegisteredTourLeaders(
        onUpdate: (List<RegisteredTourLeader>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = getFirestore() ?: return {}
        val reg = db.collection("tour_leaders")
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError("Gagal memuat daftar Ketua Rombongan: ${err.message}")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val items = snap.documents.map { doc ->
                    val ts = doc.getTimestamp("createdAt")
                    RegisteredTourLeader(
                        id = doc.getString("id") ?: doc.id,
                        email = (doc.getString("email") ?: "").trim().lowercase(Locale.ROOT),
                        label = doc.getString("label").orEmpty(),
                        addedByUid = doc.getString("addedByUid").orEmpty(),
                        createdAtLabel = formatTimestamp(ts, "Baru saja"),
                        createdAtMs = ts?.toDate()?.time ?: 0L
                    )
                }.sortedByDescending { it.createdAtMs }
                onUpdate(items)
            }
        return { reg.remove() }
    }

    suspend fun addRegisteredTourLeader(
        adminUid: String,
        rawEmail: String,
        rawLabel: String
    ): Result<Unit> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val cleanEmail = rawEmail.trim().lowercase(Locale.ROOT)
        if (!isValidTourLeaderEmail(cleanEmail)) {
            return Result.failure(IllegalArgumentException("Format email Ketua Rombongan tidak valid."))
        }
        val cleanLabel = rawLabel.trim().take(80)
        val hash = computeEmailSha256Hex(cleanEmail)
        return runCatching {
            val batch = db.batch()
            val leaderRef = db.collection("tour_leaders").document(hash)
            val hashRef = db.collection("tour_leader_hashes").document(hash)
            batch.set(
                leaderRef,
                mapOf(
                    "id" to hash,
                    "email" to cleanEmail,
                    "label" to cleanLabel,
                    "addedByUid" to adminUid.take(128),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(
                hashRef,
                mapOf(
                    "emailHash" to hash,
                    "active" to true,
                    "updatedByUid" to adminUid.take(128),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Unit
        }
    }

    suspend fun removeRegisteredTourLeader(leaderId: String): Result<Unit> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val cleanId = leaderId.trim().lowercase(Locale.ROOT)
        if (!Regex("^[a-f0-9]{64}$").matches(cleanId)) {
            return Result.failure(IllegalArgumentException("ID Ketua Rombongan tidak valid."))
        }
        return runCatching {
            val batch = db.batch()
            batch.delete(db.collection("tour_leaders").document(cleanId))
            batch.delete(db.collection("tour_leader_hashes").document(cleanId))
            batch.commit().await()
            Unit
        }
    }

    fun subscribeToMyStaffAccess(
        rawEmail: String?,
        emailVerified: Boolean,
        onUpdate: (MyStaffAccessState) -> Unit
    ): () -> Unit {
        val clean = rawEmail?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (clean.isBlank() || !emailVerified) {
            onUpdate(MyStaffAccessState())
            return {}
        }
        if (isAdminEmail(clean)) {
            onUpdate(
                MyStaffAccessState(
                    role = ResolvedStaffRole.SUPER_ADMIN,
                    active = true,
                    label = "Super Admin Utama",
                    permissions = AdminTravelPermissions.FULL
                )
            )
            return {}
        }
        val db = getFirestore() ?: run {
            onUpdate(MyStaffAccessState())
            return {}
        }
        val hash = computeEmailSha256Hex(clean)
        var hasStaffDoc = false
        var staffState: MyStaffAccessState? = null
        var hasLegacyLeader = false

        fun emit() {
            val s = staffState
            if (hasStaffDoc && s != null) {
                onUpdate(s)
            } else if (hasLegacyLeader) {
                onUpdate(
                    MyStaffAccessState(
                        role = ResolvedStaffRole.MUTAWWIF,
                        active = true,
                        label = "Mutawwif Terdaftar",
                        permissions = AdminTravelPermissions(canCreateRooms = true)
                    )
                )
            } else {
                onUpdate(MyStaffAccessState())
            }
        }

        val staffReg = db.collection("staff_access_hashes").document(hash)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    hasStaffDoc = false
                    staffState = null
                    emit()
                    return@addSnapshotListener
                }
                if (snap != null && snap.exists()) {
                    hasStaffDoc = true
                    val active = snap.getBoolean("active") == true
                    val role = StaffAccessRole.fromId(snap.getString("role"))
                    staffState = if (active) {
                        val resolvedRole = when (role) {
                            StaffAccessRole.CO_SUPER_ADMIN -> ResolvedStaffRole.CO_SUPER_ADMIN
                            StaffAccessRole.ADMIN_TRAVEL -> ResolvedStaffRole.ADMIN_TRAVEL
                            StaffAccessRole.MUTAWWIF -> ResolvedStaffRole.MUTAWWIF
                        }
                        MyStaffAccessState(
                            role = resolvedRole,
                            active = true,
                            label = role.label,
                            permissions = resolveDefaultPermissions(role, snap.get("permissions"))
                        )
                    } else {
                        MyStaffAccessState()
                    }
                } else {
                    hasStaffDoc = false
                    staffState = null
                }
                emit()
            }

        val leaderReg = db.collection("tour_leader_hashes").document(hash)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    hasLegacyLeader = false
                    emit()
                    return@addSnapshotListener
                }
                hasLegacyLeader = snap != null && snap.exists() && (snap.getBoolean("active") != false)
                emit()
            }

        return {
            staffReg.remove()
            leaderReg.remove()
        }
    }

    fun subscribeToStaffAccessList(
        onUpdate: (List<StaffAccessEntry>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = getFirestore() ?: return {}
        var staffMap = emptyMap<String, StaffAccessEntry>()
        var legacyMap = emptyMap<String, StaffAccessEntry>()

        fun emitMerged() {
            val merged = LinkedHashMap<String, StaffAccessEntry>(legacyMap)
            merged.putAll(staffMap)
            val sorted = merged.values.sortedWith(
                compareBy<StaffAccessEntry> { entry ->
                    when (entry.role) {
                        StaffAccessRole.CO_SUPER_ADMIN -> 0
                        StaffAccessRole.ADMIN_TRAVEL -> 1
                        StaffAccessRole.MUTAWWIF -> 2
                    }
                }.thenByDescending { it.createdAtMs }
            )
            onUpdate(sorted)
        }

        val staffReg = db.collection("staff_access")
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError("Gagal memuat daftar akses staff: ${err.message}")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val next = HashMap<String, StaffAccessEntry>()
                for (doc in snap.documents) {
                    val role = StaffAccessRole.fromId(doc.getString("role"))
                    val createdTs = doc.getTimestamp("createdAt")
                    val updatedTs = doc.getTimestamp("updatedAt")
                    val entry = StaffAccessEntry(
                        id = doc.getString("id") ?: doc.id,
                        email = doc.getString("email").orEmpty().trim().lowercase(Locale.ROOT),
                        label = doc.getString("label").orEmpty(),
                        role = role,
                        permissions = resolveDefaultPermissions(role, doc.get("permissions")),
                        active = doc.getBoolean("active") != false,
                        addedByUid = doc.getString("addedByUid").orEmpty(),
                        createdAtLabel = formatTimestamp(createdTs, "Baru saja"),
                        createdAtMs = createdTs?.toDate()?.time ?: 0L,
                        updatedAtLabel = formatTimestamp(updatedTs, "Baru saja"),
                        isLegacyTourLeader = false
                    )
                    next[entry.id] = entry
                }
                staffMap = next
                emitMerged()
            }

        val legacyReg = db.collection("tour_leaders")
            .addSnapshotListener { snap, _ ->
                if (snap == null) return@addSnapshotListener
                val next = HashMap<String, StaffAccessEntry>()
                for (doc in snap.documents) {
                    val createdTs = doc.getTimestamp("createdAt")
                    val entryId = doc.getString("id") ?: doc.id
                    next[entryId] = StaffAccessEntry(
                        id = entryId,
                        email = doc.getString("email").orEmpty().trim().lowercase(Locale.ROOT),
                        label = doc.getString("label").orEmpty(),
                        role = StaffAccessRole.MUTAWWIF,
                        permissions = AdminTravelPermissions(canCreateRooms = true),
                        active = true,
                        addedByUid = doc.getString("addedByUid").orEmpty(),
                        createdAtLabel = formatTimestamp(createdTs, "Baru saja"),
                        createdAtMs = createdTs?.toDate()?.time ?: 0L,
                        updatedAtLabel = formatTimestamp(createdTs, "Baru saja"),
                        isLegacyTourLeader = true
                    )
                }
                legacyMap = next
                emitMerged()
            }

        return {
            staffReg.remove()
            legacyReg.remove()
        }
    }

    suspend fun saveStaffAccessEntry(
        adminUid: String,
        rawEmail: String,
        rawLabel: String,
        role: StaffAccessRole,
        permissions: AdminTravelPermissions,
        active: Boolean = true
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val cleanEmail = rawEmail.trim().lowercase(Locale.ROOT)
            if (!isValidTourLeaderEmail(cleanEmail)) {
                throw IllegalArgumentException("Format email tidak valid.")
            }
            if (isAdminEmail(cleanEmail)) {
                throw IllegalArgumentException("Email Super Admin utama ($ADMIN_EMAIL) tidak dapat diubah perannya.")
            }
            val cleanLabel = rawLabel.trim().take(80)
            val hash = computeEmailSha256Hex(cleanEmail)
            val staffRef = db.collection("staff_access").document(hash)
            val staffHashRef = db.collection("staff_access_hashes").document(hash)
            val existingStaffSnap = runCatching { staffRef.get().await() }.getOrNull()
            val callerIsPrimary = isVerifiedAdminSession()

            if (!callerIsPrimary) {
                val existingRole = existingStaffSnap?.getString("role")
                if (role == StaffAccessRole.CO_SUPER_ADMIN || existingRole == StaffAccessRole.CO_SUPER_ADMIN.id) {
                    throw IllegalStateException("Hanya Super Admin Utama ($ADMIN_EMAIL) yang berhak mengatur Co Super Admin.")
                }
            }

            val resolvedPerms = resolveDefaultPermissions(role, permissionsToFirestoreMap(permissions))
            val permsMap = permissionsToFirestoreMap(resolvedPerms)
            val batch = db.batch()

            if (existingStaffSnap != null && existingStaffSnap.exists()) {
                batch.update(
                    staffRef,
                    mapOf(
                        "label" to cleanLabel,
                        "role" to role.id,
                        "permissions" to permsMap,
                        "active" to active,
                        "addedByUid" to adminUid.take(128),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    staffRef,
                    mapOf(
                        "id" to hash,
                        "email" to cleanEmail,
                        "label" to cleanLabel,
                        "role" to role.id,
                        "permissions" to permsMap,
                        "active" to active,
                        "addedByUid" to adminUid.take(128),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            batch.set(
                staffHashRef,
                mapOf(
                    "emailHash" to hash,
                    "role" to role.id,
                    "permissions" to permsMap,
                    "active" to active,
                    "updatedByUid" to adminUid.take(128),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            val leaderRef = db.collection("tour_leaders").document(hash)
            val leaderHashRef = db.collection("tour_leader_hashes").document(hash)
            val canLeadRoom = active && (
                role == StaffAccessRole.MUTAWWIF ||
                    role == StaffAccessRole.CO_SUPER_ADMIN ||
                    (role == StaffAccessRole.ADMIN_TRAVEL && resolvedPerms.canCreateRooms)
                )

            if (canLeadRoom) {
                val existingLeaderSnap = runCatching { leaderRef.get().await() }.getOrNull()
                if (existingLeaderSnap != null && existingLeaderSnap.exists()) {
                    batch.update(
                        leaderRef,
                        mapOf(
                            "label" to cleanLabel,
                            "addedByUid" to adminUid.take(128),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    batch.set(
                        leaderRef,
                        mapOf(
                            "id" to hash,
                            "email" to cleanEmail,
                            "label" to cleanLabel,
                            "addedByUid" to adminUid.take(128),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                batch.set(
                    leaderHashRef,
                    mapOf(
                        "emailHash" to hash,
                        "active" to true,
                        "updatedByUid" to adminUid.take(128),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                val existingLeader = runCatching { leaderRef.get().await() }.getOrNull()
                if (existingLeader != null && existingLeader.exists()) {
                    batch.delete(leaderRef)
                }
                val existingLeaderHash = runCatching { leaderHashRef.get().await() }.getOrNull()
                if (existingLeaderHash != null && existingLeaderHash.exists()) {
                    batch.delete(leaderHashRef)
                }
            }

            batch.commit().await()
            Unit
        }
    }

    suspend fun removeStaffAccessEntry(accessId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val cleanId = accessId.trim().lowercase(Locale.ROOT)
            if (!Regex("^[a-f0-9]{64}$").matches(cleanId)) {
                throw IllegalArgumentException("ID akses staff tidak valid.")
            }
            val staffRef = db.collection("staff_access").document(cleanId)
            val existingSnap = runCatching { staffRef.get().await() }.getOrNull()
            if (!isVerifiedAdminSession() && existingSnap?.getString("role") == StaffAccessRole.CO_SUPER_ADMIN.id) {
                throw IllegalStateException("Hanya Super Admin Utama yang berhak mencabut Co Super Admin.")
            }
            val batch = db.batch()
            if (existingSnap != null && existingSnap.exists()) {
                batch.delete(staffRef)
            }
            val staffHashRef = db.collection("staff_access_hashes").document(cleanId)
            if (runCatching { staffHashRef.get().await() }.getOrNull()?.exists() == true) {
                batch.delete(staffHashRef)
            }
            val leaderRef = db.collection("tour_leaders").document(cleanId)
            if (runCatching { leaderRef.get().await() }.getOrNull()?.exists() == true) {
                batch.delete(leaderRef)
            }
            val leaderHashRef = db.collection("tour_leader_hashes").document(cleanId)
            if (runCatching { leaderHashRef.get().await() }.getOrNull()?.exists() == true) {
                batch.delete(leaderHashRef)
            }
            batch.commit().await()
            Unit
        }
    }

    suspend fun publishTelemetryAwait(
        roomId: String,
        uid: String,
        latitude: Double,
        longitude: Double,
        speedKmh: Int,
        heading: Int,
        accuracyMeters: Int,
        routeProgress: Float
    ): Result<Unit> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val cleanRoomId = normalizeRoomId(roomId)
        return runCatching {
            db.collection("rooms").document(cleanRoomId)
                .collection("members").document(uid)
                .update(
                    mapOf(
                        "latitude" to latitude.coerceIn(-90.0, 90.0),
                        "longitude" to longitude.coerceIn(-180.0, 180.0),
                        "speedKmh" to speedKmh.coerceIn(0, 350),
                        "heading" to heading.coerceIn(0, 360),
                        "accuracyMeters" to accuracyMeters.coerceIn(0, 500_000),
                        "routeProgress" to routeProgress.toDouble().coerceIn(0.0, 1.0),
                        "lastLocationText" to "GPS Live (±${accuracyMeters}m)",
                        "connectionStatus" to ConnectionStatus.CONNECTED.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Unit
        }
    }

    suspend fun sendMessageAwait(roomId: String, senderUid: String, msg: RoomMessage): Result<Unit> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val cleanRoomId = normalizeRoomId(roomId)
        val payload = hashMapOf<String, Any>(
            "id" to msg.id,
            "roomId" to cleanRoomId,
            "senderUid" to senderUid,
            "senderName" to msg.senderName.take(80),
            "senderVehicle" to msg.senderVehicle.take(80),
            "senderAvatarPreset" to msg.senderAvatarPreset.name,
            "type" to msg.type.name,
            "textContent" to msg.textContent.take(500),
            "voiceDurationSec" to msg.voiceDurationSec.coerceIn(0, 600),
            "timestampLabel" to msg.timestampLabel.take(32),
            "createdAt" to FieldValue.serverTimestamp()
        )
        val audioData = msg.voiceAudioDataUrl
        if (!audioData.isNullOrBlank() && audioData.startsWith("data:audio/") && audioData.length <= 345_000) {
            payload["voiceAudioDataUrl"] = audioData
        }
        return runCatching {
            db.collection("rooms").document(cleanRoomId)
                .collection("messages").document(msg.id)
                .set(payload)
                .await()
            Unit
        }
    }

    suspend fun sendPriorityBroadcast(
        roomId: String,
        senderUid: String,
        senderName: String,
        senderVehicle: String,
        senderAvatarPreset: AvatarPreset,
        broadcastId: String,
        title: String,
        message: String,
        atLabel: String
    ): Result<Unit> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val cleanRoomId = normalizeRoomId(roomId)
        val safeTitle = title.trim().take(120)
        val safeMsg = message.trim().take(500)
        if (safeTitle.isEmpty() || safeMsg.isEmpty()) {
            return Result.failure(IllegalArgumentException("Judul dan isi pengumuman wajib diisi."))
        }
        val safeId = broadcastId.trim().take(64).ifBlank { "brd-${System.currentTimeMillis()}" }
        val safeSender = senderName.trim().ifBlank { "Mutawwif" }.take(80)
        val safeAt = atLabel.trim().ifBlank { "Baru saja" }.take(32)
        val combinedText = "[PENGUMUMAN] $safeTitle: $safeMsg".take(500)

        return runCatching {
            val batch = db.batch()
            val roomRef = db.collection("rooms").document(cleanRoomId)
            batch.update(
                roomRef,
                mapOf(
                    "priorityBroadcastActive" to true,
                    "priorityBroadcastId" to safeId,
                    "priorityBroadcastTitle" to safeTitle,
                    "priorityBroadcastMessage" to safeMsg,
                    "priorityBroadcastSenderName" to safeSender,
                    "priorityBroadcastAtLabel" to safeAt,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val msgRef = roomRef.collection("messages").document(safeId)
            batch.set(
                msgRef,
                mapOf(
                    "id" to safeId,
                    "roomId" to cleanRoomId,
                    "senderUid" to senderUid,
                    "senderName" to safeSender,
                    "senderVehicle" to senderVehicle.trim().ifBlank { "Pembimbing Rombongan" }.take(80),
                    "senderAvatarPreset" to senderAvatarPreset.name,
                    "type" to ChatMessageType.BROADCAST.name,
                    "textContent" to combinedText,
                    "voiceDurationSec" to 0,
                    "timestampLabel" to safeAt,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Unit
        }
    }

    suspend fun clearPriorityBroadcast(roomId: String): Result<Unit> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val cleanRoomId = normalizeRoomId(roomId)
        return runCatching {
            db.collection("rooms").document(cleanRoomId)
                .update(
                    mapOf(
                        "priorityBroadcastActive" to false,
                        "priorityBroadcastTitle" to "",
                        "priorityBroadcastMessage" to "",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Unit
        }
    }

    suspend fun sendManasikChatMessage(
        webBaseUrl: String,
        message: String,
        history: List<AssistantChatMessage>,
        roleId: AssistantRoleId,
        guideType: String,
        completedCount: Int,
        totalCount: Int,
        currentLocationText: String,
        configuredPublicUrl: String = ""
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        val configuredClean = normalizeHttpBaseUrl(configuredPublicUrl)
        val base = webBaseUrl.trim().trimEnd('/').ifBlank { configuredClean ?: PUBLIC_BASE_URL }
        runCatching {
            val historyArray = JSONArray()
            history.takeLast(20).forEach { entry ->
                historyArray.put(
                    JSONObject().apply {
                        put("role", if (entry.role == "model") "model" else "user")
                        put("text", entry.text)
                    }
                )
            }
            val contextObj = JSONObject().apply {
                put("guideType", guideType)
                put("completedCount", completedCount)
                put("totalCount", totalCount)
                if (currentLocationText.isNotBlank()) {
                    put("currentLocationText", currentLocationText)
                }
            }
            val bodyJson = JSONObject().apply {
                put("message", message.trim())
                put("history", historyArray)
                put("roleId", roleId.id)
                put("context", contextObj)
            }.toString()

            val attemptCall: (String) -> Pair<String, String> = { targetBase ->
                val endpoint = "$targetBase/api/gemini/chat"
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    instanceFollowRedirects = false
                    connectTimeout = 20000
                    readTimeout = 65000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty("Accept", "application/json")
                }
                try {
                    try {
                        conn.outputStream.use { os ->
                            os.write(bodyJson.toByteArray(StandardCharsets.UTF_8))
                        }
                    } catch (netErr: java.net.SocketTimeoutException) {
                        throw IllegalStateException(
                            "Koneksi ke server ($targetBase) melebihi batas waktu (timeout). Jika Cloud Run baru aktif (cold start), silakan tekan Kirim / Coba Lagi atau periksa URL Cloud Run di bawah."
                        )
                    } catch (hostErr: java.net.UnknownHostException) {
                        throw IllegalStateException(
                            "Alamat server ($targetBase) tidak ditemukan. Pastikan URL Cloud Run benar dan koneksi internet aktif."
                        )
                    } catch (connErr: java.net.ConnectException) {
                        throw IllegalStateException(
                            "Gagal terhubung ke server ($targetBase). Pastikan server Cloud Run aktif dan dapat diakses publik."
                        )
                    }
                    val code = try {
                        conn.responseCode
                    } catch (readTimeoutErr: java.net.SocketTimeoutException) {
                        throw IllegalStateException(
                            "Server ($targetBase) tidak merespons tepat waktu (timeout). Jika Cloud Run sedang cold start atau AI sedang memproses jawaban panjang, silakan coba kirim ulang."
                        )
                    }
                    val location = conn.getHeaderField("Location").orEmpty()
                    if (code in 300..399) {
                        if (location.contains("__cookie_check", ignoreCase = true) ||
                            location.contains("applet-auth-bridge", ignoreCase = true) ||
                            location.contains("accounts.google.com", ignoreCase = true) ||
                            location.contains("aistudio", ignoreCase = true)
                        ) {
                            throw IllegalStateException(
                                "Server ($targetBase) dilindungi proxy login AI Studio (applet-auth-bridge) sehingga APK Android tidak dapat memanggil /api/gemini/chat langsung. Deploy web ke Cloud Run (akses publik / unauthenticated), lalu buka web Cloud Run sebagai Admin atau masukkan URL Cloud Run (*.run.app) di bawah / di Admin Backend."
                            )
                        }
                        throw IllegalStateException(
                            "Server ($targetBase) mengalihkan request ($code). Pastikan URL menunjuk ke server Cloud Run Safar Tracking yang aktif."
                        )
                    }
                    val rawBody = (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.bufferedReader(StandardCharsets.UTF_8)
                        ?.use { it.readText() }
                        .orEmpty()

                    if (code == 401 || code == 403 || rawBody.contains("accounts.google.com", ignoreCase = true)) {
                        throw IllegalStateException(
                            "Server AI ($targetBase) menolak akses tanpa cookie login. Pastikan web di-deploy ke Cloud Run dengan akses publik (Allow unauthenticated invocations)."
                        )
                    }
                    if (code == 404) {
                        val healthStatus = probeWebEndpoint(targetBase)
                        val detailMsg = when (healthStatus) {
                            WebEndpointStatus.NOT_FOUND ->
                                "Server Web ($targetBase) belum aktif (HTTP 404). Deploy web ke Cloud Run atau masukkan URL Cloud Run yang aktif di bawah."
                            WebEndpointStatus.DEV_PROXY_AUTH ->
                                "Server ($targetBase) dilindungi proxy login AI Studio (applet-auth-bridge). Gunakan URL hasil deploy Cloud Run publik (non-ais-pre/ais-dev)."
                            WebEndpointStatus.OUTDATED_BUILD ->
                                "Web di ($targetBase) belum menjalankan server backend Express (/api/gemini/chat). Pastikan aplikasi dijalankan lewat server full-stack (npm start)."
                            WebEndpointStatus.LIVE_DIRECT ->
                                "Endpoint /api/gemini/chat belum ditemukan di server ($targetBase). Deploy ulang versi web terbaru."
                            WebEndpointStatus.UNREACHABLE ->
                                "Endpoint /api/gemini/chat tidak ditemukan di server ($targetBase) (HTTP 404)."
                        }
                        throw IllegalStateException(detailMsg)
                    }
                    val json = runCatching { JSONObject(rawBody) }.getOrNull()
                    if (code !in 200..299 || json == null || !json.optBoolean("ok", false)) {
                        val rawErr = json?.optString("error").orEmpty()
                        val serverErr = when {
                            code == 503 ||
                                rawErr.contains("503") ||
                                rawErr.contains("high demand", ignoreCase = true) ||
                                rawErr.contains("UNAVAILABLE", ignoreCase = true) ->
                                "Server AI Gemini sedang mengalami lonjakan trafik sementara (503). Silakan tunggu beberapa detik lalu tekan Kirim Ulang."
                            rawErr.isNotBlank() -> rawErr
                            else -> "Gagal menghubungi Mutawwif AI (HTTP $code)."
                        }
                        throw IllegalStateException(serverErr)
                    }
                    val reply = json.optString("reply", "").trim()
                    if (reply.isEmpty()) {
                        throw IllegalStateException("Jawaban Mutawwif AI kosong.")
                    }
                    val model = json.optString("model", "gemini-4-hydrogen")
                    reply to model
                } finally {
                    conn.disconnect()
                }
            }

            try {
                attemptCall(base)
            } catch (firstErr: Throwable) {
                val msg = firstErr.message.orEmpty()
                val isUpstreamRateOrOverload = msg.contains("503") ||
                    msg.contains("kuota", ignoreCase = true) ||
                    msg.contains("lonjakan trafik", ignoreCase = true)
                if (isUpstreamRateOrOverload) {
                    throw firstErr
                }
                val fallbackCandidates = listOfNotNull(configuredClean, PUBLIC_BASE_URL, SHARED_BASE_URL)
                    .distinct()
                    .filter { it != base }
                val liveFallback = fallbackCandidates.firstOrNull {
                    probeWebEndpoint(it) == WebEndpointStatus.LIVE_DIRECT
                }
                if (liveFallback != null) {
                    attemptCall(liveFallback)
                } else {
                    throw firstErr
                }
            }
        }
    }

    // --- Family Monitoring (Personal Invite Links, Grants & Single-Member Monitor) ---

    fun extractFamilyInviteCode(rawInput: String): String? {
        val upper = rawInput.trim().uppercase(Locale.ROOT)
        if (upper.isEmpty()) return null
        Regex("[?&]FAMILY=(FAM-[A-Z0-9]{4,28})")
            .find(upper)?.groupValues?.getOrNull(1)?.let { return it.take(32) }
        Regex("/FAMILY/(FAM-[A-Z0-9]{4,28})")
            .find(upper)?.groupValues?.getOrNull(1)?.let { return it.take(32) }
        return Regex("FAM-[A-Z0-9]{4,28}")
            .find(upper)?.value?.take(32)
    }

    private val secureRandom = SecureRandom()

    fun generateFamilyInviteCode(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val suffix = (1..6).map { alphabet[secureRandom.nextInt(alphabet.length)] }.joinToString("")
        return "FAM-$suffix"
    }

    private fun mapDocToFamilyLink(
        inviteCode: String,
        getField: (String) -> Any?,
        createdTs: Timestamp?,
        updatedTs: Timestamp?
    ): FamilyLinkInfo {
        val presetName = (getField("targetAvatarPreset") as? String)?.trim().orEmpty()
        val preset = runCatching { AvatarPreset.valueOf(presetName) }.getOrDefault(AvatarPreset.HELMET_TOURING)
        return FamilyLinkInfo(
            inviteCode = ((getField("inviteCode") as? String)?.ifBlank { inviteCode }) ?: inviteCode,
            roomId = (getField("roomId") as? String).orEmpty(),
            roomTitle = ((getField("roomTitle") as? String)?.ifBlank { "Rombongan Safar" }) ?: "Rombongan Safar",
            targetUid = (getField("targetUid") as? String).orEmpty(),
            targetName = ((getField("targetName") as? String)?.ifBlank { "Jamaah" }) ?: "Jamaah",
            targetVehicleDetail = (getField("targetVehicleDetail") as? String).orEmpty(),
            targetAvatarPreset = preset,
            destinationName = (getField("destinationName") as? String).orEmpty(),
            active = getField("active") as? Boolean ?: false,
            claimedByUid = (getField("claimedByUid") as? String).orEmpty(),
            claimedByName = (getField("claimedByName") as? String).orEmpty(),
            createdAtLabel = formatTimestamp(createdTs, "Baru saja"),
            updatedAtLabel = formatTimestamp(updatedTs, "Baru saja")
        )
    }

    fun subscribeToMyFamilyLink(
        roomId: String,
        targetUid: String,
        onUpdate: (FamilyLinkInfo?) -> Unit
    ): () -> Unit {
        val db = getFirestore()
        val cleanRoomId = normalizeRoomId(roomId)
        if (db == null || cleanRoomId.isBlank() || targetUid.isBlank()) {
            onUpdate(null)
            return {}
        }
        val reg = db.collection("family_links")
            .whereEqualTo("targetUid", targetUid)
            .addSnapshotListener { snap, _ ->
                if (snap == null) {
                    onUpdate(null)
                    return@addSnapshotListener
                }
                val matching = snap.documents
                    .map { doc ->
                        val sortMs = doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                        val info = mapDocToFamilyLink(
                            inviteCode = doc.id,
                            getField = { key -> doc.get(key) },
                            createdTs = doc.getTimestamp("createdAt"),
                            updatedTs = doc.getTimestamp("updatedAt")
                        )
                        sortMs to info
                    }
                    .filter { (_, info) -> info.roomId == cleanRoomId && info.active }
                    .sortedByDescending { (ms, _) -> ms }
                onUpdate(matching.firstOrNull()?.second)
            }
        return { reg.remove() }
    }

    suspend fun createOrGetFamilyInviteLink(
        roomId: String,
        roomTitle: String,
        targetUid: String,
        targetName: String,
        targetVehicleDetail: String,
        targetAvatarPreset: AvatarPreset,
        destinationName: String
    ): Result<FamilyLinkInfo> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val cleanRoomId = normalizeRoomId(roomId)
        if (cleanRoomId.isBlank() || targetUid.isBlank()) {
            return Result.failure(IllegalArgumentException("Data room atau akun jamaah tidak valid."))
        }
        return runCatching {
            val existingSnap = db.collection("family_links")
                .whereEqualTo("targetUid", targetUid)
                .get()
                .await()
            val activeExisting = existingSnap.documents
                .map { doc ->
                    mapDocToFamilyLink(
                        inviteCode = doc.id,
                        getField = { key -> doc.get(key) },
                        createdTs = doc.getTimestamp("createdAt"),
                        updatedTs = doc.getTimestamp("updatedAt")
                    )
                }
                .firstOrNull { it.roomId == cleanRoomId && it.active }
            if (activeExisting != null) {
                return@runCatching activeExisting
            }

            val inviteCode = generateFamilyInviteCode()
            val safeRoomTitle = roomTitle.trim().ifBlank { "Rombongan Safar" }.take(100)
            val safeTargetUid = targetUid.take(128)
            val safeTargetName = targetName.trim().ifBlank { "Jamaah" }.take(80)
            val safeVehicle = targetVehicleDetail.trim().take(80)
            val safePreset = targetAvatarPreset.name.take(40)
            val safeDest = destinationName.trim().take(120)

            val payload = hashMapOf<String, Any>(
                "inviteCode" to inviteCode,
                "roomId" to cleanRoomId.take(32),
                "roomTitle" to safeRoomTitle,
                "targetUid" to safeTargetUid,
                "targetName" to safeTargetName,
                "targetVehicleDetail" to safeVehicle,
                "targetAvatarPreset" to safePreset,
                "destinationName" to safeDest,
                "active" to true,
                "claimedByUid" to "",
                "claimedByName" to "",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("family_links").document(inviteCode).set(payload).await()
            FamilyLinkInfo(
                inviteCode = inviteCode,
                roomId = cleanRoomId.take(32),
                roomTitle = safeRoomTitle,
                targetUid = safeTargetUid,
                targetName = safeTargetName,
                targetVehicleDetail = safeVehicle,
                targetAvatarPreset = targetAvatarPreset,
                destinationName = safeDest,
                active = true,
                claimedByUid = "",
                claimedByName = "",
                createdAtLabel = "Baru saja",
                updatedAtLabel = "Baru saja"
            )
        }
    }

    suspend fun regenerateFamilyInviteLink(
        previousInviteCode: String?,
        roomId: String,
        roomTitle: String,
        targetUid: String,
        targetName: String,
        targetVehicleDetail: String,
        targetAvatarPreset: AvatarPreset,
        destinationName: String
    ): Result<FamilyLinkInfo> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val cleanRoomId = normalizeRoomId(roomId)
        return runCatching {
            val cleanPrev = previousInviteCode?.let { extractFamilyInviteCode(it) }
            if (!cleanPrev.isNullOrBlank()) {
                runCatching {
                    db.collection("family_links").document(cleanPrev)
                        .update(
                            mapOf(
                                "active" to false,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                }
            }
            val inviteCode = generateFamilyInviteCode()
            val safeRoomTitle = roomTitle.trim().ifBlank { "Rombongan Safar" }.take(100)
            val safeTargetUid = targetUid.take(128)
            val safeTargetName = targetName.trim().ifBlank { "Jamaah" }.take(80)
            val safeVehicle = targetVehicleDetail.trim().take(80)
            val safePreset = targetAvatarPreset.name.take(40)
            val safeDest = destinationName.trim().take(120)

            val payload = hashMapOf<String, Any>(
                "inviteCode" to inviteCode,
                "roomId" to cleanRoomId.take(32),
                "roomTitle" to safeRoomTitle,
                "targetUid" to safeTargetUid,
                "targetName" to safeTargetName,
                "targetVehicleDetail" to safeVehicle,
                "targetAvatarPreset" to safePreset,
                "destinationName" to safeDest,
                "active" to true,
                "claimedByUid" to "",
                "claimedByName" to "",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("family_links").document(inviteCode).set(payload).await()
            FamilyLinkInfo(
                inviteCode = inviteCode,
                roomId = cleanRoomId.take(32),
                roomTitle = safeRoomTitle,
                targetUid = safeTargetUid,
                targetName = safeTargetName,
                targetVehicleDetail = safeVehicle,
                targetAvatarPreset = targetAvatarPreset,
                destinationName = safeDest,
                active = true,
                claimedByUid = "",
                claimedByName = "",
                createdAtLabel = "Baru saja",
                updatedAtLabel = "Baru saja"
            )
        }
    }

    suspend fun revokeFamilyInviteLink(inviteCode: String): Result<Unit> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val clean = extractFamilyInviteCode(inviteCode)
            ?: return Result.failure(IllegalArgumentException("Kode undangan keluarga tidak valid."))
        return runCatching {
            db.collection("family_links").document(clean)
                .update(
                    mapOf(
                        "active" to false,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Unit
        }
    }

    suspend fun redeemFamilyInviteLink(
        rawCodeOrUrl: String,
        familyUid: String,
        familyName: String
    ): Result<FamilyGrantInfo> {
        val db = getFirestore()
            ?: return Result.failure(IllegalStateException("Firestore tidak tersedia."))
        val inviteCode = extractFamilyInviteCode(rawCodeOrUrl)
            ?: return Result.failure(
                IllegalArgumentException(
                    "Kode atau link pantauan keluarga tidak valid. Gunakan link/kode berformat FAM-XXXXXX dari anggota rombongan."
                )
            )
        return runCatching {
            val linkRef = db.collection("family_links").document(inviteCode)
            val linkSnap = linkRef.get().await()
            if (!linkSnap.exists()) {
                throw IllegalStateException(
                    "Kode pantauan keluarga \"$inviteCode\" tidak ditemukan. Pastikan link berasal dari anggota rombongan yang aktif."
                )
            }
            val linkData = mapDocToFamilyLink(
                inviteCode = inviteCode,
                getField = { key -> linkSnap.get(key) },
                createdTs = linkSnap.getTimestamp("createdAt"),
                updatedTs = linkSnap.getTimestamp("updatedAt")
            )
            if (!linkData.active) {
                throw IllegalStateException(
                    "Link pantauan keluarga \"$inviteCode\" sudah dinonaktifkan oleh anggota rombongan."
                )
            }
            if (linkData.claimedByUid.isNotBlank() && linkData.claimedByUid != familyUid) {
                val claimedLabel = linkData.claimedByName.ifBlank { "Terdaftar" }
                throw IllegalStateException(
                    "Link ini sudah terhubung ke akun keluarga lain ($claimedLabel). Minta anggota rombongan membuat kode baru jika ingin mengganti perangkat."
                )
            }

            val grantRef = db.collection("family_grants").document(familyUid)
            val grantSnap = grantRef.get().await()
            val cleanFamilyName = familyName.trim().ifBlank { "Keluarga Jamaah" }.take(80)

            val batch = db.batch()
            batch.update(
                linkRef,
                mapOf(
                    "claimedByUid" to familyUid.take(128),
                    "claimedByName" to cleanFamilyName,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            if (grantSnap.exists()) {
                batch.update(
                    grantRef,
                    mapOf(
                        "inviteCode" to inviteCode,
                        "roomId" to linkData.roomId.take(32),
                        "targetUid" to linkData.targetUid.take(128),
                        "targetName" to linkData.targetName.take(80),
                        "active" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    grantRef,
                    mapOf(
                        "familyUid" to familyUid.take(128),
                        "inviteCode" to inviteCode,
                        "roomId" to linkData.roomId.take(32),
                        "targetUid" to linkData.targetUid.take(128),
                        "targetName" to linkData.targetName.take(80),
                        "active" to true,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            FamilyGrantInfo(
                familyUid = familyUid,
                inviteCode = inviteCode,
                roomId = linkData.roomId,
                targetUid = linkData.targetUid,
                targetName = linkData.targetName,
                active = true
            )
        }
    }

    suspend fun loadActiveFamilyGrant(familyUid: String): FamilyGrantInfo? {
        val db = getFirestore() ?: return null
        if (familyUid.isBlank()) return null
        return runCatching {
            val grantSnap = db.collection("family_grants").document(familyUid).get().await()
            if (!grantSnap.exists()) return@runCatching null
            if (grantSnap.getBoolean("active") != true) return@runCatching null
            val inviteCode = grantSnap.getString("inviteCode").orEmpty()
            val roomId = grantSnap.getString("roomId").orEmpty()
            val targetUid = grantSnap.getString("targetUid").orEmpty()
            if (inviteCode.isBlank() || roomId.isBlank() || targetUid.isBlank()) return@runCatching null

            val linkSnap = db.collection("family_links").document(inviteCode).get().await()
            if (!linkSnap.exists()) return@runCatching null
            if (linkSnap.getBoolean("active") != true) return@runCatching null
            val claimedByUid = linkSnap.getString("claimedByUid").orEmpty()
            if (claimedByUid.isNotBlank() && claimedByUid != familyUid) return@runCatching null

            FamilyGrantInfo(
                familyUid = familyUid,
                inviteCode = inviteCode,
                roomId = roomId,
                targetUid = targetUid,
                targetName = grantSnap.getString("targetName")
                    ?.ifBlank { linkSnap.getString("targetName").orEmpty() }
                    ?.ifBlank { "Jamaah" } ?: "Jamaah",
                active = true
            )
        }.getOrNull()
    }

    suspend fun clearFamilyGrant(familyUid: String) {
        val db = getFirestore() ?: return
        if (familyUid.isBlank()) return
        runCatching {
            val grantRef = db.collection("family_grants").document(familyUid)
            val snap = grantRef.get().await()
            if (snap.exists() && snap.getBoolean("active") == true) {
                grantRef.update(
                    mapOf(
                        "active" to false,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }
    }

    fun subscribeToFamilyMonitor(
        grant: FamilyGrantInfo,
        onSnapshotUpdate: (FamilyMonitorSnapshot) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = getFirestore() ?: return {}
        val cleanRoomId = normalizeRoomId(grant.roomId)
        val lock = Any()
        var snapshotState = FamilyMonitorSnapshot()

        fun emit() {
            val clock = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            val copy = synchronized(lock) {
                snapshotState = snapshotState.copy(lastSyncLabel = clock)
                snapshotState
            }
            onSnapshotUpdate(copy)
        }

        val regs = mutableListOf<ListenerRegistration>()

        regs += db.collection("family_links").document(grant.inviteCode)
            .addSnapshotListener { snap, _ ->
                synchronized(lock) {
                    if (snap == null || !snap.exists()) {
                        snapshotState = snapshotState.copy(linkActive = false)
                    } else {
                        val claimed = snap.getString("claimedByUid").orEmpty()
                        val stillValid = (snap.getBoolean("active") == true) &&
                            (claimed.isEmpty() || claimed == grant.familyUid)
                        snapshotState = snapshotState.copy(
                            linkActive = stillValid,
                            roomTitle = snap.getString("roomTitle")?.ifBlank { snapshotState.roomTitle } ?: snapshotState.roomTitle,
                            destinationName = snap.getString("destinationName")?.ifBlank { snapshotState.destinationName } ?: snapshotState.destinationName
                        )
                    }
                }
                emit()
            }

        regs += db.collection("rooms").document(cleanRoomId)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError("Gagal memuat info rombongan: ${err.localizedMessage ?: "akses ditolak"}")
                    return@addSnapshotListener
                }
                synchronized(lock) {
                    if (snap == null || !snap.exists()) {
                        snapshotState = snapshotState.copy(roomStatus = "FINISHED")
                    } else {
                        val decoded = GeoUtils.decodePolyline(snap.getString("encodedPolyline").orEmpty())
                        val originLat = snap.getDouble("originLat") ?: 21.4180
                        val originLng = snap.getDouble("originLng") ?: 39.8275
                        val destLat = snap.getDouble("destLat") ?: 21.4225
                        val destLng = snap.getDouble("destLng") ?: 39.8262
                        val waypoints = if (decoded.size >= 2) {
                            GeoUtils.toRoutePoints(decoded)
                        } else {
                            listOf(
                                RoutePoint(0.14f, 0.86f, originLat, originLng),
                                RoutePoint(0.86f, 0.14f, destLat, destLng)
                            )
                        }
                        val destName = snap.getString("destinationName")?.ifBlank { "Tujuan Ziarah" } ?: "Tujuan Ziarah"
                        val destAddr = snap.getString("destinationAddress").orEmpty()
                        val cfg = ConvoyRouteConfig(
                            originName = snap.getString("originName")?.ifBlank { "Titik Keberangkatan" } ?: "Titik Keberangkatan",
                            originAddress = snap.getString("originAddress").orEmpty(),
                            originLockedByLeader = true,
                            destinationName = destName,
                            destinationAddress = destAddr,
                            estimatedDurationMillis = (snap.getLong("estimatedDurationMillis") ?: 0L).coerceAtLeast(0L),
                            waypoints = waypoints,
                            checkpoints = emptyList(),
                            totalRouteMeters = (snap.getLong("totalRouteMeters") ?: 12000L).toInt(),
                            offRouteToleranceMeters = (snap.getLong("offRouteToleranceMeters") ?: 75L).toInt(),
                            maxStragglerDistanceMeters = (snap.getLong("maxStragglerDistanceMeters") ?: 1000L).toInt(),
                            soundAlertEnabled = false
                        )
                        snapshotState = snapshotState.copy(
                            roomStatus = if (snap.getString("status") == "FINISHED") "FINISHED" else "ACTIVE",
                            roomTitle = snap.getString("roomTitle")?.ifBlank { snapshotState.roomTitle } ?: snapshotState.roomTitle,
                            destinationName = destName,
                            destinationAddress = destAddr,
                            routeConfig = cfg
                        )
                    }
                }
                emit()
            }

        regs += db.collection("rooms").document(cleanRoomId)
            .collection("members").document(grant.targetUid)
            .addSnapshotListener { doc, err ->
                if (err != null) {
                    onError("Akses posisi jamaah dibatasi atau terputus: ${err.localizedMessage ?: "akses ditolak"}")
                    return@addSnapshotListener
                }
                synchronized(lock) {
                    if (doc == null || !doc.exists()) {
                        snapshotState = snapshotState.copy(targetMember = null)
                    } else {
                        val updatedTs = doc.getTimestamp("updatedAt")
                        val member = ConvoyMember(
                            id = doc.getString("uid") ?: doc.id,
                            fullName = doc.getString("fullName") ?: grant.targetName.ifBlank { "Jamaah" },
                            vehicleType = runCatching {
                                VehicleType.valueOf(doc.getString("vehicleType") ?: "MOBIL")
                            }.getOrDefault(VehicleType.MOBIL),
                            vehicleDetail = doc.getString("vehicleDetail").orEmpty(),
                            licensePlate = doc.getString("licensePlate").orEmpty(),
                            emergencyContact = "",
                            role = runCatching {
                                UserRole.valueOf(doc.getString("role") ?: "MEMBER")
                            }.getOrDefault(UserRole.MEMBER),
                            joinedAtLabel = formatTimestamp(doc.getTimestamp("joinedAt"), "Aktif"),
                            isCurrentUser = true,
                            isSweeper = doc.getBoolean("isSweeper") ?: false,
                            lastUpdatedEpochMs = updatedTs?.toDate()?.time ?: 0L,
                            avatarPreset = runCatching {
                                AvatarPreset.valueOf(doc.getString("avatarPreset") ?: "HELMET_TOURING")
                            }.getOrDefault(AvatarPreset.HELMET_TOURING),
                            conditionStatus = runCatching {
                                MemberConditionStatus.valueOf(doc.getString("conditionStatus") ?: "AMAN")
                            }.getOrDefault(MemberConditionStatus.AMAN),
                            connectionStatus = runCatching {
                                ConnectionStatus.valueOf(doc.getString("connectionStatus") ?: "CONNECTED")
                            }.getOrDefault(ConnectionStatus.CONNECTED),
                            lastLocationText = doc.getString("lastLocationText") ?: "GPS Aktif",
                            lastUpdatedLabel = formatTimestamp(updatedTs, "Baru saja"),
                            convoyOrderRank = 1,
                            mapPosition = MapPosition(
                                routeProgress = (doc.getDouble("routeProgress") ?: 0.05).toFloat(),
                                xFraction = (doc.getDouble("xFraction") ?: 0.5).toFloat(),
                                yFraction = (doc.getDouble("yFraction") ?: 0.5).toFloat(),
                                latitude = doc.getDouble("latitude") ?: 21.4225,
                                longitude = doc.getDouble("longitude") ?: 39.8262,
                                speedKmh = (doc.getLong("speedKmh") ?: 0L).toInt(),
                                heading = (doc.getLong("heading") ?: 0L).toInt(),
                                accuracyMeters = (doc.getLong("accuracyMeters") ?: 20L).toInt()
                            )
                        )
                        snapshotState = snapshotState.copy(targetMember = member)
                    }
                }
                emit()
            }

        regs += db.collection("rooms").document(cleanRoomId)
            .collection("activities")
            .whereEqualTo("roomId", cleanRoomId)
            .addSnapshotListener { snap, _ ->
                if (snap == null) return@addSnapshotListener
                val list = snap.documents.mapIndexed { idx, doc ->
                    RoomActivityItem(
                        id = doc.getString("id") ?: doc.id,
                        title = doc.getString("title") ?: "Kegiatan Umroh",
                        timeLabel = doc.getString("timeLabel").orEmpty(),
                        locationNote = doc.getString("locationNote").orEmpty(),
                        orderIndex = (doc.getLong("orderIndex") ?: idx.toLong()).toInt(),
                        createdByUid = doc.getString("createdByUid").orEmpty(),
                        createdAtMs = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
                        updatedAtMs = doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                    )
                }.sortedWith(compareBy<RoomActivityItem> { it.orderIndex }.thenBy { it.createdAtMs })
                synchronized(lock) {
                    snapshotState = snapshotState.copy(activities = list)
                }
                emit()
            }

        regs += db.collection("rooms").document(cleanRoomId)
            .collection("activityProgress").document(grant.targetUid)
            .addSnapshotListener { doc, _ ->
                synchronized(lock) {
                    if (doc == null || !doc.exists()) {
                        snapshotState = snapshotState.copy(
                            completedActivityIds = emptyList(),
                            completedTimes = emptyMap()
                        )
                    } else {
                        val completedIds = (doc.get("completedActivityIds") as? List<*>)
                            ?.mapNotNull { it as? String }
                            ?.filter { it.isNotBlank() }
                            .orEmpty()
                        val recordMap = linkedMapOf<String, String>()
                        val rawRecords = (doc.get("completedRecords") as? List<*>)
                            ?.mapNotNull { it as? String }
                            .orEmpty()
                        rawRecords.forEach { rec ->
                            val parts = rec.split("|", limit = 2)
                            val actId = parts.getOrNull(0)?.trim().orEmpty()
                            val time = parts.getOrNull(1)?.trim().orEmpty()
                            if (actId.isNotEmpty() && time.isNotEmpty()) {
                                recordMap[actId] = time
                            }
                        }
                        snapshotState = snapshotState.copy(
                            completedActivityIds = completedIds,
                            completedTimes = recordMap
                        )
                    }
                }
                emit()
            }

        return { regs.forEach { it.remove() } }
    }

    // ==================== TOKO SAFAR & KUOTA ROAMING ====================

    fun subscribeToStoreProducts(
        onUpdate: (List<StoreProduct>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = getFirestore() ?: run {
            onUpdate(emptyList())
            return {}
        }
        if (currentUid() == null) {
            onUpdate(emptyList())
            return {}
        }
        val reg = db.collection("store_products")
            .limit(60)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError(err.localizedMessage ?: "Gagal memuat produk toko.")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val items = snap.documents.mapNotNull { doc ->
                    runCatching {
                        val rawVariants = (doc.get("variantOptions") as? List<*>)
                            ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
                            ?.take(12)
                            .orEmpty()
                        StoreProduct(
                            id = doc.getString("id") ?: doc.id,
                            sku = doc.getString("sku") ?: doc.id.uppercase(Locale.ROOT),
                            title = doc.getString("title") ?: "Produk Safar",
                            subtitle = doc.getString("subtitle").orEmpty(),
                            description = doc.getString("description").orEmpty(),
                            category = StoreCategory.fromId(doc.getString("category")),
                            productType = StoreProductType.fromId(doc.getString("productType")),
                            priceIdr = (doc.getLong("priceIdr") ?: 0L).coerceAtLeast(0L),
                            compareAtPriceIdr = (doc.getLong("compareAtPriceIdr") ?: 0L).coerceAtLeast(0L),
                            discountPercent = (doc.getLong("discountPercent") ?: 0L).toInt().coerceIn(0, 95),
                            stock = (doc.getLong("stock") ?: 0L).toInt().coerceAtLeast(0),
                            weightGrams = (doc.getLong("weightGrams") ?: 0L).toInt().coerceAtLeast(0),
                            imageKey = doc.getString("imageKey") ?: "ihram",
                            imageUrl = doc.getString("imageUrl").orEmpty(),
                            countryCode = doc.getString("countryCode").orEmpty(),
                            countryName = doc.getString("countryName").orEmpty(),
                            quotaLabel = doc.getString("quotaLabel").orEmpty(),
                            validityDays = (doc.getLong("validityDays") ?: 0L).toInt().coerceAtLeast(0),
                            operatorNames = doc.getString("operatorNames").orEmpty(),
                            roamingType = doc.getString("roamingType").orEmpty(),
                            variantOptions = rawVariants,
                            isFeatured = doc.getBoolean("isFeatured") ?: false,
                            active = doc.getBoolean("active") ?: true,
                            updatedAtMs = doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                        )
                    }.getOrNull()
                }.sortedWith(compareByDescending<StoreProduct> { it.isFeatured }.thenByDescending { it.updatedAtMs })
                onUpdate(items)
            }
        return { reg.remove() }
    }

    fun subscribeToStoreDiscounts(
        onUpdate: (List<StoreDiscount>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = getFirestore() ?: run {
            onUpdate(emptyList())
            return {}
        }
        if (currentUid() == null) {
            onUpdate(emptyList())
            return {}
        }
        val reg = db.collection("store_discounts")
            .limit(40)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError(err.localizedMessage ?: "Gagal memuat kode promo.")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val items = snap.documents.mapNotNull { doc ->
                    runCatching {
                        val cleanCode = (doc.getString("code") ?: doc.id).trim().uppercase(Locale.ROOT)
                        StoreDiscount(
                            id = cleanCode,
                            code = cleanCode,
                            title = doc.getString("title") ?: "Promo Safar",
                            discountType = StoreDiscountType.fromId(doc.getString("discountType")),
                            discountValue = (doc.getLong("discountValue") ?: 1L).coerceAtLeast(1L),
                            minSubtotalIdr = (doc.getLong("minSubtotalIdr") ?: 0L).coerceAtLeast(0L),
                            maxDiscountIdr = (doc.getLong("maxDiscountIdr") ?: 0L).coerceAtLeast(0L),
                            appliesToCategory = doc.getString("appliesToCategory") ?: "ALL",
                            validUntilMs = (doc.getLong("validUntilMs") ?: 0L).coerceAtLeast(0L),
                            usageLimit = (doc.getLong("usageLimit") ?: 0L).toInt().coerceAtLeast(0),
                            active = doc.getBoolean("active") ?: true
                        )
                    }.getOrNull()
                }
                onUpdate(items)
            }
        return { reg.remove() }
    }

    fun subscribeToStoreSettings(
        onUpdate: (StoreSettings) -> Unit
    ): () -> Unit {
        val db = getFirestore() ?: run {
            onUpdate(StoreSettings())
            return {}
        }
        if (currentUid() == null) {
            onUpdate(StoreSettings())
            return {}
        }
        val reg = db.collection("store_settings").document("config")
            .addSnapshotListener { doc, _ ->
                if (doc == null || !doc.exists()) {
                    onUpdate(StoreSettings())
                    return@addSnapshotListener
                }
                val def = StoreSettings()
                onUpdate(
                    StoreSettings(
                        settingId = "config",
                        storeOpen = doc.getBoolean("storeOpen") ?: def.storeOpen,
                        storeHeadline = doc.getString("storeHeadline")?.takeIf { it.isNotBlank() } ?: def.storeHeadline,
                        whatsappContact = doc.getString("whatsappContact")?.takeIf { it.isNotBlank() } ?: def.whatsappContact,
                        paymentInstructions = doc.getString("paymentInstructions")?.takeIf { it.isNotBlank() } ?: def.paymentInstructions,
                        freeShippingThresholdIdr = (doc.getLong("freeShippingThresholdIdr") ?: def.freeShippingThresholdIdr).coerceAtLeast(0L),
                        jneRateIdr = (doc.getLong("jneRateIdr") ?: def.jneRateIdr).coerceAtLeast(0L),
                        jntRateIdr = (doc.getLong("jntRateIdr") ?: def.jntRateIdr).coerceAtLeast(0L),
                        sicepatRateIdr = (doc.getLong("sicepatRateIdr") ?: def.sicepatRateIdr).coerceAtLeast(0L),
                        haramainCargoRateIdr = (doc.getLong("haramainCargoRateIdr") ?: def.haramainCargoRateIdr).coerceAtLeast(0L),
                        roamingInstantFeeIdr = (doc.getLong("roamingInstantFeeIdr") ?: def.roamingInstantFeeIdr).coerceAtLeast(0L)
                    )
                )
            }
        return { reg.remove() }
    }

    private fun mapStoreOrder(doc: com.google.firebase.firestore.DocumentSnapshot): StoreOrder {
        val rawItems = (doc.get("items") as? List<*>) ?: emptyList<Any?>()
        val parsedItems = rawItems.mapNotNull { entry ->
            val map = entry as? Map<*, *> ?: return@mapNotNull null
            StoreOrderItem(
                productId = map["productId"]?.toString().orEmpty(),
                sku = map["sku"]?.toString().orEmpty(),
                title = map["title"]?.toString() ?: "Item Safar",
                category = StoreCategory.fromId(map["category"]?.toString()),
                productType = StoreProductType.fromId(map["productType"]?.toString()),
                selectedVariant = map["selectedVariant"]?.toString().orEmpty(),
                quantity = ((map["quantity"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
                unitPriceIdr = ((map["unitPriceIdr"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L),
                lineTotalIdr = ((map["lineTotalIdr"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L),
                countryName = map["countryName"]?.toString().orEmpty(),
                quotaLabel = map["quotaLabel"]?.toString().orEmpty(),
                validityDays = ((map["validityDays"] as? Number)?.toInt() ?: 0).coerceAtLeast(0)
            )
        }
        val ts = doc.getTimestamp("createdAt")
        val createdLabel = formatOrderTimestamp(ts, "Baru saja")
        return StoreOrder(
            id = doc.getString("id") ?: doc.id,
            orderCode = doc.getString("orderCode") ?: doc.id.uppercase(Locale.ROOT),
            buyerUid = doc.getString("buyerUid").orEmpty(),
            buyerName = doc.getString("buyerName") ?: "Pembeli Safar",
            buyerEmail = doc.getString("buyerEmail").orEmpty(),
            buyerPhone = doc.getString("buyerPhone").orEmpty(),
            orderType = doc.getString("orderType") ?: "PHYSICAL",
            items = parsedItems,
            subtotalIdr = (doc.getLong("subtotalIdr") ?: 0L).coerceAtLeast(0L),
            discountCode = doc.getString("discountCode").orEmpty(),
            discountAmountIdr = (doc.getLong("discountAmountIdr") ?: 0L).coerceAtLeast(0L),
            shippingCostIdr = (doc.getLong("shippingCostIdr") ?: 0L).coerceAtLeast(0L),
            totalIdr = (doc.getLong("totalIdr") ?: 0L).coerceAtLeast(0L),
            shippingCourier = doc.getString("shippingCourier").orEmpty(),
            shippingAddress = doc.getString("shippingAddress").orEmpty(),
            trackingNumber = doc.getString("trackingNumber").orEmpty(),
            roamingTargetNumber = doc.getString("roamingTargetNumber").orEmpty(),
            roamingActivationCode = doc.getString("roamingActivationCode").orEmpty(),
            roamingActivationNote = doc.getString("roamingActivationNote").orEmpty(),
            paymentMethod = doc.getString("paymentMethod").orEmpty(),
            paymentProofNote = doc.getString("paymentProofNote").orEmpty(),
            buyerNote = doc.getString("buyerNote").orEmpty(),
            adminNotes = doc.getString("adminNotes").orEmpty(),
            orderStatus = StoreOrderStatus.fromId(doc.getString("orderStatus")),
            createdAtMs = ts?.toDate()?.time ?: 0L,
            createdAtLabel = createdLabel
        )
    }

    fun subscribeToMyStoreOrders(
        uid: String,
        onUpdate: (List<StoreOrder>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = getFirestore() ?: run {
            onUpdate(emptyList())
            return {}
        }
        val cleanUid = uid.trim()
        if (cleanUid.isEmpty()) {
            onUpdate(emptyList())
            return {}
        }
        val reg = db.collection("store_orders")
            .whereEqualTo("buyerUid", cleanUid)
            .limit(40)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError(err.localizedMessage ?: "Gagal memuat pesanan saya.")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val orders = snap.documents
                    .mapNotNull { doc -> runCatching { mapStoreOrder(doc) }.getOrNull() }
                    .sortedByDescending { it.createdAtMs }
                onUpdate(orders)
            }
        return { reg.remove() }
    }

    fun subscribeToAdminStoreOrders(
        allowVerifiedStaff: Boolean = false,
        onUpdate: (List<StoreOrder>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = getFirestore() ?: run {
            onUpdate(emptyList())
            return {}
        }
        val caller = getAuth()?.currentUser
        val verifiedSession = caller != null &&
            !caller.isAnonymous &&
            !isDeviceCloudGuestUser(caller) &&
            caller.isEmailVerified
        if (!isVerifiedAdminSession() && !(allowVerifiedStaff && verifiedSession)) {
            onUpdate(emptyList())
            return {}
        }
        val reg = db.collection("store_orders")
            .limit(80)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError(err.localizedMessage ?: "Gagal memuat penjualan toko.")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val orders = snap.documents
                    .mapNotNull { doc -> runCatching { mapStoreOrder(doc) }.getOrNull() }
                    .sortedByDescending { it.createdAtMs }
                onUpdate(orders)
            }
        return { reg.remove() }
    }

    suspend fun createStoreOrder(
        buyerName: String,
        buyerEmail: String,
        buyerPhone: String,
        items: List<StoreOrderItem>,
        subtotalIdr: Long,
        discountCode: String,
        discountAmountIdr: Long,
        shippingCostIdr: Long,
        shippingCourier: String,
        shippingAddress: String,
        roamingTargetNumber: String,
        paymentMethod: String,
        buyerNote: String
    ): Result<StoreOrder> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val uid = ensureSignedInUidResult().getOrThrow()
            require(items.isNotEmpty()) { "Keranjang belanja masih kosong." }
            val now = System.currentTimeMillis()
            val randHex = UUID.randomUUID().toString().replace("-", "").take(6).uppercase(Locale.ROOT)
            val orderId = "ord-$now-${randHex.lowercase(Locale.ROOT)}"
            val orderCode = "SFR-$randHex"

            val hasPhysical = items.any { it.productType == StoreProductType.PHYSICAL }
            val hasRoaming = items.any { it.productType == StoreProductType.DIGITAL_ROAMING }
            val orderType = when {
                hasPhysical && hasRoaming -> "MIXED"
                hasRoaming -> "ROAMING"
                else -> "PHYSICAL"
            }

            val safeSubtotal = subtotalIdr.coerceAtLeast(0L)
            val safeDiscount = discountAmountIdr.coerceIn(0L, safeSubtotal)
            val safeShipping = shippingCostIdr.coerceAtLeast(0L)
            val safeTotal = (safeSubtotal - safeDiscount + safeShipping).coerceAtLeast(0L)
            val clampedItems = items.take(20)
            val serializedItems = clampedItems.map { item ->
                hashMapOf<String, Any>(
                    "productId" to item.productId.take(128),
                    "sku" to item.sku.take(40),
                    "title" to item.title.take(120),
                    "category" to item.category.id,
                    "productType" to item.productType.id,
                    "selectedVariant" to item.selectedVariant.take(60),
                    "quantity" to item.quantity.coerceAtLeast(1),
                    "unitPriceIdr" to item.unitPriceIdr.coerceAtLeast(0L),
                    "lineTotalIdr" to item.lineTotalIdr.coerceAtLeast(0L),
                    "countryName" to item.countryName.take(60),
                    "quotaLabel" to item.quotaLabel.take(40),
                    "validityDays" to item.validityDays.coerceAtLeast(0)
                )
            }

            val payload = hashMapOf<String, Any>(
                "id" to orderId,
                "orderCode" to orderCode,
                "buyerUid" to uid,
                "buyerName" to (buyerName.trim().ifBlank { "Pembeli Safar" }).take(80),
                "buyerEmail" to buyerEmail.trim().take(160),
                "buyerPhone" to buyerPhone.trim().take(32),
                "orderType" to orderType,
                "items" to serializedItems,
                "subtotalIdr" to safeSubtotal,
                "discountCode" to discountCode.trim().uppercase(Locale.ROOT).take(32),
                "discountAmountIdr" to safeDiscount,
                "shippingCostIdr" to safeShipping,
                "totalIdr" to safeTotal,
                "shippingCourier" to shippingCourier.trim().take(60),
                "shippingAddress" to shippingAddress.trim().take(300),
                "trackingNumber" to "",
                "roamingTargetNumber" to roamingTargetNumber.trim().take(40),
                "roamingActivationCode" to "",
                "roamingActivationNote" to "",
                "paymentMethod" to paymentMethod.trim().take(60),
                "paymentProofNote" to "",
                "buyerNote" to buyerNote.trim().take(240),
                "adminNotes" to "",
                "orderStatus" to StoreOrderStatus.PENDING_PAYMENT.id,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            db.collection("store_orders").document(orderId).set(payload).await()

            StoreOrder(
                id = orderId,
                orderCode = orderCode,
                buyerUid = uid,
                buyerName = payload["buyerName"].toString(),
                buyerEmail = payload["buyerEmail"].toString(),
                buyerPhone = payload["buyerPhone"].toString(),
                orderType = orderType,
                items = clampedItems,
                subtotalIdr = safeSubtotal,
                discountCode = payload["discountCode"].toString(),
                discountAmountIdr = safeDiscount,
                shippingCostIdr = safeShipping,
                totalIdr = safeTotal,
                shippingCourier = payload["shippingCourier"].toString(),
                shippingAddress = payload["shippingAddress"].toString(),
                roamingTargetNumber = payload["roamingTargetNumber"].toString(),
                paymentMethod = payload["paymentMethod"].toString(),
                buyerNote = payload["buyerNote"].toString(),
                orderStatus = StoreOrderStatus.PENDING_PAYMENT,
                createdAtMs = now,
                createdAtLabel = "Baru saja"
            )
        }
    }

    suspend fun buyerSubmitStorePaymentProof(
        orderId: String,
        paymentMethod: String,
        paymentProofNote: String,
        buyerNote: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val updates = hashMapOf<String, Any>(
                "paymentMethod" to paymentMethod.trim().take(60),
                "paymentProofNote" to paymentProofNote.trim().take(240),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (buyerNote != null) {
                updates["buyerNote"] = buyerNote.trim().take(240)
            }
            db.collection("store_orders").document(orderId).update(updates).await()
            Unit
        }
    }

    suspend fun buyerCancelStoreOrder(orderId: String, reason: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val updates = hashMapOf<String, Any>(
                "orderStatus" to StoreOrderStatus.CANCELED.id,
                "buyerNote" to (reason.trim().ifBlank { "Dibatalkan oleh pembeli." }).take(240),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("store_orders").document(orderId).update(updates).await()
            Unit
        }
    }

    suspend fun buyerConfirmStoreOrderCompleted(orderId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val updates = hashMapOf<String, Any>(
                "orderStatus" to StoreOrderStatus.COMPLETED.id,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("store_orders").document(orderId).update(updates).await()
            Unit
        }
    }

    suspend fun adminSaveStoreProduct(product: StoreProduct, isNew: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val adminUid = currentUid() ?: throw IllegalStateException("Akun admin belum login.")
            if (!checkCallerHasTravelPermission("storeCatalog")) {
                throw IllegalStateException("Akses pengelolaan katalog toko tidak aktif untuk akun ini.")
            }
            val rawClean = product.id.trim().replace(Regex("[^a-zA-Z0-9_-]"), "")
            val cleanId = rawClean.ifBlank { "prod-${System.currentTimeMillis().toString(36)}" }.take(64)
            val resolvedType = if (product.category == StoreCategory.ROAMING && product.productType != StoreProductType.PHYSICAL) {
                StoreProductType.DIGITAL_ROAMING
            } else {
                product.productType
            }
            val payload = hashMapOf<String, Any>(
                "id" to cleanId,
                "sku" to (product.sku.trim().ifBlank { cleanId.uppercase(Locale.ROOT) }).take(40),
                "title" to (product.title.trim().ifBlank { "Produk Safar" }).take(120),
                "subtitle" to product.subtitle.trim().take(160),
                "description" to product.description.trim().take(1000),
                "category" to product.category.id,
                "productType" to resolvedType.id,
                "priceIdr" to product.priceIdr.coerceIn(0L, 100_000_000L),
                "compareAtPriceIdr" to product.compareAtPriceIdr.coerceIn(0L, 100_000_000L),
                "discountPercent" to product.discountPercent.coerceIn(0, 95),
                "stock" to product.stock.coerceIn(0, 100_000),
                "weightGrams" to product.weightGrams.coerceIn(0, 100_000),
                "imageKey" to (product.imageKey.trim().ifBlank { "ihram" }).take(64),
                "imageUrl" to product.imageUrl.trim().take(512),
                "countryCode" to product.countryCode.trim().uppercase(Locale.ROOT).take(8),
                "countryName" to product.countryName.trim().take(60),
                "quotaLabel" to product.quotaLabel.trim().take(40),
                "validityDays" to product.validityDays.coerceIn(0, 365),
                "operatorNames" to product.operatorNames.trim().take(80),
                "roamingType" to product.roamingType.trim().take(24),
                "variantOptions" to product.variantOptions.map { it.trim() }.filter { it.isNotEmpty() }.take(12),
                "isFeatured" to product.isFeatured,
                "active" to product.active,
                "updatedByUid" to adminUid.take(128),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (isNew) {
                payload["createdAt"] = FieldValue.serverTimestamp()
                db.collection("store_products").document(cleanId).set(payload).await()
            } else {
                db.collection("store_products").document(cleanId).update(payload).await()
            }
            Unit
        }
    }

    suspend fun adminDeleteStoreProduct(productId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            if (!checkCallerHasTravelPermission("storeCatalog")) throw IllegalStateException("Akses ditolak.")
            db.collection("store_products").document(productId.trim()).delete().await()
            Unit
        }
    }

    suspend fun adminSaveStoreDiscount(discount: StoreDiscount, isNew: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val adminUid = currentUid() ?: throw IllegalStateException("Akun admin belum login.")
            if (!checkCallerHasTravelPermission("storeCatalog")) throw IllegalStateException("Akses ditolak.")
            val cleanCode = discount.code.trim().uppercase(Locale.ROOT).replace(Regex("[^A-Z0-9_-]"), "").take(32)
            require(cleanCode.length >= 3) { "Kode promo minimal 3 karakter (A-Z, 0-9, -, _)." }
            val maxVal = if (discount.discountType == StoreDiscountType.PERCENT) 95L else 50_000_000L
            val payload = hashMapOf<String, Any>(
                "id" to cleanCode,
                "code" to cleanCode,
                "title" to (discount.title.trim().ifBlank { "Promo $cleanCode" }).take(100),
                "discountType" to discount.discountType.id,
                "discountValue" to discount.discountValue.coerceIn(1L, maxVal),
                "minSubtotalIdr" to discount.minSubtotalIdr.coerceIn(0L, 100_000_000L),
                "maxDiscountIdr" to discount.maxDiscountIdr.coerceIn(0L, 50_000_000L),
                "appliesToCategory" to if (discount.appliesToCategory in listOf("ALL", "PERLENGKAPAN", "OLEH_OLEH", "ROAMING")) discount.appliesToCategory else "ALL",
                "validUntilMs" to discount.validUntilMs.coerceAtLeast(0L),
                "usageLimit" to discount.usageLimit.coerceIn(0, 1_000_000),
                "active" to discount.active,
                "updatedByUid" to adminUid.take(128),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (isNew) {
                payload["createdAt"] = FieldValue.serverTimestamp()
                db.collection("store_discounts").document(cleanCode).set(payload).await()
            } else {
                db.collection("store_discounts").document(cleanCode).update(payload).await()
            }
            Unit
        }
    }

    suspend fun adminDeleteStoreDiscount(code: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            if (!checkCallerHasTravelPermission("storeCatalog")) throw IllegalStateException("Akses ditolak.")
            val cleanCode = code.trim().uppercase(Locale.ROOT)
            db.collection("store_discounts").document(cleanCode).delete().await()
            Unit
        }
    }

    suspend fun adminSaveStoreSettings(settings: StoreSettings): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val adminUid = currentUid() ?: throw IllegalStateException("Akun admin belum login.")
            if (!checkCallerHasTravelPermission("storeCatalog")) throw IllegalStateException("Akses ditolak.")
            val payload = hashMapOf<String, Any>(
                "settingId" to "config",
                "storeOpen" to settings.storeOpen,
                "storeHeadline" to settings.storeHeadline.trim().take(160),
                "whatsappContact" to settings.whatsappContact.trim().take(40),
                "paymentInstructions" to settings.paymentInstructions.trim().take(400),
                "freeShippingThresholdIdr" to settings.freeShippingThresholdIdr.coerceIn(0L, 50_000_000L),
                "jneRateIdr" to settings.jneRateIdr.coerceIn(0L, 5_000_000L),
                "jntRateIdr" to settings.jntRateIdr.coerceIn(0L, 5_000_000L),
                "sicepatRateIdr" to settings.sicepatRateIdr.coerceIn(0L, 5_000_000L),
                "haramainCargoRateIdr" to settings.haramainCargoRateIdr.coerceIn(0L, 10_000_000L),
                "roamingInstantFeeIdr" to settings.roamingInstantFeeIdr.coerceIn(0L, 1_000_000L),
                "updatedByUid" to adminUid.take(128),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("store_settings").document("config").set(payload).await()
            Unit
        }
    }

    suspend fun adminUpdateStoreOrderFulfillment(
        orderId: String,
        orderStatus: StoreOrderStatus,
        shippingCourier: String?,
        trackingNumber: String?,
        roamingActivationCode: String?,
        roamingActivationNote: String?,
        adminNotes: String?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            if (!checkCallerHasTravelPermission("storeOrders")) throw IllegalStateException("Akses pengelolaan pesanan toko ditolak.")
            val updates = hashMapOf<String, Any>(
                "orderStatus" to orderStatus.id,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (shippingCourier != null) updates["shippingCourier"] = shippingCourier.trim().take(60)
            if (trackingNumber != null) updates["trackingNumber"] = trackingNumber.trim().take(64)
            if (roamingActivationCode != null) updates["roamingActivationCode"] = roamingActivationCode.trim().take(240)
            if (roamingActivationNote != null) updates["roamingActivationNote"] = roamingActivationNote.trim().take(300)
            if (adminNotes != null) updates["adminNotes"] = adminNotes.trim().take(300)
            db.collection("store_orders").document(orderId).update(updates).await()
            Unit
        }
    }

    suspend fun adminSeedInitialStoreCatalog(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val adminUid = currentUid() ?: throw IllegalStateException("Akun admin belum login.")
            if (!checkCallerHasTravelPermission("storeCatalog")) throw IllegalStateException("Akses ditolak.")
            val batch = db.batch()
            StoreStarterCatalog.starterProducts().forEach { p ->
                val pPayload = hashMapOf<String, Any>(
                    "id" to p.id,
                    "sku" to p.sku,
                    "title" to p.title,
                    "subtitle" to p.subtitle,
                    "description" to p.description,
                    "category" to p.category.id,
                    "productType" to p.productType.id,
                    "priceIdr" to p.priceIdr,
                    "compareAtPriceIdr" to p.compareAtPriceIdr,
                    "discountPercent" to p.discountPercent,
                    "stock" to p.stock,
                    "weightGrams" to p.weightGrams,
                    "imageKey" to p.imageKey,
                    "imageUrl" to p.imageUrl,
                    "countryCode" to p.countryCode,
                    "countryName" to p.countryName,
                    "quotaLabel" to p.quotaLabel,
                    "validityDays" to p.validityDays,
                    "operatorNames" to p.operatorNames,
                    "roamingType" to p.roamingType,
                    "variantOptions" to p.variantOptions,
                    "isFeatured" to p.isFeatured,
                    "active" to p.active,
                    "updatedByUid" to adminUid.take(128),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                batch.set(db.collection("store_products").document(p.id), pPayload)
            }
            StoreStarterCatalog.starterDiscounts().forEach { d ->
                val dPayload = hashMapOf<String, Any>(
                    "id" to d.id,
                    "code" to d.code,
                    "title" to d.title,
                    "discountType" to d.discountType.id,
                    "discountValue" to d.discountValue,
                    "minSubtotalIdr" to d.minSubtotalIdr,
                    "maxDiscountIdr" to d.maxDiscountIdr,
                    "appliesToCategory" to d.appliesToCategory,
                    "validUntilMs" to d.validUntilMs,
                    "usageLimit" to d.usageLimit,
                    "active" to d.active,
                    "updatedByUid" to adminUid.take(128),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                batch.set(db.collection("store_discounts").document(d.id), dPayload)
            }
            val defSettings = StoreSettings()
            batch.set(
                db.collection("store_settings").document("config"),
                hashMapOf<String, Any>(
                    "settingId" to "config",
                    "storeOpen" to defSettings.storeOpen,
                    "storeHeadline" to defSettings.storeHeadline,
                    "whatsappContact" to defSettings.whatsappContact,
                    "paymentInstructions" to defSettings.paymentInstructions,
                    "freeShippingThresholdIdr" to defSettings.freeShippingThresholdIdr,
                    "jneRateIdr" to defSettings.jneRateIdr,
                    "jntRateIdr" to defSettings.jntRateIdr,
                    "sicepatRateIdr" to defSettings.sicepatRateIdr,
                    "haramainCargoRateIdr" to defSettings.haramainCargoRateIdr,
                    "roamingInstantFeeIdr" to defSettings.roamingInstantFeeIdr,
                    "updatedByUid" to adminUid.take(128),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Unit
        }
    }

    // ==================== PEMESANAN PAKET & KESIAPAN UMROH ====================

    private fun mapUmrahPackage(doc: com.google.firebase.firestore.DocumentSnapshot): UmrahPackage {
        val rawHighlights = (doc.get("highlights") as? List<*>)
            ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
            ?.take(8)
            .orEmpty()
        return UmrahPackage(
            id = doc.getString("id") ?: doc.id,
            code = doc.getString("code") ?: doc.id.uppercase(Locale.ROOT),
            title = doc.getString("title") ?: "Paket Umroh",
            packageType = UmrahPackageType.fromId(doc.getString("packageType")),
            durationDays = (doc.getLong("durationDays") ?: 9L).toInt().coerceIn(1, 60),
            airlineName = doc.getString("airlineName") ?: "Saudia Airlines",
            departureCity = doc.getString("departureCity") ?: "Jakarta (CGK)",
            departureAirport = doc.getString("departureAirport").orEmpty(),
            departureDateLabel = doc.getString("departureDateLabel").orEmpty(),
            returnDateLabel = doc.getString("returnDateLabel").orEmpty(),
            gatheringTimeLabel = doc.getString("gatheringTimeLabel").orEmpty(),
            kloterCode = doc.getString("kloterCode").orEmpty(),
            linkedRoomId = doc.getString("linkedRoomId").orEmpty(),
            hotelMakkah = doc.getString("hotelMakkah").orEmpty(),
            hotelMadinah = doc.getString("hotelMadinah").orEmpty(),
            mutawwifName = doc.getString("mutawwifName").orEmpty(),
            priceQuadIdr = (doc.getLong("priceQuadIdr") ?: 0L).coerceAtLeast(0L),
            priceTripleIdr = (doc.getLong("priceTripleIdr") ?: 0L).coerceAtLeast(0L),
            priceDoubleIdr = (doc.getLong("priceDoubleIdr") ?: 0L).coerceAtLeast(0L),
            minDpIdr = (doc.getLong("minDpIdr") ?: 0L).coerceAtLeast(0L),
            installmentMonthsMax = (doc.getLong("installmentMonthsMax") ?: 6L).toInt().coerceIn(0, 36),
            quotaTotal = (doc.getLong("quotaTotal") ?: 40L).toInt().coerceAtLeast(0),
            quotaRemaining = (doc.getLong("quotaRemaining") ?: 0L).toInt().coerceAtLeast(0),
            highlights = rawHighlights,
            isFeatured = doc.getBoolean("isFeatured") ?: false,
            active = doc.getBoolean("active") ?: true
        )
    }

    private fun mapUmrahBooking(doc: com.google.firebase.firestore.DocumentSnapshot): UmrahBooking {
        val total = (doc.getLong("totalPriceIdr") ?: 0L).coerceAtLeast(0L)
        val paid = (doc.getLong("paidAmountIdr") ?: 0L).coerceAtLeast(0L)
        val remaining = (doc.getLong("remainingAmountIdr") ?: (total - paid).coerceAtLeast(0L)).coerceAtLeast(0L)
        val ts = doc.getTimestamp("createdAt")
        return UmrahBooking(
            id = doc.getString("id") ?: doc.id,
            bookingCode = doc.getString("bookingCode") ?: doc.id,
            pilgrimUid = doc.getString("pilgrimUid").orEmpty(),
            pilgrimName = doc.getString("pilgrimName") ?: "Jamaah Umroh",
            pilgrimEmail = doc.getString("pilgrimEmail").orEmpty(),
            pilgrimPhone = doc.getString("pilgrimPhone").orEmpty(),
            packageId = doc.getString("packageId").orEmpty(),
            packageCode = doc.getString("packageCode").orEmpty(),
            packageTitle = doc.getString("packageTitle") ?: "Paket Umroh",
            packageType = UmrahPackageType.fromId(doc.getString("packageType")),
            roomType = UmrahRoomType.fromId(doc.getString("roomType")),
            paxCount = (doc.getLong("paxCount") ?: 1L).toInt().coerceIn(1, 12),
            totalPriceIdr = total,
            dpAmountIdr = (doc.getLong("dpAmountIdr") ?: 0L).coerceAtLeast(0L),
            paidAmountIdr = paid,
            remainingAmountIdr = remaining,
            installmentPlanType = UmrahInstallmentPlanType.fromId(doc.getString("installmentPlanType")),
            installmentTargetCount = (doc.getLong("installmentTargetCount") ?: 1L).toInt().coerceIn(1, 36),
            paidInstallmentCount = (doc.getLong("paidInstallmentCount") ?: 0L).toInt().coerceIn(0, 36),
            nextDueDateLabel = doc.getString("nextDueDateLabel").orEmpty(),
            paymentStatus = UmrahPaymentStatus.fromId(doc.getString("paymentStatus")),
            paymentMethod = doc.getString("paymentMethod").orEmpty(),
            reportedPaymentAmountIdr = (doc.getLong("reportedPaymentAmountIdr") ?: 0L).coerceAtLeast(0L),
            paymentProofNote = doc.getString("paymentProofNote").orEmpty(),
            paymentVerifiedNote = doc.getString("paymentVerifiedNote").orEmpty(),
            bookingStatus = UmrahBookingStatus.fromId(doc.getString("bookingStatus")),
            passportStatus = UmrahDocItemStatus.fromId(doc.getString("passportStatus")),
            passportNumber = doc.getString("passportNumber").orEmpty(),
            passportExpiryLabel = doc.getString("passportExpiryLabel").orEmpty(),
            visaStatus = UmrahVisaStatus.fromId(doc.getString("visaStatus")),
            visaNumber = doc.getString("visaNumber").orEmpty(),
            vaccineStatus = UmrahDocItemStatus.fromId(doc.getString("vaccineStatus")),
            vaccineTypeNote = doc.getString("vaccineTypeNote").orEmpty(),
            ktpKkStatus = UmrahDocItemStatus.fromId(doc.getString("ktpKkStatus")),
            photoStatus = UmrahDocItemStatus.fromId(doc.getString("photoStatus")),
            manasikEquipmentReady = doc.getBoolean("manasikEquipmentReady") ?: false,
            documentAdminNote = doc.getString("documentAdminNote").orEmpty(),
            kloterCode = doc.getString("kloterCode").orEmpty(),
            linkedRoomId = doc.getString("linkedRoomId").orEmpty(),
            departureDateLabel = doc.getString("departureDateLabel").orEmpty(),
            returnDateLabel = doc.getString("returnDateLabel").orEmpty(),
            departureAirport = doc.getString("departureAirport").orEmpty(),
            gatheringTimeLabel = doc.getString("gatheringTimeLabel").orEmpty(),
            hotelMakkah = doc.getString("hotelMakkah").orEmpty(),
            hotelMadinah = doc.getString("hotelMadinah").orEmpty(),
            mutawwifName = doc.getString("mutawwifName").orEmpty(),
            ticketStatus = UmrahTicketStatus.fromId(doc.getString("ticketStatus")),
            airlineName = doc.getString("airlineName").orEmpty(),
            bookingPnrCode = doc.getString("bookingPnrCode").orEmpty(),
            flightNumberOut = doc.getString("flightNumberOut").orEmpty(),
            flightNumberReturn = doc.getString("flightNumberReturn").orEmpty(),
            ticketNumber = doc.getString("ticketNumber").orEmpty(),
            seatNumber = doc.getString("seatNumber").orEmpty(),
            pilgrimNote = doc.getString("pilgrimNote").orEmpty(),
            adminNotes = doc.getString("adminNotes").orEmpty(),
            createdAtMs = ts?.toDate()?.time ?: 0L,
            createdAtLabel = formatOrderTimestamp(ts, "Baru saja")
        )
    }

    fun subscribeToUmrahPackages(
        onUpdate: (List<UmrahPackage>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = getFirestore() ?: run {
            onUpdate(emptyList())
            return {}
        }
        if (currentUid() == null) {
            onUpdate(emptyList())
            return {}
        }
        val reg = db.collection("umrah_packages")
            .limit(40)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError(err.localizedMessage ?: "Gagal memuat paket umroh.")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val items = snap.documents
                    .mapNotNull { doc -> runCatching { mapUmrahPackage(doc) }.getOrNull() }
                    .sortedByDescending { it.isFeatured }
                onUpdate(items)
            }
        return { reg.remove() }
    }

    fun subscribeToMyUmrahBookings(
        uid: String,
        onUpdate: (List<UmrahBooking>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = getFirestore() ?: run {
            onUpdate(emptyList())
            return {}
        }
        val cleanUid = uid.trim()
        if (cleanUid.isEmpty()) {
            onUpdate(emptyList())
            return {}
        }
        val reg = db.collection("umrah_bookings")
            .whereEqualTo("pilgrimUid", cleanUid)
            .limit(20)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError(err.localizedMessage ?: "Gagal memuat pemesanan umroh.")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val items = snap.documents
                    .mapNotNull { doc -> runCatching { mapUmrahBooking(doc) }.getOrNull() }
                    .sortedByDescending { it.createdAtMs }
                onUpdate(items)
            }
        return { reg.remove() }
    }

    fun subscribeToAllUmrahBookings(
        allowVerifiedStaff: Boolean = false,
        onUpdate: (List<UmrahBooking>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = getFirestore() ?: run {
            onUpdate(emptyList())
            return {}
        }
        val caller = getAuth()?.currentUser
        val verifiedSession = caller != null &&
            !caller.isAnonymous &&
            !isDeviceCloudGuestUser(caller) &&
            caller.isEmailVerified
        if (!isVerifiedAdminSession() && !(allowVerifiedStaff && verifiedSession)) {
            onUpdate(emptyList())
            return {}
        }
        val reg = db.collection("umrah_bookings")
            .limit(100)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError(err.localizedMessage ?: "Gagal memuat daftar pemesanan jamaah.")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val items = snap.documents
                    .mapNotNull { doc -> runCatching { mapUmrahBooking(doc) }.getOrNull() }
                    .sortedByDescending { it.createdAtMs }
                onUpdate(items)
            }
        return { reg.remove() }
    }

    suspend fun createUmrahBooking(
        pilgrimName: String,
        pilgrimEmail: String,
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
        pilgrimNote: String
    ): Result<UmrahBooking> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val uid = ensureSignedInUidResult().getOrThrow()
            val now = System.currentTimeMillis()
            val randHex = UUID.randomUUID().toString().replace("-", "").take(6).uppercase(Locale.ROOT)
            val bookingId = "ubk-$now-${randHex.lowercase(Locale.ROOT)}"
            val bookingCode = "BK-$randHex"

            val safePax = paxCount.coerceIn(1, 12)
            val unitPrice = UmrahStarterCatalog.resolvePackageUnitPrice(selectedPackage, roomType)
            val totalPriceIdr = (unitPrice * safePax).coerceAtLeast(0L)
            val dpAmountIdr = if (installmentPlanType == UmrahInstallmentPlanType.FULL) {
                totalPriceIdr
            } else {
                (selectedPackage.minDpIdr * safePax).coerceIn(0L, totalPriceIdr)
            }
            val safeTargetCount = if (installmentPlanType == UmrahInstallmentPlanType.FULL) {
                1
            } else {
                installmentTargetCount.coerceIn(2, 36)
            }
            val cleanPassportNum = passportNumber.trim().take(32)
            val cleanVaccineNote = vaccineTypeNote.trim().take(80)
            val passportStatus = if (cleanPassportNum.isNotEmpty()) UmrahDocItemStatus.SUBMITTED else UmrahDocItemStatus.MISSING
            val vaccineStatus = if (cleanVaccineNote.isNotEmpty()) UmrahDocItemStatus.SUBMITTED else UmrahDocItemStatus.MISSING
            val nextDue = if (installmentPlanType == UmrahInstallmentPlanType.DP_CICILAN) "Menunggu Verifikasi DP" else "Menunggu Pelunasan"

            val cleanProofNote = paymentProofNote.trim().take(240)
            val hasInitialProof = cleanProofNote.length >= 3
            val safeReportedAmount = if (hasInitialProof) {
                reportedPaymentAmountIdr.takeIf { it > 0L } ?: dpAmountIdr.takeIf { it > 0L } ?: totalPriceIdr
            } else {
                0L
            }.coerceAtLeast(0L)
            val initialPaymentStatus = if (hasInitialProof && safeReportedAmount > 0L) {
                UmrahPaymentStatus.PENDING_VERIFICATION
            } else {
                UmrahPaymentStatus.UNPAID
            }

            val payload = hashMapOf<String, Any>(
                "id" to bookingId,
                "bookingCode" to bookingCode,
                "pilgrimUid" to uid,
                "pilgrimName" to (pilgrimName.trim().ifBlank { "Jamaah Umroh" }).take(80),
                "pilgrimEmail" to pilgrimEmail.trim().take(160),
                "pilgrimPhone" to pilgrimPhone.trim().take(32),
                "packageId" to selectedPackage.id.take(64),
                "packageCode" to selectedPackage.code.take(32),
                "packageTitle" to selectedPackage.title.take(120),
                "packageType" to selectedPackage.packageType.id,
                "roomType" to roomType.id,
                "paxCount" to safePax,
                "totalPriceIdr" to totalPriceIdr,
                "dpAmountIdr" to dpAmountIdr,
                "paidAmountIdr" to 0L,
                "remainingAmountIdr" to totalPriceIdr,
                "installmentPlanType" to installmentPlanType.id,
                "installmentTargetCount" to safeTargetCount,
                "paidInstallmentCount" to 0,
                "nextDueDateLabel" to nextDue,
                "paymentStatus" to initialPaymentStatus.id,
                "paymentMethod" to paymentMethod.trim().take(60),
                "reportedPaymentAmountIdr" to safeReportedAmount,
                "paymentProofNote" to cleanProofNote,
                "paymentVerifiedNote" to "",
                "bookingStatus" to UmrahBookingStatus.BOOKED.id,
                "passportStatus" to passportStatus.id,
                "passportNumber" to cleanPassportNum,
                "passportExpiryLabel" to passportExpiryLabel.trim().take(32),
                "visaStatus" to UmrahVisaStatus.NOT_APPLIED.id,
                "visaNumber" to "",
                "vaccineStatus" to vaccineStatus.id,
                "vaccineTypeNote" to cleanVaccineNote,
                "ktpKkStatus" to UmrahDocItemStatus.MISSING.id,
                "photoStatus" to UmrahDocItemStatus.MISSING.id,
                "manasikEquipmentReady" to false,
                "documentAdminNote" to "",
                "kloterCode" to selectedPackage.kloterCode.take(32),
                "linkedRoomId" to selectedPackage.linkedRoomId.take(32),
                "departureDateLabel" to selectedPackage.departureDateLabel.take(40),
                "returnDateLabel" to selectedPackage.returnDateLabel.take(40),
                "departureAirport" to selectedPackage.departureAirport.take(120),
                "gatheringTimeLabel" to selectedPackage.gatheringTimeLabel.take(80),
                "hotelMakkah" to selectedPackage.hotelMakkah.take(120),
                "hotelMadinah" to selectedPackage.hotelMadinah.take(120),
                "mutawwifName" to selectedPackage.mutawwifName.take(80),
                "ticketStatus" to UmrahTicketStatus.NOT_ISSUED.id,
                "airlineName" to selectedPackage.airlineName.take(80),
                "bookingPnrCode" to "",
                "flightNumberOut" to "",
                "flightNumberReturn" to "",
                "ticketNumber" to "",
                "seatNumber" to "",
                "pilgrimNote" to pilgrimNote.trim().take(240),
                "adminNotes" to "",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("umrah_bookings").document(bookingId).set(payload).await()

            UmrahBooking(
                id = bookingId,
                bookingCode = bookingCode,
                pilgrimUid = uid,
                pilgrimName = payload["pilgrimName"].toString(),
                pilgrimEmail = payload["pilgrimEmail"].toString(),
                pilgrimPhone = payload["pilgrimPhone"].toString(),
                packageId = selectedPackage.id,
                packageCode = selectedPackage.code,
                packageTitle = selectedPackage.title,
                packageType = selectedPackage.packageType,
                roomType = roomType,
                paxCount = safePax,
                totalPriceIdr = totalPriceIdr,
                dpAmountIdr = dpAmountIdr,
                paidAmountIdr = 0L,
                remainingAmountIdr = totalPriceIdr,
                installmentPlanType = installmentPlanType,
                installmentTargetCount = safeTargetCount,
                paidInstallmentCount = 0,
                nextDueDateLabel = nextDue,
                paymentStatus = initialPaymentStatus,
                paymentMethod = payload["paymentMethod"].toString(),
                reportedPaymentAmountIdr = safeReportedAmount,
                paymentProofNote = cleanProofNote,
                bookingStatus = UmrahBookingStatus.BOOKED,
                passportStatus = passportStatus,
                passportNumber = cleanPassportNum,
                passportExpiryLabel = payload["passportExpiryLabel"].toString(),
                visaStatus = UmrahVisaStatus.NOT_APPLIED,
                vaccineStatus = vaccineStatus,
                vaccineTypeNote = cleanVaccineNote,
                ktpKkStatus = UmrahDocItemStatus.MISSING,
                photoStatus = UmrahDocItemStatus.MISSING,
                manasikEquipmentReady = false,
                kloterCode = selectedPackage.kloterCode,
                linkedRoomId = selectedPackage.linkedRoomId,
                departureDateLabel = selectedPackage.departureDateLabel,
                returnDateLabel = selectedPackage.returnDateLabel,
                departureAirport = selectedPackage.departureAirport,
                gatheringTimeLabel = selectedPackage.gatheringTimeLabel,
                hotelMakkah = selectedPackage.hotelMakkah,
                hotelMadinah = selectedPackage.hotelMadinah,
                mutawwifName = selectedPackage.mutawwifName,
                ticketStatus = UmrahTicketStatus.NOT_ISSUED,
                airlineName = selectedPackage.airlineName,
                pilgrimNote = payload["pilgrimNote"].toString(),
                createdAtMs = now,
                createdAtLabel = "Baru saja"
            )
        }
    }

    suspend fun pilgrimSubmitUmrahPaymentConfirmation(
        bookingId: String,
        paymentMethod: String,
        reportedAmountIdr: Long,
        paymentProofNote: String,
        pilgrimNote: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val cleanProof = paymentProofNote.trim().take(240)
            val safeAmount = reportedAmountIdr.coerceAtLeast(0L)
            if (safeAmount <= 0L) {
                throw IllegalArgumentException("Nominal pembayaran harus lebih dari Rp 0.")
            }
            if (cleanProof.length < 3) {
                throw IllegalArgumentException("Isi nama pengirim atau referensi bukti transfer minimal 3 karakter.")
            }
            val updates = hashMapOf<String, Any>(
                "paymentMethod" to paymentMethod.trim().take(60),
                "reportedPaymentAmountIdr" to safeAmount,
                "paymentProofNote" to cleanProof,
                "paymentStatus" to UmrahPaymentStatus.PENDING_VERIFICATION.id,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (pilgrimNote != null) {
                updates["pilgrimNote"] = pilgrimNote.trim().take(240)
            }
            db.collection("umrah_bookings").document(bookingId).update(updates).await()
            Unit
        }
    }

    suspend fun pilgrimUpdateUmrahDocuments(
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
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            db.collection("umrah_bookings").document(bookingId).update(
                hashMapOf<String, Any>(
                    "pilgrimPhone" to pilgrimPhone.trim().take(32),
                    "passportStatus" to passportStatus.id,
                    "passportNumber" to passportNumber.trim().take(32),
                    "passportExpiryLabel" to passportExpiryLabel.trim().take(32),
                    "vaccineStatus" to vaccineStatus.id,
                    "vaccineTypeNote" to vaccineTypeNote.trim().take(80),
                    "ktpKkStatus" to ktpKkStatus.id,
                    "photoStatus" to photoStatus.id,
                    "manasikEquipmentReady" to manasikEquipmentReady,
                    "pilgrimNote" to pilgrimNote.trim().take(240),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Unit
        }
    }

    suspend fun pilgrimCancelUmrahBooking(bookingId: String, reason: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            db.collection("umrah_bookings").document(bookingId).update(
                hashMapOf<String, Any>(
                    "bookingStatus" to UmrahBookingStatus.CANCELED.id,
                    "paymentStatus" to UmrahPaymentStatus.CANCELED.id,
                    "pilgrimNote" to (reason.trim().ifBlank { "Dibatalkan oleh jamaah." }).take(240),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Unit
        }
    }

    suspend fun adminSeedInitialUmrahPackages(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val adminUid = currentUid() ?: throw IllegalStateException("Akun admin belum login.")
            if (!checkCallerHasTravelPermission("umrahPackages")) throw IllegalStateException("Akses ditolak.")
            val batch = db.batch()
            UmrahStarterCatalog.starterPackages().forEach { pkg ->
                val payload = hashMapOf<String, Any>(
                    "id" to pkg.id,
                    "code" to pkg.code,
                    "title" to pkg.title,
                    "packageType" to pkg.packageType.id,
                    "durationDays" to pkg.durationDays,
                    "airlineName" to pkg.airlineName,
                    "departureCity" to pkg.departureCity,
                    "departureAirport" to pkg.departureAirport,
                    "departureDateLabel" to pkg.departureDateLabel,
                    "returnDateLabel" to pkg.returnDateLabel,
                    "gatheringTimeLabel" to pkg.gatheringTimeLabel,
                    "kloterCode" to pkg.kloterCode,
                    "linkedRoomId" to pkg.linkedRoomId,
                    "hotelMakkah" to pkg.hotelMakkah,
                    "hotelMadinah" to pkg.hotelMadinah,
                    "mutawwifName" to pkg.mutawwifName,
                    "priceQuadIdr" to pkg.priceQuadIdr,
                    "priceTripleIdr" to pkg.priceTripleIdr,
                    "priceDoubleIdr" to pkg.priceDoubleIdr,
                    "minDpIdr" to pkg.minDpIdr,
                    "installmentMonthsMax" to pkg.installmentMonthsMax,
                    "quotaTotal" to pkg.quotaTotal,
                    "quotaRemaining" to pkg.quotaRemaining,
                    "highlights" to pkg.highlights,
                    "isFeatured" to pkg.isFeatured,
                    "active" to pkg.active,
                    "updatedByUid" to adminUid.take(128),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                batch.set(db.collection("umrah_packages").document(pkg.id), payload)
            }
            batch.commit().await()
            Unit
        }
    }

    suspend fun adminSaveUmrahPackage(pkg: UmrahPackage, isNew: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val adminUid = currentUid() ?: throw IllegalStateException("Akun admin belum login.")
            if (!checkCallerHasTravelPermission("umrahPackages")) throw IllegalStateException("Akses ditolak.")
            val rawClean = pkg.id.trim().replace(Regex("[^a-zA-Z0-9_-]"), "")
            val cleanId = rawClean.ifBlank { "umr-${System.currentTimeMillis().toString(36)}" }.take(64)
            val payload = hashMapOf<String, Any>(
                "id" to cleanId,
                "code" to (pkg.code.trim().ifBlank { cleanId.uppercase(Locale.ROOT) }).take(32),
                "title" to (pkg.title.trim().ifBlank { "Paket Umroh" }).take(120),
                "packageType" to pkg.packageType.id,
                "durationDays" to pkg.durationDays.coerceIn(1, 60),
                "airlineName" to (pkg.airlineName.trim().ifBlank { "Saudia Airlines" }).take(80),
                "departureCity" to (pkg.departureCity.trim().ifBlank { "Jakarta (CGK)" }).take(80),
                "departureAirport" to pkg.departureAirport.trim().take(120),
                "departureDateLabel" to pkg.departureDateLabel.trim().take(40),
                "returnDateLabel" to pkg.returnDateLabel.trim().take(40),
                "gatheringTimeLabel" to pkg.gatheringTimeLabel.trim().take(80),
                "kloterCode" to pkg.kloterCode.trim().take(32),
                "linkedRoomId" to pkg.linkedRoomId.trim().take(32),
                "hotelMakkah" to pkg.hotelMakkah.trim().take(120),
                "hotelMadinah" to pkg.hotelMadinah.trim().take(120),
                "mutawwifName" to pkg.mutawwifName.trim().take(80),
                "priceQuadIdr" to pkg.priceQuadIdr.coerceAtLeast(0L),
                "priceTripleIdr" to pkg.priceTripleIdr.coerceAtLeast(0L),
                "priceDoubleIdr" to pkg.priceDoubleIdr.coerceAtLeast(0L),
                "minDpIdr" to pkg.minDpIdr.coerceAtLeast(0L),
                "installmentMonthsMax" to pkg.installmentMonthsMax.coerceIn(0, 36),
                "quotaTotal" to pkg.quotaTotal.coerceIn(0, 1000),
                "quotaRemaining" to pkg.quotaRemaining.coerceIn(0, 1000),
                "highlights" to pkg.highlights.map { it.trim().take(80) }.filter { it.isNotEmpty() }.take(8),
                "isFeatured" to pkg.isFeatured,
                "active" to pkg.active,
                "updatedByUid" to adminUid.take(128),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (isNew) {
                payload["createdAt"] = FieldValue.serverTimestamp()
                db.collection("umrah_packages").document(cleanId).set(payload).await()
            } else {
                db.collection("umrah_packages").document(cleanId).update(payload).await()
            }
            Unit
        }
    }

    suspend fun adminDeleteUmrahPackage(packageId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            if (!checkCallerHasTravelPermission("umrahPackages")) throw IllegalStateException("Akses ditolak.")
            db.collection("umrah_packages").document(packageId.trim()).delete().await()
            Unit
        }
    }

    suspend fun adminUpdateUmrahBooking(booking: UmrahBooking): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            if (!checkCallerHasTravelPermission("umrahBookings")) throw IllegalStateException("Akses pengelolaan booking umroh ditolak.")
            val total = booking.totalPriceIdr.coerceAtLeast(0L)
            val paid = booking.paidAmountIdr.coerceAtLeast(0L)
            val remaining = (total - paid).coerceAtLeast(0L)
            val updates = hashMapOf<String, Any>(
                "totalPriceIdr" to total,
                "paidAmountIdr" to paid,
                "remainingAmountIdr" to remaining,
                "paidInstallmentCount" to booking.paidInstallmentCount.coerceIn(0, 36),
                "installmentTargetCount" to booking.installmentTargetCount.coerceIn(1, 36),
                "nextDueDateLabel" to booking.nextDueDateLabel.trim().take(40),
                "paymentStatus" to booking.paymentStatus.id,
                "reportedPaymentAmountIdr" to booking.reportedPaymentAmountIdr.coerceAtLeast(0L),
                "paymentProofNote" to booking.paymentProofNote.trim().take(240),
                "paymentVerifiedNote" to booking.paymentVerifiedNote.trim().take(240),
                "bookingStatus" to booking.bookingStatus.id,
                "passportStatus" to booking.passportStatus.id,
                "visaStatus" to booking.visaStatus.id,
                "visaNumber" to booking.visaNumber.trim().take(40),
                "vaccineStatus" to booking.vaccineStatus.id,
                "ktpKkStatus" to booking.ktpKkStatus.id,
                "photoStatus" to booking.photoStatus.id,
                "manasikEquipmentReady" to booking.manasikEquipmentReady,
                "documentAdminNote" to booking.documentAdminNote.trim().take(300),
                "kloterCode" to booking.kloterCode.trim().take(32),
                "linkedRoomId" to booking.linkedRoomId.trim().take(32),
                "departureDateLabel" to booking.departureDateLabel.trim().take(40),
                "returnDateLabel" to booking.returnDateLabel.trim().take(40),
                "departureAirport" to booking.departureAirport.trim().take(120),
                "gatheringTimeLabel" to booking.gatheringTimeLabel.trim().take(80),
                "hotelMakkah" to booking.hotelMakkah.trim().take(120),
                "hotelMadinah" to booking.hotelMadinah.trim().take(120),
                "mutawwifName" to booking.mutawwifName.trim().take(80),
                "ticketStatus" to booking.ticketStatus.id,
                "airlineName" to booking.airlineName.trim().take(80),
                "bookingPnrCode" to booking.bookingPnrCode.trim().uppercase(Locale.ROOT).take(24),
                "flightNumberOut" to booking.flightNumberOut.trim().uppercase(Locale.ROOT).take(24),
                "flightNumberReturn" to booking.flightNumberReturn.trim().uppercase(Locale.ROOT).take(24),
                "ticketNumber" to booking.ticketNumber.trim().take(40),
                "seatNumber" to booking.seatNumber.trim().uppercase(Locale.ROOT).take(24),
                "adminNotes" to booking.adminNotes.trim().take(300),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("umrah_bookings").document(booking.id).update(updates).await()
            Unit
        }
    }

    private fun formatOrderTimestamp(ts: Timestamp?, fallback: String): String {
        val date: Date = ts?.toDate() ?: return fallback
        return SimpleDateFormat("dd MMM, HH:mm", Locale("id", "ID")).format(date)
    }

    private fun formatTimestamp(ts: Timestamp?, fallback: String): String {
        val date: Date = ts?.toDate() ?: return fallback
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
    }
}
