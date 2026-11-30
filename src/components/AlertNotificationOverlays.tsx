import { useEffect } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { BellRing, Megaphone, MessageCircle, X } from 'lucide-react';
import { AlertNotificationType, InAppAlertNotification } from '../types/convoy';

interface FloatingTopNotificationBannerProps {
  notification: InAppAlertNotification | null;
  onTapBanner: () => void;
  onDismiss: () => void;
}

interface AlertPopupNotificationModalProps {
  notification: InAppAlertNotification | null;
  isAlreadyOnLiveMap: boolean;
  onPrimaryAction: (notification: InAppAlertNotification) => void;
  onDismiss: () => void;
}

function getAlertVisualMeta(type: AlertNotificationType) {
  switch (type) {
    case 'CHAT':
      return {
        categoryLabel: 'Chat Grup Rombongan',
        accentBg: 'bg-[#047857]',
        accentText: 'text-[#047857] dark:text-[#6EE7B7]',
        bannerContainer:
          'bg-[#062C1E]/95 text-white border border-[#10B981]/70',
        bannerKicker: 'text-[#6EE7B7]',
        popupBorder: 'border-[#10B981]/50 dark:border-[#10B981]/60',
        primaryBtn: 'bg-[#047857] hover:bg-[#065F46] text-white',
        Icon: MessageCircle,
      };
    case 'BROADCAST':
      return {
        categoryLabel: 'Broadcast Mutawwif',
        accentBg: 'bg-[#D97706]',
        accentText: 'text-[#B45309] dark:text-[#FCD34D]',
        bannerContainer:
          'bg-[#3A1E05]/95 text-white border border-[#F59E0B]/70',
        bannerKicker: 'text-[#FCD34D]',
        popupBorder: 'border-[#F59E0B]/50 dark:border-[#F59E0B]/60',
        primaryBtn: 'bg-[#B45309] hover:bg-[#92400E] text-white',
        Icon: Megaphone,
      };
    case 'ADMIN_ANNOUNCEMENT':
      return {
        categoryLabel: 'Pengumuman Global Admin',
        accentBg: 'bg-[#B45309]',
        accentText: 'text-[#B45309] dark:text-[#FCD34D]',
        bannerContainer:
          'bg-[#0A2A1E]/95 text-white border border-[#FCD34D]/70',
        bannerKicker: 'text-[#FCD34D]',
        popupBorder: 'border-[#FCD34D]/60 dark:border-[#FCD34D]/50',
        primaryBtn: 'bg-[#047857] hover:bg-[#065F46] text-white',
        Icon: BellRing,
      };
  }
}

export function FloatingTopNotificationBanner({
  notification,
  onTapBanner,
  onDismiss,
}: FloatingTopNotificationBannerProps) {
  useEffect(() => {
    if (!notification) return;
    const timer = window.setTimeout(() => {
      onDismiss();
    }, 8000);
    return () => window.clearTimeout(timer);
  }, [notification?.id, onDismiss]);

  return (
    <AnimatePresence>
      {notification && (() => {
        const meta = getAlertVisualMeta(notification.type);
        const Icon = meta.Icon;
        return (
          <motion.div
            key={notification.id}
            initial={{ opacity: 0, y: -28 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0, y: -28 }}
            transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
            className="absolute top-2 left-2.5 right-2.5 z-50 pointer-events-auto"
          >
            <div
              role="status"
              aria-live="polite"
              className={`rounded-[18px] ${meta.bannerContainer} backdrop-blur-md shadow-xl px-3 py-2.5 flex items-center gap-2.5`}
            >
              <button
                type="button"
                onClick={onTapBanner}
                className="flex-1 min-w-0 flex items-center gap-2.5 text-left cursor-pointer"
              >
                <div
                  className={`w-9 h-9 rounded-full ${meta.accentBg} text-white flex items-center justify-center shrink-0`}
                >
                  <Icon className="w-4 h-4" />
                </div>

                <div className="min-w-0 flex-1">
                  <p
                    className={`text-[10px] font-semibold ${meta.bannerKicker} truncate`}
                  >
                    {meta.categoryLabel} · {notification.timeLabel}
                  </p>
                  <p className="text-xs font-bold text-white truncate">
                    {notification.title}
                  </p>
                  <p className="text-[11px] text-[#E5F2EB] line-clamp-2 leading-snug">
                    {notification.senderLabel
                      ? `${notification.senderLabel}: ${notification.body}`
                      : notification.body}
                  </p>
                </div>
              </button>

              <button
                type="button"
                onClick={onDismiss}
                aria-label="Tutup notifikasi"
                className="min-w-[40px] min-h-[40px] rounded-xl flex items-center justify-center text-white/80 hover:text-white hover:bg-white/10 transition-colors cursor-pointer shrink-0"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
          </motion.div>
        );
      })()}
    </AnimatePresence>
  );
}

