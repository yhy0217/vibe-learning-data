package com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.queries

import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.DbBrandMsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.DbBrandMsrpViolationBatchRunTable
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.MsrpBatchRunStatus
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object BrandMsrpViolationBatchRunQueries {
    fun findLatestProcessed(
        session: ReadSession,
        brandToken: Token<BRAND>,
        dagId: String,
        legacyOnly: Boolean = false,
    ): DbBrandMsrpViolationBatchRun? {
        return session.createYawnCriteria(DbBrandMsrpViolationBatchRunTable) { runs ->
            addEq(runs.brandToken, brandToken)
            addEq(runs.dagId, dagId)
            addEq(runs.status, MsrpBatchRunStatus.PROCESSED)
            if (legacyOnly) addIsNull(runs.skippedCountByReason)
            orderDesc(runs.runAt)
            orderDesc(runs.runId)
        }.first()
    }

    fun singleOrNullByRun(
        session: ReadSession,
        brandToken: Token<BRAND>,
        dagId: String,
        runId: String,
    ): DbBrandMsrpViolationBatchRun? {
        return session.createYawnCriteria(DbBrandMsrpViolationBatchRunTable) { runs ->
            addEq(runs.brandToken, brandToken)
            addEq(runs.dagId, dagId)
            addEq(runs.runId, runId)
        }.uniqueResult()
    }
}
