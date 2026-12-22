package com.faire.catalogs.persistence.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

data class ResetFbfOffboardedBrandOptionsJob(
    val brandToken: Token<BRAND>,
) : MqJob
