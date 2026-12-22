package com.faire.catalogs.pricing_parity.enforcement.jobs

import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

internal data class SendMsrpEnforcementEmailJob(
    val brandToken: Token<BRAND>,
    val emailType: MsrpEnforcementEmailType,
) : MqJob
