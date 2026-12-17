import {
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  query,
  serverTimestamp,
  setDoc,
  updateDoc,
  where,
} from 'firebase/firestore';
import {
  db,
  handleFirestoreError,
  isFirestoreOfflineOrTransientError,
  OperationType,
} from '../../firebase';
import {
  AvatarPreset,
  RoomActivityItem,
  RoutePoint,
  TripHistoryRecord,
  UserRole,
  VehicleType,
} from '../../types/convoy';
import {
  decodePolyline,
  downsampleRoutePoints,
  encodePolyline,
} from '../../utils/geo';
import {
  sanitizeActivityDocId,
  sanitizeCompletedActivityIds,
  serializeActivityCompletedRecords,
  toMillis,
} from './syncShared';

export async function saveTripRecordToFirestore(
  uid: string,
  record: TripHistoryRecord
): Promise<void> {
  const safeId = record.id.replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 64) || `trip-${Date.now()}`;
  const path = `users/${uid}/trips/${safeId}`;
  const geoPoints = record.waypoints
    .filter((pt) => Number.isFinite(pt.latitude) && Number.isFinite(pt.longitude) && (Math.abs(pt.latitude) > 0.001 || Math.abs(pt.longitude) > 0.001))
    .slice(0, 140)
    .map((pt) => ({ lat: pt.latitude, lng: pt.longitude }));
  const encodedPolyline = geoPoints.length >= 2 ? encodePolyline(geoPoints).slice(0, 16384) : '';
  const compactParticipants = record.participants.slice(0, 40).map((p) => ({
    id: String(p.id || '').slice(0, 128),
    fullName: (String(p.fullName || 'Jamaah').trim() || 'Jamaah').slice(0, 80),
    vehicleType: p.vehicleType === 'MOTOR' ? 'MOTOR' : 'MOBIL',
    vehicleDetail: String(p.vehicleDetail || '').slice(0, 80),
    licensePlate: String(p.licensePlate || '').slice(0, 24),
    role: p.role === 'TOUR_LEADER' ? 'TOUR_LEADER' : 'MEMBER',
    isSweeper: Boolean(p.isSweeper),
    avatarPreset: String(p.avatarPreset || 'HELMET_TOURING').slice(0, 40),
  }));
  try {
    await setDoc(doc(db, 'users', uid, 'trips', safeId), {
      id: safeId,
      ownerUid: uid,
      roomId: record.roomId.slice(0, 32),
      tourTitle: record.tourTitle.slice(0, 100),
      dateLabel: record.dateLabel.slice(0, 32),
      timeRangeLabel: record.timeRangeLabel.slice(0, 32),
      durationLabel: record.durationLabel.slice(0, 32),
      durationMinutes: Math.max(0, Math.min(10080, Math.round(record.durationMinutes))),
      distanceKm: Math.max(0, Math.min(20000, Number(record.distanceKm))),
      avgSpeedKmh: Math.max(0, Math.min(350, Math.round(record.avgSpeedKmh))),
      maxSpeedKmh: Math.max(0, Math.min(350, Math.round(record.maxSpeedKmh))),
      userRole: record.userRole,
      destinationName: record.destinationName.slice(0, 120),
      destinationAddress: record.destinationAddress.slice(0, 240),
      encodedPolyline,
      participants: compactParticipants,
      createdAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.CREATE, path);
  }
}

