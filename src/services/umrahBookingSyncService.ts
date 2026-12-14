import {
  collection,
  deleteDoc,
  doc,
  limit,
  onSnapshot,
  query,
  serverTimestamp,
  setDoc,
  Timestamp,
  updateDoc,
  where,
  writeBatch,
} from 'firebase/firestore';
import { auth, db, ensureCloudSignedInUser } from '../firebase';
import { STARTER_UMRAH_PACKAGES } from '../data/umrahPackagesSeed';
import {
  UmrahBooking,
  UmrahBookingStatus,
  UmrahDocItemStatus,
  UmrahInstallmentPlanType,
  UmrahPackage,
  UmrahPackageType,
  UmrahPaymentStatus,
  UmrahRoomType,
  UmrahTicketStatus,
  UmrahVisaStatus,
} from '../types/umrahBooking';

enum OperationType {
  CREATE = 'create',
  UPDATE = 'update',
  DELETE = 'delete',
  LIST = 'list',
  GET = 'get',
  WRITE = 'write',
}

interface FirestoreErrorInfo {
  error: string;
  operationType: OperationType;
  path: string | null;
  authInfo: {
    userId?: string | null;
    email?: string | null;
    emailVerified?: boolean | null;
    isAnonymous?: boolean | null;
    tenantId?: string | null;
    providerInfo?: {
      providerId?: string | null;
      email?: string | null;
    }[];
  };
}

function handleFirestoreError(
  error: unknown,
  operationType: OperationType,
  path: string | null
): never {
  const errInfo: FirestoreErrorInfo = {
    error: error instanceof Error ? error.message : String(error),
    operationType,
    path,
    authInfo: {
      userId: auth.currentUser?.uid,
      email: auth.currentUser?.email,
      emailVerified: auth.currentUser?.emailVerified,
      isAnonymous: auth.currentUser?.isAnonymous,
      tenantId: auth.currentUser?.tenantId,
      providerInfo:
        auth.currentUser?.providerData?.map((p) => ({
          providerId: p.providerId,
          email: p.email,
        })) || [],
    },
  };
  console.error('Firestore Error:', JSON.stringify(errInfo));
  throw new Error(JSON.stringify(errInfo));
}

function toTimestampMs(val: unknown): number {
  if (val instanceof Timestamp) return val.toMillis();
  if (typeof val === 'number' && Number.isFinite(val)) return val;
  return 0;
}

function toDateTimeLabel(val: unknown, fallback = 'Baru saja'): string {
  if (!(val instanceof Timestamp)) return fallback;
  return val.toDate().toLocaleString('id-ID', {
    day: '2-digit',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
  });
}

function normalizePackageType(raw: unknown): UmrahPackageType {
  const v = String(raw || '').toUpperCase();
  if (
    v === 'PLUS_WISATA' ||
    v === 'VIP_RAMADHAN' ||
    v === 'PRIVATE_KELUARGA' ||
    v === 'HAJI_KHUSUS'
  ) {
    return v;
  }
  return 'REGULER';
}

function normalizeRoomType(raw: unknown): UmrahRoomType {
  const v = String(raw || '').toUpperCase();
  if (v === 'TRIPLE' || v === 'DOUBLE') return v;
  return 'QUAD';
}

function normalizePaymentStatus(raw: unknown): UmrahPaymentStatus {
  const v = String(raw || '').toUpperCase();
  if (
    v === 'PENDING_VERIFICATION' ||
    v === 'DP_PAID' ||
    v === 'INSTALLMENT' ||
    v === 'PAID_FULL' ||
    v === 'CANCELED'
  ) {
    return v;
  }
  return 'UNPAID';
}

function normalizeBookingStatus(raw: unknown): UmrahBookingStatus {
  const v = String(raw || '').toUpperCase();
  if (
    v === 'WAITING_DOCS' ||
    v === 'READY_TO_DEPART' ||
    v === 'DEPARTED' ||
    v === 'COMPLETED' ||
    v === 'CANCELED'
  ) {
    return v;
  }
  return 'BOOKED';
}

