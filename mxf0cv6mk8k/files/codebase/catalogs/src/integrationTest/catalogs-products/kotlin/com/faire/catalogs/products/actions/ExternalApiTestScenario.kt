package com.faire.catalogs.products.actions

import com.faire.address.GeoConstraints
import com.faire.brands.BrandEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.product.ProductBuilder
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.EXTERNAL_API_PRODUCTS)
internal data class ExternalApiTestScenario(
    val brand: BrandEvent,
    val brandUser: BrandUserTester,
    val product: Product,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val productBuilderProvider: Provider<ProductBuilder>,
        private val clock: TestClock,
        private val taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils,
    ) : TestScenarioFactory<ExternalApiTestScenario>() {
        override fun create(): ExternalApiTestScenario {
            taxonomyTypeTestUtils.createTaxonomiesForTest()
            val brand = brandBuilderProvider.get().build(LocaleKey.ENGLISH)
            val brandUser = brandUserTesterFactory.signUp(brand)
            val product = productBuilderProvider.get()
                .setName("bird bath product")
                .setDescription("this is a bird bath")
                .setShortDescription("this is a b")
                .setImages(
                    listOf(
                        Image(url = "https://example.com/three.jpg", sequence = 3),
                        Image(url = "https://example.com/two.jpg", sequence = 2),
                        Image(url = "https://example.com/one.jpg", sequence = 1, type = Image.Type.HERO),
                    ),
                )
                .withVariationMap(
                    ProductVariationMap(
                        entries = listOf(
                            ProductVariationMap.Entry(
                                name = "color",
                                values = listOf("blue", "red"),
                            ),
                            ProductVariationMap.Entry(
                                name = "size",
                                values = listOf("small", "medium", "large"),
                            ),
                        ),
                    ),
                )
                .addProductOptions(
                    ProductBuilder.OptionBuilder()
                        .variations(
                            listOf(
                                ProductVariation("color", "red"),
                                ProductVariation("size", "small"),
                            ),
                        )
                        .images(listOf(Image(url = "https://example.com/one.jpg", sequence = 1)))
                        .name("red small option")
                        .brandCode("sku1")
                        .gtinCode("12345670")
                        .idempotenceToken("red-small")
                        .prices(
                            listOf(
                                ProductOption.Price(
                                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                                    wholesalePrice = moneyOf(10_00L, CurrencyUnit.USD),
                                    retailPrice = moneyOf(20_00L, CurrencyUnit.USD),
                                ),
                            ),
                        )
                        .build(),
                    ProductBuilder.OptionBuilder()
                        .variations(
                            listOf(
                                ProductVariation("color", "blue"),
                                ProductVariation("size", "small"),
                            ),
                        )
                        .images(listOf(Image(url = "https://example.com/two.jpg", sequence = 1)))
                        .name("blue small option")
                        .brandCode("sku2")
                        .availableUnits(1L)
                        .backorderedUntilDate(clock.currentDateTime().plusDays(4))
                        .idempotenceToken("blue-small")
                        .prices(
                            listOf(
                                ProductOption.Price(
                                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                                    wholesalePrice = moneyOf(10_00L, CurrencyUnit.USD),
                                    retailPrice = moneyOf(20_00L, CurrencyUnit.USD),
                                ),
                            ),
                        )
                        .build(),
                    ProductBuilder.OptionBuilder()
                        .variations(
                            listOf(
                                ProductVariation("color", "red"),
                                ProductVariation("size", "large"),
                            ),
                        )
                        .images(listOf(Image(url = "https://example.com/three.jpg", sequence = 1)))
                        .name("red large option")
                        .brandCode("sku3")
                        .availableUnits(20L)
                        .idempotenceToken("red-large")
                        .prices(
                            listOf(
                                ProductOption.Price(
                                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                                    wholesalePrice = moneyOf(10_00L, CurrencyUnit.USD),
                                    retailPrice = moneyOf(20_00L, CurrencyUnit.USD),
                                ),
                            ),
                        )
                        .build(),
                )
                .setIdempotenceToken("THIS IS NOT MY CAT")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .setAllowSalesWhenOutOfStock(true)
                .setUnitMultiplier(2L)
                .setMinOrderQuantity(4L)
                .setTaxonomyType("Bird Bath")
                .build(brand)

            return ExternalApiTestScenario(
                brand = brand,
                brandUser = brandUser,
                product = product,
            )
        }
    }
}
