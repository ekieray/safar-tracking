package com.konvoiku.touring.viewmodel

import androidx.lifecycle.viewModelScope
import com.konvoiku.touring.model.StoreCartItem
import com.konvoiku.touring.model.StoreDiscount
import com.konvoiku.touring.model.StoreOrder
import com.konvoiku.touring.model.StoreOrderItem
import com.konvoiku.touring.model.StoreOrderStatus
import com.konvoiku.touring.model.StoreProduct
import com.konvoiku.touring.model.StoreProductType
import com.konvoiku.touring.model.StoreSettings
import com.konvoiku.touring.model.StoreShippingCourier
import com.konvoiku.touring.model.StoreStarterCatalog
import com.konvoiku.touring.model.UmrahBooking
import com.konvoiku.touring.model.UmrahDocItemStatus
import com.konvoiku.touring.model.UmrahInstallmentPlanType
import com.konvoiku.touring.model.UmrahPackage
import com.konvoiku.touring.model.UmrahRoomType
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

internal class ConvoyStoreUmrahDelegate(private val vm: ConvoyViewModel) {

    // ==================== TOKO SAFAR & ADMIN STORE BACKEND ====================

    fun stopStoreSubscriptions() {
        vm.storeProductsUnsubscribe?.invoke()
        vm.storeProductsUnsubscribe = null
        vm.storeDiscountsUnsubscribe?.invoke()
        vm.storeDiscountsUnsubscribe = null
        vm.storeSettingsUnsubscribe?.invoke()
        vm.storeSettingsUnsubscribe = null
        vm.myStoreOrdersUnsubscribe?.invoke()
        vm.myStoreOrdersUnsubscribe = null
    }

    fun startStoreSubscriptions(uidOverride: String? = null) {
        stopStoreSubscriptions()
        val uid = uidOverride ?: vm.syncRepo.currentUid()
        if (uid.isNullOrBlank() || !vm.syncRepo.isAvailable()) return
        vm.storeProductsUnsubscribe = vm.syncRepo.subscribeToStoreProducts(
            onUpdate = { products ->
                vm._uiState.update { it.copy(storeProducts = products, storeProductsLoaded = true) }
            },
            onError = { msg ->
                vm._uiState.update { it.copy(storeError = msg, storeProductsLoaded = true) }
            }
        )
        vm.storeDiscountsUnsubscribe = vm.syncRepo.subscribeToStoreDiscounts(
            onUpdate = { discounts ->
                vm._uiState.update { it.copy(storeDiscounts = discounts) }
            },
            onError = { msg ->
                vm._uiState.update { it.copy(storeError = msg) }
            }
        )
        vm.storeSettingsUnsubscribe = vm.syncRepo.subscribeToStoreSettings { settings ->
            vm._uiState.update { it.copy(storeSettings = settings) }
        }
        vm.myStoreOrdersUnsubscribe = vm.syncRepo.subscribeToMyStoreOrders(
            uid = uid,
            onUpdate = { orders ->
                vm._uiState.update { it.copy(myStoreOrders = orders) }
            },
            onError = { msg ->
                vm._uiState.update { it.copy(storeError = msg) }
            }
        )
    }

    fun clearStoreMessages() {
        vm._uiState.update { it.copy(storeFeedback = null, storeError = null) }
    }

    fun addToStoreCart(product: StoreProduct, selectedVariant: String, quantity: Int = 1) {
        val cleanVariant = selectedVariant.ifBlank { product.variantOptions.firstOrNull() ?: "Standar" }
        val qtyToAdd = quantity.coerceAtLeast(1)
        vm._uiState.update { state ->
            val current = state.storeCart.toMutableList()
            val idx = current.indexOfFirst {
                it.product.id == product.id && it.selectedVariant == cleanVariant
            }
            if (idx >= 0) {
                val existing = current[idx]
                val nextQty = (existing.quantity + qtyToAdd).coerceAtMost(product.stock.coerceAtLeast(1))
                current[idx] = existing.copy(quantity = nextQty, product = product)
            } else {
                current += StoreCartItem(
                    product = product,
                    selectedVariant = cleanVariant,
                    quantity = qtyToAdd.coerceAtMost(product.stock.coerceAtLeast(1))
                )
            }
            state.copy(
                storeCart = current,
                storeFeedback = "${product.title} ditambahkan ke keranjang.",
                storeError = null
            )
        }
    }

