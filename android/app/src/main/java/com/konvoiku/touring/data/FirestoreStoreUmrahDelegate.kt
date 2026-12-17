package com.konvoiku.touring.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.konvoiku.touring.model.StoreCategory
import com.konvoiku.touring.model.StoreDiscount
import com.konvoiku.touring.model.StoreDiscountType
import com.konvoiku.touring.model.StoreOrder
import com.konvoiku.touring.model.StoreOrderItem
import com.konvoiku.touring.model.StoreOrderStatus
import com.konvoiku.touring.model.StoreProduct
import com.konvoiku.touring.model.StoreProductType
import com.konvoiku.touring.model.StoreSettings
import com.konvoiku.touring.model.StoreStarterCatalog
import com.konvoiku.touring.model.UmrahBooking
import com.konvoiku.touring.model.UmrahBookingStatus
import com.konvoiku.touring.model.UmrahDocItemStatus
import com.konvoiku.touring.model.UmrahInstallmentPlanType
import com.konvoiku.touring.model.UmrahPackage
import com.konvoiku.touring.model.UmrahPackageType
import com.konvoiku.touring.model.UmrahPaymentStatus
import com.konvoiku.touring.model.UmrahRoomType
import com.konvoiku.touring.model.UmrahStarterCatalog
import com.konvoiku.touring.model.UmrahTicketStatus
import com.konvoiku.touring.model.UmrahVisaStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

