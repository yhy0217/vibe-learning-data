package com.faire.layout.home_feed

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.RetailerSessionData
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.HomeFeedLayoutRequest

/**
 * The per-request values every home feed recommender needs before it can do any work, resolved in
 * one place so each `update()` short-circuits identically when any of them is missing.
 */
internal data class HomeFeedRequestContext(
    val retailerToken: Token<RETAILER>,
    val retailerSessionData: RetailerSessionData,
    val requestId: String,
    val pageNumber: Int,
)

internal fun LayoutCompilerContext.resolveHomeFeedRequestContext(): HomeFeedRequestContext? {
    if (request !is HomeFeedLayoutRequest) return null
    return HomeFeedRequestContext(
        retailerToken = retailerTokenOptional ?: return null,
        retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return null,
        requestId = requestId ?: return null,
        pageNumber = pageNumber ?: 1,
    )
}
