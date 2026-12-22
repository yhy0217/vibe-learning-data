package com.faire.catalogs.products.sale_state

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.createOrUpdatePrepackBatch
import com.faire.catalogs.products.sale_state.backfill.PauseDraftOnlyPrepackOptionsBackfill
import com.faire.catalogs.products.upsertProductPrepackSettings
import com.faire.catalogs.test.product.build
import com.faire.catalogs.test_scenario.CatalogsPrepackTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.PrePackProductBuilder
import com.faire.proto.data.BatchUpdateProductCollectionsRequest
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.UpsertProductPrepackSettingsRequest
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private object PauseDraftOnlyPrepackOptionsBackfillTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREPACKS)
internal class PauseDraftOnlyPrepackOptionsBackfillTest {
    @MiskTestModule
    private val module = PauseDraftOnlyPrepackOptionsBackfillTestModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsPrepackTestScenario.Factory

    @Inject
    private lateinit var backfill: PauseDraftOnlyPrepackOptionsBackfill

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Test
    fun `backfill pauses stale for-sale draft-only options and is idempotent on re-run`() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        val brandUser = testScenario.brandUser
        val productToken = testScenario.prepackProduct.token!!.toToken<PRODUCT>()

        // Draft the (only) prepack for real, so this product matches the backfill's target population:
        // a draft-only prepack with enableOpenSizingForUnpublishedPrePacks defaulting to false.
        brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(
                    testScenario.prepackCollection.copy(state = ProductCollection.State.DRAFT),
                ),
            ),
        )

        // Simulate the pre-fix bug: stomp the state back to FOR_SALE directly, bypassing
        // ProductSaleStateManager, as if this row predated the draft-only pause logic.
        forceStaleForSale(productToken)
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.states.state).isEqualTo(Product.State.FOR_SALE)
            assertThat(dbProduct.getNonDeletedOptions()).allMatch { it.states.state == Product.State.FOR_SALE }
        }

        backfila.runBackfill<PauseDraftOnlyPrepackOptionsBackfill>(dryRun = true)

        // Dry run classifies but never writes.
        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductQueries.findByToken(session, productToken).states.state).isEqualTo(Product.State.FOR_SALE)
        }

        backfila.runBackfill<PauseDraftOnlyPrepackOptionsBackfill>(dryRun = false)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.states.state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(dbProduct.getNonDeletedOptions()).allMatch { it.states.state == Product.State.SALES_PAUSED }
        }

        // Re-running finds nothing left to correct.
        backfila.runBackfill<PauseDraftOnlyPrepackOptionsBackfill>(dryRun = false)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.states.state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(dbProduct.getNonDeletedOptions()).allMatch { it.states.state == Product.State.SALES_PAUSED }
        }
    }

    @Test
    fun `criteria only includes products with a draft prepack, open sizing disabled, and stale for-sale state`() {
        // A single scenario setup provides the brand; every other product below is built directly against the
        // same brand, since TestScenarioRunner requires its setup to run before any other table changes.
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        val brandUser = testScenario.brandUser

        val draftOnlyExcludedToken = testScenario.prepackProduct.token!!.toToken<PRODUCT>()
        brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(
                    testScenario.prepackCollection.copy(state = ProductCollection.State.DRAFT),
                ),
            ),
        )
        forceStaleForSale(draftOnlyExcludedToken)

        val (openSizingEnabledProduct, openSizingEnabledCollection) = prePackProductBuilderProvider.get()
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)
        val openSizingEnabledToken = openSizingEnabledProduct.token!!.toToken<PRODUCT>()
        brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(openSizingEnabledCollection.copy(state = ProductCollection.State.DRAFT)),
            ),
        )
        brandUser.upsertProductPrepackSettings(
            brandToken = testScenario.brand.token,
            productToken = openSizingEnabledToken,
            request = UpsertProductPrepackSettingsRequest(enableOpenSizingForUnpublishedPrePacks = true),
        )
        forceStaleForSale(openSizingEnabledToken)

        val (alreadyPausedProduct, alreadyPausedCollection) = prePackProductBuilderProvider.get()
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)
        val alreadyPausedToken = alreadyPausedProduct.token!!.toToken<PRODUCT>()
        brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(alreadyPausedCollection.copy(state = ProductCollection.State.DRAFT)),
            ),
        )
        // No stomping: the live path already correctly paused this one, so it's not a backfill candidate.

        val (publishedPackProduct, _) = prePackProductBuilderProvider.get()
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)
        val publishedPackToken = publishedPackProduct.token!!.toToken<PRODUCT>()
        // The pack stays PUBLISHED: no draft-only options, so this is never a candidate.

        transactor.callReplicaReadOnly { session ->
            val candidateTokens = backfill.criteria(session).list().map { it.token }

            assertThat(candidateTokens).contains(draftOnlyExcludedToken)
            assertThat(candidateTokens).doesNotContain(
                openSizingEnabledToken,
                alreadyPausedToken,
                publishedPackToken,
            )
        }
    }

    private fun forceStaleForSale(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session: WriteSession ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dbProduct.states.publishAndForSale()
            for (dbOption in dbProduct.getNonDeletedOptions()) {
                dbOption.states.state = Product.State.FOR_SALE
                session.update(dbOption)
            }
            session.update(dbProduct)
        }
    }
}
