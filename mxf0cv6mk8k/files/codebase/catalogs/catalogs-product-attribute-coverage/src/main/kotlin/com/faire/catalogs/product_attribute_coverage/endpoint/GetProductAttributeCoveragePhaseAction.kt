package com.faire.catalogs.product_attribute_coverage.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.product_attribute_coverage.service.ProductAttributeCoverageService
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisGetProductAttributeCoveragePhaseBlockingServer
import com.faire.catalogs.proto.GetProductAttributeCoveragePhaseRequest
import com.faire.catalogs.proto.GetProductAttributeCoveragePhaseResponse
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.FAIRE_PLUS)
@OpenForTesting
internal class GetProductAttributeCoveragePhaseAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val productAttributeCoverageService: ProductAttributeCoverageService,
) : WebAction, CatalogsRPCServiceMigratingApisGetProductAttributeCoveragePhaseBlockingServer {

    @BackendAccess
    @DoNotLogRequest
    @UserSession(allowedRoles = [UserRole.MAKER])
    @EndpointPriority(priority = Priority.NORMAL)
    override fun GetProductAttributeCoveragePhase(
        request: GetProductAttributeCoveragePhaseRequest,
    ): GetProductAttributeCoveragePhaseResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "brandToken is required"
        }
        sessionDataProvider.getOrThrow().checkUserOfBrand(brandToken)

        return GetProductAttributeCoveragePhaseResponse(
            phase = productAttributeCoverageService.getPhase(brandToken),
        )
    }
}
