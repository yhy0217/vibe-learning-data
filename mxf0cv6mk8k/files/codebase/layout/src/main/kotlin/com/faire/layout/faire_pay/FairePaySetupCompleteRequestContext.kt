package com.faire.layout.faire_pay

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.RetailerSessionData
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.FairePaySetupCompleteLayoutRequest

/**
 * The per-request values every Faire Pay "Setup complete" recommender needs before it can do any
 * work, resolved in one place so each `update()` short-circuits identically when any of them is
 * missing. Mirrors [com.faire.layout.home_feed.HomeFeedRequestContext]; unlike the home feed, this
 * page is a fixed one-shot render (not paginated), so there's no `pageNumber`.
 */
internal data class FairePaySetupCompleteRequestContext(
    val retailerToken: Token<RETAILER>,
    val retailerSessionData: RetailerSessionData,
    val requestId: String,
)

internal fun LayoutCompilerContext.resolveFairePaySetupCompleteRequestContext(): FairePaySetupCompleteRequestContext? {
    if (request !is FairePaySetupCompleteLayoutRequest) return null
    return FairePaySetupCompleteRequestContext(
        retailerToken = retailerTokenOptional ?: return null,
        retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return null,
        requestId = requestId ?: return null,
    )
}
