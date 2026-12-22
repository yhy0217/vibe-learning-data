package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpReviewOutputJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.scenario.TestScenarioRunner
import com.faire.test.DisableInjectorCache
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
@DisableInjectorCache
internal class MsrpReviewOutputJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var handler: MsrpReviewOutputJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testScenarioFactory: MsrpReviewCompletedReviewOutputTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private val baseTime: DateTime = DateTime.parse("2026-06-01T12:00:00Z")

    @BeforeEach
    fun setUp() {
        clock.setNow(baseTime)
    }

    @Test
    fun `writes back eligible audit end-to-end`() {
        val output = setUpScenario()

        handler.handle(MsrpReviewOutputJob(auditToken = output.auditToken))

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                MsrpReviewAuditQueries.findByToken(session, output.auditToken).state,
            ).isEqualTo(MsrpReviewAuditState.READY_FOR_BRAND)
            assertThat(
                ProductUniverseProductOptionPriceQueries.findByToken(session, output.matchPriceToken).status,
            ).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        }
    }

    @Test
    fun `re-running handler on same audit is idempotent`() {
        val output = setUpScenario()
        val job = MsrpReviewOutputJob(auditToken = output.auditToken)

        handler.handle(job)
        handler.handle(job)

        transactor.callPrimaryReadOnly { session ->
            val sourcePrice = ProductUniverseProductOptionPriceQueries.findByToken(session, output.differsPriceToken)
            assertThat(
                ProductUniverseProductOptionPriceQueries.findByProductOptionTokenAndCanonicalCrawlToken(
                    session = session,
                    productOptionToken = sourcePrice.productOptionToken,
                    canonicalCrawlToken = "${MsrpReviewCompletedReviewOutputTestScenario.DIFFERS_CANONICAL_CRAWL_TOKEN}_agent_review_overwrite",
                ),
            ).isNotNull()
        }
    }

    private fun setUpScenario(): MsrpReviewCompletedReviewOutputTestScenario.CompletedReviewOutput {
        return testScenarioRunner.setup(testScenarioFactory).completedReviewOutput
    }
}
