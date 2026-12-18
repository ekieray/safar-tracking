import { useCallback, useEffect, useRef, useState } from 'react';
import { InAppAlertNotification } from '../types/convoy';
import { audioPriorityManager } from '../utils/audioPriorityManager';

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
    const notes =
      type === 'BROADCAST'
        ? [
            { offsetSec: 0, freqHz: 783.99, durationSec: 0.16, wave: 'triangle' as OscillatorType, gain: 0.11 },
            { offsetSec: 0.18, freqHz: 783.99, durationSec: 0.16, wave: 'triangle' as OscillatorType, gain: 0.11 },
            { offsetSec: 0.36, freqHz: 987.77, durationSec: 0.16, wave: 'triangle' as OscillatorType, gain: 0.11 },
          ]
        : type === 'ADMIN_ANNOUNCEMENT'
          ? [
              { offsetSec: 0, freqHz: 659.25, durationSec: 0.16, wave: 'triangle' as OscillatorType, gain: 0.11 },
              { offsetSec: 0.16, freqHz: 880, durationSec: 0.16, wave: 'triangle' as OscillatorType, gain: 0.11 },
            ]
          : [
              { offsetSec: 0, freqHz: 740, durationSec: 0.16, wave: 'triangle' as OscillatorType, gain: 0.11 },
            ];

    audioPriorityManager.playCoordinatedTone({
      priority: type === 'CHAT' ? 'CHAT' : 'BROADCAST',
      notes,
    });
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
