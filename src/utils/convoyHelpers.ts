import {
  ConvoyMember,
  ConvoyRouteConfig,
  DestinationStop,
  MapPosition,
  OffRouteAlertState,
  RoomMessage,
  RoutePoint,
  StragglerAlertState,
  TourRoom,
  UserRole,
} from '../types/convoy';
import {
  computeClosestCoLeader,
  evaluatePositionAlongRoute,
  haversineMeters,
} from './geo';

export function formatClockHHmm(date: Date = new Date()): string {
  return `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`;
}

export function currentClock(): string {
  return formatClockHHmm(new Date());
}

export function createInitialMessages(roomCode: string): RoomMessage[] {
  return [
    {
      id: 'init-sys',
      senderId: 'system',
      senderName: 'Sistem Rombongan',
      senderVehicle: '',
      type: 'SYSTEM',
      textContent: `Grup ${roomCode} aktif. Jaga kekompakan rombongan dan pantau posisi Pendamping.`,
      timestampLabel: currentClock(),
    },
    {
      id: 'init-1',
      senderId: 'leader',
      senderName: 'Ust. H. Ahmad Fauzi',
      senderVehicle: 'Bus Rombongan 01',
      type: 'TEXT',
      textContent:
        'Rombongan siap berangkat. Ikuti jalur resmi yang sudah ditetapkan menuju Masjidil Haram.',
      timestampLabel: currentClock(),
      senderAvatarPreset: 'RIDER_CAPTAIN',
    },
  ];
}

function buildPolylineToDestination(start: RoutePoint, end: RoutePoint): RoutePoint[] {
  const mid1: RoutePoint = {
    xFraction: start.xFraction + (end.xFraction - start.xFraction) * 0.33,
    yFraction: start.yFraction + (end.yFraction - start.yFraction) * 0.33,
    latitude: start.latitude + (end.latitude - start.latitude) * 0.33,
    longitude: start.longitude + (end.longitude - start.longitude) * 0.33,
  };
  const mid2: RoutePoint = {
    xFraction: start.xFraction + (end.xFraction - start.xFraction) * 0.66,
    yFraction: start.yFraction + (end.yFraction - start.yFraction) * 0.66,
    latitude: start.latitude + (end.latitude - start.latitude) * 0.66,
    longitude: start.longitude + (end.longitude - start.longitude) * 0.66,
  };
  return [start, mid1, mid2, end];
}

export function getEffectiveDestinationStops(cfg: ConvoyRouteConfig): DestinationStop[] {
  if (cfg.destinationStops && cfg.destinationStops.length > 0) {
    return cfg.destinationStops;
  }
  const lastWp = cfg.waypoints[cfg.waypoints.length - 1];
  return [
    {
      id: 'stop-fallback-1',
      name: cfg.destinationName || 'Titik Tujuan',
      address: cfg.destinationAddress || cfg.destinationName || 'Titik Tujuan',
      latitude: lastWp?.latitude ?? 21.4225,
      longitude: lastWp?.longitude ?? 39.8262,
    },
  ];
}

export function buildMultiStopPolyline(
  start: RoutePoint,
  stops: Array<{ latitude: number; longitude: number }>
): RoutePoint[] {
  if (stops.length === 0) return [start];
  if (stops.length === 1) {
    return buildPolylineToDestination(start, {
      xFraction: 0.86,
      yFraction: 0.14,
      latitude: stops[0].latitude,
      longitude: stops[0].longitude,
    });
  }
  const totalStops = stops.length;
  return [
    start,
    ...stops.map((stop, idx) => {
      const frac = (idx + 1) / totalStops;
      return {
        xFraction: 0.14 + frac * 0.72,
        yFraction: 0.86 - frac * 0.72,
        latitude: stop.latitude,
        longitude: stop.longitude,
      };
    }),
  ];
}

