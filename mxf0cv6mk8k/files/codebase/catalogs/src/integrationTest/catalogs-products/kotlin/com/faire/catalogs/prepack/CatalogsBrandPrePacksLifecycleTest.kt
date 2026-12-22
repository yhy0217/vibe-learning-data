package com.faire.catalogs.prepack
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollectionTable
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.createOrUpdatePrepack
import com.faire.catalogs.products.createOrUpdatePrepackBatch
import com.faire.catalogs.products.deletePrepackCollection
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.deleteProductOption
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.product.build
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.TokenType.PREPACK
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.isFakeProductOptionToken
import com.faire.core.protos.isOptionNotForIndividualSale
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.PrePackProductBuilder
import com.faire.product.ProductBuilder
import com.faire.product.assertLifecycleState
import com.faire.product.buildUsaPrice
import com.faire.product.getOption
import com.faire.product.getOptionByName
import com.faire.proto.data.BatchUpdateProductCollectionsRequest
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.data.Product
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State.DELETED
import com.faire.proto.data.ProductCollection.State.DRAFT
import com.faire.proto.data.ProductCollection.State.PUBLISHED
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsBrandPrePacksLifecycleTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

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

    private fun checkSoldAsPrePacksFlag(optionToken: String, expected: Boolean) {
        transactor.callPrimaryReadOnly { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            assertThat(dbOption.orderability.soldInPrePacks).isEqualTo(expected)
        }
    }

    private fun createPrepack(
        product: Product,
        optionNames: List<String>,
        packRatio: List<Long>,
        name: String? = null,
        state: ProductCollection.State,
    ): ProductCollection {
        return brandUser.createOrUpdatePrepack(
            ProductCollection(
                name = name,
                brandToken = brand.token.id,
                state = state,
                type = ProductCollection.Type.PREPACK,
                items = optionNames.mapIndexed { idx, optionName ->
                    val option = product.getOptionByName(optionName)
                    ProductCollectionItem(
                        productOptionToken = option.token,
                        quantity = packRatio[idx],
                        productToken = product.token,
                    )
                },
            ),
        )
    }

    @Test
    fun `testers and customizations cannot be added to prepack products`() {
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

        assertThatThrownBy {
            brandUser.updateProduct(
                product.copy(
                    testerPrice = FaireMoney(5_00L, "USD"),
                    options = product.options.map { it.copy(hasTesters = true) },
                ),
            )
        }.isBadRequest()
            .hasMessageContaining("Options sold as prepacks cannot have testers")

        assertThatThrownBy {
            brandUser.updateProduct(
                product.copy(
                    customizations = listOf(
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
                        ),
                    ),
                ),
            )
        }.isBadRequest()
            .hasMessageContaining("Products sold as prepacks cannot have customizations")

        // Saving product with inactive customization is fine
        brandUser.updateProduct(
            product.copy(
                customizations = listOf(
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
                ),
            ),
        )
    }

    @Test
    fun `deleting a product option will delete all parent prepacks`() {
        val product = productBuilderProvider.get()
            .setPricesByWholesale(20_00L)
            .addVariations("Size", "XS", "S", "M", "L", "XL")
            .setUnitMultiplier(1L)
            .build(brand)

        val (_, prePackA) = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Pack A: S–XL")
            .setSizeVariations(mapOf("XS" to 0, "S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)

        val (_, prePackB) = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Pack B: XS–L")
            .setSizeVariations(mapOf("XS" to 1, "S" to 2, "M" to 2, "L" to 1, "XL" to 0))
            .build(brandUser)

        val collections = Pair(prePackA, prePackB)
        val (packA, packB) = collections
        val option = product.getOption("S")

        // Test @DELETE api/product/{product_token}/option/{option_token}
        brandUser.deleteProductOption(product.token!!, option.token!!)

        transactor.callPrimaryReadOnly { session ->
            val prePackA = session.createYawnCriteria(DbCatalogProductCollectionTable) { collection ->
                addEq(collection.token, packA.token!!.toToken<PREPACK>())
            }.uniqueResult()!!
            val prePackB = session.createYawnCriteria(DbCatalogProductCollectionTable) { collection ->
                addEq(collection.token, packB.token!!.toToken<PREPACK>())
            }.uniqueResult()!!
            assertThat(prePackA.state).isEqualTo(DELETED)
            assertThat(prePackB.state).isEqualTo(DELETED)
        }
        val currentProduct = brandUser.getProduct(product.token!!)
        assertThat(currentProduct.options.map { it.token }).doesNotContain(option.token)
        for (currentOption in currentProduct.options) {
            currentOption.assertLifecycleState(Product.LifecycleState.PUBLISHED)
            assertThat(currentProduct.isOptionNotForIndividualSale(currentOption)).isFalse()
        }
    }

    @Test
    fun `deleting product deletes prepacks`() {
        val product = productBuilderProvider.get()
            .setPricesByWholesale(20_00L)
            .addVariations("Size", "XS", "S", "M", "L", "XL")
            .setUnitMultiplier(1L)
            .build(brand)

        val (_, prePackA) = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Pack A: S–XL")
            .setSizeVariations(mapOf("XS" to 0, "S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)

        val (_, prePackB) = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Pack B: XS–L")
            .setSizeVariations(mapOf("XS" to 1, "S" to 2, "M" to 2, "L" to 1, "XL" to 0))
            .build(brandUser)

        val collections = Pair(prePackA, prePackB)
        val (publishedCollection, draftCollection) = collections
        brandUser.createOrUpdatePrepack(draftCollection.copy(state = DRAFT))

        brandUser.deleteProduct(product.token!!)

        transactor.callPrimaryReadOnly { session ->
            val publishedPrepack = session.createYawnCriteria(DbCatalogProductCollectionTable) { collection ->
                addEq(collection.token, publishedCollection.token!!.toToken<PREPACK>())
            }.uniqueResult()!!
            assertThat(publishedPrepack.state).isEqualTo(DELETED)

            val draftPrepack = session.createYawnCriteria(DbCatalogProductCollectionTable) { collection ->
                addEq(collection.token, draftCollection.token!!.toToken<PREPACK>())
            }.uniqueResult()!!
            assertThat(draftPrepack.state).isEqualTo(DELETED)
        }
    }

    @Test
    fun `deactivating a product option will deactivate all parent prepacks`() {
        val product = productBuilderProvider.get()
            .setPricesByWholesale(20_00L)
            .addVariations("Size", "XS", "S", "M", "L", "XL")
            .setUnitMultiplier(1L)
            .build(brand)

        val (_, prePackA) = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Pack A: S–XL")
            .setSizeVariations(mapOf("XS" to 0, "S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)

        val (_, prePackB) = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Pack B: XS–L")
            .setSizeVariations(mapOf("XS" to 1, "S" to 2, "M" to 2, "L" to 1, "XL" to 0))
            .build(brandUser)

        val collections = Pair(prePackA, prePackB)
        val (packA, packB) = collections
        val option = product.getOption("S")

        transactor.callPrimaryReadOnly { session ->
            val prePackA = session.createYawnCriteria(DbCatalogProductCollectionTable) { collection ->
                addEq(collection.token, packA.token!!.toToken<PREPACK>())
            }.uniqueResult()!!
            val prePackB = session.createYawnCriteria(DbCatalogProductCollectionTable) { collection ->
                addEq(collection.token, packB.token!!.toToken<PREPACK>())
            }.uniqueResult()!!
            assertThat(prePackA.state).isEqualTo(PUBLISHED)
            assertThat(prePackB.state).isEqualTo(PUBLISHED)
        }
        var currentProduct = brandUser.getProduct(product.token!!)
        for (currentOption in currentProduct.options.filterNot { it.token!!.isFakeProductOptionToken() }) {
            currentOption.assertLifecycleState(Product.LifecycleState.PUBLISHED)
            assertThat(currentProduct.isOptionNotForIndividualSale(currentOption)).isTrue()
        }

        brandUser.updateProduct(
            product.copy(
                options = listOf(
                    option.copy(
                        lifecycleState = Product.LifecycleState.UNPUBLISHED,
                    ),
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val prePackA = session.createYawnCriteria(DbCatalogProductCollectionTable) { collection ->
                addEq(collection.token, packA.token!!.toToken<PREPACK>())
            }.uniqueResult()!!
            val prePackB = session.createYawnCriteria(DbCatalogProductCollectionTable) { collection ->
                addEq(collection.token, packB.token!!.toToken<PREPACK>())
            }.uniqueResult()!!
            assertThat(prePackA.state).isEqualTo(DRAFT)
            assertThat(prePackB.state).isEqualTo(DRAFT)
        }
        currentProduct = brandUser.getProduct(product.token!!)
        for (currentOption in currentProduct.options) {
            if (currentOption.token == option.token) {
                currentOption.assertLifecycleState(Product.LifecycleState.UNPUBLISHED)
            } else {
                // Both prepacks are now DRAFT, so with enableOpenSizingForUnpublishedPrePacks defaulting to
                // false, the remaining PUBLISHED options are draft-only and excluded from sale (SALES_PAUSED)
                // rather than falling back to individual availability.
                currentOption.assertLifecycleState(Product.LifecycleState.PUBLISHED, isSalesPaused = true)
            }
            assertThat(currentProduct.isOptionNotForIndividualSale(currentOption)).isFalse()
        }
    }

    @Test
    fun `sold in prepacks option flag works with multiple prepacks`() {
        var (product, collection) = prePackProductBuilderProvider.get()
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

        product = brandUser.getProduct(product.token!!)
        for (option in product.options) {
            assertThat(product.isOptionNotForIndividualSale(option)).isFalse()
        }

        collection = brandUser.createOrUpdatePrepack(collection)
        brandUser.createOrUpdatePrepack(
            ProductCollection(
                name = "Tasseled cardigan Pack B",
                brandToken = brand.token.id,
                state = PUBLISHED,
                type = ProductCollection.Type.PREPACK,
                items = listOf(
                    ProductCollectionItem(
                        productOptionToken = product.getOption("S").token,
                        productToken = product.token,
                        brandToken = brand.token.id,
                        quantity = 3L,
                    ),
                    ProductCollectionItem(
                        productOptionToken = product.getOption("M").token,
                        productToken = product.token,
                        brandToken = brand.token.id,
                        quantity = 3L,
                    ),
                ),
            ),
        )

        product = brandUser.getProduct(product.token!!)
        for (option in product.options) {
            assertThat(product.isOptionNotForIndividualSale(option)).isTrue()
        }

        brandUser.deletePrepackCollection(collection.token!!)

        product = brandUser.getProduct(product.token!!)
        for (option in product.options) {
            assertThat(product.isOptionNotForIndividualSale(option)).isTrue()
        }
        checkSoldAsPrePacksFlag(product.getOption("S").token!!, true)
        checkSoldAsPrePacksFlag(product.getOption("M").token!!, true)
        checkSoldAsPrePacksFlag(product.getOption("L").token!!, false)
        checkSoldAsPrePacksFlag(product.getOption("XL").token!!, false)
    }

    @Test
    fun `discontinued prepack options are not reactivated when prepacks are updated`() {
        val product = productBuilderProvider.get()
            .addVariations("Size", "S", "M")
            .build(brand)

        val prepack = createPrepack(
            product = product,
            optionNames = listOf("S", "M"),
            packRatio = listOf(2L, 2L),
            name = "Pack B",
            state = PUBLISHED,
        )

        // this should match the request sent by the FE when a user deactivates a product option and checks the "mark item
        // as discontinued" box
        var updatedProduct = brandUser.updateProduct(
            product.copy(
                options = listOf(
                    product.getOptionByName("S").copy(
                        lifecycleState = Product.LifecycleState.UNPUBLISHED,
                        state = NOT_FOR_SALE,
                    ),
                    product.getOptionByName("M"),
                ),
            ),
        ).product!!

        assertThat(updatedProduct.getOptionByName("S").lifecycleState).isEqualTo(Product.LifecycleState.UNPUBLISHED)
        assertThat(updatedProduct.getOptionByName("S").state).isEqualTo(NOT_FOR_SALE)

        // the FE then sends an update to the product collection endpoint marking the prepack as draft
        brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(
                    prepack.copy(state = DRAFT),
                ),
            ),
        )

        updatedProduct = brandUser.getProduct(product.token!!)

        assertThat(updatedProduct.getOptionByName("S").lifecycleState).isEqualTo(Product.LifecycleState.UNPUBLISHED)
        assertThat(updatedProduct.getOptionByName("S").state).isEqualTo(NOT_FOR_SALE)
    }
}