internal class FirestoreStoreUmrahDelegate(
    private val repo: FirestoreConvoyRepository
) {

    // ==================== TOKO SAFAR & KUOTA ROAMING ====================

    fun subscribeToStoreProducts(
        onUpdate: (List<StoreProduct>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = repo.getFirestore() ?: run {
            onUpdate(emptyList())
            return {}
        }
        if (repo.currentUid() == null) {
            onUpdate(emptyList())
            return {}
        }
        val reg = db.collection("store_products")
            .limit(60)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError(err.localizedMessage ?: "Gagal memuat produk toko.")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val items = snap.documents.mapNotNull { doc ->
                    runCatching {
                        val rawVariants = (doc.get("variantOptions") as? List<*>)
                            ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
                            ?.take(12)
                            .orEmpty()
                        StoreProduct(
                            id = doc.getString("id") ?: doc.id,
                            sku = doc.getString("sku") ?: doc.id.uppercase(Locale.ROOT),
                            title = doc.getString("title") ?: "Produk Safar",
                            subtitle = doc.getString("subtitle").orEmpty(),
                            description = doc.getString("description").orEmpty(),
                            category = StoreCategory.fromId(doc.getString("category")),
                            productType = StoreProductType.fromId(doc.getString("productType")),
                            priceIdr = (doc.getLong("priceIdr") ?: 0L).coerceAtLeast(0L),
                            compareAtPriceIdr = (doc.getLong("compareAtPriceIdr") ?: 0L).coerceAtLeast(0L),
                            discountPercent = (doc.getLong("discountPercent") ?: 0L).toInt().coerceIn(0, 95),
                            stock = (doc.getLong("stock") ?: 0L).toInt().coerceAtLeast(0),
                            weightGrams = (doc.getLong("weightGrams") ?: 0L).toInt().coerceAtLeast(0),
                            imageKey = doc.getString("imageKey") ?: "ihram",
                            imageUrl = doc.getString("imageUrl").orEmpty(),
                            countryCode = doc.getString("countryCode").orEmpty(),
                            countryName = doc.getString("countryName").orEmpty(),
                            quotaLabel = doc.getString("quotaLabel").orEmpty(),
                            validityDays = (doc.getLong("validityDays") ?: 0L).toInt().coerceAtLeast(0),
                            operatorNames = doc.getString("operatorNames").orEmpty(),
                            roamingType = doc.getString("roamingType").orEmpty(),
                            variantOptions = rawVariants,
                            isFeatured = doc.getBoolean("isFeatured") ?: false,
                            active = doc.getBoolean("active") ?: true,
                            updatedAtMs = doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                        )
                    }.getOrNull()
                }.sortedWith(compareByDescending<StoreProduct> { it.isFeatured }.thenByDescending { it.updatedAtMs })
                onUpdate(items)
            }
        return { reg.remove() }
    }

    fun subscribeToStoreDiscounts(
        onUpdate: (List<StoreDiscount>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = repo.getFirestore() ?: run {
            onUpdate(emptyList())
            return {}
        }
        if (repo.currentUid() == null) {
            onUpdate(emptyList())
            return {}
        }
        val reg = db.collection("store_discounts")
            .limit(40)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError(err.localizedMessage ?: "Gagal memuat kode promo.")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val items = snap.documents.mapNotNull { doc ->
                    runCatching {
                        val cleanCode = (doc.getString("code") ?: doc.id).trim().uppercase(Locale.ROOT)
                        StoreDiscount(
                            id = cleanCode,
                            code = cleanCode,
                            title = doc.getString("title") ?: "Promo Safar",
                            discountType = StoreDiscountType.fromId(doc.getString("discountType")),
                            discountValue = (doc.getLong("discountValue") ?: 1L).coerceAtLeast(1L),
                            minSubtotalIdr = (doc.getLong("minSubtotalIdr") ?: 0L).coerceAtLeast(0L),
                            maxDiscountIdr = (doc.getLong("maxDiscountIdr") ?: 0L).coerceAtLeast(0L),
                            appliesToCategory = doc.getString("appliesToCategory") ?: "ALL",
                            validUntilMs = (doc.getLong("validUntilMs") ?: 0L).coerceAtLeast(0L),
                            usageLimit = (doc.getLong("usageLimit") ?: 0L).toInt().coerceAtLeast(0),
                            active = doc.getBoolean("active") ?: true
                        )
                    }.getOrNull()
                }
                onUpdate(items)
            }
        return { reg.remove() }
    }

    fun subscribeToStoreSettings(
        onUpdate: (StoreSettings) -> Unit
    ): () -> Unit {
        val db = repo.getFirestore() ?: run {
            onUpdate(StoreSettings())
            return {}
        }
        if (repo.currentUid() == null) {
            onUpdate(StoreSettings())
            return {}
        }
        val reg = db.collection("store_settings").document("config")
            .addSnapshotListener { doc, _ ->
                if (doc == null || !doc.exists()) {
                    onUpdate(StoreSettings())
                    return@addSnapshotListener
                }
                val def = StoreSettings()
                onUpdate(
                    StoreSettings(
                        settingId = "config",
                        storeOpen = doc.getBoolean("storeOpen") ?: def.storeOpen,
                        storeHeadline = doc.getString("storeHeadline")?.takeIf { it.isNotBlank() } ?: def.storeHeadline,
                        whatsappContact = doc.getString("whatsappContact")?.takeIf { it.isNotBlank() } ?: def.whatsappContact,
                        paymentInstructions = doc.getString("paymentInstructions")?.takeIf { it.isNotBlank() } ?: def.paymentInstructions,
                        freeShippingThresholdIdr = (doc.getLong("freeShippingThresholdIdr") ?: def.freeShippingThresholdIdr).coerceAtLeast(0L),
                        jneRateIdr = (doc.getLong("jneRateIdr") ?: def.jneRateIdr).coerceAtLeast(0L),
                        jntRateIdr = (doc.getLong("jntRateIdr") ?: def.jntRateIdr).coerceAtLeast(0L),
                        sicepatRateIdr = (doc.getLong("sicepatRateIdr") ?: def.sicepatRateIdr).coerceAtLeast(0L),
                        haramainCargoRateIdr = (doc.getLong("haramainCargoRateIdr") ?: def.haramainCargoRateIdr).coerceAtLeast(0L),
                        roamingInstantFeeIdr = (doc.getLong("roamingInstantFeeIdr") ?: def.roamingInstantFeeIdr).coerceAtLeast(0L)
                    )
                )
            }
        return { reg.remove() }
    }

    private fun mapStoreOrder(doc: DocumentSnapshot): StoreOrder {
        val rawItems = (doc.get("items") as? List<*>) ?: emptyList<Any?>()
        val parsedItems = rawItems.mapNotNull { entry ->
            val map = entry as? Map<*, *> ?: return@mapNotNull null
            StoreOrderItem(
                productId = map["productId"]?.toString().orEmpty(),
                sku = map["sku"]?.toString().orEmpty(),
                title = map["title"]?.toString() ?: "Item Safar",
                category = StoreCategory.fromId(map["category"]?.toString()),
                productType = StoreProductType.fromId(map["productType"]?.toString()),
                selectedVariant = map["selectedVariant"]?.toString().orEmpty(),
                quantity = ((map["quantity"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
                unitPriceIdr = ((map["unitPriceIdr"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L),
                lineTotalIdr = ((map["lineTotalIdr"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L),
                countryName = map["countryName"]?.toString().orEmpty(),
                quotaLabel = map["quotaLabel"]?.toString().orEmpty(),
                validityDays = ((map["validityDays"] as? Number)?.toInt() ?: 0).coerceAtLeast(0)
            )
        }
        val ts = doc.getTimestamp("createdAt")
        val createdLabel = repo.formatOrderTimestamp(ts, "Baru saja")
        return StoreOrder(
            id = doc.getString("id") ?: doc.id,
            orderCode = doc.getString("orderCode") ?: doc.id.uppercase(Locale.ROOT),
            buyerUid = doc.getString("buyerUid").orEmpty(),
            buyerName = doc.getString("buyerName") ?: "Pembeli Safar",
            buyerEmail = doc.getString("buyerEmail").orEmpty(),
            buyerPhone = doc.getString("buyerPhone").orEmpty(),
            orderType = doc.getString("orderType") ?: "PHYSICAL",
            items = parsedItems,
            subtotalIdr = (doc.getLong("subtotalIdr") ?: 0L).coerceAtLeast(0L),
            discountCode = doc.getString("discountCode").orEmpty(),
            discountAmountIdr = (doc.getLong("discountAmountIdr") ?: 0L).coerceAtLeast(0L),
            shippingCostIdr = (doc.getLong("shippingCostIdr") ?: 0L).coerceAtLeast(0L),
            totalIdr = (doc.getLong("totalIdr") ?: 0L).coerceAtLeast(0L),
            shippingCourier = doc.getString("shippingCourier").orEmpty(),
            shippingAddress = doc.getString("shippingAddress").orEmpty(),
            trackingNumber = doc.getString("trackingNumber").orEmpty(),
            roamingTargetNumber = doc.getString("roamingTargetNumber").orEmpty(),
            roamingActivationCode = doc.getString("roamingActivationCode").orEmpty(),
            roamingActivationNote = doc.getString("roamingActivationNote").orEmpty(),
            paymentMethod = doc.getString("paymentMethod").orEmpty(),
            paymentProofNote = doc.getString("paymentProofNote").orEmpty(),
            buyerNote = doc.getString("buyerNote").orEmpty(),
            adminNotes = doc.getString("adminNotes").orEmpty(),
            orderStatus = StoreOrderStatus.fromId(doc.getString("orderStatus")),
            createdAtMs = ts?.toDate()?.time ?: 0L,
            createdAtLabel = createdLabel
        )
    }

    fun subscribeToMyStoreOrders(
        uid: String,
        onUpdate: (List<StoreOrder>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = repo.getFirestore() ?: run {
            onUpdate(emptyList())
            return {}
        }
        val cleanUid = uid.trim()
        if (cleanUid.isEmpty()) {
            onUpdate(emptyList())
            return {}
        }
        val reg = db.collection("store_orders")
            .whereEqualTo("buyerUid", cleanUid)
            .limit(40)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError(err.localizedMessage ?: "Gagal memuat pesanan saya.")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val orders = snap.documents
                    .mapNotNull { doc -> runCatching { mapStoreOrder(doc) }.getOrNull() }
                    .sortedByDescending { it.createdAtMs }
                onUpdate(orders)
            }
        return { reg.remove() }
    }

    fun subscribeToAdminStoreOrders(
        allowVerifiedStaff: Boolean = false,
        onUpdate: (List<StoreOrder>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = repo.getFirestore() ?: run {
            onUpdate(emptyList())
            return {}
        }
        val caller = repo.getAuth()?.currentUser
        val verifiedSession = caller != null &&
            !caller.isAnonymous &&
            !repo.isDeviceCloudGuestUser(caller) &&
            caller.isEmailVerified
        if (!repo.isVerifiedAdminSession() && !(allowVerifiedStaff && verifiedSession)) {
            onUpdate(emptyList())
            return {}
        }
        val reg = db.collection("store_orders")
            .limit(80)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError(err.localizedMessage ?: "Gagal memuat penjualan toko.")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val orders = snap.documents
                    .mapNotNull { doc -> runCatching { mapStoreOrder(doc) }.getOrNull() }
                    .sortedByDescending { it.createdAtMs }
                onUpdate(orders)
            }
        return { reg.remove() }
    }

    suspend fun createStoreOrder(
        buyerName: String,
        buyerEmail: String,
        buyerPhone: String,
        items: List<StoreOrderItem>,
        subtotalIdr: Long,
        discountCode: String,
        discountAmountIdr: Long,
        shippingCostIdr: Long,
        shippingCourier: String,
        shippingAddress: String,
        roamingTargetNumber: String,
        paymentMethod: String,
        buyerNote: String
    ): Result<StoreOrder> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val uid = repo.ensureSignedInUidResult().getOrThrow()
            require(items.isNotEmpty()) { "Keranjang belanja masih kosong." }
            val now = System.currentTimeMillis()
            val randHex = UUID.randomUUID().toString().replace("-", "").take(6).uppercase(Locale.ROOT)
            val orderId = "ord-$now-${randHex.lowercase(Locale.ROOT)}"
            val orderCode = "SFR-$randHex"

            val hasPhysical = items.any { it.productType == StoreProductType.PHYSICAL }
            val hasRoaming = items.any { it.productType == StoreProductType.DIGITAL_ROAMING }
            val orderType = when {
                hasPhysical && hasRoaming -> "MIXED"
                hasRoaming -> "ROAMING"
                else -> "PHYSICAL"
            }

            val safeSubtotal = subtotalIdr.coerceAtLeast(0L)
            val safeDiscount = discountAmountIdr.coerceIn(0L, safeSubtotal)
            val safeShipping = shippingCostIdr.coerceAtLeast(0L)
            val safeTotal = (safeSubtotal - safeDiscount + safeShipping).coerceAtLeast(0L)
            val clampedItems = items.take(20)
            val serializedItems = clampedItems.map { item ->
                hashMapOf<String, Any>(
                    "productId" to item.productId.take(128),
                    "sku" to item.sku.take(40),
                    "title" to item.title.take(120),
                    "category" to item.category.id,
                    "productType" to item.productType.id,
                    "selectedVariant" to item.selectedVariant.take(60),
                    "quantity" to item.quantity.coerceAtLeast(1),
                    "unitPriceIdr" to item.unitPriceIdr.coerceAtLeast(0L),
                    "lineTotalIdr" to item.lineTotalIdr.coerceAtLeast(0L),
                    "countryName" to item.countryName.take(60),
                    "quotaLabel" to item.quotaLabel.take(40),
                    "validityDays" to item.validityDays.coerceAtLeast(0)
                )
            }

            val payload = hashMapOf<String, Any>(
                "id" to orderId,
                "orderCode" to orderCode,
                "buyerUid" to uid,
                "buyerName" to (buyerName.trim().ifBlank { "Pembeli Safar" }).take(80),
                "buyerEmail" to buyerEmail.trim().take(160),
                "buyerPhone" to buyerPhone.trim().take(32),
                "orderType" to orderType,
                "items" to serializedItems,
                "subtotalIdr" to safeSubtotal,
                "discountCode" to discountCode.trim().uppercase(Locale.ROOT).take(32),
                "discountAmountIdr" to safeDiscount,
                "shippingCostIdr" to safeShipping,
                "totalIdr" to safeTotal,
                "shippingCourier" to shippingCourier.trim().take(60),
                "shippingAddress" to shippingAddress.trim().take(300),
                "trackingNumber" to "",
                "roamingTargetNumber" to roamingTargetNumber.trim().take(40),
                "roamingActivationCode" to "",
                "roamingActivationNote" to "",
                "paymentMethod" to paymentMethod.trim().take(60),
                "paymentProofNote" to "",
                "buyerNote" to buyerNote.trim().take(240),
                "adminNotes" to "",
                "orderStatus" to StoreOrderStatus.PENDING_PAYMENT.id,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            db.collection("store_orders").document(orderId).set(payload).await()

            StoreOrder(
                id = orderId,
                orderCode = orderCode,
                buyerUid = uid,
                buyerName = payload["buyerName"].toString(),
                buyerEmail = payload["buyerEmail"].toString(),
                buyerPhone = payload["buyerPhone"].toString(),
                orderType = orderType,
                items = clampedItems,
                subtotalIdr = safeSubtotal,
                discountCode = payload["discountCode"].toString(),
                discountAmountIdr = safeDiscount,
                shippingCostIdr = safeShipping,
                totalIdr = safeTotal,
                shippingCourier = payload["shippingCourier"].toString(),
                shippingAddress = payload["shippingAddress"].toString(),
                roamingTargetNumber = payload["roamingTargetNumber"].toString(),
                paymentMethod = payload["paymentMethod"].toString(),
                buyerNote = payload["buyerNote"].toString(),
                orderStatus = StoreOrderStatus.PENDING_PAYMENT,
                createdAtMs = now,
                createdAtLabel = "Baru saja"
            )
        }
    }

    suspend fun buyerSubmitStorePaymentProof(
        orderId: String,
        paymentMethod: String,
        paymentProofNote: String,
        buyerNote: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val updates = hashMapOf<String, Any>(
                "paymentMethod" to paymentMethod.trim().take(60),
                "paymentProofNote" to paymentProofNote.trim().take(240),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (buyerNote != null) {
                updates["buyerNote"] = buyerNote.trim().take(240)
            }
            db.collection("store_orders").document(orderId).update(updates).await()
            Unit
        }
    }

    suspend fun buyerCancelStoreOrder(orderId: String, reason: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val updates = hashMapOf<String, Any>(
                "orderStatus" to StoreOrderStatus.CANCELED.id,
                "buyerNote" to (reason.trim().ifBlank { "Dibatalkan oleh pembeli." }).take(240),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("store_orders").document(orderId).update(updates).await()
            Unit
        }
    }

    suspend fun buyerConfirmStoreOrderCompleted(orderId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val updates = hashMapOf<String, Any>(
                "orderStatus" to StoreOrderStatus.COMPLETED.id,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("store_orders").document(orderId).update(updates).await()
            Unit
        }
    }

    suspend fun adminSaveStoreProduct(product: StoreProduct, isNew: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val adminUid = repo.currentUid() ?: throw IllegalStateException("Akun admin belum login.")
            if (!repo.checkCallerHasTravelPermission("storeCatalog")) {
                throw IllegalStateException("Akses pengelolaan katalog toko tidak aktif untuk akun ini.")
            }
            val rawClean = product.id.trim().replace(Regex("[^a-zA-Z0-9_-]"), "")
            val cleanId = rawClean.ifBlank { "prod-${System.currentTimeMillis().toString(36)}" }.take(64)
            val resolvedType = if (product.category == StoreCategory.ROAMING && product.productType != StoreProductType.PHYSICAL) {
                StoreProductType.DIGITAL_ROAMING
            } else {
                product.productType
            }
            val payload = hashMapOf<String, Any>(
                "id" to cleanId,
                "sku" to (product.sku.trim().ifBlank { cleanId.uppercase(Locale.ROOT) }).take(40),
                "title" to (product.title.trim().ifBlank { "Produk Safar" }).take(120),
                "subtitle" to product.subtitle.trim().take(160),
                "description" to product.description.trim().take(1000),
                "category" to product.category.id,
                "productType" to resolvedType.id,
                "priceIdr" to product.priceIdr.coerceIn(0L, 100_000_000L),
                "compareAtPriceIdr" to product.compareAtPriceIdr.coerceIn(0L, 100_000_000L),
                "discountPercent" to product.discountPercent.coerceIn(0, 95),
                "stock" to product.stock.coerceIn(0, 100_000),
                "weightGrams" to product.weightGrams.coerceIn(0, 100_000),
                "imageKey" to (product.imageKey.trim().ifBlank { "ihram" }).take(64),
                "imageUrl" to product.imageUrl.trim().take(512),
                "countryCode" to product.countryCode.trim().uppercase(Locale.ROOT).take(8),
                "countryName" to product.countryName.trim().take(60),
                "quotaLabel" to product.quotaLabel.trim().take(40),
                "validityDays" to product.validityDays.coerceIn(0, 365),
                "operatorNames" to product.operatorNames.trim().take(80),
                "roamingType" to product.roamingType.trim().take(24),
                "variantOptions" to product.variantOptions.map { it.trim() }.filter { it.isNotEmpty() }.take(12),
                "isFeatured" to product.isFeatured,
                "active" to product.active,
                "updatedByUid" to adminUid.take(128),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (isNew) {
                payload["createdAt"] = FieldValue.serverTimestamp()
                db.collection("store_products").document(cleanId).set(payload).await()
            } else {
                db.collection("store_products").document(cleanId).update(payload).await()
            }
            Unit
        }
    }

    suspend fun adminDeleteStoreProduct(productId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            if (!repo.checkCallerHasTravelPermission("storeCatalog")) throw IllegalStateException("Akses ditolak.")
            db.collection("store_products").document(productId.trim()).delete().await()
            Unit
        }
    }

    suspend fun adminSaveStoreDiscount(discount: StoreDiscount, isNew: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val adminUid = repo.currentUid() ?: throw IllegalStateException("Akun admin belum login.")
            if (!repo.checkCallerHasTravelPermission("storeCatalog")) throw IllegalStateException("Akses ditolak.")
            val cleanCode = discount.code.trim().uppercase(Locale.ROOT).replace(Regex("[^A-Z0-9_-]"), "").take(32)
            require(cleanCode.length >= 3) { "Kode promo minimal 3 karakter (A-Z, 0-9, -, _)." }
            val maxVal = if (discount.discountType == StoreDiscountType.PERCENT) 95L else 50_000_000L
            val payload = hashMapOf<String, Any>(
                "id" to cleanCode,
                "code" to cleanCode,
                "title" to (discount.title.trim().ifBlank { "Promo $cleanCode" }).take(100),
                "discountType" to discount.discountType.id,
                "discountValue" to discount.discountValue.coerceIn(1L, maxVal),
                "minSubtotalIdr" to discount.minSubtotalIdr.coerceIn(0L, 100_000_000L),
                "maxDiscountIdr" to discount.maxDiscountIdr.coerceIn(0L, 50_000_000L),
                "appliesToCategory" to if (discount.appliesToCategory in listOf("ALL", "PERLENGKAPAN", "OLEH_OLEH", "ROAMING")) discount.appliesToCategory else "ALL",
                "validUntilMs" to discount.validUntilMs.coerceAtLeast(0L),
                "usageLimit" to discount.usageLimit.coerceIn(0, 1_000_000),
                "active" to discount.active,
                "updatedByUid" to adminUid.take(128),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (isNew) {
                payload["createdAt"] = FieldValue.serverTimestamp()
                db.collection("store_discounts").document(cleanCode).set(payload).await()
            } else {
                db.collection("store_discounts").document(cleanCode).update(payload).await()
            }
            Unit
        }
    }

    suspend fun adminDeleteStoreDiscount(code: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            if (!repo.checkCallerHasTravelPermission("storeCatalog")) throw IllegalStateException("Akses ditolak.")
            val cleanCode = code.trim().uppercase(Locale.ROOT)
            db.collection("store_discounts").document(cleanCode).delete().await()
            Unit
        }
    }

    suspend fun adminSaveStoreSettings(settings: StoreSettings): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val adminUid = repo.currentUid() ?: throw IllegalStateException("Akun admin belum login.")
            if (!repo.checkCallerHasTravelPermission("storeCatalog")) throw IllegalStateException("Akses ditolak.")
            val payload = hashMapOf<String, Any>(
                "settingId" to "config",
                "storeOpen" to settings.storeOpen,
                "storeHeadline" to settings.storeHeadline.trim().take(160),
                "whatsappContact" to settings.whatsappContact.trim().take(40),
                "paymentInstructions" to settings.paymentInstructions.trim().take(400),
                "freeShippingThresholdIdr" to settings.freeShippingThresholdIdr.coerceIn(0L, 50_000_000L),
                "jneRateIdr" to settings.jneRateIdr.coerceIn(0L, 5_000_000L),
                "jntRateIdr" to settings.jntRateIdr.coerceIn(0L, 5_000_000L),
                "sicepatRateIdr" to settings.sicepatRateIdr.coerceIn(0L, 5_000_000L),
                "haramainCargoRateIdr" to settings.haramainCargoRateIdr.coerceIn(0L, 10_000_000L),
                "roamingInstantFeeIdr" to settings.roamingInstantFeeIdr.coerceIn(0L, 1_000_000L),
                "updatedByUid" to adminUid.take(128),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("store_settings").document("config").set(payload).await()
            Unit
        }
    }

    suspend fun adminUpdateStoreOrderFulfillment(
        orderId: String,
        orderStatus: StoreOrderStatus,
        shippingCourier: String?,
        trackingNumber: String?,
        roamingActivationCode: String?,
        roamingActivationNote: String?,
        adminNotes: String?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            if (!repo.checkCallerHasTravelPermission("storeOrders")) throw IllegalStateException("Akses pengelolaan pesanan toko ditolak.")
            val updates = hashMapOf<String, Any>(
                "orderStatus" to orderStatus.id,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (shippingCourier != null) updates["shippingCourier"] = shippingCourier.trim().take(60)
            if (trackingNumber != null) updates["trackingNumber"] = trackingNumber.trim().take(64)
            if (roamingActivationCode != null) updates["roamingActivationCode"] = roamingActivationCode.trim().take(240)
            if (roamingActivationNote != null) updates["roamingActivationNote"] = roamingActivationNote.trim().take(300)
            if (adminNotes != null) updates["adminNotes"] = adminNotes.trim().take(300)
            db.collection("store_orders").document(orderId).update(updates).await()
            Unit
        }
    }

    suspend fun adminSeedInitialStoreCatalog(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val adminUid = repo.currentUid() ?: throw IllegalStateException("Akun admin belum login.")
            if (!repo.checkCallerHasTravelPermission("storeCatalog")) throw IllegalStateException("Akses ditolak.")
            val batch = db.batch()
            StoreStarterCatalog.starterProducts().forEach { p ->
                val pPayload = hashMapOf<String, Any>(
                    "id" to p.id,
                    "sku" to p.sku,
                    "title" to p.title,
                    "subtitle" to p.subtitle,
                    "description" to p.description,
                    "category" to p.category.id,
                    "productType" to p.productType.id,
                    "priceIdr" to p.priceIdr,
                    "compareAtPriceIdr" to p.compareAtPriceIdr,
                    "discountPercent" to p.discountPercent,
                    "stock" to p.stock,
                    "weightGrams" to p.weightGrams,
                    "imageKey" to p.imageKey,
                    "imageUrl" to p.imageUrl,
                    "countryCode" to p.countryCode,
                    "countryName" to p.countryName,
                    "quotaLabel" to p.quotaLabel,
                    "validityDays" to p.validityDays,
                    "operatorNames" to p.operatorNames,
                    "roamingType" to p.roamingType,
                    "variantOptions" to p.variantOptions,
                    "isFeatured" to p.isFeatured,
                    "active" to p.active,
                    "updatedByUid" to adminUid.take(128),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                batch.set(db.collection("store_products").document(p.id), pPayload)
            }
            StoreStarterCatalog.starterDiscounts().forEach { d ->
                val dPayload = hashMapOf<String, Any>(
                    "id" to d.id,
                    "code" to d.code,
                    "title" to d.title,
                    "discountType" to d.discountType.id,
                    "discountValue" to d.discountValue,
                    "minSubtotalIdr" to d.minSubtotalIdr,
                    "maxDiscountIdr" to d.maxDiscountIdr,
                    "appliesToCategory" to d.appliesToCategory,
                    "validUntilMs" to d.validUntilMs,
                    "usageLimit" to d.usageLimit,
                    "active" to d.active,
                    "updatedByUid" to adminUid.take(128),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                batch.set(db.collection("store_discounts").document(d.id), dPayload)
            }
            val defSettings = StoreSettings()
            batch.set(
                db.collection("store_settings").document("config"),
                hashMapOf<String, Any>(
                    "settingId" to "config",
                    "storeOpen" to defSettings.storeOpen,
                    "storeHeadline" to defSettings.storeHeadline,
                    "whatsappContact" to defSettings.whatsappContact,
                    "paymentInstructions" to defSettings.paymentInstructions,
                    "freeShippingThresholdIdr" to defSettings.freeShippingThresholdIdr,
                    "jneRateIdr" to defSettings.jneRateIdr,
                    "jntRateIdr" to defSettings.jntRateIdr,
                    "sicepatRateIdr" to defSettings.sicepatRateIdr,
                    "haramainCargoRateIdr" to defSettings.haramainCargoRateIdr,
                    "roamingInstantFeeIdr" to defSettings.roamingInstantFeeIdr,
                    "updatedByUid" to adminUid.take(128),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Unit
        }
    }

    // ==================== PEMESANAN PAKET & KESIAPAN UMROH ====================

    private fun mapUmrahPackage(doc: DocumentSnapshot): UmrahPackage {
        val rawHighlights = (doc.get("highlights") as? List<*>)
            ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
            ?.take(8)
            .orEmpty()
        return UmrahPackage(
            id = doc.getString("id") ?: doc.id,
            code = doc.getString("code") ?: doc.id.uppercase(Locale.ROOT),
            title = doc.getString("title") ?: "Paket Umroh",
            packageType = UmrahPackageType.fromId(doc.getString("packageType")),
            durationDays = (doc.getLong("durationDays") ?: 9L).toInt().coerceIn(1, 60),
            airlineName = doc.getString("airlineName") ?: "Saudia Airlines",
            departureCity = doc.getString("departureCity") ?: "Jakarta (CGK)",
            departureAirport = doc.getString("departureAirport").orEmpty(),
            departureDateLabel = doc.getString("departureDateLabel").orEmpty(),
            returnDateLabel = doc.getString("returnDateLabel").orEmpty(),
            gatheringTimeLabel = doc.getString("gatheringTimeLabel").orEmpty(),
            kloterCode = doc.getString("kloterCode").orEmpty(),
            linkedRoomId = doc.getString("linkedRoomId").orEmpty(),
            hotelMakkah = doc.getString("hotelMakkah").orEmpty(),
            hotelMadinah = doc.getString("hotelMadinah").orEmpty(),
            mutawwifName = doc.getString("mutawwifName").orEmpty(),
            priceQuadIdr = (doc.getLong("priceQuadIdr") ?: 0L).coerceAtLeast(0L),
            priceTripleIdr = (doc.getLong("priceTripleIdr") ?: 0L).coerceAtLeast(0L),
            priceDoubleIdr = (doc.getLong("priceDoubleIdr") ?: 0L).coerceAtLeast(0L),
            minDpIdr = (doc.getLong("minDpIdr") ?: 0L).coerceAtLeast(0L),
            installmentMonthsMax = (doc.getLong("installmentMonthsMax") ?: 6L).toInt().coerceIn(0, 36),
            quotaTotal = (doc.getLong("quotaTotal") ?: 40L).toInt().coerceAtLeast(0),
            quotaRemaining = (doc.getLong("quotaRemaining") ?: 0L).toInt().coerceAtLeast(0),
            highlights = rawHighlights,
            isFeatured = doc.getBoolean("isFeatured") ?: false,
            active = doc.getBoolean("active") ?: true
        )
    }

    private fun mapUmrahBooking(doc: DocumentSnapshot): UmrahBooking {
        val total = (doc.getLong("totalPriceIdr") ?: 0L).coerceAtLeast(0L)
        val paid = (doc.getLong("paidAmountIdr") ?: 0L).coerceAtLeast(0L)
        val remaining = (doc.getLong("remainingAmountIdr") ?: (total - paid).coerceAtLeast(0L)).coerceAtLeast(0L)
        val ts = doc.getTimestamp("createdAt")
        return UmrahBooking(
            id = doc.getString("id") ?: doc.id,
            bookingCode = doc.getString("bookingCode") ?: doc.id,
            pilgrimUid = doc.getString("pilgrimUid").orEmpty(),
            pilgrimName = doc.getString("pilgrimName") ?: "Jamaah Umroh",
            pilgrimEmail = doc.getString("pilgrimEmail").orEmpty(),
            pilgrimPhone = doc.getString("pilgrimPhone").orEmpty(),
            packageId = doc.getString("packageId").orEmpty(),
            packageCode = doc.getString("packageCode").orEmpty(),
            packageTitle = doc.getString("packageTitle") ?: "Paket Umroh",
            packageType = UmrahPackageType.fromId(doc.getString("packageType")),
            roomType = UmrahRoomType.fromId(doc.getString("roomType")),
            paxCount = (doc.getLong("paxCount") ?: 1L).toInt().coerceIn(1, 12),
            totalPriceIdr = total,
            dpAmountIdr = (doc.getLong("dpAmountIdr") ?: 0L).coerceAtLeast(0L),
            paidAmountIdr = paid,
            remainingAmountIdr = remaining,
            installmentPlanType = UmrahInstallmentPlanType.fromId(doc.getString("installmentPlanType")),
            installmentTargetCount = (doc.getLong("installmentTargetCount") ?: 1L).toInt().coerceIn(1, 36),
            paidInstallmentCount = (doc.getLong("paidInstallmentCount") ?: 0L).toInt().coerceIn(0, 36),
            nextDueDateLabel = doc.getString("nextDueDateLabel").orEmpty(),
            paymentStatus = UmrahPaymentStatus.fromId(doc.getString("paymentStatus")),
            paymentMethod = doc.getString("paymentMethod").orEmpty(),
            reportedPaymentAmountIdr = (doc.getLong("reportedPaymentAmountIdr") ?: 0L).coerceAtLeast(0L),
            paymentProofNote = doc.getString("paymentProofNote").orEmpty(),
            paymentVerifiedNote = doc.getString("paymentVerifiedNote").orEmpty(),
            bookingStatus = UmrahBookingStatus.fromId(doc.getString("bookingStatus")),
            passportStatus = UmrahDocItemStatus.fromId(doc.getString("passportStatus")),
            passportNumber = doc.getString("passportNumber").orEmpty(),
            passportExpiryLabel = doc.getString("passportExpiryLabel").orEmpty(),
            visaStatus = UmrahVisaStatus.fromId(doc.getString("visaStatus")),
            visaNumber = doc.getString("visaNumber").orEmpty(),
            vaccineStatus = UmrahDocItemStatus.fromId(doc.getString("vaccineStatus")),
            vaccineTypeNote = doc.getString("vaccineTypeNote").orEmpty(),
            ktpKkStatus = UmrahDocItemStatus.fromId(doc.getString("ktpKkStatus")),
            photoStatus = UmrahDocItemStatus.fromId(doc.getString("photoStatus")),
            manasikEquipmentReady = doc.getBoolean("manasikEquipmentReady") ?: false,
            documentAdminNote = doc.getString("documentAdminNote").orEmpty(),
            kloterCode = doc.getString("kloterCode").orEmpty(),
            linkedRoomId = doc.getString("linkedRoomId").orEmpty(),
            departureDateLabel = doc.getString("departureDateLabel").orEmpty(),
            returnDateLabel = doc.getString("returnDateLabel").orEmpty(),
            departureAirport = doc.getString("departureAirport").orEmpty(),
            gatheringTimeLabel = doc.getString("gatheringTimeLabel").orEmpty(),
            hotelMakkah = doc.getString("hotelMakkah").orEmpty(),
            hotelMadinah = doc.getString("hotelMadinah").orEmpty(),
            mutawwifName = doc.getString("mutawwifName").orEmpty(),
            ticketStatus = UmrahTicketStatus.fromId(doc.getString("ticketStatus")),
            airlineName = doc.getString("airlineName").orEmpty(),
            bookingPnrCode = doc.getString("bookingPnrCode").orEmpty(),
            flightNumberOut = doc.getString("flightNumberOut").orEmpty(),
            flightNumberReturn = doc.getString("flightNumberReturn").orEmpty(),
            ticketNumber = doc.getString("ticketNumber").orEmpty(),
            seatNumber = doc.getString("seatNumber").orEmpty(),
            pilgrimNote = doc.getString("pilgrimNote").orEmpty(),
            adminNotes = doc.getString("adminNotes").orEmpty(),
            createdAtMs = ts?.toDate()?.time ?: 0L,
            createdAtLabel = repo.formatOrderTimestamp(ts, "Baru saja")
        )
    }

    fun subscribeToUmrahPackages(
        onUpdate: (List<UmrahPackage>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = repo.getFirestore() ?: run {
            onUpdate(emptyList())
            return {}
        }
        if (repo.currentUid() == null) {
            onUpdate(emptyList())
            return {}
        }
        val reg = db.collection("umrah_packages")
            .limit(40)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError(err.localizedMessage ?: "Gagal memuat paket umroh.")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val items = snap.documents
                    .mapNotNull { doc -> runCatching { mapUmrahPackage(doc) }.getOrNull() }
                    .sortedByDescending { it.isFeatured }
                onUpdate(items)
            }
        return { reg.remove() }
    }

    fun subscribeToMyUmrahBookings(
        uid: String,
        onUpdate: (List<UmrahBooking>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = repo.getFirestore() ?: run {
            onUpdate(emptyList())
            return {}
        }
        val cleanUid = uid.trim()
        if (cleanUid.isEmpty()) {
            onUpdate(emptyList())
            return {}
        }
        val reg = db.collection("umrah_bookings")
            .whereEqualTo("pilgrimUid", cleanUid)
            .limit(20)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError(err.localizedMessage ?: "Gagal memuat pemesanan umroh.")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val items = snap.documents
                    .mapNotNull { doc -> runCatching { mapUmrahBooking(doc) }.getOrNull() }
                    .sortedByDescending { it.createdAtMs }
                onUpdate(items)
            }
        return { reg.remove() }
    }

    fun subscribeToAllUmrahBookings(
        allowVerifiedStaff: Boolean = false,
        onUpdate: (List<UmrahBooking>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val db = repo.getFirestore() ?: run {
            onUpdate(emptyList())
            return {}
        }
        val caller = repo.getAuth()?.currentUser
        val verifiedSession = caller != null &&
            !caller.isAnonymous &&
            !repo.isDeviceCloudGuestUser(caller) &&
            caller.isEmailVerified
        if (!repo.isVerifiedAdminSession() && !(allowVerifiedStaff && verifiedSession)) {
            onUpdate(emptyList())
            return {}
        }
        val reg = db.collection("umrah_bookings")
            .limit(100)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError(err.localizedMessage ?: "Gagal memuat daftar pemesanan jamaah.")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val items = snap.documents
                    .mapNotNull { doc -> runCatching { mapUmrahBooking(doc) }.getOrNull() }
                    .sortedByDescending { it.createdAtMs }
                onUpdate(items)
            }
        return { reg.remove() }
    }

    suspend fun createUmrahBooking(
        pilgrimName: String,
        pilgrimEmail: String,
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
        pilgrimNote: String
    ): Result<UmrahBooking> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val uid = repo.ensureSignedInUidResult().getOrThrow()
            val now = System.currentTimeMillis()
            val randHex = UUID.randomUUID().toString().replace("-", "").take(6).uppercase(Locale.ROOT)
            val bookingId = "ubk-$now-${randHex.lowercase(Locale.ROOT)}"
            val bookingCode = "BK-$randHex"

            val safePax = paxCount.coerceIn(1, 12)
            val unitPrice = UmrahStarterCatalog.resolvePackageUnitPrice(selectedPackage, roomType)
            val totalPriceIdr = (unitPrice * safePax).coerceAtLeast(0L)
            val dpAmountIdr = if (installmentPlanType == UmrahInstallmentPlanType.FULL) {
                totalPriceIdr
            } else {
                (selectedPackage.minDpIdr * safePax).coerceIn(0L, totalPriceIdr)
            }
            val safeTargetCount = if (installmentPlanType == UmrahInstallmentPlanType.FULL) {
                1
            } else {
                installmentTargetCount.coerceIn(2, 36)
            }
            val cleanPassportNum = passportNumber.trim().take(32)
            val cleanVaccineNote = vaccineTypeNote.trim().take(80)
            val passportStatus = if (cleanPassportNum.isNotEmpty()) UmrahDocItemStatus.SUBMITTED else UmrahDocItemStatus.MISSING
            val vaccineStatus = if (cleanVaccineNote.isNotEmpty()) UmrahDocItemStatus.SUBMITTED else UmrahDocItemStatus.MISSING
            val nextDue = if (installmentPlanType == UmrahInstallmentPlanType.DP_CICILAN) "Menunggu Verifikasi DP" else "Menunggu Pelunasan"

            val cleanProofNote = paymentProofNote.trim().take(240)
            val hasInitialProof = cleanProofNote.length >= 3
            val safeReportedAmount = if (hasInitialProof) {
                reportedPaymentAmountIdr.takeIf { it > 0L } ?: dpAmountIdr.takeIf { it > 0L } ?: totalPriceIdr
            } else {
                0L
            }.coerceAtLeast(0L)
            val initialPaymentStatus = if (hasInitialProof && safeReportedAmount > 0L) {
                UmrahPaymentStatus.PENDING_VERIFICATION
            } else {
                UmrahPaymentStatus.UNPAID
            }

            val payload = hashMapOf<String, Any>(
                "id" to bookingId,
                "bookingCode" to bookingCode,
                "pilgrimUid" to uid,
                "pilgrimName" to (pilgrimName.trim().ifBlank { "Jamaah Umroh" }).take(80),
                "pilgrimEmail" to pilgrimEmail.trim().take(160),
                "pilgrimPhone" to pilgrimPhone.trim().take(32),
                "packageId" to selectedPackage.id.take(64),
                "packageCode" to selectedPackage.code.take(32),
                "packageTitle" to selectedPackage.title.take(120),
                "packageType" to selectedPackage.packageType.id,
                "roomType" to roomType.id,
                "paxCount" to safePax,
                "totalPriceIdr" to totalPriceIdr,
                "dpAmountIdr" to dpAmountIdr,
                "paidAmountIdr" to 0L,
                "remainingAmountIdr" to totalPriceIdr,
                "installmentPlanType" to installmentPlanType.id,
                "installmentTargetCount" to safeTargetCount,
                "paidInstallmentCount" to 0,
                "nextDueDateLabel" to nextDue,
                "paymentStatus" to initialPaymentStatus.id,
                "paymentMethod" to paymentMethod.trim().take(60),
                "reportedPaymentAmountIdr" to safeReportedAmount,
                "paymentProofNote" to cleanProofNote,
                "paymentVerifiedNote" to "",
                "bookingStatus" to UmrahBookingStatus.BOOKED.id,
                "passportStatus" to passportStatus.id,
                "passportNumber" to cleanPassportNum,
                "passportExpiryLabel" to passportExpiryLabel.trim().take(32),
                "visaStatus" to UmrahVisaStatus.NOT_APPLIED.id,
                "visaNumber" to "",
                "vaccineStatus" to vaccineStatus.id,
                "vaccineTypeNote" to cleanVaccineNote,
                "ktpKkStatus" to UmrahDocItemStatus.MISSING.id,
                "photoStatus" to UmrahDocItemStatus.MISSING.id,
                "manasikEquipmentReady" to false,
                "documentAdminNote" to "",
                "kloterCode" to selectedPackage.kloterCode.take(32),
                "linkedRoomId" to selectedPackage.linkedRoomId.take(32),
                "departureDateLabel" to selectedPackage.departureDateLabel.take(40),
                "returnDateLabel" to selectedPackage.returnDateLabel.take(40),
                "departureAirport" to selectedPackage.departureAirport.take(120),
                "gatheringTimeLabel" to selectedPackage.gatheringTimeLabel.take(80),
                "hotelMakkah" to selectedPackage.hotelMakkah.take(120),
                "hotelMadinah" to selectedPackage.hotelMadinah.take(120),
                "mutawwifName" to selectedPackage.mutawwifName.take(80),
                "ticketStatus" to UmrahTicketStatus.NOT_ISSUED.id,
                "airlineName" to selectedPackage.airlineName.take(80),
                "bookingPnrCode" to "",
                "flightNumberOut" to "",
                "flightNumberReturn" to "",
                "ticketNumber" to "",
                "seatNumber" to "",
                "pilgrimNote" to pilgrimNote.trim().take(240),
                "adminNotes" to "",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("umrah_bookings").document(bookingId).set(payload).await()

            UmrahBooking(
                id = bookingId,
                bookingCode = bookingCode,
                pilgrimUid = uid,
                pilgrimName = payload["pilgrimName"].toString(),
                pilgrimEmail = payload["pilgrimEmail"].toString(),
                pilgrimPhone = payload["pilgrimPhone"].toString(),
                packageId = selectedPackage.id,
                packageCode = selectedPackage.code,
                packageTitle = selectedPackage.title,
                packageType = selectedPackage.packageType,
                roomType = roomType,
                paxCount = safePax,
                totalPriceIdr = totalPriceIdr,
                dpAmountIdr = dpAmountIdr,
                paidAmountIdr = 0L,
                remainingAmountIdr = totalPriceIdr,
                installmentPlanType = installmentPlanType,
                installmentTargetCount = safeTargetCount,
                paidInstallmentCount = 0,
                nextDueDateLabel = nextDue,
                paymentStatus = initialPaymentStatus,
                paymentMethod = payload["paymentMethod"].toString(),
                reportedPaymentAmountIdr = safeReportedAmount,
                paymentProofNote = cleanProofNote,
                bookingStatus = UmrahBookingStatus.BOOKED,
                passportStatus = passportStatus,
                passportNumber = cleanPassportNum,
                passportExpiryLabel = payload["passportExpiryLabel"].toString(),
                visaStatus = UmrahVisaStatus.NOT_APPLIED,
                vaccineStatus = vaccineStatus,
                vaccineTypeNote = cleanVaccineNote,
                ktpKkStatus = UmrahDocItemStatus.MISSING,
                photoStatus = UmrahDocItemStatus.MISSING,
                manasikEquipmentReady = false,
                kloterCode = selectedPackage.kloterCode,
                linkedRoomId = selectedPackage.linkedRoomId,
                departureDateLabel = selectedPackage.departureDateLabel,
                returnDateLabel = selectedPackage.returnDateLabel,
                departureAirport = selectedPackage.departureAirport,
                gatheringTimeLabel = selectedPackage.gatheringTimeLabel,
                hotelMakkah = selectedPackage.hotelMakkah,
                hotelMadinah = selectedPackage.hotelMadinah,
                mutawwifName = selectedPackage.mutawwifName,
                ticketStatus = UmrahTicketStatus.NOT_ISSUED,
                airlineName = selectedPackage.airlineName,
                pilgrimNote = payload["pilgrimNote"].toString(),
                createdAtMs = now,
                createdAtLabel = "Baru saja"
            )
        }
    }

    suspend fun pilgrimSubmitUmrahPaymentConfirmation(
        bookingId: String,
        paymentMethod: String,
        reportedAmountIdr: Long,
        paymentProofNote: String,
        pilgrimNote: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val cleanProof = paymentProofNote.trim().take(240)
            val safeAmount = reportedAmountIdr.coerceAtLeast(0L)
            if (safeAmount <= 0L) {
                throw IllegalArgumentException("Nominal pembayaran harus lebih dari Rp 0.")
            }
            if (cleanProof.length < 3) {
                throw IllegalArgumentException("Isi nama pengirim atau referensi bukti transfer minimal 3 karakter.")
            }
            val updates = hashMapOf<String, Any>(
                "paymentMethod" to paymentMethod.trim().take(60),
                "reportedPaymentAmountIdr" to safeAmount,
                "paymentProofNote" to cleanProof,
                "paymentStatus" to UmrahPaymentStatus.PENDING_VERIFICATION.id,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (pilgrimNote != null) {
                updates["pilgrimNote"] = pilgrimNote.trim().take(240)
            }
            db.collection("umrah_bookings").document(bookingId).update(updates).await()
            Unit
        }
    }

    suspend fun pilgrimUpdateUmrahDocuments(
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
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            db.collection("umrah_bookings").document(bookingId).update(
                hashMapOf<String, Any>(
                    "pilgrimPhone" to pilgrimPhone.trim().take(32),
                    "passportStatus" to passportStatus.id,
                    "passportNumber" to passportNumber.trim().take(32),
                    "passportExpiryLabel" to passportExpiryLabel.trim().take(32),
                    "vaccineStatus" to vaccineStatus.id,
                    "vaccineTypeNote" to vaccineTypeNote.trim().take(80),
                    "ktpKkStatus" to ktpKkStatus.id,
                    "photoStatus" to photoStatus.id,
                    "manasikEquipmentReady" to manasikEquipmentReady,
                    "pilgrimNote" to pilgrimNote.trim().take(240),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Unit
        }
    }

    suspend fun pilgrimCancelUmrahBooking(bookingId: String, reason: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            db.collection("umrah_bookings").document(bookingId).update(
                hashMapOf<String, Any>(
                    "bookingStatus" to UmrahBookingStatus.CANCELED.id,
                    "paymentStatus" to UmrahPaymentStatus.CANCELED.id,
                    "pilgrimNote" to (reason.trim().ifBlank { "Dibatalkan oleh jamaah." }).take(240),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Unit
        }
    }

    suspend fun adminSeedInitialUmrahPackages(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val adminUid = repo.currentUid() ?: throw IllegalStateException("Akun admin belum login.")
            if (!repo.checkCallerHasTravelPermission("umrahPackages")) throw IllegalStateException("Akses ditolak.")
            val batch = db.batch()
            UmrahStarterCatalog.starterPackages().forEach { pkg ->
                val payload = hashMapOf<String, Any>(
                    "id" to pkg.id,
                    "code" to pkg.code,
                    "title" to pkg.title,
                    "packageType" to pkg.packageType.id,
                    "durationDays" to pkg.durationDays,
                    "airlineName" to pkg.airlineName,
                    "departureCity" to pkg.departureCity,
                    "departureAirport" to pkg.departureAirport,
                    "departureDateLabel" to pkg.departureDateLabel,
                    "returnDateLabel" to pkg.returnDateLabel,
                    "gatheringTimeLabel" to pkg.gatheringTimeLabel,
                    "kloterCode" to pkg.kloterCode,
                    "linkedRoomId" to pkg.linkedRoomId,
                    "hotelMakkah" to pkg.hotelMakkah,
                    "hotelMadinah" to pkg.hotelMadinah,
                    "mutawwifName" to pkg.mutawwifName,
                    "priceQuadIdr" to pkg.priceQuadIdr,
                    "priceTripleIdr" to pkg.priceTripleIdr,
                    "priceDoubleIdr" to pkg.priceDoubleIdr,
                    "minDpIdr" to pkg.minDpIdr,
                    "installmentMonthsMax" to pkg.installmentMonthsMax,
                    "quotaTotal" to pkg.quotaTotal,
                    "quotaRemaining" to pkg.quotaRemaining,
                    "highlights" to pkg.highlights,
                    "isFeatured" to pkg.isFeatured,
                    "active" to pkg.active,
                    "updatedByUid" to adminUid.take(128),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                batch.set(db.collection("umrah_packages").document(pkg.id), payload)
            }
            batch.commit().await()
            Unit
        }
    }

    suspend fun adminSaveUmrahPackage(pkg: UmrahPackage, isNew: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            val adminUid = repo.currentUid() ?: throw IllegalStateException("Akun admin belum login.")
            if (!repo.checkCallerHasTravelPermission("umrahPackages")) throw IllegalStateException("Akses ditolak.")
            val rawClean = pkg.id.trim().replace(Regex("[^a-zA-Z0-9_-]"), "")
            val cleanId = rawClean.ifBlank { "umr-${System.currentTimeMillis().toString(36)}" }.take(64)
            val payload = hashMapOf<String, Any>(
                "id" to cleanId,
                "code" to (pkg.code.trim().ifBlank { cleanId.uppercase(Locale.ROOT) }).take(32),
                "title" to (pkg.title.trim().ifBlank { "Paket Umroh" }).take(120),
                "packageType" to pkg.packageType.id,
                "durationDays" to pkg.durationDays.coerceIn(1, 60),
                "airlineName" to (pkg.airlineName.trim().ifBlank { "Saudia Airlines" }).take(80),
                "departureCity" to (pkg.departureCity.trim().ifBlank { "Jakarta (CGK)" }).take(80),
                "departureAirport" to pkg.departureAirport.trim().take(120),
                "departureDateLabel" to pkg.departureDateLabel.trim().take(40),
                "returnDateLabel" to pkg.returnDateLabel.trim().take(40),
                "gatheringTimeLabel" to pkg.gatheringTimeLabel.trim().take(80),
                "kloterCode" to pkg.kloterCode.trim().take(32),
                "linkedRoomId" to pkg.linkedRoomId.trim().take(32),
                "hotelMakkah" to pkg.hotelMakkah.trim().take(120),
                "hotelMadinah" to pkg.hotelMadinah.trim().take(120),
                "mutawwifName" to pkg.mutawwifName.trim().take(80),
                "priceQuadIdr" to pkg.priceQuadIdr.coerceAtLeast(0L),
                "priceTripleIdr" to pkg.priceTripleIdr.coerceAtLeast(0L),
                "priceDoubleIdr" to pkg.priceDoubleIdr.coerceAtLeast(0L),
                "minDpIdr" to pkg.minDpIdr.coerceAtLeast(0L),
                "installmentMonthsMax" to pkg.installmentMonthsMax.coerceIn(0, 36),
                "quotaTotal" to pkg.quotaTotal.coerceIn(0, 1000),
                "quotaRemaining" to pkg.quotaRemaining.coerceIn(0, 1000),
                "highlights" to pkg.highlights.map { it.trim().take(80) }.filter { it.isNotEmpty() }.take(8),
                "isFeatured" to pkg.isFeatured,
                "active" to pkg.active,
                "updatedByUid" to adminUid.take(128),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (isNew) {
                payload["createdAt"] = FieldValue.serverTimestamp()
                db.collection("umrah_packages").document(cleanId).set(payload).await()
            } else {
                db.collection("umrah_packages").document(cleanId).update(payload).await()
            }
            Unit
        }
    }

    suspend fun adminDeleteUmrahPackage(packageId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            if (!repo.checkCallerHasTravelPermission("umrahPackages")) throw IllegalStateException("Akses ditolak.")
            db.collection("umrah_packages").document(packageId.trim()).delete().await()
            Unit
        }
    }

    suspend fun adminUpdateUmrahBooking(booking: UmrahBooking): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val db = repo.getFirestore() ?: throw IllegalStateException("Firestore tidak tersedia.")
            if (!repo.checkCallerHasTravelPermission("umrahBookings")) throw IllegalStateException("Akses pengelolaan booking umroh ditolak.")
            val total = booking.totalPriceIdr.coerceAtLeast(0L)
            val paid = booking.paidAmountIdr.coerceAtLeast(0L)
            val remaining = (total - paid).coerceAtLeast(0L)
            val updates = hashMapOf<String, Any>(
                "totalPriceIdr" to total,
                "paidAmountIdr" to paid,
                "remainingAmountIdr" to remaining,
                "paidInstallmentCount" to booking.paidInstallmentCount.coerceIn(0, 36),
                "installmentTargetCount" to booking.installmentTargetCount.coerceIn(1, 36),
                "nextDueDateLabel" to booking.nextDueDateLabel.trim().take(40),
                "paymentStatus" to booking.paymentStatus.id,
                "reportedPaymentAmountIdr" to booking.reportedPaymentAmountIdr.coerceAtLeast(0L),
                "paymentProofNote" to booking.paymentProofNote.trim().take(240),
                "paymentVerifiedNote" to booking.paymentVerifiedNote.trim().take(240),
                "bookingStatus" to booking.bookingStatus.id,
                "passportStatus" to booking.passportStatus.id,
                "visaStatus" to booking.visaStatus.id,
                "visaNumber" to booking.visaNumber.trim().take(40),
                "vaccineStatus" to booking.vaccineStatus.id,
                "ktpKkStatus" to booking.ktpKkStatus.id,
                "photoStatus" to booking.photoStatus.id,
                "manasikEquipmentReady" to booking.manasikEquipmentReady,
                "documentAdminNote" to booking.documentAdminNote.trim().take(300),
                "kloterCode" to booking.kloterCode.trim().take(32),
                "linkedRoomId" to booking.linkedRoomId.trim().take(32),
                "departureDateLabel" to booking.departureDateLabel.trim().take(40),
                "returnDateLabel" to booking.returnDateLabel.trim().take(40),
                "departureAirport" to booking.departureAirport.trim().take(120),
                "gatheringTimeLabel" to booking.gatheringTimeLabel.trim().take(80),
                "hotelMakkah" to booking.hotelMakkah.trim().take(120),
                "hotelMadinah" to booking.hotelMadinah.trim().take(120),
                "mutawwifName" to booking.mutawwifName.trim().take(80),
                "ticketStatus" to booking.ticketStatus.id,
                "airlineName" to booking.airlineName.trim().take(80),
                "bookingPnrCode" to booking.bookingPnrCode.trim().uppercase(Locale.ROOT).take(24),
                "flightNumberOut" to booking.flightNumberOut.trim().uppercase(Locale.ROOT).take(24),
                "flightNumberReturn" to booking.flightNumberReturn.trim().uppercase(Locale.ROOT).take(24),
                "ticketNumber" to booking.ticketNumber.trim().take(40),
                "seatNumber" to booking.seatNumber.trim().uppercase(Locale.ROOT).take(24),
                "adminNotes" to booking.adminNotes.trim().take(300),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("umrah_bookings").document(booking.id).update(updates).await()
            Unit
        }
    }
}
