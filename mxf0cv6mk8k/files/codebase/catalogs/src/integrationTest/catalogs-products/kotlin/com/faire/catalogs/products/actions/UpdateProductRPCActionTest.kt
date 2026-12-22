package com.faire.catalogs.products.actions

import com.faire.address.GeoConstraints
import com.faire.api.isGrpcInvalidArgument
import com.faire.api.isGrpcInvalidArgumentContaining
import com.faire.api.isNotFound
import com.faire.brands.BrandEvent
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.products.actions.shop_integration.ShopIntegrationInternalApiTestScenario
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.products
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.ProductCreationSource
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.brands.allProducts
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.product.ProductBuilder
import com.faire.product.name
import com.faire.product.setTimeForPreorderDates
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import com.google.inject.util.Modules
import com.google.protobuf.faire.FieldMask
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val CASE_MEASUREMENTS = Measurements(
    massUnit = MassUnit.POUNDS,
    weight = 2.5,
)
private val ORIGINAL_MEASUREMENTS = Measurements(
    massUnit = MassUnit.GRAMS,
    weight = 28.34,
)
private val RED_MEASUREMENTS = Measurements(
    massUnit = MassUnit.OUNCES,
    weight = 8.0,
)
private val RED_PRICE = ProductOption.Price(
    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
    wholesalePrice = moneyOf(2000L, USD),
    retailPrice = moneyOf(4000L, USD),
)
private const val ORIGINAL_NAME = "original_name"
private const val ORIGINAL_DESCRIPTION = "original_description"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class UpdateProductRPCActionTest {

    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var testScenarioFactory: ShopIntegrationInternalApiTestScenario.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var image: Image
    private lateinit var brandToken: String

    @BeforeEach
    fun setUp() {
        configVars.overrideConfigValue(BackendConfigKey.FASTLY_CDN_URL, "https://faire-cdn.example.com")

        val testScenario = testScenarioRunner.setup(testScenarioFactory)

        brand = testScenario.brand
        brandUser = testScenario.brandUser
        brandToken = brandUser.brandToken

        val redImageUrl = "http://haha.com/red.png"
        val redImageToken = brandUser.uploadImage(redImageUrl).token!!

        image = Image(token = redImageToken, url = redImageUrl)
    }

    @Test
    fun `updateProduct rejects a request whose brand token does not own the product`() {
        val product = createProductForProductOptionCreationTests()
        val victimOption = product.options.first()
        val otherBrand = brandBuilderProvider.get().build()

        assertThatThrownBy {
            catalogsRPCServiceClient.UpdateProduct().executeBlocking(
                buildOptionDeletionRequest(
                    brandToken = otherBrand.token.id,
                    productToken = product.token!!,
                    optionToken = victimOption.token!!,
                ),
            )
        }.isGrpcInvalidArgumentContaining("does not belong to the brand")

        assertThat(brandUser.allProducts.single().options.first { it.token == victimOption.token }.lifecycleState)
            .isEqualTo(PUBLISHED)
    }

    @Test
    fun `updateProduct rejects an option that belongs to another product of the same brand`() {
        val product = createProductForProductOptionCreationTests()
        val otherProduct = createProductForProductOptionCreationTests()
        val otherProductOption = otherProduct.options.first()

        assertThatThrownBy {
            catalogsRPCServiceClient.UpdateProduct().executeBlocking(
                buildOptionDeletionRequest(
                    brandToken = brand.token.id,
                    productToken = product.token!!,
                    optionToken = otherProductOption.token!!,
                ),
            )
        }.isGrpcInvalidArgumentContaining("do not belong to product")

        assertThat(brandUser.allProducts.flatMap { it.options })
            .allSatisfy { assertThat(it.lifecycleState).isEqualTo(PUBLISHED) }
    }

    @Test
    fun `updateProduct returns not found for a session of a different brand than the request brand`() {
        val product = createProductForProductOptionCreationTests()
        val option = product.options.first()
        val otherBrandUser = brandUserTesterFactory.signUp(brandBuilderProvider.get().build())

        otherBrandUser.inSession {
            assertThatThrownBy {
                catalogsCRUDApiHelper.updateProduct(
                    buildOptionDeletionRequest(
                        brandToken = brand.token.id,
                        productToken = product.token!!,
                        optionToken = option.token!!,
                    ),
                )
            }.isNotFound()
        }

        assertThat(brandUser.allProducts.single().options.first { it.token == option.token }.lifecycleState)
            .isEqualTo(PUBLISHED)
    }

    @Test
    fun `updateProduct accepts a session of the request brand`() {
        val product = createProductForProductOptionCreationTests()
        val option = product.options.first()

        brandUser.inSession {
            catalogsCRUDApiHelper.updateProduct(
                buildOptionDeletionRequest(
                    brandToken = brand.token.id,
                    productToken = product.token!!,
                    optionToken = option.token!!,
                ),
            )
        }

        assertThat(brandUser.allProducts.single().options.single { it.token == option.token }.lifecycleState)
            .isEqualTo(Product.LifecycleState.SOFT_DELETED)
    }

    @Test
    fun `updateProduct accepts an employee session that is not a user of the request brand`() {
        val product = createProductForProductOptionCreationTests()
        val option = product.options.first()
        val employee = adminUserTesterFactory.create(capabilities = setOf(CapabilityEnum.DEFAULT_EMPLOYEE))

        employee.inSession {
            catalogsCRUDApiHelper.updateProduct(
                buildOptionDeletionRequest(
                    brandToken = brand.token.id,
                    productToken = product.token!!,
                    optionToken = option.token!!,
                ),
            )
        }

        assertThat(brandUser.allProducts.single().options.single { it.token == option.token }.lifecycleState)
            .isEqualTo(Product.LifecycleState.SOFT_DELETED)
    }

    @Test
    fun `updateProduct without a session can delete an option of a product owned by the request brand`() {
        val product = createProductForProductOptionCreationTests()
        val option = product.options.first()

        catalogsRPCServiceClient.UpdateProduct().executeBlocking(
            buildOptionDeletionRequest(
                brandToken = brand.token.id,
                productToken = product.token!!,
                optionToken = option.token!!,
            ),
        )

        assertThat(brandUser.allProducts.single().options.single { it.token == option.token }.lifecycleState)
            .isEqualTo(Product.LifecycleState.SOFT_DELETED)
    }

    @Test
    fun `updateProduct can add new options to an existing product`() {
        val product = createProductForProductOptionCreationTests()

        val newOption = product.options.first().copy(
            token = null,
            lifecycleState = PUBLISHED,
            variations = listOf(
                ProductVariation("Size", "L"),
            ),
            name = "Large Option",
        ).toBrandProductOptionUpdate()
        val updatedVariationMap = product.variationMap!!.copy(
            entries = listOf(
                ProductVariationMap.Entry(
                    name = "Size",
                    entryValues = listOf(
                        ProductVariationMap.Entry.Value(
                            value_ = "S",
                        ),
                        ProductVariationMap.Entry.Value(
                            value_ = "M",
                        ),
                        ProductVariationMap.Entry.Value(
                            value_ = "L",
                        ),
                    ),
                ),
            ),
        )

        catalogsRPCServiceClient.UpdateProduct().executeBlocking(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    brandToken = brand.token.id,
                    token = product.token,
                    options = listOf(newOption),
                    variationMap = updatedVariationMap,
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::options)
                        .add(BrandProductUpdate::variationMap)
                        .build(),
                ),
                source = ProductCreationSource(
                    createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                ),
            ),
        )

        val updatedProduct = brandUser.allProducts.single()
        assertThat(updatedProduct.options).hasSize(3)
        assertThat(updatedProduct.options.flatMap { it.variations }).containsExactlyInAnyOrder(
            ProductVariation("Size", "S", ProductVariationType.SIZE),
            ProductVariation("Size", "M", ProductVariationType.SIZE),
            ProductVariation("Size", "L", ProductVariationType.SIZE),
        )
        assertThat(updatedProduct.variationMap).isEqualTo(
            ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(
                        name = "Size",
                        values = listOf("S", "M", "L"),
                        type = ProductVariationType.SIZE,
                        entryValues = listOf(
                            ProductVariationMap.Entry.Value("S"),
                            ProductVariationMap.Entry.Value("M"),
                            ProductVariationMap.Entry.Value("L"),
                        ),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `updateProduct does not delete existing options if they aren't passed in the request`() {
        val product = createProductForProductOptionCreationTests()

        catalogsRPCServiceClient.UpdateProduct().executeBlocking(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    brandToken = brand.token.id,
                    token = product.token,
                    options = listOf(), // No options provided, existing options should remain unchanged
                    variationMap = product.variationMap,
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::options)
                        .add(BrandProductUpdate::variationMap)
                        .build(),
                ),
                source = ProductCreationSource(
                    createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                ),
            ),
        )

        val updatedProduct = brandUser.allProducts.single()
        assertThat(updatedProduct.options).hasSize(2)
        assertThat(updatedProduct.options.flatMap { it.variations }).containsExactlyInAnyOrder(
            ProductVariation("Size", "S", ProductVariationType.SIZE),
            ProductVariation("Size", "M", ProductVariationType.SIZE),
        )
        assertThat(updatedProduct.options).allSatisfy { option ->
            assertThat(option.lifecycleState).isEqualTo(PUBLISHED)
        }
    }

    @Test
    fun `updateProduct returns the updated product state in the response`() {
        val product = createProductForProductOptionCreationTests()

        val newOption = product.options.first().copy(
            token = null,
            lifecycleState = PUBLISHED,
            variations = listOf(
                ProductVariation("Size", "L"),
            ),
            name = "Large Option",
        ).toBrandProductOptionUpdate()
        val updatedVariationMap = product.variationMap!!.copy(
            entries = listOf(
                ProductVariationMap.Entry(
                    name = "Size",
                    entryValues = listOf(
                        ProductVariationMap.Entry.Value(
                            value_ = "S",
                        ),
                        ProductVariationMap.Entry.Value(
                            value_ = "M",
                        ),
                        ProductVariationMap.Entry.Value(
                            value_ = "L",
                        ),
                    ),
                ),
            ),
        )

        val response = catalogsRPCServiceClient.UpdateProduct().executeBlocking(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    brandToken = brand.token.id,
                    token = product.token,
                    options = listOf(newOption),
                    variationMap = updatedVariationMap,
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::options)
                        .add(BrandProductUpdate::variationMap)
                        .build(),
                ),
                source = ProductCreationSource(
                    createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                ),
            ),
        )

        assertThat(response.product).isNotNull()

        with(response.product!!) {
            assertThat(options).hasSize(3)

            assertThat(options).allSatisfy { option ->
                assertThat(option.token).isNotNull()
            }

            assertThat(options.flatMap { it.variations }).containsExactlyInAnyOrder(
                ProductVariation("Size", "S", ProductVariationType.SIZE),
                ProductVariation("Size", "M", ProductVariationType.SIZE),
                ProductVariation("Size", "L", ProductVariationType.SIZE),
            )

            assertThat(variationMap).isEqualTo(
                ProductVariationMap(
                    entries = listOf(
                        ProductVariationMap.Entry(
                            name = "Size",
                            values = listOf("S", "M", "L"),
                            type = ProductVariationType.SIZE,
                            entryValues = listOf(
                                ProductVariationMap.Entry.Value("S"),
                                ProductVariationMap.Entry.Value("M"),
                                ProductVariationMap.Entry.Value("L"),
                            ),
                        ),
                    ),
                ),
            )
        }
    }

    @Test
    fun `update a product's lifecycle state`() {
        val product = productBuilderProvider.get()
            .setName("product_name")
            .setImages(listOf(image))
            .setUnitMultiplier(1)
            .setLifecycleState(DRAFT)
            .build(brand)

        assertThat(product.lifecycleState).isEqualTo(DRAFT)

        catalogsRPCServiceClient.UpdateProduct().executeBlocking(
            createPublishProductRequest(productToken = product.token!!),
        )

        val productAfterPublished = brandUser.allProducts.single()
        assertThat(productAfterPublished.lifecycleState).isEqualTo(PUBLISHED)

        catalogsRPCServiceClient.UpdateProduct().executeBlocking(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    brandToken = brand.token.id,
                    token = product.token,
                    lifecycleState = UNPUBLISHED,
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::lifecycleState)
                        .build(),
                ),
                source = ProductCreationSource(
                    createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                ),
            ),
        )

        val productAfterUnpublished = brandUser.allProducts.single()
        assertThat(productAfterUnpublished.lifecycleState).isEqualTo(UNPUBLISHED)
    }

    @Test
    fun `do not update a product's lifecycle state if product's desired state is null`() {
        val product = productBuilderProvider.get()
            .setName("product_name")
            .setImages(listOf(image))
            .setUnitMultiplier(1)
            .setLifecycleState(DRAFT)
            .build(brand)

        clock.advance(1000L)
        catalogsRPCServiceClient.UpdateProduct().executeBlocking(
            createPublishProductRequest(productToken = product.token!!),
        )

        val productAfterPublished = brandUser.allProducts.single()
        assertThat(productAfterPublished.lifecycleState).isEqualTo(PUBLISHED)
        assertThat(product.updatedAt).isNotEqualTo(productAfterPublished.updatedAt)

        clock.advance(1000L)
        catalogsRPCServiceClient.UpdateProduct().executeBlocking(
            createPublishProductRequest(productToken = product.token!!),
        )

        val productAfterRePublished = brandUser.allProducts.single()
        assertThat(productAfterRePublished.lifecycleState).isEqualTo(PUBLISHED)
        assertThat(productAfterRePublished.updatedAt).isEqualTo(productAfterPublished.updatedAt)

        catalogsRPCServiceClient.UpdateProduct().executeBlocking(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    brandToken = brand.token.id,
                    token = product.token,
                    lifecycleState = null,
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::lifecycleState)
                        .build(),
                ),
                source = ProductCreationSource(
                    createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                ),
            ),
        )

        val productAfterNullState = brandUser.allProducts.single()
        assertThat(productAfterNullState.lifecycleState).isEqualTo(PUBLISHED)
    }

    @Test
    fun `cannot pass validate when required fields are missing`() {
        assertThatThrownBy {
            catalogsRPCServiceClient.UpdateProduct().executeBlocking(
                request = UpdateProductRequest(
                    product = null,
                    source = ProductCreationSource(
                        createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                    ),
                ),
            )
        }.isGrpcInvalidArgument("Product must be provided for update")

        assertThatThrownBy {
            catalogsRPCServiceClient.UpdateProduct().executeBlocking(
                request = UpdateProductRequest(
                    product = BrandProductUpdate(
                        brandToken = brand.token.id,
                        token = null,
                        lifecycleState = PUBLISHED,
                    ),
                    source = ProductCreationSource(
                        createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                    ),
                ),
            )
        }.isGrpcInvalidArgument("Product token must be provided for update")
    }

    @Test
    fun `only updates fields specified in update mask`() {
        val product = productBuilderProvider.get()
            .setName("original_name")
            .setDescription("original_description")
            .setImages(listOf(image))
            .setUnitMultiplier(1)
            .setLifecycleState(DRAFT)
            .build(brand)

        // Update only lifecycle state
        catalogsRPCServiceClient.UpdateProduct().executeBlocking(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    brandToken = brand.token.id,
                    token = product.token,
                    lifecycleState = PUBLISHED,
                    name = "new_name",
                    description = "new_description",
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::lifecycleState)
                        .build(),
                ),
                source = ProductCreationSource(
                    createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                ),
            ),
        )

        val updatedProduct = brandUser.allProducts.single()
        assertThat(updatedProduct.lifecycleState).isEqualTo(PUBLISHED)
        assertThat(updatedProduct.name).isEqualTo("original_name")
        assertThat(updatedProduct.description).isEqualTo("original_description")

        // Update name and description
        catalogsRPCServiceClient.UpdateProduct().executeBlocking(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    brandToken = brand.token.id,
                    token = product.token,
                    lifecycleState = PUBLISHED,
                    name = "new_name",
                    description = "new_description",
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::name)
                        .add(BrandProductUpdate::description)
                        .build(),
                ),
                source = ProductCreationSource(
                    createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                ),
            ),
        )

        val updatedProduct2 = brandUser.allProducts.single()
        assertThat(updatedProduct2.lifecycleState).isEqualTo(PUBLISHED)
        assertThat(updatedProduct2.name).isEqualTo("new_name")
        assertThat(updatedProduct2.description).isEqualTo("new_description")
    }

    @Test
    fun `can update product name and description`() {
        val product = productBuilderProvider.get()
            .setName("original_name")
            .setDescription("original_description")
            .setImages(listOf(image))
            .setUnitMultiplier(1)
            .setLifecycleState(DRAFT)
            .build(brand)

        catalogsRPCServiceClient.UpdateProduct().executeBlocking(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    brandToken = brand.token.id,
                    token = product.token,
                    name = "new_name",
                    description = "new_description",
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::name)
                        .add(BrandProductUpdate::description)
                        .build(),
                ),
                source = ProductCreationSource(
                    createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                ),
            ),
        )

        val updatedProduct = brandUser.allProducts.single()
        assertThat(updatedProduct.name).isEqualTo("new_name")
        assertThat(updatedProduct.description).isEqualTo("new_description")
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `a partial PATCH update of some options should not modify the unmentioned options`() {
        // There was a bug (FD-302743) where a partial update would modify unmentioned options
        // if the update request uses a different language then the brand's catalog locale.
        val frenchBrand = brandBuilderProvider.get().build(catalogLocaleKey = LocaleKey.FRENCH)
        val frenchUser = brandUserTesterFactory.signUp(frenchBrand, localeKey = LocaleKey.FRENCH)

        val product = productBuilderProvider.get()
            .setName("original_name")
            .setDescription("original_description")
            .setImages(listOf(image))
            .setUnitMultiplier(1)
            .addVariations("size", "S", "L")
            .setLocaleKey(LocaleKey.FRENCH)
            .build(frenchBrand)

        val optionS = product.options.single { it.variations.single().value_ == "S" }
        assertThat(optionS.name()).isEqualTo("S")

        val productFromAPI = frenchUser.products.single()
        assertThat(productFromAPI.options.map { it.variations.single().value_ }).containsExactlyInAnyOrder("S", "L") // works

        frenchUser.updateProduct(
            product = BrandProductUpdate(
                brandToken = frenchBrand.token.id,
                token = product.token,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::options)
                    .build(),
                options = listOf(optionS.toBrandProductOptionUpdate()),
            ),
        )

        val productFirstUpdate = frenchUser.products.single()
        assertThat(productFirstUpdate.options.map { it.variations.single().value_ }).containsExactlyInAnyOrder("S", "L") // works

        catalogsRPCServiceClient.UpdateProduct().executeBlocking(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    brandToken = frenchBrand.token.id,
                    token = product.token,
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::options)
                        .build(),
                    options = listOf(optionS.toBrandProductOptionUpdate()),
                ),
                source = ProductCreationSource(
                    createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                ),
            ),
        )

        val updatedProduct = frenchUser.products.single()
        // Before fixing FD-302743, this would return ("en:L", "S"), having translated the unmodified option.
        assertThat(updatedProduct.options.map { it.variations.single().value_ }).containsExactlyInAnyOrder("L", "S")
    }

    @Test
    fun `cannot update variationMap without option variations masks`() {
        val product = productBuilderProvider.get()
            .setName("original_name")
            .setDescription("original_description")
            .setImages(listOf(image))
            .setUnitMultiplier(1)
            .addVariations("size", "S", "L")
            .build(brand)

        val renamedVariationMap = product.variationMap!!.copy(
            entries = product.variationMap!!.entries.map { entry ->
                entry.copy(name = "taille")
            },
        )

        assertThatThrownBy {
            catalogsRPCServiceClient.UpdateProduct().executeBlocking(
                UpdateProductRequest(
                    product = BrandProductUpdate(
                        brandToken = brand.token.id,
                        token = product.token,
                        variationMap = renamedVariationMap,
                        updateMask = FieldMaskBuilder<BrandProductUpdate>()
                            .add(BrandProductUpdate::variationMap)
                            .build(),
                    ),
                    source = ProductCreationSource(
                        createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                    ),
                ),
            )
        }.isGrpcInvalidArgument(
            "Cannot update variationMap without updating variations for all options",
        )

        val productAfterRejectedUpdate = brandUser.getProduct(product.token!!)
        assertThat(productAfterRejectedUpdate.variationMap!!.entries.map { it.name }).containsExactly("size")
    }

    @Test
    fun `can update variationMap swatch images without option variations masks`() {
        val product = productBuilderProvider.get()
            .setName("original_name")
            .setDescription("original_description")
            .setImages(listOf(image))
            .setUnitMultiplier(1)
            .addVariations("color", "Red", "Blue")
            .build(brand)

        val catalogProduct = brandUser.getProduct(product.token!!)
        val variationMapWithSwatch = catalogProduct.variationMap!!.copy(
            entries = catalogProduct.variationMap!!.entries.map { entry ->
                entry.copy(
                    entryValues = entry.entryValues.map { entryValue ->
                        if (entryValue.value_ == "Red") entryValue.copy(image = image) else entryValue
                    },
                )
            },
        )

        brandUser.updateProduct(
            BrandProductUpdate(
                brandToken = brand.token.id,
                token = catalogProduct.token,
                variationMap = variationMapWithSwatch,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::variationMap)
                    .build(),
            ),
        )

        val updatedProduct = brandUser.getProduct(product.token!!)
        val swatchImageTokensByValue = updatedProduct.variationMap!!.entries.single().entryValues
            .associate { it.value_ to it.image?.token }
        assertThat(swatchImageTokensByValue).containsExactlyInAnyOrderEntriesOf(
            mapOf("Red" to image.token, "Blue" to null),
        )
        assertThat(updatedProduct.options.map { it.variations.single().value_ }).containsExactlyInAnyOrder("Red", "Blue")
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `writing English-localized option variations back does not un-link them from the catalog-locale map`() {
        val frenchBrand = brandBuilderProvider.get().build(catalogLocaleKey = LocaleKey.FRENCH)
        val frenchUser = brandUserTesterFactory.signUp(frenchBrand, localeKey = LocaleKey.FRENCH)
        val englishUser = brandUserTesterFactory.signUp(frenchBrand, localeKey = LocaleKey.ENGLISH)

        val product = productBuilderProvider.get()
            .setName("original_name")
            .setDescription("original_description")
            .setImages(listOf(image))
            .setUnitMultiplier(1)
            .addVariations("size", "S", "L")
            .setLocaleKey(LocaleKey.FRENCH)
            .build(frenchBrand)

        val englishProduct = englishUser.getProduct(product.token!!)
        val englishVariationNames = englishProduct.options.flatMap { option -> option.variations.map { it.name } }
        assertThat(englishVariationNames).isNotEmpty()
        assertThat(englishVariationNames).doesNotContain("size")

        val optionUpdates = englishProduct.options.map { option ->
            option.toBrandProductOptionUpdate(
                updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                    .add(BrandProductOptionUpdate::variations)
                    .build(),
            )
        }

        assertThatThrownBy {
            catalogsRPCServiceClient.UpdateProduct().executeBlocking(
                UpdateProductRequest(
                    product = BrandProductUpdate(
                        brandToken = frenchBrand.token.id,
                        token = product.token,
                        options = optionUpdates,
                        updateMask = FieldMaskBuilder<BrandProductUpdate>()
                            .add(BrandProductUpdate::options)
                            .build(),
                    ),
                    source = ProductCreationSource(
                        createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                    ),
                ),
            )
        }.isGrpcInvalidArgumentContaining("invalid variation structure")

        val productAfterRejectedUpdate = frenchUser.getProduct(product.token!!)
        assertThat(productAfterRejectedUpdate.options.flatMap { option -> option.variations.map { it.name } })
            .containsOnly("size")
        assertThat(productAfterRejectedUpdate.options.map { it.variations.single().value_ })
            .containsExactlyInAnyOrder("S", "L")
    }

    @Test
    fun `can rename a variation map entry when every option includes the variations mask`() {
        val frenchBrand = brandBuilderProvider.get().build(catalogLocaleKey = LocaleKey.FRENCH)
        val frenchUser = brandUserTesterFactory.signUp(frenchBrand, localeKey = LocaleKey.FRENCH)

        val product = productBuilderProvider.get()
            .setName("original_name")
            .setDescription("original_description")
            .setImages(listOf(image))
            .setUnitMultiplier(1)
            .addVariations("size", "S", "L")
            .setLocaleKey(LocaleKey.FRENCH)
            .build(frenchBrand)

        val catalogProduct = frenchUser.getProduct(product.token!!)
        val renamedVariationMap = catalogProduct.variationMap!!.copy(
            entries = catalogProduct.variationMap!!.entries.map { entry ->
                entry.copy(name = "taille")
            },
        )
        val optionUpdates = catalogProduct.options.map { option ->
            option.toBrandProductOptionUpdate(
                updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                    .add(BrandProductOptionUpdate::variations)
                    .build(),
            ).copy(
                variations = option.variations.map { variation -> variation.copy(name = "taille") },
            )
        }

        frenchUser.updateProduct(
            BrandProductUpdate(
                brandToken = frenchBrand.token.id,
                token = catalogProduct.token,
                variationMap = renamedVariationMap,
                options = optionUpdates,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::variationMap)
                    .add(BrandProductUpdate::options)
                    .build(),
            ),
        )

        val updatedProduct = frenchUser.getProduct(product.token!!)
        assertThat(updatedProduct.variationMap!!.entries.map { it.name }).containsExactly("taille")
        assertThat(updatedProduct.options.flatMap { option -> option.variations.map { it.name } }).containsOnly("taille")
        assertThat(updatedProduct.options.map { it.variations.single().value_ }).containsExactlyInAnyOrder("S", "L")
    }

    private fun createPublishProductRequest(
        productToken: String,
    ): UpdateProductRequest {
        return UpdateProductRequest(
            product = BrandProductUpdate(
                brandToken = brand.token.id,
                token = productToken,
                lifecycleState = PUBLISHED,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::lifecycleState)
                    .build(),
            ),
            source = ProductCreationSource(
                createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
            ),
        )
    }

    @Test
    fun `updateProduct from Shopify preserves option expectedShipDate and orderabilityType when updating option measurements`() {
        val expectedShipDate = clock.currentDateTime().plusDays(30).setTimeForPreorderDates().millis
        val product = productBuilderProvider.get()
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Blue")),
            ) {
                lifecycleState(Product.LifecycleState.UNPUBLISHED)
                orderabilityType(ProductOption.OrderabilityType.PREORDER)
                expectedShipDate(expectedShipDate)
                state(NOT_FOR_SALE)
            }
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Red")),
            ) {
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(FOR_SALE)
            }.build(brand)

        val initialOption = product.options.first { it.displayName == "Blue" }
        assertThat(initialOption.orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)
        assertThat(initialOption.expectedShipDate).isEqualTo(expectedShipDate)
        assertThat(initialOption.lifecycleState).isEqualTo(UNPUBLISHED)

        val optionToUpdate = initialOption.copy(
            measurements = Measurements(
                massUnit = MassUnit.GRAMS,
                weight = 28.34,
            ),
        ).toBrandProductOptionUpdate(
            updateMask = FieldMask(paths = listOf("measurements")),
        )

        catalogsRPCServiceClient.UpdateProduct().executeBlocking(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    brandToken = brand.token.id,
                    token = product.token,
                    options = listOf(optionToUpdate),
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::options)
                        .build(),
                ),
                source = ProductCreationSource(
                    createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                ),
            ),
        )

        val updatedProduct = brandUser.allProducts.single()
        val updatedOption = updatedProduct.options.first { it.token == initialOption.token }

        // Verify that option's orderabilityType and expectedShipDate are preserved after Shopify measurements update
        assertThat(updatedOption.orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)
        assertThat(updatedOption.expectedShipDate).isEqualTo(expectedShipDate)

        // Verify the measurement was actually updated
        assertThat(updatedOption.measurements?.weight).isEqualTo(28.34)
    }

    @Test
    fun `updateProduct with only caseMeasurements in the option mask leaves everything else untouched`() {
        val product = productBuilderProvider.get()
            .setName(ORIGINAL_NAME)
            .setDescription(ORIGINAL_DESCRIPTION)
            .setImages(listOf(image))
            .setUnitMultiplier(1)
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Color", value_ = "Blue")),
            ) {
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(FOR_SALE)
                measurements(ORIGINAL_MEASUREMENTS)
            }
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Color", value_ = "Red")),
            ) {
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(FOR_SALE)
                measurements(RED_MEASUREMENTS)
                prices(listOf(RED_PRICE))
            }.build(brand)

        val blueOption = product.options.first { it.displayName == "Blue" }
        val redOption = product.options.first { it.displayName == "Red" }
        val newCaseMeasurements = CASE_MEASUREMENTS

        catalogsRPCServiceClient.UpdateProduct().executeBlocking(
            caseMeasurementsUpdateRequest(
                productToken = product.token,
                optionToken = blueOption.token,
                caseMeasurements = newCaseMeasurements,
            ),
        )

        val updatedProduct = brandUser.allProducts.single()
        with(updatedProduct) {
            assertThat(name).isEqualTo(ORIGINAL_NAME)
            assertThat(description).isEqualTo(ORIGINAL_DESCRIPTION)
            assertThat(options).hasSize(2)
        }

        with(updatedProduct.options.first { it.token == blueOption.token }) {
            assertThat(caseMeasurements).isEqualTo(newCaseMeasurements)
            assertThat(measurements).isEqualTo(ORIGINAL_MEASUREMENTS)
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(state).isEqualTo(FOR_SALE)
        }
        with(updatedProduct.options.first { it.token == redOption.token }) {
            assertThat(token).isEqualTo(redOption.token)
            assertThat(prices).isEqualTo(redOption.prices)
            assertThat(measurements).isEqualTo(RED_MEASUREMENTS)
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(caseMeasurements).isNull()
        }
    }

    @Test
    fun `updateProduct from Shopify creates new option with IMMEDIATE orderability even when product has preorder options`() {
        // Setup: Product with one PREORDER option
        val expectedShipDate = clock.currentDateTime().plusDays(30).setTimeForPreorderDates().millis
        val product = productBuilderProvider.get()
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Blue")),
            ) {
                orderabilityType(ProductOption.OrderabilityType.PREORDER)
                expectedShipDate(expectedShipDate)
            }
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Red")),
            ) {
                orderabilityType(ProductOption.OrderabilityType.IMMEDIATE)
            }
            .build(brand)

        // Verify product.isPreorderable is true (has at least one preorder option)
        assertThat(product.preorderable).isTrue()

        // Create new option via Shopify - no orderability fields in proto, no updateMask
        val newOption = product.options.first { it.displayName == "Red" }.copy(
            token = null,
            variations = listOf(ProductVariation("Color", "Green")),
            name = "Green Option",
        ).toBrandProductOptionUpdate() // ← No updateMask, mimics Shopify

        val updatedVariationMap = product.variationMap!!.copy(
            entries = listOf(
                ProductVariationMap.Entry(
                    name = "Color",
                    entryValues = listOf(
                        ProductVariationMap.Entry.Value(value_ = "Blue"),
                        ProductVariationMap.Entry.Value(value_ = "Red"),
                        ProductVariationMap.Entry.Value(value_ = "Green"),
                    ),
                ),
            ),
        )

        catalogsRPCServiceClient.UpdateProduct().executeBlocking(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    brandToken = brand.token.id,
                    token = product.token,
                    options = listOf(newOption),
                    variationMap = updatedVariationMap,
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::options)
                        .add(BrandProductUpdate::variationMap)
                        .build(),
                ),
                source = ProductCreationSource(
                    createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                ),
            ),
        )

        val updatedProduct = brandUser.allProducts.single()
        val createdOption = updatedProduct.options.first { it.displayName == "Green" }

        // New option should default to IMMEDIATE, not inherit PREORDER from product
        assertThat(createdOption.orderabilityType).isEqualTo(ProductOption.OrderabilityType.IMMEDIATE)
        assertThat(createdOption.expectedShipDate).isNull()
        assertThat(createdOption.expectedShipWindowDays).isNull()
        assertThat(createdOption.stopSellingAt).isNull()
    }

    private fun caseMeasurementsUpdateRequest(
        productToken: String?,
        optionToken: String?,
        caseMeasurements: Measurements,
    ): UpdateProductRequest {
        return UpdateProductRequest(
            product = BrandProductUpdate(
                brandToken = brand.token.id,
                token = productToken,
                options = listOf(
                    BrandProductOptionUpdate(
                        token = optionToken,
                        caseMeasurements = caseMeasurements,
                        updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                            .add(BrandProductOptionUpdate::caseMeasurements)
                            .build(),
                    ),
                ),
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::options)
                    .build(),
            ),
            source = ProductCreationSource(
                createdWith = Product.CreatedWith.FULFILLED_BY_FAIRE,
            ),
        )
    }

    private fun buildOptionDeletionRequest(
        brandToken: String,
        productToken: String,
        optionToken: String,
    ): UpdateProductRequest {
        return UpdateProductRequest(
            product = BrandProductUpdate(
                brandToken = brandToken,
                token = productToken,
                options = listOf(
                    BrandProductOptionUpdate(
                        token = optionToken,
                        lifecycleState = Product.LifecycleState.SOFT_DELETED,
                        updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                            .add(BrandProductOptionUpdate::lifecycleState)
                            .build(),
                    ),
                ),
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::options)
                    .build(),
            ),
            source = ProductCreationSource(
                createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
            ),
        )
    }

    private fun createProductForProductOptionCreationTests(): Product {
        return productBuilderProvider.get()
            .setProductOptions(
                listOf(
                    ProductOption(
                        lifecycleState = PUBLISHED,
                        variations = listOf(ProductVariation("Size", "S")),
                        name = "Small Option",
                    ),
                    ProductOption(
                        lifecycleState = PUBLISHED,
                        variations = listOf(ProductVariation("Size", "M")),
                        name = "Medium Option",
                    ),
                ),
            )
            .setLifecycleState(PUBLISHED)
            .build(brand)
    }
}
