package com.faire.catalogs.replication

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.categories.CategoryTreeNodeProductEvent
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeProduct
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeProductQueries
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeQueries
import com.faire.catalogs.persistence.entities.DbProductReference.Companion.toProductReference
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class CategoryTreeNodeProductEventPublisherTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    lateinit var settingsMutator: SettingsMutator

    @Inject
    lateinit var eventBus: TestEventBus

    @Inject
    lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Inject
    lateinit var dbCategoryTreeNodeProductFactory: DbCatalogCategoryTreeNodeProduct.Factory

    @Inject
    lateinit var productFetcher: CatalogProductFetcher

    @Inject
    lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    lateinit var testScenarioRunner: TestScenarioRunner

    lateinit var productToken: Token<PRODUCT>
    lateinit var brand: BrandEvent

    @BeforeEach
    fun `set up scenarios`() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)

        brand = testScenario.brand
        productToken = testScenario.product.token!!.toToken()
    }

    @Test
    fun `upserting category tree node products replicate correctly`() {
        val categoryTreeNode = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Test Node",
            token = tokenGenerator.generateToken(TokenType.CATEGORY_TREE_NODE),
            parentNodeToken = tokenGenerator.generateToken(TokenType.CATEGORY_TREE_NODE),
            position = 15,
            active = true,
            pathIdentifier = "path_to_node",
            treeLevel = 2,
            images = setOf(),
        )

        eventBus.clearAllEvents()

        transactor.callPrimary { session ->
            val dbProduct = productFetcher.findByToken(session, productToken)
            val dbCategoryTreeNode = CategoryTreeNodeQueries.findByToken(session, categoryTreeNode.token)

            dbCategoryTreeNodeProductFactory.link(
                session = session,
                categoryTreeNode = dbCategoryTreeNode,
                product = dbProduct.toProductReference(),
            )
        }

        assertThat(eventBus.takeEvents<CategoryTreeNodeProductEvent>())
            .singleElement()
            .isEqualTo(
                CategoryTreeNodeProductEvent(
                    brandToken = brand.token,
                    productToken = productToken,
                    categoryTreeNodeToken = categoryTreeNode.token,
                    categoryTreeName = categoryTreeNode.categoryTreeName,
                    categoryTreeNodePathIdentifier = categoryTreeNode.pathIdentifier,
                    deleted = false,
                    version = 0,
                ),
            )

        // Update triggers event
        transactor.callPrimary { session ->
            val dbCategoryTreeNodeProduct = CategoryTreeNodeProductQueries.getOrNull(
                session = session,
                categoryTreeNodeToken = categoryTreeNode.token,
                productToken = productToken,
            )!!
            dbCategoryTreeNodeProduct.deleted = true
            session.save(dbCategoryTreeNodeProduct)
        }

        assertThat(eventBus.takeEvents<CategoryTreeNodeProductEvent>())
            .singleElement()
            .isEqualTo(
                CategoryTreeNodeProductEvent(
                    brandToken = brand.token,
                    productToken = productToken,
                    categoryTreeNodeToken = categoryTreeNode.token,
                    categoryTreeName = categoryTreeNode.categoryTreeName,
                    categoryTreeNodePathIdentifier = categoryTreeNode.pathIdentifier,
                    deleted = true,
                    version = 1,
                ),
            )
    }
}
