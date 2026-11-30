import { PlanEntitlements, PlanTier, UserSubscription } from '../types/convoy';

export const FREE_ROOM_MAX_MEMBERS = 5; // 1 Ketua Rombongan + 4 Anggota
export const FREE_ROOM_MONTHLY_LIMIT = 3;
export const FREE_ROOM_DURATION_MS = 12 * 60 * 60 * 1000; // 12 jam
export const FREE_ROOM_WARNING_WINDOW_MS = 60 * 60 * 1000; // Mulai jam ke-11 (sisa <= 60 menit)
export const FREE_ROOM_WARNING_INTERVAL_MS = 15 * 60 * 1000; // Setiap 15 menit

export const MONTHLY_ROOM_MAX_MEMBERS = 50;
export const MONTHLY_ROOM_MONTHLY_LIMIT = 15;
export const MONTHLY_CONCURRENT_ACTIVE_LIMIT = 3;

export const ANNUAL_ROOM_MAX_MEMBERS = 250;

export const PLAN_ENTITLEMENTS: Record<PlanTier, PlanEntitlements> = {
  FREE: {
    tier: 'FREE',
    name: 'Layanan Gratis',
    tagline: 'Uji coba & rombongan keluarga kecil (1 Ketua + 4 Anggota)',
    priceLabel: 'Rp 0',
    billingCycleLabel: 'Gratis Selamanya',
    maxMembersPerRoom: FREE_ROOM_MAX_MEMBERS,
    maxRoomsPerMonth: FREE_ROOM_MONTHLY_LIMIT,
    maxConcurrentActiveRooms: 1,
    roomDurationLimitHours: 12,
    maxDestinationStops: 1,
    canUseRadioTransmitter: false,
    canUseVoiceNotes: false,
    canUsePriorityBroadcast: false,
    canUseCoLeaderFailover: false,
    canUseFamilyMonitor: false,
    aiDailyQuota: 5,
    maxSavedTripsLocal: 3,
    canExportTrips: false,
    sosAlwaysFree: true,
  },
  MONTHLY: {
    tier: 'MONTHLY',
    name: 'Member Bulanan',
    tagline: 'Ideal untuk Mutawwif aktif, komunitas touring & rombongan reguler',
    priceLabel: 'Rp 79.000',
    billingCycleLabel: '/ 30 hari',
    maxMembersPerRoom: MONTHLY_ROOM_MAX_MEMBERS,
    maxRoomsPerMonth: MONTHLY_ROOM_MONTHLY_LIMIT,
    maxConcurrentActiveRooms: MONTHLY_CONCURRENT_ACTIVE_LIMIT,
    roomDurationLimitHours: null,
    maxDestinationStops: 12,
    canUseRadioTransmitter: true,
    canUseVoiceNotes: true,
    canUsePriorityBroadcast: true,
    canUseCoLeaderFailover: true,
    canUseFamilyMonitor: true,
    aiDailyQuota: 75,
    maxSavedTripsLocal: 100,
    canExportTrips: true,
    sosAlwaysFree: true,
  },
  ANNUAL: {
    tier: 'ANNUAL',
    name: 'Member Tahunan',
    tagline: 'Solusi lengkap Travel Umroh, multi-Mutawwif & rombongan besar',
    priceLabel: 'Rp 699.000',
    billingCycleLabel: '/ 365 hari',
    maxMembersPerRoom: ANNUAL_ROOM_MAX_MEMBERS,
    maxRoomsPerMonth: null,
    maxConcurrentActiveRooms: null,
    roomDurationLimitHours: null,
    maxDestinationStops: 12,
    canUseRadioTransmitter: true,
    canUseVoiceNotes: true,
    canUsePriorityBroadcast: true,
    canUseCoLeaderFailover: true,
    canUseFamilyMonitor: true,
    aiDailyQuota: 500,
    maxSavedTripsLocal: 500,
    canExportTrips: true,
    sosAlwaysFree: true,
  },
};

export function resolveEffectivePlanTier(
  subscription: UserSubscription | null,
  isVerifiedAdmin: boolean,
  nowMs: number = Date.now()
): PlanTier {
  if (isVerifiedAdmin) return 'ANNUAL';
  if (!subscription) return 'FREE';
  if (subscription.status !== 'ACTIVE') return 'FREE';
  if (subscription.planTier === 'FREE') return 'FREE';
  if (subscription.expiresAtMs > 0 && subscription.expiresAtMs <= nowMs) {
    return 'FREE';
  }
  return subscription.planTier;
}

