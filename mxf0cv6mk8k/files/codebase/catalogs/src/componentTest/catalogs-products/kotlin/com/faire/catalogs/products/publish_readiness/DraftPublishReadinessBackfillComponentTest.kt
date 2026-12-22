package com.faire.catalogs.products.publish_readiness

import com.faire.backfila.client.BackfillConfig
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductPublishReadinessQueries
import com.faire.catalogs.products.publish_readiness.backfill.DraftPublishReadinessBackfill
import com.faire.catalogs.products.publish_readiness.backfill.DraftPublishReadinessBackfill.Parameters
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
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

private const val TAXONOMY_TYPE_NAME = "Candles"

private object DraftPublishReadinessBackfillComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class DraftPublishReadinessBackfillComponentTest {
    @MiskTestModule
    private val module = DraftPublishReadinessBackfillComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var backfill: DraftPublishReadinessBackfill

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandToken: Token<BRAND>
    private lateinit var otherBrandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = brandBuilderProvider.get().build().token
        otherBrandToken = brandBuilderProvider.get().build().token
    }

    @Test
    fun `backfill stores readiness for drafts only, and a dry run stores nothing`() {
        val readyDraft = buildProduct(brandToken) { setLifecycleState(DRAFT).setTaxonomyType(TAXONOMY_TYPE_NAME) }
        val draftWithoutImages = buildProduct(brandToken) {
            setLifecycleState(DRAFT).setTaxonomyType(TAXONOMY_TYPE_NAME).setImages(listOf())
        }
        val publishedProduct = buildProduct(brandToken) { this }
        val products = listOf(readyDraft, draftWithoutImages, publishedProduct)

        runBackfill(backfillConfig(brandTokens = brandToken.id, dryRun = true))
        assertThat(storedReadiness(products)).isEmpty()

        runBackfill(backfillConfig(brandTokens = brandToken.id, dryRun = false))
        assertThat(storedReadiness(products)).containsExactlyInAnyOrderEntriesOf(
            mapOf(readyDraft to true, draftWithoutImages to false),
        )
    }

    @Test
    fun `backfill with brand tokens only fills that brand's drafts`() {
        val draft = buildProduct(brandToken) { setLifecycleState(DRAFT) }
        val otherBrandDraft = buildProduct(otherBrandToken) { setLifecycleState(DRAFT) }

        runBackfill(backfillConfig(brandTokens = brandToken.id, dryRun = false))

        assertThat(storedReadiness(listOf(draft, otherBrandDraft)).keys).containsExactly(draft)
    }

    private fun buildProduct(brand: Token<BRAND>, configure: ProductBuilder.() -> ProductBuilder): Token<PRODUCT> =
        productBuilderProvider.get().configure().build(brand).token!!.toToken()

    private fun runBackfill(config: BackfillConfig<Parameters>) {
        val keys = transactor.callReplicaReadOnly { session ->
            backfill.backfillCriteria(session, config).list().map { it.token }
        }
        backfill.runBatch(keys, config)
    }

    private fun backfillConfig(brandTokens: String?, dryRun: Boolean): BackfillConfig<Parameters> =
        BackfillConfig(
            parameters = Parameters(brandTokens = brandTokens),
            parametersMap = mapOf(),
            dryRun = dryRun,
            backfillId = "draft-publish-readiness-backfill-component-test",
        )

    private fun storedReadiness(productTokens: List<Token<PRODUCT>>): Map<Token<PRODUCT>, Boolean> =
        transactor.callPrimaryReadOnly { session ->
            ProductPublishReadinessQueries.findByTokens(session, productTokens).associate { it.token to it.isReadyToPublish }
        }
}
