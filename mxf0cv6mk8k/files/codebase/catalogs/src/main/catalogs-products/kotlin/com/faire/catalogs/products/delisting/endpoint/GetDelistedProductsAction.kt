package com.faire.catalogs.products.delisting.endpoint

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.common.toValidatedRequiredToken
import com.faire.catalogs.persistence.delisting.queries.AdminDelistedProductQueries
import com.faire.common.TokenType.BRAND
import com.faire.core.Page
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.PaginationData
import com.faire.proto.data.UserRole
import com.faire.proto.product_delisting.DelistedProductsResponse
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

private const val DEFAULT_PAGE_SIZE = 50L

@Singleton
@TagProductArea(ProductArea.PRODUCT_DELISTING)
@OpenForTesting
internal class GetDelistedProductsAction @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {

    @Get("/api/catalogs/brands/{brand_token}/delisted-products")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @EndpointPriority(Priority.NORMAL)
    fun getPaginatedDelistedProducts(
        @PathParam("brand_token") brandTokenString: String,
        @QueryParam("page_number") requestPageNumber: Long?,
        @QueryParam("page_size") requestPageSize: Long?,
    ): DelistedProductsResponse {
        val brandToken = brandTokenString.toValidatedRequiredToken<BRAND>()
        if (!sessionDataProvider.getOrThrow().isEmployeeOrUserOf(brandToken)) throw unauthorized()

        val pageSize = requestPageSize ?: DEFAULT_PAGE_SIZE
        val pageNumber = requestPageNumber ?: 1

        val delistedProducts = transactor.callPrimaryReadOnly { session ->
            AdminDelistedProductQueries.findPaginatedDelistedProductsForBrand(
                session = session,
                brandToken = brandToken,
                pageNumber = pageNumber.toInt(),
                pageSize = pageSize.toInt(),
            ).mapResults { wireAdapter.toWire(it) }
        }
        return DelistedProductsResponse(
            brandToken = brandToken.id,
            delistedProductsWithReason = delistedProducts.results,
            paginationData = PaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
                totalResults = delistedProducts.totalCount,
                pageCount = Page.calculatePageCount(
                    totalResults = delistedProducts.totalCount,
                    pageSize = pageSize,
                ),
            ),
        )
    }
}
