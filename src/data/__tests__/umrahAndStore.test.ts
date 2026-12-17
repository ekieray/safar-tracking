import { describe, expect, it } from 'vitest';
import {
  computeUmrahReadiness,
  resolvePackageUnitPrice,
  STARTER_UMRAH_PACKAGES,
} from '../umrahPackagesSeed';
import {
  evaluatePromoDiscount,
  STARTER_STORE_DISCOUNTS,
  STARTER_STORE_PRODUCTS,
} from '../storeCatalogSeed';
import { UmrahBooking } from '../../types/umrahBooking';
import { StoreCartItem } from '../../types/store';

function makeBooking(overrides: Partial<UmrahBooking> = {}): UmrahBooking {
  return {
    id: 'ubk-1',
    bookingCode: 'BK-001',
    pilgrimUid: 'uid-1',
    pilgrimName: 'Ahmad',
    pilgrimEmail: 'ahmad@example.com',
    pilgrimPhone: '081234567890',
    packageId: 'umr-reguler-9h',
    packageCode: 'UMR-REG9',
    packageTitle: 'Umroh Reguler 9 Hari',
    packageType: 'REGULER',
    roomType: 'QUAD',
    paxCount: 1,
    totalPriceIdr: 30_000_000,
    dpAmountIdr: 5_000_000,
    paidAmountIdr: 0,
    remainingAmountIdr: 30_000_000,
    installmentPlanType: 'DP_CICILAN',
    installmentTargetCount: 4,
    paidInstallmentCount: 0,
    nextDueDateLabel: '',
    paymentStatus: 'UNPAID',
    paymentMethod: 'BSI',
    reportedPaymentAmountIdr: 0,
    paymentProofNote: '',
    paymentVerifiedNote: '',
    bookingStatus: 'BOOKED',
    passportStatus: 'MISSING',
    passportNumber: '',
    passportExpiryLabel: '',
    visaStatus: 'NOT_APPLIED',
    visaNumber: '',
    vaccineStatus: 'MISSING',
    vaccineTypeNote: '',
    ktpKkStatus: 'MISSING',
    photoStatus: 'MISSING',
    manasikEquipmentReady: false,
    documentAdminNote: '',
    kloterCode: 'KLOTER-1',
    linkedRoomId: '',
    departureDateLabel: '18 Okt 2026',
    returnDateLabel: '26 Okt 2026',
    departureAirport: 'CGK',
    gatheringTimeLabel: '07:30 WIB',
    hotelMakkah: 'Ajyad',
    hotelMadinah: 'Nabawi',
    mutawwifName: 'Ustadz Ahmad',
    ticketStatus: 'NOT_ISSUED',
    airlineName: 'Saudia',
    bookingPnrCode: '',
    flightNumberOut: '',
    flightNumberReturn: '',
    ticketNumber: '',
    seatNumber: '',
    pilgrimNote: '',
    adminNotes: '',
    createdAtMs: 1_000_000,
    createdAtLabel: '10:00',
    updatedAtLabel: '10:00',
    ...overrides,
  };
}

