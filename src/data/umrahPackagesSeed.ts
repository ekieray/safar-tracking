import {
  UmrahBooking,
  UmrahBookingStatus,
  UmrahDocItemStatus,
  UmrahPackage,
  UmrahPackageType,
  UmrahPaymentStatus,
  UmrahReadinessSummary,
  UmrahRoomType,
  UmrahTicketStatus,
  UmrahVisaStatus,
} from '../types/umrahBooking';

export const UMRAH_PACKAGE_TYPE_LABELS: Record<UmrahPackageType, string> = {
  REGULER: 'Umroh Reguler',
  PLUS_WISATA: 'Umroh Plus Wisata',
  VIP_RAMADHAN: 'Umroh VIP / Ramadhan',
  PRIVATE_KELUARGA: 'Private Keluarga',
  HAJI_KHUSUS: 'Haji Khusus / Furoda',
};

export const UMRAH_ROOM_TYPE_LABELS: Record<UmrahRoomType, string> = {
  QUAD: 'Sekamar Berempat (Quad)',
  TRIPLE: 'Sekamar Bertiga (Triple)',
  DOUBLE: 'Sekamar Berdua (Double)',
};

export const UMRAH_PAYMENT_STATUS_META: Record<
  UmrahPaymentStatus,
  { label: string; shortLabel: string }
> = {
  UNPAID: { label: 'Belum Ada Pembayaran', shortLabel: 'Belum Bayar' },
  PENDING_VERIFICATION: {
    label: 'Menunggu Verifikasi Pembayaran Admin',
    shortLabel: 'Menunggu Verifikasi',
  },
  DP_PAID: { label: 'DP Terverifikasi · Cicilan', shortLabel: 'DP Masuk' },
  INSTALLMENT: { label: 'Cicilan Berjalan', shortLabel: 'Cicilan' },
  PAID_FULL: { label: 'Lunas 100%', shortLabel: 'Lunas' },
  CANCELED: { label: 'Dibatalkan', shortLabel: 'Batal' },
};

export const UMRAH_BOOKING_STATUS_LABELS: Record<UmrahBookingStatus, string> = {
  BOOKED: 'Terpesan · Menunggu DP / Berkas',
  WAITING_DOCS: 'Melengkapi Syarat & Dokumen',
  READY_TO_DEPART: 'Siap Berangkat',
  DEPARTED: 'Sedang Dalam Perjalanan',
  COMPLETED: 'Selesai Ibadah',
  CANCELED: 'Dibatalkan',
};

export const UMRAH_DOC_STATUS_LABELS: Record<UmrahDocItemStatus, string> = {
  MISSING: 'Belum Ada',
  SUBMITTED: 'Terkirim · Dicek Admin',
  VERIFIED: 'Terverifikasi',
  ISSUE: 'Perlu Perbaikan',
};

export const UMRAH_VISA_STATUS_LABELS: Record<UmrahVisaStatus, string> = {
  NOT_APPLIED: 'Belum Diajukan',
  PROCESSING: 'Sedang Diproses Muassasah',
  ISSUED: 'Visa Terbit',
  REJECTED: 'Perlu Revisi Berkas Visa',
};

export const UMRAH_TICKET_STATUS_LABELS: Record<UmrahTicketStatus, string> = {
  NOT_ISSUED: 'Tiket Belum Terbit',
  BOOKED_PNR: 'Booking PNR Terkonfirmasi',
  ISSUED: 'E-Tiket Sudah Terbit',
};

export function resolvePackageUnitPrice(
  pkg: Pick<UmrahPackage, 'priceQuadIdr' | 'priceTripleIdr' | 'priceDoubleIdr'>,
  roomType: UmrahRoomType
): number {
  if (roomType === 'DOUBLE') return pkg.priceDoubleIdr;
  if (roomType === 'TRIPLE') return pkg.priceTripleIdr;
  return pkg.priceQuadIdr;
}

