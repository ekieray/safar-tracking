import {
  ConnectionStatus,
  ConvoyRouteConfig,
  DestinationPreset,
  MemberConditionStatus,
  ScreenRoute,
  TripHistoryRecord,
  VehicleProfile,
  VehicleType,
} from '../types/convoy';
import { downsampleRoutePoints } from '../utils/geo';

export const INITIAL_PROFILE: VehicleProfile = {
  fullName: '',
  email: '',
  authProvider: 'local',
  clubName: '',
  homeCity: '',
  bio: '',
  instagramHandle: '',
  vehicleType: 'MOBIL',
  vehicleDetail: '',
  licensePlate: '',
  passportNumber: '',
  emergencyContact: '',
  avatarPreset: 'HELMET_TOURING',
};

export const DESTINATION_PRESETS: DestinationPreset[] = [
  {
    name: "Masjidil Haram (Ka'bah)",
    endPoint: { xFraction: 0.86, yFraction: 0.14, latitude: 21.4225, longitude: 39.8262 },
    totalMeters: 1200,
  },
  {
    name: 'Jabal Rahmah · Arafah',
    endPoint: { xFraction: 0.78, yFraction: 0.22, latitude: 21.3549, longitude: 39.9841 },
    totalMeters: 22500,
  },
  {
    name: 'Jabal Nur · Gua Hira',
    endPoint: { xFraction: 0.24, yFraction: 0.18, latitude: 21.4575, longitude: 39.8594 },
    totalMeters: 7200,
  },
  {
    name: 'Masjid Nabawi · Madinah',
    endPoint: { xFraction: 0.88, yFraction: 0.44, latitude: 24.4672, longitude: 39.6112 },
    totalMeters: 440000,
  },
];

export const INITIAL_ROUTE_CONFIG: ConvoyRouteConfig = {
  originName: 'Hotel Area Ajyad Makkah',
  originAddress: 'Ajyad Street, Area Masjidil Haram · 21.4180, 39.8275',
  originLockedByLeader: false,
  destinationName: "Masjidil Haram (Ka'bah)",
  destinationAddress: 'Al Haram, Makkah 24231 · 21.4225, 39.8262',
  destinationStops: [
    {
      id: 'stop-default-1',
      name: "Masjidil Haram (Ka'bah)",
      address: 'Al Haram, Makkah 24231 · 21.4225, 39.8262',
      latitude: 21.4225,
      longitude: 39.8262,
    },
  ],
  routePreference: 'fastest',
  waypoints: [
    { xFraction: 0.14, yFraction: 0.86, latitude: 21.418, longitude: 39.8275 },
    { xFraction: 0.32, yFraction: 0.65, latitude: 21.4192, longitude: 39.8272 },
    { xFraction: 0.55, yFraction: 0.48, latitude: 21.4204, longitude: 39.8269 },
    { xFraction: 0.72, yFraction: 0.3, latitude: 21.4215, longitude: 39.8265 },
    { xFraction: 0.86, yFraction: 0.14, latitude: 21.4225, longitude: 39.8262 },
  ],
  routeInstructions: [],
  checkpoints: [],
  totalRouteMeters: 1200,
  offRouteToleranceMeters: 75,
  maxStragglerDistanceMeters: 1000,
  soundAlertEnabled: true,
};

export interface SimTemplate {
  fullName: string;
  vehicleType: VehicleType;
  vehicleDetail: string;
  licensePlate: string;
  emergencyContact: string;
  connectionStatus: ConnectionStatus;
  conditionStatus: MemberConditionStatus;
  lastLocationText: string;
  baseProgress: number;
  baseSpeed: number;
  avatarPreset: VehicleProfile['avatarPreset'];
}

