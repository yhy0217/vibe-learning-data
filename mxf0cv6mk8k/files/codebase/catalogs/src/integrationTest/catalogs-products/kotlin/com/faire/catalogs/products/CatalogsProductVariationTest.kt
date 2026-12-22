package com.faire.catalogs.products

import com.faire.api.hasLocalizedMessage
import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.api.isUnwrappedTypedServiceException
import com.faire.api.localizedMessageEquals
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.taxonomy.fakeTaxonomyType
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.brands.allProducts
import com.faire.catalogs.test.users.RetailerUserTester
import com.faire.catalogs.updateProduct
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.protos.withoutLegacySaleStateFields
import com.faire.core.protos.withoutLegacyStateFields
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductVariationDatabaseConstraints.VARIATION_VALUE_MAX_LENGTH
import com.faire.product.ProductVariationHelper
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.service.LocalizedMessage
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private val COLOR_VALUES = listOf("red", "blue")
private val SIZE_VALUES = listOf("small", "medium", "large")

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductVariationTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var productVariationHelper: ProductVariationHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brand: BrandEvent
    private lateinit var fakeTaxonomyType: TaxonomyType

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand)
        taxonomyTypeTestUtils.createTaxonomiesForTest()
        fakeTaxonomyType = serviceEventFixture.fakeTaxonomyType()
    }

    @Test
    @RunJobs
    fun `test create with valid empty VariationMap`() {
        val productToCreate = BrandProductUpdate(
            brandToken = brand.token.id,
            options = listOf(createBaseBrandProductOptionUpdate()),
            variationMap = ProductVariationMap(listOf()),
            name = "Test Product",
            images = listOf(Image(url = "https://www.bluntusa.com/metro1.jpg")),
            unitMultiplier = 5L,
            lifecycleState = UNPUBLISHED,
            taxonomyType = fakeTaxonomyType,
        )
        val product = createProduct(productToCreate)
        assertThat(product.variationMap!!.entries).isEmpty()
        with(eventBus.takeEvents<ProductVariationMapEvent>().single()) {
            assertThat(productToken).isEqualTo(product.token!!.toToken<PRODUCT>())
            assertThat(brandToken).isEqualTo(product.brandToken!!.toToken<BRAND>())
            assertThat(version).isEqualTo(0L)
            assertThat(entries).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `test create with invalid empty VariationMap`() {
        val productToCreate = BrandProductUpdate(
            brandToken = brand.token.id,
            variationMap = ProductVariationMap(listOf()),
            name = "Test Product",
            images = listOf(Image(url = "https://www.bluntusa.com/metro1.jpg")),
            unitMultiplier = 5L,
            lifecycleState = UNPUBLISHED,
        ).validProductOptions(listOf(ProductVariation("colour", "red")))
        assertThatThrownBy { createProduct(productToCreate) }.isBadRequest()
        assertThat(eventBus.takeEvents<ProductVariationMapEvent>()).isEmpty()
    }

    /**
     * The assertions on events published in this test are confirming expectations we set for synchronizing with catalogs
     * service.  If these expectations change, make sure that they are accurately reflected in the consumers for these
     * events in the catalogs service.
     */
    @Test
    @RunJobs
    fun `test 1 variation entry`() {
        val productToCreate = buildColourProduct()

        val product = createProduct(productToCreate)
        with(product.variationMap!!.entries.single()) {
            assertThat(name).isEqualTo("colour")
            assertThat(values).containsExactly("red", "blue")
            assertThat(type).isEqualTo(ProductVariationType.COLOR)
        }
        with(eventBus.takeEvents<ProductVariationMapEvent>().single()) {
            assertThat(productToken).isEqualTo(product.token!!.toToken<PRODUCT>())
            assertThat(version).isEqualTo(0L)
            val entry = entries.single()
            assertThat(entry.name).isEqualTo("colour")
            assertThat(entry.nameLocalizableStringId).isNotNull()
            assertThat(entry.type).isEqualTo(ProductVariationType.COLOR)
            assertThat(entry.values).hasSize(2)
            val red = entry.values.first()
            assertThat(red.value).isEqualTo("red")
            assertThat(red.valueLocalizableStringId).isNotNull()
            assertThat(red.orderIndex).isEqualTo(0)
            val blue = entry.values.last()
            assertThat(blue.value).isEqualTo("blue")
            assertThat(blue.valueLocalizableStringId).isNotNull()
            assertThat(blue.orderIndex).isEqualTo(1)
        }

        // Advance the clock so changes to the variation map entries trigger the parent variation map to get a new updated
        // at and we publish an event.  This is needed since DbBackendProductVariationMap is not cacheable so
        // session.update(dbVariationMap) won't force the version to increment (we need something to change on the entity).
        clock.advance(1, TimeUnit.MINUTES)

        // Do a basic update to the variation map and make sure we publish the events we'd expect.
        val productWithReversedMap = product.toBrandProductUpdate().copy(
            variationMap = product.variationMap!!.copy(
                entries = product.variationMap!!.entries.reversed().map { entry ->
                    entry.copy(values = entry.values.reversed())
                },
            ),
        )

        updateProduct(productWithReversedMap)
        val variationMapEvent = eventBus.takeEvents<ProductVariationMapEvent>().single()
        val variationMapVersion = variationMapEvent.version

        // Advance the clock so changes to the variation map entries trigger the parent variation map to get a new updatedAt
        // and we publish an event.  This is needed since DbBackendProductVariationMap is not cacheable so
        // session.update(dbVariationMap) won't force the version to increment (we need something to change on the entity).
        clock.advance(1, TimeUnit.MINUTES)

        // Add a value to the variation map and make sure we publish events for all the values.
        val productWithNewMapEntryValue = productWithReversedMap.copy(
            variationMap = product.variationMap!!.copy(
                entries = product.variationMap!!.entries.map { entry ->
                    entry.copy(values = entry.values + "green")
                },
            ),
        )
        updateProduct(productWithNewMapEntryValue)
        assertThat(eventBus.takeEvents<ProductVariationMapEvent>()).singleElement().satisfies {
            assertThat(it.version).isGreaterThan(variationMapVersion)
        }
    }

    @Test
    @RunJobs
    fun `test 2 variation entries`() {
        val productToCreate = buildColourSizeProduct()

        val product = createProduct(productToCreate)
        assertThat(product.variationMap!!.entries).hasSize(2)
        with(product.variationMap!!.entries[0]) {
            assertThat(name).isEqualTo("colour")
            assertThat(values).containsExactly("red", "blue")
            assertThat(type).isEqualTo(ProductVariationType.COLOR)
        }
        with(product.variationMap!!.entries[1]) {
            assertThat(name).isEqualTo("size")
            assertThat(values).containsExactly("small", "medium", "large")
            assertThat(type).isEqualTo(ProductVariationType.SIZE)
        }
        with(eventBus.takeEvents<ProductVariationMapEvent>().single()) {
            assertThat(productToken).isEqualTo(product.token!!.toToken<PRODUCT>())
            assertThat(version).isEqualTo(0L)
            assertThat(entries).hasSize(2)
        }
    }

    @Test
    fun `not specifying variation types uses default`() {
        val productToCreate = buildColourSizeProduct()

        val product = createProduct(
            productToCreate.copy(
                variationMap = productToCreate.variationMap!!.copy(
                    entries = productToCreate.variationMap!!.entries.map { it.copy(type = null) },
                ),
            ),
        )
        assertThat(product.variationMap!!.entries).hasSize(2)
        with(product.variationMap!!.entries[0]) {
            assertThat(name).isEqualTo("colour")
            assertThat(values).containsExactly("red", "blue")
            assertThat(type).isEqualTo(ProductVariationType.COLOR)
        }
        with(product.variationMap!!.entries[1]) {
            assertThat(name).isEqualTo("size")
            assertThat(values).containsExactly("small", "medium", "large")
            assertThat(type).isEqualTo(ProductVariationType.SIZE)
        }
    }

    @Test
    fun `can specify variation types`() {
        val productToCreate = buildColourSizeProduct()

        val product = createProduct(
            productToCreate.copy(
                variationMap = productToCreate.variationMap!!.copy(
                    entries = productToCreate.variationMap!!.entries.map { entry ->
                        entry.copy(
                            type = if (entry.name == "colour") {
                                ProductVariationType.SIZE
                            } else {
                                ProductVariationType.COLOR
                            },
                        )
                    },
                ),
            ),
        )
        assertThat(product.variationMap!!.entries).hasSize(2)
        with(product.variationMap!!.entries[0]) {
            assertThat(name).isEqualTo("colour")
            assertThat(values).containsExactly("red", "blue")
            assertThat(type).isEqualTo(ProductVariationType.SIZE)
        }
        with(product.variationMap!!.entries[1]) {
            assertThat(name).isEqualTo("size")
            assertThat(values).containsExactly("small", "medium", "large")
            assertThat(type).isEqualTo(ProductVariationType.COLOR)
        }
    }

    @Test
    fun `test empty variation value`() {
        val productToCreate = BrandProductUpdate(
            brandToken = brand.token.id,
            variationMap = ProductVariationMap(
                listOf(
                    ProductVariationMap.Entry(name = "colour", values = listOf("", "blue")),
                    ProductVariationMap.Entry(name = "size", values = listOf("large")),
                ),
            ),
            name = "Test Product",
            images = listOf(Image(url = "https://www.bluntusa.com/metro1.jpg")),
            unitMultiplier = 5L,
            lifecycleState = UNPUBLISHED,
        ).validProductOptions(
            listOf(ProductVariation("colour", ""), ProductVariation("size", "large")),
            listOf(ProductVariation("colour", "blue"), ProductVariation("size", "large")),
        )

        assertThatThrownBy { createProduct(productToCreate) }
            .isServiceException(ProductValidationException.Type.BLANK_VARIATION_VALUE)
            .localizedMessageEquals(ProductValidationException.Type.BLANK_VARIATION_VALUE.localizedMessage()!!)
    }

    @Test
    fun `cannot create variations that have the same value when trimmed`() {
        val productToCreate = BrandProductUpdate(
            brandToken = brand.token.id,
            variationMap = ProductVariationMap(
                listOf(
                    ProductVariationMap.Entry(name = "color", values = listOf("red", "red ")),
                ),
            ),
            name = "Test Product",
            images = listOf(Image(url = "https://www.bluntusa.com/metro1.jpg")),
            unitMultiplier = 5L,
            lifecycleState = UNPUBLISHED,
        ).validProductOptions(listOf(ProductVariation("color", "red"), ProductVariation("color", "red ")))

        assertThatThrownBy { createProduct(productToCreate) }
            .isServiceException(ProductValidationException.Type.DUPLICATE_VARIATION_VALUES)
            .localizedMessageEquals(LocalizedMessage("product.validation.duplicate_variation_values", "color"))
    }

    @Test
    fun `cannot create variation values that are duplicates with different casing`() {
        val productToCreate = BrandProductUpdate(
            brandToken = brand.token.id,
            variationMap = ProductVariationMap(
                listOf(
                    ProductVariationMap.Entry(
                        name = "letter",
                        values = listOf("A", "a"),
                    ),
                ),
            ),
            name = "Test Product",
            images = listOf(Image(url = "https://www.bluntusa.com/metro1.jpg")),
            unitMultiplier = 5L,
            lifecycleState = UNPUBLISHED,
        ).validProductOptions(
            listOf(ProductVariation("letter", "A")),
            listOf(ProductVariation("letter", "a")),
        )

        assertThatThrownBy { createProduct(productToCreate) }
            .isServiceException(ProductValidationException.Type.DUPLICATE_VARIATION_VALUES)
            .localizedMessageEquals(
                LocalizedMessage(
                    localizationKey = "product.validation.duplicate_variation_values",
                    "letter",
                ),
            )
    }

    @Test
    fun `test re-ordering variations`() {
        val product = createProduct(buildColourSizeProduct())
            .withoutLegacyStateFields()
        assertThat(product.variationMap!!.entries).hasSize(2)
        with(product.variationMap!!.entries[0]) {
            assertThat(name).isEqualTo("colour")
            assertThat(values).containsExactly("red", "blue")
        }
        with(product.variationMap!!.entries[1]) {
            assertThat(name).isEqualTo("size")
            assertThat(values).containsExactly("small", "medium", "large")
        }
        product.options.forEach { option ->
            assertThat(option.variations.map { it.name }).containsExactly("colour", "size")
            assertThat(option.name).isEqualTo(
                option.variations.joinToString(
                    separator = " / ",
                    transform = { it.value_!! },
                ),
            )
        }

        val productWithReversedMap = product.toBrandProductUpdate().copy(
            variationMap = product.variationMap!!.copy(
                entries = product.variationMap!!.entries.reversed().map { entry ->
                    entry.copy(values = entry.values.reversed())
                },
            ),
        )

        val reorderedProduct = updateProduct(productWithReversedMap)
        assertThat(reorderedProduct.variationMap!!.entries).hasSize(2)
        with(reorderedProduct.variationMap!!.entries.single { it.name == "size" }) {
            assertThat(values).containsExactly("large", "medium", "small")
            assertThat(type).isEqualTo(ProductVariationType.SIZE)
        }
        with(reorderedProduct.variationMap!!.entries.single { it.name == "colour" }) {
            assertThat(values).containsExactly("blue", "red")
            assertThat(type).isEqualTo(ProductVariationType.COLOR)
        }
        reorderedProduct.options.forEach { option ->
            assertThat(option.variations.map { it.name }).containsExactly("colour", "size")
            assertThat(option.variations.map { it.type })
                .containsExactly(ProductVariationType.COLOR, ProductVariationType.SIZE)
            assertThat(option.name).isEqualTo(
                option.variations.joinToString(
                    separator = " / ",
                    transform = { it.value_!! },
                ),
            )
        }
    }

    @Test
    fun `test ordering variations on new option`() {
        val product = createProduct(buildColourSizeProduct())
        product.options.forEach { option ->
            assertThat(option.variations.map { it.name }).containsExactly("colour", "size")
            assertThat(option.variations.map { it.type })
                .containsExactly(ProductVariationType.COLOR, ProductVariationType.SIZE)
            assertThat(option.name).isEqualTo(
                option.variations.joinToString(
                    separator = " / ",
                    transform = { it.value_!! },
                ),
            )
        }

        val productUpdate = product.toBrandProductUpdate()
        val optionWithIncorrectOrder = createBaseBrandProductOptionUpdate(
            variations = listOf(ProductVariation("size", "medium"), ProductVariation("colour", "red")),
        )
        val productToAddOption = productUpdate.copy(
            options = productUpdate.options + optionWithIncorrectOrder,
        )
        val productWithNewOption = updateProduct(productToAddOption)
        productWithNewOption.options.forEach { option ->
            assertThat(option.variations.map { it.name }).containsExactly("colour", "size")
            assertThat(option.variations.map { it.type })
                .containsExactly(ProductVariationType.COLOR, ProductVariationType.SIZE)
            assertThat(option.name).isEqualTo(
                option.variations.joinToString(
                    separator = " / ",
                    transform = { it.value_!! },
                ),
            )
        }
    }

    @Test
    fun `test ordering variations on options patch`() {
        val product = createProduct(buildColourSizeProduct())
        assertThat(product.options).hasSize(2)
        product.options.forEach { option ->
            assertThat(option.variations.map { it.name }).containsExactly("colour", "size")
            assertThat(option.name).isEqualTo(
                option.variations.joinToString(
                    separator = " / ",
                    transform = { it.value_!! },
                ),
            )
        }

        val productUpdate = product.toBrandProductUpdate()
        val newOptionWithIncorrectOrder = createBaseBrandProductOptionUpdate(
            variations = listOf(ProductVariation("size", "medium"), ProductVariation("colour", "red")),
        )
        val optionToPatch = productUpdate.options.first()
        val patchOptionWithIncorrectOrder = optionToPatch.copy(
            variations = optionToPatch.variations.reversed(),
        )

        val productWithNewOption = updateProduct(
            productUpdate.copy(
                options = listOf(newOptionWithIncorrectOrder, patchOptionWithIncorrectOrder),
            ),
        )
        assertThat(productWithNewOption.options).hasSize(3)
        productWithNewOption.options.forEach { option ->
            assertThat(option.variations.map { it.name }).containsExactly("colour", "size")
            assertThat(option.name).isEqualTo(
                option.variations.joinToString(
                    separator = " / ",
                    transform = { it.value_!! },
                ),
            )
        }
    }

    // simulates no backfilll
    @Test
    fun `test ordering variations on unordered option`() {
        val product = createProduct(buildColourSizeProduct())
            .withoutLegacyStateFields()
        assertThat(product.variationMap!!.entries).hasSize(2)
        product.options.forEach { option ->
            assertThat(option.variations.map { it.name }).containsExactly("colour", "size")
            assertThat(option.name).isEqualTo(
                option.variations.joinToString(
                    separator = " / ",
                    transform = { it.value_!! },
                ),
            )
        }
        // make sure hibernate is still returning ALL the variations
        brandUserTester.allProducts.single().options.forEach { option ->
            assertThat(option.variations.map { it.name }).containsExactly("colour", "size")
            assertThat(option.name).isEqualTo(
                option.variations.joinToString(
                    separator = " / ",
                    transform = { it.value_!! },
                ),
            )
        }
        // make sure hibernate is still returning ALL the variations
        brandUserTester.allProducts.single().options.forEach { option ->
            assertThat(option.variations.map { it.name }).containsExactly("colour", "size")
            assertThat(option.name).isEqualTo(
                option.variations.joinToString(
                    separator = " / ",
                    transform = { it.value_!! },
                ),
            )
        }

        val productWithReversedMap = product.toBrandProductUpdate().copy(
            variationMap = product.variationMap!!.copy(
                entries = product.variationMap!!.entries.reversed().map { entry ->
                    entry.copy(values = entry.values.reversed())
                },
            ),
        )

        val reorderedProduct = updateProduct(productWithReversedMap)
        assertThat(reorderedProduct.variationMap!!.entries).hasSize(2)
        with(reorderedProduct.variationMap!!.entries.single { it.name == "size" }) {
            assertThat(values).containsExactly("large", "medium", "small")
        }
        with(reorderedProduct.variationMap!!.entries.single { it.name == "colour" }) {
            assertThat(values).containsExactly("blue", "red")
        }

        reorderedProduct.options.forEach { option ->
            assertThat(option.variations.map { it.name }).containsExactly("colour", "size")
            assertThat(option.name).isEqualTo(
                option.variations.joinToString(
                    separator = " / ",
                    transform = { it.value_!! },
                ),
            )
        }
    }

    @Test
    fun `test clearing variations`() {
        val product = createProduct(buildColourProduct()).toBrandProductUpdate()
        assertThat(product.variationMap!!.entries).hasSize(1)
        with(product.variationMap!!.entries[0]) {
            assertThat(name).isEqualTo("colour")
            assertThat(values).containsExactly("red", "blue")
        }

        val productWithEmptyMap = product.copy(
            variationMap = product.variationMap!!.copy(entries = listOf()),
            options = product.options.map { it.copy(lifecycleState = SOFT_DELETED) } +
                createBaseBrandProductOptionUpdate(),
        )

        val product1 = updateProduct(productWithEmptyMap)
        assertThat(product1.variationMap!!.entries).isEmpty()
    }

    @Test
    fun `test changing a variation value`() {
        val productToCreate = BrandProductUpdate(
            brandToken = brand.token.id,
            variationMap = ProductVariationMap(
                entries = listOf(ProductVariationMap.Entry(name = "colour", values = listOf("red", "blue"))),
            ),
            name = "Test Product",
            images = listOf(Image(url = "https://www.bluntusa.com/metro1.jpg")),
            unitMultiplier = 5L,
            lifecycleState = PUBLISHED,
            taxonomyType = fakeTaxonomyType,
        ).validProductOptions(listOf(ProductVariation("colour", "red")))

        val product = createProduct(productToCreate)
        with(product.variationMap!!.entries.single()) {
            assertThat(name).isEqualTo("colour")
            assertThat(values).containsExactly("red", "blue")
        }
        with(product.options.single()) {
            assertThat(variations.single()).isEqualTo(ProductVariation("colour", "red", ProductVariationType.COLOR))
            assertThat(name).isEqualTo("red")
        }

        val productUpdate = product.toBrandProductUpdate()
        val productWithUpdatedOption = productUpdate.copy(
            options =
            listOf(
                productUpdate.options.single().copy(
                    variations = listOf(ProductVariation("colour", "blue")),
                ),
            ),
        )

        val updatedProduct = updateProduct(productWithUpdatedOption)
        with(updatedProduct.options.single()) {
            assertThat(variations.single())
                .isEqualTo(ProductVariation("colour", "blue", ProductVariationType.COLOR))
            assertThat(name).isEqualTo("blue")
        }
    }

    @Test
    fun `test changing variations`() {
        val productWithColors = createProduct(buildColourProduct()).toBrandProductUpdate()
        assertThat(productWithColors.variationMap!!.entries).hasSize(1)
        with(productWithColors.variationMap!!.entries[0]) {
            assertThat(name).isEqualTo("colour")
            assertThat(values).containsExactlyElementsOf(COLOR_VALUES)
            assertThat(entryValues.map { it.value_ }).containsExactlyElementsOf(COLOR_VALUES)
            assertThat(entryValues).allSatisfy { assertThat(it.image).isNull() }
        }

        val productWithSizes = productWithColors.copy(
            variationMap = productWithColors.variationMap!!.copy(
                entries = listOf(ProductVariationMap.Entry(name = "size", values = listOf("little", "big"))),
            ),
            options = productWithColors.options.mapIndexed { index, option ->
                option.copy(
                    variations = listOf(ProductVariation(name = "size", value_ = if (index == 0) "little" else "big")),
                )
            },
        )

        val updatedProduct = updateProduct(productWithSizes)
        assertThat(updatedProduct.variationMap!!.entries)
            .containsExactly(
                ProductVariationMap.Entry(
                    name = "size",
                    values = listOf("little", "big"),
                    entryValues = listOf(
                        ProductVariationMap.Entry.Value(value_ = "little"),
                        ProductVariationMap.Entry.Value(value_ = "big"),
                    ),
                    type = ProductVariationType.SIZE,
                ),
            )

        assertThat(updatedProduct.options.map { it.variations.single().value_ }).containsExactlyInAnyOrder(
            "little",
            "big",
        )
    }

    @Test
    fun `reserved option names`() {
        val productsToCreate = listOf("Size|Prepack", "  size | prepack  ", " SIZE | MulTiple ").map { varName ->
            BrandProductUpdate(
                brandToken = brand.token.id,
                variationMap = ProductVariationMap(
                    listOf(
                        ProductVariationMap.Entry(name = varName, values = listOf("1-2-2-1; XS-L")),
                        ProductVariationMap.Entry(name = "Color", values = listOf("blue")),
                    ),
                ),
                name = "Test Product",
                images = listOf(Image(url = "https://www.bluntusa.com/metro1.jpg")),
                unitMultiplier = 5L,
                lifecycleState = UNPUBLISHED,
            ).validProductOptions(
                listOf(
                    ProductVariation(varName, "1-2-2-1; XS-L"),
                    ProductVariation("Color", "blue"),
                ),
            )
        }

        for (productToCreate in productsToCreate) {
            assertThatThrownBy { createProduct(productToCreate) }
                .isServiceException(ProductValidationException.Type.RESERVED_VARIATION_NAME_NOT_ALLOWED)
                .localizedMessageEquals(
                    localizedMessage = LocalizedMessage(
                        localizationKey = "product.validation.reserved_variation_name_not_allowed",
                        "[Size|Prepack, |Multiple, Size|Prepack|Multiple, Size|Multiple|Prepack]",
                    ),
                )
        }
    }

    @Test
    fun `trim spaces in variation name and value`() {
        val product = BrandProductUpdate(
            brandToken = brand.token.id,
            variationMap = ProductVariationMap(
                listOf(
                    ProductVariationMap.Entry(
                        name = "colour",
                        values = listOf("red", "blue"),
                    ),
                ),
            ),
            name = "Test Product",
            images = listOf(Image(url = "https://www.bluntusa.com/metro1.jpg")),
            unitMultiplier = 5L,
            lifecycleState = PUBLISHED,
            taxonomyType = fakeTaxonomyType,
        ).validProductOptions(
            listOf(ProductVariation("colour ", " red")),
            listOf(ProductVariation("colour ", " blue")),
        )
        val createdProduct = createProduct(product)

        with(createdProduct.variationMap!!.entries.single()) {
            assertThat(name).isEqualTo("colour")
            assertThat(values).containsExactlyInAnyOrder("red", "blue")
        }
        assertThat(createdProduct.options.flatMap { it.variations }).containsExactlyInAnyOrder(
            ProductVariation("colour", "red", ProductVariationType.COLOR),
            ProductVariation("colour", "blue", ProductVariationType.COLOR),
        )
        assertThat(createdProduct.options.map { it.name }).containsExactlyInAnyOrder("red", "blue")
    }

    @Test
    fun `default variations`() {
        val defaultVariations = productVariationHelper.getDefaultProductVariations()
        assertThat(defaultVariations.entries).isNotEmpty()
        for (variation in defaultVariations.entries) {
            assertThat(variation.name).isNotBlank()
            assertThat(variation.type).isNotNull()
            for (entryValue in variation.entryValues) {
                assertThat(entryValue.value_).isNotEmpty()
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `can create variations in another language`() {
        brandUserTester.localeKey = LocaleKey.FRENCH

        val colors = listOf("rouge", "bleue")
        val sizes = listOf("petite", "moyenne", "grande")
        val product = BrandProductUpdate(
            brandToken = brand.token.id,
            variationMap = ProductVariationMap(
                listOf(
                    ProductVariationMap.Entry(
                        name = "colour",
                        entryValues = listOf(
                            ProductVariationMap.Entry.Value(value_ = "rouge", image = brandUserTester.uploadImage()),
                            ProductVariationMap.Entry.Value(value_ = "bleue", image = null),
                        ),
                    ),
                    ProductVariationMap.Entry(
                        name = "taille",
                        entryValues = sizes.map { ProductVariationMap.Entry.Value(value_ = it, image = null) },
                    ),
                ),
            ),
            name = "Produit",
            description = "Description du Produit",
            images = listOf(Image(url = "https://www.bluntusa.com/metro1.jpg")),
            unitMultiplier = 5L,
            lifecycleState = PUBLISHED,
            taxonomyType = fakeTaxonomyType,
        ).validProductOptions(
            listOf(ProductVariation("colour", "rouge"), ProductVariation("taille", "grande")),
            listOf(ProductVariation("colour", "bleue"), ProductVariation("taille", "grande")),
        )

        val createdProduct = createProduct(product)
        with(createdProduct.variationMap!!.entries.single { it.type == ProductVariationType.COLOR }) {
            assertThat(name).isEqualTo("colour")
            assertThat(values).containsExactlyElementsOf(colors)
            assertThat(entryValues.map { it.value_ }).containsExactlyElementsOf(colors)
            assertThat(entryValues.first().image?.token).isNotNull()
            assertThat(entryValues.last().image?.token).isNull()
        }
        with(createdProduct.variationMap!!.entries.single { it.type == ProductVariationType.SIZE }) {
            assertThat(name).isEqualTo("taille")
            assertThat(values).containsExactlyElementsOf(sizes)
            assertThat(entryValues.map { it.value_ }).containsExactlyElementsOf(sizes)
            assertThat(entryValues).allMatch { it.image == null }
        }

        val retailerUser = retailerUserTesterFactory.signUp(localeKey = LocaleKey.GERMAN)
        val germanViewOfProduct = retailerUser.getProductByToken(createdProduct.token!!)
        with(germanViewOfProduct.variationMap!!.entries.single { it.type == ProductVariationType.COLOR }) {
            assertThat(name).isEqualTo("de:colour")
            assertThat(values).containsExactlyElementsOf(colors.map { "de:$it" })
            assertThat(entryValues.map { it.value_ }).containsExactlyElementsOf(colors.map { "de:$it" })
            assertThat(entryValues.first().image?.token).isNotNull()
            assertThat(entryValues.last().image?.token).isNull()
        }
        with(germanViewOfProduct.variationMap!!.entries.single { it.type == ProductVariationType.SIZE }) {
            assertThat(name).isEqualTo("de:taille")
            assertThat(values).containsExactlyElementsOf(sizes.map { "de:$it" })
            assertThat(entryValues.map { it.value_ }).containsExactlyElementsOf(sizes.map { "de:$it" })
            assertThat(entryValues).allMatch { it.image == null }
        }
    }

    @Test
    fun `can create variations without using legacy values field`() {
        val product = buildColourSizeProduct().run {
            val entriesWithoutLegacyValuesField = variationMap!!.entries.map { entry ->
                entry.copy(
                    entryValues = entry.values.map { ProductVariationMap.Entry.Value(value_ = it, image = null) },
                    values = listOf(),
                )
            }
            copy(variationMap = ProductVariationMap(entriesWithoutLegacyValuesField))
        }

        with(createProduct(product).variationMap!!) {
            val colorVariationMapEntry = entries.single { it.type == ProductVariationType.COLOR }
            assertThat(colorVariationMapEntry.values).containsExactlyElementsOf(COLOR_VALUES)
            assertThat(colorVariationMapEntry.entryValues.map { it.value_ }).containsExactlyElementsOf(COLOR_VALUES)

            val sizeVariationMapEntry = entries.single { it.type == ProductVariationType.SIZE }
            assertThat(sizeVariationMapEntry.values).containsExactlyElementsOf(SIZE_VALUES)
            assertThat(sizeVariationMapEntry.entryValues.map { it.value_ }).containsExactlyElementsOf(SIZE_VALUES)
        }
    }

    // TODO(james.oliver): remove this when all product services and clients are using new field (Entry.entryValues)
    @Test
    fun `legacy entry values field is used as source of truth if it differs from new field`() {
        val product = buildColourSizeProduct().run {
            val entriesOutOfSyncLegacyValuesField = variationMap!!.entries.map { entry ->
                entry.copy(
                    // New field is missing first value, Entry.values will be interpreted as source of truth
                    entryValues = entry.values.drop(1).map { value ->
                        ProductVariationMap.Entry.Value(value_ = value, image = brandUserTester.uploadImage())
                    },
                )
            }
            copy(variationMap = ProductVariationMap(entriesOutOfSyncLegacyValuesField))
        }

        val createdProduct = createProduct(product)
        with(createdProduct.variationMap!!) {
            val colorVariationMapEntry = entries.single { it.type == ProductVariationType.COLOR }
            assertThat(colorVariationMapEntry.values).containsExactlyElementsOf(COLOR_VALUES)
            assertThat(colorVariationMapEntry.entryValues.map { it.value_ }).containsExactlyElementsOf(COLOR_VALUES)
            // Images are still taken from entryValues (first value is missing an image)
            assertThat(colorVariationMapEntry.entryValues.map { it.image == null }).containsExactly(true, false)

            val sizeVariationMapEntry = entries.single { it.type == ProductVariationType.SIZE }
            assertThat(sizeVariationMapEntry.values).containsExactlyElementsOf(SIZE_VALUES)
            assertThat(sizeVariationMapEntry.entryValues.map { it.value_ }).containsExactlyElementsOf(SIZE_VALUES)
            // Images are still taken from entryValues (first value is missing an image)
            assertThat(sizeVariationMapEntry.entryValues.map { it.image == null }).containsExactly(true, false, false)
        }

        val productUpdate = createdProduct.run {
            val entriesOutOfSyncLegacyValuesField = variationMap!!.entries.map { entry ->
                entry.copy(
                    // New field is missing first two values, Entry.values will be interpreted as source of truth
                    entryValues = entry.values.drop(2).map { value ->
                        ProductVariationMap.Entry.Value(value_ = value, image = brandUserTester.uploadImage())
                    },
                )
            }
            copy(variationMap = ProductVariationMap(entriesOutOfSyncLegacyValuesField))
        }

        val updatedProduct = updateProduct(productUpdate.withoutLegacySaleStateFields().toBrandProductUpdate())
        with(updatedProduct.variationMap!!) {
            val colorVariationMapEntry = entries.single { it.type == ProductVariationType.COLOR }
            assertThat(colorVariationMapEntry.values).containsExactlyElementsOf(COLOR_VALUES)
            assertThat(colorVariationMapEntry.entryValues.map { it.value_ }).containsExactlyElementsOf(COLOR_VALUES)
            // Images are still taken from entryValues (first two values are missing images)
            assertThat(colorVariationMapEntry.entryValues.map { it.image == null }).containsExactly(true, true)

            val sizeVariationMapEntry = entries.single { it.type == ProductVariationType.SIZE }
            assertThat(sizeVariationMapEntry.values).containsExactlyElementsOf(SIZE_VALUES)
            assertThat(sizeVariationMapEntry.entryValues.map { it.value_ }).containsExactlyElementsOf(SIZE_VALUES)
            // Images are still taken from entryValues (first two values are missing images)
            assertThat(sizeVariationMapEntry.entryValues.map { it.image == null }).containsExactly(true, true, false)
        }
    }

    @Test
    fun `color variations can be created with images`() {
        val productWithoutImageTokens = attachImagesToVariationValues(
            product = buildColourSizeProduct(),
            name = "colour",
            values = setOf("red", "blue"),
        ) { Image() }

        assertThatThrownBy { createProduct(productWithoutImageTokens) }
            .isBadRequest("Cannot set image for variation with null image token: colour")

        val productWithoutValidImages = attachImagesToVariationValues(
            product = buildColourSizeProduct(),
            name = "colour",
            values = setOf("red", "blue"),
        ) { Image(token = "i_fake") }

        assertThatThrownBy { createProduct(productWithoutValidImages) }
            .isBadRequest("Cannot set image for variation (name: colour) with invalid image token.")

        val product = attachImagesToVariationValues(buildColourSizeProduct(), "colour", setOf("red", "blue"))
        val createdProduct = createProduct(product)

        // Check that images were persisted to color entry
        val colorVariationMapEntry =
            createdProduct.variationMap!!.entries.single { it.type == ProductVariationType.COLOR }
        assertThat(colorVariationMapEntry.entryValues.map { it.value_ }).containsExactlyElementsOf(COLOR_VALUES)
        assertThat(colorVariationMapEntry.entryValues).allMatch { it.image != null }

        // Check size entry has no images
        val sizeVariationMapEntry =
            createdProduct.variationMap!!.entries.single { it.type == ProductVariationType.SIZE }
        assertThat(sizeVariationMapEntry.entryValues.map { it.value_ }).containsExactlyElementsOf(SIZE_VALUES)
        assertThat(sizeVariationMapEntry.entryValues).allMatch { it.image == null }

        // no-op update should keep images
        val updatedProduct = updateProduct(createdProduct.withoutLegacySaleStateFields().toBrandProductUpdate())
        val updatedColorVariationMapEntry = updatedProduct.variationMap!!.entries
            .single { it.type == ProductVariationType.COLOR }
        assertThat(updatedColorVariationMapEntry).isEqualTo(colorVariationMapEntry)
    }

    @Test
    fun `updating product without touching variations should not cause variations to recreate`() {
        val createdProduct = createProduct(buildColourSizeProduct())
        val dbInfosBeforeUpdate = getVariationEntryDbInfo(createdProduct.token!!)

        val updatedProduct = brandUserTester.updateProduct(
            createdProduct.copy(
                name = "updated product name",
                taxonomyType = fakeTaxonomyType,
            ),
        ).product!!
        val dbInfosAfterUpdate = getVariationEntryDbInfo(updatedProduct.token!!)

        assertThat(dbInfosAfterUpdate).containsExactlyElementsOf(dbInfosBeforeUpdate)
    }

    @Test
    fun `updating product variation maps without alterations should not recreate variations`() {
        val createdProduct = createProduct(buildColourSizeProduct())
        val dbInfosBeforeUpdate = getVariationEntryDbInfo(createdProduct.token!!)

        val updatedProduct = brandUserTester.updateProduct(
            createdProduct.copy(
                variationMap = createdProduct.variationMap!!.copy(
                    entries = createdProduct.variationMap!!.entries.reversed(),
                ),
            ),
        ).product!!
        val dbInfosAfterUpdate = getVariationEntryDbInfo(updatedProduct.token!!)

        assertThat(dbInfosAfterUpdate).containsExactlyElementsOf(dbInfosBeforeUpdate)
    }

    @Test
    fun `color variations can be updated with images`() {
        val createdProduct = createProduct(buildColourSizeProduct())

        with(createdProduct) {
            val colorVariationMapEntry = variationMap!!.entries.single { it.type == ProductVariationType.COLOR }
            assertThat(colorVariationMapEntry.entryValues.map { it.value_ }).containsExactlyElementsOf(COLOR_VALUES)
            assertThat(colorVariationMapEntry.entryValues).allMatch { it.image == null }
        }

        // Add image to red colour option
        val productWithRedSwatch = updateProduct(
            attachImagesToVariationValues(
                product = createdProduct.withoutLegacySaleStateFields().toBrandProductUpdate(),
                name = "colour",
                values = setOf("red"),
            ),
        )

        with(productWithRedSwatch) {
            val colorVariationMapEntry = variationMap!!.entries.single { it.type == ProductVariationType.COLOR }
            assertThat(colorVariationMapEntry.entryValues.map { it.value_ }).containsExactlyElementsOf(COLOR_VALUES)
            assertThat(colorVariationMapEntry.entryValues.single { it.value_ == "red" }.image).isNotNull()
            assertThat(colorVariationMapEntry.entryValues.single { it.value_ == "blue" }.image).isNull()
        }

        val productWithAllSwatches = updateProduct(
            attachImagesToVariationValues(
                product = productWithRedSwatch.withoutLegacySaleStateFields().toBrandProductUpdate(),
                name = "colour",
                values = setOf("red", "blue"),
            ),
        )

        with(productWithAllSwatches) {
            val colorVariationMapEntry = variationMap!!.entries.single { it.type == ProductVariationType.COLOR }
            assertThat(colorVariationMapEntry.entryValues.map { it.value_ }).containsExactlyElementsOf(COLOR_VALUES)
            assertThat(colorVariationMapEntry.entryValues).allMatch { it.image != null }
        }

        // Add image to blue colour option
        val productWithBlueSwatch = updateProduct(
            attachImagesToVariationValues(
                product = productWithAllSwatches.withoutLegacySaleStateFields().toBrandProductUpdate(),
                name = "colour",
                values = setOf("blue"),
            ),
        )

        val blueSwatchImageToken: String
        with(productWithBlueSwatch) {
            val colorVariationMapEntry = variationMap!!.entries.single { it.type == ProductVariationType.COLOR }
            assertThat(colorVariationMapEntry.entryValues.map { it.value_ }).containsExactlyElementsOf(COLOR_VALUES)
            assertThat(colorVariationMapEntry.entryValues.single { it.value_ == "blue" }.image).isNotNull()
            assertThat(colorVariationMapEntry.entryValues.single { it.value_ == "red" }.image).isNull()
            blueSwatchImageToken = colorVariationMapEntry.entryValues.single { it.value_ == "blue" }.image!!.token!!
        }

        // No-op update product with same blue swatch again
        val productWithBlueSwatchNoOp = updateProduct(
            attachImagesToVariationValues(
                product = productWithAllSwatches.withoutLegacySaleStateFields().toBrandProductUpdate(),
                name = "colour",
                values = setOf("blue"),
            ) {
                Image(token = blueSwatchImageToken)
            },
        )

        with(productWithBlueSwatchNoOp) {
            val colorVariationMapEntry = variationMap!!.entries.single { it.type == ProductVariationType.COLOR }
            assertThat(colorVariationMapEntry.entryValues.map { it.value_ }).containsExactlyElementsOf(COLOR_VALUES)
            assertThat(colorVariationMapEntry.entryValues.single { it.value_ == "blue" }.image).isNotNull()
            assertThat(colorVariationMapEntry.entryValues.single { it.value_ == "red" }.image).isNull()
        }

        val productWithNoSwatches = updateProduct(
            attachImagesToVariationValues(
                product = productWithBlueSwatch.withoutLegacySaleStateFields().toBrandProductUpdate(),
                name = "colour",
                values = setOf(),
            ),
        )

        with(productWithNoSwatches) {
            val colorVariationMapEntry = variationMap!!.entries.single { it.type == ProductVariationType.COLOR }
            assertThat(colorVariationMapEntry.entryValues.map { it.value_ }).containsExactlyElementsOf(COLOR_VALUES)
            assertThat(colorVariationMapEntry.entryValues).allMatch { it.image == null }
        }
    }

    @Test
    fun `cannot update to variation values that are duplicates with different casing`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("Color", "Red"),
                    ProductVariation("Color", "Blue"),
                ),
            )
            .build(brand)

        val updatedVariationMap = ProductVariationMap(
            listOf(
                ProductVariationMap.Entry(
                    name = "Color",
                    values = listOf("Red", "Blue", "RED"),
                ),
            ),
        )

        val productToUpdate = product.toBrandProductUpdate().copy(
            variationMap = updatedVariationMap,
        ).validProductOptions(listOf(ProductVariation("Color", "RED")))

        assertThatThrownBy { catalogsCRUDApiHelper.updateProduct(productToUpdate) }
            .isUnwrappedTypedServiceException<ProductValidationException, _>(ProductValidationException.Type.DUPLICATE_VARIATION_VALUES)
            .hasLocalizedMessage(
                LocalizedMessage(
                    localizationKey = "product.validation.duplicate_variation_values",
                    "Color",
                ),
            )
    }

    @Test
    fun `creating or updating a variation map value with size greater than VALUE_MAX_LENGTH throws`() {
        val badValue = "R".repeat(VARIATION_VALUE_MAX_LENGTH + 1)

        assertThatThrownBy {
            productBuilderProvider.get()
                .withVariations(
                    listOf(
                        ProductVariation("Color", badValue),
                    ),
                )
                .build(brand)
        }.isUnwrappedTypedServiceException<ProductValidationException, _>(ProductValidationException.Type.INVALID_PRODUCT_VARIATION_MAP_ENTRY_VALUE_SIZE)
            .hasLocalizedMessage(
                LocalizedMessage(
                    localizationKey = "product.validation.invalid_product_variation_map_entry_value_size",
                    "Color",
                    VARIATION_VALUE_MAX_LENGTH,
                ),
            )

        val product = productBuilderProvider.get()
            .withVariations(listOf(ProductVariation("Color", "Red")))
            .build(brand)

        val updatedVariationMap = ProductVariationMap(
            listOf(
                ProductVariationMap.Entry(
                    name = "Color",
                    values = listOf(badValue),
                ),
            ),
        )

        val productToUpdate = product.toBrandProductUpdate().copy(
            variationMap = updatedVariationMap,
        ).validProductOptions(listOf(ProductVariation("Color", badValue)))

        assertThatThrownBy {
            catalogsCRUDApiHelper.updateProduct(productToUpdate)
        }.isUnwrappedTypedServiceException<ProductValidationException, _>(ProductValidationException.Type.INVALID_PRODUCT_VARIATION_MAP_ENTRY_VALUE_SIZE)
            .hasLocalizedMessage(
                LocalizedMessage(
                    localizationKey = "product.validation.invalid_product_variation_map_entry_value_size",
                    "Color",
                    VARIATION_VALUE_MAX_LENGTH,
                ),
            )
    }

    @Test
    @RunJobs
    fun `removing product variation map entries will trigger variation map event`() {
        val productToCreate = buildColourProduct()

        val product = createProduct(productToCreate)

        // ensure we trigger the event when we create the map
        assertThat(eventBus.takeEvents<ProductVariationMapEvent>()).isNotEmpty()
            .allSatisfy { assertThat(it.productToken.id).isEqualTo(product.token) }

        clock.advance(1, TimeUnit.MINUTES)

        // Do a basic update to the variation map and make sure we publish the events we'd expect. This action is equivalent
        // to selecting the "this product has no options" in the single product editor.
        val productWithoutMap = product.copy(
            variationMap = ProductVariationMap(),
            options = product.options.drop(1).map { it.copy(lifecycleState = SOFT_DELETED) } +
                product.options.first().copy(variations = listOf()),
        ).toBrandProductUpdate()

        updateProduct(productWithoutMap)

        // After updating, we should get an event for the variation map.
        assertThat(eventBus.takeEvents<ProductVariationMapEvent>()).isNotEmpty()
            .allSatisfy { assertThat(it.productToken.id).isEqualTo(product.token) }
    }

    private fun createProduct(product: BrandProductUpdate): Product {
        return brandUserTester.createProduct(product).product!!
    }

    private fun updateProduct(product: BrandProductUpdate): Product {
        return brandUserTester.updateProduct(product).product!!
    }

    private fun getVariationEntryDbInfo(productToken: String): List<VariationEntryDbInfo> {
        return transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken.toToken())
            dbProduct.variationMap.entries.map { entry ->
                VariationEntryDbInfo(entry.id.id, entry.valueEntries.map { it.id.id })
            }
        }
    }

    private data class VariationEntryDbInfo(
        val dbEntryId: Long,
        val dbEntryValueIds: List<Long>,
    )

    private fun attachImagesToVariationValues(
        product: BrandProductUpdate,
        name: String,
        values: Set<String>,
        imageFunction: (value: String) -> Image = { _ -> brandUserTester.uploadImage() },
    ): BrandProductUpdate {
        val variationMap = product.variationMap
        val (variationEntryIndex, variationEntry) = variationMap!!.entries.asSequence()
            .withIndex()
            .single { (_, entry) -> entry.name == name }

        val updatedVariationEntry = variationEntry.copy(
            entryValues = variationEntry.values.map { value ->
                val image = if (value in values) imageFunction(value) else null
                ProductVariationMap.Entry.Value(value_ = value, image = image)
            },
        )
        val updatedVariationMap = variationMap.copy(
            entries = variationMap.entries.toMutableList().apply { set(variationEntryIndex, updatedVariationEntry) },
        )
        return product.copy(variationMap = updatedVariationMap)
    }

    private fun buildColourProduct(): BrandProductUpdate {
        return BrandProductUpdate(
            brandToken = brand.token.id,
            variationMap = ProductVariationMap(
                listOf(
                    ProductVariationMap.Entry(
                        name = "colour",
                        values = COLOR_VALUES,
                    ),
                ),
            ),
            name = "Test Product",
            images = listOf(Image(url = "https://www.bluntusa.com/metro1.jpg")),
            unitMultiplier = 5L,
            lifecycleState = PUBLISHED,
            taxonomyType = fakeTaxonomyType,
        ).validProductOptions(
            listOf(ProductVariation("colour", "red")),
            listOf(ProductVariation("colour", "blue")),
        )
    }

    private fun buildColourSizeProduct(): BrandProductUpdate {
        return BrandProductUpdate(
            brandToken = brand.token.id,
            variationMap = ProductVariationMap(
                listOf(
                    ProductVariationMap.Entry(name = "colour", values = COLOR_VALUES),
                    ProductVariationMap.Entry(name = "size", values = SIZE_VALUES),
                ),
            ),
            name = "Test Product",
            images = listOf(Image(url = "https://www.bluntusa.com/metro1.jpg")),
            unitMultiplier = 5L,
            lifecycleState = PUBLISHED,
            taxonomyType = fakeTaxonomyType,
        ).validProductOptions(
            listOf(ProductVariation("colour", "red"), ProductVariation("size", "large")),
            listOf(ProductVariation("colour", "blue"), ProductVariation("size", "large")),
        )
    }
}

private fun BrandProductUpdate.validProductOptions(vararg variationsLists: List<ProductVariation>): BrandProductUpdate {
    return this.copy(
        options = variationsLists.map { variations ->
            createBaseBrandProductOptionUpdate(variations)
        },
    )
}

private fun createBaseBrandProductOptionUpdate(variations: List<ProductVariation> = listOf()): BrandProductOptionUpdate {
    return BrandProductOptionUpdate(
        variations = variations,
        prices = listOf(
            ProductOption.Price(
                wholesalePrice = FaireMoney(50_00L, "USD"),
                retailPrice = FaireMoney(100_00L, "USD"),
                geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
            ),
        ),
    )
}
