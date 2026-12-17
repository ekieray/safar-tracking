import { useEffect, useMemo, useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Database,
  Globe,
  Image as ImageIcon,
  Package,
  Pencil,
  Percent,
  Plus,
  RefreshCw,
  Save,
  ShoppingBag,
  Store,
  Ticket,
  Trash2,
  Truck,
  Wifi,
  X,
} from 'lucide-react';
import {
  DEFAULT_STORE_SETTINGS,
  formatIdr,
  resolveStoreProductImage,
  STORE_IMAGE_MAP,
} from '../data/storeCatalogSeed';
import {
  AdminAuditRoleLabel,
  recordAdminAuditLog,
} from '../services/auditLogService';
import {
  adminDeleteStoreDiscount,
  adminDeleteStoreProduct,
  adminSaveStoreDiscount,
  adminSaveStoreProduct,
  adminSaveStoreSettings,
  adminSeedInitialStoreCatalog,
  adminUpdateStoreOrderFulfillment,
  subscribeToAllStoreOrders,
  subscribeToStoreDiscounts,
  subscribeToStoreProducts,
  subscribeToStoreSettings,
} from '../services/storeSyncService';
import {
  StoreCategory,
  StoreDiscount,
  StoreDiscountScope,
  StoreDiscountType,
  StoreOrder,
  StoreOrderStatus,
  StoreProduct,
  StoreProductType,
  StoreSettings,
} from '../types/store';

interface StoreAdminBackendPanelProps {
  adminUid: string;
  auditActorRole?: AdminAuditRoleLabel;
  canManageOrders?: boolean;
  canManageCatalog?: boolean;
}

type StoreAdminSubTab = 'sales' | 'products' | 'discounts' | 'shipping';

const EMPTY_PRODUCT_FORM: StoreProduct = {
  id: '',
  sku: '',
  title: '',
  subtitle: '',
  description: '',
  category: 'PERLENGKAPAN',
  productType: 'PHYSICAL',
  priceIdr: 150000,
  compareAtPriceIdr: 185000,
  discountPercent: 19,
  stock: 25,
  weightGrams: 500,
  imageKey: 'ihram',
  imageUrl: '',
  countryCode: 'SA',
  countryName: 'Arab Saudi',
  quotaLabel: '20 GB',
  validityDays: 15,
  operatorNames: 'STC · Mobily',
  roamingType: 'ESIM',
  variantOptions: ['Standar'],
  isFeatured: false,
  active: true,
};

const EMPTY_DISCOUNT_FORM: StoreDiscount = {
  id: '',
  code: '',
  title: '',
  discountType: 'PERCENT',
  discountValue: 10,
  minSubtotalIdr: 100000,
  maxDiscountIdr: 50000,
  appliesToCategory: 'ALL',
  validUntilMs: Date.now() + 90 * 24 * 3_600_000,
  usageLimit: 500,
  active: true,
};

const ORDER_STATUS_OPTIONS: Array<{ value: StoreOrderStatus; label: string }> = [
  { value: 'PENDING_PAYMENT', label: 'Menunggu Pembayaran' },
  { value: 'PAID', label: 'Sudah Dibayar' },
  { value: 'PROCESSING', label: 'Sedang Diproses / Packing' },
  { value: 'SHIPPED', label: 'Dikirim (Input Resi)' },
  { value: 'ACTIVATED', label: 'Roaming / eSIM Aktif' },
  { value: 'COMPLETED', label: 'Selesai' },
  { value: 'CANCELED', label: 'Dibatalkan' },
];

