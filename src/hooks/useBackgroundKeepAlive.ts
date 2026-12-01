import { useCallback, useEffect, useRef, useState } from 'react';

interface UseBackgroundKeepAliveOptions {
  enabled: boolean;
  onForegroundResume?: () => void;
}

export interface BackgroundKeepAliveState {
  wakeLockSupported: boolean;
  wakeLockActive: boolean;
  requestWakeLock: () => Promise<boolean>;
}

export function useBackgroundKeepAlive({
  enabled,
  onForegroundResume,
}: UseBackgroundKeepAliveOptions): BackgroundKeepAliveState {
  const wakeLockSupported =
    typeof navigator !== 'undefined' && 'wakeLock' in navigator;

  const [wakeLockActive, setWakeLockActive] = useState(false);
  const sentinelRef = useRef<WakeLockSentinel | null>(null);
  const onForegroundResumeRef = useRef(onForegroundResume);
  onForegroundResumeRef.current = onForegroundResume;
  const lastResumeTriggeredMsRef = useRef(0);

  const releaseWakeLock = useCallback(async () => {
    const cur = sentinelRef.current;
    sentinelRef.current = null;
    if (cur) {
      try {
        await cur.release();
      } catch {
        // Ignore release error if browser already released wake lock
      }
    }
    setWakeLockActive(false);
  }, []);

  const requestWakeLock = useCallback(async (): Promise<boolean> => {
    if (!enabled || !wakeLockSupported) {
      return false;
    }
    if (
      typeof document !== 'undefined' &&
      document.visibilityState !== 'visible'
    ) {
      return false;
    }
    if (sentinelRef.current && !sentinelRef.current.released) {
      setWakeLockActive(true);
      return true;
    }
    try {
      const sentinel = await navigator.wakeLock.request('screen');
      sentinelRef.current = sentinel;
      setWakeLockActive(!sentinel.released);
      sentinel.addEventListener(
        'release',
        () => {
          if (sentinelRef.current === sentinel) {
            sentinelRef.current = null;
          }
          setWakeLockActive(false);
        },
        { once: true }
      );
      return true;
    } catch {
      setWakeLockActive(false);
      return false;
    }
  }, [enabled, wakeLockSupported]);

  useEffect(() => {
    if (!enabled) {
      void releaseWakeLock();
      return;
    }

    void requestWakeLock();

    const triggerResume = () => {
      const now = Date.now();
      if (now - lastResumeTriggeredMsRef.current >= 800) {
        lastResumeTriggeredMsRef.current = now;
        onForegroundResumeRef.current?.();
      }
      void requestWakeLock();
    };

    const handleVisibilityChange = () => {
      if (document.visibilityState === 'visible') {
        triggerResume();
      }
    };

    const handlePageShow = () => {
      triggerResume();
    };

    const handleFocus = () => {
      if (document.visibilityState === 'visible') {
        void requestWakeLock();
      }
    };

    const handleOnline = () => {
      triggerResume();
    };

    document.addEventListener('visibilitychange', handleVisibilityChange);
    window.addEventListener('pageshow', handlePageShow);
    window.addEventListener('focus', handleFocus);
    window.addEventListener('online', handleOnline);

    return () => {
      document.removeEventListener('visibilitychange', handleVisibilityChange);
      window.removeEventListener('pageshow', handlePageShow);
      window.removeEventListener('focus', handleFocus);
      window.removeEventListener('online', handleOnline);
      void releaseWakeLock();
    };
  }, [enabled, releaseWakeLock, requestWakeLock]);

  return {
    wakeLockSupported,
    wakeLockActive,
    requestWakeLock,
  };
}
