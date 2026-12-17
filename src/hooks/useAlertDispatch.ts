import { useCallback, useEffect, useRef, useState } from 'react';
import { InAppAlertNotification } from '../types/convoy';

interface UseAlertDispatchOptions {
  soundAlertEnabled: boolean;
  onOpenChatFromAlert: () => void;
  onOpenBroadcastFromAlert: (broadcastId?: string) => void;
}

export function useAlertDispatch({
  soundAlertEnabled,
  onOpenChatFromAlert,
  onOpenBroadcastFromAlert,
}: UseAlertDispatchOptions) {
  const [activeFloatingNotification, setActiveFloatingNotification] =
    useState<InAppAlertNotification | null>(null);
  const [activePopupNotification, setActivePopupNotification] =
    useState<InAppAlertNotification | null>(null);

  const soundEnabledRef = useRef(soundAlertEnabled);
  soundEnabledRef.current = soundAlertEnabled;

  const onOpenChatRef = useRef(onOpenChatFromAlert);
  onOpenChatRef.current = onOpenChatFromAlert;

  const onOpenBroadcastRef = useRef(onOpenBroadcastFromAlert);
  onOpenBroadcastRef.current = onOpenBroadcastFromAlert;

  const requestBrowserNotificationPermission = useCallback(() => {
    if (typeof window === 'undefined' || !('Notification' in window)) return;
    if (Notification.permission === 'default') {
      Notification.requestPermission().catch(() => {});
    }
  }, []);

  const playNotificationTone = useCallback((type: InAppAlertNotification['type']) => {
    if (!soundEnabledRef.current) return;
    try {
      const AudioCtx =
        window.AudioContext ||
        (window as unknown as { webkitAudioContext: typeof AudioContext })
          .webkitAudioContext;
      if (!AudioCtx) return;
      const ctx = new AudioCtx();
      const offsets =
        type === 'BROADCAST' ? [0, 0.18, 0.36] : type === 'ADMIN_ANNOUNCEMENT' ? [0, 0.16] : [0];
      offsets.forEach((offset, idx) => {
        const osc = ctx.createOscillator();
        const gain = ctx.createGain();
        osc.type = 'triangle';
        const freq =
          type === 'BROADCAST'
            ? idx === 2
              ? 987.77
              : 783.99
            : type === 'ADMIN_ANNOUNCEMENT'
              ? idx === 1
                ? 880
                : 659.25
              : 740;
        osc.frequency.setValueAtTime(freq, ctx.currentTime + offset);
        gain.gain.setValueAtTime(0.11, ctx.currentTime + offset);
        gain.gain.exponentialRampToValueAtTime(0.001, ctx.currentTime + offset + 0.16);
        osc.connect(gain);
        gain.connect(ctx.destination);
        osc.start(ctx.currentTime + offset);
        osc.stop(ctx.currentTime + offset + 0.16);
      });
    } catch {
      // Ignore AudioContext restrictions
    }
  }, []);

  const handleAlertPrimaryAction = useCallback((notification: InAppAlertNotification) => {
    setActivePopupNotification(null);
    setActiveFloatingNotification(null);
    if (notification.type === 'CHAT') {
      onOpenChatRef.current();
    } else if (notification.type === 'BROADCAST') {
      onOpenBroadcastRef.current(notification.broadcastId);
    }
  }, []);

  const dispatchIncomingAlert = useCallback(
    (
      alert: InAppAlertNotification,
      opts?: { showPopup?: boolean; showFloating?: boolean }
    ) => {
      const showPopup = opts?.showPopup ?? true;
      const showFloating = opts?.showFloating ?? true;
      if (showFloating) {
        setActiveFloatingNotification(alert);
      }
      if (showPopup) {
        setActivePopupNotification(alert);
      }
      if (showFloating) {
        playNotificationTone(alert.type);
      }
      if (
        typeof window !== 'undefined' &&
        'Notification' in window &&
        Notification.permission === 'granted'
      ) {
        try {
          const browserNotif = new Notification(alert.title, {
            body: alert.senderLabel ? `${alert.senderLabel}: ${alert.body}` : alert.body,
            tag: `safar-alert-${alert.id}`,
          });
          browserNotif.onclick = () => {
            window.focus();
            handleAlertPrimaryAction(alert);
            browserNotif.close();
          };
        } catch {
          // Ignore Notification constructor errors in restricted webviews
        }
      }
    },
    [handleAlertPrimaryAction, playNotificationTone]
  );

  const dispatchIncomingAlertRef = useRef(dispatchIncomingAlert);
  dispatchIncomingAlertRef.current = dispatchIncomingAlert;

  useEffect(() => {
    if (!activeFloatingNotification) return;
    const timer = setTimeout(() => {
      setActiveFloatingNotification((prev) =>
        prev?.id === activeFloatingNotification.id ? null : prev
      );
    }, 6500);
    return () => clearTimeout(timer);
  }, [activeFloatingNotification]);

  return {
    activeFloatingNotification,
    setActiveFloatingNotification,
    activePopupNotification,
    setActivePopupNotification,
    requestBrowserNotificationPermission,
    playNotificationTone,
    handleAlertPrimaryAction,
    dispatchIncomingAlert,
    dispatchIncomingAlertRef,
  };
}
