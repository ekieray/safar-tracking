import {
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocFromServer,
  getDocs,
  increment,
  limit,
  onSnapshot,
  query,
  runTransaction,
  serverTimestamp,
  setDoc,
  updateDoc,
  where,
  writeBatch,
} from 'firebase/firestore';
import {
  auth,
  db,
  handleFirestoreError,
  OperationType,
} from '../../firebase';
import {
  AvatarPreset,
  ChatMessageType,
  ConnectionStatus,
  ConvoyMember,
  ConvoyRouteConfig,
  DestinationStop,
  MemberConditionStatus,
  PlanTier,
  RestCheckpoint,
  RoomActivityItem,
  RoomActivityMemberProgress,
  RoomMessage,
  RouteInstruction,
  RoutePoint,
  RoutePreference,
  SosEmergencyState,
  TourRoom,
  UserRole,
  UserSubscription,
  VehicleProfile,
  VehicleType,
} from '../../types/convoy';
import {
  FREE_ROOM_DURATION_MS,
  getCurrentUtcMonthKey,
  getPlanEntitlements,
  resolveEffectivePlanTier,
} from '../../data/subscriptionPlans';
import {
  compactInstructionsForSync,
  decodePolyline,
  downsampleRoutePoints,
  encodePolyline,
} from '../../utils/geo';
import { addSyncedRoomActivity } from './syncManasikService';
import {
  checkCallerHasConvoyMonitorPrivilege,
  checkCallerHasFullAdminPrivilege,
  mapDocToUserSubscription,
  parseActivityCompletedRecords,
  randomAlphabetString,
  ROOM_PASSWORD_ALPHABET,
  sanitizeCompletedActivityIds,
  toClockLabel,
  toMillis,
} from './syncShared';

export interface SyncedRoomSnapshot {
  room: Omit<TourRoom, 'members'> & { leaderUid: string; status: 'ACTIVE' | 'FINISHED' };
  routeConfig: ConvoyRouteConfig;
  sosState: SosEmergencyState;
}

function sanitizeDestinationStops(
  stops?: DestinationStop[]
): Array<{
  id: string;
  name: string;
  address: string;
  latitude: number;
  longitude: number;
}> {
  if (!Array.isArray(stops) || stops.length === 0) return [];
  return stops
    .filter(
      (s) =>
        s &&
        Number.isFinite(s.latitude) &&
        Number.isFinite(s.longitude)
    )
    .slice(0, 12)
    .map((s, idx) => ({
      id: (String(s.id || `stop-${idx + 1}`).replace(/[^a-zA-Z0-9_-]/g, '') || `stop-${idx + 1}`).slice(0, 64),
      name: (String(s.name || `Titik Tujuan ${idx + 1}`).trim() || `Titik Tujuan ${idx + 1}`).slice(0, 120),
      address: String(s.address || `${s.latitude.toFixed(4)}, ${s.longitude.toFixed(4)}`).slice(0, 240),
      latitude: Math.max(-90, Math.min(90, Number(s.latitude))),
      longitude: Math.max(-180, Math.min(180, Number(s.longitude))),
    }));
}

export function generateRandomRoomPassword(length = 6): string {
  const safeLen = Math.max(4, Math.min(16, Math.round(length)));
  return randomAlphabetString(ROOM_PASSWORD_ALPHABET, safeLen);
}

async function computeRoomPasswordHash(rawPassword: string): Promise<string> {
  const clean = rawPassword.trim().slice(0, 32);
  if (!clean) return '';
  const bytes = new TextEncoder().encode(clean);
  if (typeof globalThis !== 'undefined' && globalThis.crypto?.subtle) {
    const digest = await globalThis.crypto.subtle.digest('SHA-256', bytes);
    return Array.from(new Uint8Array(digest))
      .map((b) => b.toString(16).padStart(2, '0'))
      .join('');
  }
  throw new Error('Web Crypto SHA-256 tidak tersedia pada browser ini.');
}

function clampFiniteNumber(
  raw: unknown,
  min: number,
  max: number,
  fallback: number
): number {
  const num = typeof raw === 'number' ? raw : Number(raw);
  if (!Number.isFinite(num)) return fallback;
  return Math.max(min, Math.min(max, num));
}

function clampRoundedInt(
  raw: unknown,
  min: number,
  max: number,
  fallback: number
): number {
  return Math.round(clampFiniteNumber(raw, min, max, fallback));
}

export function buildCreateSyncedRoomPayloads(params: {
  roomId: string;
  roomTitle: string;
  normalizedPassword: string;
  passwordHash: string;
  leaderUid: string;
  routeConfig: ConvoyRouteConfig;
  initialLat: number;
  initialLng: number;
  effectiveTier: PlanTier;
  maxMembersPerRoom: number;
  maxDestinationStops: number;
  expiresAtMs: number;
  currentRoomsCreated: number;
  monthKey: string;
}) {
  const {
    roomId,
    roomTitle,
    normalizedPassword,
    passwordHash,
    leaderUid,
    routeConfig,
    initialLat,
    initialLng,
    effectiveTier,
    maxMembersPerRoom,
    maxDestinationStops,
    expiresAtMs,
    currentRoomsCreated,
    monthKey,
  } = params;

  const safeRoomId = roomId.trim().slice(0, 32);
  const safeLeaderUid = leaderUid.trim().slice(0, 128);
  const safeInitialLat = clampFiniteNumber(initialLat, -90, 90, 21.418);
  const safeInitialLng = clampFiniteNumber(initialLng, -180, 180, 39.8275);

  const validWaypoints = (Array.isArray(routeConfig.waypoints) ? routeConfig.waypoints : [])
    .filter((w) => w && Number.isFinite(w.latitude) && Number.isFinite(w.longitude))
    .map((w) => ({
      lat: clampFiniteNumber(w.latitude, -90, 90, safeInitialLat),
      lng: clampFiniteNumber(w.longitude, -180, 180, safeInitialLng),
    }));

  const origin = validWaypoints[0] ?? { lat: safeInitialLat, lng: safeInitialLng };
  const dest = validWaypoints[validWaypoints.length - 1] ?? {
    lat: 21.4225,
    lng: 39.8262,
  };
  const encodedPolyline = encodePolyline(validWaypoints).slice(0, 16000);

  const routePreference: RoutePreference =
    routeConfig.routePreference === 'shortest' || routeConfig.routePreference === 'no_toll'
      ? routeConfig.routePreference
      : 'fastest';
  const routeInstructions = compactInstructionsForSync(routeConfig.routeInstructions, 50);
  const safeStopCap = clampRoundedInt(maxDestinationStops, 1, 12, 1);
  const destinationStops = sanitizeDestinationStops(routeConfig.destinationStops).slice(
    0,
    safeStopCap
  );

  const safeMaxMembers = clampRoundedInt(maxMembersPerRoom, 1, 500, 5);
  const safeExpiresAtMs = clampRoundedInt(expiresAtMs, 0, Number.MAX_SAFE_INTEGER, 0);
  const safePassword = normalizedPassword.trim().slice(0, 32);
  const safePasswordHash = /^[a-f0-9]{64}$/.test(passwordHash) ? passwordHash : '';

  const estimatedDurationMillis = clampRoundedInt(
    routeConfig.estimatedDurationMillis,
    0,
    604800000,
    0
  );

  const roomPayload = {
    roomId: safeRoomId,
    roomTitle: (String(roomTitle || '').trim() || 'Rombongan Umroh').slice(0, 100),
    ...(safePassword.length > 0 ? { roomPassword: safePassword } : {}),
    leaderUid: safeLeaderUid,
    destinationName: (String(routeConfig.destinationName || '').trim() || 'Titik Tujuan').slice(
      0,
      120
    ),
    destinationAddress: (
      String(routeConfig.destinationAddress || '').trim() ||
      `${dest.lat.toFixed(4)}, ${dest.lng.toFixed(4)}`
    ).slice(0, 240),
    ...(destinationStops.length > 0 ? { destinationStops } : {}),
    destLat: dest.lat,
    destLng: dest.lng,
    originName: (String(routeConfig.originName || '').trim() || 'Titik Keberangkatan').slice(
      0,
      120
    ),
    originAddress: (
      String(routeConfig.originAddress || '').trim() ||
      `${origin.lat.toFixed(4)}, ${origin.lng.toFixed(4)}`
    ).slice(0, 240),
    originLat: origin.lat,
    originLng: origin.lng,
    encodedPolyline,
    routePreference,
    ...(routeInstructions.length > 0 ? { routeInstructions } : {}),
    totalRouteMeters: clampRoundedInt(routeConfig.totalRouteMeters, 100, 5000000, 1200),
    ...(estimatedDurationMillis > 0 ? { estimatedDurationMillis } : {}),
    offRouteToleranceMeters: clampRoundedInt(
      routeConfig.offRouteToleranceMeters,
      10,
      5000,
      75
    ),
    maxStragglerDistanceMeters: clampRoundedInt(
      routeConfig.maxStragglerDistanceMeters,
      100,
      50000,
      1000
    ),
    soundAlertEnabled: Boolean(routeConfig.soundAlertEnabled),
    status: 'ACTIVE' as const,
    ownerPlanTier: effectiveTier,
    maxMembersAllowed: safeMaxMembers,
    memberCount: 1,
    expiresAtMs: safeExpiresAtMs,
    sosActive: false,
    sosSenderUid: '',
    sosSenderName: '',
    sosSenderVehicle: '',
    sosLat: 0,
    sosLng: 0,
    sosLocationText: '',
    sosTriggeredAtLabel: '',
  };

  const roomJoinMetaPayload = {
    roomId: safeRoomId,
    leaderUid: safeLeaderUid,
    status: 'ACTIVE' as const,
    ownerPlanTier: effectiveTier,
    maxMembersAllowed: safeMaxMembers,
    expiresAtMs: safeExpiresAtMs,
    requiresPassword: safePassword.length > 0,
    passwordHash: safePasswordHash,
  };

  const usagePayload = {
    uid: safeLeaderUid,
    monthKey: monthKey.slice(0, 7),
    roomsCreatedCount: clampRoundedInt(currentRoomsCreated + 1, 1, 10000, 1),
    lastRoomId: safeRoomId,
  };

  return {
    roomPayload,
    roomJoinMetaPayload,
    usagePayload,
    safeInitialLat,
    safeInitialLng,
  };
}

