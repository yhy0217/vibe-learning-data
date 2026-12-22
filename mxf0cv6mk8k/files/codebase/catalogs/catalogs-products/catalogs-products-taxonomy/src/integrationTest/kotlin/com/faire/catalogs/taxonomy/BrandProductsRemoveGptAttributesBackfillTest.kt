package com.faire.catalogs.taxonomy

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.taxonomy.backfill.BrandProductsRemoveGptAttributesBackfill
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductAttributeValueSource.ADMIN_DELETE_TAG
import com.faire.proto.data.ProductAttributeValueSource.ADMIN_TAG
import com.faire.proto.data.ProductAttributeValueSource.BRAND_TAG
import com.faire.proto.data.ProductAttributeValueSource.GPT_TAG
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.UserRole
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXONOMY)
@MiskTest(startService = true)
internal class BrandProductsRemoveGptAttributesBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var productTaxonomyAttributeTestUtils: ProductTaxonomyAttributeTestUtils

    private lateinit var product: Product
    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var roastAttributeAndValues: Pair<TaxonomyAttribute, List<TaxonomyAttributeValue>>
    private lateinit var ingredientsAttributeAndValues: Pair<TaxonomyAttribute, List<TaxonomyAttributeValue>>
    private lateinit var existingGptAttributeValueTokens: List<String>

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        val adminUser = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))
        val taxonomyType = adminUser.createTaxonomyType("Coffee")
        val linkedAttributeAndValues = adminUser.createAttributesAndLinkToCategory(
            attributeNameToValueSet = mapOf(
                "Roast" to listOf("Light", "Medium", "Dark"),
                "Ingredients" to listOf("Milk", "Sugar", "Caffeine"),
            ),
            taxonomyTypeTokens = listOf(taxonomyType.token!!),
        )
        roastAttributeAndValues = linkedAttributeAndValues.entries.first { it.key.name == "Roast" }
            .toPair()
        ingredientsAttributeAndValues = linkedAttributeAndValues.entries.first { it.key.name == "Ingredients" }
            .toPair()

        // Create a product and add some brand provided attributes
        product = productBuilderProvider.get().build(brand)
        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(
            product = product,
            attributeValues = listOf(
                roastAttributeAndValues.second.first { it.value_ == "Light" },
                ingredientsAttributeAndValues.second.first { it.value_ == "Milk" },
                ingredientsAttributeAndValues.second.first { it.value_ == "Sugar" },
            ),
        )
        productTaxonomyAttributeTestUtils.addGptAttributeValuesToProduct(
            product = product,
            attributeValues = listOf(
                roastAttributeAndValues.second.first { it.value_ == "Medium" },
                ingredientsAttributeAndValues.second.first { it.value_ == "Caffeine" },
            ),
        )

        existingGptAttributeValueTokens = productTaxonomyAttributeTestUtils.getGptAttributeValuesForProduct(product)
            .mapNotNull { it.token }
    }

    @Test
    @RunJobs
    @WithLogLevel(LogLevel.INFO)
    fun `should delete GPT provided attributes and keep brand provided attributes`() {
        backfila.runBackfill<BrandProductsRemoveGptAttributesBackfill, _>(
            dryRun = true,
            params = BrandProductsRemoveGptAttributesBackfill.Parameters(
                brandToken = brand.token,
            ),
        )
        assertGptAttributeValueTokensLogged(existingGptAttributeValueTokens)
        assertProductAttributes(
            expectedRoastValues = setOf("Light"),
            expectedIngredientsValues = setOf("Milk", "Sugar"),
            source = BRAND_TAG,
        )
        assertProductAttributes(
            expectedRoastValues = setOf("Medium"),
            expectedIngredientsValues = setOf("Caffeine"),
            source = GPT_TAG,
        )

        backfila.runBackfill<BrandProductsRemoveGptAttributesBackfill, _>(
            dryRun = false,
            params = BrandProductsRemoveGptAttributesBackfill.Parameters(
                brandToken = brand.token,
            ),
        )
        assertGptAttributeValueTokensLogged(existingGptAttributeValueTokens)

        assertProductAttributes(
            expectedRoastValues = setOf("Light"),
            expectedIngredientsValues = setOf("Milk", "Sugar"),
            source = BRAND_TAG,
        )
        assertProductAttributes(
            expectedRoastValues = setOf(),
            expectedIngredientsValues = setOf(),
            source = GPT_TAG,
        )
    }

    @Test
    @RunJobs
    @WithLogLevel(LogLevel.INFO)
    fun `should delete GPT provided attributes and keep admin provided attributes`() {
        val darkRoastValue = roastAttributeAndValues.second.first { it.value_ == "Dark" }
        productTaxonomyAttributeTestUtils.addAdminAttributeValuesToProduct(
            product = product,
            attributeValues = listOf(darkRoastValue),
        )
        assertProductAttributes(
            expectedRoastValues = setOf("Light"),
            expectedIngredientsValues = setOf("Milk", "Sugar"),
            source = BRAND_TAG,
        )
        assertProductAttributes(
            expectedRoastValues = setOf("Medium"),
            expectedIngredientsValues = setOf("Caffeine"),
            source = GPT_TAG,
        )
        assertProductAttributes(
            expectedRoastValues = setOf("Dark"),
            expectedIngredientsValues = setOf(),
            source = ADMIN_TAG,
        )

        backfila.runBackfill<BrandProductsRemoveGptAttributesBackfill, _>(
            dryRun = false,
            params = BrandProductsRemoveGptAttributesBackfill.Parameters(
                brandToken = brand.token,
            ),
        )
        assertGptAttributeValueTokensLogged(existingGptAttributeValueTokens)

        assertProductAttributes(
            expectedRoastValues = setOf("Light"),
            expectedIngredientsValues = setOf("Milk", "Sugar"),
            source = BRAND_TAG,
        )
        assertProductAttributes(
            expectedRoastValues = setOf(),
            expectedIngredientsValues = setOf(),
            source = GPT_TAG,
        )
        assertProductAttributes(
            expectedRoastValues = setOf("Dark"),
            expectedIngredientsValues = setOf(),
            source = ADMIN_TAG,
        )
    }

    @Test
    @RunJobs
    fun `should not delete attributes for deleted products`() {
        assertProductAttributes(
            expectedRoastValues = setOf("Light"),
            expectedIngredientsValues = setOf("Milk", "Sugar"),
            source = BRAND_TAG,
        )
        assertProductAttributes(
            expectedRoastValues = setOf("Medium"),
            expectedIngredientsValues = setOf("Caffeine"),
            source = GPT_TAG,
        )
        brandUser.deleteProduct(product.token!!)

        backfila.runBackfill<BrandProductsRemoveGptAttributesBackfill, _>(
            dryRun = false,
            params = BrandProductsRemoveGptAttributesBackfill.Parameters(
                brandToken = brand.token,
            ),
        )
        assertThat(TestInfoAppender.removeMessagesContaining("Removing GPT attributes from product")).isFalse()

        assertProductAttributes(
            expectedRoastValues = setOf("Light"),
            expectedIngredientsValues = setOf("Milk", "Sugar"),
            source = BRAND_TAG,
        )
        assertProductAttributes(
            expectedRoastValues = setOf("Medium"),
            expectedIngredientsValues = setOf("Caffeine"),
            source = GPT_TAG,
        )
    }

    private fun assertProductAttributes(
        expectedRoastValues: Set<String>,
        expectedIngredientsValues: Set<String>,
        source: ProductAttributeValueSource,
    ) {
        val attributeValues = when (source) {
            ADMIN_TAG -> productTaxonomyAttributeTestUtils.getAdminAttributeValuesForProduct(product)
            BRAND_TAG -> productTaxonomyAttributeTestUtils.getBrandAttributeValuesForProduct(product)
            GPT_TAG -> productTaxonomyAttributeTestUtils.getGptAttributeValuesForProduct(product)
            ADMIN_DELETE_TAG -> productTaxonomyAttributeTestUtils.getAdminExcludedAttributeValuesForProduct(product)
            else -> throw IllegalArgumentException("Unsupported source: $source")
        }
        val roastValues = attributeValues
            .filter { it.taxonomyAttributeToken == roastAttributeAndValues.first.token }
            .mapToSet { it.value_ }
        assertThat(roastValues).containsExactlyInAnyOrderElementsOf(expectedRoastValues)
        val ingredientsValues = attributeValues
            .filter { it.taxonomyAttributeToken == ingredientsAttributeAndValues.first.token }
            .mapToSet { it.value_ }
        assertThat(ingredientsValues).containsExactlyInAnyOrderElementsOf(expectedIngredientsValues)
    }

    private fun assertGptAttributeValueTokensLogged(expectedGptAttributeValueTokens: List<String>) {
        TestInfoAppender.takeEntries()
            .firstOrNull { it.message.contains("Removing GPT attributes from product") }
            .apply {
                assertThat(this).isNotNull()
                assertThat(this!!.metadata).containsKey("attributeValueTokens")
                val attributeValueTokens = this.metadata["attributeValueTokens"] as String
                assertThat(attributeValueTokens.split(",")).containsExactlyInAnyOrderElementsOf(
                    expectedGptAttributeValueTokens,
                )
            }
    }
}
