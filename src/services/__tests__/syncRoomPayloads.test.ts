import { describe, expect, it, vi } from 'vitest';

vi.mock('../../firebase', () => ({
  auth: { currentUser: null },
  db: {},
  handleFirestoreError: vi.fn(),
  OperationType: {
    CREATE: 'create',
    UPDATE: 'update',
    DELETE: 'delete',
    LIST: 'list',
    GET: 'get',
    WRITE: 'write',
  },
}));

import { INITIAL_ROUTE_CONFIG } from '../../data/convoyPresets';
import {
  buildCreateSyncedRoomPayloads,
  findFailingRoomCreatePredicates,
} from '../sync/syncRoomService';

const VALID_SHA256 = 'a'.repeat(64);

describe('syncRoomService.buildCreateSyncedRoomPayloads', () => {
  it('builds valid ConvoyRoom and RoomJoinMeta payloads matching firestore.rules bounds', () => {
    const { roomPayload, roomJoinMetaPayload, usagePayload } =
      buildCreateSyncedRoomPayloads({
        roomId: 'UMR-MNQS',
        roomTitle: 'Rombongan Ziarah Makkah',
        normalizedPassword: 'ABC123',
        passwordHash: VALID_SHA256,
        leaderUid: 'xNZcUNfCMuQ1R5j8dNnUIHlopJA2',
        routeConfig: INITIAL_ROUTE_CONFIG,
        initialLat: 21.418,
        initialLng: 39.8275,
        effectiveTier: 'ANNUAL',
        maxMembersPerRoom: 250,
        maxDestinationStops: 12,
        expiresAtMs: 0,
        currentRoomsCreated: 0,
        monthKey: '2026-12',
      });

    expect(roomPayload.roomId).toBe('UMR-MNQS');
    expect(roomPayload.status).toBe('ACTIVE');
    expect(roomPayload.memberCount).toBe(1);
    expect(roomPayload.ownerPlanTier).toBe('ANNUAL');
    expect(roomPayload.maxMembersAllowed).toBe(250);
    expect(roomPayload.expiresAtMs).toBe(0);
    expect(roomPayload.encodedPolyline.length).toBeLessThanOrEqual(16384);
    expect(roomPayload.totalRouteMeters).toBeGreaterThanOrEqual(100);
    expect(roomPayload.offRouteToleranceMeters).toBeGreaterThanOrEqual(10);
    expect(roomPayload.maxStragglerDistanceMeters).toBeGreaterThanOrEqual(100);
    expect(Object.keys(roomPayload).length + 2).toBeLessThanOrEqual(37);

    expect(roomJoinMetaPayload).toEqual({
      roomId: 'UMR-MNQS',
      leaderUid: 'xNZcUNfCMuQ1R5j8dNnUIHlopJA2',
      status: 'ACTIVE',
      ownerPlanTier: 'ANNUAL',
      maxMembersAllowed: 250,
      expiresAtMs: 0,
      requiresPassword: true,
      passwordHash: VALID_SHA256,
    });

    expect(usagePayload).toEqual({
      uid: 'xNZcUNfCMuQ1R5j8dNnUIHlopJA2',
      monthKey: '2026-12',
      roomsCreatedCount: 1,
      lastRoomId: 'UMR-MNQS',
    });
  });

  it('guards NaN/Infinity route metrics, blank titles, and oversized stop/instruction arrays', () => {
    const { roomPayload, roomJoinMetaPayload, safeInitialLat, safeInitialLng } =
      buildCreateSyncedRoomPayloads({
        roomId: 'UMR-TEST',
        roomTitle: '   ',
        normalizedPassword: 'PASS99',
        passwordHash: VALID_SHA256,
        leaderUid: 'leader-1',
        routeConfig: {
          ...INITIAL_ROUTE_CONFIG,
          originName: '   ',
          originAddress: '',
          destinationName: '   ',
          destinationAddress: '',
          totalRouteMeters: Number.NaN,
          estimatedDurationMillis: Number.POSITIVE_INFINITY,
          offRouteToleranceMeters: -50,
          maxStragglerDistanceMeters: 99999999,
          waypoints: [
            { xFraction: 0.1, yFraction: 0.9, latitude: Number.NaN, longitude: 39.8 },
          ],
          destinationStops: Array.from({ length: 15 }, (_, idx) => ({
            id: `stop-${idx}!@#`,
            name: '   ',
            address: 'A'.repeat(300),
            latitude: 21.4 + idx * 0.01,
            longitude: 39.8,
          })),
        },
        initialLat: Number.NaN,
        initialLng: Number.NaN,
        effectiveTier: 'FREE',
        maxMembersPerRoom: 5,
        maxDestinationStops: 1,
        expiresAtMs: 43200000,
        currentRoomsCreated: 0,
        monthKey: '2026-12',
      });

    expect(Number.isFinite(safeInitialLat)).toBe(true);
    expect(Number.isFinite(safeInitialLng)).toBe(true);
    expect(Number.isFinite(roomPayload.destLat)).toBe(true);
    expect(Number.isFinite(roomPayload.destLng)).toBe(true);
    expect(Number.isFinite(roomPayload.originLat)).toBe(true);
    expect(Number.isFinite(roomPayload.originLng)).toBe(true);
    expect(roomPayload.roomTitle).toBe('Rombongan Umroh');
    expect(roomPayload.destinationName).toBe('Titik Tujuan');
    expect(roomPayload.originName).toBe('Titik Keberangkatan');
    expect(roomPayload.totalRouteMeters).toBe(1200);
    expect(roomPayload.offRouteToleranceMeters).toBe(10);
    expect(roomPayload.maxStragglerDistanceMeters).toBe(50000);
    expect(roomPayload.destinationStops).toHaveLength(1);
    expect(roomPayload.destinationStops?.[0].id).toBe('stop-0');
    expect(roomPayload.destinationStops?.[0].name).toBe('Titik Tujuan 1');
    expect(roomPayload.destinationStops?.[0].address).toHaveLength(240);
    expect(roomJoinMetaPayload.maxMembersAllowed).toBe(5);
  });

  it('keeps roomPayload and roomJoinMetaPayload keys in strict parity with firestore.rules', async () => {
    const fs = await import('node:fs');
    const path = await import('node:path');
    const rulesText = fs.readFileSync(
      path.resolve(process.cwd(), 'firestore.rules'),
      'utf8'
    );

    const extractKeys = (fnName: string, method: 'hasAll' | 'hasOnly') => {
      const fnIdx = rulesText.indexOf(`function ${fnName}(`);
      expect(fnIdx).toBeGreaterThan(-1);
      const slice = rulesText.slice(fnIdx, fnIdx + 3500);
      const regex = new RegExp(`data\\.keys\\(\\)\\.${method}\\(\\[([\\s\\S]*?)\\]\\)`);
      const match = slice.match(regex);
      expect(match).not.toBeNull();
      return Array.from(match![1].matchAll(/'([^']+)'/g), (m) => m[1]);
    };

    const convoyHasAll = extractKeys('isValidConvoyRoom', 'hasAll');
    const convoyHasOnly = extractKeys('isValidConvoyRoom', 'hasOnly');
    const metaHasAll = extractKeys('isValidRoomJoinMeta', 'hasAll');
    const metaHasOnly = extractKeys('isValidRoomJoinMeta', 'hasOnly');

    const { roomPayload, roomJoinMetaPayload } = buildCreateSyncedRoomPayloads({
      roomId: 'UMR-PMEZ',
      roomTitle: 'Rombongan Ziarah Makkah',
      normalizedPassword: 'PASS12',
      passwordHash: VALID_SHA256,
      leaderUid: 'xNZcUNfCMuQ1R5j8dNnUIHlopJA2',
      routeConfig: INITIAL_ROUTE_CONFIG,
      initialLat: 21.418,
      initialLng: 39.8275,
      effectiveTier: 'ANNUAL',
      maxMembersPerRoom: 250,
      maxDestinationStops: 12,
      expiresAtMs: 0,
      currentRoomsCreated: 0,
      monthKey: '2026-12',
    });

    const roomKeys = new Set([...Object.keys(roomPayload), 'createdAt', 'updatedAt']);
    for (const reqKey of convoyHasAll) {
      expect(roomKeys.has(reqKey)).toBe(true);
    }
    for (const key of roomKeys) {
      expect(convoyHasOnly).toContain(key);
    }
    expect(
      findFailingRoomCreatePredicates(
        { ...roomPayload, createdAt: new Date(), updatedAt: new Date() },
        'UMR-PMEZ',
        'xNZcUNfCMuQ1R5j8dNnUIHlopJA2'
      )
    ).toEqual([]);

    const metaKeys = new Set([...Object.keys(roomJoinMetaPayload), 'updatedAt']);
    for (const reqKey of metaHasAll) {
      expect(metaKeys.has(reqKey)).toBe(true);
    }
    for (const key of metaKeys) {
      expect(metaHasOnly).toContain(key);
    }
  });
});
