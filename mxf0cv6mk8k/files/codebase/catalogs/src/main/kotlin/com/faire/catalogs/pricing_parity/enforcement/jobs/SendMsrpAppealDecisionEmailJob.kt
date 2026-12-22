package com.faire.catalogs.pricing_parity.enforcement.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

internal data class SendMsrpAppealDecisionEmailJob(
    val brandToken: Token<BRAND>,
) : MqJob
