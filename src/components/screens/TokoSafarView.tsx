import { useEffect, useMemo, useState } from 'react';
import { User } from 'firebase/auth';
import {
  ArrowLeft,
  Camera,
  Check,
  CheckCircle2,
  Copy,
  Globe,
  Image as ImageIcon,
  Info,
  Minus,
  Package,
  Plus,
  Search,
  ShoppingBag,
  ShoppingCart,
  Wifi,
  Sparkles,
  Tag,
  Trash2,
  Truck,
  X,
} from 'lucide-react';
import { compressReceiptImage } from '../../utils/imageCompress';
import {
  DEFAULT_STORE_SETTINGS,
  evaluatePromoDiscount,
  formatIdr,
  resolveStoreProductImage,
  STARTER_STORE_DISCOUNTS,
  STARTER_STORE_PRODUCTS,
  STORE_IMAGE_MAP,
} from '../../data/storeCatalogSeed';
import {
  buyerCancelOrder,
  buyerConfirmOrderCompleted,
  buyerSubmitPaymentProof,
  createStoreOrder,
  subscribeToMyStoreOrders,
  subscribeToStoreDiscounts,
  subscribeToStoreProducts,
  subscribeToStoreSettings,
} from '../../services/storeSyncService';
import { VehicleProfile } from '../../types/convoy';
import {
  StoreCartItem,
  StoreCategory,
  StoreDiscount,
  StoreOrder,
  StoreOrderStatus,
  StoreProduct,
  StoreSettings,
  StoreShippingCourierId,
} from '../../types/store';

interface TokoSafarViewProps {
  authUser: User | null;
  userProfile: VehicleProfile;
  onBack: () => void;
  onGoogleSignIn?: () => void;
}

type StoreTab = 'shop' | 'orders';
type CategoryFilter = 'ALL' | StoreCategory;
type RoamingCountryFilter = 'ALL' | 'SA' | 'AE' | 'TR' | 'MY' | 'EG' | 'GL';

const CATEGORY_TABS: Array<{ id: CategoryFilter; label: string }> = [
  { id: 'ALL', label: 'Semua' },
  { id: 'PERLENGKAPAN', label: 'Perlengkapan' },
  { id: 'OLEH_OLEH', label: 'Oleh-Oleh' },
  { id: 'ROAMING', label: 'Kuota Roaming' },
];

const ROAMING_COUNTRIES: Array<{ id: RoamingCountryFilter; label: string }> = [
  { id: 'ALL', label: 'Semua Negara' },
  { id: 'SA', label: 'Arab Saudi' },
  { id: 'AE', label: 'UEA & Qatar' },
  { id: 'TR', label: 'Turki' },
  { id: 'MY', label: 'Malaysia/SG' },
  { id: 'EG', label: 'Mesir' },
  { id: 'GL', label: 'Global 120+' },
];

const ORDER_STATUS_META: Record<
  StoreOrderStatus,
  { label: string; className: string }
> = {
  PENDING_PAYMENT: {
    label: 'Menunggu Pembayaran',
    className:
      'bg-[#FFFBEB] dark:bg-[#451A03]/70 text-[#B45309] dark:text-[#FCD34D]',
  },
  PAID: {
    label: 'Sudah Dibayar',
    className:
      'bg-[#ECFDF5] dark:bg-[#064E3B]/70 text-[#047857] dark:text-[#6EE7B7]',
  },
  PROCESSING: {
    label: 'Sedang Diproses',
    className:
      'bg-sky-50 dark:bg-sky-950/60 text-sky-700 dark:text-sky-300',
  },
  SHIPPED: {
    label: 'Dalam Pengiriman',
    className:
      'bg-indigo-50 dark:bg-indigo-950/60 text-indigo-700 dark:text-indigo-300',
  },
  ACTIVATED: {
    label: 'Roaming Aktif',
    className:
      'bg-emerald-100 dark:bg-emerald-950/80 text-emerald-800 dark:text-emerald-300',
  },
  COMPLETED: {
    label: 'Selesai',
    className:
      'bg-emerald-600 text-white',
  },
  CANCELED: {
    label: 'Dibatalkan',
    className:
      'bg-red-50 dark:bg-red-950/60 text-red-700 dark:text-red-300',
  },
};

