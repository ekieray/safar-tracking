import storeHeroBannerImg from '../assets/images/store_hero_banner_1797143572314.jpg';
import storeOlehOlehAjwaImg from '../assets/images/store_oleholeh_ajwa_1797143572327.jpg';
import storePerlengkapanIhramImg from '../assets/images/store_perlengkapan_ihram_1797143571666.jpg';
import storeRoamingEsimImg from '../assets/images/store_roaming_esim_1797143571730.jpg';
import storeSajadahMukenaImg from '../assets/images/store_sajadah_mukena_1797143572234.jpg';
import {
  StoreCartItem,
  StoreDiscount,
  StoreImageKey,
  StoreProduct,
  StoreSettings,
} from '../types/store';

export const STORE_IMAGE_MAP: Record<StoreImageKey, string> = {
  hero: storeHeroBannerImg,
  ihram: storePerlengkapanIhramImg,
  ajwa: storeOlehOlehAjwaImg,
  sajadah: storeSajadahMukenaImg,
  roaming: storeRoamingEsimImg,
};

export function resolveStoreProductImage(
  imageKey?: string,
  imageUrl?: string
): string {
  const cleanUrl = (imageUrl || '').trim();
  if (cleanUrl.startsWith('https://') || cleanUrl.startsWith('http://')) {
    return cleanUrl;
  }
  const key = (imageKey || '').trim().toLowerCase() as StoreImageKey;
  return STORE_IMAGE_MAP[key] || STORE_IMAGE_MAP.ihram;
}

export function formatIdr(amount: number): string {
  const safe = Math.max(0, Math.round(Number.isFinite(amount) ? amount : 0));
  return `Rp ${safe.toLocaleString('id-ID')}`;
}

export const DEFAULT_STORE_SETTINGS: StoreSettings = {
  settingId: 'config',
  storeOpen: true,
  storeHeadline:
    'Perlengkapan Ibadah, Oleh-Oleh Tanah Suci & Kuota Roaming Resmi 5G',
  whatsappContact: '6281234567890',
  paymentInstructions:
    'Transfer BSI 7123456789 a.n. Safar Tracking Nusantara atau QRIS SafarPay. Cantumkan Kode Pesanan pada berita transfer.',
  freeShippingThresholdIdr: 500000,
  jneRateIdr: 22000,
  jntRateIdr: 20000,
  sicepatRateIdr: 19000,
  haramainCargoRateIdr: 85000,
  roamingInstantFeeIdr: 0,
};

