package com.faire.layout.actions

import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.flash_sales.FlashSalesPageFetcher
import com.faire.proto.data.FlashSalesSearchRequest.FlashSalesSearchSource
import com.faire.proto.data.GetFlashSalesPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetFlashSalesPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetFlashSalesPageSDUIFiltersRequest
import com.faire.proto.data.GetFlashSalesPageSDUIFiltersResponse
import com.faire.proto.data.GetFlashSalesPageSDUIViewLayoutResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.FLASH_SALES)
internal class GetLayoutV3FlashSalesAction @Inject constructor(
    private val flashSalesPageFetcher: FlashSalesPageFetcher,
) : WebAction {
    @Get("/api/v3/layout/flash-sales/view-layout")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    fun getFlashSalesViewLayout(
        @QueryParam("query") query: String?,
        @QueryParam("source") source: FlashSalesSearchSource? = null,
    ): GetFlashSalesPageSDUIViewLayoutResponse {
        val viewLayout = flashSalesPageFetcher.getViewLayout(query = query, source = source)
        return GetFlashSalesPageSDUIViewLayoutResponse(viewLayout = viewLayout)
    }

    @Post("/api/v3/layout/flash-sales/filtered-components")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @DoNotLogRequest
    fun getFlashSalesFilteredComponents(
        @RequestBody request: GetFlashSalesPageSDUIFilteredComponentsRequest,
    ): GetFlashSalesPageSDUIFilteredComponentsResponse {
        return flashSalesPageFetcher.getFilteredComponents(request)
    }

    @Post("/api/v3/layout/flash-sales/filters")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @DoNotLogRequest
    fun getFlashSalesFilterSections(
        @RequestBody request: GetFlashSalesPageSDUIFiltersRequest,
    ): GetFlashSalesPageSDUIFiltersResponse {
        return flashSalesPageFetcher.getFilters(request)
    }
}
