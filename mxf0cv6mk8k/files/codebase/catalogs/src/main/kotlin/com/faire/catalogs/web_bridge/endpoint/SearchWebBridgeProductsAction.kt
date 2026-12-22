package com.faire.catalogs.web_bridge.endpoint

import com.faire.catalogs.proto.CatalogsRPCServiceSearchWebBridgeProductsBlockingServer
import com.faire.catalogs.proto.SearchWebBridgeProductsRpcRequest
import com.faire.catalogs.proto.SearchWebBridgeProductsRpcResponse
import com.faire.catalogs.web_bridge.service.search.WebBridgeElasticsearchSearcher
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class SearchWebBridgeProductsAction @Inject constructor(
    private val searcher: WebBridgeElasticsearchSearcher,
) : WebAction,
    CatalogsRPCServiceSearchWebBridgeProductsBlockingServer {

    @BackendAccess
    @EndpointPriority(Priority.LOW)
    @LogRequest
    override fun SearchWebBridgeProducts(
        request: SearchWebBridgeProductsRpcRequest,
    ): SearchWebBridgeProductsRpcResponse {
        val brandToken = requireNotNull(request.brandToken) { "brandToken is required" }
            .toToken<BRAND>()
        return searcher.search(brandToken, request)
    }
}
