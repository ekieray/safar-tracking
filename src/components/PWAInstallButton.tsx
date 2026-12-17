import { useState } from 'react';
import { Download, PlusSquare, Share, Smartphone, X } from 'lucide-react';
import { usePWAInstall } from '../hooks/usePWAInstall';

interface PWAInstallButtonProps {
  variant?: 'compact' | 'card';
  className?: string;
}

export function PWAInstallButton({
  variant = 'compact',
  className = '',
}: PWAInstallButtonProps) {
  const { isInstallable, isInstalled, isIOS, install } = usePWAInstall();
  const [showIOSGuide, setShowIOSGuide] = useState(false);

  if (isInstalled || (!isInstallable && !isIOS)) {
    return null;
  }

  const handleClick = async () => {
    if (isIOS && !isInstallable) {
      setShowIOSGuide(true);
      return;
    }
    await install();
  };

  return (
    <>
      {variant === 'card' ? (
        <div
          className={`rounded-[20px] bg-white dark:bg-[#0C1E17] border border-[#047857]/30 dark:border-[#34D399]/30 p-4 flex items-center justify-between gap-3 shadow-xs ${className}`}
        >
          <div className="flex items-center gap-3 min-w-0">
            <div className="w-10 h-10 rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B] text-[#047857] dark:text-[#34D399] flex items-center justify-center shrink-0">
              <Smartphone className="w-5 h-5" />
            </div>
            <div className="min-w-0">
              <p className="text-xs font-bold text-[#0B1F16] dark:text-[#ECFDF5] truncate">
                Pasang Aplikasi Safar Tracking
              </p>
              <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] leading-snug mt-0.5">
                Akses lebih cepat dari layar utama dan tetap siap dipakai saat sinyal lemah.
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={() => void handleClick()}
            className="min-h-[38px] px-3.5 py-2 rounded-xl bg-[#047857] hover:bg-[#065F46] text-white text-xs font-semibold flex items-center gap-1.5 transition-colors cursor-pointer whitespace-nowrap shrink-0"
          >
            <Download className="w-3.5 h-3.5 shrink-0" />
            <span>Pasang</span>
          </button>
        </div>
      ) : (
        <button
          type="button"
          onClick={() => void handleClick()}
          className={`min-h-[36px] px-2.5 py-1.5 rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B]/80 border border-[#A7F3D0] dark:border-[#059669] text-[#047857] dark:text-[#6EE7B7] hover:bg-[#D1FAE5] dark:hover:bg-[#065F46] text-xs font-semibold flex items-center gap-1.5 transition-colors cursor-pointer whitespace-nowrap shrink-0 ${className}`}
          aria-label="Pasang Aplikasi ke Layar Utama"
        >
          <Download className="w-3.5 h-3.5 shrink-0" />
          <span>Pasang</span>
        </button>
      )}

      {showIOSGuide && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/55 backdrop-blur-xs p-4"
          role="dialog"
          aria-modal="true"
          aria-labelledby="ios-pwa-install-title"
        >
          <div className="w-full max-w-sm rounded-[24px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-5 shadow-xl space-y-4 text-[#0B1F16] dark:text-[#ECFDF5]">
            <div className="flex items-start justify-between gap-3">
              <div>
                <h3 id="ios-pwa-install-title" className="text-sm font-bold">
                  Pasang Safar Tracking di iPhone/iPad
                </h3>
                <p className="text-xs text-[#4D6659] dark:text-[#9CC2AE] mt-1">
                  Ikuti langkah singkat berikut di Safari:
                </p>
              </div>
              <button
                type="button"
                onClick={() => setShowIOSGuide(false)}
                aria-label="Tutup panduan instalasi"
                className="w-8 h-8 rounded-full flex items-center justify-center text-[#4D6659] dark:text-[#9CC2AE] hover:bg-[#ECFDF5] dark:hover:bg-[#064E3B]/50 cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <ol className="space-y-2.5 text-xs">
              <li className="flex items-center gap-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] p-2.5">
                <Share className="w-4 h-4 text-[#047857] dark:text-[#34D399] shrink-0" />
                <span>
                  1. Ketuk tombol <strong>Bagikan (Share)</strong> pada bilah browser Safari.
                </span>
              </li>
              <li className="flex items-center gap-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] p-2.5">
                <PlusSquare className="w-4 h-4 text-[#047857] dark:text-[#34D399] shrink-0" />
                <span>
                  2. Gulir ke bawah lalu pilih <strong>Tambahkan ke Layar Utama</strong>.
                </span>
              </li>
              <li className="flex items-center gap-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] p-2.5">
                <Download className="w-4 h-4 text-[#B45309] dark:text-[#FCD34D] shrink-0" />
                <span>
                  3. Ketuk <strong>Tambah</strong> untuk membuka aplikasi layar penuh.
                </span>
              </li>
            </ol>

            <button
              type="button"
              onClick={() => setShowIOSGuide(false)}
              className="w-full min-h-[40px] rounded-xl bg-[#047857] hover:bg-[#065F46] text-white text-xs font-semibold transition-colors cursor-pointer"
            >
              Mengerti
            </button>
          </div>
        </div>
      )}
    </>
  );
}
