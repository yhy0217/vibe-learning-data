// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.delisting

import com.faire.api.common.toValidatedRequiredToken
import com.faire.common.TokenType.BRAND
import com.faire.core.Page.Companion.calculatePageCount
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData.Companion.sessionException
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.PaginationData
import com.faire.proto.data.UserRole
import com.faire.proto.product_delisting.DelistedProductsResponse
import com.faire.proto.product_delisting.FetchDelistedProductsRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.ws.rs.Consumes
import javax.ws.rs.POST
import javax.ws.rs.Path
import javax.ws.rs.PathParam
import javax.ws.rs.Produces
import javax.ws.rs.core.MediaType

private const val DEFAULT_PAGE_SIZE = 50L

@Singleton
@Path("/api/brands/{brand_token}")
@TagProductArea(ProductArea.PRODUCT_DELISTING)
internal class BrandProductsDelistingApi @Inject constructor(
    private val productDelistingService: ProductDelistingService,
    private val sessionDataProvider: SessionDataProvider,
) {
    @POST
    @Path("/delisted-products")
    @UserSession(allowedRoles = [UserRole.MAKER])
    @EndpointPriority(Priority.NORMAL)
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @LogRequest
    fun getPaginatedDelistedProducts(
        @PathParam("brand_token") brandTokenString: String,
        request: FetchDelistedProductsRequest,
    ): DelistedProductsResponse {
        val brandToken = brandTokenString.toValidatedRequiredToken<BRAND>()
        if (!sessionDataProvider.getOrThrow().isEmployeeOrUserOf(brandToken)) throw sessionException()

        val pageSize = request.paginationData?.pageSize ?: DEFAULT_PAGE_SIZE
        val pageNumber = request.paginationData?.pageNumber ?: 1

        val delistedProducts = productDelistingService.getDelistedProductsForBrand(
            brandToken = brandToken,
            pageNumber = pageNumber,
            pageSize = pageSize,
        )
        return DelistedProductsResponse(
            brandToken = brandTokenString,
            delistedProductsWithReason = delistedProducts.results,
            paginationData = PaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
                totalResults = delistedProducts.totalCount,
                pageCount = calculatePageCount(
                    totalResults = delistedProducts.totalCount,
                    pageSize = pageSize,
                ),
            ),
        )
    }
}
