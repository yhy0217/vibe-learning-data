package com.faire.layout.actions

import com.faire.api.DarkReads
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetSearchRelatedQueriesRequest
import com.faire.proto.data.GetSearchRelatedQueriesResponse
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
@TagProductArea(ProductArea.SEARCH)
@OpenForTesting
internal class GetLayoutV3SearchRecentlyViewedAction @Inject constructor() : WebAction {
    @Suppress("unused")
    @Post("/api/v3/layout/related-search-queries")
    @DarkReads
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.NORMAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @DoNotLogRequest
    fun apiGetRelatedSearchQueries(
        @RequestBody request: GetSearchRelatedQueriesRequest,
    ): GetSearchRelatedQueriesResponse {
        // Delete after client side clean up.
        return GetSearchRelatedQueriesResponse()
    }
}
