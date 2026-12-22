package com.faire.catalogs.pricing_parity.msrp_review.jobs

import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.MqJob

internal data class MsrpReviewRestartJob(
    val auditToken: Token<MSRP_REVIEW_AUDIT>,
    val reviewerToken: Token<USER>,
    val itemOpsComments: List<ReviewItemOpsComment>,
) : MqJob

internal data class ReviewItemOpsComment(
    val itemToken: Token<MSRP_REVIEW_ITEM>,
    val comment: String,
)
