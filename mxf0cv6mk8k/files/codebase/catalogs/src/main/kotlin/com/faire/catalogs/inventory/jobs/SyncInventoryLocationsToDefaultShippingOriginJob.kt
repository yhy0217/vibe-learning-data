package com.faire.catalogs.inventory.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

internal data class SyncInventoryLocationsToDefaultShippingOriginJob(
    val brandToken: Token<BRAND>,
) : MqJob