    fun updateStoreCartQty(productId: String, variant: String, delta: Int) {
        vm._uiState.update { state ->
            val updated = state.storeCart.mapNotNull { item ->
                if (item.product.id == productId && item.selectedVariant == variant) {
                    val next = item.quantity + delta
                    if (next <= 0) null
                    else item.copy(quantity = next.coerceAtMost(item.product.stock.coerceAtLeast(1)))
                } else {
                    item
                }
            }
            state.copy(storeCart = updated)
        }
    }

    fun removeFromStoreCart(productId: String, variant: String) {
        vm._uiState.update { state ->
            state.copy(
                storeCart = state.storeCart.filterNot {
                    it.product.id == productId && it.selectedVariant == variant
                }
            )
        }
    }

    fun applyStorePromoCode(rawCode: String) {
        val clean = rawCode.trim().uppercase(Locale.ROOT)
        if (clean.isEmpty()) {
            vm._uiState.update { it.copy(storeAppliedPromoCode = "", storeFeedback = "Kode promo dihapus.", storeError = null) }
            return
        }
        val state = vm._uiState.value
        val activeDiscounts = state.storeDiscounts.ifEmpty { StoreStarterCatalog.starterDiscounts() }
        val discount = activeDiscounts.firstOrNull { it.code.equals(clean, ignoreCase = true) }
        val eval = StoreStarterCatalog.evaluatePromoDiscount(state.storeCart, discount)
        if (eval.valid) {
            vm._uiState.update {
                it.copy(
                    storeAppliedPromoCode = clean,
                    storeFeedback = eval.message,
                    storeError = null
                )
            }
        } else {
            vm._uiState.update {
                it.copy(
                    storeAppliedPromoCode = "",
                    storeError = eval.message
                )
            }
        }
    }

