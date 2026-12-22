package com.faire.catalogs.products.inventory_signals.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

internal data class MaybeRunBrandInventoryAlertDigestJob(
    val brandToken: Token<BRAND>,
) : MqJob
