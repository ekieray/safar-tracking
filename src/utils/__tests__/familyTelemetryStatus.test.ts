import { describe, expect, it } from 'vitest';
import {
  deriveBatteryStatusSummary,
  deriveSignalStatusSummary,
} from '../familyTelemetryStatus';

describe('deriveBatteryStatusSummary', () => {
  it('returns low tone when battery is 15% or below', () => {
    const res = deriveBatteryStatusSummary(12, false);
    expect(res.tone).toBe('low');
    expect(res.label).toBe('Baterai Kritis (12%)');
    expect(res.percentText).toBe('12%');
  });

  it('returns warn tone when battery is between 16% and 30% with battery saver detail', () => {
    const res = deriveBatteryStatusSummary(24, true);
    expect(res.tone).toBe('warn');
    expect(res.label).toBe('Baterai Menipis (24%)');
    expect(res.detail).toContain('Mode hemat daya aktif');
  });

  it('returns good tone above 30%', () => {
    const res = deriveBatteryStatusSummary(87.4, false);
    expect(res.tone).toBe('good');
    expect(res.label).toBe('Baterai 87%');
    expect(res.percentText).toBe('87%');
  });

  it('clamps out-of-range battery numbers cleanly', () => {
    expect(deriveBatteryStatusSummary(140, false).percentText).toBe('100%');
    expect(deriveBatteryStatusSummary(-5, false).tone).toBe('low');
    expect(deriveBatteryStatusSummary(-5, false).percentText).toBe('0%');
  });

  it('handles missing battery percent with batterySaver fallback', () => {
    const unknownSaver = deriveBatteryStatusSummary(undefined, true);
    expect(unknownSaver.tone).toBe('unknown');
    expect(unknownSaver.label).toBe('Mode Hemat Daya');
    expect(unknownSaver.percentText).toBe('--');

    const unknownPlain = deriveBatteryStatusSummary(null, false);
    expect(unknownPlain.tone).toBe('unknown');
    expect(unknownPlain.label).toBe('Belum Dilaporkan');
  });
});

describe('deriveSignalStatusSummary', () => {
  const baseNow = 1_700_000_100_000;

  it('marks signal paused when connectionStatus is OFFLINE', () => {
    const res = deriveSignalStatusSummary({
      connectionStatus: 'OFFLINE',
      accuracyMeters: 25,
      lastUpdatedMs: baseNow - 5_000,
      nowMs: baseNow,
    });
    expect(res.tone).toBe('paused');
    expect(res.label).toBe('Sinyal Terjeda');
    expect(res.isStaleOrOffline).toBe(true);
    expect(res.detail).toContain('kuota');
  });

  it('marks signal paused when last update exceeds stale threshold (75s)', () => {
    const res = deriveSignalStatusSummary({
      connectionStatus: 'CONNECTED',
      accuracyMeters: 18,
      lastUpdatedMs: baseNow - 80_000,
      nowMs: baseNow,
    });
    expect(res.tone).toBe('paused');
    expect(res.isStaleOrOffline).toBe(true);
  });

  it('marks signal weak on WEAK_SIGNAL status or accuracyMeters > 120', () => {
    const byStatus = deriveSignalStatusSummary({
      connectionStatus: 'WEAK_SIGNAL',
      accuracyMeters: 85,
      lastUpdatedMs: baseNow - 10_000,
      nowMs: baseNow,
    });
    expect(byStatus.tone).toBe('weak');
    expect(byStatus.label).toBe('Sinyal Lemah');
    expect(byStatus.isStaleOrOffline).toBe(false);

    const byAccuracy = deriveSignalStatusSummary({
      connectionStatus: 'CONNECTED',
      accuracyMeters: 210,
      lastUpdatedMs: baseNow - 10_000,
      nowMs: baseNow,
    });
    expect(byAccuracy.tone).toBe('weak');
    expect(byAccuracy.detail).toContain('±210 m');
  });

  it('marks signal good when connected and fresh with strong accuracy', () => {
    const res = deriveSignalStatusSummary({
      connectionStatus: 'CONNECTED',
      accuracyMeters: 15,
      lastUpdatedMs: baseNow - 12_000,
      nowMs: baseNow,
    });
    expect(res.tone).toBe('good');
    expect(res.label).toBe('Sinyal Terhubung');
    expect(res.isStaleOrOffline).toBe(false);
    expect(res.detail).toContain('±15 m');
  });
});
