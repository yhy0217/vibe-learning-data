package com.faire.carts.issues.auto_resolution

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.syncjobs.jobs.SyncJob

internal data class AutoResolutionJob(
    override val identifierToken: Token<BRAND_CART>,
) : SyncJob<BRAND_CART> {
    override val syncAll: Boolean = false
}
