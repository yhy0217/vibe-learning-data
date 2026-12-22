package com.faire.catalogs.prepack.endpoint

import com.faire.catalogs.prepack.endpoint.PrepackCreateApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisCreateOrUpdatePrepackBatchBlockingServer
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.BatchUpdateProductCollectionsRequest
import com.faire.proto.data.BatchUpdateProductCollectionsResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PREPACKS)
@OpenForTesting
internal class CreateOrUpdatePrepackBatchAction @Inject constructor(
    private val prepackCreateApiHelper: PrepackCreateApiHelper,
) : WebAction, CatalogsRPCServiceMigratingApisCreateOrUpdatePrepackBatchBlockingServer {

    @Post("/api/catalogs/product-collection/batch")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    @EndpointPriority(Priority.CRITICAL)
    @LogRequest
    fun createOrUpdatePrepackBatch(
        @RequestBody request: BatchUpdateProductCollectionsRequest,
    ): BatchUpdateProductCollectionsResponse {
        return prepackCreateApiHelper.createOrUpdatePrepackBatch(request)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    override fun CreateOrUpdatePrepackBatch(
        request: BatchUpdateProductCollectionsRequest,
    ): BatchUpdateProductCollectionsResponse {
        return createOrUpdatePrepackBatch(request)
    }
}