export function computeUmrahReadiness(booking: UmrahBooking): UmrahReadinessSummary {
  const docStatuses: UmrahDocItemStatus[] = [
    booking.passportStatus,
    booking.vaccineStatus,
    booking.ktpKkStatus,
    booking.photoStatus,
  ];
  const docsReadyCount =
    docStatuses.filter((s) => s === 'VERIFIED').length +
    (booking.visaStatus === 'ISSUED' ? 1 : 0) +
    (booking.manasikEquipmentReady ? 1 : 0);
  const docsTotalCount = 6; // Paspor, Visa, Vaksin, KTP/KK, Pas Foto, Perlengkapan/Manasik
  const paymentProgressPercent =
    booking.totalPriceIdr > 0
      ? Math.min(
          100,
          Math.max(0, Math.round((booking.paidAmountIdr / booking.totalPriceIdr) * 100))
        )
      : 0;
  const verifiedRemainingIdr = Math.max(
    0,
    booking.totalPriceIdr > 0
      ? Math.min(booking.totalPriceIdr, booking.remainingAmountIdr)
      : booking.remainingAmountIdr
  );
  const hasPendingPaymentProof =
    booking.reportedPaymentAmountIdr > 0 &&
    booking.paymentProofNote.trim().length > 0 &&
    booking.paymentStatus !== 'PAID_FULL' &&
    booking.paymentStatus !== 'CANCELED';
  const pendingPaymentAmountIdr = hasPendingPaymentProof
    ? Math.min(verifiedRemainingIdr, Math.max(0, booking.reportedPaymentAmountIdr))
    : 0;
  const estimatedRemainingAfterPendingIdr = Math.max(
    0,
    verifiedRemainingIdr - pendingPaymentAmountIdr
  );
  const projectedPaymentPercent =
    booking.totalPriceIdr > 0
      ? Math.min(
          100,
          Math.max(
            0,
            Math.round(
              ((booking.paidAmountIdr + pendingPaymentAmountIdr) /
                booking.totalPriceIdr) *
                100
            )
          )
        )
      : 0;
  return {
    docsReadyCount,
    docsTotalCount,
    paymentProgressPercent,
    projectedPaymentPercent,
    hasPendingPaymentProof,
    pendingPaymentAmountIdr,
    estimatedRemainingAfterPendingIdr,
    isPaymentSettled:
      booking.paymentStatus === 'PAID_FULL' ||
      (booking.totalPriceIdr > 0 && booking.remainingAmountIdr <= 0),
    isTicketIssued: booking.ticketStatus === 'ISSUED',
    isVisaIssued: booking.visaStatus === 'ISSUED',
  };
}

