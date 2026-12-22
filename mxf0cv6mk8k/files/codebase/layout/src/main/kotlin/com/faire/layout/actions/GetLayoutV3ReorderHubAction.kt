package com.faire.layout.actions

import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.GetReorderHubPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetReorderHubPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetReorderHubPageSDUIViewLayoutResponse
import com.faire.proto.data.GetReorderHubSDUIFiltersRequest
import com.faire.proto.data.GetReorderHubSDUIFiltersResponse
import com.faire.proto.data.UserRole
import com.faire.reorder_hub.ReorderHubFetcher
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val REORDER_HUB_FILTERED_COMPONENTS_PATH = "/api/v3/layout/reorder-hub/filtered-components"

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.REORDER_HUB)
internal class GetLayoutV3ReorderHubAction @Inject constructor(
    private val reorderHubFetcher: ReorderHubFetcher,
) : WebAction {
    @Get("/api/v3/layout/reorder-hub/view-layout")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    fun getReorderHubViewLayout(): GetReorderHubPageSDUIViewLayoutResponse {
        val viewLayout = reorderHubFetcher.getViewLayout()
        return GetReorderHubPageSDUIViewLayoutResponse(viewLayout = viewLayout)
    }

    @Post(REORDER_HUB_FILTERED_COMPONENTS_PATH)
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @DoNotLogRequest
    fun getReorderHubFilteredComponents(
        @RequestBody request: GetReorderHubPageSDUIFilteredComponentsRequest,
    ): GetReorderHubPageSDUIFilteredComponentsResponse {
        return reorderHubFetcher.getFilteredComponents(
            impressionPath = REORDER_HUB_FILTERED_COMPONENTS_PATH,
            request = request,
        )
    }

    @Post("/api/v3/layout/reorder-hub/filters")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @DoNotLogRequest
    fun getReorderHubFilterSections(
        @RequestBody request: GetReorderHubSDUIFiltersRequest,
    ): GetReorderHubSDUIFiltersResponse {
        return reorderHubFetcher.getFilters(request)
    }
}