export async function loadUserTripsFromFirestore(
  uid: string
): Promise<TripHistoryRecord[]> {
  const path = `users/${uid}/trips`;
  try {
    const q = query(
      collection(db, 'users', uid, 'trips'),
      where('ownerUid', '==', uid)
    );
    const snap = await getDocs(q);
    return snap.docs
      .map((docSnap) => {
        const d = docSnap.data();
        const encoded = typeof d.encodedPolyline === 'string' ? d.encodedPolyline : '';
        const decodedPoints = encoded ? decodePolyline(encoded) : [];
        const restoredWaypoints: RoutePoint[] =
          decodedPoints.length >= 2 ? downsampleRoutePoints(decodedPoints, 120) : [];
        const rawParticipants = Array.isArray(d.participants) ? d.participants : [];
        const restoredParticipants = rawParticipants
          .filter((item): item is Record<string, unknown> => Boolean(item && typeof item === 'object'))
          .slice(0, 40)
          .map((item, idx) => ({
            id: String(item.id || `p-${idx}`),
            fullName: String(item.fullName || 'Jamaah'),
            vehicleType: (item.vehicleType === 'MOTOR' ? 'MOTOR' : 'MOBIL') as VehicleType,
            vehicleDetail: String(item.vehicleDetail || ''),
            licensePlate: String(item.licensePlate || ''),
            role: (item.role === 'TOUR_LEADER' ? 'TOUR_LEADER' : 'MEMBER') as UserRole,
            isSweeper: Boolean(item.isSweeper),
            avatarPreset: (item.avatarPreset || 'HELMET_TOURING') as AvatarPreset,
          }));
        return {
          sortMs: toMillis(d.createdAt),
          record: {
            id: String(d.id || docSnap.id),
            roomId: String(d.roomId || ''),
            tourTitle: String(d.tourTitle || ''),
            dateLabel: String(d.dateLabel || ''),
            timeRangeLabel: String(d.timeRangeLabel || ''),
            durationLabel: String(d.durationLabel || ''),
            durationMinutes: Number(d.durationMinutes || 0),
            distanceKm: Number(d.distanceKm || 0),
            avgSpeedKmh: Number(d.avgSpeedKmh || 0),
            maxSpeedKmh: Number(d.maxSpeedKmh || 0),
            userRole: (d.userRole === 'TOUR_LEADER' ? 'TOUR_LEADER' : 'MEMBER') as UserRole,
            destinationName: String(d.destinationName || ''),
            destinationAddress: String(d.destinationAddress || ''),
            waypoints: restoredWaypoints,
            visitedCheckpoints: [],
            participants: restoredParticipants,
          } satisfies TripHistoryRecord,
        };
      })
      .sort((a, b) => b.sortMs - a.sortMs)
      .map((item) => item.record);
  } catch (error) {
    if (isFirestoreOfflineOrTransientError(error)) {
      console.warn('Firestore offline saat memuat riwayat safar, memakai data lokal:', path);
      return [];
    }
    handleFirestoreError(error, OperationType.LIST, path);
  }
}

const MANASIK_PROGRESS_PREFIX = 'safar_manasik_progress_v1:';
const MAX_MANASIK_STEP_ITEMS = 24;
const MAX_MANASIK_STEP_ID_LEN = 64;

export interface StoredCheckInEntry {
  stepId: string;
  landmarkName: string;
  checkedInAtLabel: string;
  distanceMeters: number;
  latitude: number;
  longitude: number;
}

function sanitizeCompletedStepIds(raw: unknown): string[] {
  if (!Array.isArray(raw)) return [];
  const seen = new Set<string>();
  const result: string[] = [];
  for (const item of raw) {
    if (typeof item !== 'string') continue;
    const trimmed = item.trim();
    if (!trimmed || trimmed.length > MAX_MANASIK_STEP_ID_LEN) continue;
    if (seen.has(trimmed)) continue;
    seen.add(trimmed);
    result.push(trimmed);
    if (result.length >= MAX_MANASIK_STEP_ITEMS) break;
  }
  return result;
}

function sanitizeCheckInsMap(raw: unknown): Record<string, StoredCheckInEntry> {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return {};
  const result: Record<string, StoredCheckInEntry> = {};
  let count = 0;
  for (const [k, v] of Object.entries(raw as Record<string, unknown>)) {
    if (count >= MAX_MANASIK_STEP_ITEMS) break;
    if (!v || typeof v !== 'object') continue;
    const obj = v as Partial<StoredCheckInEntry>;
    const stepId = String(obj.stepId || k).trim().slice(0, MAX_MANASIK_STEP_ID_LEN);
    if (!stepId) continue;
    result[stepId] = {
      stepId,
      landmarkName: String(obj.landmarkName || '').trim().slice(0, 80),
      checkedInAtLabel: String(obj.checkedInAtLabel || '').trim().slice(0, 16),
      distanceMeters: Number.isFinite(Number(obj.distanceMeters))
        ? Math.max(0, Math.round(Number(obj.distanceMeters)))
        : 0,
      latitude: Number.isFinite(Number(obj.latitude)) ? Number(obj.latitude) : 0,
      longitude: Number.isFinite(Number(obj.longitude)) ? Number(obj.longitude) : 0,
    };
    count += 1;
  }
  return result;
}

