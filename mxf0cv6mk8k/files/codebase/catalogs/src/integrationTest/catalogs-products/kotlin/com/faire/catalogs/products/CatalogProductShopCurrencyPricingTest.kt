package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.api.DataUpdateStrategy
import com.faire.api.hasDebugMessageContaining
import com.faire.api.hasLocalizedMessage
import com.faire.api.hasLocalizedMessageContaining
import com.faire.api.isServiceException
import com.faire.api.isUnwrappedTypedServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.updateProduct
import com.faire.common.toFaireCurrencyUnit
import com.faire.common.toToken
import com.faire.core.cache.TestCoreWireCacheModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToEUR
import com.faire.core.money.isEqualToGBP
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.protos.withoutLegacySaleStateFields
import com.faire.product.ProductBuilder
import com.faire.product.addOrUpdatePrice
import com.faire.product.buildUsaPrice
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.getOption
import com.faire.product.updateSingleOption
import com.faire.product.updateSpecificOption
import com.faire.proto.data.ProductOption
import com.faire.service.LocalizedMessage
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogProductShopCurrencyPricingTest {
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
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get()
            .setBasedIn(Country.FRA)
            .setShopCurrency(CurrencyUnit.EUR.toFaireCurrencyUnit())
            .build()
        brandUser = brandUserTesterFactory.signUp(brand)

        taxonomyTypeTestUtils.createTaxonomiesForTest()
    }

    @Test
    fun `updating product with missing shop currency price not allowed using price REPLACE`() {
        val product = productBuilderProvider.get()
            .setProductAndOptionPrice(wholesalePriceUsdCents = 10_00L, retailPriceUsdCents = 20_00L)
            .setTaxonomyType("Coffee Beans")
            .build(brand)
        val updateProduct = product
            .withoutLegacySaleStateFields()
            .toBrandProductUpdate()
            .updateSingleOption {
                copy(
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = GeoConstraints.GBR_GEOCONSTRAINT,
                            wholesalePrice = moneyOf(5_00L, CurrencyUnit.GBP),
                            retailPrice = moneyOf(10_00L, CurrencyUnit.GBP),
                        ),
                    ),
                )
            }
        assertThatThrownBy {
            catalogsCRUDApiHelper.updateProduct(
                product = updateProduct,
                pricesStrategy = DataUpdateStrategy.REPLACE,
            )
        }.isUnwrappedTypedServiceException<ProductValidationException, _>(ProductValidationException.Type.NO_OPTION_PRICING_IN_CURRENCY_OR_USD)
            .hasLocalizedMessage(
                LocalizedMessage(
                    localizationKey = "product_option.validation.missing_price_in_currency",
                    CurrencyUnit.EUR.code,
                ),
            )
    }

    @Test
    fun `updating product with missing shop currency price allowed using price MERGE`() {
        val product = productBuilderProvider.get()
            .setProductAndOptionPrice(wholesalePriceUsdCents = 10_00L, retailPriceUsdCents = 20_00L)
            .setTaxonomyType("Coffee Beans")
            .build(brand)
        val updateProduct = product
            .withoutLegacySaleStateFields()
            .toBrandProductUpdate()
            .updateSingleOption {
                copy(
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = GeoConstraints.GBR_GEOCONSTRAINT,
                            wholesalePrice = moneyOf(5_00L, CurrencyUnit.GBP),
                            retailPrice = moneyOf(10_00L, CurrencyUnit.GBP),
                        ),
                    ),
                )
            }

        catalogsCRUDApiHelper.updateProduct(product = updateProduct, pricesStrategy = DataUpdateStrategy.MERGE)
        val updatedProduct = brandUser.getProduct(product.token?.toToken()!!)

        val usaPrice =
            updatedProduct.options.single().prices.single { it.geoConstraint == GeoConstraints.USA_GEOCONSTRAINT }
        assertThat(usaPrice.wholesalePrice).isEqualToUSD(10_00L)
        assertThat(usaPrice.retailPrice).isEqualToUSD(20_00L)
        val gbrPrice =
            updatedProduct.options.single().prices.single { it.geoConstraint == GeoConstraints.GBR_GEOCONSTRAINT }
        assertThat(gbrPrice.wholesalePrice).isEqualToGBP(5_00L)
        assertThat(gbrPrice.retailPrice).isEqualToGBP(10_00L)
    }

    @Test
    fun `creating product with missing shop currency prices fail validation`() {
        val product = productBuilderProvider.get()
            .setTaxonomyType("Coffee Beans")
            .build(brand)

        val createProduct = product
            .withoutLegacySaleStateFields()
            .copy(
                token = null,
                name = "No prices product",
            )
            .updateSingleOption {
                copy(
                    token = null,
                    wholesalePriceCents = null,
                    retailPriceCents = null,
                    wholesalePrice = null,
                    retailPrice = null,
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = GeoConstraints.GBR_GEOCONSTRAINT,
                            wholesalePrice = moneyOf(5_00L, CurrencyUnit.GBP),
                            retailPrice = moneyOf(10_00L, CurrencyUnit.GBP),
                        ),
                    ),
                )
            }

        val expectedMessage = "Product option must have price specified in either brand's currency (EUR) or USD"
        assertThatThrownBy { brandUser.createProduct(createProduct) }
            .isServiceException(ProductValidationException.Type.NO_OPTION_PRICING_IN_CURRENCY_OR_USD)
            .hasLocalizedMessageContaining(expectedMessage)
            .hasDebugMessageContaining(expectedMessage)
    }

    @Test
    fun `creating product with shop currency and no USD succeeds`() {
        val product = productBuilderProvider.get()
            .setTaxonomyType("Coffee Beans")
            .build(brand)
        val createProduct = product
            .withoutLegacySaleStateFields()
            .copy(
                token = null,
                name = "No prices product",
            )
            .updateSingleOption {
                copy(
                    token = null,
                    wholesalePriceCents = null,
                    retailPriceCents = null,
                    wholesalePrice = null,
                    retailPrice = null,
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
                            wholesalePrice = moneyOf(5_00L, CurrencyUnit.EUR),
                            retailPrice = moneyOf(10_00L, CurrencyUnit.EUR),
                        ),
                    ),
                )
            }
        var productResponse = brandUser.createProduct(createProduct)
        var euPrice = productResponse.product!!.options.single()
            .prices
            .single { it.geoConstraint == GeoConstraints.EU_GEOCONSTRAINT }

        assertThat(euPrice.wholesalePrice).isEqualToEUR(5_00L)
        assertThat(euPrice.retailPrice).isEqualToEUR(10_00L)
        assertThat(productResponse.product!!.options.single().prices)
            .allSatisfy { it.geoConstraint != GeoConstraints.USA_GEOCONSTRAINT }

        val updateProduct = createProduct
            .updateSingleOption {
                addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 10_00L, retailPriceMinor = 20_00L))
            }

        productResponse = brandUser.createProduct(updateProduct)
        val usPrice =
            productResponse.product!!.options.single().prices.single { it.geoConstraint == GeoConstraints.USA_GEOCONSTRAINT }
        assertThat(usPrice.wholesalePrice).isEqualToUSD(10_00L)
        assertThat(usPrice.retailPrice).isEqualToUSD(20_00L)

        euPrice =
            productResponse.product!!.options.single().prices.single { it.geoConstraint == GeoConstraints.EU_GEOCONSTRAINT }
        assertThat(euPrice.wholesalePrice).isEqualToEUR(5_00L)
        assertThat(euPrice.retailPrice).isEqualToEUR(10_00L)
    }

    @Test
    fun `creating product with two options one with USD prices and one with shop currency prices`() {
        val product = productBuilderProvider.get()
            .addVariations("Size", "S", "M")
            .setTaxonomyType("Coffee Beans")
            .setName("Two option product")
            .build(brand)

        val createProduct = product
            .withoutLegacySaleStateFields()
            .copy(
                token = null,
            )
            .updateSpecificOption(product.getOption("S")) {
                copy(
                    token = null,
                    wholesalePriceCents = null,
                    retailPriceCents = null,
                    wholesalePrice = null,
                    retailPrice = null,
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
            .updateSpecificOption(product.getOption("M")) {
                copy(
                    token = null,
                    wholesalePriceCents = null,
                    retailPriceCents = null,
                    wholesalePrice = null,
                    retailPrice = null,
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                            wholesalePrice = moneyOf(5_00L, CurrencyUnit.USD),
                            retailPrice = moneyOf(10_00L, CurrencyUnit.USD),
                        ),
                    ),
                )
            }

        val productResponse = brandUser.createProduct(createProduct)

        val smallOptionPrice = productResponse.product!!.options.single { it.name == "S" }.prices.single()
        with(smallOptionPrice) {
            assertThat(wholesalePrice).isEqualToEUR(5_00L)
            assertThat(retailPrice).isEqualToEUR(10_00L)
        }

        val mediumOptionPrice = productResponse.product!!.options.single { it.name == "M" }.prices.single()
        with(mediumOptionPrice) {
            assertThat(wholesalePrice).isEqualToUSD(5_00L)
            assertThat(retailPrice).isEqualToUSD(10_00L)
        }
    }

    @Test
    fun `creating product with USD and no shop currency succeeds`() {
        val product = productBuilderProvider.get()
            .setTaxonomyType("Coffee Beans")
            .getDraftProduct(brand.token.id)

        val createProduct = product
            .withoutLegacySaleStateFields()
            .copy(
                token = null,
                name = "No prices product",
            )
            .updateSingleOption {
                copy(
                    token = null,
                    wholesalePriceCents = null,
                    retailPriceCents = null,
                    wholesalePrice = null,
                    retailPrice = null,
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                            wholesalePrice = moneyOf(5_00L, CurrencyUnit.USD),
                            retailPrice = moneyOf(10_00L, CurrencyUnit.USD),
                        ),
                    ),
                )
            }
        val productResponse = brandUser.createProduct(createProduct)
        val usaPrice =
            productResponse.product!!.options.single().prices.single { it.geoConstraint == GeoConstraints.USA_GEOCONSTRAINT }
        assertThat(usaPrice.wholesalePrice).isEqualToUSD(5_00L)
        assertThat(usaPrice.retailPrice).isEqualToUSD(10_00L)
        assertThat(productResponse.product!!.options.single().prices)
            .allSatisfy { it.geoConstraint != GeoConstraints.EU_GEOCONSTRAINT }
    }

    @Test
    fun `updating product to remove USD price succeeds using price REPLACE`() {
        val product = productBuilderProvider.get()
            .setTaxonomyType("Coffee Beans")
            .setProductAndOptionPrice(wholesalePriceUsdCents = 10_00L, retailPriceUsdCents = 20_00L)
            .build(brand)
        val updateProduct = product
            .withoutLegacySaleStateFields()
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

        catalogsCRUDApiHelper.updateProduct(product = updateProduct, pricesStrategy = DataUpdateStrategy.REPLACE)
        val updatedProduct = brandUser.getProduct(product.token!!.toToken())
        assertThat(updatedProduct.options.single().prices)
            .allSatisfy { it.geoConstraint != GeoConstraints.USA_GEOCONSTRAINT }

        val euPrice =
            updatedProduct.options.single().prices.single { it.geoConstraint == GeoConstraints.EU_GEOCONSTRAINT }
        assertThat(euPrice.wholesalePrice).isEqualToEUR(5_00L)
        assertThat(euPrice.retailPrice).isEqualToEUR(10_00L)
    }
}
