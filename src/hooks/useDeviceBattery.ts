import { useEffect, useRef, useState } from 'react';

interface BatteryManagerLike extends EventTarget {
  level: number;
  charging: boolean;
}

interface NavigatorWithBattery extends Navigator {
  getBattery?: () => Promise<BatteryManagerLike>;
}

export function useDeviceBattery() {
  const [batteryPercent, setBatteryPercent] = useState<number | undefined>(undefined);
  const batteryPercentRef = useRef<number | undefined>(undefined);

  useEffect(() => {
    if (typeof navigator === 'undefined') return;
    const nav = navigator as NavigatorWithBattery;
    if (typeof nav.getBattery !== 'function') return;

    let disposed = false;
    let batteryObj: BatteryManagerLike | null = null;

    const syncLevel = (bm: BatteryManagerLike) => {
      if (disposed || typeof bm.level !== 'number' || !Number.isFinite(bm.level)) {
        return;
      }
      const pct = Math.max(0, Math.min(100, Math.round(bm.level * 100)));
      batteryPercentRef.current = pct;
      setBatteryPercent(pct);
    };

    const handleChange = () => {
      if (batteryObj) syncLevel(batteryObj);
    };

    nav
      .getBattery()
      .then((bm) => {
        if (disposed) return;
        batteryObj = bm;
        syncLevel(bm);
        bm.addEventListener('levelchange', handleChange);
        bm.addEventListener('chargingchange', handleChange);
      })
      .catch(() => {
        // Ignore Battery API restrictions
      });

    return () => {
      disposed = true;
      if (batteryObj) {
        batteryObj.removeEventListener('levelchange', handleChange);
        batteryObj.removeEventListener('chargingchange', handleChange);
      }
    };
  }, []);

  return { batteryPercent, batteryPercentRef };
}
