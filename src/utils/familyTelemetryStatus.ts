import { ConnectionStatus } from '../types/convoy';

export type BatteryStatusTone = 'good' | 'warn' | 'low' | 'unknown';
export type SignalStatusTone = 'good' | 'weak' | 'paused';

export interface BatteryStatusSummary {
  tone: BatteryStatusTone;
  label: string;
  detail: string;
  percentText: string;
}

export interface SignalStatusSummary {
  tone: SignalStatusTone;
  label: string;
  detail: string;
  isStaleOrOffline: boolean;
}

export function deriveBatteryStatusSummary(
  batteryPercent?: number | null,
  batterySaver?: boolean
): BatteryStatusSummary {
  if (typeof batteryPercent === 'number' && Number.isFinite(batteryPercent)) {
    const pct = Math.max(0, Math.min(100, Math.round(batteryPercent)));
    if (pct <= 15) {
      return {
        tone: 'low',
        label: `Baterai Kritis (${pct}%)`,
        detail: 'Daya hampir habis — ponsel bisa mati sementara, lokasi terakhir tetap tersimpan.',
        percentText: `${pct}%`,
      };
    }
    if (pct <= 30) {
      return {
        tone: 'warn',
        label: `Baterai Menipis (${pct}%)`,
        detail: batterySaver
          ? 'Mode hemat daya aktif · pembaruan GPS lebih jarang untuk menghemat baterai.'
          : 'Pembaruan lokasi bisa melambat jika baterai terus menurun.',
        percentText: `${pct}%`,
      };
    }
    return {
      tone: 'good',
      label: `Baterai ${pct}%`,
      detail: batterySaver
        ? 'Mode hemat daya aktif · pembaruan posisi dijadwalkan berkala.'
        : 'Daya perangkat jamaah dalam kondisi cukup.',
      percentText: `${pct}%`,
    };
  }

  return {
    tone: 'unknown',
    label: batterySaver ? 'Mode Hemat Daya' : 'Belum Dilaporkan',
    detail: batterySaver
      ? 'Penghemat baterai aktif sehingga interval GPS lebih hemat.'
      : 'Perangkat tidak mengirim persentase baterai (normal di beberapa browser).',
    percentText: '--',
  };
}

export function deriveSignalStatusSummary(params: {
  connectionStatus?: ConnectionStatus;
  accuracyMeters?: number;
  lastUpdatedMs?: number;
  nowMs: number;
  staleThresholdMs?: number;
}): SignalStatusSummary {
  const {
    connectionStatus = 'CONNECTED',
    accuracyMeters = 0,
    lastUpdatedMs = 0,
    nowMs,
    staleThresholdMs = 75_000,
  } = params;

  const isStale =
    lastUpdatedMs > 0 && nowMs - lastUpdatedMs >= staleThresholdMs;
  const roundedAcc =
    typeof accuracyMeters === 'number' && Number.isFinite(accuracyMeters) && accuracyMeters > 0
      ? Math.round(accuracyMeters)
      : 0;

  if (connectionStatus === 'OFFLINE' || isStale) {
    return {
      tone: 'paused',
      label: 'Sinyal Terjeda',
      detail:
        'Kemungkinan kendala jaringan, area dalam gedung/padat, kuota data habis, atau baterai lemah.',
      isStaleOrOffline: true,
    };
  }

  if (connectionStatus === 'WEAK_SIGNAL' || roundedAcc > 120) {
    return {
      tone: 'weak',
      label: 'Sinyal Lemah',
      detail:
        roundedAcc > 0
          ? `Akurasi perkiraan ±${roundedAcc} m · titik peta hanya gambaran posisi.`
          : 'Kualitas GPS/seluler lemah · titik peta hanya gambaran posisi.',
      isStaleOrOffline: false,
    };
  }

  return {
    tone: 'good',
    label: 'Sinyal Terhubung',
    detail:
      roundedAcc > 0
        ? `Gambaran posisi terakhir (±${roundedAcc} m).`
        : 'Gambaran posisi terakhir terdeteksi.',
    isStaleOrOffline: false,
  };
}
