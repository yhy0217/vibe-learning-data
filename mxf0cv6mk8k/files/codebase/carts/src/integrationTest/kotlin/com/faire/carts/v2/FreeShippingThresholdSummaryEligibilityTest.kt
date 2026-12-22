package com.faire.carts.v2

import com.faire.address.AddressFixtures.CANADA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.Country
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.orders.CalculatedBrandOrder
import com.faire.orders.CalculatedBrandOrdersGroup
import com.faire.orders.CalculatedOrder
import com.faire.orders.CalculatedShipmentItem
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandShippingZone.GeographyShippingZone.ShippingRegion
import com.faire.proto.data.BrandShippingZone.ShippingRateCard
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.ShippingRateTier
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.WeightCondition
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.EstimatedShippingCostSource
import com.faire.proto.data.EstimatedShippingCostSource.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.EstimatedShippingCostSource.MODEL_GENERATED
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason.GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.LineItemStyle
import com.faire.proto.data.OrderSummaryLineItem
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingCostEstimate
import com.faire.proto.data.StateOrProvince
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.shipments.FreeShippingService
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val FLAT_RATE_CARD = ShippingRateCard(
    cardPricingType = ShippingRateCard.CardPricingType.FLAT_RATE_RULES,
    shippingRateTiers = listOf(
        ShippingRateTier(
            pricingInfo = ShippingRateCard.PricingInfo(
                pricingType = ShippingRateCard.RateTierPricingType.FLAT_RATE_TIER,
                flatRatePricing = moneyOf(15_00L, CurrencyUnit.USD),
            ),
            weightCondition = WeightCondition(minValue = 0f, massUnit = POUNDS),
        ),
    ),
)

private val USA_SHIPPING_ADDRESS = USA_ADDRESS.copy(stateOrProvince = StateOrProvince.USA_CA)
private val CANADA_SHIPPING_ADDRESS = CANADA_ADDRESS.copy(stateOrProvince = StateOrProvince.CAN_ON)

