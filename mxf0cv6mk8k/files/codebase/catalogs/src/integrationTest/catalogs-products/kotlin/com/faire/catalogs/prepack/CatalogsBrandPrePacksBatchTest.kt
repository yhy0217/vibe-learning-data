package com.faire.catalogs.prepack
import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.persistence.prepack.queries.ProductPrepackSettingsQueries
import com.faire.catalogs.products.createOrUpdatePrepack
import com.faire.catalogs.products.createOrUpdatePrepackBatch
import com.faire.catalogs.products.getSinglePrepack
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.product.build
import com.faire.catalogs.test.users.MakerEditorUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.persistence.Transactor
import com.faire.product.PrePackProductBuilder
import com.faire.product.ProductBuilder
import com.faire.product.buildUsaPrice
import com.faire.product.getOptionByName
import com.faire.proto.data.BatchUpdateProductCollectionsRequest
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State.ARCHIVED
import com.faire.proto.data.ProductCollection.State.DELETED
import com.faire.proto.data.ProductCollection.State.DRAFT
import com.faire.proto.data.ProductCollection.State.PUBLISHED
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsBrandPrePacksBatchTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var makerEditorUserTesterFactory: MakerEditorUserTester.Factory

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

    private fun updatePrepackState(prepackToken: String, state: ProductCollection.State) {
        transactor.callPrimary { session ->
            val dbPrepack = ProductCollectionQueries.findByToken(session, prepackToken.toToken<PREPACK>())
            dbPrepack.modifyState(state)
            session.update(dbPrepack)
        }
    }

    @Test
    fun `batch update endpoint`() {
        val product = productBuilderProvider.get()
            .setPricesByWholesale(20_00L)
            .addVariations("Size", "XS", "S", "M", "L", "XL")
            .setUnitMultiplier(1L)
            .build(brand)

        val (_, packA) = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Pack A: S–XL")
            .setSizeVariations(mapOf("XS" to 0, "S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .buildProtoOnly(brandUser.getBrandToken())

        val (_, packB) = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Pack B: XS–L")
            .setSizeVariations(mapOf("XS" to 1, "S" to 2, "M" to 2, "L" to 1, "XL" to 0))
            .buildProtoOnly(brandUser.getBrandToken())

        var response = brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(collectionsToCreateOrUpdate = listOf(packA, packB)),
        )

        assertThat(response.productCollections).hasSize(2)
        with(response.productCollections[0]) {
            assertThat(token).startsWith("pc_")
            assertThat(items).hasSize(4)
            assertThat(name).isEqualTo("Pack A: S–XL")
        }
        with(response.productCollections[1]) {
            assertThat(token).startsWith("pc_")
            assertThat(items).hasSize(4)
            assertThat(name).isEqualTo("Pack B: XS–L")
        }

        val packAToken = response.productCollections[0].token!!
        val packBToken = response.productCollections[1].token!!

        assertThatThrownBy {
            brandUser.createOrUpdatePrepackBatch(
                BatchUpdateProductCollectionsRequest(
                    collectionsToCreateOrUpdate = listOf(
                        response.productCollections[0].copy(name = "last pack"),
                    ),
                    collectionsToDeleteTokens = listOf(packAToken),
                ),
            )
        }.isBadRequest("Prepack cannot be both deleted and updated")

        response = brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(
                    response.productCollections[0].copy(name = "last pack"),
                ),
                collectionsToDeleteTokens = listOf(packBToken),
            ),
        )

        with(response.productCollections.single()) {
            assertThat(token).isEqualTo(packAToken)
            assertThat(items).hasSize(4)
            assertThat(name).isEqualTo("last pack")
        }

        // Check that packB was deleted (can't check through API endpoints)
        transactor.callPrimaryReadOnly { session ->
            val dbCollection = ProductCollectionQueries.findByToken(session, packBToken)
            assertThat(dbCollection.state).isEqualTo(DELETED)
        }
    }

    @Test
    fun `duplicate prepacks not allowed`() {
        val product = productBuilderProvider.get()
            .addVariations("Size", "S", "M", "L")
            .build(brand)

        createPrepack(
            product = product,
            optionNames = listOf("S", "M", "L"),
            packRatio = listOf(1L, 2L, 1L),
            name = "Pack A",
            state = PUBLISHED,
        )

        assertThatThrownBy {
            createPrepack(
                product = product,
                optionNames = listOf("S", "M", "L"),
                packRatio = listOf(1L, 2L, 1L),
                name = "Pack A",
                state = PUBLISHED,
            )
        }.isBadRequest(
            "Prepack could not be activated. Multiple prepacks cannot have the same style, size run and quantities",
        )

        assertThatThrownBy {
            createPrepack(
                product = product,
                optionNames = listOf("S", "M", "L"),
                packRatio = listOf(1L, 2L, 1L),
                name = "Pack B",
                state = DRAFT,
            )
        }.isBadRequest(
            "Prepack could not be activated. Multiple prepacks cannot have the same style, size run and quantities",
        )

        assertThatCode {
            createPrepack(
                product = product,
                optionNames = listOf("S", "M", "L"),
                packRatio = listOf(2L, 2L, 1L),
                name = "Pack B",
                state = DRAFT,
            )
        }.doesNotThrowAnyException()

        assertThatThrownBy {
            createPrepack(
                product = product,
                optionNames = listOf("S", "M", "L"),
                packRatio = listOf(2L, 2L, 1L),
                name = "Pack B",
                state = PUBLISHED,
            )
        }.isBadRequest(
            "Prepack could not be activated. Multiple prepacks cannot have the same style, size run and quantities",
        )

        assertThatCode {
            createPrepack(
                product = product,
                optionNames = listOf("S", "M"),
                packRatio = listOf(2L, 2L),
                name = "Pack B",
                state = PUBLISHED,
            )
        }.doesNotThrowAnyException()

        assertThatCode {
            createPrepack(
                product = product,
                optionNames = listOf("S", "M"),
                packRatio = listOf(2L, 2L),
                name = "Pack B",
                state = DELETED,
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `duplicate validation blocks published draft and archived prepacks`() {
        for (existingPrepackState in listOf(PUBLISHED, DRAFT, ARCHIVED)) {
            val product = productBuilderProvider.get()
                .addVariations("Size", "S", "M", "L")
                .build(brand)
            val persistedState = if (existingPrepackState == ARCHIVED) PUBLISHED else existingPrepackState
            val existingPrepack = createPrepack(
                product = product,
                optionNames = listOf("S", "M", "L"),
                packRatio = listOf(1L, 2L, 1L),
                name = "Existing $existingPrepackState Pack",
                state = persistedState,
            )
            if (existingPrepackState == ARCHIVED) {
                updatePrepackState(existingPrepack.token!!, ARCHIVED)
            }

            assertThatThrownBy {
                createPrepack(
                    product = product,
                    optionNames = listOf("S", "M", "L"),
                    packRatio = listOf(1L, 2L, 1L),
                    name = "Duplicate $existingPrepackState Pack",
                    state = PUBLISHED,
                )
            }.isBadRequest(
                "Prepack could not be activated. Multiple prepacks cannot have the same style, size run and quantities",
            )
        }
    }

    @Test
    fun `duplicate validation ignores deleted and non matching prepacks`() {
        val deletedProduct = productBuilderProvider.get()
            .addVariations("Size", "S", "M", "L")
            .build(brand)
        val deletedPrepack = createPrepack(
            product = deletedProduct,
            optionNames = listOf("S", "M", "L"),
            packRatio = listOf(1L, 2L, 1L),
            name = "Deleted Pack",
            state = PUBLISHED,
        )
        updatePrepackState(deletedPrepack.token!!, DELETED)

        assertThatCode {
            createPrepack(
                product = deletedProduct,
                optionNames = listOf("S", "M", "L"),
                packRatio = listOf(1L, 2L, 1L),
                name = "Replacement Pack",
                state = PUBLISHED,
            )
        }.doesNotThrowAnyException()

        val nonMatchingProduct = productBuilderProvider.get()
            .addVariations("Size", "S", "M", "L")
            .build(brand)
        createPrepack(
            product = nonMatchingProduct,
            optionNames = listOf("S", "M", "L"),
            packRatio = listOf(1L, 2L, 1L),
            name = "Non-Matching Pack",
            state = PUBLISHED,
        )

        assertThatCode {
            createPrepack(
                product = nonMatchingProduct,
                optionNames = listOf("S", "M", "L"),
                packRatio = listOf(1L, 2L, 2L),
                name = "Different Quantity Pack",
                state = PUBLISHED,
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `dont allow duplicate prepacks to be created on batch update endpoint`() {
        val product = productBuilderProvider.get()
            .addVariations("Size", "S", "M", "L")
            .build(brand)
        val optionNames = listOf("S", "M")
        val packRatio = listOf(2L, 2L)
        val request = BatchUpdateProductCollectionsRequest(
            collectionsToCreateOrUpdate = listOf(
                ProductCollection(
                    name = "Pack A",
                    brandToken = brand.token.id,
                    state = PUBLISHED,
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
                ProductCollection(
                    name = "Pack A",
                    brandToken = brand.token.id,
                    state = PUBLISHED,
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
            ),
        )
        assertThatThrownBy {
            brandUser.createOrUpdatePrepackBatch(request)
        }.isBadRequest(
            "Multiple prepacks cannot have the same style, size run and quantities",
        )
    }

    @Test
    fun `createOrUpdateProduct2 response does not include deleted prepacks`() {
        val product = productBuilderProvider.get()
            .addVariations("Size", "S", "M", "L")
            .build(brand)

        val prepack = createPrepack(
            product = product,
            optionNames = listOf("S", "M"),
            packRatio = listOf(2L, 2L),
            name = "Pack B",
            state = PUBLISHED,
        )

        assertThatCode {
            createPrepack(
                product = product,
                optionNames = listOf("S", "M"),
                packRatio = listOf(2L, 2L),
                name = "Pack B",
                state = DELETED,
            )
        }.doesNotThrowAnyException()

        with(brandUser.updateProduct(product).prepacks.single()) {
            assertThat(token).isEqualTo(prepack.token)
        }
    }

    @Test
    fun `batch update endpoint can be accessed by users editing as brand`() {
        val product = productBuilderProvider.get()
            .setPricesByWholesale(20_00L)
            .addVariations("Size", "XS", "S", "M", "L", "XL")
            .setUnitMultiplier(1L)
            .build(brand)

        val (_, packA) = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Pack A: S–XL")
            .setSizeVariations(mapOf("XS" to 0, "S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .buildProtoOnly(brandUser.getBrandToken())

        val (_, packB) = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Pack B: XS–L")
            .setSizeVariations(mapOf("XS" to 1, "S" to 2, "M" to 2, "L" to 1, "XL" to 0))
            .buildProtoOnly(brandUser.getBrandToken())

        val makerEditorUserTester = makerEditorUserTesterFactory.create()

        val response = makerEditorUserTester.editingAsBrand(brand) {
            makerEditorUserTester.createOrUpdatePrepackBatch(
                BatchUpdateProductCollectionsRequest(collectionsToCreateOrUpdate = listOf(packA, packB)),
            )
        }

        assertThat(response.productCollections).hasSize(2)
        with(response.productCollections[0]) {
            assertThat(token).startsWith("pc_")
            assertThat(items).hasSize(4)
            assertThat(name).isEqualTo("Pack A: S–XL")
        }
        with(response.productCollections[1]) {
            assertThat(token).startsWith("pc_")
            assertThat(items).hasSize(4)
            assertThat(name).isEqualTo("Pack B: XS–L")
        }
    }

    @Test
    fun `quantity must be greater than zero`() {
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
                collection.copy(
                    items = listOf(
                        ProductCollectionItem(
                            productOptionToken = collection.items.first().productOptionToken,
                            productToken = product.token,
                            quantity = 0L,
                        ),
                    ),
                ),
            )
        }.isBadRequest("Prepack could not be activated. Quantity must be greater than 0.")

        assertThatThrownBy {
            brandUser.createOrUpdatePrepackBatch(
                BatchUpdateProductCollectionsRequest(
                    collectionsToCreateOrUpdate = listOf(
                        collection.copy(
                            items = listOf(
                                ProductCollectionItem(
                                    productOptionToken = collection.items.first().productOptionToken,
                                    productToken = product.token,
                                    quantity = 0L,
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }.isBadRequest("Prepack could not be activated. Quantity must be greater than 0.")
    }

    @Test
    fun `prepack size-quantity image update check`() {
        val image1 = Image(url = "https://test_cdn/prepack-image-small.jpg")
        val image2 = Image(url = "https://test_cdn/prepack-image-medium.jpg")
        val image3 = Image(url = "https://test_cdn/prepack-image-large.jpg")
        val option1 = ProductOption(
            variations = listOf(ProductVariation("Size", "small")),
            images = listOf(image1),
        )
        val option2 = ProductOption(
            variations = listOf(ProductVariation("Size", "medium")),
            images = listOf(image2),
        )
        val option3 = ProductOption(
            variations = listOf(ProductVariation("Size", "large")),
            images = listOf(image3),
        )

        val (product, prepack) = prePackProductBuilderProvider.get()
            .fromProduct(
                productBuilderProvider.get().setProductOptions(listOf(option1, option2, option3))
                    .setPricesByWholesale(10_00L).build(brand),
            )
            .setPackName("prepack sizeQuantityImage test")
            .setSizeVariations(
                mapOf("small" to 5, "medium" to 2, "large" to 4),
            )
            .buildProtoOnly(brandUser.getBrandToken())

        brandUser.createOrUpdatePrepack(prepack)

        with(brandUser.getSinglePrepack(product.token!!).items.map { it.productOption }) {
            assertThat(map { it!!.name }).containsExactlyInAnyOrder("small", "medium", "large")
            assertThat(map { it!!.images.single().url }).containsExactlyInAnyOrder(image1.url, image2.url, image3.url)
        }
    }

    @Test
    fun `creates prepack settings row with enableOpenSizingForUnpublishedPrePacks false when prepack created via SPE`() {
        val (product, collection) = prePackProductBuilderProvider.get()
            .withProduct {
                setName("SPE Product")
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
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2))
            .buildProtoOnly(brandUser.getBrandToken())

        brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(collectionsToCreateOrUpdate = listOf(collection)),
        )

        val productToken = product.token!!.toToken<PRODUCT>()
        val settings = transactor.callPrimaryReadOnly { session ->
            ProductPrepackSettingsQueries.findByProductToken(session, productToken)
        }
        assertThat(settings).isNotNull()
        assertThat(settings!!.enableOpenSizingForUnpublishedPrePacks).isFalse()
    }
}
