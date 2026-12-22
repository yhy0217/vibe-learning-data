package com.faire.catalogs.taxonomy.actions

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.GetProductFaireCategoryPathsRequest
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.TokenType
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.TaxonomyTypeEvent
import com.faire.taxonomy.toTaxonomyType
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class GetProductFaireCategoryPathsActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Test
    fun `returns formatted faire category path for products with taxonomy`() {
        val scenario = testScenarioRunner.setup(testScenarioFactory)
        val taxonomyType = createTaxonomyTypeWithCategoryPath()
        val product = productBuilderProvider.get()
            .setTaxonomyType(taxonomyType.toTaxonomyType())
            .build(scenario.brand)

        val response = catalogsRPCServiceClient.GetProductFaireCategoryPaths().executeBlocking(
            GetProductFaireCategoryPathsRequest(
                productTokens = listOf(requireNotNull(product.token)),
            ),
        )

        assertThat(response.paths.single().faireCategoryPath)
            .isEqualTo("Home & Decor > Candles & Home Fragrance > Candles")
    }

    @Test
    fun `batch request returns paths for multiple products in one call`() {
        val scenario = testScenarioRunner.setup(testScenarioFactory)
        val taxonomyType = createTaxonomyTypeWithCategoryPath()
        val productWithTaxonomy = productBuilderProvider.get()
            .setTaxonomyType(taxonomyType.toTaxonomyType())
            .build(scenario.brand)
        val productWithoutTaxonomy = productBuilderProvider.get()
            .publishWithoutDefaultTaxonomyType()
            .build(scenario.brand)

        val response = catalogsRPCServiceClient.GetProductFaireCategoryPaths().executeBlocking(
            GetProductFaireCategoryPathsRequest(
                productTokens = listOf(
                    requireNotNull(productWithTaxonomy.token),
                    requireNotNull(productWithoutTaxonomy.token),
                ),
            ),
        )

        assertThat(response.paths).hasSize(2)
        assertThat(response.paths[0].faireCategoryPath)
            .isEqualTo("Home & Decor > Candles & Home Fragrance > Candles")
        assertThat(response.paths[1].faireCategoryPath).isNull()
    }

    private fun createTaxonomyTypeWithCategoryPath(): TaxonomyTypeEvent {
        val taxonomyType = serviceEventFixture.createTaxonomyType(name = "Candle")
        val c1 = serviceEventFixture.createCategoryTreeNode(
            pathIdentifier = "home_decor",
            englishDisplayName = "Home & Decor",
            token = tokenGenerator.generateToken(TokenType.CATEGORY_TREE_NODE),
            treeLevel = 1,
        )
        val c2 = serviceEventFixture.createCategoryTreeNode(
            pathIdentifier = "home_decor|candles_and_home_fragrance",
            englishDisplayName = "Candles & Home Fragrance",
            token = tokenGenerator.generateToken(TokenType.CATEGORY_TREE_NODE),
            treeLevel = 2,
            parentNodeToken = c1.token,
        )
        val c3 = serviceEventFixture.createCategoryTreeNode(
            pathIdentifier = "home_decor|candles_and_home_fragrance|candles",
            englishDisplayName = "Candles",
            token = tokenGenerator.generateToken(TokenType.CATEGORY_TREE_NODE),
            treeLevel = 3,
            parentNodeToken = c2.token,
        )
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = taxonomyType.token,
            treeNodeTokens = listOf(c3.token),
        )
        return taxonomyType
    }
}
