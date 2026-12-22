package com.faire.catalogs.persistence.pricing_parity

import com.faire.api.hasCauseInstanceOf
import com.faire.api.isPersistenceException
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.MsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.DbBrandMsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.MsrpBatchRunOutcome
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.MsrpBatchRunStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.queries.BrandMsrpViolationBatchRunQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val DAG_ID = "mq_mispricing_targeting_policy"
private val RUN = MsrpViolationBatchRun(
    runId = "$DAG_ID/20261016T000000",
    runAt = DateTime.parse("2026-10-16T00:00:00.000Z"),
    ingestedAt = DateTime.parse("2026-10-16T00:30:00.123Z"),
    issueCount = 3,
    createdCount = 2,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class DbBrandMsrpViolationBatchRunTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var runFactory: DbBrandMsrpViolationBatchRun.Factory

    @Test
    fun `create round-trips a legacy run without reason counts`() {
        val brandToken = Token.generate<BRAND>()
        transactor.callPrimary { session -> runFactory.create(session, brandToken, DAG_ID, RUN) }

        transactor.callPrimaryReadOnly { session ->
            with(BrandMsrpViolationBatchRunQueries.findLatestProcessed(session, brandToken, DAG_ID)!!) {
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(dagId).isEqualTo(DAG_ID)
                assertThat(toRun()).isEqualTo(RUN)
                assertThat(status).isEqualTo(MsrpBatchRunStatus.PROCESSED)
                assertThat(skippedCountByReason).isNull()
                assertThat(isCreatedAtInitialized()).isTrue()
                assertThat(isUpdatedAtInitialized()).isTrue()
            }
        }
    }

    @Test
    fun `legacy inserts for the same brand and DAG conflict even with different run IDs`() {
        val brandToken = Token.generate<BRAND>()
        transactor.callPrimary { session -> runFactory.create(session, brandToken, DAG_ID, RUN) }
        val otherRun = RUN.copy(runId = "$DAG_ID/20261017T000000", runAt = RUN.runAt.plusDays(1))

        assertThatThrownBy {
            transactor.callPrimary { session -> runFactory.create(session, brandToken, DAG_ID, otherRun) }
        }.isPersistenceException().hasCauseInstanceOf<ConstraintViolationException>()
    }

    @Test
    fun `inserting a second audited row for the same brand, DAG and run ID is rejected`() {
        val brandToken = Token.generate<BRAND>()
        val outcome = MsrpBatchRunOutcome.Processed(mapOf(), mapOf(), cycleToken = null)
        transactor.callPrimary { session -> runFactory.create(session, brandToken, DAG_ID, RUN, outcome) }

        assertThatThrownBy {
            transactor.callPrimary { session -> runFactory.create(session, brandToken, DAG_ID, RUN, outcome) }
        }.isPersistenceException().hasCauseInstanceOf<ConstraintViolationException>()
    }
}
