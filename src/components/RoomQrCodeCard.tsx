import { useEffect, useMemo, useState } from 'react';
import QRCode from 'qrcode';
import { Download, KeyRound, QrCode, Share2 } from 'lucide-react';
import { buildRoomQrPayload } from '../utils/roomQrPayload';

interface RoomQrCodeCardProps {
  roomId: string;
  roomTitle: string;
  roomPassword?: string;
  isRoomCreator?: boolean;
  compact?: boolean;
}

export function RoomQrCodeCard({
  roomId,
  roomTitle,
  roomPassword,
  isRoomCreator = false,
  compact = false,
}: RoomQrCodeCardProps) {
  const hasPassword = Boolean(isRoomCreator && roomPassword?.trim());
  const [includePassword, setIncludePassword] = useState<boolean>(hasPassword);
  const [qrDataUrl, setQrDataUrl] = useState<string>('');
  const [downloadStatus, setDownloadStatus] = useState<string | null>(null);

  useEffect(() => {
    setIncludePassword(hasPassword);
  }, [hasPassword, roomId]);

  const qrValue = useMemo(() => {
    const webOrigin =
      typeof window !== 'undefined' ? window.location.origin : undefined;
    return buildRoomQrPayload({
      roomId,
      webOrigin,
      roomPassword,
      includePassword: hasPassword && includePassword,
    });
  }, [roomId, roomPassword, hasPassword, includePassword]);

  useEffect(() => {
    let cancelled = false;
    if (!qrValue) {
      setQrDataUrl('');
      return;
    }
    QRCode.toDataURL(qrValue, {
      errorCorrectionLevel: 'M',
      margin: 2,
      width: compact ? 220 : 280,
      color: {
        dark: '#064E3B',
        light: '#FFFFFF',
      },
    })
      .then((url) => {
        if (!cancelled) setQrDataUrl(url);
      })
      .catch(() => {
        if (!cancelled) setQrDataUrl('');
      });

    return () => {
      cancelled = true;
    };
  }, [qrValue, compact]);

  const createBrandedQrBlob = async (): Promise<Blob | null> => {
    if (!qrValue) return null;
    const qrCanvas = document.createElement('canvas');
    await QRCode.toCanvas(qrCanvas, qrValue, {
      errorCorrectionLevel: 'M',
      margin: 2,
      width: 560,
      color: {
        dark: '#064E3B',
        light: '#FFFFFF',
      },
    });

    const out = document.createElement('canvas');
    out.width = 640;
    out.height = 760;
    const ctx = out.getContext('2d');
    if (!ctx) return null;

    ctx.fillStyle = '#FFFFFF';
    ctx.fillRect(0, 0, out.width, out.height);

    ctx.strokeStyle = '#D8E6DD';
    ctx.lineWidth = 4;
    ctx.strokeRect(16, 16, out.width - 32, out.height - 32);

    ctx.fillStyle = '#047857';
    ctx.font = '700 24px sans-serif';
    ctx.textAlign = 'center';
    ctx.fillText('SAFAR TRACKING · QR GABUNG ROOM', out.width / 2, 68);

    ctx.fillStyle = '#0B1F16';
    ctx.font = '700 26px sans-serif';
    const titleClipped =
      roomTitle.length > 34 ? `${roomTitle.slice(0, 31)}...` : roomTitle;
    ctx.fillText(titleClipped || 'Rombongan Umroh', out.width / 2, 106);

    ctx.drawImage(qrCanvas, 40, 126, 560, 560);

    ctx.fillStyle = '#064E3B';
    ctx.font = '700 32px monospace';
    ctx.fillText(roomId, out.width / 2, 718);

    return new Promise((resolve) => {
      out.toBlob((blob) => resolve(blob), 'image/png');
    });
  };

  const handleDownloadQr = async () => {
    try {
      const blob = await createBrandedQrBlob();
      if (!blob) return;
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `Safar-QR-${roomId}.png`;
      document.body.appendChild(a);
      a.click();
      a.remove();
      URL.revokeObjectURL(url);
      setDownloadStatus('QR PNG diunduh');
      setTimeout(() => setDownloadStatus(null), 2200);
    } catch {
      setDownloadStatus('Gagal mengunduh QR');
      setTimeout(() => setDownloadStatus(null), 2200);
    }
  };

  const handleShareQrImage = async () => {
    try {
      const blob = await createBrandedQrBlob();
      if (!blob) return;
      const file = new File([blob], `Safar-QR-${roomId}.png`, {
        type: 'image/png',
      });
      if (
        typeof navigator !== 'undefined' &&
        typeof navigator.canShare === 'function' &&
        navigator.canShare({ files: [file] }) &&
        typeof navigator.share === 'function'
      ) {
        await navigator.share({
          title: `QR Room ${roomId}`,
          text: `Pindai QR ini untuk bergabung ke rombongan "${roomTitle}" (${roomId}).`,
          files: [file],
        });
        return;
      }
      await handleDownloadQr();
    } catch {
      // User cancelled share sheet
    }
  };

  return (
    <div className="rounded-2xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3.5 space-y-3">
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-2 min-w-0">
          <QrCode className="w-4 h-4 text-[#047857] dark:text-[#34D399] shrink-0" />
          <div className="min-w-0">
            <p className="text-xs font-bold text-[#0B1F16] dark:text-[#ECFDF5] truncate">
              QR Code Gabung Room
            </p>
            <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] truncate">
              Pindai dari halaman Gabung Rombongan
            </p>
          </div>
        </div>
        {downloadStatus && (
          <span className="text-[11px] font-semibold text-[#047857] dark:text-[#34D399] shrink-0">
            {downloadStatus}
          </span>
        )}
      </div>

      {/* High-contrast white quiet zone for reliable camera scanning */}
      <div className="flex flex-col items-center">
        <div className="bg-white p-3 rounded-2xl border border-[#D8E6DD] inline-flex flex-col items-center">
          {qrDataUrl ? (
            <img
              src={qrDataUrl}
              alt={`QR Code Room ${roomId}`}
              className={
                compact
                  ? 'w-40 h-40 object-contain'
                  : 'w-48 h-48 object-contain'
              }
            />
          ) : (
            <div
              className={`${compact ? 'w-40 h-40' : 'w-48 h-48'} flex items-center justify-center text-xs text-[#4D6659]`}
            >
              Membuat QR...
            </div>
          )}
          <span className="mt-1.5 font-mono text-xs font-bold tracking-wider text-[#064E3B] tabular-nums">
            {roomId}
          </span>
        </div>
      </div>

      {hasPassword && (
        <label className="min-h-[44px] px-3 py-2 rounded-xl bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] flex items-center gap-2.5 cursor-pointer select-none">
          <input
            type="checkbox"
            checked={includePassword}
            onChange={(e) => setIncludePassword(e.target.checked)}
            className="w-4 h-4 accent-[#047857] rounded cursor-pointer shrink-0"
          />
          <KeyRound className="w-3.5 h-3.5 text-[#B45309] dark:text-[#FCD34D] shrink-0" />
          <span className="text-xs font-medium text-[#1E3A2F] dark:text-[#D1FAE5] leading-snug">
            Isi password room otomatis saat jamaah scan QR
          </span>
        </label>
      )}

      <div className="grid grid-cols-2 gap-2">
        <button
          type="button"
          onClick={handleDownloadQr}
          className="min-h-[44px] px-3 py-2 rounded-xl border border-[#C6DACD] dark:border-[#1E3F31] bg-white dark:bg-[#0C1E17] hover:bg-[#ECFDF5] dark:hover:bg-[#132E24] text-xs font-semibold flex items-center justify-center gap-1.5 cursor-pointer whitespace-nowrap"
        >
          <Download className="w-3.5 h-3.5 text-[#047857] dark:text-[#34D399] shrink-0" />
          <span>Unduh PNG</span>
        </button>
        <button
          type="button"
          onClick={handleShareQrImage}
          className="min-h-[44px] px-3 py-2 rounded-xl bg-[#047857] hover:bg-[#065F46] text-white text-xs font-semibold flex items-center justify-center gap-1.5 cursor-pointer whitespace-nowrap"
        >
          <Share2 className="w-3.5 h-3.5 shrink-0" />
          <span>Bagikan QR</span>
        </button>
      </div>
    </div>
  );
}
