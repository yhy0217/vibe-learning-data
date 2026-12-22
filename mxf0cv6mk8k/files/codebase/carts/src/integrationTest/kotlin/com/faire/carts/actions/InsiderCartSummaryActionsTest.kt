package com.faire.carts.actions

import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.Country.USA
import com.faire.brand.promos.discountMatchType
import com.faire.brands.BrandEvent
import com.faire.carts.CalculatedOrderStub
import com.faire.carts.DutiesAndTaxesType.Companion.ESTIMATED_BROKERAGE_FEES
import com.faire.carts.DutiesAndTaxesType.Companion.LANDED_COST
import com.faire.carts.MembershipTestUtils
import com.faire.carts.SeededBrandCart
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.migrating.CartsMigratingSetting.ENABLE_COMBINED_DTFS_UX_260727
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.orders.CalculatedBrandOrderFixture
import com.faire.orders.CalculatedTaxItem
import com.faire.orders.EvaluatedBrandDiscount
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.LineItemStyle
import com.faire.proto.data.Membership
import com.faire.proto.data.OrderSummaryLineItem
import com.faire.proto.data.ProtoDutiesTaxesFees
import com.faire.proto.data.ProtoEstimatedBrandTaxDetails
import com.faire.proto.data.TaxDetail
import com.faire.proto.data.TaxItem
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.retailers.insider.MembershipEligibility.NAM_V4_LOW
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SUBTOTAL_CENTS = 150_00L
private const val SHIPPING_CENTS = 15_00L
private const val BROKERAGE_CENTS = 5_00L
private const val TAX_CENTS = 30_00L
private const val MIXED_DTF_MESSAGE = "Review the order details to see how duties and fees " +
    "will be handled per brand in this order."