export function estimateMultiStopMeters(
  start: { latitude: number; longitude: number },
  stops: Array<{ latitude: number; longitude: number }>
): number {
  if (stops.length === 0) return 500;
  let meters = 0;
  let prev = { lat: start.latitude, lng: start.longitude };
  for (const stop of stops) {
    const cur = { lat: stop.latitude, lng: stop.longitude };
    meters += haversineMeters(prev, cur);
    prev = cur;
  }
  return Math.max(500, Math.round(meters * 1.25));
}

export function interpolateAlongPolyline(
  progress: number,
  waypoints: RoutePoint[],
  lateralOffset: number,
  speedKmh: number
): MapPosition {
  const p = Math.max(0.05, Math.min(0.95, progress));
  if (waypoints.length < 2) {
    return {
      routeProgress: p,
      xFraction: 0.5,
      yFraction: 0.5,
      latitude: 21.4225,
      longitude: 39.8262,
      speedKmh,
    };
  }
  const segCount = waypoints.length - 1;
  const scaled = p * segCount;
  const idx = Math.max(0, Math.min(segCount - 1, Math.floor(scaled)));
  const localT = scaled - idx;
  const a = waypoints[idx];
  const b = waypoints[idx + 1];

  const dx = b.xFraction - a.xFraction;
  const dy = b.yFraction - a.yFraction;
  const len = Math.max(0.001, Math.hypot(dx, dy));
  const perpX = -dy / len;
  const perpY = dx / len;

  const dLat = b.latitude - a.latitude;
  const dLng = b.longitude - a.longitude;
  const geoLen = Math.max(0.0001, Math.hypot(dLat, dLng));
  const latShift = (-dLng / geoLen) * lateralOffset * 0.03;
  const lngShift = (dLat / geoLen) * lateralOffset * 0.03;

  return {
    routeProgress: p,
    xFraction: Math.max(0.06, Math.min(0.94, a.xFraction + dx * localT + perpX * lateralOffset)),
    yFraction: Math.max(0.06, Math.min(0.94, a.yFraction + dy * localT + perpY * lateralOffset)),
    latitude: a.latitude + dLat * localT + latShift,
    longitude: a.longitude + dLng * localT + lngShift,
    speedKmh,
  };
}

const ACTIVE_SYNCED_ROOM_STORAGE_KEY = 'safar_active_synced_room_v1';

interface PersistedSyncedRoomRef {
  roomId: string;
  uid: string;
  role: UserRole;
  savedAtMs: number;
}

export function savePersistedSyncedRoom(ref: PersistedSyncedRoomRef | null): void {
  if (typeof window === 'undefined') return;
  try {
    if (!ref) {
      window.localStorage.removeItem(ACTIVE_SYNCED_ROOM_STORAGE_KEY);
    } else {
      window.localStorage.setItem(ACTIVE_SYNCED_ROOM_STORAGE_KEY, JSON.stringify(ref));
    }
  } catch {
    // Ignore storage quota errors
  }
}

