package com.faire.catalogs.pricing_parity.issue_cycle.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

data class RefreshBrandPricingIssueCycleJob(
    val brandToken: Token<BRAND>,
) : MqJob