private const val EST_FEES_LINE_NAME = "Est. fees"
private const val IMPORT_DUTIES_TOOLTIP =
    "Faire covers import duties for Insider members. " +
        "We’ll apply a discount when your order ships to cover the cost."

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class InsiderCartSummaryActionsTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var membershipUtils: MembershipTestUtils

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var calculatedOrderStub: CalculatedOrderStub

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_COMBINED_DTFS_UX_260727, true)
        retailerUser = retailerUserTesterFactory.create(country = USA, currency = USD).setRetailerAddress(USA_ADDRESS)
        membershipUtils.configureAllMembershipBuckets()
    }

    @Test
    fun `active insider sees insider free shipping in cart summary general brand and per-brand line items`() {
        enrollActiveInsider()
        val brandCart = seedBrandCart()
        addInsiderBenefits(brandCart, hasFreeDuties = false)
        calculatedOrderStub.stubCalculatedOrder(
            retailerUser.retailerToken,
            brandCart,
            insiderBrandOrder(),
            destinationCountry = ISO3166Alpha3.USA,
        )

        val summary = retailerUser.getCartSummary(
            brandTokens = listOf(brandCart.brandToken.id),
            loadStrategy = LoadStrategy.FULL,
        )

        assertLineItems(
            summary.cartSummary!!.generalLineItems,
            Triple("Subtotal", "$150.00", LineItemStyle.SUB_TOTAL),
            Triple("Insider shipping", "Free", LineItemStyle.INSIDER_BENEFIT),
        )
        assertLineItems(
            summary.brandCartSummaries.getValue(brandCart.brandToken.id).orderSummaryLineItems,
            Triple("Item total", "$150.00", LineItemStyle.SUB_TOTAL),
            Triple("Insider shipping", "Free", LineItemStyle.INSIDER_BENEFIT),
            Triple("Order total", "$150.00", LineItemStyle.TOTAL),
        )
        val brandLines = summary.cartSummary!!.brandLineItems.filter { it.brandToken == brandCart.brandToken.id }
        assertThat(brandLines.map { it.name to it.style })
            .containsExactlyInAnyOrder("Brand ${brandCart.brandToken.id}" to LineItemStyle.SUB_TOTAL)
    }

    @Test
    fun `active insider with one eligible brand of two does not get insider free shipping in general line items`() {
        enrollActiveInsider()
        val eligibleBrandCart = seedBrandCart()
        val otherBrandCart = seedBrandCart()
        addInsiderBenefits(eligibleBrandCart, hasFreeDuties = false)
        calculatedOrderStub.stubCalculatedOrder(
            retailerUser.retailerToken,
            mapOf(
                eligibleBrandCart to insiderBrandOrder(),
                otherBrandCart to CalculatedBrandOrderFixture(
                    subtotal = moneyOf(SUBTOTAL_CENTS, USD),
                    shippingCost = moneyOf(SHIPPING_CENTS, USD),
                    estimatedShipmentCost = moneyOf(SHIPPING_CENTS, USD),
                ),
            ),
            destinationCountry = ISO3166Alpha3.USA,
        )

        val summary = retailerUser.getCartSummary(
            brandTokens = listOf(eligibleBrandCart.brandToken.id, otherBrandCart.brandToken.id),
            loadStrategy = LoadStrategy.FULL,
        )

        assertLineItems(
            summary.cartSummary!!.generalLineItems,
            Triple("Subtotal", "$300.00", LineItemStyle.SUB_TOTAL),
            Triple("Est. shipping", "$15.00", LineItemStyle.SHIPPING_ESTIMATE),
        )
        assertLineItems(
            summary.brandCartSummaries.getValue(eligibleBrandCart.brandToken.id).orderSummaryLineItems,
            Triple("Item total", "$150.00", LineItemStyle.SUB_TOTAL),
            Triple("Insider shipping", "Free", LineItemStyle.INSIDER_BENEFIT),
            Triple("Order total", "$150.00", LineItemStyle.TOTAL),
        )
        assertLineItems(
            summary.brandCartSummaries.getValue(otherBrandCart.brandToken.id).orderSummaryLineItems,
            Triple("Item total", "$150.00", LineItemStyle.SUB_TOTAL),
            Triple("Est. shipping", "$15.00", LineItemStyle.SHIPPING_ESTIMATE),
            Triple("Order total", "$165.00", LineItemStyle.TOTAL),
        )
        val insiderBrandLines = summary.cartSummary!!.brandLineItems
            .filter { it.brandToken == eligibleBrandCart.brandToken.id }
        assertThat(insiderBrandLines.map { it.name to it.style }).contains(
            "Insider shipping" to LineItemStyle.INSIDER_BENEFIT,
        )
        val otherBrandLines = summary.cartSummary!!.brandLineItems.filter { it.brandToken == otherBrandCart.brandToken.id }
        assertThat(otherBrandLines.map { it.style }).doesNotContain(LineItemStyle.INSIDER_BENEFIT)
    }

    @Test
    fun `active insider with all brands eligible sees insider free shipping in general line items`() {
        enrollActiveInsider()
        val brandCart1 = seedBrandCart()
        val brandCart2 = seedBrandCart()
        addInsiderBenefits(brandCart1, hasFreeDuties = false)
        addInsiderBenefits(brandCart2, hasFreeDuties = false)
        calculatedOrderStub.stubCalculatedOrder(
            retailerUser.retailerToken,
            mapOf(
                brandCart1 to insiderBrandOrder(),
                brandCart2 to insiderBrandOrder(),
            ),
            destinationCountry = ISO3166Alpha3.USA,
        )

        val summary = retailerUser.getCartSummary(
            brandTokens = listOf(brandCart1.brandToken.id, brandCart2.brandToken.id),
            loadStrategy = LoadStrategy.FULL,
        )

        assertLineItems(
            summary.cartSummary!!.generalLineItems,
            Triple("Subtotal", "$300.00", LineItemStyle.SUB_TOTAL),
            Triple("Insider shipping", "Free", LineItemStyle.INSIDER_BENEFIT),
        )
        assertThat(summary.cartSummary!!.hasFreeShippingForAllBrands).isTrue()
        assertThat(listOf(brandCart1, brandCart2)).allSatisfy { brandCart ->
            val brandToken = brandCart.brandToken.id
            assertThat(summary.brandCartSummaries).containsKey(brandToken)
            assertLineItems(
                summary.brandCartSummaries.getValue(brandToken).orderSummaryLineItems,
                Triple("Item total", "$150.00", LineItemStyle.SUB_TOTAL),
                Triple("Insider shipping", "Free", LineItemStyle.INSIDER_BENEFIT),
                Triple("Order total", "$150.00", LineItemStyle.TOTAL),
            )
        }
    }

    @Test
    fun `active insider eligible for free duties sees insider duties in brand and per-brand line items`() {
        enrollActiveInsider()
        val brandCart = seedBrandCart()
        addInsiderBenefits(brandCart, hasFreeDuties = true)
        calculatedOrderStub.stubCalculatedOrder(
            retailerUser.retailerToken,
            mapOf(
                brandCart to insiderBrandOrder().copy(freeDutiesReason = BrandOrder.FreeDutiesReason.INSIDER_FREE_DUTIES),
            ),
            dutiesTaxesFees = ProtoDutiesTaxesFees(
                estimatedByBrandToken = mapOf(
                    brandCart.brandToken.id to estimatedBrandTaxDetails(),
                ),
                upfrontDtfBrandTokens = listOf(brandCart.brandToken.id),
            ),
            destinationCountry = ISO3166Alpha3.USA,
        )

        val summary = retailerUser.getCartSummary(
            brandTokens = listOf(brandCart.brandToken.id),
            loadStrategy = LoadStrategy.FULL,
        )

        val insiderDutiesBrandLine = summary.cartSummary!!.brandLineItems.single { it.name == "Insider duties" }
        assertThat(insiderDutiesBrandLine.value_).isEqualTo("Free")
        assertThat(insiderDutiesBrandLine.valueMoney).isNull()
        assertThat(insiderDutiesBrandLine.style).isEqualTo(LineItemStyle.INSIDER_BENEFIT)
        assertThat(insiderDutiesBrandLine.tooltipText).isEqualTo(IMPORT_DUTIES_TOOLTIP)
        assertThat(summary.cartSummary!!.generalLineItems.map { it.name }).doesNotContain("Insider duties")
        assertLineItems(
            summary.cartSummary!!.generalLineItems.filterNot { it.name == EST_FEES_LINE_NAME },
            Triple("Subtotal", "$150.00", LineItemStyle.SUB_TOTAL),
            Triple("Insider shipping", "Free", LineItemStyle.INSIDER_BENEFIT),
        )
        assertCombinedDtfLine(summary.cartSummary!!.generalLineItems.single { it.name == EST_FEES_LINE_NAME }, expectedCents = BROKERAGE_CENTS)
        val perBrandLineItems = summary.brandCartSummaries.getValue(brandCart.brandToken.id).orderSummaryLineItems
        assertLineItems(
            perBrandLineItems.filterNot { it.name == EST_FEES_LINE_NAME },
            Triple("Item total", "$150.00", LineItemStyle.SUB_TOTAL),
            Triple("Insider shipping", "Free", LineItemStyle.INSIDER_BENEFIT),
            Triple("Insider duties", "Free", LineItemStyle.INSIDER_BENEFIT),
            Triple("Order total", "$150.00", LineItemStyle.TOTAL),
        )
        assertCombinedDtfLine(perBrandLineItems.single { it.name == EST_FEES_LINE_NAME }, expectedCents = BROKERAGE_CENTS)
        assertThat(summary.cartSummary!!.generalLineItems.map { it.name } + perBrandLineItems.map { it.name })
            .doesNotContain("Billed separately by carrier")
    }

    @Test
    fun `active insider eligible for free duties on all brands sees insider duties in per-brand line items`() {
        enrollActiveInsider()
        val brandCart1 = seedBrandCart()
        val brandCart2 = seedBrandCart()
        addInsiderBenefits(brandCart1, hasFreeDuties = true)
        addInsiderBenefits(brandCart2, hasFreeDuties = true)
        val freeDutiesOrder = insiderBrandOrder().copy(
            freeDutiesReason = BrandOrder.FreeDutiesReason.INSIDER_FREE_DUTIES,
        )
        calculatedOrderStub.stubCalculatedOrder(
            retailerUser.retailerToken,
            mapOf(brandCart1 to freeDutiesOrder, brandCart2 to freeDutiesOrder),
            dutiesTaxesFees = ProtoDutiesTaxesFees(
                estimatedByBrandToken = mapOf(
                    brandCart1.brandToken.id to estimatedBrandTaxDetails(),
                    brandCart2.brandToken.id to estimatedBrandTaxDetails(),
                ),
                upfrontDtfBrandTokens = listOf(brandCart1.brandToken.id, brandCart2.brandToken.id),
            ),
            destinationCountry = ISO3166Alpha3.USA,
        )

        val summary = retailerUser.getCartSummary(
            brandTokens = listOf(brandCart1.brandToken.id, brandCart2.brandToken.id),
            loadStrategy = LoadStrategy.FULL,
        )

        assertLineItems(
            summary.cartSummary!!.generalLineItems.filterNot { it.name == EST_FEES_LINE_NAME },
            Triple("Subtotal", "$300.00", LineItemStyle.SUB_TOTAL),
            Triple("Insider shipping", "Free", LineItemStyle.INSIDER_BENEFIT),
        )
        assertCombinedDtfLine(
            summary.cartSummary!!.generalLineItems.single { it.name == EST_FEES_LINE_NAME },
            expectedCents = BROKERAGE_CENTS * 2,
        )
        assertThat(listOf(brandCart1, brandCart2)).allSatisfy { brandCart ->
            val brandToken = brandCart.brandToken.id
            val insiderDutiesLines = summary.cartSummary!!.brandLineItems
                .filter { it.brandToken == brandToken && it.name == "Insider duties" }
            assertThat(insiderDutiesLines).singleElement().satisfies { insiderDutiesLine ->
                assertThat(insiderDutiesLine.value_).isEqualTo("Free")
                assertThat(insiderDutiesLine.style).isEqualTo(LineItemStyle.INSIDER_BENEFIT)
                assertThat(insiderDutiesLine.tooltipText).isEqualTo(IMPORT_DUTIES_TOOLTIP)
            }
            assertThat(summary.brandCartSummaries).containsKey(brandToken)
            val perBrandLineItems = summary.brandCartSummaries.getValue(brandToken).orderSummaryLineItems
            assertLineItems(
                perBrandLineItems.filterNot { it.name == EST_FEES_LINE_NAME },
                Triple("Item total", "$150.00", LineItemStyle.SUB_TOTAL),
                Triple("Insider shipping", "Free", LineItemStyle.INSIDER_BENEFIT),
                Triple("Insider duties", "Free", LineItemStyle.INSIDER_BENEFIT),
                Triple("Order total", "$150.00", LineItemStyle.TOTAL),
            )
            val feeLines = perBrandLineItems.filter { it.name == EST_FEES_LINE_NAME }
            assertThat(feeLines).singleElement().satisfies { feeLine ->
                assertCombinedDtfLine(feeLine, expectedCents = BROKERAGE_CENTS)
            }
        }
    }

    @Test
    fun `active insider eligible for free duties on some brands sees insider duties only for eligible brand`() {
        enrollActiveInsider()
        val eligibleBrandCart = seedBrandCart()
        val otherBrandCart = seedBrandCart()
        addInsiderBenefits(eligibleBrandCart, hasFreeDuties = true)
        addInsiderBenefits(otherBrandCart, hasFreeDuties = false)
        calculatedOrderStub.stubCalculatedOrder(
            retailerUser.retailerToken,
            mapOf(
                eligibleBrandCart to insiderBrandOrder().copy(
                    freeDutiesReason = BrandOrder.FreeDutiesReason.INSIDER_FREE_DUTIES,
                ),
                otherBrandCart to insiderBrandOrder(),
            ),
            dutiesTaxesFees = ProtoDutiesTaxesFees(
                estimatedByBrandToken = mapOf(
                    eligibleBrandCart.brandToken.id to estimatedBrandTaxDetails(),
                ),
                upfrontDtfBrandTokens = listOf(eligibleBrandCart.brandToken.id),
            ),
            destinationCountry = ISO3166Alpha3.USA,
        )

        val summary = retailerUser.getCartSummary(
            brandTokens = listOf(eligibleBrandCart.brandToken.id, otherBrandCart.brandToken.id),
            loadStrategy = LoadStrategy.FULL,
        )

        val mixedDtfLine = summary.cartSummary!!.generalLineItems
            .single { it.style == LineItemStyle.FEES_EXCLUDED_FROM_TOTAL }
        assertThat(mixedDtfLine.valueMoney).isEqualTo(moneyOf(BROKERAGE_CENTS, USD))
        assertThat(mixedDtfLine.lineItemMessage!!.message).isEqualTo(MIXED_DTF_MESSAGE)
        assertThat(summary.cartSummary!!.generalLineItems.map { it.name }).doesNotContain("Insider duties")
        val eligibleBrandLines = summary.cartSummary!!.brandLineItems.filter { it.brandToken == eligibleBrandCart.brandToken.id }
        assertThat(
            eligibleBrandLines.single { it.name == "Insider duties" }.tooltipText,
        ).isEqualTo(IMPORT_DUTIES_TOOLTIP)
        val otherBrandLines = summary.cartSummary!!.brandLineItems
            .filter { it.brandToken == otherBrandCart.brandToken.id }
        assertThat(otherBrandLines.map { it.name }).doesNotContain("Insider duties")
        val eligiblePerBrandLineItems = summary.brandCartSummaries.getValue(eligibleBrandCart.brandToken.id).orderSummaryLineItems
        assertLineItems(
            eligiblePerBrandLineItems.filterNot { it.name == EST_FEES_LINE_NAME },
            Triple("Item total", "$150.00", LineItemStyle.SUB_TOTAL),
            Triple("Insider shipping", "Free", LineItemStyle.INSIDER_BENEFIT),
            Triple("Insider duties", "Free", LineItemStyle.INSIDER_BENEFIT),
            Triple("Order total", "$150.00", LineItemStyle.TOTAL),
        )
        assertCombinedDtfLine(
            eligiblePerBrandLineItems.single { it.name == EST_FEES_LINE_NAME },
            expectedCents = BROKERAGE_CENTS,
        )
        assertLineItems(
            summary.brandCartSummaries.getValue(otherBrandCart.brandToken.id).orderSummaryLineItems,
            Triple("Item total", "$150.00", LineItemStyle.SUB_TOTAL),
            Triple("Insider shipping", "Free", LineItemStyle.INSIDER_BENEFIT),
            Triple("Order total", "$150.00", LineItemStyle.TOTAL),
        )
    }

    @Test
    fun `active insider eligible for free duties sees tax line in per-brand line items`() {
        enrollActiveInsider()
        val brandCart = seedBrandCart()
        addInsiderBenefits(brandCart, hasFreeDuties = true)
        calculatedOrderStub.stubCalculatedOrder(
            retailerUser.retailerToken,
            mapOf(
                brandCart to insiderBrandOrder().copy(
                    freeDutiesReason = BrandOrder.FreeDutiesReason.INSIDER_FREE_DUTIES,
                    taxItems = listOf(
                        CalculatedTaxItem(
                            taxType = TaxItem.Type.VAT,
                            taxableItemType = TaxItem.TaxableItemType.ORDER_ITEM,
                            name = "VAT",
                            amount = moneyOf(TAX_CENTS, USD),
                            brandAmount = moneyOf(TAX_CENTS, USD),
                            taxRate = 0.2,
                            country = ISO3166Alpha3.GBR,
                        ),
                    ),
                ),
            ),
            dutiesTaxesFees = ProtoDutiesTaxesFees(
                estimatedByBrandToken = mapOf(
                    brandCart.brandToken.id to estimatedBrandTaxDetails(),
                ),
                upfrontDtfBrandTokens = listOf(brandCart.brandToken.id),
            ),
            destinationCountry = ISO3166Alpha3.GBR,
        )

        val summary = retailerUser.getCartSummary(
            brandTokens = listOf(brandCart.brandToken.id),
            loadStrategy = LoadStrategy.FULL,
        )

        val generalTaxLines = summary.cartSummary!!.generalLineItems
            .filter { it.valueMoney == moneyOf(TAX_CENTS, USD) }
        assertThat(generalTaxLines).hasSize(1)
        val perBrandLineItems = summary.brandCartSummaries.getValue(brandCart.brandToken.id).orderSummaryLineItems
        val perBrandTaxLines = perBrandLineItems.filter { it.valueMoney == moneyOf(TAX_CENTS, USD) }
        assertThat(perBrandTaxLines).hasSize(1)
        assertThat(perBrandTaxLines.single().name).isEqualTo(generalTaxLines.single().name)
        assertLineItems(
            perBrandLineItems.filterNot { it.name == EST_FEES_LINE_NAME || it.valueMoney == moneyOf(TAX_CENTS, USD) },
            Triple("Item total", "$150.00", LineItemStyle.SUB_TOTAL),
            Triple("Insider shipping", "Free", LineItemStyle.INSIDER_BENEFIT),
            Triple("Insider duties", "Free", LineItemStyle.INSIDER_BENEFIT),
            Triple("Order total", "$180.00", LineItemStyle.TOTAL),
        )
        assertCombinedDtfLine(
            perBrandLineItems.single { it.name == EST_FEES_LINE_NAME },
            expectedCents = BROKERAGE_CENTS,
        )
    }

    @Test
    fun `active insider with market promos sees promo lines in per-brand line items`() {
        enrollActiveInsider()
        val brandCart = seedBrandCart()
        addInsiderBenefits(brandCart, hasFreeDuties = false)
        calculatedOrderStub.stubCalculatedOrder(
            retailerUser.retailerToken,
            mapOf(brandCart to insiderBrandOrder().copy(discounts = marketPromoDiscounts())),
            destinationCountry = ISO3166Alpha3.USA,
        )

        val summary = retailerUser.getCartSummary(
            brandTokens = listOf(brandCart.brandToken.id),
            loadStrategy = LoadStrategy.FULL,
        )

        assertLineItems(
            summary.brandCartSummaries.getValue(brandCart.brandToken.id).orderSummaryLineItems,
            Triple("Item total", "$150.00", LineItemStyle.SUB_TOTAL),
            Triple("SUMMERMARKET21 (20% Off)", "- $24.00", LineItemStyle.FAIRE_PROMOTIONAL_EVENT_PROMO),
            Triple("Faire's Market match (10% Off)", "- $12.00", LineItemStyle.FAIRE_PROMOTIONAL_EVENT_PROMO),
            Triple("Insider shipping", "Free", LineItemStyle.INSIDER_BENEFIT),
            Triple("Order total", "$114.00", LineItemStyle.TOTAL),
        )
    }

    private fun marketPromoDiscounts(): List<EvaluatedBrandDiscount> {
        val marketEvent = PromotionalEventType.FAIRE_SUMMER_MARKET_2021
        val appliedPromo = BrandPromo(
            code = "SUMMERMARKET21",
            discountBps = 20_00L,
            freeShipping = true,
            promotionalEventType = marketEvent,
        )
        return listOf(
            EvaluatedBrandDiscount.create(
                brandDiscount = BrandDiscount(
                    type = BrandDiscount.Type.BRAND_PROMO,
                    amountBps = 20_00L,
                    discountCode = "SUMMERMARKET21",
                    freeShipping = true,
                    isBrandFunded = true,
                    appliedBrandPromo = appliedPromo,
                ),
                evaluatedRetailerAmount = moneyOf(24_00L, USD),
            ),
            EvaluatedBrandDiscount.create(
                brandDiscount = BrandDiscount(
                    type = marketEvent.discountMatchType!!,
                    amountBps = 10_00L,
                    appliedBrandPromo = appliedPromo,
                ),
                evaluatedRetailerAmount = moneyOf(12_00L, USD),
            ),
        )
    }

    private fun enrollActiveInsider() {
        membershipUtils.enrollInInsider(
            retailerToken = retailerUser.retailerToken,
            bucketCode = NAM_V4_LOW,
            state = Membership.State.ACTIVE,
        )
    }

    private fun addInsiderBenefits(brandCart: SeededBrandCart, hasFreeDuties: Boolean) {
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailerUser.retailerToken,
            brandToken = brandCart.brandToken,
            freeShippingReason = FreeShippingReason.INSIDER_MEMBERSHIP3_NEW_ARRIVAL_OR_EXCLUSIVE,
            hasFreeDuties = hasFreeDuties,
        )
    }

    private fun insiderBrandOrder(): CalculatedBrandOrderFixture {
        return CalculatedBrandOrderFixture(
            subtotal = moneyOf(SUBTOTAL_CENTS, USD),
            shippingCost = moneyOf(0L, USD),
            estimatedShipmentCost = moneyOf(0L, USD),
            freeShippingReason = FreeShippingReason.INSIDER_MEMBERSHIP3_NEW_ARRIVAL_OR_EXCLUSIVE,
        )
    }

    private fun assertLineItems(
        lineItems: List<OrderSummaryLineItem>,
        vararg expected: Triple<String, String, LineItemStyle>,
    ) {
        assertThat(lineItems.map { Triple(it.name, it.value_, it.style) }).containsExactly(*expected)
    }

    private fun assertCombinedDtfLine(lineItem: OrderSummaryLineItem, expectedCents: Long) {
        assertThat(lineItem.name).isEqualTo(EST_FEES_LINE_NAME)
        assertThat(lineItem.valueMoney).isEqualTo(moneyOf(expectedCents, USD))
        assertThat(lineItem.style).isEqualTo(LineItemStyle.FEES_EXCLUDED_FROM_TOTAL)
        assertThat(lineItem.tooltipText).isNull()
        assertThat(lineItem.lineItemMessage).isNotNull()
    }

    private fun estimatedBrandTaxDetails(): ProtoEstimatedBrandTaxDetails {
        return ProtoEstimatedBrandTaxDetails(
            taxDetails = listOf(
                TaxDetail(amount = moneyOf(20_00L, USD), taxType = LANDED_COST),
                TaxDetail(amount = moneyOf(BROKERAGE_CENTS, USD), taxType = ESTIMATED_BROKERAGE_FEES),
            ),
        )
    }

    private fun seedBrandCart(
        brand: BrandEvent = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 100_00L),
    ): SeededBrandCart {
        val product = productBuilderProvider.get()
            .setPricesByWholesale(50_00L)
            .setUnitMultiplier(1L)
            .setMinOrderQuantity(1L)
            .build(brand)
        val cartItemTokens = retailerUser.addToCart(product, cases = 3)
            .getAllCartItems()
            .map { it.token!!.toToken<CART_ITEM>() }
        return SeededBrandCart(brandToken = brand.token, cartItemTokens = cartItemTokens)
    }
}
