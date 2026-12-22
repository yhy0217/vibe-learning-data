package com.faire.catalogs.products.preorder.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

internal data class DeactivateExpiredPreorderProductsByBrandJob(
    val brandToken: Token<BRAND>,
) : MqJob