function normalizeDocStatus(raw: unknown): UmrahDocItemStatus {
  const v = String(raw || '').toUpperCase();
  if (v === 'SUBMITTED' || v === 'VERIFIED' || v === 'ISSUE') return v;
  return 'MISSING';
}

function normalizeVisaStatus(raw: unknown): UmrahVisaStatus {
  const v = String(raw || '').toUpperCase();
  if (v === 'PROCESSING' || v === 'ISSUED' || v === 'REJECTED') return v;
  return 'NOT_APPLIED';
}

function normalizeTicketStatus(raw: unknown): UmrahTicketStatus {
  const v = String(raw || '').toUpperCase();
  if (v === 'BOOKED_PNR' || v === 'ISSUED') return v;
  return 'NOT_ISSUED';
}

function mapDocToUmrahPackage(
  id: string,
  d: Record<string, unknown>
): UmrahPackage {
  return {
    id: String(d.id || id),
    code: String(d.code || id.toUpperCase()),
    title: String(d.title || 'Paket Umroh'),
    packageType: normalizePackageType(d.packageType),
    durationDays: Math.max(1, Math.round(Number(d.durationDays ?? 9))),
    airlineName: String(d.airlineName || 'Saudia Airlines'),
    departureCity: String(d.departureCity || 'Jakarta (CGK)'),
    departureAirport: String(d.departureAirport || ''),
    departureDateLabel: String(d.departureDateLabel || ''),
    returnDateLabel: String(d.returnDateLabel || ''),
    gatheringTimeLabel: String(d.gatheringTimeLabel || ''),
    kloterCode: String(d.kloterCode || ''),
    linkedRoomId: String(d.linkedRoomId || ''),
    hotelMakkah: String(d.hotelMakkah || ''),
    hotelMadinah: String(d.hotelMadinah || ''),
    mutawwifName: String(d.mutawwifName || ''),
    priceQuadIdr: Math.max(0, Math.round(Number(d.priceQuadIdr ?? 0))),
    priceTripleIdr: Math.max(0, Math.round(Number(d.priceTripleIdr ?? 0))),
    priceDoubleIdr: Math.max(0, Math.round(Number(d.priceDoubleIdr ?? 0))),
    minDpIdr: Math.max(0, Math.round(Number(d.minDpIdr ?? 0))),
    installmentMonthsMax: Math.max(0, Math.round(Number(d.installmentMonthsMax ?? 6))),
    quotaTotal: Math.max(0, Math.round(Number(d.quotaTotal ?? 40))),
    quotaRemaining: Math.max(0, Math.round(Number(d.quotaRemaining ?? 0))),
    highlights: Array.isArray(d.highlights)
      ? d.highlights.map((x) => String(x)).filter(Boolean).slice(0, 8)
      : [],
    isFeatured: Boolean(d.isFeatured),
    active: d.active !== false,
    updatedByUid: typeof d.updatedByUid === 'string' ? d.updatedByUid : undefined,
    createdAtMs: toTimestampMs(d.createdAt),
    updatedAtMs: toTimestampMs(d.updatedAt),
  };
}

