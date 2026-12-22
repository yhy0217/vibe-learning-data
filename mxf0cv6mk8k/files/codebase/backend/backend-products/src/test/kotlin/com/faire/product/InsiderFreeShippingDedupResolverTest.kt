package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Brand
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.Membership
import com.faire.proto.data.Retailer
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.settings.FakeSettings
import com.faire.shipments.CoreShipmentSetting
import com.faire.shipments.CoreShipmentSetting.EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020
import com.faire.shipments.FreeShippingReasonAndInfo
import com.faire.shipments.FreeShippingService
import com.faire.shipments.InsiderFreeShippingDedupResolver
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class InsiderFreeShippingDedupResolverTest {
    private val freeShippingService = mockk<FreeShippingService>()

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val retailer = Retailer(token = retailerToken.id)
    private val eligibleRetailer = Retailer(token = retailerToken.id)
    private val activeInsiderRetailer = Retailer(
        token = retailerToken.id,
        memberships = listOf(Membership(type = Membership.Type.SELECT, active = true)),
    )
    private val brand = Brand(token = brandToken.id)

    private val insiderReason = CoreInsiderBenefitService.ALL_INSIDER_FREE_SHIPPING_REASONS.first()
    private val brandDiscount = FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT)
    private val insiderFreeShipping = FreeShippingReasonAndInfo(insiderReason)
    private val settings = FakeSettings.create(definitions = setOf(CoreShipmentSetting))

    @BeforeEach
    fun setUp() {
        settings.writeSingleValue(EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020, false)
    }

    private fun stubWouldApplyDedup(retailerArg: Retailer, applies: Boolean) {
        every { freeShippingService.wouldApplyFreeShippingDedup(retailerArg, brand) } returns applies
    }

    private fun stubNonInsiderWinner(retailerArg: Retailer, reason: FreeShippingReasonAndInfo) {
        every {
            freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(retailerArg, setOf(brand))
        } returns mapOf(brandToken to reason)
    }

    private fun stubActiveInsiderWinner(reason: FreeShippingReasonAndInfo) {
        every {
            freeShippingService.getFreeShippingReason(activeInsiderRetailer, setOf(brand))
        } returns mapOf(brandToken to reason)
    }

    @Test
    fun `returns false when retailer token is null`() {
        assertThat(
            InsiderFreeShippingDedupResolver.shouldSuppressInsider(
                Retailer(token = null),
                brand,
                freeShippingService,
            ),
        ).isFalse()
    }

    @Test
    fun `returns false when dedup would not apply`() {
        stubWouldApplyDedup(retailer, applies = false)

        assertThat(
            InsiderFreeShippingDedupResolver.shouldSuppressInsider(retailer, brand, freeShippingService),
        ).isFalse()
    }

    @Test
    fun `returns true when brand wins ranking`() {
        stubWouldApplyDedup(retailer, applies = true)
        stubNonInsiderWinner(retailer, brandDiscount)

        assertThat(
            InsiderFreeShippingDedupResolver.shouldSuppressInsider(retailer, brand, freeShippingService),
        ).isTrue()
    }

    @Test
    fun `returns false when insider wins`() {
        stubWouldApplyDedup(retailer, applies = true)
        stubNonInsiderWinner(retailer, insiderFreeShipping)

        assertThat(
            InsiderFreeShippingDedupResolver.shouldSuppressInsider(retailer, brand, freeShippingService),
        ).isFalse()
    }

    @Test
    fun `returns true when non-insider faire-funded offer wins`() {
        stubWouldApplyDedup(retailer, applies = true)
        stubNonInsiderWinner(retailer, FreeShippingReasonAndInfo(FreeShippingReason.NEW_ARRIVALS_FREE_SHIPPING))

        assertThat(
            InsiderFreeShippingDedupResolver.shouldSuppressInsider(retailer, brand, freeShippingService),
        ).isTrue()
    }

    @Test
    fun `eligible retailer suppresses insider upsell when brand promo wins`() {
        stubWouldApplyDedup(eligibleRetailer, applies = true)
        stubNonInsiderWinner(eligibleRetailer, brandDiscount)

        assertThat(
            InsiderFreeShippingDedupResolver.shouldSuppressInsider(
                eligibleRetailer,
                brand,
                freeShippingService,
            ),
        ).isTrue()
    }

    @Test
    fun `eligible retailer keeps insider upsell when guaranteed free shipping wins`() {
        stubWouldApplyDedup(eligibleRetailer, applies = true)
        stubNonInsiderWinner(
            eligibleRetailer,
            FreeShippingReasonAndInfo(FreeShippingReason.GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD),
        )

        assertThat(
            InsiderFreeShippingDedupResolver.shouldSuppressInsider(
                eligibleRetailer,
                brand,
                freeShippingService,
            ),
        ).isFalse()
    }

    @Test
    fun `active insider keeps insider when guaranteed free shipping wins ranking`() {
        stubWouldApplyDedup(activeInsiderRetailer, applies = true)
        stubActiveInsiderWinner(
            FreeShippingReasonAndInfo(FreeShippingReason.GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD),
        )

        assertThat(
            InsiderFreeShippingDedupResolver.shouldSuppressInsider(
                activeInsiderRetailer,
                brand,
                freeShippingService,
            ),
        ).isFalse()
    }

    @Test
    fun `eligible retailer keeps insider upsell when insider wins`() {
        stubWouldApplyDedup(eligibleRetailer, applies = true)
        stubNonInsiderWinner(eligibleRetailer, insiderFreeShipping)

        assertThat(
            InsiderFreeShippingDedupResolver.shouldSuppressInsider(
                eligibleRetailer,
                brand,
                freeShippingService,
            ),
        ).isFalse()
    }

    @Test
    fun `active insider uses standard free shipping reason lookup`() {
        stubWouldApplyDedup(activeInsiderRetailer, applies = true)
        stubActiveInsiderWinner(brandDiscount)

        assertThat(
            InsiderFreeShippingDedupResolver.shouldSuppressInsider(
                activeInsiderRetailer,
                brand,
                freeShippingService,
            ),
        ).isTrue()
    }

    @Test
    fun `hideCompetingFreeShipping returns false when retailer token is null`() {
        assertThat(
            InsiderFreeShippingDedupResolver.shouldHideCompetingFreeShippingInBrandPromos(
                Retailer(token = null),
                brand,
                freeShippingService,
            ),
        ).isFalse()
    }

    @Test
    fun `hideCompetingFreeShipping returns true when active insider wins free shipping`() {
        stubWouldApplyDedup(activeInsiderRetailer, applies = true)
        stubActiveInsiderWinner(insiderFreeShipping)

        assertThat(
            InsiderFreeShippingDedupResolver.shouldHideCompetingFreeShippingInBrandPromos(
                activeInsiderRetailer,
                brand,
                freeShippingService,
            ),
        ).isTrue()
    }

    @Test
    fun `hideCompetingFreeShipping returns false when active insider does not win free shipping`() {
        stubWouldApplyDedup(activeInsiderRetailer, applies = true)
        stubActiveInsiderWinner(brandDiscount)

        assertThat(
            InsiderFreeShippingDedupResolver.shouldHideCompetingFreeShippingInBrandPromos(
                activeInsiderRetailer,
                brand,
                freeShippingService,
            ),
        ).isFalse()
    }

    @Test
    fun `hideCompetingFreeShipping returns false for non-insider when brand promo wins`() {
        stubWouldApplyDedup(eligibleRetailer, applies = true)
        stubNonInsiderWinner(eligibleRetailer, brandDiscount)

        assertThat(
            InsiderFreeShippingDedupResolver.shouldHideCompetingFreeShippingInBrandPromos(
                eligibleRetailer,
                brand,
                freeShippingService,
            ),
        ).isFalse()
    }

    @Test
    fun `hideCompetingFreeShipping returns true for non-candidate when insider wins`() {
        stubWouldApplyDedup(activeInsiderRetailer, applies = false)
        stubActiveInsiderWinner(insiderFreeShipping)

        assertThat(
            InsiderFreeShippingDedupResolver.shouldHideCompetingFreeShippingInBrandPromos(
                activeInsiderRetailer,
                brand,
                freeShippingService,
            ),
        ).isTrue()
    }

    @Test
    fun `hides GFS when eligible retailer keeps insider over guaranteed free shipping`() {
        stubWouldApplyDedup(eligibleRetailer, applies = true)
        stubNonInsiderWinner(
            eligibleRetailer,
            FreeShippingReasonAndInfo(FreeShippingReason.GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD),
        )

        assertThat(
            InsiderFreeShippingDedupResolver.shouldHideGuaranteedFreeShipping(
                retailer = eligibleRetailer,
                brand = brand,
                freeShippingService = freeShippingService,
                hasInsiderPdpBanner = true,
                settings = settings,
            ),
        ).isTrue()
    }

    @Test
    fun `does not hide GFS for eligible retailer without an insider banner`() {
        assertThat(
            InsiderFreeShippingDedupResolver.shouldHideGuaranteedFreeShipping(
                retailer = eligibleRetailer,
                brand = brand,
                freeShippingService = freeShippingService,
                hasInsiderPdpBanner = false,
                settings = settings,
            ),
        ).isFalse()
    }

    @Test
    fun `hides GFS when active insider wins ranking`() {
        stubWouldApplyDedup(activeInsiderRetailer, applies = true)
        stubActiveInsiderWinner(insiderFreeShipping)

        assertThat(
            InsiderFreeShippingDedupResolver.shouldHideGuaranteedFreeShipping(
                retailer = activeInsiderRetailer,
                brand = brand,
                freeShippingService = freeShippingService,
                hasInsiderPdpBanner = false,
                settings = settings,
            ),
        ).isTrue()
    }

    @Test
    fun `hides GFS when active insider would lose ranking to guaranteed free shipping`() {
        stubWouldApplyDedup(activeInsiderRetailer, applies = true)
        stubActiveInsiderWinner(
            FreeShippingReasonAndInfo(FreeShippingReason.GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD),
        )

        assertThat(
            InsiderFreeShippingDedupResolver.shouldHideGuaranteedFreeShipping(
                retailer = activeInsiderRetailer,
                brand = brand,
                freeShippingService = freeShippingService,
                hasInsiderPdpBanner = false,
                settings = settings,
            ),
        ).isTrue()
    }

    @Test
    fun `hides GFS from a single dedup applicability check`() {
        every {
            freeShippingService.wouldApplyFreeShippingDedup(activeInsiderRetailer, brand)
        } returnsMany listOf(true, false)
        stubActiveInsiderWinner(insiderFreeShipping)

        assertThat(
            InsiderFreeShippingDedupResolver.shouldHideGuaranteedFreeShipping(
                retailer = activeInsiderRetailer,
                brand = brand,
                freeShippingService = freeShippingService,
                hasInsiderPdpBanner = false,
                settings = settings,
            ),
        ).isTrue()
    }

    @Test
    fun `does not hide GFS when brand promo wins`() {
        stubWouldApplyDedup(activeInsiderRetailer, applies = true)
        stubActiveInsiderWinner(brandDiscount)

        assertThat(
            InsiderFreeShippingDedupResolver.shouldHideGuaranteedFreeShipping(
                retailer = activeInsiderRetailer,
                brand = brand,
                freeShippingService = freeShippingService,
                hasInsiderPdpBanner = false,
                settings = settings,
            ),
        ).isFalse()
    }

    @Test
    fun `does not hide GFS when exclude GFS from dedup is on`() {
        settings.writeSingleValue(EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020, true)
        stubWouldApplyDedup(activeInsiderRetailer, applies = true)
        stubActiveInsiderWinner(insiderFreeShipping)

        assertThat(
            InsiderFreeShippingDedupResolver.shouldHideGuaranteedFreeShipping(
                retailer = activeInsiderRetailer,
                brand = brand,
                freeShippingService = freeShippingService,
                hasInsiderPdpBanner = false,
                settings = settings,
            ),
        ).isFalse()
    }
}
