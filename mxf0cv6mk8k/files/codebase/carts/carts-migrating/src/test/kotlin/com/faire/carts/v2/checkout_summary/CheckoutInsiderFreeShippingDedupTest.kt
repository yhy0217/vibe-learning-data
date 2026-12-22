package com.faire.carts.v2.checkout_summary

import com.faire.carts.InsiderCheckoutMessage
import com.faire.carts.InsiderMessageKind
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.orders.CalculatedBrandOrderFixture
import com.faire.orders.CalculatedOrder
import com.faire.orders.CalculatedOrderTestFixtures
import com.faire.proto.data.Brand
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Retailer
import com.faire.shipments.BrandCartAmounts
import com.faire.shipments.FreeShippingReasonAndInfo
import com.faire.shipments.FreeShippingService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INSIDER)
internal class CheckoutInsiderFreeShippingDedupTest {
    private val freeShippingService = mockk<FreeShippingService>()

    private val brandToken = Token.generate<BRAND>()
    private val retailer = Retailer(token = Token.generate<RETAILER>().id, country = "US", currency = "USD")
    private val brand = Brand(token = brandToken.id)
    private val itemTotal = moneyOf(100_00L, "USD")
    private val insiderUpsellMessage = InformationMessage(type = InformationMessage.Type.INSIDER_UPSELL)
    private val unpaidNoticeMessage = InformationMessage(type = InformationMessage.Type.INSIDER_UNPAID_NOTICE)

    @Test
    fun `does not suppress non-free-shipping message types`() {
        assertThat(
            CheckoutInsiderFreeShippingDedup.shouldSuppressInsiderInformationMessage(
                message = unpaidNoticeMessage,
                retailer = retailer,
                brands = mapOf(brandToken to brand),
                itemTotalByBrand = mapOf(brandToken to itemTotal),
                hasAnyBrandWithInsiderFreeShippingApplied = false,
                freeShippingService = freeShippingService,
            ),
        ).isFalse()
    }

    @Test
    fun `does not suppress when dedup would not apply`() {
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns false

        assertThat(
            CheckoutInsiderFreeShippingDedup.shouldSuppressInsiderInformationMessage(
                message = insiderUpsellMessage,
                retailer = retailer,
                brands = mapOf(brandToken to brand),
                itemTotalByBrand = mapOf(brandToken to itemTotal),
                hasAnyBrandWithInsiderFreeShippingApplied = false,
                freeShippingService = freeShippingService,
            ),
        ).isFalse()
    }

