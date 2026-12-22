package com.faire.catalogs.products

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.external.BatchOperationService
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.external.api.GetBatchOperationResultsResponse
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * This is a test-only action to get batch operation results. This is just to make it easier to port tests from backend.
 */
@Singleton
@TagProductArea(ProductArea.TEST)
@OpenForTesting
internal class GetBatchResultsAction @Inject constructor(
    private val batchOperationService: BatchOperationService,
) : WebAction {
    @Get("/test/v1/batch-operations/{token}/results")
    @EndpointPriority(Priority.LOW)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(
        allowedRoles = [
            UserRole.MAKER,
            UserRole.RETAILER,
            UserRole.MAKER_EDITOR,
            UserRole.ADMIN,
        ],
    )
    @RequiredCapabilities([CapabilityEnum.READ_BATCH_OPERATIONS])
    fun getBatchResults(
        @PathParam("token") token: String,
        @QueryParam("page") page: Int?,
        @QueryParam("pageSize") pageSize: Int?,
        @QueryParam("completedOnly") completedOnly: Boolean?,
    ): GetBatchOperationResultsResponse {
        return batchOperationService.getPaginatedResults(
            operationToken = token.toToken(),
            requestedPage = page,
            requestedPageSize = pageSize,
            completedOnly = completedOnly,
        )
    }
}
