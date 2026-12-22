package com.faire.catalogs.pricing_parity.ingestion.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.MsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.DbBrandMsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.MsrpBatchRunOutcome
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.MsrpBatchRunStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.queries.BrandMsrpViolationBatchRunQueries
import com.faire.catalogs.settings.MsrpViolationIngestionSettings.ENABLE_MSRP_BATCH_RUN_HISTORY_261215
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpViolationBatchRunService @Inject constructor(
    private val transactor: Transactor,
    private val runFactory: DbBrandMsrpViolationBatchRun.Factory,
    private val settings: Settings,
) {
    fun findLatest(
        brandToken: Token<BRAND>,
        dagId: String,
    ): MsrpViolationBatchRun? = transactor.callPrimaryReadOnly { session ->
        BrandMsrpViolationBatchRunQueries.findLatestProcessed(session, brandToken, dagId)?.toRun()
    }

    fun record(
        brandToken: Token<BRAND>,
        dagId: String,
        run: MsrpViolationBatchRun,
        outcome: MsrpBatchRunOutcome,
    ) {
        val keepHistory = settings.get(ENABLE_MSRP_BATCH_RUN_HISTORY_261215)
        if (!keepHistory && outcome !is MsrpBatchRunOutcome.Processed) return

        transactor.callPrimary<Unit> { session ->
            val dbRun = BrandMsrpViolationBatchRunQueries.singleOrNullByRun(session, brandToken, dagId, run.runId)
            when {
                dbRun == null && !keepHistory -> recordLatestOnly(session, brandToken, dagId, run)
                dbRun == null -> runFactory.create(session, brandToken, dagId, run, outcome)
                dbRun.status == MsrpBatchRunStatus.READ_FAILED && outcome != MsrpBatchRunOutcome.Superseded -> {
                    dbRun.replaceRun(run, outcome)
                    session.update(dbRun)
                }
            }
        }
    }

    private fun recordLatestOnly(
        session: WriteSession,
        brandToken: Token<BRAND>,
        dagId: String,
        run: MsrpViolationBatchRun,
    ) {
        val dbLatest = BrandMsrpViolationBatchRunQueries.findLatestProcessed(session, brandToken, dagId)
        if (dbLatest != null && !run.runAt.isAfter(dbLatest.runAt)) return
        val legacyRun = if (dbLatest?.skippedCountByReason == null) {
            dbLatest
        } else {
            BrandMsrpViolationBatchRunQueries.findLatestProcessed(session, brandToken, dagId, legacyOnly = true)
        }
        if (legacyRun == null) {
            runFactory.create(session, brandToken, dagId, run)
        } else {
            legacyRun.replaceRun(run, outcome = null)
            session.update(legacyRun)
        }
    }
}
