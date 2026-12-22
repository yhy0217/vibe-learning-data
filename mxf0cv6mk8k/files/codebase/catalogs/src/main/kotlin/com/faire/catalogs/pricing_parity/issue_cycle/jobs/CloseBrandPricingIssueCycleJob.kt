package com.faire.catalogs.pricing_parity.issue_cycle.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.core.jobqueue.MqJob

data class CloseBrandPricingIssueCycleJob(
    val cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
) : MqJob