function mapDocToUmrahBooking(
  id: string,
  d: Record<string, unknown>
): UmrahBooking {
  const totalPriceIdr = Math.max(0, Math.round(Number(d.totalPriceIdr ?? 0)));
  const paidAmountIdr = Math.max(0, Math.round(Number(d.paidAmountIdr ?? 0)));
  const remainingAmountIdr = Math.max(
    0,
    Math.round(Number(d.remainingAmountIdr ?? Math.max(0, totalPriceIdr - paidAmountIdr)))
  );
  return {
    id: String(d.id || id),
    bookingCode: String(d.bookingCode || id),
    pilgrimUid: String(d.pilgrimUid || ''),
    pilgrimName: String(d.pilgrimName || 'Jamaah Umroh'),
    pilgrimEmail: String(d.pilgrimEmail || ''),
    pilgrimPhone: String(d.pilgrimPhone || ''),
    packageId: String(d.packageId || ''),
    packageCode: String(d.packageCode || ''),
    packageTitle: String(d.packageTitle || 'Paket Umroh'),
    packageType: normalizePackageType(d.packageType),
    roomType: normalizeRoomType(d.roomType),
    paxCount: Math.max(1, Math.round(Number(d.paxCount ?? 1))),
    totalPriceIdr,
    dpAmountIdr: Math.max(0, Math.round(Number(d.dpAmountIdr ?? 0))),
    paidAmountIdr,
    remainingAmountIdr,
    installmentPlanType:
      String(d.installmentPlanType || '') === 'FULL' ? 'FULL' : 'DP_CICILAN',
    installmentTargetCount: Math.max(1, Math.round(Number(d.installmentTargetCount ?? 1))),
    paidInstallmentCount: Math.max(0, Math.round(Number(d.paidInstallmentCount ?? 0))),
    nextDueDateLabel: String(d.nextDueDateLabel || ''),
    paymentStatus: normalizePaymentStatus(d.paymentStatus),
    paymentMethod: String(d.paymentMethod || ''),
    reportedPaymentAmountIdr: Math.max(
      0,
      Math.round(Number(d.reportedPaymentAmountIdr ?? 0))
    ),
    paymentProofNote: String(d.paymentProofNote || ''),
    paymentVerifiedNote: String(d.paymentVerifiedNote || ''),
    bookingStatus: normalizeBookingStatus(d.bookingStatus),
    passportStatus: normalizeDocStatus(d.passportStatus),
    passportNumber: String(d.passportNumber || ''),
    passportExpiryLabel: String(d.passportExpiryLabel || ''),
    visaStatus: normalizeVisaStatus(d.visaStatus),
    visaNumber: String(d.visaNumber || ''),
    vaccineStatus: normalizeDocStatus(d.vaccineStatus),
    vaccineTypeNote: String(d.vaccineTypeNote || ''),
    ktpKkStatus: normalizeDocStatus(d.ktpKkStatus),
    photoStatus: normalizeDocStatus(d.photoStatus),
    manasikEquipmentReady: Boolean(d.manasikEquipmentReady),
    documentAdminNote: String(d.documentAdminNote || ''),
    kloterCode: String(d.kloterCode || ''),
    linkedRoomId: String(d.linkedRoomId || ''),
    departureDateLabel: String(d.departureDateLabel || ''),
    returnDateLabel: String(d.returnDateLabel || ''),
    departureAirport: String(d.departureAirport || ''),
    gatheringTimeLabel: String(d.gatheringTimeLabel || ''),
    hotelMakkah: String(d.hotelMakkah || ''),
    hotelMadinah: String(d.hotelMadinah || ''),
    mutawwifName: String(d.mutawwifName || ''),
    ticketStatus: normalizeTicketStatus(d.ticketStatus),
    airlineName: String(d.airlineName || ''),
    bookingPnrCode: String(d.bookingPnrCode || ''),
    flightNumberOut: String(d.flightNumberOut || ''),
    flightNumberReturn: String(d.flightNumberReturn || ''),
    ticketNumber: String(d.ticketNumber || ''),
    seatNumber: String(d.seatNumber || ''),
    pilgrimNote: String(d.pilgrimNote || ''),
    adminNotes: String(d.adminNotes || ''),
    createdAtMs: toTimestampMs(d.createdAt),
    createdAtLabel: toDateTimeLabel(d.createdAt, 'Baru saja'),
    updatedAtLabel: toDateTimeLabel(d.updatedAt, 'Baru saja'),
  };
}

