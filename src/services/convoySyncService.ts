import {
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocFromServer,
  getDocs,
  increment,
  onSnapshot,
  query,
  runTransaction,
  serverTimestamp,
  setDoc,
  Timestamp,
  updateDoc,
  where,
  writeBatch,
} from 'firebase/firestore';
import {
  auth,
  db,
  handleFirestoreError,
  OperationType,
} from '../firebase';
import {
  AdminRoomOverview,
  AdminTravelPermissions,
  AdminUserSummary,
  AuthProviderId,
  AvatarPreset,
  ChatMessageType,
  ConnectionStatus,
  ConvoyMember,
  ConvoyRouteConfig,
  DestinationStop,
  FamilyGrantRecord,
  FamilyLinkRecord,
  FamilyMonitorSnapshot,
  GlobalAppConfig,
  MemberConditionStatus,
  MyStaffAccessState,
  PlanTier,
  RestCheckpoint,
  RoomActivityItem,
  RoomActivityMemberProgress,
  RoomCreationUsage,
  RoomMessage,
  RouteInstruction,
  RoutePoint,
  RoutePreference,
  SosEmergencyState,
  StaffAccessEntry,
  StaffAccessRole,
  SubscriptionPaymentSource,
  SubscriptionStatus,
  TourRoom,
  TripHistoryRecord,
  UserPresenceRecord,
  UserRole,
  UserSubscription,
  VehicleProfile,
  VehicleType,
} from '../types/convoy';
import {
  FREE_ROOM_DURATION_MS,
  getCurrentUtcMonthKey,
  getPlanEntitlements,
  resolveEffectivePlanTier,
} from '../data/subscriptionPlans';
import {
  compactInstructionsForSync,
  decodePolyline,
  downsampleRoutePoints,
  encodePolyline,
} from '../utils/geo';

const EMAIL_PROFILE_PREFIX = 'safartracking_email_profile_v1:';
const ACTIVE_SESSION_KEY = 'safartracking_active_session_v1';

export interface StoredLocalSession {
  fullName: string;
  email: string;
  authProvider: AuthProviderId;
  instagramHandle?: string;
}

export function normalizeProfileEmail(email?: string | null): string {
  return (email || '').trim().toLowerCase();
}

export function saveProfileByEmail(
  email: string | undefined | null,
  profile: VehicleProfile
): void {
  const norm = normalizeProfileEmail(email || profile.email);
  if (!norm || typeof window === 'undefined') return;
  try {
    const payload: VehicleProfile = {
      ...profile,
      email: norm,
      avatarPhotoUrl:
        profile.avatarPhotoUrl && profile.avatarPhotoUrl.length <= 120000
          ? profile.avatarPhotoUrl
          : undefined,
    };
    window.localStorage.setItem(
      `${EMAIL_PROFILE_PREFIX}${norm}`,
      JSON.stringify(payload)
    );
  } catch {
    // Ignore quota errors on localStorage
  }
}

export function loadProfileByEmail(
  email: string | undefined | null
): VehicleProfile | null {
  const norm = normalizeProfileEmail(email);
  if (!norm || typeof window === 'undefined') return null;
  try {
    const raw = window.localStorage.getItem(`${EMAIL_PROFILE_PREFIX}${norm}`);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<VehicleProfile>;
    return {
      fullName: String(parsed.fullName || ''),
      email: normalizeProfileEmail(parsed.email || norm),
      authProvider: (parsed.authProvider || 'email') as AuthProviderId,
      clubName: String(parsed.clubName || ''),
      homeCity: String(parsed.homeCity || ''),
      bio: String(parsed.bio || ''),
      instagramHandle: String(parsed.instagramHandle || ''),
      vehicleType: parsed.vehicleType === 'MOTOR' ? 'MOTOR' : 'MOBIL',
      vehicleDetail: String(parsed.vehicleDetail || ''),
      licensePlate: String(parsed.licensePlate || ''),
      emergencyContact: String(parsed.emergencyContact || ''),
      avatarPreset: (parsed.avatarPreset || 'HELMET_TOURING') as AvatarPreset,
      avatarPhotoUrl:
        typeof parsed.avatarPhotoUrl === 'string' && parsed.avatarPhotoUrl.length > 0
          ? parsed.avatarPhotoUrl
          : undefined,
    };
  } catch {
    return null;
  }
}

export function saveLocalSession(session: StoredLocalSession | null): void {
  if (typeof window === 'undefined') return;
  try {
    if (!session) {
      window.localStorage.removeItem(ACTIVE_SESSION_KEY);
    } else {
      window.localStorage.setItem(ACTIVE_SESSION_KEY, JSON.stringify(session));
    }
  } catch {
    // Ignore storage error
  }
}

