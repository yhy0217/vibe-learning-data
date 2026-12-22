package com.faire.carts.v2

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NoopNextOrActivePromotionalEventFetcher
import com.faire.carts.CoreCartSetting.UPDATE_ORDER_SUMMARY_BRAND_LINE_ITEM_NAME_WITH_MARGIN_010626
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
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.TestMoneyChangerModule
import com.faire.orders.CalculatedBrandOrder
import com.faire.orders.CalculatedBrandOrdersGroup
import com.faire.orders.CalculatedOrder
import com.faire.orders.CoreBrandDiscountNameModule
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason.INTERNATIONAL_WELCOME_FREE_SHIPPING
import com.faire.proto.data.LineItemStyle
import com.faire.proto.data.OrderSummaryLineItem
import com.faire.proto.data.Retailer
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.FakeCoreVolumeBasedDiscountServiceDataLoader
import com.faire.relationship_statistics.RealCoreVolumeBasedDiscountService
import com.faire.retailers.free_shipping.NoopFaireDirectBenefitsFetcher
import com.faire.retailers.offers.CoreIncentiveCampaignMessageProviderModule
import com.faire.retailers.offers.first_order_incentive.FirstOrderIncentiveHistoryLoader
import com.faire.retailers.offers.first_order_incentive.NoopFirstOrderIncentiveHistoryLoader
import com.faire.retailers.signup_incentive_overlap.CoreFaireDirectRetailerWithFoiModule
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.settings.SettingsMutator
import com.faire.settings.TestSettingsModule
import com.faire.shipments.faireFundedGuaranteedShipping.FaireFundedGuaranteedShippingEligibilityChecker
import com.faire.shipments.faireFundedGuaranteedShipping.FakeFaireFundedGuaranteedShippingEligibilityChecker
import com.faire.shipments.guaranteed_dtf.FakeGuaranteedDtfEligibilityCheckerModule
import com.faire.taxes.CoreTaxNameProviderModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val FREE_SHIPPING_PROMO_CODE = "FREESHIPPING"

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutLineItemsBuilderV2InternationalFreeShippingTest {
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
            CoreBrandDiscountNameModule,
            CoreIncentiveCampaignMessageProviderModule,
            CoreFaireDirectRetailerWithFoiModule,
            FakeGuaranteedDtfEligibilityCheckerModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
                    bind<DateFormatter>().to<NoopDateFormatter>()
                    bind<FaireDirectBenefitsFetcher>().toInstance(NoopFaireDirectBenefitsFetcher)
                    bind<FirstOrderIncentiveHistoryLoader>().toInstance(NoopFirstOrderIncentiveHistoryLoader)
                    bind<NextOrActivePromotionalEventFetcher>().toInstance(NoopNextOrActivePromotionalEventFetcher)
                    bind<CoreVolumeBasedDiscountService>().to<RealCoreVolumeBasedDiscountService>()
                    bind<CoreVolumeBasedDiscountService.DataLoader>().toInstance(FakeCoreVolumeBasedDiscountServiceDataLoader)
                    bind<FaireFundedGuaranteedShippingEligibilityChecker>()
                        .toInstance(FakeFaireFundedGuaranteedShippingEligibilityChecker())
                }
            },
        )
        .build()

    @Inject
    private lateinit var builder: CheckoutLineItemsBuilderV2

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val currency = CurrencyUnit.USD
    private val retailer = Retailer(token = retailerToken.id, currency = currency.code)

    @Before
    fun setUp() {
        sessionDataProvider.setRetailerUser(retailerToken)
        settingsMutator.writeSingleValue(UPDATE_ORDER_SUMMARY_BRAND_LINE_ITEM_NAME_WITH_MARGIN_010626, false)
    }

    @Test
    fun `hides brand promo free shipping line when international welcome free shipping applies`() {
        val lineItems = buildBrandLineItems(freeShippingReason = INTERNATIONAL_WELCOME_FREE_SHIPPING)

        assertThat(lineItems).noneMatch { it.name == FREE_SHIPPING_PROMO_CODE }
    }

    @Test
    fun `shows brand promo free shipping line without international welcome free shipping`() {
        val lineItems = buildBrandLineItems(freeShippingReason = null)

        assertThat(lineItems.single { it.name == FREE_SHIPPING_PROMO_CODE }.style).isEqualTo(LineItemStyle.BRAND_PROMO)
    }

    private fun buildBrandLineItems(freeShippingReason: FreeShippingReason?): List<OrderSummaryLineItem> {
        return builder.buildBrandLineItems(
            calculatedOrder = calculatedOrder(freeShippingReason),
            displayCurrency = currency,
            retailer = retailer,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = true,
            minimumAmountByBrandToken = mapOf(brandToken to moneyOf(0L, currency)),
        )
    }

    private fun calculatedOrder(freeShippingReason: FreeShippingReason?): CalculatedOrder {
        val brandOrder = CalculatedBrandOrder(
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
            freeShippingReason = freeShippingReason,
            evaluatedOrderLevelDiscounts = listOf(),
            taxItems = listOf(),
            retailerBalance = moneyOf(0L, currency),
            shipments = listOf(),
        )
        return CalculatedOrder(
            retailerToken = retailerToken,
            retailerCurrency = currency,
            brandOrdersGroups = mapOf(
                brandToken to CalculatedBrandOrdersGroup(
                    retailerToken = retailerToken,
                    retailerCurrency = currency,
                    brandToken = brandToken,
                    brandName = "Brand",
                    brandOrders = listOf(brandOrder),
                    appliedBrandPromos = listOf(
                        BrandPromo(code = FREE_SHIPPING_PROMO_CODE, brandToken = brandToken.id, freeShipping = true),
                    ),
                    rawShippingEstimates = mapOf(),
                    freeDutiesReason = null,
                ),
            ),
        )
    }
}
