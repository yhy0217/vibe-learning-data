package com.faire.catalogs.products.endpoint

import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.requireRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.endpoint.GetBrandProductsApiHelper
import com.faire.catalogs.products.service.PreorderSyncClassifiedOptionsService
import com.faire.catalogs.products.service.toClassifiedAfter
import com.faire.core.Page
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.product.GetBrandPreorderSyncClassifiedOptionsResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val MAX_PAGE_SIZE = 1_000L

@Singleton
@TagProductArea(ProductArea.PREORDERS)
@OpenForTesting
internal class GetBrandPreorderSyncClassifiedOptionsAction @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val preorderSyncClassifiedOptionsService: PreorderSyncClassifiedOptionsService,
) : WebAction {
    @Get("/api/catalogs/brand/preorder-sync/classified-options")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @EndpointPriority(Priority.LOW)
    @LogRequest
    fun getBrandPreorderSyncClassifiedOptions(
        @QueryParam("pageNumber") pageNumberParam: Long?,
        @QueryParam("pageSize") pageSizeParam: Long?,
        @QueryParam("classificationLastUpdatedAt") classificationLastUpdatedAt: Long?,
    ): GetBrandPreorderSyncClassifiedOptionsResponse {
        val brandToken = sessionDataProvider.getOrThrow().brandOrEditAsBrandToken
            ?: throw forbidden()
        val pageNumber = pageNumberParam ?: GetBrandProductsApiHelper.DEFAULT_PRODUCT_PAGE_NUMBER
        val pageSize = pageSizeParam ?: GetBrandProductsApiHelper.DEFAULT_PRODUCT_PAGE_SIZE
        requireRequest(pageNumber in 1L..Int.MAX_VALUE.toLong()) { "pageNumber must be between 1 and ${Int.MAX_VALUE}" }
        requireRequest(pageSize in 1..MAX_PAGE_SIZE) { "pageSize must be between 1 and $MAX_PAGE_SIZE" }

        val result = preorderSyncClassifiedOptionsService.getProducts(
            brandToken = brandToken,
            classifiedAfter = classificationLastUpdatedAt.toClassifiedAfter(),
            pageNumber = pageNumber.toInt(),
            pageSize = pageSize.toInt(),
        )

        return GetBrandPreorderSyncClassifiedOptionsResponse(
            paginationData = Page.buildPaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
                totalResults = result.totalResults,
            ),
            products = result.products,
            classifiedOptionTokens = result.classifiedOptionTokens.map { it.id },
        )
    }
}
