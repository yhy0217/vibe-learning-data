package com.faire.brand.banner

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
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandPageFreeShippingDedupResolverTest {
    private val freeShippingService = mockk<FreeShippingService>()

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val eligibleRetailer = Retailer(token = retailerToken.id)
    private val activeInsiderRetailer = Retailer(
        token = retailerToken.id,
        memberships = listOf(Membership(type = Membership.Type.SELECT, active = true)),
    )
    private val brand = Brand(token = brandToken.id)

    private val insiderReason = CoreInsiderBenefitService.ALL_INSIDER_FREE_SHIPPING_REASONS.first()
    private val insiderWinner = FreeShippingReasonAndInfo(insiderReason)
    private val brandWinner = FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT)
    private val guaranteedFreeShippingWinner = FreeShippingReasonAndInfo(
        FreeShippingReason.GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD,
    )
    private val settings = FakeSettings.create(definitions = setOf(CoreShipmentSetting))

    @BeforeEach
    fun setUp() {
        settings.writeSingleValue(EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020, false)
    }

    private fun stubCandidate(retailer: Retailer, applies: Boolean) {
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns applies
    }

    private fun stubNonInsiderWinner(retailer: Retailer, reason: FreeShippingReasonAndInfo) {
        every {
            freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(retailer, setOf(brand))
        } returns mapOf(brandToken to reason)
    }

    private fun stubActiveInsiderWinner(reason: FreeShippingReasonAndInfo) {
        every {
            freeShippingService.getFreeShippingReason(activeInsiderRetailer, setOf(brand))
        } returns mapOf(brandToken to reason)
    }

    @Test
    fun `returns null when retailer is null`() {
        assertThat(BrandPageFreeShippingDedupResolver.resolve(null, brand, freeShippingService, settings)).isNull()
    }

    @Test
    fun `suppresses insider card when brand promo wins for eligible retailer`() {
        stubCandidate(eligibleRetailer, applies = true)
        stubNonInsiderWinner(eligibleRetailer, brandWinner)

        val decision = BrandPageFreeShippingDedupResolver.resolve(
            eligibleRetailer,
            brand,
            freeShippingService,
            settings,
        )

        assertThat(decision).isEqualTo(
            BrandPageFreeShippingDedupResolver.Decision(
                hideBrandPromoFreeShipping = false,
                suppressInsiderCard = true,
                hideFaireFundedFreeShipping = false,
            ),
        )
    }

    @Test
    fun `hides brand promo free shipping and keeps insider card when insider T0 wins for enrolled retailer`() {
        stubCandidate(activeInsiderRetailer, applies = true)
        stubActiveInsiderWinner(insiderWinner)

        val decision =
            BrandPageFreeShippingDedupResolver.resolve(activeInsiderRetailer, brand, freeShippingService, settings)

        assertThat(decision).isEqualTo(
            BrandPageFreeShippingDedupResolver.Decision(
                hideBrandPromoFreeShipping = true,
                suppressInsiderCard = false,
                hideFaireFundedFreeShipping = true,
            ),
        )
    }

    @Test
    fun `suppresses insider card when brand promo is the better deal for enrolled retailer`() {
        stubCandidate(activeInsiderRetailer, applies = true)
        stubActiveInsiderWinner(brandWinner)

        val decision =
            BrandPageFreeShippingDedupResolver.resolve(activeInsiderRetailer, brand, freeShippingService, settings)

        assertThat(decision).isEqualTo(
            BrandPageFreeShippingDedupResolver.Decision(
                hideBrandPromoFreeShipping = false,
                suppressInsiderCard = true,
                hideFaireFundedFreeShipping = false,
            ),
        )
    }

    @Test
    fun `does not suppress insider card for a non-candidate`() {
        stubCandidate(activeInsiderRetailer, applies = false)
        stubActiveInsiderWinner(insiderWinner)

        val decision =
            BrandPageFreeShippingDedupResolver.resolve(activeInsiderRetailer, brand, freeShippingService, settings)

        assertThat(decision).isEqualTo(
            BrandPageFreeShippingDedupResolver.Decision(
                hideBrandPromoFreeShipping = true,
                suppressInsiderCard = false,
                hideFaireFundedFreeShipping = true,
            ),
        )
    }

    @Test
    fun `suppresses insider card when guaranteed free shipping wins and exclude GFS is off`() {
        stubCandidate(activeInsiderRetailer, applies = true)
        stubActiveInsiderWinner(guaranteedFreeShippingWinner)

        val decision =
            BrandPageFreeShippingDedupResolver.resolve(activeInsiderRetailer, brand, freeShippingService, settings)

        assertThat(decision).isEqualTo(
            BrandPageFreeShippingDedupResolver.Decision(
                hideBrandPromoFreeShipping = false,
                suppressInsiderCard = true,
                hideFaireFundedFreeShipping = false,
            ),
        )
    }

    @Test
    fun `does not suppress insider card for a GFS winner when exclude GFS is on`() {
        settings.writeSingleValue(EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020, true)
        stubCandidate(activeInsiderRetailer, applies = true)
        stubActiveInsiderWinner(guaranteedFreeShippingWinner)

        val decision =
            BrandPageFreeShippingDedupResolver.resolve(activeInsiderRetailer, brand, freeShippingService, settings)

        assertThat(decision).isEqualTo(
            BrandPageFreeShippingDedupResolver.Decision(
                hideBrandPromoFreeShipping = false,
                suppressInsiderCard = false,
                hideFaireFundedFreeShipping = false,
            ),
        )
    }
}
