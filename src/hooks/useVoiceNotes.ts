import { useCallback, useEffect, useRef, useState } from 'react';
import type { Dispatch, SetStateAction } from 'react';
import { User } from 'firebase/auth';
import { sendRoomMessage } from '../services/convoySyncService';
import { RoomMessage, TourRoom, VehicleProfile } from '../types/convoy';
import { currentClock } from '../utils/convoyHelpers';

interface UseVoiceNotesOptions {
  activeRoom: TourRoom | null;
  authUser: User | null;
  vehicleProfile: VehicleProfile;
  canUseVoiceNotes: boolean;
  onOpenUpgradeModal: (reason: string) => void;
  setMessages: Dispatch<SetStateAction<RoomMessage[]>>;
}

export function useVoiceNotes({
  activeRoom,
  authUser,
  vehicleProfile,
  canUseVoiceNotes,
  onOpenUpgradeModal,
  setMessages,
}: UseVoiceNotesOptions) {
  const [isRecordingVoice, setIsRecordingVoice] = useState(false);
  const [recordingSeconds, setRecordingSeconds] = useState(0);
  const [playingMessageId, setPlayingMessageId] = useState<string | null>(null);
  const [voiceStatusMessage, setVoiceStatusMessage] = useState<string | null>(null);

  const mediaRecorderRef = useRef<MediaRecorder | null>(null);
  const audioChunksRef = useRef<BlobPart[]>([]);
  const recordedMimeTypeRef = useRef<string>('audio/webm');
  const voiceStartMsRef = useRef<number>(0);
  const audioPlayerRef = useRef<HTMLAudioElement | null>(null);
  const playbackTimeoutRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const voiceErrorTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  const showVoiceStatus = useCallback((msg: string) => {
    setVoiceStatusMessage(msg);
    if (voiceErrorTimerRef.current) {
      clearTimeout(voiceErrorTimerRef.current);
    }
    voiceErrorTimerRef.current = setTimeout(() => {
      setVoiceStatusMessage((prev) => (prev === msg ? null : prev));
    }, 4500);
  }, []);

  useEffect(() => {
    if (!isRecordingVoice) return;
    const id = setInterval(() => {
      const elapsed = Math.floor((Date.now() - voiceStartMsRef.current) / 1000);
      setRecordingSeconds(elapsed);
      if (elapsed >= 28) {
        if (mediaRecorderRef.current && mediaRecorderRef.current.state !== 'inactive') {
          mediaRecorderRef.current.stop();
        }
      }
    }, 500);
    return () => clearInterval(id);
  }, [isRecordingVoice]);

  const stopPlayback = useCallback(() => {
    if (playbackTimeoutRef.current) {
      clearTimeout(playbackTimeoutRef.current);
      playbackTimeoutRef.current = null;
    }
    if (audioPlayerRef.current) {
      audioPlayerRef.current.pause();
      audioPlayerRef.current = null;
    }
    setPlayingMessageId(null);
  }, []);

  const resetVoiceRecording = useCallback(() => {
    if (mediaRecorderRef.current && mediaRecorderRef.current.state !== 'inactive') {
      mediaRecorderRef.current.stop();
    }
    stopPlayback();
    setIsRecordingVoice(false);
    setRecordingSeconds(0);
    setVoiceStatusMessage(null);
  }, [stopPlayback]);

  useEffect(() => {
    return () => {
      if (playbackTimeoutRef.current) clearTimeout(playbackTimeoutRef.current);
      if (voiceErrorTimerRef.current) clearTimeout(voiceErrorTimerRef.current);
      if (audioPlayerRef.current) audioPlayerRef.current.pause();
    };
  }, []);

  const blobToAudioDataUrl = (blob: Blob): Promise<string | undefined> =>
    new Promise((resolve) => {
      const reader = new FileReader();
      reader.onload = () => {
        const res = typeof reader.result === 'string' ? reader.result : '';
        resolve(res.startsWith('data:audio/') ? res : undefined);
      };
      reader.onerror = () => resolve(undefined);
      reader.readAsDataURL(blob);
    });

  const finalizeVoiceMessage = (
    localAudioUrl?: string,
    audioDataUrl?: string,
    durationSec?: number
  ) => {
    const self = activeRoom?.members.find((m) => m.isCurrentUser);
    const dur = Math.max(1, durationSec ?? recordingSeconds);
    setIsRecordingVoice(false);
    setRecordingSeconds(0);

    if (activeRoom?.isSyncedRoom && authUser) {
      if (!audioDataUrl) {
        showVoiceStatus('Audio rekaman kosong sehingga tidak dikirim.');
        return;
      }
      sendRoomMessage(activeRoom.roomId, {
        id: `voice-${Date.now()}`,
        senderUid: authUser.uid,
        senderName: self?.fullName ?? vehicleProfile.fullName ?? 'Jamaah',
        senderVehicle:
          self?.vehicleDetail ?? vehicleProfile.vehicleDetail ?? 'Peserta',
        senderAvatarPreset: self?.avatarPreset ?? vehicleProfile.avatarPreset,
        type: 'VOICE',
        textContent: `Pesan Suara PTT (${dur} detik)`,
        voiceDurationSec: dur,
        voiceAudioDataUrl: audioDataUrl,
      });
      return;
    }

    const playableUrl = localAudioUrl ?? audioDataUrl;
    if (!playableUrl) {
      showVoiceStatus('Audio rekaman kosong sehingga tidak dikirim.');
      return;
    }

    setMessages((prev) => [
      ...prev,
      {
        id: `voice-${Date.now()}`,
        senderId: self?.id ?? 'self',
        senderName: self?.fullName ?? 'Anda',
        senderVehicle: self?.vehicleDetail ?? 'Peserta',
        type: 'VOICE',
        textContent: 'Pesan Suara Walkie-Talkie',
        timestampLabel: currentClock(),
        voiceDurationSec: dur,
        voiceAudioUrl: playableUrl,
        isFromCurrentUser: true,
        senderAvatarPreset: self?.avatarPreset ?? vehicleProfile.avatarPreset,
        senderAvatarPhotoUrl:
          self?.avatarPhotoUrl ?? vehicleProfile.avatarPhotoUrl,
      },
    ]);
  };

  const handleStartVoiceRecord = async () => {
    if (isRecordingVoice) return;
    if (!canUseVoiceNotes) {
      onOpenUpgradeModal(
        'Pesan Suara (Voice Note) tersedia untuk Member Bulanan & Tahunan. Paket Gratis dapat mengirim pesan teks.'
      );
      return;
    }
    setVoiceStatusMessage(null);
    setRecordingSeconds(0);
    audioChunksRef.current = [];

    if (
      typeof navigator === 'undefined' ||
      !navigator.mediaDevices?.getUserMedia ||
      typeof MediaRecorder === 'undefined'
    ) {
      showVoiceStatus('Browser/perangkat tidak mendukung rekaman audio mikrofon.');
      return;
    }

    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      const preferredTypes = [
        'audio/mp4',
        'audio/webm;codecs=opus',
        'audio/webm',
        'audio/ogg;codecs=opus',
      ];
      const chosenMime =
        preferredTypes.find(
          (t) =>
            typeof MediaRecorder.isTypeSupported === 'function' &&
            MediaRecorder.isTypeSupported(t)
        ) ?? '';
      recordedMimeTypeRef.current = chosenMime || 'audio/webm';

      const recorderOptions: MediaRecorderOptions = {
        audioBitsPerSecond: 24000,
      };
      if (chosenMime) {
        recorderOptions.mimeType = chosenMime;
      }

      const recorder = new MediaRecorder(stream, recorderOptions);
      recordedMimeTypeRef.current =
        recorder.mimeType || recordedMimeTypeRef.current;

      recorder.ondataavailable = (ev) => {
        if (ev.data && ev.data.size > 0) {
          audioChunksRef.current.push(ev.data);
        }
      };
      recorder.onstop = async () => {
        stream.getTracks().forEach((t) => t.stop());
        const elapsedSec = Math.max(
          1,
          Math.round((Date.now() - voiceStartMsRef.current) / 1000)
        );
        const rawMime =
          recordedMimeTypeRef.current.split(';')[0] || 'audio/webm';
        const blob = new Blob(audioChunksRef.current, { type: rawMime });
        audioChunksRef.current = [];
        mediaRecorderRef.current = null;

        if (blob.size < 400) {
          setIsRecordingVoice(false);
          setRecordingSeconds(0);
          showVoiceStatus(
            'Rekaman suara terlalu singkat atau kosong. Tahan tombol lebih lama.'
          );
          return;
        }

        const dataUrl = await blobToAudioDataUrl(blob);
        if (dataUrl && dataUrl.length > 345_000) {
          setIsRecordingVoice(false);
          setRecordingSeconds(0);
          showVoiceStatus(
            'Rekaman terlalu panjang (maks 28 detik). Ulangi dengan pesan lebih singkat.'
          );
          return;
        }

        const localObjectUrl = URL.createObjectURL(blob);
        finalizeVoiceMessage(localObjectUrl, dataUrl, elapsedSec);
      };

      voiceStartMsRef.current = Date.now();
      setIsRecordingVoice(true);
      mediaRecorderRef.current = recorder;
      recorder.start(250);
    } catch {
      mediaRecorderRef.current = null;
      setIsRecordingVoice(false);
      setRecordingSeconds(0);
      showVoiceStatus(
        'Izin mikrofon ditolak atau tidak tersedia. Aktifkan izin mikrofon di browser.'
      );
    }
  };

  const handleStopVoiceRecord = () => {
    if (!isRecordingVoice) return;
    if (
      mediaRecorderRef.current &&
      mediaRecorderRef.current.state !== 'inactive'
    ) {
      try {
        mediaRecorderRef.current.stop();
      } catch {
        setIsRecordingVoice(false);
        setRecordingSeconds(0);
      }
    } else {
      setIsRecordingVoice(false);
      setRecordingSeconds(0);
    }
  };

  const handleToggleVoicePlay = (msg: RoomMessage) => {
    stopPlayback();

    if (playingMessageId === msg.id) {
      setPlayingMessageId(null);
      return;
    }

    if (!msg.voiceAudioUrl) {
      showVoiceStatus('File audio untuk pesan suara ini tidak tersedia.');
      setPlayingMessageId(null);
      return;
    }

    setPlayingMessageId(msg.id);
    const audio = new Audio(msg.voiceAudioUrl);
    audioPlayerRef.current = audio;
    audio.onended = () => {
      setPlayingMessageId(null);
      audioPlayerRef.current = null;
    };
    audio.onerror = () => {
      setPlayingMessageId(null);
      audioPlayerRef.current = null;
      showVoiceStatus('Gagal memutar rekaman suara. Format audio tidak didukung browser.');
    };
    audio.play().catch(() => {
      setPlayingMessageId(null);
      audioPlayerRef.current = null;
      showVoiceStatus('Browser memblokir pemutaran audio otomatis. Ketuk tombol putar lagi.');
    });
  };

  return {
    isRecordingVoice,
    recordingSeconds,
    playingMessageId,
    voiceStatusMessage,
    handleStartVoiceRecord,
    handleStopVoiceRecord,
    handleToggleVoicePlay,
    stopPlayback,
    resetVoiceRecording,
  };
}