export const STARTER_STORE_PRODUCTS: StoreProduct[] = [
  {
    id: 'prod-ihram-katun',
    sku: 'SFR-IHR-01',
    title: 'Kain Ihram Katun Premium + Sabuk Taktis',
    subtitle: 'Katun tenun 100% breathable untuk cuaca Makkah & Madinah',
    description:
      'Set lengkap 2 helai kain ihram katun tenun adem (115x225 cm) tidak menerawang, dilengkapi sabuk ihram hitam berkantong paspor & resleting pengaman.',
    category: 'PERLENGKAPAN',
    productType: 'PHYSICAL',
    priceIdr: 245000,
    compareAtPriceIdr: 295000,
    discountPercent: 17,
    stock: 48,
    weightGrams: 1150,
    imageKey: 'ihram',
    variantOptions: ['Standar M-L', 'Jumbo XL-XXL', 'Paket + Pouch Sandal'],
    isFeatured: true,
    active: true,
  },
  {
    id: 'prod-mukena-sajadah',
    sku: 'SFR-MKN-02',
    title: 'Set Mukena Travel Silk & Sajadah Haramain',
    subtitle: 'Ringkas masuk tas kabin · Motif tenun zamrud & emas',
    description:
      'Paket ibadah wanita terdiri dari mukena parasut silk lembut anti-kusut dalam pouch mini dan sajadah beludru Turki tebal dengan alas anti-slip.',
    category: 'PERLENGKAPAN',
    productType: 'PHYSICAL',
    priceIdr: 185000,
    compareAtPriceIdr: 225000,
    discountPercent: 18,
    stock: 65,
    weightGrams: 520,
    imageKey: 'sajadah',
    variantOptions: ['Emerald Sage', 'Putih Gading', 'Mocca Sand'],
    isFeatured: true,
    active: true,
  },
  {
    id: 'prod-tas-paspor',
    sku: 'SFR-TAS-03',
    title: 'Tas Paspor Anti-RFID & Kantong Sandal Masjid',
    subtitle: 'Pelindung paspor, ID card kloter & tempat sandal praktis',
    description:
      'Dompet gantung leher anti-RFID untuk paspor, kartu nusuk, uang riyal, dan HP plus tas serut anti-air khusus sandal saat masuk Masjidil Haram & Nabawi.',
    category: 'PERLENGKAPAN',
    productType: 'PHYSICAL',
    priceIdr: 125000,
    compareAtPriceIdr: 150000,
    discountPercent: 17,
    stock: 90,
    weightGrams: 260,
    imageKey: 'roaming',
    variantOptions: ['Hijau Zamrud', 'Hitam Matte'],
    isFeatured: false,
    active: true,
  },
  {
    id: 'prod-kit-manasik',
    sku: 'SFR-MNK-04',
    title: 'Paket Perlengkapan Manasik Hemat (6-in-1)',
    subtitle: 'Semprotan wajah, buku doa gantung, masker, kaoskaki & lanyard',
    description:
      'Perlengkapan wajib harian jamaah umroh & haji: botol spray wudhu 100ml, buku saku doa tawaf/sai bertali, masker kain, kacamata UV, dan kaoskaki tawaf anti-licin.',
    category: 'PERLENGKAPAN',
    productType: 'PHYSICAL',
    priceIdr: 95000,
    compareAtPriceIdr: 120000,
    discountPercent: 21,
    stock: 120,
    weightGrams: 350,
    imageKey: 'ihram',
    variantOptions: ['Paket Pria', 'Paket Wanita'],
    isFeatured: false,
    active: true,
  },
  {
    id: 'prod-ajwa-aliyah',
    sku: 'SFR-AJW-01',
    title: 'Kurma Ajwa Aliyah Madinah Box Eksklusif 1 Kg',
    subtitle: 'Panen segar Aliyah Madinah · Kemasan kaleng zamrud emas',
    description:
      'Kurma Ajwa Aliyah Grade VIP langsung dari kebun Madinah Al-Munawwarah, daging buah lembut manis alami, higienis dikemas dalam kotak hadiah mewah.',
    category: 'OLEH_OLEH',
    productType: 'PHYSICAL',
    priceIdr: 285000,
    compareAtPriceIdr: 340000,
    discountPercent: 16,
    stock: 55,
    weightGrams: 1100,
    imageKey: 'ajwa',
    variantOptions: ['Box 1 Kg VIP', 'Box 500 Gram', 'Paket 2x 500 Gram'],
    isFeatured: true,
    active: true,
  },
  {
    id: 'prod-paket-oleh-barokah',
    sku: 'SFR-OLH-02',
    title: 'Paket Oleh-Oleh Haji & Umroh Barokah (Isi 10 Box)',
    subtitle: 'Zamzam botol mini, kurma, kismis, kacang arab & cokelat kerikil',
    description:
      'Paket hemat siap bagikan untuk kerabat dan tetangga sepulang dari Tanah Suci. Setiap dus berisi air zamzam 80ml bersegel resmi, kurma khalas, kismis emas, kacang arab, dan tasbih mutiara.',
    category: 'OLEH_OLEH',
    productType: 'PHYSICAL',
    priceIdr: 175000,
    compareAtPriceIdr: 210000,
    discountPercent: 17,
    stock: 80,
    weightGrams: 1800,
    imageKey: 'ajwa',
    variantOptions: ['Isi 10 Box', 'Isi 20 Box (+Diskon)'],
    isFeatured: true,
    active: true,
  },
  {
    id: 'prod-parfum-raudhah',
    sku: 'SFR-PRF-03',
    title: 'Parfum Non-Alkohol Kiswah & Raudhah Set (2x12 ml)',
    subtitle: 'Minyak wangi murni tahan lama · Aman dibawa saat ihram/ibadah',
    description:
      'Aroma khas karpet Raudhah Masjid Nabawi dan Kiswah Ka’bah dalam botol kaca roll-on bebas alkohol 100%, cocok untuk ibadah dan buah tangan keluarga.',
    category: 'OLEH_OLEH',
    productType: 'PHYSICAL',
    priceIdr: 110000,
    compareAtPriceIdr: 135000,
    discountPercent: 19,
    stock: 72,
    weightGrams: 180,
    imageKey: 'sajadah',
    variantOptions: ['Kiswah + Raudhah', 'Oud Makkah + Kasturi'],
    isFeatured: false,
    active: true,
  },
  {
    id: 'prod-roam-saudi-15d',
    sku: 'SFR-RM-SA15',
    title: 'Kuota Roaming Arab Saudi Umroh 15 Hari · 20 GB',
    subtitle: 'Jaringan 5G STC / Mobily / Zain · Aktif instan di Makkah & Madinah',
    description:
      'Paket internet khusus jamaah umroh tanpa perlu ganti kartu (Inject Paket Operator RI / eSIM QR instan). Lancar untuk WhatsApp Call, Google Maps, dan Safar Tracking real-time.',
    category: 'ROAMING',
    productType: 'DIGITAL_ROAMING',
    priceIdr: 249000,
    compareAtPriceIdr: 299000,
    discountPercent: 17,
    stock: 500,
    weightGrams: 0,
    imageKey: 'roaming',
    countryCode: 'SA',
    countryName: 'Arab Saudi (Makkah & Madinah)',
    quotaLabel: '20 GB 5G',
    validityDays: 15,
    operatorNames: 'STC · Mobily · Zain KSA',
    roamingType: 'ESIM',
    variantOptions: ['eSIM QR Instan', 'Inject Nomor Telkomsel/XL/Indosat'],
    isFeatured: true,
    active: true,
  },
  {
    id: 'prod-roam-saudi-30d',
    sku: 'SFR-RM-SA30',
    title: 'Kuota Roaming Arab Saudi Haji 30 Hari · 45 GB',
    subtitle: 'Prioritas 5G Makkah, Madinah, Mina & Arafah · Unlimited Chat',
    description:
      'Dirancang untuk musim haji dan umroh durasi panjang (30 hari penuh) dengan kapasitas 45 GB berkecepatan tinggi plus bonus nelpon lokal Arab Saudi.',
    category: 'ROAMING',
    productType: 'DIGITAL_ROAMING',
    priceIdr: 459000,
    compareAtPriceIdr: 520000,
    discountPercent: 12,
    stock: 300,
    weightGrams: 0,
    imageKey: 'roaming',
    countryCode: 'SA',
    countryName: 'Arab Saudi (Haji & Ziarah)',
    quotaLabel: '45 GB + Bonus Call',
    validityDays: 30,
    operatorNames: 'STC 5G · Mobily · Zain',
    roamingType: 'ESIM',
    variantOptions: ['eSIM QR Instan', 'Inject Roaming Nomor Asal'],
    isFeatured: true,
    active: true,
  },
  {
    id: 'prod-roam-uae-qatar',
    sku: 'SFR-RM-AE10',
    title: 'Kuota Roaming UEA & Qatar Transit 10 Hari · 12 GB',
    subtitle: 'Liputan Dubai, Abu Dhabi, Doha & Oman tanpa roaming mahal',
    description:
      'Pilihan tepat bagi jamaah yang menggunakan penerbangan transit Emirates, Etihad, atau Qatar Airways. Aktivasi otomatis saat mendarat di Bandara DXB / DOH.',
    category: 'ROAMING',
    productType: 'DIGITAL_ROAMING',
    priceIdr: 195000,
    compareAtPriceIdr: 235000,
    discountPercent: 17,
    stock: 250,
    weightGrams: 0,
    imageKey: 'roaming',
    countryCode: 'AE',
    countryName: 'UEA, Qatar & Oman',
    quotaLabel: '12 GB 5G',
    validityDays: 10,
    operatorNames: 'Etisalat · du · Ooredoo',
    roamingType: 'ESIM',
    variantOptions: ['eSIM QR Instan', 'Inject Paket Roaming'],
    isFeatured: false,
    active: true,
  },
  {
    id: 'prod-roam-turki-saudi',
    sku: 'SFR-RM-TR15',
    title: 'Kuota Roaming Umroh Plus Turki 15 Hari · 25 GB',
    subtitle: '1 Paket aktif di Arab Saudi + Istanbul, Cappadocia & Bursa',
    description:
      'Paket dual-region khusus paket Umroh Plus Turki. Tidak perlu beli dua kartu terpisah, otomatis tersambung ke operator terbaik di Turki dan Arab Saudi.',
    category: 'ROAMING',
    productType: 'DIGITAL_ROAMING',
    priceIdr: 349000,
    compareAtPriceIdr: 410000,
    discountPercent: 15,
    stock: 200,
    weightGrams: 0,
    imageKey: 'roaming',
    countryCode: 'TR',
    countryName: 'Turki & Arab Saudi',
    quotaLabel: '25 GB Dual Region',
    validityDays: 15,
    operatorNames: 'Turkcell · Vodafone TR · STC',
    roamingType: 'ESIM',
    variantOptions: ['eSIM QR Instan', 'SIM Fisik Kirim Rumah'],
    isFeatured: true,
    active: true,
  },
  {
    id: 'prod-roam-my-sg',
    sku: 'SFR-RM-MY07',
    title: 'Kuota Roaming Malaysia & Singapura 7 Hari · 10 GB',
    subtitle: 'Paket hemat transit KLIA / Changi & perjalanan bisnis Asia',
    description:
      'Koneksi 4G/5G stabil di Malaysia dan Singapura selama 7 hari penuh. Cocok untuk jamaah transit maupun perjalanan keluarga.',
    category: 'ROAMING',
    productType: 'DIGITAL_ROAMING',
    priceIdr: 115000,
    compareAtPriceIdr: 145000,
    discountPercent: 21,
    stock: 400,
    weightGrams: 0,
    imageKey: 'roaming',
    countryCode: 'MY',
    countryName: 'Malaysia & Singapura',
    quotaLabel: '10 GB 5G',
    validityDays: 7,
    operatorNames: 'CelcomDigi · Maxis · Singtel',
    roamingType: 'ESIM',
    variantOptions: ['eSIM QR Instan', 'Inject Paket Roaming'],
    isFeatured: false,
    active: true,
  },
  {
    id: 'prod-roam-mesir',
    sku: 'SFR-RM-EG10',
    title: 'Kuota Roaming Mesir & Aqsa Ziarah 10 Hari · 15 GB',
    subtitle: 'Liputan Kairo, Alexandria, Sinai & rute Ziarah Timur Tengah',
    description:
      'Paket internet khusus rombongan Umroh Plus Mesir dan wisata sejarah Islam di Kairo dengan sinyal kuat hingga area Sinai.',
    category: 'ROAMING',
    productType: 'DIGITAL_ROAMING',
    priceIdr: 225000,
    compareAtPriceIdr: 270000,
    discountPercent: 17,
    stock: 180,
    weightGrams: 0,
    imageKey: 'roaming',
    countryCode: 'EG',
    countryName: 'Mesir (Kairo & Alexandria)',
    quotaLabel: '15 GB 4G/5G',
    validityDays: 10,
    operatorNames: 'Orange Egypt · Vodafone EG',
    roamingType: 'ESIM',
    variantOptions: ['eSIM QR Instan', 'Inject Paket Roaming'],
    isFeatured: false,
    active: true,
  },
  {
    id: 'prod-roam-global',
    sku: 'SFR-RM-GL30',
    title: 'Global Roaming Pass 120+ Negara 30 Hari · 20 GB',
    subtitle: 'Eropa, Asia, Timur Tengah, Amerika & Australia dalam 1 eSIM',
    description:
      'Satu eSIM untuk seluruh rute perjalanan internasional: Arab Saudi, Eropa Schengen, Jepang, Korea, Singapura, Turki, Inggris, dan 110+ negara lainnya.',
    category: 'ROAMING',
    productType: 'DIGITAL_ROAMING',
    priceIdr: 549000,
    compareAtPriceIdr: 650000,
    discountPercent: 16,
    stock: 150,
    weightGrams: 0,
    imageKey: 'roaming',
    countryCode: 'GL',
    countryName: 'Global 120+ Negara',
    quotaLabel: '20 GB Worldwide',
    validityDays: 30,
    operatorNames: 'Multi-Carrier Tier-1 Global',
    roamingType: 'ESIM',
    variantOptions: ['eSIM QR Instan', 'SIM Fisik Global'],
    isFeatured: true,
    active: true,
  },
];

