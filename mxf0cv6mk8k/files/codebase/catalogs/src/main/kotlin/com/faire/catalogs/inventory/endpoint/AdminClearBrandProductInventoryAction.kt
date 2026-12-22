package com.faire.catalogs.inventory.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.actions.definitions.inventory.AdminClearBrandProductInventoryMigratingAction
import com.faire.catalogs.inventory.api.ProductInventoryManager
import com.faire.catalogs.proto.inventory.AdminClearBrandInventoryRequest
import com.faire.catalogs.proto.inventory.AdminClearBrandInventoryResponse
import com.faire.catalogs.proto.inventory.CatalogsMigratingInventoryApiRPCServiceAdminClearBrandInventoryBlockingServer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.INVENTORY
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Delete
import misk.web.PathParam
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private val adminClearBrandInventoryResponse = AdminClearBrandInventoryResponse()

@TagProductArea(INVENTORY)
@OpenForTesting
@Singleton
internal class AdminClearBrandProductInventoryAction @Inject constructor(
    private val productInventoryManager: ProductInventoryManager,
) : WebAction,
    AdminClearBrandProductInventoryMigratingAction,
    CatalogsMigratingInventoryApiRPCServiceAdminClearBrandInventoryBlockingServer {

    @Delete("/api/catalogs/admin/brand/{brandToken}/all-products/inventory")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_MANAGE_PRODUCT_INVENTORY])
    @LogRequest
    override fun clearBrandProductInventory(@PathParam brandToken: Token<BRAND>): AdminClearBrandInventoryResponse {
        return AdminClearBrandInventory(
            request = AdminClearBrandInventoryRequest(brandToken = brandToken.id),
        )
    }

    @BackendAccess
    @LogRequest
    override fun AdminClearBrandInventory(request: AdminClearBrandInventoryRequest): AdminClearBrandInventoryResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "brandToken"
        }
        productInventoryManager.resetInStockInventoryToUntracked(brandToken)

        return adminClearBrandInventoryResponse
    }
}
