package com.faire.layout.actions

import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.layout.top_reordered.GetTopReorderedProductsRequest
import com.faire.layout.top_reordered.GetTopReorderedProductsResponse
import com.faire.layout.top_reordered.TopReorderedProductsFetcher
import com.faire.layout.top_reordered.TopReorderedProductsRequestParser
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BADGES)
@OpenForTesting
internal class GetTopReorderedProductsAction @Inject constructor(
    private val topReorderedProductsFetcher: TopReorderedProductsFetcher,
) : WebAction {
    @Post("/api/v3/layout/top-reordered-products")
    @UserSession(allowedRoles = [UserRole.ALL], optional = true)
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.NORMAL)
    @MonitorLatency
    @LogRequest
    fun getTopReorderedProducts(
        @RequestBody request: GetTopReorderedProductsRequest,
    ): GetTopReorderedProductsResponse =
        topReorderedProductsFetcher.fetch(request, TopReorderedProductsRequestParser.parse(request))
}
