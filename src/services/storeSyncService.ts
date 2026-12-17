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
import {
  DEFAULT_STORE_SETTINGS,
  STARTER_STORE_DISCOUNTS,
  STARTER_STORE_PRODUCTS,
} from '../data/storeCatalogSeed';
import {
  auth,
  db,
  ensureCloudSignedInUser,
  handleFirestoreError,
  OperationType,
} from '../firebase';
import { sanitizeProofImageDataUrl } from '../utils/imageCompress';
import {
  StoreCategory,
  StoreDiscount,
  StoreDiscountScope,
  StoreDiscountType,
  StoreOrder,
  StoreOrderItem,
  StoreOrderStatus,
  StoreOrderType,
  StoreProduct,
  StoreProductType,
  StoreSettings,
} from '../types/store';

function tsToMs(ts: unknown): number {
  if (ts instanceof Timestamp) return ts.toMillis();
  return 0;
}

function tsToLabel(ts: unknown, fallback = 'Baru saja'): string {
  if (ts instanceof Timestamp) {
    const d = ts.toDate();
    return d.toLocaleString('id-ID', {
      day: '2-digit',
      month: 'short',
      hour: '2-digit',
      minute: '2-digit',
    });
  }
  return fallback;
}

function mapDocToProduct(id: string, d: Record<string, unknown>): StoreProduct {
  const rawCat = String(d.category || 'PERLENGKAPAN');
  const category: StoreCategory =
    rawCat === 'OLEH_OLEH' || rawCat === 'ROAMING' ? rawCat : 'PERLENGKAPAN';
  const rawType = String(d.productType || 'PHYSICAL');
  const productType: StoreProductType =
    rawType === 'DIGITAL_ROAMING' ? 'DIGITAL_ROAMING' : 'PHYSICAL';
  const rawVariants = Array.isArray(d.variantOptions)
    ? d.variantOptions.map((v) => String(v || '').trim()).filter(Boolean).slice(0, 12)
    : [];

  return {
    id: String(d.id || id),
    sku: String(d.sku || id.toUpperCase()),
    title: String(d.title || 'Produk Safar'),
    subtitle: String(d.subtitle || ''),
    description: String(d.description || ''),
    category,
    productType,
    priceIdr: Math.max(0, Number(d.priceIdr ?? 0)),
    compareAtPriceIdr: Math.max(0, Number(d.compareAtPriceIdr ?? 0)),
    discountPercent: Math.max(0, Math.min(95, Number(d.discountPercent ?? 0))),
    stock: Math.max(0, Number(d.stock ?? 0)),
    weightGrams: Math.max(0, Number(d.weightGrams ?? 0)),
    imageKey: String(d.imageKey || (category === 'ROAMING' ? 'roaming' : category === 'OLEH_OLEH' ? 'ajwa' : 'ihram')),
    imageUrl: typeof d.imageUrl === 'string' ? d.imageUrl : '',
    countryCode: typeof d.countryCode === 'string' ? d.countryCode : '',
    countryName: typeof d.countryName === 'string' ? d.countryName : '',
    quotaLabel: typeof d.quotaLabel === 'string' ? d.quotaLabel : '',
    validityDays: Math.max(0, Number(d.validityDays ?? 0)),
    operatorNames: typeof d.operatorNames === 'string' ? d.operatorNames : '',
    roamingType:
      d.roamingType === 'ESIM' ||
      d.roamingType === 'PHYSICAL_SIM' ||
      d.roamingType === 'INJECT_PAKET'
        ? d.roamingType
        : '',
    variantOptions: rawVariants,
    isFeatured: Boolean(d.isFeatured),
    active: d.active !== false,
    updatedByUid: typeof d.updatedByUid === 'string' ? d.updatedByUid : '',
    createdAtMs: tsToMs(d.createdAt),
    updatedAtMs: tsToMs(d.updatedAt),
  };
}

