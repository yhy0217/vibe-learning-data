package com.faire.catalogs.products.search.indexer.calculators

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.search.indexer.calculators.service.CollectionsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductCollectionsCalculator
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_based_collections.createProductBasedCollection
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object IndexedProductCollectionsCalculatorComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductCollectionsCalculatorComponentTest {
    @MiskTestModule
    private val module = IndexedProductCollectionsCalculatorComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var collectionsCalculator: IndexedProductCollectionsCalculator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `product with no collection memberships returns empty list`() {
        val productToken = buildProduct()

        val result = calculate(productToken)
        assertThat(result.token).isEqualTo(productToken.id)
        assertThat(result.productBasedCollectionTokens).isEmpty()
    }

    @Test
    fun `product belonging to two collections returns both collection tokens`() {
        val productToken = buildProduct()

        val collection1 = serviceEventFixture.createProductBasedCollection(
            brandToken = brand.token,
            products = listOf(productToken),
        )
        val collection2 = serviceEventFixture.createProductBasedCollection(
            brandToken = brand.token,
            products = listOf(productToken),
        )

        val result = calculate(productToken)
        assertThat(result.token).isEqualTo(productToken.id)
        assertThat(result.productBasedCollectionTokens).containsExactlyInAnyOrder(
            collection1.token.id,
            collection2.token.id,
        )
    }

    private fun buildProduct(): Token<PRODUCT> =
        productBuilderProvider.get().setName("Test Product").build(brand).token!!.toToken()

    private fun calculate(productToken: Token<PRODUCT>): CollectionsUpdateProduct =
        transactor.callPrimaryReadOnly { session ->
            collectionsCalculator.calculate(session, ProductQueries.findByToken(session, productToken))
        } as CollectionsUpdateProduct
}
