package com.faire.catalogs.prepack
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.createOrUpdatePrepack
import com.faire.catalogs.products.createOrUpdatePrepackBatch
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.proto.InternalBulkCreatePrepacksRequest
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.product.build
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.persistence.Transactor
import com.faire.product.PrePackProductBuilder
import com.faire.product.ProductBuilder
import com.faire.product.addOrUpdatePrice
import com.faire.product.addToVariationMap
import com.faire.product.buildUsaPrice
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.getOption
import com.faire.proto.data.BatchUpdateProductCollectionsRequest
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State.DRAFT
import com.faire.proto.data.ProductCollection.State.PUBLISHED
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.data.ProductVariation
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsBrandPrePacksValidationTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: BrandEvent

    private lateinit var brandUser: BrandUserTester

    private lateinit var thumbnailImage: Image

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUserTester
        brand = testScenario.brand
        thumbnailImage = brandUser.uploadImage()
    }

    @Test
    fun `cannot create prepack without items`() {
        assertThatThrownBy {
            brandUser.createOrUpdatePrepackBatch(
                BatchUpdateProductCollectionsRequest(
                    collectionsToCreateOrUpdate = mutableListOf(
                        ProductCollection(
                            brandToken = brandUser.brandToken,
                            type = ProductCollection.Type.PREPACK,
                        ),
                    ),
                ),
            )
        }.isBadRequest("Prepack could not be activated. Cannot create prepack without items")
    }

    @Test
    fun `prepack cannot contain testers`() {
        val productTesterPrice = ProductTesterPrice(
            geoConstraint = USA_GEOCONSTRAINT,
            testerPrice = moneyOf(5_00L, USD),
        )
        val product = productBuilderProvider.get()
            .setTesterPrices(productTesterPrice)
            .setPricesByWholesale(15_00L)
            .addVariations("Size", "S", "L")
            .build(brand)

        assertThatThrownBy {
            prePackProductBuilderProvider.get()
                .fromProduct(product)
                .setSizeVariations(
                    mapOf(
                        "S" to 2,
                        "L" to 2,
                    ),
                )
                .setPackName("Pack A")
                .build(brandUser)
                .second
        }.isBadRequest()
            .hasMessageContaining("Prepacks cannot contain options with testers")
    }

    @Test
    fun `prepack cannot contain custom products`() {
        val product = productBuilderProvider.get()
            .addVariations("Size", "S", "L")
            .addProductCustomization(
                ProductCustomization(
                    instructions = "Name here",
                    retailerInputMaxChars = 50L,
                    type = CustomizationType.TEXT,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(4_50L, USD),
                        ),
                    ),
                ),
            )
            .build(brand)

        assertThatThrownBy {
            prePackProductBuilderProvider.get()
                .fromProduct(product)
                .setSizeVariations(
                    mapOf(
                        "S" to 2,
                        "L" to 2,
                    ),
                )
                .setPackName("Pack A")
                .build(brandUser)
                .second
        }.isBadRequest()
            .hasMessageContaining("Prepacks cannot contain products with customizations")

        // Make sure that inactive customizations don't count
        val productWithInactiveCustomization = productBuilderProvider.get()
            .addVariations("Size", "S", "L")
            .addProductCustomization(
                ProductCustomization(
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(4_50L, USD),
                        ),
                    ),
                    instructions = "Name here",
                    retailerInputMaxChars = 50L,
                    type = CustomizationType.TEXT,
                    active = false,
                ),
            )
            .build(brand)

        assertThatCode {
            prePackProductBuilderProvider.get()
                .fromProduct(productWithInactiveCustomization)
                .setSizeVariations(
                    mapOf(
                        "S" to 2,
                        "L" to 2,
                    ),
                )
                .setPackName("Pack A")
                .build(brandUser)
                .second
        }.doesNotThrowAnyException()
    }

    @Test
    fun `prepack cannot contain options without size variation`() {
        val product = productBuilderProvider.get()
            .addVariations("Color", "gray", "blue")
            .build(brand)

        assertThatThrownBy {
            brandUser.createOrUpdatePrepack(
                ProductCollection(
                    name = "Pack A",
                    brandToken = brand.token.id,
                    state = PUBLISHED,
                    type = ProductCollection.Type.PREPACK,
                    items = listOf(
                        ProductCollectionItem(
                            productOptionToken = product.options[0].token,
                            productToken = product.token,
                            brandToken = brand.token.id,
                            quantity = 2L,
                        ),
                        ProductCollectionItem(
                            productOptionToken = product.options[1].token,
                            productToken = product.token,
                            brandToken = brand.token.id,
                            quantity = 2L,
                        ),
                    ),
                ),
            )
        }.isBadRequest()
            .hasMessageContaining("Prepacks must contain options that have a size variation")
    }

    @Test
    fun `prepack cannot contain options from different products`() {
        val product1 = productBuilderProvider.get()
            .addVariations("Size", "S", "M")
            .build(brand)
        val product2 = productBuilderProvider.get()
            .addVariations("Size", "S", "M")
            .build(brand)

        val collection = ProductCollection(
            name = "Tasseled cardigan Pack A",
            brandToken = brand.token.id,
            state = PUBLISHED,
            type = ProductCollection.Type.PREPACK,
            items = listOf(
                ProductCollectionItem(
                    productOptionToken = product1.getOption("S").token,
                    productToken = product1.token,
                    brandToken = brand.token.id,
                    quantity = 12L,
                ),
                ProductCollectionItem(
                    productOptionToken = product2.getOption("S").token,
                    productToken = product2.token,
                    brandToken = brand.token.id,
                    quantity = 12L,
                ),
            ),
        )

        assertThatThrownBy {
            brandUser.createOrUpdatePrepack(collection)
        }.isBadRequest()
            .hasMessageContaining("Multiple products found in prepack")
    }

    @Test
    fun `prepacks cannot contain other collections`() {
        val (product, collection) = prePackProductBuilderProvider.get()
            .withProduct {
                setName("Test Product")
                setPrices(listOf(buildUsaPrice(40_00L, 80_00L)))
                setImages(
                    listOf(
                        Image(
                            width = 9,
                            height = 9,
                            url = "$FAIRE_IMAGE_CDN_URL/prepack-image.jpg",
                            type = HERO,
                        ),
                    ),
                )
            }
            .setPackName("Tasseled Cardigan Pack A")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)

        assertThatThrownBy {
            brandUser.createOrUpdatePrepack(
                ProductCollection(
                    brandToken = brand.token.id,
                    type = ProductCollection.Type.PREPACK,
                    name = "Tasseled Cardigan Pack B",
                    items = PrePackProductBuilder.buildCollectionItems(product, 3, 6, 6, 3) +
                        listOf(
                            ProductCollectionItem(
                                productOptionToken = collection.token,
                                quantity = 6L,
                                productToken = product.token,
                            ),
                        ),
                ),
            )
        }.isBadRequest()
            .hasMessageContaining("Prepacks cannot contain other collections")
    }

    @Test
    fun `prepack options must be active unless prepack is unpublished`() {
        val (product, collection) = prePackProductBuilderProvider.get()
            .withProduct {
                setName("Test Product")
                setPrices(listOf(buildUsaPrice(40_00L, 80_00L)))
                setImages(
                    listOf(
                        Image(
                            width = 9,
                            height = 9,
                            url = "$FAIRE_IMAGE_CDN_URL/prepack-image.jpg",
                            type = HERO,
                        ),
                    ),
                )
            }
            .setPackName("Tasseled cardigan Pack A")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .buildProtoOnly(brandUser.getBrandToken())

        brandUser.updateProduct(
            product.copy(
                options = listOf(
                    product.options.first().copy(
                        lifecycleState = Product.LifecycleState.UNPUBLISHED,
                    ),
                ) + product.options.drop(1),
            ),
        )

        assertThatThrownBy {
            brandUser.createOrUpdatePrepack(collection)
        }.isBadRequest().hasMessageContaining("Prepacks cannot contain unpublished options")

        assertThatCode {
            brandUser.createOrUpdatePrepack(collection.copy(state = DRAFT))
        }.doesNotThrowAnyException()
    }

    @Test
    fun `validation errors for multiple prepacks are combined by internalBulkCreatePrepacks`() {
        val product1 = productBuilderProvider.get()
            .addVariations("Size", "S", "M")
            .build(brand)
        val product2 = productBuilderProvider.get()
            .addVariations("Size", "S", "M", "L")
            .build(brand)

        brandUser.updateProduct(
            product2.copy(
                options = listOf(
                    product2.getOption("L").copy(
                        lifecycleState = Product.LifecycleState.UNPUBLISHED,
                    ),
                ),
            ),
        )

        assertThatThrownBy {
            // As of 26-02-12, internalBulkCreatePrepacks is the only endpoint that will combine validation errors,
            // as all other prepack creation endpoints run their own validation logic before calling PrepackManager.
            catalogsCRUDApiHelper.internalBulkCreatePrepacks(
                InternalBulkCreatePrepacksRequest(
                    prepacks = listOf(
                        ProductCollection(
                            brandToken = brand.token.id,
                            type = ProductCollection.Type.PREPACK,
                            name = "Pack A",
                            state = PUBLISHED,
                            items = listOf(
                                ProductCollectionItem(
                                    productOptionToken = product1.getOption("S").token,
                                    productToken = product1.token,
                                    brandToken = brand.token.id,
                                    quantity = 12L,
                                ),
                                ProductCollectionItem(
                                    productOptionToken = product2.getOption("M").token,
                                    productToken = product2.token,
                                    brandToken = brand.token.id,
                                    quantity = 12L,
                                ),
                            ),
                        ),
                        ProductCollection(
                            brandToken = brand.token.id,
                            type = ProductCollection.Type.PREPACK,
                            name = "Pack B",
                            state = PUBLISHED,
                            items = listOf(
                                ProductCollectionItem(
                                    productOptionToken = product2.getOption("M").token,
                                    productToken = product2.token,
                                    brandToken = brand.token.id,
                                    quantity = 12L,
                                ),
                                ProductCollectionItem(
                                    productOptionToken = product2.getOption("L").token,
                                    productToken = product2.token,
                                    brandToken = brand.token.id,
                                    quantity = 12L,
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }.isBadRequest()
            .hasMessageContaining("Multiple products found in prepack")
            .hasMessageContaining("Prepacks cannot contain unpublished options")
    }

    @Test
    fun `prepack options can have non-continuous sizes`() {
        val product = productBuilderProvider.get()
            .addVariations("Size", "S", "M", "L", "XL")
            .setPricesByWholesale(20_00L)
            .build(brand)

        // Create prepack with size gap (S, L, XL - missing M)
        val prepack = brandUser.createOrUpdatePrepack(
            ProductCollection(
                name = "Pack A - Non-continuous",
                brandToken = brand.token.id,
                state = PUBLISHED,
                type = ProductCollection.Type.PREPACK,
                items = listOf(
                    ProductCollectionItem(
                        productOptionToken = product.getOption("S").token,
                        quantity = 1L,
                        productToken = product.token,
                    ),
                    ProductCollectionItem(
                        productOptionToken = product.getOption("L").token,
                        quantity = 2L,
                        productToken = product.token,
                    ),
                    ProductCollectionItem(
                        productOptionToken = product.getOption("XL").token,
                        quantity = 1L,
                        productToken = product.token,
                    ),
                ),
            ),
        )

        with(prepack) {
            assertThat(state).isEqualTo(PUBLISHED)
            assertThat(items).hasSize(3)
        }
    }

    @Test
    fun `prepack options cannot have variations changed but can have other fields changed`() {
        val (product, _) = prePackProductBuilderProvider.get()
            .withProduct {
                setName("Test Product")
                setPrices(listOf(buildUsaPrice(40_00L, 80_00L)))
                setImages(
                    listOf(
                        Image(
                            width = 9,
                            height = 9,
                            url = "$FAIRE_IMAGE_CDN_URL/prepack-image.jpg",
                            type = HERO,
                        ),
                    ),
                )
            }
            .setPackName("Tasseled cardigan Pack A")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)

        var updatedOption = brandUser.updateProduct(
            product.copy(
                options = listOf(
                    product.options.single { it.name == "L" }
                        .addOrUpdatePrice(buildUsaPrice(30_00L, 60_00L)),
                ),
            ),
        ).product!!.options.single { it.name == "L" }

        with(updatedOption) {
            assertThat(wholesalePrice!!.amountCents).isEqualTo(30_00L)
            assertThat(retailPrice!!.amountCents).isEqualTo(60_00L)
            // Unchanged
            assertThat(variations.single().name).isEqualTo("Size")
            assertThat(variations.single().value_).isEqualTo("L")
        }

        assertThatThrownBy {
            brandUser.updateProduct(
                product.copy(
                    options = listOf(
                        product.options.single { it.name == "L" }.copy(
                            variations = listOf(ProductVariation("Size", "2XL")),
                        ),
                    ),
                ).addToVariationMap("Size", "2XL"),
            )
        }.isServiceException(ProductValidationException.Type.PREPACK_OPTION_CANNOT_HAVE_VARIATIONS_UPDATED)

        // Not actually updating
        updatedOption = brandUser.updateProduct(
            product.copy(
                options = listOf(product.options.single { it.name == "L" }),
            ),
        ).product!!.options.single { it.name == "L" }

        with(updatedOption) {
            assertThat(variations.single().name).isEqualTo("Size")
            assertThat(variations.single().value_).isEqualTo("L")
        }
    }

    @Test
    fun `prepack can contain preorder options without a ship date`() {
        val product = productBuilderProvider.get()
            .addVariations("Size", "S", "M")
            .build(brand)
        setPreorderShipDates(product, mapOf("S" to null, "M" to null))

        val prepack = brandUser.createOrUpdatePrepack(sizeRunPrepack(product))

        with(prepack) {
            assertThat(state).isEqualTo(PUBLISHED)
            assertThat(items).hasSize(2)
        }
    }

    @Test
    fun `prepack cannot mix preorder options with and without a ship date`() {
        val product = productBuilderProvider.get()
            .addVariations("Size", "S", "M")
            .build(brand)
        setPreorderShipDates(product, mapOf("S" to clock.currentDateTime().plusDays(30), "M" to null))

        assertThatThrownBy {
            brandUser.createOrUpdatePrepack(sizeRunPrepack(product))
        }.isBadRequest("Prepack could not be activated. Prepacks cannot contain options with different orderability")
    }

    private fun setPreorderShipDates(product: Product, expectedShipDatesByOptionName: Map<String, DateTime?>) {
        transactor.callPrimary { session ->
            for ((optionName, expectedShipDate) in expectedShipDatesByOptionName) {
                val dbOption = ProductOptionQueries.findByToken(session, product.getOption(optionName).token!!.toToken())
                dbOption.orderability.orderabilityType = PREORDER
                dbOption.orderability.expectedShipDate = expectedShipDate
                dbOption.orderability.expectedShipWindowDays = expectedShipDate?.let { 0 }
                session.update(dbOption)
            }
        }
    }

    private fun sizeRunPrepack(product: Product): ProductCollection {
        return ProductCollection(
            name = "Pack A",
            brandToken = brand.token.id,
            state = PUBLISHED,
            type = ProductCollection.Type.PREPACK,
            items = listOf("S", "M").map { optionName ->
                ProductCollectionItem(
                    productOptionToken = product.getOption(optionName).token,
                    productToken = product.token,
                    quantity = 1L,
                )
            },
        )
    }
}