const CONVOY_ROOM_REQUIRED_NON_TS_KEYS = [
  'roomId',
  'roomTitle',
  'leaderUid',
  'destinationName',
  'destinationAddress',
  'destLat',
  'destLng',
  'originLat',
  'originLng',
  'encodedPolyline',
  'totalRouteMeters',
  'offRouteToleranceMeters',
  'maxStragglerDistanceMeters',
  'soundAlertEnabled',
  'status',
  'sosActive',
  'sosSenderUid',
  'sosSenderName',
  'sosSenderVehicle',
  'sosLat',
  'sosLng',
  'sosLocationText',
  'sosTriggeredAtLabel',
] as const;

const CONVOY_ROOM_ALLOWED_KEYS = new Set([
  'roomId',
  'roomTitle',
  'roomPassword',
  'leaderUid',
  'coMutawwifUids',
  'coLeaderUid',
  'actingLeaderUid',
  'leaderTroubleActive',
  'leaderTroubleReason',
  'destinationName',
  'destinationAddress',
  'destinationStops',
  'destLat',
  'destLng',
  'originName',
  'originAddress',
  'originLat',
  'originLng',
  'encodedPolyline',
  'routePreference',
  'routeInstructions',
  'totalRouteMeters',
  'estimatedDurationMillis',
  'offRouteToleranceMeters',
  'maxStragglerDistanceMeters',
  'soundAlertEnabled',
  'status',
  'sosActive',
  'sosSenderUid',
  'sosSenderName',
  'sosSenderVehicle',
  'sosLat',
  'sosLng',
  'sosLocationText',
  'sosTriggeredAtLabel',
  'priorityBroadcastActive',
  'priorityBroadcastId',
  'priorityBroadcastTitle',
  'priorityBroadcastMessage',
  'priorityBroadcastSenderName',
  'priorityBroadcastAtLabel',
  'ownerPlanTier',
  'maxMembersAllowed',
  'memberCount',
  'expiresAtMs',
  'createdAt',
  'updatedAt',
]);

export function findFailingRoomCreatePredicates(
  payload: Record<string, unknown>,
  roomId: string,
  authUid: string
): string[] {
  const failures: string[] = [];
  if (!/^[A-Za-z0-9_-]{4,32}$/.test(roomId)) failures.push('roomId_format');
  if (payload.roomId !== roomId) failures.push('roomId_eq');
  for (const key of CONVOY_ROOM_REQUIRED_NON_TS_KEYS) {
    if (!(key in payload)) failures.push(`missing_${key}`);
  }
  for (const key of Object.keys(payload)) {
    if (!CONVOY_ROOM_ALLOWED_KEYS.has(key)) failures.push(`extra_${key}`);
  }
  if (typeof payload.roomTitle !== 'string' || payload.roomTitle.length < 1 || payload.roomTitle.length > 100) {
    failures.push('roomTitle');
  }
  if ('roomPassword' in payload && (typeof payload.roomPassword !== 'string' || payload.roomPassword.length > 32)) {
    failures.push('roomPassword');
  }
  if (typeof payload.leaderUid !== 'string' || payload.leaderUid.length < 1 || payload.leaderUid.length > 128) {
    failures.push('leaderUid_len');
  }
  if (authUid && payload.leaderUid !== authUid) {
    failures.push('leaderUid_auth');
  }
  if ('coMutawwifUids' in payload) {
    const co = payload.coMutawwifUids;
    if (
      !Array.isArray(co) ||
      co.length > 5 ||
      (co.length > 0 && (typeof co[0] !== 'string' || co[0].length < 1 || co[0].length > 128))
    ) {
      failures.push('coMutawwifUids');
    }
  }
  if ('coLeaderUid' in payload && (typeof payload.coLeaderUid !== 'string' || payload.coLeaderUid.length > 128)) {
    failures.push('coLeaderUid');
  }
  if (
    'actingLeaderUid' in payload &&
    (typeof payload.actingLeaderUid !== 'string' ||
      payload.actingLeaderUid.length > 128 ||
      (payload.actingLeaderUid !== '' && authUid && payload.actingLeaderUid !== authUid))
  ) {
    failures.push('actingLeaderUid');
  }
  if ('leaderTroubleActive' in payload && typeof payload.leaderTroubleActive !== 'boolean') {
    failures.push('leaderTroubleActive');
  }
  if ('leaderTroubleReason' in payload && (typeof payload.leaderTroubleReason !== 'string' || payload.leaderTroubleReason.length > 200)) {
    failures.push('leaderTroubleReason');
  }
  if (typeof payload.destinationName !== 'string' || payload.destinationName.length < 1 || payload.destinationName.length > 120) {
    failures.push('destinationName');
  }
  if (typeof payload.destinationAddress !== 'string' || payload.destinationAddress.length > 240) {
    failures.push('destinationAddress');
  }
  if ('destinationStops' in payload) {
    const stops = payload.destinationStops;
    if (!Array.isArray(stops) || stops.length > 12) {
      failures.push('destinationStops_list');
    } else if (stops.length > 0) {
      const s0 = stops[0] as Record<string, unknown> | null;
      if (!s0 || typeof s0 !== 'object' || Array.isArray(s0)) {
        failures.push('destinationStops[0]_map');
      } else {
        if (typeof s0.id !== 'string' || s0.id.length < 1 || s0.id.length > 64) failures.push('stop0_id');
        if (typeof s0.name !== 'string' || s0.name.length < 1 || s0.name.length > 120) failures.push('stop0_name');
        if (typeof s0.address !== 'string' || s0.address.length > 240) failures.push('stop0_address');
        if (typeof s0.latitude !== 'number' || !Number.isFinite(s0.latitude)) failures.push('stop0_lat');
        if (typeof s0.longitude !== 'number' || !Number.isFinite(s0.longitude)) failures.push('stop0_lng');
      }
    }
  }
  if ('originName' in payload && (typeof payload.originName !== 'string' || payload.originName.length > 120)) {
    failures.push('originName');
  }
  if ('originAddress' in payload && (typeof payload.originAddress !== 'string' || payload.originAddress.length > 240)) {
    failures.push('originAddress');
  }
  if (typeof payload.encodedPolyline !== 'string' || payload.encodedPolyline.length > 16384) {
    failures.push('encodedPolyline');
  }
  if (
    'routePreference' in payload &&
    payload.routePreference !== 'fastest' &&
    payload.routePreference !== 'shortest' &&
    payload.routePreference !== 'no_toll'
  ) {
    failures.push('routePreference');
  }
  if ('routeInstructions' in payload && (!Array.isArray(payload.routeInstructions) || payload.routeInstructions.length > 60)) {
    failures.push('routeInstructions');
  }
  if (
    'estimatedDurationMillis' in payload &&
    (typeof payload.estimatedDurationMillis !== 'number' ||
      !Number.isFinite(payload.estimatedDurationMillis) ||
      payload.estimatedDurationMillis < 0 ||
      payload.estimatedDurationMillis > 604800000)
  ) {
    failures.push('estimatedDurationMillis');
  }
  if (typeof payload.soundAlertEnabled !== 'boolean') failures.push('soundAlertEnabled');
  if (payload.status !== 'ACTIVE') failures.push('status');
  if (typeof payload.sosActive !== 'boolean') failures.push('sosActive');
  if (typeof payload.sosSenderUid !== 'string' || payload.sosSenderUid.length > 128) failures.push('sosSenderUid');
  if (typeof payload.sosSenderName !== 'string' || payload.sosSenderName.length > 80) failures.push('sosSenderName');
  if (typeof payload.sosSenderVehicle !== 'string' || payload.sosSenderVehicle.length > 80) failures.push('sosSenderVehicle');
  if (typeof payload.sosLocationText !== 'string' || payload.sosLocationText.length > 160) failures.push('sosLocationText');
  if (typeof payload.sosTriggeredAtLabel !== 'string' || payload.sosTriggeredAtLabel.length > 32) failures.push('sosTriggeredAtLabel');
  if (
    'ownerPlanTier' in payload &&
    payload.ownerPlanTier !== 'FREE' &&
    payload.ownerPlanTier !== 'MONTHLY' &&
    payload.ownerPlanTier !== 'ANNUAL'
  ) {
    failures.push('ownerPlanTier');
  }
  if (payload.memberCount !== 1) failures.push('memberCount');
  if (typeof payload.maxMembersAllowed !== 'number' || payload.maxMembersAllowed < 1 || payload.maxMembersAllowed > 500) {
    failures.push('maxMembersAllowed');
  }
  if (typeof payload.expiresAtMs !== 'number' || !Number.isFinite(payload.expiresAtMs) || payload.expiresAtMs < 0) {
    failures.push('expiresAtMs');
  }
  if (
    typeof payload.destLat !== 'number' || !Number.isFinite(payload.destLat) ||
    typeof payload.destLng !== 'number' || !Number.isFinite(payload.destLng) ||
    typeof payload.originLat !== 'number' || !Number.isFinite(payload.originLat) ||
    typeof payload.originLng !== 'number' || !Number.isFinite(payload.originLng) ||
    typeof payload.totalRouteMeters !== 'number' || !Number.isFinite(payload.totalRouteMeters) ||
    typeof payload.offRouteToleranceMeters !== 'number' || !Number.isFinite(payload.offRouteToleranceMeters) ||
    typeof payload.maxStragglerDistanceMeters !== 'number' || !Number.isFinite(payload.maxStragglerDistanceMeters) ||
    typeof payload.sosLat !== 'number' || !Number.isFinite(payload.sosLat) ||
    typeof payload.sosLng !== 'number' || !Number.isFinite(payload.sosLng)
  ) {
    failures.push('numbers');
  }
  return failures;
}

