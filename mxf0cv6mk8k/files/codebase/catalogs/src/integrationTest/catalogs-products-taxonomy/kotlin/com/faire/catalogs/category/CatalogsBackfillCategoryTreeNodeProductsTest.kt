package com.faire.catalogs.category

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.category.CatalogsBackfillCategoryTreeNodeProducts.Companion.PARAMETER_BACKFILL_ACTIVE_BRANDS_ONLY
import com.faire.catalogs.category.CatalogsBackfillCategoryTreeNodeProducts.Companion.PARAMETER_TAXONOMY_TYPE_TOKENS
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeProductTable
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.mapToSet
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DeletePublishableEntityQueryInterceptor
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.proto.data.Product
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okio.ByteString.Companion.encodeUtf8
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@Suppress("DO_NOT_USE_NATIVE_QUERIES")
@MiskTest(startService = true)
@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
internal class CatalogsBackfillCategoryTreeNodeProductsTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var categoryTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var deletePublishableEntityQueryInterceptor: DeletePublishableEntityQueryInterceptor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var activeBrandProduct: Product
    private lateinit var inactiveBrandProduct: Product
    private lateinit var activeBrand: BrandEvent

    @BeforeEach
    fun setUp() {
        serviceEventFixture.reset()
        setUpCategoryTreeNodeAndTaxonomyType(
            taxonomyTypeName = "Pillow",
            pathIdentifier = "home_decor|bedding|pillow",
        )
        setUpCategoryTreeNodeAndTaxonomyType(
            taxonomyTypeName = "Bath Caddy",
            pathIdentifier = "home_living|bath|bath_accessories",
        )
        setUpCategoryTreeNodeAndTaxonomyType(
            taxonomyTypeName = "Icing",
            pathIdentifier = "food_drink|pantry|baking",
        )

        activeBrand = brandBuilderProvider.get().build()
        val inActiveBrand = brandBuilderProvider.get().setActive(false).build()
        activeBrandProduct = productBuilderProvider.get()
            .setTaxonomyType("Pillow")
            .build(activeBrand)

        inactiveBrandProduct = productBuilderProvider.get()
            .setTaxonomyType("Pillow")
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .build(inActiveBrand)
    }

    @Test
    @RunJobs
    fun `no parameters backfill all brand products categories`() {
        deleteExistingCategoryTreeNodeProducts()

        backfila.runBackfill<CatalogsBackfillCategoryTreeNodeProducts>(
            dryRun = true,
            parameters = mapOf(
                PARAMETER_BACKFILL_ACTIVE_BRANDS_ONLY to "".encodeUtf8(),
                PARAMETER_TAXONOMY_TYPE_TOKENS to "".encodeUtf8(),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbCategoryTreeNodeProducts = session.withoutIndexChecking {
                createYawnCriteria(DbCatalogCategoryTreeNodeProductTable) { catalogCategoryTreeNodeProduct ->
                    addEq(catalogCategoryTreeNodeProduct.deleted, false)
                }.list()
            }
            assertThat(dbCategoryTreeNodeProducts.mapToSet { it.productToken.id })
                .containsExactlyInAnyOrder(activeBrandProduct.token, inactiveBrandProduct.token)
        }
    }

    @Test
    @RunJobs
    fun `null parameters backfill all brand products categories`() {
        deleteExistingCategoryTreeNodeProducts()

        backfila.runBackfill<CatalogsBackfillCategoryTreeNodeProducts>(
            dryRun = true,
            parameters = mapOf(),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbCategoryTreeNodeProducts = session.withoutIndexChecking {
                createYawnCriteria(DbCatalogCategoryTreeNodeProductTable) { catalogCategoryTreeNodeProduct ->
                    addEq(catalogCategoryTreeNodeProduct.deleted, false)
                }.list()
            }
            assertThat(dbCategoryTreeNodeProducts.mapToSet { it.productToken.id })
                .containsExactlyInAnyOrder(activeBrandProduct.token, inactiveBrandProduct.token)
        }
    }

    @Test
    @RunJobs
    fun `backfill only active brand products`() {
        deleteExistingCategoryTreeNodeProducts()

        backfila.runBackfill<CatalogsBackfillCategoryTreeNodeProducts>(
            dryRun = true,
            parameters = mapOf(
                PARAMETER_BACKFILL_ACTIVE_BRANDS_ONLY to "true".encodeUtf8(),
                PARAMETER_TAXONOMY_TYPE_TOKENS to "".encodeUtf8(),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbCategoryTreeNodeProducts = session.withoutIndexChecking {
                createYawnCriteria(DbCatalogCategoryTreeNodeProductTable) { catalogCategoryTreeNodeProduct ->
                    addEq(catalogCategoryTreeNodeProduct.deleted, false)
                }.list()
            }
            assertThat(dbCategoryTreeNodeProducts.mapToSet { it.productToken.id }).containsOnly(activeBrandProduct.token)
        }
    }

    @Test
    @RunJobs
    fun `backfill only some taxonomy types`() {
        val bathProduct = productBuilderProvider.get()
            .setTaxonomyType("Bath Caddy")
            .build(activeBrand)

        val gardenProduct = productBuilderProvider.get()
            .setTaxonomyType("Icing")
            .build(activeBrand)

        val products = listOf(bathProduct, gardenProduct)

        deleteExistingCategoryTreeNodeProducts()

        backfila.runBackfill<CatalogsBackfillCategoryTreeNodeProducts>(
            dryRun = true,
            parameters = mapOf(
                PARAMETER_BACKFILL_ACTIVE_BRANDS_ONLY to "true".encodeUtf8(),
                PARAMETER_TAXONOMY_TYPE_TOKENS to products.map { it.taxonomyType!!.token }.joinToString(",")
                    .encodeUtf8(),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbCategoryTreeNodeProducts = session.withoutIndexChecking {
                createYawnCriteria(DbCatalogCategoryTreeNodeProductTable) { catalogCategoryTreeNodeProduct ->
                    addEq(catalogCategoryTreeNodeProduct.deleted, false)
                }.list()
            }
            assertThat(
                dbCategoryTreeNodeProducts.mapToSet { it.productToken.id },
            ).isEqualTo(products.mapToSet { it.token })
        }
    }

    private fun deleteExistingCategoryTreeNodeProducts() {
        transactor.callPrimary { session ->
            deletePublishableEntityQueryInterceptor.temporarilyDisableForTest {
                session.executeNativeUpdate("DELETE from category_tree_node_products")
            }
        }
    }

    private fun setUpCategoryTreeNodeAndTaxonomyType(
        taxonomyTypeName: String,
        pathIdentifier: String,
    ) {
        val categoryTreeNode = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = taxonomyTypeName,
            pathIdentifier = pathIdentifier,
        )
        val taxonomyTypeToken = categoryTestUtils.createTaxonomyTypeWithName(taxonomyTypeName)
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = taxonomyTypeToken,
            treeNodeTokens = listOf(
                categoryTreeNode.token,
            ),
        )
    }
}
