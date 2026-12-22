package com.faire.carts.producers

import com.faire.carts.BrandCartFixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.AboveMaximum
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BelowMinimum
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BlockedExclusivity
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BrandInactive
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BusinessUseBuyerRestricted
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NeedsReview
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NotApplicable
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.PlatformRestricted
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.RegionRestricted
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.BrandCartV2.ReviewStatus.NEEDS_REVIEW
import com.faire.proto.carts.BrandCartV2.State.ABOVE_MAXIMUM
import com.faire.proto.carts.BrandCartV2.State.BELOW_MINIMUM
import com.faire.proto.carts.BrandCartV2.State.BLOCKED_EXCLUSIVITY
import com.faire.proto.carts.BrandCartV2.State.ON_VACATION
import com.faire.proto.carts.BrandCartV2.State.PLATFORM_RESTRICTED
import com.faire.proto.carts.BrandCartV2.State.PLATFORM_RESTRICTED_BUSINESS_USE_BUYERS
import com.faire.proto.carts.BrandCartV2.State.READY_FOR_CHECKOUT
import com.faire.proto.carts.BrandCartV2.State.REGION_RESTRICTED
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class BrandCartCheckoutBlockedReasonProducerTest {
    private val producer = BrandCartCheckoutBlockedReasonProducer()
    private val brandToken = Token.generate<BRAND>()
    private val brandCartToken = Token.generate<BRAND_CART>()

    @Test
    fun `producer returns NotApplicable when brand cart ready for checkout and user can place orders`() {
        val brandCart = BrandCartFixture.create(brandCartToken, brandToken)
        val cartBrand = CartBrandFixture.create(brandToken)
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = READY_FOR_CHECKOUT,
            amountBelowMinimum = moneyOf(0L, "USD"),
            amountOverMaximum = moneyOf(0L, "USD"),
        )

        assertThat(
            producer.produces(
                brandCarts = listOf(brandCart),
                cartBrands = mapOf(brandToken to cartBrand),
                brandStatsByBrandToken = mapOf(brandToken to brandStats),
                brandCartReviewsByBrandCartToken = mapOf(),
                sessionCanPlaceOrder = true,
                isFaireSourceEligibleRetailer = false,
            ).getValue(brandCartToken),
        ).isEqualTo(NotApplicable)
    }

    @Test
    fun `producer returns NotApplicable when brand cart ready for checkout and user cannot place orders`() {
        val brandCart = BrandCartFixture.create(brandCartToken, brandToken)
        val cartBrand = CartBrandFixture.create(brandToken)
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = READY_FOR_CHECKOUT,
            amountBelowMinimum = moneyOf(0L, "USD"),
            amountOverMaximum = moneyOf(0L, "USD"),
        )

        assertThat(
            producer.produces(
                brandCarts = listOf(brandCart),
                cartBrands = mapOf(brandToken to cartBrand),
                brandStatsByBrandToken = mapOf(brandToken to brandStats),
                brandCartReviewsByBrandCartToken = mapOf(),
                sessionCanPlaceOrder = false,
                isFaireSourceEligibleRetailer = false,
            ).getValue(brandCartToken),
        ).isEqualTo(NotApplicable)
    }

    @Test
    fun `producer handles on vacation state`() {
        val vacationEndDate = DateTime(2025, 9, 1, 0, 0)
        val brandCart = BrandCartFixture.create(brandCartToken, brandToken)
        val cartBrand = CartBrandFixture.create(
            token = brandToken,
            vacationStartDate = vacationEndDate.minusDays(10),
            vacationEndDate = vacationEndDate,
        )
        val brandStats = BrandStatsFixture.create(brandToken = brandToken, brandState = ON_VACATION)

        assertThat(
            producer.produces(
                brandCarts = listOf(brandCart),
                cartBrands = mapOf(brandToken to cartBrand),
                brandStatsByBrandToken = mapOf(brandToken to brandStats),
                brandCartReviewsByBrandCartToken = mapOf(),
                sessionCanPlaceOrder = true,
                isFaireSourceEligibleRetailer = false,
            ).getValue(brandCartToken),
        ).isEqualTo(CheckoutBlockedReason.OnVacation(vacationEndDate))
    }

    @Test
    fun `producer handles below minimum state`() {
        val brandCart = BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = BELOW_MINIMUM,
            amountBelowMinimum = moneyOf(25_00L, "USD"),
        )

        assertThat(
            producer.produces(
                brandCarts = listOf(brandCart),
                cartBrands = mapOf(brandToken to cartBrand),
                brandStatsByBrandToken = mapOf(brandToken to brandStats),
                brandCartReviewsByBrandCartToken = mapOf(),
                sessionCanPlaceOrder = true,
                isFaireSourceEligibleRetailer = false,
            ).getValue(brandCartToken),
        ).isEqualTo(BelowMinimum(brandToken, isFaireSourceBrand = false, isFaireSourceRetailer = false))
    }

    @Test
    fun `producer handles above maximum state`() {
        val amountOverMaximum = moneyOf(50_00L, "USD")
        val brandCart = BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = ABOVE_MAXIMUM,
            amountOverMaximum = amountOverMaximum,
        )

        assertThat(
            producer.produces(
                brandCarts = listOf(brandCart),
                cartBrands = mapOf(brandToken to cartBrand),
                brandStatsByBrandToken = mapOf(brandToken to brandStats),
                brandCartReviewsByBrandCartToken = mapOf(),
                sessionCanPlaceOrder = true,
                isFaireSourceEligibleRetailer = false,
            ).getValue(brandCartToken),
        ).isEqualTo(AboveMaximum(amountOverMaximum))
    }

    @Test
    fun `producer handles needs review state for users that cannot place order`() {
        val brandCart = BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = READY_FOR_CHECKOUT,
        )
        val brandCartReview = BrandCartV2.BrandCartReview(status = NEEDS_REVIEW, requestedBy = "Test User")

        assertThat(
            producer.produces(
                brandCarts = listOf(brandCart),
                cartBrands = mapOf(brandToken to cartBrand),
                brandStatsByBrandToken = mapOf(brandToken to brandStats),
                brandCartReviewsByBrandCartToken = mapOf(brandCartToken to brandCartReview),
                sessionCanPlaceOrder = false,
                isFaireSourceEligibleRetailer = false,
            ).getValue(brandCartToken),
        ).isEqualTo(NeedsReview)
    }

    @Test
    fun `producer returns not applicable when cart is submitted for review and user can place order`() {
        val brandCart = BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = READY_FOR_CHECKOUT,
        )
        val brandCartReview = BrandCartV2.BrandCartReview(status = NEEDS_REVIEW, requestedBy = "Test User")

        assertThat(
            producer.produces(
                brandCarts = listOf(brandCart),
                cartBrands = mapOf(brandToken to cartBrand),
                brandStatsByBrandToken = mapOf(brandToken to brandStats),
                brandCartReviewsByBrandCartToken = mapOf(brandCartToken to brandCartReview),
                sessionCanPlaceOrder = true,
                isFaireSourceEligibleRetailer = false,
            ).getValue(brandCartToken),
        ).isEqualTo(NotApplicable)
    }

    @Test
    fun `producer handles blocked exclusivity state`() {
        val brandCart = BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = BLOCKED_EXCLUSIVITY,
        )

        assertThat(
            producer.produces(
                brandCarts = listOf(brandCart),
                cartBrands = mapOf(brandToken to cartBrand),
                brandStatsByBrandToken = mapOf(brandToken to brandStats),
                brandCartReviewsByBrandCartToken = mapOf(),
                sessionCanPlaceOrder = true,
                isFaireSourceEligibleRetailer = false,
            ).getValue(brandCartToken),
        ).isEqualTo(BlockedExclusivity)
    }

    @Test
    fun `producer handles region restricted state`() {
        val brandCart = BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = REGION_RESTRICTED,
        )

        assertThat(
            producer.produces(
                brandCarts = listOf(brandCart),
                cartBrands = mapOf(brandToken to cartBrand),
                brandStatsByBrandToken = mapOf(brandToken to brandStats),
                brandCartReviewsByBrandCartToken = mapOf(),
                sessionCanPlaceOrder = true,
                isFaireSourceEligibleRetailer = false,
            ).getValue(brandCartToken),
        ).isEqualTo(RegionRestricted)
    }

    @Test
    fun `producer handles platform restricted state`() {
        val brandCart = BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = PLATFORM_RESTRICTED,
        )

        assertThat(
            producer.produces(
                brandCarts = listOf(brandCart),
                cartBrands = mapOf(brandToken to cartBrand),
                brandStatsByBrandToken = mapOf(brandToken to brandStats),
                brandCartReviewsByBrandCartToken = mapOf(),
                sessionCanPlaceOrder = true,
                isFaireSourceEligibleRetailer = false,
            ).getValue(brandCartToken),
        ).isEqualTo(PlatformRestricted)
    }

    @Test
    fun `producer handles inactive brand`() {
        val brandCart = BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken, isActive = false)
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = READY_FOR_CHECKOUT,
        )

        assertThat(
            producer.produces(
                brandCarts = listOf(brandCart),
                cartBrands = mapOf(brandToken to cartBrand),
                brandStatsByBrandToken = mapOf(brandToken to brandStats),
                brandCartReviewsByBrandCartToken = mapOf(),
                sessionCanPlaceOrder = true,
                isFaireSourceEligibleRetailer = false,
            ).getValue(brandCartToken),
        ).isEqualTo(BrandInactive)
    }

    @Test
    fun `producer prioritizes inactive brand over other blocked states`() {
        val brandCart = BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken, isActive = false)
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = REGION_RESTRICTED,
        )

        assertThat(
            producer.produces(
                brandCarts = listOf(brandCart),
                cartBrands = mapOf(brandToken to cartBrand),
                brandStatsByBrandToken = mapOf(brandToken to brandStats),
                brandCartReviewsByBrandCartToken = mapOf(),
                sessionCanPlaceOrder = true,
                isFaireSourceEligibleRetailer = false,
            ).getValue(brandCartToken),
        ).isEqualTo(BrandInactive)
    }

    @Test
    fun `producer handles business-use buyer restricted state`() {
        val brandCart = BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = PLATFORM_RESTRICTED_BUSINESS_USE_BUYERS,
        )

        assertThat(
            producer.produces(
                brandCarts = listOf(brandCart),
                cartBrands = mapOf(brandToken to cartBrand),
                brandStatsByBrandToken = mapOf(brandToken to brandStats),
                brandCartReviewsByBrandCartToken = mapOf(),
                sessionCanPlaceOrder = true,
                isFaireSourceEligibleRetailer = false,
            ).getValue(brandCartToken),
        ).isEqualTo(BusinessUseBuyerRestricted)
    }
}
