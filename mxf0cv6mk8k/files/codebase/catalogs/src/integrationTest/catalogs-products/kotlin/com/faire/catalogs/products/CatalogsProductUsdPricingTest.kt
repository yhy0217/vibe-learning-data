package com.faire.catalogs.products

import com.faire.address.GeoConstraints
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.DataUpdateStrategy.MERGE
import com.faire.api.DataUpdateStrategy.REPLACE
import com.faire.api.hasLocalizedMessageContaining
import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.api.isUnwrappedTypedServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.updateProduct
import com.faire.core.cache.TestCoreWireCacheModule
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.protos.withoutLegacySaleStateFields
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.updateSingleOption
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.ObjectAssert
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductUsdPricingTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        TestCoreWireCacheModule,
    )

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `updating product with missing USD price not allowed using price REPLACE`() {
        val product = productBuilderProvider.get().build(brand)
        val updateProduct = product
            .toBrandProductUpdate()
            .updateSingleOption {
                copy(
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
                            wholesalePrice = moneyOf(5_00L, CurrencyUnit.EUR),
                            retailPrice = moneyOf(10_00L, CurrencyUnit.EUR),
                        ),
                    ),
                )
            }

        assertThatThrownBy {
            catalogsCRUDApiHelper.updateProduct(product = updateProduct, pricesStrategy = REPLACE)
        }.isUnwrappedTypedServiceException<ProductValidationException, _>(ProductValidationException.Type.NO_OPTION_PRICING_IN_CURRENCY_OR_USD)
            .hasMessageContaining(
                "Product option must have price specified in either brand's currency (USD) or USD",
            )
    }

    @Test
    fun `updating product with missing USD price allowed using price MERGE`() {
        val product = productBuilderProvider.get()
            .setProductAndOptionPrice(wholesalePriceUsdCents = 10_00L, retailPriceUsdCents = 20_00L)
            .build(brand)
        val updateProduct = product
            .toBrandProductUpdate()
            .updateSingleOption {
                copy(
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
                            wholesalePrice = moneyOf(5_00L, CurrencyUnit.EUR),
                            retailPrice = moneyOf(10_00L, CurrencyUnit.EUR),
                        ),
                    ),
                )
            }

        catalogsCRUDApiHelper.updateProduct(product = updateProduct, pricesStrategy = MERGE)
        val updatedProduct = brandUser.getProduct(product.token!!)

        assertThat(updatedProduct.options.single())
            .hasUSDPricingEqualTo(wholesalePriceCents = 10_00L, retailPriceCents = 20_00L)
    }

    @Test
    fun `creating product with missing USD prices fail validation`() {
        val product = productBuilderProvider.get().build(brand)
        val createProduct = product
            .withoutLegacySaleStateFields()
            .copy(token = null, name = "No prices product")
            .updateSingleOption {
                copy(
                    token = null,
                    wholesalePriceCents = null,
                    retailPriceCents = null,
                    prices =
                    listOf(
                        ProductOption.Price(
                            geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
                            wholesalePrice = moneyOf(5_00L, CurrencyUnit.EUR),
                            retailPrice = moneyOf(10_00L, CurrencyUnit.EUR),
                        ),
                    ),
                )
            }

        assertThatThrownBy {
            brandUser.createProduct(createProduct)
        }.isServiceException(ProductValidationException.Type.NO_OPTION_PRICING_IN_CURRENCY_OR_USD)
            .hasLocalizedMessageContaining(
                "Product option must have price specified in either brand's currency (USD) or USD",
            )
    }

    @Test
    fun `creating a product with mismatched cents and USD price fields fails validation`() {
        val product = productBuilderProvider.get().build(brand)
        val createProduct = product
            .withoutLegacySaleStateFields()
            .copy(
                token = null, // create new product
                name = "No prices product",
            )
            .updateSingleOption {
                copy(
                    token = null,
                    wholesalePriceCents = 5_00L,
                    retailPriceCents = 10_00L,
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = USA_GEOCONSTRAINT,
                            wholesalePrice = moneyOf(15_00L, CurrencyUnit.USD),
                            retailPrice = moneyOf(30_00L, CurrencyUnit.USD),
                        ),
                    ),
                )
            }

        assertThatThrownBy { brandUser.createProduct(createProduct) }
            .isBadRequest("Wholesale price fields are mismatched between product option and prices list")
    }

    @Test
    fun `updating a product with mismatched cents and USD price fields fails validation`() {
        val product = productBuilderProvider.get().build(brand)
        val updateProduct = product
            .withoutLegacySaleStateFields()
            .copy(name = "No prices product")
            .updateSingleOption {
                copy(
                    token = null,
                    wholesalePriceCents = 5_00L,
                    retailPriceCents = 10_00L,
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = USA_GEOCONSTRAINT,
                            wholesalePrice = moneyOf(15_00L, CurrencyUnit.USD),
                            retailPrice = moneyOf(30_00L, CurrencyUnit.USD),
                        ),
                    ),
                )
            }

        assertThatThrownBy { brandUser.updateProduct(updateProduct) }
            .isBadRequest("Wholesale price fields are mismatched between product option and prices list")
    }

    @Test
    fun `product option price can be set with cents fields and no USD price`() {
        val product = productBuilderProvider.get().build(brand)
        val updateProduct = product
            .withoutLegacySaleStateFields()
            .copy(name = "No prices product")
            .updateSingleOption {
                copy(
                    wholesalePriceCents = 50_00L,
                    retailPriceCents = 100_00L,
                    prices = listOf(),
                )
            }

        updateProductAndAssertUSDPricing(
            product = updateProduct,
            wholesalePriceCents = 50_00L,
            retailPriceCents = 100_00L,
        )
    }

    @Test
    fun `product option price can be set with price fields and null cents fields`() {
        val product = productBuilderProvider.get().build(brand)
        val updateProduct = product
            .withoutLegacySaleStateFields()
            .copy(name = "No cents product")
            .updateSingleOption {
                copy(
                    wholesalePriceCents = null,
                    retailPriceCents = null,
                    prices =
                    listOf(
                        ProductOption.Price(
                            geoConstraint = USA_GEOCONSTRAINT,
                            wholesalePrice = moneyOf(50_00L, CurrencyUnit.USD),
                            retailPrice = moneyOf(100_00L, CurrencyUnit.USD),
                        ),
                    ),
                )
            }

        updateProductAndAssertUSDPricing(
            product = updateProduct,
            wholesalePriceCents = 50_00L,
            retailPriceCents = 100_00L,
        )
    }

    @Test
    fun `product create with mismatched currencies fails`() {
        val product = productBuilderProvider.get().build(brand)
        val updateProduct = product
            .withoutLegacySaleStateFields()
            .copy(name = "No cents product")
            .updateSingleOption {
                copy(
                    wholesalePriceCents = null,
                    retailPriceCents = null,
                    prices = listOf(
                        ProductOption.Price(
                            // cannot use mismatched currencies.
                            geoConstraint = USA_GEOCONSTRAINT,
                            wholesalePrice = moneyOf(50_00L, CurrencyUnit.USD),
                            retailPrice = moneyOf(100_00L, CurrencyUnit.CAD),
                        ),
                    ),
                )
            }

        assertThatThrownBy { brandUser.updateProduct(updateProduct) }
            .isBadRequest("currency for prices do not match: wholesalePrice is USD but retailPrice is CAD")
    }

    private fun updateProductAndAssertUSDPricing(product: Product, wholesalePriceCents: Long, retailPriceCents: Long) {
        with(brandUser.updateProduct(product).product!!) {
            assertThat(options.single()).hasUSDPricingEqualTo(wholesalePriceCents, retailPriceCents)
        }

        // because so many filters are applied to populate the prices, also check the db state
        val option = transactor.callPrimaryReadOnly { session: ReadSession ->
            wireAdapter.toWire(ProductQueries.findByToken(session, product.token!!).getNonDeletedOptions().single())
        }
        // With option from the DB we can only check the fields in option.prices because everything else is set by wire
        // filters.
        with(option) {
            val usdPrice = prices.single { it.geoConstraint == USA_GEOCONSTRAINT }
            assertThat(usdPrice.wholesalePrice).isEqualToUSD(wholesalePriceCents)
            assertThat(usdPrice.retailPrice).isEqualToUSD(retailPriceCents)
        }
    }
}

private fun ObjectAssert<ProductOption>.hasUSDPricingEqualTo(
    wholesalePriceCents: Long,
    retailPriceCents: Long,
): ObjectAssert<ProductOption> {
    satisfies { option ->
        assertThat(option.wholesalePriceCents).isEqualTo(wholesalePriceCents)
        assertThat(option.retailPriceCents).isEqualTo(retailPriceCents)
        assertThat(option.wholesalePrice).isEqualToUSD(wholesalePriceCents)
        assertThat(option.retailPrice).isEqualToUSD(retailPriceCents)

        val usdPrice = option.prices.single { it.geoConstraint == USA_GEOCONSTRAINT }
        assertThat(usdPrice.wholesalePrice).isEqualToUSD(wholesalePriceCents)
        assertThat(usdPrice.retailPrice).isEqualToUSD(retailPriceCents)
    }
    return this
}
