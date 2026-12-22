package com.faire.catalogs.category

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.category.task.UpdateBrandCategoriesJobsTask
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeBrand
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeBrandQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTimeConstants
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PILLOW_PATH_IDENTIFIER = "home_decor|bedding|pillow"
private const val MILLIS_PER_DAY = DateTimeConstants.MILLIS_PER_DAY.toLong()

@MiskTest(startService = true)
@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
internal class UpdateBrandCategoriesJobsTaskTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var categoryTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var task: UpdateBrandCategoriesJobsTask

    private lateinit var categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>

    @BeforeEach
    fun setUp() {
        serviceEventFixture.reset()

        val categoryTreeNode = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Pillow",
            pathIdentifier = PILLOW_PATH_IDENTIFIER,
        )
        categoryTreeNodeToken = categoryTreeNode.token
        val taxonomyTypeToken = categoryTestUtils.createTaxonomyTypeWithName("Pillow")
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = taxonomyTypeToken,
            treeNodeTokens = listOf(categoryTreeNodeToken),
        )
    }

    @Test
    @RunJobs
    fun `writes categories for active brands`() {
        val brand = buildBrandWithPillowProduct()

        task.doWork()

        assertThat(findRows(brand.token)).hasSize(1)
    }

    @Test
    @RunJobs
    fun `on the weekly day deletes the category rows of inactive brands`() {
        val inactiveBrand = buildBrandWithPillowProduct(active = false)
        createExistingRow(inactiveBrand.token, estimatedProductCount = 99L)
        advanceClockToDayOfWeek(DateTimeConstants.SUNDAY)

        task.doWork()

        assertThat(findRows(inactiveBrand.token))
            .singleElement()
            .satisfies { row -> assertThat(row.deleted).isTrue() }
    }

    @Test
    @RunJobs
    fun `on other days only updates the category rows of active brands`() {
        val activeBrand = buildBrandWithPillowProduct()
        val inactiveBrand = buildBrandWithPillowProduct(active = false)
        createExistingRow(activeBrand.token, estimatedProductCount = 99L)
        createExistingRow(inactiveBrand.token, estimatedProductCount = 99L)
        advanceClockToDayOfWeek(DateTimeConstants.MONDAY)

        task.doWork()

        assertThat(findRows(activeBrand.token))
            .singleElement()
            .satisfies { row -> assertThat(row.estimatedProductCount).isEqualTo(1L) }
        assertThat(findRows(inactiveBrand.token))
            .singleElement()
            .satisfies { row ->
                assertThat(row.estimatedProductCount).isEqualTo(99L)
                assertThat(row.deleted).isFalse()
            }
    }

    private fun createExistingRow(brandToken: Token<BRAND>, estimatedProductCount: Long) {
        transactor.callPrimary { session ->
            session.save(DbCatalogCategoryTreeNodeBrand.create(brandToken, categoryTreeNodeToken, estimatedProductCount))
        }
    }

    private fun advanceClockToDayOfWeek(dayOfWeek: Int) {
        val today = clock.currentDateTime().withZone(DateTimeZone.UTC).dayOfWeek
        val daysToAdvance = (dayOfWeek - today + DateTimeConstants.DAYS_PER_WEEK) % DateTimeConstants.DAYS_PER_WEEK
        clock.advance(daysToAdvance * MILLIS_PER_DAY)
    }

    private fun buildBrandWithPillowProduct(active: Boolean = true): BrandEvent {
        val brand = brandBuilderProvider.get().setActive(active).build()
        productBuilderProvider.get().setTaxonomyType("Pillow").build(brand)
        return brand
    }

    private fun findRows(brandToken: Token<BRAND>) = transactor.callReplicaReadOnly { session ->
        CategoryTreeNodeBrandQueries.findAllByBrandToken(session, brandToken)
    }
}
