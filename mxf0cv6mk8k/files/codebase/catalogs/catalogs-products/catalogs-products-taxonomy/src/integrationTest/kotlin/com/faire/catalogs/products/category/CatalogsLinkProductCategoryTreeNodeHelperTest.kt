package com.faire.catalogs.products.category

import com.faire.api.isMultipleNotFound
import com.faire.api.isNotFound
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeProductQueries
import com.faire.catalogs.products.service.LinkProductCategoryTreeNodeHelper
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
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
internal class CatalogsLinkProductCategoryTreeNodeHelperTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var linkProductCategoryTreeNodeHelper: LinkProductCategoryTreeNodeHelper

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var taxonomyTypeToken: Token<TAXONOMY_TYPE>
    private lateinit var categoryTreeNodeToken1: Token<CATEGORY_TREE_NODE>
    private lateinit var categoryTreeNodeToken2: Token<CATEGORY_TREE_NODE>

    @BeforeEach
    fun setup() {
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
    fun `link product to category tree node`() {
        transactor.callPrimary { session ->
            assertThat(CategoryTreeNodeProductQueries.findAllForProduct(session, productToken)).isEmpty()
        }

        linkProductCategoryTreeNodeHelper.linkProductToCategoryTreeNode(productToken, categoryTreeNodeToken1)

        transactor.callPrimary { session ->
            assertThat(CategoryTreeNodeProductQueries.findAllForProduct(session, productToken)).singleElement()
                .satisfies { dbCategoryTreeNode ->
                    assertThat(dbCategoryTreeNode.categoryTreeNodeToken).isEqualTo(categoryTreeNodeToken1)
                    assertThat(dbCategoryTreeNode.productToken).isEqualTo(productToken)
                }
        }
    }

    @Test
    fun `link product to multiple category tree nodes`() {
        transactor.callPrimary { session ->
            assertThat(CategoryTreeNodeProductQueries.findAllForProduct(session, productToken)).isEmpty()
        }

        linkProductCategoryTreeNodeHelper.linkProductToCategoryTreeNode(productToken, categoryTreeNodeToken1)
        linkProductCategoryTreeNodeHelper.linkProductToCategoryTreeNode(productToken, categoryTreeNodeToken2)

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
    fun `link throws if either token does not exist`() {
        // product token
        assertThatThrownBy {
            linkProductCategoryTreeNodeHelper.linkProductToCategoryTreeNode(
                productToken = Token.generate(),
                categoryTreeNodeToken = categoryTreeNodeToken1,
            )
        }.isNotFound()

        // category tree node token
        assertThatThrownBy {
            linkProductCategoryTreeNodeHelper.linkProductToCategoryTreeNode(
                productToken = productToken,
                categoryTreeNodeToken = Token.generate(),
            )
        }.isNotFound()
    }

    @Test
    fun `link does not throw if link already exists (idempotent)`() {
        linkProductCategoryTreeNodeHelper.linkProductToCategoryTreeNode(productToken, categoryTreeNodeToken1)
        linkProductCategoryTreeNodeHelper.linkProductToCategoryTreeNode(productToken, categoryTreeNodeToken1)
    }

    @Test
    fun `resetCategoryTreeNodeProductLinks - null taxonomy token must have empty node tokens`() {
        assertThatThrownBy {
            linkProductCategoryTreeNodeHelper.resetCategoryTreeNodeProductLinks(
                productToken = productToken,
                taxonomyTypeToken = null,
                categoryTreeNodeTokens = setOf(categoryTreeNodeToken1),
            )
        }.isMultipleNotFound()
            .hasMessageStartingWith("One or more category tree nodes are not linked to taxonomy type [null]")
    }

    @Test
    fun `resetCategoryTreeNodeProductLinks - add new link`() {
        transactor.callPrimary { session ->
            assertThat(CategoryTreeNodeProductQueries.findAllForProduct(session, productToken)).isEmpty()
        }

        linkProductCategoryTreeNodeHelper.resetCategoryTreeNodeProductLinks(
            productToken = productToken,
            taxonomyTypeToken = taxonomyTypeToken,
            categoryTreeNodeTokens = setOf(categoryTreeNodeToken1),
        )

        transactor.callPrimary { session ->
            assertThat(CategoryTreeNodeProductQueries.findAllForProduct(session, productToken))
                .singleElement()
                .satisfies { dbCategoryTreeNode ->
                    assertThat(dbCategoryTreeNode.categoryTreeNodeToken).isEqualTo(categoryTreeNodeToken1)
                    assertThat(dbCategoryTreeNode.productToken).isEqualTo(productToken)
                }
        }
    }

    @Test
    fun `resetCategoryTreeNodeProductLinks - add multiple new links`() {
        transactor.callPrimary { session ->
            assertThat(CategoryTreeNodeProductQueries.findAllForProduct(session, productToken)).isEmpty()
        }

        linkProductCategoryTreeNodeHelper.resetCategoryTreeNodeProductLinks(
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
    fun `resetCategoryTreeNodeProductLinks - remove links`() {
        val tokenToKeep = categoryTreeNodeToken1
        val tokenToDelete = categoryTreeNodeToken2
        linkProductCategoryTreeNodeHelper.resetCategoryTreeNodeProductLinks(
            productToken = productToken,
            taxonomyTypeToken = taxonomyTypeToken,
            categoryTreeNodeTokens = setOf(tokenToKeep, tokenToDelete),
        )

        transactor.callPrimary { session ->
            assertThat(CategoryTreeNodeProductQueries.findAllForProduct(session, productToken))
                .hasSize(2)
                .allSatisfy { dbCategoryTreeNode ->
                    assertThat(dbCategoryTreeNode.categoryTreeNodeToken).isIn(tokenToKeep, tokenToDelete)
                    assertThat(dbCategoryTreeNode.productToken).isEqualTo(productToken)
                }
        }

        linkProductCategoryTreeNodeHelper.resetCategoryTreeNodeProductLinks(
            productToken = productToken,
            taxonomyTypeToken = taxonomyTypeToken,
            categoryTreeNodeTokens = setOf(tokenToKeep),
        )

        transactor.callPrimary { session ->
            assertThat(CategoryTreeNodeProductQueries.findAllForProduct(session, productToken, includeDeleted = true))
                .hasSize(2)
                .allSatisfy { dbCategoryTreeNode ->
                    assertThat(dbCategoryTreeNode.categoryTreeNodeToken).isIn(tokenToKeep, tokenToDelete)
                    assertThat(dbCategoryTreeNode.productToken).isEqualTo(productToken)
                    assertThat(dbCategoryTreeNode.deleted).isEqualTo(dbCategoryTreeNode.categoryTreeNodeToken == tokenToDelete)
                }
        }
    }

    @Test
    fun `resetCategoryTreeNodeProductLinks - revives deleted links`() {
        val tokenToDelete = categoryTreeNodeToken2
        linkProductCategoryTreeNodeHelper.resetCategoryTreeNodeProductLinks(
            productToken = productToken,
            taxonomyTypeToken = taxonomyTypeToken,
            categoryTreeNodeTokens = setOf(tokenToDelete),
        )

        transactor.callPrimary { session ->
            assertThat(CategoryTreeNodeProductQueries.findAllForProduct(session, productToken))
                .singleElement()
                .satisfies { dbCategoryTreeNode ->
                    assertThat(dbCategoryTreeNode.categoryTreeNodeToken).isIn(tokenToDelete)
                    assertThat(dbCategoryTreeNode.productToken).isEqualTo(productToken)
                    assertThat(dbCategoryTreeNode.deleted).isFalse()
                }
        }

        linkProductCategoryTreeNodeHelper.resetCategoryTreeNodeProductLinks(
            productToken = productToken,
            taxonomyTypeToken = taxonomyTypeToken,
            categoryTreeNodeTokens = setOf(),
        )

        transactor.callPrimary { session ->
            assertThat(CategoryTreeNodeProductQueries.findAllForProduct(session, productToken, includeDeleted = true))
                .singleElement()
                .satisfies { dbCategoryTreeNode ->
                    assertThat(dbCategoryTreeNode.categoryTreeNodeToken).isIn(tokenToDelete)
                    assertThat(dbCategoryTreeNode.productToken).isEqualTo(productToken)

                    // Deleted
                    assertThat(dbCategoryTreeNode.deleted).isTrue()
                }
        }

        linkProductCategoryTreeNodeHelper.resetCategoryTreeNodeProductLinks(
            productToken = productToken,
            taxonomyTypeToken = taxonomyTypeToken,
            categoryTreeNodeTokens = setOf(tokenToDelete),
        )

        transactor.callPrimary { session ->
            assertThat(CategoryTreeNodeProductQueries.findAllForProduct(session, productToken, includeDeleted = true))
                .singleElement()
                .satisfies { dbCategoryTreeNode ->
                    assertThat(dbCategoryTreeNode.categoryTreeNodeToken).isIn(tokenToDelete)
                    assertThat(dbCategoryTreeNode.productToken).isEqualTo(productToken)

                    // Revived
                    assertThat(dbCategoryTreeNode.deleted).isFalse()
                }
        }
    }

    @Test
    fun `resetCategoryTreeNodeProductLinks - throws if tokens do not exist`() {
        // product token
        assertThatThrownBy {
            linkProductCategoryTreeNodeHelper.resetCategoryTreeNodeProductLinks(
                productToken = Token.generate(),
                taxonomyTypeToken = taxonomyTypeToken,
                categoryTreeNodeTokens = setOf(categoryTreeNodeToken1, categoryTreeNodeToken2),
            )
        }.isNotFound()

        // Unknown taxonomy type nodes don't throw, just finds no existing category tree nodes.
        linkProductCategoryTreeNodeHelper.resetCategoryTreeNodeProductLinks(
            productToken = productToken,
            taxonomyTypeToken = Token.generate(),
            categoryTreeNodeTokens = setOf(),
        )

        // category tree node tokens
        assertThatThrownBy {
            linkProductCategoryTreeNodeHelper.resetCategoryTreeNodeProductLinks(
                productToken = productToken,
                taxonomyTypeToken = taxonomyTypeToken,
                categoryTreeNodeTokens = setOf(Token.generate()),
            )
        }.isMultipleNotFound()
    }

    @Test
    fun `resetCategoryTreeNodeProductLinks - is idempotent`() {
        linkProductCategoryTreeNodeHelper.resetCategoryTreeNodeProductLinks(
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

        linkProductCategoryTreeNodeHelper.resetCategoryTreeNodeProductLinks(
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
}