export function loadPersistedSyncedRoom(): PersistedSyncedRoomRef | null {
  if (typeof window === 'undefined') return null;
  try {
    const raw = window.localStorage.getItem(ACTIVE_SYNCED_ROOM_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<PersistedSyncedRoomRef>;
    if (
      typeof parsed.roomId !== 'string' ||
      !parsed.roomId.trim() ||
      typeof parsed.uid !== 'string' ||
      !parsed.uid.trim()
    ) {
      return null;
    }
    return {
      roomId: parsed.roomId.trim().toUpperCase(),
      uid: parsed.uid.trim(),
      role: parsed.role === 'TOUR_LEADER' ? 'TOUR_LEADER' : 'MEMBER',
      savedAtMs: Number(parsed.savedAtMs || 0),
    };
  } catch {
    return null;
  }
}

export function evaluateRoomSafety(
  rawMembers: ConvoyMember[],
  routeConfig: ConvoyRouteConfig,
  failoverContext?: {
    originalLeaderUid?: string;
    actingLeaderUid?: string;
    leaderTroubleActive?: boolean;
    coMutawwifUids?: string[];
  }
): {
  members: ConvoyMember[];
  offRouteAlert: OffRouteAlertState;
  stragglerAlert: StragglerAlertState;
  coLeaderUid: string;
} {
  const enriched = rawMembers.map((member) => {
    const hasValidGeo =
      Math.abs(member.mapPosition.latitude) > 0.001 ||
      Math.abs(member.mapPosition.longitude) > 0.001;
    if (hasValidGeo && routeConfig.waypoints.length >= 2) {
      const geoEval = evaluatePositionAlongRoute(
        {
          lat: member.mapPosition.latitude,
          lng: member.mapPosition.longitude,
        },
        routeConfig.waypoints,
        routeConfig.totalRouteMeters
      );
      return {
        ...member,
        routeDistanceMeters: geoEval.distanceTraveledMeters,
        offRouteMeters: geoEval.offRouteMeters,
        mapPosition: {
          ...member.mapPosition,
          routeProgress: geoEval.routeProgress,
        },
      };
    }

    const routeDistanceMeters = Math.round(
      member.mapPosition.routeProgress * routeConfig.totalRouteMeters
    );
    return { ...member, routeDistanceMeters, offRouteMeters: 0 };
  });

  const sorted = [...enriched].sort(
    (a, b) => b.routeDistanceMeters - a.routeDistanceMeters
  );
  const rankMap = new Map(sorted.map((m, idx) => [m.id, idx + 1]));

  const originalLeader =
    (failoverContext?.originalLeaderUid
      ? enriched.find((m) => m.id === failoverContext.originalLeaderUid)
      : undefined) || enriched.find((m) => m.role === 'TOUR_LEADER');
  const origLeaderId =
    failoverContext?.originalLeaderUid || originalLeader?.id || '';
  const closestResult = computeClosestCoLeader(
    enriched.map((m) => ({
      ...m,
      convoyOrderRank: rankMap.get(m.id) ?? 1,
    })),
    origLeaderId
  );
  const coLeaderUid = closestResult.coLeaderUid ?? '';
  const troubleActive = Boolean(failoverContext?.leaderTroubleActive);
  const effectiveActingUid =
    troubleActive && failoverContext?.actingLeaderUid
      ? failoverContext.actingLeaderUid
      : troubleActive
        ? coLeaderUid
        : '';

  const hasManualSweeper = enriched.some((m) => m.isSweeper && !m.isAutoSweeper);
  let autoSweeperId = '';
  if (!hasManualSweeper && sorted.length >= 2) {
    const nonLeaderRearmost = [...sorted]
      .reverse()
      .find(
        (m) =>
          m.id !== origLeaderId &&
          m.id !== effectiveActingUid &&
          m.role !== 'TOUR_LEADER'
      );
    autoSweeperId = (nonLeaderRearmost ?? sorted[sorted.length - 1])?.id ?? '';
  }

  const rankedMembers = enriched.map((m) => {
    const isManualSweeper = Boolean(m.isSweeper && !m.isAutoSweeper);
    const isAutoSweeper = Boolean(
      !hasManualSweeper && autoSweeperId && m.id === autoSweeperId
    );
    return {
      ...m,
      convoyOrderRank: rankMap.get(m.id) ?? 1,
      distanceToLeaderMeters: closestResult.distanceByMemberId.get(m.id) ?? 0,
      isCoLeader: Boolean(coLeaderUid && m.id === coLeaderUid),
      isActingLeader: Boolean(
        troubleActive && effectiveActingUid && m.id === effectiveActingUid
      ),
      isCoMutawwif: Boolean(failoverContext?.coMutawwifUids?.includes(m.id)),
      isSweeper: isManualSweeper || isAutoSweeper,
      isAutoSweeper,
    };
  });

  const sortedRanked = [...rankedMembers].sort(
    (a, b) => b.routeDistanceMeters - a.routeDistanceMeters
  );

  const self = rankedMembers.find((m) => m.isCurrentUser);
  const selfDeviation = self?.offRouteMeters ?? 0;
  const offRouteAlert: OffRouteAlertState = {
    isOffRoute: selfDeviation > routeConfig.offRouteToleranceMeters,
    deviationMeters: selfDeviation,
    toleranceMeters: routeConfig.offRouteToleranceMeters,
  };

  let stragglerAlert: StragglerAlertState = {
    isTriggered: false,
    trailingMember: null,
    aheadMember: null,
    gapMeters: 0,
    maxAllowedMeters: routeConfig.maxStragglerDistanceMeters,
  };

  if (sortedRanked.length >= 2) {
    const designatedSweeper = sortedRanked.find(
      (m) => m.isSweeper && m.id !== sortedRanked[sortedRanked.length - 1].id
    );
    const aheadMember = designatedSweeper ?? sortedRanked[sortedRanked.length - 2];
    const trailingMember = sortedRanked[sortedRanked.length - 1];
    const gapMeters = Math.max(
      0,
      aheadMember.routeDistanceMeters - trailingMember.routeDistanceMeters
    );
    stragglerAlert = {
      isTriggered: gapMeters > routeConfig.maxStragglerDistanceMeters,
      trailingMember,
      aheadMember,
      gapMeters,
      maxAllowedMeters: routeConfig.maxStragglerDistanceMeters,
    };
  }

  return { members: rankedMembers, offRouteAlert, stragglerAlert, coLeaderUid };
}

export function isRoomEffectiveLeader(
  room: TourRoom | null | undefined,
  uid?: string | null
): boolean {
  if (!room || !uid) return false;
  if (room.coMutawwifUids?.includes(uid)) return true;
  if (room.leaderTroubleActive && room.actingLeaderUid) {
    return room.actingLeaderUid === uid;
  }
  return room.leaderUid === uid;
}

export function isRoomCreatorUser(
  room: TourRoom | null | undefined,
  uid?: string | null,
  fallbackRole?: UserRole | null
): boolean {
  if (!room) return false;
  if (room.isSyncedRoom) {
    return Boolean(uid && room.leaderUid && room.leaderUid === uid);
  }
  const selfMember = room.members.find((m) => m.isCurrentUser);
  if (room.leaderUid && selfMember) {
    return selfMember.id === room.leaderUid && fallbackRole !== 'MEMBER';
  }
  if (selfMember) {
    return selfMember.role === 'TOUR_LEADER' && fallbackRole !== 'MEMBER';
  }
  return fallbackRole === 'TOUR_LEADER';
}

export function landmarkForProgress(progress: number): string {
  if (progress < 0.3) return 'Hotel Area Ajyad';
  if (progress < 0.5) return 'Jalur Menuju Bab Al-Malik';
  if (progress < 0.7) return 'Pelataran Selatan Haram';
  return 'Gerbang Masjidil Haram';
}

export function generateUniqueRoomId(): string {
  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  let suffix = '';
  if (typeof crypto !== 'undefined' && typeof crypto.getRandomValues === 'function') {
    const values = new Uint32Array(4);
    crypto.getRandomValues(values);
    for (let i = 0; i < 4; i++) {
      suffix += chars[values[i] % chars.length];
    }
  } else {
    for (let i = 0; i < 4; i++) {
      suffix += chars[Math.floor(Math.random() * chars.length)];
    }
  }
  return `UMR-${suffix}`;
}

export function extractRoomId(raw: string): string {
  const trimmed = raw.trim();
  if (!trimmed) return '';
  const queryMatch = trimmed.match(/[?&]room=([A-Za-z0-9_-]{4,32})/i);
  if (queryMatch?.[1]) {
    return queryMatch[1].toUpperCase();
  }
  const joinPathMatch = trimmed.match(/\/join\/([A-Za-z0-9_-]{4,32})/i);
  if (joinPathMatch?.[1]) {
    return joinPathMatch[1].toUpperCase();
  }
  const withoutQuery = trimmed.split('?')[0].replace(/\/+$/, '');
  const segments = withoutQuery.split('/');
  const candidate = (segments[segments.length - 1] || trimmed).trim().toUpperCase();
  return /^[A-Za-z0-9_-]{4,32}$/.test(candidate) ? candidate : '';
}
