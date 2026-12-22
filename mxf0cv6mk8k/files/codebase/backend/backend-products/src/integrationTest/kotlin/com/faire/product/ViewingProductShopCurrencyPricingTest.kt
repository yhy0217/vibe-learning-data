package com.faire.product

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToCHF
import com.faire.money.FakeConversionRateRetriever
import com.faire.orders.advanceToDelivered
import com.faire.orders.getOrder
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
internal class ViewingProductShopCurrencyPricingTest {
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
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var adminUserTester: AdminUserTester
    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester

    @Before
    fun setUp() {
        adminUserTester = adminUserTesterFactory.getOrCreateDefault()
        brand = brandBuilderProvider.get().setBasedIn(Country.FRA).build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
    }

    @Test
    fun `admin should see product price in same currency as retailers on order page`() {
        val brand = brandBuilderProvider.get()
            .setBasedIn(Country.FRA)
            .setZipCodeProtectionEnabled(false)
            .build()

        val product = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildUsaPrice(wholesalePriceMinor = 20_00),
                    buildUkPrice(wholesalePriceMinor = 10_00),
                ),
            )
            .build(brand)

        val product2 = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildEuropePrice(wholesalePriceMinor = 15_00),
                ),
            )
            .build(brand)

        listOf("GBR", "NLD", "USA", "CAN").forEach { country ->
            val retailerTester = retailerUserTesterFactory.signUp(country = country)
            val orderTester = retailerTester.submitOrder(product, product2).advanceToDelivered()

            val adminOrder = adminUserTester.getOrder(orderTester.getOrderToken())
            val retailerOrder = retailerTester.getRetailerOrderDetails(orderTester.getOrderToken(), brand.token!!)

            assertThat(adminOrder.retailerTotalAmount).isEqualTo(retailerOrder.total)
            assertThat(adminOrder.items).hasSize(2)
            adminOrder.items.forEach { item ->
                assertThat(retailerOrder.items.single { it.productOptionToken == item.productOptionToken }.wholesalePrice)
                    .isEqualTo(item.retailerPrice)
            }
        }
    }

    @Test
    fun `Swiss retailer should see shop currency price`() {
        conversionRateRetriever.configureRate(CurrencyUnit.EUR, CurrencyUnit.CHF, 0.5)
        conversionRateRetriever.configureRate(CurrencyUnit.CHF, CurrencyUnit.EUR, 2.0)
        conversionRateRetriever.configureRate(CurrencyUnit.USD, CurrencyUnit.CHF, 0.25)
        conversionRateRetriever.configureRate(CurrencyUnit.CHF, CurrencyUnit.USD, 4.0)
        conversionRateRetriever.configureRate(CurrencyUnit.GBP, CurrencyUnit.CHF, 0.8)
        conversionRateRetriever.configureRate(CurrencyUnit.CHF, CurrencyUnit.GBP, 1.25)

        val brand = brandBuilderProvider.get()
            .setBasedIn(Country.GBR)
            .build()

        val product = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildUsaPrice(wholesalePriceMinor = 10_00),
                    buildEuropePrice(wholesalePriceMinor = 10_00),
                    buildUkPrice(wholesalePriceMinor = 10_00),
                ),
            )
            .build(brand)

        val retailerTester = retailerUserTesterFactory.signUp(country = "CHE")
        val orderTester = retailerTester.submitOrder(product).advanceToDelivered()
        val retailerOrder = retailerTester.getRetailerOrderDetails(orderTester.getOrderToken(), brand.token!!)
        // Brand shop currency is GBP, so the GBP price is chosen and converted to CHF.
        // 10 GBP * 0.8 = 8 CHF per item
        // With 6 items, total is 48 CHF
        with(retailerOrder.items.single()) {
            assertThat(wholesalePrice).isEqualToCHF(8_00)
            assertThat(itemQuantity).isEqualTo(6)
        }
        assertThat(retailerOrder.total).isEqualToCHF(48_00)
    }
}
