package com.konvoiku.touring

import com.konvoiku.touring.model.PlanTier
import com.konvoiku.touring.model.StoreCartItem
import com.konvoiku.touring.model.StoreCategory
import com.konvoiku.touring.model.StoreDiscount
import com.konvoiku.touring.model.StoreDiscountType
import com.konvoiku.touring.model.StoreProduct
import com.konvoiku.touring.model.StoreProductType
import com.konvoiku.touring.model.StoreStarterCatalog
import com.konvoiku.touring.model.SubscriptionPlanCatalog
import com.konvoiku.touring.model.SubscriptionStatus
import com.konvoiku.touring.model.UmrahBooking
import com.konvoiku.touring.model.UmrahDocItemStatus
import com.konvoiku.touring.model.UmrahPaymentStatus
import com.konvoiku.touring.model.UmrahStarterCatalog
import com.konvoiku.touring.model.UmrahTicketStatus
import com.konvoiku.touring.model.UmrahVisaStatus
import com.konvoiku.touring.model.UserSubscription
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionAndCatalogTest {
    @Test
    fun resolveEffectivePlanTierHonorsAdminExpiryAndStatus() {
        assertEquals(
            PlanTier.ANNUAL,
            SubscriptionPlanCatalog.resolveEffectivePlanTier(null, isVerifiedAdmin = true, nowMs = 1_000L)
        )
        assertEquals(
            PlanTier.FREE,
            SubscriptionPlanCatalog.resolveEffectivePlanTier(null, isVerifiedAdmin = false, nowMs = 1_000L)
        )

        val canceledSub = UserSubscription(
            uid = "u1",
            planTier = PlanTier.MONTHLY,
            status = SubscriptionStatus.CANCELLED,
            expiresAtMs = 9_000_000L
        )
        assertEquals(
            PlanTier.FREE,
            SubscriptionPlanCatalog.resolveEffectivePlanTier(canceledSub, isVerifiedAdmin = false, nowMs = 1_000L)
        )

        val expiredSub = UserSubscription(
            uid = "u1",
            planTier = PlanTier.ANNUAL,
            status = SubscriptionStatus.ACTIVE,
            expiresAtMs = 5_000L
        )
        assertEquals(
            PlanTier.FREE,
            SubscriptionPlanCatalog.resolveEffectivePlanTier(expiredSub, isVerifiedAdmin = false, nowMs = 5_000L)
        )

        val activeMonthly = UserSubscription(
            uid = "u1",
            planTier = PlanTier.MONTHLY,
            status = SubscriptionStatus.ACTIVE,
            expiresAtMs = 9_000_000L
        )
        assertEquals(
            PlanTier.MONTHLY,
            SubscriptionPlanCatalog.resolveEffectivePlanTier(activeMonthly, isVerifiedAdmin = false, nowMs = 5_000L)
        )
    }

    @Test
    fun evaluateRoomExpiryComputesFinalHourWarningSlots() {
        val unlimited = SubscriptionPlanCatalog.evaluateRoomExpiry(0L, 1_000_000L)
        assertFalse(unlimited.hasExpiry)
        assertFalse(unlimited.isExpired)

        val createdAt = 10_000_000L
        val expiresAt = createdAt + SubscriptionPlanCatalog.FREE_ROOM_DURATION_MS

        val early = SubscriptionPlanCatalog.evaluateRoomExpiry(expiresAt, createdAt + 60_000L)
        assertTrue(early.hasExpiry)
        assertFalse(early.isInUpgradeWarningWindow)
        assertEquals(-1, early.warningSlotIndex)

        val slot0 = SubscriptionPlanCatalog.evaluateRoomExpiry(
            expiresAt,
            expiresAt - SubscriptionPlanCatalog.FREE_ROOM_WARNING_WINDOW_MS
        )
        assertTrue(slot0.isInUpgradeWarningWindow)
        assertEquals(0, slot0.warningSlotIndex)

        val expired = SubscriptionPlanCatalog.evaluateRoomExpiry(expiresAt, expiresAt + 500L)
        assertTrue(expired.isExpired)
        assertEquals("00:00:00", expired.remainingLabel)
    }

    @Test
    fun computeUmrahReadinessEvaluatesPaymentAndDocumentChecks() {
        val pendingBooking = UmrahBooking(
            id = "ubk-1",
            totalPriceIdr = 30_000_000L,
            paidAmountIdr = 10_000_000L,
            remainingAmountIdr = 20_000_000L,
            paymentStatus = UmrahPaymentStatus.PENDING_VERIFICATION,
            reportedPaymentAmountIdr = 25_000_000L,
            paymentProofNote = "Transfer BSI Ref 123"
        )
        val pendingSummary = UmrahStarterCatalog.computeReadiness(pendingBooking)
        assertTrue(pendingSummary.hasPendingPaymentProof)
        assertEquals(20_000_000L, pendingSummary.pendingPaymentAmountIdr)
        assertEquals(0L, pendingSummary.estimatedRemainingAfterPendingIdr)
        assertEquals(100, pendingSummary.projectedPaymentPercent)
        assertFalse(pendingSummary.isReadyToFly)

        val readyBooking = pendingBooking.copy(
            paidAmountIdr = 30_000_000L,
            remainingAmountIdr = 0L,
            paymentStatus = UmrahPaymentStatus.PAID_FULL,
            passportStatus = UmrahDocItemStatus.VERIFIED,
            visaStatus = UmrahVisaStatus.ISSUED,
            vaccineStatus = UmrahDocItemStatus.VERIFIED,
            ktpKkStatus = UmrahDocItemStatus.VERIFIED,
            photoStatus = UmrahDocItemStatus.VERIFIED,
            manasikEquipmentReady = true,
            ticketStatus = UmrahTicketStatus.ISSUED
        )
        val readySummary = UmrahStarterCatalog.computeReadiness(readyBooking)
        assertEquals(6, readySummary.docsReadyCount)
        assertTrue(readySummary.isReadyToFly)
    }

    @Test
    fun evaluatePromoDiscountEnforcesCategoryMinSubtotalAndCaps() {
        val product = StoreProduct(
            id = "p-1",
            sku = "SKU-1",
            title = "Kain Ihram",
            category = StoreCategory.PERLENGKAPAN,
            productType = StoreProductType.PHYSICAL,
            priceIdr = 245_000L,
            stock = 10
        )
        val cart = listOf(StoreCartItem(product = product, selectedVariant = "M", quantity = 2))

        val pctDiscount = StoreDiscount(
            id = "d1",
            code = "HEMAT20",
            title = "Diskon 20%",
            discountType = StoreDiscountType.PERCENT,
            discountValue = 20L,
            minSubtotalIdr = 100_000L,
            maxDiscountIdr = 50_000L,
            appliesToCategory = "ALL",
            validUntilMs = 9_999_999_999_999L,
            active = true
        )
        val pctEval = StoreStarterCatalog.evaluatePromoDiscount(cart, pctDiscount, nowMs = 1_000L)
        assertTrue(pctEval.valid)
        assertEquals(50_000L, pctEval.discountAmountIdr)

        val wrongCategory = pctDiscount.copy(appliesToCategory = "ROAMING")
        assertFalse(StoreStarterCatalog.evaluatePromoDiscount(cart, wrongCategory, nowMs = 1_000L).valid)

        val expired = pctDiscount.copy(validUntilMs = 500L)
        assertFalse(StoreStarterCatalog.evaluatePromoDiscount(cart, expired, nowMs = 1_000L).valid)
    }
}