function serializeCheckInsToRecords(
  checkIns: Record<string, StoredCheckInEntry>,
  guidePrefix: 'umrah_' | 'haji_'
): string[] {
  const records: string[] = [];
  for (const entry of Object.values(checkIns)) {
    if (!entry.stepId.startsWith(guidePrefix)) continue;
    const safeLandmark = entry.landmarkName.replace(/\|/g, ' ').slice(0, 80);
    const safeClock = entry.checkedInAtLabel.replace(/\|/g, ':').slice(0, 16);
    const line = `${entry.stepId}|${safeLandmark}|${safeClock}|${entry.distanceMeters}|${entry.latitude.toFixed(5)}|${entry.longitude.toFixed(5)}`;
    if (line.length <= 240) {
      records.push(line);
    }
    if (records.length >= MAX_MANASIK_STEP_ITEMS) break;
  }
  return records;
}

function parseCheckInRecords(raw: unknown): Record<string, StoredCheckInEntry> {
  if (!Array.isArray(raw)) return {};
  const out: Record<string, StoredCheckInEntry> = {};
  for (const item of raw) {
    if (typeof item !== 'string') continue;
    const parts = item.split('|');
    if (parts.length < 4) continue;
    const stepId = parts[0].trim().slice(0, MAX_MANASIK_STEP_ID_LEN);
    if (!stepId) continue;
    out[stepId] = {
      stepId,
      landmarkName: (parts[1] || '').trim().slice(0, 80),
      checkedInAtLabel: (parts[2] || '').trim().slice(0, 16),
      distanceMeters: Math.max(0, Math.round(Number(parts[3]) || 0)),
      latitude: Number(parts[4]) || 0,
      longitude: Number(parts[5]) || 0,
    };
  }
  return out;
}

export function loadManasikProgressLocal(
  scopeKey: string
): { umrah: string[]; haji: string[]; checkIns: Record<string, StoredCheckInEntry> } {
  if (typeof window === 'undefined') return { umrah: [], haji: [], checkIns: {} };
  const safeScope = (scopeKey || 'default').trim().toLowerCase();
  try {
    const raw = window.localStorage.getItem(`${MANASIK_PROGRESS_PREFIX}${safeScope}`);
    if (!raw) return { umrah: [], haji: [], checkIns: {} };
    const parsed = JSON.parse(raw) as {
      umrah?: unknown;
      haji?: unknown;
      checkIns?: unknown;
    };
    return {
      umrah: sanitizeCompletedStepIds(parsed.umrah),
      haji: sanitizeCompletedStepIds(parsed.haji),
      checkIns: sanitizeCheckInsMap(parsed.checkIns),
    };
  } catch {
    return { umrah: [], haji: [], checkIns: {} };
  }
}

export function saveManasikProgressLocal(
  scopeKey: string,
  progress: {
    umrah: string[];
    haji: string[];
    checkIns?: Record<string, StoredCheckInEntry>;
  }
): void {
  if (typeof window === 'undefined') return;
  const safeScope = (scopeKey || 'default').trim().toLowerCase();
  try {
    window.localStorage.setItem(
      `${MANASIK_PROGRESS_PREFIX}${safeScope}`,
      JSON.stringify({
        umrah: sanitizeCompletedStepIds(progress.umrah),
        haji: sanitizeCompletedStepIds(progress.haji),
        checkIns: sanitizeCheckInsMap(progress.checkIns),
      })
    );
  } catch {
    // Ignore localStorage quota failure
  }
}

export async function loadManasikProgressFromFirestore(
  uid: string
): Promise<{
  umrah: string[];
  haji: string[];
  checkIns: Record<string, StoredCheckInEntry>;
}> {
  const result: {
    umrah: string[];
    haji: string[];
    checkIns: Record<string, StoredCheckInEntry>;
  } = { umrah: [], haji: [], checkIns: {} };
  for (const guideId of ['umrah', 'haji'] as const) {
    const path = `users/${uid}/manasik/${guideId}`;
    try {
      const snap = await getDoc(doc(db, 'users', uid, 'manasik', guideId));
      if (snap.exists()) {
        const data = snap.data();
        result[guideId] = sanitizeCompletedStepIds(data?.completedStepIds);
        result.checkIns = {
          ...result.checkIns,
          ...parseCheckInRecords(data?.checkInRecords),
        };
      }
    } catch (error) {
      if (isFirestoreOfflineOrTransientError(error)) {
        console.warn('Firestore offline saat memuat progres manasik, memakai cache lokal:', path);
        continue;
      }
      handleFirestoreError(error, OperationType.GET, path);
    }
  }
  return result;
}