export function subscribeToUmrahPackages(
  onUpdate: (packages: UmrahPackage[], loaded: boolean) => void,
  onError?: (msg: string) => void
): () => void {
  if (!auth.currentUser) {
    onUpdate([], true);
    return () => {};
  }
  const path = 'umrah_packages';
  const q = query(collection(db, path), limit(40));
  return onSnapshot(
    q,
    (snap) => {
      const items = snap.docs
        .map((d) => mapDocToUmrahPackage(d.id, d.data() as Record<string, unknown>))
        .sort((a, b) => Number(b.isFeatured) - Number(a.isFeatured));
      onUpdate(items, true);
    },
    (err) => {
      onError?.(err.message);
      onUpdate([], true);
    }
  );
}

export function subscribeToMyUmrahBookings(
  uid: string,
  onUpdate: (bookings: UmrahBooking[]) => void,
  onError?: (msg: string) => void
): () => void {
  if (!uid) {
    onUpdate([]);
    return () => {};
  }
  const path = 'umrah_bookings';
  const q = query(
    collection(db, path),
    where('pilgrimUid', '==', uid),
    limit(20)
  );
  return onSnapshot(
    q,
    (snap) => {
      const list = snap.docs
        .map((d) => mapDocToUmrahBooking(d.id, d.data() as Record<string, unknown>))
        .sort((a, b) => b.createdAtMs - a.createdAtMs);
      onUpdate(list);
    },
    (err) => {
      onError?.(err.message);
      onUpdate([]);
    }
  );
}

export function subscribeToAllUmrahBookings(
  onUpdate: (bookings: UmrahBooking[]) => void,
  onError?: (msg: string) => void
): () => void {
  const path = 'umrah_bookings';
  const q = query(collection(db, path), limit(100));
  return onSnapshot(
    q,
    (snap) => {
      const list = snap.docs
        .map((d) => mapDocToUmrahBooking(d.id, d.data() as Record<string, unknown>))
        .sort((a, b) => b.createdAtMs - a.createdAtMs);
      onUpdate(list);
    },
    (err) => {
      onError?.(err.message);
      onUpdate([]);
    }
  );
}

