package com.faire.carts.v2

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.localization.NoopLocalizationModule
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.TestSessionDataProvider
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.TestMoneyChangerModule
import com.faire.orders.CalculatedBrandOrder
import com.faire.orders.CalculatedBrandOrdersGroup
import com.faire.orders.CalculatedOrder
import com.faire.orders.CalculatedTaxItem
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.data.Address
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.LineItemStyle
import com.faire.proto.data.OrderSummaryLineItem
import com.faire.proto.data.Retailer
import com.faire.proto.data.TaxDetail
import com.faire.proto.data.TaxItem
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.settings.CoreTaxSetting.DISABLE_CONSUMABLE_ORDER_TREATMENT_260831
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.settings.SettingsMutator
import com.faire.settings.TestSettingsModule
import com.faire.shipments.guaranteed_dtf.FakeGuaranteedDtfEligibilityCheckerModule
import com.faire.taxes.CoreTaxNameProviderModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutLineItemsDutiesTaxesFeesServiceBusinessUseTaxesTbdTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            TestSettingsModule(),
            FakeCaffeineProviderModule(),
            FakeMysqlModule,
            FakeAudienceProfileLookupModule,
            NoopLocalizationModule(onlyBindLocaleKey = true),
            TestActionScopedCurrencyLocaleKeyModule(),
            ActionScopedRequestInformationModule,
            ActionScopedHttpServletRequestModule,
            TestStringTranslatorModule,
            TestMoneyChangerModule,
            CoreTaxNameProviderModule,
            FakeGuaranteedDtfEligibilityCheckerModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var service: CheckoutLineItemsDutiesTaxesFeesService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val currency = CurrencyUnit.USD
    private val retailer = Retailer(token = retailerToken.id, currency = currency.code, isReseller = false, country = Country.USA.name)

    @Before
    fun setUp() {
        sessionDataProvider.setRetailerUser(retailerToken)
    }

    @Test
    fun `shows taxes TBD line for a US business-use retailer without a shipping address`() {
        settingsMutator.writeSingleValue(DISABLE_CONSUMABLE_ORDER_TREATMENT_260831, false)

        val lineItems = addDutiesTaxesFeesLineItems(estimatedTaxDetails = listOf())

        val taxesLine = lineItems.single { it.name == "Tax" }
        assertThat(taxesLine.value_).isEqualTo("TBD")
        assertThat(taxesLine.valueMoney).isNull()
        assertThat(taxesLine.style).isEqualTo(LineItemStyle.SHIPPING_ESTIMATE)
        assertThat(taxesLine.tooltipText).isNull()
    }

    @Test
    fun `omits the taxes TBD line for a US business-use retailer without a shipping address when consumable order treatment is disabled`() {
        settingsMutator.writeSingleValue(DISABLE_CONSUMABLE_ORDER_TREATMENT_260831, true)

        val lineItems = addDutiesTaxesFeesLineItems(estimatedTaxDetails = listOf())

        assertThat(lineItems).isEmpty()
    }

    @Test
    fun `omits the taxes TBD line for a US business-use retailer with a shipping address when there are no tax items`() {
        settingsMutator.writeSingleValue(DISABLE_CONSUMABLE_ORDER_TREATMENT_260831, false)

        val lineItems = addDutiesTaxesFeesLineItems(
            retailer = retailer.copy(defaultShippingAddress = Address()),
            estimatedTaxDetails = listOf(),
        )

        assertThat(lineItems).noneMatch { it.name == "Tax" }
    }

    @Test
    fun `shows the computed Sales tax line when tax items are present`() {
        settingsMutator.writeSingleValue(DISABLE_CONSUMABLE_ORDER_TREATMENT_260831, false)
        val salesTaxAmount = moneyOf(1_45L, currency)

        val lineItems = addDutiesTaxesFeesLineItems(
            retailer = retailer.copy(defaultShippingAddress = Address()),
            estimatedTaxDetails = listOf(),
            taxItems = listOf(salesTaxItem(salesTaxAmount)),
        )

        val salesTaxLine = lineItems.single { it.name == "Sales tax" }
        assertThat(salesTaxLine.valueMoney).isEqualTo(salesTaxAmount)
        assertThat(lineItems).noneMatch { it.name == "Tax" }
    }

    private fun salesTaxItem(amount: FaireMoney): CalculatedTaxItem {
        return CalculatedTaxItem(
            taxType = TaxItem.Type.SALES_TAX,
            taxableItemType = TaxItem.TaxableItemType.ORDER_ITEM,
            name = "Sales tax",
            amount = amount,
            brandAmount = amount,
            taxRate = 0.0725,
            country = ISO3166Alpha3.USA,
        )
    }

    private fun addDutiesTaxesFeesLineItems(
        retailer: Retailer = this.retailer,
        estimatedTaxDetails: List<TaxDetail>,
        taxItems: List<CalculatedTaxItem> = listOf(),
    ): List<OrderSummaryLineItem> {
        val lineItems = mutableListOf<OrderSummaryLineItem>()
        service.addDutiesTaxesFeesLineItems(
            generalLineItems = lineItems,
            displayCurrency = currency,
            retailer = retailer,
            calculatedOrder = calculatedOrder(taxItems = taxItems),
            estimatedDutiesAndTaxesForBrand = mapOf(brandToken to estimatedTaxDetails),
            totalBrokerageFees = moneyOf(0L, currency),
            guaranteedDtfBrandTokens = setOf(),
            destinationCountry = Country.CAN,
            isSideCart = false,
            isLoading = false,
        )
        return lineItems
    }

    private fun calculatedOrder(taxItems: List<CalculatedTaxItem>): CalculatedOrder {
        return CalculatedOrder(
            retailerToken = retailerToken,
            retailerCurrency = currency,
            brandOrdersGroups = mapOf(
                brandToken to CalculatedBrandOrdersGroup(
                    retailerToken = retailerToken,
                    retailerCurrency = currency,
                    brandToken = brandToken,
                    brandName = "Brand",
                    brandOrders = listOf(calculatedBrandOrder(taxItems)),
                    appliedBrandPromos = listOf(),
                    rawShippingEstimates = mapOf(),
                    freeDutiesReason = null,
                ),
            ),
        )
    }

    private fun calculatedBrandOrder(taxItems: List<CalculatedTaxItem>): CalculatedBrandOrder {
        return CalculatedBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandName = "Brand",
            items = listOf(),
            retailerCurrency = currency,
            brandCurrency = currency,
            brandToRetailerExchangeRate = CurrencyConversionRate(
                fromCurrency = currency.code,
                toCurrency = currency.code,
                rate = 1.0,
            ),
            isPreorder = false,
            shippingWindow = null,
            freeDutiesReason = null,
            freeShippingReason = null,
            evaluatedOrderLevelDiscounts = listOf(),
            taxItems = taxItems,
            retailerBalance = moneyOf(0L, currency),
            shipments = listOf(),
        )
    }
}
