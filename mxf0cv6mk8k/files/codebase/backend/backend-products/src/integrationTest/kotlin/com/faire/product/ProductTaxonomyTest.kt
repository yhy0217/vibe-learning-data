package com.faire.product

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.client.createProduct
import com.faire.category.CategoryTestUtils
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.orders.submitOrder
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.UserRole.TAXONOMY_EDITOR
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.TaxonomyCoreSettings
import com.faire.taxonomy.TaxonomyTypeTestUtils
import com.faire.taxonomy.createTaxonomyAttributeValues
import com.faire.taxonomy.getTaxonomyTypes
import com.faire.taxonomy.updateAttributeAndValueToTaxonomyTypeMappings
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByModule
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private val COLOR_VALUES = listOf("red", "blue")
private val SIZE_VALUES = listOf("small", "medium", "large")

@TagProductArea(ProductArea.TAXONOMY)
@ShareInjectorByModule(moduleName = "ProductIntegrationTestModules")
internal class ProductTaxonomyTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsServiceClient: CatalogsServiceClient

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var taxonomyTypeTestUtils: TaxonomyTypeTestUtils

    @Inject
    private lateinit var categoryTestUtils: CategoryTestUtils

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brand: Brand
    private lateinit var adminUser: AdminUserTester

    @Before
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand.token!!)
        taxonomyTypeTestUtils.createTaxonomiesForTest()
        adminUser = adminUserTesterFactory.create(additionalRoles = listOf(TAXONOMY_EDITOR))
    }

    @Test
    @RunJobs
    fun `test 2 variation entries`() {
        val productToCreate = buildColourSizeProduct()

        val product = createProduct(productToCreate)
        assertThat(product.variationMap!!.entries).hasSize(2)
        with(product.variationMap!!.entries.single { it.name == "colour" }) {
            assertThat(entryValues).extracting<String> { it.value_ }.containsExactly("red", "blue")
            assertThat(type).isEqualTo(ProductVariationType.COLOR)
        }
        with(product.variationMap!!.entries.single { it.name == "size" }) {
            assertThat(entryValues).extracting<String> { it.value_ }.containsExactly("small", "medium", "large")
            assertThat(type).isEqualTo(ProductVariationType.SIZE)
        }

        // They come through on order items as well.
        val orderItem = retailerUserTesterFactory.signUp().submitOrder(product to product.options.first())
            .getOrder().items.single()
        assertThat(orderItem.variations).containsExactlyInAnyOrder(
            ProductVariation("size", "large", ProductVariationType.SIZE),
            ProductVariation("colour", "red", ProductVariationType.COLOR),
        )
    }

    @Test
    fun `attribute based variants are supported when the setting is rolled out`() {
        settingsMutator.writeSingleValue(
            TaxonomyCoreSettings.ATTRIBUTES_AS_VARIANT_ORDERING,
            listOf(
                "ta-size",
                "ta-color",
                "ta-invalid", // invalid slugs are ignored
            ),
        )

        val (sizeAttribute, sizeAttributeValues) = adminUser.createTaxonomyAttributeValues(
            "Size",
            listOf(
                "S",
                "M",
                "L",
            ),
            supportedTargets = TaxonomyAttribute.SupportedTargets.PRODUCT_OR_PRODUCT_VARIATION,
            productVariationType = ProductVariationType.SIZE,
        )

        // Attributes not in the setting are ordered last in alphabetic order
        val (flavourAttribute, _) = adminUser.createTaxonomyAttributeValues(
            "Flavour",
            listOf(
                "Sweet",
                "Sour",
                "Umami",
            ),
            supportedTargets = TaxonomyAttribute.SupportedTargets.PRODUCT_VARIANT_ONLY,
            productVariationType = ProductVariationType.CUSTOM,
        )

        val (accentAttribute, _) = adminUser.createTaxonomyAttributeValues(
            "Étuis porte-cartes",
            listOf(
                "Leather",
                "Plastic",
            ),
            supportedTargets = TaxonomyAttribute.SupportedTargets.PRODUCT_VARIANT_ONLY,
            productVariationType = ProductVariationType.CUSTOM,
        )

        val (dietAttribute, _) = adminUser.createTaxonomyAttributeValues(
            "Diet",
            listOf(
                "Halal",
                "Alcohol-free",
                "Low fat",
            ),
            supportedTargets = TaxonomyAttribute.SupportedTargets.PRODUCT_OR_PRODUCT_VARIATION,
            productVariationType = ProductVariationType.CUSTOM,
        )

        val (colorAttribute, _) = adminUser.createTaxonomyAttributeValues(
            "Color",
            listOf(
                "Red",
                "Green",
                "Blue",
            ),
            supportedTargets = TaxonomyAttribute.SupportedTargets.PRODUCT_VARIANT_ONLY,
            productVariationType = ProductVariationType.COLOR,
        )

        adminUser.createTaxonomyAttributeValues(
            "Made in",
            listOf(
                "Canada",
                "Outside Canada",
            ),
            supportedTargets = TaxonomyAttribute.SupportedTargets.PRODUCT_ONLY,
            productVariationType = null,
        )

        val response = brandUserTester.getDefaultProductVariations(taxonomyTypeToken = null)
        assertThat(response.defaultVariations!!.entries.map { it.name to it.type })
            .containsExactly(
                "Size" to ProductVariationType.SIZE,
                "Color" to ProductVariationType.COLOR,
                "Diet" to ProductVariationType.CUSTOM,
                "Étuis porte-cartes" to ProductVariationType.CUSTOM,
                "Flavour" to ProductVariationType.CUSTOM,
            )
        with(response.defaultVariations!!.entries.single { it.name == "Size" }) {
            assertThat(this.values).containsExactlyElementsOf(sizeAttributeValues.map { it.value_ })
        }

        val compressedResponse = response.defaultVariationMap!!.entries.map { entry ->
            Triple(entry.name, entry.attributeToken, entry.type)
        }
        assertThat(compressedResponse)
            .containsExactly(
                Triple("Size", sizeAttribute.token, ProductVariationType.SIZE),
                Triple("Color", colorAttribute.token, ProductVariationType.COLOR),
                Triple("Diet", dietAttribute.token, ProductVariationType.CUSTOM),
                Triple("Étuis porte-cartes", accentAttribute.token, ProductVariationType.CUSTOM),
                Triple("Flavour", flavourAttribute.token, ProductVariationType.CUSTOM),
            )

        with(response.defaultVariationMap!!.entries.single { it.name == "Size" }) {
            assertThat(this.entryValues.map { it.attributeValueToken to it.value_ })
                .containsExactlyElementsOf(sizeAttributeValues.map { it.token to it.value_ })
        }
    }

    @Test
    fun `category mappings are respected`() {
        categoryTestUtils.createCategoriesForTest()

        val sizeAttribute = adminUser.createTaxonomyAttributeValues(
            "Size",
            listOf(
                "S",
                "M",
                "L",
            ),
            supportedTargets = TaxonomyAttribute.SupportedTargets.PRODUCT_OR_PRODUCT_VARIATION,
            productVariationType = ProductVariationType.SIZE,
        )

        val colorAttribute = adminUser.createTaxonomyAttributeValues(
            "Color",
            listOf(
                "Red",
                "Green",
                "Blue",
            ),
            supportedTargets = TaxonomyAttribute.SupportedTargets.PRODUCT_VARIANT_ONLY,
            productVariationType = ProductVariationType.COLOR,
        )

        val bomberJacketType = adminUser.getTaxonomyTypes().types.single { it.name == "Bomber Jacket - Women's" }
        val joggersType = adminUser.getTaxonomyTypes().types.single { it.name == "Joggers - Men's" }
        for (value in sizeAttribute.second) {
            adminUser.updateAttributeAndValueToTaxonomyTypeMappings(
                taxonomyTypeTokens = listOf(bomberJacketType.token!!),
                attributeToken = sizeAttribute.first.token!!,
                attributeValueToken = value.token!!,
            )
        }
        for (value in colorAttribute.second) {
            adminUser.updateAttributeAndValueToTaxonomyTypeMappings(
                taxonomyTypeTokens = listOf(joggersType.token!!),
                attributeToken = colorAttribute.first.token!!,
                attributeValueToken = value.token!!,
            )
        }

        with(brandUserTester.getDefaultProductVariations(taxonomyTypeToken = bomberJacketType.token!!)) {
            assertThat(defaultVariationMap!!.entries.map { it.name to it.type })
                .containsExactly(
                    "Size" to ProductVariationType.SIZE,
                )
            assertThat(defaultVariationMap!!.entries.single().entryValues.map { it.value_ })
                .containsExactlyInAnyOrder("S", "M", "L")
        }

        with(brandUserTester.getDefaultProductVariations(taxonomyTypeToken = joggersType.token!!)) {
            assertThat(defaultVariationMap!!.entries.map { it.name to it.type })
                .containsExactly(
                    "Color" to ProductVariationType.COLOR,
                )
            assertThat(defaultVariationMap!!.entries.single().entryValues.map { it.value_ })
                .containsExactlyInAnyOrder("Red", "Green", "Blue")
        }
    }

    @Test
    fun `attribute value exclusions are respected`() {
        categoryTestUtils.createCategoriesForTest()

        val sizeAttribute = adminUser.createTaxonomyAttributeValues(
            "Size",
            listOf(
                "S",
                "M",
                "L",
            ),
            supportedTargets = TaxonomyAttribute.SupportedTargets.PRODUCT_OR_PRODUCT_VARIATION,
            productVariationType = ProductVariationType.SIZE,
        )

        val taxonomyType = adminUser.getTaxonomyTypes().types.single { it.name == "Bomber Jacket - Women's" }
        for (value in sizeAttribute.second.drop(1)) {
            adminUser.updateAttributeAndValueToTaxonomyTypeMappings(
                taxonomyTypeTokens = listOf(taxonomyType.token!!),
                attributeToken = sizeAttribute.first.token!!,
                attributeValueToken = value.token!!,
            )
        }

        val response = brandUserTester.getDefaultProductVariations(taxonomyTypeToken = taxonomyType.token!!)
        assertThat(response.defaultVariations!!.entries.map { it.name to it.type })
            .containsExactly(
                "Size" to ProductVariationType.SIZE,
            )
        assertThat(response.defaultVariationMap!!.entries.single().entryValues.map { it.value_ })
            .containsExactlyInAnyOrder("M", "L")
    }

    /**
     * Before the fix in PR#154095 when we create a product
     * with a variation map annotated with @RunJobs then call jobPublisher.processJobs(), a chain of jobs
     * BumpParentEntityVersionJob -> EntityChangedEventJob -> BumpParentEntityVersionJob
     * are published due to the parent version bumping mechanism and the 2nd BumpParentEntityVersionJob is added to
     * the `publishedJobs[BumpParentEntityVersionJob]` linked list in [TestJobPublisher] while the 1st one is being
     * looped through causing a `ConcurrentModificationException` to be thrown.
     *
     * This test is to assert that when we set up a test like this, the `ConcurrentModificationException` is not thrown.
     */
    @Test
    @RunJobs
    fun `does not throw ConcurrentModificationException when jobs are processed`() {
        val brand = brandBuilderProvider.get().build()

        productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                    ProductVariation("size", "L"),
                ),
            )
            .build(brand)

        jobPublisher.processJobs()
    }

    private fun createProduct(product: BrandProductUpdate): Product {
        return catalogsServiceClient.createProduct(product, ProductCreationSource.adminBulkUpload)
    }

    private fun buildColourSizeProduct(): BrandProductUpdate {
        return BrandProductUpdate(
            brandToken = brand.token,
            variationMap = ProductVariationMap(
                listOf(
                    ProductVariationMap.Entry(
                        name = "colour",
                        entryValues = COLOR_VALUES.map { ProductVariationMap.Entry.Value(value_ = it) },
                    ),
                    ProductVariationMap.Entry(
                        name = "size",
                        entryValues = SIZE_VALUES.map { ProductVariationMap.Entry.Value(value_ = it) },
                    ),
                ),
            ),
            name = "Test Product",
            images = listOf(Image(url = "https://example.com/metro1.jpg", type = Image.Type.HERO)),
            unitMultiplier = 5L,
            lifecycleState = PUBLISHED,
            taxonomyType = taxonomyTypeTestUtils.fakeTaxonomyType,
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
