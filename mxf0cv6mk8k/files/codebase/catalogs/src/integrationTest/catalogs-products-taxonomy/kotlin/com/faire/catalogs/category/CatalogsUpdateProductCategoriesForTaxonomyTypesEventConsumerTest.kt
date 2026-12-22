package com.faire.catalogs.category

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.category.jobs.UpdateCategoryTreeNodeProductsJob
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.category.UpdateProductCategoriesForTaxonomyTypesEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.getTaxonomyTypeByToken
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.taxonomy.toTaxonomyType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class CatalogsUpdateProductCategoriesForTaxonomyTypesEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var categoryTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var taxonomyTypeTokensToPublish: Set<Token<TAXONOMY_TYPE>>
    private lateinit var expectedProductTokens: Set<Token<PRODUCT>>

    @BeforeEach
    fun setUp() {
        val pillowTaxonomyTypeToken = setUpCategoryTreeNodeAndTaxonomyType(
            taxonomyTypeName = "Pillow",
            pathIdentifier = "home_decor|bedding|pillow",
        )
        val icingTaxonomyTypeToken = setUpCategoryTreeNodeAndTaxonomyType(
            taxonomyTypeName = "Icing",
            pathIdentifier = "food_drink|pantry|baking",
        )
        val bathCaddyTaxonomyTypeToken = setUpCategoryTreeNodeAndTaxonomyType(
            taxonomyTypeName = "Bath Caddy",
            pathIdentifier = "home_living|bath|bath_accessories",
        )

        // products for brand1
        val brand1 = brandBuilderProvider.get().build()
        val product1 = productBuilderProvider.get()
            .setTaxonomyType(serviceEventFixture.getTaxonomyTypeByToken(pillowTaxonomyTypeToken).toTaxonomyType())
            .build(brand1)
        val product2 = productBuilderProvider.get()
            .setTaxonomyType(serviceEventFixture.getTaxonomyTypeByToken(icingTaxonomyTypeToken).toTaxonomyType())
            .build(brand1)
        productBuilderProvider.get()
            .setTaxonomyType(serviceEventFixture.getTaxonomyTypeByToken(bathCaddyTaxonomyTypeToken).toTaxonomyType())
            .build(brand1)

        // products for brand2
        val brand2 = brandBuilderProvider.get().build()
        val product3 = productBuilderProvider.get()
            .setTaxonomyType(serviceEventFixture.getTaxonomyTypeByToken(pillowTaxonomyTypeToken).toTaxonomyType())
            .build(brand2)

        // publish event with pillow and icing taxonomy types
        taxonomyTypeTokensToPublish = setOf(
            product1.taxonomyType!!.token!!.toToken(),
            product2.taxonomyType!!.token!!.toToken(),
        )

        // product with bath caddy type is not published in jobs
        expectedProductTokens = setOf(
            product1.token!!.toToken(),
            product3.token!!.toToken(),
            product2.token!!.toToken(),
        )
    }

    @Test
    fun `jobs are published when catalogs service is the SoT`() {
        eventBus.simulatePublish(
            UpdateProductCategoriesForTaxonomyTypesEvent(taxonomyTypeTokensToPublish),
        )

        val jobsPublished = jobPublisher.takePublishedJobs<UpdateCategoryTreeNodeProductsJob>()
        assertThat(jobsPublished).containsExactlyInAnyOrderElementsOf(
            expectedProductTokens.map { UpdateCategoryTreeNodeProductsJob(it) },
        )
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
