package com.faire.catalogs.products.publish_readiness

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductImageJoin
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object DraftPublishReadinessInputChangeListenerComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class DraftPublishReadinessInputChangeListenerComponentTest {
    @MiskTestModule
    private val module = DraftPublishReadinessInputChangeListenerComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = brandBuilderProvider.get().build().token
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `creating a draft recomputes its readiness`() {
        val draft = buildProduct { setLifecycleState(DRAFT) }

        assertThat(recomputedProducts()).containsExactly(draft)
    }

    @Test
    fun `removing an image recomputes readiness for a draft only`() {
        val draft = buildProduct { setLifecycleState(DRAFT) }
        val publishedProduct = buildProduct { this }
        jobPublisher.clearAllJobs()

        removeAnImage(draft)
        removeAnImage(publishedProduct)

        assertThat(recomputedProducts()).containsExactly(draft)
    }

    @Test
    fun `publishing a draft recomputes its readiness so its row is removed`() {
        val draft = buildProduct { setLifecycleState(DRAFT) }
        jobPublisher.clearAllJobs()

        transactor.callPrimary { session ->
            ProductQueries.findByToken(session, draft).publishWithoutSettingFirstPurchasableAt()
        }

        assertThat(recomputedProducts()).containsExactly(draft)
    }

    @Test
    fun `soft-deleting an option of a draft recomputes its readiness`() {
        val draft = buildProduct { setLifecycleState(DRAFT) }
        jobPublisher.clearAllJobs()

        updateAnOption(draft) { states.delete() }

        assertThat(recomputedProducts()).containsExactly(draft)
    }

    private fun buildProduct(configure: ProductBuilder.() -> ProductBuilder): Token<PRODUCT> =
        productBuilderProvider.get().configure().build(brandToken).token!!.toToken()

    private fun removeAnImage(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            session.delete(DbCatalogProductImageJoin.getForProduct(session, productToken).first())
        }
    }

    private fun updateAnOption(productToken: Token<PRODUCT>, update: DbCatalogProductOption.() -> Unit) {
        transactor.callPrimary { session ->
            val option = ProductOptionQueries.findByProductTokens(session, listOf(productToken)).first()
            option.update()
            session.update(option)
        }
    }

    private fun recomputedProducts(): List<Token<PRODUCT>> =
        jobPublisher.takePublishedJobs<RecomputeDraftPublishReadinessJob>().map { it.productToken }.distinct()
}