export function StoreAdminBackendPanel({
  adminUid,
  auditActorRole = 'SUPER_ADMIN',
  canManageOrders = true,
  canManageCatalog = true,
}: StoreAdminBackendPanelProps) {
  const [subTab, setSubTab] = useState<StoreAdminSubTab>(
    canManageOrders ? 'sales' : 'products'
  );
  const [products, setProducts] = useState<StoreProduct[]>([]);
  const [discounts, setDiscounts] = useState<StoreDiscount[]>([]);
  const [orders, setOrders] = useState<StoreOrder[]>([]);
  const [settingsDraft, setSettingsDraft] = useState<StoreSettings>(
    DEFAULT_STORE_SETTINGS
  );

  const [busyKey, setBusyKey] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [previewReceiptUrl, setPreviewReceiptUrl] = useState<string | null>(
    null
  );

  // Sales order fulfillment state
  const [orderStatusFilter, setOrderStatusFilter] = useState<
    'ALL' | StoreOrderStatus
  >('ALL');
  const [expandedOrderId, setExpandedOrderId] = useState<string | null>(null);
  const [orderEdits, setOrderEdits] = useState<
    Record<
      string,
      {
        orderStatus: StoreOrderStatus;
        shippingCourier: string;
        trackingNumber: string;
        roamingActivationCode: string;
        roamingActivationNote: string;
        adminNotes: string;
      }
    >
  >({});

  // Product editor state
  const [showProductForm, setShowProductForm] = useState(false);
  const [isNewProduct, setIsNewProduct] = useState(true);
  const [productForm, setProductForm] =
    useState<StoreProduct>(EMPTY_PRODUCT_FORM);
  const [variantInput, setVariantInput] = useState('Standar, Jumbo');

  // Discount editor state
  const [showDiscountForm, setShowDiscountForm] = useState(false);
  const [isNewDiscount, setIsNewDiscount] = useState(true);
  const [discountForm, setDiscountForm] =
    useState<StoreDiscount>(EMPTY_DISCOUNT_FORM);
  const [discountDaysValid, setDiscountDaysValid] = useState(90);

  useEffect(() => {
    if (subTab === 'sales' && !canManageOrders && canManageCatalog) {
      setSubTab('products');
    } else if (subTab !== 'sales' && !canManageCatalog && canManageOrders) {
      setSubTab('sales');
    }
  }, [subTab, canManageOrders, canManageCatalog]);

  useEffect(() => {
    const unsubP = subscribeToStoreProducts(setProducts, setErrorMsg);
    const unsubD = subscribeToStoreDiscounts(setDiscounts, setErrorMsg);
    const unsubO = canManageOrders
      ? subscribeToAllStoreOrders(setOrders, setErrorMsg)
      : () => {};
    const unsubS = subscribeToStoreSettings(setSettingsDraft);
    return () => {
      unsubP();
      unsubD();
      unsubO();
      unsubS();
    };
  }, [canManageOrders]);

  const kpi = useMemo(() => {
    const paidOrDone = orders.filter(
      (o) =>
        o.orderStatus !== 'PENDING_PAYMENT' && o.orderStatus !== 'CANCELED'
    );
    const revenueIdr = paidOrDone.reduce((sum, o) => sum + o.totalIdr, 0);
    const needAction = orders.filter(
      (o) => o.orderStatus === 'PAID' || o.orderStatus === 'PROCESSING'
    ).length;
    const completedCount = orders.filter(
      (o) => o.orderStatus === 'COMPLETED'
    ).length;
    return {
      revenueIdr,
      totalOrders: orders.length,
      needAction,
      completedCount,
    };
  }, [orders]);

  const filteredOrders = useMemo(() => {
    if (orderStatusFilter === 'ALL') return orders;
    return orders.filter((o) => o.orderStatus === orderStatusFilter);
  }, [orders, orderStatusFilter]);

  const clearAlerts = () => {
    setFeedback(null);
    setErrorMsg(null);
  };

  const handleSeedCatalog = async () => {
    clearAlerts();
    setBusyKey('seed');
    try {
      await adminSeedInitialStoreCatalog(adminUid);
      void recordAdminAuditLog({
        actorRole: auditActorRole,
        action: 'STORE_CATALOG_SEEDED',
        targetType: 'STORE_PRODUCT',
        targetId: 'seed-14-products',
        summary: 'Memuat katalog awal (14 produk, 3 promo, dan pengaturan toko) ke Firestore.',
      });
      setFeedback(
        '14 Produk Awal (Perlengkapan, Oleh-Oleh, Roaming Saudi & Global), 3 Promo, dan Pengiriman berhasil dimuat ke Firestore.'
      );
    } catch (err) {
      setErrorMsg(
        err instanceof Error ? err.message : 'Gagal memuat katalog awal.'
      );
    } finally {
      setBusyKey(null);
    }
  };

  const openEditOrder = (order: StoreOrder) => {
    if (expandedOrderId === order.id) {
      setExpandedOrderId(null);
      return;
    }
    setOrderEdits((prev) => ({
      ...prev,
      [order.id]: {
        orderStatus: order.orderStatus,
        shippingCourier: order.shippingCourier,
        trackingNumber: order.trackingNumber,
        roamingActivationCode: order.roamingActivationCode,
        roamingActivationNote: order.roamingActivationNote,
        adminNotes: order.adminNotes,
      },
    }));
    setExpandedOrderId(order.id);
  };

  const handleSaveOrderFulfillment = async (order: StoreOrder) => {
    const draft = orderEdits[order.id];
    if (!draft) return;
    clearAlerts();
    setBusyKey(`ord-${order.id}`);
    try {
      const shouldClearProofImage =
        Boolean(order.paymentProofImageUrl) &&
        draft.orderStatus !== 'PENDING_PAYMENT';
      await adminUpdateStoreOrderFulfillment(order.id, {
        ...draft,
        ...(shouldClearProofImage ? { paymentProofImageUrl: '' } : {}),
      });
      void recordAdminAuditLog({
        actorRole: auditActorRole,
        action: 'STORE_ORDER_UPDATED',
        targetType: 'STORE_ORDER',
        targetId: order.orderCode || order.id,
        summary: `Mengubah status pesanan ${order.orderCode} (${order.buyerName}) menjadi ${draft.orderStatus}${draft.trackingNumber ? ` · Resi ${draft.trackingNumber}` : ''}.`,
      });
      setFeedback(`Pesanan ${order.orderCode} berhasil diperbarui.`);
      setExpandedOrderId(null);
    } catch (err) {
      setErrorMsg(
        err instanceof Error ? err.message : 'Gagal memperbarui pesanan.'
      );
    } finally {
      setBusyKey(null);
    }
  };

  const openNewProductForm = () => {
    setIsNewProduct(true);
    setProductForm({
      ...EMPTY_PRODUCT_FORM,
      id: `prod-${Date.now().toString(36)}`,
      sku: `SFR-${Math.random().toString(36).slice(2, 6).toUpperCase()}`,
    });
    setVariantInput('Standar, Jumbo');
    setShowProductForm(true);
  };

  const openEditProductForm = (p: StoreProduct) => {
    setIsNewProduct(false);
    setProductForm(p);
    setVariantInput(p.variantOptions.join(', '));
    setShowProductForm(true);
  };

  const handleSaveProduct = async () => {
    if (!productForm.title.trim()) {
      setErrorMsg('Nama produk tidak boleh kosong.');
      return;
    }
    clearAlerts();
    setBusyKey('save-product');
    try {
      const parsedVariants = variantInput
        .split(',')
        .map((v) => v.trim())
        .filter(Boolean);
      const computedDiscount =
        productForm.compareAtPriceIdr > productForm.priceIdr &&
        productForm.compareAtPriceIdr > 0
          ? Math.round(
              ((productForm.compareAtPriceIdr - productForm.priceIdr) /
                productForm.compareAtPriceIdr) *
                100
            )
          : productForm.discountPercent;
      await adminSaveStoreProduct(
        adminUid,
        {
          ...productForm,
          discountPercent: computedDiscount,
          variantOptions:
            parsedVariants.length > 0 ? parsedVariants : ['Standar'],
        },
        isNewProduct
      );
      void recordAdminAuditLog({
        actorRole: auditActorRole,
        action: isNewProduct ? 'STORE_PRODUCT_CREATED' : 'STORE_PRODUCT_UPDATED',
        targetType: 'STORE_PRODUCT',
        targetId: productForm.sku || productForm.id,
        summary: `${isNewProduct ? 'Menambah' : 'Memperbarui'} produk "${productForm.title}" (${formatIdr(productForm.priceIdr)}, stok ${productForm.stock}).`,
      });
      setShowProductForm(false);
      setFeedback(
        `Produk "${productForm.title}" berhasil disimpan ke katalog cloud.`
      );
    } catch (err) {
      setErrorMsg(
        err instanceof Error ? err.message : 'Gagal menyimpan produk.'
      );
    } finally {
      setBusyKey(null);
    }
  };

  const handleDeleteProduct = async (p: StoreProduct) => {
    clearAlerts();
    setBusyKey(`del-p-${p.id}`);
    try {
      await adminDeleteStoreProduct(p.id);
      void recordAdminAuditLog({
        actorRole: auditActorRole,
        action: 'STORE_PRODUCT_DELETED',
        targetType: 'STORE_PRODUCT',
        targetId: p.sku || p.id,
        summary: `Menghapus produk "${p.title}" (${p.sku}).`,
      });
      setFeedback(`Produk "${p.title}" telah dihapus.`);
    } catch (err) {
      setErrorMsg(
        err instanceof Error ? err.message : 'Gagal menghapus produk.'
      );
    } finally {
      setBusyKey(null);
    }
  };

  const openNewDiscountForm = () => {
    setIsNewDiscount(true);
    setDiscountForm(EMPTY_DISCOUNT_FORM);
    setDiscountDaysValid(90);
    setShowDiscountForm(true);
  };

  const openEditDiscountForm = (d: StoreDiscount) => {
    setIsNewDiscount(false);
    setDiscountForm(d);
    const daysLeft = Math.max(
      1,
      Math.round((d.validUntilMs - Date.now()) / (24 * 3_600_000))
    );
    setDiscountDaysValid(d.validUntilMs > 0 ? daysLeft : 90);
    setShowDiscountForm(true);
  };

  const handleSaveDiscount = async () => {
    clearAlerts();
    setBusyKey('save-discount');
    try {
      await adminSaveStoreDiscount(
        adminUid,
        {
          ...discountForm,
          validUntilMs: Date.now() + Math.max(1, discountDaysValid) * 24 * 3_600_000,
        },
        isNewDiscount
      );
      const upperCode = discountForm.code.toUpperCase();
      void recordAdminAuditLog({
        actorRole: auditActorRole,
        action: isNewDiscount ? 'STORE_DISCOUNT_CREATED' : 'STORE_DISCOUNT_UPDATED',
        targetType: 'STORE_DISCOUNT',
        targetId: upperCode || '-',
        summary: `${isNewDiscount ? 'Membuat' : 'Memperbarui'} kode promo ${upperCode} (${discountForm.title}).`,
      });
      setShowDiscountForm(false);
      setFeedback(`Kode diskon ${upperCode} disimpan.`);
    } catch (err) {
      setErrorMsg(
        err instanceof Error ? err.message : 'Gagal menyimpan kode promo.'
      );
    } finally {
      setBusyKey(null);
    }
  };

  const handleDeleteDiscount = async (code: string) => {
    clearAlerts();
    setBusyKey(`del-d-${code}`);
    try {
      await adminDeleteStoreDiscount(code);
      void recordAdminAuditLog({
        actorRole: auditActorRole,
        action: 'STORE_DISCOUNT_DELETED',
        targetType: 'STORE_DISCOUNT',
        targetId: code,
        summary: `Menghapus kode promo ${code}.`,
      });
      setFeedback(`Kode promo ${code} dihapus.`);
    } catch (err) {
      setErrorMsg(
        err instanceof Error ? err.message : 'Gagal menghapus kode promo.'
      );
    } finally {
      setBusyKey(null);
    }
  };

  const handleSaveSettings = async () => {
    clearAlerts();
    setBusyKey('save-settings');
    try {
      await adminSaveStoreSettings(adminUid, settingsDraft);
      void recordAdminAuditLog({
        actorRole: auditActorRole,
        action: 'STORE_SETTINGS_UPDATED',
        targetType: 'STORE_SETTINGS',
        targetId: 'store_settings',
        summary: `Memperbarui pengaturan toko (${settingsDraft.storeOpen ? 'Buka' : 'Tutup'}, gratis ongkir min ${formatIdr(settingsDraft.freeShippingThresholdIdr)}).`,
      });
      setFeedback(
        'Pengaturan tarif pengiriman, aktivasi roaming & metode bayar berhasil disimpan.'
      );
    } catch (err) {
      setErrorMsg(
        err instanceof Error ? err.message : 'Gagal menyimpan pengaturan toko.'
      );
    } finally {
      setBusyKey(null);
    }
  };

  return (
    <div className="space-y-4 pb-8">
      {/* KPI Overview */}
      {canManageOrders ? (
        <div className="grid grid-cols-2 gap-2.5">
          <div className="rounded-[16px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3 space-y-0.5">
            <p className="text-[10px] font-bold uppercase text-[#4D6659] dark:text-[#9CC2AE]">
              Omzet Toko &amp; Roaming
            </p>
            <p className="text-base font-extrabold text-[#047857] dark:text-[#34D399] tabular-nums">
              {formatIdr(kpi.revenueIdr)}
            </p>
            <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] tabular-nums">
              {kpi.completedCount} selesai dari {kpi.totalOrders} order
            </p>
          </div>

          <div className="rounded-[16px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3 space-y-0.5">
            <p className="text-[10px] font-bold uppercase text-[#B45309] dark:text-[#FCD34D]">
              Perlu Kirim / Aktivasi
            </p>
            <p className="text-base font-extrabold tabular-nums">
              {kpi.needAction} Order
            </p>
            <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] tabular-nums">
              {products.length} produk · {discounts.length} promo cloud
            </p>
          </div>
        </div>
      ) : (
        <div className="rounded-[16px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3 flex items-center justify-between gap-2">
          <div>
            <p className="text-[10px] font-bold uppercase text-[#4D6659] dark:text-[#9CC2AE]">
              Mode Katalog &amp; Promo Toko
            </p>
            <p className="text-xs font-extrabold text-[#047857] dark:text-[#34D399]">
              {products.length} Produk · {discounts.length} Kode Promo Aktif
            </p>
          </div>
        </div>
      )}

      {/* Quick Seed Banner when catalog is empty */}
      {canManageCatalog && products.length === 0 && (
        <div className="rounded-[18px] bg-[#ECFDF5] dark:bg-[#064E3B]/45 border border-[#10B981]/50 p-3.5 space-y-2">
          <div className="flex items-start gap-2.5">
            <Database className="w-4 h-4 text-[#047857] dark:text-[#34D399] shrink-0 mt-0.5" />
            <div className="space-y-1 text-xs">
              <p className="font-bold">Database Katalog Cloud Masih Kosong</p>
              <p className="text-[11px] text-[#2D4A3D] dark:text-[#D1FAE5]">
                Muat 14 produk siap jual (Kain Ihram, Mukena, Ajwa, Paket Oleh-Oleh, Kuota Roaming Saudi/UEA/Turki/Global) &amp; 3 voucher promo ke Firestore dengan 1 klik.
              </p>
            </div>
          </div>
          <button
            type="button"
            disabled={busyKey === 'seed'}
            onClick={() => void handleSeedCatalog()}
            className="w-full py-2.5 rounded-xl bg-[#047857] hover:bg-[#065F46] text-white text-xs font-bold flex items-center justify-center gap-1.5 cursor-pointer"
          >
            {busyKey === 'seed' ? (
              <RefreshCw className="w-3.5 h-3.5 animate-spin" />
            ) : (
              <Plus className="w-3.5 h-3.5" />
            )}
            <span>Muat Katalog &amp; Promo Awal ke Cloud</span>
          </button>
        </div>
      )}

      {/* Feedback & Errors */}
      {feedback && (
        <div className="rounded-xl bg-emerald-50 dark:bg-emerald-950/60 border border-emerald-200 dark:border-emerald-800 px-3 py-2 text-xs text-emerald-700 dark:text-emerald-300 flex items-start gap-2">
          <CheckCircle2 className="w-4 h-4 shrink-0 mt-0.5" />
          <span>{feedback}</span>
        </div>
      )}
      {errorMsg && (
        <div className="rounded-xl bg-red-50 dark:bg-red-950/60 border border-red-200 dark:border-red-800 px-3 py-2 text-xs text-red-700 dark:text-red-300 flex items-start gap-2">
          <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5" />
          <span>{errorMsg}</span>
        </div>
      )}

      {/* Admin Sub-Tabs */}
      <div
        className={`grid gap-1 p-1 rounded-xl bg-[#E6EFE9] dark:bg-[#091812] ${
          canManageOrders && canManageCatalog
            ? 'grid-cols-4'
            : canManageCatalog
              ? 'grid-cols-3'
              : 'grid-cols-1'
        }`}
      >
        {(
          [
            ...(canManageOrders
              ? ([{ id: 'sales', label: 'Penjualan', icon: Package }] as const)
              : []),
            ...(canManageCatalog
              ? ([
                  { id: 'products', label: 'Produk', icon: ShoppingBag },
                  { id: 'discounts', label: 'Diskon', icon: Percent },
                  { id: 'shipping', label: 'Ongkir', icon: Truck },
                ] as const)
              : []),
          ]
        ).map((t) => {
          const Icon = t.icon;
          return (
            <button
              key={t.id}
              type="button"
              onClick={() => setSubTab(t.id)}
              className={`py-2 px-1.5 rounded-lg text-[11px] font-bold flex flex-col items-center justify-center gap-0.5 cursor-pointer transition-colors ${
                subTab === t.id
                  ? 'bg-white dark:bg-[#0C1E17] text-[#047857] dark:text-[#6EE7B7] shadow-xs'
                  : 'text-[#4D6659] dark:text-[#9CC2AE]'
              }`}
            >
              <Icon className="w-3.5 h-3.5" />
              <span>{t.label}</span>
            </button>
          );
        })}
      </div>

      {/* SUBTAB 1: PENJUALAN & PENGIRIMAN ORDER */}
      {subTab === 'sales' && (
        <div className="space-y-3">
          <div className="flex gap-1.5 overflow-x-auto no-scrollbar">
            <button
              type="button"
              onClick={() => setOrderStatusFilter('ALL')}
              className={`px-2.5 py-1.5 rounded-lg text-[11px] font-bold whitespace-nowrap cursor-pointer ${
                orderStatusFilter === 'ALL'
                  ? 'bg-[#047857] text-white'
                  : 'bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E]'
              }`}
            >
              Semua ({orders.length})
            </button>
            {ORDER_STATUS_OPTIONS.map((st) => (
              <button
                key={st.value}
                type="button"
                onClick={() => setOrderStatusFilter(st.value)}
                className={`px-2.5 py-1.5 rounded-lg text-[11px] font-semibold whitespace-nowrap cursor-pointer ${
                  orderStatusFilter === st.value
                    ? 'bg-[#B45309] text-white'
                    : 'bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E]'
                }`}
              >
                {st.label}
              </button>
            ))}
          </div>

          {filteredOrders.length === 0 ? (
            <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-6 text-center text-xs text-[#4D6659] dark:text-[#9CC2AE]">
              Belum ada pesanan masuk pada filter status ini.
            </div>
          ) : (
            filteredOrders.map((order) => {
              const isOpen = expandedOrderId === order.id;
              const edit = orderEdits[order.id];
              return (
                <div
                  key={order.id}
                  className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3.5 space-y-2.5"
                >
                  <div className="flex items-start justify-between gap-2">
                    <div className="min-w-0 flex-1">
                      <div className="flex items-center gap-1.5 flex-wrap">
                        <span className="text-xs font-extrabold text-[#047857] dark:text-[#34D399]">
                          {order.orderCode}
                        </span>
                        <span className="px-2 py-0.5 rounded bg-[#F4F8F5] dark:bg-[#091812] text-[10px] font-bold">
                          {order.orderStatus}
                        </span>
                        <span className="px-2 py-0.5 rounded bg-[#FFFBEB] dark:bg-[#451A03] text-[#B45309] dark:text-[#FCD34D] text-[10px] font-bold">
                          {order.orderType}
                        </span>
                      </div>
                      <p className="text-xs font-bold mt-1 truncate">
                        {order.buyerName} · {order.buyerPhone}
                      </p>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] tabular-nums">
                        {order.items.length} item · Total{' '}
                        <strong className="text-[#0B1F16] dark:text-[#ECFDF5]">
                          {formatIdr(order.totalIdr)}
                        </strong>{' '}
                        · {order.paymentMethod}
                      </p>
                      {(order.paymentProofNote || order.paymentProofImageUrl) && (
                        <div className="mt-1 flex items-center gap-2 flex-wrap">
                          {order.paymentProofNote && (
                            <p className="text-[11px] text-emerald-700 dark:text-emerald-300">
                              Bukti bayar: {order.paymentProofNote}
                            </p>
                          )}
                          {order.paymentProofImageUrl && (
                            <button
                              type="button"
                              onClick={() =>
                                setPreviewReceiptUrl(
                                  order.paymentProofImageUrl || null
                                )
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
                      onClick={() => openEditOrder(order)}
                      className="p-2 rounded-lg hover:bg-[#F4F8F5] dark:hover:bg-[#132E24] cursor-pointer shrink-0"
                      aria-label="Kelola Pesanan"
                    >
                      {isOpen ? (
                        <ChevronUp className="w-4 h-4" />
                      ) : (
                        <ChevronDown className="w-4 h-4" />
                      )}
                    </button>
                  </div>

                  {isOpen && edit && (
                    <div className="pt-2.5 border-t border-[#D8E6DD] dark:border-[#1B3B2E] space-y-2.5 text-xs">
                      <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] p-2.5 space-y-1 text-[11px]">
                        <p className="font-bold">Item Dipesan:</p>
                        {order.items.map((it, i) => (
                          <p key={i}>
                            • {it.quantity}x {it.title} ({it.selectedVariant})
                          </p>
                        ))}
                        {order.shippingAddress && (
                          <p className="pt-1">
                            <strong>Alamat:</strong> {order.shippingAddress}
                          </p>
                        )}
                        {order.roamingTargetNumber && (
                          <p>
                            <strong>Target Roaming/eSIM:</strong>{' '}
                            {order.roamingTargetNumber}
                          </p>
                        )}
                        {order.buyerNote && (
                          <p>
                            <strong>Catatan Pembeli:</strong> {order.buyerNote}
                          </p>
                        )}
                      </div>

                      {order.paymentProofImageUrl && (
                        <button
                          type="button"
                          onClick={() =>
                            setPreviewReceiptUrl(
                              order.paymentProofImageUrl || null
                            )
                          }
                          className="w-full flex items-center gap-2.5 p-2 rounded-xl bg-emerald-50 dark:bg-emerald-950/40 border border-emerald-200 dark:border-emerald-800 text-left cursor-pointer hover:border-[#047857]"
                        >
                          <img
                            src={order.paymentProofImageUrl}
                            alt="Foto bukti bayar pesanan"
                            className="w-12 h-12 rounded-lg object-cover border border-emerald-200 dark:border-emerald-800 shrink-0"
                          />
                          <div className="min-w-0 flex-1">
                            <p className="font-bold text-emerald-800 dark:text-emerald-200 flex items-center gap-1">
                              <ImageIcon className="w-3.5 h-3.5 shrink-0" />
                              <span>Lihat Foto Bukti Pembayaran</span>
                            </p>
                            <p className="text-[10px] text-emerald-700 dark:text-emerald-300 truncate">
                              Ketuk untuk memperbesar sebelum mengubah status pesanan
                            </p>
                          </div>
                        </button>
                      )}

                      <div className="space-y-1">
                        <label className="block font-bold">Status Pesanan</label>
                        <select
                          value={edit.orderStatus}
                          onChange={(e) =>
                            setOrderEdits((prev) => ({
                              ...prev,
                              [order.id]: {
                                ...edit,
                                orderStatus: e.target.value as StoreOrderStatus,
                              },
                            }))
                          }
                          className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] outline-none"
                        >
                          {ORDER_STATUS_OPTIONS.map((opt) => (
                            <option key={opt.value} value={opt.value}>
                              {opt.label}
                            </option>
                          ))}
                        </select>
                      </div>

                      {order.orderType !== 'ROAMING' && (
                        <div className="grid grid-cols-2 gap-2">
                          <div>
                            <label className="block text-[11px] font-bold mb-1">
                              Kurir
                            </label>
                            <input
                              type="text"
                              value={edit.shippingCourier}
                              onChange={(e) =>
                                setOrderEdits((prev) => ({
                                  ...prev,
                                  [order.id]: {
                                    ...edit,
                                    shippingCourier: e.target.value,
                                  },
                                }))
                              }
                              className="w-full px-2.5 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] outline-none"
                            />
                          </div>
                          <div>
                            <label className="block text-[11px] font-bold mb-1">
                              Nomor Resi (AWB)
                            </label>
                            <input
                              type="text"
                              value={edit.trackingNumber}
                              onChange={(e) =>
                                setOrderEdits((prev) => ({
                                  ...prev,
                                  [order.id]: {
                                    ...edit,
                                    trackingNumber: e.target.value,
                                  },
                                }))
                              }
                              placeholder="Contoh: JNE882391023"
                              className="w-full px-2.5 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] outline-none"
                            />
                          </div>
                        </div>
                      )}

                      {order.orderType !== 'PHYSICAL' && (
                        <div className="space-y-2 rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B]/35 p-2.5 border border-[#10B981]/40">
                          <div>
                            <label className="block text-[11px] font-bold mb-1">
                              Kode Aktivasi eSIM / LPA / Status Inject
                            </label>
                            <input
                              type="text"
                              value={edit.roamingActivationCode}
                              onChange={(e) =>
                                setOrderEdits((prev) => ({
                                  ...prev,
                                  [order.id]: {
                                    ...edit,
                                    roamingActivationCode: e.target.value,
                                  },
                                }))
                              }
                              placeholder="LPA:1$smdp.example$CODE atau Kuota Inject Aktif"
                              className="w-full px-2.5 py-2 rounded-lg bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] font-mono text-[11px] outline-none"
                            />
                          </div>
                          <div>
                            <label className="block text-[11px] font-bold mb-1">
                              Panduan Aktivasi ke Jamaah
                            </label>
                            <input
                              type="text"
                              value={edit.roamingActivationNote}
                              onChange={(e) =>
                                setOrderEdits((prev) => ({
                                  ...prev,
                                  [order.id]: {
                                    ...edit,
                                    roamingActivationNote: e.target.value,
                                  },
                                }))
                              }
                              placeholder="Aktifkan Data Roaming setibanya di Bandara Jeddah/Madinah"
                              className="w-full px-2.5 py-2 rounded-lg bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] outline-none"
                            />
                          </div>
                        </div>
                      )}

                      <div>
                        <label className="block text-[11px] font-bold mb-1">
                          Catatan Internal Admin
                        </label>
                        <input
                          type="text"
                          value={edit.adminNotes}
                          onChange={(e) =>
                            setOrderEdits((prev) => ({
                              ...prev,
                              [order.id]: {
                                ...edit,
                                adminNotes: e.target.value,
                              },
                            }))
                          }
                          className="w-full px-2.5 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] outline-none"
                        />
                      </div>

                      <button
                        type="button"
                        disabled={busyKey === `ord-${order.id}`}
                        onClick={() => void handleSaveOrderFulfillment(order)}
                        className="w-full py-2.5 rounded-xl bg-[#047857] hover:bg-[#065F46] text-white font-bold flex items-center justify-center gap-1.5 cursor-pointer"
                      >
                        <Save className="w-3.5 h-3.5" />
                        <span>Simpan Perubahan Pesanan</span>
                      </button>
                    </div>
                  )}
                </div>
              );
            })
          )}
        </div>
      )}

      {/* SUBTAB 2: PRODUK & KUOTA ROAMING */}
      {subTab === 'products' && (
        <div className="space-y-3">
          <div className="flex items-center justify-between gap-2">
            <button
              type="button"
              onClick={openNewProductForm}
              className="flex-1 py-2.5 px-3 rounded-xl bg-[#047857] hover:bg-[#065F46] text-white text-xs font-bold flex items-center justify-center gap-1.5 cursor-pointer"
            >
              <Plus className="w-4 h-4" />
              <span>Tambah Produk / Kuota Roaming</span>
            </button>
            <button
              type="button"
              disabled={busyKey === 'seed'}
              onClick={() => void handleSeedCatalog()}
              className="py-2.5 px-3 rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B] text-[#047857] dark:text-[#6EE7B7] text-xs font-bold cursor-pointer"
              title="Reset / Muat 14 Katalog Starter"
            >
              Seed Awal
            </button>
          </div>

          {products.map((p) => (
            <div
              key={p.id}
              className="rounded-[16px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3 flex items-center gap-3"
            >
              <img
                src={resolveStoreProductImage(p.imageKey, p.imageUrl)}
                alt={p.title}
                onError={(e) => {
                  e.currentTarget.src = STORE_IMAGE_MAP.ihram;
                }}
                className="w-14 h-14 rounded-xl object-cover shrink-0 border border-[#D8E6DD] dark:border-[#1B3B2E]"
              />
              <div className="min-w-0 flex-1">
                <div className="flex items-center gap-1.5 flex-wrap">
                  <span className="text-[10px] font-bold px-1.5 py-0.5 rounded bg-[#ECFDF5] dark:bg-[#064E3B] text-[#047857] dark:text-[#6EE7B7]">
                    {p.category}
                  </span>
                  {p.category === 'ROAMING' && (
                    <span className="text-[10px] font-bold px-1.5 py-0.5 rounded bg-[#FFFBEB] dark:bg-[#451A03] text-[#B45309] dark:text-[#FCD34D] flex items-center gap-1">
                      <Wifi className="w-2.5 h-2.5" />
                      {p.countryCode} · {p.quotaLabel}
                    </span>
                  )}
                  {!p.active && (
                    <span className="text-[10px] font-bold text-red-600">
                      NONAKTIF
                    </span>
                  )}
                </div>
                <p className="text-xs font-bold truncate mt-0.5">{p.title}</p>
                <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] tabular-nums">
                  {formatIdr(p.priceIdr)} · Stok: {p.stock} · SKU: {p.sku}
                </p>
              </div>
              <div className="flex items-center gap-1 shrink-0">
                <button
                  type="button"
                  onClick={() => openEditProductForm(p)}
                  className="p-2 rounded-lg text-[#047857] hover:bg-[#ECFDF5] dark:hover:bg-[#064E3B] cursor-pointer"
                  aria-label={`Edit ${p.title}`}
                >
                  <Pencil className="w-3.5 h-3.5" />
                </button>
                <button
                  type="button"
                  disabled={busyKey === `del-p-${p.id}`}
                  onClick={() => void handleDeleteProduct(p)}
                  className="p-2 rounded-lg text-red-600 hover:bg-red-50 dark:hover:bg-red-950/40 cursor-pointer"
                  aria-label={`Hapus ${p.title}`}
                >
                  <Trash2 className="w-3.5 h-3.5" />
                </button>
              </div>
            </div>
          ))}
        </div>
      )}

      {/* SUBTAB 3: DISKON & KODE PROMO */}
      {subTab === 'discounts' && (
        <div className="space-y-3">
          <button
            type="button"
            onClick={openNewDiscountForm}
            className="w-full py-2.5 px-3 rounded-xl bg-[#B45309] hover:bg-[#92400E] text-white text-xs font-bold flex items-center justify-center gap-1.5 cursor-pointer"
          >
            <Ticket className="w-4 h-4" />
            <span>Buat Kode Diskon / Voucher Baru</span>
          </button>

          {discounts.map((d) => (
            <div
              key={d.code}
              className="rounded-[16px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3.5 flex items-center justify-between gap-2"
            >
              <div className="min-w-0 flex-1">
                <div className="flex items-center gap-1.5">
                  <span className="text-xs font-extrabold tracking-wide text-[#B45309] dark:text-[#FCD34D]">
                    {d.code}
                  </span>
                  <span className="px-1.5 py-0.5 rounded bg-[#ECFDF5] dark:bg-[#064E3B] text-[10px] font-bold text-[#047857] dark:text-[#6EE7B7]">
                    {d.appliesToCategory}
                  </span>
                  {!d.active && (
                    <span className="text-[10px] font-bold text-red-600">
                      NONAKTIF
                    </span>
                  )}
                </div>
                <p className="text-xs font-semibold truncate mt-0.5">
                  {d.title}
                </p>
                <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] tabular-nums">
                  {d.discountType === 'PERCENT'
                    ? `Diskon ${d.discountValue}% (Maks ${formatIdr(
                        d.maxDiscountIdr
                      )})`
                    : `Potongan ${formatIdr(d.discountValue)}`}{' '}
                  · Min. belanja {formatIdr(d.minSubtotalIdr)}
                </p>
              </div>

              <div className="flex items-center gap-1 shrink-0">
                <button
                  type="button"
                  onClick={() => openEditDiscountForm(d)}
                  className="p-2 rounded-lg text-[#047857] hover:bg-[#ECFDF5] dark:hover:bg-[#064E3B] cursor-pointer"
                  aria-label={`Edit ${d.code}`}
                >
                  <Pencil className="w-3.5 h-3.5" />
                </button>
                <button
                  type="button"
                  disabled={busyKey === `del-d-${d.code}`}
                  onClick={() => void handleDeleteDiscount(d.code)}
                  className="p-2 rounded-lg text-red-600 hover:bg-red-50 dark:hover:bg-red-950/40 cursor-pointer"
                  aria-label={`Hapus ${d.code}`}
                >
                  <Trash2 className="w-3.5 h-3.5" />
                </button>
              </div>
            </div>
          ))}
        </div>
      )}

      {/* SUBTAB 4: PENGATURAN PENGIRIMAN & TOKO */}
      {subTab === 'shipping' && (
        <div className="rounded-[20px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3 text-xs">
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <Store className="w-4 h-4 text-[#047857] dark:text-[#34D399]" />
              <span className="text-sm font-bold">Status &amp; Tarif Toko</span>
            </div>
            <label className="flex items-center gap-2 cursor-pointer">
              <span className="font-semibold">Buka Toko</span>
              <input
                type="checkbox"
                checked={settingsDraft.storeOpen}
                onChange={(e) =>
                  setSettingsDraft((prev) => ({
                    ...prev,
                    storeOpen: e.target.checked,
                  }))
                }
                className="w-5 h-5 accent-[#047857]"
              />
            </label>
          </div>

          <div className="space-y-1">
            <label className="block font-bold">Headline Banner Toko</label>
            <input
              type="text"
              value={settingsDraft.storeHeadline}
              onChange={(e) =>
                setSettingsDraft((prev) => ({
                  ...prev,
                  storeHeadline: e.target.value,
                }))
              }
              className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] outline-none"
            />
          </div>

          <div className="space-y-1">
            <label className="block font-bold">
              Instruksi Pembayaran (BSI / QRIS / COD Travel)
            </label>
            <textarea
              rows={2}
              value={settingsDraft.paymentInstructions}
              onChange={(e) =>
                setSettingsDraft((prev) => ({
                  ...prev,
                  paymentInstructions: e.target.value,
                }))
              }
              className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] outline-none resize-none"
            />
          </div>

          <div className="grid grid-cols-2 gap-2.5">
            <div>
              <label className="block font-bold mb-1">
                Gratis Ongkir Min. (Rp)
              </label>
              <input
                type="number"
                value={settingsDraft.freeShippingThresholdIdr}
                onChange={(e) =>
                  setSettingsDraft((prev) => ({
                    ...prev,
                    freeShippingThresholdIdr: Number(e.target.value) || 0,
                  }))
                }
                className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] tabular-nums outline-none"
              />
            </div>
            <div>
              <label className="block font-bold mb-1">WhatsApp Admin</label>
              <input
                type="text"
                value={settingsDraft.whatsappContact}
                onChange={(e) =>
                  setSettingsDraft((prev) => ({
                    ...prev,
                    whatsappContact: e.target.value,
                  }))
                }
                className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] outline-none"
              />
            </div>
            <div>
              <label className="block font-bold mb-1">Tarif JNE (Rp)</label>
              <input
                type="number"
                value={settingsDraft.jneRateIdr}
                onChange={(e) =>
                  setSettingsDraft((prev) => ({
                    ...prev,
                    jneRateIdr: Number(e.target.value) || 0,
                  }))
                }
                className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] tabular-nums outline-none"
              />
            </div>
            <div>
              <label className="block font-bold mb-1">Tarif J&amp;T (Rp)</label>
              <input
                type="number"
                value={settingsDraft.jntRateIdr}
                onChange={(e) =>
                  setSettingsDraft((prev) => ({
                    ...prev,
                    jntRateIdr: Number(e.target.value) || 0,
                  }))
                }
                className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] tabular-nums outline-none"
              />
            </div>
            <div>
              <label className="block font-bold mb-1">Tarif SiCepat (Rp)</label>
              <input
                type="number"
                value={settingsDraft.sicepatRateIdr}
                onChange={(e) =>
                  setSettingsDraft((prev) => ({
                    ...prev,
                    sicepatRateIdr: Number(e.target.value) || 0,
                  }))
                }
                className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] tabular-nums outline-none"
              />
            </div>
            <div>
              <label className="block font-bold mb-1">
                Kargo Haramain (Rp)
              </label>
              <input
                type="number"
                value={settingsDraft.haramainCargoRateIdr}
                onChange={(e) =>
                  setSettingsDraft((prev) => ({
                    ...prev,
                    haramainCargoRateIdr: Number(e.target.value) || 0,
                  }))
                }
                className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] tabular-nums outline-none"
              />
            </div>
          </div>

          <button
            type="button"
            disabled={busyKey === 'save-settings'}
            onClick={() => void handleSaveSettings()}
            className="w-full py-3 rounded-xl bg-[#047857] hover:bg-[#065F46] text-white text-xs font-bold flex items-center justify-center gap-2 cursor-pointer"
          >
            <Save className="w-4 h-4" />
            <span>Simpan Pengaturan Toko &amp; Ongkir</span>
          </button>
        </div>
      )}

      {/* PRODUCT MODAL FORM */}
      {showProductForm && (
        <div
          role="dialog"
          aria-modal="true"
          className="fixed inset-0 z-50 bg-black/55 backdrop-blur-[2px] flex items-end sm:items-center justify-center p-0 sm:p-4"
          onClick={() => setShowProductForm(false)}
        >
          <div
            className="w-full max-w-[430px] max-h-[90vh] overflow-y-auto rounded-t-[24px] sm:rounded-[24px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3 text-xs"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between">
              <h3 className="text-sm font-extrabold">
                {isNewProduct
                  ? 'Tambah Produk / Kuota Roaming'
                  : 'Edit Produk Toko'}
              </h3>
              <button
                type="button"
                onClick={() => setShowProductForm(false)}
                className="p-1.5 rounded-lg cursor-pointer"
                aria-label="Tutup form produk"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="grid grid-cols-2 gap-2">
              <div>
                <label className="block font-bold mb-1">Kategori</label>
                <select
                  value={productForm.category}
                  onChange={(e) => {
                    const cat = e.target.value as StoreCategory;
                    const pType: StoreProductType =
                      cat === 'ROAMING' ? 'DIGITAL_ROAMING' : 'PHYSICAL';
                    setProductForm((prev) => ({
                      ...prev,
                      category: cat,
                      productType: pType,
                      imageKey:
                        cat === 'ROAMING'
                          ? 'roaming'
                          : cat === 'OLEH_OLEH'
                            ? 'ajwa'
                            : 'ihram',
                    }));
                  }}
                  className="w-full px-2.5 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                >
                  <option value="PERLENGKAPAN">Perlengkapan Haji/Umroh</option>
                  <option value="OLEH_OLEH">Oleh-Oleh Tanah Suci</option>
                  <option value="ROAMING">Kuota Roaming</option>
                </select>
              </div>
              <div>
                <label className="block font-bold mb-1">SKU</label>
                <input
                  type="text"
                  value={productForm.sku}
                  onChange={(e) =>
                    setProductForm((prev) => ({ ...prev, sku: e.target.value }))
                  }
                  className="w-full px-2.5 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
                />
              </div>
            </div>

            <div>
              <label className="block font-bold mb-1">Nama Produk</label>
              <input
                type="text"
                value={productForm.title}
                onChange={(e) =>
                  setProductForm((prev) => ({ ...prev, title: e.target.value }))
                }
                placeholder="Misal: Kuota Roaming Arab Saudi 20 GB 15 Hari"
                className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
              />
            </div>

            <div>
              <label className="block font-bold mb-1">Subjudul Ringkas</label>
              <input
                type="text"
                value={productForm.subtitle}
                onChange={(e) =>
                  setProductForm((prev) => ({
                    ...prev,
                    subtitle: e.target.value,
                  }))
                }
                className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]"
              />
            </div>

            <div className="grid grid-cols-3 gap-2">
              <div>
                <label className="block font-bold mb-1">Harga Jual</label>
                <input
                  type="number"
                  value={productForm.priceIdr}
                  onChange={(e) =>
                    setProductForm((prev) => ({
                      ...prev,
                      priceIdr: Number(e.target.value) || 0,
                    }))
                  }
                  className="w-full px-2.5 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] tabular-nums"
                />
              </div>
              <div>
                <label className="block font-bold mb-1">Harga Coret</label>
                <input
                  type="number"
                  value={productForm.compareAtPriceIdr}
                  onChange={(e) =>
                    setProductForm((prev) => ({
                      ...prev,
                      compareAtPriceIdr: Number(e.target.value) || 0,
                    }))
                  }
                  className="w-full px-2.5 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] tabular-nums"
                />
              </div>
              <div>
                <label className="block font-bold mb-1">Stok</label>
                <input
                  type="number"
                  value={productForm.stock}
                  onChange={(e) =>
                    setProductForm((prev) => ({
                      ...prev,
                      stock: Number(e.target.value) || 0,
                    }))
                  }
                  className="w-full px-2.5 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] tabular-nums"
                />
              </div>
            </div>

            {productForm.category === 'ROAMING' && (
              <div className="rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B]/35 border border-[#10B981]/40 p-2.5 space-y-2">
                <p className="font-bold flex items-center gap-1 text-[#047857] dark:text-[#6EE7B7]">
                  <Globe className="w-3.5 h-3.5" />
                  <span>Spesifikasi Paket Roaming</span>
                </p>
                <div className="grid grid-cols-2 gap-2">
                  <input
                    type="text"
                    value={productForm.countryCode || ''}
                    onChange={(e) =>
                      setProductForm((prev) => ({
                        ...prev,
                        countryCode: e.target.value.toUpperCase(),
                      }))
                    }
                    placeholder="Kode Negara (SA/AE/TR/MY/EG/GL)"
                    className="px-2.5 py-1.5 rounded-lg bg-white dark:bg-[#0C1E17] border border-[#D8E6DD]"
                  />
                  <input
                    type="text"
                    value={productForm.countryName || ''}
                    onChange={(e) =>
                      setProductForm((prev) => ({
                        ...prev,
                        countryName: e.target.value,
                      }))
                    }
                    placeholder="Nama Negara / Wilayah"
                    className="px-2.5 py-1.5 rounded-lg bg-white dark:bg-[#0C1E17] border border-[#D8E6DD]"
                  />
                  <input
                    type="text"
                    value={productForm.quotaLabel || ''}
                    onChange={(e) =>
                      setProductForm((prev) => ({
                        ...prev,
                        quotaLabel: e.target.value,
                      }))
                    }
                    placeholder="Kuota (mis: 20 GB 5G)"
                    className="px-2.5 py-1.5 rounded-lg bg-white dark:bg-[#0C1E17] border border-[#D8E6DD]"
                  />
                  <input
                    type="number"
                    value={productForm.validityDays || 15}
                    onChange={(e) =>
                      setProductForm((prev) => ({
                        ...prev,
                        validityDays: Number(e.target.value) || 1,
                      }))
                    }
                    placeholder="Masa Aktif (Hari)"
                    className="px-2.5 py-1.5 rounded-lg bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] tabular-nums"
                  />
                </div>
                <input
                  type="text"
                  value={productForm.operatorNames || ''}
                  onChange={(e) =>
                    setProductForm((prev) => ({
                      ...prev,
                      operatorNames: e.target.value,
                    }))
                  }
                  placeholder="Operator (mis: STC · Mobily · Zain)"
                  className="w-full px-2.5 py-1.5 rounded-lg bg-white dark:bg-[#0C1E17] border border-[#D8E6DD]"
                />
              </div>
            )}

            <div className="grid grid-cols-2 gap-2">
              <div>
                <label className="block font-bold mb-1">Preset Gambar</label>
                <select
                  value={productForm.imageKey}
                  onChange={(e) =>
                    setProductForm((prev) => ({
                      ...prev,
                      imageKey: e.target.value,
                    }))
                  }
                  className="w-full px-2.5 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD]"
                >
                  <option value="ihram">Perlengkapan Ihram</option>
                  <option value="sajadah">Mukena &amp; Sajadah</option>
                  <option value="ajwa">Kurma Ajwa &amp; Oleh-Oleh</option>
                  <option value="roaming">eSIM &amp; Kuota Roaming</option>
                  <option value="hero">Banner Safar</option>
                </select>
              </div>
              <div>
                <label className="block font-bold mb-1">
                  Varian (pisah koma)
                </label>
                <input
                  type="text"
                  value={variantInput}
                  onChange={(e) => setVariantInput(e.target.value)}
                  className="w-full px-2.5 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD]"
                />
              </div>
            </div>

            <textarea
              rows={2}
              value={productForm.description}
              onChange={(e) =>
                setProductForm((prev) => ({
                  ...prev,
                  description: e.target.value,
                }))
              }
              placeholder="Deskripsi lengkap produk..."
              className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] resize-none"
            />

            <div className="flex items-center justify-between pt-1">
              <label className="flex items-center gap-2 cursor-pointer">
                <input
                  type="checkbox"
                  checked={productForm.isFeatured}
                  onChange={(e) =>
                    setProductForm((prev) => ({
                      ...prev,
                      isFeatured: e.target.checked,
                    }))
                  }
                  className="w-4 h-4 accent-[#B45309]"
                />
                <span>Produk Unggulan</span>
              </label>
              <label className="flex items-center gap-2 cursor-pointer">
                <input
                  type="checkbox"
                  checked={productForm.active}
                  onChange={(e) =>
                    setProductForm((prev) => ({
                      ...prev,
                      active: e.target.checked,
                    }))
                  }
                  className="w-4 h-4 accent-[#047857]"
                />
                <span>Tampilkan di Toko</span>
              </label>
            </div>

            <button
              type="button"
              disabled={busyKey === 'save-product'}
              onClick={() => void handleSaveProduct()}
              className="w-full py-3 rounded-xl bg-[#047857] hover:bg-[#065F46] text-white font-bold cursor-pointer"
            >
              Simpan Produk ke Cloud
            </button>
          </div>
        </div>
      )}

      {/* DISCOUNT MODAL FORM */}
      {showDiscountForm && (
        <div
          role="dialog"
          aria-modal="true"
          className="fixed inset-0 z-50 bg-black/55 backdrop-blur-[2px] flex items-end sm:items-center justify-center p-0 sm:p-4"
          onClick={() => setShowDiscountForm(false)}
        >
          <div
            className="w-full max-w-[400px] rounded-t-[24px] sm:rounded-[24px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3 text-xs"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between">
              <h3 className="text-sm font-extrabold">
                {isNewDiscount ? 'Buat Voucher Diskon' : 'Edit Voucher Diskon'}
              </h3>
              <button
                type="button"
                onClick={() => setShowDiscountForm(false)}
                className="p-1.5 rounded-lg cursor-pointer"
                aria-label="Tutup form diskon"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="grid grid-cols-2 gap-2">
              <div>
                <label className="block font-bold mb-1">Kode Promo</label>
                <input
                  type="text"
                  disabled={!isNewDiscount}
                  value={discountForm.code}
                  onChange={(e) =>
                    setDiscountForm((prev) => ({
                      ...prev,
                      code: e.target.value.toUpperCase(),
                    }))
                  }
                  placeholder="HAJI2026"
                  className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] uppercase font-bold"
                />
              </div>
              <div>
                <label className="block font-bold mb-1">Kategori</label>
                <select
                  value={discountForm.appliesToCategory}
                  onChange={(e) =>
                    setDiscountForm((prev) => ({
                      ...prev,
                      appliesToCategory: e.target.value as StoreDiscountScope,
                    }))
                  }
                  className="w-full px-2.5 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD]"
                >
                  <option value="ALL">Semua Kategori</option>
                  <option value="PERLENGKAPAN">Perlengkapan</option>
                  <option value="OLEH_OLEH">Oleh-Oleh</option>
                  <option value="ROAMING">Kuota Roaming</option>
                </select>
              </div>
            </div>

            <div>
              <label className="block font-bold mb-1">Judul Promo</label>
              <input
                type="text"
                value={discountForm.title}
                onChange={(e) =>
                  setDiscountForm((prev) => ({
                    ...prev,
                    title: e.target.value,
                  }))
                }
                placeholder="Promo Jamaah Awal Tahun"
                className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD]"
              />
            </div>

            <div className="grid grid-cols-2 gap-2">
              <div>
                <label className="block font-bold mb-1">Tipe Potongan</label>
                <select
                  value={discountForm.discountType}
                  onChange={(e) =>
                    setDiscountForm((prev) => ({
                      ...prev,
                      discountType: e.target.value as StoreDiscountType,
                    }))
                  }
                  className="w-full px-2.5 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD]"
                >
                  <option value="PERCENT">Persen (%)</option>
                  <option value="FIXED">Nominal (Rp)</option>
                </select>
              </div>
              <div>
                <label className="block font-bold mb-1">Nilai Diskon</label>
                <input
                  type="number"
                  value={discountForm.discountValue}
                  onChange={(e) =>
                    setDiscountForm((prev) => ({
                      ...prev,
                      discountValue: Number(e.target.value) || 1,
                    }))
                  }
                  className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] tabular-nums"
                />
              </div>
              <div>
                <label className="block font-bold mb-1">Min. Belanja</label>
                <input
                  type="number"
                  value={discountForm.minSubtotalIdr}
                  onChange={(e) =>
                    setDiscountForm((prev) => ({
                      ...prev,
                      minSubtotalIdr: Number(e.target.value) || 0,
                    }))
                  }
                  className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] tabular-nums"
                />
              </div>
              <div>
                <label className="block font-bold mb-1">
                  Maks. Diskon (Rp)
                </label>
                <input
                  type="number"
                  value={discountForm.maxDiscountIdr}
                  onChange={(e) =>
                    setDiscountForm((prev) => ({
                      ...prev,
                      maxDiscountIdr: Number(e.target.value) || 0,
                    }))
                  }
                  className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] tabular-nums"
                />
              </div>
            </div>

            <div className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <label className="font-bold">Berlaku (Hari):</label>
                <input
                  type="number"
                  value={discountDaysValid}
                  onChange={(e) =>
                    setDiscountDaysValid(Number(e.target.value) || 1)
                  }
                  className="w-20 px-2.5 py-1.5 rounded-lg bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] tabular-nums"
                />
              </div>
              <label className="flex items-center gap-2 cursor-pointer">
                <input
                  type="checkbox"
                  checked={discountForm.active}
                  onChange={(e) =>
                    setDiscountForm((prev) => ({
                      ...prev,
                      active: e.target.checked,
                    }))
                  }
                  className="w-4 h-4 accent-[#047857]"
                />
                <span>Aktif</span>
              </label>
            </div>

            <button
              type="button"
              disabled={busyKey === 'save-discount'}
              onClick={() => void handleSaveDiscount()}
              className="w-full py-3 rounded-xl bg-[#B45309] hover:bg-[#92400E] text-white font-bold cursor-pointer"
            >
              Simpan Kode Promo
            </button>
          </div>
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
              <p className="text-xs font-bold">Foto Bukti Pembayaran Toko</p>
              <button
                type="button"
                onClick={() => setPreviewReceiptUrl(null)}
                aria-label="Tutup foto bukti pembayaran"
                className="p-1.5 rounded-lg hover:bg-[#F4F8F5] dark:hover:bg-[#132E24] cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            <img
              src={previewReceiptUrl}
              alt="Foto bukti pembayaran pesanan toko"
              className="w-full max-h-[70vh] object-contain rounded-xl bg-black/5"
            />
          </div>
        </div>
      )}
    </div>
  );
}
