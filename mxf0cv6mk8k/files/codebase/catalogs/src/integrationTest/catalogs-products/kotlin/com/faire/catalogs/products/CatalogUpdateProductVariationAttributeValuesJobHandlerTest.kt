package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.jobs.UpdateProductVariationAttributeValuesJob
import com.faire.catalogs.products.service.ProductVariationAttributeEditor
import com.faire.catalogs.taxonomy.createTaxonomyAttribute
import com.faire.catalogs.taxonomy.createTaxonomyAttributeValues
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.createTaxonomyTypeAttributeValue
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.products.taxonomy.updateTaxonomyAttribute
import com.faire.products.taxonomy.updateTaxonomyType
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductVariationMapTaxonomyAttributes
import com.faire.proto.data.ProductVariationValueTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttribute.SupportedTargets.PRODUCT_ONLY
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.UserRole
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogUpdateProductVariationAttributeValuesJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var variantAttributeEditor: ProductVariationAttributeEditor

    @Inject
    private lateinit var catalogTaxonomyTypeUtils: ReplicatedTaxonomyTypeTestUtils

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var adminUser: AdminUserTester
    private lateinit var colourAttribute: TaxonomyAttribute
    private lateinit var redAttributeValue: TaxonomyAttributeValue
    private lateinit var blueAttributeValue: TaxonomyAttributeValue
    private lateinit var greenAttributeValue: TaxonomyAttributeValue
    private lateinit var scentAttribute: TaxonomyAttribute

    @BeforeEach
    fun setup() {
        jobPublisher.runJobs(true)

        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        adminUser = adminUserTesterFactory.create(
            additionalRoles = listOf(
                UserRole.TAXONOMY_EDITOR,
            ),
        )

        val colourResult = adminUser.createTaxonomyAttributeValues(
            attributeName = "Colour",
            attributeValues = listOf(
                "Red",
                "Blue",
                "Green",
            ),
        )
        colourAttribute = colourResult.first
        redAttributeValue = colourResult.second[0]
        blueAttributeValue = colourResult.second[1]
        greenAttributeValue = colourResult.second[2]

        val scentResult = adminUser.createTaxonomyAttributeValues(
            attributeName = "Scent",
            attributeValues = listOf(
                "Lilac",
                "Daisy",
                "Rose",
            ),
        )
        scentAttribute = scentResult.first

        val foodDrinkC1 = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Food & Drink",
            pathIdentifier = "food_drink",
        )
        val pantryC2 = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Pantry",
            parentNodeToken = foodDrinkC1.token,
            pathIdentifier = "food_drink|pantry",
        )
        val bakingC3 = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Baking",
            parentNodeToken = pantryC2.token,
            pathIdentifier = "food_drink|pantry|baking",
        )
        val icingTaxonomyType = catalogTaxonomyTypeUtils.createTaxonomyTypeWithName("Icing")
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = icingTaxonomyType,
            treeNodeTokens = listOf(
                bakingC3.token,
            ),
        )
        for (attributeValue in colourResult.second) {
            serviceEventFixture.createTaxonomyTypeAttributeValue(
                version = 1L,
                taxonomyTypeToken = icingTaxonomyType,
                taxonomyAttributeToken = colourAttribute.token!!.toToken(),
                taxonomyAttributeValueToken = attributeValue.token!!.toToken(),
                deleted = false,
            )
        }
    }

    @Test
    fun `job tags product with no brand-specified tags`() {
        val product = productBuilderProvider.get()
            .setTaxonomyType("Icing")
            .addVariations("coLour", "RED", "blue", "PuRpLe")
            .build(brand)

        waitAndProcessJobs()

        assertThat(jobPublisher.publishedJobs(UpdateProductVariationAttributeValuesJob::class.java)).hasSize(1)

        val variationAttributes =
            variantAttributeEditor.getProductVariationAttributes(listOf(product.token!!.toToken()))
                .values
                .single()

        assertThat(variationAttributes).hasSize(1)
        with(variationAttributes.single()) {
            assertThat(productVariationName).isEqualTo("coLour")
            assertThat(taxonomyAttribute?.token).isEqualTo(colourAttribute.token!!)
            val values = variationValuesAndAttributeValues.map { entry ->
                entry.productVariationValue to entry.taxonomyAttributeValues.map { it.value_ }
            }
            assertThat(values).containsExactlyInAnyOrder(
                "RED" to listOf("Red"),
                "blue" to listOf("Blue"),
            )
        }
    }

    @Test
    fun `attribute deletion does not break job execution`() {
        // Initial state
        val product = productBuilderProvider.get()
            .setTaxonomyType("Icing")
            .addVariations("coLour", "RED", "blue", "PuRpLe")
            .build(brand)

        waitAndProcessJobs()

        assertThat(jobPublisher.publishedJobs(UpdateProductVariationAttributeValuesJob::class.java)).hasSize(1)

        // Delete attribute and update product
        serviceEventFixture.updateTaxonomyAttribute(colourAttribute.token!!.toToken()) { event ->
            event.copy(
                name = "Colour",
                deleted = true,
            )
        }

        brandUser.updateProduct(product)

        waitAndProcessJobs()

        assertThat(jobPublisher.publishedJobs(UpdateProductVariationAttributeValuesJob::class.java)).hasSize(2)

        val variationAttributes =
            variantAttributeEditor.getProductVariationAttributes(listOf(product.token!!.toToken()))
                .values
                .single()

        // Job deleted variation attribute from product
        assertThat(variationAttributes).isEmpty()
    }

    @Test
    @RunJobs
    fun `matching works in non-english languages`() {
        val frenchBrand = brandBuilderProvider.get()
            .setBasedIn(Country.FRA)
            .build()

        val product = productBuilderProvider.get()
            .setTaxonomyType("Icing")
            .addVariations(
                "fr:coLour",
                "fr:green",
                "fr:BLUE",
                "red", // Intentionally matches a translation in another language. Should not be matched
            )
            .build(frenchBrand)

        waitAndProcessJobs()

        assertThat(jobPublisher.publishedJobs(UpdateProductVariationAttributeValuesJob::class.java)).hasSize(1)

        val variationAttributes =
            variantAttributeEditor.getProductVariationAttributes(listOf(product.token!!.toToken()))
                .values
                .single()

        assertThat(variationAttributes).hasSize(1)
        with(variationAttributes.single()) {
            assertThat(productVariationName).isEqualTo("fr:coLour")
            assertThat(taxonomyAttribute?.token).isEqualTo(colourAttribute.token!!)
            val values = variationValuesAndAttributeValues.map { entry ->
                entry.productVariationValue to entry.taxonomyAttributeValues.map { it.value_ }
            }
            assertThat(values).containsExactlyInAnyOrder(
                // The untranslated variant values are french, but the untranslated attribute values are english
                "fr:green" to listOf("Green"),
                "fr:BLUE" to listOf("Blue"),
            )
        }
    }

    @Test
    @RunJobs
    fun `existing-mapping path resolves variant values using brand locale translations`() {
        // Regression for the batch translated-text fetch in mapVariantsToAttributes'
        // existingAttributeMappings branch. We pre-seed an existing variation-attribute mapping
        // for the French variant name "fr:coLour" (with only one of its values tagged), then
        // trigger another job via a noop update. The job's helper takes the
        // existingAttributeMappings branch for "fr:coLour" and must tag the untagged French
        // variant values ("fr:green", "fr:red") by matching them against the *French*
        // translation of the taxonomy values -- not the canonical English `value`, which they
        // would never equal case-insensitively.
        val frenchBrand = brandBuilderProvider.get()
            .setBasedIn(Country.FRA)
            .build()
        val frenchBrandUser = brandUserTesterFactory.signUp(frenchBrand)

        val product = productBuilderProvider.get()
            .setTaxonomyType("Icing")
            .addVariations("fr:coLour", "fr:green", "fr:BLUE", "fr:red")
            .build(frenchBrand)

        // Pre-seed: only "fr:BLUE" has a tag; "fr:green" and "fr:red" are intentionally untagged
        // so the job must compute their tags via the existingAttributeMappings branch.
        variantAttributeEditor.updateProductVariationAttributes(
            product.token!!.toToken(),
            listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "fr:coLour",
                    taxonomyAttribute = ProductTaxonomyAttribute(token = colourAttribute.token!!),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "fr:BLUE",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(token = blueAttributeValue.token!!),
                            ),
                        ),
                    ),
                ),
            ),
            expectedOptimisticLockVersion = null,
        )

        // Noop update to enqueue another job with a refreshed optimistic-lock version.
        frenchBrandUser.updateProduct(product)
        waitAndProcessJobs()

        val variationAttributes =
            variantAttributeEditor.getProductVariationAttributes(listOf(product.token!!.toToken()))
                .values
                .single()

        assertThat(variationAttributes).hasSize(1)
        with(variationAttributes.single()) {
            assertThat(productVariationName).isEqualTo("fr:coLour")
            assertThat(taxonomyAttribute?.token).isEqualTo(colourAttribute.token!!)
            val values = variationValuesAndAttributeValues.map { entry ->
                entry.productVariationValue to entry.taxonomyAttributeValues.map { it.value_ }
            }
            assertThat(values).containsExactlyInAnyOrder(
                "fr:BLUE" to listOf("Blue"), // preserved from the pre-seeded mapping
                "fr:green" to listOf("Green"), // tagged via existingAttributeMappings + French translation
                "fr:red" to listOf("Red"), // tagged via existingAttributeMappings + French translation
            )
        }
    }

    @Test
    fun `job does not clobber variants with non-default attribute tags`() {
        val product = productBuilderProvider.get()
            .setTaxonomyType("Icing")
            .addVariations("coLour", "RED", "blue", "Green", "PuRpLe")
            .build(brand)

        variantAttributeEditor.updateProductVariationAttributes(
            product.token!!.toToken(),
            listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "coLour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = colourAttribute.token!!,
                    ),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "RED",
                            taxonomyAttributeValues = listOf(
                                /**
                                 * The brand has specified multiple tags, so it doesn't get replaced with the default red
                                 * tag
                                 */
                                ProductTaxonomyAttributeValue(
                                    token = redAttributeValue.token!!,
                                ),
                                ProductTaxonomyAttributeValue(
                                    token = blueAttributeValue.token!!,
                                ),
                            ),
                        ),
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "blue",
                            taxonomyAttributeValues = listOf(
                                /**
                                 * The brand has specified a non-default mapping, so it shouldn't be replaced with the
                                 * default blue tag
                                 */
                                ProductTaxonomyAttributeValue(
                                    greenAttributeValue.token!!,
                                ),
                            ),
                        ),
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "PuRpLe",
                            taxonomyAttributeValues = listOf(
                                /**
                                 * The brand has specified a mapping, and this doesn't get deleted even though there isn't
                                 * a default mapping
                                 */
                                ProductTaxonomyAttributeValue(
                                    blueAttributeValue.token!!,
                                ),
                            ),
                        ),
                        // Nothing is specified for green, so it should get the default mapping
                    ),
                ),
            ),
            expectedOptimisticLockVersion = null,
        )

        // Noop update to generate another job with the updated optimistic lock version
        brandUser.updateProduct(product)

        waitAndProcessJobs()

        val variationAttributes =
            variantAttributeEditor.getProductVariationAttributes(listOf(product.token!!.toToken()))
                .values
                .single()

        assertThat(variationAttributes).hasSize(1)
        with(variationAttributes.single()) {
            assertThat(productVariationName).isEqualTo("coLour")
            assertThat(taxonomyAttribute?.token).isEqualTo(colourAttribute.token!!)
            val values = variationValuesAndAttributeValues.map { entry ->
                entry.productVariationValue to entry.taxonomyAttributeValues.map { it.value_ }
            }
            assertThat(values).usingRecursiveComparison().ignoringCollectionOrder().isEqualTo(
                listOf(
                    "RED" to listOf("Red", "Blue"),
                    "blue" to listOf("Green"),
                    "PuRpLe" to listOf("Blue"),
                    "Green" to listOf("Green"),
                ),
            )
        }
    }

    @Test
    fun `job can tag variants even if no variant values match`() {
        val product = productBuilderProvider.get()
            .setTaxonomyType("Icing")
            .addVariations("coLour", "Lilac", "Taupe", "Lime", "Obsidian")
            .build(brand)

        waitAndProcessJobs()

        assertThat(jobPublisher.publishedJobs(UpdateProductVariationAttributeValuesJob::class.java)).hasSize(1)

        val variationAttributes =
            variantAttributeEditor.getProductVariationAttributes(listOf(product.token!!.toToken()))
                .values
                .single()

        assertThat(variationAttributes).hasSize(1)
        with(variationAttributes.single()) {
            assertThat(productVariationName).isEqualTo("coLour")
            assertThat(taxonomyAttribute?.token).isEqualTo(colourAttribute.token!!)
            assertThat(variationValuesAndAttributeValues).isEmpty()
        }
    }

    @Test
    fun `job uses existing attribute mappings instead of the matching attribute`() {
        /**
         * If an attribute gets renamed after a product has been created, the existing mapping should continue to be used
         * even if a new attribute with the old name gets created.
         */
        val product = productBuilderProvider.get()
            .setTaxonomyType("Icing")
            .addVariations("Scent", "Lilac", "Red", "Daisy")
            .build(brand)

        variantAttributeEditor.updateProductVariationAttributes(
            product.token!!.toToken(),
            listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "Scent",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = colourAttribute.token!!,
                    ),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "Lilac",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = blueAttributeValue.token!!,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
            expectedOptimisticLockVersion = null,
        )

        val variationAttributes =
            variantAttributeEditor.getProductVariationAttributes(listOf(product.token!!.toToken()))
                .values
                .single()

        assertThat(variationAttributes).hasSize(1)
        with(variationAttributes.single()) {
            assertThat(productVariationName).isEqualTo("Scent")
            assertThat(taxonomyAttribute?.token).isEqualTo(colourAttribute.token!!)
            val values = variationValuesAndAttributeValues.map { entry ->
                entry.productVariationValue to entry.taxonomyAttributeValues.map { it.value_ }
            }
            assertThat(values).containsExactlyInAnyOrder(
                "Lilac" to listOf("Blue"),
            )
        }

        // Noop update to generate another job with the updated optimistic lock version
        brandUser.updateProduct(product)

        waitAndProcessJobs()

        val updatedVariationAttributes = variantAttributeEditor.getProductVariationAttributes(
            listOf(product.token!!.toToken()),
        )
            .values
            .single()

        assertThat(updatedVariationAttributes).hasSize(1)
        with(updatedVariationAttributes.single()) {
            assertThat(productVariationName).isEqualTo("Scent")
            assertThat(taxonomyAttribute?.token).isEqualTo(colourAttribute.token!!)
            val values = variationValuesAndAttributeValues.map { entry ->
                entry.productVariationValue to entry.taxonomyAttributeValues.map { it.value_ }
            }
            assertThat(values).containsExactlyInAnyOrder(
                "Lilac" to listOf("Blue"),
                "Red" to listOf("Red"),
            )
        }
    }

    @Test
    fun `job does not run if brand updates products before it can`() {
        val product = productBuilderProvider.get()
            .setTaxonomyType("Icing")
            .addVariations("Colour", "Red")
            .build(brand)

        // Update the optimistic lock version on the table, invalidating the job
        variantAttributeEditor.updateProductVariationAttributes(
            product.token!!.toToken(),
            listOf(),
            expectedOptimisticLockVersion = null,
        )

        waitAndProcessJobs()

        val variationAttributes =
            variantAttributeEditor.getProductVariationAttributes(listOf(product.token!!.toToken()))
                .values
                .single()

        // No variant attributes are created because the brand explicitly specified none
        assertThat(variationAttributes).isEmpty()
    }

    @Test
    fun `job does not try to match PRODUCT_ONLY attributes to variations`() {
        val materialAttribute = adminUser.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.TEXT,
            displayOnProductPage = true,
            displayAsPill = false,
            isFilterable = false,
            valueUpperLimit = 100L,
            supportedTargets = PRODUCT_ONLY,
        ).attribute!!

        val joggersToken = catalogTaxonomyTypeUtils.createTaxonomyTypeWithName("Joggers - Men's")
        serviceEventFixture.createTaxonomyTypeAttributeValue(
            version = 1L,
            taxonomyTypeToken = joggersToken,
            taxonomyAttributeToken = materialAttribute.token!!.toToken(),
            deleted = false,
        )

        val product = productBuilderProvider.get()
            .setTaxonomyType("Joggers - Men's")
            .addVariations("Material", "100% Cotton")
            .build(brand)

        waitAndProcessJobs()

        assertThat(jobPublisher.publishedJobsCount(UpdateProductVariationAttributeValuesJob::class.java)).isEqualTo(1)

        val variationAttributes =
            variantAttributeEditor.getProductVariationAttributes(listOf(product.token!!.toToken()))
                .values
                .single()

        assertThat(variationAttributes).isEmpty()
    }

    @Test
    @RunJobs
    fun `job does not tag variants when the taxonomy type is soft-deleted`() {
        val product = productBuilderProvider.get()
            .setTaxonomyType("Icing")
            .addVariations("coLour", "RED", "blue")
            .build(brand)

        val icingTaxonomyType = catalogTaxonomyTypeUtils.createTaxonomyTypeWithName("Icing")
        serviceEventFixture.updateTaxonomyType(icingTaxonomyType) { event -> event.copy(deleted = true) }

        waitAndProcessJobs()

        val variationAttributes =
            variantAttributeEditor.getProductVariationAttributes(listOf(product.token!!.toToken()))
                .values
                .single()

        assertThat(variationAttributes).isEmpty()
    }

    private fun waitAndProcessJobs() {
        clock.advance(Duration.ofMinutes(20))
        jobPublisher.processDelayedJobs()
    }
}
