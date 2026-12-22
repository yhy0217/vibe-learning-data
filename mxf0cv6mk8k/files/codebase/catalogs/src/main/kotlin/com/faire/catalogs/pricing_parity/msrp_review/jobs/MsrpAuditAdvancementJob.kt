package com.faire.catalogs.pricing_parity.msrp_review.jobs

import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.core.jobqueue.MqJob

/**
 * Advances the MSRP review audit identified by [auditToken] through its state machine.
 *
 * Published once all initial reviews or QA reviews for the audit are complete.
 */
internal data class MsrpAuditAdvancementJob(
    val auditToken: Token<MSRP_REVIEW_AUDIT>,
) : MqJob
