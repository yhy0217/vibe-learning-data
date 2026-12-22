package com.faire.layout.actions

import com.faire.category.CategoryPathIdentifiers
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.FilterOption
import com.faire.proto.data.FilterSection
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Tests for getSDUIFilters brand support functionality.
 *
 * These tests verify that the getSDUIFilters endpoint returns brand filter sections instead of
 * product filter sections for non-product-based categories.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class GetLayoutV3ActionBrandFiltersTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `getSDUIFilters returns brand filter sections for a brand-based category`() {
        val categoryPathIdentifier = CategoryPathIdentifiers.NEW_BRANDS
        val filterSections = listOf(
            FilterSection(
                options = listOf(
                    FilterOption(
                        key = "location:can",
                        resultsCount = 5L,
                    ),
                    FilterOption(
                        key = "location:usa",
                        resultsCount = 3L,
                    ),
                ),
                fieldName = FilterSection.FieldName.LOCATION,
            ),
            FilterSection(
                options = listOf(
                    FilterOption(
                        key = "brand:test_brand_1",
                        resultsCount = 2L,
                    ),
                ),
                fieldName = FilterSection.FieldName.BRAND,
            ),
        )

        searchServiceClient.overrideBrandFilterSectionsForCatNav(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(),
            filterSections = filterSections,
        )

        val response = retailerUser.getSDUIFilters(
            pathIdentity = categoryPathIdentifier,
            filterKeys = listOf(),
        )

        with(response) {
            assertThat(filterSections).hasSize(2)
            assertThat(filterSections.single { it.fieldName == FilterSection.FieldName.LOCATION }.options).hasSize(2)
            assertThat(filterSections.single { it.fieldName == FilterSection.FieldName.BRAND }.options).hasSize(1)
            assertThat(totalResultsCount).isNull()
            assertThat(formattedTotalResultsCount).isNull()
        }
    }

    @Test
    fun `getSDUIFilters returns brand filter sections with applied filter keys`() {
        val categoryPathIdentifier = CategoryPathIdentifiers.NEW_BRANDS
        val locationFilterKey = "location:can"
        val filterSectionsWithLocationFilter = listOf(
            FilterSection(
                options = listOf(
                    FilterOption(
                        key = "location:usa",
                        resultsCount = 3L,
                    ),
                ),
                fieldName = FilterSection.FieldName.LOCATION,
            ),
        )

        searchServiceClient.overrideBrandFilterSectionsForCatNav(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(locationFilterKey),
            filterSections = filterSectionsWithLocationFilter,
        )

        val response = retailerUser.getSDUIFilters(
            pathIdentity = categoryPathIdentifier,
            filterKeys = listOf(locationFilterKey),
        )

        with(response) {
            assertThat(filterSections).hasSize(1)
            assertThat(filterSections.first().fieldName).isEqualTo(FilterSection.FieldName.LOCATION)
            assertThat(filterSections.first().options.first().key).isEqualTo("location:usa")
            assertThat(totalResultsCount).isNull()
            assertThat(formattedTotalResultsCount).isNull()
        }
    }

    @Test
    fun `getSDUIFilters returns brand filter sections with applied ships_from filter key`() {
        val categoryPathIdentifier = CategoryPathIdentifiers.NEW_BRANDS
        val shipsFromFilterKey = "ships_from:can"
        val filterSectionsWithLocationFilter = listOf(
            FilterSection(
                options = listOf(
                    FilterOption(
                        key = "ships_from:usa",
                        resultsCount = 3L,
                    ),
                ),
                fieldName = FilterSection.FieldName.SHIPS_FROM,
            ),
        )

        searchServiceClient.overrideBrandFilterSectionsForCatNav(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(shipsFromFilterKey),
            filterSections = filterSectionsWithLocationFilter,
        )

        val response = retailerUser.getSDUIFilters(
            pathIdentity = categoryPathIdentifier,
            filterKeys = listOf(shipsFromFilterKey),
        )

        with(response) {
            assertThat(filterSections).hasSize(1)
            assertThat(filterSections.first().fieldName).isEqualTo(FilterSection.FieldName.SHIPS_FROM)
            assertThat(filterSections.first().options.first().key).isEqualTo("ships_from:usa")
            assertThat(totalResultsCount).isNull()
            assertThat(formattedTotalResultsCount).isNull()
        }
    }

    @Test
    fun `getSDUIFilters returns empty filter sections when no brand filters available`() {
        val categoryPathIdentifier = CategoryPathIdentifiers.NEW_BRANDS

        searchServiceClient.overrideBrandFilterSectionsForCatNav(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(),
            filterSections = listOf(),
        )

        val response = retailerUser.getSDUIFilters(
            pathIdentity = categoryPathIdentifier,
            filterKeys = listOf(),
        )

        with(response) {
            assertThat(filterSections).isEmpty()
            assertThat(totalResultsCount).isNull()
            assertThat(formattedTotalResultsCount).isNull()
        }
    }

    @Test
    fun `getSDUIFilters returns brand filter sections for non-product-based category`() {
        val categoryPathIdentifier = CategoryPathIdentifiers.NEW_BRANDS
        val filterSections = listOf(
            FilterSection(
                options = listOf(
                    FilterOption(
                        key = "location:can",
                        resultsCount = 5L,
                    ),
                ),
                fieldName = FilterSection.FieldName.LOCATION,
            ),
        )

        searchServiceClient.overrideBrandFilterSectionsForCatNav(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(),
            filterSections = filterSections,
        )

        val response = retailerUser.getSDUIFilters(
            pathIdentity = categoryPathIdentifier,
            filterKeys = listOf(),
        )

        with(response) {
            assertThat(filterSections).hasSize(1)
            assertThat(filterSections.first().fieldName).isEqualTo(FilterSection.FieldName.LOCATION)
            assertThat(totalResultsCount).isNull()
            assertThat(formattedTotalResultsCount).isNull()
        }
    }

    @Test
    fun `getSDUIFilters returns product filter sections for product-based category`() {
        // Use a product-based category path
        val categoryPathIdentifier = "women|apparel|outerwear"
        val productFilterSections = listOf(
            FilterSection(
                options = listOf(
                    FilterOption(
                        key = "location:can",
                        resultsCount = 10L,
                    ),
                ),
                fieldName = FilterSection.FieldName.LOCATION,
            ),
        )

        searchServiceClient.overrideFilterSectionsForCategory(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(),
            filterSections = productFilterSections,
        )

        val response = retailerUser.getSDUIFilters(
            pathIdentity = categoryPathIdentifier,
            filterKeys = listOf(),
        )

        with(response) {
            // Should return product filter sections because category is product-based
            assertThat(filterSections).hasSize(1)
            assertThat(filterSections.first().options.first().resultsCount).isEqualTo(10L)
            assertThat(totalResultsCount).isNotNull()
            assertThat(formattedTotalResultsCount).isNotNull()
        }
    }
}