export function AlertPopupNotificationModal({
  notification,
  isAlreadyOnLiveMap,
  onPrimaryAction,
  onDismiss,
}: AlertPopupNotificationModalProps) {
  return (
    <AnimatePresence>
      {notification && (() => {
        const meta = getAlertVisualMeta(notification.type);
        const Icon = meta.Icon;
        const primaryLabel =
          notification.type === 'CHAT'
            ? 'Buka Chat'
            : notification.type === 'BROADCAST'
              ? isAlreadyOnLiveMap
                ? 'Sudah Dibaca'
                : 'Buka Peta'
              : 'Mengerti';
        const metaLine = [
          notification.senderLabel,
          notification.timeLabel,
          notification.roomId ? `Room ${notification.roomId}` : '',
        ]
          .filter(Boolean)
          .join(' · ');

        return (
          <motion.div
            key={`popup-${notification.id}`}
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.16 }}
            role="dialog"
            aria-modal="true"
            aria-labelledby="alert-popup-title"
            className="absolute inset-0 z-50 bg-black/55 backdrop-blur-[2px] flex items-center justify-center p-4"
            onClick={onDismiss}
          >
            <motion.div
              initial={{ opacity: 0, scale: 0.95, y: 10 }}
              animate={{ opacity: 1, scale: 1, y: 0 }}
              exit={{ opacity: 0, scale: 0.96, y: 8 }}
              transition={{ duration: 0.18, ease: [0.16, 1, 0.3, 1] }}
              onClick={(e) => e.stopPropagation()}
              className={`w-full max-w-[340px] rounded-[24px] bg-white dark:bg-[#0C1E17] border ${meta.popupBorder} shadow-2xl p-4 space-y-3 text-[#0B1F16] dark:text-[#ECFDF5]`}
            >
              <div className="flex items-start gap-3">
                <div
                  className={`w-11 h-11 rounded-[14px] ${meta.accentBg} text-white flex items-center justify-center shrink-0`}
                >
                  <Icon className="w-5 h-5" />
                </div>

                <div className="min-w-0 flex-1">
                  <p className={`text-[11px] font-bold ${meta.accentText}`}>
                    {meta.categoryLabel}
                  </p>
                  <h3
                    id="alert-popup-title"
                    className="text-sm font-bold leading-snug text-[#0B1F16] dark:text-[#ECFDF5]"
                  >
                    {notification.title}
                  </h3>
                </div>

                <button
                  type="button"
                  onClick={onDismiss}
                  aria-label="Tutup popup"
                  className="min-w-[38px] min-h-[38px] -mt-1 -mr-1 rounded-xl flex items-center justify-center text-[#4D6659] dark:text-[#9CC2AE] hover:bg-[#F4F8F5] dark:hover:bg-[#132E24] cursor-pointer shrink-0"
                >
                  <X className="w-4 h-4" />
                </button>
              </div>

              {metaLine && (
                <p className="text-xs text-[#4D6659] dark:text-[#9CC2AE]">
                  {metaLine}
                </p>
              )}

              <div className="rounded-[14px] bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3 max-h-44 overflow-y-auto">
                <p className="text-xs leading-relaxed text-[#0B1F16] dark:text-[#ECFDF5] whitespace-pre-wrap">
                  {notification.body}
                </p>
              </div>

              <div className="flex items-center gap-2 pt-1">
                {notification.type !== 'ADMIN_ANNOUNCEMENT' && (
                  <button
                    type="button"
                    onClick={onDismiss}
                    className="flex-1 min-h-[44px] px-3 py-2 rounded-xl border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs font-semibold text-[#2D4A3D] dark:text-[#D1FAE5] hover:bg-[#F4F8F5] dark:hover:bg-[#132E24] transition-colors cursor-pointer whitespace-nowrap"
                  >
                    Tutup
                  </button>
                )}

                <button
                  type="button"
                  onClick={() => onPrimaryAction(notification)}
                  className={`flex-1 min-h-[44px] px-3 py-2 rounded-xl text-xs font-bold transition-colors cursor-pointer whitespace-nowrap ${meta.primaryBtn}`}
                >
                  {primaryLabel}
                </button>
              </div>
            </motion.div>
          </motion.div>
        );
      })()}
    </AnimatePresence>
  );
}
