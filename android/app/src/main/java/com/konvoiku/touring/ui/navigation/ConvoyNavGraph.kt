package com.konvoiku.touring.ui.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.konvoiku.touring.R
import com.konvoiku.touring.model.ResolvedStaffRole
import com.konvoiku.touring.model.UmrahBookingStatus
import com.konvoiku.touring.model.UserRole
import com.konvoiku.touring.ui.components.AlertPopupNotificationDialog
import com.konvoiku.touring.ui.components.FloatingTopNotificationBanner
import com.konvoiku.touring.ui.components.SubscriptionPlansDialog
import com.konvoiku.touring.ui.screens.AboutAppScreen
import com.konvoiku.touring.ui.screens.AdminBackendScreen
import com.konvoiku.touring.ui.screens.AdminTravelBackendScreen
import com.konvoiku.touring.ui.screens.CustomizeProfileScreen
import com.konvoiku.touring.ui.screens.FamilyMonitorScreen
import com.konvoiku.touring.ui.screens.JoinTourScreen
import com.konvoiku.touring.ui.screens.LiveTrackingMapScreen
import com.konvoiku.touring.ui.screens.LoginScreen
import com.konvoiku.touring.ui.screens.ManasikChatbotScreen
import com.konvoiku.touring.ui.screens.ManasikGuideScreen
import com.konvoiku.touring.ui.screens.RoleSelectionScreen
import com.konvoiku.touring.ui.screens.SafarStoreScreen
import com.konvoiku.touring.ui.screens.TourLeaderScreen
import com.konvoiku.touring.ui.screens.TripDetailScreen
import com.konvoiku.touring.ui.screens.TripHistoryScreen
import com.konvoiku.touring.ui.screens.UmrahBookingScreen
import com.konvoiku.touring.ui.screens.VehicleProfileScreen
import com.konvoiku.touring.viewmodel.ConvoyViewModel

sealed class ConvoyRoute(val route: String) {
    data object Login : ConvoyRoute("login")
    data object RoleSelection : ConvoyRoute("role_selection")
    data object CustomizeProfile : ConvoyRoute("customize_profile")
    data object AdminBackend : ConvoyRoute("admin_backend")
    data object AdminTravelBackend : ConvoyRoute("admin_travel_backend")
    data object VehicleProfile : ConvoyRoute("vehicle_profile")
    data object TourLeader : ConvoyRoute("tour_leader")
    data object JoinTour : ConvoyRoute("join_tour")
    data object LiveMap : ConvoyRoute("live_map")
    data object FamilyMonitor : ConvoyRoute("family_monitor")
    data object TripHistory : ConvoyRoute("trip_history")
    data object TripDetail : ConvoyRoute("trip_detail")
    data object AboutApp : ConvoyRoute("about_app")
    data object ManasikGuide : ConvoyRoute("manasik_guide/{initialTab}") {
        fun createRoute(tab: String = "manasik") = "manasik_guide/$tab"
    }
    data object ManasikChatbot : ConvoyRoute("manasik_chatbot")
    data object SafarStore : ConvoyRoute("safar_store")
    data object UmrahBooking : ConvoyRoute("umrah_booking/{initialTab}") {
        fun createRoute(tab: String = "overview") = "umrah_booking/$tab"
    }
}

