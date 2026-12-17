export type StoreCategory = 'PERLENGKAPAN' | 'OLEH_OLEH' | 'ROAMING';

export type StoreProductType = 'PHYSICAL' | 'DIGITAL_ROAMING';

export type StoreDiscountType = 'PERCENT' | 'FIXED';

export type StoreDiscountScope = 'ALL' | StoreCategory;

export type StoreOrderType = 'PHYSICAL' | 'ROAMING' | 'MIXED';

export type StoreOrderStatus =
  | 'PENDING_PAYMENT'
  | 'PAID'
  | 'PROCESSING'
  | 'SHIPPED'
  | 'ACTIVATED'
  | 'COMPLETED'
  | 'CANCELED';

export type StoreShippingCourierId =
  | 'JNE'
  | 'JNT'
  | 'SICEPAT'
  | 'HARAMAIN_CARGO'
  | 'ROAMING_DIGITAL';

export type StoreImageKey =
  | 'ihram'
  | 'ajwa'
  | 'sajadah'
  | 'roaming'
  | 'hero';

export interface StoreProduct {
  id: string;
  sku: string;
  title: string;
  subtitle: string;
  description: string;
  category: StoreCategory;
  productType: StoreProductType;
  priceIdr: number;
  compareAtPriceIdr: number;
  discountPercent: number;
  stock: number;
  weightGrams: number;
  imageKey: StoreImageKey | string;
  imageUrl?: string;
  countryCode?: string;
  countryName?: string;
  quotaLabel?: string;
  validityDays?: number;
  operatorNames?: string;
  roamingType?: 'ESIM' | 'PHYSICAL_SIM' | 'INJECT_PAKET' | '';
  variantOptions: string[];
  isFeatured: boolean;
  active: boolean;
  updatedByUid?: string;
  createdAtMs?: number;
  updatedAtMs?: number;
}

export interface StoreDiscount {
  id: string;
  code: string;
  title: string;
  discountType: StoreDiscountType;
  discountValue: number;
  minSubtotalIdr: number;
  maxDiscountIdr: number;
  appliesToCategory: StoreDiscountScope;
  validUntilMs: number;
  usageLimit: number;
  active: boolean;
  updatedByUid?: string;
  createdAtMs?: number;
  updatedAtMs?: number;
}

export interface StoreOrderItem {
  productId: string;
  sku: string;
  title: string;
  category: StoreCategory;
  productType: StoreProductType;
  selectedVariant: string;
  quantity: number;
  unitPriceIdr: number;
  lineTotalIdr: number;
  countryName?: string;
  quotaLabel?: string;
  validityDays?: number;
}

export interface StoreOrder {
  id: string;
  orderCode: string;
  buyerUid: string;
  buyerName: string;
  buyerEmail: string;
  buyerPhone: string;
  orderType: StoreOrderType;
  items: StoreOrderItem[];
  subtotalIdr: number;
  discountCode: string;
  discountAmountIdr: number;
  shippingCostIdr: number;
  totalIdr: number;
  shippingCourier: string;
  shippingAddress: string;
  trackingNumber: string;
  roamingTargetNumber: string;
  roamingActivationCode: string;
  roamingActivationNote: string;
  paymentMethod: string;
  paymentProofNote: string;
  paymentProofImageUrl?: string;
  buyerNote: string;
  adminNotes: string;
  orderStatus: StoreOrderStatus;
  createdAtMs: number;
  createdAtLabel: string;
  updatedAtMs: number;
  updatedAtLabel: string;
}

export interface StoreSettings {
  settingId: 'config';
  storeOpen: boolean;
  storeHeadline: string;
  whatsappContact: string;
  paymentInstructions: string;
  freeShippingThresholdIdr: number;
  jneRateIdr: number;
  jntRateIdr: number;
  sicepatRateIdr: number;
  haramainCargoRateIdr: number;
  roamingInstantFeeIdr: number;
  updatedByUid?: string;
  updatedAtLabel?: string;
}

export interface StoreCartItem {
  product: StoreProduct;
  selectedVariant: string;
  quantity: number;
}
