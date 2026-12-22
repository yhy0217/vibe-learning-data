package com.faire.layout.persistence

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.persistence.Transactor
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.State
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductsQueriesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: Clock

    private lateinit var brand: BrandEvent
    private lateinit var apparelTaxonomyTypeToken: Token<TAXONOMY_TYPE>

    @BeforeEach
    fun setUp() {
        brand = testSetupHelper.createBrand()
        // Create apparel taxonomy type and store its token
        val apparelTaxonomyType = testSetupHelper.createTaxonomyType("apparel")
        apparelTaxonomyTypeToken = apparelTaxonomyType.token
    }

    private fun createProduct(
        expectedShipDate: DateTime?,
        expectedShipWindowDays: Int?,
        taxonomyType: String = "apparel",
        preorderable: Boolean = true,
        createdAt: DateTime? = null,
        brandToken: Token<BRAND>? = null,
        lifecycleState: LifecycleState = LifecycleState.PUBLISHED,
        state: State = State.FOR_SALE,
    ): ProductEvent {
        return testSetupHelper.createProductForBrand(
            brandToken = brandToken ?: brand.token,
            preorderable = preorderable,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = expectedShipWindowDays,
            taxonomyType = taxonomyType,
            createdAt = createdAt ?: clock.currentDateTime(),
            lifecycleState = lifecycleState,
            state = state,
        )
    }

    @Test
    fun `createActivePreorderableProductCriteria should apply correct base filters`() {
        val now = clock.currentDateTime()
        val startDate = now.plusDays(30)
        val endDate = now.plusDays(60)

        // Create products with different states to test base filtering

        // Should be included: PUBLISHED + FOR_SALE + preorderable
        val validProduct = createProduct(
            expectedShipDate = startDate.plusDays(5),
            expectedShipWindowDays = 20,
        )

        // Should NOT be included: DRAFT lifecycle state
        createProduct(
            expectedShipDate = startDate.plusDays(5),
            expectedShipWindowDays = 20,
            lifecycleState = LifecycleState.DRAFT,
            state = State.FOR_SALE,
        )

        // Should NOT be included: NOT_FOR_SALE state
        createProduct(
            expectedShipDate = startDate.plusDays(5),
            expectedShipWindowDays = 20,
            lifecycleState = LifecycleState.PUBLISHED,
            state = State.NOT_FOR_SALE,
        )

        // Should NOT be included: not preorderable
        createProduct(
            expectedShipDate = startDate.plusDays(5),
            expectedShipWindowDays = 20,
            preorderable = false,
        )

        transactor.callPrimary { session ->
            // Test both functions that use createActivePreorderableProductCriteria
            val seasonalResults = ProductsQueries.getPreorderableProductsForBrandBySeason(
                session = session,
                brandToken = brand.token,
                start = startDate,
                end = endDate,
                maxResults = 10,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken),
                excludeProductToken = null,
            )

            val dateCountResults = ProductsQueries.getPreorderDateCountsForBrand(
                session = session,
                brandToken = brand.token,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken),
                sinceDate = now.minusWeeks(6),
            )

            // Both functions should only return the valid product that meets all base criteria
            assertThat(seasonalResults).containsExactly(validProduct.token)
            assertThat(dateCountResults).hasSize(1)
            assertThat(dateCountResults.first().productCount).isEqualTo(1L)
        }
    }

    @Test
    fun `getPreorderableProductsForBrandBySeason should return products with ship dates in range`() {
        // Create products with different ship dates to test the date range filtering
        val now = clock.currentDateTime()
        val startDate = now.plusDays(30)
        val endDate = now.plusDays(60)

        // Product 1: Should be included (ship date + window start of range)
        val product1 = createProduct(
            expectedShipDate = startDate.minusDays(10),
            expectedShipWindowDays = 10,
        )

        // Product 2: Should be included (ship date + window middle of range)
        val product2 = createProduct(
            expectedShipDate = startDate.plusDays(5),
            expectedShipWindowDays = 10,
        )

        // Product 2: Should be included (ship date + window end of range)
        val product3 = createProduct(
            expectedShipDate = startDate.plusDays(10),
            expectedShipWindowDays = 20,
        )

        // Should NOT be included (ship date + window right before range)
        createProduct(
            expectedShipDate = startDate.minusDays(5),
            expectedShipWindowDays = 4,
        )

        // Should NOT be included (ship date + window right after range)
        createProduct(
            expectedShipDate = endDate.minusDays(5),
            expectedShipWindowDays = 6,
        )

        // Should NOT be included (not preorderable)
        createProduct(
            expectedShipDate = startDate.plusDays(10),
            expectedShipWindowDays = 15,
            preorderable = false,
        )

        // Should NOT be included (different taxonomy type)
        createProduct(
            expectedShipDate = startDate.plusDays(10),
            expectedShipWindowDays = 15,
            taxonomyType = "home",
        )

        transactor.callPrimary { session ->
            val results = ProductsQueries.getPreorderableProductsForBrandBySeason(
                session = session,
                brandToken = brand.token,
                start = startDate,
                end = endDate,
                maxResults = 10,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken),
                excludeProductToken = null,
            )

            val expectedProductTokens = setOf(product1.token, product2.token, product3.token)
            assertThat(results).containsExactlyInAnyOrderElementsOf(expectedProductTokens)
        }
    }

    @Test
    fun `getPreorderableProductsForBrandBySeason should respect excludeProductToken parameter`() {
        val now = clock.currentDateTime()
        val startDate = now.plusDays(30)
        val endDate = now.plusDays(60)

        val product1 = createProduct(
            expectedShipDate = startDate.plusDays(5),
            expectedShipWindowDays = 20,
        )

        val product2 = createProduct(
            expectedShipDate = startDate.plusDays(10),
            expectedShipWindowDays = 15,
        )

        transactor.callPrimary { session ->
            val results = ProductsQueries.getPreorderableProductsForBrandBySeason(
                session = session,
                brandToken = brand.token,
                start = startDate,
                end = endDate,
                maxResults = 10,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken),
                excludeProductToken = product1.token,
            )

            // Should only include product2, excluding product1
            assertThat(results).containsExactly(product2.token)
        }
    }

    @Test
    fun `getPreorderableProductsForBrandBySeason should respect maxResults parameter`() {
        val now = clock.currentDateTime()
        val startDate = now.plusDays(30)
        val endDate = now.plusDays(60)

        // Create 5 products that should be included
        for (index in 1..5) {
            createProduct(
                expectedShipDate = startDate.plusDays(index * 5),
                expectedShipWindowDays = 15,
            )
        }

        transactor.callPrimary { session ->
            val results = ProductsQueries.getPreorderableProductsForBrandBySeason(
                session = session,
                brandToken = brand.token,
                start = startDate,
                end = endDate,
                maxResults = 3,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken),
                excludeProductToken = null,
            )

            // Should respect maxResults limit
            assertThat(results).hasSize(3)
        }
    }

    @Test
    fun `getPreorderableProductsForBrandBySeason should filter by taxonomy type`() {
        brand = testSetupHelper.createBrand()

        val now = clock.currentDateTime()
        val startDate = now.plusDays(30)
        val endDate = now.plusDays(60)

        // Apparel product - should be included
        val apparelProduct = createProduct(
            expectedShipDate = startDate.plusDays(5),
            expectedShipWindowDays = 20,
        )

        // Home product - should NOT be included
        createProduct(
            expectedShipDate = startDate.plusDays(10),
            expectedShipWindowDays = 15,
            taxonomyType = "home",
        )

        transactor.callPrimary { session ->
            val results = ProductsQueries.getPreorderableProductsForBrandBySeason(
                session = session,
                brandToken = brand.token,
                start = startDate,
                end = endDate,
                maxResults = 10,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken),
                excludeProductToken = null,
            )

            // Should only include apparel product
            assertThat(results).containsExactly(apparelProduct.token)
        }
    }

    @Test
    fun `getPreorderableProductsForBrandBySeason should only include preorderable products`() {
        val now = clock.currentDateTime()
        val startDate = now.plusDays(30)
        val endDate = now.plusDays(60)

        // Preorderable product - should be included
        val preorderProduct = createProduct(
            expectedShipDate = startDate.plusDays(5),
            expectedShipWindowDays = 20,
        )

        // Non-preorderable product - should NOT be included
        createProduct(
            expectedShipDate = startDate.plusDays(10),
            expectedShipWindowDays = 15,
            preorderable = false,
        )

        transactor.callPrimary { session ->
            val results = ProductsQueries.getPreorderableProductsForBrandBySeason(
                session = session,
                brandToken = brand.token,
                start = startDate,
                end = endDate,
                maxResults = 10,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken),
                excludeProductToken = null,
            )

            // Should only include preorderable product
            assertThat(results).containsExactly(preorderProduct.token)
        }
    }

    @Test
    fun `getPreorderableProductsForBrandBySeason should handle empty results`() {
        val now = clock.currentDateTime()
        val startDate = now.plusDays(30)
        val endDate = now.plusDays(60)

        // Create a product that doesn't match any criteria
        createProduct(
            expectedShipDate = startDate.plusDays(5),
            expectedShipWindowDays = 20,
            preorderable = false, // Not preorderable
        )

        transactor.callPrimary { session ->
            val results = ProductsQueries.getPreorderableProductsForBrandBySeason(
                session = session,
                brandToken = brand.token,
                start = startDate,
                end = endDate,
                maxResults = 10,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken),
                excludeProductToken = null,
            )

            // Should return empty list
            assertThat(results).isEmpty()
        }
    }

    @Test
    fun `getPreorderDateCountsForBrand should return empty list when no preorderable products exist`() {
        transactor.callPrimary { session ->
            val results = ProductsQueries.getPreorderDateCountsForBrand(
                session = session,
                brandToken = brand.token,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken),
                sinceDate = clock.currentDateTime().minusWeeks(6),
            )

            assertThat(results).isEmpty()
        }
    }

    @Test
    fun `getPreorderDateCountsForBrand should group products by ship date and window days`() {
        val now = clock.currentDateTime()
        val shipDate1 = now.plusDays(30)
        val shipDate2 = now.plusDays(60)

        // Create 3 products with same ship date and window
        repeat(3) {
            createProduct(
                expectedShipDate = shipDate1,
                expectedShipWindowDays = 15,
            )
        }

        // Create 2 products with different ship date but same window
        repeat(2) {
            createProduct(
                expectedShipDate = shipDate2,
                expectedShipWindowDays = 15,
            )
        }

        // Create 1 product with same ship date but different window
        createProduct(
            expectedShipDate = shipDate1,
            expectedShipWindowDays = 20,
        )

        transactor.callPrimary { session ->
            val results = ProductsQueries.getPreorderDateCountsForBrand(
                session = session,
                brandToken = brand.token,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken),
                sinceDate = now.minusWeeks(6),
            )

            // Should have 3 groups: (shipDate1, 15) with count 3, (shipDate2, 15) with count 2, (shipDate1, 20) with count 1
            assertThat(results).hasSize(3)

            val group1 = results.firstOrNull { it.expectedShipDate == shipDate1 && it.expectedShipWindowDays == 15 }
            val group2 = results.firstOrNull { it.expectedShipDate == shipDate2 && it.expectedShipWindowDays == 15 }
            val group3 = results.firstOrNull { it.expectedShipDate == shipDate1 && it.expectedShipWindowDays == 20 }

            assertThat(group1).isNotNull()
            assertThat(group1!!.productCount).isEqualTo(3L)

            assertThat(group2).isNotNull()
            assertThat(group2!!.productCount).isEqualTo(2L)

            assertThat(group3).isNotNull()
            assertThat(group3!!.productCount).isEqualTo(1L)
        }
    }

    @Test
    fun `getPreorderDateCountsForBrand should only include preorderable products`() {
        val now = clock.currentDateTime()
        val shipDate = now.plusDays(30)

        // Preorderable product - should be included
        createProduct(
            expectedShipDate = shipDate,
            expectedShipWindowDays = 15,
        )

        // Non-preorderable product - should NOT be included
        createProduct(
            expectedShipDate = shipDate,
            expectedShipWindowDays = 15,
            preorderable = false,
        )

        transactor.callPrimary { session ->
            val results = ProductsQueries.getPreorderDateCountsForBrand(
                session = session,
                brandToken = brand.token,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken),
                sinceDate = now.minusWeeks(6),
            )

            // Should only include the preorderable product
            assertThat(results).hasSize(1)
            assertThat(results.first().productCount).isEqualTo(1L)
        }
    }

    @Test
    fun `getPreorderDateCountsForBrand should filter by taxonomy type`() {
        val now = clock.currentDateTime()
        val shipDate = now.plusDays(30)

        // Apparel product - should be included
        createProduct(
            expectedShipDate = shipDate,
            expectedShipWindowDays = 15,
        )

        // Home product - should NOT be included
        createProduct(
            expectedShipDate = shipDate,
            expectedShipWindowDays = 15,
            taxonomyType = "home",
        )

        transactor.callPrimary { session ->
            val results = ProductsQueries.getPreorderDateCountsForBrand(
                session = session,
                brandToken = brand.token,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken),
                sinceDate = now.minusWeeks(6),
            )

            // Should only include apparel product
            assertThat(results).hasSize(1)
            assertThat(results.first().productCount).isEqualTo(1L)
        }
    }

    @Test
    fun `getPreorderDateCountsForBrand should filter by brand token`() {
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()

        val now = clock.currentDateTime()
        val shipDate = now.plusDays(30)

        // Product for brand1 - should be included
        createProduct(
            expectedShipDate = shipDate,
            expectedShipWindowDays = 15,
            brandToken = brand1.token,
        )

        // Product for brand2 - should NOT be included
        createProduct(
            expectedShipDate = shipDate,
            expectedShipWindowDays = 15,
            brandToken = brand2.token,
        )

        transactor.callPrimary { session ->
            val results = ProductsQueries.getPreorderDateCountsForBrand(
                session = session,
                brandToken = brand1.token,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken),
                sinceDate = now.minusWeeks(6),
            )

            // Should only include product from brand1
            assertThat(results).hasSize(1)
            assertThat(results.first().productCount).isEqualTo(1L)
        }
    }

    @Test
    fun `getPreorderDateCountsForBrand should filter by since date`() {
        val now = clock.currentDateTime()
        val shipDate = now.plusDays(30)
        val oldDate = now.minusWeeks(8) // Older than the 6-week lookback

        // Recent product - should be included
        createProduct(
            expectedShipDate = shipDate,
            expectedShipWindowDays = 15,
        )

        // Old product - should NOT be included
        createProduct(
            expectedShipDate = shipDate,
            expectedShipWindowDays = 15,
            createdAt = oldDate,
        )

        transactor.callPrimary { session ->
            val results = ProductsQueries.getPreorderDateCountsForBrand(
                session = session,
                brandToken = brand.token,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken),
                sinceDate = now.minusWeeks(6),
            )

            // Should only include recent product
            assertThat(results).hasSize(1)
            assertThat(results.first().productCount).isEqualTo(1L)
        }
    }

    @Test
    fun `getPreorderDateCountsForBrand should exclude products without ship date`() {
        val now = clock.currentDateTime()
        val shipDate = now.plusDays(30)

        // Product with ship date - should be included
        createProduct(
            expectedShipDate = shipDate,
            expectedShipWindowDays = 15,
        )

        // Product without ship date - should NOT be included
        createProduct(
            expectedShipDate = null,
            expectedShipWindowDays = 15,
        )

        transactor.callPrimary { session ->
            val results = ProductsQueries.getPreorderDateCountsForBrand(
                session = session,
                brandToken = brand.token,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken),
                sinceDate = now.minusWeeks(6),
            )

            // Should only include product with ship date
            assertThat(results).hasSize(1)
            assertThat(results.first().productCount).isEqualTo(1L)
        }
    }

    @Test
    fun `getPreorderDateCountsForBrand should exclude products without ship window days`() {
        val now = clock.currentDateTime()
        val shipDate = now.plusDays(30)

        // Product with ship window days - should be included
        createProduct(
            expectedShipDate = shipDate,
            expectedShipWindowDays = 15,
        )

        // Product without ship window days - should NOT be included
        createProduct(
            expectedShipDate = shipDate,
            expectedShipWindowDays = null,
        )

        transactor.callPrimary { session ->
            val results = ProductsQueries.getPreorderDateCountsForBrand(
                session = session,
                brandToken = brand.token,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken),
                sinceDate = now.minusWeeks(6),
            )

            // Should only include product with ship window days
            assertThat(results).hasSize(1)
            assertThat(results.first().productCount).isEqualTo(1L)
        }
    }

    @Test
    fun `getPreorderDateCountsForBrand should handle multiple taxonomy types`() {
        val homeTaxonomyType = testSetupHelper.createTaxonomyType("home")

        val now = clock.currentDateTime()
        val shipDate = now.plusDays(30)

        // Apparel product - should be included
        createProduct(
            expectedShipDate = shipDate,
            expectedShipWindowDays = 15,
        )

        // Home product - should be included
        createProduct(
            expectedShipDate = shipDate,
            expectedShipWindowDays = 15,
            taxonomyType = "home",
        )

        // Different taxonomy product - should NOT be included
        createProduct(
            expectedShipDate = shipDate,
            expectedShipWindowDays = 15,
            taxonomyType = "jewelry",
        )

        transactor.callPrimary { session ->
            val results = ProductsQueries.getPreorderDateCountsForBrand(
                session = session,
                brandToken = brand.token,
                apparelTaxonomyTypeTokens = setOf(apparelTaxonomyTypeToken, homeTaxonomyType.token),
                sinceDate = now.minusWeeks(6),
            )

            // Should include both apparel and home products
            assertThat(results).hasSize(1) // Same ship date and window, so grouped together
            assertThat(results.first().productCount).isEqualTo(2L)
        }
    }

    @Test
    fun `getPreorderDateCountsForBrand should handle chunking of large taxonomy type sets`() {
        val now = clock.currentDateTime()
        val shipDate = now.plusDays(30)

        // Create a few taxonomy types to test chunking
        val taxonomyTypes = (1..5).map { index ->
            testSetupHelper.createTaxonomyType("apparel_$index")
        }

        // Create products for each taxonomy type
        for (taxonomyType in taxonomyTypes) {
            createProduct(
                expectedShipDate = shipDate,
                expectedShipWindowDays = 15,
                taxonomyType = taxonomyType.name,
            )
        }

        transactor.callPrimary { session ->
            val results = ProductsQueries.getPreorderDateCountsForBrand(
                session = session,
                brandToken = brand.token,
                apparelTaxonomyTypeTokens = taxonomyTypes.mapToSet { it.token },
                sinceDate = now.minusWeeks(6),
            )

            // Should include all products (chunked into groups of 100)
            assertThat(results).hasSize(1) // Same ship date and window, so grouped together
            assertThat(results.first().productCount).isEqualTo(5L)
        }
    }
}
