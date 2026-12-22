package com.faire.catalogs.products.search.indexer.calculators

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductRelativePositionCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.RelativePositionUpdateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.createProductRelativePosition
import com.faire.products.updateProductRelativePosition
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val INITIAL_POSITION = 7L
private const val REORDERED_POSITION = 2L

private object IndexedProductRelativePositionCalculatorComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductRelativePositionCalculatorComponentTest {
    @MiskTestModule
    private val module = IndexedProductRelativePositionCalculatorComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var relativePositionCalculator: IndexedProductRelativePositionCalculator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val brand = brandBuilderProvider.get().build()
        brandToken = brand.token
        productToken = productBuilderProvider.get().build(brand).token!!.toToken()
    }

    @Test
    fun `makerRelativePosition is the replicated position`() {
        createPosition()

        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(makerRelativePosition).isEqualTo(INITIAL_POSITION)
        }
    }

    @Test
    fun `makerRelativePosition follows a reorder`() {
        createPosition()
        serviceEventFixture.updateProductRelativePosition(productToken) { event ->
            event.copy(makerRelativePosition = REORDERED_POSITION)
        }

        assertThat(calculate().makerRelativePosition).isEqualTo(REORDERED_POSITION)
    }

    @Test
    fun `makerRelativePosition is null when the product has no position`() {
        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(makerRelativePosition).isNull()
        }
    }

    private fun createPosition() {
        serviceEventFixture.createProductRelativePosition(
            productToken = productToken,
            brandToken = brandToken,
            makerRelativePosition = INITIAL_POSITION,
        )
    }

    private fun calculate(): RelativePositionUpdateProduct = transactor.callPrimaryReadOnly { session ->
        relativePositionCalculator.calculate(session, ProductQueries.findByToken(session, productToken))
    }
}
