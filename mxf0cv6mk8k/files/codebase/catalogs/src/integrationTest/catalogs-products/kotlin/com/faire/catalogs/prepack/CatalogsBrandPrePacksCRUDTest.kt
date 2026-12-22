package com.faire.catalogs.prepack
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollectionItemTable
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.createOrUpdatePrepack
import com.faire.catalogs.products.deletePrepackCollection
import com.faire.catalogs.products.getPrePackConfigs
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.product.build
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.TokenType.PREPACK
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.isOptionNotForIndividualSale
import com.faire.core.time.TestClock
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.PrePackProductBuilder
import com.faire.product.ProductBuilder
import com.faire.product.buildUsaPrice
import com.faire.product.getOption
import com.faire.product.getOptionByName
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State.DRAFT
import com.faire.proto.data.ProductCollection.State.PUBLISHED
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsBrandPrePacksCRUDTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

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

    private fun checkPrepackHasPreorders(prepackToken: String, expected: Boolean) {
        transactor.callPrimaryReadOnly { session ->
            val dbPrepack = ProductCollectionQueries.findByToken(session, prepackToken.toToken<PREPACK>())
            assertThat(dbPrepack.hasPreorders).isEqualTo(expected)
        }
    }

    @Test
    fun `create, update, delete prepack`() {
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

        val createdCollection = brandUser.createOrUpdatePrepack(collection)
        with(createdCollection) {
            assertThat(token).startsWith("pc_")
            assertThat(name).isEqualTo("Tasseled cardigan Pack A")
            assertThat(description).isEqualTo("1–2–2–1; S–XL")
            assertThat(items).hasSize(4)
            // TODO (danny.zheng, tomorrow): uncomment once we augment these fields onto the response
            // assertThat(retailPrice!!.amountCents).isEqualTo(480_00L)
            // assertThat(wholesalePrice!!.amountCents).isEqualTo(240_00L)
        }

        with(createdCollection.items[0]) {
            assertThat(token).startsWith("pci_")
            assertThat(quantity).isEqualTo(1)
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productToken).isEqualTo(product.token)
            assertThat(productOptionToken).isEqualTo(product.getOption("S").token)
            assertThat(productName).isEqualTo(product.name)
            assertThat(productOptionName).isEqualTo(product.getOption("S").name)
        }

        // Verify the newly added productCollectionToken field is set correctly
        transactor.callPrimaryReadOnly { session ->
            val collectionItem = session.createYawnCriteria(DbCatalogProductCollectionItemTable) { collectionItem ->
                addEq(collectionItem.token, createdCollection.items[0].token!!.toToken())
            }.uniqueResult()!!
            assertThat(collectionItem.productCollectionToken?.id)
                .isEqualTo(createdCollection.token)
            assertThat(collectionItem.productCollectionToken)
                .isEqualTo(collectionItem.productCollection.token)
        }

        with(createdCollection.items[1]) {
            assertThat(token).startsWith("pci_")
            assertThat(quantity).isEqualTo(2L)
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productToken).isEqualTo(product.token)
            assertThat(productOptionToken).isEqualTo(product.getOption("M").token)
            assertThat(productName).isEqualTo(product.name)
            assertThat(productOptionName).isEqualTo(product.getOption("M").name)
        }

        with(createdCollection.items[2]) {
            assertThat(token).startsWith("pci_")
            assertThat(quantity).isEqualTo(2L)
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productToken).isEqualTo(product.token)
            assertThat(productOptionToken).isEqualTo(product.getOption("L").token)
            assertThat(productName).isEqualTo(product.name)
            assertThat(productOptionName).isEqualTo(product.getOption("L").name)
        }

        with(createdCollection.items[3]) {
            assertThat(token).startsWith("pci_")
            assertThat(quantity).isEqualTo(1)
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productToken).isEqualTo(product.token)
            assertThat(productOptionToken).isEqualTo(product.getOption("XL").token)
            assertThat(productName).isEqualTo(product.name)
            assertThat(productOptionName).isEqualTo(product.getOption("XL").name)
        }

        product = brandUser.getProduct(product.token!!)
        for (option in product.options) {
            assertThat(product.isOptionNotForIndividualSale(option)).isTrue()
            checkSoldAsPrePacksFlag(option.token!!, true)
        }

        val updatedCollection = brandUser.createOrUpdatePrepack(
            createdCollection.copy(
                state = PUBLISHED,
                items = PrePackProductBuilder.buildCollectionItems(
                    product,
                    mapOf("S" to 3, "M" to 2, "L" to 2, "XL" to 0),
                ),
            ),
        )

        with(updatedCollection) {
            assertThat(token).isEqualTo(createdCollection.token)
            assertThat(name).isEqualTo("Tasseled cardigan Pack A")
            assertThat(description).isEqualTo("3–2–2; S–L")
            assertThat(items).hasSize(3)
            // assertThat(retailPrice!!.amountCents).isEqualTo(560_00L)
            // assertThat(wholesalePrice!!.amountCents).isEqualTo(280_00L)
        }

        with(updatedCollection.items[0]) {
            assertThat(token).startsWith("pci_")
            assertThat(quantity).isEqualTo(3L)
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productToken).isEqualTo(product.token)
            assertThat(productOptionToken).isEqualTo(product.getOption("S").token)
            assertThat(productName).isEqualTo(product.name)
            assertThat(productOptionName).isEqualTo(product.getOption("S").name)
        }

        with(updatedCollection.items[1]) {
            assertThat(token).startsWith("pci_")
            assertThat(quantity).isEqualTo(2L)
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productToken).isEqualTo(product.token)
            assertThat(productOptionToken).isEqualTo(product.getOption("M").token)
            assertThat(productName).isEqualTo(product.name)
            assertThat(productOptionName).isEqualTo(product.getOption("M").name)
        }

        with(updatedCollection.items[2]) {
            assertThat(token).startsWith("pci_")
            assertThat(quantity).isEqualTo(2L)
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productToken).isEqualTo(product.token)
            assertThat(productOptionToken).isEqualTo(product.getOption("L").token)
            assertThat(productName).isEqualTo(product.name)
            assertThat(productOptionName).isEqualTo(product.getOption("L").name)
        }

        product = brandUser.getProduct(product.token!!)
        for (option in product.options) {
            assertThat(product.isOptionNotForIndividualSale(option)).isTrue()
        }
        checkSoldAsPrePacksFlag(product.getOption("S").token!!, true)
        checkSoldAsPrePacksFlag(product.getOption("M").token!!, true)
        checkSoldAsPrePacksFlag(product.getOption("L").token!!, true)
        checkSoldAsPrePacksFlag(product.getOption("XL").token!!, false)

        // Delete does not err out
        brandUser.deletePrepackCollection(updatedCollection.token!!)

        product = brandUser.getProduct(product.token!!)
        for (option in product.options) {
            assertThat(product.isOptionNotForIndividualSale(option)).isFalse()
            checkSoldAsPrePacksFlag(option.token!!, false)
        }
    }

    @Test
    fun `create and update prepack stores preorderability from active items`() {
        val product = productBuilderProvider.get()
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "S")), PREORDER)
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "M")), PREORDER)
            .build(brand)
        val collection = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Preorder Pack")
            .setSizeVariations(mapOf("S" to 1, "M" to 1))
            .buildProtoOnly(brandUser.getBrandToken())
            .second

        val createdCollection = brandUser.createOrUpdatePrepack(collection)
        val prepackToken = createdCollection.token!!

        checkPrepackHasPreorders(prepackToken, true)

        transactor.callPrimary { session ->
            for (option in product.options) {
                val dbProductOption = ProductOptionQueries.findByToken(session, option.token!!)
                dbProductOption.orderability.orderabilityType = IMMEDIATE
                session.update(dbProductOption)
            }
        }
        brandUser.createOrUpdatePrepack(createdCollection)

        checkPrepackHasPreorders(prepackToken, false)
    }

    @Test
    fun `deactivate prepack`() {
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
            .build(brandUser)

        product = brandUser.getProduct(product.token!!)

        for (option in product.options) {
            assertThat(product.isOptionNotForIndividualSale(option)).isTrue()
            checkSoldAsPrePacksFlag(option.token!!, true)
        }

        brandUser.createOrUpdatePrepack(
            collection.copy(state = DRAFT),
        )

        product = brandUser.getProduct(product.token!!)

        for (option in product.options) {
            assertThat(product.isOptionNotForIndividualSale(option)).isFalse()
            checkSoldAsPrePacksFlag(option.token!!, false)
        }
    }

    @Test
    fun `prepack can be created and activated before product is active`() {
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

        brandUser.updateProduct(
            product.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED),
        )

        collection = brandUser.createOrUpdatePrepack(collection)
        with(collection) {
            assertThat(token).startsWith("pc_")
            assertThat(name).isEqualTo("Tasseled cardigan Pack A")
            assertThat(description).isEqualTo("1–2–2–1; S–XL")
            assertThat(items).hasSize(4)
            // assertThat(retailPrice!!.amountCents).isEqualTo(480_00L)
            // assertThat(wholesalePrice!!.amountCents).isEqualTo(240_00L)
        }
    }

    @Test
    fun `prepack name not required`() {
        val (_, collection) = prePackProductBuilderProvider.get()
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
            .setPackName("")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)
        assertThat(collection.name).isBlank()
    }

    @Test
    fun `get prepack configs`() {
        assertThat(brandUser.getPrePackConfigs().sizeRatios).isEmpty()

        clock.advance(20, TimeUnit.MINUTES)

        prePackProductBuilderProvider.get()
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

        assertThat(brandUser.getPrePackConfigs().sizeRatios.single().ratios).containsExactly(1L, 2L, 2L, 1L)

        val product2 = productBuilderProvider.get()
            .addVariations("Size", "S", "M", "L", "XL")
            .setPricesByWholesale(10_00L)
            .build(brand)
        val collection2 = prePackProductBuilderProvider.get()
            .fromProduct(product2)
            .setPackName("Tie die tank Pack A")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .buildProtoOnly(brandUser.getBrandToken())
            .second

        val product3 = productBuilderProvider.get()
            .addVariations("Size", "XL", "2XL", "3XL")
            .setPricesByWholesale(10_00L)
            .build(brand)
        val collection3 = ProductCollection(
            name = "Tie die tank Pack B",
            brandToken = brand.token.id,
            state = PUBLISHED,
            type = ProductCollection.Type.PREPACK,
            items = listOf(
                ProductCollectionItem(
                    productOptionToken = product3.getOption("XL").token,
                    productToken = product3.token,
                    brandToken = brand.token.id,
                    quantity = 3L,
                ),
                ProductCollectionItem(
                    productOptionToken = product3.getOption("2XL").token,
                    productToken = product3.token,
                    brandToken = brand.token.id,
                    quantity = 3L,
                ),
                ProductCollectionItem(
                    productOptionToken = product3.getOption("3XL").token,
                    productToken = product3.token,
                    brandToken = brand.token.id,
                    quantity = 3L,
                ),
            ),
        )

        brandUser.createOrUpdatePrepack(collection2)
        brandUser.createOrUpdatePrepack(collection3)

        clock.advance(20, TimeUnit.MINUTES)

        assertThat(brandUser.getPrePackConfigs().sizeRatios.map { it.ratios })
            .containsExactlyInAnyOrder(listOf(1L, 2L, 2L, 1L), listOf(3L, 3L, 3L))
    }

    @Test
    fun `prepack styleGroups built correctly`() {
        var product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("color", "blue"),
                    ProductVariation("color", "black"),
                    ProductVariation("size", "small"),
                    ProductVariation("size", "medium"),
                ),
            )
            .build(brand)

        product = brandUser.getProduct(product.token!!)
        for (option in product.options) {
            assertThat(product.isOptionNotForIndividualSale(option)).isFalse()
        }

        val collection = ProductCollection(
            name = "blue pack",
            brandToken = brand.token.id,
            state = PUBLISHED,
            type = ProductCollection.Type.PREPACK,
            items = listOf(
                ProductCollectionItem(
                    productOptionToken = product.getOptionByName("blue / small").token,
                    productToken = product.token,
                    brandToken = brand.token.id,
                    quantity = 2L,
                ),
                ProductCollectionItem(
                    productOptionToken = product.getOptionByName("blue / medium").token,
                    productToken = product.token,
                    brandToken = brand.token.id,
                    quantity = 2L,
                ),
            ),
        )

        brandUser.createOrUpdatePrepack(collection)
        product = brandUser.getProduct(product.token!!)

        assertThat(product.styleGroups).hasSize(2)
        val blueStyleGroup = product.styleGroups.getValue("blue")
        with(blueStyleGroup) {
            assertThat(sellingMethod).isEqualTo(Product.SellingMethod.PREPACK)
            assertThat(optionTokens).containsExactlyInAnyOrder(
                product.getOptionByName("blue / small").token,
                product.getOptionByName("blue / medium").token,
            )
            assertThat(styleVariations).containsExactly(ProductVariation("color", "blue", ProductVariationType.COLOR))
        }

        val blackStyleGroup = product.styleGroups.getValue("black")
        with(blackStyleGroup) {
            assertThat(sellingMethod).isEqualTo(Product.SellingMethod.CASE)
            assertThat(optionTokens).containsExactlyInAnyOrder(
                product.getOptionByName("black / small").token,
                product.getOptionByName("black / medium").token,
            )
            assertThat(styleVariations).containsExactly(ProductVariation("color", "black", ProductVariationType.COLOR))
        }
    }
}