export const STARTER_UMRAH_PACKAGES: UmrahPackage[] = [
  {
    id: 'umr-reguler-9h',
    code: 'UMR-REG9',
    title: 'Umroh Reguler Ekonomi 9 Hari',
    packageType: 'REGULER',
    durationDays: 9,
    airlineName: 'Saudia Airlines (Direct CGK - JED)',
    departureCity: 'Jakarta (CGK)',
    departureAirport: 'Bandara Soekarno-Hatta Terminal 3 Internasional',
    departureDateLabel: '18 Okt 2026',
    returnDateLabel: '26 Okt 2026',
    gatheringTimeLabel: '07:30 WIB · Lounge Gate E4',
    kloterCode: 'KLOTER-18A',
    linkedRoomId: 'UMR-8492',
    hotelMakkah: 'Olayan Ajyad Makkah (★4 · ±350m ke Haram)',
    hotelMadinah: 'Artal Al Munawwarah Madinah (★4 · ±200m ke Nabawi)',
    mutawwifName: 'Ustadz Ahmad Fauzi, Lc.',
    priceQuadIdr: 28900000,
    priceTripleIdr: 31400000,
    priceDoubleIdr: 34500000,
    minDpIdr: 5000000,
    installmentMonthsMax: 6,
    quotaTotal: 45,
    quotaRemaining: 14,
    highlights: [
      'Tiket PP Saudia Direct + Bagasi 2x23kg & Zamzam 5L',
      'Visa Umroh Resmi & Asuransi Perjalanan Safar',
      'Koper, Kain Ihram/Mukena, Buku Doa & Manasik GPS',
      'City Tour Makkah, Madinah & Ziarah Thaif',
    ],
    isFeatured: true,
    active: true,
  },
  {
    id: 'umr-turki-12h',
    code: 'UMR-TRK12',
    title: 'Umroh Plus Turki & Istanbul 12 Hari',
    packageType: 'PLUS_WISATA',
    durationDays: 12,
    airlineName: 'Turkish Airlines (CGK - IST - JED)',
    departureCity: 'Jakarta (CGK)',
    departureAirport: 'Bandara Soekarno-Hatta Terminal 3 Pintu 2',
    departureDateLabel: '05 Nov 2026',
    returnDateLabel: '16 Nov 2026',
    gatheringTimeLabel: '16:30 WIB · Hall Keberangkatan T3',
    kloterCode: 'KLOTER-05T',
    linkedRoomId: '',
    hotelMakkah: 'Swissôtel Al Maqam Makkah (★5 Pelataran Haram)',
    hotelMadinah: 'Pullman Zamzam Madinah (★5 Pintu Babussalam)',
    mutawwifName: 'Ustadz Ridwan Hakim, MA',
    priceQuadIdr: 39500000,
    priceTripleIdr: 42900000,
    priceDoubleIdr: 46800000,
    minDpIdr: 7500000,
    installmentMonthsMax: 8,
    quotaTotal: 35,
    quotaRemaining: 9,
    highlights: [
      '3 Hari City Tour Istanbul, Hagia Sophia & Selat Bosphorus',
      'Hotel Bintang 5 Pelataran Masjidil Haram & Nabawi',
      'Kereta Cepat Haramain Madinah – Makkah',
      'Visa Umroh + Visa Turki + Lounge Bandara',
    ],
    isFeatured: true,
    active: true,
  },
  {
    id: 'umr-vip-ramadhan',
    code: 'UMR-VIP10',
    title: 'Umroh VIP Awal Ramadhan 10 Hari',
    packageType: 'VIP_RAMADHAN',
    durationDays: 10,
    airlineName: 'Garuda Indonesia (Direct)',
    departureCity: 'Jakarta / Surabaya',
    departureAirport: 'Bandara Soekarno-Hatta Terminal 3 VIP',
    departureDateLabel: '19 Feb 2027',
    returnDateLabel: '28 Feb 2027',
    gatheringTimeLabel: '08:00 WIB · Sapphire Lounge T3',
    kloterCode: 'KLOTER-VIP1',
    linkedRoomId: '',
    hotelMakkah: 'Fairmont Makkah Clock Royal Tower (★5)',
    hotelMadinah: 'Anwar Al Madinah Mövenpick (★5)',
    mutawwifName: 'KH. Luthfi Bashori, Lc.',
    priceQuadIdr: 47500000,
    priceTripleIdr: 52000000,
    priceDoubleIdr: 58000000,
    minDpIdr: 10000000,
    installmentMonthsMax: 10,
    quotaTotal: 30,
    quotaRemaining: 7,
    highlights: [
      'Akses Langsung Pelataran Ka’bah & Paket Iftar/Sahur Hotel ★5',
      'Mutawwif Senior & Tim Medis Pendamping 24 Jam',
      'Kereta Cepat Haramain Kelas Bisnis',
      'Prioritas Handling Bagasi & eSIM Roaming Saudi 20GB',
    ],
    isFeatured: false,
    active: true,
  },
  {
    id: 'umr-private-keluarga',
    code: 'UMR-FAM9',
    title: 'Umroh Private Keluarga & Lansia 9 Hari',
    packageType: 'PRIVATE_KELUARGA',
    durationDays: 9,
    airlineName: 'Saudia / Qatar Airways',
    departureCity: 'Fleksibel (CGK / SUB / MED)',
    departureAirport: 'Terminal Internasional Sesuai Kota Asal',
    departureDateLabel: '24 Nov 2026',
    returnDateLabel: '02 Des 2026',
    gatheringTimeLabel: '09:00 WIB · Counter Khusus Keluarga',
    kloterCode: 'PRIVATE-FAM',
    linkedRoomId: '',
    hotelMakkah: 'Hilton Suites Jabal Omar Makkah (★5)',
    hotelMadinah: 'Crowne Plaza Madinah (★5)',
    mutawwifName: 'Ustadzah Rahma & Tim Pendamping',
    priceQuadIdr: 41200000,
    priceTripleIdr: 44500000,
    priceDoubleIdr: 49000000,
    minDpIdr: 8000000,
    installmentMonthsMax: 6,
    quotaTotal: 20,
    quotaRemaining: 12,
    highlights: [
      'Transportasi Private GMC Yukon / HiAce VIP Khusus Keluarga',
      'Layanan Kursi Roda & Pendamping Lansia Selama Tawaf/Sa’i',
      'Jadwal Ibadah Fleksibel Ramah Anak & Orang Tua',
      'Terintegrasi Pantauan Keluarga Safar Tracking',
    ],
    isFeatured: false,
    active: true,
  },
];
