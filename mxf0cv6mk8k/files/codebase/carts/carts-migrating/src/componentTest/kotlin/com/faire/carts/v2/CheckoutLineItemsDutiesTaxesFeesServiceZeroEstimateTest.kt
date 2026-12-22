package com.faire.carts.v2

import com.faire.address.Country
import com.faire.carts.DutiesAndTaxesType.Companion.GUARANTEED_DUTY
import com.faire.carts.DutiesAndTaxesType.Companion.GUARANTEED_TAXES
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
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.MessageModal.MessageModalType.DTF_UPFRONT
import com.faire.proto.data.OrderSummaryLineItem
import com.faire.proto.data.Retailer
import com.faire.proto.data.TaxDetail
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.settings.TestSettingsModule
import com.faire.shipments.guaranteed_dtf.FakeGuaranteedDtfEligibilityChecker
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
internal class CheckoutLineItemsDutiesTaxesFeesServiceZeroEstimateTest {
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
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var guaranteedDtfEligibilityChecker: FakeGuaranteedDtfEligibilityChecker

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val currency = CurrencyUnit.USD
    private val retailer = Retailer(token = retailerToken.id, currency = currency.code)
    private val zeroTaxDetails = listOf(
        TaxDetail(amount = moneyOf(0L, currency), taxType = GUARANTEED_DUTY),
        TaxDetail(amount = moneyOf(0L, currency), taxType = GUARANTEED_TAXES),
    )

    @Before
    fun setUp() {
        sessionDataProvider.setRetailerUser(retailerToken)
        guaranteedDtfEligibilityChecker.streamlinedDtfEnabledForRetailer = true
        guaranteedDtfEligibilityChecker.streamlinedEligibleShipToCountryCodes = setOf(Country.DEU.iso3166alpha3.name)
        guaranteedDtfEligibilityChecker.retailerEligibleForUpfrontDtf = true
    }

    @Test
    fun `keeps a zero streamlined line with the de minimis tooltip`() {
        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = zeroTaxDetails,
            guaranteedDtfBrandTokens = setOf(brandToken),
        )

        with(lineItems.single()) {
            assertThat(name).isEqualTo("Est. duties, VAT & fees")
            assertThat(valueMoney).isEqualTo(moneyOf(0L, currency))
            assertThat(tooltipText).isEqualTo(
                "Based on Germany’s import policies such as de minimis thresholds, " +
                    "we’ve estimated \$0 in duties, taxes, and fees on this order.",
            )
            assertThat(lineItemMessage?.ctaModal?.type).isEqualTo(DTF_UPFRONT)
        }
    }

    @Test
    fun `omits a zero line for a carrier-billed brand`() {
        val lineItems = addDutiesTaxesFeesLineItems(estimatedTaxDetails = zeroTaxDetails)

        assertThat(lineItems).isEmpty()
    }

    @Test
    fun `omits a zero line when a streamlined brand has no estimate`() {
        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = listOf(),
            guaranteedDtfBrandTokens = setOf(brandToken),
        )

        assertThat(lineItems).isEmpty()
    }

    @Test
    fun `omits a zero line when the cart mixes a zero estimate streamlined brand with a domestic brand`() {
        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedDutiesAndTaxesForBrand = mapOf(
                brandToken to zeroTaxDetails,
                Token.generate<BRAND>() to listOf(),
            ),
            guaranteedDtfBrandTokens = setOf(brandToken),
        )

        assertThat(lineItems).isEmpty()
    }

    @Test
    fun `omits a zero line without a destination country`() {
        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = zeroTaxDetails,
            guaranteedDtfBrandTokens = setOf(brandToken),
            destinationCountry = null,
        )

        assertThat(lineItems).isEmpty()
    }

    private fun addDutiesTaxesFeesLineItems(
        estimatedTaxDetails: List<TaxDetail> = listOf(),
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>> = mapOf(brandToken to estimatedTaxDetails),
        guaranteedDtfBrandTokens: Set<Token<BRAND>> = setOf(),
        destinationCountry: Country? = Country.DEU,
    ): List<OrderSummaryLineItem> {
        val lineItems = mutableListOf<OrderSummaryLineItem>()
        service.addDutiesTaxesFeesLineItems(
            generalLineItems = lineItems,
            displayCurrency = currency,
            retailer = retailer,
            calculatedOrder = calculatedOrder(estimatedDutiesAndTaxesForBrand.keys),
            estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
            totalBrokerageFees = moneyOf(0L, currency),
            guaranteedDtfBrandTokens = guaranteedDtfBrandTokens,
            destinationCountry = destinationCountry,
            isSideCart = false,
            isLoading = false,
        )
        return lineItems
    }

    private fun calculatedOrder(brandTokens: Set<Token<BRAND>>): CalculatedOrder {
        return CalculatedOrder(
            retailerToken = retailerToken,
            retailerCurrency = currency,
            brandOrdersGroups = brandTokens.associateWith { brandToken ->
                CalculatedBrandOrdersGroup(
                    retailerToken = retailerToken,
                    retailerCurrency = currency,
                    brandToken = brandToken,
                    brandName = "Brand",
                    brandOrders = listOf(calculatedBrandOrder(brandToken)),
                    appliedBrandPromos = listOf(),
                    rawShippingEstimates = mapOf(),
                    freeDutiesReason = null,
                )
            },
        )
    }

    private fun calculatedBrandOrder(brandToken: Token<BRAND>): CalculatedBrandOrder {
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
            taxItems = listOf(),
            retailerBalance = moneyOf(0L, currency),
            shipments = listOf(),
        )
    }
}
