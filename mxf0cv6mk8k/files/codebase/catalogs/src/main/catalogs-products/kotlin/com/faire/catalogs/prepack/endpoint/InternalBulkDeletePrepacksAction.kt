package com.faire.catalogs.prepack.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.prepack.service.PrepackManager
import com.faire.catalogs.proto.CatalogsRPCServiceInternalBulkDeletePrepacksBlockingServer
import com.faire.catalogs.proto.InternalBulkDeletePrepacksRequest
import com.faire.catalogs.proto.InternalBulkDeletePrepacksResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.PREPACKS)
internal class InternalBulkDeletePrepacksAction @Inject constructor(
    private val prepackManager: PrepackManager,
) :
    WebAction, CatalogsRPCServiceInternalBulkDeletePrepacksBlockingServer {

    @BackendAccess
    @LogRequest
    override fun InternalBulkDeletePrepacks(
        request: InternalBulkDeletePrepacksRequest,
    ): InternalBulkDeletePrepacksResponse {
        prepackManager.bulkDeletePrepacks(
            request.prepackTokens.map { it.toValidatedToken() },
        )

        return InternalBulkDeletePrepacksResponse()
    }
}
