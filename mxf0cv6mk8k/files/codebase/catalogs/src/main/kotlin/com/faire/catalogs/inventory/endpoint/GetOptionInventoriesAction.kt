package com.faire.catalogs.inventory.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.actions.definitions.inventory.GetOptionInventoriesMigratingAction
import com.faire.catalogs.inventory.products.endpoint.GetOptionInventoriesApiHelper
import com.faire.catalogs.proto.inventory.CatalogsMigratingInventoryApiRPCServiceGetOptionInventoriesBlockingServer
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.INVENTORY
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.data.GetOptionInventoriesRequest
import com.faire.proto.data.GetOptionInventoriesResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.Deadline
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import java.util.concurrent.TimeUnit

@Singleton
@TagProductArea(INVENTORY)
@OpenForTesting
internal class GetOptionInventoriesAction @Inject constructor(
    private val getOptionInventoriesApiHelper: GetOptionInventoriesApiHelper,
) : WebAction,
    GetOptionInventoriesMigratingAction,
    CatalogsMigratingInventoryApiRPCServiceGetOptionInventoriesBlockingServer {

    @Post("/api/catalogs/product-inventory/options")
    @Deadline(1, TimeUnit.MINUTES)
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @DoNotLogRequest
    override fun getOptionInventories(
        @RequestBody request: GetOptionInventoriesRequest,
    ): GetOptionInventoriesResponse {
        return getOptionInventoriesApiHelper.getOptionInventories(
            request = request,
        )
    }

    @BackendAccess
    @Deadline(1, TimeUnit.MINUTES)
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @DoNotLogRequest
    override fun GetOptionInventories(request: GetOptionInventoriesRequest): GetOptionInventoriesResponse {
        return getOptionInventories(request)
    }
}