export function TokoSafarView({
  authUser,
  userProfile,
  onBack,
  onGoogleSignIn,
}: TokoSafarViewProps) {
  const [activeTab, setActiveTab] = useState<StoreTab>('shop');
  const [cloudProducts, setCloudProducts] = useState<StoreProduct[]>([]);
  const [productsLoaded, setProductsLoaded] = useState(false);
  const [cloudDiscounts, setCloudDiscounts] = useState<StoreDiscount[]>([]);
  const [discountsLoaded, setDiscountsLoaded] = useState(false);
  const [storeSettings, setStoreSettings] = useState<StoreSettings>(
    DEFAULT_STORE_SETTINGS
  );
  const [myOrders, setMyOrders] = useState<StoreOrder[]>([]);
  const [storeError, setStoreError] = useState<string | null>(null);
  const [toastMsg, setToastMsg] = useState<string | null>(null);

  // Filters & browsing
  const [searchQuery, setSearchQuery] = useState('');
  const [categoryFilter, setCategoryFilter] = useState<CategoryFilter>('ALL');
  const [countryFilter, setCountryFilter] =
    useState<RoamingCountryFilter>('ALL');
  const [selectedProduct, setSelectedProduct] = useState<StoreProduct | null>(
    null
  );
  const [detailVariant, setDetailVariant] = useState('');
  const [detailQty, setDetailQty] = useState(1);

  // Cart & checkout state
  const [cart, setCart] = useState<StoreCartItem[]>([]);
  const [showCartModal, setShowCartModal] = useState(false);
  const [promoCodeInput, setPromoCodeInput] = useState('');
  const [appliedPromoCode, setAppliedPromoCode] = useState('');
  const [courierId, setCourierId] = useState<StoreShippingCourierId>('JNE');
  const [buyerName, setBuyerName] = useState(
    userProfile.fullName?.trim() || authUser?.displayName?.trim() || ''
  );
  const [buyerEmail, setBuyerEmail] = useState(
    userProfile.email?.trim() || authUser?.email?.trim() || ''
  );
  const [buyerPhone, setBuyerPhone] = useState(
    userProfile.emergencyContact?.trim() || ''
  );
  const [shippingAddress, setShippingAddress] = useState('');
  const [roamingTargetNumber, setRoamingTargetNumber] = useState('');
  const [paymentMethod, setPaymentMethod] = useState('Transfer Bank BSI');
  const [buyerNote, setBuyerNote] = useState('');
  const [isSubmittingOrder, setIsSubmittingOrder] = useState(false);

  // Orders actions
  const [proofOrderId, setProofOrderId] = useState<string | null>(null);
  const [proofText, setProofText] = useState('');
  const [proofImageUrl, setProofImageUrl] = useState('');
  const [isCompressingProof, setIsCompressingProof] = useState(false);
  const [previewReceiptUrl, setPreviewReceiptUrl] = useState<string | null>(null);
  const [orderBusyId, setOrderBusyId] = useState<string | null>(null);
  const [copiedValue, setCopiedValue] = useState<string | null>(null);

  useEffect(() => {
    const unsubProducts = subscribeToStoreProducts(
      (items) => {
        setCloudProducts(items);
        setProductsLoaded(true);
      },
      (err) => {
        setStoreError(err);
        setProductsLoaded(true);
      }
    );
    const unsubDiscounts = subscribeToStoreDiscounts(
      (items) => {
        setCloudDiscounts(items);
        setDiscountsLoaded(true);
      },
      () => setDiscountsLoaded(true)
    );
    const unsubSettings = subscribeToStoreSettings((cfg) => {
      setStoreSettings(cfg);
    });
    return () => {
      unsubProducts();
      unsubDiscounts();
      unsubSettings();
    };
  }, []);

  useEffect(() => {
    const unsubOrders = subscribeToMyStoreOrders(
      authUser?.uid,
      (orders) => setMyOrders(orders),
      (err) => setStoreError(err)
    );
    return () => unsubOrders();
  }, [authUser?.uid]);

  useEffect(() => {
    if (!buyerName && (userProfile.fullName || authUser?.displayName)) {
      setBuyerName(userProfile.fullName || authUser?.displayName || '');
    }
    if (!buyerEmail && (userProfile.email || authUser?.email)) {
      setBuyerEmail(userProfile.email || authUser?.email || '');
    }
  }, [
    authUser?.displayName,
    authUser?.email,
    buyerEmail,
    buyerName,
    userProfile.email,
    userProfile.fullName,
  ]);

  const showToast = (msg: string) => {
    setToastMsg(msg);
    window.setTimeout(() => {
      setToastMsg((cur) => (cur === msg ? null : cur));
    }, 3200);
  };

  const catalogProducts = useMemo(() => {
    const base =
      productsLoaded && cloudProducts.length > 0
        ? cloudProducts
        : STARTER_STORE_PRODUCTS;
    return base.filter((p) => p.active);
  }, [cloudProducts, productsLoaded]);

  const availableDiscounts = useMemo(() => {
    const base =
      discountsLoaded && cloudDiscounts.length > 0
        ? cloudDiscounts
        : STARTER_STORE_DISCOUNTS;
    const now = Date.now();
    return base.filter(
      (d) => d.active && (d.validUntilMs <= 0 || d.validUntilMs > now)
    );
  }, [cloudDiscounts, discountsLoaded]);

  const filteredProducts = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return catalogProducts.filter((p) => {
      if (categoryFilter !== 'ALL' && p.category !== categoryFilter) {
        return false;
      }
      if (
        categoryFilter === 'ROAMING' &&
        countryFilter !== 'ALL' &&
        (p.countryCode || '').toUpperCase() !== countryFilter
      ) {
        return false;
      }
      if (!q) return true;
      return (
        p.title.toLowerCase().includes(q) ||
        p.subtitle.toLowerCase().includes(q) ||
        p.sku.toLowerCase().includes(q) ||
        (p.countryName || '').toLowerCase().includes(q) ||
        (p.operatorNames || '').toLowerCase().includes(q)
      );
    });
  }, [catalogProducts, categoryFilter, countryFilter, searchQuery]);

  const cartItemCount = useMemo(
    () => cart.reduce((sum, c) => sum + c.quantity, 0),
    [cart]
  );

  const cartHasPhysical = useMemo(
    () => cart.some((c) => c.product.productType === 'PHYSICAL'),
    [cart]
  );
  const cartHasRoaming = useMemo(
    () => cart.some((c) => c.product.productType === 'DIGITAL_ROAMING'),
    [cart]
  );

  const physicalSubtotalIdr = useMemo(
    () =>
      cart
        .filter((c) => c.product.productType === 'PHYSICAL')
        .reduce((sum, c) => sum + c.product.priceIdr * c.quantity, 0),
    [cart]
  );

  const subtotalIdr = useMemo(
    () => cart.reduce((sum, c) => sum + c.product.priceIdr * c.quantity, 0),
    [cart]
  );

  const selectedDiscountObj = useMemo(() => {
    const code = appliedPromoCode.trim().toUpperCase();
    if (!code) return null;
    return availableDiscounts.find((d) => d.code.toUpperCase() === code) || null;
  }, [appliedPromoCode, availableDiscounts]);

  const promoEval = useMemo(() => {
    if (!appliedPromoCode.trim()) {
      return { valid: false, discountAmountIdr: 0, message: '' };
    }
    return evaluatePromoDiscount(cart, selectedDiscountObj);
  }, [appliedPromoCode, cart, selectedDiscountObj]);

  const shippingOptions = useMemo(() => {
    const freeQualifies =
      cartHasPhysical &&
      storeSettings.freeShippingThresholdIdr > 0 &&
      physicalSubtotalIdr >= storeSettings.freeShippingThresholdIdr;

    return [
      {
        id: 'JNE' as StoreShippingCourierId,
        label: 'JNE Reguler / YES',
        eta: '2-3 hari kerja',
        cost: freeQualifies ? 0 : storeSettings.jneRateIdr,
      },
      {
        id: 'JNT' as StoreShippingCourierId,
        label: 'J&T Express',
        eta: '2-3 hari kerja',
        cost: freeQualifies ? 0 : storeSettings.jntRateIdr,
      },
      {
        id: 'SICEPAT' as StoreShippingCourierId,
        label: 'SiCepat HALU / Best',
        eta: '2-4 hari kerja',
        cost: freeQualifies ? 0 : storeSettings.sicepatRateIdr,
      },
      {
        id: 'HARAMAIN_CARGO' as StoreShippingCourierId,
        label: 'Kargo Hotel Makkah / Madinah',
        eta: 'Titip Travel / Kloter',
        cost: freeQualifies ? 0 : storeSettings.haramainCargoRateIdr,
      },
    ];
  }, [
    cartHasPhysical,
    physicalSubtotalIdr,
    storeSettings.freeShippingThresholdIdr,
    storeSettings.haramainCargoRateIdr,
    storeSettings.jneRateIdr,
    storeSettings.jntRateIdr,
    storeSettings.sicepatRateIdr,
  ]);

  const shippingCostIdr = useMemo(() => {
    if (cart.length === 0) return 0;
    let total = 0;
    if (cartHasPhysical) {
      const opt = shippingOptions.find((o) => o.id === courierId);
      total += opt ? opt.cost : storeSettings.jneRateIdr;
    }
    if (cartHasRoaming) {
      total += Math.max(0, storeSettings.roamingInstantFeeIdr || 0);
    }
    return total;
  }, [
    cart.length,
    cartHasPhysical,
    cartHasRoaming,
    courierId,
    shippingOptions,
    storeSettings.jneRateIdr,
    storeSettings.roamingInstantFeeIdr,
  ]);

  const totalIdr = Math.max(
    0,
    subtotalIdr - promoEval.discountAmountIdr + shippingCostIdr
  );

  const openProductDetail = (product: StoreProduct) => {
    setSelectedProduct(product);
    setDetailVariant(product.variantOptions[0] || 'Standar');
    setDetailQty(1);
  };

  const addToCart = (
    product: StoreProduct,
    variant?: string,
    qtyToAdd = 1
  ) => {
    if (!storeSettings.storeOpen) {
      showToast('Toko Safar sedang tutup sementara oleh Admin.');
      return;
    }
    if (product.stock <= 0) {
      showToast(`Stok ${product.title} sedang habis.`);
      return;
    }
    const chosenVariant =
      (variant || product.variantOptions[0] || 'Standar').trim();
    setCart((prev) => {
      const idx = prev.findIndex(
        (c) =>
          c.product.id === product.id && c.selectedVariant === chosenVariant
      );
      if (idx >= 0) {
        const next = [...prev];
        const nextQty = Math.min(
          product.stock,
          next[idx].quantity + qtyToAdd
        );
        next[idx] = { ...next[idx], quantity: nextQty };
        return next;
      }
      return [
        ...prev,
        {
          product,
          selectedVariant: chosenVariant,
          quantity: Math.min(product.stock, Math.max(1, qtyToAdd)),
        },
      ];
    });
    showToast(`Ditambahkan ke keranjang: ${product.title}`);
  };

  const updateCartQuantity = (
    productId: string,
    selectedVariant: string,
    delta: number
  ) => {
    setCart((prev) =>
      prev
        .map((c) => {
          if (
            c.product.id === productId &&
            c.selectedVariant === selectedVariant
          ) {
            const nextQty = Math.min(c.product.stock, c.quantity + delta);
            return { ...c, quantity: nextQty };
          }
          return c;
        })
        .filter((c) => c.quantity > 0)
    );
  };

  const handleApplyPromoCode = (overrideCode?: string) => {
    const clean = (overrideCode ?? promoCodeInput).trim().toUpperCase();
    setPromoCodeInput(clean);
    setAppliedPromoCode(clean);
  };

  const handleCopyText = async (text: string, label: string) => {
    try {
      await navigator.clipboard.writeText(text);
      setCopiedValue(label);
      setTimeout(() => setCopiedValue(null), 1600);
    } catch {
      // ignore
    }
  };

  const handleCheckoutSubmit = async () => {
    if (cart.length === 0) return;
    setStoreError(null);
    if (!storeSettings.storeOpen) {
      setStoreError('Toko Safar sedang ditutup sementara oleh Admin.');
      return;
    }
    if (!buyerName.trim() || !buyerPhone.trim()) {
      setStoreError('Isi Nama Lengkap dan Nomor HP / WhatsApp penerima.');
      return;
    }
    if (cartHasPhysical && !shippingAddress.trim()) {
      setStoreError(
        'Masukkan alamat pengiriman lengkap (atau nama Hotel di Makkah/Madinah untuk Kargo).'
      );
      return;
    }
    if (cartHasRoaming && !roamingTargetNumber.trim()) {
      setStoreError(
        'Masukkan nomor HP target / email penerima aktivasi eSIM / Kuota Roaming.'
      );
      return;
    }

    setIsSubmittingOrder(true);
    try {
      const selectedCourier = cartHasPhysical
        ? shippingOptions.find((o) => o.id === courierId)?.label || 'JNE'
        : 'Aktivasi Digital Roaming';
      const order = await createStoreOrder({
        buyerName,
        buyerEmail,
        buyerPhone,
        items: cart.map((c) => ({
          productId: c.product.id,
          sku: c.product.sku,
          title: c.product.title,
          category: c.product.category,
          productType: c.product.productType,
          selectedVariant: c.selectedVariant,
          quantity: c.quantity,
          unitPriceIdr: c.product.priceIdr,
          lineTotalIdr: c.product.priceIdr * c.quantity,
          countryName: c.product.countryName || '',
          quotaLabel: c.product.quotaLabel || '',
          validityDays: c.product.validityDays || 0,
        })),
        subtotalIdr,
        discountCode: promoEval.valid ? appliedPromoCode : '',
        discountAmountIdr: promoEval.valid ? promoEval.discountAmountIdr : 0,
        shippingCostIdr,
        shippingCourier: selectedCourier,
        shippingAddress: cartHasPhysical
          ? shippingAddress
          : 'Pengiriman Digital (eSIM / Inject)',
        roamingTargetNumber: cartHasRoaming ? roamingTargetNumber : '',
        paymentMethod,
        buyerNote,
      });

      setCart([]);
      setAppliedPromoCode('');
      setPromoCodeInput('');
      setBuyerNote('');
      setShowCartModal(false);
      setActiveTab('orders');
      showToast(`Pesanan ${order.orderCode} berhasil dibuat!`);
    } catch (err) {
      setStoreError(
        err instanceof Error
          ? err.message
          : 'Gagal membuat pesanan. Pastikan koneksi internet aktif.'
      );
    } finally {
      setIsSubmittingOrder(false);
    }
  };

  const handleSelectProofImage = async (file: File | undefined) => {
    if (!file) return;
    setStoreError(null);
    setIsCompressingProof(true);
    try {
      const compressed = await compressReceiptImage(file);
      setProofImageUrl(compressed);
    } catch (err) {
      setStoreError(
        err instanceof Error
          ? err.message
          : 'Gagal memproses foto bukti pembayaran.'
      );
    } finally {
      setIsCompressingProof(false);
    }
  };

  const handleSubmitPaymentProof = async (order: StoreOrder) => {
    if (!proofText.trim()) return;
    setOrderBusyId(order.id);
    setStoreError(null);
    try {
      await buyerSubmitPaymentProof(
        order.id,
        order.paymentMethod,
        proofText,
        undefined,
        proofImageUrl
      );
      setProofOrderId(null);
      setProofText('');
      setProofImageUrl('');
      showToast('Konfirmasi pembayaran dikirim ke Admin Toko.');
    } catch (err) {
      setStoreError(
        err instanceof Error ? err.message : 'Gagal mengirim bukti transfer.'
      );
    } finally {
      setOrderBusyId(null);
    }
  };

  const handleCancelOrder = async (orderId: string) => {
    setOrderBusyId(orderId);
    try {
      await buyerCancelOrder(orderId, 'Dibatalkan oleh pembeli');
      showToast('Pesanan berhasil dibatalkan.');
    } catch (err) {
      setStoreError(
        err instanceof Error ? err.message : 'Gagal membatalkan pesanan.'
      );
    } finally {
      setOrderBusyId(null);
    }
  };

  const handleConfirmCompleted = async (orderId: string) => {
    setOrderBusyId(orderId);
    try {
      await buyerConfirmOrderCompleted(orderId);
      showToast('Terima kasih! Pesanan ditandai selesai.');
    } catch (err) {
      setStoreError(
        err instanceof Error ? err.message : 'Gagal menyelesaikan pesanan.'
      );
    } finally {
      setOrderBusyId(null);
    }
  };

  return (
    <div className="flex flex-col min-h-full bg-transparent text-[#0B1F16] dark:text-[#ECFDF5]">
      {/* Sticky Top App Bar */}
      <div className="sticky top-0 z-20 flex items-center justify-between gap-2 px-4 py-3 bg-white/95 dark:bg-[#0C1E17]/95 backdrop-blur-md border-b border-[#D8E6DD] dark:border-[#1B3B2E]">
        <div className="flex items-center gap-2 min-w-0">
          <button
            type="button"
            onClick={onBack}
            aria-label="Kembali"
            className="min-w-[40px] min-h-[40px] rounded-xl flex items-center justify-center text-[#047857] dark:text-[#34D399] hover:bg-[#ECFDF5] dark:hover:bg-[#064E3B]/40 cursor-pointer shrink-0"
          >
            <ArrowLeft className="w-5 h-5" />
          </button>
          <div className="min-w-0">
            <h1 className="text-sm font-bold truncate">
              Toko Safar &amp; Roaming
            </h1>
            <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] truncate">
              Oleh-Oleh, Perlengkapan Ibadah &amp; Kuota Saudi/Global
            </p>
          </div>
        </div>

        <button
          type="button"
          onClick={() => setShowCartModal(true)}
          aria-label="Buka Keranjang Belanja"
          className="relative min-h-[38px] px-3 py-1.5 rounded-xl bg-[#047857] hover:bg-[#065F46] text-white text-xs font-bold flex items-center gap-1.5 cursor-pointer shrink-0 transition-colors"
        >
          <ShoppingCart className="w-4 h-4" />
          <span className="tabular-nums">{cartItemCount}</span>
        </button>
      </div>

      {/* Store Sub-Navigation Tabs */}
      <div className="px-4 pt-3 pb-1">
        <div className="grid grid-cols-2 gap-1.5 p-1 rounded-2xl bg-[#E6EFE9] dark:bg-[#091812]">
          <button
            type="button"
            onClick={() => setActiveTab('shop')}
            className={`py-2 px-3 rounded-xl text-xs font-bold flex items-center justify-center gap-1.5 transition-all cursor-pointer ${
              activeTab === 'shop'
                ? 'bg-white dark:bg-[#0C1E17] text-[#047857] dark:text-[#6EE7B7] shadow-xs'
                : 'text-[#4D6659] dark:text-[#9CC2AE]'
            }`}
          >
            <ShoppingBag className="w-3.5 h-3.5" />
            <span>Katalog Belanja</span>
          </button>
          <button
            type="button"
            onClick={() => setActiveTab('orders')}
            className={`py-2 px-3 rounded-xl text-xs font-bold flex items-center justify-center gap-1.5 transition-all cursor-pointer ${
              activeTab === 'orders'
                ? 'bg-white dark:bg-[#0C1E17] text-[#B45309] dark:text-[#FCD34D] shadow-xs'
                : 'text-[#4D6659] dark:text-[#9CC2AE]'
            }`}
          >
            <Package className="w-3.5 h-3.5" />
            <span className="tabular-nums">
              Pesanan Saya ({myOrders.length})
            </span>
          </button>
        </div>
      </div>

      {/* Toast & Error */}
      <div className="px-4 space-y-2 pt-2">
        {toastMsg && (
          <div className="rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B] border border-[#10B981] px-3 py-2 text-xs font-semibold text-[#065F46] dark:text-[#D1FAE5] flex items-center gap-2">
            <CheckCircle2 className="w-4 h-4 shrink-0 text-[#047857] dark:text-[#34D399]" />
            <span className="flex-1">{toastMsg}</span>
          </div>
        )}
        {storeError && (
          <div className="rounded-xl bg-red-50 dark:bg-red-950/60 border border-red-200 dark:border-red-800 px-3 py-2 text-xs text-red-700 dark:text-red-300 flex items-start justify-between gap-2">
            <span>{storeError}</span>
            <button
              type="button"
              onClick={() => setStoreError(null)}
              className="text-red-500 cursor-pointer shrink-0"
              aria-label="Tutup pesan kesalahan"
            >
              <X className="w-3.5 h-3.5" />
            </button>
          </div>
        )}
        {!storeSettings.storeOpen && (
          <div className="rounded-xl bg-[#FFFBEB] dark:bg-[#451A03]/70 border border-[#D97706] px-3 py-2.5 text-xs text-[#92400E] dark:text-[#FCD34D] flex items-start gap-2">
            <Info className="w-4 h-4 shrink-0 mt-0.5" />
            <div>
              <p className="font-bold">Toko Sedang Tutup Sementara</p>
              <p className="text-[11px] opacity-90">
                Anda masih dapat melihat katalog dan memantau pesanan sebelumnya.
              </p>
            </div>
          </div>
        )}
      </div>

      {/* TAB 1: SHOPPING CATALOG */}
      {activeTab === 'shop' ? (
        <div className="flex-1 px-4 py-3 space-y-4 pb-8">
          {/* Hero Card */}
          <div className="relative rounded-[20px] overflow-hidden border border-[#10B981]/30 bg-[#064E3B] text-white shadow-sm">
            <img
              src={STORE_IMAGE_MAP.hero}
              alt="Toko Safar Oleh-Oleh, Perlengkapan Ibadah dan Kuota Roaming"
              className="w-full h-32 object-cover opacity-55"
            />
            <div className="absolute inset-0 bg-gradient-to-r from-[#041D14]/90 via-[#064E3B]/75 to-transparent p-4 flex flex-col justify-between">
              <div className="space-y-1 max-w-[85%]">
                <span className="inline-block px-2 py-0.5 rounded bg-[#B45309] text-[10px] font-bold tracking-wide uppercase">
                  Resmi &amp; Terpercaya Jamaah
                </span>
                <h2 className="text-sm font-extrabold leading-snug">
                  {storeSettings.storeHeadline}
                </h2>
              </div>
              <div className="flex items-center gap-2 text-[10px] text-[#A7F3D0] font-semibold">
                <Truck className="w-3.5 h-3.5 shrink-0" />
                <span>
                  {storeSettings.freeShippingThresholdIdr > 0
                    ? `Gratis Ongkir belanja fisik min. ${formatIdr(
                        storeSettings.freeShippingThresholdIdr
                      )}`
                    : 'Pengiriman ke seluruh Indonesia & Hotel Haramain'}
                </span>
              </div>
            </div>
          </div>

          {/* Active Promo Vouchers Strip */}
          {availableDiscounts.length > 0 && (
            <div className="space-y-1.5">
              <div className="flex items-center justify-between">
                <span className="text-[11px] font-bold uppercase tracking-wider text-[#4D6659] dark:text-[#9CC2AE] flex items-center gap-1">
                  <Tag className="w-3 h-3 text-[#B45309]" />
                  <span>Voucher Diskon Aktif (Ketuk untuk Pakai)</span>
                </span>
              </div>
              <div className="flex gap-2 overflow-x-auto no-scrollbar pb-1">
                {availableDiscounts.map((disc) => {
                  const isApplied =
                    appliedPromoCode.toUpperCase() === disc.code.toUpperCase();
                  return (
                    <button
                      key={disc.code}
                      type="button"
                      onClick={() => {
                        handleApplyPromoCode(disc.code);
                        showToast(
                          `Kode promo ${disc.code} disiapkan untuk keranjang Anda.`
                        );
                      }}
                      className={`shrink-0 text-left rounded-xl px-3 py-2 border transition-colors cursor-pointer ${
                        isApplied
                          ? 'bg-[#047857] text-white border-[#047857]'
                          : 'bg-white dark:bg-[#0C1E17] border-[#D8E6DD] dark:border-[#1B3B2E] hover:border-[#B45309]'
                      }`}
                    >
                      <p className="text-xs font-extrabold tracking-wide flex items-center gap-1.5">
                        <span>{disc.code}</span>
                        {isApplied && <Check className="w-3 h-3" />}
                      </p>
                      <p
                        className={`text-[10px] truncate max-w-[190px] ${
                          isApplied
                            ? 'text-[#D1FAE5]'
                            : 'text-[#4D6659] dark:text-[#9CC2AE]'
                        }`}
                      >
                        {disc.discountType === 'PERCENT'
                          ? `Diskon ${disc.discountValue}%`
                          : `Potongan ${formatIdr(disc.discountValue)}`}{' '}
                        · {disc.appliesToCategory === 'ALL' ? 'Semua' : disc.appliesToCategory}
                      </p>
                    </button>
                  );
                })}
              </div>
            </div>
          )}

          {/* Search & Category Tabs */}
          <div className="space-y-2.5">
            <div className="relative">
              <Search className="w-4 h-4 text-[#4D6659] absolute left-3 top-1/2 -translate-y-1/2" />
              <input
                type="text"
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                placeholder="Cari ihram, kurma ajwa, eSIM Saudi, Turki..."
                className="w-full pl-9 pr-3 py-2.5 rounded-xl bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
              />
            </div>

            <div className="flex gap-1.5 overflow-x-auto no-scrollbar">
              {CATEGORY_TABS.map((cat) => (
                <button
                  key={cat.id}
                  type="button"
                  onClick={() => setCategoryFilter(cat.id)}
                  className={`px-3 py-2 rounded-xl text-xs font-bold whitespace-nowrap cursor-pointer transition-colors ${
                    categoryFilter === cat.id
                      ? 'bg-[#047857] text-white'
                      : 'bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] text-[#2D4A3D] dark:text-[#D1FAE5]'
                  }`}
                >
                  {cat.label}
                </button>
              ))}
            </div>

            {categoryFilter === 'ROAMING' && (
              <div className="flex gap-1.5 overflow-x-auto no-scrollbar pt-0.5">
                {ROAMING_COUNTRIES.map((cty) => (
                  <button
                    key={cty.id}
                    type="button"
                    onClick={() => setCountryFilter(cty.id)}
                    className={`px-2.5 py-1.5 rounded-lg text-[11px] font-semibold whitespace-nowrap cursor-pointer transition-colors flex items-center gap-1 ${
                      countryFilter === cty.id
                        ? 'bg-[#B45309] text-white'
                        : 'bg-[#FFFBEB] dark:bg-[#451A03]/40 text-[#92400E] dark:text-[#FCD34D] border border-[#F59E0B]/30'
                    }`}
                  >
                    <Globe className="w-3 h-3" />
                    <span>{cty.label}</span>
                  </button>
                ))}
              </div>
            )}
          </div>

          {/* Product Grid */}
          {filteredProducts.length === 0 ? (
            <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-6 text-center text-xs text-[#4D6659] dark:text-[#9CC2AE]">
              Tidak ada produk atau paket roaming yang cocok dengan pencarian Anda.
            </div>
          ) : (
            <div className="grid grid-cols-2 gap-2.5">
              {filteredProducts.map((product) => {
                const imgSrc = resolveStoreProductImage(
                  product.imageKey,
                  product.imageUrl
                );
                const isRoaming = product.productType === 'DIGITAL_ROAMING';
                const outOfStock = product.stock <= 0;
                return (
                  <div
                    key={product.id}
                    className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] overflow-hidden flex flex-col shadow-xs"
                  >
                    <button
                      type="button"
                      onClick={() => openProductDetail(product)}
                      className="relative aspect-square w-full bg-[#E6EFE9] dark:bg-[#091812] overflow-hidden cursor-pointer text-left"
                    >
                      <img
                        src={imgSrc}
                        alt={product.title}
                        onError={(e) => {
                          e.currentTarget.src = STORE_IMAGE_MAP.ihram;
                        }}
                        className="w-full h-full object-cover"
                      />
                      {product.discountPercent > 0 && (
                        <span className="absolute top-2 left-2 px-1.5 py-0.5 rounded-md bg-[#B45309] text-white text-[10px] font-extrabold tabular-nums">
                          -{product.discountPercent}%
                        </span>
                      )}
                      {isRoaming && product.countryCode && (
                        <span className="absolute bottom-2 left-2 px-2 py-0.5 rounded-md bg-[#064E3B]/90 text-[#FCD34D] text-[10px] font-bold flex items-center gap-1">
                          <Wifi className="w-2.5 h-2.5" />
                          <span>
                            {product.countryCode} · {product.quotaLabel}
                          </span>
                        </span>
                      )}
                    </button>

                    <div className="p-2.5 flex-1 flex flex-col justify-between gap-2">
                      <button
                        type="button"
                        onClick={() => openProductDetail(product)}
                        className="text-left space-y-1 cursor-pointer"
                      >
                        <p className="text-xs font-bold leading-snug line-clamp-2 text-[#0B1F16] dark:text-[#ECFDF5]">
                          {product.title}
                        </p>
                        <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] line-clamp-1">
                          {isRoaming
                            ? `${product.validityDays || 15} Hari · ${product.operatorNames || 'Multi Operator'}`
                            : product.subtitle}
                        </p>
                      </button>

                      <div className="space-y-1.5">
                        <div>
                          {product.compareAtPriceIdr > product.priceIdr && (
                            <p className="text-[10px] line-through text-[#4D6659] dark:text-[#9CC2AE] tabular-nums">
                              {formatIdr(product.compareAtPriceIdr)}
                            </p>
                          )}
                          <p className="text-sm font-extrabold text-[#047857] dark:text-[#34D399] tabular-nums">
                            {formatIdr(product.priceIdr)}
                          </p>
                        </div>

                        <div className="flex items-center justify-between gap-1.5">
                          <span className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] tabular-nums">
                            {outOfStock ? 'Habis' : `Stok ${product.stock}`}
                          </span>
                          <button
                            type="button"
                            disabled={outOfStock || !storeSettings.storeOpen}
                            onClick={() => addToCart(product)}
                            className="px-2.5 py-1.5 rounded-lg bg-[#047857] hover:bg-[#065F46] disabled:opacity-45 text-white text-[11px] font-bold flex items-center gap-1 cursor-pointer transition-colors"
                          >
                            <Plus className="w-3 h-3" />
                            <span>Beli</span>
                          </button>
                        </div>
                      </div>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      ) : (
        /* TAB 2: PESANAN SAYA */
        <div className="flex-1 px-4 py-3 space-y-3 pb-8">
          {!authUser && (
            <div className="rounded-[18px] bg-[#FFFBEB] dark:bg-[#451A03]/60 border border-[#F59E0B] p-4 space-y-2.5 text-xs">
              <p className="font-bold text-[#92400E] dark:text-[#FCD34D]">
                Sinkronkan Akun untuk Melihat Riwayat Pesanan
              </p>
              <p className="text-[#92400E]/90 dark:text-[#FDE68A]">
                Saat Anda checkout, akun cloud aktif otomatis dibuat. Masuk dengan Google agar pesanan tersinkron di semua perangkat.
              </p>
              {onGoogleSignIn && (
                <button
                  type="button"
                  onClick={onGoogleSignIn}
                  className="px-3 py-2 rounded-xl bg-[#047857] text-white font-bold cursor-pointer"
                >
                  Masuk dengan Google
                </button>
              )}
            </div>
          )}

          {myOrders.length === 0 ? (
            <div className="rounded-[20px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-6 text-center space-y-2">
              <Package className="w-8 h-8 text-[#047857] dark:text-[#34D399] mx-auto" />
              <p className="text-sm font-bold">Belum Ada Pesanan</p>
              <p className="text-xs text-[#4D6659] dark:text-[#9CC2AE]">
                Pilih oleh-oleh haji, perlengkapan umroh, atau paket kuota roaming di tab Katalog Belanja.
              </p>
            </div>
          ) : (
            myOrders.map((order) => {
              const statusMeta = ORDER_STATUS_META[order.orderStatus];
              const isProofOpen = proofOrderId === order.id;
              return (
                <div
                  key={order.id}
                  className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3.5 space-y-3 shadow-xs"
                >
                  <div className="flex items-start justify-between gap-2">
                    <div>
                      <p className="text-xs font-extrabold tracking-wide text-[#047857] dark:text-[#34D399]">
                        {order.orderCode}
                      </p>
                      <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE]">
                        {order.createdAtLabel} · {order.paymentMethod}
                      </p>
                    </div>
                    <span
                      className={`px-2 py-0.5 rounded-md text-[10px] font-bold ${statusMeta.className}`}
                    >
                      {statusMeta.label}
                    </span>
                  </div>

                  {/* Items */}
                  <div className="space-y-1.5 border-y border-[#E6EFE9] dark:border-[#1B3B2E] py-2">
                    {order.items.map((it, idx) => (
                      <div
                        key={`${it.productId}-${idx}`}
                        className="flex items-start justify-between gap-2 text-xs"
                      >
                        <div className="min-w-0">
                          <p className="font-semibold truncate">{it.title}</p>
                          <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE]">
                            {it.quantity}x · {it.selectedVariant || 'Standar'}
                            {it.quotaLabel ? ` · ${it.quotaLabel}` : ''}
                          </p>
                        </div>
                        <span className="font-bold tabular-nums shrink-0">
                          {formatIdr(it.lineTotalIdr)}
                        </span>
                      </div>
                    ))}
                  </div>

                  {/* Totals & Courier */}
                  <div className="flex items-center justify-between text-xs">
                    <span className="text-[#4D6659] dark:text-[#9CC2AE]">
                      Total Bayar ({order.shippingCourier})
                    </span>
                    <span className="text-sm font-extrabold text-[#047857] dark:text-[#34D399] tabular-nums">
                      {formatIdr(order.totalIdr)}
                    </span>
                  </div>

                  {/* Resi Tracking Card */}
                  {order.trackingNumber && (
                    <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] px-3 py-2 flex items-center justify-between gap-2">
                      <div className="min-w-0">
                        <p className="text-[10px] font-bold text-[#4D6659] dark:text-[#9CC2AE]">
                          RESI PENGIRIMAN ({order.shippingCourier})
                        </p>
                        <p className="text-xs font-mono font-bold truncate">
                          {order.trackingNumber}
                        </p>
                      </div>
                      <button
                        type="button"
                        onClick={() =>
                          void handleCopyText(order.trackingNumber, `resi-${order.id}`)
                        }
                        className="px-2.5 py-1 rounded-lg bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] text-[10px] font-bold flex items-center gap-1 cursor-pointer shrink-0"
                      >
                        {copiedValue === `resi-${order.id}` ? (
                          <Check className="w-3 h-3 text-emerald-600" />
                        ) : (
                          <Copy className="w-3 h-3" />
                        )}
                        <span>Salin</span>
                      </button>
                    </div>
                  )}

                  {/* Roaming Activation Card */}
                  {(order.roamingActivationCode ||
                    order.roamingActivationNote) && (
                    <div className="rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B]/50 border border-[#10B981]/50 p-3 space-y-1.5">
                      <div className="flex items-center justify-between gap-2">
                        <span className="text-[10px] font-extrabold text-[#047857] dark:text-[#6EE7B7] flex items-center gap-1">
                          <Wifi className="w-3.5 h-3.5" />
                          <span>KODE / AKTIVASI KUOTA ROAMING</span>
                        </span>
                        {order.roamingActivationCode && (
                          <button
                            type="button"
                            onClick={() =>
                              void handleCopyText(
                                order.roamingActivationCode,
                                `roam-${order.id}`
                              )
                            }
                            className="px-2 py-0.5 rounded bg-white dark:bg-[#0C1E17] text-[10px] font-bold text-[#047857] flex items-center gap-1 cursor-pointer"
                          >
                            {copiedValue === `roam-${order.id}` ? (
                              <Check className="w-3 h-3" />
                            ) : (
                              <Copy className="w-3 h-3" />
                            )}
                            <span>Salin</span>
                          </button>
                        )}
                      </div>
                      {order.roamingActivationCode && (
                        <p className="text-xs font-mono font-bold break-all">
                          {order.roamingActivationCode}
                        </p>
                      )}
                      {order.roamingActivationNote && (
                        <p className="text-[11px] text-[#065F46] dark:text-[#D1FAE5]">
                          {order.roamingActivationNote}
                        </p>
                      )}
                    </div>
                  )}

                  {/* Payment Instructions + Proof */}
                  {order.orderStatus === 'PENDING_PAYMENT' && (
                    <div className="rounded-xl bg-[#FFFBEB] dark:bg-[#451A03]/45 border border-[#F59E0B]/40 p-2.5 space-y-2 text-[11px]">
                      <p className="text-[#92400E] dark:text-[#FCD34D] leading-relaxed">
                        {storeSettings.paymentInstructions}
                      </p>
                      {order.paymentProofNote && (
                        <p className="text-[10px] font-semibold text-emerald-700 dark:text-emerald-300">
                          Bukti dikirim: {order.paymentProofNote}
                        </p>
                      )}
                      {order.paymentProofImageUrl && (
                        <button
                          type="button"
                          onClick={() =>
                            setPreviewReceiptUrl(order.paymentProofImageUrl || null)
                          }
                          className="inline-flex items-center gap-2 rounded-lg bg-white/80 dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-1 pr-2.5 cursor-pointer"
                        >
                          <img
                            src={order.paymentProofImageUrl}
                            alt="Foto bukti bayar Toko Safar"
                            className="w-9 h-9 rounded object-cover shrink-0"
                          />
                          <span className="text-[10px] font-bold text-[#047857] dark:text-[#6EE7B7] flex items-center gap-1">
                            <ImageIcon className="w-3 h-3" />
                            Lihat Foto Struk
                          </span>
                        </button>
                      )}
                      {isProofOpen ? (
                        <div className="space-y-1.5">
                          <input
                            type="text"
                            maxLength={220}
                            value={proofText}
                            onChange={(e) => setProofText(e.target.value)}
                            placeholder="Contoh: Transfer BSI Rp 245.000 a.n. Ahmad tgl 12 Des"
                            className="w-full px-2.5 py-2 rounded-lg bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none"
                          />
                          <div className="flex items-center gap-1.5">
                            <label className="flex-1 py-1.5 px-2.5 rounded-lg border border-dashed border-[#047857]/50 bg-white/80 dark:bg-[#0C1E17] text-[#047857] dark:text-[#6EE7B7] text-[11px] font-bold flex items-center justify-center gap-1.5 cursor-pointer">
                              <Camera className="w-3.5 h-3.5 shrink-0" />
                              <span>
                                {isCompressingProof
                                  ? 'Mengompres...'
                                  : proofImageUrl
                                    ? 'Ganti Foto Struk'
                                    : 'Foto Bukti (Opsional)'}
                              </span>
                              <input
                                type="file"
                                accept="image/*"
                                disabled={isCompressingProof || orderBusyId === order.id}
                                onChange={(e) => {
                                  const file = e.target.files?.[0];
                                  e.target.value = '';
                                  void handleSelectProofImage(file);
                                }}
                                className="sr-only"
                              />
                            </label>
                            {proofImageUrl && (
                              <button
                                type="button"
                                onClick={() => setProofImageUrl('')}
                                className="px-2.5 py-1.5 rounded-lg border border-red-300 text-red-600 text-[11px] font-bold cursor-pointer"
                              >
                                Hapus
                              </button>
                            )}
                          </div>
                          {proofImageUrl && (
                            <button
                              type="button"
                              onClick={() => setPreviewReceiptUrl(proofImageUrl)}
                              className="inline-flex items-center gap-2 rounded-lg bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-1 pr-2 text-[10px] font-semibold cursor-pointer"
                            >
                              <img
                                src={proofImageUrl}
                                alt="Pratinjau foto struk"
                                className="w-8 h-8 rounded object-cover shrink-0"
                              />
                              <span>Foto struk siap dikirim (ketuk perbesar)</span>
                            </button>
                          )}
                          <div className="flex gap-2">
                            <button
                              type="button"
                              disabled={
                                orderBusyId === order.id ||
                                isCompressingProof ||
                                !proofText.trim()
                              }
                              onClick={() =>
                                void handleSubmitPaymentProof(order)
                              }
                              className="flex-1 py-2 rounded-lg bg-[#047857] text-white text-xs font-bold cursor-pointer disabled:opacity-50"
                            >
                              Kirim Konfirmasi Bayar
                            </button>
                            <button
                              type="button"
                              onClick={() => {
                                setProofOrderId(null);
                                setProofImageUrl('');
                              }}
                              className="px-3 py-2 rounded-lg border border-[#D8E6DD] text-xs cursor-pointer"
                            >
                              Batal
                            </button>
                          </div>
                        </div>
                      ) : (
                        <div className="flex items-center gap-2">
                          <button
                            type="button"
                            onClick={() => {
                              setProofOrderId(order.id);
                              setProofText(order.paymentProofNote || '');
                              setProofImageUrl(order.paymentProofImageUrl || '');
                            }}
                            className="flex-1 py-2 rounded-lg bg-[#047857] text-white text-xs font-bold cursor-pointer"
                          >
                            {order.paymentProofNote
                              ? 'Ubah Info Pembayaran'
                              : 'Konfirmasi Sudah Bayar'}
                          </button>
                          <button
                            type="button"
                            disabled={orderBusyId === order.id}
                            onClick={() => void handleCancelOrder(order.id)}
                            className="px-3 py-2 rounded-lg border border-red-300 text-red-600 text-xs font-semibold cursor-pointer"
                          >
                            Batalkan
                          </button>
                        </div>
                      )}
                    </div>
                  )}

                  {(order.orderStatus === 'SHIPPED' ||
                    order.orderStatus === 'ACTIVATED') && (
                    <button
                      type="button"
                      disabled={orderBusyId === order.id}
                      onClick={() => void handleConfirmCompleted(order.id)}
                      className="w-full py-2.5 rounded-xl bg-[#047857] hover:bg-[#065F46] text-white text-xs font-bold flex items-center justify-center gap-1.5 cursor-pointer"
                    >
                      <CheckCircle2 className="w-4 h-4" />
                      <span>Konfirmasi Pesanan Diterima / Aktif</span>
                    </button>
                  )}
                </div>
              );
            })
          )}
        </div>
      )}

      {/* PRODUCT DETAIL MODAL */}
      {selectedProduct && (
        <div
          role="dialog"
          aria-modal="true"
          className="fixed inset-0 z-50 bg-black/55 backdrop-blur-[2px] flex items-end sm:items-center justify-center p-0 sm:p-4"
          onClick={() => setSelectedProduct(null)}
        >
          <div
            className="w-full max-w-[420px] max-h-[88vh] overflow-y-auto rounded-t-[24px] sm:rounded-[24px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3.5"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-start justify-between gap-2">
              <div className="min-w-0">
                <p className="text-[10px] font-bold uppercase tracking-wider text-[#047857] dark:text-[#34D399]">
                  {selectedProduct.category} · SKU {selectedProduct.sku}
                </p>
                <h3 className="text-base font-extrabold leading-snug">
                  {selectedProduct.title}
                </h3>
              </div>
              <button
                type="button"
                onClick={() => setSelectedProduct(null)}
                className="p-1.5 rounded-lg text-[#4D6659] hover:bg-[#F4F8F5] dark:hover:bg-[#132E24] cursor-pointer"
                aria-label="Tutup detail produk"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <img
              src={resolveStoreProductImage(
                selectedProduct.imageKey,
                selectedProduct.imageUrl
              )}
              alt={selectedProduct.title}
              onError={(e) => {
                e.currentTarget.src = STORE_IMAGE_MAP.ihram;
              }}
              className="w-full h-44 object-cover rounded-2xl border border-[#D8E6DD] dark:border-[#1B3B2E]"
            />

            <div className="flex items-baseline justify-between">
              <div>
                {selectedProduct.compareAtPriceIdr >
                  selectedProduct.priceIdr && (
                  <p className="text-xs line-through text-[#4D6659] dark:text-[#9CC2AE] tabular-nums">
                    {formatIdr(selectedProduct.compareAtPriceIdr)}
                  </p>
                )}
                <p className="text-xl font-extrabold text-[#047857] dark:text-[#34D399] tabular-nums">
                  {formatIdr(selectedProduct.priceIdr)}
                </p>
              </div>
              <span className="text-xs font-semibold text-[#4D6659] dark:text-[#9CC2AE] tabular-nums">
                Stok tersedia: {selectedProduct.stock}
              </span>
            </div>

            {selectedProduct.productType === 'DIGITAL_ROAMING' && (
              <div className="rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B]/45 border border-[#A7F3D0] dark:border-[#059669] p-3 grid grid-cols-2 gap-2 text-[11px]">
                <div>
                  <span className="text-[#4D6659] dark:text-[#9CC2AE] block">
                    Wilayah / Negara
                  </span>
                  <span className="font-bold">
                    {selectedProduct.countryName || '-'}
                  </span>
                </div>
                <div>
                  <span className="text-[#4D6659] dark:text-[#9CC2AE] block">
                    Kuota &amp; Masa Aktif
                  </span>
                  <span className="font-bold tabular-nums">
                    {selectedProduct.quotaLabel} · {selectedProduct.validityDays}{' '}
                    Hari
                  </span>
                </div>
                <div className="col-span-2">
                  <span className="text-[#4D6659] dark:text-[#9CC2AE] block">
                    Jaringan Operator
                  </span>
                  <span className="font-bold">
                    {selectedProduct.operatorNames || 'Tier-1 Roaming'} (
                    {selectedProduct.roamingType || 'ESIM'})
                  </span>
                </div>
              </div>
            )}

            <p className="text-xs text-[#2D4A3D] dark:text-[#D1FAE5] leading-relaxed">
              {selectedProduct.description || selectedProduct.subtitle}
            </p>

            {selectedProduct.variantOptions.length > 0 && (
              <div className="space-y-1.5">
                <label className="block text-xs font-bold">
                  Pilih Varian / Tipe
                </label>
                <div className="flex flex-wrap gap-1.5">
                  {selectedProduct.variantOptions.map((v) => (
                    <button
                      key={v}
                      type="button"
                      onClick={() => setDetailVariant(v)}
                      className={`px-3 py-1.5 rounded-xl text-xs font-semibold border cursor-pointer ${
                        detailVariant === v
                          ? 'bg-[#047857] text-white border-[#047857]'
                          : 'bg-[#F4F8F5] dark:bg-[#091812] border-[#D8E6DD] dark:border-[#1B3B2E]'
                      }`}
                    >
                      {v}
                    </button>
                  ))}
                </div>
              </div>
            )}

            <div className="flex items-center justify-between pt-1">
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => setDetailQty((q) => Math.max(1, q - 1))}
                  className="w-8 h-8 rounded-lg border border-[#D8E6DD] dark:border-[#1B3B2E] flex items-center justify-center cursor-pointer"
                  aria-label="Kurangi jumlah"
                >
                  <Minus className="w-3.5 h-3.5" />
                </button>
                <span className="w-8 text-center text-sm font-bold tabular-nums">
                  {detailQty}
                </span>
                <button
                  type="button"
                  onClick={() =>
                    setDetailQty((q) =>
                      Math.min(selectedProduct.stock || 1, q + 1)
                    )
                  }
                  className="w-8 h-8 rounded-lg border border-[#D8E6DD] dark:border-[#1B3B2E] flex items-center justify-center cursor-pointer"
                  aria-label="Tambah jumlah"
                >
                  <Plus className="w-3.5 h-3.5" />
                </button>
              </div>

              <button
                type="button"
                disabled={selectedProduct.stock <= 0 || !storeSettings.storeOpen}
                onClick={() => {
                  addToCart(selectedProduct, detailVariant, detailQty);
                  setSelectedProduct(null);
                  setShowCartModal(true);
                }}
                className="px-4 py-2.5 rounded-xl bg-[#047857] hover:bg-[#065F46] disabled:opacity-45 text-white text-xs font-bold flex items-center gap-1.5 cursor-pointer"
              >
                <ShoppingCart className="w-4 h-4" />
                <span>Tambah ke Keranjang</span>
              </button>
            </div>
          </div>
        </div>
      )}

      {/* CART & CHECKOUT MODAL */}
      {showCartModal && (
        <div
          role="dialog"
          aria-modal="true"
          className="fixed inset-0 z-50 bg-black/55 backdrop-blur-[2px] flex items-end sm:items-center justify-center p-0 sm:p-4"
          onClick={() => setShowCartModal(false)}
        >
          <div
            className="w-full max-w-[430px] max-h-[92vh] overflow-y-auto rounded-t-[24px] sm:rounded-[24px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-4"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <ShoppingCart className="w-5 h-5 text-[#047857] dark:text-[#34D399]" />
                <h3 className="text-base font-extrabold">
                  Keranjang &amp; Checkout
                </h3>
              </div>
              <button
                type="button"
                onClick={() => setShowCartModal(false)}
                className="p-1.5 rounded-lg text-[#4D6659] hover:bg-[#F4F8F5] dark:hover:bg-[#132E24] cursor-pointer"
                aria-label="Tutup keranjang"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            {cart.length === 0 ? (
              <div className="py-8 text-center space-y-2 text-xs text-[#4D6659] dark:text-[#9CC2AE]">
                <ShoppingBag className="w-8 h-8 mx-auto text-[#047857]/60" />
                <p>Keranjang belanja Anda masih kosong.</p>
              </div>
            ) : (
              <>
                {/* Cart Items */}
                <div className="space-y-2">
                  {cart.map((item) => (
                    <div
                      key={`${item.product.id}-${item.selectedVariant}`}
                      className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-2.5 flex items-center justify-between gap-2"
                    >
                      <div className="min-w-0 flex-1">
                        <p className="text-xs font-bold truncate">
                          {item.product.title}
                        </p>
                        <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] truncate">
                          {item.selectedVariant} ·{' '}
                          {formatIdr(item.product.priceIdr)}
                        </p>
                      </div>
                      <div className="flex items-center gap-1.5 shrink-0">
                        <button
                          type="button"
                          onClick={() =>
                            updateCartQuantity(
                              item.product.id,
                              item.selectedVariant,
                              -1
                            )
                          }
                          className="w-6 h-6 rounded bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] flex items-center justify-center cursor-pointer"
                          aria-label="Kurangi"
                        >
                          <Minus className="w-3 h-3" />
                        </button>
                        <span className="w-5 text-center text-xs font-bold tabular-nums">
                          {item.quantity}
                        </span>
                        <button
                          type="button"
                          onClick={() =>
                            updateCartQuantity(
                              item.product.id,
                              item.selectedVariant,
                              1
                            )
                          }
                          className="w-6 h-6 rounded bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] flex items-center justify-center cursor-pointer"
                          aria-label="Tambah"
                        >
                          <Plus className="w-3 h-3" />
                        </button>
                        <button
                          type="button"
                          onClick={() =>
                            updateCartQuantity(
                              item.product.id,
                              item.selectedVariant,
                              -item.quantity
                            )
                          }
                          className="p-1 text-red-500 cursor-pointer"
                          aria-label="Hapus item"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    </div>
                  ))}
                </div>

                {/* Promo Voucher Input */}
                <div className="space-y-1.5">
                  <label className="block text-xs font-bold">
                    Kode Promo / Diskon
                  </label>
                  <div className="flex gap-2">
                    <input
                      type="text"
                      value={promoCodeInput}
                      onChange={(e) =>
                        setPromoCodeInput(e.target.value.toUpperCase())
                      }
                      placeholder="Contoh: UMROH10 / ROAMING25"
                      className="flex-1 px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs uppercase outline-none focus:border-[#047857]"
                    />
                    <button
                      type="button"
                      onClick={() => handleApplyPromoCode()}
                      className="px-3.5 py-2 rounded-xl bg-[#B45309] text-white text-xs font-bold cursor-pointer"
                    >
                      Pakai
                    </button>
                  </div>
                  {promoEval.message && (
                    <p
                      className={`text-[11px] font-semibold ${
                        promoEval.valid
                          ? 'text-[#047857] dark:text-[#34D399]'
                          : 'text-red-600 dark:text-red-400'
                      }`}
                    >
                      {promoEval.message}
                    </p>
                  )}
                </div>

                {/* Buyer Info */}
                <div className="space-y-2">
                  <p className="text-xs font-bold">Data Penerima</p>
                  <input
                    type="text"
                    value={buyerName}
                    onChange={(e) => setBuyerName(e.target.value)}
                    placeholder="Nama Lengkap Penerima"
                    className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                  />
                  <div className="grid grid-cols-2 gap-2">
                    <input
                      type="tel"
                      value={buyerPhone}
                      onChange={(e) => setBuyerPhone(e.target.value)}
                      placeholder="No. WhatsApp (08...)"
                      className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                    />
                    <input
                      type="email"
                      value={buyerEmail}
                      onChange={(e) => setBuyerEmail(e.target.value)}
                      placeholder="Email (untuk QR eSIM)"
                      className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                    />
                  </div>
                </div>

                {/* Roaming Number Input */}
                {cartHasRoaming && (
                  <div className="rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B]/35 border border-[#10B981]/40 p-3 space-y-1.5">
                    <label className="block text-xs font-bold text-[#047857] dark:text-[#6EE7B7]">
                      Nomor HP Inject / Email Tujuan QR eSIM
                    </label>
                    <input
                      type="text"
                      value={roamingTargetNumber}
                      onChange={(e) => setRoamingTargetNumber(e.target.value)}
                      placeholder="Contoh: +62812xxxx atau email untuk QR eSIM"
                      className="w-full px-3 py-2 rounded-lg bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none"
                    />
                  </div>
                )}

                {/* Shipping Courier & Address */}
                {cartHasPhysical && (
                  <div className="space-y-2">
                    <p className="text-xs font-bold">
                      Pengiriman Produk Fisik
                    </p>
                    <div className="grid grid-cols-2 gap-1.5">
                      {shippingOptions.map((opt) => (
                        <button
                          key={opt.id}
                          type="button"
                          onClick={() => setCourierId(opt.id)}
                          className={`p-2 rounded-xl border text-left cursor-pointer ${
                            courierId === opt.id
                              ? 'bg-[#ECFDF5] dark:bg-[#064E3B] border-[#047857]'
                              : 'bg-[#F4F8F5] dark:bg-[#091812] border-[#D8E6DD] dark:border-[#1B3B2E]'
                          }`}
                        >
                          <p className="text-[11px] font-bold truncate">
                            {opt.label}
                          </p>
                          <p className="text-[10px] text-[#047857] dark:text-[#6EE7B7] font-semibold tabular-nums">
                            {opt.cost === 0
                              ? 'GRATIS ONGKIR'
                              : formatIdr(opt.cost)}
                          </p>
                        </button>
                      ))}
                    </div>
                    <textarea
                      rows={2}
                      value={shippingAddress}
                      onChange={(e) => setShippingAddress(e.target.value)}
                      placeholder="Alamat lengkap rumah / Hotel Makkah-Madinah (jika Kargo Haramain)..."
                      className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none resize-none"
                    />
                  </div>
                )}

                {/* Payment Method & Instructions */}
                <div className="space-y-2">
                  <label className="block text-xs font-bold">
                    Metode Pembayaran
                  </label>
                  <select
                    value={paymentMethod}
                    onChange={(e) => setPaymentMethod(e.target.value)}
                    className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none"
                  >
                    <option value="Transfer Bank BSI">Transfer Bank BSI</option>
                    <option value="QRIS SafarPay">QRIS SafarPay</option>
                    <option value="Titip Mutawwif / COD">
                      Titip Mutawwif / COD
                    </option>
                  </select>
                  <input
                    type="text"
                    maxLength={200}
                    value={buyerNote}
                    onChange={(e) => setBuyerNote(e.target.value)}
                    placeholder="Catatan pesanan (opsional, misal: berangkat kloter 12 Mei)"
                    className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none"
                  />
                </div>

                {/* Summary */}
                <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3 space-y-1 text-xs">
                  <div className="flex justify-between">
                    <span className="text-[#4D6659] dark:text-[#9CC2AE]">
                      Subtotal Produk
                    </span>
                    <span className="font-semibold tabular-nums">
                      {formatIdr(subtotalIdr)}
                    </span>
                  </div>
                  {promoEval.discountAmountIdr > 0 && (
                    <div className="flex justify-between text-[#047857] dark:text-[#34D399]">
                      <span>Diskon ({appliedPromoCode})</span>
                      <span className="font-bold tabular-nums">
                        -{formatIdr(promoEval.discountAmountIdr)}
                      </span>
                    </div>
                  )}
                  <div className="flex justify-between">
                    <span className="text-[#4D6659] dark:text-[#9CC2AE]">
                      Ongkir / Biaya Layanan
                    </span>
                    <span className="font-semibold tabular-nums">
                      {shippingCostIdr === 0
                        ? 'Gratis'
                        : formatIdr(shippingCostIdr)}
                    </span>
                  </div>
                  <div className="flex justify-between pt-1.5 border-t border-[#D8E6DD] dark:border-[#1B3B2E] text-sm font-extrabold">
                    <span>Total Pembayaran</span>
                    <span className="text-[#047857] dark:text-[#34D399] tabular-nums">
                      {formatIdr(totalIdr)}
                    </span>
                  </div>
                </div>

                <button
                  type="button"
                  disabled={isSubmittingOrder}
                  onClick={() => void handleCheckoutSubmit()}
                  className="w-full min-h-[48px] px-4 py-3 rounded-xl bg-[#047857] hover:bg-[#065F46] disabled:opacity-55 text-white text-sm font-bold flex items-center justify-center gap-2 cursor-pointer"
                >
                  <Sparkles className="w-4 h-4" />
                  <span>
                    {isSubmittingOrder
                      ? 'Memproses Pesanan...'
                      : `Buat Pesanan · ${formatIdr(totalIdr)}`}
                  </span>
                </button>
              </>
            )}
          </div>
        </div>
      )}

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
              <p className="text-xs font-bold">Foto Bukti Pembayaran Toko Safar</p>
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
              alt="Foto struk pembayaran Toko Safar"
              className="w-full max-h-[70vh] object-contain rounded-xl bg-black/5"
            />
          </div>
        </div>
      )}
    </div>
  );
}
