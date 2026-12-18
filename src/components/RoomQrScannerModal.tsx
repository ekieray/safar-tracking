import { useCallback, useEffect, useRef, useState } from 'react';
import jsQR from 'jsqr';
import {
  Camera,
  ImageUp,
  RefreshCw,
  ScanLine,
  X,
} from 'lucide-react';
import { parseRoomQrInput, type ParsedRoomQrPayload } from '../utils/roomQrPayload';

interface RoomQrScannerModalProps {
  isOpen: boolean;
  onClose: () => void;
  onDetected: (payload: ParsedRoomQrPayload & { rawText: string }) => void;
}

type BarcodeDetectorLike = {
  detect: (source: ImageBitmapSource) => Promise<Array<{ rawValue?: string }>>;
};

export function RoomQrScannerModal({
  isOpen,
  onClose,
  onDetected,
}: RoomQrScannerModalProps) {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const streamRef = useRef<MediaStream | null>(null);
  const rafRef = useRef<number | null>(null);
  const hasDetectedRef = useRef(false);

  const [facingMode, setFacingMode] = useState<'environment' | 'user'>('environment');
  const [cameraState, setCameraState] = useState<'starting' | 'active' | 'error'>('starting');
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [scanFeedback, setScanFeedback] = useState<string | null>(null);

  const stopCamera = useCallback(() => {
    if (rafRef.current !== null) {
      cancelAnimationFrame(rafRef.current);
      rafRef.current = null;
    }
    if (streamRef.current) {
      streamRef.current.getTracks().forEach((track) => track.stop());
      streamRef.current = null;
    }
    if (videoRef.current) {
      videoRef.current.srcObject = null;
    }
  }, []);

  const handleDecodedRawText = useCallback(
    (rawText: string, source: 'camera' | 'file') => {
      const parsed = parseRoomQrInput(rawText);
      if (!parsed.roomId) {
        setScanFeedback(
          source === 'file'
            ? 'QR pada gambar terbaca, namun bukan link atau kode Room Safar Tracking.'
            : 'QR terdeteksi, namun bukan undangan Room Safar Tracking.'
        );
        return false;
      }

      hasDetectedRef.current = true;
      stopCamera();
      try {
        if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
          navigator.vibrate(45);
        }
      } catch {
        // Ignore vibrate failures
      }
      onDetected({ ...parsed, rawText });
      return true;
    },
    [onDetected, stopCamera]
  );

  useEffect(() => {
    if (!isOpen) {
      stopCamera();
      hasDetectedRef.current = false;
      setScanFeedback(null);
      setErrorMessage(null);
      return;
    }

    let cancelled = false;
    hasDetectedRef.current = false;
    setCameraState('starting');
    setErrorMessage(null);
    setScanFeedback(null);

    const startCameraAndScan = async () => {
      if (
        typeof navigator === 'undefined' ||
        !navigator.mediaDevices ||
        typeof navigator.mediaDevices.getUserMedia !== 'function'
      ) {
        setCameraState('error');
        setErrorMessage(
          'Browser ini tidak mendukung akses kamera langsung. Gunakan tombol Pilih Gambar QR di bawah.'
        );
        return;
      }

      try {
        let stream: MediaStream;
        try {
          stream = await navigator.mediaDevices.getUserMedia({
            video: {
              facingMode: { ideal: facingMode },
              width: { ideal: 1280 },
              height: { ideal: 720 },
            },
            audio: false,
          });
        } catch {
          stream = await navigator.mediaDevices.getUserMedia({
            video: true,
            audio: false,
          });
        }

        if (cancelled) {
          stream.getTracks().forEach((t) => t.stop());
          return;
        }

        streamRef.current = stream;
        const video = videoRef.current;
        if (!video) return;
        video.srcObject = stream;
        await video.play();

        if (cancelled) return;
        setCameraState('active');

        const BarcodeDetectorCtor = (
          window as unknown as {
            BarcodeDetector?: new (opts: { formats: string[] }) => BarcodeDetectorLike;
          }
        ).BarcodeDetector;
        const nativeDetector = BarcodeDetectorCtor
          ? new BarcodeDetectorCtor({ formats: ['qr_code'] })
          : null;

        let lastScanAt = 0;
        const tick = async (ts: number) => {
          if (cancelled || hasDetectedRef.current) return;

          if (
            ts - lastScanAt >= 120 &&
            video.readyState >= HTMLMediaElement.HAVE_ENOUGH_DATA &&
            video.videoWidth > 0 &&
            video.videoHeight > 0
          ) {
            lastScanAt = ts;
            let rawValue = '';

            if (nativeDetector) {
              try {
                const hits = await nativeDetector.detect(video);
                const firstHit = hits.find((h) => h.rawValue && h.rawValue.trim().length > 0);
                if (firstHit?.rawValue) {
                  rawValue = firstHit.rawValue;
                }
              } catch {
                // Fall back to jsQR below
              }
            }

            if (!rawValue) {
              const canvas = canvasRef.current;
              if (canvas) {
                const maxSide = 720;
                const scale = Math.min(
                  1,
                  maxSide / Math.max(video.videoWidth, video.videoHeight)
                );
                const w = Math.max(1, Math.round(video.videoWidth * scale));
                const h = Math.max(1, Math.round(video.videoHeight * scale));
                if (canvas.width !== w || canvas.height !== h) {
                  canvas.width = w;
                  canvas.height = h;
                }
                const ctx = canvas.getContext('2d', { willReadFrequently: true });
                if (ctx) {
                  ctx.drawImage(video, 0, 0, w, h);
                  const imageData = ctx.getImageData(0, 0, w, h);
                  const decoded = jsQR(imageData.data, w, h, {
                    inversionAttempts: 'attemptBoth',
                  });
                  if (decoded?.data) {
                    rawValue = decoded.data;
                  }
                }
              }
            }

            if (rawValue && handleDecodedRawText(rawValue, 'camera')) {
              return;
            }
          }

          if (!cancelled && !hasDetectedRef.current) {
            rafRef.current = requestAnimationFrame(tick);
          }
        };

        rafRef.current = requestAnimationFrame(tick);
      } catch {
        if (!cancelled) {
          setCameraState('error');
          setErrorMessage(
            'Izin kamera tidak aktif atau kamera sedang dipakai aplikasi lain. Anda tetap bisa memilih foto/screenshot QR dari galeri.'
          );
        }
      }
    };

    void startCameraAndScan();

    return () => {
      cancelled = true;
      stopCamera();
    };
  }, [isOpen, facingMode, handleDecodedRawText, stopCamera]);

  const handleImageFileChange = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;

    setScanFeedback(null);
    const objectUrl = URL.createObjectURL(file);
    try {
      const img = await new Promise<HTMLImageElement>((resolve, reject) => {
        const el = new Image();
        el.onload = () => resolve(el);
        el.onerror = () => reject(new Error('Gagal memuat gambar'));
        el.src = objectUrl;
      });

      const maxDim = 1280;
      const scale = Math.min(1, maxDim / Math.max(img.width, img.height));
      const w = Math.max(1, Math.round(img.width * scale));
      const h = Math.max(1, Math.round(img.height * scale));
      const canvas = document.createElement('canvas');
      canvas.width = w;
      canvas.height = h;
      const ctx = canvas.getContext('2d', { willReadFrequently: true });
      if (!ctx) {
        setScanFeedback('Gagal membaca gambar QR.');
        return;
      }

      ctx.drawImage(img, 0, 0, w, h);
      const imageData = ctx.getImageData(0, 0, w, h);
      const decoded = jsQR(imageData.data, w, h, {
        inversionAttempts: 'attemptBoth',
      });

      if (!decoded?.data) {
        setScanFeedback(
          'QR Code tidak ditemukan pada gambar tersebut. Pastikan gambar tajam dan tidak terpotong.'
        );
        return;
      }

      handleDecodedRawText(decoded.data, 'file');
    } catch {
      setScanFeedback('File gambar tidak dapat dibaca. Coba pilih foto QR lainnya.');
    } finally {
      URL.revokeObjectURL(objectUrl);
    }
  };

  if (!isOpen) return null;

  return (
    <div
      className="fixed inset-0 z-50 bg-black/70 backdrop-blur-xs flex items-center justify-center p-4"
      role="dialog"
      aria-modal="true"
      aria-labelledby="qr-scanner-modal-title"
    >
      <div className="w-full max-w-[390px] rounded-[24px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-5 space-y-4 shadow-2xl">
        <div className="flex items-start justify-between gap-2">
          <div className="flex items-center gap-2.5 min-w-0">
            <div className="w-10 h-10 rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B]/50 text-[#047857] dark:text-[#6EE7B7] flex items-center justify-center shrink-0">
              <ScanLine className="w-5 h-5" />
            </div>
            <div className="min-w-0">
              <h3
                id="qr-scanner-modal-title"
                className="text-sm font-bold text-[#0B1F16] dark:text-[#ECFDF5] truncate"
              >
                Pindai QR Room Rombongan
              </h3>
              <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] truncate">
                Arahkan kamera ke QR Mutawwif atau pilih gambar QR
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Tutup Pemindai QR"
            className="min-w-[44px] min-h-[44px] rounded-full flex items-center justify-center hover:bg-[#ECFDF5] dark:hover:bg-[#133025] cursor-pointer shrink-0"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Camera Preview Container */}
        <div className="relative w-full aspect-square max-h-[280px] rounded-2xl overflow-hidden bg-[#06130E] border border-[#1B3B2E] flex items-center justify-center">
          <video
            ref={videoRef}
            playsInline
            muted
            className={`w-full h-full object-cover ${
              cameraState === 'active' ? 'opacity-100' : 'opacity-0'
            }`}
          />
          <canvas ref={canvasRef} className="hidden" />

          {cameraState === 'active' && (
            <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
              <div className="w-48 h-48 rounded-2xl border-2 border-[#34D399] shadow-[0_0_0_9999px_rgba(0,0,0,0.42)]" />
            </div>
          )}

          {cameraState === 'starting' && (
            <div className="absolute inset-0 flex flex-col items-center justify-center gap-2 px-6 text-center text-[#ECFDF5]">
              <Camera className="w-7 h-7 text-[#34D399]" />
              <p className="text-xs font-medium">Menyiapkan kamera pemindai...</p>
            </div>
          )}

          {cameraState === 'error' && (
            <div className="absolute inset-0 flex flex-col items-center justify-center gap-2.5 px-6 text-center text-[#ECFDF5]">
              <Camera className="w-8 h-8 text-[#FCD34D]" />
              <p className="text-xs leading-relaxed text-[#D1FAE5]">
                {errorMessage}
              </p>
            </div>
          )}
        </div>

        {scanFeedback && (
          <p className="rounded-xl bg-[#FEF2F2] dark:bg-[#450A0A] border border-[#FECACA] dark:border-[#991B1B] px-3 py-2 text-xs text-[#B91C1C] dark:text-[#FCA5A5]">
            {scanFeedback}
          </p>
        )}

        <input
          ref={fileInputRef}
          type="file"
          accept="image/*"
          onChange={handleImageFileChange}
          className="hidden"
        />

        <div className="grid grid-cols-2 gap-2.5">
          <button
            type="button"
            onClick={() =>
              setFacingMode((prev) =>
                prev === 'environment' ? 'user' : 'environment'
              )
            }
            className="min-h-[44px] px-3 py-2 rounded-xl border border-[#C6DACD] dark:border-[#1E3F31] hover:bg-[#F4F8F5] dark:hover:bg-[#132E24] text-xs font-semibold flex items-center justify-center gap-1.5 cursor-pointer whitespace-nowrap"
          >
            <RefreshCw className="w-3.5 h-3.5 text-[#047857] dark:text-[#34D399] shrink-0" />
            <span>Ganti Kamera</span>
          </button>
          <button
            type="button"
            onClick={() => fileInputRef.current?.click()}
            className="min-h-[44px] px-3 py-2 rounded-xl bg-[#047857] hover:bg-[#065F46] text-white text-xs font-semibold flex items-center justify-center gap-1.5 cursor-pointer whitespace-nowrap"
          >
            <ImageUp className="w-3.5 h-3.5 shrink-0" />
            <span>Pilih Gambar QR</span>
          </button>
        </div>
      </div>
    </div>
  );
}
