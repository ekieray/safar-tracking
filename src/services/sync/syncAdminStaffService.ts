import {
  collection,
  deleteDoc,
  doc,
  getDoc,
  limit,
  onSnapshot,
  query,
  serverTimestamp,
  setDoc,
  updateDoc,
  writeBatch,
} from 'firebase/firestore';
import {
  db,
  handleFirestoreError,
  OperationType,
} from '../../firebase';
import {
  AdminRoomOverview,
  AdminTravelPermissions,
  AdminUserSummary,
  AvatarPreset,
  ConnectionStatus,
  ConvoyMember,
  GlobalAppConfig,
  MemberConditionStatus,
  MyStaffAccessState,
  StaffAccessEntry,
  StaffAccessRole,
  UserPresenceRecord,
  UserRole,
  VehicleType,
} from '../../types/convoy';
import {
  computeEmailSha256Hex,
  DEFAULT_ADMIN_TRAVEL_PERMISSIONS,
  DEFAULT_GLOBAL_APP_CONFIG,
  EMPTY_STAFF_PERMISSIONS,
  FULL_STAFF_PERMISSIONS,
  isAdminEmailAddress,
  isValidTourLeaderEmail,
  normalizeAdminTravelPermissions,
  normalizeProfileEmail,
  sanitizeAuthProvider,
  toClockLabel,
  toMillis,
} from './syncShared';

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
    query(collection(db, 'presence'), limit(150)),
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
    query(collection(db, 'users'), limit(150)),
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
    query(collection(db, 'rooms'), limit(80)),
    (snap) => {
      const activeLiveIds = new Set<string>();
      latestRoomsBase = snap.docs.map((docSnap) => {
        const d = docSnap.data();
        const roomId = String(d.roomId || docSnap.id);
        const roomStatus = d.status === 'FINISHED' ? 'FINISHED' : 'ACTIVE';

        if (roomStatus === 'ACTIVE') {
          activeLiveIds.add(roomId);
          if (!memberUnsubs.has(roomId)) {
            const unsubM = onSnapshot(
              query(collection(db, 'rooms', roomId, 'members'), limit(260)),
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
        }

        return {
          roomId,
          roomTitle: String(d.roomTitle || 'Rombongan Live'),
          leaderUid: String(d.leaderUid || ''),
          destinationName: String(d.destinationName || '-'),
          status: roomStatus,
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
        if (!activeLiveIds.has(rId)) {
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
    query(collection(db, 'staff_access'), limit(100)),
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
    query(collection(db, 'tour_leaders'), limit(100)),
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