    fun submitStoreOrder(
        buyerName: String,
        buyerPhone: String,
        shippingCourier: StoreShippingCourier,
        shippingAddress: String,
        roamingTargetNumber: String,
        paymentMethod: String,
        buyerNote: String,
        onSuccess: (StoreOrder) -> Unit = {}
    ) {
        val state = vm._uiState.value
        val cart = state.storeCart
        if (cart.isEmpty()) {
            vm._uiState.update { it.copy(storeError = "Keranjang belanja masih kosong.") }
            return
        }
        if (!state.storeSettings.storeOpen) {
            vm._uiState.update { it.copy(storeError = "Toko sedang ditutup sementara oleh admin.") }
            return
        }
        val hasPhysical = cart.any { it.product.productType == StoreProductType.PHYSICAL }
        val hasRoaming = cart.any { it.product.productType == StoreProductType.DIGITAL_ROAMING }
        if (buyerName.trim().length < 2) {
            vm._uiState.update { it.copy(storeError = "Isi nama lengkap penerima terlebih dahulu.") }
            return
        }
        if (buyerPhone.trim().length < 8) {
            vm._uiState.update { it.copy(storeError = "Isi nomor WhatsApp/HP aktif minimal 8 digit.") }
            return
        }
        if (hasPhysical && shippingAddress.trim().length < 8) {
            vm._uiState.update { it.copy(storeError = "Isi alamat pengiriman lengkap (jalan, kota, kode pos).") }
            return
        }
        if (hasRoaming && roamingTargetNumber.trim().length < 8) {
            vm._uiState.update { it.copy(storeError = "Isi nomor tujuan inject / WA pengiriman QR eSIM roaming.") }
            return
        }

        val subtotalIdr = cart.sumOf { it.product.priceIdr * it.quantity }
        val activeDiscounts = state.storeDiscounts.ifEmpty { StoreStarterCatalog.starterDiscounts() }
        val appliedDiscount = if (state.storeAppliedPromoCode.isNotBlank()) {
            activeDiscounts.firstOrNull { it.code.equals(state.storeAppliedPromoCode, ignoreCase = true) }
        } else null
        val promoEval = if (appliedDiscount != null) {
            StoreStarterCatalog.evaluatePromoDiscount(cart, appliedDiscount)
        } else null
        val discountAmountIdr = if (promoEval?.valid == true) promoEval.discountAmountIdr else 0L
        val freeShipReached = subtotalIdr >= state.storeSettings.freeShippingThresholdIdr && state.storeSettings.freeShippingThresholdIdr > 0L
        val shippingCostIdr = when {
            hasPhysical && freeShipReached -> 0L
            hasPhysical -> shippingCourier.rateFrom(state.storeSettings)
            else -> state.storeSettings.roamingInstantFeeIdr
        }
        val orderItems = cart.map { item ->
            StoreOrderItem(
                productId = item.product.id,
                sku = item.product.sku,
                title = item.product.title,
                category = item.product.category,
                productType = item.product.productType,
                selectedVariant = item.selectedVariant,
                quantity = item.quantity,
                unitPriceIdr = item.product.priceIdr,
                lineTotalIdr = item.product.priceIdr * item.quantity,
                countryName = item.product.countryName,
                quotaLabel = item.product.quotaLabel,
                validityDays = item.product.validityDays
            )
        }

        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isStoreBusy = true, storeError = null, storeFeedback = null) }
            val result = vm.syncRepo.createStoreOrder(
                buyerName = buyerName,
                buyerEmail = state.authUserEmail.ifBlank { state.vehicleProfile.email },
                buyerPhone = buyerPhone,
                items = orderItems,
                subtotalIdr = subtotalIdr,
                discountCode = if (discountAmountIdr > 0L) (appliedDiscount?.code.orEmpty()) else "",
                discountAmountIdr = discountAmountIdr,
                shippingCostIdr = shippingCostIdr,
                shippingCourier = if (hasPhysical) shippingCourier.label else "Aktivasi Digital / eSIM",
                shippingAddress = if (hasPhysical) shippingAddress else "Produk Digital (Dikirim ke WA/Akun)",
                roamingTargetNumber = if (hasRoaming) roamingTargetNumber else "",
                paymentMethod = paymentMethod,
                buyerNote = buyerNote
            )
            result.onSuccess { createdOrder ->
                vm._uiState.update {
                    it.copy(
                        isStoreBusy = false,
                        storeCart = emptyList(),
                        storeAppliedPromoCode = "",
                        storeFeedback = "Pesanan ${createdOrder.orderCode} berhasil dibuat! Silakan unggah bukti pembayaran.",
                        storeError = null
                    )
                }
                onSuccess(createdOrder)
            }.onFailure { err ->
                vm._uiState.update {
                    it.copy(
                        isStoreBusy = false,
                        storeError = err.localizedMessage ?: "Gagal membuat pesanan toko."
                    )
                }
            }
        }
    }

    fun submitStorePaymentProof(orderId: String, paymentMethod: String, paymentProofNote: String) {
        if (paymentProofNote.trim().isEmpty()) {
            vm._uiState.update { it.copy(storeError = "Tulis nama pengirim / nomor referensi transfer.") }
            return
        }
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isStoreBusy = true, storeError = null) }
            val res = vm.syncRepo.buyerSubmitStorePaymentProof(orderId, paymentMethod, paymentProofNote)
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Bukti pembayaran dikirim untuk verifikasi admin.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal mengirim konfirmasi pembayaran.")
                }
            }
        }
    }

    fun cancelStoreOrder(orderId: String, reason: String) {
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isStoreBusy = true, storeError = null) }
            val res = vm.syncRepo.buyerCancelStoreOrder(orderId, reason)
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Pesanan dibatalkan.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal membatalkan pesanan.")
                }
            }
        }
    }

    fun confirmStoreOrderCompleted(orderId: String) {
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isStoreBusy = true, storeError = null) }
            val res = vm.syncRepo.buyerConfirmStoreOrderCompleted(orderId)
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Pesanan selesai diterima. Jazakumullahu khairan.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal menyelesaikan pesanan.")
                }
            }
        }
    }

    fun adminSaveStoreProduct(product: StoreProduct, isNew: Boolean, onDone: () -> Unit = {}) {
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isStoreBusy = true, storeError = null, storeFeedback = null) }
            val res = vm.syncRepo.adminSaveStoreProduct(product, isNew)
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Produk ${product.title} tersimpan ke Cloud.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal menyimpan produk.")
                }
            }
            if (res.isSuccess) onDone()
        }
    }

    fun adminDeleteStoreProduct(productId: String) {
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isStoreBusy = true, storeError = null) }
            val res = vm.syncRepo.adminDeleteStoreProduct(productId)
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Produk dihapus.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal menghapus produk.")
                }
            }
        }
    }

    fun adminSaveStoreDiscount(discount: StoreDiscount, isNew: Boolean, onDone: () -> Unit = {}) {
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isStoreBusy = true, storeError = null, storeFeedback = null) }
            val res = vm.syncRepo.adminSaveStoreDiscount(discount, isNew)
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Kode promo ${discount.code.uppercase(Locale.ROOT)} tersimpan.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal menyimpan diskon.")
                }
            }
            if (res.isSuccess) onDone()
        }
    }

    fun adminDeleteStoreDiscount(code: String) {
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isStoreBusy = true, storeError = null) }
            val res = vm.syncRepo.adminDeleteStoreDiscount(code)
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Kode promo $code dihapus.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal menghapus diskon.")
                }
            }
        }
    }

    fun adminSaveStoreSettings(settings: StoreSettings) {
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isStoreBusy = true, storeError = null, storeFeedback = null) }
            val res = vm.syncRepo.adminSaveStoreSettings(settings)
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Pengaturan toko & tarif ongkir diperbarui.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal menyimpan pengaturan toko.")
                }
            }
        }
    }

    fun adminUpdateStoreOrderFulfillment(
        orderId: String,
        orderStatus: StoreOrderStatus,
        shippingCourier: String?,
        trackingNumber: String?,
        roamingActivationCode: String?,
        roamingActivationNote: String?,
        adminNotes: String?
    ) {
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isStoreBusy = true, storeError = null, storeFeedback = null) }
            val res = vm.syncRepo.adminUpdateStoreOrderFulfillment(
                orderId = orderId,
                orderStatus = orderStatus,
                shippingCourier = shippingCourier,
                trackingNumber = trackingNumber,
                roamingActivationCode = roamingActivationCode,
                roamingActivationNote = roamingActivationNote,
                adminNotes = adminNotes
            )
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "Status pesanan & pengiriman/aktivasi diperbarui.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal memperbarui pesanan.")
                }
            }
        }
    }

    fun adminSeedInitialStoreCatalog() {
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isStoreBusy = true, storeError = null, storeFeedback = null) }
            val res = vm.syncRepo.adminSeedInitialStoreCatalog()
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isStoreBusy = false, storeFeedback = "14 produk, 3 promo & tarif ongkir awal berhasil dimuat ke Cloud.")
                } else {
                    state.copy(isStoreBusy = false, storeError = res.exceptionOrNull()?.localizedMessage ?: "Gagal memuat katalog awal.")
                }
            }
        }
    }

    // ==================== PEMESANAN PAKET & KESIAPAN UMROH ====================

    fun stopUmrahSubscriptions() {
        vm.umrahPackagesUnsubscribe?.invoke()
        vm.umrahPackagesUnsubscribe = null
        vm.myUmrahBookingsUnsubscribe?.invoke()
        vm.myUmrahBookingsUnsubscribe = null
    }

    fun startUmrahSubscriptions(uidOverride: String? = null) {
        stopUmrahSubscriptions()
        val uid = uidOverride ?: vm.syncRepo.currentUid()
        if (uid.isNullOrBlank() || !vm.syncRepo.isAvailable()) return
        vm.umrahPackagesUnsubscribe = vm.syncRepo.subscribeToUmrahPackages(
            onUpdate = { list ->
                vm._uiState.update { it.copy(umrahPackages = list, umrahPackagesLoaded = true) }
            },
            onError = { msg ->
                vm._uiState.update { it.copy(umrahError = msg, umrahPackagesLoaded = true) }
            }
        )
        vm.myUmrahBookingsUnsubscribe = vm.syncRepo.subscribeToMyUmrahBookings(
            uid = uid,
            onUpdate = { bookings ->
                vm._uiState.update { it.copy(myUmrahBookings = bookings) }
            },
            onError = { msg ->
                vm._uiState.update { it.copy(umrahError = msg) }
            }
        )
    }

    fun clearUmrahMessages() {
        vm._uiState.update { it.copy(umrahFeedback = null, umrahError = null) }
    }

    fun createUmrahBooking(
        pilgrimName: String,
        pilgrimPhone: String,
        selectedPackage: UmrahPackage,
        roomType: UmrahRoomType,
        paxCount: Int,
        installmentPlanType: UmrahInstallmentPlanType,
        installmentTargetCount: Int,
        paymentMethod: String,
        reportedPaymentAmountIdr: Long,
        paymentProofNote: String,
        passportNumber: String,
        passportExpiryLabel: String,
        vaccineTypeNote: String,
        pilgrimNote: String,
        onSuccess: (UmrahBooking) -> Unit = {}
    ) {
        if (pilgrimName.trim().length < 2) {
            vm._uiState.update { it.copy(umrahError = "Isi nama lengkap jamaah sesuai paspor/KTP.") }
            return
        }
        if (pilgrimPhone.trim().length < 8) {
            vm._uiState.update { it.copy(umrahError = "Isi nomor WhatsApp/HP aktif minimal 8 digit.") }
            return
        }
        val state = vm._uiState.value
        val email = state.authUserEmail.ifBlank { state.vehicleProfile.email }
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isUmrahBusy = true, umrahError = null, umrahFeedback = null) }
            val res = vm.syncRepo.createUmrahBooking(
                pilgrimName = pilgrimName,
                pilgrimEmail = email,
                pilgrimPhone = pilgrimPhone,
                selectedPackage = selectedPackage,
                roomType = roomType,
                paxCount = paxCount,
                installmentPlanType = installmentPlanType,
                installmentTargetCount = installmentTargetCount,
                paymentMethod = paymentMethod,
                reportedPaymentAmountIdr = reportedPaymentAmountIdr,
                paymentProofNote = paymentProofNote,
                passportNumber = passportNumber,
                passportExpiryLabel = passportExpiryLabel,
                vaccineTypeNote = vaccineTypeNote,
                pilgrimNote = pilgrimNote
            )
            res.onSuccess { created ->
                vm._uiState.update {
                    it.copy(
                        isUmrahBusy = false,
                        umrahFeedback = "Booking ${created.bookingCode} berhasil didaftarkan! Silakan konfirmasi pembayaran atau lengkapi syarat.",
                        umrahError = null
                    )
                }
                onSuccess(created)
            }.onFailure { err ->
                vm._uiState.update {
                    it.copy(
                        isUmrahBusy = false,
                        umrahError = err.localizedMessage ?: "Gagal menyimpan pemesanan paket umroh."
                    )
                }
            }
        }
    }

    fun submitUmrahPaymentConfirmation(
        bookingId: String,
        paymentMethod: String,
        reportedAmountIdr: Long,
        paymentProofNote: String,
        pilgrimNote: String? = null
    ) {
        if (reportedAmountIdr <= 0L) {
            vm._uiState.update { it.copy(umrahError = "Masukkan nominal transfer lebih dari Rp 0.") }
            return
        }
        if (paymentProofNote.trim().length < 3) {
            vm._uiState.update { it.copy(umrahError = "Tuliskan nama pengirim / referensi transfer pembayaran (minimal 3 karakter).") }
            return
        }
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isUmrahBusy = true, umrahError = null, umrahFeedback = null) }
            val res = vm.syncRepo.pilgrimSubmitUmrahPaymentConfirmation(
                bookingId = bookingId,
                paymentMethod = paymentMethod,
                reportedAmountIdr = reportedAmountIdr,
                paymentProofNote = paymentProofNote,
                pilgrimNote = pilgrimNote
            )
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(
                        isUmrahBusy = false,
                        umrahFeedback = "Laporan transfer ${StoreStarterCatalog.formatIdr(reportedAmountIdr)} dikirim! Status kini Menunggu Verifikasi Admin."
                    )
                } else {
                    state.copy(
                        isUmrahBusy = false,
                        umrahError = res.exceptionOrNull()?.localizedMessage ?: "Gagal mengirim laporan pembayaran."
                    )
                }
            }
        }
    }

    fun updateUmrahDocuments(
        bookingId: String,
        pilgrimPhone: String,
        passportStatus: UmrahDocItemStatus,
        passportNumber: String,
        passportExpiryLabel: String,
        vaccineStatus: UmrahDocItemStatus,
        vaccineTypeNote: String,
        ktpKkStatus: UmrahDocItemStatus,
        photoStatus: UmrahDocItemStatus,
        manasikEquipmentReady: Boolean,
        pilgrimNote: String
    ) {
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isUmrahBusy = true, umrahError = null, umrahFeedback = null) }
            val res = vm.syncRepo.pilgrimUpdateUmrahDocuments(
                bookingId = bookingId,
                pilgrimPhone = pilgrimPhone,
                passportStatus = passportStatus,
                passportNumber = passportNumber,
                passportExpiryLabel = passportExpiryLabel,
                vaccineStatus = vaccineStatus,
                vaccineTypeNote = vaccineTypeNote,
                ktpKkStatus = ktpKkStatus,
                photoStatus = photoStatus,
                manasikEquipmentReady = manasikEquipmentReady,
                pilgrimNote = pilgrimNote
            )
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(
                        isUmrahBusy = false,
                        umrahFeedback = "Data dokumen, paspor & syarat keberangkatan berhasil diperbarui."
                    )
                } else {
                    state.copy(
                        isUmrahBusy = false,
                        umrahError = res.exceptionOrNull()?.localizedMessage ?: "Gagal memperbarui dokumen."
                    )
                }
            }
        }
    }

    fun cancelUmrahBooking(bookingId: String, reason: String) {
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isUmrahBusy = true, umrahError = null, umrahFeedback = null) }
            val res = vm.syncRepo.pilgrimCancelUmrahBooking(bookingId, reason)
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isUmrahBusy = false, umrahFeedback = "Pemesanan paket umroh dibatalkan.")
                } else {
                    state.copy(
                        isUmrahBusy = false,
                        umrahError = res.exceptionOrNull()?.localizedMessage ?: "Gagal membatalkan pemesanan."
                    )
                }
            }
        }
    }

    fun adminSeedInitialUmrahPackages() {
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isUmrahBusy = true, umrahError = null, umrahFeedback = null) }
            val res = vm.syncRepo.adminSeedInitialUmrahPackages()
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isUmrahBusy = false, umrahFeedback = "4 paket umroh awal berhasil dimuat ke Firestore.")
                } else {
                    state.copy(
                        isUmrahBusy = false,
                        umrahError = res.exceptionOrNull()?.localizedMessage ?: "Gagal memuat paket umroh awal."
                    )
                }
            }
        }
    }

    fun adminSaveUmrahPackage(pkg: UmrahPackage, isNew: Boolean, onDone: () -> Unit = {}) {
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isUmrahBusy = true, umrahError = null, umrahFeedback = null) }
            val res = vm.syncRepo.adminSaveUmrahPackage(pkg, isNew)
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isUmrahBusy = false, umrahFeedback = "Paket ${pkg.title} tersimpan.")
                } else {
                    state.copy(
                        isUmrahBusy = false,
                        umrahError = res.exceptionOrNull()?.localizedMessage ?: "Gagal menyimpan paket umroh."
                    )
                }
            }
            if (res.isSuccess) onDone()
        }
    }

    fun adminDeleteUmrahPackage(packageId: String) {
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isUmrahBusy = true, umrahError = null, umrahFeedback = null) }
            val res = vm.syncRepo.adminDeleteUmrahPackage(packageId)
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(isUmrahBusy = false, umrahFeedback = "Paket umroh dihapus.")
                } else {
                    state.copy(
                        isUmrahBusy = false,
                        umrahError = res.exceptionOrNull()?.localizedMessage ?: "Gagal menghapus paket."
                    )
                }
            }
        }
    }

    fun adminUpdateUmrahBooking(booking: UmrahBooking, onDone: () -> Unit = {}) {
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isUmrahBusy = true, umrahError = null, umrahFeedback = null) }
            val res = vm.syncRepo.adminUpdateUmrahBooking(booking)
            vm._uiState.update { state ->
                if (res.isSuccess) {
                    state.copy(
                        isUmrahBusy = false,
                        umrahFeedback = "Booking ${booking.bookingCode} (${booking.pilgrimName}) diperbarui."
                    )
                } else {
                    state.copy(
                        isUmrahBusy = false,
                        umrahError = res.exceptionOrNull()?.localizedMessage ?: "Gagal memperbarui booking umroh."
                    )
                }
            }
            if (res.isSuccess) onDone()
        }
    }
}
