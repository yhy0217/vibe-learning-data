package com.faire.catalogs.pricing_parity.msrp_review.jobs

import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.core.jobqueue.MqJob

/**
 * Writes completed MSRP review verdicts back to product-universe price rows for the audit
 * identified by [auditToken], then advances it to [MsrpReviewAuditState.READY_FOR_BRAND].
 */
internal data class MsrpReviewOutputJob(
    val auditToken: Token<MSRP_REVIEW_AUDIT>,
) : MqJob