function mapDocToDiscount(id: string, d: Record<string, unknown>): StoreDiscount {
  const rawType = String(d.discountType || 'PERCENT');
  const discountType: StoreDiscountType = rawType === 'FIXED' ? 'FIXED' : 'PERCENT';
  const rawScope = String(d.appliesToCategory || 'ALL');
  const appliesToCategory: StoreDiscountScope =
    rawScope === 'PERLENGKAPAN' || rawScope === 'OLEH_OLEH' || rawScope === 'ROAMING'
      ? rawScope
      : 'ALL';

  return {
    id: String(d.id || id).toUpperCase(),
    code: String(d.code || id).toUpperCase(),
    title: String(d.title || 'Promo Safar'),
    discountType,
    discountValue: Math.max(1, Number(d.discountValue ?? 1)),
    minSubtotalIdr: Math.max(0, Number(d.minSubtotalIdr ?? 0)),
    maxDiscountIdr: Math.max(0, Number(d.maxDiscountIdr ?? 0)),
    appliesToCategory,
    validUntilMs: Math.max(0, Number(d.validUntilMs ?? 0)),
    usageLimit: Math.max(0, Number(d.usageLimit ?? 0)),
    active: d.active !== false,
    updatedByUid: typeof d.updatedByUid === 'string' ? d.updatedByUid : '',
    createdAtMs: tsToMs(d.createdAt),
    updatedAtMs: tsToMs(d.updatedAt),
  };
}

function mapDocToOrder(id: string, d: Record<string, unknown>): StoreOrder {
  const rawStatus = String(d.orderStatus || 'PENDING_PAYMENT');
  const orderStatus: StoreOrderStatus =
    rawStatus === 'PAID' ||
    rawStatus === 'PROCESSING' ||
    rawStatus === 'SHIPPED' ||
    rawStatus === 'ACTIVATED' ||
    rawStatus === 'COMPLETED' ||
    rawStatus === 'CANCELED'
      ? rawStatus
      : 'PENDING_PAYMENT';
  const rawType = String(d.orderType || 'PHYSICAL');
  const orderType: StoreOrderType =
    rawType === 'ROAMING' || rawType === 'MIXED' ? rawType : 'PHYSICAL';

  const rawItems = Array.isArray(d.items) ? d.items : [];
  const items: StoreOrderItem[] = rawItems.map((raw) => {
    const it = (raw && typeof raw === 'object' ? raw : {}) as Record<string, unknown>;
    const cat = String(it.category || 'PERLENGKAPAN');
    const pType = String(it.productType || 'PHYSICAL');
    return {
      productId: String(it.productId || ''),
      sku: String(it.sku || ''),
      title: String(it.title || 'Item Safar'),
      category: cat === 'OLEH_OLEH' || cat === 'ROAMING' ? cat : 'PERLENGKAPAN',
      productType: pType === 'DIGITAL_ROAMING' ? 'DIGITAL_ROAMING' : 'PHYSICAL',
      selectedVariant: String(it.selectedVariant || ''),
      quantity: Math.max(1, Number(it.quantity ?? 1)),
      unitPriceIdr: Math.max(0, Number(it.unitPriceIdr ?? 0)),
      lineTotalIdr: Math.max(0, Number(it.lineTotalIdr ?? 0)),
      countryName: typeof it.countryName === 'string' ? it.countryName : '',
      quotaLabel: typeof it.quotaLabel === 'string' ? it.quotaLabel : '',
      validityDays: Number(it.validityDays ?? 0),
    };
  });

  return {
    id: String(d.id || id),
    orderCode: String(d.orderCode || id.toUpperCase()),
    buyerUid: String(d.buyerUid || ''),
    buyerName: String(d.buyerName || 'Pembeli Safar'),
    buyerEmail: String(d.buyerEmail || ''),
    buyerPhone: String(d.buyerPhone || ''),
    orderType,
    items,
    subtotalIdr: Math.max(0, Number(d.subtotalIdr ?? 0)),
    discountCode: String(d.discountCode || ''),
    discountAmountIdr: Math.max(0, Number(d.discountAmountIdr ?? 0)),
    shippingCostIdr: Math.max(0, Number(d.shippingCostIdr ?? 0)),
    totalIdr: Math.max(0, Number(d.totalIdr ?? 0)),
    shippingCourier: String(d.shippingCourier || ''),
    shippingAddress: String(d.shippingAddress || ''),
    trackingNumber: String(d.trackingNumber || ''),
    roamingTargetNumber: String(d.roamingTargetNumber || ''),
    roamingActivationCode: String(d.roamingActivationCode || ''),
    roamingActivationNote: String(d.roamingActivationNote || ''),
    paymentMethod: String(d.paymentMethod || ''),
    paymentProofNote: String(d.paymentProofNote || ''),
    paymentProofImageUrl: sanitizeProofImageDataUrl(d.paymentProofImageUrl),
    buyerNote: String(d.buyerNote || ''),
    adminNotes: String(d.adminNotes || ''),
    orderStatus,
    createdAtMs: tsToMs(d.createdAt),
    createdAtLabel: tsToLabel(d.createdAt, 'Baru saja'),
    updatedAtMs: tsToMs(d.updatedAt),
    updatedAtLabel: tsToLabel(d.updatedAt, 'Baru saja'),
  };
}