@MiskTest(startService = true)
@TagProductArea(ProductArea.CHECKOUT)
internal class FreeShippingThresholdSummaryEligibilityTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var freeShippingService: FreeShippingService

    @Inject
    private lateinit var builder: CheckoutLineItemsBuilderV2

    private val retailerToken = Token.generate<RETAILER>()
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        testSetupHelper.createRetailer(token = retailerToken)
        brandToken = testSetupHelper.createBrand().token
        testSetupHelper.createShippingRegion(country = Country.USA, stateOrProvince = StateOrProvince.USA_CA)
        testSetupHelper.createShippingRegion(country = Country.CAN, stateOrProvince = StateOrProvince.CAN_ON)
        testSetupHelper.createBrandShippingZone(
            brandToken = brandToken,
            shippingRateCard = FLAT_RATE_CARD,
            shippingRegions = listOf(
                ShippingRegion(
                    country = Country.USA.iso3166alpha3,
                    stateOrProvince = StateOrProvince.USA_CA,
                ),
            ),
            freeShippingThreshold = moneyOf(350_00L, CurrencyUnit.USD),
        )
    }

    @Test
    fun `summary has no FST row when default shipping address is in Canada despite qualifying US retailer address`() {
        seedDefaultShippingAddress(CANADA_SHIPPING_ADDRESS)
        val reason = eligibilityReason(defaultShippingAddress = CANADA_SHIPPING_ADDRESS)

        assertThat(reason).isNull()
        val lineItems = buildGeneralLineItems(
            freeShippingReason = reason,
            shippingCost = moneyOf(15_00L, CurrencyUnit.USD),
            estimationSource = MODEL_GENERATED,
            retailer = retailer(defaultShippingAddress = CANADA_SHIPPING_ADDRESS),
        )

        assertThat(lineItems).noneMatch { it.style == LineItemStyle.BRAND_FREE_SHIPPING_THRESHOLD }
        with(lineItems.single { it.style == LineItemStyle.SHIPPING_ESTIMATE }) {
            assertThat(name).isEqualTo("Est. shipping")
            assertThat(valueMoney).isEqualTo(moneyOf(15_00L, CurrencyUnit.USD))
        }
    }

    @Test
    fun `summary shows FST row when default shipping address is in the US`() {
        seedDefaultShippingAddress(USA_SHIPPING_ADDRESS)
        val reason = eligibilityReason(defaultShippingAddress = USA_SHIPPING_ADDRESS)

        assertThat(reason).isEqualTo(GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD)
        val lineItems = buildGeneralLineItems(
            freeShippingReason = reason,
            shippingCost = moneyOf(0L, CurrencyUnit.USD),
            estimationSource = GUARANTEED_FREE_SHIPPING_THRESHOLD,
            retailer = retailer(defaultShippingAddress = USA_SHIPPING_ADDRESS),
        )

        with(lineItems.single { it.style == LineItemStyle.BRAND_FREE_SHIPPING_THRESHOLD }) {
            assertThat(name).isEqualTo("Shipping")
            assertThat(value_).isEqualTo("Free")
        }
    }

    private fun seedDefaultShippingAddress(address: Address) {
        val store = testSetupHelper.createRetailerStore(retailerToken = retailerToken, default = true)
        testSetupHelper.createRetailerStoreDefaults(
            retailerStoreToken = store.token,
            defaultShippingAddress = address.copy(token = Token.generate<ADDRESS>().id),
        )
    }

    private fun eligibilityReason(defaultShippingAddress: Address): FreeShippingReason? {
        return freeShippingService.getFreeShippingReasonForAmount(
            retailer = retailer(defaultShippingAddress),
            brand = Brand(token = brandToken.id),
            cartAmount = moneyOf(400_00L, CurrencyUnit.USD),
            cartAmountAfterBrandLevelDiscounts = moneyOf(400_00L, CurrencyUnit.USD),
        )?.freeShippingReason
    }

    private fun retailer(defaultShippingAddress: Address): Retailer {
        return Retailer(
            token = retailerToken.id,
            currency = CurrencyUnit.USD.code,
            country = USA_ADDRESS.country,
            address = USA_SHIPPING_ADDRESS,
            defaultShippingAddress = defaultShippingAddress,
            createdAt = 0L,
        )
    }

    private fun buildGeneralLineItems(
        freeShippingReason: FreeShippingReason?,
        shippingCost: FaireMoney,
        estimationSource: EstimatedShippingCostSource,
        retailer: Retailer,
    ): List<OrderSummaryLineItem> {
        return builder.buildGeneralLineItems(
            retailer = retailer,
            displayCurrency = CurrencyUnit.USD,
            calculatedOrder = calculatedOrder(freeShippingReason, shippingCost, estimationSource),
            addSubTotalLineItem = false,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = true,
            isSideCart = false,
            isCartPage = true,
            minimumAmountByBrandToken = mapOf(brandToken to moneyOf(0L, CurrencyUnit.USD)),
            totalBrokerageFees = moneyOf(0L, CurrencyUnit.USD),
            destinationCountry = null,
            isDutiesTaxesFeesLoading = false,
            isFaireSourceCart = false,
        )
    }

    private fun calculatedOrder(
        freeShippingReason: FreeShippingReason?,
        shippingCost: FaireMoney,
        estimationSource: EstimatedShippingCostSource,
    ): CalculatedOrder {
        val brandOrder = CalculatedBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandName = "Brand",
            items = listOf(),
            retailerCurrency = CurrencyUnit.USD,
            brandCurrency = CurrencyUnit.USD,
            brandToRetailerExchangeRate = CurrencyConversionRate(
                fromCurrency = CurrencyUnit.USD.code,
                toCurrency = CurrencyUnit.USD.code,
                rate = 1.0,
            ),
            isPreorder = false,
            shippingWindow = null,
            freeDutiesReason = null,
            freeShippingReason = freeShippingReason,
            evaluatedOrderLevelDiscounts = listOf(),
            taxItems = listOf(),
            retailerBalance = moneyOf(0L, CurrencyUnit.USD),
            shipments = listOf(
                CalculatedShipmentItem(
                    shipmentItemToken = null,
                    retailerCost = shippingCost,
                    estimationSource = estimationSource,
                ),
            ),
        )
        return CalculatedOrder(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            brandOrdersGroups = mapOf(
                brandToken to CalculatedBrandOrdersGroup(
                    retailerToken = retailerToken,
                    retailerCurrency = CurrencyUnit.USD,
                    brandToken = brandToken,
                    brandName = "Brand",
                    brandOrders = listOf(brandOrder),
                    appliedBrandPromos = listOf(),
                    rawShippingEstimates = mapOf(
                        null to ShippingCostEstimate(expectedCost = shippingCost, source = estimationSource),
                    ),
                    freeDutiesReason = null,
                ),
            ),
        )
    }
}
