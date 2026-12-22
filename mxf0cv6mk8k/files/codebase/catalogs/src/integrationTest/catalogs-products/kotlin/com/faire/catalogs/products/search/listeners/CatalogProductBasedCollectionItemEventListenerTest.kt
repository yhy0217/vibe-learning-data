package com.faire.catalogs.products.search.listeners

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.search.indexer.FakeBrandProductSearchIndexWork
import com.faire.catalogs.test_scenario.CatalogsBrandProductAdminTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.product_based_collections.createProductBasedCollection
import com.faire.product_based_collections.updateProductBasedCollection
import com.faire.proto.data.Product
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogProductBasedCollectionItemEventListenerTest {
    @MiskTestModule
    private val module = FakeBrandProductSearchIndexWork.overriding(TestCatalogsAppModule)

    @Inject
    private lateinit var brandProductSearchIndexWork: FakeBrandProductSearchIndexWork

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandProductAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        product = testScenario.product
        productToken = product.token!!.toToken()
        brandProductSearchIndexWork.reset()
    }

    @RunJobs
    @Test
    fun `adding a product to a collection records a refresh`() {
        serviceEventFixture.createProductBasedCollection(
            brandToken = brand.token,
            products = listOf(productToken),
        )

        assertThat(brandProductSearchIndexWork.refreshedProducts()).contains(productToken)
    }

    @RunJobs
    @Test
    fun `removing a product from a collection records a refresh`() {
        val collectionEvent = serviceEventFixture.createProductBasedCollection(
            brandToken = brand.token,
            products = listOf(productToken),
        )
        brandProductSearchIndexWork.reset()

        serviceEventFixture.updateProductBasedCollection(collectionEvent.token) { event ->
            event.copy(itemsV2 = listOf())
        }

        assertThat(brandProductSearchIndexWork.refreshedProducts()).contains(productToken)
    }

    @RunJobs
    @Test
    fun `updating productToken of a collection item records a refresh`() {
        val secondProductToken = productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>()
        val collectionEvent = serviceEventFixture.createProductBasedCollection(
            brandToken = brand.token,
            products = listOf(productToken),
        )
        val itemToken = collectionEvent.itemsV2.single().token
        brandProductSearchIndexWork.reset()

        serviceEventFixture.updateProductBasedCollection(collectionEvent.token) { event ->
            event.copy(
                itemsV2 = listOf(
                    ProductBasedCollectionEvent.ItemV2(
                        token = itemToken,
                        productToken = secondProductToken.id,
                        ordering = null,
                    ),
                ),
            )
        }

        assertThat(brandProductSearchIndexWork.refreshedProducts()).contains(secondProductToken)
    }
}
