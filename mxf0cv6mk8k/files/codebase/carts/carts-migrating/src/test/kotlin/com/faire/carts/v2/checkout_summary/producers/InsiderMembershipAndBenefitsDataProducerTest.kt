package com.faire.carts.v2.checkout_summary.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_DISCOUNT_BPS
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FIRST_ORDER_WAIVED_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES_WITH_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING_WITH_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_OPENING_ORDER_DISCOUNT
import com.faire.proto.data.Brand
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.Retailer
import com.faire.proto.data.Retailer.InsiderMembershipState.ACTIVE
import com.faire.proto.data.Retailer.InsiderMembershipState.ELIGIBLE
import com.faire.proto.data.ShippingMethod
import com.faire.proto.data.ShippingMethod.ShippingMethodType.INSIDER
import com.faire.proto.retailers.free_shipping.DetailedFreeShippingReason
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.shipments.faireFundedGuaranteedShipping.FakeFaireFundedGuaranteedShippingEligibilityChecker
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INSIDER)
internal class InsiderMembershipAndBenefitsDataProducerTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val benefitServiceRetailer = InsiderBenefitServiceRetailer(
        token = retailerToken,
        stateForInsider = null,
        latestMembershipState = null,
        latestMembershipVersion = null,
        latestMembershipFreeShippingAll = false,
        country = "USA",
        shippingCountry = "USA",
    )
    private val checkoutInsiderRetailer = CheckoutInsiderRetailer(
        benefitServiceRetailer = benefitServiceRetailer,
        insiderMemberships = listOf(),
    )
    private val brand = Brand(token = brandToken.id)
    private val brands = mapOf(brandToken to brand)

    private val insiderBenefitService = mockk<CoreInsiderBenefitService>()
    private val insiderMembershipStateService = mockk<CoreInsiderMembershipStateService>()
    private val faireFundedGuaranteedShippingEligibilityChecker = FakeFaireFundedGuaranteedShippingEligibilityChecker()

    private val producer = InsiderMembershipAndBenefitsDataProducer(
        insiderBenefitService = insiderBenefitService,
        insiderMembershipStateService = insiderMembershipStateService,
        faireFundedGuaranteedShippingEligibilityChecker = faireFundedGuaranteedShippingEligibilityChecker,
    )

    private val shippingThreshold = moneyOf(5000L, "USD")
    private val benefitsWithAllShippingSignals = InsiderBrandBenefits(
        detailedFreeShippingReason = DetailedFreeShippingReason(
            reason = FreeShippingReason.INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
        ),
        applicableMembershipBenefits = ApplicableMembershipBenefits(
            benefits = listOf(
                INSIDER_FREE_SHIPPING,
                INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
                INSIDER_FIRST_ORDER_WAIVED_THRESHOLD,
                INSIDER_OPENING_ORDER_DISCOUNT,
                INSIDER_DISCOUNT_BPS,
                INSIDER_FREE_DUTIES,
            ),
            minimumOrderAmount = shippingThreshold,
            waivedMinimumOrderAmount = shippingThreshold,
            openingOrderDiscountBps = 500,
            discountPercentage = 10,
        ),
    )

    @BeforeEach
    fun setUp() {
        faireFundedGuaranteedShippingEligibilityChecker.onFlatRate = false
    }

    @Test
    fun `strips opening order discount when retailer is not active and shipping method is not Insider`() {
        stubBenefits(
            benefits = mapOf(brandToken to benefitsWithAllShippingSignals),
            membershipState = ELIGIBLE,
            considerEligibleAsActive = false,
        )

        val result = producer.produce(
            checkoutInsiderRetailer = checkoutInsiderRetailer,
            brands = brands,
            shippingMethod = null,
            ddpWhitelistedByBrandToken = mapOf(brandToken to false),
        )

        assertThat(result.insiderMembershipState).isEqualTo(ELIGIBLE)
        with(result.insiderBenefitsByBrand.getValue(brandToken).applicableMembershipBenefits!!) {
            assertThat(benefits).doesNotContain(INSIDER_OPENING_ORDER_DISCOUNT)
            assertThat(openingOrderDiscountBps).isNull()
            assertThat(discountPercentage).isEqualTo(10)
        }
    }

    @Test
    fun `preserves opening order discount when eligible retailer selects Insider shipping`() {
        stubBenefits(
            benefits = mapOf(brandToken to benefitsWithAllShippingSignals),
            membershipState = ELIGIBLE,
            considerEligibleAsActive = true,
        )

        val result = producer.produce(
            checkoutInsiderRetailer = checkoutInsiderRetailer,
            brands = brands,
            shippingMethod = ShippingMethod(type = INSIDER),
            ddpWhitelistedByBrandToken = mapOf(brandToken to false),
        )

        assertThat(result.insiderBenefitsByBrand.getValue(brandToken)).isEqualTo(benefitsWithAllShippingSignals)
    }

    @Test
    fun `on flat-rate removes insider shipping with coupled duties and opening-order discount`() {
        faireFundedGuaranteedShippingEligibilityChecker.onFlatRate = true
        stubBenefits(mapOf(brandToken to benefitsWithAllShippingSignals))

        val result = producer.produce(
            checkoutInsiderRetailer = checkoutInsiderRetailer,
            brands = brands,
            shippingMethod = null,
            ddpWhitelistedByBrandToken = mapOf(brandToken to false),
        )

        val brandBenefits = result.insiderBenefitsByBrand.getValue(brandToken)
        assertThat(brandBenefits.detailedFreeShippingReason).isNull()
        with(brandBenefits.applicableMembershipBenefits!!) {
            assertThat(benefits).containsExactly(INSIDER_DISCOUNT_BPS)
            assertThat(minimumOrderAmount).isNull()
            assertThat(waivedMinimumOrderAmount).isNull()
            assertThat(openingOrderDiscountBps).isNull()
            assertThat(discountPercentage).isEqualTo(10)
        }
        assertThat(result.insiderMembershipState).isEqualTo(ACTIVE)
    }

    @Test
    fun `not on flat-rate preserves benefits unchanged`() {
        stubBenefits(mapOf(brandToken to benefitsWithAllShippingSignals))

        val result = producer.produce(
            checkoutInsiderRetailer = checkoutInsiderRetailer,
            brands = brands,
            shippingMethod = null,
            ddpWhitelistedByBrandToken = mapOf(brandToken to false),
        )

        assertThat(result.insiderBenefitsByBrand.getValue(brandToken)).isEqualTo(benefitsWithAllShippingSignals)
    }

    @Test
    fun `on flat-rate with empty benefits returns empty map`() {
        faireFundedGuaranteedShippingEligibilityChecker.onFlatRate = true
        stubBenefits(mapOf())

        val result = producer.produce(
            checkoutInsiderRetailer = checkoutInsiderRetailer,
            brands = brands,
            shippingMethod = null,
            ddpWhitelistedByBrandToken = mapOf(brandToken to false),
        )

        assertThat(result.insiderBenefitsByBrand).isEmpty()
    }

    @Test
    fun `on flat-rate benefits with only discount types pass through unchanged`() {
        faireFundedGuaranteedShippingEligibilityChecker.onFlatRate = true
        val discountOnly = InsiderBrandBenefits(
            applicableMembershipBenefits = ApplicableMembershipBenefits(
                benefits = listOf(INSIDER_OPENING_ORDER_DISCOUNT, INSIDER_DISCOUNT_BPS),
                openingOrderDiscountBps = 500,
            ),
        )
        stubBenefits(mapOf(brandToken to discountOnly))

        val result = producer.produce(
            checkoutInsiderRetailer = checkoutInsiderRetailer,
            brands = brands,
            shippingMethod = null,
            ddpWhitelistedByBrandToken = mapOf(brandToken to false),
        )

        assertThat(result.insiderBenefitsByBrand.getValue(brandToken)).isEqualTo(discountOnly)
    }

    @Test
    fun `on flat-rate opening order discount alone is preserved`() {
        faireFundedGuaranteedShippingEligibilityChecker.onFlatRate = true
        val openingOrderDiscountOnly = InsiderBrandBenefits(
            applicableMembershipBenefits = ApplicableMembershipBenefits(
                benefits = listOf(INSIDER_OPENING_ORDER_DISCOUNT),
                openingOrderDiscountBps = 500,
            ),
        )
        stubBenefits(mapOf(brandToken to openingOrderDiscountOnly))

        val result = producer.produce(
            checkoutInsiderRetailer = checkoutInsiderRetailer,
            brands = brands,
            shippingMethod = null,
            ddpWhitelistedByBrandToken = mapOf(brandToken to false),
        )

        assertThat(result.insiderBenefitsByBrand.getValue(brandToken)).isEqualTo(openingOrderDiscountOnly)
    }

    @Test
    fun `on flat-rate strips threshold duties alongside threshold shipping`() {
        faireFundedGuaranteedShippingEligibilityChecker.onFlatRate = true
        val sharedThresholdBenefits = InsiderBrandBenefits(
            applicableMembershipBenefits = ApplicableMembershipBenefits(
                benefits = listOf(
                    INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
                    INSIDER_FREE_DUTIES_WITH_THRESHOLD,
                ),
                minimumOrderAmount = shippingThreshold,
            ),
        )
        stubBenefits(mapOf(brandToken to sharedThresholdBenefits))

        val result = producer.produce(
            checkoutInsiderRetailer = checkoutInsiderRetailer,
            brands = brands,
            shippingMethod = null,
            ddpWhitelistedByBrandToken = mapOf(brandToken to false),
        )

        with(result.insiderBenefitsByBrand.getValue(brandToken).applicableMembershipBenefits!!) {
            assertThat(benefits).isEmpty()
            assertThat(minimumOrderAmount).isNull()
        }
    }

    @Test
    fun `DDP whitelisted brand removes only insider duties and preserves insider free shipping`() {
        stubBenefits(mapOf(brandToken to benefitsWithAllShippingSignals))

        val result = producer.produce(
            checkoutInsiderRetailer = checkoutInsiderRetailer,
            brands = brands,
            shippingMethod = null,
            ddpWhitelistedByBrandToken = mapOf(brandToken to true),
        )

        val brandBenefits = result.insiderBenefitsByBrand.getValue(brandToken)
        assertThat(brandBenefits.detailedFreeShippingReason)
            .isEqualTo(benefitsWithAllShippingSignals.detailedFreeShippingReason)
        with(brandBenefits.applicableMembershipBenefits!!) {
            assertThat(benefits).containsExactlyInAnyOrder(
                INSIDER_FREE_SHIPPING,
                INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
                INSIDER_FIRST_ORDER_WAIVED_THRESHOLD,
                INSIDER_OPENING_ORDER_DISCOUNT,
                INSIDER_DISCOUNT_BPS,
            )
            assertThat(minimumOrderAmount).isEqualTo(shippingThreshold)
            assertThat(waivedMinimumOrderAmount).isEqualTo(shippingThreshold)
            assertThat(openingOrderDiscountBps).isEqualTo(500)
            assertThat(discountPercentage).isEqualTo(10)
        }
    }

    @Test
    fun `DDP whitelisted brand with only threshold duties strips just the duties type`() {
        val sharedThresholdBenefits = InsiderBrandBenefits(
            applicableMembershipBenefits = ApplicableMembershipBenefits(
                benefits = listOf(
                    INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
                    INSIDER_FREE_DUTIES_WITH_THRESHOLD,
                ),
                minimumOrderAmount = shippingThreshold,
            ),
        )
        stubBenefits(mapOf(brandToken to sharedThresholdBenefits))

        val result = producer.produce(
            checkoutInsiderRetailer = checkoutInsiderRetailer,
            brands = brands,
            shippingMethod = null,
            ddpWhitelistedByBrandToken = mapOf(brandToken to true),
        )

        with(result.insiderBenefitsByBrand.getValue(brandToken).applicableMembershipBenefits!!) {
            assertThat(benefits).containsExactly(INSIDER_FREE_SHIPPING_WITH_THRESHOLD)
            assertThat(minimumOrderAmount).isEqualTo(shippingThreshold)
        }
    }

    private fun stubBenefits(
        benefits: Map<Token<BRAND>, InsiderBrandBenefits>,
        membershipState: Retailer.InsiderMembershipState = ACTIVE,
        considerEligibleAsActive: Boolean = false,
    ) {
        every {
            insiderBenefitService.getBenefitsByBrandExtended(
                retailer = benefitServiceRetailer,
                brands = any(),
                considerEligibleAsActive = considerEligibleAsActive,
            )
        } returns benefits
        every {
            insiderMembershipStateService.getInsiderMembershipStateForRetailer(
                retailerToken = retailerToken,
                insiderMemberships = checkoutInsiderRetailer.insiderMemberships,
            )
        } returns membershipState
    }
}
