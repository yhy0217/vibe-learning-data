package com.faire.product

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToEUR
import com.faire.core.money.isEqualToGBP
import com.faire.core.money.sumByFaireMoney
import com.faire.money.FakeConversionRateRetriever
import com.faire.orders.advanceToDelivered
import com.faire.orders.brand_orders.getPayoutSummary
import com.faire.orders.getRetailerOrderDetails
import com.faire.orders.submitOrder
import com.faire.proto.data.Brand
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS)
@ShareInjectorByModule(moduleName = "ProductIntegrationTestModules")
internal class ProductUsdPricingTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var adminUserTester: AdminUserTester
    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester

    @Before
    fun setUp() {
        adminUserTester = adminUserTesterFactory.getOrCreateDefault()
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
    }

    @Test
    fun `brand should see the order total converted from the retailer's currency into EUR`() {
        val ukRetailerUserTester = retailerUserTesterFactory.signUp(country = "GBR")
        val fraBrand = brandBuilderProvider.get()
            .setBasedIn(Country.FRA)
            .setFirstOrderCommissionBps(15_00L)
            .build()
        val fraBrandUser = brandUserTesterFactory.signUp(fraBrand.token!!)
        val productWithoutRetailerCurrency = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildEuropePrice(wholesalePriceMinor = 10_00),
                ),
            )
            .setUnitMultiplier(1L)
            .build(fraBrand)

        conversionRateRetriever.configureRate(CurrencyUnit.EUR, CurrencyUnit.GBP, 1.4)

        var orderTester = ukRetailerUserTester.submitOrder(productWithoutRetailerCurrency).advanceToDelivered()

        with(ukRetailerUserTester.getRetailerOrderDetails(orderTester.getOrderToken(), fraBrand.token!!)) {
            assertThat(subtotal).isEqualToGBP(14_00)
            assertThat(items.single().wholesalePrice).isEqualToGBP(14_00)
            assertThat(items.single().retailPrice).isEqualToGBP(28_00)
        }

        with(fraBrandUser.getPayoutSummary(orderTester.getBrandOrderToken()).summary!!) {
            assertThat(orderLineItems.sumByFaireMoney(CurrencyUnit.EUR) { it.amount!! }).isEqualToEUR(10_00L)
            // After 15% commission fee, payout total = 10 * 0.85 = 8.50
            assertThat(payoutTotal!!.amount).isEqualToEUR(8_50)
        }

        val productWithRetailerCurrency = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildEuropePrice(wholesalePriceMinor = 10_00),
                    buildUkPrice(wholesalePriceMinor = 15_00),
                ),
            )
            .setUnitMultiplier(1L)
            .build(fraBrand)

        orderTester = ukRetailerUserTester.submitOrder(productWithRetailerCurrency).advanceToDelivered()

        with(ukRetailerUserTester.getRetailerOrderDetails(orderTester.getOrderToken(), fraBrand.token!!)) {
            assertThat(subtotal).isEqualToGBP(15_00)
            assertThat(items.single().wholesalePrice).isEqualToGBP(15_00)
            assertThat(items.single().retailPrice).isEqualToGBP(30_00)
        }

        with(fraBrandUser.getPayoutSummary(orderTester.getBrandOrderToken()).summary!!) {
            assertThat(orderLineItems.sumByFaireMoney(CurrencyUnit.EUR) { it.amount!! }).isEqualToEUR(10_71L)
            // After 15% commission fee, payout total = 15 / 1.4 * 0.85 = 9.10
            assertThat(payoutTotal!!.amount).isEqualToEUR(9_10L)
        }
    }
}
