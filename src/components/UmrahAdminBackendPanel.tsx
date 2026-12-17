import { useEffect, useState } from 'react';
import {
  CheckCircle2,
  Database,
  Image as ImageIcon,
  Pencil,
  Plane,
  Plus,
  Trash2,
  Users,
  X,
  XCircle,
} from 'lucide-react';
import { formatIdr } from '../data/storeCatalogSeed';
import {
  computeUmrahReadiness,
  UMRAH_BOOKING_STATUS_LABELS,
  UMRAH_DOC_STATUS_LABELS,
  UMRAH_PACKAGE_TYPE_LABELS,
  UMRAH_PAYMENT_STATUS_META,
  UMRAH_TICKET_STATUS_LABELS,
  UMRAH_VISA_STATUS_LABELS,
} from '../data/umrahPackagesSeed';
import {
  AdminAuditRoleLabel,
  recordAdminAuditLog,
} from '../services/auditLogService';
import {
  adminDeleteUmrahPackage,
  adminSaveUmrahPackage,
  adminSeedInitialUmrahPackages,
  adminUpdateUmrahBooking,
  subscribeToAllUmrahBookings,
  subscribeToUmrahPackages,
} from '../services/umrahBookingSyncService';
import {
  UmrahBooking,
  UmrahBookingStatus,
  UmrahDocItemStatus,
  UmrahPackage,
  UmrahPackageType,
  UmrahPaymentStatus,
  UmrahTicketStatus,
  UmrahVisaStatus,
} from '../types/umrahBooking';

interface UmrahAdminBackendPanelProps {
  adminUid: string;
  auditActorRole?: AdminAuditRoleLabel;
  canManageBookings?: boolean;
  canManagePackages?: boolean;
}

const EMPTY_PKG_FORM: UmrahPackage = {
  id: '',
  code: '',
  title: '',
  packageType: 'REGULER',
  durationDays: 9,
  airlineName: 'Saudia Airlines (Direct)',
  departureCity: 'Jakarta (CGK)',
  departureAirport: 'Bandara Soekarno-Hatta Terminal 3',
  departureDateLabel: '',
  returnDateLabel: '',
  gatheringTimeLabel: '',
  kloterCode: '',
  linkedRoomId: '',
  hotelMakkah: '',
  hotelMadinah: '',
  mutawwifName: '',
  priceQuadIdr: 28900000,
  priceTripleIdr: 31400000,
  priceDoubleIdr: 34500000,
  minDpIdr: 5000000,
  installmentMonthsMax: 6,
  quotaTotal: 45,
  quotaRemaining: 45,
  highlights: [],
  isFeatured: false,
  active: true,
};