export const DEFAULT_CONVOY_TEMPLATES: SimTemplate[] = [
  {
    fullName: 'Ust. H. Ahmad Fauzi',
    vehicleType: 'MOBIL',
    vehicleDetail: 'Bus Rombongan 01',
    licensePlate: 'JKT-01 / KMR 402',
    emergencyContact: '0812-3301-7712',
    connectionStatus: 'CONNECTED',
    conditionStatus: 'AMAN',
    lastLocationText: 'Gerbang King Abdul Aziz',
    baseProgress: 0.68,
    baseSpeed: 18,
    avatarPreset: 'RIDER_CAPTAIN',
  },
  {
    fullName: 'Hj. Siti Aminah',
    vehicleType: 'MOTOR',
    vehicleDetail: 'Jalan Kaki · Sektor A',
    licensePlate: 'JKT-01 / KMR 405',
    emergencyContact: '0813-9012-4411',
    connectionStatus: 'CONNECTED',
    conditionStatus: 'AMAN',
    lastLocationText: 'Pelataran Masjidil Haram',
    baseProgress: 0.6,
    baseSpeed: 5,
    avatarPreset: 'HELMET_TOURING',
  },
  {
    fullName: 'Bpk. H. Rahmat',
    vehicleType: 'MOTOR',
    vehicleDetail: 'Jalan Kaki · Sektor B',
    licensePlate: 'JKT-01 / KMR 410',
    emergencyContact: '0857-2201-8834',
    connectionStatus: 'WEAK_SIGNAL',
    conditionStatus: 'ISTIRAHAT',
    lastLocationText: 'Area Zamzam Tower',
    baseProgress: 0.54,
    baseSpeed: 4,
    avatarPreset: 'HELMET_SPORT',
  },
  {
    fullName: 'Ibu Nadia Kusuma',
    vehicleType: 'MOBIL',
    vehicleDetail: 'Bus Rombongan 02',
    licensePlate: 'JKT-02 / KMR 312',
    emergencyContact: '0811-3349-7720',
    connectionStatus: 'CONNECTED',
    conditionStatus: 'AMAN',
    lastLocationText: 'Terminal Syib Amir',
    baseProgress: 0.46,
    baseSpeed: 22,
    avatarPreset: 'PILOT_CLASSIC',
  },
];

