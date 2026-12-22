package com.faire.catalogs.products.feedback

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductTaxonomyTypeSourceTable
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.ProductBuilder
import com.faire.products.UpdateProductTaxonomyTypeEvent
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.proto.data.ProductTaxonomyTypeSource.Status
import com.faire.proto.data.ProductTaxonomyTypeSource.Status.RETAGGED_BY_REVIEW_QUEUE
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class CatalogsUpdateProductTaxonomyTypeEventConsumerTest {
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
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var armBandTaxonomyTypeToken: Token<TAXONOMY_TYPE>
    private lateinit var bathCandyTaxonomyTypeToken: Token<TAXONOMY_TYPE>
    private lateinit var productToken1: Token<PRODUCT>
    private lateinit var productToken2: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        bathCandyTaxonomyTypeToken = setUpCategoryTreeNodeAndTaxonomyType(
            taxonomyTypeName = "Bath Caddy",
            pathIdentifier = "home_living|bath|bath_accessories",
        )
        armBandTaxonomyTypeToken = setUpCategoryTreeNodeAndTaxonomyType(
            taxonomyTypeName = "Arm Band",
            pathIdentifier = "jewelry|body_jewelry|arm_bands",
        )

        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        productToken1 = productBuilderProvider.get()
            .setTaxonomyType("Bath Caddy")
            .build(brand)
            .token!!.toToken()

        productToken2 = productBuilderProvider.get()
            .setTaxonomyType("Bath Caddy")
            .build(brand)
            .token!!.toToken()
    }

    @Test
    fun `changes product taxonomy type if the brand's source of truth for product is catalogs service`() {
        eventBus.simulatePublishBatch(
            setOf(productToken1, productToken2).map { productToken ->
                UpdateProductTaxonomyTypeEvent(
                    productToken = productToken,
                    newTaxonomyTypeToken = armBandTaxonomyTypeToken,
                    taxonomyTypeSourceStatus = RETAGGED_BY_REVIEW_QUEUE,
                )
            },
        )

        assertProductTaxonomyType(productToken1, RETAGGED_BY_REVIEW_QUEUE, armBandTaxonomyTypeToken)
        assertProductTaxonomyType(productToken2, RETAGGED_BY_REVIEW_QUEUE, armBandTaxonomyTypeToken)
    }

    private fun assertProductTaxonomyType(
        productToken: Token<PRODUCT>,
        expectedProductTaxonomyTypeSourceStatus: Status,
        expectedProductTaxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ) {
        // assert product taxonomy type status
        assertThat(getProductTaxonomyTypeStatus(productToken)).isEqualTo(expectedProductTaxonomyTypeSourceStatus)

        // assert product taxonomy type token
        val productTaxonomyTypeToken = brandUser.getProduct(productToken).taxonomyType!!.token
        assertThat(productTaxonomyTypeToken).isEqualTo(expectedProductTaxonomyTypeToken.id)
    }

    private fun getProductTaxonomyTypeStatus(productToken: Token<PRODUCT>): Status {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCatalogProductTaxonomyTypeSourceTable) { productTaxonomyTypeSource ->
                addEq(productTaxonomyTypeSource.productToken, productToken)
                project(productTaxonomyTypeSource.status)
            }.uniqueResult()!!
        }
    }

    private fun setUpCategoryTreeNodeAndTaxonomyType(
        taxonomyTypeName: String,
        pathIdentifier: String,
    ): Token<TAXONOMY_TYPE> {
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

        return taxonomyTypeToken
    }
}
