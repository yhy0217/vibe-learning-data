package com.faire.layout_compiler.product_tiles.producers

import com.faire.address.Country.CAN
import com.faire.address.Country.USA
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.SessionData
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.UserSessionLocation
import com.faire.core.session.UserSessionLocationProvider
import com.faire.enrichment.products.producers.ProductPromoPricesProducer.ProductPricingData
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.money.MoneyChanger
import com.faire.proto.data.Product.State
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductOption.Price
import com.faire.proto.geo.GeoConstraint
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductPricingDataProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var productPricingDataProducer: ProductPricingDataProducer

    @Inject
    private lateinit var userSessionLocationProvider: UserSessionLocationProvider

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var moneyChanger: MoneyChanger

    @Test
    fun `product pricing data producer produces pricing data`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brand.token)

        listOf("blue", "black", "green", "white", "yellow").mapIndexed { index, color ->
            testSetupHelper.createProductOption(
                productToken = product.token,
                brandCode = "$color-code",
                variations = mapOf("color" to color),
                brandToken = brand.token,
                prices = listOf(
                    Price(
                        geoConstraint = GeoConstraint(country = USA.iso3166alpha3),
                        wholesalePrice = moneyOf(5_00L * (index + 1), USD),
                        retailPrice = moneyOf(5_00L * 2 * (index + 1), USD),
                    ),
                ),
            )
        }

        val retailerUser = retailerUserTesterFactory.create()

        val productAsProto = testSetupHelper.getLayoutProduct(product)

        retailerUser.inSession {
            val pricingData = productPricingDataProducer.produce(
                layoutProducts = listOf(productAsProto),
                sessionData = sessionDataProvider.get()!!,
                userSessionLocation = userSessionLocationProvider.get(),
                currency = USD,
            )
            with(pricingData.single()) {
                assertThat(minOptionWholesalePrice?.amountCents).isEqualTo(5_00)
                assertThat(minOptionWholesalePrice?.currency).isEqualTo("USD")
                assertThat(minOptionRetailPrice?.amountCents).isEqualTo(10_00)
                assertThat(minOptionRetailPrice?.currency).isEqualTo("USD")
                assertThat(minOptionBrandCode).isEqualTo("blue-code")
            }
        }
    }

    @Test
    fun `min prices are produced without a session`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brand.token)

        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            brandCode = "null-session",
            prices = listOf(
                Price(
                    geoConstraint = GeoConstraint(country = USA.iso3166alpha3),
                    wholesalePrice = moneyOf(10_00L, USD),
                    retailPrice = moneyOf(20_00L, USD),
                ),
            ),
        )

        val pricingData = productPricingDataProducer.produceForSession(
            layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
            isLoggedIn = true,
            userSessionLocation = userSessionLocationProvider.get(),
            currency = USD,
            sessionBrandToken = null,
        )

        with(pricingData.single()) {
            assertThat(minOptionWholesalePrice?.amountCents).isEqualTo(10_00)
            assertThat(minOptionRetailPrice?.amountCents).isEqualTo(20_00)
            assertThat(minOptionBrandCode).isEqualTo("null-session")
        }
    }

    @Test
    fun `logged out users should not see wholesale price`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brand.token)

        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            prices = listOf(
                Price(
                    geoConstraint = GeoConstraint(country = USA.iso3166alpha3),
                    wholesalePrice = moneyOf(10_00L, USD),
                    retailPrice = moneyOf(15_00L, USD),
                ),
            ),
        )

        val productAsProto = testSetupHelper.getLayoutProduct(product)
        val anonymousUser = anonymousUserTesterFactory.create()

        anonymousUser.inSession {
            val pricingData = productPricingDataProducer.produce(
                layoutProducts = listOf(productAsProto),
                sessionData = sessionDataProvider.get()!!,
                userSessionLocation = userSessionLocationProvider.get(),
                currency = USD,
            )

            with(pricingData.single()) {
                assertThat(minOptionWholesalePrice).isNull()
            }
        }
    }

    @Test
    fun `logged in users should see wholesale price`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brand.token)

        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            prices = listOf(
                Price(
                    geoConstraint = GeoConstraint(country = USA.iso3166alpha3),
                    wholesalePrice = moneyOf(10_00, USD),
                    retailPrice = moneyOf(20_00, USD),
                ),
            ),
        )

        val productAsProto = testSetupHelper.getLayoutProduct(product)
        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.inSession {
            val pricingData = productPricingDataProducer.produce(
                layoutProducts = listOf(productAsProto),
                sessionData = sessionDataProvider.get()!!,
                userSessionLocation = userSessionLocationProvider.get(),
                currency = USD,
            )

            for (pricing in pricingData) {
                assertThat(pricing.minOptionWholesalePrice).isNotNull()
            }
        }
    }

    @Test
    fun `min price uses for-sale option when cheaper option is out of stock`() {
        val product = createProductWithCheapOosAndExpensiveForSaleOptions()

        val pricingData = produceAsRetailer(product)
        with(pricingData.single()) {
            assertThat(minOptionWholesalePrice?.amountCents).isEqualTo(20_00)
            assertThat(minOptionRetailPrice?.amountCents).isEqualTo(40_00)
            assertThat(minOptionBrandCode).isEqualTo("expensive-for-sale")
        }
    }

    @Test
    fun `min price includes OOS options when allowSalesWhenOutOfStock is true`() {
        val product = createProductWithCheapOosAndExpensiveForSaleOptions(
            allowSalesWhenOutOfStock = true,
        )

        val pricingData = produceAsRetailer(product)
        with(pricingData.single()) {
            assertThat(minOptionWholesalePrice?.amountCents).isEqualTo(5_00)
            assertThat(minOptionRetailPrice?.amountCents).isEqualTo(10_00)
            assertThat(minOptionBrandCode).isEqualTo("cheap-oos")
        }
    }

    @Test
    fun `brand session sees own shop-currency price instead of converted home-country price`() {
        val brand = testSetupHelper.createBrand()
        val ownProduct = createProductWithUsaAndCanPrices(brand.token)

        val pricingData = produceInCanadaWithUsdCurrency(
            product = ownProduct,
            sessionData = sessionDataProvider.setBrandUser(brand.token),
        )

        with(pricingData.single()) {
            assertThat(minOptionWholesalePrice?.amountCents).isEqualTo(36_00)
            assertThat(minOptionWholesalePrice?.currency).isEqualTo("USD")
            assertThat(minOptionRetailPrice?.amountCents).isEqualTo(72_00)
            assertThat(minOptionRetailPrice?.currency).isEqualTo("USD")
            assertThat(minOptionBrandCode).isEqualTo("usa-and-can")
        }
    }

    @Test
    fun `brand session keeps session-location price for other brands' products`() {
        val sessionBrand = testSetupHelper.createBrand()
        val otherProduct = createProductWithUsaAndCanPrices(testSetupHelper.createBrand().token)

        val pricingData = produceInCanadaWithUsdCurrency(
            product = otherProduct,
            sessionData = sessionDataProvider.setBrandUser(sessionBrand.token),
        )

        with(pricingData.single()) {
            assertThat(minOptionWholesalePrice).isEqualTo(moneyChanger.convert(moneyOf(49_50L, CAD), USD))
            assertThat(minOptionRetailPrice).isEqualTo(moneyChanger.convert(moneyOf(99_00L, CAD), USD))
        }
    }

    private fun createProductWithUsaAndCanPrices(brandToken: Token<BRAND>): ProductEvent {
        val product = testSetupHelper.createProductForBrand(brandToken, createProductOption = false)
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brandToken,
            brandCode = "usa-and-can",
            prices = listOf(
                Price(
                    geoConstraint = GeoConstraint(country = USA.iso3166alpha3),
                    wholesalePrice = moneyOf(36_00L, USD),
                    retailPrice = moneyOf(72_00L, USD),
                ),
                Price(
                    geoConstraint = GeoConstraint(country = CAN.iso3166alpha3),
                    wholesalePrice = moneyOf(49_50L, CAD),
                    retailPrice = moneyOf(99_00L, CAD),
                ),
            ),
        )
        return product
    }

    private fun produceInCanadaWithUsdCurrency(
        product: ProductEvent,
        sessionData: SessionData,
    ): List<ProductPricingData> {
        return productPricingDataProducer.produce(
            layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
            sessionData = sessionData,
            userSessionLocation = UserSessionLocation(country = CAN),
            currency = USD,
        )
    }

    private fun createProductWithCheapOosAndExpensiveForSaleOptions(
        allowSalesWhenOutOfStock: Boolean = false,
    ): ProductEvent {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brand.token,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            createProductOption = false,
        )

        createOptionWithPrice(product, brand.token, "cheap-oos", SALES_PAUSED, 5_00L, 10_00L)
        createOptionWithPrice(product, brand.token, "expensive-for-sale", FOR_SALE, 20_00L, 40_00L)

        return product
    }

    private fun createOptionWithPrice(
        product: ProductEvent,
        brandToken: Token<BRAND>,
        brandCode: String,
        state: State,
        wholesaleCents: Long,
        retailCents: Long,
    ) {
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brandToken,
            brandCode = brandCode,
            state = state,
            prices = listOf(
                Price(
                    geoConstraint = GeoConstraint(country = USA.iso3166alpha3),
                    wholesalePrice = moneyOf(wholesaleCents, USD),
                    retailPrice = moneyOf(retailCents, USD),
                ),
            ),
        )
    }

    private fun produceAsRetailer(product: ProductEvent): List<ProductPricingData> {
        val productAsProto = testSetupHelper.getLayoutProduct(product)
        val retailerUser = retailerUserTesterFactory.create()

        return retailerUser.inSession {
            productPricingDataProducer.produce(
                layoutProducts = listOf(productAsProto),
                sessionData = sessionDataProvider.get()!!,
                userSessionLocation = userSessionLocationProvider.get(),
                currency = USD,
            )
        }
    }
}
