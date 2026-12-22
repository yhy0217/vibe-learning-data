package com.faire.layout.actions

import com.faire.api.requireRequestNotNull
import com.faire.brand_view.BrandViewAboutResponse
import com.faire.brand_view.BrandViewHeaderResponse
import com.faire.brand_view.GetShippingDetailsForAddressResponse
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.layout.actions.logged_out.GetLayoutV3LoggedOutAction
import com.faire.layout.actions.seo.DiscoverPageAction
import com.faire.layout.brand_page.logged_in.brand_page_shipping_details.endpoint.GetLayoutV3BrandPageShippingDetailsAction
import com.faire.layout.services.GetBrandPageAboutRequest
import com.faire.layout.services.GetBrandPageHeaderRequest
import com.faire.layout.services.GetBrandPageSDUIRequest
import com.faire.layout.services.GetBrandPageShippingDetailsRequest
import com.faire.layout.services.GetBrowsePageByPlacementRequest
import com.faire.layout.services.GetBrowsePageRequest
import com.faire.layout.services.GetBrowseTabSDUIRequest
import com.faire.layout.services.GetCartListSDUIRequest
import com.faire.layout.services.GetCategoryPageNavigationTreeRequest
import com.faire.layout.services.GetHomepageSDUIRequest
import com.faire.layout.services.GetLayoutServiceSDUIFilteredComponentsRequest
import com.faire.layout.services.GetLayoutServiceSDUIFiltersRequest
import com.faire.layout.services.GetProductDetailPageRequest
import com.faire.layout.services.GetProductPromoMessagesRequest
import com.faire.layout.services.GetSeeMoreRequest
import com.faire.layout.services.LayoutServiceRPCBlockingServer
import com.faire.misk.authentication.AnyServiceAccess
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.BrandPageLayoutResponse
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.CategoryPageLayoutResponse
import com.faire.proto.data.DiscoverPageFilteredSectionsRequest
import com.faire.proto.data.DiscoverPageFilteredSectionsResponse
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.DiscoverPageLayoutResponse
import com.faire.proto.data.GetLoggedOutRelatedSearchContentRequest
import com.faire.proto.data.GetLoggedOutRelatedSearchContentResponse
import com.faire.proto.data.GetSDUIFilteredComponentsResponse
import com.faire.proto.data.GetSDUIFiltersResponse
import com.faire.proto.data.GetSearchPageProductTilesRequest
import com.faire.proto.data.GetSearchPageProductTilesResponse
import com.faire.proto.data.NavigationTree
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ProductPageLayoutResponse
import com.faire.proto.data.ProductPageMoreFromBrandWithLeanResponse
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
@OpenForTesting
internal class GetLayoutV3Action @Inject constructor(
    private val getLayoutV3LoggedOutAction: GetLayoutV3LoggedOutAction,
    private val getLayoutV3HomepageAction: GetLayoutV3HomepageAction,
    private val getLayoutV3BrowseTabAction: GetLayoutV3BrowseTabAction,
    private val getLayoutV3CartAction: GetLayoutV3CartAction,
    private val getLayoutV3SeeMoreAction: GetLayoutV3SeeMoreAction,
    private val layoutBrowseAndCategoryPageAction: LayoutBrowseAndCategoryPageAction,
    private val discoverPageAction: DiscoverPageAction,
    private val getLayoutV3BrandPageLayoutAction: GetLayoutV3BrandPageLayoutAction,
    private val getLayoutV3ProductPageLayoutAction: GetLayoutV3ProductPageLayoutAction,
    private val getProductDetailPageAction: GetProductDetailPageAction,
    private val getProductPromoMessagesAction: GetProductPromoMessagesAction,
    private val getLayoutV3BrandPageHeaderAction: GetLayoutV3BrandPageHeaderAction,
    private val getLayoutV3BrandPageAboutAction: GetLayoutV3BrandPageAboutAction,
    private val getLayoutV3BrandPageShippingDetailsAction: GetLayoutV3BrandPageShippingDetailsAction,
) : WebAction, LayoutServiceRPCBlockingServer {
    @BackendAccess
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @LogRequest
    @TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
    override fun GetSDUIFilteredComponents(
        request: GetLayoutServiceSDUIFilteredComponentsRequest,
    ): GetSDUIFilteredComponentsResponse {
        return layoutBrowseAndCategoryPageAction.fetchSDUIFilteredComponents(request)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @LogRequest
    @TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
    override fun GetSDUIFilters(request: GetLayoutServiceSDUIFiltersRequest): GetSDUIFiltersResponse {
        return layoutBrowseAndCategoryPageAction.getSDUIFilters(
            retailerToken = requireRequestNotNull(request.retailerToken) { "Missing retailerToken" }.toToken(),
            request = requireRequestNotNull(request.request) { "Missing request body" },
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @DoNotLogRequest
    @TagProductArea(ProductArea.SEO)
    override fun GetDiscoverPageLayout(
        request: DiscoverPageLayoutRequest,
    ): DiscoverPageLayoutResponse {
        return discoverPageAction.apiGetDiscoverPageLayout(request)
    }

    @AnyServiceAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @DoNotLogRequest
    @TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
    override fun GetLoggedOutFetchSearchPageProductTiles(
        request: GetSearchPageProductTilesRequest,
    ): GetSearchPageProductTilesResponse {
        return getLayoutV3LoggedOutAction.apiLoggedOutFetchSearchPageProductTiles(request)
    }

    @AnyServiceAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @DoNotLogRequest
    @TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
    override fun GetLoggedOutRelatedSearchContent(
        request: GetLoggedOutRelatedSearchContentRequest,
    ): GetLoggedOutRelatedSearchContentResponse {
        return getLayoutV3LoggedOutAction.apiGetLoggedOutRelatedSearchContent(request)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @DoNotLogRequest
    @TagProductArea(ProductArea.SEO)
    override fun GetDiscoverPageFilteredSections(
        request: DiscoverPageFilteredSectionsRequest,
    ): DiscoverPageFilteredSectionsResponse {
        return discoverPageAction.apiGetDiscoverPageFilteredSections(request)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    @TagProductArea(ProductArea.BRAND_PAGE)
    override fun GetBrandPageLayout(
        request: BrandPageLayoutRequest,
    ): BrandPageLayoutResponse {
        return getLayoutV3BrandPageLayoutAction.apiBrandPageLayout(request)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    @TagProductArea(ProductArea.BRAND_PAGE)
    override fun GetBrandPageSDUI(
        request: GetBrandPageSDUIRequest,
    ): ViewLayout {
        return getLayoutV3BrandPageLayoutAction.apiBrandPageSDUI(
            brandTokenString = request.brandToken,
            minimumSimilarBrands = request.minimumSimilarBrands,
            carouselsToReturn = BrandPageLayoutRequest.CarouselsToReturn.ALL_CAROUSELS,
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    @TagProductArea(ProductArea.BRAND_PAGE_HEADER)
    override fun GetBrandPageHeader(
        request: GetBrandPageHeaderRequest,
    ): BrandViewHeaderResponse {
        return getLayoutV3BrandPageHeaderAction.apiGetBrandPageHeader(
            brandToken = requireRequestNotNull(request.brandToken) { "Missing brandToken" }.toToken(),
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    @TagProductArea(ProductArea.BRAND_PAGE_HEADER)
    override fun GetBrandPageAbout(
        request: GetBrandPageAboutRequest,
    ): BrandViewAboutResponse {
        return getLayoutV3BrandPageAboutAction.apiGetBrandPageAbout(
            brandToken = requireRequestNotNull(request.brandToken) { "Missing brandToken" }.toToken(),
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @LogRequest
    @TagProductArea(ProductArea.BRAND_PAGE_HEADER)
    override fun GetBrandPageShippingDetails(
        request: GetBrandPageShippingDetailsRequest,
    ): GetShippingDetailsForAddressResponse {
        return getLayoutV3BrandPageShippingDetailsAction.apiGetBrandPageShippingDetails(
            brandToken = requireRequestNotNull(request.brandToken) { "Missing brandToken" }.toToken(),
            addressToken = requireRequestNotNull(request.addressToken) { "Missing addressToken" }.toToken(),
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    @TagProductArea(ProductArea.PRODUCT_PAGE)
    override fun GetProductPageLayout(
        request: ProductPageLayoutRequest,
    ): ProductPageLayoutResponse {
        return getLayoutV3ProductPageLayoutAction.apiProductPageLayout(request)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    @TagProductArea(ProductArea.PRODUCT_PAGE)
    override fun GetProductDetailPage(
        request: GetProductDetailPageRequest,
    ): ProductPageResponse {
        return getProductDetailPageAction.fetchForBackendCaller(
            productToken = requireRequestNotNull(request.productToken) { "Missing productToken" }.toToken(),
            clientWidthCookie = request.clientWidthCookie,
            userAgent = request.userAgent,
            appOs = request.appOs,
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    @TagProductArea(ProductArea.BRAND_PROMOS)
    override fun GetProductPromoMessages(
        request: GetProductPromoMessagesRequest,
    ): ProductPromoMessagesResponse {
        return getProductPromoMessagesAction.fetchForBackendCaller(
            productToken = requireRequestNotNull(request.productToken) { "Missing productToken" }.toToken(),
            optionToken = request.optionToken?.toToken(),
            appOs = request.appOs,
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    @TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
    override fun GetProductPageMiniShop(
        request: ProductPageLayoutRequest,
    ): ProductPageMoreFromBrandWithLeanResponse {
        return getLayoutV3ProductPageLayoutAction.apiProductPageMoreFromBrand(
            productToken = request.productToken?.toToken(),
            maxResults = request.maxResultsForGrid,
            productCollectionToken = request.referringProductBasedCollectionToken?.toToken(),
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    @TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
    override fun GetHomepageSDUI(
        request: GetHomepageSDUIRequest,
    ): ViewLayout {
        return getLayoutV3HomepageAction.apiGetHomepageSDUI(version = null, returnDebugInfo = null)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    @TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
    override fun GetCategoryPage(
        request: CategoryPageLayoutRequest,
    ): CategoryPageLayoutResponse {
        return layoutBrowseAndCategoryPageAction.categoryPage(request)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    @TagProductArea(ProductArea.CATEGORY_RESULTS)
    override fun GetCategoryPageNavigationTree(
        request: GetCategoryPageNavigationTreeRequest,
    ): NavigationTree {
        return layoutBrowseAndCategoryPageAction.getCategoryPageNavigationTree(request.navigationPath)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    @TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
    override fun GetBrowsePage(
        request: GetBrowsePageRequest,
    ): ViewLayout {
        return layoutBrowseAndCategoryPageAction.browsePage(
            navigationPath = request.navigationPath,
            filterKeys = request.filterKeys,
            freshlyEnrolledInsider = request.freshlyEnrolledInsider ?: false,
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    @TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
    override fun GetBrowsePageByPlacement(
        request: GetBrowsePageByPlacementRequest,
    ): ViewLayout {
        return layoutBrowseAndCategoryPageAction.browsePageByPlacement(
            navigationPath = requireRequestNotNull(request.navigationPath) { "navigationPath is required" },
            placement = requireRequestNotNull(request.placement) { "placement is required" },
            filterKeys = request.filterKeys,
            version = null,
            freshlyEnrolledInsider = request.freshlyEnrolledInsider ?: false,
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    @TagProductArea(ProductArea.NAVIGATION_TREE_UX)
    override fun GetBrowseTabSDUI(request: GetBrowseTabSDUIRequest): ViewLayout {
        return getLayoutV3BrowseTabAction.apiGetBrowseTabSDUI(appOsOverride = request.appOs)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @LogRequest
    @TagProductArea(ProductArea.CART_RECOMMENDATIONS)
    override fun GetCartListSDUI(request: GetCartListSDUIRequest): ViewLayout {
        return getLayoutV3CartAction.apiCartListSDUI()
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    @TagProductArea(ProductArea.SEE_MORE_PAGE)
    override fun GetSeeMore(request: GetSeeMoreRequest): ViewLayout {
        return getLayoutV3SeeMoreAction.seeMorePage(request.seeMoreType)
    }
}