export const STARTER_STORE_DISCOUNTS: StoreDiscount[] = [
  {
    id: 'UMROH10',
    code: 'UMROH10',
    title: 'Diskon 10% Semua Perlengkapan & Oleh-Oleh',
    discountType: 'PERCENT',
    discountValue: 10,
    minSubtotalIdr: 150000,
    maxDiscountIdr: 60000,
    appliesToCategory: 'ALL',
    validUntilMs: Date.now() + 180 * 24 * 3_600_000,
    usageLimit: 1000,
    active: true,
  },
  {
    id: 'ROAMING25',
    code: 'ROAMING25',
    title: 'Potongan Rp 25.000 Paket Kuota Roaming',
    discountType: 'FIXED',
    discountValue: 25000,
    minSubtotalIdr: 150000,
    maxDiscountIdr: 25000,
    appliesToCategory: 'ROAMING',
    validUntilMs: Date.now() + 180 * 24 * 3_600_000,
    usageLimit: 1000,
    active: true,
  },
  {
    id: 'SAFARMABRUR',
    code: 'SAFARMABRUR',
    title: 'Voucher Hemat Rp 35.000 Belanja Minimal Rp 300rb',
    discountType: 'FIXED',
    discountValue: 35000,
    minSubtotalIdr: 300000,
    maxDiscountIdr: 35000,
    appliesToCategory: 'ALL',
    validUntilMs: Date.now() + 180 * 24 * 3_600_000,
    usageLimit: 500,
    active: true,
  },
];

