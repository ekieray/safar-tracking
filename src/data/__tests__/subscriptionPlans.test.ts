import { describe, expect, it } from 'vitest';
import {
  evaluateRoomExpiry,
  formatRemainingDurationLabel,
  FREE_ROOM_DURATION_MS,
  FREE_ROOM_WARNING_INTERVAL_MS,
  FREE_ROOM_WARNING_WINDOW_MS,
  getPlanEntitlements,
  resolveEffectivePlanTier,
} from '../subscriptionPlans';
import { UserSubscription } from '../../types/convoy';

function makeSub(overrides: Partial<UserSubscription> = {}): UserSubscription {
  return {
    uid: 'user-1',
    email: 'jamaah@example.com',
    planTier: 'MONTHLY',
    status: 'ACTIVE',
    startedAtMs: 1_000_000,
    expiresAtMs: 2_000_000,
    autoRenew: false,
    paymentSource: 'ADMIN_MANUAL',
    note: '',
    updatedByUid: 'admin-1',
    updatedAtLabel: '10:00',
    ...overrides,
  };
}

describe('subscriptionPlans domain rules', () => {
  it('grants ANNUAL tier to verified admin regardless of subscription record', () => {
    expect(resolveEffectivePlanTier(null, true, 1_500_000)).toBe('ANNUAL');
    expect(
      resolveEffectivePlanTier(
        makeSub({ planTier: 'FREE', status: 'EXPIRED' }),
        true,
        5_000_000
      )
    ).toBe('ANNUAL');
  });

  it('falls back to FREE when subscription is missing, inactive, or expired', () => {
    expect(resolveEffectivePlanTier(null, false, 1_500_000)).toBe('FREE');
    expect(
      resolveEffectivePlanTier(makeSub({ status: 'CANCELED' }), false, 1_500_000)
    ).toBe('FREE');
    expect(
      resolveEffectivePlanTier(
        makeSub({ planTier: 'ANNUAL', expiresAtMs: 1_500_000 }),
        false,
        1_500_000
      )
    ).toBe('FREE');
  });

  it('keeps paid tier when active and not expired', () => {
    expect(
      resolveEffectivePlanTier(
        makeSub({ planTier: 'MONTHLY', expiresAtMs: 2_000_000 }),
        false,
        1_500_000
      )
    ).toBe('MONTHLY');
    expect(
      resolveEffectivePlanTier(
        makeSub({ planTier: 'ANNUAL', expiresAtMs: 0 }),
        false,
        9_999_999
      )
    ).toBe('ANNUAL');
  });

  it('enforces SOS always free and expected member caps across tiers', () => {
    const free = getPlanEntitlements('FREE');
    const monthly = getPlanEntitlements('MONTHLY');
    const annual = getPlanEntitlements('ANNUAL');

    expect(free.sosAlwaysFree).toBe(true);
    expect(monthly.sosAlwaysFree).toBe(true);
    expect(annual.sosAlwaysFree).toBe(true);
    expect(free.maxMembersPerRoom).toBe(5);
    expect(free.roomDurationLimitHours).toBe(12);
    expect(monthly.maxMembersPerRoom).toBe(50);
    expect(annual.maxMembersPerRoom).toBe(250);
  });

  it('evaluates room expiry slots accurately in the final hour', () => {
    const unlimited = evaluateRoomExpiry(0, 1_000_000);
    expect(unlimited.hasExpiry).toBe(false);
    expect(unlimited.isExpired).toBe(false);

    const createdAt = 10_000_000;
    const expiresAt = createdAt + FREE_ROOM_DURATION_MS;

    const early = evaluateRoomExpiry(expiresAt, createdAt + 2 * 3_600_000);
    expect(early.hasExpiry).toBe(true);
    expect(early.isExpired).toBe(false);
    expect(early.isInUpgradeWarningWindow).toBe(false);
    expect(early.warningSlotIndex).toBe(-1);

    // At exactly 60m remaining (slot 0)
    const slot0 = evaluateRoomExpiry(expiresAt, expiresAt - FREE_ROOM_WARNING_WINDOW_MS);
    expect(slot0.isInUpgradeWarningWindow).toBe(true);
    expect(slot0.warningSlotIndex).toBe(0);

    // At 20m remaining (40m elapsed past 11h => slot 2)
    const slot2 = evaluateRoomExpiry(
      expiresAt,
      expiresAt - (FREE_ROOM_WARNING_WINDOW_MS - 2 * FREE_ROOM_WARNING_INTERVAL_MS - 60_000)
    );
    expect(slot2.isInUpgradeWarningWindow).toBe(true);
    expect(slot2.warningSlotIndex).toBe(2);

    const expired = evaluateRoomExpiry(expiresAt, expiresAt + 1000);
    expect(expired.isExpired).toBe(true);
    expect(expired.remainingLabel).toBe('00:00:00');
  });

  it('formats remaining duration as HH:MM:SS', () => {
    expect(formatRemainingDurationLabel(0)).toBe('00:00:00');
    expect(formatRemainingDurationLabel((2 * 3600 + 5 * 60 + 9) * 1000)).toBe('02:05:09');
  });
});