export function UmrahAdminBackendPanel({
  adminUid,
  auditActorRole = 'SUPER_ADMIN',
  canManageBookings = true,
  canManagePackages = true,
}: UmrahAdminBackendPanelProps) {
  const [subTab, setSubTab] = useState<'bookings' | 'packages'>(
    canManageBookings ? 'bookings' : 'packages'
  );
  const [packages, setPackages] = useState<UmrahPackage[]>([]);
  const [bookings, setBookings] = useState<UmrahBooking[]>([]);
  const [editingPkg, setEditingPkg] = useState<UmrahPackage | null>(null);
  const [isNewPkg, setIsNewPkg] = useState(true);
  const [selectedBooking, setSelectedBooking] = useState<UmrahBooking | null>(
    null
  );
  const [previewReceiptUrl, setPreviewReceiptUrl] = useState<string | null>(
    null
  );

  // Booking editor state
  const [paidAmountInput, setPaidAmountInput] = useState('0');
  const [totalPriceInput, setTotalPriceInput] = useState('0');
  const [paidInstInput, setPaidInstInput] = useState('0');
  const [targetInstInput, setTargetInstInput] = useState('4');
  const [nextDueInput, setNextDueInput] = useState('');
  const [paymentStatusInput, setPaymentStatusInput] =
    useState<UmrahPaymentStatus>('UNPAID');
  const [paymentVerifiedNoteInput, setPaymentVerifiedNoteInput] = useState('');
  const [bookingStatusInput, setBookingStatusInput] =
    useState<UmrahBookingStatus>('BOOKED');
  const [passportStatusInput, setPassportStatusInput] =
    useState<UmrahDocItemStatus>('MISSING');
  const [visaStatusInput, setVisaStatusInput] =
    useState<UmrahVisaStatus>('NOT_APPLIED');
  const [visaNumberInput, setVisaNumberInput] = useState('');
  const [vaccineStatusInput, setVaccineStatusInput] =
    useState<UmrahDocItemStatus>('MISSING');
  const [ktpStatusInput, setKtpStatusInput] =
    useState<UmrahDocItemStatus>('MISSING');
  const [photoStatusInput, setPhotoStatusInput] =
    useState<UmrahDocItemStatus>('MISSING');
  const [equipReadyInput, setEquipReadyInput] = useState(false);
  const [docAdminNoteInput, setDocAdminNoteInput] = useState('');
  const [kloterInput, setKloterInput] = useState('');
  const [linkedRoomInput, setLinkedRoomInput] = useState('');
  const [depDateInput, setDepDateInput] = useState('');
  const [retDateInput, setRetDateInput] = useState('');
  const [depAirportInput, setDepAirportInput] = useState('');
  const [gatheringInput, setGatheringInput] = useState('');
  const [hotelMakkahInput, setHotelMakkahInput] = useState('');
  const [hotelMadinahInput, setHotelMadinahInput] = useState('');
  const [mutawwifInput, setMutawwifInput] = useState('');
  const [ticketStatusInput, setTicketStatusInput] =
    useState<UmrahTicketStatus>('NOT_ISSUED');
  const [airlineInput, setAirlineInput] = useState('');
  const [pnrInput, setPnrInput] = useState('');
  const [flightOutInput, setFlightOutInput] = useState('');
  const [flightReturnInput, setFlightReturnInput] = useState('');
  const [ticketNumInput, setTicketNumInput] = useState('');
  const [seatNumInput, setSeatNumInput] = useState('');
  const [adminNotesInput, setAdminNotesInput] = useState('');

  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState<string | null>(null);
  const [errMsg, setErrMsg] = useState<string | null>(null);

  useEffect(() => {
    if (subTab === 'bookings' && !canManageBookings && canManagePackages) {
      setSubTab('packages');
    } else if (subTab === 'packages' && !canManagePackages && canManageBookings) {
      setSubTab('bookings');
    }
  }, [subTab, canManageBookings, canManagePackages]);

  useEffect(() => {
    const u1 = subscribeToUmrahPackages(
      (list) => setPackages(list),
      (e) => setErrMsg(e)
    );
    const u2 = canManageBookings
      ? subscribeToAllUmrahBookings(
          (list) => setBookings(list),
          (e) => setErrMsg(e)
        )
      : () => {};
    return () => {
      u1();
      u2();
    };
  }, [canManageBookings]);

  const openBookingEditor = (b: UmrahBooking) => {
    setSelectedBooking(b);
    setPaidAmountInput(String(b.paidAmountIdr));
    setTotalPriceInput(String(b.totalPriceIdr));
    setPaidInstInput(String(b.paidInstallmentCount));
    setTargetInstInput(String(b.installmentTargetCount));
    setNextDueInput(b.nextDueDateLabel);
    setPaymentStatusInput(b.paymentStatus);
    setPaymentVerifiedNoteInput(b.paymentVerifiedNote);
    setBookingStatusInput(b.bookingStatus);
    setPassportStatusInput(b.passportStatus);
    setVisaStatusInput(b.visaStatus);
    setVisaNumberInput(b.visaNumber);
    setVaccineStatusInput(b.vaccineStatus);
    setKtpStatusInput(b.ktpKkStatus);
    setPhotoStatusInput(b.photoStatus);
    setEquipReadyInput(b.manasikEquipmentReady);
    setDocAdminNoteInput(b.documentAdminNote);
    setKloterInput(b.kloterCode);
    setLinkedRoomInput(b.linkedRoomId);
    setDepDateInput(b.departureDateLabel);
    setRetDateInput(b.returnDateLabel);
    setDepAirportInput(b.departureAirport);
    setGatheringInput(b.gatheringTimeLabel);
    setHotelMakkahInput(b.hotelMakkah);
    setHotelMadinahInput(b.hotelMadinah);
    setMutawwifInput(b.mutawwifName);
    setTicketStatusInput(b.ticketStatus);
    setAirlineInput(b.airlineName);
    setPnrInput(b.bookingPnrCode);
    setFlightOutInput(b.flightNumberOut);
    setFlightReturnInput(b.flightNumberReturn);
    setTicketNumInput(b.ticketNumber);
    setSeatNumInput(b.seatNumber);
    setAdminNotesInput(b.adminNotes);
  };

  const handleSeedPackages = async () => {
    setBusy(true);
    setFeedback(null);
    setErrMsg(null);
    try {
      await adminSeedInitialUmrahPackages(adminUid);
      void recordAdminAuditLog({
        actorRole: auditActorRole,
        action: 'UMRAH_PACKAGES_SEEDED',
        targetType: 'UMRAH_PACKAGE',
        targetId: 'seed-4-packages',
        summary: 'Memuat 4 paket umroh awal ke Firestore.',
      });
      setFeedback('4 Paket Umroh Awal berhasil dimuat ke Firestore.');
    } catch (err) {
      setErrMsg(err instanceof Error ? err.message : 'Gagal memuat paket awal.');
    } finally {
      setBusy(false);
    }
  };

  const handleSavePackage = async () => {
    if (!editingPkg) return;
    setBusy(true);
    setFeedback(null);
    setErrMsg(null);
    try {
      await adminSaveUmrahPackage(adminUid, editingPkg, isNewPkg);
      void recordAdminAuditLog({
        actorRole: auditActorRole,
        action: isNewPkg ? 'UMRAH_PACKAGE_CREATED' : 'UMRAH_PACKAGE_UPDATED',
        targetType: 'UMRAH_PACKAGE',
        targetId: editingPkg.id || editingPkg.code || '-',
        summary: `${isNewPkg ? 'Menambah' : 'Memperbarui'} paket ${editingPkg.code} (${editingPkg.title}).`,
      });
      setFeedback(`Paket "${editingPkg.title}" berhasil disimpan.`);
      setEditingPkg(null);
    } catch (err) {
      setErrMsg(err instanceof Error ? err.message : 'Gagal menyimpan paket.');
    } finally {
      setBusy(false);
    }
  };

  const handleDeletePackage = async (id: string) => {
    setBusy(true);
    setFeedback(null);
    setErrMsg(null);
    const pkg = packages.find((item) => item.id === id);
    try {
      await adminDeleteUmrahPackage(id);
      void recordAdminAuditLog({
        actorRole: auditActorRole,
        action: 'UMRAH_PACKAGE_DELETED',
        targetType: 'UMRAH_PACKAGE',
        targetId: id,
        summary: `Menghapus paket umroh ${pkg ? `${pkg.code} (${pkg.title})` : id}.`,
      });
      setFeedback('Paket umroh dihapus.');
    } catch (err) {
      setErrMsg(err instanceof Error ? err.message : 'Gagal menghapus paket.');
    } finally {
      setBusy(false);
    }
  };

  const handleSaveBookingUpdate = async () => {
    if (!selectedBooking) return;
    setBusy(true);
    setFeedback(null);
    setErrMsg(null);
    try {
      const shouldClearPending =
        paymentStatusInput !== 'PENDING_VERIFICATION' &&
        (Number(paidAmountInput) || 0) > selectedBooking.paidAmountIdr;
      await adminUpdateUmrahBooking(selectedBooking.id, {
        paidAmountIdr: Number(paidAmountInput) || 0,
        totalPriceIdr: Number(totalPriceInput) || 0,
        paidInstallmentCount: Number(paidInstInput) || 0,
        installmentTargetCount: Number(targetInstInput) || 1,
        nextDueDateLabel: nextDueInput,
        paymentStatus: paymentStatusInput,
        ...(shouldClearPending
          ? {
              reportedPaymentAmountIdr: 0,
              paymentProofNote: '',
              paymentProofImageUrl: '',
            }
          : {}),
        paymentVerifiedNote: paymentVerifiedNoteInput,
        bookingStatus: bookingStatusInput,
        passportStatus: passportStatusInput,
        visaStatus: visaStatusInput,
        visaNumber: visaNumberInput,
        vaccineStatus: vaccineStatusInput,
        ktpKkStatus: ktpStatusInput,
        photoStatus: photoStatusInput,
        manasikEquipmentReady: equipReadyInput,
        documentAdminNote: docAdminNoteInput,
        kloterCode: kloterInput,
        linkedRoomId: linkedRoomInput,
        departureDateLabel: depDateInput,
        returnDateLabel: retDateInput,
        departureAirport: depAirportInput,
        gatheringTimeLabel: gatheringInput,
        hotelMakkah: hotelMakkahInput,
        hotelMadinah: hotelMadinahInput,
        mutawwifName: mutawwifInput,
        ticketStatus: ticketStatusInput,
        airlineName: airlineInput,
        bookingPnrCode: pnrInput,
        flightNumberOut: flightOutInput,
        flightNumberReturn: flightReturnInput,
        ticketNumber: ticketNumInput,
        seatNumber: seatNumInput,
        adminNotes: adminNotesInput,
      });
      void recordAdminAuditLog({
        actorRole: auditActorRole,
        action: 'UMRAH_BOOKING_UPDATED',
        targetType: 'UMRAH_BOOKING',
        targetId: selectedBooking.bookingCode || selectedBooking.id,
        summary: `Memperbarui booking ${selectedBooking.bookingCode} (${selectedBooking.pilgrimName}): terbayar ${formatIdr(Number(paidAmountInput) || 0)}, bayar ${paymentStatusInput}, visa ${visaStatusInput}, tiket ${ticketStatusInput}.`,
      });
      setFeedback(
        `Data jamaah ${selectedBooking.bookingCode} (${selectedBooking.pilgrimName}) diperbarui.`
      );
      setSelectedBooking(null);
    } catch (err) {
      setErrMsg(
        err instanceof Error ? err.message : 'Gagal memperbarui pemesanan.'
      );
    } finally {
      setBusy(false);
    }
  };

  const handleApproveReportedPayment = async () => {
    if (!selectedBooking || selectedBooking.reportedPaymentAmountIdr <= 0) return;
    setBusy(true);
    setFeedback(null);
    setErrMsg(null);
    try {
      const total = Math.max(0, Number(totalPriceInput) || selectedBooking.totalPriceIdr);
      const prevPaid = Math.max(0, Number(paidAmountInput) || 0);
      const reported = Math.max(0, selectedBooking.reportedPaymentAmountIdr);
      const newPaid = Math.min(total > 0 ? total : prevPaid + reported, prevPaid + reported);
      const newRemaining = Math.max(0, total - newPaid);
      const targetInst = Math.max(1, Number(targetInstInput) || 1);
      const newPaidInst = Math.min(
        targetInst,
        Math.max(1, (Number(paidInstInput) || 0) + 1)
      );
      const nextPayStatus: UmrahPaymentStatus =
        newRemaining === 0
          ? 'PAID_FULL'
          : prevPaid === 0
            ? 'DP_PAID'
            : 'INSTALLMENT';
      const nextBookStatus: UmrahBookingStatus =
        bookingStatusInput === 'BOOKED' ? 'WAITING_DOCS' : bookingStatusInput;
      const verifiedMsg = `Terverifikasi ${formatIdr(reported)} (${selectedBooking.paymentMethod || 'Transfer'} · ${selectedBooking.paymentProofNote || '-'})`;

      await adminUpdateUmrahBooking(selectedBooking.id, {
        paidAmountIdr: newPaid,
        totalPriceIdr: total,
        paidInstallmentCount: newPaidInst,
        installmentTargetCount: targetInst,
        nextDueDateLabel:
          newRemaining === 0 ? 'Lunas' : nextDueInput || 'Cicilan Berikutnya',
        paymentStatus: nextPayStatus,
        reportedPaymentAmountIdr: 0,
        paymentProofNote: '',
        paymentProofImageUrl: '',
        paymentVerifiedNote: verifiedMsg,
        bookingStatus: nextBookStatus,
        passportStatus: passportStatusInput,
        visaStatus: visaStatusInput,
        visaNumber: visaNumberInput,
        vaccineStatus: vaccineStatusInput,
        ktpKkStatus: ktpStatusInput,
        photoStatus: photoStatusInput,
        manasikEquipmentReady: equipReadyInput,
        documentAdminNote: docAdminNoteInput,
        kloterCode: kloterInput,
        linkedRoomId: linkedRoomInput,
        departureDateLabel: depDateInput,
        returnDateLabel: retDateInput,
        departureAirport: depAirportInput,
        gatheringTimeLabel: gatheringInput,
        hotelMakkah: hotelMakkahInput,
        hotelMadinah: hotelMadinahInput,
        mutawwifName: mutawwifInput,
        ticketStatus: ticketStatusInput,
        airlineName: airlineInput,
        bookingPnrCode: pnrInput,
        flightNumberOut: flightOutInput,
        flightNumberReturn: flightReturnInput,
        ticketNumber: ticketNumInput,
        seatNumber: seatNumInput,
        adminNotes: adminNotesInput,
      });
      void recordAdminAuditLog({
        actorRole: auditActorRole,
        action: 'UMRAH_PAYMENT_APPROVED',
        targetType: 'UMRAH_BOOKING',
        targetId: selectedBooking.bookingCode || selectedBooking.id,
        summary: `Memverifikasi transfer ${formatIdr(reported)} untuk ${selectedBooking.bookingCode} (${selectedBooking.pilgrimName}). Sisa tagihan ${formatIdr(newRemaining)}.`,
      });
      setFeedback(
        `Pembayaran ${formatIdr(reported)} untuk ${selectedBooking.bookingCode} diverifikasi! Sisa tagihan sekarang ${formatIdr(newRemaining)}.`
      );
      setSelectedBooking(null);
    } catch (err) {
      setErrMsg(
        err instanceof Error ? err.message : 'Gagal memverifikasi pembayaran.'
      );
    } finally {
      setBusy(false);
    }
  };

  const handleRejectReportedPayment = async () => {
    if (!selectedBooking) return;
    setBusy(true);
    setFeedback(null);
    setErrMsg(null);
    try {
      const prevPaid = Math.max(0, Number(paidAmountInput) || 0);
      const prevInst = Math.max(0, Number(paidInstInput) || 0);
      const restoredStatus: UmrahPaymentStatus =
        prevPaid <= 0
          ? 'UNPAID'
          : prevInst <= 1
            ? 'DP_PAID'
            : 'INSTALLMENT';
      await adminUpdateUmrahBooking(selectedBooking.id, {
        paidAmountIdr: prevPaid,
        totalPriceIdr: Number(totalPriceInput) || 0,
        paidInstallmentCount: prevInst,
        installmentTargetCount: Number(targetInstInput) || 1,
        nextDueDateLabel: nextDueInput,
        paymentStatus: restoredStatus,
        reportedPaymentAmountIdr: 0,
        paymentProofNote: '',
        paymentProofImageUrl: '',
        paymentVerifiedNote:
          paymentVerifiedNoteInput.trim() ||
          'Mutasi transfer belum ditemukan. Mohon kirim ulang bukti transfer yang valid.',
        bookingStatus: bookingStatusInput,
        passportStatus: passportStatusInput,
        visaStatus: visaStatusInput,
        visaNumber: visaNumberInput,
        vaccineStatus: vaccineStatusInput,
        ktpKkStatus: ktpStatusInput,
        photoStatus: photoStatusInput,
        manasikEquipmentReady: equipReadyInput,
        documentAdminNote: docAdminNoteInput,
        kloterCode: kloterInput,
        linkedRoomId: linkedRoomInput,
        departureDateLabel: depDateInput,
        returnDateLabel: retDateInput,
        departureAirport: depAirportInput,
        gatheringTimeLabel: gatheringInput,
        hotelMakkah: hotelMakkahInput,
        hotelMadinah: hotelMadinahInput,
        mutawwifName: mutawwifInput,
        ticketStatus: ticketStatusInput,
        airlineName: airlineInput,
        bookingPnrCode: pnrInput,
        flightNumberOut: flightOutInput,
        flightNumberReturn: flightReturnInput,
        ticketNumber: ticketNumInput,
        seatNumber: seatNumInput,
        adminNotes: adminNotesInput,
      });
      void recordAdminAuditLog({
        actorRole: auditActorRole,
        action: 'UMRAH_PAYMENT_REJECTED',
        targetType: 'UMRAH_BOOKING',
        targetId: selectedBooking.bookingCode || selectedBooking.id,
        summary: `Menolak laporan transfer untuk ${selectedBooking.bookingCode} (${selectedBooking.pilgrimName}).`,
      });
      setFeedback(
        `Laporan transfer ${selectedBooking.bookingCode} ditolak dan status dikembalikan.`
      );
      setSelectedBooking(null);
    } catch (err) {
      setErrMsg(
        err instanceof Error ? err.message : 'Gagal menolak laporan transfer.'
      );
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="space-y-3 pb-6">
      <div
        className={`grid gap-1.5 p-1 rounded-2xl bg-[#E6EFE9] dark:bg-[#091812] ${
          canManageBookings && canManagePackages ? 'grid-cols-2' : 'grid-cols-1'
        }`}
      >
        {canManageBookings && (
          <button
            type="button"
            onClick={() => setSubTab('bookings')}
            className={`py-2 px-3 rounded-xl text-[11px] font-bold flex items-center justify-center gap-1.5 cursor-pointer ${
              subTab === 'bookings'
                ? 'bg-white dark:bg-[#0C1E17] text-[#047857] dark:text-[#6EE7B7] shadow-xs'
                : 'text-[#4D6659] dark:text-[#9CC2AE]'
            }`}
          >
            <Users className="w-3.5 h-3.5" />
            <span>Pemesanan ({bookings.length})</span>
          </button>
        )}
        {canManagePackages && (
          <button
            type="button"
            onClick={() => setSubTab('packages')}
            className={`py-2 px-3 rounded-xl text-[11px] font-bold flex items-center justify-center gap-1.5 cursor-pointer ${
              subTab === 'packages'
                ? 'bg-white dark:bg-[#0C1E17] text-[#047857] dark:text-[#6EE7B7] shadow-xs'
                : 'text-[#4D6659] dark:text-[#9CC2AE]'
            }`}
          >
            <Plane className="w-3.5 h-3.5" />
            <span>Paket Umroh ({packages.length})</span>
          </button>
        )}
      </div>

      {feedback && (
        <div className="rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B]/70 border border-[#10B981] px-3 py-2 text-xs text-[#065F46] dark:text-[#A7F3D0] flex items-center gap-2">
          <CheckCircle2 className="w-4 h-4 shrink-0" />
          <span>{feedback}</span>
        </div>
      )}

      {errMsg && (
        <div className="rounded-xl bg-red-50 dark:bg-red-950/50 border border-red-300 dark:border-red-800 px-3 py-2 text-xs text-red-700 dark:text-red-300 flex items-center gap-2">
          <XCircle className="w-4 h-4 shrink-0" />
          <span>{errMsg}</span>
        </div>
      )}

      {subTab === 'bookings' && (
        <div className="space-y-3">
          {selectedBooking ? (
            <div className="rounded-[20px] bg-white dark:bg-[#0C1E17] border border-[#047857] p-4 space-y-3 text-xs">
              <div className="flex items-center justify-between gap-2">
                <div>
                  <p className="text-[11px] font-bold text-[#B45309] dark:text-[#FCD34D]">
                    {selectedBooking.bookingCode} · {selectedBooking.pilgrimName}
                  </p>
                  <p className="font-bold text-sm">{selectedBooking.packageTitle}</p>
                </div>
                <button
                  type="button"
                  onClick={() => setSelectedBooking(null)}
                  className="px-2.5 py-1 rounded-lg border border-[#D8E6DD] dark:border-[#1B3B2E] text-[11px] font-semibold cursor-pointer"
                >
                  Tutup
                </button>
              </div>

              {(selectedBooking.paymentProofNote ||
                selectedBooking.paymentProofImageUrl) &&
                selectedBooking.reportedPaymentAmountIdr > 0 && (
                  <div className="rounded-xl bg-sky-50 dark:bg-sky-950/40 border border-sky-300 dark:border-sky-800 p-3 text-[11px] space-y-2">
                    <div>
                      <p className="font-bold text-sky-900 dark:text-sky-200">
                        Laporan Transfer Menunggu Verifikasi:
                      </p>
                      <p className="font-semibold text-sky-950 dark:text-sky-100 tabular-nums mt-0.5">
                        {formatIdr(selectedBooking.reportedPaymentAmountIdr)} via{' '}
                        {selectedBooking.paymentMethod || '-'} · Ref:{' '}
                        {selectedBooking.paymentProofNote || '-'}
                      </p>
                    </div>
                    {selectedBooking.paymentProofImageUrl && (
                      <button
                        type="button"
                        onClick={() =>
                          setPreviewReceiptUrl(
                            selectedBooking.paymentProofImageUrl || null
                          )
                        }
                        className="w-full flex items-center gap-2.5 p-2 rounded-lg bg-white/80 dark:bg-[#091812] border border-sky-200 dark:border-sky-800 text-left cursor-pointer hover:border-sky-500"
                      >
                        <img
                          src={selectedBooking.paymentProofImageUrl}
                          alt="Foto struk transfer jamaah"
                          className="w-12 h-12 rounded-md object-cover border border-sky-200 dark:border-sky-800 shrink-0"
                        />
                        <div className="min-w-0 flex-1">
                          <p className="font-bold text-sky-900 dark:text-sky-200 flex items-center gap-1">
                            <ImageIcon className="w-3.5 h-3.5 shrink-0" />
                            <span>Lihat Foto Struk Transfer</span>
                          </p>
                          <p className="text-[10px] text-sky-700 dark:text-sky-300 truncate">
                            Ketuk untuk memperbesar bukti transfer sebelum verifikasi
                          </p>
                        </div>
                      </button>
                    )}
                    <div className="flex gap-2">
                      <button
                        type="button"
                        disabled={busy}
                        onClick={handleApproveReportedPayment}
                        className="flex-1 min-h-[36px] px-2.5 py-1.5 rounded-lg bg-[#047857] hover:bg-[#065F46] disabled:opacity-50 text-white font-bold cursor-pointer"
                      >
                        Terima &amp; Potong Sisa Cicilan
                      </button>
                      <button
                        type="button"
                        disabled={busy}
                        onClick={handleRejectReportedPayment}
                        className="min-h-[36px] px-2.5 py-1.5 rounded-lg border border-red-300 dark:border-red-700 text-red-700 dark:text-red-300 font-bold cursor-pointer"
                      >
                        Tolak
                      </button>
                    </div>
                  </div>
                )}

              {/* Pembayaran */}
              <div className="space-y-2 pt-1 border-t border-[#E6EFE9] dark:border-[#1B3B2E]">
                <div className="flex items-center justify-between gap-2">
                  <p className="font-bold text-[#047857] dark:text-[#6EE7B7]">
                    1. Verifikasi Pembayaran &amp; Cicilan
                  </p>
                  <span className="text-[10.5px] font-bold text-[#B45309] dark:text-[#FCD34D] tabular-nums">
                    Sisa Otomatis:{' '}
                    {formatIdr(
                      Math.max(
                        0,
                        (Number(totalPriceInput) || 0) -
                          (Number(paidAmountInput) || 0)
                      )
                    )}
                  </span>
                </div>
                <div className="grid grid-cols-2 gap-2">
                  <div>
                    <label className="block text-[10px] font-semibold">
                      Total Biaya (Rp)
                    </label>
                    <input
                      type="number"
                      value={totalPriceInput}
                      onChange={(e) => setTotalPriceInput(e.target.value)}
                      className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] tabular-nums"
                    />
                  </div>
                  <div>
                    <label className="block text-[10px] font-semibold">
                      Sudah Terbayar (Rp)
                    </label>
                    <input
                      type="number"
                      value={paidAmountInput}
                      onChange={(e) => setPaidAmountInput(e.target.value)}
                      className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] tabular-nums"
                    />
                  </div>
                  <div>
                    <label className="block text-[10px] font-semibold">
                      Cicilan Masuk (x)
                    </label>
                    <input
                      type="number"
                      value={paidInstInput}
                      onChange={(e) => setPaidInstInput(e.target.value)}
                      className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] tabular-nums"
                    />
                  </div>
                  <div>
                    <label className="block text-[10px] font-semibold">
                      Total Termin (x)
                    </label>
                    <input
                      type="number"
                      value={targetInstInput}
                      onChange={(e) => setTargetInstInput(e.target.value)}
                      className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] tabular-nums"
                    />
                  </div>
                </div>
                <div className="grid grid-cols-2 gap-2">
                  <div>
                    <label className="block text-[10px] font-semibold">
                      Status Bayar
                    </label>
                    <select
                      value={paymentStatusInput}
                      onChange={(e) =>
                        setPaymentStatusInput(
                          e.target.value as UmrahPaymentStatus
                        )
                      }
                      className="w-full min-h-[38px] px-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                    >
                      {(Object.keys(UMRAH_PAYMENT_STATUS_META) as UmrahPaymentStatus[]).map(
                        (st) => (
                          <option key={st} value={st}>
                            {UMRAH_PAYMENT_STATUS_META[st].shortLabel}
                          </option>
                        )
                      )}
                    </select>
                  </div>
                  <div>
                    <label className="block text-[10px] font-semibold">
                      Jatuh Tempo Berikutnya
                    </label>
                    <input
                      type="text"
                      value={nextDueInput}
                      onChange={(e) => setNextDueInput(e.target.value)}
                      placeholder="10 Nov 2026"
                      className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                    />
                  </div>
                </div>
                <input
                  type="text"
                  value={paymentVerifiedNoteInput}
                  onChange={(e) => setPaymentVerifiedNoteInput(e.target.value)}
                  placeholder="Catatan verifikasi pembayaran untuk jamaah"
                  className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                />
              </div>

              {/* Dokumen & Visa */}
              <div className="space-y-2 pt-2 border-t border-[#E6EFE9] dark:border-[#1B3B2E]">
                <p className="font-bold text-[#047857] dark:text-[#6EE7B7]">
                  2. Kelengkapan Paspor, Visa &amp; Vaksin
                </p>
                <div className="grid grid-cols-2 gap-2">
                  <div>
                    <label className="block text-[10px] font-semibold">
                      Paspor ({selectedBooking.passportNumber || '-'})
                    </label>
                    <select
                      value={passportStatusInput}
                      onChange={(e) =>
                        setPassportStatusInput(e.target.value as UmrahDocItemStatus)
                      }
                      className="w-full min-h-[38px] px-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                    >
                      {(Object.keys(UMRAH_DOC_STATUS_LABELS) as UmrahDocItemStatus[]).map(
                        (s) => (
                          <option key={s} value={s}>
                            {UMRAH_DOC_STATUS_LABELS[s]}
                          </option>
                        )
                      )}
                    </select>
                  </div>
                  <div>
                    <label className="block text-[10px] font-semibold">
                      Vaksin ({selectedBooking.vaccineTypeNote || '-'})
                    </label>
                    <select
                      value={vaccineStatusInput}
                      onChange={(e) =>
                        setVaccineStatusInput(e.target.value as UmrahDocItemStatus)
                      }
                      className="w-full min-h-[38px] px-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                    >
                      {(Object.keys(UMRAH_DOC_STATUS_LABELS) as UmrahDocItemStatus[]).map(
                        (s) => (
                          <option key={s} value={s}>
                            {UMRAH_DOC_STATUS_LABELS[s]}
                          </option>
                        )
                      )}
                    </select>
                  </div>
                  <div>
                    <label className="block text-[10px] font-semibold">
                      KTP / KK / Mahram
                    </label>
                    <select
                      value={ktpStatusInput}
                      onChange={(e) =>
                        setKtpStatusInput(e.target.value as UmrahDocItemStatus)
                      }
                      className="w-full min-h-[38px] px-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                    >
                      {(Object.keys(UMRAH_DOC_STATUS_LABELS) as UmrahDocItemStatus[]).map(
                        (s) => (
                          <option key={s} value={s}>
                            {UMRAH_DOC_STATUS_LABELS[s]}
                          </option>
                        )
                      )}
                    </select>
                  </div>
                  <div>
                    <label className="block text-[10px] font-semibold">
                      Pas Foto 4x6
                    </label>
                    <select
                      value={photoStatusInput}
                      onChange={(e) =>
                        setPhotoStatusInput(e.target.value as UmrahDocItemStatus)
                      }
                      className="w-full min-h-[38px] px-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                    >
                      {(Object.keys(UMRAH_DOC_STATUS_LABELS) as UmrahDocItemStatus[]).map(
                        (s) => (
                          <option key={s} value={s}>
                            {UMRAH_DOC_STATUS_LABELS[s]}
                          </option>
                        )
                      )}
                    </select>
                  </div>
                </div>
                <div className="grid grid-cols-2 gap-2">
                  <div>
                    <label className="block text-[10px] font-semibold">
                      Status Visa Umroh
                    </label>
                    <select
                      value={visaStatusInput}
                      onChange={(e) =>
                        setVisaStatusInput(e.target.value as UmrahVisaStatus)
                      }
                      className="w-full min-h-[38px] px-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                    >
                      {(Object.keys(UMRAH_VISA_STATUS_LABELS) as UmrahVisaStatus[]).map(
                        (s) => (
                          <option key={s} value={s}>
                            {UMRAH_VISA_STATUS_LABELS[s]}
                          </option>
                        )
                      )}
                    </select>
                  </div>
                  <div>
                    <label className="block text-[10px] font-semibold">
                      Nomor Visa (jika terbit)
                    </label>
                    <input
                      type="text"
                      value={visaNumberInput}
                      onChange={(e) => setVisaNumberInput(e.target.value)}
                      placeholder="V-60492811"
                      className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                    />
                  </div>
                </div>
                <label className="flex items-center justify-between gap-2 cursor-pointer">
                  <span>Koper &amp; Perlengkapan Umroh Sudah Diserahkan</span>
                  <input
                    type="checkbox"
                    checked={equipReadyInput}
                    onChange={(e) => setEquipReadyInput(e.target.checked)}
                    className="w-4 h-4 accent-[#047857]"
                  />
                </label>
                <input
                  type="text"
                  value={docAdminNoteInput}
                  onChange={(e) => setDocAdminNoteInput(e.target.value)}
                  placeholder="Catatan berkas untuk jamaah (opsional)"
                  className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                />
              </div>

              {/* Jadwal & Tiket Pesawat */}
              <div className="space-y-2 pt-2 border-t border-[#E6EFE9] dark:border-[#1B3B2E]">
                <p className="font-bold text-[#B45309] dark:text-[#FCD34D]">
                  3. Jadwal Keberangkatan &amp; E-Tiket Pesawat
                </p>
                <div className="grid grid-cols-2 gap-2">
                  <div>
                    <label className="block text-[10px] font-semibold">
                      Status Keseluruhan
                    </label>
                    <select
                      value={bookingStatusInput}
                      onChange={(e) =>
                        setBookingStatusInput(
                          e.target.value as UmrahBookingStatus
                        )
                      }
                      className="w-full min-h-[38px] px-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                    >
                      {(Object.keys(UMRAH_BOOKING_STATUS_LABELS) as UmrahBookingStatus[]).map(
                        (s) => (
                          <option key={s} value={s}>
                            {UMRAH_BOOKING_STATUS_LABELS[s]}
                          </option>
                        )
                      )}
                    </select>
                  </div>
                  <div>
                    <label className="block text-[10px] font-semibold">
                      Status Tiket Pesawat
                    </label>
                    <select
                      value={ticketStatusInput}
                      onChange={(e) =>
                        setTicketStatusInput(e.target.value as UmrahTicketStatus)
                      }
                      className="w-full min-h-[38px] px-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                    >
                      {(Object.keys(UMRAH_TICKET_STATUS_LABELS) as UmrahTicketStatus[]).map(
                        (s) => (
                          <option key={s} value={s}>
                            {UMRAH_TICKET_STATUS_LABELS[s]}
                          </option>
                        )
                      )}
                    </select>
                  </div>
                  <input
                    type="text"
                    value={kloterInput}
                    onChange={(e) => setKloterInput(e.target.value)}
                    placeholder="Kode Kloter"
                    className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                  />
                  <input
                    type="text"
                    value={linkedRoomInput}
                    onChange={(e) => setLinkedRoomInput(e.target.value)}
                    placeholder="Room GPS ID (misal UMR-8492)"
                    className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                  />
                  <input
                    type="text"
                    value={depDateInput}
                    onChange={(e) => setDepDateInput(e.target.value)}
                    placeholder="Tgl Berangkat"
                    className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                  />
                  <input
                    type="text"
                    value={retDateInput}
                    onChange={(e) => setRetDateInput(e.target.value)}
                    placeholder="Tgl Pulang"
                    className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                  />
                  <input
                    type="text"
                    value={pnrInput}
                    onChange={(e) => setPnrInput(e.target.value)}
                    placeholder="Kode PNR (6 huruf)"
                    className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] font-mono"
                  />
                  <input
                    type="text"
                    value={ticketNumInput}
                    onChange={(e) => setTicketNumInput(e.target.value)}
                    placeholder="No. E-Tiket"
                    className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] font-mono"
                  />
                  <input
                    type="text"
                    value={flightOutInput}
                    onChange={(e) => setFlightOutInput(e.target.value)}
                    placeholder="Flight Pergi (SV-819)"
                    className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                  />
                  <input
                    type="text"
                    value={seatNumInput}
                    onChange={(e) => setSeatNumInput(e.target.value)}
                    placeholder="Kursi (misal 24A)"
                    className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                  />
                </div>
                <input
                  type="text"
                  value={gatheringInput}
                  onChange={(e) => setGatheringInput(e.target.value)}
                  placeholder="Jam & lokasi kumpul bandara"
                  className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                />
                <input
                  type="text"
                  value={adminNotesInput}
                  onChange={(e) => setAdminNotesInput(e.target.value)}
                  placeholder="Catatan tambahan admin untuk jamaah"
                  className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                />
              </div>

              <button
                type="button"
                disabled={busy}
                onClick={handleSaveBookingUpdate}
                className="w-full min-h-[44px] px-4 py-2.5 rounded-xl bg-[#047857] hover:bg-[#065F46] disabled:opacity-50 text-white font-bold cursor-pointer"
              >
                {busy ? 'Menyimpan...' : 'Simpan Pembaruan Jamaah'}
              </button>
            </div>
          ) : bookings.length === 0 ? (
            <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-5 text-center text-xs text-[#4D6659] dark:text-[#9CC2AE]">
              Belum ada pemesanan paket umroh dari jamaah.
            </div>
          ) : (
            bookings.map((b) => {
              const r = computeUmrahReadiness(b);
              return (
                <div
                  key={b.id}
                  className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3.5 space-y-2 text-xs"
                >
                  <div className="flex items-start justify-between gap-2">
                    <div className="min-w-0">
                      <p className="text-[11px] font-bold text-[#B45309] dark:text-[#FCD34D]">
                        {b.bookingCode} · {b.pilgrimName} ({b.paxCount} pax)
                      </p>
                      <p className="font-bold truncate">{b.packageTitle}</p>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] tabular-nums">
                        Terbayar {formatIdr(b.paidAmountIdr)} /{' '}
                        {formatIdr(b.totalPriceIdr)} · Sisa{' '}
                        {formatIdr(b.remainingAmountIdr)}
                      </p>
                      <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] tabular-nums">
                        Status: {UMRAH_PAYMENT_STATUS_META[b.paymentStatus].shortLabel} · Syarat {r.docsReadyCount}/{r.docsTotalCount} · Visa:{' '}
                        {UMRAH_VISA_STATUS_LABELS[b.visaStatus]} · Tiket:{' '}
                        {UMRAH_TICKET_STATUS_LABELS[b.ticketStatus]}
                      </p>
                      {b.reportedPaymentAmountIdr > 0 &&
                        (b.paymentProofNote || b.paymentProofImageUrl) && (
                          <div className="mt-1 flex items-center gap-1.5 flex-wrap">
                            <span className="inline-block px-2 py-0.5 rounded-md bg-sky-100 dark:bg-sky-900/60 text-sky-800 dark:text-sky-200 text-[10px] font-bold tabular-nums">
                              Cek Bukti Bayar: {formatIdr(b.reportedPaymentAmountIdr)}
                            </span>
                            {b.paymentProofImageUrl && (
                              <button
                                type="button"
                                onClick={() =>
                                  setPreviewReceiptUrl(b.paymentProofImageUrl || null)
                                }
                                className="inline-flex items-center gap-1 px-2 py-0.5 rounded-md bg-emerald-100 dark:bg-emerald-900/60 text-emerald-800 dark:text-emerald-200 text-[10px] font-bold cursor-pointer"
                              >
                                <ImageIcon className="w-3 h-3" />
                                <span>Foto Struk</span>
                              </button>
                            )}
                          </div>
                        )}
                    </div>
                    <button
                      type="button"
                      onClick={() => openBookingEditor(b)}
                      className="px-3 py-1.5 rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B] text-[#047857] dark:text-[#6EE7B7] text-[11px] font-bold shrink-0 cursor-pointer"
                    >
                      Kelola
                    </button>
                  </div>
                </div>
              );
            })
          )}
        </div>
      )}

      {subTab === 'packages' && (
        <div className="space-y-3">
          <div className="flex gap-2">
            <button
              type="button"
              onClick={() => {
                setIsNewPkg(true);
                setEditingPkg({ ...EMPTY_PKG_FORM });
              }}
              className="flex-1 min-h-[40px] px-3 rounded-xl bg-[#047857] text-white text-xs font-bold flex items-center justify-center gap-1.5 cursor-pointer"
            >
              <Plus className="w-3.5 h-3.5" />
              <span>Tambah Paket</span>
            </button>
            <button
              type="button"
              disabled={busy}
              onClick={handleSeedPackages}
              className="min-h-[40px] px-3 rounded-xl bg-[#FFFBEB] dark:bg-[#451A03]/60 border border-[#F59E0B] text-[#B45309] dark:text-[#FCD34D] text-xs font-bold flex items-center gap-1.5 cursor-pointer"
            >
              <Database className="w-3.5 h-3.5" />
              <span>Isi 4 Paket Awal</span>
            </button>
          </div>

          {editingPkg && (
            <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#047857] p-4 space-y-2.5 text-xs">
              <div className="flex items-center justify-between">
                <p className="font-bold text-sm">
                  {isNewPkg ? 'Buat Paket Umroh Baru' : `Edit ${editingPkg.code}`}
                </p>
                <button
                  type="button"
                  onClick={() => setEditingPkg(null)}
                  className="text-[11px] font-semibold text-[#4D6659] cursor-pointer"
                >
                  Batal
                </button>
              </div>
              <div className="grid grid-cols-2 gap-2">
                <input
                  type="text"
                  value={editingPkg.code}
                  onChange={(e) =>
                    setEditingPkg({ ...editingPkg, code: e.target.value })
                  }
                  placeholder="Kode (UMR-REG9)"
                  className="min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                />
                <select
                  value={editingPkg.packageType}
                  onChange={(e) =>
                    setEditingPkg({
                      ...editingPkg,
                      packageType: e.target.value as UmrahPackageType,
                    })
                  }
                  className="min-h-[38px] px-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                >
                  {(Object.keys(UMRAH_PACKAGE_TYPE_LABELS) as UmrahPackageType[]).map(
                    (t) => (
                      <option key={t} value={t}>
                        {UMRAH_PACKAGE_TYPE_LABELS[t]}
                      </option>
                    )
                  )}
                </select>
              </div>
              <input
                type="text"
                value={editingPkg.title}
                onChange={(e) =>
                  setEditingPkg({ ...editingPkg, title: e.target.value })
                }
                placeholder="Nama Paket Umroh"
                className="w-full min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
              />
              <div className="grid grid-cols-3 gap-2">
                <div>
                  <label className="text-[10px] font-semibold">Quad (Rp)</label>
                  <input
                    type="number"
                    value={editingPkg.priceQuadIdr}
                    onChange={(e) =>
                      setEditingPkg({
                        ...editingPkg,
                        priceQuadIdr: Number(e.target.value) || 0,
                      })
                    }
                    className="w-full min-h-[36px] px-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] tabular-nums"
                  />
                </div>
                <div>
                  <label className="text-[10px] font-semibold">Triple (Rp)</label>
                  <input
                    type="number"
                    value={editingPkg.priceTripleIdr}
                    onChange={(e) =>
                      setEditingPkg({
                        ...editingPkg,
                        priceTripleIdr: Number(e.target.value) || 0,
                      })
                    }
                    className="w-full min-h-[36px] px-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] tabular-nums"
                  />
                </div>
                <div>
                  <label className="text-[10px] font-semibold">Double (Rp)</label>
                  <input
                    type="number"
                    value={editingPkg.priceDoubleIdr}
                    onChange={(e) =>
                      setEditingPkg({
                        ...editingPkg,
                        priceDoubleIdr: Number(e.target.value) || 0,
                      })
                    }
                    className="w-full min-h-[36px] px-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] tabular-nums"
                  />
                </div>
              </div>
              <div className="grid grid-cols-2 gap-2">
                <input
                  type="text"
                  value={editingPkg.departureDateLabel}
                  onChange={(e) =>
                    setEditingPkg({
                      ...editingPkg,
                      departureDateLabel: e.target.value,
                    })
                  }
                  placeholder="Tgl Berangkat (18 Okt 2026)"
                  className="min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                />
                <input
                  type="text"
                  value={editingPkg.airlineName}
                  onChange={(e) =>
                    setEditingPkg({ ...editingPkg, airlineName: e.target.value })
                  }
                  placeholder="Maskapai"
                  className="min-h-[38px] px-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                />
              </div>
              <button
                type="button"
                disabled={busy}
                onClick={handleSavePackage}
                className="w-full min-h-[42px] rounded-xl bg-[#047857] text-white font-bold cursor-pointer"
              >
                {busy ? 'Menyimpan...' : 'Simpan Paket Umroh'}
              </button>
            </div>
          )}

          {packages.map((p) => (
            <div
              key={p.id}
              className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3.5 flex items-center justify-between gap-2 text-xs"
            >
              <div className="min-w-0">
                <p className="text-[10px] font-bold text-[#B45309] dark:text-[#FCD34D]">
                  {p.code} · {UMRAH_PACKAGE_TYPE_LABELS[p.packageType]} ·{' '}
                  {p.durationDays}H
                </p>
                <p className="font-bold truncate">{p.title}</p>
                <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] tabular-nums">
                  Mulai {formatIdr(p.priceQuadIdr)} · {p.departureDateLabel}
                </p>
              </div>
              <div className="flex items-center gap-1 shrink-0">
                <button
                  type="button"
                  onClick={() => {
                    setIsNewPkg(false);
                    setEditingPkg(p);
                  }}
                  aria-label="Edit Paket"
                  className="p-2 rounded-lg bg-[#ECFDF5] dark:bg-[#064E3B] text-[#047857] dark:text-[#6EE7B7] cursor-pointer"
                >
                  <Pencil className="w-3.5 h-3.5" />
                </button>
                <button
                  type="button"
                  onClick={() => handleDeletePackage(p.id)}
                  aria-label="Hapus Paket"
                  className="p-2 rounded-lg bg-red-50 dark:bg-red-950/60 text-red-600 dark:text-red-300 cursor-pointer"
                >
                  <Trash2 className="w-3.5 h-3.5" />
                </button>
              </div>
            </div>
          ))}
        </div>
      )}

      {previewReceiptUrl && (
        <div
          role="dialog"
          aria-modal="true"
          className="fixed inset-0 z-50 bg-black/75 backdrop-blur-xs flex items-center justify-center p-4"
          onClick={() => setPreviewReceiptUrl(null)}
        >
          <div
            className="w-full max-w-md rounded-2xl bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3 space-y-2.5"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between gap-2">
              <p className="text-xs font-bold">Foto Bukti Transfer Jamaah</p>
              <button
                type="button"
                onClick={() => setPreviewReceiptUrl(null)}
                aria-label="Tutup foto struk"
                className="p-1.5 rounded-lg hover:bg-[#F4F8F5] dark:hover:bg-[#132E24] cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            <img
              src={previewReceiptUrl}
              alt="Foto bukti transfer jamaah"
              className="w-full max-h-[70vh] object-contain rounded-xl bg-black/5"
            />
          </div>
        </div>
      )}
    </div>
  );
}
