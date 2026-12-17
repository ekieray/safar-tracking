import { beforeEach, describe, expect, it, vi } from 'vitest';

const syncMocks = vi.hoisted(() => ({
  publishMemberTelemetry: vi.fn(),
  sendRoomMessage: vi.fn(),
  sendPriorityRoomBroadcast: vi.fn(),
}));

vi.mock('../convoySyncService', () => ({
  publishMemberTelemetry: syncMocks.publishMemberTelemetry,
  sendRoomMessage: syncMocks.sendRoomMessage,
  sendPriorityRoomBroadcast: syncMocks.sendPriorityRoomBroadcast,
}));

import {
  enqueuePriorityBroadcast,
  enqueueRoomMessage,
  enqueueTelemetryUpdate,
  flushOfflineSyncQueue,
  getOfflineQueueCount,
} from '../offlineSyncQueue';

function setupStorageMock(online = true) {
  const store = new Map<string, string>();
  const mockWindow = {
    localStorage: {
      getItem: (key: string) => store.get(key) ?? null,
      setItem: (key: string, value: string) => {
        store.set(key, value);
      },
      removeItem: (key: string) => {
        store.delete(key);
      },
      clear: () => {
        store.clear();
      },
    },
  };
  Object.defineProperty(globalThis, 'window', {
    value: mockWindow,
    configurable: true,
    writable: true,
  });
  Object.defineProperty(globalThis, 'navigator', {
    value: { onLine: online },
    configurable: true,
    writable: true,
  });
  return store;
}

describe('offlineSyncQueue resilience', () => {
  beforeEach(() => {
    setupStorageMock(true);
    syncMocks.publishMemberTelemetry.mockReset();
    syncMocks.sendRoomMessage.mockReset();
    syncMocks.sendPriorityRoomBroadcast.mockReset();
  });

  it('coalesces telemetry updates per room & uid and deduplicates messages by id', () => {
    enqueueTelemetryUpdate({
      roomId: 'UMR-01',
      uid: 'u-1',
      patch: {
        latitude: 21.41,
        longitude: 39.82,
        speedKmh: 10,
        heading: 0,
        accuracyMeters: 15,
        routeProgress: 0.1,
        xFraction: 0.2,
        yFraction: 0.2,
      },
    });
    enqueueTelemetryUpdate({
      roomId: 'UMR-01',
      uid: 'u-1',
      patch: {
        latitude: 21.42,
        longitude: 39.83,
        speedKmh: 20,
        heading: 90,
        accuracyMeters: 10,
        routeProgress: 0.5,
        xFraction: 0.5,
        yFraction: 0.5,
      },
    });
    expect(getOfflineQueueCount()).toBe(1);

    const msgPayload = {
      roomId: 'UMR-01',
      msg: {
        id: 'msg-dup-1',
        senderUid: 'u-1',
        senderName: 'Ahmad',
        senderVehicle: 'Bus 1',
        senderAvatarPreset: 'HELMET_TOURING' as const,
        type: 'TEXT' as const,
        textContent: 'Mohon berkumpul di lobi',
      },
    };
    enqueueRoomMessage(msgPayload);
    enqueueRoomMessage(msgPayload);
    expect(getOfflineQueueCount()).toBe(2);
  });

  it('drops permission-denied items without blocking subsequent queued items', async () => {
    enqueueRoomMessage({
      roomId: 'UMR-01',
      msg: {
        id: 'msg-bad',
        senderUid: 'u-1',
        senderName: 'Ahmad',
        senderVehicle: 'Bus 1',
        senderAvatarPreset: 'HELMET_TOURING',
        type: 'TEXT',
        textContent: 'Akan ditolak permission',
      },
    });
    enqueuePriorityBroadcast({
      roomId: 'UMR-01',
      payload: {
        id: 'bc-1',
        senderUid: 'u-1',
        senderName: 'Ustadz',
        senderVehicle: 'Bus 1',
        senderAvatarPreset: 'PILOT_CLASSIC',
        title: 'Titik Kumpul',
        message: 'Gate 79',
        atLabel: '10:00',
      },
    });

    syncMocks.sendRoomMessage.mockRejectedValueOnce(
      new Error('PERMISSION_DENIED: Missing or insufficient permissions.')
    );
    syncMocks.sendPriorityRoomBroadcast.mockResolvedValueOnce(undefined);

    const result = await flushOfflineSyncQueue();
    expect(result.flushed).toBe(1);
    expect(result.remaining).toBe(0);
    expect(getOfflineQueueCount()).toBe(0);
  });

  it('halts flush and preserves remaining order on transient network failure', async () => {
    enqueueTelemetryUpdate({
      roomId: 'UMR-01',
      uid: 'u-1',
      patch: {
        latitude: 21.42,
        longitude: 39.83,
        speedKmh: 20,
        heading: 90,
        accuracyMeters: 10,
        routeProgress: 0.5,
        xFraction: 0.5,
        yFraction: 0.5,
      },
    });
    enqueueRoomMessage({
      roomId: 'UMR-01',
      msg: {
        id: 'msg-1',
        senderUid: 'u-1',
        senderName: 'Ahmad',
        senderVehicle: 'Bus 1',
        senderAvatarPreset: 'HELMET_TOURING',
        type: 'TEXT',
        textContent: 'Tunggu',
      },
    });

    syncMocks.publishMemberTelemetry.mockRejectedValueOnce(
      new Error('Network unavailable')
    );

    const result = await flushOfflineSyncQueue();
    expect(result.flushed).toBe(0);
    expect(result.remaining).toBe(2);
    expect(syncMocks.sendRoomMessage).not.toHaveBeenCalled();
  });
});