@Composable
fun ConvoyNavGraph(
    navController: NavHostController = rememberNavController(),
    viewModel: ConvoyViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val appContext = LocalContext.current
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentNavRoute = currentBackStackEntry?.destination?.route

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }
    var hasPromptedPostNotif by remember { mutableStateOf(false) }
    var showStartupSplash by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        delay(1250L)
        var waitedMs = 1250L
        while (uiState.isAuthLoading && waitedMs < 2500L) {
            delay(150L)
            waitedMs += 150L
        }
        showStartupSplash = false
    }

    LaunchedEffect(uiState.isLoggedIn) {
        if (uiState.isLoggedIn) {
            viewModel.notifyPendingAdminAnnouncementAfterLogin()
            if (!hasPromptedPostNotif && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                hasPromptedPostNotif = true
                val granted = ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    LaunchedEffect(uiState.pendingOpenLiveMapFromAlert, uiState.activeRoom, currentNavRoute) {
        if (uiState.pendingOpenLiveMapFromAlert) {
            viewModel.consumePendingOpenLiveMapFromAlert()
            if (uiState.activeRoom != null && currentNavRoute != ConvoyRoute.LiveMap.route) {
                navController.navigate(ConvoyRoute.LiveMap.route) {
                    launchSingleTop = true
                }
            }
        }
    }

    LaunchedEffect(uiState.pendingAutoFinishTripId, currentNavRoute) {
        val pendingTripId = uiState.pendingAutoFinishTripId ?: return@LaunchedEffect
        viewModel.consumePendingAutoFinishNavigation()
        if (currentNavRoute == ConvoyRoute.LiveMap.route && pendingTripId.isNotBlank()) {
            navController.navigate(ConvoyRoute.TripDetail.route) {
                popUpTo(ConvoyRoute.RoleSelection.route)
            }
        }
    }

    LaunchedEffect(uiState.isLoggedIn, uiState.isFamilyAccount, currentNavRoute) {
        if (uiState.isLoggedIn && uiState.isFamilyAccount && currentNavRoute != ConvoyRoute.FamilyMonitor.route) {
            navController.navigate(ConvoyRoute.FamilyMonitor.route) {
                popUpTo(0) { inclusive = true }
            }
        } else if (uiState.isLoggedIn && !uiState.isFamilyAccount && currentNavRoute == ConvoyRoute.FamilyMonitor.route) {
            navController.navigate(ConvoyRoute.RoleSelection.route) {
                popUpTo(0) { inclusive = true }
            }
        }
    }

    LaunchedEffect(uiState.isLoggedIn, uiState.isFamilyAccount, uiState.pendingInviteRoomId) {
        if (uiState.isLoggedIn && !uiState.isFamilyAccount && uiState.pendingInviteRoomId != null) {
            viewModel.consumePendingInviteNavigation()
            navController.navigate(ConvoyRoute.JoinTour.route) {
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(currentNavRoute, uiState.globalConfig) {
        val cfg = uiState.globalConfig
        val isOnHiddenRoute = when {
            currentNavRoute == ConvoyRoute.SafarStore.route && cfg.hideStore -> true
            currentNavRoute == ConvoyRoute.UmrahBooking.route && cfg.hideUmrahBooking -> true
            currentNavRoute == ConvoyRoute.ManasikChatbot.route && cfg.hideManasikAssistant -> true
            (currentNavRoute == ConvoyRoute.TripHistory.route || currentNavRoute == ConvoyRoute.TripDetail.route) && cfg.hideTripHistory -> true
            currentNavRoute == ConvoyRoute.ManasikGuide.route -> {
                val tabArg = currentBackStackEntry?.arguments?.getString("initialTab") ?: "manasik"
                ((tabArg == "manasik" || tabArg == "tawaf_lansia") && cfg.hideManasikGuide) || (tabArg == "doa" && cfg.hidePrayerGuide)
            }
            else -> false
        }
        if (isOnHiddenRoute) {
            navController.popBackStack(ConvoyRoute.RoleSelection.route, inclusive = false)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (currentNavRoute != ConvoyRoute.LiveMap.route) {
            Image(
                painter = painterResource(id = R.drawable.app_convoy_background),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (isSystemInDarkTheme()) {
                            Color(0xFF04140E).copy(alpha = 0.72f)
                        } else {
                            Color(0xFFF3F8F5).copy(alpha = 0.56f)
                        }
                    )
            )
        }

        NavHost(
            navController = navController,
            startDestination = when {
                !uiState.isLoggedIn -> ConvoyRoute.Login.route
                uiState.isFamilyAccount -> ConvoyRoute.FamilyMonitor.route
                else -> ConvoyRoute.RoleSelection.route
            },
        enterTransition = {
            slideIntoContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Left,
                animationSpec = tween(260)
            ) + fadeIn(animationSpec = tween(220))
        },
        exitTransition = {
            slideOutOfContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Left,
                animationSpec = tween(260)
            ) + fadeOut(animationSpec = tween(180))
        },
        popEnterTransition = {
            slideIntoContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Right,
                animationSpec = tween(260)
            ) + fadeIn(animationSpec = tween(220))
        },
        popExitTransition = {
            slideOutOfContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Right,
                animationSpec = tween(260)
            ) + fadeOut(animationSpec = tween(180))
        }
    ) {
        composable(ConvoyRoute.Login.route) {
            LaunchedEffect(uiState.isLoggedIn, uiState.isFamilyAccount) {
                if (uiState.isLoggedIn) {
                    val dest = if (uiState.isFamilyAccount) {
                        ConvoyRoute.FamilyMonitor.route
                    } else {
                        ConvoyRoute.RoleSelection.route
                    }
                    navController.navigate(dest) {
                        popUpTo(ConvoyRoute.Login.route) { inclusive = true }
                    }
                }
            }
            LoginScreen(
                initialName = uiState.authUserName.ifBlank { uiState.vehicleProfile.fullName },
                initialEmail = uiState.authUserEmail,
                pendingFamilyInviteCode = uiState.pendingFamilyInviteCode,
                isAuthLoading = uiState.isAuthLoading,
                authError = uiState.authError,
                authInfoMessage = uiState.authInfoMessage,
                showGoogleBrowserFallback = uiState.showGoogleBrowserFallback,
                showOwnerDevPreviewFallback = uiState.showOwnerDevPreviewFallback,
                globalConfig = uiState.globalConfig,
                onClearAuthError = viewModel::clearAuthError,
                onGoogleSignIn = { activity ->
                    viewModel.signInWithGoogle(activity) {
                        val dest = if (viewModel.uiState.value.isFamilyAccount) {
                            ConvoyRoute.FamilyMonitor.route
                        } else {
                            ConvoyRoute.RoleSelection.route
                        }
                        navController.navigate(dest) {
                            popUpTo(ConvoyRoute.Login.route) { inclusive = true }
                        }
                    }
                },
                onOpenGoogleBrowserSync = {
                    viewModel.openGoogleBrowserSync(appContext)
                },
                onOpenCustomGoogleBrowserSync = { customUrl ->
                    viewModel.openGoogleBrowserSync(appContext, customUrl)
                },
                onOpenOwnerDevPreviewSync = {
                    viewModel.openGoogleBrowserSync(appContext, allowDevProxyFallback = true)
                },
                onSubmitGoogleSyncToken = { raw ->
                    viewModel.importGoogleSyncInput(raw) {
                        val dest = if (viewModel.uiState.value.isFamilyAccount) {
                            ConvoyRoute.FamilyMonitor.route
                        } else {
                            ConvoyRoute.RoleSelection.route
                        }
                        navController.navigate(dest) {
                            popUpTo(ConvoyRoute.Login.route) { inclusive = true }
                        }
                    }
                },
                onFamilyGoogleSignIn = { activity, inviteInput ->
                    viewModel.signInWithGoogleForFamily(activity, inviteInput) {
                        navController.navigate(ConvoyRoute.FamilyMonitor.route) {
                            popUpTo(ConvoyRoute.Login.route) { inclusive = true }
                        }
                    }
                },
                onFamilyGoogleBrowserSync = { inviteInput ->
                    viewModel.openGoogleBrowserSyncForFamily(appContext, inviteInput)
                },
                onFamilyCustomGoogleBrowserSync = { customUrl, inviteInput ->
                    viewModel.openGoogleBrowserSyncForFamily(appContext, inviteInput, customUrl)
                },
                onFamilyEmailAuth = { isSignUp, fullName, email, password, inviteInput ->
                    viewModel.signInOrUpEmailForFamily(
                        isSignUp = isSignUp,
                        fullName = fullName,
                        email = email,
                        password = password,
                        inviteInput = inviteInput
                    ) {
                        navController.navigate(ConvoyRoute.FamilyMonitor.route) {
                            popUpTo(ConvoyRoute.Login.route) { inclusive = true }
                        }
                    }
                },
                onFacebookSignIn = { activity ->
                    viewModel.signInWithFacebook(activity) {
                        navController.navigate(ConvoyRoute.RoleSelection.route) {
                            popUpTo(ConvoyRoute.Login.route) { inclusive = true }
                        }
                    }
                },
                onForgotPassword = viewModel::sendPasswordReset,
                onEmailSignIn = { email, password ->
                    viewModel.signInWithEmail(email, password) {
                        val dest = if (viewModel.uiState.value.isFamilyAccount) {
                            ConvoyRoute.FamilyMonitor.route
                        } else {
                            ConvoyRoute.RoleSelection.route
                        }
                        navController.navigate(dest) {
                            popUpTo(ConvoyRoute.Login.route) { inclusive = true }
                        }
                    }
                },
                onEmailSignUp = { name, email, password ->
                    viewModel.signUpWithEmail(name, email, password) {
                        navController.navigate(ConvoyRoute.RoleSelection.route) {
                            popUpTo(ConvoyRoute.Login.route) { inclusive = true }
                        }
                    }
                },
                onSocialSignIn = { provider, name, email, handle ->
                    viewModel.loginWithSocialProvider(provider, name, email, handle) {
                        navController.navigate(ConvoyRoute.RoleSelection.route) {
                            popUpTo(ConvoyRoute.Login.route) { inclusive = true }
                        }
                    }
                },
                onLoginSuccess = { name, email, isGuest ->
                    viewModel.loginUser(name, email, isGuest)
                    navController.navigate(ConvoyRoute.RoleSelection.route) {
                        popUpTo(ConvoyRoute.Login.route) { inclusive = true }
                    }
                },
                onOpenAboutApp = {
                    navController.navigate(ConvoyRoute.AboutApp.route)
                }
            )
        }

        composable(ConvoyRoute.RoleSelection.route) {
            val uid = viewModel.currentUserUid()
            val myDoneIds = uiState.roomActivityProgress[uid]?.completedActivityIds.orEmpty().toSet()
            val doneActCount = uiState.roomActivities.count { it.id in myDoneIds }
            RoleSelectionScreen(
                activeRoom = uiState.activeRoom,
                lastCompletedTrip = uiState.lastCompletedTrip ?: uiState.tripHistory.firstOrNull(),
                destinationName = uiState.routeConfig.destinationName,
                tripHistoryCount = uiState.tripHistory.size,
                latestTripTitle = uiState.tripHistory.firstOrNull()?.tourTitle,
                authUserName = uiState.authUserName,
                authUserEmail = uiState.authUserEmail,
                authProvider = uiState.authProvider,
                userProfile = uiState.vehicleProfile,
                isGuestMode = uiState.isGuestMode,
                globalConfig = uiState.globalConfig,
                isAdminUser = uiState.isVerifiedAdmin || viewModel.isAdminEmailSession(),
                isVerifiedAdmin = uiState.isVerifiedAdmin,
                isTravelAdmin = viewModel.isTravelAdminSession(),
                travelAdminPermCount = uiState.myStaffAccess.permissions.activeCount(),
                staffRoleBadge = when (uiState.myStaffAccess.role) {
                    ResolvedStaffRole.SUPER_ADMIN -> "SUPER ADMIN"
                    ResolvedStaffRole.CO_SUPER_ADMIN -> "CO SUPER ADMIN"
                    ResolvedStaffRole.ADMIN_TRAVEL -> "ADMIN TRAVEL"
                    else -> null
                },
                canCreateRoom = viewModel.canCreateRoom(),
                isCloudSyncConnected = uiState.isCloudSyncConnected,
                manasikProgress = uiState.manasikProgress,
                roomActivitiesCount = uiState.roomActivities.size,
                roomActivitiesDoneCount = doneActCount,
                userGpsLat = uiState.userGpsLat,
                userGpsLng = uiState.userGpsLng,
                effectivePlanTier = uiState.effectivePlanTier,
                monthlyRoomsCreated = uiState.monthlyRoomsCreated,
                subscriptionExpiresAtMs = uiState.mySubscription?.expiresAtMs ?: 0L,
                onOpenUpgradeModal = { viewModel.openUpgradePlansModal() },
                onRoleSelected = { role ->
                    val effectiveRole = if (role == UserRole.TOUR_LEADER && !viewModel.canCreateRoom()) {
                        UserRole.MEMBER
                    } else {
                        role
                    }
                    viewModel.selectRole(effectiveRole)
                    navController.navigate(ConvoyRoute.VehicleProfile.route)
                },
                onResumeCurrentConvoy = {
                    if (uiState.activeRoom != null) {
                        navController.navigate(ConvoyRoute.LiveMap.route)
                    }
                },
                onRepeatTour = { trip ->
                    viewModel.repeatCompletedTrip(trip) {
                        navController.navigate(ConvoyRoute.LiveMap.route)
                    }
                },
                onOpenManasik = { tab ->
                    navController.navigate(ConvoyRoute.ManasikGuide.createRoute(tab))
                },
                onOpenManasikAssistant = {
                    navController.navigate(ConvoyRoute.ManasikChatbot.route)
                },
                onOpenSafarStore = {
                    viewModel.clearStoreMessages()
                    navController.navigate(ConvoyRoute.SafarStore.route)
                },
                storeCartCount = uiState.storeCart.sumOf { it.quantity },
                myUmrahBooking = uiState.myUmrahBookings.firstOrNull {
                    it.bookingStatus != UmrahBookingStatus.CANCELED
                } ?: uiState.myUmrahBookings.firstOrNull(),
                onOpenUmrahBooking = { tab ->
                    viewModel.clearUmrahMessages()
                    navController.navigate(ConvoyRoute.UmrahBooking.createRoute(tab))
                },
                onOpenCustomizeProfile = {
                    viewModel.clearProfileSyncMessage()
                    navController.navigate(ConvoyRoute.CustomizeProfile.route)
                },
                onOpenAdminBackend = {
                    viewModel.clearGlobalConfigFeedback()
                    navController.navigate(ConvoyRoute.AdminBackend.route)
                },
                onOpenAdminTravelBackend = {
                    viewModel.clearGlobalConfigFeedback()
                    navController.navigate(ConvoyRoute.AdminTravelBackend.route)
                },
                onOpenTripHistory = {
                    navController.navigate(ConvoyRoute.TripHistory.route)
                },
                onOpenAboutApp = {
                    navController.navigate(ConvoyRoute.AboutApp.route)
                },
                onLogout = {
                    viewModel.logoutUser()
                    navController.navigate(ConvoyRoute.Login.route) {
                        popUpTo(0) { inclusive = true }
                    }
                }
            )
        }

        composable(ConvoyRoute.AdminBackend.route) {
            AdminBackendScreen(
                isVerifiedAdmin = uiState.isVerifiedAdmin,
                isPrimarySuperAdmin = uiState.isPrimarySuperAdmin,
                staffAccess = uiState.myStaffAccess,
                authUserEmail = uiState.authUserEmail,
                isCloudConnected = uiState.isCloudSyncConnected,
                isAuthLoading = uiState.isAuthLoading,
                authError = uiState.authError,
                authInfoMessage = uiState.authInfoMessage,
                showOwnerDevPreviewFallback = uiState.showOwnerDevPreviewFallback,
                isMonitoringLoading = uiState.isAdminMonitoringLoading,
                globalConfig = uiState.globalConfig,
                presenceList = uiState.adminPresenceList,
                rooms = uiState.adminRooms,
                users = uiState.adminUsers,
                tourLeaders = uiState.adminTourLeaders,
                staffEntries = uiState.adminStaffList,
                monitorError = uiState.adminMonitorError,
                isSavingConfig = uiState.isSavingGlobalConfig,
                configFeedback = uiState.globalConfigFeedback,
                isSavingTourLeader = uiState.isSavingTourLeader,
                tourLeaderFeedback = uiState.tourLeaderFeedback,
                subscriptionsByUid = uiState.adminSubscriptionsByUid,
                savingSubscriptionUid = uiState.isSavingAdminSubscriptionUid,
                onAssignSubscription = viewModel::adminAssignUserSubscription,
                onGoogleSignIn = { activity -> viewModel.signInWithGoogle(activity) },
                onOpenGoogleBrowserSync = { viewModel.openGoogleBrowserSync(appContext) },
                onOpenCustomGoogleBrowserSync = { customUrl ->
                    viewModel.openGoogleBrowserSync(appContext, customUrl)
                },
                onOpenOwnerDevPreviewSync = {
                    viewModel.openGoogleBrowserSync(appContext, allowDevProxyFallback = true)
                },
                onSubmitGoogleSyncToken = { raw -> viewModel.importGoogleSyncInput(raw) },
                onStartMonitoring = viewModel::startAdminMonitoring,
                onStopMonitoring = viewModel::stopAdminMonitoring,
                onSaveGlobalConfig = viewModel::saveGlobalConfig,
                onAddTourLeader = viewModel::addRegisteredTourLeader,
                onRemoveTourLeader = viewModel::removeRegisteredTourLeader,
                onSaveStaffAccess = viewModel::saveStaffAccessEntry,
                onRemoveStaffAccess = viewModel::removeStaffAccessEntry,
                onToggleRoomStatus = viewModel::adminToggleRoomStatus,
                onResolveRoomSos = viewModel::adminResolveSos,
                onRemoveRoomMember = viewModel::adminRemoveRoomMember,
                onDeleteRoom = viewModel::adminDeleteRoom,
                storeProducts = uiState.storeProducts,
                storeDiscounts = uiState.storeDiscounts,
                storeOrders = uiState.adminStoreOrders,
                storeSettings = uiState.storeSettings,
                isStoreBusy = uiState.isStoreBusy,
                storeFeedback = uiState.storeFeedback,
                storeError = uiState.storeError,
                onClearStoreMessages = viewModel::clearStoreMessages,
                onSeedStarterCatalog = viewModel::adminSeedInitialStoreCatalog,
                onSaveStoreProduct = { product, isNew -> viewModel.adminSaveStoreProduct(product, isNew) },
                onDeleteStoreProduct = viewModel::adminDeleteStoreProduct,
                onSaveStoreDiscount = { disc, isNew -> viewModel.adminSaveStoreDiscount(disc, isNew) },
                onDeleteStoreDiscount = viewModel::adminDeleteStoreDiscount,
                onSaveStoreSettings = viewModel::adminSaveStoreSettings,
                onUpdateStoreOrderFulfillment = viewModel::adminUpdateStoreOrderFulfillment,
                umrahPackages = uiState.umrahPackages,
                adminUmrahBookings = uiState.adminUmrahBookings,
                isUmrahBusy = uiState.isUmrahBusy,
                umrahFeedback = uiState.umrahFeedback,
                umrahError = uiState.umrahError,
                onClearUmrahMessages = viewModel::clearUmrahMessages,
                onSeedUmrahPackages = viewModel::adminSeedInitialUmrahPackages,
                onSaveUmrahPackage = { pkg, isNew -> viewModel.adminSaveUmrahPackage(pkg, isNew) },
                onDeleteUmrahPackage = viewModel::adminDeleteUmrahPackage,
                onAdminUpdateUmrahBooking = { booking -> viewModel.adminUpdateUmrahBooking(booking) },
                onBack = { navController.popBackStack() }
            )
        }

        composable(ConvoyRoute.AdminTravelBackend.route) {
            AdminTravelBackendScreen(
                isTravelAdminActive = viewModel.isTravelAdminSession() || viewModel.isFullAdminSession(),
                staffAccess = uiState.myStaffAccess,
                authUserEmail = uiState.authUserEmail,
                isCloudConnected = uiState.isCloudSyncConnected,
                isAuthLoading = uiState.isAuthLoading,
                authError = uiState.authError,
                authInfoMessage = uiState.authInfoMessage,
                isMonitoringLoading = uiState.isAdminMonitoringLoading,
                globalConfig = uiState.globalConfig,
                presenceList = uiState.adminPresenceList,
                rooms = uiState.adminRooms,
                users = uiState.adminUsers,
                monitorError = uiState.adminMonitorError,
                isSavingConfig = uiState.isSavingGlobalConfig,
                configFeedback = uiState.globalConfigFeedback,
                subscriptionsByUid = uiState.adminSubscriptionsByUid,
                savingSubscriptionUid = uiState.isSavingAdminSubscriptionUid,
                onAssignSubscription = viewModel::adminAssignUserSubscription,
                onGoogleSignIn = { activity -> viewModel.signInWithGoogle(activity) },
                onOpenGoogleBrowserSync = { viewModel.openGoogleBrowserSync(appContext) },
                onStartMonitoring = viewModel::startAdminMonitoring,
                onStopMonitoring = viewModel::stopAdminMonitoring,
                onSaveGlobalConfig = viewModel::saveGlobalConfig,
                onToggleRoomStatus = viewModel::adminToggleRoomStatus,
                onResolveRoomSos = viewModel::adminResolveSos,
                onRemoveRoomMember = viewModel::adminRemoveRoomMember,
                storeProducts = uiState.storeProducts,
                storeDiscounts = uiState.storeDiscounts,
                storeOrders = uiState.adminStoreOrders,
                storeSettings = uiState.storeSettings,
                isStoreBusy = uiState.isStoreBusy,
                storeFeedback = uiState.storeFeedback,
                storeError = uiState.storeError,
                onClearStoreMessages = viewModel::clearStoreMessages,
                onSeedStarterCatalog = viewModel::adminSeedInitialStoreCatalog,
                onSaveStoreProduct = { product, isNew -> viewModel.adminSaveStoreProduct(product, isNew) },
                onDeleteStoreProduct = viewModel::adminDeleteStoreProduct,
                onSaveStoreDiscount = { disc, isNew -> viewModel.adminSaveStoreDiscount(disc, isNew) },
                onDeleteStoreDiscount = viewModel::adminDeleteStoreDiscount,
                onSaveStoreSettings = viewModel::adminSaveStoreSettings,
                onUpdateStoreOrderFulfillment = viewModel::adminUpdateStoreOrderFulfillment,
                umrahPackages = uiState.umrahPackages,
                adminUmrahBookings = uiState.adminUmrahBookings,
                isUmrahBusy = uiState.isUmrahBusy,
                umrahFeedback = uiState.umrahFeedback,
                umrahError = uiState.umrahError,
                onClearUmrahMessages = viewModel::clearUmrahMessages,
                onSeedUmrahPackages = viewModel::adminSeedInitialUmrahPackages,
                onSaveUmrahPackage = { pkg, isNew -> viewModel.adminSaveUmrahPackage(pkg, isNew) },
                onDeleteUmrahPackage = viewModel::adminDeleteUmrahPackage,
                onAdminUpdateUmrahBooking = { booking -> viewModel.adminUpdateUmrahBooking(booking) },
                onBack = { navController.popBackStack() }
            )
        }

        composable(ConvoyRoute.CustomizeProfile.route) {
            CustomizeProfileScreen(
                profile = uiState.vehicleProfile,
                authProvider = uiState.authProvider,
                isSavingProfile = uiState.isSavingProfile,
                syncStatusMessage = uiState.profileSyncMessage,
                onSaveAndSyncProfile = viewModel::saveAndSyncCustomizedProfile,
                onBack = { navController.popBackStack() }
            )
        }

        composable(ConvoyRoute.VehicleProfile.route) {
            val activeRole = uiState.selectedRole ?: UserRole.MEMBER
            VehicleProfileScreen(
                selectedRole = activeRole,
                profile = uiState.vehicleProfile,
                onUpdateProfile = { name, type, detail, plate, passport, contact, preset, photoUri, clearPhoto ->
                    viewModel.updateVehicleProfile(
                        fullName = name,
                        vehicleType = type,
                        vehicleDetail = detail,
                        licensePlate = plate,
                        passportNumber = passport,
                        emergencyContact = contact,
                        avatarPreset = preset,
                        avatarPhotoUri = photoUri,
                        clearPhoto = clearPhoto
                    )
                },
                onBack = { navController.popBackStack() },
                onContinue = {
                    val destination = if (activeRole == UserRole.TOUR_LEADER && viewModel.canCreateRoom()) {
                        ConvoyRoute.TourLeader.route
                    } else {
                        if (activeRole == UserRole.TOUR_LEADER) {
                            viewModel.selectRole(UserRole.MEMBER)
                        }
                        ConvoyRoute.JoinTour.route
                    }
                    navController.navigate(destination)
                },
                onOpenAboutApp = {
                    navController.navigate(ConvoyRoute.AboutApp.route)
                }
            )
        }

        composable(ConvoyRoute.TourLeader.route) {
            TourLeaderScreen(
                activeRoom = uiState.activeRoom,
                routeConfig = uiState.routeConfig,
                destinationPresets = viewModel.destinationPresets,
                vehicleType = uiState.vehicleProfile.vehicleType,
                userGpsLat = uiState.userGpsLat,
                userGpsLng = uiState.userGpsLng,
                isCreatingRoom = uiState.isCreatingRoom,
                roomSetupError = uiState.roomSetupError,
                activeWebBaseUrl = uiState.activeWebBaseUrl,
                draftRoomActivities = uiState.draftRoomActivities,
                planEntitlements = uiState.planEntitlements,
                monthlyRoomsCreated = uiState.monthlyRoomsCreated,
                onOpenUpgradeModal = { reason -> viewModel.openUpgradePlansModal(reason) },
                onPickOriginLatLng = { lat, lng, placeName, addressLabel ->
                    viewModel.setCustomOriginLatLng(lat, lng, placeName, addressLabel)
                },
                onUseGpsAsOrigin = viewModel::useCurrentGpsAsOrigin,
                onSelectPreset = viewModel::selectDestinationPreset,
                onPickDestinationLatLng = { lat, lng, placeName, addressLabel ->
                    viewModel.setCustomDestinationLatLng(lat, lng, placeName, addressLabel)
                },
                onAddDestinationPoint = { lat, lng, placeName, addressLabel ->
                    viewModel.addDestinationPoint(lat, lng, placeName, addressLabel)
                },
                onRemoveDestinationPoint = viewModel::removeDestinationPoint,
                onMoveDestinationPoint = viewModel::moveDestinationPoint,
                onSelectRoutePreference = viewModel::selectRoutePreference,
                onRouteComputed = viewModel::updateComputedTomTomRoute,
                onUpdateWaypoints = viewModel::updateCustomWaypoints,
                onResetDefaultWaypoints = viewModel::resetDefaultWaypoints,
                onAddCheckpointAtPoint = viewModel::addRestCheckpointAtPoint,
                onRemoveCheckpoint = viewModel::removeRestCheckpoint,
                onUpdateMaxStragglerDistance = viewModel::updateMaxStragglerDistance,
                onToggleSoundAlert = viewModel::toggleSoundAlert,
                onAddDraftActivity = viewModel::addDraftRoomActivity,
                onRemoveDraftActivity = viewModel::removeDraftRoomActivity,
                onMoveDraftActivity = viewModel::moveDraftRoomActivity,
                onApplyStarterDraftActivities = viewModel::applyStarterDraftActivities,
                onCreateRoom = { title ->
                    viewModel.createNewTourRoom(title) {
                        navController.navigate(ConvoyRoute.LiveMap.route)
                    }
                },
                onCreateLocalRoom = { title ->
                    viewModel.createLocalTourRoom(title) {
                        navController.navigate(ConvoyRoute.LiveMap.route)
                    }
                },
                onSimulateJoin = { viewModel.simulateMemberJoin() },
                onRemoveMember = viewModel::removeMember,
                onEnterMapPlaceholder = {
                    navController.navigate(ConvoyRoute.LiveMap.route)
                },
                onBack = { navController.popBackStack() },
                isRoomCreator = viewModel.isCurrentUserRoomCreator(),
                onUpdateRoomPassword = { pwd, cb -> viewModel.updateRoomPassword(pwd, cb) },
                onRegenerateRoomPassword = { cb -> viewModel.regenerateRoomPassword(cb) }
            )
        }

        composable(ConvoyRoute.JoinTour.route) {
            JoinTourScreen(
                joinInput = uiState.joinInput,
                joinPassword = uiState.joinPasswordInput,
                joinError = uiState.joinError,
                extractedRoomId = viewModel.extractRoomId(uiState.joinInput),
                vehicleProfile = uiState.vehicleProfile,
                isJoining = uiState.isJoiningRoom,
                onInputChange = viewModel::updateJoinInput,
                onPasswordChange = viewModel::updateJoinPasswordInput,
                onQrScanned = viewModel::applyScannedRoomQr,
                onJoinSubmit = {
                    viewModel.joinConvoyRoom {
                        navController.navigate(ConvoyRoute.LiveMap.route)
                    }
                },
                onJoinDemoOffline = {
                    viewModel.joinOfflineDemoRoom()
                    navController.navigate(ConvoyRoute.LiveMap.route)
                },
                onBack = { navController.popBackStack() }
            )
        }

        composable(ConvoyRoute.LiveMap.route) {
            val isEffectiveLeader = viewModel.isCurrentUserEffectiveLeader()
            val isRoomCreator = viewModel.isCurrentUserRoomCreator()
            LaunchedEffect(uiState.activeRoom, uiState.joinError) {
                if (uiState.activeRoom == null && !uiState.joinError.isNullOrBlank()) {
                    viewModel.turnOffLiveRadio()
                    navController.navigate(ConvoyRoute.JoinTour.route) {
                        popUpTo(ConvoyRoute.RoleSelection.route)
                    }
                }
            }
            LiveTrackingMapScreen(
                activeRoom = uiState.activeRoom,
                role = uiState.selectedRole ?: UserRole.MEMBER,
                selectedMemberId = uiState.selectedMemberId,
                isSimulationRunning = uiState.isSimulationRunning,
                routeConfig = uiState.routeConfig,
                stragglerAlert = uiState.stragglerAlert,
                offRouteAlert = uiState.offRouteAlert,
                missingPilgrimAlert = uiState.missingPilgrimAlert,
                sosState = uiState.sosState,
                messages = uiState.messages,
                isRecordingVoice = uiState.isRecordingVoice,
                recordingSeconds = uiState.recordingSeconds,
                playingMessageId = uiState.playingMessageId,
                voiceStatusMessage = uiState.voiceStatusMessage,
                radioState = uiState.radioState,
                isPickingDestinationOnMap = uiState.isPickingDestinationOnMap,
                isPickingCheckpointOnMap = uiState.isPickingCheckpointOnMap,
                pendingCheckpointName = uiState.pendingCheckpointName,
                isOffRouteSimActive = uiState.isOffRouteSimActive,
                isStragglerSimActive = uiState.isStragglerSimActive,
                canPingTomTomRouting = isEffectiveLeader,
                isEffectiveLeader = isEffectiveLeader,
                isRoomCreator = isRoomCreator,
                isLeaderTroubleSimActive = uiState.isLeaderTroubleSimActive,
                isMissingPilgrimSimActive = uiState.isMissingPilgrimSimActive,
                gpsStatus = uiState.gpsStatus,
                gpsAccuracyMeters = uiState.gpsAccuracyMeters,
                batterySaverMode = uiState.batterySaverMode,
                isNetworkOnline = uiState.isNetworkOnline,
                offlineQueueCount = uiState.offlineQueueCount,
                dismissedBroadcastId = uiState.dismissedBroadcastId,
                activeWebBaseUrl = uiState.activeWebBaseUrl,
                destinationPresets = viewModel.destinationPresets,
                roomActivities = uiState.roomActivities,
                roomActivityProgress = uiState.roomActivityProgress,
                currentUserUid = viewModel.currentUserUid(),
                myFamilyLink = uiState.myFamilyLink,
                isGeneratingFamilyLink = uiState.isGeneratingFamilyLink,
                familyLinkError = uiState.familyLinkError,
                planEntitlements = uiState.planEntitlements,
                expiryEval = uiState.activeRoomExpiryEval,
                upgradeWarningMsg = uiState.activeUpgradeWarningMsg,
                globalConfig = uiState.globalConfig,
                onOpenUpgradeModal = { reason -> viewModel.openUpgradePlansModal(reason) },
                pendingOpenChatFromAlert = uiState.pendingOpenChatFromAlert,
                onConsumePendingOpenChatFromAlert = viewModel::consumePendingOpenChatFromAlert,
                onChatSheetVisibilityChange = viewModel::setChatSheetOpen,
                onOpenManasik = { tab ->
                    navController.navigate(ConvoyRoute.ManasikGuide.createRoute(tab))
                },
                onOpenAssistant = {
                    navController.navigate(ConvoyRoute.ManasikChatbot.route)
                },
                onToggleBatterySaverMode = viewModel::toggleBatterySaverMode,
                onFlushOfflineQueue = viewModel::flushOfflineQueueNow,
                onDismissBroadcast = viewModel::dismissPriorityBroadcast,
                onSendPriorityBroadcast = viewModel::sendPriorityBroadcast,
                onClearPriorityBroadcast = viewModel::clearPriorityBroadcast,
                onAddDestinationPoint = { lat, lng, name, addr ->
                    viewModel.addDestinationPoint(lat, lng, name, addr)
                },
                onLocationPermissionResult = viewModel::onLocationPermissionResult,
                onRetryGps = viewModel::startGpsTracking,
                onSelectMember = viewModel::selectMapMember,
                onToggleSimulation = viewModel::toggleSimulation,
                onSelectPreset = viewModel::selectDestinationPreset,
                onPickCustomDestinationLatLng = { lat, lng, name, addr ->
                    viewModel.setCustomDestinationLatLng(lat, lng, name, addr)
                },
                onTogglePickMode = viewModel::setPickingDestinationMode,
                onStartPickCheckpoint = viewModel::startPickingCheckpointOnMap,
                onCancelPickCheckpoint = viewModel::cancelPickingCheckpoint,
                onConfirmAddCheckpointLatLng = viewModel::addRestCheckpointAtLatLng,
                onRemoveCheckpoint = viewModel::removeRestCheckpoint,
                onUpdateMaxStragglerDistance = viewModel::updateMaxStragglerDistance,
                onUpdateOffRouteTolerance = viewModel::updateOffRouteTolerance,
                onToggleSoundAlert = viewModel::toggleSoundAlert,
                onToggleOffRouteSim = viewModel::toggleOffRouteSimulation,
                onToggleStragglerSim = viewModel::toggleStragglerSimulation,
                onToggleLeaderTroubleSim = viewModel::toggleLeaderTroubleSimulation,
                onToggleMissingPilgrimSim = viewModel::toggleMissingPilgrimSimulation,
                onGenerateFamilyLink = viewModel::generateMyFamilyLink,
                onRegenerateFamilyLink = viewModel::regenerateMyFamilyLink,
                onRevokeFamilyLink = viewModel::revokeMyFamilyLink,
                onReclaimLeader = viewModel::reclaimLeaderAuthority,
                onTriggerSos = viewModel::triggerSosEmergency,
                onResolveSos = viewModel::resolveSosEmergency,
                onSendTextMessage = viewModel::sendTextMessage,
                onStartVoiceRecord = viewModel::startVoiceRecording,
                onStopVoiceRecord = { viewModel.stopAndSendVoiceRecording() },
                onToggleVoicePlay = viewModel::toggleVoicePlayback,
                onToggleRadio = viewModel::toggleLiveRadio,
                onUpdateServerBaseUrl = viewModel::updateCustomWebBaseUrl,
                onUpdateOwnCondition = viewModel::updateOwnConditionStatus,
                onAssignSweeper = viewModel::assignSweeper,
                onFinishAndSaveTrip = {
                    val saved = viewModel.finishAndSaveCurrentTrip()
                    if (saved != null) {
                        navController.navigate(ConvoyRoute.TripDetail.route) {
                            popUpTo(ConvoyRoute.RoleSelection.route)
                        }
                    }
                },
                onLeaveRoom = { cb ->
                    viewModel.leaveCurrentSyncedRoom { ok, err ->
                        if (ok) {
                            navController.popBackStack(
                                route = ConvoyRoute.RoleSelection.route,
                                inclusive = false
                            )
                        }
                        cb(ok, err)
                    }
                },
                onExitRoom = {
                    viewModel.turnOffLiveRadio()
                    navController.popBackStack(
                        route = ConvoyRoute.RoleSelection.route,
                        inclusive = false
                    )
                },
                isBackgroundServiceActive = uiState.isBackgroundServiceActive,
                isBatteryOptimizationIgnored = uiState.isBatteryOptimizationIgnored,
                onRequestIgnoreBatteryOpt = {
                    viewModel.requestUnrestrictedBackgroundBattery(appContext)
                },
                onToggleCoMutawwif = viewModel::toggleMemberCoMutawwif,
                onRemoveMember = viewModel::removeMember,
                onUpdateRoomPassword = { pwd, cb -> viewModel.updateRoomPassword(pwd, cb) },
                onRegenerateRoomPassword = { cb -> viewModel.regenerateRoomPassword(cb) },
                onRouteComputed = viewModel::updateComputedTomTomRoute
            )
        }

        composable(ConvoyRoute.FamilyMonitor.route) {
            FamilyMonitorScreen(
                familyGrant = uiState.familyGrant,
                snapshot = uiState.familyMonitorSnapshot,
                errorMessage = uiState.familyMonitorError,
                onLogout = {
                    viewModel.logoutFamilyMonitor()
                    navController.navigate(ConvoyRoute.Login.route) {
                        popUpTo(0) { inclusive = true }
                    }
                }
            )
        }

        composable(ConvoyRoute.TripHistory.route) {
            TripHistoryScreen(
                trips = uiState.tripHistory,
                onSelectTrip = { tripId ->
                    viewModel.selectTripHistory(tripId)
                    navController.navigate(ConvoyRoute.TripDetail.route)
                },
                onBack = { navController.popBackStack() }
            )
        }

        composable(ConvoyRoute.TripDetail.route) {
            val selectedTrip = uiState.tripHistory.find { it.id == uiState.selectedTripId }
                ?: uiState.tripHistory.firstOrNull()
            TripDetailScreen(
                trip = selectedTrip,
                currentUserName = uiState.vehicleProfile.fullName.ifBlank { uiState.authUserName },
                currentUserAvatarPreset = uiState.vehicleProfile.avatarPreset,
                currentUserAvatarPhotoUri = uiState.vehicleProfile.avatarPhotoUri,
                autoFinishNotice = uiState.autoFinishedTripNotice,
                canExportTrips = uiState.planEntitlements.canExportTrips,
                onOpenUpgradeModal = { reason -> viewModel.openUpgradePlansModal(reason) },
                onDismissAutoFinishNotice = viewModel::clearAutoFinishNotice,
                onBack = {
                    viewModel.clearAutoFinishNotice()
                    navController.popBackStack()
                }
            )
        }

        composable(ConvoyRoute.AboutApp.route) {
            AboutAppScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = ConvoyRoute.ManasikGuide.route,
            arguments = listOf(navArgument("initialTab") {
                type = NavType.StringType
                defaultValue = "manasik"
            })
        ) { backStackEntry ->
            val tabArg = backStackEntry.arguments?.getString("initialTab") ?: "manasik"
            val currentUid = viewModel.currentUserUid()
            val room = uiState.activeRoom
            val isRoomCreator = room == null ||
                (room.isSyncedRoom && room.leaderUid == currentUid) ||
                (!room.isSyncedRoom && uiState.selectedRole == UserRole.TOUR_LEADER) ||
                viewModel.isCurrentUserEffectiveLeader()
            ManasikGuideScreen(
                initialTab = tabArg,
                activeRoom = room,
                isRoomCreator = isRoomCreator,
                gpsStatus = uiState.gpsStatus,
                userGpsLat = uiState.userGpsLat,
                userGpsLng = uiState.userGpsLng,
                manasikProgress = uiState.manasikProgress,
                roomActivities = uiState.roomActivities,
                roomActivityProgress = uiState.roomActivityProgress,
                currentUserUid = currentUid,
                onRequestGpsPermission = {
                    viewModel.onLocationPermissionResult(true)
                    viewModel.startGpsTracking()
                },
                onToggleManasikStep = viewModel::toggleManasikStep,
                onCheckInManasikStep = viewModel::checkInManasikStep,
                onResetManasikGuide = viewModel::resetManasikGuide,
                onAddRoomActivity = viewModel::addRoomActivity,
                onRemoveRoomActivity = viewModel::removeRoomActivity,
                onMoveRoomActivity = viewModel::moveRoomActivity,
                onApplyStarterActivities = viewModel::applyStarterRoomActivities,
                onToggleRoomActivity = viewModel::toggleRoomActivity,
                onOpenAssistant = {
                    navController.navigate(ConvoyRoute.ManasikChatbot.route)
                },
                onBack = { navController.popBackStack() }
            )
        }

        composable(ConvoyRoute.ManasikChatbot.route) {
            ManasikChatbotScreen(
                selectedRole = uiState.manasikChatRole,
                messages = uiState.manasikChatMessages,
                isSending = uiState.isSendingManasikChat,
                errorMessage = uiState.manasikChatError,
                activeWebBaseUrl = uiState.activeWebBaseUrl,
                planTier = uiState.effectivePlanTier,
                aiQuestionsUsedToday = uiState.aiQuestionsUsedToday,
                aiDailyQuota = uiState.planEntitlements.aiDailyQuota,
                onOpenUpgradeModal = { reason -> viewModel.openUpgradePlansModal(reason) },
                onSelectRole = viewModel::setManasikChatRole,
                onSendMessage = viewModel::sendManasikChatMessage,
                onUpdateServerUrl = viewModel::updateCustomWebBaseUrl,
                onClearHistory = viewModel::clearManasikChatHistory,
                onBack = { navController.popBackStack() }
            )
        }

        composable(ConvoyRoute.SafarStore.route) {
            SafarStoreScreen(
                products = uiState.storeProducts,
                productsLoaded = uiState.storeProductsLoaded,
                discounts = uiState.storeDiscounts,
                settings = uiState.storeSettings,
                myOrders = uiState.myStoreOrders,
                cartItems = uiState.storeCart,
                appliedPromoCode = uiState.storeAppliedPromoCode,
                defaultBuyerName = uiState.authUserName.ifBlank { uiState.vehicleProfile.fullName },
                defaultBuyerPhone = uiState.vehicleProfile.emergencyContact,
                isBusy = uiState.isStoreBusy,
                feedbackMessage = uiState.storeFeedback,
                errorMessage = uiState.storeError,
                onClearMessages = viewModel::clearStoreMessages,
                onAddToCart = viewModel::addToStoreCart,
                onUpdateCartQty = viewModel::updateStoreCartQty,
                onRemoveFromCart = viewModel::removeFromStoreCart,
                onApplyPromoCode = viewModel::applyStorePromoCode,
                onSubmitOrder = { bName, bPhone, courier, addr, roamTarget, payMethod, note, onSuccess ->
                    viewModel.submitStoreOrder(
                        buyerName = bName,
                        buyerPhone = bPhone,
                        shippingCourier = courier,
                        shippingAddress = addr,
                        roamingTargetNumber = roamTarget,
                        paymentMethod = payMethod,
                        buyerNote = note
                    ) {
                        onSuccess()
                    }
                },
                onSubmitPaymentProof = viewModel::submitStorePaymentProof,
                onCancelOrder = viewModel::cancelStoreOrder,
                onConfirmOrderCompleted = viewModel::confirmStoreOrderCompleted,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = ConvoyRoute.UmrahBooking.route,
            arguments = listOf(navArgument("initialTab") {
                type = NavType.StringType
                defaultValue = "overview"
            })
        ) { backStackEntry ->
            val tabArg = backStackEntry.arguments?.getString("initialTab") ?: "overview"
            UmrahBookingScreen(
                initialTab = tabArg,
                packages = uiState.umrahPackages,
                packagesLoaded = uiState.umrahPackagesLoaded,
                myBookings = uiState.myUmrahBookings,
                defaultPilgrimName = uiState.authUserName.ifBlank { uiState.vehicleProfile.fullName },
                defaultPilgrimPhone = uiState.vehicleProfile.emergencyContact,
                defaultPassportNumber = uiState.vehicleProfile.passportNumber,
                isBusy = uiState.isUmrahBusy,
                feedbackMessage = uiState.umrahFeedback,
                errorMessage = uiState.umrahError,
                onClearMessages = viewModel::clearUmrahMessages,
                onCreateBooking = viewModel::createUmrahBooking,
                onSubmitPaymentConfirmation = viewModel::submitUmrahPaymentConfirmation,
                onUpdateDocuments = viewModel::updateUmrahDocuments,
                onCancelBooking = viewModel::cancelUmrahBooking,
                onJoinLinkedRoom = { roomId ->
                    val currentActive = uiState.activeRoom
                    if (currentActive != null && currentActive.roomId.equals(roomId, ignoreCase = true)) {
                        navController.navigate(ConvoyRoute.LiveMap.route)
                    } else {
                        viewModel.updateJoinInput(roomId)
                        viewModel.selectRole(UserRole.MEMBER)
                        navController.navigate(ConvoyRoute.JoinTour.route)
                    }
                },
                onBack = { navController.popBackStack() }
            )
        }
        }

        if (uiState.showUpgradePlansModal) {
            SubscriptionPlansDialog(
                currentTier = uiState.effectivePlanTier,
                subscription = uiState.mySubscription,
                monthlyRoomsCreated = uiState.monthlyRoomsCreated,
                authUserEmail = uiState.authUserEmail,
                triggerReason = uiState.upgradeModalReason,
                onDismiss = viewModel::dismissUpgradePlansModal
            )
        }

        FloatingTopNotificationBanner(
            notification = uiState.activeFloatingNotification,
            onTapBanner = viewModel::openPopupFromFloatingNotification,
            onDismiss = viewModel::dismissFloatingNotification,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        AlertPopupNotificationDialog(
            notification = uiState.activePopupNotification,
            isAlreadyOnLiveMap = currentNavRoute == ConvoyRoute.LiveMap.route,
            onPrimaryAction = viewModel::handleAlertPrimaryAction,
            onDismiss = viewModel::dismissPopupNotification
        )

        AnimatedVisibility(
            visible = showStartupSplash,
            enter = fadeIn(animationSpec = tween(120)),
            exit = fadeOut(animationSpec = tween(380))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFDCE8E0))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.splash_loading_screen),
                    contentDescription = "Safar Tracking — Memuat Aplikasi",
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.BottomCenter,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = 1.09f
                            scaleY = 1.09f
                            transformOrigin = TransformOrigin(0.5f, 1.0f)
                        }
                )
                LinearProgressIndicator(
                    color = Color(0xFF047857),
                    trackColor = Color(0xFF064E3B).copy(alpha = 0.16f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 44.dp, vertical = 28.dp)
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
            }
        }
    }
}