export async function saveManasikProgressToFirestore(
  uid: string,
  guideId: 'umrah' | 'haji',
  completedStepIds: string[],
  checkIns?: Record<string, StoredCheckInEntry>
): Promise<void> {
  const path = `users/${uid}/manasik/${guideId}`;
  const cleanIds = sanitizeCompletedStepIds(completedStepIds);
  const checkInRecords = serializeCheckInsToRecords(
    sanitizeCheckInsMap(checkIns),
    guideId === 'umrah' ? 'umrah_' : 'haji_'
  );
  try {
    await setDoc(doc(db, 'users', uid, 'manasik', guideId), {
      guideId,
      ownerUid: uid,
      completedStepIds: cleanIds,
      checkInRecords,
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, path);
  }
}

export async function addSyncedRoomActivity(
  roomId: string,
  createdByUid: string,
  activity: RoomActivityItem
): Promise<void> {
  const safeId = sanitizeActivityDocId(activity.id);
  const path = `rooms/${roomId}/activities/${safeId}`;
  try {
    await setDoc(doc(db, 'rooms', roomId, 'activities', safeId), {
      id: safeId,
      roomId,
      createdByUid: createdByUid.slice(0, 128),
      title: (activity.title.trim() || 'Kegiatan Umroh').slice(0, 100),
      timeLabel: (activity.timeLabel || '').trim().slice(0, 32),
      locationNote: (activity.locationNote || '').trim().slice(0, 120),
      orderIndex: Math.max(0, Math.min(200, Math.round(activity.orderIndex ?? 0))),
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.CREATE, path);
  }
}

export async function updateSyncedRoomActivity(
  roomId: string,
  activityId: string,
  patch: Partial<Pick<RoomActivityItem, 'title' | 'timeLabel' | 'locationNote' | 'orderIndex'>>
): Promise<void> {
  const safeId = sanitizeActivityDocId(activityId);
  const path = `rooms/${roomId}/activities/${safeId}`;
  const payload: Record<string, unknown> = {
    updatedAt: serverTimestamp(),
  };
  if (typeof patch.title === 'string') {
    payload.title = (patch.title.trim() || 'Kegiatan Umroh').slice(0, 100);
  }
  if (typeof patch.timeLabel === 'string') {
    payload.timeLabel = patch.timeLabel.trim().slice(0, 32);
  }
  if (typeof patch.locationNote === 'string') {
    payload.locationNote = patch.locationNote.trim().slice(0, 120);
  }
  if (typeof patch.orderIndex === 'number' && Number.isFinite(patch.orderIndex)) {
    payload.orderIndex = Math.max(0, Math.min(200, Math.round(patch.orderIndex)));
  }
  try {
    await updateDoc(doc(db, 'rooms', roomId, 'activities', safeId), payload);
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function removeSyncedRoomActivity(
  roomId: string,
  activityId: string
): Promise<void> {
  const safeId = sanitizeActivityDocId(activityId);
  const path = `rooms/${roomId}/activities/${safeId}`;
  try {
    await deleteDoc(doc(db, 'rooms', roomId, 'activities', safeId));
  } catch (error) {
    handleFirestoreError(error, OperationType.DELETE, path);
  }
}

export async function saveMemberRoomActivityProgress(
  roomId: string,
  uid: string,
  memberName: string,
  completedActivityIds: string[],
  completedTimes: Record<string, string>
): Promise<void> {
  const safeUid = uid.slice(0, 128);
  const path = `rooms/${roomId}/activityProgress/${safeUid}`;
  const cleanIds = sanitizeCompletedActivityIds(completedActivityIds);
  const completedRecords = serializeActivityCompletedRecords(cleanIds, completedTimes);
  try {
    await setDoc(doc(db, 'rooms', roomId, 'activityProgress', safeUid), {
      uid: safeUid,
      roomId,
      memberName: (memberName.trim() || 'Jamaah Umroh').slice(0, 80),
      completedActivityIds: cleanIds,
      completedRecords,
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, path);
  }
}
