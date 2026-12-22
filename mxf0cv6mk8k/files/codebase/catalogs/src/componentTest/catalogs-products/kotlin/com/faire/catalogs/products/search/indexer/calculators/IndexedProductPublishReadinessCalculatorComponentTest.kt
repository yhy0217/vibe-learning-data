package com.faire.catalogs.products.search.indexer.calculators

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductPublishReadiness
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductPublishReadinessCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.PublishReadinessUpdateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private object IndexedProductPublishReadinessCalculatorComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductPublishReadinessCalculatorComponentTest {
    @MiskTestModule
    private val module = IndexedProductPublishReadinessCalculatorComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var publishReadinessCalculator: IndexedProductPublishReadinessCalculator

    @Inject
    private lateinit var publishReadinessFactory: DbCatalogProductPublishReadiness.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = brandBuilderProvider.get().build().token
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `a draft's readiness is its stored row`(isReadyToPublish: Boolean) {
        val draft = buildProduct { setLifecycleState(DRAFT) }
        saveReadiness(draft, isReadyToPublish)

        with(calculate(draft)) {
            assertThat(token).isEqualTo(draft.id)
            assertThat(this.isReadyToPublish).isEqualTo(isReadyToPublish)
        }
    }

    @Test
    fun `a draft without a readiness row has none`() {
        val draft = buildProduct { setLifecycleState(DRAFT) }

        assertThat(calculate(draft).isReadyToPublish).isNull()
    }

    @Test
    fun `a published product has no readiness even with a leftover row`() {
        val publishedProduct = buildProduct { this }
        saveReadiness(publishedProduct, isReadyToPublish = true)

        assertThat(calculate(publishedProduct).isReadyToPublish).isNull()
    }

    private fun buildProduct(configure: ProductBuilder.() -> ProductBuilder): Token<PRODUCT> =
        productBuilderProvider.get().configure().build(brandToken).token!!.toToken()

    private fun saveReadiness(productToken: Token<PRODUCT>, isReadyToPublish: Boolean) {
        transactor.callPrimary { session ->
            publishReadinessFactory.create(session, productToken, isReadyToPublish, DateTime(clock.currentTimeMillis()))
        }
    }

    private fun calculate(productToken: Token<PRODUCT>): PublishReadinessUpdateProduct =
        transactor.callPrimaryReadOnly { session ->
            publishReadinessCalculator.calculate(session, ProductQueries.findByToken(session, productToken))
        }
}
