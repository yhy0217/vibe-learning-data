package com.faire.catalogs.pricing_parity.banners.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

internal data class MsrpEgregiousPricingAlertBannerShowJob(
    val brandTokens: List<Token<BRAND>>,
) : MqJob