export async function createUmrahBooking(input: {
  pilgrimName: string;
  pilgrimEmail: string;
  pilgrimPhone: string;
  selectedPackage: UmrahPackage;
  roomType: UmrahRoomType;
  paxCount: number;
  installmentPlanType: UmrahInstallmentPlanType;
  installmentTargetCount: number;
  paymentMethod: string;
  reportedPaymentAmountIdr: number;
  paymentProofNote: string;
  passportNumber: string;
  passportExpiryLabel: string;
  vaccineTypeNote: string;
  pilgrimNote: string;
}): Promise<UmrahBooking> {
  const user = await ensureCloudSignedInUser();
  const uid = user.uid;
  const now = Date.now();
  const randHex = Math.random()
    .toString(36)
    .slice(2, 8)
    .padEnd(6, 'X')
    .toUpperCase();
  const id = `ubk-${now}-${randHex.toLowerCase()}`;
  const bookingCode = `BK-${randHex}`;

  const pkg = input.selectedPackage;
  const paxCount = Math.max(1, Math.min(12, Math.round(input.paxCount || 1)));
  const unitPrice =
    input.roomType === 'DOUBLE'
      ? pkg.priceDoubleIdr
      : input.roomType === 'TRIPLE'
        ? pkg.priceTripleIdr
        : pkg.priceQuadIdr;
  const totalPriceIdr = Math.max(0, unitPrice * paxCount);
  const dpAmountIdr =
    input.installmentPlanType === 'FULL'
      ? totalPriceIdr
      : Math.min(totalPriceIdr, Math.max(0, pkg.minDpIdr * paxCount));
  const installmentTargetCount =
    input.installmentPlanType === 'FULL'
      ? 1
      : Math.max(2, Math.min(36, Math.round(input.installmentTargetCount || 4)));

  const cleanPassportNum = input.passportNumber.trim().slice(0, 32);
  const cleanVaccineNote = input.vaccineTypeNote.trim().slice(0, 80);
  const passportStatus: UmrahDocItemStatus = cleanPassportNum ? 'SUBMITTED' : 'MISSING';
  const vaccineStatus: UmrahDocItemStatus = cleanVaccineNote ? 'SUBMITTED' : 'MISSING';

  const cleanProofNote = input.paymentProofNote.trim().slice(0, 240);
  const hasInitialPaymentProof = cleanProofNote.length >= 3;
  const reportedAmount = hasInitialPaymentProof
    ? Math.max(
        1,
        Math.round(input.reportedPaymentAmountIdr || dpAmountIdr || totalPriceIdr)
      )
    : 0;
  const initialPaymentStatus: UmrahPaymentStatus = hasInitialPaymentProof
    ? 'PENDING_VERIFICATION'
    : 'UNPAID';

  const payload = {
    id,
    bookingCode,
    pilgrimUid: uid,
    pilgrimName: (input.pilgrimName.trim() || 'Jamaah Umroh').slice(0, 80),
    pilgrimEmail: (input.pilgrimEmail.trim() || user.email || '').slice(0, 160),
    pilgrimPhone: input.pilgrimPhone.trim().slice(0, 32),
    packageId: pkg.id.slice(0, 64),
    packageCode: pkg.code.slice(0, 32),
    packageTitle: pkg.title.slice(0, 120),
    packageType: pkg.packageType,
    roomType: input.roomType,
    paxCount,
    totalPriceIdr,
    dpAmountIdr,
    paidAmountIdr: 0,
    remainingAmountIdr: totalPriceIdr,
    installmentPlanType: input.installmentPlanType,
    installmentTargetCount,
    paidInstallmentCount: 0,
    nextDueDateLabel:
      input.installmentPlanType === 'DP_CICILAN'
        ? 'Menunggu Verifikasi DP'
        : 'Menunggu Pelunasan',
    paymentStatus: initialPaymentStatus,
    paymentMethod: input.paymentMethod.trim().slice(0, 60),
    reportedPaymentAmountIdr: reportedAmount,
    paymentProofNote: cleanProofNote,
    paymentVerifiedNote: '',
    bookingStatus: 'BOOKED' as UmrahBookingStatus,
    passportStatus,
    passportNumber: cleanPassportNum,
    passportExpiryLabel: input.passportExpiryLabel.trim().slice(0, 32),
    visaStatus: 'NOT_APPLIED' as UmrahVisaStatus,
    visaNumber: '',
    vaccineStatus,
    vaccineTypeNote: cleanVaccineNote,
    ktpKkStatus: 'MISSING' as UmrahDocItemStatus,
    photoStatus: 'MISSING' as UmrahDocItemStatus,
    manasikEquipmentReady: false,
    documentAdminNote: '',
    kloterCode: pkg.kloterCode.slice(0, 32),
    linkedRoomId: pkg.linkedRoomId.slice(0, 32),
    departureDateLabel: pkg.departureDateLabel.slice(0, 40),
    returnDateLabel: pkg.returnDateLabel.slice(0, 40),
    departureAirport: pkg.departureAirport.slice(0, 120),
    gatheringTimeLabel: pkg.gatheringTimeLabel.slice(0, 80),
    hotelMakkah: pkg.hotelMakkah.slice(0, 120),
    hotelMadinah: pkg.hotelMadinah.slice(0, 120),
    mutawwifName: pkg.mutawwifName.slice(0, 80),
    ticketStatus: 'NOT_ISSUED' as UmrahTicketStatus,
    airlineName: pkg.airlineName.slice(0, 80),
    bookingPnrCode: '',
    flightNumberOut: '',
    flightNumberReturn: '',
    ticketNumber: '',
    seatNumber: '',
    pilgrimNote: input.pilgrimNote.trim().slice(0, 240),
    adminNotes: '',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };

  const path = `umrah_bookings/${id}`;
  try {
    await setDoc(doc(db, 'umrah_bookings', id), payload);
  } catch (error) {
    handleFirestoreError(error, OperationType.CREATE, path);
  }

  return {
    ...payload,
    createdAtMs: now,
    createdAtLabel: 'Baru saja',
    updatedAtLabel: 'Baru saja',
  };
}

