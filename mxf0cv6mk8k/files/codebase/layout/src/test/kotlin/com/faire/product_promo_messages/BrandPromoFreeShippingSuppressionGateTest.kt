package com.faire.product_promo_messages

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Brand
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason.BRAND_DISCOUNT
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Style
import com.faire.proto.data.Membership
import com.faire.proto.data.Retailer
import com.faire.shipments.FreeShippingReasonAndInfo
import com.faire.shipments.FreeShippingService
import com.faire.shipments.InsiderFreeShippingDedupResolver
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class BrandPromoFreeShippingSuppressionGateTest {
    private val freeShippingService = mockk<FreeShippingService>()

    private val retailer = Retailer(token = Token.generate<RETAILER>().id, country = "USA", currency = "USD")
    private val activeInsiderRetailer = retailer.copy(
        memberships = listOf(Membership(type = Membership.Type.SELECT, active = true)),
    )
    private val brand = Brand(token = Token.generate<BRAND>().id, name = "Test Brand")
    private val universalInsiderBanner = InformationMessage(style = Style.REGULAR)
    private val verboseInsiderBanner = InformationMessage(style = Style.PROMO)

    @BeforeEach
    fun setUp() {
        // No competing dedup winner and dedup inapplicable by default; individual tests override whichever
        // stub their scenario depends on.
        every { freeShippingService.getFreeShippingReason(any(), any()) } returns mapOf()
        every { freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(any(), any()) } returns mapOf()
        every { freeShippingService.wouldApplyFreeShippingDedup(any(), any()) } returns false
        every { freeShippingService.wouldApplyFreeShippingDedupByBrand(any(), any()) } answers {
            secondArg<Set<Brand>>().associate { brand ->
                brand.token!!.toToken<BRAND>() to freeShippingService.wouldApplyFreeShippingDedup(firstArg(), brand)
            }
        }
    }

    @Test
    fun `hides when the caller explicitly requests it, regardless of everything else`() {
        assertThat(
            shouldHide(hideBrandPromoFreeShippingRequested = true, retailer = null, insiderBanner = null),
        ).isTrue()
    }

    @Test
    fun `hides when another effective free shipping message is already shown`() {
        assertThat(
            shouldHide(hasEffectiveFreeShippingMessages = true, retailer = null, insiderBanner = null),
        ).isTrue()
    }

    @Test
    fun `hides when a guaranteed free shipping message is already shown`() {
        assertThat(
            shouldHide(hasGuaranteedFreeShippingMessage = true, retailer = null, insiderBanner = null),
        ).isTrue()
    }

    @Test
    fun `hides when Insider wins the dedup ranking against the brand promo`() {
        every { freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(retailer, setOf(brand)) } returns
            mapOf(brand.token!!.toToken<BRAND>() to FreeShippingReasonAndInfo(INSIDER_MEMBERSHIP_XB_SHIPPING))

        assertThat(
            shouldHide(retailer = retailer, insiderBanner = null),
        ).isTrue()
    }

    @Test
    fun `does not hide when a non-Insider reason wins the dedup ranking and there is no insider banner`() {
        every { freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(retailer, setOf(brand)) } returns
            mapOf(brand.token!!.toToken<BRAND>() to FreeShippingReasonAndInfo(BRAND_DISCOUNT))

        assertThat(
            shouldHide(retailer = retailer, insiderBanner = null),
        ).isFalse()
    }

    @Test
    fun `does not hide for a verbose PROMO-style insider banner`() {
        assertThat(
            shouldHide(retailer = retailer, insiderBanner = verboseInsiderBanner),
        ).isFalse()
    }

    @Test
    fun `hides for a universal insider banner when the retailer is an active Insider`() {
        assertThat(
            shouldHide(retailer = activeInsiderRetailer, insiderBanner = universalInsiderBanner),
        ).isTrue()
    }

    @Test
    fun `hides for a universal insider banner when the retailer is not enrolled and dedup does not apply`() {
        assertThat(
            shouldHide(retailer = retailer, insiderBanner = universalInsiderBanner),
        ).isTrue()
    }

    @Test
    fun `does not hide for a universal insider banner when dedup suppresses Insider in favor of the brand promo`() {
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns true
        every { freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(retailer, setOf(brand)) } returns
            mapOf(brand.token!!.toToken<BRAND>() to FreeShippingReasonAndInfo(BRAND_DISCOUNT))

        assertThat(
            shouldHide(retailer = retailer, insiderBanner = universalInsiderBanner),
        ).isFalse()
    }

    @Test
    fun `does not hide for a logged-out retailer`() {
        assertThat(
            shouldHide(retailer = null, insiderBanner = universalInsiderBanner),
        ).isFalse()
    }

    @Test
    fun `does not rank a brand without batched dedup inputs, which has no Insider free shipping`() {
        every { freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(any(), any()) } throws
            IllegalStateException("must not be called")

        val hides = BrandPromoFreeShippingSuppressionGate.shouldHide(
            hideBrandPromoFreeShippingRequested = false,
            hasEffectiveFreeShippingMessages = false,
            hasGuaranteedFreeShippingMessage = false,
            retailer = retailer,
            insiderBannerStyle = null,
            dedup = null,
        )

        assertThat(hides).isFalse()
    }

    private fun shouldHide(
        hideBrandPromoFreeShippingRequested: Boolean = false,
        hasEffectiveFreeShippingMessages: Boolean = false,
        hasGuaranteedFreeShippingMessage: Boolean = false,
        retailer: Retailer?,
        insiderBanner: InformationMessage?,
    ): Boolean {
        val productPageHides = BrandPromoFreeShippingSuppressionGate.shouldHide(
            hideBrandPromoFreeShippingRequested = hideBrandPromoFreeShippingRequested,
            hasEffectiveFreeShippingMessages = hasEffectiveFreeShippingMessages,
            hasGuaranteedFreeShippingMessage = hasGuaranteedFreeShippingMessage,
            retailer = retailer,
            brand = brand,
            insiderBanner = insiderBanner,
            freeShippingService = freeShippingService,
        )
        val batchedHides = BrandPromoFreeShippingSuppressionGate.shouldHide(
            hideBrandPromoFreeShippingRequested = hideBrandPromoFreeShippingRequested,
            hasEffectiveFreeShippingMessages = hasEffectiveFreeShippingMessages,
            hasGuaranteedFreeShippingMessage = hasGuaranteedFreeShippingMessage,
            retailer = retailer,
            insiderBannerStyle = insiderBanner?.style,
            dedup = retailer?.let {
                InsiderFreeShippingDedupResolver.dedupByBrand(it, setOf(brand), freeShippingService)[brand.token!!.toToken()]
            },
        )
        assertThat(batchedHides).isEqualTo(productPageHides)
        return productPageHides
    }
}