export function subscribeToStoreProducts(
  onUpdate: (items: StoreProduct[]) => void,
  onError?: (msg: string) => void
): () => void {
  let cancelled = false;
  let unsubSnap: (() => void) | null = null;

  const start = async () => {
    try {
      await ensureCloudSignedInUser();
    } catch {
      // Proceed only if already authenticated
    }
    if (cancelled || !auth.currentUser) {
      return;
    }
    const q = query(collection(db, 'store_products'), limit(60));
    unsubSnap = onSnapshot(
      q,
      (snap) => {
        const list = snap.docs
          .map((docSnap) => mapDocToProduct(docSnap.id, docSnap.data()))
          .sort((a, b) => {
            if (a.isFeatured !== b.isFeatured) return a.isFeatured ? -1 : 1;
            return (b.updatedAtMs ?? 0) - (a.updatedAtMs ?? 0);
          });
        onUpdate(list);
      },
      (err) => {
        onError?.(`Gagal memuat produk toko: ${err.message}`);
      }
    );
  };

  void start();
  return () => {
    cancelled = true;
    unsubSnap?.();
  };
}

export function subscribeToStoreDiscounts(
  onUpdate: (items: StoreDiscount[]) => void,
  onError?: (msg: string) => void
): () => void {
  let cancelled = false;
  let unsubSnap: (() => void) | null = null;

  const start = async () => {
    try {
      await ensureCloudSignedInUser();
    } catch {
      // ignore
    }
    if (cancelled || !auth.currentUser) {
      return;
    }
    const q = query(collection(db, 'store_discounts'), limit(40));
    unsubSnap = onSnapshot(
      q,
      (snap) => {
        const list = snap.docs.map((docSnap) =>
          mapDocToDiscount(docSnap.id, docSnap.data())
        );
        onUpdate(list);
      },
      (err) => {
        onError?.(`Gagal memuat kode diskon: ${err.message}`);
      }
    );
  };

  void start();
  return () => {
    cancelled = true;
    unsubSnap?.();
  };
}

