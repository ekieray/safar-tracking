import {
  doc,
  getDoc,
  serverTimestamp,
  setDoc,
  Timestamp,
  updateDoc,
} from 'firebase/firestore';
import {
  auth,
  db,
  handleFirestoreError,
  isFirestoreOfflineOrTransientError,
  OperationType,
} from '../../firebase';
import {
  AdminTravelPermissions,
  AuthProviderId,
  AvatarPreset,
  GlobalAppConfig,
  MyStaffAccessState,
  PlanTier,
  SubscriptionPaymentSource,
  SubscriptionStatus,
  UserSubscription,
  VehicleProfile,
  VehicleType,
} from '../../types/convoy';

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

export function toClockLabel(ts: unknown, fallback = 'Baru saja'): string {
  if (ts instanceof Timestamp) {
    const d = ts.toDate();
    return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
  }
  return fallback;
}

export function toMillis(ts: unknown): number {
  if (ts instanceof Timestamp) return ts.toMillis();
  return Date.now();
}

export function sanitizeAuthProvider(provider?: string): AuthProviderId {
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
    if (isFirestoreOfflineOrTransientError(error)) {
      console.warn('Firestore offline saat memuat profil pribadi, memakai cache lokal:', path);
      return null;
    }
    handleFirestoreError(error, OperationType.GET, path);
  }
}

export const ROOM_PASSWORD_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

export function randomAlphabetString(alphabet: string, length: number): string {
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

export async function checkCallerHasFullAdminPrivilege(): Promise<boolean> {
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

export async function checkCallerHasConvoyMonitorPrivilege(): Promise<boolean> {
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

export const MAX_ROOM_ACTIVITIES = 40;

export function sanitizeActivityDocId(rawId: string): string {
  const cleaned = rawId.replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 64);
  return cleaned || `act-${Date.now()}`;
}

export function sanitizeCompletedActivityIds(raw: unknown): string[] {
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

export function serializeActivityCompletedRecords(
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

export function parseActivityCompletedRecords(raw: unknown): Record<string, string> {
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

export function mapDocToUserSubscription(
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
