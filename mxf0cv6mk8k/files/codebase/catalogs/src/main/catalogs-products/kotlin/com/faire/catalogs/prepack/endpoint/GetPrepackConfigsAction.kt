package com.faire.catalogs.prepack.endpoint

import com.faire.catalogs.prepack.service.PrePackSizeRatiosProvider
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisGetPrePackConfigsBlockingServer
import com.faire.catalogs.proto.GetPrePackConfigsRequest
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.PrePackConfigsResponse
import com.faire.proto.data.PrePackSizeRatio
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PREPACKS)
@OpenForTesting
internal class GetPrepackConfigsAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val prePackSizeRatiosProvider: PrePackSizeRatiosProvider,
) : WebAction, CatalogsRPCServiceMigratingApisGetPrePackConfigsBlockingServer {

    // Endpoint used to auto-complete prepack size ratios in product editor based on maker's recent prepacks
    @Get("/api/catalogs/brand/pre-pack-configs")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.LOW)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.CUSTOMER_SUPPORT])
    fun getPrePackConfigs(): PrePackConfigsResponse {
        val brandToken = sessionDataProvider.getOrThrow().brandOrEditAsBrandToken ?: return PrePackConfigsResponse()

        val sizeRatios = prePackSizeRatiosProvider.getPrePackSizeRatiosForBrand(brandToken)
            .map { PrePackSizeRatio(ratios = it) }
        return PrePackConfigsResponse(sizeRatios = sizeRatios)
    }

    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.CUSTOMER_SUPPORT])
    @EndpointPriority(Priority.LOW)
    @LogRequest
    override fun GetPrePackConfigs(request: GetPrePackConfigsRequest): PrePackConfigsResponse {
        return getPrePackConfigs()
    }
}
