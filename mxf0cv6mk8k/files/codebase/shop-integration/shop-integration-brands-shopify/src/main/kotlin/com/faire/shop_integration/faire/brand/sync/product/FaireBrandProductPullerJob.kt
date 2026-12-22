package com.faire.shop_integration.faire.brand.sync.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.syncjobs.jobs.SyncJob

internal interface ProductPullerJob : SyncJob<BRAND> {
    override val identifierToken: Token<BRAND>
    override val syncAll: Boolean
}

internal data class FaireBrandProductPullerJob(
    override val identifierToken: Token<BRAND>,
    override val syncAll: Boolean = false,
) : ProductPullerJob
