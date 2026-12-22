package com.faire.catalogs.pricing_parity.brand_penalty.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

data class EvaluateRepeatViolatorJob(
    val brandToken: Token<BRAND>,
) : MqJob