export function loadLocalSession(): StoredLocalSession | null {
  if (typeof window === 'undefined') return null;
  try {
    const raw = window.localStorage.getItem(ACTIVE_SESSION_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<StoredLocalSession>;
    if (!parsed.fullName && !parsed.email) return null;
    return {
      fullName: String(parsed.fullName || 'Jamaah Safar'),
      email: normalizeProfileEmail(parsed.email),
      authProvider: (parsed.authProvider || 'local') as AuthProviderId,
      instagramHandle: parsed.instagramHandle ? String(parsed.instagramHandle) : undefined,
    };
  } catch {
    return null;
  }
}

function toClockLabel(ts: unknown, fallback = 'Baru saja'): string {
  if (ts instanceof Timestamp) {
    const d = ts.toDate();
    return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
  }
  return fallback;
}

function toMillis(ts: unknown): number {
  if (ts instanceof Timestamp) return ts.toMillis();
  return Date.now();
}

export interface SyncedRoomSnapshot {
  room: Omit<TourRoom, 'members'> & { leaderUid: string; status: 'ACTIVE' | 'FINISHED' };
  routeConfig: ConvoyRouteConfig;
  sosState: SosEmergencyState;
}

function sanitizeAuthProvider(provider?: string): AuthProviderId {
  if (
    provider === 'google' ||
    provider === 'facebook' ||
    provider === 'instagram' ||
    provider === 'email' ||
    provider === 'local'
  ) {
    return provider;
  }
  return 'google';
}

export async function saveUserPrivateProfile(
  uid: string,
  profile: VehicleProfile
): Promise<void> {
  const path = `users/${uid}`;
  const docRef = doc(db, 'users', uid);
  const safePhoto =
    profile.avatarPhotoUrl && profile.avatarPhotoUrl.length <= 120000
      ? profile.avatarPhotoUrl
      : '';

  const mutableFields = {
    email: normalizeProfileEmail(profile.email).slice(0, 160),
    authProvider: sanitizeAuthProvider(profile.authProvider),
    fullName: (profile.fullName.trim() || 'Jamaah Safar').slice(0, 80),
    clubName: (profile.clubName || '').trim().slice(0, 80),
    homeCity: (profile.homeCity || '').trim().slice(0, 80),
    bio: (profile.bio || '').trim().slice(0, 240),
    instagramHandle: (profile.instagramHandle || '').trim().slice(0, 60),
    avatarPhotoUrl: safePhoto,
    vehicleType: profile.vehicleType,
    vehicleDetail: (profile.vehicleDetail.trim() || '').slice(0, 80),
    licensePlate: (profile.licensePlate.trim() || '').slice(0, 24),
    passportNumber: (profile.passportNumber || '').trim().toUpperCase().slice(0, 32),
    emergencyContact: (profile.emergencyContact.trim() || '').slice(0, 40),
    avatarPreset: (profile.avatarPreset || 'HELMET_TOURING').slice(0, 40),
  };

  try {
    const existingSnap = await getDoc(docRef);
    if (!existingSnap.exists()) {
      await setDoc(docRef, {
        uid,
        ...mutableFields,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
    } else {
      await updateDoc(docRef, {
        ...mutableFields,
        updatedAt: serverTimestamp(),
      });
    }
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, path);
  }
}

export async function loadUserPrivateProfile(
  uid: string
): Promise<VehicleProfile | null> {
  const path = `users/${uid}`;
  try {
    const snap = await getDoc(doc(db, 'users', uid));
    if (!snap.exists()) return null;
    const data = snap.data();
    const photo = typeof data.avatarPhotoUrl === 'string' && data.avatarPhotoUrl.length > 0
      ? data.avatarPhotoUrl
      : undefined;
    return {
      fullName: String(data.fullName || ''),
      email: normalizeProfileEmail(typeof data.email === 'string' ? data.email : ''),
      authProvider: sanitizeAuthProvider(
        typeof data.authProvider === 'string' ? data.authProvider : undefined
      ),
      clubName: String(data.clubName || ''),
      homeCity: String(data.homeCity || ''),
      bio: String(data.bio || ''),
      instagramHandle: String(data.instagramHandle || ''),
      vehicleType: (data.vehicleType === 'MOTOR' ? 'MOTOR' : 'MOBIL') as VehicleType,
      vehicleDetail: String(data.vehicleDetail || ''),
      licensePlate: String(data.licensePlate || ''),
      passportNumber: String(data.passportNumber || ''),
      emergencyContact: String(data.emergencyContact || ''),
      avatarPreset: (data.avatarPreset || 'HELMET_TOURING') as AvatarPreset,
      avatarPhotoUrl: photo,
    };
  } catch (error) {
    handleFirestoreError(error, OperationType.GET, path);
  }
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

const ROOM_PASSWORD_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

function randomAlphabetString(alphabet: string, length: number): string {
  const safeLen = Math.max(1, Math.round(length));
  const charCount = alphabet.length;
  const maxUnbiased = Math.floor(0x100000000 / charCount) * charCount;
  let out = '';

  if (typeof crypto !== 'undefined' && typeof crypto.getRandomValues === 'function') {
    const buf = new Uint32Array(safeLen * 2);
    while (out.length < safeLen) {
      crypto.getRandomValues(buf);
      for (let i = 0; i < buf.length && out.length < safeLen; i += 1) {
        if (buf[i] < maxUnbiased) {
          out += alphabet[buf[i] % charCount];
        }
      }
    }
    return out;
  }

  for (let i = 0; i < safeLen; i += 1) {
    out += alphabet[Math.floor(Math.random() * charCount)];
  }
  return out;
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
    handleFirestoreError(error, OperationType.GET, `room_creation_usage/${usageId}`);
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
          where('status', '==', 'ACTIVE')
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

  const waypoints = routeConfig.waypoints;
  const origin = waypoints[0] ?? { latitude: initialLat, longitude: initialLng };
  const dest = waypoints[waypoints.length - 1] ?? {
    latitude: 21.4225,
    longitude: 39.8262,
  };
  const encodedPolyline = encodePolyline(
    waypoints.map((w) => ({ lat: w.latitude, lng: w.longitude }))
  ).slice(0, 16000);

  const routePreference: RoutePreference =
    routeConfig.routePreference === 'shortest' || routeConfig.routePreference === 'no_toll'
      ? routeConfig.routePreference
      : 'fastest';
  const routeInstructions = compactInstructionsForSync(routeConfig.routeInstructions, 50);
  const destinationStops = sanitizeDestinationStops(routeConfig.destinationStops).slice(
    0,
    entitlements.maxDestinationStops
  );

  const normalizedPassword = (roomPassword ?? '').trim().slice(0, 32) || generateRandomRoomPassword();
  const passwordHash = await computeRoomPasswordHash(normalizedPassword);
  const roomPath = `rooms/${roomId}`;
  const metaPath = `room_join_meta/${roomId}`;
  const roomPayload = {
    roomId,
    roomTitle: (roomTitle.trim() || 'Rombongan Umroh').slice(0, 100),
    roomPassword: normalizedPassword,
    leaderUid,
    coMutawwifUids: [],
    coLeaderUid: '',
    actingLeaderUid: leaderUid,
    leaderTroubleActive: false,
    leaderTroubleReason: '',
    destinationName: (routeConfig.destinationName.trim() || 'Titik Tujuan').slice(0, 120),
    destinationAddress: (
      routeConfig.destinationAddress.trim() ||
      `${dest.latitude.toFixed(4)}, ${dest.longitude.toFixed(4)}`
    ).slice(0, 240),
    ...(destinationStops.length > 0 ? { destinationStops } : {}),
    destLat: dest.latitude,
    destLng: dest.longitude,
    originName: (routeConfig.originName || 'Titik Keberangkatan').slice(0, 120),
    originAddress: (
      routeConfig.originAddress ||
      `${origin.latitude.toFixed(4)}, ${origin.longitude.toFixed(4)}`
    ).slice(0, 240),
    originLat: origin.latitude,
    originLng: origin.longitude,
    encodedPolyline,
    routePreference,
    routeInstructions,
    totalRouteMeters: Math.max(100, Math.min(5000000, Math.round(routeConfig.totalRouteMeters))),
    estimatedDurationMillis: Math.max(
      0,
      Math.min(604800000, Math.round(routeConfig.estimatedDurationMillis ?? 0))
    ),
    offRouteToleranceMeters: Math.max(
      10,
      Math.min(5000, Math.round(routeConfig.offRouteToleranceMeters))
    ),
    maxStragglerDistanceMeters: Math.max(
      100,
      Math.min(50000, Math.round(routeConfig.maxStragglerDistanceMeters))
    ),
    soundAlertEnabled: Boolean(routeConfig.soundAlertEnabled),
    status: 'ACTIVE',
    ownerPlanTier: effectiveTier,
    maxMembersAllowed: entitlements.maxMembersPerRoom,
    memberCount: 1,
    expiresAtMs,
    sosActive: false,
    sosSenderUid: '',
    sosSenderName: '',
    sosSenderVehicle: '',
    sosLat: 0,
    sosLng: 0,
    sosLocationText: '',
    sosTriggeredAtLabel: '',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
  const roomJoinMetaPayload = {
    roomId,
    leaderUid,
    status: 'ACTIVE',
    ownerPlanTier: effectiveTier,
    maxMembersAllowed: entitlements.maxMembersPerRoom,
    expiresAtMs,
    requiresPassword: normalizedPassword.length > 0,
    passwordHash,
    updatedAt: serverTimestamp(),
  };
  const usagePayload = {
    uid: leaderUid,
    monthKey,
    roomsCreatedCount: currentRoomsCreated + 1,
    lastRoomId: roomId,
    updatedAt: serverTimestamp(),
  };

  if (isAdminUser) {
    try {
      const adminBatch = writeBatch(db);
      adminBatch.set(doc(db, 'rooms', roomId), roomPayload);
      adminBatch.set(doc(db, 'room_join_meta', roomId), roomJoinMetaPayload);
      await adminBatch.commit();
    } catch (error) {
      handleFirestoreError(error, OperationType.CREATE, `${roomPath}+${metaPath}`);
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
  try {
    await setDoc(doc(db, 'rooms', roomId, 'members', leaderUid), {
      uid: leaderUid,
      roomId,
      fullName: (profile.fullName.trim() || 'Mutawwif').slice(0, 80),
      vehicleType: profile.vehicleType,
      vehicleDetail: (
        profile.vehicleDetail.trim() ||
        (profile.vehicleType === 'MOBIL' ? 'Bus Rombongan' : 'Jalan Kaki')
      ).slice(0, 80),
      licensePlate: (profile.licensePlate.trim() || 'KLOTER-01').slice(0, 24),
      role: 'TOUR_LEADER',
      isSweeper: false,
      avatarPreset: profile.avatarPreset || 'RIDER_CAPTAIN',
      conditionStatus: 'AMAN',
      connectionStatus: 'CONNECTED',
      lastLocationText: 'GPS Aktif',
      latitude: initialLat,
      longitude: initialLng,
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
    where('roomId', '==', roomId)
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
    where('roomId', '==', roomId)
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
  }
): Promise<void> {
  const path = `rooms/${roomId}/members/${uid}`;
  try {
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
      connectionStatus: 'CONNECTED',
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

export async function saveTripRecordToFirestore(
  uid: string,
  record: TripHistoryRecord
): Promise<void> {
  const safeId = record.id.replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 64) || `trip-${Date.now()}`;
  const path = `users/${uid}/trips/${safeId}`;
  const geoPoints = record.waypoints
    .filter((pt) => Number.isFinite(pt.latitude) && Number.isFinite(pt.longitude) && (Math.abs(pt.latitude) > 0.001 || Math.abs(pt.longitude) > 0.001))
    .slice(0, 140)
    .map((pt) => ({ lat: pt.latitude, lng: pt.longitude }));
  const encodedPolyline = geoPoints.length >= 2 ? encodePolyline(geoPoints).slice(0, 16384) : '';
  const compactParticipants = record.participants.slice(0, 40).map((p) => ({
    id: String(p.id || '').slice(0, 128),
    fullName: (String(p.fullName || 'Jamaah').trim() || 'Jamaah').slice(0, 80),
    vehicleType: p.vehicleType === 'MOTOR' ? 'MOTOR' : 'MOBIL',
    vehicleDetail: String(p.vehicleDetail || '').slice(0, 80),
    licensePlate: String(p.licensePlate || '').slice(0, 24),
    role: p.role === 'TOUR_LEADER' ? 'TOUR_LEADER' : 'MEMBER',
    isSweeper: Boolean(p.isSweeper),
    avatarPreset: String(p.avatarPreset || 'HELMET_TOURING').slice(0, 40),
  }));
  try {
    await setDoc(doc(db, 'users', uid, 'trips', safeId), {
      id: safeId,
      ownerUid: uid,
      roomId: record.roomId.slice(0, 32),
      tourTitle: record.tourTitle.slice(0, 100),
      dateLabel: record.dateLabel.slice(0, 32),
      timeRangeLabel: record.timeRangeLabel.slice(0, 32),
      durationLabel: record.durationLabel.slice(0, 32),
      durationMinutes: Math.max(0, Math.min(10080, Math.round(record.durationMinutes))),
      distanceKm: Math.max(0, Math.min(20000, Number(record.distanceKm))),
      avgSpeedKmh: Math.max(0, Math.min(350, Math.round(record.avgSpeedKmh))),
      maxSpeedKmh: Math.max(0, Math.min(350, Math.round(record.maxSpeedKmh))),
      userRole: record.userRole,
      destinationName: record.destinationName.slice(0, 120),
      destinationAddress: record.destinationAddress.slice(0, 240),
      encodedPolyline,
      participants: compactParticipants,
      createdAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.CREATE, path);
  }
}

export async function loadUserTripsFromFirestore(
  uid: string
): Promise<TripHistoryRecord[]> {
  const path = `users/${uid}/trips`;
  try {
    const q = query(
      collection(db, 'users', uid, 'trips'),
      where('ownerUid', '==', uid)
    );
    const snap = await getDocs(q);
    return snap.docs
      .map((docSnap) => {
        const d = docSnap.data();
        const encoded = typeof d.encodedPolyline === 'string' ? d.encodedPolyline : '';
        const decodedPoints = encoded ? decodePolyline(encoded) : [];
        const restoredWaypoints: RoutePoint[] =
          decodedPoints.length >= 2 ? downsampleRoutePoints(decodedPoints, 120) : [];
        const rawParticipants = Array.isArray(d.participants) ? d.participants : [];
        const restoredParticipants = rawParticipants
          .filter((item): item is Record<string, unknown> => Boolean(item && typeof item === 'object'))
          .slice(0, 40)
          .map((item, idx) => ({
            id: String(item.id || `p-${idx}`),
            fullName: String(item.fullName || 'Jamaah'),
            vehicleType: (item.vehicleType === 'MOTOR' ? 'MOTOR' : 'MOBIL') as VehicleType,
            vehicleDetail: String(item.vehicleDetail || ''),
            licensePlate: String(item.licensePlate || ''),
            role: (item.role === 'TOUR_LEADER' ? 'TOUR_LEADER' : 'MEMBER') as UserRole,
            isSweeper: Boolean(item.isSweeper),
            avatarPreset: (item.avatarPreset || 'HELMET_TOURING') as AvatarPreset,
          }));
        return {
          sortMs: toMillis(d.createdAt),
          record: {
            id: String(d.id || docSnap.id),
            roomId: String(d.roomId || ''),
            tourTitle: String(d.tourTitle || ''),
            dateLabel: String(d.dateLabel || ''),
            timeRangeLabel: String(d.timeRangeLabel || ''),
            durationLabel: String(d.durationLabel || ''),
            durationMinutes: Number(d.durationMinutes || 0),
            distanceKm: Number(d.distanceKm || 0),
            avgSpeedKmh: Number(d.avgSpeedKmh || 0),
            maxSpeedKmh: Number(d.maxSpeedKmh || 0),
            userRole: (d.userRole === 'TOUR_LEADER' ? 'TOUR_LEADER' : 'MEMBER') as UserRole,
            destinationName: String(d.destinationName || ''),
            destinationAddress: String(d.destinationAddress || ''),
            waypoints: restoredWaypoints,
            visitedCheckpoints: [],
            participants: restoredParticipants,
          } satisfies TripHistoryRecord,
        };
      })
      .sort((a, b) => b.sortMs - a.sortMs)
      .map((item) => item.record);
  } catch (error) {
    handleFirestoreError(error, OperationType.LIST, path);
  }
}

// --- Admin Backend, Global Config & Active Presence Monitoring ---

export const ADMIN_EMAIL = 'ekie.ray@gmail.com';

export function isAdminEmailAddress(email?: string | null): boolean {
  return normalizeProfileEmail(email) === ADMIN_EMAIL;
}

export function isVerifiedAdminSession(
  user?: { email?: string | null; emailVerified?: boolean } | null
): boolean {
  return Boolean(
    user &&
      normalizeProfileEmail(user.email) === ADMIN_EMAIL &&
      user.emailVerified === true
  );
}

export const FULL_STAFF_PERMISSIONS: AdminTravelPermissions = {
  umrahBookings: true,
  umrahPackages: true,
  storeOrders: true,
  storeCatalog: true,
  convoyMonitor: true,
  featureVisibility: true,
  canCreateRooms: true,
};

export const EMPTY_STAFF_PERMISSIONS: AdminTravelPermissions = {
  umrahBookings: false,
  umrahPackages: false,
  storeOrders: false,
  storeCatalog: false,
  convoyMonitor: false,
  featureVisibility: false,
  canCreateRooms: false,
};

export const DEFAULT_ADMIN_TRAVEL_PERMISSIONS: AdminTravelPermissions = {
  umrahBookings: true,
  umrahPackages: true,
  storeOrders: true,
  storeCatalog: true,
  convoyMonitor: false,
  featureVisibility: false,
  canCreateRooms: false,
};

export function normalizeAdminTravelPermissions(
  raw?: Partial<AdminTravelPermissions> | Record<string, unknown> | null
): AdminTravelPermissions {
  const src = (raw && typeof raw === 'object' ? raw : {}) as Record<string, unknown>;
  return {
    umrahBookings: Boolean(src.umrahBookings),
    umrahPackages: Boolean(src.umrahPackages),
    storeOrders: Boolean(src.storeOrders),
    storeCatalog: Boolean(src.storeCatalog),
    convoyMonitor: Boolean(src.convoyMonitor),
    featureVisibility: Boolean(src.featureVisibility),
    canCreateRooms: Boolean(src.canCreateRooms),
  };
}

export function isVerifiedFullAdmin(
  user?: { email?: string | null; emailVerified?: boolean } | null,
  staffAccess?: MyStaffAccessState | null
): boolean {
  if (isVerifiedAdminSession(user)) return true;
  return Boolean(
    user &&
      user.emailVerified === true &&
      staffAccess &&
      staffAccess.active &&
      staffAccess.role === 'CO_SUPER_ADMIN'
  );
}

export function isVerifiedTravelAdmin(
  user?: { email?: string | null; emailVerified?: boolean } | null,
  staffAccess?: MyStaffAccessState | null
): boolean {
  return Boolean(
    user &&
      user.emailVerified === true &&
      staffAccess &&
      staffAccess.active &&
      staffAccess.role === 'ADMIN_TRAVEL'
  );
}

async function checkCallerHasFullAdminPrivilege(): Promise<boolean> {
  const user = auth.currentUser;
  if (!user) return false;
  if (isVerifiedAdminSession(user)) return true;
  if (!user.emailVerified || !user.email) return false;
  try {
    const hash = await computeEmailSha256Hex(user.email);
    const snap = await getDoc(doc(db, 'staff_access_hashes', hash));
    if (!snap.exists()) return false;
    const d = snap.data();
    return d?.active === true && d?.role === 'CO_SUPER_ADMIN';
  } catch {
    return false;
  }
}

async function checkCallerHasConvoyMonitorPrivilege(): Promise<boolean> {
  const user = auth.currentUser;
  if (!user) return false;
  if (isVerifiedAdminSession(user)) return true;
  if (!user.emailVerified || !user.email) return false;
  try {
    const hash = await computeEmailSha256Hex(user.email);
    const snap = await getDoc(doc(db, 'staff_access_hashes', hash));
    if (!snap.exists()) return false;
    const d = snap.data();
    if (d?.active !== true) return false;
    if (d?.role === 'CO_SUPER_ADMIN') return true;
    return d?.role === 'ADMIN_TRAVEL' && Boolean(d?.permissions?.convoyMonitor);
  } catch {
    return false;
  }
}

export const DEFAULT_GLOBAL_APP_CONFIG: GlobalAppConfig = {
  configId: 'global',
  defaultOffRouteToleranceMeters: 75,
  defaultMaxStragglerDistanceMeters: 1000,
  defaultSoundAlertEnabled: true,
  maintenanceMode: false,
  maintenanceMessage:
    'Aplikasi sedang dalam pemeliharaan berkala. Mohon tunggu beberapa saat.',
  announcementActive: false,
  announcementTitle: 'Info Safar Tracking',
  announcementMessage: '',
  allowGuestMode: true,
  allowNewRooms: true,
  publicWebBaseUrl: '',
  hideStore: false,
  hideManasikGuide: false,
  hidePrayerGuide: false,
  hideManasikAssistant: false,
  hideTripHistory: false,
  hideUmrahBooking: false,
};

function sanitizePublicWebBaseUrl(raw: unknown): string {
  if (typeof raw !== 'string') return '';
  const trimmed = raw.trim().replace(/\/+$/, '');
  if (!trimmed) return '';
  if (!/^https?:\/\/[^/\s]+/i.test(trimmed)) return '';
  try {
    const parsed = new URL(trimmed);
    return `${parsed.protocol}//${parsed.host}`.slice(0, 200);
  } catch {
    return '';
  }
}

export function subscribeToGlobalAppConfig(
  callback: (config: GlobalAppConfig) => void
): () => void {
  return onSnapshot(
    doc(db, 'app_config', 'global'),
    (snap) => {
      if (!snap.exists()) {
        callback(DEFAULT_GLOBAL_APP_CONFIG);
        return;
      }
      const d = snap.data();
      callback({
        configId: 'global',
        defaultOffRouteToleranceMeters: Math.max(
          10,
          Math.min(5000, Number(d.defaultOffRouteToleranceMeters ?? 75))
        ),
        defaultMaxStragglerDistanceMeters: Math.max(
          100,
          Math.min(50000, Number(d.defaultMaxStragglerDistanceMeters ?? 1000))
        ),
        defaultSoundAlertEnabled: Boolean(d.defaultSoundAlertEnabled ?? true),
        maintenanceMode: Boolean(d.maintenanceMode),
        maintenanceMessage: String(
          d.maintenanceMessage || DEFAULT_GLOBAL_APP_CONFIG.maintenanceMessage
        ),
        announcementActive: Boolean(d.announcementActive),
        announcementTitle: String(d.announcementTitle || 'Info Safar Tracking'),
        announcementMessage: String(d.announcementMessage || ''),
        allowGuestMode: Boolean(d.allowGuestMode ?? true),
        allowNewRooms: Boolean(d.allowNewRooms ?? true),
        publicWebBaseUrl: sanitizePublicWebBaseUrl(d.publicWebBaseUrl),
        hideStore: Boolean(d.hideStore ?? false),
        hideManasikGuide: Boolean(d.hideManasikGuide ?? false),
        hidePrayerGuide: Boolean(d.hidePrayerGuide ?? false),
        hideManasikAssistant: Boolean(d.hideManasikAssistant ?? false),
        hideTripHistory: Boolean(d.hideTripHistory ?? false),
        hideUmrahBooking: Boolean(d.hideUmrahBooking ?? false),
        updatedByUid: typeof d.updatedByUid === 'string' ? d.updatedByUid : undefined,
        updatedAtLabel: toClockLabel(d.updatedAt, 'Baru saja'),
      });
    },
    (error) => {
      console.warn('Gagal membaca pengaturan global:', error);
      callback(DEFAULT_GLOBAL_APP_CONFIG);
    }
  );
}

export async function saveGlobalAppConfig(
  uid: string,
  config: GlobalAppConfig
): Promise<void> {
  const path = 'app_config/global';
  try {
    await setDoc(doc(db, 'app_config', 'global'), {
      configId: 'global',
      defaultOffRouteToleranceMeters: Math.max(
        10,
        Math.min(5000, Math.round(config.defaultOffRouteToleranceMeters || 75))
      ),
      defaultMaxStragglerDistanceMeters: Math.max(
        100,
        Math.min(50000, Math.round(config.defaultMaxStragglerDistanceMeters || 1000))
      ),
      defaultSoundAlertEnabled: Boolean(config.defaultSoundAlertEnabled),
      maintenanceMode: Boolean(config.maintenanceMode),
      maintenanceMessage: (config.maintenanceMessage || '').trim().slice(0, 240),
      announcementActive: Boolean(config.announcementActive),
      announcementTitle: (config.announcementTitle || '').trim().slice(0, 80),
      announcementMessage: (config.announcementMessage || '').trim().slice(0, 240),
      allowGuestMode: Boolean(config.allowGuestMode),
      allowNewRooms: Boolean(config.allowNewRooms),
      publicWebBaseUrl: sanitizePublicWebBaseUrl(config.publicWebBaseUrl),
      hideStore: Boolean(config.hideStore),
      hideManasikGuide: Boolean(config.hideManasikGuide),
      hidePrayerGuide: Boolean(config.hidePrayerGuide),
      hideManasikAssistant: Boolean(config.hideManasikAssistant),
      hideTripHistory: Boolean(config.hideTripHistory),
      hideUmrahBooking: Boolean(config.hideUmrahBooking),
      updatedByUid: uid,
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, path);
  }
}

export async function publishUserPresence(
  uid: string,
  payload: {
    fullName: string;
    email: string;
    isTraveling: boolean;
    activeRoomId: string;
    speedKmh: number;
  }
): Promise<void> {
  const path = `presence/${uid}`;
  try {
    await setDoc(doc(db, 'presence', uid), {
      uid,
      fullName: (payload.fullName.trim() || 'Jamaah Safar').slice(0, 80),
      email: normalizeProfileEmail(payload.email).slice(0, 160),
      platform: 'web',
      isTraveling: Boolean(payload.isTraveling),
      activeRoomId: (payload.activeRoomId || '').trim().slice(0, 32),
      speedKmh: Math.max(0, Math.min(350, Math.round(payload.speedKmh || 0))),
      lastSeenAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, path);
  }
}

export function subscribeToAdminMonitoring(callbacks: {
  onPresence: (items: UserPresenceRecord[]) => void;
  onRooms: (rooms: AdminRoomOverview[]) => void;
  onUsers: (users: AdminUserSummary[]) => void;
  onError: (msg: string) => void;
}): () => void {
  const memberUnsubs = new Map<string, () => void>();
  let latestRoomsBase: Omit<AdminRoomOverview, 'members'>[] = [];
  const membersByRoom = new Map<string, ConvoyMember[]>();

  const emitRooms = () => {
    const combined: AdminRoomOverview[] = latestRoomsBase
      .map((r) => ({
        ...r,
        members: membersByRoom.get(r.roomId) || [],
      }))
      .sort((a, b) => {
        if (a.status !== b.status) return a.status === 'ACTIVE' ? -1 : 1;
        return b.updatedAtMs - a.updatedAtMs;
      });
    callbacks.onRooms(combined);
  };

  const unsubPresence = onSnapshot(
    collection(db, 'presence'),
    (snap) => {
      const list: UserPresenceRecord[] = snap.docs
        .map((docSnap) => {
          const d = docSnap.data();
          const seenMs = toMillis(d.lastSeenAt);
          return {
            uid: String(d.uid || docSnap.id),
            fullName: String(d.fullName || 'Jamaah'),
            email: String(d.email || ''),
            platform: (d.platform === 'android' ? 'android' : 'web') as 'web' | 'android',
            isTraveling: Boolean(d.isTraveling),
            activeRoomId: String(d.activeRoomId || ''),
            speedKmh: Number(d.speedKmh || 0),
            lastSeenMs: seenMs,
            lastSeenLabel: toClockLabel(d.lastSeenAt, 'Baru saja'),
          };
        })
        .sort((a, b) => b.lastSeenMs - a.lastSeenMs);
      callbacks.onPresence(list);
    },
    (err) => {
      callbacks.onError(`Gagal memuat presence aktif: ${err.message}`);
    }
  );

  const unsubUsers = onSnapshot(
    collection(db, 'users'),
    (snap) => {
      const list: AdminUserSummary[] = snap.docs.map((docSnap) => {
        const d = docSnap.data();
        return {
          uid: String(d.uid || docSnap.id),
          fullName: String(d.fullName || 'Jamaah Safar'),
          email: String(d.email || ''),
          authProvider: sanitizeAuthProvider(
            typeof d.authProvider === 'string' ? d.authProvider : 'google'
          ),
          clubName: String(d.clubName || ''),
          homeCity: String(d.homeCity || ''),
          vehicleType: (d.vehicleType === 'MOTOR' ? 'MOTOR' : 'MOBIL') as VehicleType,
          vehicleDetail: String(d.vehicleDetail || ''),
          licensePlate: String(d.licensePlate || ''),
          passportNumber: String(d.passportNumber || ''),
          avatarPreset: (d.avatarPreset || 'HELMET_TOURING') as AvatarPreset,
          avatarPhotoUrl:
            typeof d.avatarPhotoUrl === 'string' && d.avatarPhotoUrl.length > 0
              ? d.avatarPhotoUrl
              : undefined,
          updatedAtLabel: toClockLabel(d.updatedAt, '-'),
        };
      });
      callbacks.onUsers(list);
    },
    (err) => {
      callbacks.onError(`Gagal memuat daftar pengguna: ${err.message}`);
    }
  );

  const unsubRooms = onSnapshot(
    collection(db, 'rooms'),
    (snap) => {
      const activeIds = new Set<string>();
      latestRoomsBase = snap.docs.map((docSnap) => {
        const d = docSnap.data();
        const roomId = String(d.roomId || docSnap.id);
        activeIds.add(roomId);

        if (!memberUnsubs.has(roomId)) {
          const unsubM = onSnapshot(
            collection(db, 'rooms', roomId, 'members'),
            (mSnap) => {
              const members: ConvoyMember[] = mSnap.docs.map((mDoc, idx) => {
                const md = mDoc.data();
                return {
                  id: String(md.uid || mDoc.id),
                  fullName: String(md.fullName || 'Jamaah'),
                  vehicleType: (md.vehicleType === 'MOTOR' ? 'MOTOR' : 'MOBIL') as VehicleType,
                  vehicleDetail: String(md.vehicleDetail || ''),
                  licensePlate: String(md.licensePlate || ''),
                  emergencyContact: '',
                  role: (md.role === 'TOUR_LEADER' ? 'TOUR_LEADER' : 'MEMBER') as UserRole,
                  joinedAtLabel: toClockLabel(md.joinedAt, 'Aktif'),
                  isCurrentUser: false,
                  isSweeper: Boolean(md.isSweeper),
                  avatarPreset: (md.avatarPreset || 'HELMET_TOURING') as AvatarPreset,
                  conditionStatus: (md.conditionStatus || 'AMAN') as MemberConditionStatus,
                  connectionStatus: (md.connectionStatus || 'CONNECTED') as ConnectionStatus,
                  lastLocationText: String(md.lastLocationText || 'GPS Live'),
                  lastUpdatedLabel: toClockLabel(md.updatedAt, 'Baru saja'),
                  routeDistanceMeters: 0,
                  offRouteMeters: 0,
                  convoyOrderRank: idx + 1,
                  mapPosition: {
                    routeProgress: Number(md.routeProgress ?? 0),
                    xFraction: Number(md.xFraction ?? 0.5),
                    yFraction: Number(md.yFraction ?? 0.5),
                    latitude: Number(md.latitude ?? 0),
                    longitude: Number(md.longitude ?? 0),
                    speedKmh: Number(md.speedKmh ?? 0),
                    heading: Number(md.heading ?? 0),
                    accuracyMeters: Number(md.accuracyMeters ?? 20),
                  },
                };
              });
              membersByRoom.set(roomId, members);
              emitRooms();
            },
            () => {}
          );
          memberUnsubs.set(roomId, unsubM);
        }

        return {
          roomId,
          roomTitle: String(d.roomTitle || 'Rombongan Live'),
          leaderUid: String(d.leaderUid || ''),
          destinationName: String(d.destinationName || '-'),
          status: d.status === 'FINISHED' ? 'FINISHED' : 'ACTIVE',
          sosActive: Boolean(d.sosActive),
          sosSenderName: String(d.sosSenderName || ''),
          offRouteToleranceMeters: Number(d.offRouteToleranceMeters || 75),
          maxStragglerDistanceMeters: Number(d.maxStragglerDistanceMeters || 1000),
          createdAtLabel: toClockLabel(d.createdAt, '-'),
          updatedAtMs: toMillis(d.updatedAt),
          updatedAtLabel: toClockLabel(d.updatedAt, '-'),
          ownerPlanTier:
            d.ownerPlanTier === 'MONTHLY' || d.ownerPlanTier === 'ANNUAL' || d.ownerPlanTier === 'FREE'
              ? d.ownerPlanTier
              : undefined,
          maxMembersAllowed:
            typeof d.maxMembersAllowed === 'number' ? d.maxMembersAllowed : undefined,
          memberCount: typeof d.memberCount === 'number' ? d.memberCount : undefined,
          expiresAtMs: typeof d.expiresAtMs === 'number' ? d.expiresAtMs : undefined,
        };
      });

      for (const [rId, unsub] of memberUnsubs.entries()) {
        if (!activeIds.has(rId)) {
          unsub();
          memberUnsubs.delete(rId);
          membersByRoom.delete(rId);
        }
      }
      emitRooms();
    },
    (err) => {
      callbacks.onError(`Gagal memuat daftar grup rombongan: ${err.message}`);
    }
  );

  return () => {
    unsubPresence();
    unsubUsers();
    unsubRooms();
    memberUnsubs.forEach((unsub) => unsub());
    memberUnsubs.clear();
  };
}

export async function adminSetRoomStatus(
  roomId: string,
  status: 'ACTIVE' | 'FINISHED'
): Promise<void> {
  const cleanRoomId = roomId.trim().toUpperCase();
  const path = `rooms/${cleanRoomId}`;
  try {
    await updateDoc(doc(db, 'rooms', cleanRoomId), {
      status,
      updatedAt: serverTimestamp(),
    });
    try {
      const metaRef = doc(db, 'room_join_meta', cleanRoomId);
      const metaSnap = await getDoc(metaRef);
      if (metaSnap.exists()) {
        await updateDoc(metaRef, {
          status,
          updatedAt: serverTimestamp(),
        });
      }
    } catch {
      // ignore if meta doc does not exist
    }
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function adminResolveRoomSos(roomId: string): Promise<void> {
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
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function adminDeleteRoom(roomId: string): Promise<void> {
  const cleanRoomId = roomId.trim().toUpperCase();
  const path = `rooms/${cleanRoomId}`;
  try {
    await deleteDoc(doc(db, 'rooms', cleanRoomId));
    try {
      await deleteDoc(doc(db, 'room_join_meta', cleanRoomId));
    } catch {
      // ignore if meta doc does not exist
    }
  } catch (error) {
    handleFirestoreError(error, OperationType.DELETE, path);
  }
}

export function isValidTourLeaderEmail(rawEmail: string): boolean {
  const clean = normalizeProfileEmail(rawEmail);
  return /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(clean) && clean.length <= 160;
}

export async function computeEmailSha256Hex(rawEmail: string): Promise<string> {
  const normalized = normalizeProfileEmail(rawEmail);
  const bytes = new TextEncoder().encode(normalized);
  if (typeof globalThis !== 'undefined' && globalThis.crypto?.subtle) {
    const digest = await globalThis.crypto.subtle.digest('SHA-256', bytes);
    return Array.from(new Uint8Array(digest))
      .map((b) => b.toString(16).padStart(2, '0'))
      .join('');
  }
  throw new Error('Web Crypto SHA-256 tidak tersedia pada browser ini.');
}

export function subscribeToTourLeaderEligibility(
  rawEmail: string | null | undefined,
  callback: (isEligible: boolean) => void
): () => void {
  const email = normalizeProfileEmail(rawEmail);
  if (!email) {
    callback(false);
    return () => {};
  }
  if (isAdminEmailAddress(email)) {
    callback(true);
    return () => {};
  }
  let cancelled = false;
  let unsubSnap: (() => void) | null = null;
  computeEmailSha256Hex(email)
    .then((hash) => {
      if (cancelled) return;
      unsubSnap = onSnapshot(
        doc(db, 'tour_leader_hashes', hash),
        (snap) => {
          if (cancelled) return;
          callback(snap.exists() && snap.data()?.active !== false);
        },
        () => {
          if (!cancelled) callback(false);
        }
      );
    })
    .catch(() => {
      if (!cancelled) callback(false);
    });
  return () => {
    cancelled = true;
    unsubSnap?.();
  };
}

function sanitizeStaffAccessRole(raw: unknown): StaffAccessRole {
  if (raw === 'ADMIN_TRAVEL') return 'ADMIN_TRAVEL';
  if (raw === 'CO_SUPER_ADMIN') return 'CO_SUPER_ADMIN';
  return 'MUTAWWIF';
}

function resolveDefaultPermissionsForRole(
  role: StaffAccessRole,
  rawPerms?: Partial<AdminTravelPermissions> | Record<string, unknown> | null
): AdminTravelPermissions {
  if (role === 'CO_SUPER_ADMIN') return { ...FULL_STAFF_PERMISSIONS };
  if (role === 'MUTAWWIF') return { ...EMPTY_STAFF_PERMISSIONS, canCreateRooms: true };
  return normalizeAdminTravelPermissions(rawPerms ?? DEFAULT_ADMIN_TRAVEL_PERMISSIONS);
}

export function subscribeToStaffAccessList(
  onUpdate: (entries: StaffAccessEntry[]) => void,
  onError: (msg: string) => void
): () => void {
  const staffMap = new Map<string, StaffAccessEntry>();
  const legacyMap = new Map<string, StaffAccessEntry>();

  const emit = () => {
    const merged = new Map<string, StaffAccessEntry>();
    for (const [key, legacy] of legacyMap.entries()) {
      merged.set(key, legacy);
    }
    for (const [key, staff] of staffMap.entries()) {
      merged.set(key, staff);
    }
    const list = Array.from(merged.values()).sort((a, b) => b.createdAtMs - a.createdAtMs);
    onUpdate(list);
  };

  const unsubStaff = onSnapshot(
    collection(db, 'staff_access'),
    (snap) => {
      staffMap.clear();
      snap.docs.forEach((docSnap) => {
        const d = docSnap.data();
        const role = sanitizeStaffAccessRole(d.role);
        staffMap.set(docSnap.id, {
          id: String(d.id || docSnap.id),
          email: normalizeProfileEmail(String(d.email || '')),
          label: String(d.label || ''),
          role,
          permissions: resolveDefaultPermissionsForRole(role, d.permissions),
          active: d.active !== false,
          addedByUid: String(d.addedByUid || ''),
          createdAtLabel: toClockLabel(d.createdAt, 'Baru saja'),
          createdAtMs: toMillis(d.createdAt),
          source: 'STAFF_ACCESS',
        });
      });
      emit();
    },
    (err) => {
      onError(`Gagal memuat daftar akses staff: ${err.message}`);
    }
  );

  const unsubLegacy = onSnapshot(
    collection(db, 'tour_leaders'),
    (snap) => {
      legacyMap.clear();
      snap.docs.forEach((docSnap) => {
        const d = docSnap.data();
        legacyMap.set(docSnap.id, {
          id: String(d.id || docSnap.id),
          email: normalizeProfileEmail(String(d.email || '')),
          label: String(d.label || ''),
          role: 'MUTAWWIF',
          permissions: { ...EMPTY_STAFF_PERMISSIONS, canCreateRooms: true },
          active: true,
          addedByUid: String(d.addedByUid || ''),
          createdAtLabel: toClockLabel(d.createdAt, 'Baru saja'),
          createdAtMs: toMillis(d.createdAt),
          source: 'LEGACY_MUTAWWIF',
        });
      });
      emit();
    },
    (err) => {
      onError(`Gagal memuat daftar mutawwif: ${err.message}`);
    }
  );

  return () => {
    unsubStaff();
    unsubLegacy();
  };
}

export async function saveStaffAccessEntry(
  adminUid: string,
  input: {
    email: string;
    label?: string;
    role: StaffAccessRole;
    permissions?: Partial<AdminTravelPermissions>;
    active?: boolean;
  }
): Promise<void> {
  const email = normalizeProfileEmail(input.email);
  if (!isValidTourLeaderEmail(email)) {
    throw new Error('Format email staff tidak valid.');
  }
  if (isAdminEmailAddress(email)) {
    throw new Error('Email Super Admin Utama tidak perlu ditambahkan ke daftar staff.');
  }
  const label = (input.label || '').trim().slice(0, 80);
  const role = sanitizeStaffAccessRole(input.role);
  const permissions = resolveDefaultPermissionsForRole(role, input.permissions);
  const active = input.active !== false;
  const hash = await computeEmailSha256Hex(email);
  const path = `staff_access/${hash}`;

  try {
    const staffRef = doc(db, 'staff_access', hash);
    const staffHashRef = doc(db, 'staff_access_hashes', hash);
    const leaderRef = doc(db, 'tour_leaders', hash);
    const leaderHashRef = doc(db, 'tour_leader_hashes', hash);

    const [existingStaffSnap, existingLeaderSnap] = await Promise.all([
      getDoc(staffRef),
      getDoc(leaderRef),
    ]);

    const batch = writeBatch(db);
    if (existingStaffSnap.exists()) {
      batch.update(staffRef, {
        email,
        label,
        role,
        permissions,
        active,
        addedByUid: adminUid.slice(0, 128),
        updatedAt: serverTimestamp(),
      });
    } else {
      batch.set(staffRef, {
        id: hash,
        email,
        label,
        role,
        permissions,
        active,
        addedByUid: adminUid.slice(0, 128),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
    }

    batch.set(staffHashRef, {
      emailHash: hash,
      role,
      permissions,
      active,
      updatedByUid: adminUid.slice(0, 128),
      updatedAt: serverTimestamp(),
    });

    const shouldMirrorLeader =
      active &&
      (role === 'MUTAWWIF' ||
        role === 'CO_SUPER_ADMIN' ||
        (role === 'ADMIN_TRAVEL' && permissions.canCreateRooms));

    if (shouldMirrorLeader) {
      if (existingLeaderSnap.exists()) {
        batch.update(leaderRef, {
          email,
          label,
          addedByUid: adminUid.slice(0, 128),
          updatedAt: serverTimestamp(),
        });
      } else {
        batch.set(leaderRef, {
          id: hash,
          email,
          label,
          addedByUid: adminUid.slice(0, 128),
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
      }
      batch.set(leaderHashRef, {
        emailHash: hash,
        active: true,
        updatedByUid: adminUid.slice(0, 128),
        updatedAt: serverTimestamp(),
      });
    } else {
      if (existingLeaderSnap.exists()) {
        batch.delete(leaderRef);
      }
      batch.delete(leaderHashRef);
    }

    await batch.commit();
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, path);
  }
}

export async function removeStaffAccessEntry(accessId: string): Promise<void> {
  const cleanId = accessId.trim().toLowerCase();
  if (!/^[a-f0-9]{64}$/.test(cleanId)) {
    throw new Error('ID akses staff tidak valid.');
  }
  const path = `staff_access/${cleanId}`;
  try {
    const staffRef = doc(db, 'staff_access', cleanId);
    const staffHashRef = doc(db, 'staff_access_hashes', cleanId);
    const leaderRef = doc(db, 'tour_leaders', cleanId);
    const leaderHashRef = doc(db, 'tour_leader_hashes', cleanId);

    const [staffSnap, staffHashSnap, leaderSnap] = await Promise.all([
      getDoc(staffRef),
      getDoc(staffHashRef),
      getDoc(leaderRef),
    ]);

    const batch = writeBatch(db);
    if (staffSnap.exists()) batch.delete(staffRef);
    if (staffHashSnap.exists()) batch.delete(staffHashRef);
    if (leaderSnap.exists()) batch.delete(leaderRef);
    batch.delete(leaderHashRef);
    await batch.commit();
  } catch (error) {
    handleFirestoreError(error, OperationType.DELETE, path);
  }
}

export function subscribeToMyStaffAccess(
  rawEmail: string | null | undefined,
  emailVerified: boolean,
  callback: (state: MyStaffAccessState) => void
): () => void {
  const email = normalizeProfileEmail(rawEmail);
  if (!email || !emailVerified) {
    callback({
      role: 'MEMBER',
      active: false,
      label: '',
      permissions: { ...EMPTY_STAFF_PERMISSIONS },
    });
    return () => {};
  }
  if (isAdminEmailAddress(email)) {
    callback({
      role: 'SUPER_ADMIN',
      active: true,
      label: 'Super Admin Utama',
      permissions: { ...FULL_STAFF_PERMISSIONS },
    });
    return () => {};
  }

  let cancelled = false;
  let unsubStaff: (() => void) | null = null;
  let unsubLeader: (() => void) | null = null;
  let hasStaffDoc = false;
  let staffState: MyStaffAccessState | null = null;
  let hasLegacyLeader = false;

  const emit = () => {
    if (cancelled) return;
    if (hasStaffDoc && staffState) {
      callback(staffState);
      return;
    }
    if (hasLegacyLeader) {
      callback({
        role: 'MUTAWWIF',
        active: true,
        label: 'Mutawwif Terdaftar',
        permissions: { ...EMPTY_STAFF_PERMISSIONS, canCreateRooms: true },
      });
      return;
    }
    callback({
      role: 'MEMBER',
      active: false,
      label: '',
      permissions: { ...EMPTY_STAFF_PERMISSIONS },
    });
  };

  computeEmailSha256Hex(email)
    .then((hash) => {
      if (cancelled) return;
      unsubStaff = onSnapshot(
        doc(db, 'staff_access_hashes', hash),
        (snap) => {
          if (cancelled) return;
          if (snap.exists()) {
            const d = snap.data();
            hasStaffDoc = true;
            const role = sanitizeStaffAccessRole(d.role);
            const active = d.active === true;
            staffState = active
              ? {
                  role,
                  active: true,
                  label:
                    role === 'CO_SUPER_ADMIN'
                      ? 'Co Super Admin'
                      : role === 'ADMIN_TRAVEL'
                        ? 'Admin Travel'
                        : 'Mutawwif / Ketua Rombongan',
                  permissions: resolveDefaultPermissionsForRole(role, d.permissions),
                }
              : {
                  role: 'MEMBER',
                  active: false,
                  label: '',
                  permissions: { ...EMPTY_STAFF_PERMISSIONS },
                };
          } else {
            hasStaffDoc = false;
            staffState = null;
          }
          emit();
        },
        () => {
          if (!cancelled) {
            hasStaffDoc = false;
            staffState = null;
            emit();
          }
        }
      );

      unsubLeader = onSnapshot(
        doc(db, 'tour_leader_hashes', hash),
        (snap) => {
          if (cancelled) return;
          hasLegacyLeader = snap.exists() && snap.data()?.active !== false;
          emit();
        },
        () => {
          if (!cancelled) {
            hasLegacyLeader = false;
            emit();
          }
        }
      );
    })
    .catch(() => {
      if (!cancelled) {
        callback({
          role: 'MEMBER',
          active: false,
          label: '',
          permissions: { ...EMPTY_STAFF_PERMISSIONS },
        });
      }
    });

  return () => {
    cancelled = true;
    unsubStaff?.();
    unsubLeader?.();
  };
}

const MANASIK_PROGRESS_PREFIX = 'safar_manasik_progress_v1:';
const MAX_MANASIK_STEP_ITEMS = 24;
const MAX_MANASIK_STEP_ID_LEN = 64;

export interface StoredCheckInEntry {
  stepId: string;
  landmarkName: string;
  checkedInAtLabel: string;
  distanceMeters: number;
  latitude: number;
  longitude: number;
}

function sanitizeCompletedStepIds(raw: unknown): string[] {
  if (!Array.isArray(raw)) return [];
  const seen = new Set<string>();
  const result: string[] = [];
  for (const item of raw) {
    if (typeof item !== 'string') continue;
    const trimmed = item.trim();
    if (!trimmed || trimmed.length > MAX_MANASIK_STEP_ID_LEN) continue;
    if (seen.has(trimmed)) continue;
    seen.add(trimmed);
    result.push(trimmed);
    if (result.length >= MAX_MANASIK_STEP_ITEMS) break;
  }
  return result;
}

function sanitizeCheckInsMap(raw: unknown): Record<string, StoredCheckInEntry> {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return {};
  const result: Record<string, StoredCheckInEntry> = {};
  let count = 0;
  for (const [k, v] of Object.entries(raw as Record<string, unknown>)) {
    if (count >= MAX_MANASIK_STEP_ITEMS) break;
    if (!v || typeof v !== 'object') continue;
    const obj = v as Partial<StoredCheckInEntry>;
    const stepId = String(obj.stepId || k).trim().slice(0, MAX_MANASIK_STEP_ID_LEN);
    if (!stepId) continue;
    result[stepId] = {
      stepId,
      landmarkName: String(obj.landmarkName || '').trim().slice(0, 80),
      checkedInAtLabel: String(obj.checkedInAtLabel || '').trim().slice(0, 16),
      distanceMeters: Number.isFinite(Number(obj.distanceMeters))
        ? Math.max(0, Math.round(Number(obj.distanceMeters)))
        : 0,
      latitude: Number.isFinite(Number(obj.latitude)) ? Number(obj.latitude) : 0,
      longitude: Number.isFinite(Number(obj.longitude)) ? Number(obj.longitude) : 0,
    };
    count += 1;
  }
  return result;
}

function serializeCheckInsToRecords(
  checkIns: Record<string, StoredCheckInEntry>,
  guidePrefix: 'umrah_' | 'haji_'
): string[] {
  const records: string[] = [];
  for (const entry of Object.values(checkIns)) {
    if (!entry.stepId.startsWith(guidePrefix)) continue;
    const safeLandmark = entry.landmarkName.replace(/\|/g, ' ').slice(0, 80);
    const safeClock = entry.checkedInAtLabel.replace(/\|/g, ':').slice(0, 16);
    const line = `${entry.stepId}|${safeLandmark}|${safeClock}|${entry.distanceMeters}|${entry.latitude.toFixed(5)}|${entry.longitude.toFixed(5)}`;
    if (line.length <= 240) {
      records.push(line);
    }
    if (records.length >= MAX_MANASIK_STEP_ITEMS) break;
  }
  return records;
}

function parseCheckInRecords(raw: unknown): Record<string, StoredCheckInEntry> {
  if (!Array.isArray(raw)) return {};
  const out: Record<string, StoredCheckInEntry> = {};
  for (const item of raw) {
    if (typeof item !== 'string') continue;
    const parts = item.split('|');
    if (parts.length < 4) continue;
    const stepId = parts[0].trim().slice(0, MAX_MANASIK_STEP_ID_LEN);
    if (!stepId) continue;
    out[stepId] = {
      stepId,
      landmarkName: (parts[1] || '').trim().slice(0, 80),
      checkedInAtLabel: (parts[2] || '').trim().slice(0, 16),
      distanceMeters: Math.max(0, Math.round(Number(parts[3]) || 0)),
      latitude: Number(parts[4]) || 0,
      longitude: Number(parts[5]) || 0,
    };
  }
  return out;
}

export function loadManasikProgressLocal(
  scopeKey: string
): { umrah: string[]; haji: string[]; checkIns: Record<string, StoredCheckInEntry> } {
  if (typeof window === 'undefined') return { umrah: [], haji: [], checkIns: {} };
  const safeScope = (scopeKey || 'default').trim().toLowerCase();
  try {
    const raw = window.localStorage.getItem(`${MANASIK_PROGRESS_PREFIX}${safeScope}`);
    if (!raw) return { umrah: [], haji: [], checkIns: {} };
    const parsed = JSON.parse(raw) as {
      umrah?: unknown;
      haji?: unknown;
      checkIns?: unknown;
    };
    return {
      umrah: sanitizeCompletedStepIds(parsed.umrah),
      haji: sanitizeCompletedStepIds(parsed.haji),
      checkIns: sanitizeCheckInsMap(parsed.checkIns),
    };
  } catch {
    return { umrah: [], haji: [], checkIns: {} };
  }
}

export function saveManasikProgressLocal(
  scopeKey: string,
  progress: {
    umrah: string[];
    haji: string[];
    checkIns?: Record<string, StoredCheckInEntry>;
  }
): void {
  if (typeof window === 'undefined') return;
  const safeScope = (scopeKey || 'default').trim().toLowerCase();
  try {
    window.localStorage.setItem(
      `${MANASIK_PROGRESS_PREFIX}${safeScope}`,
      JSON.stringify({
        umrah: sanitizeCompletedStepIds(progress.umrah),
        haji: sanitizeCompletedStepIds(progress.haji),
        checkIns: sanitizeCheckInsMap(progress.checkIns),
      })
    );
  } catch {
    // Ignore localStorage quota failure
  }
}

export async function loadManasikProgressFromFirestore(
  uid: string
): Promise<{
  umrah: string[];
  haji: string[];
  checkIns: Record<string, StoredCheckInEntry>;
}> {
  const result: {
    umrah: string[];
    haji: string[];
    checkIns: Record<string, StoredCheckInEntry>;
  } = { umrah: [], haji: [], checkIns: {} };
  for (const guideId of ['umrah', 'haji'] as const) {
    const path = `users/${uid}/manasik/${guideId}`;
    try {
      const snap = await getDoc(doc(db, 'users', uid, 'manasik', guideId));
      if (snap.exists()) {
        const data = snap.data();
        result[guideId] = sanitizeCompletedStepIds(data?.completedStepIds);
        result.checkIns = {
          ...result.checkIns,
          ...parseCheckInRecords(data?.checkInRecords),
        };
      }
    } catch (error) {
      handleFirestoreError(error, OperationType.GET, path);
    }
  }
  return result;
}

export async function saveManasikProgressToFirestore(
  uid: string,
  guideId: 'umrah' | 'haji',
  completedStepIds: string[],
  checkIns?: Record<string, StoredCheckInEntry>
): Promise<void> {
  const path = `users/${uid}/manasik/${guideId}`;
  const cleanIds = sanitizeCompletedStepIds(completedStepIds);
  const checkInRecords = serializeCheckInsToRecords(
    sanitizeCheckInsMap(checkIns),
    guideId === 'umrah' ? 'umrah_' : 'haji_'
  );
  try {
    await setDoc(doc(db, 'users', uid, 'manasik', guideId), {
      guideId,
      ownerUid: uid,
      completedStepIds: cleanIds,
      checkInRecords,
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, path);
  }
}

const MAX_ROOM_ACTIVITIES = 40;

function sanitizeActivityDocId(rawId: string): string {
  const cleaned = rawId.replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 64);
  return cleaned || `act-${Date.now()}`;
}

function sanitizeCompletedActivityIds(raw: unknown): string[] {
  if (!Array.isArray(raw)) return [];
  const seen = new Set<string>();
  const out: string[] = [];
  for (const item of raw) {
    if (typeof item !== 'string') continue;
    const trimmed = item.trim();
    if (!trimmed || trimmed.length > 64 || seen.has(trimmed)) continue;
    seen.add(trimmed);
    out.push(trimmed);
    if (out.length >= MAX_ROOM_ACTIVITIES) break;
  }
  return out;
}

function serializeActivityCompletedRecords(
  completedIds: string[],
  completedTimes: Record<string, string>
): string[] {
  const records: string[] = [];
  for (const id of completedIds.slice(0, MAX_ROOM_ACTIVITIES)) {
    const clock = (completedTimes[id] || '').replace(/\|/g, ':').trim().slice(0, 24);
    if (!clock) continue;
    const line = `${id.slice(0, 64)}|${clock}`;
    if (line.length >= 1 && line.length <= 96) {
      records.push(line);
    }
  }
  return records;
}

function parseActivityCompletedRecords(raw: unknown): Record<string, string> {
  if (!Array.isArray(raw)) return {};
  const map: Record<string, string> = {};
  for (const item of raw) {
    if (typeof item !== 'string') continue;
    const idx = item.indexOf('|');
    if (idx <= 0) continue;
    const actId = item.slice(0, idx).trim().slice(0, 64);
    const clock = item.slice(idx + 1).trim().slice(0, 24);
    if (actId && clock) {
      map[actId] = clock;
    }
  }
  return map;
}

export async function addSyncedRoomActivity(
  roomId: string,
  createdByUid: string,
  activity: RoomActivityItem
): Promise<void> {
  const safeId = sanitizeActivityDocId(activity.id);
  const path = `rooms/${roomId}/activities/${safeId}`;
  try {
    await setDoc(doc(db, 'rooms', roomId, 'activities', safeId), {
      id: safeId,
      roomId,
      createdByUid: createdByUid.slice(0, 128),
      title: (activity.title.trim() || 'Kegiatan Umroh').slice(0, 100),
      timeLabel: (activity.timeLabel || '').trim().slice(0, 32),
      locationNote: (activity.locationNote || '').trim().slice(0, 120),
      orderIndex: Math.max(0, Math.min(200, Math.round(activity.orderIndex ?? 0))),
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.CREATE, path);
  }
}

export async function updateSyncedRoomActivity(
  roomId: string,
  activityId: string,
  patch: Partial<Pick<RoomActivityItem, 'title' | 'timeLabel' | 'locationNote' | 'orderIndex'>>
): Promise<void> {
  const safeId = sanitizeActivityDocId(activityId);
  const path = `rooms/${roomId}/activities/${safeId}`;
  const payload: Record<string, unknown> = {
    updatedAt: serverTimestamp(),
  };
  if (typeof patch.title === 'string') {
    payload.title = (patch.title.trim() || 'Kegiatan Umroh').slice(0, 100);
  }
  if (typeof patch.timeLabel === 'string') {
    payload.timeLabel = patch.timeLabel.trim().slice(0, 32);
  }
  if (typeof patch.locationNote === 'string') {
    payload.locationNote = patch.locationNote.trim().slice(0, 120);
  }
  if (typeof patch.orderIndex === 'number' && Number.isFinite(patch.orderIndex)) {
    payload.orderIndex = Math.max(0, Math.min(200, Math.round(patch.orderIndex)));
  }
  try {
    await updateDoc(doc(db, 'rooms', roomId, 'activities', safeId), payload);
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function removeSyncedRoomActivity(
  roomId: string,
  activityId: string
): Promise<void> {
  const safeId = sanitizeActivityDocId(activityId);
  const path = `rooms/${roomId}/activities/${safeId}`;
  try {
    await deleteDoc(doc(db, 'rooms', roomId, 'activities', safeId));
  } catch (error) {
    handleFirestoreError(error, OperationType.DELETE, path);
  }
}

export async function saveMemberRoomActivityProgress(
  roomId: string,
  uid: string,
  memberName: string,
  completedActivityIds: string[],
  completedTimes: Record<string, string>
): Promise<void> {
  const safeUid = uid.slice(0, 128);
  const path = `rooms/${roomId}/activityProgress/${safeUid}`;
  const cleanIds = sanitizeCompletedActivityIds(completedActivityIds);
  const completedRecords = serializeActivityCompletedRecords(cleanIds, completedTimes);
  try {
    await setDoc(doc(db, 'rooms', roomId, 'activityProgress', safeUid), {
      uid: safeUid,
      roomId,
      memberName: (memberName.trim() || 'Jamaah Umroh').slice(0, 80),
      completedActivityIds: cleanIds,
      completedRecords,
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, path);
  }
}

// --- Family Monitoring (Personal Invite Links, Grants & Single-Member Monitor) ---

const FAMILY_CODE_REGEX = /FAM-[A-Z0-9]{4,28}/;

export function extractFamilyInviteCode(rawInput: string): string | null {
  const upper = rawInput.trim().toUpperCase();
  if (!upper) return null;
  const queryMatch = upper.match(/[?&]FAMILY=(FAM-[A-Z0-9]{4,28})/);
  if (queryMatch?.[1]) return queryMatch[1].slice(0, 32);
  const pathMatch = upper.match(/\/FAMILY\/(FAM-[A-Z0-9]{4,28})/);
  if (pathMatch?.[1]) return pathMatch[1].slice(0, 32);
  const directMatch = upper.match(FAMILY_CODE_REGEX);
  return directMatch?.[0] ? directMatch[0].slice(0, 32) : null;
}

export function generateFamilyInviteCode(): string {
  return `FAM-${randomAlphabetString(ROOM_PASSWORD_ALPHABET, 6)}`;
}

export function buildFamilyInviteLinks(inviteCode: string): {
  webLink: string;
  appDeepLink: string;
} {
  const safeCode = extractFamilyInviteCode(inviteCode) || inviteCode.trim().toUpperCase();
  const origin =
    typeof window !== 'undefined' && window.location?.origin
      ? window.location.origin
      : 'https://safartracking.id';
  return {
    webLink: `${origin}/?family=${encodeURIComponent(safeCode)}`,
    appDeepLink: `safartracking://family/${safeCode}`,
  };
}

function mapDocToFamilyLink(
  inviteCode: string,
  d: Record<string, unknown>
): FamilyLinkRecord {
  return {
    inviteCode: String(d.inviteCode || inviteCode),
    roomId: String(d.roomId || ''),
    roomTitle: String(d.roomTitle || 'Rombongan Safar'),
    targetUid: String(d.targetUid || ''),
    targetName: String(d.targetName || 'Jamaah'),
    targetVehicleDetail: String(d.targetVehicleDetail || ''),
    targetAvatarPreset: (d.targetAvatarPreset || 'HELMET_TOURING') as AvatarPreset,
    destinationName: String(d.destinationName || ''),
    active: Boolean(d.active),
    claimedByUid: String(d.claimedByUid || ''),
    claimedByName: String(d.claimedByName || ''),
    createdAtLabel: toClockLabel(d.createdAt, 'Baru saja'),
    updatedAtLabel: toClockLabel(d.updatedAt, 'Baru saja'),
  };
}

export function subscribeToMyFamilyLink(
  roomId: string,
  targetUid: string,
  onUpdate: (link: FamilyLinkRecord | null) => void
): () => void {
  if (!roomId || !targetUid) {
    onUpdate(null);
    return () => {};
  }
  const q = query(
    collection(db, 'family_links'),
    where('targetUid', '==', targetUid)
  );
  return onSnapshot(
    q,
    (snap) => {
      const matching = snap.docs
        .map((docSnap) => ({
          sortMs: toMillis(docSnap.data().updatedAt),
          record: mapDocToFamilyLink(docSnap.id, docSnap.data()),
        }))
        .filter((item) => item.record.roomId === roomId && item.record.active)
        .sort((a, b) => b.sortMs - a.sortMs);
      onUpdate(matching[0]?.record ?? null);
    },
    (error) => {
      console.warn('Gagal memantau link keluarga milik saya:', error);
      onUpdate(null);
    }
  );
}

export async function createOrGetFamilyInviteLink(params: {
  roomId: string;
  roomTitle: string;
  targetUid: string;
  targetName: string;
  targetVehicleDetail: string;
  targetAvatarPreset: AvatarPreset;
  destinationName: string;
}): Promise<FamilyLinkRecord> {
  const existingQ = query(
    collection(db, 'family_links'),
    where('targetUid', '==', params.targetUid)
  );
  const existingSnap = await getDocs(existingQ);
  const activeExisting = existingSnap.docs
    .map((docSnap) => mapDocToFamilyLink(docSnap.id, docSnap.data()))
    .find((link) => link.roomId === params.roomId && link.active);

  if (activeExisting) {
    return activeExisting;
  }

  const inviteCode = generateFamilyInviteCode();
  const path = `family_links/${inviteCode}`;
  const payload = {
    inviteCode,
    roomId: params.roomId.slice(0, 32),
    roomTitle: (params.roomTitle.trim() || 'Rombongan Safar').slice(0, 100),
    targetUid: params.targetUid.slice(0, 128),
    targetName: (params.targetName.trim() || 'Jamaah').slice(0, 80),
    targetVehicleDetail: (params.targetVehicleDetail || '').slice(0, 80),
    targetAvatarPreset: (params.targetAvatarPreset || 'HELMET_TOURING').slice(0, 40),
    destinationName: (params.destinationName || '').slice(0, 120),
    active: true,
    claimedByUid: '',
    claimedByName: '',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };

  try {
    await setDoc(doc(db, 'family_links', inviteCode), payload);
    return {
      inviteCode,
      roomId: payload.roomId,
      roomTitle: payload.roomTitle,
      targetUid: payload.targetUid,
      targetName: payload.targetName,
      targetVehicleDetail: payload.targetVehicleDetail,
      targetAvatarPreset: payload.targetAvatarPreset as AvatarPreset,
      destinationName: payload.destinationName,
      active: true,
      claimedByUid: '',
      claimedByName: '',
      createdAtLabel: 'Baru saja',
      updatedAtLabel: 'Baru saja',
    };
  } catch (error) {
    handleFirestoreError(error, OperationType.CREATE, path);
  }
}

export async function regenerateFamilyInviteLink(params: {
  previousInviteCode?: string;
  roomId: string;
  roomTitle: string;
  targetUid: string;
  targetName: string;
  targetVehicleDetail: string;
  targetAvatarPreset: AvatarPreset;
  destinationName: string;
}): Promise<FamilyLinkRecord> {
  if (params.previousInviteCode) {
    const cleanPrev = extractFamilyInviteCode(params.previousInviteCode);
    if (cleanPrev) {
      try {
        await updateDoc(doc(db, 'family_links', cleanPrev), {
          active: false,
          updatedAt: serverTimestamp(),
        });
      } catch (error) {
        console.warn('Gagal menonaktifkan kode keluarga lama:', error);
      }
    }
  }

  const inviteCode = generateFamilyInviteCode();
  const path = `family_links/${inviteCode}`;
  const payload = {
    inviteCode,
    roomId: params.roomId.slice(0, 32),
    roomTitle: (params.roomTitle.trim() || 'Rombongan Safar').slice(0, 100),
    targetUid: params.targetUid.slice(0, 128),
    targetName: (params.targetName.trim() || 'Jamaah').slice(0, 80),
    targetVehicleDetail: (params.targetVehicleDetail || '').slice(0, 80),
    targetAvatarPreset: (params.targetAvatarPreset || 'HELMET_TOURING').slice(0, 40),
    destinationName: (params.destinationName || '').slice(0, 120),
    active: true,
    claimedByUid: '',
    claimedByName: '',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };

  try {
    await setDoc(doc(db, 'family_links', inviteCode), payload);
    return {
      inviteCode,
      roomId: payload.roomId,
      roomTitle: payload.roomTitle,
      targetUid: payload.targetUid,
      targetName: payload.targetName,
      targetVehicleDetail: payload.targetVehicleDetail,
      targetAvatarPreset: payload.targetAvatarPreset as AvatarPreset,
      destinationName: payload.destinationName,
      active: true,
      claimedByUid: '',
      claimedByName: '',
      createdAtLabel: 'Baru saja',
      updatedAtLabel: 'Baru saja',
    };
  } catch (error) {
    handleFirestoreError(error, OperationType.CREATE, path);
  }
}

export async function revokeFamilyInviteLink(inviteCode: string): Promise<void> {
  const clean = extractFamilyInviteCode(inviteCode);
  if (!clean) return;
  const path = `family_links/${clean}`;
  try {
    await updateDoc(doc(db, 'family_links', clean), {
      active: false,
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function redeemFamilyInviteLink(
  rawCodeOrUrl: string,
  familyUid: string,
  familyName: string
): Promise<FamilyGrantRecord> {
  const inviteCode = extractFamilyInviteCode(rawCodeOrUrl);
  if (!inviteCode) {
    throw new Error(
      'Kode atau link pantauan keluarga tidak valid. Gunakan link/kode berformat FAM-XXXXXX dari anggota rombongan.'
    );
  }

  const linkRef = doc(db, 'family_links', inviteCode);
  const linkSnap = await getDoc(linkRef);
  if (!linkSnap.exists()) {
    throw new Error(
      `Kode pantauan keluarga "${inviteCode}" tidak ditemukan. Pastikan link berasal dari anggota rombongan yang aktif.`
    );
  }

  const linkData = mapDocToFamilyLink(inviteCode, linkSnap.data());
  if (!linkData.active) {
    throw new Error(
      `Link pantauan keluarga "${inviteCode}" sudah dinonaktifkan oleh anggota rombongan.`
    );
  }
  if (linkData.claimedByUid && linkData.claimedByUid !== familyUid) {
    throw new Error(
      `Link ini sudah terhubung ke akun keluarga lain (${linkData.claimedByName || 'Terdaftar'}). Minta anggota rombongan membuat kode baru jika ingin mengganti perangkat.`
    );
  }

  const grantRef = doc(db, 'family_grants', familyUid);
  const grantSnap = await getDoc(grantRef);
  const cleanFamilyName = (familyName.trim() || 'Keluarga Jamaah').slice(0, 80);

  const batch = writeBatch(db);
  batch.update(linkRef, {
    claimedByUid: familyUid.slice(0, 128),
    claimedByName: cleanFamilyName,
    updatedAt: serverTimestamp(),
  });

  if (grantSnap.exists()) {
    batch.update(grantRef, {
      inviteCode,
      roomId: linkData.roomId.slice(0, 32),
      targetUid: linkData.targetUid.slice(0, 128),
      targetName: linkData.targetName.slice(0, 80),
      active: true,
      updatedAt: serverTimestamp(),
    });
  } else {
    batch.set(grantRef, {
      familyUid: familyUid.slice(0, 128),
      inviteCode,
      roomId: linkData.roomId.slice(0, 32),
      targetUid: linkData.targetUid.slice(0, 128),
      targetName: linkData.targetName.slice(0, 80),
      active: true,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
  }

  try {
    await batch.commit();
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, `family_grants/${familyUid}`);
  }

  return {
    familyUid,
    inviteCode,
    roomId: linkData.roomId,
    targetUid: linkData.targetUid,
    targetName: linkData.targetName,
    active: true,
  };
}

export async function loadActiveFamilyGrant(
  familyUid: string
): Promise<FamilyGrantRecord | null> {
  if (!familyUid) return null;
  try {
    const grantSnap = await getDoc(doc(db, 'family_grants', familyUid));
    if (!grantSnap.exists()) return null;
    const d = grantSnap.data();
    if (d.active !== true) return null;
    const inviteCode = String(d.inviteCode || '');
    const roomId = String(d.roomId || '');
    const targetUid = String(d.targetUid || '');
    if (!inviteCode || !roomId || !targetUid) return null;

    // Cross-check link active state
    const linkSnap = await getDoc(doc(db, 'family_links', inviteCode));
    if (!linkSnap.exists()) return null;
    const ld = linkSnap.data();
    if (ld.active !== true) return null;
    if (ld.claimedByUid && ld.claimedByUid !== familyUid) return null;

    return {
      familyUid,
      inviteCode,
      roomId,
      targetUid,
      targetName: String(d.targetName || ld.targetName || 'Jamaah'),
      active: true,
    };
  } catch (error) {
    console.warn('Gagal memeriksa grant keluarga:', error);
    return null;
  }
}

export async function clearFamilyGrant(familyUid: string): Promise<void> {
  if (!familyUid) return;
  try {
    const grantRef = doc(db, 'family_grants', familyUid);
    const snap = await getDoc(grantRef);
    if (snap.exists() && snap.data()?.active === true) {
      await updateDoc(grantRef, {
        active: false,
        updatedAt: serverTimestamp(),
      });
    }
  } catch (error) {
    console.warn('Gagal menonaktifkan grant keluarga:', error);
  }
}

export function subscribeToFamilyMonitor(
  grant: FamilyGrantRecord,
  callbacks: {
    onSnapshot: (snapshot: FamilyMonitorSnapshot) => void;
    onError: (msg: string) => void;
  }
): () => void {
  let state: FamilyMonitorSnapshot = {
    linkActive: true,
    roomStatus: 'ACTIVE',
    roomTitle: 'Rombongan Umroh',
    destinationName: 'Tujuan Ziarah',
    destinationAddress: '',
    targetMember: null,
    routeConfig: null,
    activities: [],
    completedActivityIds: [],
    completedTimes: {},
    lastSyncLabel: 'Menghubungkan...',
  };

  const emit = () => {
    callbacks.onSnapshot({
      ...state,
      lastSyncLabel: new Date().toLocaleTimeString('id-ID', {
        hour: '2-digit',
        minute: '2-digit',
      }),
    });
  };

  const unsubLink = onSnapshot(
    doc(db, 'family_links', grant.inviteCode),
    (snap) => {
      if (!snap.exists()) {
        state = { ...state, linkActive: false };
        emit();
        return;
      }
      const d = snap.data();
      const stillValid =
        d.active === true &&
        (!d.claimedByUid || String(d.claimedByUid) === grant.familyUid);
      state = {
        ...state,
        linkActive: stillValid,
        roomTitle: String(d.roomTitle || state.roomTitle),
        destinationName: String(d.destinationName || state.destinationName),
      };
      emit();
    },
    () => {
      state = { ...state, linkActive: false };
      emit();
    }
  );

  const unsubRoom = onSnapshot(
    doc(db, 'rooms', grant.roomId),
    (snap) => {
      if (!snap.exists()) {
        state = { ...state, roomStatus: 'FINISHED' };
        emit();
        return;
      }
      const d = snap.data();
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
      const nextRoute: ConvoyRouteConfig = {
        originName: typeof d.originName === 'string' ? d.originName : undefined,
        originAddress: typeof d.originAddress === 'string' ? d.originAddress : undefined,
        destinationName: String(d.destinationName || 'Tujuan Ziarah'),
        destinationAddress: String(d.destinationAddress || ''),
        waypoints,
        checkpoints: [],
        totalRouteMeters: Number(d.totalRouteMeters || 12000),
        estimatedDurationMillis: Number(d.estimatedDurationMillis || 0) || undefined,
        offRouteToleranceMeters: Number(d.offRouteToleranceMeters || 75),
        maxStragglerDistanceMeters: Number(d.maxStragglerDistanceMeters || 1000),
        soundAlertEnabled: false,
      };
      state = {
        ...state,
        roomStatus: d.status === 'FINISHED' ? 'FINISHED' : 'ACTIVE',
        roomTitle: String(d.roomTitle || state.roomTitle),
        destinationName: nextRoute.destinationName,
        destinationAddress: nextRoute.destinationAddress,
        routeConfig: nextRoute,
      };
      emit();
    },
    (error) => {
      callbacks.onError(`Gagal memuat info rombongan: ${error.message}`);
    }
  );

  const unsubMember = onSnapshot(
    doc(db, 'rooms', grant.roomId, 'members', grant.targetUid),
    (docSnap) => {
      if (!docSnap.exists()) {
        state = { ...state, targetMember: null };
        emit();
        return;
      }
      const d = docSnap.data();
      const member: ConvoyMember = {
        id: String(d.uid || docSnap.id),
        fullName: String(d.fullName || grant.targetName || 'Jamaah'),
        vehicleType: (d.vehicleType === 'MOTOR' ? 'MOTOR' : 'MOBIL') as VehicleType,
        vehicleDetail: String(d.vehicleDetail || ''),
        licensePlate: String(d.licensePlate || ''),
        emergencyContact: '',
        role: (d.role === 'TOUR_LEADER' ? 'TOUR_LEADER' : 'MEMBER') as UserRole,
        joinedAtLabel: toClockLabel(d.joinedAt, 'Aktif'),
        isCurrentUser: true,
        isSweeper: Boolean(d.isSweeper),
        avatarPreset: (d.avatarPreset || 'HELMET_TOURING') as AvatarPreset,
        conditionStatus: (d.conditionStatus || 'AMAN') as MemberConditionStatus,
        connectionStatus: (d.connectionStatus || 'CONNECTED') as ConnectionStatus,
        lastLocationText: String(d.lastLocationText || 'GPS Aktif'),
        lastUpdatedLabel: toClockLabel(d.updatedAt, 'Baru saja'),
        lastUpdatedMs: toMillis(d.updatedAt),
        routeDistanceMeters: 0,
        offRouteMeters: 0,
        convoyOrderRank: 1,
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
      state = { ...state, targetMember: member };
      emit();
    },
    (error) => {
      callbacks.onError(`Akses posisi jamaah dibatasi atau terputus: ${error.message}`);
    }
  );

  const actQuery = query(
    collection(db, 'rooms', grant.roomId, 'activities'),
    where('roomId', '==', grant.roomId)
  );
  const unsubActivities = onSnapshot(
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
            orderIndex: Number.isFinite(Number(d.orderIndex)) ? Number(d.orderIndex) : idx,
            createdByUid: typeof d.createdByUid === 'string' ? d.createdByUid : '',
          } satisfies RoomActivityItem;
        })
        .sort((a, b) => a.orderIndex - b.orderIndex);
      state = { ...state, activities: list };
      emit();
    },
    () => {}
  );

  const unsubProgress = onSnapshot(
    doc(db, 'rooms', grant.roomId, 'activityProgress', grant.targetUid),
    (docSnap) => {
      if (!docSnap.exists()) {
        state = { ...state, completedActivityIds: [], completedTimes: {} };
        emit();
        return;
      }
      const d = docSnap.data();
      state = {
        ...state,
        completedActivityIds: sanitizeCompletedActivityIds(d.completedActivityIds),
        completedTimes: parseActivityCompletedRecords(d.completedRecords),
      };
      emit();
    },
    () => {}
  );

  return () => {
    unsubLink();
    unsubRoom();
    unsubMember();
    unsubActivities();
    unsubProgress();
  };
}

// --- 3-Tier Subscriptions & Monthly Room Usage Tracking ---

function mapDocToUserSubscription(
  uid: string,
  d: Record<string, unknown>
): UserSubscription {
  const rawTier = String(d.planTier || 'FREE');
  const planTier: PlanTier =
    rawTier === 'MONTHLY' || rawTier === 'ANNUAL' ? rawTier : 'FREE';
  const rawStatus = String(d.status || 'ACTIVE');
  const status: SubscriptionStatus =
    rawStatus === 'EXPIRED' || rawStatus === 'CANCELED' ? rawStatus : 'ACTIVE';
  const rawSource = String(d.paymentSource || 'ADMIN_MANUAL');
  const paymentSource: SubscriptionPaymentSource =
    rawSource === 'GOOGLE_PLAY' ||
    rawSource === 'WEB_CHECKOUT' ||
    rawSource === 'PROMO' ||
    rawSource === 'DEFAULT_FREE'
      ? rawSource
      : 'ADMIN_MANUAL';
  return {
    uid: String(d.uid || uid),
    email: normalizeProfileEmail(String(d.email || '')),
    planTier,
    status,
    startedAtMs: Number(d.startedAtMs || 0),
    expiresAtMs: Number(d.expiresAtMs || 0),
    autoRenew: Boolean(d.autoRenew),
    paymentSource,
    note: String(d.note || ''),
    updatedByUid: String(d.updatedByUid || ''),
    updatedAtLabel: toClockLabel(d.updatedAt, 'Baru saja'),
  };
}

export function subscribeToMySubscription(
  uid: string | null | undefined,
  onUpdate: (sub: UserSubscription | null) => void
): () => void {
  if (!uid) {
    onUpdate(null);
    return () => {};
  }
  return onSnapshot(
    doc(db, 'subscriptions', uid),
    (snap) => {
      if (!snap.exists()) {
        onUpdate(null);
        return;
      }
      onUpdate(mapDocToUserSubscription(uid, snap.data()));
    },
    (error) => {
      console.warn('Gagal memantau status langganan:', error);
      onUpdate(null);
    }
  );
}

export function subscribeToMonthlyRoomUsage(
  uid: string | null | undefined,
  onUpdate: (usage: RoomCreationUsage | null) => void
): () => void {
  if (!uid) {
    onUpdate(null);
    return () => {};
  }
  const monthKey = getCurrentUtcMonthKey();
  const usageId = `${uid}_${monthKey}`;
  return onSnapshot(
    doc(db, 'room_creation_usage', usageId),
    (snap) => {
      if (!snap.exists()) {
        onUpdate({
          uid,
          monthKey,
          roomsCreatedCount: 0,
          lastRoomId: '',
        });
        return;
      }
      const d = snap.data();
      onUpdate({
        uid: String(d.uid || uid),
        monthKey: String(d.monthKey || monthKey),
        roomsCreatedCount: Math.max(0, Number(d.roomsCreatedCount ?? 0)),
        lastRoomId: String(d.lastRoomId || ''),
        updatedAtLabel: toClockLabel(d.updatedAt, 'Baru saja'),
      });
    },
    (error) => {
      console.warn('Gagal memantau kuota room bulanan:', error);
      onUpdate(null);
    }
  );
}

export function subscribeToAllSubscriptions(
  onUpdate: (items: UserSubscription[]) => void,
  onError: (msg: string) => void
): () => void {
  return onSnapshot(
    collection(db, 'subscriptions'),
    (snap) => {
      const list = snap.docs.map((docSnap) =>
        mapDocToUserSubscription(docSnap.id, docSnap.data())
      );
      onUpdate(list);
    },
    (err) => {
      onError(`Gagal memuat daftar paket pengguna: ${err.message}`);
    }
  );
}

export async function adminSaveUserSubscription(
  adminUid: string,
  params: {
    uid: string;
    email: string;
    planTier: PlanTier;
    status?: SubscriptionStatus;
    durationDays?: number;
    expiresAtMsOverride?: number;
    paymentSource?: SubscriptionPaymentSource;
    note?: string;
  }
): Promise<void> {
  const cleanUid = params.uid.trim().slice(0, 128);
  if (!cleanUid) throw new Error('UID pengguna tidak valid.');
  const path = `subscriptions/${cleanUid}`;
  const nowMs = Date.now();
  const defaultDays =
    params.planTier === 'ANNUAL' ? 365 : params.planTier === 'MONTHLY' ? 30 : 0;
  const days = params.durationDays ?? defaultDays;
  const expiresAtMs =
    typeof params.expiresAtMsOverride === 'number'
      ? Math.max(0, Math.round(params.expiresAtMsOverride))
      : params.planTier === 'FREE' || days <= 0
      ? 0
      : nowMs + days * 24 * 60 * 60 * 1000;

  try {
    await setDoc(doc(db, 'subscriptions', cleanUid), {
      uid: cleanUid,
      email: normalizeProfileEmail(params.email).slice(0, 160),
      planTier: params.planTier,
      status: params.status || 'ACTIVE',
      startedAtMs: nowMs,
      expiresAtMs,
      autoRenew: false,
      paymentSource: params.paymentSource || 'ADMIN_MANUAL',
      note: (params.note || '').trim().slice(0, 200),
      updatedByUid: adminUid.slice(0, 128),
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, path);
  }
}