export const DEFAULT_TRIP_HISTORY: TripHistoryRecord[] = [
  {
    id: 'trip-seed-1',
    roomId: 'UMR-7391',
    tourTitle: 'Safar Subuh Masjidil Haram',
    dateLabel: '08 Nov 2026',
    timeRangeLabel: '04:15 - 06:30',
    durationLabel: '2j 15m',
    durationMinutes: 135,
    distanceKm: 4.8,
    avgSpeedKmh: 18,
    maxSpeedKmh: 36,
    userRole: 'TOUR_LEADER',
    destinationName: "Masjidil Haram (Ka'bah)",
    destinationAddress: 'Al Haram, Makkah 24231 · 21.4225, 39.8262',
    waypoints: downsampleRoutePoints(
      [
        { lat: 21.4152, lng: 39.8286 },
        { lat: 21.4161, lng: 39.8282 },
        { lat: 21.417, lng: 39.8278 },
        { lat: 21.418, lng: 39.8275 },
        { lat: 21.4189, lng: 39.8273 },
        { lat: 21.4198, lng: 39.827 },
        { lat: 21.4207, lng: 39.8267 },
        { lat: 21.4216, lng: 39.8264 },
        { lat: 21.4225, lng: 39.8262 },
      ],
      60
    ),
    visitedCheckpoints: [
      {
        id: 'cp-s1',
        name: 'Pos Kumpul Gerbang Ajyad',
        arrivedAtLabel: '04:40',
        xFraction: 0.36,
        yFraction: 0.62,
        latitude: 21.418,
        longitude: 39.8275,
      },
      {
        id: 'cp-s2',
        name: 'Pelataran Bab Al-Malik Abdul Aziz',
        arrivedAtLabel: '05:15',
        xFraction: 0.66,
        yFraction: 0.36,
        latitude: 21.4207,
        longitude: 39.8267,
      },
    ],
    participants: [
      {
        id: 'p1',
        fullName: 'Anda (Mutawwif)',
        vehicleType: 'MOBIL',
        vehicleDetail: 'Bus Rombongan 01',
        licensePlate: 'JKT-01 / KMR 402',
        role: 'TOUR_LEADER',
        avatarPreset: 'RIDER_CAPTAIN',
      },
      {
        id: 'p2',
        fullName: 'Hj. Siti Aminah',
        vehicleType: 'MOTOR',
        vehicleDetail: 'Jalan Kaki · Sektor A',
        licensePlate: 'JKT-01 / KMR 405',
        role: 'MEMBER',
        isSweeper: true,
        avatarPreset: 'HELMET_TOURING',
      },
      {
        id: 'p3',
        fullName: 'Bpk. H. Rahmat',
        vehicleType: 'MOTOR',
        vehicleDetail: 'Jalan Kaki · Sektor B',
        licensePlate: 'JKT-01 / KMR 410',
        role: 'MEMBER',
        avatarPreset: 'HELMET_SPORT',
      },
      {
        id: 'p4',
        fullName: 'Ibu Nadia Kusuma',
        vehicleType: 'MOBIL',
        vehicleDetail: 'Bus Rombongan 02',
        licensePlate: 'JKT-02 / KMR 312',
        role: 'MEMBER',
        avatarPreset: 'PILOT_CLASSIC',
      },
    ],
  },
  {
    id: 'trip-seed-2',
    roomId: 'UMR-4120',
    tourTitle: 'Ziarah Kota Makkah & Arafah',
    dateLabel: '01 Nov 2026',
    timeRangeLabel: '07:00 - 10:20',
    durationLabel: '3j 20m',
    durationMinutes: 200,
    distanceKm: 24.6,
    avgSpeedKmh: 44,
    maxSpeedKmh: 72,
    userRole: 'MEMBER',
    destinationName: 'Jabal Rahmah · Arafah',
    destinationAddress: 'Arafah, Makkah · 21.3549, 39.9841',
    waypoints: downsampleRoutePoints(
      [
        { lat: 21.418, lng: 39.8275 },
        { lat: 21.414, lng: 39.852 },
        { lat: 21.411, lng: 39.882 },
        { lat: 21.402, lng: 39.914 },
        { lat: 21.388, lng: 39.941 },
        { lat: 21.372, lng: 39.964 },
        { lat: 21.3549, lng: 39.9841 },
      ],
      60
    ),
    visitedCheckpoints: [
      {
        id: 'cp-s3',
        name: "Masjid Tan'im (Miqat)",
        arrivedAtLabel: '08:05',
        xFraction: 0.38,
        yFraction: 0.68,
        latitude: 21.411,
        longitude: 39.882,
      },
      {
        id: 'cp-s4',
        name: 'Pos Kumpul Mina & Muzdalifah',
        arrivedAtLabel: '09:10',
        xFraction: 0.52,
        yFraction: 0.44,
        latitude: 21.388,
        longitude: 39.941,
      },
    ],
    participants: [
      {
        id: 'p5',
        fullName: 'Ust. H. Ahmad Fauzi',
        vehicleType: 'MOBIL',
        vehicleDetail: 'Bus Rombongan 01',
        licensePlate: 'JKT-01 / KMR 402',
        role: 'TOUR_LEADER',
        avatarPreset: 'RALLY_PRO',
      },
      {
        id: 'p6',
        fullName: 'Anda',
        vehicleType: 'MOTOR',
        vehicleDetail: 'Jalan Kaki · Sektor A',
        licensePlate: 'JKT-01 / KMR 408',
        role: 'MEMBER',
        avatarPreset: 'HELMET_TOURING',
      },
      {
        id: 'p7',
        fullName: 'Hj. Siti Aminah',
        vehicleType: 'MOTOR',
        vehicleDetail: 'Jalan Kaki · Sektor B',
        licensePlate: 'JKT-01 / KMR 405',
        role: 'MEMBER',
        isSweeper: true,
        avatarPreset: 'HELMET_SPORT',
      },
    ],
  },
];

export const ROUTE_STEPS: Array<{ route: ScreenRoute; label: string }> = [
  { route: 'login', label: '0. Masuk' },
  { route: 'role_selection', label: '1. Beranda' },
  { route: 'toko_safar', label: 'Toko' },
  { route: 'manasik_guide', label: 'Manasik' },
  { route: 'tour_leader', label: 'Mutawwif' },
  { route: 'join_tour', label: 'Gabung' },
  { route: 'live_map', label: 'Peta Live' },
  { route: 'ai_assistant', label: 'Tanya AI' },
  { route: 'trip_history', label: 'Riwayat' },
  { route: 'customize_profile', label: 'Profil' },
  { route: 'vehicle_profile', label: 'Identitas' },
];
