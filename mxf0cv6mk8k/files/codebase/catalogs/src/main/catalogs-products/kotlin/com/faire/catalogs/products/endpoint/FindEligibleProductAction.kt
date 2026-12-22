package com.faire.catalogs.products.endpoint

import com.faire.catalogs.products.endpoint.FindEligibleProductApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisFindEligibleProductBlockingServer
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.FindEligibleProductRequest
import com.faire.proto.data.FindEligibleProductResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
@OpenForTesting
internal class FindEligibleProductAction @Inject constructor(
    private val findEligibleProductApiHelper: FindEligibleProductApiHelper,
) : WebAction, CatalogsRPCServiceMigratingApisFindEligibleProductBlockingServer {

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER])
    @EndpointPriority(Priority.LOW)
    @DoNotLogRequest
    override fun FindEligibleProduct(request: FindEligibleProductRequest): FindEligibleProductResponse {
        return findEligibleProductApiHelper.findEligibleProduct(request)
    }
}