export function subscribeToStoreSettings(
  onUpdate: (settings: StoreSettings) => void
): () => void {
  let cancelled = false;
  let unsubSnap: (() => void) | null = null;

  const start = async () => {
    try {
      await ensureCloudSignedInUser();
    } catch {
      // ignore
    }
    if (cancelled || !auth.currentUser) {
      onUpdate(DEFAULT_STORE_SETTINGS);
      return;
    }
    unsubSnap = onSnapshot(
      doc(db, 'store_settings', 'config'),
      (snap) => {
        if (!snap.exists()) {
          onUpdate(DEFAULT_STORE_SETTINGS);
          return;
        }
        const d = snap.data();
        onUpdate({
          settingId: 'config',
          storeOpen: d.storeOpen !== false,
          storeHeadline: String(d.storeHeadline || DEFAULT_STORE_SETTINGS.storeHeadline),
          whatsappContact: String(d.whatsappContact || DEFAULT_STORE_SETTINGS.whatsappContact),
          paymentInstructions: String(
            d.paymentInstructions || DEFAULT_STORE_SETTINGS.paymentInstructions
          ),
          freeShippingThresholdIdr: Math.max(
            0,
            Number(d.freeShippingThresholdIdr ?? DEFAULT_STORE_SETTINGS.freeShippingThresholdIdr)
          ),
          jneRateIdr: Math.max(0, Number(d.jneRateIdr ?? DEFAULT_STORE_SETTINGS.jneRateIdr)),
          jntRateIdr: Math.max(0, Number(d.jntRateIdr ?? DEFAULT_STORE_SETTINGS.jntRateIdr)),
          sicepatRateIdr: Math.max(
            0,
            Number(d.sicepatRateIdr ?? DEFAULT_STORE_SETTINGS.sicepatRateIdr)
          ),
          haramainCargoRateIdr: Math.max(
            0,
            Number(d.haramainCargoRateIdr ?? DEFAULT_STORE_SETTINGS.haramainCargoRateIdr)
          ),
          roamingInstantFeeIdr: Math.max(
            0,
            Number(d.roamingInstantFeeIdr ?? DEFAULT_STORE_SETTINGS.roamingInstantFeeIdr)
          ),
          updatedByUid: typeof d.updatedByUid === 'string' ? d.updatedByUid : '',
          updatedAtLabel: tsToLabel(d.updatedAt, 'Baru saja'),
        });
      },
      () => {
        onUpdate(DEFAULT_STORE_SETTINGS);
      }
    );
  };

  void start();
  return () => {
    cancelled = true;
    unsubSnap?.();
  };
}

export function subscribeToMyStoreOrders(
  uid: string | null | undefined,
  onUpdate: (orders: StoreOrder[]) => void,
  onError?: (msg: string) => void
): () => void {
  if (!uid) {
    onUpdate([]);
    return () => {};
  }
  const q = query(
    collection(db, 'store_orders'),
    where('buyerUid', '==', uid),
    limit(40)
  );
  return onSnapshot(
    q,
    (snap) => {
      const list = snap.docs
        .map((docSnap) => mapDocToOrder(docSnap.id, docSnap.data()))
        .sort((a, b) => b.createdAtMs - a.createdAtMs);
      onUpdate(list);
    },
    (err) => {
      onError?.(`Gagal memuat riwayat pesanan: ${err.message}`);
    }
  );
}

export function subscribeToAllStoreOrders(
  onUpdate: (orders: StoreOrder[]) => void,
  onError?: (msg: string) => void
): () => void {
  const q = query(collection(db, 'store_orders'), limit(80));
  return onSnapshot(
    q,
    (snap) => {
      const list = snap.docs
        .map((docSnap) => mapDocToOrder(docSnap.id, docSnap.data()))
        .sort((a, b) => b.createdAtMs - a.createdAtMs);
      onUpdate(list);
    },
    (err) => {
      onError?.(`Gagal memuat daftar penjualan: ${err.message}`);
    }
  );
}

