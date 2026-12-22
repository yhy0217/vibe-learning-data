package com.faire.shop_integration.faire.brand

import com.faire.address.Country.DEU
import com.faire.address.Country.NZL
import com.faire.address.Country.USA
import com.faire.address.toPriceRegion
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.updateProductOption
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toJodaCurrencyUnit
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.currency.CurrencyUnit.EUR
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.CountryGroup.EUROPE
import com.faire.proto.data.CountryGroup.NORTH_AMERICA
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.product.PriceRegion
import com.faire.shop_integration.faire.product.DbFaireProductOptionTable
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class ProductOptionEventConsumerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun consume() {
        val brandToken = Token.generate<BRAND>()
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)

        val usdPrice = ProductOption.Price(
            geoConstraint = GeoConstraint(country = USA.iso3166alpha3, countryGroup = NORTH_AMERICA),
            wholesalePrice = FaireMoney(amountCents = 1000, currency = USD.name),
            retailPrice = FaireMoney(amountCents = 2000, currency = USD.name),
        )
        val eurPrice = ProductOption.Price(
            geoConstraint = GeoConstraint(country = DEU.iso3166alpha3, countryGroup = EUROPE),
            wholesalePrice = FaireMoney(amountCents = 1500, currency = EUR.name),
            retailPrice = FaireMoney(amountCents = 3000, currency = EUR.name),
        )

        // event published and entities are created.
        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
            saleState = Product.State.FOR_SALE,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            prices = listOf(usdPrice),
            deletedPrices = listOf(eurPrice),
        )
        val faireProductOptionToken = productOptionEvent.token

        with(getSaleState(faireProductOptionToken)) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(expectedShipDate).isNull()
            assertThat(expectedShipWindowDays).isNull()
            assertThat(orderabilityType).isEqualTo(ProductOption.OrderabilityType.IMMEDIATE)
        }

        assertFaireBrandProductOptionPriceConsumed(
            faireProductOptionToken = faireProductOptionToken,
            priceRegion = usdPrice.geoConstraint!!.toPriceRegion(),
            expectedSourceVersion = 1L,
            expectedWholesalePriceCents = 1000,
            expectedRetailPriceCents = 2000,
            expectedCurrency = USD,
            isDeleted = false,
        )
        assertFaireBrandProductOptionPriceConsumed(
            faireProductOptionToken = faireProductOptionToken,
            priceRegion = eurPrice.geoConstraint!!.toPriceRegion(),
            expectedSourceVersion = 1L,
            expectedWholesalePriceCents = 1500,
            expectedRetailPriceCents = 3000,
            expectedCurrency = EUR,
            isDeleted = true,
        )

        // update the non-deleted the USD price and undelete the EUR price.
        serviceEventFixture.updateProductOption(faireProductOptionToken) { event ->
            event.copy(
                state = Product.State.SALES_PAUSED,
                orderabilityType = ProductOption.OrderabilityType.PREORDER,
                expectedShipDate = DateTime(2024, 12, 1, 0, 0),
                expectedShipWindowDays = 5,
                prices = listOf(
                    usdPrice.copy(
                        wholesalePrice = FaireMoney(amountCents = 1200, currency = USD.name),
                        retailPrice = FaireMoney(amountCents = 2400, currency = USD.name),
                    ),
                    eurPrice,
                ),
                deletedPrices = listOf(),
            )
        }

        with(getSaleState(faireProductOptionToken)) {
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(expectedShipDate).isEqualTo(DateTime(2024, 12, 1, 0, 0))
            assertThat(expectedShipWindowDays).isEqualTo(5)
            assertThat(orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)
        }

        assertFaireBrandProductOptionPriceConsumed(
            faireProductOptionToken = faireProductOptionToken,
            priceRegion = usdPrice.geoConstraint!!.toPriceRegion(),
            expectedSourceVersion = 2L,
            expectedWholesalePriceCents = 1200,
            expectedRetailPriceCents = 2400,
            expectedCurrency = USD,
            isDeleted = false,
        )
        assertFaireBrandProductOptionPriceConsumed(
            faireProductOptionToken = faireProductOptionToken,
            priceRegion = eurPrice.geoConstraint!!.toPriceRegion(),
            expectedSourceVersion = 2L,
            expectedWholesalePriceCents = 1500,
            expectedRetailPriceCents = 3000,
            expectedCurrency = EUR,
            isDeleted = false,
        )

        // event published with a lower version is not consumed and the entity is not changed.
        eventBus.simulatePublish(
            productOptionEvent.copy(
                version = 1L,
                state = Product.State.NOT_FOR_SALE,
                prices = listOf(
                    usdPrice.copy(
                        wholesalePrice = FaireMoney(amountCents = 4000, currency = USD.name),
                        retailPrice = FaireMoney(amountCents = 8000, currency = USD.name),
                    ),
                ),
                deletedPrices = listOf(eurPrice),
            ),
        )

        with(getSaleState(faireProductOptionToken)) {
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(expectedShipDate).isEqualTo(DateTime(2024, 12, 1, 0, 0))
            assertThat(expectedShipWindowDays).isEqualTo(5)
            assertThat(orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)
        }

        assertFaireBrandProductOptionPriceConsumed(
            faireProductOptionToken = faireProductOptionToken,
            priceRegion = usdPrice.geoConstraint!!.toPriceRegion(),
            expectedSourceVersion = 2L,
            expectedWholesalePriceCents = 1200,
            expectedRetailPriceCents = 2400,
            expectedCurrency = USD,
            isDeleted = false,
        )
        assertFaireBrandProductOptionPriceConsumed(
            faireProductOptionToken = faireProductOptionToken,
            priceRegion = eurPrice.geoConstraint!!.toPriceRegion(),
            expectedSourceVersion = 2L,
            expectedWholesalePriceCents = 1500,
            expectedRetailPriceCents = 3000,
            expectedCurrency = EUR,
            isDeleted = false,
        )
    }

    @Test
    fun `consume without prices`() {
        val brandToken = Token.generate<BRAND>()
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)

        repeat(3) {
            serviceEventFixture.createProductOption(
                brandToken = brandToken,
                productToken = productEvent.token,
            )
        }

        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
            saleState = Product.State.FOR_SALE,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            prices = listOf(),
            deletedPrices = listOf(),
            expectedShipDate = null,
            expectedShipWindowDays = null,
        )

        with(getSaleState(productOptionEvent.token)) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(expectedShipDate).isNull()
            assertThat(expectedShipWindowDays).isNull()
            assertThat(orderabilityType).isEqualTo(ProductOption.OrderabilityType.IMMEDIATE)
        }
    }

    @Test
    fun `consume NZD price`() {
        val brandToken = Token.generate<BRAND>()
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)

        val nzdPrice = ProductOption.Price(
            geoConstraint = GeoConstraint(country = NZL.iso3166alpha3),
            wholesalePrice = FaireMoney(amountCents = 1500, currency = "NZD"),
            retailPrice = FaireMoney(amountCents = 3000, currency = "NZD"),
        )

        // event published and entities are created.
        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
            saleState = Product.State.FOR_SALE,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            prices = listOf(nzdPrice),
        )
        val faireProductOptionToken = productOptionEvent.token

        with(getSaleState(faireProductOptionToken)) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(expectedShipDate).isNull()
            assertThat(expectedShipWindowDays).isNull()
            assertThat(orderabilityType).isEqualTo(ProductOption.OrderabilityType.IMMEDIATE)
        }

        assertFaireBrandProductOptionPriceConsumed(
            faireProductOptionToken = faireProductOptionToken,
            priceRegion = nzdPrice.geoConstraint!!.toPriceRegion(),
            expectedSourceVersion = 1L,
            expectedWholesalePriceCents = 1500,
            expectedRetailPriceCents = 3000,
            expectedCurrency = CurrencyUnit.NZD,
            isDeleted = false,
        )
    }

    private fun getSaleState(productOptionToken: Token<PRODUCT_OPTION>): SaleState {
        return transactor.callPrimaryReadOnly { session ->
            val dbProductOption = session.createYawnCriteria(DbFaireProductOptionTable) { faireProductOptions ->
                addEq(faireProductOptions.token, productOptionToken)
            }.uniqueResult()!!

            SaleState(
                state = dbProductOption.state,
                expectedShipDate = dbProductOption.expectedShipDate,
                expectedShipWindowDays = dbProductOption.expectedShipWindowDays,
                orderabilityType = dbProductOption.orderabilityType,
            )
        }
    }

    private data class SaleState(
        val state: Product.State,
        val expectedShipDate: DateTime?,
        val expectedShipWindowDays: Int?,
        val orderabilityType: ProductOption.OrderabilityType?,
    )

    private fun assertFaireBrandProductOptionPriceConsumed(
        faireProductOptionToken: Token<PRODUCT_OPTION>,
        priceRegion: PriceRegion,
        expectedSourceVersion: Long,
        expectedWholesalePriceCents: Long,
        expectedRetailPriceCents: Long,
        expectedCurrency: CurrencyUnit,
        isDeleted: Boolean,
    ) {
        transactor.callReplicaReadOnly { session ->
            val dbFaireBrandProductOptionPrice = FaireBrandProductOptionPriceQueries
                .singleOrNullByFaireProductOptionTokenAndPriceRegion(
                    session = session,
                    faireProductOptionToken = faireProductOptionToken,
                    priceRegion = priceRegion,
                )!!

            with(dbFaireBrandProductOptionPrice) {
                assertThat(sourceVersion).isEqualTo(expectedSourceVersion)
                assertThat(wholesalePriceCents).isEqualTo(expectedWholesalePriceCents)
                assertThat(retailPriceCents).isEqualTo(expectedRetailPriceCents)
                assertThat(currency).isEqualTo(expectedCurrency.toJodaCurrencyUnit())
                assertThat(deleted).isEqualTo(isDeleted)
            }
        }
    }
}