export function evaluatePromoDiscount(
  cartItems: StoreCartItem[],
  discount: StoreDiscount | null | undefined,
  nowMs = Date.now()
): { valid: boolean; discountAmountIdr: number; message: string } {
  if (!discount) {
    return { valid: false, discountAmountIdr: 0, message: 'Kode promo tidak ditemukan.' };
  }
  if (!discount.active) {
    return { valid: false, discountAmountIdr: 0, message: 'Kode promo sedang nonaktif.' };
  }
  if (discount.validUntilMs > 0 && nowMs > discount.validUntilMs) {
    return { valid: false, discountAmountIdr: 0, message: 'Masa berlaku kode promo sudah habis.' };
  }

  const eligibleSubtotal = cartItems.reduce((sum, item) => {
    if (
      discount.appliesToCategory === 'ALL' ||
      item.product.category === discount.appliesToCategory
    ) {
      return sum + item.product.priceIdr * item.quantity;
    }
    return sum;
  }, 0);

  if (eligibleSubtotal <= 0) {
    return {
      valid: false,
      discountAmountIdr: 0,
      message: `Promo ${discount.code} hanya berlaku untuk kategori ${discount.appliesToCategory}.`,
    };
  }

  if (eligibleSubtotal < discount.minSubtotalIdr) {
    return {
      valid: false,
      discountAmountIdr: 0,
      message: `Minimal belanja kategori promo ${formatIdr(discount.minSubtotalIdr)}.`,
    };
  }

  let amount = 0;
  if (discount.discountType === 'PERCENT') {
    amount = Math.round((eligibleSubtotal * discount.discountValue) / 100);
    if (discount.maxDiscountIdr > 0) {
      amount = Math.min(amount, discount.maxDiscountIdr);
    }
  } else {
    amount = Math.min(eligibleSubtotal, Math.round(discount.discountValue));
  }

  return {
    valid: amount > 0,
    discountAmountIdr: Math.max(0, amount),
    message: `Promo ${discount.code} diterapkan (-${formatIdr(amount)}).`,
  };
}
