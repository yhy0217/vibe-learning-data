package com.faire.catalogs.product_based_collections.endpoint

import com.faire.api.ApiException
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.Response
import misk.web.ResponseBody
import misk.web.ResponseContentType
import misk.web.actions.WebAction

private const val PREFIX = "/api/catalogs/brand/{brand_token}/product-based-collections/bulk-add"

@Singleton
@TagProductArea(ProductArea.CORE_COLLECTIONS)
@OpenForTesting
internal class ProductBasedCollectionBulkAddAction @Inject constructor() : WebAction {
    @Deprecated("Use /api/catalogs/brand/{brand_token}/product-based-collections/bulk-add/products.xlsx instead")
    @Get("$PREFIX/products.csv")
    @ResponseContentType(ExtraMediaTypes.TEXT_CSV)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    fun downloadBulkAddProductsCsv(
        @Suppress("UnusedParameter") @PathParam("brand_token") requestBrandToken: String,
    ): Response<ResponseBody> {
        throw ApiException.notImplemented()
    }
}
