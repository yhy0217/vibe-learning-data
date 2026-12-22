package com.faire.catalogs.products.publish_readiness

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductPublishReadiness
import com.faire.catalogs.persistence.queries.ProductPublishReadinessQueries
import com.faire.catalogs.products.publish_readiness.service.DraftPublishReadinessRecorder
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

private const val TAXONOMY_TYPE_NAME = "Candles"

private object DraftPublishReadinessRecorderComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class DraftPublishReadinessRecorderComponentTest {
    @MiskTestModule
    private val module = DraftPublishReadinessRecorderComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var recorder: DraftPublishReadinessRecorder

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

    @Test
    fun `record stores whether each draft is ready to publish`() {
        val readyDraft = buildProduct { setLifecycleState(DRAFT).setTaxonomyType(TAXONOMY_TYPE_NAME) }
        val draftWithoutImages = buildProduct {
            setLifecycleState(DRAFT).setTaxonomyType(TAXONOMY_TYPE_NAME).setImages(listOf())
        }

        recorder.record(listOf(readyDraft, draftWithoutImages))

        assertThat(storedReadiness(readyDraft, draftWithoutImages)).containsExactlyInAnyOrderEntriesOf(
            mapOf(readyDraft to true, draftWithoutImages to false),
        )
    }

    @Test
    fun `record replaces a stale value`() {
        val readyDraft = buildProduct { setLifecycleState(DRAFT).setTaxonomyType(TAXONOMY_TYPE_NAME) }
        saveStaleReadiness(readyDraft, isReadyToPublish = false)

        recorder.record(listOf(readyDraft))

        assertThat(storedReadiness(readyDraft)).containsExactlyEntriesOf(mapOf(readyDraft to true))
    }

    @Test
    fun `record removes the row of a product that is no longer a draft`() {
        val publishedProduct = buildProduct { this }
        saveStaleReadiness(publishedProduct, isReadyToPublish = true)

        recorder.record(listOf(publishedProduct))

        assertThat(storedReadiness(publishedProduct)).isEmpty()
    }

    @Test
    fun `record leaves a row computed after it started`() {
        val readyDraft = buildProduct { setLifecycleState(DRAFT).setTaxonomyType(TAXONOMY_TYPE_NAME) }
        val publishedProduct = buildProduct { this }
        val later = DateTime(clock.currentTimeMillis()).plusMinutes(1)
        saveStaleReadiness(readyDraft, isReadyToPublish = false, computedAt = later)
        saveStaleReadiness(publishedProduct, isReadyToPublish = true, computedAt = later)

        recorder.record(listOf(readyDraft, publishedProduct))

        assertThat(storedReadiness(readyDraft, publishedProduct)).containsExactlyInAnyOrderEntriesOf(
            mapOf(readyDraft to false, publishedProduct to true),
        )
    }

    private fun buildProduct(configure: ProductBuilder.() -> ProductBuilder): Token<PRODUCT> =
        productBuilderProvider.get().configure().build(brandToken).token!!.toToken()

    private fun saveStaleReadiness(
        productToken: Token<PRODUCT>,
        isReadyToPublish: Boolean,
        computedAt: DateTime = DateTime(clock.currentTimeMillis()),
    ) {
        transactor.callPrimary { session ->
            publishReadinessFactory.create(session, productToken, isReadyToPublish, computedAt)
        }
    }

    private fun storedReadiness(vararg productTokens: Token<PRODUCT>): Map<Token<PRODUCT>, Boolean> =
        transactor.callPrimaryReadOnly { session ->
            ProductPublishReadinessQueries.findByTokens(session, productTokens.toList())
                .associate { it.token to it.isReadyToPublish }
        }
}
