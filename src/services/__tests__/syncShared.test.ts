import { describe, expect, it, vi } from 'vitest';

vi.mock('../../firebase', () => ({
  auth: { currentUser: null },
  db: {},
  OperationType: {
    CREATE: 'create',
    UPDATE: 'update',
    DELETE: 'delete',
    LIST: 'list',
    GET: 'get',
    WRITE: 'write',
  },
  handleFirestoreError: vi.fn(),
}));

import {
  ADMIN_EMAIL,
  computeEmailSha256Hex,
  isAdminEmailAddress,
  isValidTourLeaderEmail,
  isVerifiedAdminSession,
  isVerifiedFullAdmin,
  isVerifiedTravelAdmin,
  normalizeAdminTravelPermissions,
  parseActivityCompletedRecords,
  sanitizeCompletedActivityIds,
  serializeActivityCompletedRecords,
} from '../sync/syncShared';

describe('syncShared RBAC & activity helpers', () => {
  it('validates Super Admin, Co Super Admin, and Travel Admin roles safely', () => {
    expect(isAdminEmailAddress(`  ${ADMIN_EMAIL.toUpperCase()}  `)).toBe(true);
    expect(isAdminEmailAddress('other@example.com')).toBe(false);

    expect(
      isVerifiedAdminSession({ email: ADMIN_EMAIL, emailVerified: false })
    ).toBe(false);
    expect(
      isVerifiedAdminSession({ email: ADMIN_EMAIL, emailVerified: true })
    ).toBe(true);

    expect(
      isVerifiedFullAdmin(
        { email: 'co@travel.id', emailVerified: true },
        {
          role: 'CO_SUPER_ADMIN',
          active: true,
          label: 'Co Admin',
          permissions: normalizeAdminTravelPermissions({}),
        }
      )
    ).toBe(true);

    expect(
      isVerifiedTravelAdmin(
        { email: 'staff@travel.id', emailVerified: true },
        {
          role: 'ADMIN_TRAVEL',
          active: true,
          label: 'Admin Travel',
          permissions: normalizeAdminTravelPermissions({ umrahBookings: true }),
        }
      )
    ).toBe(true);
  });

  it('normalizes travel admin permission flags strictly as booleans', () => {
    const perms = normalizeAdminTravelPermissions({
      umrahBookings: true,
      storeOrders: 1 as unknown as boolean,
      convoyMonitor: undefined,
    });
    expect(perms).toEqual({
      umrahBookings: true,
      umrahPackages: false,
      storeOrders: true,
      storeCatalog: false,
      convoyMonitor: false,
      featureVisibility: false,
      canCreateRooms: false,
    });
  });

  it('validates email format and computes deterministic lowercase SHA-256 hex', async () => {
    expect(isValidTourLeaderEmail('Mutawwif@Travel.id')).toBe(true);
    expect(isValidTourLeaderEmail('not-an-email')).toBe(false);

    const h1 = await computeEmailSha256Hex('  Test@Example.COM ');
    const h2 = await computeEmailSha256Hex('test@example.com');
    expect(h1).toBe(h2);
    expect(h1).toMatch(/^[a-f0-9]{64}$/);
  });

  it('sanitizes and round-trips room activity completion records', () => {
    const ids = sanitizeCompletedActivityIds([
      'act-1',
      'act-1',
      '',
      'act-2',
      123,
    ]);
    expect(ids).toEqual(['act-1', 'act-2']);

    const serialized = serializeActivityCompletedRecords(ids, {
      'act-1': '08:15',
      'act-2': '09|30',
    });
    expect(serialized).toEqual(['act-1|08:15', 'act-2|09:30']);

    const parsed = parseActivityCompletedRecords([
      ...serialized,
      'invalid-entry',
    ]);
    expect(parsed).toEqual({
      'act-1': '08:15',
      'act-2': '09:30',
    });
  });
});