export async function createSyncedRoom(params: {
  roomId: string;
  roomTitle: string;
  roomPassword?: string;
  leaderUid: string;
  profile: VehicleProfile;
  routeConfig: ConvoyRouteConfig;
  initialLat: number;
  initialLng: number;
  initialActivities?: RoomActivityItem[];
}): Promise<void> {
  const {
    roomId,
    roomTitle,
    roomPassword,
    leaderUid,
    profile,
    routeConfig,
    initialLat,
    initialLng,
    initialActivities,
  } = params;

  if (auth.currentUser) {
    try {
      await auth.currentUser.reload();
      await auth.currentUser.getIdToken(true);
    } catch {
      // ignore token reload hiccup and proceed with active session
    }
  }
  const isAdminUser = await checkCallerHasFullAdminPrivilege();
  let loadedSub: UserSubscription | null = null;
  if (!isAdminUser) {
    try {
      const subSnap = await getDoc(doc(db, 'subscriptions', leaderUid));
      if (subSnap.exists()) {
        loadedSub = mapDocToUserSubscription(leaderUid, subSnap.data());
      }
    } catch {
      loadedSub = null;
    }
  }

  const effectiveTier = resolveEffectivePlanTier(loadedSub, isAdminUser);
  const entitlements = getPlanEntitlements(effectiveTier);
  const monthKey = getCurrentUtcMonthKey();
  const usageId = `${leaderUid}_${monthKey}`;
  const usageRef = doc(db, 'room_creation_usage', usageId);

  let currentRoomsCreated = 0;
  try {
    let usageSnap;
    try {
      usageSnap = await getDocFromServer(usageRef);
    } catch (serverErr) {
      const msg = serverErr instanceof Error ? serverErr.message.toUpperCase() : String(serverErr).toUpperCase();
      if (msg.includes('PERMISSION_DENIED') || msg.includes('PERMISSION-DENIED')) {
        throw serverErr;
      }
      usageSnap = await getDoc(usageRef);
    }
    if (usageSnap.exists()) {
      currentRoomsCreated = Math.max(0, Number(usageSnap.data()?.roomsCreatedCount ?? 0));
    }
  } catch (error) {
    if (!isAdminUser) {
      handleFirestoreError(error, OperationType.GET, `room_creation_usage/${usageId}`);
    }
  }

  if (
    entitlements.maxRoomsPerMonth !== null &&
    currentRoomsCreated >= entitlements.maxRoomsPerMonth
  ) {
    throw new Error(
      `Batas pembuatan room bulan ini (${currentRoomsCreated}/${entitlements.maxRoomsPerMonth} room) untuk ${entitlements.name} telah habis. Upgrade ke Member Bulanan/Tahunan untuk membuat lebih banyak room.`
    );
  }

  if (entitlements.maxConcurrentActiveRooms !== null) {
    try {
      const activeSnap = await getDocs(
        query(
          collection(db, 'rooms'),
          where('leaderUid', '==', leaderUid),
          where('status', '==', 'ACTIVE'),
          limit(20)
        )
      );
      const nowMs = Date.now();
      const activeNonExpiredCount = activeSnap.docs.filter((d) => {
        const exp = Number(d.data()?.expiresAtMs ?? 0);
        return !(exp > 0 && nowMs >= exp);
      }).length;
      if (activeNonExpiredCount >= entitlements.maxConcurrentActiveRooms) {
        throw new Error(
          `Paket ${entitlements.name} maksimal ${entitlements.maxConcurrentActiveRooms} room aktif bersamaan. Selesaikan room aktif sebelumnya atau upgrade ke Member Bulanan/Tahunan.`
        );
      }
    } catch (err) {
      if (
        err instanceof Error &&
        err.message.includes('maksimal') &&
        err.message.includes('room aktif')
      ) {
        throw err;
      }
    }
  }

  const expiresAtMs = entitlements.roomDurationLimitHours
    ? Date.now() + FREE_ROOM_DURATION_MS
    : 0;

  const normalizedPassword = (roomPassword ?? '').trim().slice(0, 32) || generateRandomRoomPassword();
  const passwordHash = await computeRoomPasswordHash(normalizedPassword);
  const {
    roomPayload: baseRoomPayload,
    roomJoinMetaPayload: baseMetaPayload,
    usagePayload: baseUsagePayload,
    safeInitialLat,
    safeInitialLng,
  } = buildCreateSyncedRoomPayloads({
    roomId,
    roomTitle,
    normalizedPassword,
    passwordHash,
    leaderUid,
    routeConfig,
    initialLat,
    initialLng,
    effectiveTier,
    maxMembersPerRoom: entitlements.maxMembersPerRoom,
    maxDestinationStops: entitlements.maxDestinationStops,
    expiresAtMs,
    currentRoomsCreated,
    monthKey,
  });

  const roomPath = `rooms/${roomId}`;
  const metaPath = `room_join_meta/${roomId}`;
  const roomPayload = {
    ...baseRoomPayload,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
  const roomJoinMetaPayload = {
    ...baseMetaPayload,
    updatedAt: serverTimestamp(),
  };
  const usagePayload = {
    ...baseUsagePayload,
    updatedAt: serverTimestamp(),
  };

  if (isAdminUser) {
    try {
      await setDoc(doc(db, 'rooms', roomId), roomPayload);
    } catch (error) {
      handleFirestoreError(error, OperationType.CREATE, roomPath);
    }
    try {
      await setDoc(doc(db, 'room_join_meta', roomId), roomJoinMetaPayload);
    } catch (error) {
      try {
        await deleteDoc(doc(db, 'rooms', roomId));
      } catch {
        // ignore rollback cleanup failure
      }
      handleFirestoreError(error, OperationType.CREATE, metaPath);
    }
    try {
      await setDoc(usageRef, usagePayload);
    } catch {
      // non-blocking for verified admin
    }
  } else {
    try {
      const batch = writeBatch(db);
      batch.set(doc(db, 'rooms', roomId), roomPayload);
      batch.set(doc(db, 'room_join_meta', roomId), roomJoinMetaPayload);
      batch.set(usageRef, usagePayload);
      await batch.commit();
    } catch (error) {
      handleFirestoreError(error, OperationType.CREATE, `${roomPath}+${metaPath}+usage(${usageId})`);
    }
  }

  const memberPath = `rooms/${roomId}/members/${leaderUid}`;
  const safeVehicleType: VehicleType = profile.vehicleType === 'MOTOR' ? 'MOTOR' : 'MOBIL';
  try {
    await setDoc(doc(db, 'rooms', roomId, 'members', leaderUid), {
      uid: leaderUid,
      roomId,
      fullName: (profile.fullName.trim() || 'Mutawwif').slice(0, 80),
      vehicleType: safeVehicleType,
      vehicleDetail: (
        profile.vehicleDetail.trim() ||
        (safeVehicleType === 'MOBIL' ? 'Bus Rombongan' : 'Jalan Kaki')
      ).slice(0, 80),
      licensePlate: (profile.licensePlate.trim() || 'KLOTER-01').slice(0, 24),
      role: 'TOUR_LEADER',
      isSweeper: false,
      avatarPreset: String(profile.avatarPreset || 'RIDER_CAPTAIN').slice(0, 40),
      conditionStatus: 'AMAN',
      connectionStatus: 'CONNECTED',
      lastLocationText: 'GPS Aktif',
      latitude: safeInitialLat,
      longitude: safeInitialLng,
      speedKmh: 0,
      heading: 0,
      accuracyMeters: 15,
      routeProgress: 0.05,
      xFraction: 0.14,
      yFraction: 0.86,
      joinedAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.CREATE, memberPath);
  }

  for (const cp of routeConfig.checkpoints) {
    await addRoomCheckpoint(roomId, leaderUid, cp);
  }

  if (Array.isArray(initialActivities) && initialActivities.length > 0) {
    const capped = initialActivities.slice(0, 40);
    for (let i = 0; i < capped.length; i += 1) {
      const act = capped[i];
      await addSyncedRoomActivity(roomId, leaderUid, {
        ...act,
        orderIndex: i,
      });
    }
  }

  await sendRoomMessage(roomId, {
    id: `sys-create-${Date.now()}`,
    senderUid: leaderUid,
    senderName: 'Sistem Rombongan',
    senderVehicle: '',
    senderAvatarPreset: 'RIDER_CAPTAIN',
    type: 'SYSTEM',
    textContent:
      effectiveTier === 'FREE'
        ? `Grup Gratis ${roomId} dibuat (maks. 5 peserta: 1 Ketua + 4 Anggota, aktif 12 jam). Tujuan: ${routeConfig.destinationName}.`
        : `Grup ${roomId} dibuat & disinkronkan real-time. Tujuan: ${routeConfig.destinationName}.`,
    voiceDurationSec: 0,
  });
}

export async function joinSyncedRoom(params: {
  roomId: string;
  roomPassword?: string;
  uid: string;
  profile: VehicleProfile;
  initialLat: number;
  initialLng: number;
  silentResume?: boolean;
}): Promise<{ ok: boolean; error?: string; role: UserRole }> {
  const roomId = params.roomId.trim().toUpperCase();
  const { uid, profile, initialLat, initialLng } = params;
  const roomRef = doc(db, 'rooms', roomId);
  const metaRef = doc(db, 'room_join_meta', roomId);
  const memberRef = doc(db, 'rooms', roomId, 'members', uid);
  const roomPath = `rooms/${roomId}`;

  const safeProfileFields = {
    fullName: (profile.fullName.trim() || 'Jamaah Umroh').slice(0, 80),
    vehicleType: profile.vehicleType,
    vehicleDetail: (
      profile.vehicleDetail.trim() ||
      (profile.vehicleType === 'MOBIL' ? 'Bus Rombongan' : 'Jalan Kaki')
    ).slice(0, 80),
    licensePlate: (profile.licensePlate.trim() || 'JAMAAH-01').slice(0, 24),
    avatarPreset: profile.avatarPreset || 'HELMET_TOURING',
  };

  let resolvedRole: UserRole = 'MEMBER';

  try {
    // 1. Check caller's own member document first (always allowed: request.auth.uid == memberId)
    const existingMemberSnap = await getDoc(memberRef);

    if (existingMemberSnap.exists()) {
      // Caller is already a member, so reading /rooms/{roomId} is permitted by canReadRoom(roomId)
      const roomSnap = await getDoc(roomRef);
      if (!roomSnap.exists()) {
        return {
          ok: false,
          error: `Grup ${roomId} tidak ditemukan. Pastikan kode rombongan dari Mutawwif benar.`,
          role: 'MEMBER',
        };
      }
      const roomData = roomSnap.data();
      if (roomData?.status === 'FINISHED') {
        return {
          ok: false,
          error: `Perjalanan pada Grup ${roomId} sudah berakhir.`,
          role: 'MEMBER',
        };
      }
      const expiresAtMs = Number(roomData?.expiresAtMs ?? 0);
      if (expiresAtMs > 0 && Date.now() >= expiresAtMs) {
        return {
          ok: false,
          error: `Masa aktif room Gratis ${roomId} (12 jam) telah berakhir. Hubungi Ketua Rombongan untuk membuat room baru atau upgrade paket.`,
          role: 'MEMBER',
        };
      }
      const existingRoleRaw = existingMemberSnap.data()?.role;
      resolvedRole =
        roomData?.leaderUid === uid || existingRoleRaw === 'TOUR_LEADER'
          ? 'TOUR_LEADER'
          : 'MEMBER';

      await updateDoc(memberRef, {
        ...safeProfileFields,
        latitude: initialLat,
        longitude: initialLng,
        connectionStatus: 'CONNECTED',
        updatedAt: serverTimestamp(),
      });

      if (!params.silentResume) {
        await sendRoomMessage(roomId, {
          id: `sys-join-${uid.slice(0, 6)}-${Date.now()}`,
          senderUid: uid,
          senderName: profile.fullName.trim() || 'Jamaah',
          senderVehicle: profile.vehicleDetail.trim() || '',
          senderAvatarPreset: profile.avatarPreset || 'HELMET_TOURING',
          type: 'SYSTEM',
          textContent: `${profile.fullName.trim() || 'Jamaah'} terhubung kembali ke rombongan dengan GPS real-time.`,
          voiceDurationSec: 0,
        });
      }
      return { ok: true, role: resolvedRole };
    }

    // 2. Non-member join: verify minimal pre-join metadata without reading /rooms/{roomId}
    let isLeader = false;
    try {
      const metaSnap = await getDoc(metaRef);
      if (metaSnap.exists()) {
        const meta = metaSnap.data();
        if (meta?.status === 'FINISHED') {
          return {
            ok: false,
            error: `Perjalanan pada Grup ${roomId} sudah berakhir.`,
            role: 'MEMBER',
          };
        }
        const expiresAtMs = Number(meta?.expiresAtMs ?? 0);
        if (expiresAtMs > 0 && Date.now() >= expiresAtMs) {
          return {
            ok: false,
            error: `Masa aktif room Gratis ${roomId} (12 jam) telah berakhir. Hubungi Ketua Rombongan untuk membuat room baru atau upgrade paket.`,
            role: 'MEMBER',
          };
        }
        isLeader = meta?.leaderUid === uid;
        resolvedRole = isLeader ? 'TOUR_LEADER' : 'MEMBER';

        const requiresPassword = Boolean(meta?.requiresPassword);
        const expectedHash = typeof meta?.passwordHash === 'string' ? meta.passwordHash.trim() : '';
        if (!isLeader && !params.silentResume && requiresPassword && expectedHash.length === 64) {
          const providedPassword = (params.roomPassword ?? '').trim();
          if (!providedPassword) {
            return {
              ok: false,
              error: `Room ${roomId} dilindungi password. Masukkan password room dari pembuat room.`,
              role: 'MEMBER',
            };
          }
          const providedHash = await computeRoomPasswordHash(providedPassword);
          if (providedHash !== expectedHash) {
            return {
              ok: false,
              error:
                'Password room tidak sesuai. Periksa kembali atau minta password terbaru dari pembuat room.',
              role: 'MEMBER',
            };
          }
        }
      }
    } catch {
      // Proceed to atomic WriteBatch if meta lookup is unavailable; rules enforce room status, expiry & capacity server-side.
    }

    // 3. Atomic WriteBatch: create member doc (with joinedAt: serverTimestamp) + increment memberCount by 1
    const batch = writeBatch(db);
    batch.set(memberRef, {
      uid,
      roomId,
      ...safeProfileFields,
      role: resolvedRole,
      isSweeper: false,
      conditionStatus: 'AMAN',
      connectionStatus: 'CONNECTED',
      lastLocationText: 'GPS Aktif',
      latitude: initialLat,
      longitude: initialLng,
      speedKmh: 0,
      heading: 0,
      accuracyMeters: 20,
      routeProgress: 0.05,
      xFraction: 0.2,
      yFraction: 0.8,
      joinedAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    batch.update(roomRef, {
      memberCount: increment(1),
      updatedAt: serverTimestamp(),
    });

    try {
      await batch.commit();
    } catch (batchErr) {
      const code = String((batchErr as { code?: string })?.code || '').toLowerCase();
      const msg = batchErr instanceof Error ? batchErr.message.toUpperCase() : String(batchErr).toUpperCase();
      if (
        code === 'permission-denied' ||
        code === 'not-found' ||
        code === 'failed-precondition' ||
        msg.includes('PERMISSION_DENIED') ||
        msg.includes('PERMISSION-DENIED') ||
        msg.includes('NOT_FOUND')
      ) {
        return {
          ok: false,
          error: `Gagal bergabung ke Grup ${roomId}. Pastikan kode grup benar, room masih aktif, belum berakhir, dan kuota peserta belum penuh.`,
          role: 'MEMBER',
        };
      }
      throw batchErr;
    }
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, `${roomPath} (join.batch)`);
  }

  if (!params.silentResume) {
    await sendRoomMessage(roomId, {
      id: `sys-join-${uid.slice(0, 6)}-${Date.now()}`,
      senderUid: uid,
      senderName: profile.fullName.trim() || 'Jamaah',
      senderVehicle: profile.vehicleDetail.trim() || '',
      senderAvatarPreset: profile.avatarPreset || 'HELMET_TOURING',
      type: 'SYSTEM',
      textContent: `${profile.fullName.trim() || 'Jamaah baru'} bergabung ke rombongan dengan GPS real-time.`,
      voiceDurationSec: 0,
    });
  }

  return { ok: true, role: resolvedRole };
}

export async function updateSyncedRoomPassword(
  roomId: string,
  nextPassword: string
): Promise<string> {
  const cleanRoomId = roomId.trim().toUpperCase();
  const cleanPassword = nextPassword.trim().slice(0, 32);
  if (cleanPassword.length < 4) {
    throw new Error('Password room minimal 4 karakter.');
  }
  const path = `rooms/${cleanRoomId}`;
  try {
    const passwordHash = await computeRoomPasswordHash(cleanPassword);
    const roomRef = doc(db, 'rooms', cleanRoomId);
    const metaRef = doc(db, 'room_join_meta', cleanRoomId);
    const roomSnap = await getDoc(roomRef);
    const batch = writeBatch(db);
    batch.update(roomRef, {
      roomPassword: cleanPassword,
      updatedAt: serverTimestamp(),
    });
    if (roomSnap.exists()) {
      const rd = roomSnap.data();
      const rawTier = rd?.ownerPlanTier;
      const ownerPlanTier: PlanTier =
        rawTier === 'MONTHLY' || rawTier === 'ANNUAL' ? rawTier : 'FREE';
      const maxMembersAllowed = Math.max(
        1,
        Math.min(500, Number(rd?.maxMembersAllowed ?? (ownerPlanTier === 'FREE' ? 5 : 50)))
      );
      batch.set(metaRef, {
        roomId: cleanRoomId,
        leaderUid: String(rd?.leaderUid || auth.currentUser?.uid || ''),
        status: rd?.status === 'FINISHED' ? 'FINISHED' : 'ACTIVE',
        ownerPlanTier,
        maxMembersAllowed,
        expiresAtMs: Math.max(0, Number(rd?.expiresAtMs ?? 0)),
        requiresPassword: cleanPassword.length > 0,
        passwordHash,
        updatedAt: serverTimestamp(),
      });
    }
    await batch.commit();
    return cleanPassword;
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, path);
  }
}

export function subscribeToSyncedRoom(
  roomId: string,
  callbacks: {
    onRoomUpdate: (snapshot: SyncedRoomSnapshot | null) => void;
    onMembersUpdate: (members: ConvoyMember[]) => void;
    onCheckpointsUpdate: (checkpoints: RestCheckpoint[]) => void;
    onMessagesUpdate: (messages: RoomMessage[]) => void;
    onActivitiesUpdate?: (activities: RoomActivityItem[]) => void;
    onActivityProgressUpdate?: (
      progressByMember: Record<string, RoomActivityMemberProgress>
    ) => void;
    onRemovedFromRoom?: () => void;
  }
): () => void {
  const currentUid = auth.currentUser?.uid ?? '';
  let cachedExistingConfig: ConvoyRouteConfig | null = null;
  let hasSeenSelfInMembers = false;
  let notifiedRemoved = false;
  let knownLeaderUid = '';

  const notifyRemovedOnce = () => {
    if (notifiedRemoved) return;
    notifiedRemoved = true;
    callbacks.onRemovedFromRoom?.();
  };

  const unsubRoom = onSnapshot(
    doc(db, 'rooms', roomId),
    (snap) => {
      if (!snap.exists()) {
        callbacks.onRoomUpdate(null);
        return;
      }
      const d = snap.data();
      if (typeof d.leaderUid === 'string') {
        knownLeaderUid = d.leaderUid;
      }
      const decoded = decodePolyline(String(d.encodedPolyline || ''));
      const waypoints: RoutePoint[] =
        decoded.length >= 2
          ? downsampleRoutePoints(decoded, 80)
          : [
              {
                xFraction: 0.14,
                yFraction: 0.86,
                latitude: Number(d.originLat ?? 21.418),
                longitude: Number(d.originLng ?? 39.8275),
              },
              {
                xFraction: 0.86,
                yFraction: 0.14,
                latitude: Number(d.destLat ?? 21.4225),
                longitude: Number(d.destLng ?? 39.8262),
              },
            ];

      const rawPref = typeof d.routePreference === 'string' ? d.routePreference : '';
      const syncedPreference: RoutePreference =
        rawPref === 'shortest' || rawPref === 'no_toll' || rawPref === 'fastest'
          ? rawPref
          : (cachedExistingConfig?.routePreference ?? 'fastest');
      const parsedInstructions: RouteInstruction[] | undefined = Array.isArray(d.routeInstructions)
        ? d.routeInstructions
            .map((item: unknown) => {
              const obj = item as Record<string, unknown>;
              const lat = Number(obj?.latitude ?? obj?.lat ?? 0);
              const lng = Number(obj?.longitude ?? obj?.lng ?? 0);
              const offset = Number(obj?.routeOffsetInMeters ?? obj?.offsetMeters ?? 0);
              return {
                latitude: lat,
                longitude: lng,
                routeOffsetInMeters: offset,
                maneuver: String(obj?.maneuver ?? 'STRAIGHT'),
                message: String(obj?.message ?? 'Ikuti rute'),
                street: typeof obj?.street === 'string' ? obj.street : '',
              };
            })
            .filter(
              (ins: RouteInstruction) =>
                Boolean(ins.message) &&
                Number.isFinite(ins.latitude) &&
                Number.isFinite(ins.longitude)
            )
        : cachedExistingConfig?.routeInstructions;

      const parsedStops: DestinationStop[] = Array.isArray(d.destinationStops)
        ? d.destinationStops
            .map((item: unknown, idx: number) => {
              const obj = item as Record<string, unknown>;
              const lat = Number(obj?.latitude ?? 0);
              const lng = Number(obj?.longitude ?? 0);
              return {
                id: String(obj?.id || `stop-${idx + 1}`),
                name: String(obj?.name || `Titik Tujuan ${idx + 1}`),
                address: String(obj?.address || `${lat.toFixed(4)}, ${lng.toFixed(4)}`),
                latitude: lat,
                longitude: lng,
              };
            })
            .filter(
              (s: DestinationStop) =>
                Boolean(s.name) &&
                Number.isFinite(s.latitude) &&
                Number.isFinite(s.longitude)
            )
            .slice(0, 12)
        : cachedExistingConfig?.destinationStops ?? [
            {
              id: 'stop-synced-1',
              name: String(d.destinationName || 'Tujuan Ziarah'),
              address: String(d.destinationAddress || ''),
              latitude: Number(d.destLat ?? waypoints[waypoints.length - 1]?.latitude ?? 21.4225),
              longitude: Number(d.destLng ?? waypoints[waypoints.length - 1]?.longitude ?? 39.8262),
            },
          ];

      const nextConfig: ConvoyRouteConfig = {
        originName: typeof d.originName === 'string' && d.originName ? d.originName : cachedExistingConfig?.originName,
        originAddress: typeof d.originAddress === 'string' && d.originAddress ? d.originAddress : cachedExistingConfig?.originAddress,
        originLockedByLeader: Boolean(d.originName || cachedExistingConfig?.originLockedByLeader),
        routePreference: syncedPreference,
        routeInstructions: parsedInstructions,
        destinationName: String(d.destinationName || 'Tujuan Ziarah'),
        destinationAddress: String(d.destinationAddress || ''),
        destinationStops: parsedStops,
        waypoints,
        checkpoints: cachedExistingConfig?.checkpoints ?? [],
        totalRouteMeters: Number(d.totalRouteMeters || 12000),
        estimatedDurationMillis:
          typeof d.estimatedDurationMillis === 'number' && d.estimatedDurationMillis > 0
            ? d.estimatedDurationMillis
            : cachedExistingConfig?.estimatedDurationMillis,
        offRouteToleranceMeters: Number(d.offRouteToleranceMeters || 50),
        maxStragglerDistanceMeters: Number(d.maxStragglerDistanceMeters || 1000),
        soundAlertEnabled: Boolean(d.soundAlertEnabled ?? true),
      };
      cachedExistingConfig = nextConfig;

      const leaderUid = String(d.leaderUid || '');
      const coMutawwifUids = Array.isArray(d.coMutawwifUids)
        ? Array.from(
            new Set(
              d.coMutawwifUids
                .filter((u): u is string => typeof u === 'string')
                .map((u) => u.trim())
                .filter((u) => u.length > 0 && u.length <= 128 && u !== leaderUid)
            )
          ).slice(0, 5)
        : [];
      const coLeaderUid = typeof d.coLeaderUid === 'string' ? d.coLeaderUid : '';
      const rawActingLeaderUid = typeof d.actingLeaderUid === 'string' ? d.actingLeaderUid : '';
      const leaderTroubleActive = Boolean(d.leaderTroubleActive);
      const actingLeaderUid =
        rawActingLeaderUid && (leaderTroubleActive || rawActingLeaderUid === leaderUid)
          ? rawActingLeaderUid
          : leaderUid;

      callbacks.onRoomUpdate({
        room: {
          roomId: String(d.roomId || roomId),
          roomTitle: String(d.roomTitle || 'Rombongan Live'),
          roomPassword: typeof d.roomPassword === 'string' ? d.roomPassword : '',
          inviteLink: `https://safartracking.id/join/${roomId}`,
          createdAtLabel: toClockLabel(d.createdAt, 'Aktif sekarang'),
          leaderUid,
          coMutawwifUids,
          coLeaderUid,
          actingLeaderUid,
          leaderTroubleActive,
          leaderTroubleReason: typeof d.leaderTroubleReason === 'string' ? d.leaderTroubleReason : '',
          priorityBroadcast:
            typeof d.priorityBroadcastMessage === 'string' &&
            d.priorityBroadcastMessage.trim().length > 0
              ? {
                  isActive: Boolean(d.priorityBroadcastActive),
                  id: String(d.priorityBroadcastId || ''),
                  title: String(d.priorityBroadcastTitle || 'Pengumuman Mutawwif'),
                  message: String(d.priorityBroadcastMessage || ''),
                  senderName: String(d.priorityBroadcastSenderName || 'Ketua Rombongan'),
                  atLabel: String(d.priorityBroadcastAtLabel || ''),
                }
              : undefined,
          ownerPlanTier:
            d.ownerPlanTier === 'MONTHLY' || d.ownerPlanTier === 'ANNUAL' || d.ownerPlanTier === 'FREE'
              ? d.ownerPlanTier
              : undefined,
          maxMembersAllowed:
            typeof d.maxMembersAllowed === 'number' && d.maxMembersAllowed > 0
              ? d.maxMembersAllowed
              : undefined,
          memberCount:
            typeof d.memberCount === 'number' && d.memberCount >= 0
              ? d.memberCount
              : undefined,
          expiresAtMs:
            typeof d.expiresAtMs === 'number' && d.expiresAtMs > 0
              ? d.expiresAtMs
              : undefined,
          status: d.status === 'FINISHED' ? 'FINISHED' : 'ACTIVE',
        },
        routeConfig: nextConfig,
        sosState: {
          isActive: Boolean(d.sosActive),
          senderId: String(d.sosSenderUid || ''),
          senderName: String(d.sosSenderName || ''),
          senderVehicle: String(d.sosSenderVehicle || ''),
          latitude: Number(d.sosLat || 0),
          longitude: Number(d.sosLng || 0),
          locationText: String(d.sosLocationText || ''),
          triggeredAtLabel: String(d.sosTriggeredAtLabel || ''),
        },
      });
    },
    (error) => {
      const code = (error as { code?: string })?.code;
      if (hasSeenSelfInMembers && code === 'permission-denied') {
        notifyRemovedOnce();
        return;
      }
      handleFirestoreError(error, OperationType.GET, `rooms/${roomId}`);
    }
  );

  const membersQuery = query(
    collection(db, 'rooms', roomId, 'members'),
    where('roomId', '==', roomId),
    limit(260)
  );
  const unsubMembers = onSnapshot(
    membersQuery,
    (snap) => {
      const list: ConvoyMember[] = snap.docs.map((docSnap, idx) => {
        const d = docSnap.data();
        const uid = String(d.uid || docSnap.id);
        return {
          id: uid,
          fullName: String(d.fullName || 'Jamaah'),
          vehicleType: (d.vehicleType === 'MOTOR' ? 'MOTOR' : 'MOBIL') as VehicleType,
          vehicleDetail: String(d.vehicleDetail || ''),
          licensePlate: String(d.licensePlate || ''),
          emergencyContact: '',
          role: (d.role === 'TOUR_LEADER' ? 'TOUR_LEADER' : 'MEMBER') as UserRole,
          joinedAtLabel: toClockLabel(d.joinedAt, 'Aktif'),
          isCurrentUser: uid === currentUid,
          isSweeper: Boolean(d.isSweeper),
          avatarPreset: (d.avatarPreset || 'HELMET_TOURING') as AvatarPreset,
          conditionStatus: (d.conditionStatus || 'AMAN') as MemberConditionStatus,
          connectionStatus: (d.connectionStatus || 'CONNECTED') as ConnectionStatus,
          batteryPercent:
            typeof d.batteryPercent === 'number' && Number.isFinite(d.batteryPercent)
              ? Math.max(0, Math.min(100, Math.round(d.batteryPercent)))
              : undefined,
          batterySaver: typeof d.batterySaver === 'boolean' ? d.batterySaver : undefined,
          lastLocationText: String(d.lastLocationText || 'GPS Aktif'),
          lastUpdatedLabel: toClockLabel(d.updatedAt, 'Baru saja'),
          lastUpdatedMs: toMillis(d.updatedAt),
          routeDistanceMeters: 0,
          offRouteMeters: 0,
          convoyOrderRank: idx + 1,
          mapPosition: {
            routeProgress: Number(d.routeProgress ?? 0.05),
            xFraction: Number(d.xFraction ?? 0.5),
            yFraction: Number(d.yFraction ?? 0.5),
            latitude: Number(d.latitude ?? 21.4225),
            longitude: Number(d.longitude ?? 39.8262),
            speedKmh: Number(d.speedKmh ?? 0),
            heading: Number(d.heading ?? 0),
            accuracyMeters: Number(d.accuracyMeters ?? 20),
          },
        };
      });
      const hasSelf = Boolean(currentUid && list.some((m) => m.id === currentUid));
      if (hasSelf) {
        hasSeenSelfInMembers = true;
      } else if (
        hasSeenSelfInMembers &&
        currentUid &&
        (!knownLeaderUid || currentUid !== knownLeaderUid)
      ) {
        notifyRemovedOnce();
        return;
      }
      callbacks.onMembersUpdate(list);
    },
    (error) => {
      const code = (error as { code?: string })?.code;
      if (hasSeenSelfInMembers && code === 'permission-denied') {
        notifyRemovedOnce();
        return;
      }
      handleFirestoreError(error, OperationType.LIST, `rooms/${roomId}/members`);
    }
  );

  const cpQuery = query(
    collection(db, 'rooms', roomId, 'checkpoints'),
    where('roomId', '==', roomId),
    limit(60)
  );
  const unsubCheckpoints = onSnapshot(
    cpQuery,
    (snap) => {
      const list: RestCheckpoint[] = snap.docs.map((docSnap) => {
        const d = docSnap.data();
        return {
          id: String(d.id || docSnap.id),
          name: String(d.name || 'Pos Kumpul'),
          xFraction: Number(d.xFraction ?? 0.5),
          yFraction: Number(d.yFraction ?? 0.5),
          latitude: Number(d.latitude ?? 21.4225),
          longitude: Number(d.longitude ?? 39.8262),
        };
      });
      callbacks.onCheckpointsUpdate(list);
    },
    (error) => {
      const code = (error as { code?: string })?.code;
      if (hasSeenSelfInMembers && code === 'permission-denied') {
        notifyRemovedOnce();
        return;
      }
      handleFirestoreError(error, OperationType.LIST, `rooms/${roomId}/checkpoints`);
    }
  );

  const msgQuery = query(
    collection(db, 'rooms', roomId, 'messages'),
    where('roomId', '==', roomId)
  );
  const unsubMessages = onSnapshot(
    msgQuery,
    (snap) => {
      const mapped = snap.docs
        .map((docSnap) => {
          const d = docSnap.data();
          return {
            sortMs: toMillis(d.createdAt),
            msg: {
              id: String(d.id || docSnap.id),
              senderId: String(d.senderUid || ''),
              senderName: String(d.senderName || 'Jamaah'),
              senderVehicle: String(d.senderVehicle || ''),
              type: (d.type || 'TEXT') as ChatMessageType,
              textContent: String(d.textContent || ''),
              timestampLabel: String(d.timestampLabel || toClockLabel(d.createdAt)),
              voiceDurationSec: Number(d.voiceDurationSec || 0) || undefined,
              voiceAudioUrl:
                typeof d.voiceAudioDataUrl === 'string' &&
                d.voiceAudioDataUrl.startsWith('data:audio/')
                  ? d.voiceAudioDataUrl
                  : undefined,
              isFromCurrentUser: String(d.senderUid || '') === currentUid,
              senderAvatarPreset: (d.senderAvatarPreset || 'HELMET_TOURING') as AvatarPreset,
            } satisfies RoomMessage,
          };
        })
        .sort((a, b) => a.sortMs - b.sortMs)
        .slice(-80)
        .map((item) => item.msg);
      callbacks.onMessagesUpdate(mapped);
    },
    (error) => {
      const code = (error as { code?: string })?.code;
      if (hasSeenSelfInMembers && code === 'permission-denied') {
        notifyRemovedOnce();
        return;
      }
      handleFirestoreError(error, OperationType.LIST, `rooms/${roomId}/messages`);
    }
  );

  let unsubActivities: (() => void) | null = null;
  if (callbacks.onActivitiesUpdate) {
    const actQuery = query(
      collection(db, 'rooms', roomId, 'activities'),
      where('roomId', '==', roomId)
    );
    unsubActivities = onSnapshot(
      actQuery,
      (snap) => {
        const list: RoomActivityItem[] = snap.docs
          .map((docSnap, idx) => {
            const d = docSnap.data();
            return {
              id: String(d.id || docSnap.id),
              title: String(d.title || 'Kegiatan Umroh'),
              timeLabel: String(d.timeLabel || ''),
              locationNote: String(d.locationNote || ''),
              orderIndex: Number.isFinite(Number(d.orderIndex))
                ? Number(d.orderIndex)
                : idx,
              createdByUid: typeof d.createdByUid === 'string' ? d.createdByUid : '',
            } satisfies RoomActivityItem;
          })
          .sort((a, b) => a.orderIndex - b.orderIndex);
        callbacks.onActivitiesUpdate?.(list);
      },
      (error) => {
        const code = (error as { code?: string })?.code;
        if (hasSeenSelfInMembers && code === 'permission-denied') {
          notifyRemovedOnce();
          return;
        }
        handleFirestoreError(error, OperationType.LIST, `rooms/${roomId}/activities`);
      }
    );
  }

  let unsubActivityProgress: (() => void) | null = null;
  if (callbacks.onActivityProgressUpdate) {
    const progQuery = query(
      collection(db, 'rooms', roomId, 'activityProgress'),
      where('roomId', '==', roomId)
    );
    unsubActivityProgress = onSnapshot(
      progQuery,
      (snap) => {
        const nextMap: Record<string, RoomActivityMemberProgress> = {};
        for (const docSnap of snap.docs) {
          const d = docSnap.data();
          const uid = String(d.uid || docSnap.id);
          if (!uid) continue;
          const completedIds = sanitizeCompletedActivityIds(d.completedActivityIds);
          const completedTimes = parseActivityCompletedRecords(d.completedRecords);
          nextMap[uid] = {
            uid,
            memberName: String(d.memberName || 'Jamaah'),
            completedActivityIds: completedIds,
            completedTimes,
          };
        }
        callbacks.onActivityProgressUpdate?.(nextMap);
      },
      (error) => {
        const code = (error as { code?: string })?.code;
        if (hasSeenSelfInMembers && code === 'permission-denied') {
          notifyRemovedOnce();
          return;
        }
        handleFirestoreError(
          error,
          OperationType.LIST,
          `rooms/${roomId}/activityProgress`
        );
      }
    );
  }

  return () => {
    unsubRoom();
    unsubMembers();
    unsubCheckpoints();
    unsubMessages();
    if (unsubActivities) unsubActivities();
    if (unsubActivityProgress) unsubActivityProgress();
  };
}

export async function publishMemberTelemetry(
  roomId: string,
  uid: string,
  patch: {
    latitude: number;
    longitude: number;
    speedKmh: number;
    heading: number;
    accuracyMeters: number;
    routeProgress: number;
    xFraction: number;
    yFraction: number;
    lastLocationText?: string;
    conditionStatus?: MemberConditionStatus;
    connectionStatus?: ConnectionStatus;
    batteryPercent?: number;
    batterySaver?: boolean;
  }
): Promise<void> {
  const path = `rooms/${roomId}/members/${uid}`;
  try {
    const safeBattery =
      typeof patch.batteryPercent === 'number' && Number.isFinite(patch.batteryPercent)
        ? Math.max(0, Math.min(100, Math.round(patch.batteryPercent)))
        : undefined;
    const nextConnectionStatus: ConnectionStatus =
      patch.connectionStatus === 'WEAK_SIGNAL' || patch.accuracyMeters > 120
        ? 'WEAK_SIGNAL'
        : 'CONNECTED';
    await updateDoc(doc(db, 'rooms', roomId, 'members', uid), {
      latitude: Math.max(-90, Math.min(90, patch.latitude)),
      longitude: Math.max(-180, Math.min(180, patch.longitude)),
      speedKmh: Math.max(0, Math.min(350, Math.round(patch.speedKmh))),
      heading: Math.max(0, Math.min(360, Math.round(patch.heading))),
      accuracyMeters: Math.max(0, Math.min(500000, Math.round(patch.accuracyMeters))),
      routeProgress: Math.max(0, Math.min(1, patch.routeProgress)),
      xFraction: Math.max(0, Math.min(1, patch.xFraction)),
      yFraction: Math.max(0, Math.min(1, patch.yFraction)),
      ...(patch.lastLocationText
        ? { lastLocationText: patch.lastLocationText.slice(0, 160) }
        : {}),
      ...(patch.conditionStatus ? { conditionStatus: patch.conditionStatus } : {}),
      ...(typeof safeBattery === 'number' ? { batteryPercent: safeBattery } : {}),
      ...(typeof patch.batterySaver === 'boolean'
        ? { batterySaver: patch.batterySaver }
        : {}),
      connectionStatus: nextConnectionStatus,
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function updateSyncedMemberCondition(
  roomId: string,
  uid: string,
  status: MemberConditionStatus
): Promise<void> {
  const path = `rooms/${roomId}/members/${uid}`;
  try {
    await updateDoc(doc(db, 'rooms', roomId, 'members', uid), {
      conditionStatus: status,
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function assignSyncedSweeper(
  roomId: string,
  targetMemberUid: string,
  allMemberIds: string[]
): Promise<void> {
  try {
    await Promise.all(
      allMemberIds.map((memberUid) =>
        updateDoc(doc(db, 'rooms', roomId, 'members', memberUid), {
          isSweeper: memberUid === targetMemberUid,
          updatedAt: serverTimestamp(),
        })
      )
    );
  } catch (error) {
    handleFirestoreError(
      error,
      OperationType.UPDATE,
      `rooms/${roomId}/members/${targetMemberUid}`
    );
  }
}

export async function leaveSyncedRoom(
  roomId: string,
  uid: string
): Promise<void> {
  const cleanRoomId = roomId.trim().toUpperCase();
  const path = `rooms/${cleanRoomId}/members/${uid}`;
  const roomRef = doc(db, 'rooms', cleanRoomId);
  const memberRef = doc(db, 'rooms', cleanRoomId, 'members', uid);
  try {
    await runTransaction(db, async (tx) => {
      const roomSnap = await tx.get(roomRef);
      const memberSnap = await tx.get(memberRef);
      if (!memberSnap.exists()) return;
      if (roomSnap.exists()) {
        const rd = roomSnap.data();
        if (rd?.leaderUid === uid) {
          throw new Error(
            'Pembuat room tidak dapat keluar sebagai anggota. Gunakan menu Akhiri Safar untuk menutup room.'
          );
        }
        tx.delete(memberRef);
        if (
          rd?.status === 'ACTIVE' &&
          typeof rd?.memberCount === 'number' &&
          rd.memberCount > 1
        ) {
          tx.update(roomRef, {
            memberCount: rd.memberCount - 1,
            updatedAt: serverTimestamp(),
          });
        }
      } else {
        tx.delete(memberRef);
      }
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.DELETE, path);
  }
}

export async function removeSyncedMember(
  roomId: string,
  memberUid: string
): Promise<void> {
  const cleanRoomId = roomId.trim().toUpperCase();
  const path = `rooms/${cleanRoomId}/members/${memberUid}`;
  const roomRef = doc(db, 'rooms', cleanRoomId);
  const memberRef = doc(db, 'rooms', cleanRoomId, 'members', memberUid);
  const callerUid = auth.currentUser?.uid || '';
  const isAdminCaller = await checkCallerHasConvoyMonitorPrivilege();
  try {
    await runTransaction(db, async (tx) => {
      const roomSnap = await tx.get(roomRef);
      const memberSnap = await tx.get(memberRef);
      if (roomSnap.exists()) {
        const rd = roomSnap.data();
        if (rd?.leaderUid === memberUid) {
          throw new Error('Pembuat room tidak dapat dikeluarkan.');
        }
      }
      if (!memberSnap.exists()) return;
      tx.delete(memberRef);
      if (roomSnap.exists()) {
        const rd = roomSnap.data();
        if (rd?.status === 'ACTIVE') {
          const canManageRoomRoles = rd?.leaderUid === callerUid || isAdminCaller;
          const roomPatch: Record<string, unknown> = {
            updatedAt: serverTimestamp(),
          };
          let hasPatch = false;
          if (typeof rd?.memberCount === 'number' && rd.memberCount > 1) {
            roomPatch.memberCount = rd.memberCount - 1;
            hasPatch = true;
          }
          if (canManageRoomRoles) {
            if (Array.isArray(rd?.coMutawwifUids) && rd.coMutawwifUids.includes(memberUid)) {
              roomPatch.coMutawwifUids = rd.coMutawwifUids.filter(
                (uid: unknown) => typeof uid === 'string' && uid !== memberUid
              );
              hasPatch = true;
            }
            if (rd?.coLeaderUid === memberUid) {
              roomPatch.coLeaderUid = '';
              hasPatch = true;
            }
            if (rd?.actingLeaderUid === memberUid) {
              roomPatch.actingLeaderUid = '';
              hasPatch = true;
            }
          }
          if (hasPatch) {
            tx.update(roomRef, roomPatch);
          }
        }
      }
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.DELETE, path);
  }
}

export async function updateSyncedRoomRoute(
  roomId: string,
  config: ConvoyRouteConfig
): Promise<void> {
  const path = `rooms/${roomId}`;
  const origin = config.waypoints[0];
  const dest = config.waypoints[config.waypoints.length - 1];
  const encodedPolyline = encodePolyline(
    config.waypoints.map((w) => ({ lat: w.latitude, lng: w.longitude }))
  ).slice(0, 16000);
  const routePreference: RoutePreference =
    config.routePreference === 'shortest' || config.routePreference === 'no_toll'
      ? config.routePreference
      : 'fastest';
  const routeInstructions = compactInstructionsForSync(config.routeInstructions, 50);
  const destinationStops = sanitizeDestinationStops(config.destinationStops);

  try {
    await updateDoc(doc(db, 'rooms', roomId), {
      destinationName: config.destinationName.slice(0, 120),
      destinationAddress: config.destinationAddress.slice(0, 240),
      ...(destinationStops.length > 0 ? { destinationStops } : {}),
      ...(config.originName ? { originName: config.originName.slice(0, 120) } : {}),
      ...(config.originAddress ? { originAddress: config.originAddress.slice(0, 240) } : {}),
      ...(origin ? { originLat: origin.latitude, originLng: origin.longitude } : {}),
      ...(dest ? { destLat: dest.latitude, destLng: dest.longitude } : {}),
      encodedPolyline,
      routePreference,
      routeInstructions,
      totalRouteMeters: Math.max(100, Math.min(5000000, Math.round(config.totalRouteMeters))),
      estimatedDurationMillis: Math.max(0, Math.min(604800000, Math.round(config.estimatedDurationMillis ?? 0))),
      offRouteToleranceMeters: Math.max(10, Math.min(5000, Math.round(config.offRouteToleranceMeters))),
      maxStragglerDistanceMeters: Math.max(100, Math.min(50000, Math.round(config.maxStragglerDistanceMeters))),
      soundAlertEnabled: Boolean(config.soundAlertEnabled),
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function syncCoLeaderAssignment(
  roomId: string,
  coLeaderUid: string
): Promise<void> {
  try {
    await updateDoc(doc(db, 'rooms', roomId), {
      coLeaderUid: coLeaderUid.slice(0, 128),
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    console.warn('Gagal menyinkronkan Co-Leader:', error);
  }
}

export async function toggleRoomCoMutawwif(
  roomId: string,
  targetUid: string,
  grant: boolean
): Promise<string[]> {
  const cleanRoomId = roomId.trim().toUpperCase();
  const cleanTarget = targetUid.trim().slice(0, 128);
  if (!cleanRoomId || !cleanTarget) {
    throw new Error('ID Room atau UID anggota tidak valid.');
  }
  const roomRef = doc(db, 'rooms', cleanRoomId);
  const path = `rooms/${cleanRoomId}`;
  let updatedList: string[] = [];
  try {
    await runTransaction(db, async (tx) => {
      const snap = await tx.get(roomRef);
      if (!snap.exists()) {
        throw new Error(`Room ${cleanRoomId} tidak ditemukan.`);
      }
      const rd = snap.data() || {};
      const leaderUid = String(rd.leaderUid || '');
      const existingRaw = Array.isArray(rd.coMutawwifUids) ? rd.coMutawwifUids : [];
      const existing = Array.from(
        new Set(
          existingRaw
            .filter((u): u is string => typeof u === 'string')
            .map((u) => u.trim())
            .filter((u) => u.length > 0 && u.length <= 128 && u !== leaderUid)
        )
      ).slice(0, 5);

      if (cleanTarget === leaderUid) {
        updatedList = existing;
        return;
      }

      if (grant) {
        if (existing.includes(cleanTarget)) {
          updatedList = existing;
          return;
        }
        if (existing.length >= 5) {
          throw new Error('Maksimal 5 Co-Mutawwif dalam satu rombongan.');
        }
        updatedList = [...existing, cleanTarget];
      } else {
        updatedList = existing.filter((u) => u !== cleanTarget);
      }

      tx.update(roomRef, {
        coMutawwifUids: updatedList,
        updatedAt: serverTimestamp(),
      });
    });
    return updatedList;
  } catch (error) {
    if (error instanceof Error && error.message.includes('Maksimal 5 Co-Mutawwif')) {
      throw error;
    }
    handleFirestoreError(error, OperationType.UPDATE, path);
    return updatedList;
  }
}

export async function triggerCoLeaderFailover(
  roomId: string,
  actingLeaderUid: string,
  reason: string
): Promise<void> {
  const path = `rooms/${roomId}`;
  try {
    await updateDoc(doc(db, 'rooms', roomId), {
      actingLeaderUid: actingLeaderUid.slice(0, 128),
      leaderTroubleActive: true,
      leaderTroubleReason: reason.slice(0, 80),
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function recoverOriginalLeader(
  roomId: string,
  originalLeaderUid: string
): Promise<void> {
  const path = `rooms/${roomId}`;
  try {
    await updateDoc(doc(db, 'rooms', roomId), {
      actingLeaderUid: originalLeaderUid.slice(0, 128),
      leaderTroubleActive: false,
      leaderTroubleReason: '',
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function addRoomCheckpoint(
  roomId: string,
  createdByUid: string,
  cp: RestCheckpoint
): Promise<void> {
  const safeId = cp.id.replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 64) || `cp-${Date.now()}`;
  const path = `rooms/${roomId}/checkpoints/${safeId}`;
  try {
    await setDoc(doc(db, 'rooms', roomId, 'checkpoints', safeId), {
      id: safeId,
      roomId,
      createdByUid,
      name: (cp.name.trim() || 'Pos Kumpul').slice(0, 100),
      latitude: cp.latitude,
      longitude: cp.longitude,
      xFraction: Math.max(0, Math.min(1, cp.xFraction)),
      yFraction: Math.max(0, Math.min(1, cp.yFraction)),
      createdAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.CREATE, path);
  }
}

export async function removeRoomCheckpoint(
  roomId: string,
  checkpointId: string
): Promise<void> {
  const path = `rooms/${roomId}/checkpoints/${checkpointId}`;
  try {
    await deleteDoc(doc(db, 'rooms', roomId, 'checkpoints', checkpointId));
  } catch (error) {
    handleFirestoreError(error, OperationType.DELETE, path);
  }
}

export async function sendRoomMessage(
  roomId: string,
  msg: {
    id: string;
    senderUid: string;
    senderName: string;
    senderVehicle: string;
    senderAvatarPreset: AvatarPreset;
    type: ChatMessageType;
    textContent: string;
    voiceDurationSec?: number;
    voiceAudioDataUrl?: string;
  }
): Promise<void> {
  const safeId = msg.id.replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 64) || `msg-${Date.now()}`;
  const path = `rooms/${roomId}/messages/${safeId}`;
  const now = new Date();
  const timestampLabel = `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}`;
  const safeVoiceAudio =
    typeof msg.voiceAudioDataUrl === 'string' &&
    msg.voiceAudioDataUrl.startsWith('data:audio/') &&
    msg.voiceAudioDataUrl.length <= 345000
      ? msg.voiceAudioDataUrl
      : undefined;
  try {
    await setDoc(doc(db, 'rooms', roomId, 'messages', safeId), {
      id: safeId,
      roomId,
      senderUid: msg.senderUid,
      senderName: (msg.senderName.trim() || 'Jamaah').slice(0, 80),
      senderVehicle: (msg.senderVehicle || '').slice(0, 80),
      senderAvatarPreset: msg.senderAvatarPreset || 'HELMET_TOURING',
      type: msg.type,
      textContent: (msg.textContent.trim() || '-').slice(0, 500),
      voiceDurationSec: Math.max(0, Math.min(600, Math.round(msg.voiceDurationSec ?? 0))),
      ...(safeVoiceAudio ? { voiceAudioDataUrl: safeVoiceAudio } : {}),
      timestampLabel,
      createdAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.CREATE, path);
  }
}

export async function triggerSyncedSos(
  roomId: string,
  sender: {
    uid: string;
    fullName: string;
    vehicleDetail: string;
    latitude: number;
    longitude: number;
    locationText: string;
    triggeredAtLabel: string;
  }
): Promise<void> {
  const path = `rooms/${roomId}`;
  try {
    await updateDoc(doc(db, 'rooms', roomId), {
      sosActive: true,
      sosSenderUid: sender.uid,
      sosSenderName: sender.fullName.slice(0, 80),
      sosSenderVehicle: sender.vehicleDetail.slice(0, 80),
      sosLat: sender.latitude,
      sosLng: sender.longitude,
      sosLocationText: sender.locationText.slice(0, 160),
      sosTriggeredAtLabel: sender.triggeredAtLabel.slice(0, 32),
      updatedAt: serverTimestamp(),
    });
    await updateSyncedMemberCondition(roomId, sender.uid, 'SOS');
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function resolveSyncedSos(
  roomId: string,
  senderUid: string
): Promise<void> {
  const path = `rooms/${roomId}`;
  try {
    await updateDoc(doc(db, 'rooms', roomId), {
      sosActive: false,
      sosSenderUid: '',
      sosSenderName: '',
      sosSenderVehicle: '',
      sosLat: 0,
      sosLng: 0,
      sosLocationText: '',
      sosTriggeredAtLabel: '',
      updatedAt: serverTimestamp(),
    });
    if (senderUid && senderUid === auth.currentUser?.uid) {
      await updateSyncedMemberCondition(roomId, senderUid, 'AMAN');
    }
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function sendPriorityRoomBroadcast(
  roomId: string,
  payload: {
    id: string;
    senderUid: string;
    senderName: string;
    senderVehicle: string;
    senderAvatarPreset: AvatarPreset;
    title: string;
    message: string;
    atLabel: string;
  }
): Promise<void> {
  const path = `rooms/${roomId}`;
  const cleanId = payload.id.replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 64) || `brd-${Date.now()}`;
  const cleanTitle = (payload.title.trim() || 'Pengumuman Prioritas').slice(0, 80);
  const cleanMsg = payload.message.trim().slice(0, 280);
  const cleanSender = (payload.senderName.trim() || 'Ketua Rombongan').slice(0, 80);
  const cleanAt = (payload.atLabel.trim() || 'Baru saja').slice(0, 16);
  if (!cleanMsg) {
    throw new Error('Isi pesan broadcast tidak boleh kosong.');
  }

  try {
    const batch = writeBatch(db);
    batch.update(doc(db, 'rooms', roomId), {
      priorityBroadcastActive: true,
      priorityBroadcastId: cleanId,
      priorityBroadcastTitle: cleanTitle,
      priorityBroadcastMessage: cleanMsg,
      priorityBroadcastSenderName: cleanSender,
      priorityBroadcastAtLabel: cleanAt,
      updatedAt: serverTimestamp(),
    });
    batch.set(doc(db, 'rooms', roomId, 'messages', cleanId), {
      id: cleanId,
      roomId,
      senderUid: payload.senderUid,
      senderName: cleanSender,
      senderVehicle: (payload.senderVehicle || '').slice(0, 80),
      senderAvatarPreset: payload.senderAvatarPreset || 'RIDER_CAPTAIN',
      type: 'BROADCAST',
      textContent: `[${cleanTitle}] ${cleanMsg}`.slice(0, 500),
      voiceDurationSec: 0,
      timestampLabel: cleanAt,
      createdAt: serverTimestamp(),
    });
    await batch.commit();
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, path);
  }
}

export async function clearPriorityRoomBroadcast(roomId: string): Promise<void> {
  const path = `rooms/${roomId}`;
  try {
    await updateDoc(doc(db, 'rooms', roomId), {
      priorityBroadcastActive: false,
      priorityBroadcastTitle: '',
      priorityBroadcastMessage: '',
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function finishSyncedRoom(roomId: string): Promise<void> {
  const cleanRoomId = roomId.trim().toUpperCase();
  const path = `rooms/${cleanRoomId}`;
  try {
    await updateDoc(doc(db, 'rooms', cleanRoomId), {
      status: 'FINISHED',
      updatedAt: serverTimestamp(),
    });
    try {
      const metaRef = doc(db, 'room_join_meta', cleanRoomId);
      const metaSnap = await getDoc(metaRef);
      if (metaSnap.exists()) {
        await updateDoc(metaRef, {
          status: 'FINISHED',
          updatedAt: serverTimestamp(),
        });
      }
    } catch {
      // ignore non-critical join meta sync error on finish
    }
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}
