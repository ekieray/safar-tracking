import { useEffect, useMemo, useState } from 'react';
import { User } from 'firebase/auth';
import {
  ArrowLeft,
  BadgeCheck,
  Building2,
  Calendar,
  Camera,
  CheckCircle2,
  CreditCard,
  FileCheck2,
  Image as ImageIcon,
  Info,
  Luggage,
  Plane,
  Plus,
  Receipt,
  ShieldCheck,
  Ticket,
  Users,
  X,
  XCircle,
} from 'lucide-react';
import { compressReceiptImage } from '../../utils/imageCompress';
import { formatIdr } from '../../data/storeCatalogSeed';
import {
  computeUmrahReadiness,
  resolvePackageUnitPrice,
  STARTER_UMRAH_PACKAGES,
  UMRAH_BOOKING_STATUS_LABELS,
  UMRAH_DOC_STATUS_LABELS,
  UMRAH_PACKAGE_TYPE_LABELS,
  UMRAH_PAYMENT_STATUS_META,
  UMRAH_ROOM_TYPE_LABELS,
  UMRAH_TICKET_STATUS_LABELS,
  UMRAH_VISA_STATUS_LABELS,
} from '../../data/umrahPackagesSeed';
import {
  createUmrahBooking,
  pilgrimCancelUmrahBooking,
  pilgrimSubmitPaymentConfirmation,
  pilgrimUpdateDocuments,
  subscribeToMyUmrahBookings,
  subscribeToUmrahPackages,
} from '../../services/umrahBookingSyncService';
import { VehicleProfile } from '../../types/convoy';
import {
  UmrahBooking,
  UmrahDocItemStatus,
  UmrahInstallmentPlanType,
  UmrahPackage,
  UmrahPackageType,
  UmrahRoomType,
} from '../../types/umrahBooking';

export type UmrahBookingSectionTab = 'overview' | 'payment' | 'documents' | 'schedule';

interface UmrahBookingViewProps {
  authUser: User | null;
  userProfile: VehicleProfile;
  initialTab?: UmrahBookingSectionTab;
  onJoinLinkedRoom?: (roomId: string) => void;
  onGoogleSignIn?: () => void;
  onBack: () => void;
}

type PackageFilter = 'ALL' | UmrahPackageType;

const PACKAGE_FILTER_TABS: Array<{ id: PackageFilter; label: string }> = [
  { id: 'ALL', label: 'Semua' },
  { id: 'REGULER', label: 'Reguler' },
  { id: 'PLUS_WISATA', label: 'Plus Wisata' },
  { id: 'VIP_RAMADHAN', label: 'VIP' },
  { id: 'PRIVATE_KELUARGA', label: 'Keluarga' },
];

const PAYMENT_METHODS = [
  'Transfer Bank BSI (Syariah)',
  'Transfer Bank Mandiri',
  'Transfer Bank BCA',
  'Virtual Account / QRIS Travel',
];

function docStatusTone(status: UmrahDocItemStatus): string {
  if (status === 'VERIFIED') {
    return 'bg-[#ECFDF5] dark:bg-[#064E3B]/70 text-[#047857] dark:text-[#6EE7B7]';
  }
  if (status === 'SUBMITTED') {
    return 'bg-sky-50 dark:bg-sky-950/60 text-sky-700 dark:text-sky-300';
  }
  if (status === 'ISSUE') {
    return 'bg-red-50 dark:bg-red-950/60 text-red-700 dark:text-red-300';
  }
  return 'bg-[#FFFBEB] dark:bg-[#451A03]/60 text-[#B45309] dark:text-[#FCD34D]';
}

function formatUmrahErrorMessage(err: unknown, fallback: string): string {
  const raw = err instanceof Error ? err.message : String(err || '');
  if (!raw) return fallback;
  if (raw.includes('Missing or insufficient permissions') || raw.includes('permission-denied')) {
    return 'Izin akses Cloud ditolak untuk data ini. Pastikan Anda sudah login dengan akun Google yang aktif lalu coba lagi.';
  }
  if (raw.startsWith('{')) {
    try {
      const parsed = JSON.parse(raw) as { error?: string };
      if (parsed.error) return parsed.error;
    } catch {
      // fall through
    }
  }
  return raw;
}

