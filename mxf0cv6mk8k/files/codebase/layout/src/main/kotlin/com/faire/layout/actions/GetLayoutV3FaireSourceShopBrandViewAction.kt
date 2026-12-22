package com.faire.layout.actions

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.faire_source.FaireSourceShopBrandFetcher
import com.faire.faire_source.FaireSourceShopPageComposer
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_SHOP_PAGE_SIZE
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver.Pagination
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.GetFaireSourceShopPageBrandFilteredComponentsRequest
import com.faire.proto.data.GetFaireSourceShopPageBrandFilteredComponentsResponse
import com.faire.proto.data.GetFaireSourceShopPageBrandFiltersRequest
import com.faire.proto.data.GetFaireSourceShopPageBrandFiltersResponse
import com.faire.proto.data.GetFaireSourceShopPageBrandRefinementsRequest
import com.faire.proto.data.GetFaireSourceShopPageBrandRefinementsResponse
import com.faire.proto.data.GetFaireSourceShopPageBrandViewLayoutResponse
import com.faire.proto.data.UserRole
import com.faire.search.client.utils.RequestPaginationData
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import com.faire.proto.data.RequestPaginationData as ProtoRequestPaginationData

/**
 * Brand-view endpoints for the Faire Source shop page.
 *
 * The shop can render either brand tiles or product tiles.
 * We keep separate actions because the product view has different search/filtering logic
 * and we want layout components to remain free to diverge.
 */
@Singleton
@OpenForTesting
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GetLayoutV3FaireSourceShopBrandViewAction @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val brandFetcher: FaireSourceShopBrandFetcher,
    private val pageComposer: FaireSourceShopPageComposer,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) : WebAction {

    @Get("/api/v3/layout/faire-source-shop/brand-view-layout")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    fun getFaireSourceShopBrandViewLayout(): GetFaireSourceShopPageBrandViewLayoutResponse {
        val viewLayout = pageComposer.getViewLayout(
            sessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()),
            displayPageType = DisplayPageType.FAIRE_SOURCE_SHOP_BRAND_VIEW,
        )
        return GetFaireSourceShopPageBrandViewLayoutResponse(viewLayout = viewLayout)
    }

    @Post("/api/v3/layout/faire-source-shop/brand-filtered-components")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @LogRequest
    fun getFaireSourceShopBrandFilteredComponents(
        @RequestBody request: GetFaireSourceShopPageBrandFilteredComponentsRequest,
    ): GetFaireSourceShopPageBrandFilteredComponentsResponse {
        val retailerToken = sessionDataProvider.getOrThrow().retailerToken
            ?: throw unauthorized("No retailer token found")
        val isMobileApp = actionScopedRequestInformation.getOrThrow().isMobileApp

        val pagination = resolveFaireSourceShopPagination(
            requestedPageNumber = request.paginationData?.pageNumber,
            requestedPageSize = request.paginationData?.pageSize,
        )
        val paginationData = RequestPaginationData(
            pageNumber = pagination.pageNumber,
            pageSize = pagination.pageSize,
        )

        return brandFetcher.getBrandViewFilteredComponents(
            originalRequest = request.copy(
                paginationData = ProtoRequestPaginationData(
                    pageNumber = pagination.pageNumber,
                    pageSize = pagination.pageSize,
                ),
            ),
            requestPath = "/api/v3/layout/faire-source-shop/brand-filtered-components",
            retailerToken = retailerToken,
            paginationData = paginationData,
            useExpandedTemplate = pagination.useExpandedTemplate,
            filterKeys = request.filterKeys,
            isMobileApp = isMobileApp,
        )
    }

    @Post("/api/v3/layout/faire-source-shop/brand-filters")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @LogRequest
    fun getFaireSourceShopBrandFilters(
        @RequestBody request: GetFaireSourceShopPageBrandFiltersRequest,
    ): GetFaireSourceShopPageBrandFiltersResponse {
        val retailerToken = sessionDataProvider.getOrThrow().retailerToken
            ?: throw unauthorized("No retailer token found")

        return brandFetcher.getBrandFilters(
            retailerToken = retailerToken,
            filterKeys = request.filterKeys,
        )
    }

    @Post("/api/v3/layout/faire-source-shop/brand-refinements")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @LogRequest
    @EnableInputValidation
    fun getFaireSourceShopBrandRefinements(
        @RequestBody request: GetFaireSourceShopPageBrandRefinementsRequest,
    ): GetFaireSourceShopPageBrandRefinementsResponse {
        val retailerToken = sessionDataProvider.getOrThrow().retailerToken
            ?: throw unauthorized("No retailer token found")

        return brandFetcher.getBrandRefinements(
            retailerToken = retailerToken,
            filterKeys = request.filterKeys,
        )
    }

    private fun resolveFaireSourceShopPagination(
        requestedPageNumber: Long?,
        requestedPageSize: Long?,
    ): Pagination = FaireSourceShopPageSizeResolver.resolve(
        requestedPageNumber = requestedPageNumber,
        requestedPageSize = requestedPageSize,
        defaultPageSize = settings.get(FAIRE_SOURCE_SHOP_PAGE_SIZE),
    )
}
