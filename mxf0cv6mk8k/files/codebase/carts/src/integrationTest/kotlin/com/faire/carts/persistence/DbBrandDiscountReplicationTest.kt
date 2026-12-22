package com.faire.carts.persistence

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_DISCOUNT
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.events.brand_orders.BrandDiscountEvent
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandDiscount
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Covers the replication of [DbBrandDiscount] as a child of [DbBrandOrder], not the
 * [BrandDiscountQueries] reads built on top of it — those reads have no callers yet (they land
 * with the carts loaders in OREO-502/503/134), so there's nothing production-meaningful to assert
 * about them until then. What matters now is that the data lands correctly.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class DbBrandDiscountReplicationTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    private fun discountEvent(
        type: BrandDiscount.Type,
        version: Long = 1L,
        retailerAmountMinor: Long = 0L,
        amountBps: Long? = null,
        appliedBrandSpecificCreditToken: Token<BRAND_SPECIFIC_CREDIT>? = null,
        orderItemToken: Token<ORDER_ITEM>? = null,
        token: Token<BRAND_DISCOUNT> = Token.generate(),
    ): BrandDiscountEvent {
        return BrandDiscountEvent(
            token = token,
            version = version,
            type = type.name,
            amountCents = retailerAmountMinor,
            retailerAmountMinor = retailerAmountMinor,
            retailerCurrency = "USD",
            amountBps = amountBps,
            appliedBrandSpecificCreditToken = appliedBrandSpecificCreditToken,
            orderItemToken = orderItemToken,
        )
    }

    @Test
    fun `only replicates the discount types carts needs`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()

        val elevateSignup = discountEvent(BrandDiscount.Type.ELEVATE_SIGNUP, retailerAmountMinor = 5_00L)
        val brandSpecificCredit = discountEvent(BrandDiscount.Type.BRAND_SPECIFIC_CREDIT, retailerAmountMinor = 3_00L)
        val r2mReferral = discountEvent(BrandDiscount.Type.R2M_REFERRAL, retailerAmountMinor = 2_00L)
        val unreplicatedType = discountEvent(BrandDiscount.Type.COUPON, retailerAmountMinor = 1_00L)

        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(elevateSignup, brandSpecificCredit, r2mReferral, unreplicatedType),
        )

        transactor.callReplicaReadOnly { session ->
            val discounts = discountsForRetailer(session, retailerToken)
            assertThat(discounts.map { it.token }).containsExactlyInAnyOrder(
                elevateSignup.token,
                brandSpecificCredit.token,
                r2mReferral.token,
            )
        }
    }

    @Test
    fun `removes a replicated discount once it drops out of the brand order event`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()

        val kept = discountEvent(BrandDiscount.Type.ELEVATE_SIGNUP, retailerAmountMinor = 5_00L)
        val removed = discountEvent(BrandDiscount.Type.R2M_REFERRAL, retailerAmountMinor = 2_00L)

        val brandOrder = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(kept, removed),
        )

        testSetupHelper.updateBrandOrder(brandOrder.copy(brandDiscounts = listOf(kept)))

        transactor.callReplicaReadOnly { session ->
            val discounts = discountsForRetailer(session, retailerToken)
            assertThat(discounts.map { it.token }).containsExactly(kept.token)
        }
    }

    @Test
    fun `updates an existing discount row in place rather than duplicating it`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val discountToken = Token.generate<BRAND_DISCOUNT>()

        val original = discountEvent(BrandDiscount.Type.ELEVATE_SIGNUP, token = discountToken, retailerAmountMinor = 3_00L)
        val brandOrder = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(original),
        )

        val updated = discountEvent(
            BrandDiscount.Type.ELEVATE_SIGNUP,
            token = discountToken,
            version = 2L,
            retailerAmountMinor = 7_00L,
        )
        testSetupHelper.updateBrandOrder(brandOrder.copy(brandDiscounts = listOf(updated)))

        transactor.callReplicaReadOnly { session ->
            val discounts = discountsForRetailer(session, retailerToken)
            assertThat(discounts).hasSize(1)
            assertThat(discounts.single().retailerAmountMinor).isEqualTo(7_00L)
        }
    }

    @Test
    fun `replicates the fields the carts brand-discount reads need`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val creditToken = Token.generate<BRAND_SPECIFIC_CREDIT>()
        val orderItemToken = Token.generate<ORDER_ITEM>()

        val discount = discountEvent(
            BrandDiscount.Type.BRAND_SPECIFIC_CREDIT,
            retailerAmountMinor = 4_00L,
            amountBps = 250L,
            appliedBrandSpecificCreditToken = creditToken,
            orderItemToken = orderItemToken,
        )
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(discount),
        )

        transactor.callReplicaReadOnly { session ->
            val row = discountsForRetailer(session, retailerToken).single()
            assertThat(row.type).isEqualTo(BrandDiscount.Type.BRAND_SPECIFIC_CREDIT)
            assertThat(row.retailerAmountMinor).isEqualTo(4_00L)
            assertThat(row.amountBps).isEqualTo(250L)
            assertThat(row.appliedBrandSpecificCreditToken).isEqualTo(creditToken)
            assertThat(row.orderItemToken).isEqualTo(orderItemToken)
            assertThat(row.brandOrder.brandToken).isEqualTo(brandToken)
        }
    }

    private fun discountsForRetailer(session: ReadSession, retailerToken: Token<RETAILER>): List<DbBrandDiscount> {
        return session.createYawnCriteria(DbBrandDiscountTable) { discounts ->
            addEq(discounts.retailerToken, retailerToken)
        }.list()
    }
}
