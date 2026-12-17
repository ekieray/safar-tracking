import { MutableRefObject, useState } from 'react';
import {
  addSyncedRoomActivity,
  loadManasikProgressLocal,
  removeSyncedRoomActivity,
  saveManasikProgressLocal,
  saveManasikProgressToFirestore,
  saveMemberRoomActivityProgress,
  updateSyncedRoomActivity,
} from '../services/convoySyncService';
import {
  ManasikCheckInRecord,
  ManasikGuideType,
  ManasikProgressState,
  RoomActivityItem,
  RoomActivityMemberProgress,
  TourRoom,
} from '../types/convoy';
import { createStarterRoomUmrahActivities } from '../data/umrahActivityTemplates';
import { currentClock } from '../utils/convoyHelpers';

export interface UseManasikAndActivitiesParams {
  authUser: {
    uid: string;
    email?: string | null;
    displayName?: string | null;
  } | null;
  localUserEmail: string | null;
  localUserName: string | null;
  vehicleProfileFullName: string;
  activeRoom: TourRoom | null;
  activeRoomRef: MutableRefObject<TourRoom | null>;
  isDeviceCloudGuestEmail: (email?: string | null) => boolean;
}

export function useManasikAndActivities({
  authUser,
  localUserEmail,
  localUserName,
  vehicleProfileFullName,
  activeRoom,
  activeRoomRef,
  isDeviceCloudGuestEmail,
}: UseManasikAndActivitiesParams) {
  const [manasikProgress, setManasikProgress] = useState<ManasikProgressState>(() =>
    loadManasikProgressLocal('default')
  );
  const [draftRoomActivities, setDraftRoomActivities] = useState<RoomActivityItem[]>(() =>
    createStarterRoomUmrahActivities('leader')
  );
  const [roomActivities, setRoomActivities] = useState<RoomActivityItem[]>([]);
  const [roomActivityProgress, setRoomActivityProgress] = useState<
    Record<string, RoomActivityMemberProgress>
  >({});

  const manasikStorageScope =
    authUser && !isDeviceCloudGuestEmail(authUser.email)
      ? authUser.uid
      : localUserEmail || localUserName || 'default';
  const isManasikCloudSynced = Boolean(
    authUser && !isDeviceCloudGuestEmail(authUser.email)
  );

  const handleToggleManasikStep = (guideType: ManasikGuideType, stepId: string) => {
    setManasikProgress((prev) => {
      const existing = prev[guideType] || [];
      const isRemoving = existing.includes(stepId);
      const nextList = isRemoving
        ? existing.filter((id) => id !== stepId)
        : [...existing, stepId];
      const nextCheckIns = { ...(prev.checkIns || {}) };
      if (isRemoving) {
        delete nextCheckIns[stepId];
      }
      const nextProgress: ManasikProgressState = {
        ...prev,
        [guideType]: nextList,
        checkIns: nextCheckIns,
      };
      saveManasikProgressLocal(manasikStorageScope, nextProgress);
      if (authUser && !isDeviceCloudGuestEmail(authUser.email)) {
        saveManasikProgressToFirestore(
          authUser.uid,
          guideType,
          nextList,
          nextCheckIns
        ).catch((err) =>
          console.warn('Gagal sinkron checklist manasik:', err)
        );
      }
      return nextProgress;
    });
  };

  const handleCheckInManasikStep = (
    guideType: ManasikGuideType,
    checkIn: ManasikCheckInRecord
  ) => {
    setManasikProgress((prev) => {
      const existing = prev[guideType] || [];
      const nextList = existing.includes(checkIn.stepId)
        ? existing
        : [...existing, checkIn.stepId];
      const nextCheckIns = {
        ...(prev.checkIns || {}),
        [checkIn.stepId]: checkIn,
      };
      const nextProgress: ManasikProgressState = {
        ...prev,
        [guideType]: nextList,
        checkIns: nextCheckIns,
      };
      saveManasikProgressLocal(manasikStorageScope, nextProgress);
      if (authUser && !isDeviceCloudGuestEmail(authUser.email)) {
        saveManasikProgressToFirestore(
          authUser.uid,
          guideType,
          nextList,
          nextCheckIns
        ).catch((err) =>
          console.warn('Gagal sinkron check-in manasik:', err)
        );
      }
      return nextProgress;
    });
  };

  const handleResetManasikGuide = (guideType: ManasikGuideType) => {
    setManasikProgress((prev) => {
      const prefix = guideType === 'umrah' ? 'umrah_' : 'haji_';
      const nextCheckIns: Record<string, ManasikCheckInRecord> = {};
      for (const [k, v] of Object.entries(prev.checkIns || {})) {
        if (!k.startsWith(prefix)) {
          nextCheckIns[k] = v;
        }
      }
      const nextProgress: ManasikProgressState = {
        ...prev,
        [guideType]: [],
        checkIns: nextCheckIns,
      };
      saveManasikProgressLocal(manasikStorageScope, nextProgress);
      if (authUser && !isDeviceCloudGuestEmail(authUser.email)) {
        saveManasikProgressToFirestore(
          authUser.uid,
          guideType,
          [],
          nextCheckIns
        ).catch((err) =>
          console.warn('Gagal reset checklist manasik:', err)
        );
      }
      return nextProgress;
    });
  };

  const handleAddDraftActivity = (input: {
    title: string;
    timeLabel: string;
    locationNote: string;
  }) => {
    setDraftRoomActivities((prev) => {
      if (prev.length >= 40) return prev;
      const nextOrder =
        prev.length > 0 ? Math.max(...prev.map((a) => a.orderIndex)) + 1 : 0;
      return [
        ...prev,
        {
          id: `act-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
          title: input.title.trim().slice(0, 100) || 'Kegiatan Umroh',
          timeLabel: input.timeLabel.trim().slice(0, 32),
          locationNote: input.locationNote.trim().slice(0, 120),
          orderIndex: nextOrder,
          createdByUid: authUser?.uid || 'leader',
        },
      ];
    });
  };

  const handleRemoveDraftActivity = (activityId: string) => {
    setDraftRoomActivities((prev) =>
      prev
        .filter((a) => a.id !== activityId)
        .map((item, idx) => ({ ...item, orderIndex: idx }))
    );
  };

  const handleMoveDraftActivity = (activityId: string, direction: 'up' | 'down') => {
    setDraftRoomActivities((prev) => {
      const sorted = [...prev].sort((a, b) => a.orderIndex - b.orderIndex);
      const idx = sorted.findIndex((a) => a.id === activityId);
      const targetIdx = direction === 'up' ? idx - 1 : idx + 1;
      if (idx < 0 || targetIdx < 0 || targetIdx >= sorted.length) return prev;
      const [moved] = sorted.splice(idx, 1);
      sorted.splice(targetIdx, 0, moved);
      return sorted.map((item, i) => ({ ...item, orderIndex: i }));
    });
  };

  const handleApplyDraftStarterTemplates = (items: RoomActivityItem[]) => {
    setDraftRoomActivities(
      items.map((item, idx) => ({
        ...item,
        orderIndex: idx,
        createdByUid: authUser?.uid || 'leader',
      }))
    );
  };

  const handleAddRoomActivity = (input: {
    title: string;
    timeLabel: string;
    locationNote: string;
  }) => {
    const room = activeRoomRef.current ?? activeRoom;
    if (!room || roomActivities.length >= 40) return;
    const creatorUid =
      (room.isSyncedRoom && authUser?.uid) || room.leaderUid || 'leader';
    const nextOrder =
      roomActivities.length > 0
        ? Math.max(...roomActivities.map((a) => a.orderIndex)) + 1
        : 0;
    const newItem: RoomActivityItem = {
      id: `act-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
      title: input.title.trim().slice(0, 100) || 'Kegiatan Umroh',
      timeLabel: input.timeLabel.trim().slice(0, 32),
      locationNote: input.locationNote.trim().slice(0, 120),
      orderIndex: nextOrder,
      createdByUid: creatorUid,
    };
    setRoomActivities((prev) => [...prev, newItem]);
    if (room.isSyncedRoom && authUser) {
      addSyncedRoomActivity(room.roomId, authUser.uid, newItem).catch((err) =>
        console.warn('Gagal menambah kegiatan grup:', err)
      );
    }
  };

  const handleRemoveRoomActivity = (activityId: string) => {
    const room = activeRoomRef.current ?? activeRoom;
    setRoomActivities((prev) =>
      prev
        .filter((a) => a.id !== activityId)
        .map((item, idx) => ({ ...item, orderIndex: idx }))
    );
    if (room?.isSyncedRoom && authUser) {
      removeSyncedRoomActivity(room.roomId, activityId).catch((err) =>
        console.warn('Gagal menghapus kegiatan grup:', err)
      );
    }
  };

  const handleMoveRoomActivity = (activityId: string, direction: 'up' | 'down') => {
    const sorted = [...roomActivities].sort((a, b) => a.orderIndex - b.orderIndex);
    const idx = sorted.findIndex((a) => a.id === activityId);
    const targetIdx = direction === 'up' ? idx - 1 : idx + 1;
    if (idx < 0 || targetIdx < 0 || targetIdx >= sorted.length) return;
    const swapped = [...sorted];
    const [moved] = swapped.splice(idx, 1);
    swapped.splice(targetIdx, 0, moved);
    const reindexed = swapped.map((item, i) => ({ ...item, orderIndex: i }));
    setRoomActivities(reindexed);
    const room = activeRoomRef.current ?? activeRoom;
    if (room?.isSyncedRoom && authUser) {
      const a = reindexed[idx];
      const b = reindexed[targetIdx];
      updateSyncedRoomActivity(room.roomId, a.id, { orderIndex: a.orderIndex }).catch((err) =>
        console.warn('Gagal mengubah urutan kegiatan:', err)
      );
      updateSyncedRoomActivity(room.roomId, b.id, { orderIndex: b.orderIndex }).catch((err) =>
        console.warn('Gagal mengubah urutan kegiatan:', err)
      );
    }
  };

  const handleApplyRoomStarterTemplates = (items: RoomActivityItem[]) => {
    const room = activeRoomRef.current ?? activeRoom;
    if (!room) return;
    const creatorUid =
      (room.isSyncedRoom && authUser?.uid) || room.leaderUid || 'leader';
    const normalized = items.map((item, idx) => ({
      ...item,
      orderIndex: idx,
      createdByUid: creatorUid,
    }));
    setRoomActivities(normalized);
    if (room.isSyncedRoom && authUser) {
      normalized.forEach((act) => {
        addSyncedRoomActivity(room.roomId, authUser.uid, act).catch((err) =>
          console.warn('Gagal menambah template kegiatan grup:', err)
        );
      });
    }
  };

  const handleToggleRoomActivity = (activityId: string) => {
    const room = activeRoomRef.current ?? activeRoom;
    if (!room) return;
    const selfMember = room.members.find((m) => m.isCurrentUser);
    const memberUid =
      (room.isSyncedRoom && authUser?.uid) ||
      selfMember?.id ||
      authUser?.uid ||
      'local-user';
    const memberName =
      selfMember?.fullName ||
      vehicleProfileFullName.trim() ||
      authUser?.displayName ||
      localUserName ||
      'Jamaah Umroh';

    const prevEntry = roomActivityProgress[memberUid];
    const prevIds = prevEntry?.completedActivityIds ?? [];
    const prevTimes = prevEntry?.completedTimes ?? {};
    const exists = prevIds.includes(activityId);
    const nextIds = exists
      ? prevIds.filter((id) => id !== activityId)
      : [...prevIds, activityId];
    const nextTimes = { ...prevTimes };
    if (exists) {
      delete nextTimes[activityId];
    } else {
      nextTimes[activityId] = currentClock();
    }

    setRoomActivityProgress((prev) => ({
      ...prev,
      [memberUid]: {
        uid: memberUid,
        memberName,
        completedActivityIds: nextIds,
        completedTimes: nextTimes,
      },
    }));

    if (room.isSyncedRoom && authUser) {
      saveMemberRoomActivityProgress(
        room.roomId,
        authUser.uid,
        memberName,
        nextIds,
        nextTimes
      ).catch((err) =>
        console.warn('Gagal menyinkronkan checklist kegiatan grup:', err)
      );
    }
  };

  return {
    manasikProgress,
    setManasikProgress,
    manasikStorageScope,
    isManasikCloudSynced,
    draftRoomActivities,
    setDraftRoomActivities,
    roomActivities,
    setRoomActivities,
    roomActivityProgress,
    setRoomActivityProgress,
    handleToggleManasikStep,
    handleCheckInManasikStep,
    handleResetManasikGuide,
    handleAddDraftActivity,
    handleRemoveDraftActivity,
    handleMoveDraftActivity,
    handleApplyDraftStarterTemplates,
    handleAddRoomActivity,
    handleRemoveRoomActivity,
    handleMoveRoomActivity,
    handleApplyRoomStarterTemplates,
    handleToggleRoomActivity,
  };
}
