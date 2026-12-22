package com.faire.catalogs.products.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisBatchUpdateProductResultsBlockingServer
import com.faire.catalogs.proto.MigratingBatchUpdateProductResultRequest
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.external.BatchOperationService
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.data.UserRole
import com.faire.proto.external.api.GetBatchOperationResultsResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class BatchUpdateProductResultsAction @Inject constructor(
    private val batchOperationService: BatchOperationService,
) : WebAction, CatalogsRPCServiceMigratingApisBatchUpdateProductResultsBlockingServer {

    @Get("/api/catalogs/product/{brand_token}/batch-update/{token}/results")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_BATCH_OPERATIONS])
    fun getResults(
        @PathParam("token") token: String,
        @QueryParam("page") requestedPage: Int?,
        @QueryParam("pageSize") requestedPageSize: Int?,
        @QueryParam("completedOnly") completedOnly: Boolean?,
    ): GetBatchOperationResultsResponse {
        return batchOperationService.getPaginatedResults(
            operationToken = token.toToken(),
            requestedPage = requestedPage,
            requestedPageSize = requestedPageSize,
            completedOnly = completedOnly,
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_BATCH_OPERATIONS])
    @LogRequest
    override fun BatchUpdateProductResults(
        request: MigratingBatchUpdateProductResultRequest,
    ): GetBatchOperationResultsResponse {
        val batchToken = requireNotNull(request.token)

        return getResults(
            token = batchToken,
            requestedPage = request.requestedPage,
            requestedPageSize = request.requestedPageSize,
            completedOnly = request.completedOnly,
        )
    }
}