export function UmrahBookingView({
  authUser,
  userProfile,
  initialTab = 'overview',
  onJoinLinkedRoom,
  onGoogleSignIn,
  onBack,
}: UmrahBookingViewProps) {
  const [cloudPackages, setCloudPackages] = useState<UmrahPackage[]>([]);
  const [packagesLoaded, setPackagesLoaded] = useState(false);
  const [myBookings, setMyBookings] = useState<UmrahBooking[]>([]);
  const [selectedBookingId, setSelectedBookingId] = useState<string | null>(null);
  const [isCreatingNewMode, setIsCreatingNewMode] = useState(false);
  const [activeTab, setActiveTab] = useState<UmrahBookingSectionTab>(initialTab);

  // New Booking Wizard State
  const [packageFilter, setPackageFilter] = useState<PackageFilter>('ALL');
  const [pickedPackageId, setPickedPackageId] = useState<string>('');
  const [roomType, setRoomType] = useState<UmrahRoomType>('QUAD');
  const [paxCount, setPaxCount] = useState(1);
  const [installmentPlanType, setInstallmentPlanType] =
    useState<UmrahInstallmentPlanType>('DP_CICILAN');
  const [installmentMonths, setInstallmentMonths] = useState(4);
  const [pilgrimName, setPilgrimName] = useState(
    userProfile.fullName?.trim() || authUser?.displayName?.trim() || ''
  );
  const [pilgrimPhone, setPilgrimPhone] = useState('');
  const [paymentMethod, setPaymentMethod] = useState(PAYMENT_METHODS[0]);
  const [initialPaymentNote, setInitialPaymentNote] = useState('');
  const [initialPassportNum, setInitialPassportNum] = useState(
    userProfile.passportNumber?.trim() || ''
  );
  const [initialPassportExp, setInitialPassportExp] = useState('');
  const [initialVaccineNote, setInitialVaccineNote] = useState('');
  const [pilgrimNote, setPilgrimNote] = useState('');

  // Active Booking Action Forms
  const [payAmountInput, setPayAmountInput] = useState('');
  const [payMethodInput, setPayMethodInput] = useState(PAYMENT_METHODS[0]);
  const [payProofInput, setPayProofInput] = useState('');
  const [payProofImageUrl, setPayProofImageUrl] = useState('');
  const [initialProofImageUrl, setInitialProofImageUrl] = useState('');
  const [isCompressingProof, setIsCompressingProof] = useState(false);
  const [previewReceiptUrl, setPreviewReceiptUrl] = useState<string | null>(null);
  const [docPhoneInput, setDocPhoneInput] = useState('');
  const [docPassportNum, setDocPassportNum] = useState('');
  const [docPassportExp, setDocPassportExp] = useState('');
  const [docPassportSubmitted, setDocPassportSubmitted] = useState(false);
  const [docVaccineNote, setDocVaccineNote] = useState('');
  const [docVaccineSubmitted, setDocVaccineSubmitted] = useState(false);
  const [docKtpSubmitted, setDocKtpSubmitted] = useState(false);
  const [docPhotoSubmitted, setDocPhotoSubmitted] = useState(false);
  const [docEquipReady, setDocEquipReady] = useState(false);
  const [docNoteInput, setDocNoteInput] = useState('');

  const [isBusy, setIsBusy] = useState(false);
  const [feedbackMsg, setFeedbackMsg] = useState<string | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  useEffect(() => {
    const unsubPkg = subscribeToUmrahPackages(
      (items, loaded) => {
        setCloudPackages(items);
        setPackagesLoaded(loaded);
      },
      (err) => setErrorMsg(err)
    );
    return () => unsubPkg();
  }, [authUser?.uid]);

  useEffect(() => {
    if (!authUser?.uid) {
      setMyBookings([]);
      return;
    }
    const unsubBookings = subscribeToMyUmrahBookings(
      authUser.uid,
      (list) => setMyBookings(list),
      (err) => setErrorMsg(err)
    );
    return () => unsubBookings();
  }, [authUser?.uid]);

  const catalogPackages = useMemo(() => {
    const base =
      cloudPackages.length > 0
        ? cloudPackages.filter((p) => p.active)
        : packagesLoaded
          ? STARTER_UMRAH_PACKAGES
          : STARTER_UMRAH_PACKAGES;
    if (packageFilter === 'ALL') return base;
    return base.filter((p) => p.packageType === packageFilter);
  }, [cloudPackages, packagesLoaded, packageFilter]);

  const activeBooking = useMemo(() => {
    if (isCreatingNewMode || myBookings.length === 0) return null;
    if (selectedBookingId) {
      const found = myBookings.find((b) => b.id === selectedBookingId);
      if (found) return found;
    }
    return (
      myBookings.find((b) => b.bookingStatus !== 'CANCELED') ?? myBookings[0]
    );
  }, [isCreatingNewMode, myBookings, selectedBookingId]);

  const pickedPackage = useMemo(() => {
    const all =
      cloudPackages.length > 0
        ? cloudPackages.filter((p) => p.active)
        : STARTER_UMRAH_PACKAGES;
    return all.find((p) => p.id === pickedPackageId) || catalogPackages[0] || all[0];
  }, [cloudPackages, pickedPackageId, catalogPackages]);

  // Sync suggested payment amount whenever booking or balances update
  useEffect(() => {
    if (!activeBooking) return;
    const r = computeUmrahReadiness(activeBooking);
    const suggestedAmount =
      activeBooking.paidAmountIdr === 0 && !r.hasPendingPaymentProof
        ? activeBooking.dpAmountIdr || activeBooking.totalPriceIdr
        : r.hasPendingPaymentProof
          ? r.estimatedRemainingAfterPendingIdr
          : activeBooking.remainingAmountIdr;
    setPayAmountInput(String(Math.max(0, suggestedAmount)));
  }, [
    activeBooking?.id,
    activeBooking?.paidAmountIdr,
    activeBooking?.remainingAmountIdr,
    activeBooking?.reportedPaymentAmountIdr,
    activeBooking?.paymentStatus,
  ]);

  // Reset per-booking editable fields only when switching bookings
  useEffect(() => {
    if (!activeBooking) return;
    setPayMethodInput(activeBooking.paymentMethod || PAYMENT_METHODS[0]);
    setPayProofInput('');
    setPayProofImageUrl('');
    setDocPhoneInput(activeBooking.pilgrimPhone);
    setDocPassportNum(activeBooking.passportNumber);
    setDocPassportExp(activeBooking.passportExpiryLabel);
    setDocPassportSubmitted(activeBooking.passportStatus !== 'MISSING');
    setDocVaccineNote(activeBooking.vaccineTypeNote);
    setDocVaccineSubmitted(activeBooking.vaccineStatus !== 'MISSING');
    setDocKtpSubmitted(activeBooking.ktpKkStatus !== 'MISSING');
    setDocPhotoSubmitted(activeBooking.photoStatus !== 'MISSING');
    setDocEquipReady(activeBooking.manasikEquipmentReady);
    setDocNoteInput(activeBooking.pilgrimNote);
  }, [activeBooking?.id]);

  const selectedUnitPrice = pickedPackage
    ? resolvePackageUnitPrice(pickedPackage, roomType)
    : 0;
  const totalNewBookingPrice = selectedUnitPrice * paxCount;
  const minNewDpPrice = pickedPackage
    ? Math.min(totalNewBookingPrice, pickedPackage.minDpIdr * paxCount)
    : 0;
  const estimatedMonthlyInstallment =
    installmentPlanType === 'DP_CICILAN' && installmentMonths > 1
      ? Math.round(
          Math.max(0, totalNewBookingPrice - minNewDpPrice) /
            (installmentMonths - 1)
        )
      : 0;

  const handleSelectProofImage = async (
    file: File | undefined,
    target: 'initial' | 'payment'
  ) => {
    if (!file) return;
    setErrorMsg(null);
    setIsCompressingProof(true);
    try {
      const compressed = await compressReceiptImage(file);
      if (target === 'initial') {
        setInitialProofImageUrl(compressed);
      } else {
        setPayProofImageUrl(compressed);
      }
    } catch (err) {
      setErrorMsg(
        err instanceof Error ? err.message : 'Gagal memproses foto bukti transfer.'
      );
    } finally {
      setIsCompressingProof(false);
    }
  };

  const handleCreateBooking = async () => {
    setErrorMsg(null);
    setFeedbackMsg(null);
    if (!pickedPackage) {
      setErrorMsg('Pilih paket umroh terlebih dahulu.');
      return;
    }
    if (!pilgrimName.trim()) {
      setErrorMsg('Isi nama lengkap jamaah sesuai KTP/Paspor.');
      return;
    }
    if (pilgrimPhone.trim().length < 8) {
      setErrorMsg('Isi nomor WhatsApp/HP aktif minimal 8 digit.');
      return;
    }

    setIsBusy(true);
    try {
      const hasInitialProof = initialPaymentNote.trim().length >= 3;
      const created = await createUmrahBooking({
        pilgrimName,
        pilgrimEmail: authUser?.email || userProfile.email || '',
        pilgrimPhone,
        selectedPackage: pickedPackage,
        roomType,
        paxCount,
        installmentPlanType,
        installmentTargetCount:
          installmentPlanType === 'FULL' ? 1 : installmentMonths,
        paymentMethod,
        reportedPaymentAmountIdr: hasInitialProof
          ? installmentPlanType === 'FULL'
            ? totalNewBookingPrice
            : minNewDpPrice
          : 0,
        paymentProofNote: initialPaymentNote,
        paymentProofImageUrl: hasInitialProof ? initialProofImageUrl : undefined,
        passportNumber: initialPassportNum,
        passportExpiryLabel: initialPassportExp,
        vaccineTypeNote: initialVaccineNote,
        pilgrimNote,
      });
      setSelectedBookingId(created.id);
      setIsCreatingNewMode(false);
      setInitialProofImageUrl('');
      setActiveTab('payment');
      setFeedbackMsg(
        created.paymentStatus === 'PENDING_VERIFICATION'
          ? `Pemesanan ${created.bookingCode} berhasil dicatat dengan status Menunggu Verifikasi Pembayaran.`
          : `Pemesanan ${created.bookingCode} berhasil dicatat! Lanjutkan konfirmasi DP/pembayaran atau lengkapi berkas paspor & vaksin.`
      );
    } catch (err) {
      setErrorMsg(
        formatUmrahErrorMessage(err, 'Gagal menyimpan pemesanan paket umroh.')
      );
    } finally {
      setIsBusy(false);
    }
  };

  const handleSubmitPaymentProof = async () => {
    if (!activeBooking) return;
    const nominal = Math.max(0, Math.round(Number(payAmountInput) || 0));
    const cleanProof = payProofInput.trim();
    if (nominal <= 0) {
      setErrorMsg('Masukkan nominal pembayaran lebih dari Rp 0.');
      return;
    }
    if (cleanProof.length < 3) {
      setErrorMsg(
        'Masukkan nama pengirim / no. referensi bukti transfer (minimal 3 karakter).'
      );
      return;
    }
    setIsBusy(true);
    setErrorMsg(null);
    setFeedbackMsg(null);
    try {
      await pilgrimSubmitPaymentConfirmation(activeBooking.id, {
        paymentMethod: payMethodInput,
        reportedPaymentAmountIdr: nominal,
        paymentProofNote: cleanProof,
        paymentProofImageUrl: payProofImageUrl,
      });
      setPayProofInput('');
      setPayProofImageUrl('');
      const estSisa = Math.max(0, activeBooking.remainingAmountIdr - nominal);
      setFeedbackMsg(
        `Konfirmasi transfer ${formatIdr(nominal)} dikirim! Status kini "Menunggu Verifikasi" (estimasi sisa tagihan ${estSisa === 0 ? 'Rp 0 / Lunas' : formatIdr(estSisa)} setelah dikonfirmasi Admin).`
      );
    } catch (err) {
      setErrorMsg(
        formatUmrahErrorMessage(err, 'Gagal mengirim konfirmasi bayar.')
      );
    } finally {
      setIsBusy(false);
    }
  };

  const handleSaveDocuments = async () => {
    if (!activeBooking) return;
    setIsBusy(true);
    setErrorMsg(null);
    setFeedbackMsg(null);
    try {
      const nextPassportStatus: UmrahDocItemStatus =
        activeBooking.passportStatus === 'VERIFIED'
          ? 'VERIFIED'
          : docPassportSubmitted || docPassportNum.trim().length >= 5
            ? 'SUBMITTED'
            : 'MISSING';
      const nextVaccineStatus: UmrahDocItemStatus =
        activeBooking.vaccineStatus === 'VERIFIED'
          ? 'VERIFIED'
          : docVaccineSubmitted || docVaccineNote.trim().length >= 3
            ? 'SUBMITTED'
            : 'MISSING';
      const nextKtpStatus: UmrahDocItemStatus =
        activeBooking.ktpKkStatus === 'VERIFIED'
          ? 'VERIFIED'
          : docKtpSubmitted
            ? 'SUBMITTED'
            : 'MISSING';
      const nextPhotoStatus: UmrahDocItemStatus =
        activeBooking.photoStatus === 'VERIFIED'
          ? 'VERIFIED'
          : docPhotoSubmitted
            ? 'SUBMITTED'
            : 'MISSING';

      await pilgrimUpdateDocuments(activeBooking.id, {
        pilgrimPhone: docPhoneInput,
        passportStatus: nextPassportStatus,
        passportNumber: docPassportNum,
        passportExpiryLabel: docPassportExp,
        vaccineStatus: nextVaccineStatus,
        vaccineTypeNote: docVaccineNote,
        ktpKkStatus: nextKtpStatus,
        photoStatus: nextPhotoStatus,
        manasikEquipmentReady: docEquipReady,
        pilgrimNote: docNoteInput,
      });
      setFeedbackMsg(
        'Pembaruan dokumen & kelengkapan syarat berhasil disimpan ke Cloud untuk dicek Admin.'
      );
    } catch (err) {
      setErrorMsg(
        formatUmrahErrorMessage(err, 'Gagal menyimpan pembaruan dokumen.')
      );
    } finally {
      setIsBusy(false);
    }
  };

  const handleCancelBooking = async () => {
    if (!activeBooking || activeBooking.paidAmountIdr > 0) return;
    setIsBusy(true);
    setErrorMsg(null);
    setFeedbackMsg(null);
    try {
      await pilgrimCancelUmrahBooking(
        activeBooking.id,
        'Dibatalkan oleh jamaah sebelum pembayaran terverifikasi.'
      );
      setFeedbackMsg('Pemesanan telah dibatalkan.');
    } catch (err) {
      setErrorMsg(
        formatUmrahErrorMessage(err, 'Gagal membatalkan pemesanan.')
      );
    } finally {
      setIsBusy(false);
    }
  };

  const readiness = activeBooking ? computeUmrahReadiness(activeBooking) : null;

  return (
    <div className="flex flex-col min-h-full bg-[#F4F8F5] dark:bg-[#071510] text-[#0B1F16] dark:text-[#ECFDF5]">
      {/* Sticky Header */}
      <div className="sticky top-0 z-20 flex items-center justify-between gap-2 px-4 py-3 bg-white/95 dark:bg-[#0C1E17]/95 backdrop-blur-md border-b border-[#D8E6DD] dark:border-[#1B3B2E]">
        <div className="flex items-center gap-2 min-w-0">
          <button
            type="button"
            onClick={onBack}
            aria-label="Kembali ke Dashboard"
            className="min-w-[40px] min-h-[40px] rounded-xl flex items-center justify-center text-[#047857] dark:text-[#34D399] hover:bg-[#ECFDF5] dark:hover:bg-[#064E3B]/40 cursor-pointer shrink-0"
          >
            <ArrowLeft className="w-5 h-5" />
          </button>
          <div className="min-w-0">
            <h1 className="text-sm font-bold truncate">
              Paket Umroh &amp; Kesiapan Safar
            </h1>
            <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] truncate">
              Pemesanan, Cicilan, Paspor/Visa/Vaksin &amp; Tiket
            </p>
          </div>
        </div>

        {myBookings.length > 0 && (
          <button
            type="button"
            onClick={() => {
              setIsCreatingNewMode((v) => !v);
              setErrorMsg(null);
              setFeedbackMsg(null);
            }}
            className="min-h-[36px] px-2.5 py-1.5 rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B] text-[#047857] dark:text-[#6EE7B7] text-[11px] font-bold flex items-center gap-1 cursor-pointer shrink-0 whitespace-nowrap"
          >
            {isCreatingNewMode ? (
              <span>Lihat Pesanan Saya</span>
            ) : (
              <>
                <Plus className="w-3.5 h-3.5 shrink-0" />
                <span>Pesan Baru</span>
              </>
            )}
          </button>
        )}
      </div>

      <div className="flex-1 px-4 py-4 space-y-3.5 pb-8">
        {!authUser && (
          <div className="rounded-[18px] bg-[#FFFBEB] dark:bg-[#451A03]/60 border border-[#F59E0B] p-3.5 space-y-2">
            <p className="text-xs font-bold text-[#92400E] dark:text-[#FCD34D]">
              Sinkronisasi Akun Cloud Disarankan
            </p>
            <p className="text-[11px] text-[#78350F] dark:text-[#FDE68A] leading-relaxed">
              Masuk dengan Google agar status pembayaran cicilan, verifikasi visa, dan e-tiket pesawat tersinkronisasi aman di HP Android dan Web.
            </p>
            {onGoogleSignIn && (
              <button
                type="button"
                onClick={onGoogleSignIn}
                className="min-h-[40px] px-3.5 py-2 rounded-xl bg-[#047857] text-white text-xs font-bold cursor-pointer"
              >
                Hubungkan Akun Google
              </button>
            )}
          </div>
        )}

        {feedbackMsg && (
          <div className="rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B]/70 border border-[#10B981] px-3.5 py-2.5 text-xs text-[#065F46] dark:text-[#A7F3D0] flex items-start gap-2">
            <CheckCircle2 className="w-4 h-4 shrink-0 mt-0.5 text-[#047857] dark:text-[#34D399]" />
            <span>{feedbackMsg}</span>
          </div>
        )}

        {errorMsg && (
          <div className="rounded-xl bg-red-50 dark:bg-red-950/50 border border-red-300 dark:border-red-800 px-3.5 py-2.5 text-xs text-red-700 dark:text-red-300 flex items-start gap-2">
            <XCircle className="w-4 h-4 shrink-0 mt-0.5" />
            <span>{errorMsg}</span>
          </div>
        )}

        {/* Booking Switcher if user has >1 booking */}
        {!isCreatingNewMode && myBookings.length > 1 && (
          <div className="flex gap-1.5 overflow-x-auto pb-1">
            {myBookings.map((b) => {
              const isSelected = activeBooking?.id === b.id;
              return (
                <button
                  key={b.id}
                  type="button"
                  onClick={() => setSelectedBookingId(b.id)}
                  className={`px-3 py-1.5 rounded-xl text-[11px] font-bold border whitespace-nowrap cursor-pointer shrink-0 ${
                    isSelected
                      ? 'bg-[#047857] text-white border-[#047857]'
                      : 'bg-white dark:bg-[#0C1E17] text-[#2D4A3D] dark:text-[#D1FAE5] border-[#D8E6DD] dark:border-[#1B3B2E]'
                  }`}
                >
                  {b.bookingCode} · {b.packageCode || UMRAH_PACKAGE_TYPE_LABELS[b.packageType]}
                </button>
              );
            })}
          </div>
        )}

        {/* MODE 1: VIEW ACTIVE BOOKING (4-STAGE FLOW TRACKER) */}
        {activeBooking && readiness ? (
          <>
            {/* Summary Header Card */}
            <div className="rounded-[20px] bg-gradient-to-br from-[#064E3B] to-[#042318] text-white p-4 space-y-3 border border-[#10B981]/30">
              <div className="flex items-start justify-between gap-2">
                <div className="min-w-0">
                  <p className="text-[11px] font-semibold text-[#A7F3D0] tabular-nums">
                    {activeBooking.bookingCode} ·{' '}
                    {UMRAH_PACKAGE_TYPE_LABELS[activeBooking.packageType]}
                  </p>
                  <h2 className="text-base font-bold leading-snug mt-0.5">
                    {activeBooking.packageTitle}
                  </h2>
                  <p className="text-[11px] text-[#D1FAE5]/90 mt-0.5">
                    {UMRAH_ROOM_TYPE_LABELS[activeBooking.roomType]} ·{' '}
                    {activeBooking.paxCount} Jamaah
                  </p>
                </div>
                <span
                  className={`px-2.5 py-1 rounded-lg text-[10px] font-bold shrink-0 ${
                    activeBooking.paymentStatus === 'PAID_FULL'
                      ? 'bg-[#10B981]/25 text-[#A7F3D0]'
                      : activeBooking.paymentStatus === 'PENDING_VERIFICATION'
                        ? 'bg-sky-400/25 text-sky-100 border border-sky-300/40'
                        : 'bg-white/15 text-[#FCD34D]'
                  }`}
                >
                  {UMRAH_PAYMENT_STATUS_META[activeBooking.paymentStatus].shortLabel}
                </span>
              </div>

              <div className="rounded-xl bg-black/20 px-3 py-2.5 grid grid-cols-2 gap-2.5 text-[11px]">
                <div>
                  <p className="text-[#A7F3D0]/80">Sisa Cicilan / Tagihan</p>
                  {readiness.isPaymentSettled ? (
                    <p className="text-sm font-extrabold tabular-nums text-[#6EE7B7]">
                      Rp 0 (Lunas)
                    </p>
                  ) : readiness.hasPendingPaymentProof ? (
                    <>
                      <p className="text-sm font-extrabold tabular-nums text-[#7DD3FC]">
                        {readiness.estimatedRemainingAfterPendingIdr === 0
                          ? 'Rp 0 (Est. Lunas)'
                          : `Est. ${formatIdr(readiness.estimatedRemainingAfterPendingIdr)}`}
                      </p>
                      <p className="text-[10px] text-[#D1FAE5]/75 tabular-nums">
                        Terverifikasi: {formatIdr(activeBooking.remainingAmountIdr)}
                      </p>
                    </>
                  ) : (
                    <p className="text-sm font-extrabold tabular-nums text-[#FDE68A]">
                      {formatIdr(activeBooking.remainingAmountIdr)}
                    </p>
                  )}
                </div>
                <div>
                  <p className="text-[#A7F3D0]/80">Jadwal &amp; Tiket</p>
                  <p className="text-xs font-bold truncate">
                    {activeBooking.departureDateLabel || 'Jadwal Menyusul'}
                  </p>
                  <p className="text-[10px] text-[#6EE7B7] truncate">
                    {UMRAH_TICKET_STATUS_LABELS[activeBooking.ticketStatus]}
                  </p>
                </div>
              </div>

              <div className="flex items-center justify-between text-[11px] text-[#D1FAE5]">
                <span>{UMRAH_BOOKING_STATUS_LABELS[activeBooking.bookingStatus]}</span>
                <span className="font-bold tabular-nums">
                  Syarat {readiness.docsReadyCount}/{readiness.docsTotalCount} Siap
                </span>
              </div>
            </div>

            {/* 4-Stage Navigation Tabs */}
            <div className="grid grid-cols-4 gap-1 p-1 rounded-2xl bg-[#E6EFE9] dark:bg-[#091812]">
              {(
                [
                  { id: 'overview', label: 'Paket', icon: Luggage },
                  { id: 'payment', label: 'Bayar', icon: CreditCard },
                  { id: 'documents', label: 'Syarat', icon: FileCheck2 },
                  { id: 'schedule', label: 'Tiket', icon: Plane },
                ] as const
              ).map((tab) => {
                const Icon = tab.icon;
                const active = activeTab === tab.id;
                return (
                  <button
                    key={tab.id}
                    type="button"
                    onClick={() => setActiveTab(tab.id)}
                    className={`min-h-[42px] px-1.5 py-2 rounded-xl text-[11px] font-bold flex flex-col items-center justify-center gap-0.5 cursor-pointer transition-all ${
                      active
                        ? 'bg-white dark:bg-[#0C1E17] text-[#047857] dark:text-[#6EE7B7] shadow-xs'
                        : 'text-[#4D6659] dark:text-[#9CC2AE]'
                    }`}
                  >
                    <Icon className="w-3.5 h-3.5 shrink-0" />
                    <span>{tab.label}</span>
                  </button>
                );
              })}
            </div>

            {/* TAB 1: OVERVIEW PAKET */}
            {activeTab === 'overview' && (
              <div className="space-y-3">
                <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-2.5 text-xs">
                  <h3 className="font-bold text-sm">Detail Pemesanan Paket</h3>
                  <div className="grid grid-cols-2 gap-y-2 gap-x-3">
                    <div>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        Nama Jamaah
                      </p>
                      <p className="font-semibold">{activeBooking.pilgrimName}</p>
                    </div>
                    <div>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        No. HP / WA
                      </p>
                      <p className="font-semibold tabular-nums">
                        {activeBooking.pilgrimPhone || '-'}
                      </p>
                    </div>
                    <div>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        Jenis Paket
                      </p>
                      <p className="font-semibold">
                        {UMRAH_PACKAGE_TYPE_LABELS[activeBooking.packageType]}
                      </p>
                    </div>
                    <div>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        Tipe Kamar &amp; Jamaah
                      </p>
                      <p className="font-semibold">
                        {activeBooking.roomType} · {activeBooking.paxCount} org
                      </p>
                    </div>
                    <div>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        Skema Bayar
                      </p>
                      <p className="font-semibold">
                        {activeBooking.installmentPlanType === 'FULL'
                          ? 'Bayar Lunas'
                          : `DP + Cicilan (${activeBooking.paidInstallmentCount}/${activeBooking.installmentTargetCount}x)`}
                      </p>
                    </div>
                    <div>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        Total Biaya
                      </p>
                      <p className="font-bold tabular-nums text-[#047857] dark:text-[#6EE7B7]">
                        {formatIdr(activeBooking.totalPriceIdr)}
                      </p>
                    </div>
                  </div>

                  {activeBooking.adminNotes && (
                    <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-2.5 text-[11px]">
                      <p className="font-bold text-[#047857] dark:text-[#6EE7B7]">
                        Catatan Biro / Admin:
                      </p>
                      <p className="mt-0.5">{activeBooking.adminNotes}</p>
                    </div>
                  )}
                </div>

                {activeBooking.paidAmountIdr === 0 &&
                  (activeBooking.bookingStatus === 'BOOKED' ||
                    activeBooking.bookingStatus === 'WAITING_DOCS') && (
                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={handleCancelBooking}
                      className="w-full min-h-[44px] px-4 py-2.5 rounded-xl border border-red-300 dark:border-red-800 text-red-700 dark:text-red-300 text-xs font-bold hover:bg-red-50 dark:hover:bg-red-950/40 cursor-pointer disabled:opacity-50"
                    >
                      Batalkan Pemesanan (Belum Ada Pembayaran)
                    </button>
                  )}
              </div>
            )}

            {/* TAB 2: PEMBAYARAN & SISA CICILAN */}
            {activeTab === 'payment' && (
              <div className="space-y-3">
                <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3">
                  <div className="flex items-center justify-between gap-2">
                    <div className="flex items-center gap-2">
                      <Receipt className="w-4 h-4 text-[#047857] dark:text-[#34D399]" />
                      <h3 className="text-sm font-bold">
                        Status Pembayaran &amp; Cicilan
                      </h3>
                    </div>
                    <span
                      className={`text-[11px] font-bold tabular-nums ${
                        readiness.hasPendingPaymentProof
                          ? 'text-sky-700 dark:text-sky-300'
                          : 'text-[#B45309] dark:text-[#FCD34D]'
                      }`}
                    >
                      {readiness.hasPendingPaymentProof
                        ? `${readiness.paymentProgressPercent}% Sah · Est. ${readiness.projectedPaymentPercent}%`
                        : `${readiness.paymentProgressPercent}% Terbayar`}
                    </span>
                  </div>

                  <div className="h-2.5 w-full rounded-full bg-[#E6EFE9] dark:bg-[#091812] overflow-hidden flex">
                    <div
                      className="h-full bg-[#047857] dark:bg-[#10B981] transition-all"
                      style={{ width: `${readiness.paymentProgressPercent}%` }}
                    />
                    {readiness.hasPendingPaymentProof && (
                      <div
                        className="h-full bg-sky-400 dark:bg-sky-500 transition-all"
                        style={{
                          width: `${Math.max(
                            0,
                            readiness.projectedPaymentPercent -
                              readiness.paymentProgressPercent
                          )}%`,
                        }}
                      />
                    )}
                  </div>

                  <div className="grid grid-cols-2 gap-2.5 text-xs">
                    <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] p-2.5">
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        Total Paket
                      </p>
                      <p className="font-bold tabular-nums mt-0.5">
                        {formatIdr(activeBooking.totalPriceIdr)}
                      </p>
                    </div>
                    <div className="rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B]/45 p-2.5">
                      <p className="text-[11px] text-[#047857] dark:text-[#6EE7B7]">
                        Sudah Terbayar (Sah)
                      </p>
                      <p className="font-bold tabular-nums text-[#047857] dark:text-[#6EE7B7] mt-0.5">
                        {formatIdr(activeBooking.paidAmountIdr)}
                      </p>
                      {readiness.hasPendingPaymentProof && (
                        <p className="text-[10px] font-semibold tabular-nums text-sky-700 dark:text-sky-300 mt-0.5">
                          + {formatIdr(readiness.pendingPaymentAmountIdr)} menunggu cek
                        </p>
                      )}
                    </div>
                    <div className="rounded-xl bg-[#FFFBEB] dark:bg-[#451A03]/50 p-2.5">
                      <p className="text-[11px] text-[#B45309] dark:text-[#FCD34D]">
                        {readiness.hasPendingPaymentProof
                          ? 'Estimasi Sisa Tagihan'
                          : 'Sisa Cicilan'}
                      </p>
                      <p className="font-extrabold tabular-nums text-[#B45309] dark:text-[#FCD34D] mt-0.5">
                        {readiness.hasPendingPaymentProof
                          ? readiness.estimatedRemainingAfterPendingIdr === 0
                            ? 'Rp 0 (Est. Lunas)'
                            : formatIdr(readiness.estimatedRemainingAfterPendingIdr)
                          : formatIdr(activeBooking.remainingAmountIdr)}
                      </p>
                      {readiness.hasPendingPaymentProof && (
                        <p className="text-[10px] text-[#92400E] dark:text-[#FDE68A]/80 tabular-nums mt-0.5">
                          Terverifikasi: {formatIdr(activeBooking.remainingAmountIdr)}
                        </p>
                      )}
                    </div>
                    <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] p-2.5">
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        Status &amp; Termin
                      </p>
                      <p className="font-bold tabular-nums mt-0.5">
                        {UMRAH_PAYMENT_STATUS_META[activeBooking.paymentStatus].shortLabel}
                      </p>
                      <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] tabular-nums">
                        {activeBooking.paidInstallmentCount}/
                        {activeBooking.installmentTargetCount}x ·{' '}
                        {activeBooking.nextDueDateLabel || 'Sesuai jadwal'}
                      </p>
                    </div>
                  </div>

                  {activeBooking.paymentVerifiedNote && (
                    <div className="rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B]/40 border border-[#A7F3D0] dark:border-[#059669] p-2.5 text-[11px] text-[#065F46] dark:text-[#A7F3D0]">
                      <span className="font-bold">Catatan Verifikasi Admin: </span>
                      {activeBooking.paymentVerifiedNote}
                    </div>
                  )}

                  {activeBooking.paymentProofNote && (
                    <div className="rounded-xl bg-sky-50 dark:bg-sky-950/40 border border-sky-200 dark:border-sky-800 p-2.5 text-[11px] text-sky-900 dark:text-sky-200 space-y-1.5">
                      <p className="font-bold">
                        Menunggu Verifikasi Admin:{' '}
                        {formatIdr(activeBooking.reportedPaymentAmountIdr)}
                      </p>
                      <p>
                        {activeBooking.paymentMethod || '-'} · Ref:{' '}
                        {activeBooking.paymentProofNote}
                      </p>
                      {activeBooking.paymentProofImageUrl && (
                        <button
                          type="button"
                          onClick={() =>
                            setPreviewReceiptUrl(
                              activeBooking.paymentProofImageUrl || null
                            )
                          }
                          className="inline-flex items-center gap-2 rounded-lg bg-white/80 dark:bg-[#091812] border border-sky-200 dark:border-sky-700 p-1.5 pr-2.5 cursor-pointer hover:border-sky-500"
                        >
                          <img
                            src={activeBooking.paymentProofImageUrl}
                            alt="Foto bukti transfer umroh"
                            className="w-10 h-10 rounded object-cover shrink-0"
                          />
                          <span className="text-[10px] font-bold text-sky-800 dark:text-sky-200 flex items-center gap-1">
                            <ImageIcon className="w-3.5 h-3.5" />
                            Lihat Foto Struk Transfer
                          </span>
                        </button>
                      )}
                      <p className="text-[10px] opacity-85">
                        Nominal terverifikasi dan sisa cicilan resmi akan diperbarui otomatis setelah mutasi dicek Admin.
                      </p>
                    </div>
                  )}
                </div>

                {/* Submit DP / Installment Form */}
                {!readiness.isPaymentSettled &&
                  activeBooking.bookingStatus !== 'CANCELED' && (
                    <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3">
                      <h4 className="text-xs font-bold">
                        Kirim Konfirmasi Bayar DP / Cicilan
                      </h4>
                      <div className="space-y-1">
                        <label className="block text-[11px] font-semibold">
                          Metode Pembayaran
                        </label>
                        <select
                          value={payMethodInput}
                          onChange={(e) => setPayMethodInput(e.target.value)}
                          className="w-full min-h-[42px] px-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                        >
                          {PAYMENT_METHODS.map((m) => (
                            <option key={m} value={m}>
                              {m}
                            </option>
                          ))}
                        </select>
                      </div>

                      <div className="space-y-1">
                        <label className="block text-[11px] font-semibold">
                          Nominal Transfer (Rp)
                        </label>
                        <input
                          type="number"
                          min={0}
                          value={payAmountInput}
                          onChange={(e) => setPayAmountInput(e.target.value)}
                          className="w-full min-h-[42px] px-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs font-semibold tabular-nums outline-none focus:border-[#047857]"
                        />
                      </div>

                      <div className="space-y-1">
                        <label className="block text-[11px] font-semibold">
                          Nama Pengirim / No. Referensi Bukti Transfer
                        </label>
                        <input
                          type="text"
                          maxLength={240}
                          value={payProofInput}
                          onChange={(e) => setPayProofInput(e.target.value)}
                          placeholder="Contoh: Transfer BSI a.n. Ahmad Firdaus, Ref 882910"
                          className="w-full min-h-[42px] px-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                        />
                      </div>

                      <div className="space-y-1.5">
                        <label className="block text-[11px] font-semibold">
                          Foto Struk / Bukti Transfer (Opsional, Kompres Otomatis)
                        </label>
                        <div className="flex items-center gap-2">
                          <label className="flex-1 min-h-[40px] px-3 py-2 rounded-xl border border-dashed border-[#047857]/50 bg-[#ECFDF5]/60 dark:bg-[#064E3B]/30 text-[#047857] dark:text-[#6EE7B7] text-xs font-bold flex items-center justify-center gap-2 cursor-pointer hover:bg-[#ECFDF5]">
                            <Camera className="w-4 h-4 shrink-0" />
                            <span>
                              {isCompressingProof
                                ? 'Mengompres foto...'
                                : payProofImageUrl
                                  ? 'Ganti Foto Struk'
                                  : 'Unggah Foto Struk Transfer'}
                            </span>
                            <input
                              type="file"
                              accept="image/*"
                              disabled={isCompressingProof || isBusy}
                              onChange={(e) => {
                                const file = e.target.files?.[0];
                                e.target.value = '';
                                void handleSelectProofImage(file, 'payment');
                              }}
                              className="sr-only"
                            />
                          </label>
                          {payProofImageUrl && (
                            <button
                              type="button"
                              onClick={() => setPayProofImageUrl('')}
                              aria-label="Hapus foto struk"
                              className="min-h-[40px] px-3 rounded-xl border border-red-300 dark:border-red-800 text-red-600 dark:text-red-300 text-xs font-bold cursor-pointer"
                            >
                              Hapus
                            </button>
                          )}
                        </div>
                        {payProofImageUrl && (
                          <button
                            type="button"
                            onClick={() => setPreviewReceiptUrl(payProofImageUrl)}
                            className="inline-flex items-center gap-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-1.5 pr-3 text-[11px] font-semibold cursor-pointer"
                          >
                            <img
                              src={payProofImageUrl}
                              alt="Pratinjau struk transfer"
                              className="w-11 h-11 rounded-lg object-cover shrink-0"
                            />
                            <span>Foto struk siap dikirim (ketuk perbesar)</span>
                          </button>
                        )}
                      </div>

                      <button
                        type="button"
                        disabled={isBusy || isCompressingProof}
                        onClick={handleSubmitPaymentProof}
                        className="w-full min-h-[44px] px-4 py-2.5 rounded-xl bg-[#047857] hover:bg-[#065F46] disabled:opacity-50 text-white text-xs font-bold cursor-pointer transition-colors"
                      >
                        {isBusy
                          ? 'Mengirim...'
                          : 'Kirim Konfirmasi Pembayaran ke Admin'}
                      </button>
                    </div>
                  )}
              </div>
            )}

            {/* TAB 3: DOKUMEN & SYARAT (PASPOR, VISA, VAKSIN, KTP/KK, FOTO) */}
            {activeTab === 'documents' && (
              <div className="space-y-3">
                <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-2.5">
                  <div className="flex items-center justify-between gap-2">
                    <h3 className="text-sm font-bold">
                      Checklist Syarat &amp; Dokumen Umroh
                    </h3>
                    <span className="text-[11px] font-bold text-[#047857] dark:text-[#6EE7B7] tabular-nums">
                      {readiness.docsReadyCount}/{readiness.docsTotalCount} Siap
                    </span>
                  </div>

                  {/* 1. Paspor */}
                  <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3 flex items-center justify-between gap-2">
                    <div className="min-w-0">
                      <p className="text-xs font-bold">1. Paspor (Min. berlaku 7 bln)</p>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] tabular-nums">
                        {activeBooking.passportNumber
                          ? `No: ${activeBooking.passportNumber}${activeBooking.passportExpiryLabel ? ` · Exp ${activeBooking.passportExpiryLabel}` : ''}`
                          : 'Nomor paspor belum diisi'}
                      </p>
                    </div>
                    <span
                      className={`px-2 py-1 rounded-lg text-[10px] font-bold shrink-0 ${docStatusTone(activeBooking.passportStatus)}`}
                    >
                      {UMRAH_DOC_STATUS_LABELS[activeBooking.passportStatus]}
                    </span>
                  </div>

                  {/* 2. Visa Umroh */}
                  <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3 flex items-center justify-between gap-2">
                    <div className="min-w-0">
                      <p className="text-xs font-bold">2. Visa Umroh (Muassasah / Tasreh)</p>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] tabular-nums">
                        {activeBooking.visaNumber
                          ? `No. Visa: ${activeBooking.visaNumber}`
                          : 'Diproses biro setelah paspor & DP terverifikasi'}
                      </p>
                    </div>
                    <span
                      className={`px-2 py-1 rounded-lg text-[10px] font-bold shrink-0 ${
                        activeBooking.visaStatus === 'ISSUED'
                          ? 'bg-[#ECFDF5] dark:bg-[#064E3B] text-[#047857] dark:text-[#6EE7B7]'
                          : activeBooking.visaStatus === 'PROCESSING'
                            ? 'bg-sky-50 dark:bg-sky-950/60 text-sky-700 dark:text-sky-300'
                            : activeBooking.visaStatus === 'REJECTED'
                              ? 'bg-red-50 dark:bg-red-950/60 text-red-700 dark:text-red-300'
                              : 'bg-[#FFFBEB] dark:bg-[#451A03]/60 text-[#B45309] dark:text-[#FCD34D]'
                      }`}
                    >
                      {UMRAH_VISA_STATUS_LABELS[activeBooking.visaStatus]}
                    </span>
                  </div>

                  {/* 3. Vaksin Meningitis & Polio */}
                  <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3 flex items-center justify-between gap-2">
                    <div className="min-w-0">
                      <p className="text-xs font-bold">3. Vaksin Meningitis (ICV) &amp; Polio</p>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        {activeBooking.vaccineTypeNote || 'Belum mencatat sertifikat vaksin'}
                      </p>
                    </div>
                    <span
                      className={`px-2 py-1 rounded-lg text-[10px] font-bold shrink-0 ${docStatusTone(activeBooking.vaccineStatus)}`}
                    >
                      {UMRAH_DOC_STATUS_LABELS[activeBooking.vaccineStatus]}
                    </span>
                  </div>

                  {/* 4. KTP / KK / Buku Nikah */}
                  <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3 flex items-center justify-between gap-2">
                    <div className="min-w-0">
                      <p className="text-xs font-bold">4. KTP, KK &amp; Buku Nikah/Akte</p>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        Dokumen identitas &amp; keterangan mahram
                      </p>
                    </div>
                    <span
                      className={`px-2 py-1 rounded-lg text-[10px] font-bold shrink-0 ${docStatusTone(activeBooking.ktpKkStatus)}`}
                    >
                      {UMRAH_DOC_STATUS_LABELS[activeBooking.ktpKkStatus]}
                    </span>
                  </div>

                  {/* 5. Pas Foto & Perlengkapan */}
                  <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3 flex items-center justify-between gap-2">
                    <div className="min-w-0">
                      <p className="text-xs font-bold">5. Pas Foto Latar Putih (4x6)</p>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        Wajah tampak 80% untuk berkas visa &amp; ID card
                      </p>
                    </div>
                    <span
                      className={`px-2 py-1 rounded-lg text-[10px] font-bold shrink-0 ${docStatusTone(activeBooking.photoStatus)}`}
                    >
                      {UMRAH_DOC_STATUS_LABELS[activeBooking.photoStatus]}
                    </span>
                  </div>

                  <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3 flex items-center justify-between gap-2">
                    <div className="min-w-0">
                      <p className="text-xs font-bold">6. Perlengkapan &amp; Koper Umroh</p>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        Koper, kain ihram/mukena, ID card &amp; buku doa
                      </p>
                    </div>
                    <span
                      className={`px-2 py-1 rounded-lg text-[10px] font-bold shrink-0 ${
                        activeBooking.manasikEquipmentReady
                          ? 'bg-[#ECFDF5] dark:bg-[#064E3B] text-[#047857] dark:text-[#6EE7B7]'
                          : 'bg-[#FFFBEB] dark:bg-[#451A03]/60 text-[#B45309] dark:text-[#FCD34D]'
                      }`}
                    >
                      {activeBooking.manasikEquipmentReady ? 'Sudah Diterima' : 'Belum Diambil'}
                    </span>
                  </div>

                  {activeBooking.documentAdminNote && (
                    <div className="rounded-xl bg-[#FFFBEB] dark:bg-[#451A03]/50 border border-[#F59E0B] p-2.5 text-[11px] text-[#92400E] dark:text-[#FCD34D]">
                      <span className="font-bold">Catatan Pemeriksaan Berkas: </span>
                      {activeBooking.documentAdminNote}
                    </div>
                  )}
                </div>

                {/* Form Lengkapi Berkas oleh Jamaah */}
                {activeBooking.bookingStatus !== 'CANCELED' && (
                  <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3">
                    <h4 className="text-xs font-bold">
                      Perbarui Data Paspor, Vaksin &amp; Kelengkapan Anda
                    </h4>

                    <div className="grid grid-cols-2 gap-2.5">
                      <div className="space-y-1">
                        <label className="block text-[11px] font-semibold">
                          Nomor Paspor
                        </label>
                        <input
                          type="text"
                          maxLength={32}
                          value={docPassportNum}
                          onChange={(e) => setDocPassportNum(e.target.value)}
                          placeholder="Contoh: C1234567"
                          className="w-full min-h-[40px] px-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                        />
                      </div>
                      <div className="space-y-1">
                        <label className="block text-[11px] font-semibold">
                          Masa Berlaku Paspor
                        </label>
                        <input
                          type="text"
                          maxLength={32}
                          value={docPassportExp}
                          onChange={(e) => setDocPassportExp(e.target.value)}
                          placeholder="Contoh: 12 Agu 2030"
                          className="w-full min-h-[40px] px-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                        />
                      </div>
                    </div>

                    <div className="space-y-1">
                      <label className="block text-[11px] font-semibold">
                        Catatan Vaksin Meningitis / Polio
                      </label>
                      <input
                        type="text"
                        maxLength={80}
                        value={docVaccineNote}
                        onChange={(e) => setDocVaccineNote(e.target.value)}
                        placeholder="Contoh: Buku Kuning ICV Klinik Sehat 14 Sep 2026"
                        className="w-full min-h-[40px] px-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                      />
                    </div>

                    <div className="space-y-1">
                      <label className="block text-[11px] font-semibold">
                        Nomor HP / WhatsApp Aktif
                      </label>
                      <input
                        type="tel"
                        maxLength={32}
                        value={docPhoneInput}
                        onChange={(e) => setDocPhoneInput(e.target.value)}
                        className="w-full min-h-[40px] px-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                      />
                    </div>

                    <div className="space-y-2 pt-1 text-xs">
                      <label className="flex items-center justify-between gap-2 cursor-pointer">
                        <span>Foto / fisik paspor sudah diserahkan ke biro</span>
                        <input
                          type="checkbox"
                          checked={docPassportSubmitted}
                          onChange={(e) => setDocPassportSubmitted(e.target.checked)}
                          className="w-4 h-4 accent-[#047857]"
                        />
                      </label>
                      <label className="flex items-center justify-between gap-2 cursor-pointer">
                        <span>Sertifikat / Buku Kuning Vaksin sudah diserahkan</span>
                        <input
                          type="checkbox"
                          checked={docVaccineSubmitted}
                          onChange={(e) => setDocVaccineSubmitted(e.target.checked)}
                          className="w-4 h-4 accent-[#047857]"
                        />
                      </label>
                      <label className="flex items-center justify-between gap-2 cursor-pointer">
                        <span>KTP, KK &amp; dokumen mahram sudah diserahkan</span>
                        <input
                          type="checkbox"
                          checked={docKtpSubmitted}
                          onChange={(e) => setDocKtpSubmitted(e.target.checked)}
                          className="w-4 h-4 accent-[#047857]"
                        />
                      </label>
                      <label className="flex items-center justify-between gap-2 cursor-pointer">
                        <span>Pas foto 4x6 latar putih sudah diserahkan</span>
                        <input
                          type="checkbox"
                          checked={docPhotoSubmitted}
                          onChange={(e) => setDocPhotoSubmitted(e.target.checked)}
                          className="w-4 h-4 accent-[#047857]"
                        />
                      </label>
                      <label className="flex items-center justify-between gap-2 cursor-pointer">
                        <span>Koper &amp; perlengkapan umroh sudah diterima</span>
                        <input
                          type="checkbox"
                          checked={docEquipReady}
                          onChange={(e) => setDocEquipReady(e.target.checked)}
                          className="w-4 h-4 accent-[#047857]"
                        />
                      </label>
                    </div>

                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={handleSaveDocuments}
                      className="w-full min-h-[44px] px-4 py-2.5 rounded-xl bg-[#047857] hover:bg-[#065F46] disabled:opacity-50 text-white text-xs font-bold cursor-pointer transition-colors"
                    >
                      {isBusy ? 'Menyimpan...' : 'Simpan Pembaruan Dokumen'}
                    </button>
                  </div>
                )}
              </div>
            )}

            {/* TAB 4: JADWAL KEBERANGKATAN & E-TIKET PESAWAT */}
            {activeTab === 'schedule' && (
              <div className="space-y-3">
                {/* Tiket Pesawat Card */}
                <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3">
                  <div className="flex items-center justify-between gap-2">
                    <div className="flex items-center gap-2">
                      <Ticket className="w-4 h-4 text-[#B45309] dark:text-[#FCD34D]" />
                      <h3 className="text-sm font-bold">Status Tiket Pesawat</h3>
                    </div>
                    <span
                      className={`px-2.5 py-1 rounded-lg text-[10px] font-bold ${
                        activeBooking.ticketStatus === 'ISSUED'
                          ? 'bg-[#ECFDF5] dark:bg-[#064E3B] text-[#047857] dark:text-[#6EE7B7]'
                          : activeBooking.ticketStatus === 'BOOKED_PNR'
                            ? 'bg-sky-50 dark:bg-sky-950/60 text-sky-700 dark:text-sky-300'
                            : 'bg-[#FFFBEB] dark:bg-[#451A03]/60 text-[#B45309] dark:text-[#FCD34D]'
                      }`}
                    >
                      {UMRAH_TICKET_STATUS_LABELS[activeBooking.ticketStatus]}
                    </span>
                  </div>

                  <div className="grid grid-cols-2 gap-2.5 text-xs">
                    <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] p-2.5">
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        Maskapai
                      </p>
                      <p className="font-bold mt-0.5">
                        {activeBooking.airlineName || '-'}
                      </p>
                    </div>
                    <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] p-2.5">
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        Kode Booking (PNR)
                      </p>
                      <p className="font-extrabold font-mono mt-0.5">
                        {activeBooking.bookingPnrCode || 'Menunggu Issued'}
                      </p>
                    </div>
                    <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] p-2.5">
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        Penerbangan Pergi / Pulang
                      </p>
                      <p className="font-bold tabular-nums mt-0.5">
                        {activeBooking.flightNumberOut || '-'} /{' '}
                        {activeBooking.flightNumberReturn || '-'}
                      </p>
                    </div>
                    <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] p-2.5">
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        No. E-Tiket &amp; Kursi
                      </p>
                      <p className="font-bold font-mono tabular-nums mt-0.5">
                        {activeBooking.ticketNumber || 'Belum terbit'}
                        {activeBooking.seatNumber
                          ? ` · Seat ${activeBooking.seatNumber}`
                          : ''}
                      </p>
                    </div>
                  </div>
                </div>

                {/* Jadwal Keberangkatan & Hotel */}
                <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3 text-xs">
                  <div className="flex items-center gap-2">
                    <Calendar className="w-4 h-4 text-[#047857] dark:text-[#34D399]" />
                    <h3 className="text-sm font-bold">
                      Jadwal Keberangkatan &amp; Akomodasi
                    </h3>
                  </div>

                  <div className="space-y-2">
                    <div className="flex justify-between gap-2">
                      <span className="text-[#4D6659] dark:text-[#9CC2AE]">
                        Kloter / Grup
                      </span>
                      <span className="font-bold">
                        {activeBooking.kloterCode || 'Menunggu Penetapan'}
                      </span>
                    </div>
                    <div className="flex justify-between gap-2">
                      <span className="text-[#4D6659] dark:text-[#9CC2AE]">
                        Berangkat – Pulang
                      </span>
                      <span className="font-bold tabular-nums">
                        {activeBooking.departureDateLabel || '-'} s/d{' '}
                        {activeBooking.returnDateLabel || '-'}
                      </span>
                    </div>
                    <div className="flex justify-between gap-2">
                      <span className="text-[#4D6659] dark:text-[#9CC2AE]">
                        Titik Kumpul Bandara
                      </span>
                      <span className="font-semibold text-right">
                        {activeBooking.gatheringTimeLabel || '-'}
                        {activeBooking.departureAirport
                          ? ` (${activeBooking.departureAirport})`
                          : ''}
                      </span>
                    </div>
                    <div className="flex justify-between gap-2">
                      <span className="text-[#4D6659] dark:text-[#9CC2AE]">
                        Hotel Makkah
                      </span>
                      <span className="font-semibold text-right">
                        {activeBooking.hotelMakkah || '-'}
                      </span>
                    </div>
                    <div className="flex justify-between gap-2">
                      <span className="text-[#4D6659] dark:text-[#9CC2AE]">
                        Hotel Madinah
                      </span>
                      <span className="font-semibold text-right">
                        {activeBooking.hotelMadinah || '-'}
                      </span>
                    </div>
                    <div className="flex justify-between gap-2">
                      <span className="text-[#4D6659] dark:text-[#9CC2AE]">
                        Pembimbing / Mutawwif
                      </span>
                      <span className="font-semibold text-right">
                        {activeBooking.mutawwifName || '-'}
                      </span>
                    </div>
                  </div>

                  {activeBooking.linkedRoomId && onJoinLinkedRoom && (
                    <button
                      type="button"
                      onClick={() => onJoinLinkedRoom(activeBooking.linkedRoomId)}
                      className="w-full min-h-[44px] px-4 py-2.5 rounded-xl bg-[#B45309] hover:bg-[#92400E] text-white text-xs font-bold flex items-center justify-center gap-2 cursor-pointer"
                    >
                      <Users className="w-4 h-4" />
                      <span>
                        Gabung Room GPS Rombongan ({activeBooking.linkedRoomId})
                      </span>
                    </button>
                  )}
                </div>
              </div>
            )}
          </>
        ) : (
          /* MODE 2: NEW PACKAGE SELECTION & BOOKING WIZARD */
          <div className="space-y-4">
            <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3.5 flex items-start gap-2.5">
              <Info className="w-4 h-4 text-[#047857] dark:text-[#34D399] shrink-0 mt-0.5" />
              <p className="text-[11px] text-[#2D4A3D] dark:text-[#D1FAE5] leading-relaxed">
                Pilih jenis paket umroh dan tipe kamar di bawah ini. Anda dapat memilih pembayaran lunas atau DP dengan cicilan, lalu memantau verifikasi paspor, vaksin, visa, dan penerbitan tiket langsung dari dashboard.
              </p>
            </div>

            {/* Filter Jenis Paket */}
            <div className="flex gap-1.5 overflow-x-auto pb-1">
              {PACKAGE_FILTER_TABS.map((f) => {
                const active = packageFilter === f.id;
                return (
                  <button
                    key={f.id}
                    type="button"
                    onClick={() => setPackageFilter(f.id)}
                    className={`min-h-[36px] px-3 py-1.5 rounded-xl text-xs font-bold whitespace-nowrap shrink-0 cursor-pointer transition-colors ${
                      active
                        ? 'bg-[#047857] text-white'
                        : 'bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] text-[#2D4A3D] dark:text-[#D1FAE5]'
                    }`}
                  >
                    {f.label}
                  </button>
                );
              })}
            </div>

            {/* Selectable Package Cards */}
            <div className="space-y-2.5">
              {catalogPackages.map((pkg) => {
                const isSelected = pickedPackage?.id === pkg.id;
                return (
                  <button
                    key={pkg.id}
                    type="button"
                    onClick={() => {
                      setPickedPackageId(pkg.id);
                      if (installmentMonths > Math.max(2, pkg.installmentMonthsMax)) {
                        setInstallmentMonths(Math.max(2, pkg.installmentMonthsMax));
                      }
                    }}
                    className={`w-full text-left rounded-[18px] p-3.5 border transition-all cursor-pointer space-y-2 ${
                      isSelected
                        ? 'bg-[#ECFDF5] dark:bg-[#064E3B]/55 border-[#047857] dark:border-[#34D399] shadow-xs'
                        : 'bg-white dark:bg-[#0C1E17] border-[#D8E6DD] dark:border-[#1B3B2E]'
                    }`}
                  >
                    <div className="flex items-start justify-between gap-2">
                      <div className="min-w-0">
                        <p className="text-[10px] font-bold text-[#B45309] dark:text-[#FCD34D] uppercase">
                          {UMRAH_PACKAGE_TYPE_LABELS[pkg.packageType]} ·{' '}
                          {pkg.durationDays} Hari
                        </p>
                        <h3 className="text-sm font-bold leading-snug">
                          {pkg.title}
                        </h3>
                      </div>
                      <span className="text-xs font-extrabold tabular-nums text-[#047857] dark:text-[#6EE7B7] shrink-0">
                        {formatIdr(pkg.priceQuadIdr)}
                      </span>
                    </div>

                    <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] truncate">
                      {pkg.airlineName} · Berangkat {pkg.departureDateLabel || pkg.departureCity} · Sisa {pkg.quotaRemaining} seat
                    </p>

                    <div className="flex items-center gap-2 text-[10px] text-[#2D4A3D] dark:text-[#D1FAE5]">
                      <Building2 className="w-3.5 h-3.5 text-[#047857] shrink-0" />
                      <span className="truncate">{pkg.hotelMakkah}</span>
                    </div>
                  </button>
                );
              })}
            </div>

            {/* Booking Form */}
            {pickedPackage && (
              <div className="rounded-[20px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3.5">
                <div className="flex items-center justify-between gap-2">
                  <h3 className="text-sm font-bold">
                    Formulir Pemesanan: {pickedPackage.code}
                  </h3>
                  <BadgeCheck className="w-4 h-4 text-[#047857] dark:text-[#34D399]" />
                </div>

                {/* Room Type & Pax */}
                <div className="space-y-1.5">
                  <label className="block text-[11px] font-semibold">
                    Pilihan Kamar
                  </label>
                  <div className="grid grid-cols-3 gap-1.5">
                    {(
                      [
                        { id: 'QUAD', label: 'Quad (4)', price: pickedPackage.priceQuadIdr },
                        { id: 'TRIPLE', label: 'Triple (3)', price: pickedPackage.priceTripleIdr },
                        { id: 'DOUBLE', label: 'Double (2)', price: pickedPackage.priceDoubleIdr },
                      ] as const
                    ).map((opt) => (
                      <button
                        key={opt.id}
                        type="button"
                        onClick={() => setRoomType(opt.id)}
                        className={`p-2 rounded-xl border text-center cursor-pointer transition-colors ${
                          roomType === opt.id
                            ? 'bg-[#047857] text-white border-[#047857]'
                            : 'bg-[#F4F8F5] dark:bg-[#091812] border-[#D8E6DD] dark:border-[#1B3B2E]'
                        }`}
                      >
                        <p className="text-[11px] font-bold">{opt.label}</p>
                        <p className="text-[10px] tabular-nums opacity-90">
                          {formatIdr(opt.price)}
                        </p>
                      </button>
                    ))}
                  </div>
                </div>

                <div className="grid grid-cols-2 gap-2.5">
                  <div className="space-y-1">
                    <label className="block text-[11px] font-semibold">
                      Jumlah Jamaah
                    </label>
                    <input
                      type="number"
                      min={1}
                      max={12}
                      value={paxCount}
                      onChange={(e) =>
                        setPaxCount(Math.max(1, Math.min(12, Number(e.target.value) || 1)))
                      }
                      className="w-full min-h-[40px] px-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs font-bold tabular-nums outline-none"
                    />
                  </div>
                  <div className="space-y-1">
                    <label className="block text-[11px] font-semibold">
                      Skema Pembayaran
                    </label>
                    <select
                      value={installmentPlanType}
                      onChange={(e) =>
                        setInstallmentPlanType(
                          e.target.value as UmrahInstallmentPlanType
                        )
                      }
                      className="w-full min-h-[40px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none"
                    >
                      <option value="DP_CICILAN">DP + Cicilan</option>
                      <option value="FULL">Bayar Lunas Langsung</option>
                    </select>
                  </div>
                </div>

                {installmentPlanType === 'DP_CICILAN' && (
                  <div className="rounded-xl bg-[#FFFBEB] dark:bg-[#451A03]/45 border border-[#F59E0B]/60 p-3 space-y-2 text-xs">
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-semibold">Jumlah Termin (DP + Cicilan)</span>
                      <select
                        value={installmentMonths}
                        onChange={(e) => setInstallmentMonths(Number(e.target.value))}
                        className="px-2 py-1 rounded-lg bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs font-bold"
                      >
                        {[2, 3, 4, 6, 8, 10]
                          .filter(
                            (m) => m <= Math.max(4, pickedPackage.installmentMonthsMax)
                          )
                          .map((m) => (
                            <option key={m} value={m}>
                              {m}x Termin
                            </option>
                          ))}
                      </select>
                    </div>
                    <p className="text-[11px] tabular-nums text-[#92400E] dark:text-[#FDE68A]">
                      Total: {formatIdr(totalNewBookingPrice)} · DP Awal:{' '}
                      <span className="font-bold">{formatIdr(minNewDpPrice)}</span> ·
                      Est. sisa cicilan {installmentMonths - 1}x @{' '}
                      <span className="font-bold">
                        {formatIdr(estimatedMonthlyInstallment)}
                      </span>
                    </p>
                  </div>
                )}

                <div className="space-y-2">
                  <input
                    type="text"
                    maxLength={80}
                    value={pilgrimName}
                    onChange={(e) => setPilgrimName(e.target.value)}
                    placeholder="Nama Lengkap Jamaah (sesuai KTP/Paspor)"
                    className="w-full min-h-[40px] px-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                  />
                  <input
                    type="tel"
                    maxLength={32}
                    value={pilgrimPhone}
                    onChange={(e) => setPilgrimPhone(e.target.value)}
                    placeholder="No. WhatsApp / HP Aktif (wajib)"
                    className="w-full min-h-[40px] px-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                  />
                  <div className="grid grid-cols-2 gap-2">
                    <input
                      type="text"
                      maxLength={32}
                      value={initialPassportNum}
                      onChange={(e) => setInitialPassportNum(e.target.value)}
                      placeholder="No. Paspor (jika ada)"
                      className="w-full min-h-[40px] px-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                    />
                    <input
                      type="text"
                      maxLength={32}
                      value={initialPassportExp}
                      onChange={(e) => setInitialPassportExp(e.target.value)}
                      placeholder="Berlaku s/d (opsional)"
                      className="w-full min-h-[40px] px-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                    />
                  </div>
                  <input
                    type="text"
                    maxLength={80}
                    value={initialVaccineNote}
                    onChange={(e) => setInitialVaccineNote(e.target.value)}
                    placeholder="Status vaksin meningitis/polio (opsional)"
                    className="w-full min-h-[40px] px-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                  />
                  <select
                    value={paymentMethod}
                    onChange={(e) => setPaymentMethod(e.target.value)}
                    className="w-full min-h-[40px] px-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none"
                  >
                    {PAYMENT_METHODS.map((m) => (
                      <option key={m} value={m}>
                        {m}
                      </option>
                    ))}
                  </select>
                  <input
                    type="text"
                    maxLength={240}
                    value={initialPaymentNote}
                    onChange={(e) => setInitialPaymentNote(e.target.value)}
                    placeholder="Catatan transfer / referensi DP (opsional)"
                    className="w-full min-h-[40px] px-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                  />
                  {initialPaymentNote.trim().length >= 3 && (
                    <div className="space-y-1.5">
                      <div className="flex items-center gap-2">
                        <label className="flex-1 min-h-[38px] px-3 py-2 rounded-xl border border-dashed border-[#047857]/50 bg-[#ECFDF5]/60 dark:bg-[#064E3B]/30 text-[#047857] dark:text-[#6EE7B7] text-[11px] font-bold flex items-center justify-center gap-1.5 cursor-pointer">
                          <Camera className="w-3.5 h-3.5 shrink-0" />
                          <span>
                            {isCompressingProof
                              ? 'Mengompres foto...'
                              : initialProofImageUrl
                                ? 'Ganti Foto Struk DP'
                                : 'Unggah Foto Struk DP (Opsional)'}
                          </span>
                          <input
                            type="file"
                            accept="image/*"
                            disabled={isCompressingProof || isBusy}
                            onChange={(e) => {
                              const file = e.target.files?.[0];
                              e.target.value = '';
                              void handleSelectProofImage(file, 'initial');
                            }}
                            className="sr-only"
                          />
                        </label>
                        {initialProofImageUrl && (
                          <button
                            type="button"
                            onClick={() => setInitialProofImageUrl('')}
                            className="min-h-[38px] px-2.5 rounded-xl border border-red-300 dark:border-red-800 text-red-600 dark:text-red-300 text-[11px] font-bold cursor-pointer"
                          >
                            Hapus
                          </button>
                        )}
                      </div>
                      {initialProofImageUrl && (
                        <button
                          type="button"
                          onClick={() => setPreviewReceiptUrl(initialProofImageUrl)}
                          className="inline-flex items-center gap-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-1.5 pr-3 text-[11px] font-semibold cursor-pointer"
                        >
                          <img
                            src={initialProofImageUrl}
                            alt="Pratinjau struk DP"
                            className="w-10 h-10 rounded-lg object-cover shrink-0"
                          />
                          <span>Struk DP terlampir (ketuk perbesar)</span>
                        </button>
                      )}
                    </div>
                  )}
                  <input
                    type="text"
                    maxLength={240}
                    value={pilgrimNote}
                    onChange={(e) => setPilgrimNote(e.target.value)}
                    placeholder="Catatan khusus (kursi roda, sekamar keluarga, dll)"
                    className="w-full min-h-[40px] px-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                  />
                </div>

                <div className="flex items-center justify-between pt-1 text-xs">
                  <span className="text-[#4D6659] dark:text-[#9CC2AE]">
                    Total Paket ({paxCount} pax)
                  </span>
                  <span className="text-base font-extrabold tabular-nums text-[#047857] dark:text-[#6EE7B7]">
                    {formatIdr(totalNewBookingPrice)}
                  </span>
                </div>

                <button
                  type="button"
                  disabled={isBusy || isCompressingProof}
                  onClick={handleCreateBooking}
                  className="w-full min-h-[46px] px-4 py-3 rounded-xl bg-[#047857] hover:bg-[#065F46] disabled:opacity-50 text-white text-xs font-bold flex items-center justify-center gap-2 cursor-pointer transition-colors"
                >
                  <ShieldCheck className="w-4 h-4 shrink-0" />
                  <span>
                    {isBusy
                      ? 'Memproses Pemesanan...'
                      : 'Pesan Paket Umroh Sekarang'}
                  </span>
                </button>
              </div>
            )}
          </div>
        )}
      </div>

      {previewReceiptUrl && (
        <div
          role="dialog"
          aria-modal="true"
          onClick={() => setPreviewReceiptUrl(null)}
          className="fixed inset-0 z-50 bg-black/80 backdrop-blur-xs flex items-center justify-center p-4"
        >
          <div
            onClick={(e) => e.stopPropagation()}
            className="w-full max-w-[400px] rounded-2xl bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3 space-y-2.5"
          >
            <div className="flex items-center justify-between">
              <p className="text-xs font-bold">Foto Bukti Transfer Umroh</p>
              <button
                type="button"
                onClick={() => setPreviewReceiptUrl(null)}
                aria-label="Tutup foto bukti transfer"
                className="p-1.5 rounded-lg text-[#4D6659] hover:bg-[#F4F8F5] dark:hover:bg-[#132E24] cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            <img
              src={previewReceiptUrl}
              alt="Foto struk pembayaran umroh"
              className="w-full max-h-[70vh] object-contain rounded-xl bg-black/5"
            />
          </div>
        </div>
      )}
    </div>
  );
}
