import loginKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/LoginScreen.kt?raw';
import roleSelectionKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/RoleSelectionScreen.kt?raw';
import customizeProfileKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/CustomizeProfileScreen.kt?raw';
import vehicleProfileKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/VehicleProfileScreen.kt?raw';
import tourLeaderKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/TourLeaderScreen.kt?raw';
import joinTourKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/JoinTourScreen.kt?raw';
import liveTrackingMapKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/LiveTrackingMapScreen.kt?raw';
import tripHistoryKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/TripHistoryScreen.kt?raw';
import tripDetailKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/TripDetailScreen.kt?raw';
import manasikGuideKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/ManasikGuideScreen.kt?raw';
import manasikChatbotKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/ManasikChatbotScreen.kt?raw';
import familyMonitorKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/FamilyMonitorScreen.kt?raw';
import aboutAppKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/AboutAppScreen.kt?raw';
import adminBackendKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/AdminBackendScreen.kt?raw';
import adminTravelBackendKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/AdminTravelBackendScreen.kt?raw';
import safarStoreKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/SafarStoreScreen.kt?raw';
import umrahBookingKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/screens/UmrahBookingScreen.kt?raw';
import adminStoreBackendPanelKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/components/AdminStoreBackendPanel.kt?raw';
import adminUmrahBackendPanelKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/components/AdminUmrahBackendPanel.kt?raw';
import alertNotificationOverlaysKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/components/AlertNotificationOverlays.kt?raw';
import subscriptionPlansDialogKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/components/SubscriptionPlansDialog.kt?raw';
import roomQrComponentsKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/components/RoomQrComponents.kt?raw';
import tripSummaryCardRendererKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/components/TripSummaryCardRenderer.kt?raw';
import touringAtmosphereKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/components/TouringAtmosphereBackground.kt?raw';
import navGraphKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/navigation/ConvoyNavGraph.kt?raw';
import convoyAvatarKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/components/ConvoyAvatar.kt?raw';
import tomTomConvoyMapKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/components/TomTomConvoyMap.kt?raw';
import viewModelKt from '../../android/app/src/main/java/com/konvoiku/touring/viewmodel/ConvoyViewModel.kt?raw';
import convoyAdminManasikDelegateKt from '../../android/app/src/main/java/com/konvoiku/touring/viewmodel/ConvoyAdminManasikDelegate.kt?raw';
import convoyStoreUmrahDelegateKt from '../../android/app/src/main/java/com/konvoiku/touring/viewmodel/ConvoyStoreUmrahDelegate.kt?raw';
import modelsKt from '../../android/app/src/main/java/com/konvoiku/touring/model/ConvoyModels.kt?raw';
import geoUtilsKt from '../../android/app/src/main/java/com/konvoiku/touring/util/GeoUtils.kt?raw';
import roomQrUtilsKt from '../../android/app/src/main/java/com/konvoiku/touring/util/RoomQrUtils.kt?raw';
import audioPriorityCoordinatorKt from '../../android/app/src/main/java/com/konvoiku/touring/util/AudioPriorityCoordinator.kt?raw';
import timezoneClockUtilsKt from '../../android/app/src/main/java/com/konvoiku/touring/util/TimezoneClockUtils.kt?raw';
import gpsLocationTrackerKt from '../../android/app/src/main/java/com/konvoiku/touring/location/GpsLocationTracker.kt?raw';
import safarBackgroundServiceKt from '../../android/app/src/main/java/com/konvoiku/touring/location/SafarBackgroundService.kt?raw';
import firestoreConvoyRepositoryKt from '../../android/app/src/main/java/com/konvoiku/touring/data/FirestoreConvoyRepository.kt?raw';
import firestoreStoreUmrahDelegateKt from '../../android/app/src/main/java/com/konvoiku/touring/data/FirestoreStoreUmrahDelegate.kt?raw';
import liveRadioClientKt from '../../android/app/src/main/java/com/konvoiku/touring/data/LiveRadioClient.kt?raw';
import localBrowserGoogleAuthServerKt from '../../android/app/src/main/java/com/konvoiku/touring/data/LocalBrowserGoogleAuthServer.kt?raw';
import tomTomApiServiceKt from '../../android/app/src/main/java/com/konvoiku/touring/data/TomTomApiService.kt?raw';
import manasikGuideDataKt from '../../android/app/src/main/java/com/konvoiku/touring/data/ManasikGuideData.kt?raw';
import prayerLibraryDataKt from '../../android/app/src/main/java/com/konvoiku/touring/data/PrayerLibraryData.kt?raw';
import themeKt from '../../android/app/src/main/java/com/konvoiku/touring/ui/theme/Theme.kt?raw';
import mainActivityKt from '../../android/app/src/main/java/com/konvoiku/touring/MainActivity.kt?raw';
import settingsGradleKts from '../../android/settings.gradle.kts?raw';
import rootBuildGradleKts from '../../android/build.gradle.kts?raw';
import libsVersionsToml from '../../android/gradle/libs.versions.toml?raw';
import gradleProperties from '../../android/gradle.properties?raw';
import gradleWrapperProperties from '../../android/gradle/wrapper/gradle-wrapper.properties?raw';
import gradlewScript from '../../android/gradlew?raw';
import gradlewBatScript from '../../android/gradlew.bat?raw';
import appBuildGradleKts from '../../android/app/build.gradle.kts?raw';
import proguardRulesPro from '../../android/app/proguard-rules.pro?raw';
import manifestXml from '../../android/app/src/main/AndroidManifest.xml?raw';
import stringsXml from '../../android/app/src/main/res/values/strings.xml?raw';
import themesXml from '../../android/app/src/main/res/values/themes.xml?raw';
import filePathsXml from '../../android/app/src/main/res/xml/file_paths.xml?raw';
import { ScreenRoute } from '../types/convoy';