export async function pilgrimSubmitPaymentConfirmation(
  bookingId: string,
  input: {
    paymentMethod: string;
    reportedPaymentAmountIdr: number;
    paymentProofNote: string;
    pilgrimNote?: string;
  }
): Promise<void> {
  const path = `umrah_bookings/${bookingId}`;
  const cleanProofNote = input.paymentProofNote.trim().slice(0, 240);
  const safeAmount = Math.max(0, Math.round(input.reportedPaymentAmountIdr || 0));
  if (safeAmount <= 0) {
    throw new Error('Nominal pembayaran harus lebih dari Rp 0.');
  }
  if (cleanProofNote.length < 3) {
    throw new Error(
      'Masukkan nama pengirim atau nomor referensi bukti transfer minimal 3 karakter.'
    );
  }
  try {
    const updates: Record<string, unknown> = {
      paymentMethod: input.paymentMethod.trim().slice(0, 60),
      reportedPaymentAmountIdr: safeAmount,
      paymentProofNote: cleanProofNote,
      paymentStatus: 'PENDING_VERIFICATION' as UmrahPaymentStatus,
      updatedAt: serverTimestamp(),
    };
    if (typeof input.pilgrimNote === 'string') {
      updates.pilgrimNote = input.pilgrimNote.trim().slice(0, 240);
    }
    await updateDoc(doc(db, 'umrah_bookings', bookingId), updates);
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function pilgrimUpdateDocuments(
  bookingId: string,
  input: {
    pilgrimPhone: string;
    passportStatus: UmrahDocItemStatus;
    passportNumber: string;
    passportExpiryLabel: string;
    vaccineStatus: UmrahDocItemStatus;
    vaccineTypeNote: string;
    ktpKkStatus: UmrahDocItemStatus;
    photoStatus: UmrahDocItemStatus;
    manasikEquipmentReady: boolean;
    pilgrimNote: string;
  }
): Promise<void> {
  const path = `umrah_bookings/${bookingId}`;
  try {
    await updateDoc(doc(db, 'umrah_bookings', bookingId), {
      pilgrimPhone: input.pilgrimPhone.trim().slice(0, 32),
      passportStatus: input.passportStatus,
      passportNumber: input.passportNumber.trim().slice(0, 32),
      passportExpiryLabel: input.passportExpiryLabel.trim().slice(0, 32),
      vaccineStatus: input.vaccineStatus,
      vaccineTypeNote: input.vaccineTypeNote.trim().slice(0, 80),
      ktpKkStatus: input.ktpKkStatus,
      photoStatus: input.photoStatus,
      manasikEquipmentReady: Boolean(input.manasikEquipmentReady),
      pilgrimNote: input.pilgrimNote.trim().slice(0, 240),
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function pilgrimCancelUmrahBooking(
  bookingId: string,
  reason: string
): Promise<void> {
  const path = `umrah_bookings/${bookingId}`;
  try {
    await updateDoc(doc(db, 'umrah_bookings', bookingId), {
      bookingStatus: 'CANCELED',
      paymentStatus: 'CANCELED',
      pilgrimNote: (reason.trim() || 'Dibatalkan oleh jamaah.').slice(0, 240),
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function adminSaveUmrahPackage(
  adminUid: string,
  pkg: UmrahPackage,
  isNew: boolean
): Promise<void> {
  const cleanId = (
    pkg.id.trim().replace(/[^a-zA-Z0-9_-]/g, '') ||
    `umr-${Date.now().toString(36)}`
  ).slice(0, 64);
  const path = `umrah_packages/${cleanId}`;
  const payload = {
    id: cleanId,
    code: (pkg.code.trim() || cleanId.toUpperCase()).slice(0, 32),
    title: (pkg.title.trim() || 'Paket Umroh').slice(0, 120),
    packageType: pkg.packageType,
    durationDays: Math.max(1, Math.min(60, Math.round(pkg.durationDays || 9))),
    airlineName: (pkg.airlineName.trim() || 'Saudia Airlines').slice(0, 80),
    departureCity: (pkg.departureCity.trim() || 'Jakarta (CGK)').slice(0, 80),
    departureAirport: pkg.departureAirport.trim().slice(0, 120),
    departureDateLabel: pkg.departureDateLabel.trim().slice(0, 40),
    returnDateLabel: pkg.returnDateLabel.trim().slice(0, 40),
    gatheringTimeLabel: pkg.gatheringTimeLabel.trim().slice(0, 80),
    kloterCode: pkg.kloterCode.trim().slice(0, 32),
    linkedRoomId: pkg.linkedRoomId.trim().slice(0, 32),
    hotelMakkah: pkg.hotelMakkah.trim().slice(0, 120),
    hotelMadinah: pkg.hotelMadinah.trim().slice(0, 120),
    mutawwifName: pkg.mutawwifName.trim().slice(0, 80),
    priceQuadIdr: Math.max(0, Math.round(pkg.priceQuadIdr || 0)),
    priceTripleIdr: Math.max(0, Math.round(pkg.priceTripleIdr || 0)),
    priceDoubleIdr: Math.max(0, Math.round(pkg.priceDoubleIdr || 0)),
    minDpIdr: Math.max(0, Math.round(pkg.minDpIdr || 0)),
    installmentMonthsMax: Math.max(
      0,
      Math.min(36, Math.round(pkg.installmentMonthsMax || 6))
    ),
    quotaTotal: Math.max(0, Math.round(pkg.quotaTotal || 40)),
    quotaRemaining: Math.max(0, Math.round(pkg.quotaRemaining || 0)),
    highlights: (pkg.highlights || [])
      .map((s) => s.trim().slice(0, 80))
      .filter(Boolean)
      .slice(0, 8),
    isFeatured: Boolean(pkg.isFeatured),
    active: Boolean(pkg.active),
    updatedByUid: adminUid.slice(0, 128),
    updatedAt: serverTimestamp(),
  };

  try {
    if (isNew) {
      await setDoc(doc(db, 'umrah_packages', cleanId), {
        ...payload,
        createdAt: serverTimestamp(),
      });
    } else {
      await updateDoc(doc(db, 'umrah_packages', cleanId), payload);
    }
  } catch (error) {
    handleFirestoreError(
      error,
      isNew ? OperationType.CREATE : OperationType.UPDATE,
      path
    );
  }
}

export async function adminDeleteUmrahPackage(packageId: string): Promise<void> {
  const path = `umrah_packages/${packageId}`;
  try {
    await deleteDoc(doc(db, 'umrah_packages', packageId));
  } catch (error) {
    handleFirestoreError(error, OperationType.DELETE, path);
  }
}

export async function adminSeedInitialUmrahPackages(
  adminUid: string
): Promise<void> {
  const path = 'umrah_packages';
  try {
    const batch = writeBatch(db);
    for (const pkg of STARTER_UMRAH_PACKAGES) {
      batch.set(doc(db, 'umrah_packages', pkg.id), {
        ...pkg,
        updatedByUid: adminUid.slice(0, 128),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
    }
    await batch.commit();
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, path);
  }
}

export async function adminUpdateUmrahBooking(
  bookingId: string,
  updates: {
    paidAmountIdr: number;
    totalPriceIdr: number;
    paidInstallmentCount: number;
    installmentTargetCount: number;
    nextDueDateLabel: string;
    paymentStatus: UmrahPaymentStatus;
    reportedPaymentAmountIdr?: number;
    paymentProofNote?: string;
    paymentVerifiedNote: string;
    bookingStatus: UmrahBookingStatus;
    passportStatus: UmrahDocItemStatus;
    visaStatus: UmrahVisaStatus;
    visaNumber: string;
    vaccineStatus: UmrahDocItemStatus;
    ktpKkStatus: UmrahDocItemStatus;
    photoStatus: UmrahDocItemStatus;
    manasikEquipmentReady: boolean;
    documentAdminNote: string;
    kloterCode: string;
    linkedRoomId: string;
    departureDateLabel: string;
    returnDateLabel: string;
    departureAirport: string;
    gatheringTimeLabel: string;
    hotelMakkah: string;
    hotelMadinah: string;
    mutawwifName: string;
    ticketStatus: UmrahTicketStatus;
    airlineName: string;
    bookingPnrCode: string;
    flightNumberOut: string;
    flightNumberReturn: string;
    ticketNumber: string;
    seatNumber: string;
    adminNotes: string;
  }
): Promise<void> {
  const path = `umrah_bookings/${bookingId}`;
  const total = Math.max(0, Math.round(updates.totalPriceIdr || 0));
  const paid = Math.max(0, Math.round(updates.paidAmountIdr || 0));
  const remaining = Math.max(0, total - paid);
  const payload: Record<string, unknown> = {
    totalPriceIdr: total,
    paidAmountIdr: paid,
    remainingAmountIdr: remaining,
    paidInstallmentCount: Math.max(
      0,
      Math.min(36, Math.round(updates.paidInstallmentCount || 0))
    ),
    installmentTargetCount: Math.max(
      1,
      Math.min(36, Math.round(updates.installmentTargetCount || 1))
    ),
    nextDueDateLabel: updates.nextDueDateLabel.trim().slice(0, 40),
    paymentStatus: updates.paymentStatus,
    paymentVerifiedNote: updates.paymentVerifiedNote.trim().slice(0, 240),
    bookingStatus: updates.bookingStatus,
    passportStatus: updates.passportStatus,
    visaStatus: updates.visaStatus,
    visaNumber: updates.visaNumber.trim().slice(0, 40),
    vaccineStatus: updates.vaccineStatus,
    ktpKkStatus: updates.ktpKkStatus,
    photoStatus: updates.photoStatus,
    manasikEquipmentReady: Boolean(updates.manasikEquipmentReady),
    documentAdminNote: updates.documentAdminNote.trim().slice(0, 300),
    kloterCode: updates.kloterCode.trim().slice(0, 32),
    linkedRoomId: updates.linkedRoomId.trim().slice(0, 32),
    departureDateLabel: updates.departureDateLabel.trim().slice(0, 40),
    returnDateLabel: updates.returnDateLabel.trim().slice(0, 40),
    departureAirport: updates.departureAirport.trim().slice(0, 120),
    gatheringTimeLabel: updates.gatheringTimeLabel.trim().slice(0, 80),
    hotelMakkah: updates.hotelMakkah.trim().slice(0, 120),
    hotelMadinah: updates.hotelMadinah.trim().slice(0, 120),
    mutawwifName: updates.mutawwifName.trim().slice(0, 80),
    ticketStatus: updates.ticketStatus,
    airlineName: updates.airlineName.trim().slice(0, 80),
    bookingPnrCode: updates.bookingPnrCode.trim().toUpperCase().slice(0, 24),
    flightNumberOut: updates.flightNumberOut.trim().toUpperCase().slice(0, 24),
    flightNumberReturn: updates.flightNumberReturn.trim().toUpperCase().slice(0, 24),
    ticketNumber: updates.ticketNumber.trim().slice(0, 40),
    seatNumber: updates.seatNumber.trim().toUpperCase().slice(0, 24),
    adminNotes: updates.adminNotes.trim().slice(0, 300),
    updatedAt: serverTimestamp(),
  };
  if (typeof updates.reportedPaymentAmountIdr === 'number') {
    payload.reportedPaymentAmountIdr = Math.max(
      0,
      Math.round(updates.reportedPaymentAmountIdr)
    );
  }
  if (typeof updates.paymentProofNote === 'string') {
    payload.paymentProofNote = updates.paymentProofNote.trim().slice(0, 240);
  }
  try {
    await updateDoc(doc(db, 'umrah_bookings', bookingId), payload);
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}
