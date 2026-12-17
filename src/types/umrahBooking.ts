export type UmrahPackageType =
  | 'REGULER'
  | 'PLUS_WISATA'
  | 'VIP_RAMADHAN'
  | 'PRIVATE_KELUARGA'
  | 'HAJI_KHUSUS';

export type UmrahRoomType = 'QUAD' | 'TRIPLE' | 'DOUBLE';

export type UmrahInstallmentPlanType = 'FULL' | 'DP_CICILAN';

export type UmrahPaymentStatus =
  | 'UNPAID'
  | 'PENDING_VERIFICATION'
  | 'DP_PAID'
  | 'INSTALLMENT'
  | 'PAID_FULL'
  | 'CANCELED';

export type UmrahBookingStatus =
  | 'BOOKED'
  | 'WAITING_DOCS'
  | 'READY_TO_DEPART'
  | 'DEPARTED'
  | 'COMPLETED'
  | 'CANCELED';

export type UmrahDocItemStatus = 'MISSING' | 'SUBMITTED' | 'VERIFIED' | 'ISSUE';

export type UmrahVisaStatus = 'NOT_APPLIED' | 'PROCESSING' | 'ISSUED' | 'REJECTED';

export type UmrahTicketStatus = 'NOT_ISSUED' | 'BOOKED_PNR' | 'ISSUED';

export interface UmrahPackage {
  id: string;
  code: string;
  title: string;
  packageType: UmrahPackageType;
  durationDays: number;
  airlineName: string;
  departureCity: string;
  departureAirport: string;
  departureDateLabel: string;
  returnDateLabel: string;
  gatheringTimeLabel: string;
  kloterCode: string;
  linkedRoomId: string;
  hotelMakkah: string;
  hotelMadinah: string;
  mutawwifName: string;
  priceQuadIdr: number;
  priceTripleIdr: number;
  priceDoubleIdr: number;
  minDpIdr: number;
  installmentMonthsMax: number;
  quotaTotal: number;
  quotaRemaining: number;
  highlights: string[];
  isFeatured: boolean;
  active: boolean;
  updatedByUid?: string;
  createdAtMs?: number;
  updatedAtMs?: number;
}

export interface UmrahBooking {
  id: string;
  bookingCode: string;
  pilgrimUid: string;
  pilgrimName: string;
  pilgrimEmail: string;
  pilgrimPhone: string;
  packageId: string;
  packageCode: string;
  packageTitle: string;
  packageType: UmrahPackageType;
  roomType: UmrahRoomType;
  paxCount: number;
  totalPriceIdr: number;
  dpAmountIdr: number;
  paidAmountIdr: number;
  remainingAmountIdr: number;
  installmentPlanType: UmrahInstallmentPlanType;
  installmentTargetCount: number;
  paidInstallmentCount: number;
  nextDueDateLabel: string;
  paymentStatus: UmrahPaymentStatus;
  paymentMethod: string;
  reportedPaymentAmountIdr: number;
  paymentProofNote: string;
  paymentProofImageUrl?: string;
  paymentVerifiedNote: string;
  bookingStatus: UmrahBookingStatus;
  passportStatus: UmrahDocItemStatus;
  passportNumber: string;
  passportExpiryLabel: string;
  visaStatus: UmrahVisaStatus;
  visaNumber: string;
  vaccineStatus: UmrahDocItemStatus;
  vaccineTypeNote: string;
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
  pilgrimNote: string;
  adminNotes: string;
  createdAtMs: number;
  createdAtLabel: string;
  updatedAtLabel: string;
}

export interface UmrahReadinessSummary {
  docsReadyCount: number;
  docsTotalCount: number;
  paymentProgressPercent: number;
  projectedPaymentPercent: number;
  hasPendingPaymentProof: boolean;
  pendingPaymentAmountIdr: number;
  estimatedRemainingAfterPendingIdr: number;
  isPaymentSettled: boolean;
  isTicketIssued: boolean;
  isVisaIssued: boolean;
}