export interface KotlinSourceFile {
  id: string;
  name: string;
  path: string;
  category: 'Layar Compose' | 'Navigasi & State' | 'Tema & Konfigurasi';
  linkedRoute?: ScreenRoute;
  code: string;
}

export const KOTLIN_SOURCE_FILES: KotlinSourceFile[] = [
  {
    id: 'login',
    name: 'LoginScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/LoginScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'login',
    code: loginKt,
  },
  {
    id: 'role_selection',
    name: 'RoleSelectionScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/RoleSelectionScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'role_selection',
    code: roleSelectionKt,
  },
  {
    id: 'customize_profile',
    name: 'CustomizeProfileScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/CustomizeProfileScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'customize_profile',
    code: customizeProfileKt,
  },
  {
    id: 'vehicle_profile',
    name: 'VehicleProfileScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/VehicleProfileScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'vehicle_profile',
    code: vehicleProfileKt,
  },
  {
    id: 'tour_leader',
    name: 'TourLeaderScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/TourLeaderScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'tour_leader',
    code: tourLeaderKt,
  },
  {
    id: 'join_tour',
    name: 'JoinTourScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/JoinTourScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'join_tour',
    code: joinTourKt,
  },
  {
    id: 'live_map',
    name: 'LiveTrackingMapScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/LiveTrackingMapScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'live_map',
    code: liveTrackingMapKt,
  },
  {
    id: 'trip_history',
    name: 'TripHistoryScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/TripHistoryScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'trip_history',
    code: tripHistoryKt,
  },
  {
    id: 'trip_detail',
    name: 'TripDetailScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/TripDetailScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'trip_detail',
    code: tripDetailKt,
  },
  {
    id: 'trip_card_renderer',
    name: 'TripSummaryCardRenderer.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/components/TripSummaryCardRenderer.kt',
    category: 'Layar Compose',
    linkedRoute: 'trip_detail',
    code: tripSummaryCardRendererKt,
  },
  {
    id: 'manasik_guide',
    name: 'ManasikGuideScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/ManasikGuideScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'manasik_guide',
    code: manasikGuideKt,
  },
  {
    id: 'ai_assistant',
    name: 'ManasikChatbotScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/ManasikChatbotScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'ai_assistant',
    code: manasikChatbotKt,
  },
  {
    id: 'family_monitor',
    name: 'FamilyMonitorScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/FamilyMonitorScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'family_monitor',
    code: familyMonitorKt,
  },
  {
    id: 'about_app',
    name: 'AboutAppScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/AboutAppScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'about_app',
    code: aboutAppKt,
  },
  {
    id: 'admin_backend',
    name: 'AdminBackendScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/AdminBackendScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'admin_backend',
    code: adminBackendKt,
  },
  {
    id: 'admin_travel_backend',
    name: 'AdminTravelBackendScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/AdminTravelBackendScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'admin_travel_backend',
    code: adminTravelBackendKt,
  },
  {
    id: 'safar_store',
    name: 'SafarStoreScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/SafarStoreScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'toko_safar',
    code: safarStoreKt,
  },
  {
    id: 'admin_store_panel',
    name: 'AdminStoreBackendPanel.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/components/AdminStoreBackendPanel.kt',
    category: 'Layar Compose',
    linkedRoute: 'admin_backend',
    code: adminStoreBackendPanelKt,
  },
  {
    id: 'umrah_booking',
    name: 'UmrahBookingScreen.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/screens/UmrahBookingScreen.kt',
    category: 'Layar Compose',
    linkedRoute: 'umrah_booking',
    code: umrahBookingKt,
  },
  {
    id: 'admin_umrah_panel',
    name: 'AdminUmrahBackendPanel.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/components/AdminUmrahBackendPanel.kt',
    category: 'Layar Compose',
    linkedRoute: 'admin_backend',
    code: adminUmrahBackendPanelKt,
  },
  {
    id: 'convoy_avatar',
    name: 'ConvoyAvatar.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/components/ConvoyAvatar.kt',
    category: 'Layar Compose',
    code: convoyAvatarKt,
  },
  {
    id: 'tomtom_convoy_map',
    name: 'TomTomConvoyMap.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/components/TomTomConvoyMap.kt',
    category: 'Layar Compose',
    linkedRoute: 'live_map',
    code: tomTomConvoyMapKt,
  },
  {
    id: 'touring_atmosphere',
    name: 'TouringAtmosphereBackground.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/components/TouringAtmosphereBackground.kt',
    category: 'Layar Compose',
    linkedRoute: 'role_selection',
    code: touringAtmosphereKt,
  },
  {
    id: 'alert_notification_overlays',
    name: 'AlertNotificationOverlays.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/components/AlertNotificationOverlays.kt',
    category: 'Layar Compose',
    code: alertNotificationOverlaysKt,
  },
  {
    id: 'subscription_plans_dialog',
    name: 'SubscriptionPlansDialog.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/components/SubscriptionPlansDialog.kt',
    category: 'Layar Compose',
    code: subscriptionPlansDialogKt,
  },
  {
    id: 'room_qr_components',
    name: 'RoomQrComponents.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/components/RoomQrComponents.kt',
    category: 'Layar Compose',
    linkedRoute: 'join_tour',
    code: roomQrComponentsKt,
  },
  {
    id: 'nav_graph',
    name: 'ConvoyNavGraph.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/navigation/ConvoyNavGraph.kt',
    category: 'Navigasi & State',
    code: navGraphKt,
  },
  {
    id: 'viewmodel',
    name: 'ConvoyViewModel.kt',
    path: 'app/src/main/java/com/konvoiku/touring/viewmodel/ConvoyViewModel.kt',
    category: 'Navigasi & State',
    code: viewModelKt,
  },
  {
    id: 'viewmodel_admin_manasik_delegate',
    name: 'ConvoyAdminManasikDelegate.kt',
    path: 'app/src/main/java/com/konvoiku/touring/viewmodel/ConvoyAdminManasikDelegate.kt',
    category: 'Navigasi & State',
    code: convoyAdminManasikDelegateKt,
  },
  {
    id: 'viewmodel_store_umrah_delegate',
    name: 'ConvoyStoreUmrahDelegate.kt',
    path: 'app/src/main/java/com/konvoiku/touring/viewmodel/ConvoyStoreUmrahDelegate.kt',
    category: 'Navigasi & State',
    code: convoyStoreUmrahDelegateKt,
  },
  {
    id: 'models',
    name: 'ConvoyModels.kt',
    path: 'app/src/main/java/com/konvoiku/touring/model/ConvoyModels.kt',
    category: 'Navigasi & State',
    code: modelsKt,
  },
  {
    id: 'geo_utils',
    name: 'GeoUtils.kt',
    path: 'app/src/main/java/com/konvoiku/touring/util/GeoUtils.kt',
    category: 'Navigasi & State',
    code: geoUtilsKt,
  },
  {
    id: 'room_qr_utils',
    name: 'RoomQrUtils.kt',
    path: 'app/src/main/java/com/konvoiku/touring/util/RoomQrUtils.kt',
    category: 'Navigasi & State',
    code: roomQrUtilsKt,
  },
  {
    id: 'audio_priority_coordinator',
    name: 'AudioPriorityCoordinator.kt',
    path: 'app/src/main/java/com/konvoiku/touring/util/AudioPriorityCoordinator.kt',
    category: 'Navigasi & State',
    code: audioPriorityCoordinatorKt,
  },
  {
    id: 'timezone_clock_utils',
    name: 'TimezoneClockUtils.kt',
    path: 'app/src/main/java/com/konvoiku/touring/util/TimezoneClockUtils.kt',
    category: 'Navigasi & State',
    code: timezoneClockUtilsKt,
  },
  {
    id: 'gps_tracker',
    name: 'GpsLocationTracker.kt',
    path: 'app/src/main/java/com/konvoiku/touring/location/GpsLocationTracker.kt',
    category: 'Navigasi & State',
    code: gpsLocationTrackerKt,
  },
  {
    id: 'safar_background_service',
    name: 'SafarBackgroundService.kt',
    path: 'app/src/main/java/com/konvoiku/touring/location/SafarBackgroundService.kt',
    category: 'Navigasi & State',
    code: safarBackgroundServiceKt,
  },
  {
    id: 'firestore_repo',
    name: 'FirestoreConvoyRepository.kt',
    path: 'app/src/main/java/com/konvoiku/touring/data/FirestoreConvoyRepository.kt',
    category: 'Navigasi & State',
    code: firestoreConvoyRepositoryKt,
  },
  {
    id: 'firestore_store_umrah_delegate',
    name: 'FirestoreStoreUmrahDelegate.kt',
    path: 'app/src/main/java/com/konvoiku/touring/data/FirestoreStoreUmrahDelegate.kt',
    category: 'Navigasi & State',
    code: firestoreStoreUmrahDelegateKt,
  },
  {
    id: 'live_radio_client',
    name: 'LiveRadioClient.kt',
    path: 'app/src/main/java/com/konvoiku/touring/data/LiveRadioClient.kt',
    category: 'Navigasi & State',
    code: liveRadioClientKt,
  },
  {
    id: 'local_browser_google_auth_server',
    name: 'LocalBrowserGoogleAuthServer.kt',
    path: 'app/src/main/java/com/konvoiku/touring/data/LocalBrowserGoogleAuthServer.kt',
    category: 'Navigasi & State',
    code: localBrowserGoogleAuthServerKt,
  },
  {
    id: 'tomtom_api_service',
    name: 'TomTomApiService.kt',
    path: 'app/src/main/java/com/konvoiku/touring/data/TomTomApiService.kt',
    category: 'Navigasi & State',
    code: tomTomApiServiceKt,
  },
  {
    id: 'manasik_guide_data',
    name: 'ManasikGuideData.kt',
    path: 'app/src/main/java/com/konvoiku/touring/data/ManasikGuideData.kt',
    category: 'Navigasi & State',
    linkedRoute: 'manasik_guide',
    code: manasikGuideDataKt,
  },
  {
    id: 'prayer_library_data',
    name: 'PrayerLibraryData.kt',
    path: 'app/src/main/java/com/konvoiku/touring/data/PrayerLibraryData.kt',
    category: 'Navigasi & State',
    linkedRoute: 'manasik_guide',
    code: prayerLibraryDataKt,
  },
  {
    id: 'theme',
    name: 'Theme.kt',
    path: 'app/src/main/java/com/konvoiku/touring/ui/theme/Theme.kt',
    category: 'Tema & Konfigurasi',
    code: themeKt,
  },
  {
    id: 'main_activity',
    name: 'MainActivity.kt',
    path: 'app/src/main/java/com/konvoiku/touring/MainActivity.kt',
    category: 'Tema & Konfigurasi',
    code: mainActivityKt,
  },
  {
    id: 'settings_gradle',
    name: 'settings.gradle.kts',
    path: 'settings.gradle.kts',
    category: 'Tema & Konfigurasi',
    code: settingsGradleKts,
  },
  {
    id: 'root_build_gradle',
    name: 'build.gradle.kts',
    path: 'build.gradle.kts',
    category: 'Tema & Konfigurasi',
    code: rootBuildGradleKts,
  },
  {
    id: 'libs_versions',
    name: 'libs.versions.toml',
    path: 'gradle/libs.versions.toml',
    category: 'Tema & Konfigurasi',
    code: libsVersionsToml,
  },
  {
    id: 'gradle_properties',
    name: 'gradle.properties',
    path: 'gradle.properties',
    category: 'Tema & Konfigurasi',
    code: gradleProperties,
  },
  {
    id: 'gradle_wrapper',
    name: 'gradle-wrapper.properties',
    path: 'gradle/wrapper/gradle-wrapper.properties',
    category: 'Tema & Konfigurasi',
    code: gradleWrapperProperties,
  },
  {
    id: 'gradlew_sh',
    name: 'gradlew',
    path: 'gradlew',
    category: 'Tema & Konfigurasi',
    code: gradlewScript,
  },
  {
    id: 'gradlew_bat',
    name: 'gradlew.bat',
    path: 'gradlew.bat',
    category: 'Tema & Konfigurasi',
    code: gradlewBatScript,
  },
  {
    id: 'build_gradle',
    name: 'app/build.gradle.kts',
    path: 'app/build.gradle.kts',
    category: 'Tema & Konfigurasi',
    code: appBuildGradleKts,
  },
  {
    id: 'proguard_rules',
    name: 'proguard-rules.pro',
    path: 'app/proguard-rules.pro',
    category: 'Tema & Konfigurasi',
    code: proguardRulesPro,
  },
  {
    id: 'manifest',
    name: 'AndroidManifest.xml',
    path: 'app/src/main/AndroidManifest.xml',
    category: 'Tema & Konfigurasi',
    code: manifestXml,
  },
  {
    id: 'strings_xml',
    name: 'res/values/strings.xml',
    path: 'app/src/main/res/values/strings.xml',
    category: 'Tema & Konfigurasi',
    code: stringsXml,
  },
  {
    id: 'themes_xml',
    name: 'res/values/themes.xml',
    path: 'app/src/main/res/values/themes.xml',
    category: 'Tema & Konfigurasi',
    code: themesXml,
  },
  {
    id: 'file_paths',
    name: 'res/xml/file_paths.xml',
    path: 'app/src/main/res/xml/file_paths.xml',
    category: 'Tema & Konfigurasi',
    code: filePathsXml,
  },
];
