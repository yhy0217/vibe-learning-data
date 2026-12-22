package com.faire.catalogs.category

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.category.jobs.UpdateBrandCategoriesJob
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeBrand
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeBrandQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.categories.CategoryTreeNodeBrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.products.taxonomy.updateCategoryTreeNode
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PILLOW_PATH_IDENTIFIER = "home_decor|bedding|pillow"

@MiskTest(startService = true)
@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
internal class UpdateBrandCategoriesJobHandlerTest {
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
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var handler: UpdateBrandCategoriesJobHandler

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
    fun `creates the brand's category row`() {
        val brand = buildBrandWithPillowProduct()

        handler.handle(UpdateBrandCategoriesJob(brand.token))

        assertThat(findRows(brand.token))
            .singleElement()
            .satisfies { row ->
                assertThat(row.categoryTreeNodeToken).isEqualTo(categoryTreeNodeToken)
                assertThat(row.estimatedProductCount).isEqualTo(1L)
                assertThat(row.deleted).isFalse()
            }
    }

    @Test
    fun `updates the count of an existing row`() {
        val brand = buildBrandWithPillowProduct()
        createExistingRow(brand.token, estimatedProductCount = 99L)

        handler.handle(UpdateBrandCategoriesJob(brand.token))

        assertThat(findRows(brand.token))
            .singleElement()
            .satisfies { row -> assertThat(row.estimatedProductCount).isEqualTo(1L) }
    }

    @Test
    fun `soft-deletes a row that is no longer computed`() {
        val brand = brandBuilderProvider.get().build()
        createExistingRow(brand.token, estimatedProductCount = 1L)

        handler.handle(UpdateBrandCategoriesJob(brand.token))

        assertThat(findRows(brand.token))
            .singleElement()
            .satisfies { row -> assertThat(row.deleted).isTrue() }
    }

    @Test
    @RunJobs
    fun `soft-deletes and publishes the row of a deleted category tree node`() {
        val brand = buildBrandWithPillowProduct()
        createExistingRow(brand.token, estimatedProductCount = 1L)
        serviceEventFixture.updateCategoryTreeNode(categoryTreeNodeToken) { event -> event.copy(deleted = true) }
        eventBus.takeEvents<CategoryTreeNodeBrandEvent>()

        handler.handle(UpdateBrandCategoriesJob(brand.token))

        assertThat(findRows(brand.token))
            .singleElement()
            .satisfies { row -> assertThat(row.deleted).isTrue() }
        assertThat(eventBus.takeEvents<CategoryTreeNodeBrandEvent>())
            .singleElement()
            .satisfies { event ->
                assertThat(event.categoryTreeNodePathIdentifier).isEqualTo(PILLOW_PATH_IDENTIFIER)
                assertThat(event.deleted).isTrue()
            }
    }

    @Test
    @RunJobs
    fun `publishes an event with the updated row`() {
        val brand = buildBrandWithPillowProduct()
        createExistingRow(brand.token, estimatedProductCount = 99L)
        eventBus.takeEvents<CategoryTreeNodeBrandEvent>()

        handler.handle(UpdateBrandCategoriesJob(brand.token))

        assertThat(eventBus.takeEvents<CategoryTreeNodeBrandEvent>())
            .singleElement()
            .satisfies { event ->
                assertThat(event.categoryTreeNodePathIdentifier).isEqualTo(PILLOW_PATH_IDENTIFIER)
                assertThat(event.estimatedProductCount).isEqualTo(1L)
                assertThat(event.deleted).isFalse()
            }
    }

    private fun buildBrandWithPillowProduct(): BrandEvent {
        val brand = brandBuilderProvider.get().build()
        productBuilderProvider.get().setTaxonomyType("Pillow").build(brand)
        return brand
    }

    private fun createExistingRow(brandToken: Token<BRAND>, estimatedProductCount: Long) {
        transactor.callPrimary { session ->
            session.save(DbCatalogCategoryTreeNodeBrand.create(brandToken, categoryTreeNodeToken, estimatedProductCount))
        }
    }

    private fun findRows(brandToken: Token<BRAND>) = transactor.callReplicaReadOnly { session ->
        CategoryTreeNodeBrandQueries.findAllByBrandToken(session, brandToken)
    }
}
