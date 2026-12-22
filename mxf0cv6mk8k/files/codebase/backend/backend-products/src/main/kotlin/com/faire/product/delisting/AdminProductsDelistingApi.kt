// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.delisting

import com.faire.api.DoNotMarkAsUnused
import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.persistence.pagination.toPaginationData
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.SortOrder
import com.faire.proto.data.UserRole
import com.faire.proto.product_delisting.AdminDelistedProductsResponse
import com.faire.proto.product_delisting.AdminGetDelistedProductsRequest
import com.faire.proto.product_delisting.DelistProductsRequest
import com.faire.proto.product_delisting.DelistProductsResponse
import com.faire.proto.product_delisting.DelistedProduct
import com.faire.proto.product_delisting.GetReportingPartiesResponse
import com.faire.proto.product_delisting.RelistProductsRequest
import com.faire.proto.product_delisting.RelistProductsResponse
import com.faire.yawn.pagination.PageNumber
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.ws.rs.Consumes
import javax.ws.rs.GET
import javax.ws.rs.POST
import javax.ws.rs.Path
import javax.ws.rs.PathParam
import javax.ws.rs.Produces
import javax.ws.rs.QueryParam
import javax.ws.rs.core.MediaType

private const val DEFAULT_PAGE_NUMBER = 1L
private const val DEFAULT_PAGE_SIZE = 20L

@Singleton
@Path("/api/products")
@TagProductArea(ProductArea.PRODUCT_DELISTING)
internal class AdminProductsDelistingApi @Inject constructor(
    private val productDelistingService: ProductDelistingService,
    private val sessionDataProvider: SessionDataProvider,
    private val delistedProductsForBrandFetcher: DelistedProductsForBrandFetcher,
) {
    @POST
    @Path("/delist")
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.RISK_OPS])
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @EndpointPriority(Priority.NORMAL)
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_PRODUCTS])
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.INFREQUENTLY_USED_ONE_YEAR)
    @DoNotLogRequest
    fun delistProducts(request: DelistProductsRequest): DelistProductsResponse {
        val validatedRequest = AdminDelistProductsRequestValidator.validateDelistRequest(request)

        productDelistingService.bulkDelistProducts(
            productTokens = validatedRequest.productTokens,
            brandToken = validatedRequest.brandToken,
            delistingUserToken = sessionDataProvider.getOrThrow().userToken!!,
            delistReason = validatedRequest.delistReason,
            comment = request.comment,
            shouldValidateBatchSize = true,
            partialReportingParty = validatedRequest.reportingParty,
            shouldValidateNotDelisted = true,
        )

        return DelistProductsResponse()
    }

    @POST
    @Path("/relist")
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.RISK_OPS])
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @EndpointPriority(Priority.NORMAL)
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_PRODUCTS])
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.INFREQUENTLY_USED_ONE_YEAR)
    @DoNotLogRequest
    fun relistProducts(request: RelistProductsRequest): RelistProductsResponse {
        val validatedRequest = AdminDelistProductsRequestValidator.validateRelistRequest(request)

        productDelistingService.bulkRelistProducts(
            productTokens = validatedRequest.productTokens,
            brandToken = validatedRequest.brandToken,
            relistingUserToken = sessionDataProvider.getOrThrow().userToken!!,
            comment = request.comment,
            shouldValidateBatchSize = true,
        )

        return RelistProductsResponse()
    }

    @GET
    @Path("/delisted-products/{brand_token}/get")
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.RISK_OPS])
    @Produces(MediaType.APPLICATION_JSON)
    @EndpointPriority(Priority.NORMAL)
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_PRODUCTS])
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.INFREQUENTLY_USED_ONE_YEAR)
    fun getDelistedProducts(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @QueryParam("page_number") pageNumber: Long?,
        @QueryParam("page_size") pageSize: Long?,
        @QueryParam("query") query: String?,
        @QueryParam("reason_filter") reasonFilter: DelistedProduct.Reason?,
        @QueryParam("sort_by") sortBy: AdminGetDelistedProductsRequest.SortBy?,
        @QueryParam("sort_order") sortOrder: SortOrder?,
    ): AdminDelistedProductsResponse {
        val actualPageNumber = pageNumber ?: DEFAULT_PAGE_NUMBER
        val actualPageSize = pageSize ?: DEFAULT_PAGE_SIZE
        val results = delistedProductsForBrandFetcher.getDelistedProductsForBrand(
            brandToken = brandToken,
            pageNumber = actualPageNumber.toInt(),
            pageSize = actualPageSize.toInt(),
            query = query,
            reasonFilter = reasonFilter,
            sortBy = sortBy,
            sortOrder = sortOrder,
        )

        return AdminDelistedProductsResponse(
            delistedProductsWithReason = results.results,
            paginationData = results.createPaginationData(actualPageNumber, actualPageSize),
        )
    }

    @Docs(
        """
    Get reporting parties from previously product delisting submissions, sorted in ascending alphabetical order by name.
    A `query` parameter of min-length 3 is required and is used to filter reporting party results by name.
    """,
    )
    @GET
    @Path("/reporting-parties")
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.RISK_OPS])
    @Produces(MediaType.APPLICATION_JSON)
    @EndpointPriority(Priority.NORMAL)
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_PRODUCTS])
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.INFREQUENTLY_USED_ONE_YEAR)
    fun getReportingParties(
        @QueryParam("query") query: String?,
        @QueryParam("pageNumber") pageNumberParam: Long?,
        @QueryParam("pageSize") pageSizeParam: Long?,
    ): GetReportingPartiesResponse {
        val pageNumber = pageNumberParam ?: DEFAULT_PAGE_NUMBER
        val pageSize = pageSizeParam ?: DEFAULT_PAGE_SIZE
        val validatedQuery = AdminDelistProductsRequestValidator.validateGetReportingPartyRequestQuery(query)

        val page = PageNumber.oneIndexed(pageNumber) / pageSize
        val reportingParties = productDelistingService.findReportingPartiesByPartialName(
            partialName = validatedQuery,
            page = page,
        )

        return GetReportingPartiesResponse(
            reportingParties = reportingParties.results,
            paginationData = reportingParties.toPaginationData(),
        )
    }
}