describe('Umrah booking readiness & package pricing', () => {
  it('resolves room tier unit pricing correctly', () => {
    const pkg = STARTER_UMRAH_PACKAGES[0];
    expect(resolvePackageUnitPrice(pkg, 'QUAD')).toBe(pkg.priceQuadIdr);
    expect(resolvePackageUnitPrice(pkg, 'TRIPLE')).toBe(pkg.priceTripleIdr);
    expect(resolvePackageUnitPrice(pkg, 'DOUBLE')).toBe(pkg.priceDoubleIdr);
  });

  it('tracks pending payment proof projection and clamps against remaining balance', () => {
    const booking = makeBooking({
      totalPriceIdr: 30_000_000,
      paidAmountIdr: 10_000_000,
      remainingAmountIdr: 20_000_000,
      paymentStatus: 'PENDING_VERIFICATION',
      reportedPaymentAmountIdr: 25_000_000,
      paymentProofNote: 'Transfer BSI Ref 123',
    });

    const summary = computeUmrahReadiness(booking);
    expect(summary.paymentProgressPercent).toBe(33);
    expect(summary.hasPendingPaymentProof).toBe(true);
    expect(summary.pendingPaymentAmountIdr).toBe(20_000_000);
    expect(summary.estimatedRemainingAfterPendingIdr).toBe(0);
    expect(summary.projectedPaymentPercent).toBe(100);
    expect(summary.isPaymentSettled).toBe(false);
  });

  it('counts all 6 verified documents & equipment items accurately', () => {
    const ready = makeBooking({
      paidAmountIdr: 30_000_000,
      remainingAmountIdr: 0,
      paymentStatus: 'PAID_FULL',
      passportStatus: 'VERIFIED',
      vaccineStatus: 'VERIFIED',
      ktpKkStatus: 'VERIFIED',
      photoStatus: 'VERIFIED',
      visaStatus: 'ISSUED',
      manasikEquipmentReady: true,
      ticketStatus: 'ISSUED',
    });

    const summary = computeUmrahReadiness(ready);
    expect(summary.docsReadyCount).toBe(6);
    expect(summary.docsTotalCount).toBe(6);
    expect(summary.isPaymentSettled).toBe(true);
    expect(summary.isVisaIssued).toBe(true);
    expect(summary.isTicketIssued).toBe(true);
  });
});

describe('Toko Safar promo evaluation', () => {
  const ihramProduct = STARTER_STORE_PRODUCTS[0];
  const cart: StoreCartItem[] = [
    {
      product: ihramProduct,
      selectedVariant: 'Standar M-L',
      quantity: 2, // 2 x 245,000 = 490,000
    },
  ];

  it('rejects missing, inactive, or expired discounts', () => {
    const activePromo = STARTER_STORE_DISCOUNTS[0];
    expect(evaluatePromoDiscount(cart, null).valid).toBe(false);
    expect(
      evaluatePromoDiscount(cart, { ...activePromo, active: false }).valid
    ).toBe(false);
    expect(
      evaluatePromoDiscount(
        cart,
        { ...activePromo, validUntilMs: 1_000 },
        2_000
      ).valid
    ).toBe(false);
  });

  it('enforces category matching and minimum subtotal', () => {
    const fixedAll = STARTER_STORE_DISCOUNTS.find(
      (d) => d.discountType === 'FIXED'
    )!;
    const lowCart: StoreCartItem[] = [
      { product: ihramProduct, selectedVariant: 'Standar', quantity: 1 },
    ];
    expect(evaluatePromoDiscount(lowCart, fixedAll).valid).toBe(false);

    const categoryMismatch = evaluatePromoDiscount(cart, {
      ...fixedAll,
      appliesToCategory: 'ROAMING',
    });
    expect(categoryMismatch.valid).toBe(false);
  });

  it('calculates PERCENT discount with maxDiscountIdr cap and FIXED discount', () => {
    const pctResult = evaluatePromoDiscount(cart, {
      id: 'pct-1',
      code: 'HEMAT20',
      title: 'Diskon 20%',
      discountType: 'PERCENT',
      discountValue: 20,
      minSubtotalIdr: 100_000,
      maxDiscountIdr: 50_000,
      appliesToCategory: 'ALL',
      validUntilMs: Date.now() + 86_400_000,
      usageLimit: 100,
      active: true,
    });
    expect(pctResult.valid).toBe(true);
    expect(pctResult.discountAmountIdr).toBe(50_000); // 20% of 490k = 98k -> capped at 50k

    const fixedResult = evaluatePromoDiscount(cart, {
      id: 'fix-1',
      code: 'POTONG35',
      title: 'Potongan 35rb',
      discountType: 'FIXED',
      discountValue: 35_000,
      minSubtotalIdr: 300_000,
      maxDiscountIdr: 35_000,
      appliesToCategory: 'ALL',
      validUntilMs: Date.now() + 86_400_000,
      usageLimit: 100,
      active: true,
    });
    expect(fixedResult.valid).toBe(true);
    expect(fixedResult.discountAmountIdr).toBe(35_000);
  });
});