export function getPlanEntitlements(tier: PlanTier): PlanEntitlements {
  return PLAN_ENTITLEMENTS[tier] ?? PLAN_ENTITLEMENTS.FREE;
}

export function getCurrentUtcMonthKey(nowMs: number = Date.now()): string {
  return new Date(nowMs).toISOString().slice(0, 7);
}

export function getCurrentUtcDayKey(nowMs: number = Date.now()): string {
  return new Date(nowMs).toISOString().slice(0, 10);
}

export function formatRemainingDurationLabel(remainingMs: number): string {
  if (remainingMs <= 0) return '00:00:00';
  const totalSec = Math.floor(remainingMs / 1000);
  const hours = Math.floor(totalSec / 3600);
  const mins = Math.floor((totalSec % 3600) / 60);
  const secs = totalSec % 60;
  return `${String(hours).padStart(2, '0')}:${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

export interface RoomExpiryEvaluation {
  hasExpiry: boolean;
  isExpired: boolean;
  isInUpgradeWarningWindow: boolean;
  remainingMs: number;
  remainingMinutes: number;
  remainingLabel: string;
  warningSlotIndex: number; // 0 = 11h00m, 1 = 11h15m, 2 = 11h30m, 3 = 11h45m
}

export function evaluateRoomExpiry(
  expiresAtMs?: number,
  nowMs: number = Date.now()
): RoomExpiryEvaluation {
  if (!expiresAtMs || expiresAtMs <= 0) {
    return {
      hasExpiry: false,
      isExpired: false,
      isInUpgradeWarningWindow: false,
      remainingMs: Number.POSITIVE_INFINITY,
      remainingMinutes: Number.POSITIVE_INFINITY,
      remainingLabel: 'Tanpa Batas',
      warningSlotIndex: -1,
    };
  }
  const remainingMs = Math.max(0, expiresAtMs - nowMs);
  const isExpired = remainingMs <= 0;
  const isInUpgradeWarningWindow =
    !isExpired && remainingMs <= FREE_ROOM_WARNING_WINDOW_MS;
  const elapsedPast11hMs = Math.max(0, FREE_ROOM_WARNING_WINDOW_MS - remainingMs);
  const warningSlotIndex = isInUpgradeWarningWindow
    ? Math.min(3, Math.floor(elapsedPast11hMs / FREE_ROOM_WARNING_INTERVAL_MS))
    : -1;
  return {
    hasExpiry: true,
    isExpired,
    isInUpgradeWarningWindow,
    remainingMs,
    remainingMinutes: Math.max(1, Math.ceil(remainingMs / 60000)),
    remainingLabel: formatRemainingDurationLabel(remainingMs),
    warningSlotIndex,
  };
}

const AI_QUOTA_KEY_PREFIX = 'safartracking_ai_quota_v1:';

export function getDailyAiUsageCount(uid: string): number {
  if (typeof window === 'undefined') return 0;
  const key = `${AI_QUOTA_KEY_PREFIX}${uid || 'guest'}:${getCurrentUtcDayKey()}`;
  try {
    const raw = window.localStorage.getItem(key);
    const parsed = Number(raw || '0');
    return Number.isFinite(parsed) && parsed > 0 ? Math.floor(parsed) : 0;
  } catch {
    return 0;
  }
}

export function incrementDailyAiUsageCount(uid: string): number {
  const next = getDailyAiUsageCount(uid) + 1;
  if (typeof window === 'undefined') return next;
  const key = `${AI_QUOTA_KEY_PREFIX}${uid || 'guest'}:${getCurrentUtcDayKey()}`;
  try {
    window.localStorage.setItem(key, String(next));
  } catch {
    // ignore storage quota errors
  }
  return next;
}

const UPGRADE_NOTIFY_SLOT_PREFIX = 'safartracking_room_upgrade_slot_v1:';

export function getLastNotifiedRoomUpgradeSlot(roomId: string): number {
  if (typeof window === 'undefined' || !roomId) return -1;
  try {
    const raw = window.localStorage.getItem(`${UPGRADE_NOTIFY_SLOT_PREFIX}${roomId}`);
    if (raw === null) return -1;
    const parsed = Number(raw);
    return Number.isFinite(parsed) ? parsed : -1;
  } catch {
    return -1;
  }
}

export function markRoomUpgradeSlotNotified(roomId: string, slotIndex: number): void {
  if (typeof window === 'undefined' || !roomId) return;
  try {
    window.localStorage.setItem(`${UPGRADE_NOTIFY_SLOT_PREFIX}${roomId}`, String(slotIndex));
  } catch {
    // ignore
  }
}
