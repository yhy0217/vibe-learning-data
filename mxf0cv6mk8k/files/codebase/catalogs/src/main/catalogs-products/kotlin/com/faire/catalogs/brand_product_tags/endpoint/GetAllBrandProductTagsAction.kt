package com.faire.catalogs.brand_product_tags.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.brand_product_tags.endpoint.GetAllBrandProductTagsApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisGetAllProductTagsBlockingServer
import com.faire.catalogs.proto.GetAllBrandProductTagsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.data.GetAllBrandProductTagsResponse
import com.faire.proto.data.PaginationData
import com.faire.proto.data.UserRole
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
@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
@OpenForTesting
internal class GetAllBrandProductTagsAction @Inject constructor(
    private val getAllBrandProductTagsApiHelper: GetAllBrandProductTagsApiHelper,
) : WebAction, CatalogsRPCServiceMigratingApisGetAllProductTagsBlockingServer {
    @Get("/api/catalogs/brand/{brandToken}/product/tags")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    fun getAllBrandProductTags(
        @PathParam("brandToken") brandToken: Token<BRAND>,
        @QueryParam("q") query: String?,
        @QueryParam("page") page: Int?,
        @QueryParam("pageSize") pageSize: Int?,
        @QueryParam("excludeProduct") excludeProduct: Token<PRODUCT>?,
    ): GetAllBrandProductTagsResponse {
        val paginationData = pageSize?.let { // page can be null, data doesn't make sense if size is null
            PaginationData(pageNumber = page?.toLong(), pageSize = pageSize.toLong())
        }

        return GetAllProductTags(
            GetAllBrandProductTagsRequest(
                brandToken = brandToken.id,
                query = query,
                paginationData = paginationData,
                excludedProductToken = excludeProduct?.id,
            ),
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @DoNotLogRequest
    override fun GetAllProductTags(request: GetAllBrandProductTagsRequest): GetAllBrandProductTagsResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "brandToken"
        }

        return getAllBrandProductTagsApiHelper.getAllBrandProductTags(
            brandToken = brandToken,
            query = request.query,
            page = request.paginationData?.pageNumber?.toInt(),
            pageSize = request.paginationData?.pageSize?.toInt(),
            excludeProduct = request.excludedProductToken?.toValidatedToken(),
        )
    }
}
