package com.faire.catalogs.products.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.actions.definitions.GetSelectedProductTokensMigratingAction
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisGetSelectedProductTokensBlockingServer
import com.faire.catalogs.proto.GetSelectedProductTokensRequest
import com.faire.catalogs.proto.GetSelectedProductTokensResponse
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@OpenForTesting
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class GetSelectedProductTokensAction @Inject constructor(
    private val selectedProductTokensResolver: SelectedProductTokensResolver,
) : WebAction,
    GetSelectedProductTokensMigratingAction,
    CatalogsRPCServiceMigratingApisGetSelectedProductTokensBlockingServer {

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @EndpointPriority(priority = Priority.LOW)
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @EnableInputValidation
    @DoNotLogRequest
    override fun GetSelectedProductTokens(request: GetSelectedProductTokensRequest): GetSelectedProductTokensResponse {
        return getSelectedProductTokens(request)
    }

    @DoNotLogRequest
    override fun getSelectedProductTokens(request: GetSelectedProductTokensRequest): GetSelectedProductTokensResponse {
        return selectedProductTokensResolver.getSelectedProductTokens(request)
    }
}
