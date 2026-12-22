package com.faire.catalogs.products

import com.faire.address.GeoConstraints
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.service.ProductTesterPriceManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.product.PriceRegion
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductTesterPriceManagerUnitTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productTesterPriceManager: ProductTesterPriceManager

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `test merging tester price stores both`() {
        val product = productBuilderProvider.get()
            .setTesterPrices(
                ProductTesterPrice(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    testerPrice = moneyOf(700L, CurrencyUnit.USD),
                ),
            )
            .addProductOptionVariant("Color", "Green")
            .build(brand)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            productTesterPriceManager.createOrUpdateTesterPricesWithMerge(
                session,
                dbProduct,
                listOf(
                    ProductTesterPrice(
                        geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
                        testerPrice = moneyOf(500L, CurrencyUnit.EUR),
                    ),
                ),
            )
            session.update(dbProduct)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            assertThat(dbProduct.testerPrices).hasSize(2)
            assertThat(dbProduct.testerPrices.single { it.priceRegion == PriceRegion.USA }.amountMinor)
                .isEqualTo(700)
            assertThat(dbProduct.testerPrices.single { it.priceRegion == PriceRegion.EUROPEAN_UNION }.amountMinor)
                .isEqualTo(500)
        }
    }

    @Test
    fun `test replacing tester price clears old prices`() {
        val product = productBuilderProvider.get()
            .addProductOptionVariant("Color", "Green")
            .setTesterPrices(
                ProductTesterPrice(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    testerPrice = moneyOf(700L, CurrencyUnit.USD),
                ),
                ProductTesterPrice(
                    geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
                    testerPrice = moneyOf(500L, CurrencyUnit.EUR),
                ),
            )
            .build(brand)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            productTesterPriceManager.createOrUpdateTesterPricesWithReplace(
                session,
                dbProduct,
                listOf(
                    ProductTesterPrice(
                        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                        testerPrice = moneyOf(600L, CurrencyUnit.USD),
                    ),
                    ProductTesterPrice(
                        geoConstraint = GeoConstraints.GBR_GEOCONSTRAINT,
                        testerPrice = moneyOf(300L, CurrencyUnit.GBP),
                    ),
                ),
            )
            session.update(dbProduct)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            assertThat(dbProduct.testerPrices).hasSize(2)
            assertThat(dbProduct.testerPrices.single { it.priceRegion == PriceRegion.USA }.amountMinor)
                .isEqualTo(600)
            assertThat(dbProduct.testerPrices.single { it.priceRegion == PriceRegion.GBR }.amountMinor)
                .isEqualTo(300)
            assertThat(dbProduct.testerPrices.firstOrNull { it.priceRegion == PriceRegion.EUROPEAN_UNION }).isNull()
        }
    }
}