    @Test
    fun `suppresses when brand free shipping wins`() {
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns true
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(retailer, any<Map<Brand, BrandCartAmounts>>())
        } returns mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT))

        assertThat(
            CheckoutInsiderFreeShippingDedup.shouldSuppressInsiderInformationMessage(
                message = insiderUpsellMessage,
                retailer = retailer,
                brands = mapOf(brandToken to brand),
                itemTotalByBrand = mapOf(brandToken to itemTotal),
                hasAnyBrandWithInsiderFreeShippingApplied = false,
                freeShippingService = freeShippingService,
            ),
        ).isTrue()
    }

    @Test
    fun `suppresses insider under threshold message when brand free shipping wins`() {
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns true
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(retailer, any<Map<Brand, BrandCartAmounts>>())
        } returns mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT))

        assertThat(
            CheckoutInsiderFreeShippingDedup.shouldSuppressInsiderInformationMessage(
                message = InformationMessage(type = InformationMessage.Type.INSIDER_UNDER_THRESHOLD),
                retailer = retailer,
                brands = mapOf(brandToken to brand),
                itemTotalByBrand = mapOf(brandToken to itemTotal),
                hasAnyBrandWithInsiderFreeShippingApplied = false,
                freeShippingService = freeShippingService,
            ),
        ).isTrue()
    }

    @Test
    fun `suppresses enrollment checkbox upsell when brand free shipping wins`() {
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns true
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(retailer, any<Map<Brand, BrandCartAmounts>>())
        } returns mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT))

        assertThat(
            CheckoutInsiderFreeShippingDedup.shouldSuppressInsiderInformationMessage(
                message = InformationMessage(type = InformationMessage.Type.INSIDER_ENROLLMENT_UPSELL_WITH_CHECKBOX),
                retailer = retailer,
                brands = mapOf(brandToken to brand),
                itemTotalByBrand = mapOf(brandToken to itemTotal),
                hasAnyBrandWithInsiderFreeShippingApplied = false,
                freeShippingService = freeShippingService,
            ),
        ).isTrue()
    }

    @Test
    fun `still suppresses insider under threshold when brand free shipping wins even if insider is applied elsewhere`() {
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns true
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(retailer, any<Map<Brand, BrandCartAmounts>>())
        } returns mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT))

        assertThat(
            CheckoutInsiderFreeShippingDedup.shouldSuppressInsiderInformationMessage(
                message = InformationMessage(type = InformationMessage.Type.INSIDER_UNDER_THRESHOLD),
                retailer = retailer,
                brands = mapOf(brandToken to brand),
                itemTotalByBrand = mapOf(brandToken to itemTotal),
                hasAnyBrandWithInsiderFreeShippingApplied = true,
                freeShippingService = freeShippingService,
            ),
        ).isTrue()
    }

    @Test
    fun `does not suppress unlocked insider upsell when insider free shipping is already applied on the order`() {
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns true
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(retailer, any<Map<Brand, BrandCartAmounts>>())
        } returns mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT))

        assertThat(
            CheckoutInsiderFreeShippingDedup.shouldSuppressInsiderInformationMessage(
                message = insiderUpsellMessage,
                retailer = retailer,
                brands = mapOf(brandToken to brand),
                itemTotalByBrand = mapOf(brandToken to itemTotal),
                hasAnyBrandWithInsiderFreeShippingApplied = true,
                freeShippingService = freeShippingService,
            ),
        ).isFalse()
    }

    @Test
    fun `does not suppress when insider free shipping wins`() {
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns true
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(retailer, any<Map<Brand, BrandCartAmounts>>())
        } returns mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING))

        assertThat(
            CheckoutInsiderFreeShippingDedup.shouldSuppressInsiderInformationMessage(
                message = insiderUpsellMessage,
                retailer = retailer,
                brands = mapOf(brandToken to brand),
                itemTotalByBrand = mapOf(brandToken to itemTotal),
                hasAnyBrandWithInsiderFreeShippingApplied = false,
                freeShippingService = freeShippingService,
            ),
        ).isFalse()
    }

    @Test
    fun `does not suppress mixed cart when insider free shipping still wins for another brand`() {
        val otherBrandToken = Token.generate<BRAND>()
        val otherBrand = Brand(token = otherBrandToken.id)

        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns true
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, otherBrand) } returns false
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(retailer, any<Map<Brand, BrandCartAmounts>>())
        } returns mapOf(
            brandToken to FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT),
            otherBrandToken to FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING),
        )

        assertThat(
            CheckoutInsiderFreeShippingDedup.shouldSuppressInsiderInformationMessage(
                message = InformationMessage(type = InformationMessage.Type.INSIDER_ENROLLMENT_UPSELL_WITH_CHECKBOX),
                retailer = retailer,
                brands = mapOf(brandToken to brand, otherBrandToken to otherBrand),
                itemTotalByBrand = mapOf(brandToken to itemTotal, otherBrandToken to itemTotal),
                hasAnyBrandWithInsiderFreeShippingApplied = false,
                freeShippingService = freeShippingService,
            ),
        ).isFalse()
    }

    @Test
    fun `drops a suppressed candidate`() {
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns true
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(retailer, any<Map<Brand, BrandCartAmounts>>())
        } returns mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT))

        assertThat(dropIfSuppressed(insiderUpsellMessage, orderFreeShippingReason = null)).isNull()
    }

    @Test
    fun `keeps an Insider upsell when the order already has insider free shipping`() {
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns true
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(retailer, any<Map<Brand, BrandCartAmounts>>())
        } returns mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT))

        val candidate = InsiderCheckoutMessage(insiderUpsellMessage, InsiderMessageKind.FREE_SHIPPING_APPLIED)

        assertThat(
            CheckoutInsiderFreeShippingDedup.dropIfSuppressed(
                candidate = candidate,
                retailer = retailer,
                brands = mapOf(brandToken to brand),
                itemTotalByBrand = mapOf(brandToken to itemTotal),
                calculatedOrder = calculatedOrder(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING),
                freeShippingService = freeShippingService,
            ),
        ).isEqualTo(candidate)
    }

    @Test
    fun `returns no message when there is no candidate`() {
        assertThat(
            CheckoutInsiderFreeShippingDedup.dropIfSuppressed(
                candidate = null,
                retailer = retailer,
                brands = mapOf(brandToken to brand),
                itemTotalByBrand = mapOf(brandToken to itemTotal),
                calculatedOrder = calculatedOrder(orderFreeShippingReason = null),
                freeShippingService = freeShippingService,
            ),
        ).isNull()
    }

    private fun dropIfSuppressed(
        message: InformationMessage,
        orderFreeShippingReason: FreeShippingReason?,
    ): InsiderCheckoutMessage? {
        return CheckoutInsiderFreeShippingDedup.dropIfSuppressed(
            candidate = InsiderCheckoutMessage(message, InsiderMessageKind.ENROLLMENT_UPSELL),
            retailer = retailer,
            brands = mapOf(brandToken to brand),
            itemTotalByBrand = mapOf(brandToken to itemTotal),
            calculatedOrder = calculatedOrder(orderFreeShippingReason),
            freeShippingService = freeShippingService,
        )
    }

    private fun calculatedOrder(orderFreeShippingReason: FreeShippingReason?): CalculatedOrder {
        return CalculatedOrderTestFixtures.calculatedOrderWithSubtotals(
            retailerToken = retailer.token!!.toToken<RETAILER>(),
            displayCurrency = CurrencyUnit.USD,
            brands = mapOf(
                brandToken to CalculatedBrandOrderFixture(
                    subtotal = itemTotal,
                    freeShippingReason = orderFreeShippingReason,
                ),
            ),
        )
    }
}