export async function createStoreOrder(params: {
  buyerName: string;
  buyerEmail: string;
  buyerPhone: string;
  items: StoreOrderItem[];
  subtotalIdr: number;
  discountCode: string;
  discountAmountIdr: number;
  shippingCostIdr: number;
  shippingCourier: string;
  shippingAddress: string;
  roamingTargetNumber: string;
  paymentMethod: string;
  buyerNote: string;
}): Promise<StoreOrder> {
  const user = await ensureCloudSignedInUser();
  const orderId = `ord-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
  const orderCode = `SFR-${Math.random().toString(36).slice(2, 8).toUpperCase()}`;

  const hasPhysical = params.items.some((i) => i.productType === 'PHYSICAL');
  const hasRoaming = params.items.some((i) => i.productType === 'DIGITAL_ROAMING');
  const orderType: StoreOrderType =
    hasPhysical && hasRoaming ? 'MIXED' : hasRoaming ? 'ROAMING' : 'PHYSICAL';

  const subtotalIdr = Math.max(0, Math.round(params.subtotalIdr));
  const discountAmountIdr = Math.min(
    subtotalIdr,
    Math.max(0, Math.round(params.discountAmountIdr))
  );
  const shippingCostIdr = Math.max(0, Math.round(params.shippingCostIdr));
  const totalIdr = Math.max(0, subtotalIdr - discountAmountIdr + shippingCostIdr);

  const sanitizedItems = params.items.slice(0, 20).map((it) => ({
    productId: it.productId.slice(0, 128),
    sku: it.sku.slice(0, 40),
    title: it.title.slice(0, 120),
    category: it.category,
    productType: it.productType,
    selectedVariant: it.selectedVariant.slice(0, 60),
    quantity: Math.max(1, Math.round(it.quantity)),
    unitPriceIdr: Math.max(0, Math.round(it.unitPriceIdr)),
    lineTotalIdr: Math.max(0, Math.round(it.lineTotalIdr)),
    countryName: (it.countryName || '').slice(0, 60),
    quotaLabel: (it.quotaLabel || '').slice(0, 40),
    validityDays: Math.max(0, Math.round(it.validityDays ?? 0)),
  }));

  const payload = {
    id: orderId,
    orderCode,
    buyerUid: user.uid,
    buyerName: params.buyerName.trim().slice(0, 80) || 'Pembeli Safar',
    buyerEmail: params.buyerEmail.trim().slice(0, 160),
    buyerPhone: params.buyerPhone.trim().slice(0, 32),
    orderType,
    items: sanitizedItems,
    subtotalIdr,
    discountCode: params.discountCode.trim().toUpperCase().slice(0, 32),
    discountAmountIdr,
    shippingCostIdr,
    totalIdr,
    shippingCourier: params.shippingCourier.trim().slice(0, 60),
    shippingAddress: params.shippingAddress.trim().slice(0, 300),
    trackingNumber: '',
    roamingTargetNumber: params.roamingTargetNumber.trim().slice(0, 40),
    roamingActivationCode: '',
    roamingActivationNote: '',
    paymentMethod: params.paymentMethod.trim().slice(0, 60),
    paymentProofNote: '',
    buyerNote: params.buyerNote.trim().slice(0, 240),
    adminNotes: '',
    orderStatus: 'PENDING_PAYMENT' as StoreOrderStatus,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };

  try {
    await setDoc(doc(db, 'store_orders', orderId), payload);
    return {
      ...payload,
      createdAtMs: Date.now(),
      createdAtLabel: 'Baru saja',
      updatedAtMs: Date.now(),
      updatedAtLabel: 'Baru saja',
    };
  } catch (error) {
    handleFirestoreError(error, OperationType.CREATE, `store_orders/${orderId}`);
  }
}

export async function buyerSubmitPaymentProof(
  orderId: string,
  paymentMethod: string,
  paymentProofNote: string,
  buyerNote?: string,
  paymentProofImageUrl?: string
): Promise<void> {
  const path = `store_orders/${orderId}`;
  const cleanProofImageUrl = sanitizeProofImageDataUrl(paymentProofImageUrl);
  try {
    await updateDoc(doc(db, 'store_orders', orderId), {
      paymentMethod: paymentMethod.trim().slice(0, 60),
      paymentProofNote: paymentProofNote.trim().slice(0, 240),
      ...(typeof paymentProofImageUrl === 'string'
        ? { paymentProofImageUrl: cleanProofImageUrl }
        : {}),
      ...(buyerNote !== undefined ? { buyerNote: buyerNote.trim().slice(0, 240) } : {}),
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function buyerCancelOrder(orderId: string, reason: string): Promise<void> {
  const path = `store_orders/${orderId}`;
  try {
    await updateDoc(doc(db, 'store_orders', orderId), {
      orderStatus: 'CANCELED',
      buyerNote: reason.trim().slice(0, 240) || 'Dibatalkan oleh pembeli.',
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function buyerConfirmOrderCompleted(orderId: string): Promise<void> {
  const path = `store_orders/${orderId}`;
  try {
    await updateDoc(doc(db, 'store_orders', orderId), {
      orderStatus: 'COMPLETED',
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

// --- Admin Backend Store Maintenance ---

export async function adminSaveStoreProduct(
  adminUid: string,
  product: StoreProduct,
  isNew: boolean
): Promise<void> {
  const cleanId =
    product.id.trim().replace(/[^a-zA-Z0-9_-]/g, '') ||
    `prod-${Date.now().toString(36)}`;
  const path = `store_products/${cleanId}`;
  const payload: Record<string, unknown> = {
    id: cleanId,
    sku: (product.sku.trim() || cleanId.toUpperCase()).slice(0, 40),
    title: product.title.trim().slice(0, 120) || 'Produk Safar',
    subtitle: product.subtitle.trim().slice(0, 160),
    description: product.description.trim().slice(0, 1000),
    category: product.category,
    productType:
      product.category === 'ROAMING' && product.productType !== 'PHYSICAL'
        ? 'DIGITAL_ROAMING'
        : product.productType,
    priceIdr: Math.max(0, Math.round(product.priceIdr)),
    compareAtPriceIdr: Math.max(0, Math.round(product.compareAtPriceIdr || 0)),
    discountPercent: Math.max(0, Math.min(95, Math.round(product.discountPercent || 0))),
    stock: Math.max(0, Math.min(100000, Math.round(product.stock))),
    weightGrams: Math.max(0, Math.min(100000, Math.round(product.weightGrams || 0))),
    imageKey: (product.imageKey || 'ihram').slice(0, 64),
    imageUrl: (product.imageUrl || '').trim().slice(0, 512),
    countryCode: (product.countryCode || '').trim().toUpperCase().slice(0, 8),
    countryName: (product.countryName || '').trim().slice(0, 60),
    quotaLabel: (product.quotaLabel || '').trim().slice(0, 40),
    validityDays: Math.max(0, Math.min(365, Math.round(product.validityDays || 0))),
    operatorNames: (product.operatorNames || '').trim().slice(0, 80),
    roamingType: (product.roamingType || '').slice(0, 24),
    variantOptions: product.variantOptions.map((v) => v.trim()).filter(Boolean).slice(0, 12),
    isFeatured: Boolean(product.isFeatured),
    active: Boolean(product.active),
    updatedByUid: adminUid.slice(0, 128),
    updatedAt: serverTimestamp(),
  };
  if (isNew) {
    payload.createdAt = serverTimestamp();
    try {
      await setDoc(doc(db, 'store_products', cleanId), payload);
    } catch (error) {
      handleFirestoreError(error, OperationType.CREATE, path);
    }
  } else {
    try {
      await updateDoc(doc(db, 'store_products', cleanId), payload);
    } catch (error) {
      handleFirestoreError(error, OperationType.UPDATE, path);
    }
  }
}

export async function adminDeleteStoreProduct(productId: string): Promise<void> {
  const path = `store_products/${productId}`;
  try {
    await deleteDoc(doc(db, 'store_products', productId));
  } catch (error) {
    handleFirestoreError(error, OperationType.DELETE, path);
  }
}

export async function adminSaveStoreDiscount(
  adminUid: string,
  discount: StoreDiscount,
  isNew: boolean
): Promise<void> {
  const cleanCode = discount.code
    .trim()
    .toUpperCase()
    .replace(/[^A-Z0-9_-]/g, '')
    .slice(0, 32);
  if (cleanCode.length < 3) {
    throw new Error('Kode promo minimal 3 karakter (A-Z, 0-9, -, _).');
  }
  const path = `store_discounts/${cleanCode}`;
  const maxVal = discount.discountType === 'PERCENT' ? 95 : 50000000;
  const payload: Record<string, unknown> = {
    id: cleanCode,
    code: cleanCode,
    title: discount.title.trim().slice(0, 100) || `Promo ${cleanCode}`,
    discountType: discount.discountType,
    discountValue: Math.max(1, Math.min(maxVal, Math.round(discount.discountValue))),
    minSubtotalIdr: Math.max(0, Math.round(discount.minSubtotalIdr || 0)),
    maxDiscountIdr: Math.max(0, Math.round(discount.maxDiscountIdr || 0)),
    appliesToCategory: discount.appliesToCategory,
    validUntilMs: Math.max(0, Math.round(discount.validUntilMs || 0)),
    usageLimit: Math.max(0, Math.min(1000000, Math.round(discount.usageLimit || 0))),
    active: Boolean(discount.active),
    updatedByUid: adminUid.slice(0, 128),
    updatedAt: serverTimestamp(),
  };
  if (isNew) {
    payload.createdAt = serverTimestamp();
    try {
      await setDoc(doc(db, 'store_discounts', cleanCode), payload);
    } catch (error) {
      handleFirestoreError(error, OperationType.CREATE, path);
    }
  } else {
    try {
      await updateDoc(doc(db, 'store_discounts', cleanCode), payload);
    } catch (error) {
      handleFirestoreError(error, OperationType.UPDATE, path);
    }
  }
}

export async function adminDeleteStoreDiscount(code: string): Promise<void> {
  const cleanCode = code.trim().toUpperCase();
  const path = `store_discounts/${cleanCode}`;
  try {
    await deleteDoc(doc(db, 'store_discounts', cleanCode));
  } catch (error) {
    handleFirestoreError(error, OperationType.DELETE, path);
  }
}

export async function adminSaveStoreSettings(
  adminUid: string,
  settings: StoreSettings
): Promise<void> {
  const path = 'store_settings/config';
  try {
    await setDoc(doc(db, 'store_settings', 'config'), {
      settingId: 'config',
      storeOpen: Boolean(settings.storeOpen),
      storeHeadline: settings.storeHeadline.trim().slice(0, 160),
      whatsappContact: settings.whatsappContact.trim().slice(0, 40),
      paymentInstructions: settings.paymentInstructions.trim().slice(0, 400),
      freeShippingThresholdIdr: Math.max(0, Math.round(settings.freeShippingThresholdIdr)),
      jneRateIdr: Math.max(0, Math.round(settings.jneRateIdr)),
      jntRateIdr: Math.max(0, Math.round(settings.jntRateIdr)),
      sicepatRateIdr: Math.max(0, Math.round(settings.sicepatRateIdr)),
      haramainCargoRateIdr: Math.max(0, Math.round(settings.haramainCargoRateIdr)),
      roamingInstantFeeIdr: Math.max(0, Math.round(settings.roamingInstantFeeIdr)),
      updatedByUid: adminUid.slice(0, 128),
      updatedAt: serverTimestamp(),
    });
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, path);
  }
}

export async function adminUpdateStoreOrderFulfillment(
  orderId: string,
  patch: {
    orderStatus: StoreOrderStatus;
    shippingCourier?: string;
    trackingNumber?: string;
    roamingActivationCode?: string;
    roamingActivationNote?: string;
    adminNotes?: string;
    shippingCostIdr?: number;
    totalIdr?: number;
    paymentProofImageUrl?: string;
  }
): Promise<void> {
  const path = `store_orders/${orderId}`;
  const payload: Record<string, unknown> = {
    orderStatus: patch.orderStatus,
    updatedAt: serverTimestamp(),
  };
  if (patch.shippingCourier !== undefined) {
    payload.shippingCourier = patch.shippingCourier.trim().slice(0, 60);
  }
  if (patch.trackingNumber !== undefined) {
    payload.trackingNumber = patch.trackingNumber.trim().slice(0, 64);
  }
  if (patch.roamingActivationCode !== undefined) {
    payload.roamingActivationCode = patch.roamingActivationCode.trim().slice(0, 240);
  }
  if (patch.roamingActivationNote !== undefined) {
    payload.roamingActivationNote = patch.roamingActivationNote.trim().slice(0, 300);
  }
  if (patch.adminNotes !== undefined) {
    payload.adminNotes = patch.adminNotes.trim().slice(0, 300);
  }
  if (typeof patch.shippingCostIdr === 'number') {
    payload.shippingCostIdr = Math.max(0, Math.round(patch.shippingCostIdr));
  }
  if (typeof patch.totalIdr === 'number') {
    payload.totalIdr = Math.max(0, Math.round(patch.totalIdr));
  }
  if (typeof patch.paymentProofImageUrl === 'string') {
    payload.paymentProofImageUrl = sanitizeProofImageDataUrl(
      patch.paymentProofImageUrl
    );
  }

  try {
    await updateDoc(doc(db, 'store_orders', orderId), payload);
  } catch (error) {
    handleFirestoreError(error, OperationType.UPDATE, path);
  }
}

export async function adminSeedInitialStoreCatalog(adminUid: string): Promise<void> {
  try {
    const batch = writeBatch(db);
    for (const p of STARTER_STORE_PRODUCTS) {
      batch.set(doc(db, 'store_products', p.id), {
        id: p.id,
        sku: p.sku,
        title: p.title,
        subtitle: p.subtitle,
        description: p.description,
        category: p.category,
        productType: p.productType,
        priceIdr: p.priceIdr,
        compareAtPriceIdr: p.compareAtPriceIdr,
        discountPercent: p.discountPercent,
        stock: p.stock,
        weightGrams: p.weightGrams,
        imageKey: p.imageKey,
        imageUrl: p.imageUrl || '',
        countryCode: p.countryCode || '',
        countryName: p.countryName || '',
        quotaLabel: p.quotaLabel || '',
        validityDays: p.validityDays || 0,
        operatorNames: p.operatorNames || '',
        roamingType: p.roamingType || '',
        variantOptions: p.variantOptions,
        isFeatured: p.isFeatured,
        active: p.active,
        updatedByUid: adminUid.slice(0, 128),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
    }
    for (const d of STARTER_STORE_DISCOUNTS) {
      batch.set(doc(db, 'store_discounts', d.id), {
        id: d.id,
        code: d.code,
        title: d.title,
        discountType: d.discountType,
        discountValue: d.discountValue,
        minSubtotalIdr: d.minSubtotalIdr,
        maxDiscountIdr: d.maxDiscountIdr,
        appliesToCategory: d.appliesToCategory,
        validUntilMs: d.validUntilMs,
        usageLimit: d.usageLimit,
        active: d.active,
        updatedByUid: adminUid.slice(0, 128),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
    }
    batch.set(doc(db, 'store_settings', 'config'), {
      ...DEFAULT_STORE_SETTINGS,
      updatedByUid: adminUid.slice(0, 128),
      updatedAt: serverTimestamp(),
    });
    await batch.commit();
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, 'store_catalog_seed_batch');
  }
}
