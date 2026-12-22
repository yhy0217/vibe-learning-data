package com.faire.catalogs.products.category.actions

import com.faire.api.isGrpcInvalidArgument
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeProductQueries
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.products.category.findAllForProduct
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.ResetCategoryTreeNodeProductLinksRequest
import com.faire.catalogs.proto.ResetCategoryTreeNodeProductLinksResponse
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.scenario.TestScenarioRunner
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Most of the functionality content is tested in
 * [com.faire.catalogs.products.category.CatalogsLinkProductCategoryTreeNodeHelperTest].
 */
@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
@MiskTest(startService = true)
internal class ResetCategoryTreeNodeProductLinksActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var taxonomyTypeToken: Token<TAXONOMY_TYPE>
    private lateinit var categoryTreeNodeToken1: Token<CATEGORY_TREE_NODE>
    private lateinit var categoryTreeNodeToken2: Token<CATEGORY_TREE_NODE>

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)

        productToken = testScenario.product.token!!.toToken()
        taxonomyTypeToken = testScenario.product.taxonomyType!!.token!!.toToken()

        categoryTreeNodeToken1 = serviceEventFixture.createCategoryTreeNode(pathIdentifier = "Test|1").token
        categoryTreeNodeToken2 = serviceEventFixture.createCategoryTreeNode(pathIdentifier = "Test|2").token
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = taxonomyTypeToken,
            treeNodeTokens = setOf(categoryTreeNodeToken1, categoryTreeNodeToken2),
        )
    }

    @Test
    fun `link product to categories`() {
        transactor.callPrimary { session ->
            assertThat(CategoryTreeNodeProductQueries.findAllForProduct(session, productToken)).isEmpty()
        }

        catalogsRPCServiceClient.resetCategoryTreeNodeProductLinks(
            productToken = productToken,
            taxonomyTypeToken = taxonomyTypeToken,
            categoryTreeNodeTokens = setOf(categoryTreeNodeToken1, categoryTreeNodeToken2),
        )

        transactor.callPrimary { session ->
            assertThat(CategoryTreeNodeProductQueries.findAllForProduct(session, productToken))
                .hasSize(2)
                .allSatisfy { dbCategoryTreeNode ->
                    assertThat(dbCategoryTreeNode.categoryTreeNodeToken).isIn(
                        categoryTreeNodeToken1,
                        categoryTreeNodeToken2,
                    )
                    assertThat(dbCategoryTreeNode.productToken).isEqualTo(productToken)
                }
        }
    }

    @Test
    fun `request errors when product token is missing`() {
        assertThatThrownBy {
            catalogsRPCServiceClient.resetCategoryTreeNodeProductLinks(
                productToken = null,
                taxonomyTypeToken = taxonomyTypeToken,
                categoryTreeNodeTokens = setOf(categoryTreeNodeToken1),
            )
        }.isGrpcInvalidArgument("productToken")

        // Taxonomy type token is not required
        catalogsRPCServiceClient.resetCategoryTreeNodeProductLinks(
            productToken = productToken,
            taxonomyTypeToken = null,
            categoryTreeNodeTokens = setOf(),
        )
    }
}

private fun CatalogsRPCServiceClient.resetCategoryTreeNodeProductLinks(
    productToken: Token<PRODUCT>?,
    taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    categoryTreeNodeTokens: Collection<Token<CATEGORY_TREE_NODE>>,
): ResetCategoryTreeNodeProductLinksResponse {
    return ResetCategoryTreeNodeProductLinks().executeBlocking(
        ResetCategoryTreeNodeProductLinksRequest(
            productToken = productToken?.id,
            taxonomyTypeToken = taxonomyTypeToken?.id,
            categoryTreeNodeTokens = categoryTreeNodeTokens.map { it.id },
        ),
    )
}
